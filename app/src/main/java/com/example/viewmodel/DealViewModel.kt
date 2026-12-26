package com.example.viewmodel

import android.app.Application
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.data.AppDatabase
import com.example.data.DealCategory
import com.example.data.DealEntity
import com.example.data.DealRepository
import com.example.data.currentTaiwanEpochDay
import com.example.export.WeeklyDateWindow
import com.example.export.WeeklyDealExporter
import com.example.export.WeeklyExportFormat
import com.example.export.WeeklyExportPayload
import com.example.scraper.DayBuyProductParser
import com.example.scraper.ParsedProductPage
import com.example.scraper.ProductPageLoadState
import com.example.scraper.ScrapeResult
import com.example.scraper.WebViewExtractScript
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.atomic.AtomicBoolean

enum class ExpiryFilter {
    ACTIVE,
    EXPIRED,
    ALL,
}

enum class SourceFilter {
    ALL,
    SIGHTINGS,
    COSTCO,
    MANUAL,
}

enum class DealSortOrder(val label: String) {
    NEWEST("最新情報"),
    EXPIRING_SOON("即將到期優先"),
    BIGGEST_DISCOUNT("折抵金額最高"),
    LOWEST_PRICE("特價由低到高"),
}

data class SyncState(
    val isRefreshing: Boolean = false,
    val isImportingUrl: Boolean = false,
    val progressText: String? = null,
    val progressFraction: Float? = null,
    val lastSyncedAtMillis: Long? = null,
    val statusMessage: String? = null,
    val needsBrowserFallback: Boolean = false,
)

data class DealUiState(
    val allDealsCount: Int = 0,
    val activeCount: Int = 0,
    val expiredCount: Int = 0,
    val favoriteCount: Int = 0,
    val activeFavoriteCount: Int = 0,
    val expiredFavoriteCount: Int = 0,
    val scheduledReminderCount: Int = 0,
    val allDeals: List<DealEntity> = emptyList(),
    val filteredDeals: List<DealEntity> = emptyList(),
    val filteredFavorites: List<DealEntity> = emptyList(),
    val expiryFilter: ExpiryFilter = ExpiryFilter.ACTIVE,
    val favoriteExpiryFilter: ExpiryFilter = ExpiryFilter.ALL,
    val sourceFilter: SourceFilter = SourceFilter.ALL,
    val sortOrder: DealSortOrder = DealSortOrder.NEWEST,
    val searchQuery: String = "",
    val syncState: SyncState = SyncState(),
)

private data class FilterCriteria(
    val expiryFilter: ExpiryFilter = ExpiryFilter.ACTIVE,
    val favoriteExpiryFilter: ExpiryFilter = ExpiryFilter.ALL,
    val sourceFilter: SourceFilter = SourceFilter.ALL,
    val sortOrder: DealSortOrder = DealSortOrder.NEWEST,
    val searchQuery: String = "",
)

class DealViewModel(
    private val repository: DealRepository,
) : ViewModel() {

    private val criteriaFlow = MutableStateFlow(FilterCriteria())
    private val syncStateFlow = MutableStateFlow(SyncState())
    private val _isEnrichingDeal = MutableStateFlow(false)
    val isEnrichingDeal: StateFlow<Boolean> = _isEnrichingDeal

    private val _productPageState = MutableStateFlow<ProductPageLoadState>(ProductPageLoadState.Loading)
    val productPageState: StateFlow<ProductPageLoadState> = _productPageState

    private val _events = MutableSharedFlow<String>(extraBufferCapacity = 8)
    val events: SharedFlow<String> = _events.asSharedFlow()

    val inFlightOcrDealIds: StateFlow<Set<String>> = repository.inFlightOcrDealIdsFlow

    private var ocrDrainJob: Job? = null
    private val ocrDrainNeedsRerun = AtomicBoolean(false)

    val uiState: StateFlow<DealUiState> = combine(
        repository.allDeals,
        criteriaFlow,
        syncStateFlow,
    ) { allDeals, criteria, syncState ->
        val today = currentTaiwanEpochDay()

        // Home feed shows single-product items & manual deals (never legacy roundup article cards)
        val productFeedDeals = allDeals.filter { deal ->
            deal.categoryEnum == DealCategory.MANUAL ||
                (deal.isProduct &&
                    deal.hasVisualOrPriceData() &&
                    !DayBuyProductParser.isRoundupArticleTitle(deal.title))
        }
        val activeTotal = productFeedDeals.count { !it.isExpired(today) }
        val expiredTotal = productFeedDeals.size - activeTotal

        val query = criteria.searchQuery.trim()
        val filteredDeals = productFeedDeals
            .filter { deal ->
                when (criteria.expiryFilter) {
                    ExpiryFilter.ACTIVE -> !deal.isExpired(today)
                    ExpiryFilter.EXPIRED -> deal.isExpired(today)
                    ExpiryFilter.ALL -> true
                }
            }
            .filter { deal ->
                when (criteria.sourceFilter) {
                    SourceFilter.ALL -> true
                    SourceFilter.SIGHTINGS -> deal.categoryEnum == DealCategory.SIGHTINGS
                    SourceFilter.COSTCO -> deal.categoryEnum == DealCategory.COSTCO
                    SourceFilter.MANUAL -> deal.categoryEnum == DealCategory.MANUAL
                }
            }
            .filter { deal ->
                if (query.isBlank()) true
                else {
                    deal.title.contains(query, ignoreCase = true) ||
                        deal.description.contains(query, ignoreCase = true) ||
                        deal.storeName.contains(query, ignoreCase = true) ||
                        (deal.itemCode?.contains(query, ignoreCase = true) == true)
                }
            }
            .let { list -> sortDeals(list, criteria.sortOrder, today) }

        val allFavorites = allDeals.filter { it.isFavorite }
        val activeFavCount = allFavorites.count { !it.isExpired(today) }
        val expiredFavCount = allFavorites.size - activeFavCount
        val scheduledCount = allFavorites.count { it.reminderAtMillis != null }

        val filteredFavorites = allFavorites
            .filter { deal ->
                when (criteria.favoriteExpiryFilter) {
                    ExpiryFilter.ACTIVE -> !deal.isExpired(today)
                    ExpiryFilter.EXPIRED -> deal.isExpired(today)
                    ExpiryFilter.ALL -> true
                }
            }
            .sortedWith(
                compareBy<DealEntity> { it.isExpired(today) }
                    .thenBy { it.reminderAtMillis == null }
                    .thenBy { it.endDateEpochDay ?: Long.MAX_VALUE }
                    .thenByDescending { it.publishedAtMillis }
            )

        DealUiState(
            allDealsCount = productFeedDeals.size,
            activeCount = activeTotal,
            expiredCount = expiredTotal,
            favoriteCount = allFavorites.size,
            activeFavoriteCount = activeFavCount,
            expiredFavoriteCount = expiredFavCount,
            scheduledReminderCount = scheduledCount,
            allDeals = productFeedDeals,
            filteredDeals = filteredDeals,
            filteredFavorites = filteredFavorites,
            expiryFilter = criteria.expiryFilter,
            favoriteExpiryFilter = criteria.favoriteExpiryFilter,
            sourceFilter = criteria.sourceFilter,
            sortOrder = criteria.sortOrder,
            searchQuery = criteria.searchQuery,
            syncState = syncState,
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000L),
        initialValue = DealUiState(),
    )

    init {
        viewModelScope.launch {
            repository.ensureOcrParserVersionMigrated()
            repository.recoverStalePendingOcr()
        }
        refreshFromDayBuy(silentIfEmpty = false)
    }

    fun scheduleBackgroundPriceTagOcr() {
        if (ocrDrainJob?.isActive == true) {
            ocrDrainNeedsRerun.set(true)
            return
        }
        ocrDrainJob = viewModelScope.launch {
            do {
                ocrDrainNeedsRerun.set(false)
                repository.processPendingPriceTagOcr()
            } while (ocrDrainNeedsRerun.get())
        }
    }

    fun currentWeeklyCountAndWindow(): Pair<Int, WeeklyDateWindow> {
        val window = WeeklyDealExporter.currentTaipeiWeekWindow()
        val count = WeeklyDealExporter.filterWeeklyDeals(uiState.value.allDeals, window).size
        return count to window
    }

    fun buildWeeklyExport(format: WeeklyExportFormat): WeeklyExportPayload? {
        return WeeklyDealExporter.buildExportPayload(
            deals = uiState.value.allDeals,
            format = format,
        )
    }

    fun emitMessage(message: String) {
        _events.tryEmit(message)
    }

    fun ensureDealPriceTagOcr(dealId: String) {
        viewModelScope.launch {
            repository.ensureDealPriceTagOcr(dealId, forceReRun = false)
        }
    }

    fun retryDealPriceTagOcr(dealId: String) {
        viewModelScope.launch {
            val recognized = repository.ensureDealPriceTagOcr(dealId, forceReRun = true)
            _events.tryEmit(
                if (recognized) {
                    "已從價牌照片辨識優惠價（僅供參考，以價牌照片為準）"
                } else {
                    "價牌文字不易判讀，請直接點擊價牌照片放大檢視"
                }
            )
        }
    }

    fun observeDeal(dealId: String): Flow<DealEntity?> = repository.observeDeal(dealId)

    fun setExpiryFilter(filter: ExpiryFilter) {
        criteriaFlow.update { it.copy(expiryFilter = filter) }
    }

    fun setFavoriteExpiryFilter(filter: ExpiryFilter) {
        criteriaFlow.update { it.copy(favoriteExpiryFilter = filter) }
    }

    fun setSourceFilter(filter: SourceFilter) {
        criteriaFlow.update { it.copy(sourceFilter = filter) }
    }

    fun setSortOrder(order: DealSortOrder) {
        criteriaFlow.update { it.copy(sortOrder = order) }
    }

    fun updateSearchQuery(query: String) {
        criteriaFlow.update { it.copy(searchQuery = query) }
    }

    fun refreshFromDayBuy(silentIfEmpty: Boolean = false) {
        if (syncStateFlow.value.isRefreshing) return
        viewModelScope.launch {
            syncStateFlow.update {
                it.copy(
                    isRefreshing = true,
                    progressText = "正在連線 daybuy.tw 取得最新商品…",
                    progressFraction = null,
                    statusMessage = null,
                )
            }
            val result = repository.syncFromDayBuy(
                onProgress = { progress ->
                    syncStateFlow.update {
                        it.copy(
                            progressText = progress.stage,
                            progressFraction = progress.fraction,
                        )
                    }
                }
            )
            when (result) {
                is ScrapeResult.Success -> {
                    syncStateFlow.update {
                        it.copy(
                            isRefreshing = false,
                            progressText = null,
                            progressFraction = null,
                            lastSyncedAtMillis = System.currentTimeMillis(),
                            statusMessage = "已更新 ${result.deals.size} 件商品（${result.sourceSummary}）",
                            needsBrowserFallback = false,
                        )
                    }
                    if (!silentIfEmpty) {
                        _events.tryEmit("已從 daybuy.tw 更新 ${result.deals.size} 件優惠商品")
                    }
                }
                is ScrapeResult.BlockedOrDynamic -> {
                    syncStateFlow.update {
                        it.copy(
                            isRefreshing = false,
                            progressText = null,
                            progressFraction = null,
                            statusMessage = result.message,
                            needsBrowserFallback = true,
                        )
                    }
                }
                is ScrapeResult.NetworkError -> {
                    syncStateFlow.update {
                        it.copy(
                            isRefreshing = false,
                            progressText = null,
                            progressFraction = null,
                            statusMessage = result.message,
                            needsBrowserFallback = true,
                        )
                    }
                }
            }
            // Always trigger or re-queue full OCR drain after sync finishes (online or offline fallback)
            // so newly synced deals are prioritized without competing with an earlier startup OCR job.
            scheduleBackgroundPriceTagOcr()
        }
    }

    fun importFromWebViewJson(rawJson: String?, pageUrl: String, onDone: (Int) -> Unit = {}) {
        viewModelScope.launch {
            val count = repository.importFromWebViewJson(rawJson, pageUrl)
            if (count > 0) {
                syncStateFlow.update {
                    it.copy(
                        lastSyncedAtMillis = System.currentTimeMillis(),
                        statusMessage = "已透過內建瀏覽器擷取 $count 筆優惠商品",
                        needsBrowserFallback = false,
                    )
                }
                _events.tryEmit("成功擷取 $count 筆優惠商品！")
                scheduleBackgroundPriceTagOcr()
            } else {
                _events.tryEmit("此頁未偵測到優惠商品卡片，請捲動頁面或進入文章頁後再試。")
            }
            onDone(count)
        }
    }

    fun importSingleUrl(url: String, onResult: (DealEntity?) -> Unit = {}) {
        viewModelScope.launch {
            syncStateFlow.update { it.copy(isImportingUrl = true) }
            val imported = repository.importSingleUrl(url)
            syncStateFlow.update { it.copy(isImportingUrl = false) }
            if (imported != null) {
                _events.tryEmit("已匯入：${imported.title}")
                scheduleBackgroundPriceTagOcr()
            } else {
                _events.tryEmit("無法直接解析此連結，請改用「網頁擷取」開啟該頁面後擷取。")
            }
            onResult(imported)
        }
    }

    fun enrichDealDetail(dealId: String, forceRefresh: Boolean = false) {
        viewModelScope.launch {
            _isEnrichingDeal.value = true
            val ok = repository.enrichDealIfNeeded(dealId, forceRefresh)
            _isEnrichingDeal.value = false
            if (forceRefresh) {
                _events.tryEmit(
                    if (ok) "已重新解析此頁商品清單" else "未能直接解析商品清單，可改用瀏覽器載入此頁擷取"
                )
            }
        }
    }

    fun enrichDealFromWebViewHtml(
        dealId: String,
        rawEvalResult: String?,
        pageUrl: String,
        onDone: (Int) -> Unit = {},
    ) {
        viewModelScope.launch {
            val html = WebViewExtractScript.decodeJsStringResult(rawEvalResult)
            val count = if (html.isNotBlank()) {
                repository.enrichDealFromRenderedHtml(dealId, html, pageUrl)
            } else {
                0
            }
            _events.tryEmit(
                if (count > 0) "已從頁面解析 $count 項優惠商品清單！"
                else "未偵測到商品清單項目，請等頁面載入完成後再試。"
            )
            onDone(count)
        }
    }

    fun loadProductArticle(url: String, fallbackTitle: String) {
        viewModelScope.launch {
            _productPageState.value = ProductPageLoadState.Loading
            _productPageState.value = repository.fetchProductArticlePage(url, fallbackTitle)
        }
    }

    fun parseProductArticleFromWebViewHtml(
        rawEvalResult: String?,
        pageUrl: String,
        fallbackTitle: String,
    ) {
        viewModelScope.launch {
            val html = WebViewExtractScript.decodeJsStringResult(rawEvalResult)
            if (html.isBlank()) {
                _events.tryEmit("頁面尚未載入完成，請稍候再試。")
                return@launch
            }
            val parsed = repository.parseProductArticleFromRenderedHtml(html, pageUrl, fallbackTitle)
            if (parsed.blocks.isNotEmpty()) {
                _productPageState.value = ProductPageLoadState.Success(parsed)
                _events.tryEmit("已解析 ${parsed.blocks.size} 個圖文區塊")
            } else {
                _events.tryEmit("未能從目前頁面解析出圖文內容。")
            }
        }
    }

    fun bookmarkProductPage(page: ParsedProductPage) {
        viewModelScope.launch {
            val saved = repository.saveProductPageAsBookmark(page)
            _events.tryEmit("已收藏獨立商品：${saved.title}")
        }
    }

    fun addManualDeal(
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
    ) {
        viewModelScope.launch {
            val saved = repository.addManualDeal(
                title = title,
                salePrice = salePrice,
                originalPrice = originalPrice,
                discountAmount = discountAmount,
                itemCode = itemCode,
                storeName = storeName,
                endDateIso = endDateIso,
                imageUrl = imageUrl,
                description = description,
                category = category,
            )
            _events.tryEmit("已儲存並收藏：${saved.title}")
        }
    }

    fun toggleFavorite(dealId: String) {
        viewModelScope.launch {
            val nowFav = repository.toggleFavorite(dealId)
            _events.tryEmit(if (nowFav) "已加入收藏清單" else "已從收藏清單移除")
        }
    }

    fun scheduleReminder(dealId: String, triggerAtMillis: Long, label: String) {
        viewModelScope.launch {
            repository.scheduleDealReminder(dealId, triggerAtMillis)
            _events.tryEmit("已設定提醒：$label")
        }
    }

    fun cancelReminder(dealId: String) {
        viewModelScope.launch {
            repository.cancelDealReminder(dealId)
            _events.tryEmit("已取消此商品提醒")
        }
    }

    fun updateReminderNote(dealId: String, note: String) {
        viewModelScope.launch {
            repository.updateReminderNote(dealId, note)
            _events.tryEmit("已儲存備註")
        }
    }

    fun addProductItem(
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
        viewModelScope.launch {
            repository.addProductItem(
                dealId = dealId,
                name = name,
                salePrice = salePrice,
                originalPrice = originalPrice,
                discountAmount = discountAmount,
                itemCode = itemCode,
                imageUrl = imageUrl,
                detailUrl = detailUrl,
                description = description,
            )
            _events.tryEmit("已加入商品清單：$name")
        }
    }

    fun removeProductItem(dealId: String, itemId: String) {
        viewModelScope.launch {
            repository.removeProductItem(dealId, itemId)
            _events.tryEmit("已移除此商品項目")
        }
    }

    fun deleteDeal(dealId: String) {
        viewModelScope.launch {
            repository.deleteDeal(dealId)
            _events.tryEmit("已刪除此筆優惠記錄")
        }
    }

    fun sendTestNotification(deal: DealEntity) {
        val sent = repository.sendImmediateTestNotification(deal)
        if (sent) {
            _events.tryEmit("已發送測試通知到狀態列")
        } else {
            _events.tryEmit("尚未取得通知權限，請允許通知以接收優惠提醒")
        }
    }

    private fun sortDeals(
        deals: List<DealEntity>,
        sortOrder: DealSortOrder,
        today: Long,
    ): List<DealEntity> {
        return when (sortOrder) {
            DealSortOrder.NEWEST -> deals.sortedWith(
                compareByDescending<DealEntity> { it.publishedAtMillis / 60_000L }
                    .thenByDescending { !it.imageUrl.isNullOrBlank() && (it.effectiveSalePrice != null || it.hasPriceTagPhoto || it.originalPrice != null) }
                    .thenByDescending { it.publishedAtMillis }
            )
            DealSortOrder.EXPIRING_SOON -> deals.sortedWith(
                compareBy<DealEntity> { it.isExpired(today) }
                    .thenBy { it.endDateEpochDay ?: Long.MAX_VALUE }
                    .thenByDescending { it.publishedAtMillis }
            )
            DealSortOrder.BIGGEST_DISCOUNT -> deals.sortedWith(
                compareByDescending<DealEntity> { it.effectiveDiscountAmount ?: -1 }
                    .thenByDescending { it.publishedAtMillis }
            )
            DealSortOrder.LOWEST_PRICE -> deals.sortedWith(
                compareBy<DealEntity> { it.effectiveSalePrice ?: it.originalPrice ?: Int.MAX_VALUE }
                    .thenByDescending { it.publishedAtMillis }
            )
        }
    }
}

class DealViewModelFactory(
    private val application: Application,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        val db = AppDatabase.getInstance(application)
        val repo = DealRepository(
            context = application.applicationContext,
            dealDao = db.dealDao(),
        )
        return DealViewModel(repo) as T
    }
}
