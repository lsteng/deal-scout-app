package com.example.scraper

import com.example.data.DealCategory
import com.example.data.DealEntity
import com.example.data.DealProductItem
import com.example.data.DealProductItemCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.parser.Parser
import java.io.IOException
import java.net.URI
import java.util.concurrent.TimeUnit

sealed interface ScrapeResult {
    data class Success(val deals: List<DealEntity>, val sourceSummary: String) : ScrapeResult
    data class BlockedOrDynamic(val statusCode: Int, val message: String) : ScrapeResult
    data class NetworkError(val message: String) : ScrapeResult
}

class DayBuyScraper(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build(),
) {

    companion object {
        const val HYPERMARKET_NEWS_URL = "https://www.daybuy.tw/costco/hypermarket-news/"
        const val COSTCO_DEALS_URL = "https://www.daybuy.tw/costco/"
        private const val WP_API_URL = "https://www.daybuy.tw/wp-json/wp/v2/posts?per_page=25&_embed"
        private const val RSS_NEWS_URL = "https://www.daybuy.tw/costco/hypermarket-news/feed/"
        private const val RSS_MAIN_URL = "https://www.daybuy.tw/feed/"

        private const val BROWSER_USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Mobile Safari/537.36"
    }

    suspend fun fetchAllDeals(): ScrapeResult = withContext(Dispatchers.IO) {
        val collected = LinkedHashMap<String, DealEntity>()
        var sawBlockedCode = 0
        var lastError: String? = null
        val successfulSources = mutableListOf<String>()

        // 1. Primary target: https://www.daybuy.tw/costco/hypermarket-news/
        val targets = listOf(
            HYPERMARKET_NEWS_URL to DealCategory.SIGHTINGS,
            COSTCO_DEALS_URL to DealCategory.COSTCO,
        )

        for ((url, defaultCategory) in targets) {
            when (val http = fetchRaw(url)) {
                is HttpOutcome.Ok -> {
                    val parsed = parseHtmlListing(http.body, http.finalUrl, defaultCategory)
                    if (parsed.isNotEmpty()) {
                        successfulSources.add(
                            if (defaultCategory == DealCategory.SIGHTINGS) "賣場目擊情報" else "好市多優惠"
                        )
                        parsed.forEach { collected.putIfAbsent(it.id, it) }
                    } else if (looksLikeJsChallenge(http.body)) {
                        sawBlockedCode = 403
                    }
                }
                is HttpOutcome.HttpError -> {
                    if (http.code == 403 || http.code == 503 || http.code == 429) {
                        sawBlockedCode = http.code
                    } else {
                        lastError = "HTTP ${http.code}"
                    }
                }
                is HttpOutcome.Failure -> {
                    lastError = http.message
                }
            }
        }

        // 2. Fallback: Try WordPress REST API & RSS feeds if HTML returned nothing
        if (collected.isEmpty()) {
            when (val wp = fetchRaw(WP_API_URL)) {
                is HttpOutcome.Ok -> {
                    val wpDeals = parseWordPressJson(wp.body)
                    if (wpDeals.isNotEmpty()) {
                        successfulSources.add("WordPress API")
                        wpDeals.forEach { collected.putIfAbsent(it.id, it) }
                    }
                }
                else -> Unit
            }
        }

        if (collected.isEmpty()) {
            for (feedUrl in listOf(RSS_NEWS_URL, RSS_MAIN_URL)) {
                when (val rss = fetchRaw(feedUrl)) {
                    is HttpOutcome.Ok -> {
                        val rssDeals = parseRssFeed(rss.body, feedUrl)
                        if (rssDeals.isNotEmpty()) {
                            successfulSources.add("RSS 情報源")
                            rssDeals.forEach { collected.putIfAbsent(it.id, it) }
                            break
                        }
                    }
                    else -> Unit
                }
            }
        }

        when {
            collected.isNotEmpty() -> ScrapeResult.Success(
                deals = collected.values.toList(),
                sourceSummary = successfulSources.distinct().joinToString("、"),
            )
            sawBlockedCode != 0 -> ScrapeResult.BlockedOrDynamic(
                statusCode = sawBlockedCode,
                message = "daybuy.tw 目前啟用瀏覽器安全驗證（狀態碼 $sawBlockedCode），請切換至「網頁擷取」透過內建瀏覽器載入並一鍵擷取優惠商品。",
            )
            lastError != null -> ScrapeResult.NetworkError(
                message = "無法直接連線至 daybuy.tw（$lastError），請確認網路連線，或改用「網頁擷取」與「新增目擊情報」。",
            )
            else -> ScrapeResult.BlockedOrDynamic(
                statusCode = 200,
                message = "頁面內容為動態載入或結構已變更，請使用「網頁擷取」在內建瀏覽器載入完成後一鍵擷取。",
            )
        }
    }

    suspend fun fetchSingleDealUrl(url: String): DealEntity? = withContext(Dispatchers.IO) {
        val safeUrl = sanitizeHttpUrl(url) ?: return@withContext null
        val outcome = fetchRaw(safeUrl) as? HttpOutcome.Ok ?: return@withContext null
        parseSingleArticlePage(outcome.body, outcome.finalUrl)
    }

    suspend fun enrichDealDetail(existing: DealEntity): DealEntity? = withContext(Dispatchers.IO) {
        val safeUrl = sanitizeHttpUrl(existing.sourceUrl) ?: return@withContext null
        val outcome = fetchRaw(safeUrl) as? HttpOutcome.Ok ?: return@withContext null
        val parsed = parseSingleArticlePage(outcome.body, outcome.finalUrl) ?: return@withContext null

        val mergedGallery = (existing.galleryList + parsed.galleryList).distinct().joinToString("\n")
        val mergedItemsJson = if (parsed.itemsJson.length > existing.itemsJson.length) {
            parsed.itemsJson
        } else {
            existing.itemsJson
        }
        existing.copy(
            title = if (parsed.title.length > existing.title.length) parsed.title else existing.title,
            description = if (parsed.description.length > existing.description.length) {
                parsed.description
            } else {
                existing.description
            },
            imageUrl = existing.imageUrl ?: parsed.imageUrl,
            galleryUrls = mergedGallery,
            itemsJson = mergedItemsJson,
            salePrice = existing.salePrice ?: parsed.salePrice,
            originalPrice = existing.originalPrice ?: parsed.originalPrice,
            discountAmount = existing.discountAmount ?: parsed.discountAmount,
            priceText = existing.priceText.ifBlank { parsed.priceText },
            itemCode = existing.itemCode ?: parsed.itemCode,
            storeName = if (existing.storeName == "全台好市多") parsed.storeName else existing.storeName,
            startDateEpochDay = existing.startDateEpochDay ?: parsed.startDateEpochDay,
            endDateEpochDay = existing.endDateEpochDay ?: parsed.endDateEpochDay,
            dateRangeText = existing.dateRangeText.ifBlank { parsed.dateRangeText },
            isMarkedEnded = existing.isMarkedEnded || parsed.isMarkedEnded,
            detailFetched = true,
        )
    }

    fun parseHtmlListing(
        html: String,
        baseUrl: String,
        defaultCategory: DealCategory,
    ): List<DealEntity> {
        val doc: Document = Jsoup.parse(html, baseUrl)
        val results = LinkedHashMap<String, DealEntity>()
        val now = System.currentTimeMillis()

        // Strategy A: Structured article / card containers
        val containerSelectors = listOf(
            "article",
            ".post",
            ".entry",
            ".news-item",
            ".deal-item",
            ".product-item",
            ".card",
            ".list-item",
            ".thread",
            "tbody[id^=normalthread]",
            "li.item",
            "div[class*=post-]",
            "div[class*=article]",
            "div[class*=card]",
        )

        val candidates = linkedSetOf<Element>()
        for (selector in containerSelectors) {
            doc.select(selector).forEach { el ->
                if (el.text().length in 10..2000 && el.selectFirst("a[href]") != null) {
                    candidates.add(el)
                }
            }
            if (candidates.size >= 12) break
        }

        candidates.forEachIndexed { idx, el ->
            val entity = extractDealFromElement(el, baseUrl, defaultCategory, now - idx * 1000L)
            if (entity != null) {
                results.putIfAbsent(entity.id, entity)
            }
        }

        // Strategy B: Fallback link scan for daybuy.tw costco/hypermarket links
        if (results.isEmpty()) {
            val links = doc.select("a[href]")
            var rank = 0
            for (link in links) {
                val absHref = sanitizeHttpUrl(link.absUrl("href")) ?: continue
                val titleText = (link.attr("title").ifBlank { link.text() }).trim()
                val isRelevantLink = (absHref.contains("/costco/") ||
                    absHref.contains("hypermarket") ||
                    absHref.contains("thread") ||
                    absHref.contains("deal")) &&
                    absHref.trimEnd('/') != baseUrl.trimEnd('/')
                if (!isRelevantLink || titleText.length < 6) continue

                val parentText = link.parent()?.text()?.trim().orEmpty()
                val imgUrl = extractBestImageUrl(link)
                    ?: link.parent()?.let { extractBestImageUrl(it) }
                val meta = DealTextExtractor.extract(
                    title = titleText,
                    body = parentText,
                    sourceUrl = absHref,
                    defaultCategory = defaultCategory,
                )
                val id = DealTextExtractor.stableIdFromKey(absHref)
                results.putIfAbsent(
                    id,
                    DealEntity(
                        id = id,
                        title = titleText,
                        description = parentText.ifBlank { titleText },
                        imageUrl = imgUrl,
                        galleryUrls = imgUrl.orEmpty(),
                        salePrice = meta.salePrice,
                        originalPrice = meta.originalPrice,
                        discountAmount = meta.discountAmount,
                        priceText = meta.priceText,
                        itemCode = meta.itemCode,
                        storeName = meta.storeName,
                        category = meta.category.key,
                        sourceUrl = absHref,
                        startDateEpochDay = meta.startDateEpochDay,
                        endDateEpochDay = meta.endDateEpochDay,
                        dateRangeText = meta.dateRangeText,
                        isMarkedEnded = meta.isMarkedEnded,
                        publishedAtMillis = now - (rank++ * 1000L),
                    ),
                )
            }
        }

        return results.values.toList()
    }

    private fun extractDealFromElement(
        el: Element,
        baseUrl: String,
        defaultCategory: DealCategory,
        timestampMillis: Long,
    ): DealEntity? {
        val titleEl = el.selectFirst("h1 a, h2 a, h3 a, h4 a, .entry-title a, .post-title a, .title a, a.xst")
            ?: el.selectFirst("h1, h2, h3, h4, .entry-title, .post-title, .title")
            ?: el.select("a[href]").firstOrNull { it.text().trim().length >= 6 }

        val title = titleEl?.text()?.trim()?.ifBlank { titleEl.attr("title").trim() }.orEmpty()
        if (title.length < 4) return null

        val linkEl = if (titleEl?.tagName() == "a") titleEl else titleEl?.selectFirst("a[href]")
            ?: el.selectFirst("a[href]")
        val href = sanitizeHttpUrl(linkEl?.absUrl("href").orEmpty()) ?: baseUrl

        // Skip navigation/login/tag/category utility links
        val lowerTitle = title.lowercase()
        if (lowerTitle in setOf("首頁", "登入", "註冊", "更多", "下一頁", "上一頁", "聯絡我們", "隱私權政策")) {
            return null
        }

        val imageUrls = extractAllImageUrls(el)
        val mainImage = imageUrls.firstOrNull()

        val excerpt = el.select("p, .excerpt, .entry-summary, .entry-content, .desc, .summary, .meta, time")
            .joinToString("\n") { it.text().trim() }
            .trim()
            .ifBlank {
                el.text().replace(title, "").trim()
            }
            .take(600)

        val meta = DealTextExtractor.extract(
            title = title,
            body = excerpt,
            sourceUrl = href,
            defaultCategory = defaultCategory,
        )

        val idKey = if (href != baseUrl) href else "$baseUrl#$title"
        return DealEntity(
            id = DealTextExtractor.stableIdFromKey(idKey),
            title = title,
            description = excerpt.ifBlank { "來源：daybuy.tw 賣場情報，點擊查看原文完整內容。" },
            imageUrl = mainImage,
            galleryUrls = imageUrls.joinToString("\n"),
            salePrice = meta.salePrice,
            originalPrice = meta.originalPrice,
            discountAmount = meta.discountAmount,
            priceText = meta.priceText,
            itemCode = meta.itemCode,
            storeName = meta.storeName,
            category = meta.category.key,
            sourceUrl = href,
            startDateEpochDay = meta.startDateEpochDay,
            endDateEpochDay = meta.endDateEpochDay,
            dateRangeText = meta.dateRangeText,
            isMarkedEnded = meta.isMarkedEnded,
            publishedAtMillis = timestampMillis,
        )
    }

    private fun parseSingleArticlePage(html: String, url: String): DealEntity? {
        val doc = Jsoup.parse(html, url)
        val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
        val h1Title = doc.selectFirst("h1, .entry-title, .post-title")?.text()?.trim()
        val title = (h1Title?.takeIf { it.length >= 4 } ?: ogTitle ?: doc.title())
            .substringBefore(" - daybuy")
            .substringBefore(" | daybuy")
            .trim()
        if (title.isBlank()) return null

        val contentRoot = doc.selectFirst("article, .entry-content, .post-content, main, #content, .t_f")
            ?: doc.body()

        val paragraphs = contentRoot?.select("p, li, td, .entry-content div")
            ?.map { it.text().trim() }
            ?.filter { it.length >= 4 }
            ?.distinct()
            ?.take(25)
            ?.joinToString("\n\n")
            .orEmpty()

        val ogDesc = doc.selectFirst("meta[property=og:description], meta[name=description]")
            ?.attr("content")
            ?.trim()
            .orEmpty()

        val fullDescription = when {
            paragraphs.length >= 20 -> paragraphs
            ogDesc.isNotBlank() -> ogDesc
            else -> contentRoot?.text()?.take(1000).orEmpty()
        }

        val ogImage = sanitizeHttpUrl(
            doc.selectFirst("meta[property=og:image]")?.attr("content").orEmpty()
        )
        val bodyImages = contentRoot?.let { extractAllImageUrls(it) }.orEmpty()
        val allImages = (listOfNotNull(ogImage) + bodyImages).distinct().take(12)
        val productItems = contentRoot?.let { extractProductItemsFromContent(it, url) }.orEmpty()

        val meta = DealTextExtractor.extract(
            title = title,
            body = fullDescription,
            sourceUrl = url,
            defaultCategory = if (url.contains("hypermarket-news", ignoreCase = true)) {
                DealCategory.SIGHTINGS
            } else {
                DealCategory.COSTCO
            },
        )

        return DealEntity(
            id = DealTextExtractor.stableIdFromKey(url),
            title = title,
            description = fullDescription.ifBlank { title },
            imageUrl = allImages.firstOrNull() ?: productItems.firstOrNull()?.imageUrl,
            galleryUrls = (allImages + productItems.mapNotNull { it.imageUrl }).distinct().joinToString("\n"),
            itemsJson = DealProductItemCodec.encode(productItems),
            salePrice = meta.salePrice ?: productItems.firstOrNull()?.salePrice,
            originalPrice = meta.originalPrice ?: productItems.firstOrNull()?.originalPrice,
            discountAmount = meta.discountAmount ?: productItems.firstOrNull()?.discountAmount,
            priceText = meta.priceText,
            itemCode = meta.itemCode ?: productItems.firstOrNull()?.itemCode,
            storeName = meta.storeName,
            category = meta.category.key,
            sourceUrl = url,
            startDateEpochDay = meta.startDateEpochDay,
            endDateEpochDay = meta.endDateEpochDay,
            dateRangeText = meta.dateRangeText,
            isMarkedEnded = meta.isMarkedEnded,
            publishedAtMillis = System.currentTimeMillis(),
            detailFetched = true,
        )
    }

    /**
     * Level 2 parser: Parses a deal roundup page (e.g. https://www.daybuy.tw/costco/280607/)
     * into a list of individual discounted products, extracting each product's:
     * - name (商品名稱)
     * - imageUrl (商品圖片)
     * - detailUrl (商品獨立介紹頁連結，點擊後可進入 Level 3 多型態圖文解析)
     * - price / originalPrice / discountAmount / itemCode / description
     */
    fun extractProductItemsFromContent(contentRoot: Element, sourceUrl: String): List<DealProductItem> {
        val items = LinkedHashMap<String, DealProductItem>()
        val normalizedSelfUrl = sourceUrl.trimEnd('/')

        fun resolveItemLink(container: Element): String? {
            return container.select("a[href]")
                .mapNotNull { anchor -> sanitizeHttpUrl(anchor.absUrl("href")) }
                .firstOrNull { href ->
                    val clean = href.trimEnd('/')
                    val lower = clean.lowercase()
                    clean != normalizedSelfUrl &&
                        !lower.endsWith(".jpg") &&
                        !lower.endsWith(".jpeg") &&
                        !lower.endsWith(".png") &&
                        !lower.endsWith(".webp") &&
                        !lower.contains("/tag/") &&
                        !lower.contains("/category/") &&
                        !lower.contains("facebook.com/sharer") &&
                        !lower.contains("line.me/R/msg")
                }
        }

        // Strategy 1: Linked product cards / grid items / list items / table rows / figures
        val blockSelectors = listOf(
            ".product-card",
            ".product-item",
            ".deal-item",
            ".goods-item",
            ".item-box",
            "article",
            "figure",
            "table tr",
            "li",
        )
        for (selector in blockSelectors) {
            contentRoot.select(selector).forEachIndexed { idx, block ->
                val img = extractBestImageUrl(block)
                val detailLink = resolveItemLink(block)
                val blockText = block.text().trim()
                if ((img != null || detailLink != null) && blockText.length in 4..600) {
                    val captionEl = block.selectFirst("h2, h3, h4, figcaption, .title, .name, strong, b, a[href]")
                    val rawCaption = captionEl?.text()?.trim()
                        ?.ifBlank { captionEl.attr("title").trim() }
                        ?.ifBlank { block.selectFirst("img")?.attr("alt")?.trim() }
                        ?: blockText.lineSequence().firstOrNull()?.trim().orEmpty()
                    val cleanName = rawCaption.take(90)
                    if (cleanName.length < 3 || isUtilityText(cleanName)) return@forEachIndexed
                    // Require either an image OR a specific detail link so plain nav lists are skipped
                    if (img == null && (detailLink == null || !isLikelyProductUrl(detailLink))) {
                        return@forEachIndexed
                    }

                    val cleanDesc = blockText.removePrefix(rawCaption).trim()
                        .ifBlank { blockText }
                        .take(320)
                    val meta = DealTextExtractor.extract(cleanName, cleanDesc, detailLink ?: sourceUrl)
                    val key = "${detailLink.orEmpty()}|${img.orEmpty()}|$cleanName"
                    items.putIfAbsent(
                        key,
                        DealProductItem(
                            id = DealTextExtractor.stableIdFromKey("item_${sourceUrl}_$idx$key"),
                            name = cleanName,
                            description = cleanDesc,
                            imageUrl = img,
                            detailUrl = detailLink,
                            salePrice = meta.salePrice,
                            originalPrice = meta.originalPrice,
                            discountAmount = meta.discountAmount,
                            itemCode = meta.itemCode,
                        )
                    )
                }
            }
            if (items.size >= 4) break
        }

        // Strategy 2: Direct linked product anchors wrapping an image or title (common in daybuy.tw roundups)
        if (items.size < 2) {
            contentRoot.select("a[href]").forEachIndexed { idx, anchor ->
                val href = sanitizeHttpUrl(anchor.absUrl("href")) ?: return@forEachIndexed
                if (href.trimEnd('/') == normalizedSelfUrl || !isLikelyProductUrl(href)) {
                    return@forEachIndexed
                }
                val anchorImg = extractBestImageUrl(anchor)
                    ?: anchor.parent()?.let { extractBestImageUrl(it) }
                val rawName = anchor.text().trim()
                    .ifBlank { anchor.attr("title").trim() }
                    .ifBlank { anchor.selectFirst("img")?.attr("alt")?.trim().orEmpty() }
                if (rawName.length < 4 || isUtilityText(rawName)) return@forEachIndexed

                val parentText = anchor.parent()?.text()?.trim().orEmpty()
                val desc = parentText.removePrefix(rawName).trim().ifBlank { parentText }.take(300)
                val meta = DealTextExtractor.extract(rawName, desc, href)
                items.putIfAbsent(
                    href,
                    DealProductItem(
                        id = DealTextExtractor.stableIdFromKey("link_${sourceUrl}_${idx}_$href"),
                        name = rawName.take(90),
                        description = desc,
                        imageUrl = anchorImg,
                        detailUrl = href,
                        salePrice = meta.salePrice,
                        originalPrice = meta.originalPrice,
                        discountAmount = meta.discountAmount,
                        itemCode = meta.itemCode,
                    )
                )
            }
        }

        // Strategy 3: Sequential heading + image + link + paragraph sections
        if (items.size < 2) {
            val sequenceNodes = contentRoot.select("h2, h3, h4, p, div.wp-block-image, figure")
            var currentHeading: String? = null
            var currentImage: String? = null
            var currentLink: String? = null
            val currentDescLines = mutableListOf<String>()
            var seqIndex = 0

            fun flushCurrent() {
                val heading = currentHeading?.trim().orEmpty()
                val desc = currentDescLines.joinToString("\n").trim()
                val img = currentImage
                val link = currentLink
                if ((img != null || link != null || heading.isNotBlank()) && (heading.length >= 4 || desc.length >= 8)) {
                    val name = heading.ifBlank { desc.lineSequence().firstOrNull()?.take(70).orEmpty() }
                    if (name.length >= 3 && !isUtilityText(name)) {
                        val fullDesc = desc.ifBlank { heading }.take(360)
                        val meta = DealTextExtractor.extract(name, fullDesc, link ?: sourceUrl)
                        val key = "${link.orEmpty()}|${img.orEmpty()}|$name"
                        items.putIfAbsent(
                            key,
                            DealProductItem(
                                id = DealTextExtractor.stableIdFromKey("seq_${sourceUrl}_${seqIndex++}_$key"),
                                name = name.take(90),
                                description = fullDesc,
                                imageUrl = img,
                                detailUrl = link,
                                salePrice = meta.salePrice,
                                originalPrice = meta.originalPrice,
                                discountAmount = meta.discountAmount,
                                itemCode = meta.itemCode,
                            )
                        )
                    }
                }
                currentHeading = null
                currentImage = null
                currentLink = null
                currentDescLines.clear()
            }

            for (node in sequenceNodes) {
                val tag = node.tagName().lowercase()
                val nodeImg = extractBestImageUrl(node)
                val nodeLink = resolveItemLink(node)
                val nodeText = node.text().trim()

                if (tag in setOf("h2", "h3", "h4")) {
                    if (currentHeading != null || currentImage != null) flushCurrent()
                    if (nodeText.length >= 3) currentHeading = nodeText
                    if (nodeLink != null) currentLink = nodeLink
                } else if (nodeImg != null) {
                    if (currentImage != null && (currentHeading != null || currentDescLines.isNotEmpty())) {
                        flushCurrent()
                    }
                    currentImage = nodeImg
                    if (nodeLink != null) currentLink = nodeLink
                    if (nodeText.length >= 4) {
                        if (currentHeading == null) currentHeading = nodeText.take(80)
                        else currentDescLines.add(nodeText)
                    }
                } else if (nodeText.length >= 4) {
                    if (nodeLink != null && currentLink == null) currentLink = nodeLink
                    if (currentHeading == null && currentImage == null && nodeText.length <= 75) {
                        currentHeading = nodeText
                    } else {
                        currentDescLines.add(nodeText)
                    }
                }
            }
            flushCurrent()
        }

        return items.values.take(40)
    }

    /**
     * Level 3 fetcher & parser: Fetches a specific product URL (clicked from Level 2)
     * and converts its main content into ordered multi-type ArticleBlocks for LazyColumn.
     */
    suspend fun fetchProductArticlePage(
        url: String,
        fallbackTitle: String = "",
    ): ProductPageLoadState = withContext(Dispatchers.IO) {
        val safeUrl = sanitizeHttpUrl(url)
            ?: return@withContext ProductPageLoadState.Error("商品連結格式不正確")

        when (val outcome = fetchRaw(safeUrl)) {
            is HttpOutcome.Ok -> {
                if (looksLikeJsChallenge(outcome.body)) {
                    ProductPageLoadState.NeedsBrowserFallback(
                        url = outcome.finalUrl,
                        fallbackTitle = fallbackTitle,
                        message = "此商品頁面啟用瀏覽器驗證，請點擊下方按鈕透過內建瀏覽器載入並自動轉成圖文閱讀。",
                    )
                } else {
                    val page = parseProductArticleHtml(outcome.body, outcome.finalUrl, fallbackTitle)
                    if (page.blocks.isEmpty()) {
                        ProductPageLoadState.NeedsBrowserFallback(
                            url = outcome.finalUrl,
                            fallbackTitle = fallbackTitle,
                            message = "頁面內容為動態載入，請使用內建瀏覽器載入完成後一鍵解析圖文。",
                        )
                    } else {
                        ProductPageLoadState.Success(page)
                    }
                }
            }
            is HttpOutcome.HttpError -> {
                if (outcome.code in setOf(403, 429, 503)) {
                    ProductPageLoadState.NeedsBrowserFallback(
                        url = safeUrl,
                        fallbackTitle = fallbackTitle,
                        message = "網站驗證阻擋直接存取（HTTP ${outcome.code}），可透過內建瀏覽器載入並轉成圖文清單。",
                    )
                } else {
                    ProductPageLoadState.Error("無法讀取商品頁面（HTTP ${outcome.code}）")
                }
            }
            is HttpOutcome.Failure -> {
                ProductPageLoadState.NeedsBrowserFallback(
                    url = safeUrl,
                    fallbackTitle = fallbackTitle,
                    message = "連線失敗（${outcome.message}），請確認網路或嘗試以內建瀏覽器開啟。",
                )
            }
        }
    }

    fun parseProductArticleHtml(
        html: String,
        url: String,
        fallbackTitle: String = "",
    ): ParsedProductPage {
        val doc = Jsoup.parse(html, url)
        val h1 = doc.selectFirst("h1, .entry-title, .post-title")?.text()?.trim()
        val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
        val title = (h1?.takeIf { it.length >= 3 } ?: ogTitle ?: fallbackTitle.ifBlank { doc.title() })
            .substringBefore(" - daybuy")
            .substringBefore(" | daybuy")
            .trim()

        val ogImage = sanitizeHttpUrl(doc.selectFirst("meta[property=og:image]")?.attr("content").orEmpty())
        val contentRoot = doc.selectFirst(
            "article .entry-content, .entry-content, .post-content, .article-content, .t_f, article, main, #content"
        ) ?: doc.body()

        // Strip scripts, styles, nav, comments, share widgets before walking
        val workingRoot = contentRoot?.clone()
        workingRoot?.select("script, style, nav, footer, .share, .social, .related-posts, .comments, #comments, form")?.remove()

        val blocks = mutableListOf<ArticleBlock>()
        val seenImages = mutableSetOf<String>()
        val seenTexts = mutableSetOf<String>()
        var blockIdx = 0

        fun addImageBlock(imgUrl: String, caption: String?) {
            if (seenImages.add(imgUrl)) {
                blocks.add(
                    ArticleBlock.Image(
                        id = "blk_img_${blockIdx++}",
                        imageUrl = imgUrl,
                        caption = caption?.trim()?.takeIf { it.length >= 2 },
                    )
                )
            }
        }

        fun addParagraphBlock(text: String) {
            val clean = text.trim()
            if (clean.length >= 4 && seenTexts.add(clean)) {
                blocks.add(
                    ArticleBlock.Paragraph(
                        id = "blk_p_${blockIdx++}",
                        text = clean,
                    )
                )
            }
        }

        fun walkElement(el: Element) {
            val tag = el.tagName().lowercase()
            when (tag) {
                "h2", "h3", "h4" -> {
                    val headingText = el.text().trim()
                    if (headingText.length >= 2 && seenTexts.add("H:$headingText")) {
                        val level = tag.removePrefix("h").toIntOrNull() ?: 2
                        blocks.add(
                            ArticleBlock.Heading(
                                id = "blk_h_${blockIdx++}",
                                text = headingText,
                                level = level,
                            )
                        )
                    }
                }
                "figure" -> {
                    val img = extractBestImageUrl(el)
                    val cap = el.selectFirst("figcaption")?.text()?.trim()
                    if (img != null) {
                        addImageBlock(img, cap)
                    } else if (!cap.isNullOrBlank()) {
                        addParagraphBlock(cap)
                    }
                }
                "img" -> {
                    extractBestImageUrl(el)?.let { img ->
                        val alt = el.attr("alt").trim().takeIf { it.length >= 2 && !it.equals(title, true) }
                        addImageBlock(img, alt)
                    }
                }
                "blockquote" -> {
                    val qText = el.text().trim()
                    if (qText.length >= 4 && seenTexts.add("Q:$qText")) {
                        blocks.add(
                            ArticleBlock.Quote(
                                id = "blk_q_${blockIdx++}",
                                text = qText,
                            )
                        )
                    }
                }
                "ul", "ol" -> {
                    val listItems = el.select("> li")
                        .map { it.text().trim() }
                        .filter { it.length >= 2 }
                    if (listItems.isNotEmpty()) {
                        blocks.add(
                            ArticleBlock.BulletList(
                                id = "blk_ul_${blockIdx++}",
                                items = listItems,
                            )
                        )
                    }
                }
                "table" -> {
                    val rows = el.select("tr").mapNotNull { tr ->
                        val cells = tr.select("th, td")
                            .map { it.text().trim() }
                            .filter { it.isNotBlank() }
                        cells.takeIf { it.isNotEmpty() }
                    }
                    if (rows.isNotEmpty()) {
                        blocks.add(
                            ArticleBlock.SpecTable(
                                id = "blk_tbl_${blockIdx++}",
                                rows = rows,
                            )
                        )
                    }
                    // Also capture any product images inside table cells
                    extractAllImageUrls(el).forEach { addImageBlock(it, null) }
                }
                "p" -> {
                    extractAllImageUrls(el).forEach { img ->
                        addImageBlock(img, null)
                    }
                    addParagraphBlock(el.text())
                }
                else -> {
                    // Container (div, section, article, etc.)
                    val children = el.children()
                    if (children.isEmpty()) {
                        addParagraphBlock(el.text())
                    } else {
                        val ownText = el.ownText().trim()
                        if (ownText.length >= 8) {
                            addParagraphBlock(ownText)
                        }
                        children.forEach { child -> walkElement(child) }
                    }
                }
            }
        }

        workingRoot?.children()?.forEach { walkElement(it) }

        val fullText = buildString {
            append(title).append('\n')
            blocks.forEach { blk ->
                when (blk) {
                    is ArticleBlock.Heading -> append(blk.text).append('\n')
                    is ArticleBlock.Paragraph -> append(blk.text).append('\n')
                    is ArticleBlock.BulletList -> append(blk.items.joinToString("\n")).append('\n')
                    is ArticleBlock.SpecTable -> blk.rows.forEach { append(it.joinToString(" ")).append('\n') }
                    is ArticleBlock.Quote -> append(blk.text).append('\n')
                    is ArticleBlock.Image -> blk.caption?.let { append(it).append('\n') }
                }
            }
        }

        val meta = DealTextExtractor.extract(
            title = title,
            body = fullText,
            sourceUrl = url,
            defaultCategory = DealCategory.COSTCO,
        )

        val coverImage = ogImage ?: blocks.filterIsInstance<ArticleBlock.Image>().firstOrNull()?.imageUrl

        return ParsedProductPage(
            url = url,
            title = title.ifBlank { fallbackTitle.ifBlank { "商品圖文詳情" } },
            coverImageUrl = coverImage,
            salePrice = meta.salePrice,
            originalPrice = meta.originalPrice,
            discountAmount = meta.discountAmount,
            priceText = meta.priceText,
            itemCode = meta.itemCode,
            storeName = meta.storeName,
            dateRangeText = meta.dateRangeText,
            startDateEpochDay = meta.startDateEpochDay,
            endDateEpochDay = meta.endDateEpochDay,
            isMarkedEnded = meta.isMarkedEnded,
            blocks = blocks,
        )
    }

    private fun isLikelyProductUrl(url: String): Boolean {
        val lower = url.lowercase()
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png") || lower.endsWith(".webp")) {
            return false
        }
        return (lower.contains("daybuy.tw") || lower.contains("costco.com.tw")) &&
            !lower.contains("/login") &&
            !lower.contains("/register") &&
            !lower.contains("/tag/") &&
            !lower.contains("/author/") &&
            !lower.contains("#comment")
    }

    private fun isUtilityText(text: String): Boolean {
        val lower = text.trim().lowercase()
        return lower in setOf(
            "首頁", "登入", "註冊", "更多", "上一頁", "下一頁", "分享", "留言",
            "聯絡我們", "隱私權政策", "回頂端", "搜尋", "展開", "收合",
        )
    }

    private fun parseWordPressJson(jsonBody: String): List<DealEntity> {
        return try {
            val trimmed = jsonBody.trim()
            if (!trimmed.startsWith("[")) return emptyList()
            val array = JSONArray(trimmed)
            val now = System.currentTimeMillis()
            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val link = sanitizeHttpUrl(obj.optString("link")) ?: continue
                    val rawTitle = obj.optJSONObject("title")?.optString("rendered").orEmpty()
                    val title = Jsoup.parse(rawTitle).text().trim()
                    if (title.isBlank()) continue

                    val rawContent = obj.optJSONObject("content")?.optString("rendered")
                        ?: obj.optJSONObject("excerpt")?.optString("rendered")
                        ?: ""
                    val contentDoc = Jsoup.parse(rawContent, link)
                    val description = contentDoc.text().trim().take(1000)
                    val embeddedImg = extractWpFeaturedImage(obj)
                    val contentImgs = extractAllImageUrls(contentDoc)
                    val allImgs = (listOfNotNull(embeddedImg) + contentImgs).distinct()

                    val meta = DealTextExtractor.extract(
                        title = title,
                        body = description,
                        sourceUrl = link,
                        defaultCategory = DealCategory.SIGHTINGS,
                    )

                    add(
                        DealEntity(
                            id = DealTextExtractor.stableIdFromKey(link),
                            title = title,
                            description = description.ifBlank { title },
                            imageUrl = allImgs.firstOrNull(),
                            galleryUrls = allImgs.joinToString("\n"),
                            salePrice = meta.salePrice,
                            originalPrice = meta.originalPrice,
                            discountAmount = meta.discountAmount,
                            priceText = meta.priceText,
                            itemCode = meta.itemCode,
                            storeName = meta.storeName,
                            category = meta.category.key,
                            sourceUrl = link,
                            startDateEpochDay = meta.startDateEpochDay,
                            endDateEpochDay = meta.endDateEpochDay,
                            dateRangeText = meta.dateRangeText,
                            isMarkedEnded = meta.isMarkedEnded,
                            publishedAtMillis = now - i * 1000L,
                            detailFetched = description.length > 100,
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun extractWpFeaturedImage(postObj: JSONObject): String? {
        val embedded = postObj.optJSONObject("_embedded") ?: return null
        val mediaArr = embedded.optJSONArray("wp:featuredmedia") ?: return null
        val first = mediaArr.optJSONObject(0) ?: return null
        return sanitizeHttpUrl(first.optString("source_url"))
    }

    private fun parseRssFeed(xmlBody: String, baseUrl: String): List<DealEntity> {
        return try {
            val doc = Jsoup.parse(xmlBody, baseUrl, Parser.xmlParser())
            val items = doc.select("item")
            val now = System.currentTimeMillis()
            items.mapIndexedNotNull { idx, item ->
                val title = item.selectFirst("title")?.text()?.trim().orEmpty()
                val link = sanitizeHttpUrl(item.selectFirst("link")?.text()?.trim().orEmpty())
                    ?: return@mapIndexedNotNull null
                if (title.isBlank()) return@mapIndexedNotNull null

                val rawDesc = item.selectFirst("content|encoded")?.text()
                    ?: item.selectFirst("description")?.text()
                    ?: ""
                val descDoc = Jsoup.parse(rawDesc, link)
                val description = descDoc.text().trim().take(1000)
                val mediaUrl = sanitizeHttpUrl(
                    item.selectFirst("enclosure[url]")?.attr("url")
                        ?: item.selectFirst("media|content[url]")?.attr("url")
                        ?: ""
                )
                val images = (listOfNotNull(mediaUrl) + extractAllImageUrls(descDoc)).distinct()

                val meta = DealTextExtractor.extract(
                    title = title,
                    body = description,
                    sourceUrl = link,
                    defaultCategory = DealCategory.SIGHTINGS,
                )

                DealEntity(
                    id = DealTextExtractor.stableIdFromKey(link),
                    title = title,
                    description = description.ifBlank { title },
                    imageUrl = images.firstOrNull(),
                    galleryUrls = images.joinToString("\n"),
                    salePrice = meta.salePrice,
                    originalPrice = meta.originalPrice,
                    discountAmount = meta.discountAmount,
                    priceText = meta.priceText,
                    itemCode = meta.itemCode,
                    storeName = meta.storeName,
                    category = meta.category.key,
                    sourceUrl = link,
                    startDateEpochDay = meta.startDateEpochDay,
                    endDateEpochDay = meta.endDateEpochDay,
                    dateRangeText = meta.dateRangeText,
                    isMarkedEnded = meta.isMarkedEnded,
                    publishedAtMillis = now - idx * 1000L,
                )
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun extractBestImageUrl(root: Element): String? = extractAllImageUrls(root).firstOrNull()

    private fun extractAllImageUrls(root: Element): List<String> {
        return root.select("img")
            .mapNotNull { img ->
                val candidates = listOf(
                    img.absUrl("data-original"),
                    img.absUrl("data-lazy-src"),
                    img.absUrl("data-src"),
                    img.absUrl("src"),
                    img.attr("data-src"),
                    img.attr("src"),
                )
                candidates.firstNotNullOfOrNull { sanitizeHttpUrl(it) }
            }
            .filter { url ->
                val lower = url.lowercase()
                !lower.contains("avatar") &&
                    !lower.contains("emoji") &&
                    !lower.contains("gravatar") &&
                    !lower.contains("logo") &&
                    !lower.endsWith(".svg") &&
                    !lower.startsWith("data:")
            }
            .distinct()
    }

    private fun looksLikeJsChallenge(html: String): Boolean {
        val lower = html.lowercase()
        return lower.contains("cf-browser-verification") ||
            lower.contains("just a moment") ||
            lower.contains("cloudflare") && lower.contains("challenge") ||
            lower.contains("enable javascript")
    }

    private fun fetchRaw(url: String): HttpOutcome {
        return try {
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", BROWSER_USER_AGENT)
                .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,application/json;q=0.8,*/*;q=0.7")
                .header("Accept-Language", "zh-TW,zh;q=0.9,en-US;q=0.8,en;q=0.7")
                .header("Referer", "https://www.daybuy.tw/")
                .build()

            client.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (response.isSuccessful) {
                    HttpOutcome.Ok(body = body, finalUrl = response.request.url.toString())
                } else {
                    HttpOutcome.HttpError(code = response.code)
                }
            }
        } catch (e: IOException) {
            HttpOutcome.Failure(e.localizedMessage ?: "網路連線逾時")
        } catch (e: Exception) {
            HttpOutcome.Failure(e.localizedMessage ?: "未知錯誤")
        }
    }

    private sealed interface HttpOutcome {
        data class Ok(val body: String, val finalUrl: String) : HttpOutcome
        data class HttpError(val code: Int) : HttpOutcome
        data class Failure(val message: String) : HttpOutcome
    }
}

fun sanitizeHttpUrl(raw: String?): String? {
    if (raw.isNullOrBlank()) return null
    val trimmed = raw.trim()
    val normalized = when {
        trimmed.startsWith("//") -> "https:$trimmed"
        else -> trimmed
    }
    return try {
        val uri = URI(normalized)
        val scheme = uri.scheme?.lowercase()
        if ((scheme == "https" || scheme == "http") && !uri.host.isNullOrBlank()) {
            normalized
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }
}
