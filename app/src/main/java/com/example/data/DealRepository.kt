package com.example.data

import android.content.Context
import com.example.ocr.OcrStatus
import com.example.ocr.PriceTagOcrEngine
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
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

class DealRepository(
    private val context: Context,
    private val dealDao: DealDao,
    private val scraper: DayBuyScraper = DayBuyScraper(),
    private val ocrEngine: PriceTagOcrEngine = PriceTagOcrEngine(),
) {

    private val inFlightOcrDealIds = ConcurrentHashMap.newKeySet<String>()
    private val ocrSemaphore = Semaphore(2)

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
     * Runs strictly on-device ML Kit OCR for deals that have a paired warehouse price-tag photo
     * (`priceTagImageUrl`) without an explicit text sale price yet.
     * - Checks local Room cache by imageUrl / itemCode first to avoid repeated OCR.
     * - Bounded concurrency (2 workers) and catches all failures so the feed is never blocked.
     */
    suspend fun processPendingPriceTagOcr(maxCount: Int = 25) = withContext(Dispatchers.IO) {
        val pending = dealDao.getDealsNeedingOcr(limit = maxCount)
        if (pending.isEmpty()) return@withContext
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

    /**
     * Ensures on-device OCR has run for a specific deal (e.g. when opening its detail page or
     * tapping "重新辨識"). Returns true if a promotional sale price was confidently recognized.
     */
    suspend fun ensureDealPriceTagOcr(dealId: String, forceReRun: Boolean = false): Boolean =
        withContext(Dispatchers.IO) {
            val deal = dealDao.getDealById(dealId) ?: return@withContext false
            ocrSemaphore.withPermit {
                processSingleDealOcr(deal, forceReRun = forceReRun)
            }
        }

    private suspend fun processSingleDealOcr(deal: DealEntity, forceReRun: Boolean): Boolean {
        val tagUrl = deal.priceTagImageUrl?.trim()?.takeIf { it.isNotBlank() } ?: return false
        if (!forceReRun && deal.salePrice != null) return true
        if (!forceReRun && deal.ocrSourceImageUrl == tagUrl &&
            deal.ocrStatusEnum in setOf(OcrStatus.SUCCESS, OcrStatus.NO_PRICE)
        ) {
            return deal.ocrSalePrice != null
        }

        if (!inFlightOcrDealIds.add(deal.id)) return false
        return try {
            // Local cache lookup by itemCode+imageUrl or imageUrl before running ML Kit
            if (!forceReRun) {
                val cached = deal.itemCode?.let { code ->
                    dealDao.findCachedOcrByItemCodeAndImage(code, tagUrl)
                } ?: dealDao.findCachedOcrByImageUrl(tagUrl)

                if (cached != null) {
                    val safeSale = cached.ocrSalePrice?.takeIf { candidateSale ->
                        deal.originalPrice == null || candidateSale < deal.originalPrice
                    }
                    val safeDisc = cached.ocrDiscountAmount ?: if (deal.originalPrice != null && safeSale != null && deal.originalPrice > safeSale) {
                        deal.originalPrice - safeSale
                    } else {
                        null
                    }
                    val cachedStatus = if (safeSale != null) OcrStatus.SUCCESS.key else OcrStatus.NO_PRICE.key
                    dealDao.updateOcrResult(
                        id = deal.id,
                        ocrSalePrice = safeSale,
                        ocrDiscountAmount = safeDisc,
                        ocrStatus = cachedStatus,
                        ocrSourceImageUrl = tagUrl,
                    )
                    return safeSale != null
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
            result.salePrice != null
        } catch (_: Throwable) {
            dealDao.updateOcrResult(
                id = deal.id,
                ocrSalePrice = null,
                ocrDiscountAmount = null,
                ocrStatus = OcrStatus.FAILED.key,
                ocrSourceImageUrl = tagUrl,
            )
            false
        } finally {
            inFlightOcrDealIds.remove(deal.id)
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
