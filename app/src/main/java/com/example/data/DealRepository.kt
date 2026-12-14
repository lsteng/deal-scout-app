package com.example.data

import android.content.Context
import com.example.reminder.DealReminderScheduler
import com.example.scraper.DayBuyScraper
import com.example.scraper.DealTextExtractor
import com.example.scraper.ParsedProductPage
import com.example.scraper.ProductPageLoadState
import com.example.scraper.ScrapeResult
import com.example.scraper.SyncProgress
import com.example.scraper.WebViewExtractScript
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.util.UUID

class DealRepository(
    private val context: Context,
    private val dealDao: DealDao,
    private val scraper: DayBuyScraper = DayBuyScraper(),
) {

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
