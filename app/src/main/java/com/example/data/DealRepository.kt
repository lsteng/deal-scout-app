package com.example.data

import android.content.Context
import android.content.SharedPreferences
import com.example.ocr.OcrStatus
import com.example.ocr.PriceTagOcrEngine
import com.example.ocr.PriceTagOcrRunner
import com.example.ocr.PriceTagTextParser
import com.example.reminder.DealReminderScheduler
import com.example.scraper.DayBuyScraper
import com.example.scraper.DealTextExtractor
import com.example.scraper.ParsedProductPage
import com.example.scraper.ProductPageLoadState
import com.example.scraper.ScrapeResult
import com.example.scraper.SyncProgress
import com.example.scraper.WebViewExtractScript
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class DealRepository(
    private val context: Context,
    private val dealDao: DealDao,
    private val scraper: DayBuyScraper = DayBuyScraper(),
    private val ocrEngine: PriceTagOcrRunner = PriceTagOcrEngine(),
    private val ocrPrefs: SharedPreferences = context.getSharedPreferences(PREFS_OCR, Context.MODE_PRIVATE),
    private val ocrParserVersion: Int = PriceTagTextParser.PARSER_VERSION,
    private val clockMillis: () -> Long = { System.currentTimeMillis() },
    private val ocrBatchSize: Int = DEFAULT_OCR_BATCH_SIZE,
    private val failedRetryBackoffMillis: Long = DEFAULT_FAILED_RETRY_BACKOFF_MILLIS,
    private val maxFailedRetriesPerSession: Int = DEFAULT_MAX_FAILED_RETRIES_PER_SESSION,
) {

    companion object {
        const val PREFS_OCR = "deal_scout_ocr_prefs"
        const val KEY_APPLIED_PARSER_VERSION = "applied_ocr_parser_version"
        const val DEFAULT_OCR_BATCH_SIZE = 20
        const val DEFAULT_FAILED_RETRY_BACKOFF_MILLIS = 60_000L
        const val DEFAULT_MAX_FAILED_RETRIES_PER_SESSION = 2
    }

    private data class FailedOcrAttempt(
        val attempts: Int,
        val lastAttemptAtMillis: Long,
    )

    private val inFlightOcrDealIds = ConcurrentHashMap.newKeySet<String>()
    private val _inFlightOcrDealIdsFlow = MutableStateFlow<Set<String>>(emptySet())
    val inFlightOcrDealIdsFlow: StateFlow<Set<String>> = _inFlightOcrDealIdsFlow.asStateFlow()

    private val failedAttemptsByKey = ConcurrentHashMap<String, FailedOcrAttempt>()
    private val ocrSemaphore = Semaphore(2)
    private val parserUpgradeMutex = Mutex()
    private val pendingRecoveryMutex = Mutex()
    private val drainMutex = Mutex()

    val allDeals: Flow<List<DealEntity>> = dealDao.observeAllDeals()

    fun observeDeal(id: String): Flow<DealEntity?> = dealDao.observeDealById(id)

    suspend fun syncFromDayBuy(
        onProgress: (SyncProgress) -> Unit = {},
    ): ScrapeResult {
        val existingCache = dealDao.getAllDealsSnapshot()
        val result = scraper.fetchAllDeals(
            existingCache = existingCache,
            onProgress = onProgress,
            onBatchReady = { batch ->
                if (batch.isNotEmpty()) {
                    dealDao.upsertPreservingUserState(batch)
                }
            },
        )
        if (result is ScrapeResult.Success && result.deals.isNotEmpty()) {
            dealDao.upsertPreservingUserState(result.deals)
            dealDao.deleteStaleArticlePlaceholders()
        }
        return result
    }

    /**
     * One-time invalidation when [ocrParserVersion] increases:
     * Resets cached NO_PRICE records to NONE so they are re-evaluated with the new parser,
     * while preserving all SUCCESS records untouched and leaving FAILED to the retry mechanism.
     */
    suspend fun ensureOcrParserVersionMigrated(): Int = withContext(Dispatchers.IO) {
        parserUpgradeMutex.withLock {
            val appliedVersion = ocrPrefs.getInt(KEY_APPLIED_PARSER_VERSION, 1)
            if (appliedVersion >= ocrParserVersion) {
                return@withLock 0
            }
            val resetCount = dealDao.resetNoPriceOcrForParserUpgrade()
            ocrPrefs.edit().putInt(KEY_APPLIED_PARSER_VERSION, ocrParserVersion).apply()
            resetCount
        }
    }

    /**
     * Resets orphaned PENDING OCR statuses (e.g. left behind when the process was killed mid-OCR)
     * back to NONE while strictly skipping deals currently in-flight in this session.
     */
    suspend fun recoverStalePendingOcr(): Int = withContext(Dispatchers.IO) {
        pendingRecoveryMutex.withLock {
            val pendingIds = dealDao.getPendingOcrDealIds()
            if (pendingIds.isEmpty()) return@withLock 0
            val staleIds = pendingIds.filterNot { it in inFlightOcrDealIds }
            if (staleIds.isEmpty()) return@withLock 0
            var totalReset = 0
            staleIds.chunked(200).forEach { chunk ->
                totalReset += dealDao.resetStalePendingOcr(chunk)
            }
            totalReset
        }
    }

    /**
     * Drains the full on-device ML Kit OCR queue in bounded batches until no unprocessed
     * (`NONE` / image-changed) deals remain, then retries eligible `FAILED` deals with
     * backoff and per-session attempt caps to prevent hot loops.
     */
    suspend fun processPendingPriceTagOcr(batchSize: Int = ocrBatchSize) = withContext(Dispatchers.IO) {
        drainMutex.withLock {
            val effectiveBatchSize = batchSize.coerceAtLeast(1)
            ensureOcrParserVersionMigrated()
            recoverStalePendingOcr()

            // Phase 1: Drain ALL unprocessed (NONE / URL-changed) deals in stable priority order.
            val attemptedUnprocessedIds = HashSet<String>()
            while (true) {
                val pending = dealDao.getDealsNeedingOcr(limit = effectiveBatchSize)
                    .filterNot { it.id in attemptedUnprocessedIds || it.id in inFlightOcrDealIds }
                if (pending.isEmpty()) break

                pending.forEach { attemptedUnprocessedIds.add(it.id) }
                coroutineScope {
                    pending.map { deal ->
                        async(Dispatchers.IO) {
                            ocrSemaphore.withPermit {
                                processSingleDealOcr(deal, forceReRun = false)
                            }
                        }
                    }.awaitAll()
                }
            }

            // Phase 2: Retry eligible FAILED deals once per drain pass (respecting backoff & retry cap).
            val now = clockMillis()
            val eligibleFailed = dealDao.getFailedDealsNeedingOcr(limit = 500)
                .filterNot { it.id in attemptedUnprocessedIds || it.id in inFlightOcrDealIds }
                .filter { isFailedRetryEligible(it, now) }

            for (chunk in eligibleFailed.chunked(effectiveBatchSize)) {
                coroutineScope {
                    chunk.map { deal ->
                        async(Dispatchers.IO) {
                            ocrSemaphore.withPermit {
                                processSingleDealOcr(deal, forceReRun = false)
                            }
                        }
                    }.awaitAll()
                }
            }
        }
    }

    /**
     * Ensures on-device OCR has run for a specific deal (e.g. when opening its detail page or
     * tapping "重新辨識"). Returns true if a promotional sale price was confidently recognized.
     */
    suspend fun ensureDealPriceTagOcr(dealId: String, forceReRun: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            ensureOcrParserVersionMigrated()
            val deal = dealDao.getDealById(dealId) ?: return@withContext false
            if (!forceReRun && deal.ocrStatusEnum == OcrStatus.PENDING && deal.id !in inFlightOcrDealIds) {
                dealDao.resetStalePendingOcr(listOf(deal.id))
            }
            val latestDeal = dealDao.getDealById(dealId) ?: return@withContext false
            ocrSemaphore.withPermit {
                processSingleDealOcr(latestDeal, forceReRun = forceReRun)
            }
        }

    private fun failedAttemptKey(dealId: String, tagUrl: String): String = "$dealId|$tagUrl"

    private fun isFailedRetryEligible(deal: DealEntity, nowMillis: Long): Boolean {
        val tagUrl = deal.priceTagImageUrl?.trim()?.takeIf { it.isNotBlank() } ?: return false
        val record = failedAttemptsByKey[failedAttemptKey(deal.id, tagUrl)] ?: return true
        if (record.attempts >= maxFailedRetriesPerSession) return false
        return (nowMillis - record.lastAttemptAtMillis) >= failedRetryBackoffMillis
    }

    private fun publishInFlightSnapshot() {
        _inFlightOcrDealIdsFlow.value = inFlightOcrDealIds.toSet()
    }

    private suspend fun processSingleDealOcr(deal: DealEntity, forceReRun: Boolean): Boolean {
        val tagUrl = deal.priceTagImageUrl?.trim()?.takeIf { it.isNotBlank() } ?: return false
        if (!forceReRun && deal.salePrice != null) return true

        val sameSourceImage = deal.ocrSourceImageUrl == tagUrl
        if (!forceReRun && sameSourceImage) {
            when (deal.ocrStatusEnum) {
                OcrStatus.SUCCESS -> return deal.ocrSalePrice != null
                OcrStatus.NO_PRICE -> return false
                OcrStatus.FAILED -> {
                    if (!isFailedRetryEligible(deal, clockMillis())) return false
                }
                OcrStatus.PENDING, OcrStatus.NONE -> Unit
            }
        }

        val attemptKey = failedAttemptKey(deal.id, tagUrl)
        if (forceReRun) {
            failedAttemptsByKey.remove(attemptKey)
        }

        if (!inFlightOcrDealIds.add(deal.id)) return false
        publishInFlightSnapshot()
        return try {
            // Cross-item local cache lookup: strictly ONLY shares SUCCESS results with a valid price.
            if (!forceReRun) {
                val cached = deal.itemCode?.let { code ->
                    dealDao.findCachedOcrByItemCodeAndImage(code, tagUrl)
                } ?: dealDao.findCachedOcrByImageUrl(tagUrl)

                if (cached != null && cached.ocrStatusEnum == OcrStatus.SUCCESS) {
                    val safeSale = cached.ocrSalePrice?.takeIf { candidateSale ->
                        deal.originalPrice == null || candidateSale < deal.originalPrice
                    }
                    if (safeSale != null) {
                        val safeDisc = cached.ocrDiscountAmount ?: if (deal.originalPrice != null && deal.originalPrice > safeSale) {
                            deal.originalPrice - safeSale
                        } else {
                            null
                        }
                        dealDao.updateOcrResult(
                            id = deal.id,
                            ocrSalePrice = safeSale,
                            ocrDiscountAmount = safeDisc,
                            ocrStatus = OcrStatus.SUCCESS.key,
                            ocrSourceImageUrl = tagUrl,
                        )
                        failedAttemptsByKey.remove(attemptKey)
                        return true
                    }
                }
            }

            dealDao.updateOcrResult(
                id = deal.id,
                ocrSalePrice = deal.ocrSalePrice,
                ocrDiscountAmount = deal.ocrDiscountAmount,
                ocrStatus = OcrStatus.PENDING.key,
                ocrSourceImageUrl = tagUrl,
            )

            val result = ocrEngine.recognizePriceTag(
                imageUrl = tagUrl,
                originalPriceHint = deal.originalPrice,
                itemCodeHint = deal.itemCode,
                refererUrl = deal.sourceArticleUrl.ifBlank { deal.sourceUrl },
            )

            dealDao.updateOcrResult(
                id = deal.id,
                ocrSalePrice = result.salePrice,
                ocrDiscountAmount = result.discountAmount,
                ocrStatus = result.status.key,
                ocrSourceImageUrl = tagUrl,
            )

            if (result.status == OcrStatus.FAILED) {
                val prev = failedAttemptsByKey[attemptKey]
                failedAttemptsByKey[attemptKey] = FailedOcrAttempt(
                    attempts = (prev?.attempts ?: 0) + 1,
                    lastAttemptAtMillis = clockMillis(),
                )
            } else {
                failedAttemptsByKey.remove(attemptKey)
            }
            result.salePrice != null
        } catch (_: Throwable) {
            dealDao.updateOcrResult(
                id = deal.id,
                ocrSalePrice = null,
                ocrDiscountAmount = null,
                ocrStatus = OcrStatus.FAILED.key,
                ocrSourceImageUrl = tagUrl,
            )
            val prev = failedAttemptsByKey[attemptKey]
            failedAttemptsByKey[attemptKey] = FailedOcrAttempt(
                attempts = (prev?.attempts ?: 0) + 1,
                lastAttemptAtMillis = clockMillis(),
            )
            false
        } finally {
            inFlightOcrDealIds.remove(deal.id)
            publishInFlightSnapshot()
        }
    }

    suspend fun importFromWebViewJson(rawJson: String?, pageUrl: String): Int {
        val deals = WebViewExtractScript.parseExtractedJson(rawJson, pageUrl)
        if (deals.isNotEmpty()) {
            dealDao.upsertPreservingUserState(deals)
        }
        return deals.size
    }

    suspend fun importSingleUrl(url: String): DealEntity? {
        val products = scraper.fetchProductsFromSingleUrl(url)
        if (products.isEmpty()) return null
        dealDao.upsertPreservingUserState(products)
        val first = products.first()
        return dealDao.getDealById(first.id) ?: first
    }

    suspend fun enrichDealIfNeeded(dealId: String, forceRefresh: Boolean = false): Boolean {
        val existing = dealDao.getDealById(dealId) ?: return false
        if (!forceRefresh && existing.detailFetched && existing.productItems.isNotEmpty()) return true
        if (existing.sourceUrl.isBlank()) return false
        val enriched = scraper.enrichDealDetail(existing) ?: return false
        dealDao.insertDeal(enriched)
        return enriched.productItems.isNotEmpty()
    }

    suspend fun enrichDealFromRenderedHtml(dealId: String, rawHtml: String, pageUrl: String): Int =
        withContext(Dispatchers.IO) {
            val existing = dealDao.getDealById(dealId) ?: return@withContext 0
            val doc = Jsoup.parse(rawHtml, pageUrl)
            val contentRoot = doc.selectFirst(
                "article .entry-content, .entry-content, .post-content, .article-content, .t_f, article, main, #content"
            ) ?: doc.body() ?: return@withContext 0
            val parsedItems = scraper.extractProductItemsFromContent(contentRoot, pageUrl)
            if (parsedItems.isNotEmpty()) {
                val gallery = (existing.galleryList + parsedItems.mapNotNull { it.imageUrl })
                    .distinct()
                    .joinToString("\n")
                dealDao.insertDeal(
                    existing.copy(
                        itemsJson = DealProductItemCodec.encode(parsedItems),
                        galleryUrls = gallery,
                        imageUrl = existing.imageUrl ?: parsedItems.firstOrNull()?.imageUrl,
                        detailFetched = true,
                    )
                )
            }
            parsedItems.size
        }

    suspend fun fetchProductArticlePage(
        url: String,
        fallbackTitle: String,
    ): ProductPageLoadState = scraper.fetchProductArticlePage(url, fallbackTitle)

    suspend fun parseProductArticleFromRenderedHtml(
        html: String,
        url: String,
        fallbackTitle: String,
    ): ParsedProductPage = withContext(Dispatchers.IO) {
        scraper.parseProductArticleHtml(html, url, fallbackTitle)
    }

    suspend fun saveProductPageAsBookmark(page: ParsedProductPage): DealEntity {
        val entity = page.toBookmarkDealEntity()
        dealDao.upsertPreservingUserState(listOf(entity))
        dealDao.updateFavorite(entity.id, true)
        return dealDao.getDealById(entity.id) ?: entity
    }

    suspend fun addManualDeal(
        title: String,
        salePrice: Int?,
        originalPrice: Int?,
        discountAmount: Int?,
        itemCode: String?,
        storeName: String,
        endDateIso: String,
        imageUrl: String?,
        description: String,
        category: DealCategory,
    ): DealEntity {
        val endEpochDay = DealTextExtractor.parseIsoDateToEpochDay(endDateIso)
        val computedDiscount = discountAmount
            ?: if (originalPrice != null && salePrice != null && originalPrice > salePrice) {
                originalPrice - salePrice
            } else {
                null
            }
        val priceText = buildString {
            if (salePrice != null) append("NT$${formatNumber(salePrice)}")
            if (computedDiscount != null) {
                if (isNotEmpty()) append(" ")
                append("現折$${formatNumber(computedDiscount)}")
            }
        }
        val entity = DealEntity(
            id = "manual_${UUID.randomUUID().toString().take(12)}",
            title = title.trim(),
            description = description.trim().ifBlank { "手動記錄之賣場目擊優惠情報。" },
            imageUrl = imageUrl?.trim()?.takeIf { it.isNotBlank() },
            galleryUrls = imageUrl?.trim().orEmpty(),
            salePrice = salePrice,
            originalPrice = originalPrice,
            discountAmount = computedDiscount,
            priceText = priceText,
            itemCode = itemCode?.trim()?.takeIf { it.isNotBlank() },
            storeName = storeName.trim().ifBlank { "全台好市多" },
            category = category.key,
            sourceUrl = DayBuyScraper.HYPERMARKET_NEWS_URL,
            startDateEpochDay = currentTaiwanEpochDay(),
            endDateEpochDay = endEpochDay,
            dateRangeText = endEpochDay?.let { "優惠至 ${epochDayToYmdString(it)}" } ?: "依賣場現場標示",
            publishedAtMillis = System.currentTimeMillis(),
            isFavorite = true,
            detailFetched = true,
        )
        dealDao.insertDeal(entity)
        return entity
    }

    suspend fun toggleFavorite(dealId: String): Boolean {
        val deal = dealDao.getDealById(dealId) ?: return false
        val newFav = !deal.isFavorite
        dealDao.updateFavorite(dealId, newFav)
        if (!newFav && deal.reminderAtMillis != null) {
            DealReminderScheduler.cancelReminder(context, dealId)
            dealDao.updateReminder(dealId, null)
        }
        return newFav
    }

    suspend fun scheduleDealReminder(dealId: String, triggerAtMillis: Long) {
        val deal = dealDao.getDealById(dealId) ?: return
        if (!deal.isFavorite) {
            dealDao.updateFavorite(dealId, true)
        }
        dealDao.updateReminder(dealId, triggerAtMillis)
        DealReminderScheduler.scheduleReminder(context, deal.copy(isFavorite = true), triggerAtMillis)
    }

    suspend fun cancelDealReminder(dealId: String) {
        DealReminderScheduler.cancelReminder(context, dealId)
        dealDao.updateReminder(dealId, null)
    }

    suspend fun updateReminderNote(dealId: String, note: String) {
        dealDao.updateReminderNote(dealId, note.trim().takeIf { it.isNotBlank() })
    }

    suspend fun addProductItem(
        dealId: String,
        name: String,
        salePrice: Int?,
        originalPrice: Int?,
        discountAmount: Int?,
        itemCode: String?,
        imageUrl: String?,
        detailUrl: String?,
        description: String,
    ) {
        val deal = dealDao.getDealById(dealId) ?: return
        val existingItems = deal.productItems.toMutableList()
        val computedDiscount = discountAmount
            ?: if (originalPrice != null && salePrice != null && originalPrice > salePrice) {
                originalPrice - salePrice
            } else {
                null
            }
        existingItems.add(
            DealProductItem(
                id = "item_${UUID.randomUUID().toString().take(8)}",
                name = name.trim(),
                description = description.trim().ifBlank { "現場優惠商品項目。" },
                imageUrl = imageUrl?.trim()?.takeIf { it.isNotBlank() },
                detailUrl = detailUrl?.trim()?.takeIf { it.isNotBlank() },
                salePrice = salePrice,
                originalPrice = originalPrice,
                discountAmount = computedDiscount,
                itemCode = itemCode?.trim()?.takeIf { it.isNotBlank() },
            )
        )
        dealDao.updateItemsJson(dealId, DealProductItemCodec.encode(existingItems))
    }

    suspend fun removeProductItem(dealId: String, itemId: String) {
        val deal = dealDao.getDealById(dealId) ?: return
        val updated = deal.productItems.filterNot { it.id == itemId }
        dealDao.updateItemsJson(dealId, DealProductItemCodec.encode(updated))
    }

    suspend fun deleteDeal(dealId: String) {
        DealReminderScheduler.cancelReminder(context, dealId)
        dealDao.deleteById(dealId)
    }

    fun sendImmediateTestNotification(deal: DealEntity): Boolean {
        return DealReminderScheduler.showDealNotification(
            context = context,
            dealId = deal.id,
            title = deal.title,
            priceSummary = deal.displayPriceSummary(),
            storeName = deal.storeName,
            dateRangeText = deal.dateRangeText,
        )
    }
}
