package com.example.scraper

import com.example.data.DealCategory
import com.example.data.DealEntity
import com.example.data.PriceHistoryCodec
import com.example.data.PriceHistoryEntry
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import java.net.URI
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class SyncProgress(
    val stage: String,
    val current: Int = 0,
    val total: Int = 0,
) {
    val fraction: Float?
        get() = if (total > 0) (current.toFloat() / total.toFloat()).coerceIn(0f, 1f) else null
}

data class RoundupArticleCandidate(
    val url: String,
    val title: String,
    val defaultCategory: DealCategory,
    val publishedAtMillis: Long,
    val listingDateRangeText: String = "",
    val listingStartDay: Long? = null,
    val listingEndDay: Long? = null,
    val listingIsMarkedEnded: Boolean = false,
)

data class ProductLinkCandidate(
    val productUrl: String,
    val linkTitle: String,
    val itemCode: String?,
    val previewImageUrl: String?,
    val priceTagImageUrl: String? = null,
    val inlineSalePrice: Int?,
    val inlineOriginalPrice: Int?,
    val inlineDiscountAmount: Int?,
    val sourceArticleUrl: String,
    val sourceArticleTitle: String,
    val inheritedCategory: DealCategory,
    val inheritedStoreName: String,
    val inheritedStartDay: Long?,
    val inheritedEndDay: Long?,
    val inheritedDateRangeText: String,
    val inheritedIsMarkedEnded: Boolean,
    val inheritedPublishedAtMillis: Long,
    val hasItemCodeInLink: Boolean,
)

data class ArticleProductExtractionResult(
    val productLinks: List<ProductLinkCandidate>,
    val standaloneProduct: DealEntity? = null,
)

/**
 * Pure Jsoup parsing utilities for the 3-tier daybuy.tw pipeline:
 * - Tier 2: Extracting product links (daybuy.tw/costco/<id>/, #貨號) from roundup articles
 *   without being tripped up by layout classes like `has-sidebar` or `comments-open`.
 * - Tier 3: Extracting real product photos (og:image / lazy-loaded / srcset / relative URLs),
 *   clean product names, and structured product metadata (商品訊息, 售價/特價/原價/現折/貨號/更新時間).
 */
object DayBuyProductParser {

    // Only remove true chrome/noise widgets (never strip layout wrappers or card headers!)
    private const val CHROME_NOISE_SELECTORS =
        "script, style, noscript, iframe, nav, footer, aside, " +
            "#masthead, .site-header, header.site-header, .site-footer, #colophon, " +
            ".site-navigation, .main-navigation, .top-menu, .footer-menu, " +
            "#sidebar, .sidebar, .widget-area, .widget, .widget_search, " +
            ".search-form, .elementor-widget-search-form, .elementor-search-form, " +
            ".yarpp-related, .jp-relatedposts, .related-posts, " +
            "#comments, .comments, .comments-area, .comment-list, #respond, .comment-respond, " +
            ".post-navigation, .nav-links, .pagination, .breadcrumb, .breadcrumbs, " +
            ".sharedaddy, .addtoany_share_save_container, form"

    // Exact class/id tokens (NOT substrings!) that indicate a non-content widget ancestor
    private val noiseTokens = setOf(
        "sidebar", "widget", "widget-area", "site-header", "site-footer",
        "main-navigation", "site-navigation", "top-menu", "footer-menu",
        "yarpp-related", "jp-relatedposts", "related-posts",
        "comments", "comments-area", "comment-list", "respond", "comment-respond",
        "post-navigation", "nav-links", "pagination", "breadcrumb", "breadcrumbs",
    )

    // Strict priority list for main heading (evaluated sequentially so header ticker .entry-title never beats real <h1>)
    private val orderedTitleSelectors = listOf(
        "#div_left h1",
        "h1.elementor-heading-title",
        "h1.entry-title",
        "h1.post-title",
        "article h1",
        "main h1",
        "h1",
    )

    // Strict priority list (evaluated sequentially, NOT via single comma-joined selectFirst!)
    private val orderedContentSelectors = listOf(
        "#div_left",
        "article .entry-content",
        ".entry-content",
        ".post-content",
        ".article-content",
        ".single-content",
        "div[itemprop=articleBody]",
        ".entry-body",
        ".post-body",
        ".t_f",
        "article",
        "main",
        "#primary",
        "#content",
    )

    private val titleSuffixRegex = Regex(
        """\s*(?:[-–|｜]\s*(?:daybuy|今購百科|好市多商品經驗老實說|好市多|Costco).*)$""",
        RegexOption.IGNORE_CASE,
    )

    private val roundupKeywords = listOf(
        "現場優惠情報",
        "優惠情報",
        "特價情報",
        "目擊情報",
        "賣場情報",
        "優惠整理",
        "優惠總整理",
        "特價整理",
        "優惠商品整理",
        "本週優惠",
        "本期優惠",
        "最新優惠",
        "會員護照",
        "會員皮夾",
        "現場特價情報",
        "賣場優惠目擊",
        "新商品週報",
        "商品週報",
    )

    private val dateNewsTitleRegex = Regex(
        """202\d[/.\-年]\d{1,2}[/.\-月]\d{1,2}"""
    )

    private val siteBrandTitles = setOf(
        "daybuy", "daybuy.tw", "今購百科", "好市多商品經驗老實說",
        "daybuy 今購百科", "賣場優惠目擊情報", "好市多優惠", "costco好市多",
    )

    private val utilityTitles = setOf(
        "首頁", "登入", "註冊", "更多", "上一頁", "下一頁", "上篇", "下篇",
        "上一篇", "下一篇", "分享", "留言", "聯絡我們", "隱私權政策",
        "回頂端", "搜尋", "展開", "收合", "看更多", "閱讀更多", "繼續閱讀",
        "詳細內容", "詳情", "看詳情", "查看詳情", "連結", "商品連結", "點此查看",
        "賣場優惠目擊情報", "好市多優惠",
    )

    fun isRoundupArticleTitle(title: String): Boolean {
        val clean = title.trim()
        if (clean.isBlank()) return false
        if (roundupKeywords.any { clean.contains(it, ignoreCase = true) }) return true
        // Date-stamped roundup headlines like "Costco好市多 2026/12/12(六) ..." without a specific product code
        if (dateNewsTitleRegex.containsMatchIn(clean) &&
            (clean.contains("好市多") || clean.contains("Costco", ignoreCase = true) || clean.contains("賣場")) &&
            (clean.contains("情報") || clean.contains("優惠") || clean.contains("特價") || clean.contains("目擊") || clean.contains("現場"))
        ) {
            return true
        }
        return false
    }

    fun isSiteBrandTitle(title: String): Boolean {
        val lower = cleanTitle(title).lowercase()
        return lower.length < 3 || lower in siteBrandTitles
    }

    fun resolveHttpUrl(raw: String?, baseUrl: String): String? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (trimmed.startsWith("data:", ignoreCase = true) ||
            trimmed.startsWith("javascript:", ignoreCase = true) ||
            trimmed.startsWith("mailto:", ignoreCase = true) ||
            trimmed.startsWith("#")
        ) {
            return null
        }
        val direct = sanitizeHttpUrl(trimmed)
        if (direct != null) return direct
        return try {
            val resolved = URI(baseUrl).resolve(trimmed).toString()
            sanitizeHttpUrl(resolved)
        } catch (_: Exception) {
            null
        }
    }

    fun parseSrcSetBestUrl(srcset: String?, baseUrl: String): String? {
        if (srcset.isNullOrBlank()) return null
        var bestUrl: String? = null
        var bestScore = -1.0

        srcset.split(",").forEach { entry ->
            val parts = entry.trim().split(Regex("""\s+""")).filter { it.isNotBlank() }
            if (parts.isEmpty()) return@forEach
            val candidateUrl = resolveHttpUrl(parts[0], baseUrl) ?: return@forEach
            if (isNonProductImage(candidateUrl)) return@forEach

            val descriptor = parts.getOrNull(1)?.lowercase().orEmpty()
            val score = when {
                descriptor.endsWith("w") -> descriptor.removeSuffix("w").toDoubleOrNull() ?: 100.0
                descriptor.endsWith("x") -> (descriptor.removeSuffix("x").toDoubleOrNull() ?: 1.0) * 1000.0
                else -> 500.0
            }
            if (score > bestScore) {
                bestScore = score
                bestUrl = candidateUrl
            }
        }
        return bestUrl
    }

    fun isNonProductImage(url: String): Boolean {
        val lower = url.lowercase()
        return lower.startsWith("data:") ||
            lower.endsWith(".svg") ||
            lower.endsWith(".ico") ||
            lower.contains("avatar") ||
            lower.contains("gravatar") ||
            lower.contains("emoji") ||
            lower.contains("/logo") ||
            lower.contains("logo.") ||
            lower.contains("logo-") ||
            lower.contains("logo_") ||
            lower.contains("site-icon") ||
            lower.contains("favicon") ||
            lower.contains("sprite") ||
            lower.contains("spacer") ||
            lower.contains("blank.gif") ||
            lower.contains("pixel") ||
            lower.contains("1x1") ||
            lower.contains("facebook.com/tr") ||
            lower.contains("doubleclick.net") ||
            lower.contains("googlesyndication")
    }

    /**
     * Filters out roundup cover collages, promo banners (Telegram/LINE QR), and UI icons so they
     * are never mistaken for an individual product's warehouse price-tag photo.
     */
    fun isCoverOrPromoImage(url: String): Boolean {
        if (isNonProductImage(url)) return true
        val lower = url.lowercase()
        return lower.contains("_cover") ||
            lower.contains("-cover") ||
            lower.contains("/cover") ||
            lower.contains("cover_") ||
            lower.contains("cover.") ||
            lower.contains("banner") ||
            lower.contains("telegram") ||
            lower.contains("qrcode") ||
            lower.contains("qr_code") ||
            lower.contains("line_oa") ||
            lower.contains("050453jggegcmeweewmvbc")
    }

    private fun extractImageUrlFromSingleImg(img: Element, baseUrl: String): String? {
        val w = img.attr("width").toIntOrNull()
        val h = img.attr("height").toIntOrNull()
        if (w != null && h != null && w in 1..48 && h in 1..48) return null
        val candidates = listOfNotNull(
            resolveHttpUrl(img.attr("data-original"), baseUrl),
            resolveHttpUrl(img.attr("data-lazy-src"), baseUrl),
            resolveHttpUrl(img.attr("data-src"), baseUrl),
            parseSrcSetBestUrl(img.attr("data-srcset"), baseUrl),
            parseSrcSetBestUrl(img.attr("data-lazy-srcset"), baseUrl),
            parseSrcSetBestUrl(img.attr("srcset"), baseUrl),
            resolveHttpUrl(img.attr("src"), baseUrl),
        )
        return candidates.firstOrNull { !isNonProductImage(it) }
    }

    fun extractOgImage(doc: Document, baseUrl: String): String? {
        val metaSelectors = listOf(
            "meta[property=og:image]",
            "meta[property=og:image:secure_url]",
            "meta[name=og:image]",
            "meta[name=twitter:image]",
            "meta[name=twitter:image:src]",
            "link[rel=image_src]",
        )
        for (selector in metaSelectors) {
            val el = doc.selectFirst(selector) ?: continue
            val raw = el.attr("content").ifBlank { el.attr("href") }
            val resolved = resolveHttpUrl(raw, baseUrl) ?: continue
            if (!isNonProductImage(resolved)) {
                return resolved
            }
        }
        return null
    }

    fun extractAllImageUrls(root: Element, baseUrl: String): List<String> {
        return root.select("img")
            .mapNotNull { img ->
                val w = img.attr("width").toIntOrNull()
                val h = img.attr("height").toIntOrNull()
                if (w != null && h != null && w in 1..48 && h in 1..48) {
                    return@mapNotNull null
                }

                val candidates = listOfNotNull(
                    resolveHttpUrl(img.attr("data-original"), baseUrl),
                    resolveHttpUrl(img.attr("data-lazy-src"), baseUrl),
                    resolveHttpUrl(img.attr("data-src"), baseUrl),
                    parseSrcSetBestUrl(img.attr("data-srcset"), baseUrl),
                    parseSrcSetBestUrl(img.attr("data-lazy-srcset"), baseUrl),
                    parseSrcSetBestUrl(img.attr("srcset"), baseUrl),
                    resolveHttpUrl(img.attr("src"), baseUrl),
                )
                candidates.firstOrNull { !isNonProductImage(it) }
            }
            .distinct()
    }

    fun extractBestImageUrl(root: Element, baseUrl: String): String? =
        extractAllImageUrls(root, baseUrl).firstOrNull()

    fun cleanTitle(raw: String): String {
        return raw.replace(titleSuffixRegex, "")
            .replace(Regex("""\s+"""), " ")
            .trim()
    }

    fun extractArticlePublishedMillis(doc: Document, fallbackMillis: Long): Long {
        val isoCandidates = listOfNotNull(
            doc.selectFirst("meta[property=article:modified_time]")?.attr("content"),
            doc.selectFirst("meta[property=article:published_time]")?.attr("content"),
            doc.selectFirst("meta[name=pubdate]")?.attr("content"),
            doc.selectFirst("time[datetime]")?.attr("datetime"),
        ).map { it.trim() }.filter { it.isNotBlank() }

        for (raw in isoCandidates) {
            parseIsoDateTimeMillis(raw)?.let { return it }
        }
        return fallbackMillis
    }

    private fun parseIsoDateTimeMillis(raw: String): Long? {
        val normalized = raw.trim()
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ssXXX",
            "yyyy-MM-dd'T'HH:mm:ss'Z'",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd",
            "yyyy/MM/dd",
        )
        for (pattern in patterns) {
            try {
                val fmt = SimpleDateFormat(pattern, Locale.US).apply {
                    timeZone = TimeZone.getTimeZone("Asia/Taipei")
                }
                val parsed = fmt.parse(normalized)
                if (parsed != null) return parsed.time
            } catch (_: Exception) {
                // try next pattern
            }
        }
        return null
    }

    fun extractPrimaryTitle(doc: Document): String? {
        for (selector in orderedTitleSelectors) {
            val text = doc.selectFirst(selector)?.text()?.trim().orEmpty()
            if (text.length >= 3 && !isSiteBrandTitle(text)) {
                return text
            }
        }
        return null
    }

    fun selectBestContentContainer(doc: Document): Element? {
        // 1. Explicit daybuy.tw Elementor main post column (#div_left)
        val divLeft = doc.selectFirst("#div_left")
        if (divLeft != null && divLeft.text().length >= 30) {
            return divLeft
        }
        // 2. If page has a real <h1>, prefer its enclosing article/content container over earlier header ticker cards
        val h1 = doc.selectFirst("h1")
        if (h1 != null) {
            val h1Article = h1.closest("article")
            val h1EntryContent = h1Article?.selectFirst(".entry-content, .post-content, .article-content")
            if (h1EntryContent != null && h1EntryContent.text().length >= 30) {
                return h1EntryContent
            }
            if (h1Article != null && h1Article.text().length >= 30) {
                return h1Article
            }
            val h1Col = h1.closest(".elementor-column")
            if (h1Col != null && h1Col.text().length >= 60) {
                return h1Col
            }
        }
        // 3. Fallback through ordered selectors, picking the richest matching element per selector
        for (selector in orderedContentSelectors) {
            val matches = doc.select(selector)
            val best = matches
                .filter { it.text().length >= 30 }
                .maxByOrNull { it.text().length }
            if (best != null) {
                return best
            }
        }
        return doc.body()
    }

    private fun isInsideNoiseWidget(anchor: Element, rootBoundary: Element): Boolean {
        var cur = anchor.parent()
        while (cur != null && cur !== rootBoundary) {
            val tag = cur.tagName().lowercase()
            if (tag == "nav" || tag == "footer" || tag == "aside") return true
            val idLower = cur.id().trim().lowercase()
            if (idLower in noiseTokens) return true
            val classes = cur.className().lowercase().split(Regex("""\s+"""))
            if (classes.any { it in noiseTokens }) return true
            cur = cur.parent()
        }
        return false
    }

    /**
     * Tier 2 parser: Given a roundup/sightings article page (e.g. https://www.daybuy.tw/costco/288747/),
     * extracts all linked individual product pages (`daybuy.tw/costco/<id>/`), capturing `#貨號`
     * and any inline discount/price hints while excluding navigation, category, tag, self, and other roundup links.
     */
    fun extractProductLinksFromArticleHtml(
        html: String,
        articleUrl: String,
        articleCandidate: RoundupArticleCandidate,
        nowMillis: Long = System.currentTimeMillis(),
    ): ArticleProductExtractionResult {
        val doc = Jsoup.parse(html, articleUrl)
        val normalizedArticleUrl = DealTextExtractor.normalizeDayBuyUrl(articleUrl)
        val selfPostId = DealTextExtractor.extractDayBuyCostcoPostId(articleUrl)

        val h1Title = extractPrimaryTitle(doc)
        val ogTitle = doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim()
        val articleTitle = cleanTitle(
            h1Title?.takeIf { !isSiteBrandTitle(it) }
                ?: ogTitle?.takeIf { !isSiteBrandTitle(it) }
                ?: articleCandidate.title
        )

        val primaryContainer = selectBestContentContainer(doc)
        val primaryCleaned = primaryContainer?.clone()?.apply {
            select(CHROME_NOISE_SELECTORS).remove()
        }

        val articleText = (primaryCleaned ?: doc.body())?.text().orEmpty()
        val articleMeta = DealTextExtractor.extract(
            title = articleTitle,
            body = articleText.take(2500),
            sourceUrl = articleUrl,
            defaultCategory = articleCandidate.defaultCategory,
            referenceNowMillis = nowMillis,
        )

        val publishedMillis = extractArticlePublishedMillis(doc, articleCandidate.publishedAtMillis)
        val inheritedStartDay = articleMeta.startDateEpochDay ?: articleCandidate.listingStartDay
        val inheritedEndDay = articleMeta.endDateEpochDay ?: articleCandidate.listingEndDay
        val inheritedDateRange = articleMeta.dateRangeText.ifBlank { articleCandidate.listingDateRangeText }
        val inheritedMarkedEnded = articleMeta.isMarkedEnded || articleCandidate.listingIsMarkedEnded

        /**
         * Reliably pairs a product link inside a sightings roundup article (e.g. daybuy.tw/costco/290420/)
         * with its own warehouse price-tag photo.
         *
         * Verified live on daybuy.tw sightings articles (290420, 288070):
         * Each item follows `<p><img src="...LINE_ALBUM_...jpg"></p>` (or bare `<img>`, occasionally
         * separated by 1-2 empty `<p></p>` / ad `<div></div>` spacers) immediately followed by
         * `<p><a href="https://www.daybuy.tw/costco/<id>/">商品名 #貨號</a></p>`.
         *
         * Safety guarantees against mis-pairing:
         * 1. Never pairs cover collages, banners, logos, or Telegram promo images.
         * 2. Stops immediately upon hitting another product link, heading (h1-h4), table, hr,
         *    or prose paragraph (text >= 35 chars) so a product without a photo never steals a
         *    neighbor's photo.
         * 3. Each image URL can only be assigned once (`assignedUrls`).
         * 4. Returns null whenever association is ambiguous.
         */
        fun findReliablePriceTagImage(
            anchor: Element,
            container: Element,
            selfProductPostId: String,
            assignedUrls: MutableSet<String>,
        ): String? {
            // 1. Find the outermost single-product block enclosing this anchor inside `container`
            var block: Element = anchor
            while (block.parent() != null && block.parent() !== container) {
                val parent = block.parent() ?: break
                val parentTag = parent.tagName().lowercase()
                if (parentTag !in setOf("p", "li", "figure", "tr", "div", "span", "strong", "b", "em", "h2", "h3", "h4")) {
                    break
                }
                val distinctProductIdsInParent = parent.select("a[href]")
                    .mapNotNull { a -> resolveHttpUrl(a.attr("href"), articleUrl) }
                    .mapNotNull { href -> DealTextExtractor.extractDayBuyCostcoPostId(href) }
                    .filter { it != selfPostId }
                    .distinct()
                if (distinctProductIdsInParent.size > 1) break
                if (distinctProductIdsInParent.size == 1 && distinctProductIdsInParent[0] != selfProductPostId) break
                block = parent
                if (parentTag in setOf("p", "li", "figure", "tr")) break
            }

            // Rule A: Single-product block itself contains the photo (e.g. <figure><img><figcaption><a>...</a></figcaption></figure>)
            val inlineBlockImgs = extractAllImageUrls(block, articleUrl)
                .filter { !isCoverOrPromoImage(it) && it !in assignedUrls }
            if (inlineBlockImgs.size == 1) {
                val chosen = inlineBlockImgs.first()
                assignedUrls.add(chosen)
                return chosen
            }

            // Rule B: Immediately preceding sibling image block (skipping up to 3 empty spacer/ad nodes)
            var prev = block.previousElementSibling()
            var emptySkips = 0
            while (prev != null && emptySkips <= 3) {
                val tag = prev.tagName().lowercase()
                if (tag in setOf("h1", "h2", "h3", "h4", "table", "hr", "section", "nav", "header", "footer")) {
                    return null
                }
                // Stop if this sibling belongs to another product link
                val hasOtherProductLink = prev.select("a[href]").any { a ->
                    val href = resolveHttpUrl(a.attr("href"), articleUrl) ?: return@any false
                    val pid = DealTextExtractor.extractDayBuyCostcoPostId(href) ?: return@any false
                    pid != selfPostId && pid != selfProductPostId
                }
                if (hasOtherProductLink) return null

                val siblingImgs = if (tag == "img") {
                    listOfNotNull(extractImageUrlFromSingleImg(prev, articleUrl))
                } else {
                    extractAllImageUrls(prev, articleUrl)
                }

                if (siblingImgs.isNotEmpty()) {
                    // Reject image blocks mixed with long prose/promo text
                    if (prev.text().trim().length >= 35) return null
                    // Take the image closest to the product link; do not skip past cover/already-assigned images
                    val candidateImg = siblingImgs.last()
                    if (!isCoverOrPromoImage(candidateImg) && candidateImg !in assignedUrls) {
                        assignedUrls.add(candidateImg)
                        return candidateImg
                    }
                    return null
                }

                // No image in this sibling: allow skipping empty spacers / empty ad divs, stop on real text
                val prevText = prev.text().trim()
                if (prevText.isEmpty()) {
                    emptySkips++
                    prev = prev.previousElementSibling()
                } else {
                    return null
                }
            }
            return null
        }

        fun scanContainerForLinks(container: Element?): List<ProductLinkCandidate> {
            if (container == null) return emptyList()
            val byProductUrl = LinkedHashMap<String, ProductLinkCandidate>()
            val assignedPriceTagUrls = mutableSetOf<String>()

            container.select("a[href]").forEach { anchor ->
                if (isInsideNoiseWidget(anchor, container)) return@forEach

                val resolvedHref = resolveHttpUrl(anchor.attr("href"), articleUrl) ?: return@forEach
                val postId = DealTextExtractor.extractDayBuyCostcoPostId(resolvedHref) ?: return@forEach
                val normalizedHref = DealTextExtractor.normalizeDayBuyUrl(resolvedHref)

                // Exclude self-link (same roundup article)
                if (normalizedHref == normalizedArticleUrl || (selfPostId != null && postId == selfPostId)) {
                    return@forEach
                }

                val anchorImg = extractBestImageUrl(anchor, articleUrl)
                val rawAnchorText = anchor.text().trim()
                    .ifBlank { anchor.attr("title").trim() }
                    .ifBlank { anchor.selectFirst("img")?.attr("alt")?.trim().orEmpty() }
                    .ifBlank { anchor.selectFirst("img")?.attr("title")?.trim().orEmpty() }

                val rowContainer = anchor.closest("li, tr, figure, p, article, .card, .item, .product-item, .deal-item")
                    ?: anchor.parent()
                val containerText = rowContainer?.text()?.trim().orEmpty()

                val rawTitle = when {
                    rawAnchorText.length >= 3 && !isUtilityText(rawAnchorText) -> rawAnchorText
                    containerText.length in 3..260 -> {
                        containerText.replace(rawAnchorText, "").trim()
                            .lineSequence().firstOrNull()?.trim().orEmpty()
                            .ifBlank { containerText.take(100) }
                    }
                    else -> rawAnchorText
                }
                val linkTitle = cleanTitle(rawTitle)

                // Skip navigation utility links and links pointing to OTHER roundup/news articles
                if (linkTitle.length < 3 || isUtilityText(linkTitle) || isRoundupArticleTitle(linkTitle)) {
                    return@forEach
                }

                val shortContext = if (containerText.length <= 280) containerText else rawAnchorText
                val itemCode = DealTextExtractor.extractItemCode(rawAnchorText)
                    ?: DealTextExtractor.extractItemCode(shortContext)
                val hasItemCode = itemCode != null

                val inlineMeta = DealTextExtractor.extract(
                    title = linkTitle,
                    body = shortContext,
                    sourceUrl = normalizedHref,
                    defaultCategory = articleMeta.category,
                    referenceNowMillis = nowMillis,
                )
                val previewImg = anchorImg
                    ?: rowContainer?.takeIf { it.select("a[href]").size <= 3 }
                        ?.let { extractBestImageUrl(it, articleUrl) }

                val pairedPriceTagImg = findReliablePriceTagImage(
                    anchor = anchor,
                    container = container,
                    selfProductPostId = postId,
                    assignedUrls = assignedPriceTagUrls,
                )

                val candidate = ProductLinkCandidate(
                    productUrl = normalizedHref,
                    linkTitle = linkTitle.take(120),
                    itemCode = itemCode,
                    previewImageUrl = previewImg,
                    priceTagImageUrl = pairedPriceTagImg,
                    inlineSalePrice = inlineMeta.salePrice,
                    inlineOriginalPrice = inlineMeta.originalPrice,
                    inlineDiscountAmount = inlineMeta.discountAmount,
                    sourceArticleUrl = normalizedArticleUrl,
                    sourceArticleTitle = articleTitle,
                    inheritedCategory = articleMeta.category,
                    inheritedStoreName = articleMeta.storeName,
                    inheritedStartDay = inheritedStartDay,
                    inheritedEndDay = inheritedEndDay,
                    inheritedDateRangeText = inheritedDateRange,
                    inheritedIsMarkedEnded = inheritedMarkedEnded,
                    inheritedPublishedAtMillis = publishedMillis,
                    hasItemCodeInLink = hasItemCode,
                )

                val existing = byProductUrl[normalizedHref]
                if (existing == null) {
                    byProductUrl[normalizedHref] = candidate
                } else {
                    byProductUrl[normalizedHref] = existing.copy(
                        linkTitle = if (candidate.linkTitle.length > existing.linkTitle.length) candidate.linkTitle else existing.linkTitle,
                        itemCode = existing.itemCode ?: candidate.itemCode,
                        previewImageUrl = existing.previewImageUrl ?: candidate.previewImageUrl,
                        priceTagImageUrl = existing.priceTagImageUrl ?: candidate.priceTagImageUrl,
                        inlineSalePrice = existing.inlineSalePrice ?: candidate.inlineSalePrice,
                        inlineOriginalPrice = existing.inlineOriginalPrice ?: candidate.inlineOriginalPrice,
                        inlineDiscountAmount = existing.inlineDiscountAmount ?: candidate.inlineDiscountAmount,
                        hasItemCodeInLink = existing.hasItemCodeInLink || candidate.hasItemCodeInLink,
                    )
                }
            }

            return byProductUrl.values.sortedByDescending { it.hasItemCodeInLink }
        }

        // First scan the primary article content container
        var prioritizedLinks = scanContainerForLinks(primaryCleaned)

        // Fallback: if the narrower container missed the product list (e.g. rendered in a sibling section),
        // scan the cleaned full body (still stripping header/nav/footer/sidebar/comments/related-posts).
        if (prioritizedLinks.size < 2) {
            val cleanedBody = doc.body()?.clone()?.apply {
                select(CHROME_NOISE_SELECTORS).remove()
            }
            val bodyLinks = scanContainerForLinks(cleanedBody)
            if (bodyLinks.size > prioritizedLinks.size) {
                prioritizedLinks = bodyLinks
            }
        }

        // ONLY treat the page itself as a standalone product if:
        // 1) It has NO outbound product links, AND
        // 2) Its title is NOT a roundup/news article title!
        val standaloneProduct = if (prioritizedLinks.isEmpty() && !isRoundupArticleTitle(articleTitle)) {
            val selfCandidate = ProductLinkCandidate(
                productUrl = normalizedArticleUrl,
                linkTitle = articleTitle,
                itemCode = articleMeta.itemCode,
                previewImageUrl = extractOgImage(doc, articleUrl),
                inlineSalePrice = null,
                inlineOriginalPrice = null,
                inlineDiscountAmount = null,
                sourceArticleUrl = normalizedArticleUrl,
                sourceArticleTitle = articleTitle,
                inheritedCategory = articleMeta.category,
                inheritedStoreName = articleMeta.storeName,
                inheritedStartDay = inheritedStartDay,
                inheritedEndDay = inheritedEndDay,
                inheritedDateRangeText = inheritedDateRange,
                inheritedIsMarkedEnded = inheritedMarkedEnded,
                inheritedPublishedAtMillis = publishedMillis,
                hasItemCodeInLink = articleMeta.itemCode != null,
            )
            parseProductPageAsDealEntity(
                html = html,
                finalUrl = normalizedArticleUrl,
                candidate = selfCandidate,
                nowMillis = nowMillis,
            )?.takeIf { it.hasVisualOrPriceData() }
        } else {
            null
        }

        return ArticleProductExtractionResult(
            productLinks = prioritizedLinks,
            standaloneProduct = standaloneProduct,
        )
    }

    /**
     * Deduplicates product candidates across multiple roundup articles by itemCode or normalized product URL,
     * keeping the latest article's dates & metadata while preserving non-null fields.
     */
    fun deduplicateProductCandidates(
        candidates: List<ProductLinkCandidate>,
        maxProducts: Int,
    ): List<ProductLinkCandidate> {
        val byKey = LinkedHashMap<String, ProductLinkCandidate>()
        val keyByUrl = HashMap<String, String>()
        val keyByCode = HashMap<String, String>()

        for (candidate in candidates) {
            val normUrl = DealTextExtractor.normalizeDayBuyUrl(candidate.productUrl)
            val cleanCode = candidate.itemCode?.trim()?.takeIf { it.length >= 4 }
            val existingKey = (cleanCode?.let { keyByCode[it] }) ?: keyByUrl[normUrl]
            val canonicalKey = existingKey ?: DealTextExtractor.canonicalProductId(cleanCode, normUrl)

            val prev = byKey[canonicalKey]
            if (prev == null) {
                if (byKey.size >= maxProducts) continue
                byKey[canonicalKey] = candidate
                keyByUrl[normUrl] = canonicalKey
                if (cleanCode != null) keyByCode[cleanCode] = canonicalKey
            } else {
                val newer = if (candidate.inheritedPublishedAtMillis > prev.inheritedPublishedAtMillis) {
                    candidate
                } else {
                    prev
                }
                val older = if (newer === candidate) prev else candidate
                byKey[canonicalKey] = newer.copy(
                    linkTitle = if (newer.linkTitle.length >= older.linkTitle.length) newer.linkTitle else older.linkTitle,
                    itemCode = newer.itemCode ?: older.itemCode,
                    previewImageUrl = newer.previewImageUrl ?: older.previewImageUrl,
                    priceTagImageUrl = newer.priceTagImageUrl ?: older.priceTagImageUrl,
                    inlineSalePrice = newer.inlineSalePrice ?: older.inlineSalePrice,
                    inlineOriginalPrice = newer.inlineOriginalPrice ?: older.inlineOriginalPrice,
                    inlineDiscountAmount = newer.inlineDiscountAmount ?: older.inlineDiscountAmount,
                    inheritedStartDay = newer.inheritedStartDay ?: older.inheritedStartDay,
                    inheritedEndDay = newer.inheritedEndDay ?: older.inheritedEndDay,
                    inheritedDateRangeText = newer.inheritedDateRangeText.ifBlank { older.inheritedDateRangeText },
                    hasItemCodeInLink = newer.hasItemCodeInLink || older.hasItemCodeInLink,
                )
                keyByUrl[normUrl] = canonicalKey
                if (cleanCode != null) keyByCode[cleanCode] = canonicalKey
            }
        }

        return byKey.values.toList()
    }

    /**
     * Tier 3 parser: Parses an individual daybuy product page (e.g. https://www.daybuy.tw/costco/255529/)
     * into a product-level DealEntity with:
     * - Real product name (never the source roundup article title)
     * - Real product photo (`og:image` preferred, fallback to first non-logo image)
     * - Structured price parsing across tables, lists, divs/spans, and full content text
     *   (supporting `原價: 4999 元` without fabricating a sale price)
     */
    fun parseProductPageAsDealEntity(
        html: String,
        finalUrl: String,
        candidate: ProductLinkCandidate,
        nowMillis: Long = System.currentTimeMillis(),
    ): DealEntity? {
        val doc = Jsoup.parse(html, finalUrl)

        val titleCandidates = listOfNotNull(
            extractPrimaryTitle(doc),
            doc.selectFirst("meta[property=og:title]")?.attr("content")?.trim(),
            candidate.linkTitle.takeIf { it.isNotBlank() },
            doc.title().trim(),
        ).map { cleanTitle(it) }

        val title = titleCandidates.firstOrNull {
            it.length >= 3 && !isSiteBrandTitle(it) && !isRoundupArticleTitle(it)
        } ?: return null

        val primaryContainer = selectBestContentContainer(doc)
        val cleanedPrimary = primaryContainer?.clone()?.apply {
            select(CHROME_NOISE_SELECTORS).remove()
        }
        val cleanedBody = doc.body()?.clone()?.apply {
            select(CHROME_NOISE_SELECTORS).remove()
        }

        // Primary image: og:image first, then first non-logo image in primary content, then cleaned body
        val ogImage = extractOgImage(doc, finalUrl)
        val primaryImages = cleanedPrimary?.let { extractAllImageUrls(it, finalUrl) }.orEmpty()
        val bodyImages = if (ogImage == null && primaryImages.isEmpty()) {
            cleanedBody?.let { extractAllImageUrls(it, finalUrl) }.orEmpty()
        } else {
            emptyList()
        }
        val cleanPriceTagUrl = candidate.priceTagImageUrl?.takeIf { !isCoverOrPromoImage(it) }
        val allImages = buildList {
            if (ogImage != null) add(ogImage)
            if (cleanPriceTagUrl != null) add(cleanPriceTagUrl)
            addAll(primaryImages)
            addAll(bodyImages)
            if (candidate.previewImageUrl != null && !isNonProductImage(candidate.previewImageUrl)) {
                add(candidate.previewImageUrl)
            }
        }.distinct().take(12)

        val priceHistory = extractPriceHistoryEntries(cleanedPrimary ?: cleanedBody)

        // Extract structured product info lines AND include full primary text so div/span/br price lines
        // like "原價: 4999 元" or "價格：399元" are NEVER missed!
        val primaryLines = extractStructuredTextLines(cleanedPrimary)
        val ogDesc = doc.selectFirst("meta[property=og:description], meta[name=description]")
            ?.attr("content")
            ?.trim()
            .orEmpty()

        val primaryBodyForExtraction = buildString {
            if (primaryLines.isNotEmpty()) {
                append(primaryLines.joinToString("\n"))
                append("\n")
            }
            val rawPrimaryText = cleanedPrimary?.text()?.trim().orEmpty()
            if (rawPrimaryText.isNotBlank()) {
                append(rawPrimaryText.take(3000))
                append("\n")
            }
            if (ogDesc.isNotBlank()) {
                append(ogDesc)
            }
        }

        var pageMeta = DealTextExtractor.extract(
            title = title,
            body = primaryBodyForExtraction,
            sourceUrl = finalUrl,
            defaultCategory = candidate.inheritedCategory,
            referenceNowMillis = nowMillis,
        )

        // Stage 2 fallback: If primary container didn't include the "商品訊息" box (e.g. rendered in a
        // sibling section outside `.entry-content`), extract structured lines from cleanedBody.
        if (pageMeta.salePrice == null && pageMeta.originalPrice == null && cleanedBody != null) {
            val widerLines = extractStructuredTextLines(cleanedBody)
            val widerBody = buildString {
                if (widerLines.isNotEmpty()) {
                    append(widerLines.joinToString("\n"))
                    append("\n")
                }
                append(cleanedBody.text().take(3500))
            }
            val widerMeta = DealTextExtractor.extract(
                title = title,
                body = widerBody,
                sourceUrl = finalUrl,
                defaultCategory = candidate.inheritedCategory,
                referenceNowMillis = nowMillis,
            )
            pageMeta = pageMeta.copy(
                salePrice = pageMeta.salePrice ?: widerMeta.salePrice,
                originalPrice = pageMeta.originalPrice ?: widerMeta.originalPrice,
                discountAmount = pageMeta.discountAmount ?: widerMeta.discountAmount,
                itemCode = pageMeta.itemCode ?: widerMeta.itemCode,
                updatedAtText = pageMeta.updatedAtText.ifBlank { widerMeta.updatedAtText },
            )
        }

        // Merge prices from product page + inline hints from roundup article WITHOUT fabricating sale price
        var salePrice = pageMeta.salePrice ?: candidate.inlineSalePrice
        var originalPrice = pageMeta.originalPrice ?: candidate.inlineOriginalPrice
        var discountAmount = pageMeta.discountAmount ?: candidate.inlineDiscountAmount

        if (salePrice != null && originalPrice != null && discountAmount == null && originalPrice > salePrice) {
            discountAmount = originalPrice - salePrice
        } else if (originalPrice != null && discountAmount != null && salePrice == null && originalPrice > discountAmount) {
            salePrice = originalPrice - discountAmount
        } else if (salePrice != null && discountAmount != null && originalPrice == null) {
            originalPrice = salePrice + discountAmount
        }

        val priceText = DealTextExtractor.buildPriceText(salePrice, originalPrice, discountAmount)
        val itemCode = pageMeta.itemCode ?: candidate.itemCode

        val startDateEpochDay = if (pageMeta.endDateEpochDay != null) {
            pageMeta.startDateEpochDay ?: candidate.inheritedStartDay
        } else {
            candidate.inheritedStartDay ?: pageMeta.startDateEpochDay
        }
        val endDateEpochDay = pageMeta.endDateEpochDay ?: candidate.inheritedEndDay
        val dateRangeText = when {
            pageMeta.endDateEpochDay != null && pageMeta.dateRangeText.isNotBlank() -> pageMeta.dateRangeText
            candidate.inheritedDateRangeText.isNotBlank() -> candidate.inheritedDateRangeText
            else -> pageMeta.dateRangeText
        }

        val storeName = if (pageMeta.storeName != "全台好市多") {
            pageMeta.storeName
        } else {
            candidate.inheritedStoreName
        }

        val description = buildProductDescription(
            structuredLines = primaryLines,
            ogDesc = ogDesc,
            sourceArticleTitle = candidate.sourceArticleTitle,
            title = title,
        )

        val normalizedUrl = DealTextExtractor.normalizeDayBuyUrl(finalUrl)
        val canonicalId = DealTextExtractor.canonicalProductId(itemCode, normalizedUrl)

        return DealEntity(
            id = canonicalId,
            title = title,
            description = description,
            imageUrl = allImages.firstOrNull(),
            galleryUrls = allImages.joinToString("\n"),
            salePrice = salePrice,
            originalPrice = originalPrice,
            discountAmount = discountAmount,
            priceText = priceText,
            itemCode = itemCode,
            storeName = storeName,
            category = candidate.inheritedCategory.key,
            sourceUrl = normalizedUrl,
            startDateEpochDay = startDateEpochDay,
            endDateEpochDay = endDateEpochDay,
            dateRangeText = dateRangeText,
            isMarkedEnded = pageMeta.isMarkedEnded || candidate.inheritedIsMarkedEnded,
            publishedAtMillis = candidate.inheritedPublishedAtMillis,
            detailFetched = true,
            isProduct = true,
            sourceArticleUrl = candidate.sourceArticleUrl,
            sourceArticleTitle = candidate.sourceArticleTitle,
            updatedAtText = pageMeta.updatedAtText,
            fetchedAtMillis = nowMillis,
            priceTagImageUrl = cleanPriceTagUrl,
            priceHistoryJson = PriceHistoryCodec.encode(priceHistory),
        )
    }

    /**
     * Extracts the 「歷史價格」 table from a daybuy.tw product page (e.g. date + price rows).
     */
    fun extractPriceHistoryEntries(root: Element?): List<PriceHistoryEntry> {
        if (root == null) return emptyList()
        val entries = mutableListOf<PriceHistoryEntry>()
        val seenKeys = mutableSetOf<String>()

        root.select("table").forEach { table ->
            val headerText = table.select("thead, th, caption").text()
            if (!headerText.contains("歷史價格") && !headerText.contains("價格紀錄")) return@forEach

            val rows = table.select("tbody tr").ifEmpty { table.select("tr") }
            rows.forEach { tr ->
                val tds = tr.select("td").map { it.text().trim() }.filter { it.isNotBlank() }
                if (tds.size < 2) return@forEach
                val col0 = tds[0]
                val col1 = tds[1]
                if (col0.contains("日期") || col0.contains("時間") || col0.contains("歷史價格")) return@forEach

                val digits = Regex("""(\d{1,3}(?:,\d{3})+|\d{2,6})""")
                    .find(col1)
                    ?.groupValues?.get(1)
                    ?.replace(",", "")
                    ?.toIntOrNull()
                val formattedPrice = if (digits != null) {
                    "NT$${com.example.data.formatNumber(digits)}"
                } else {
                    col1
                }
                val key = "$col0|$formattedPrice"
                if (seenKeys.add(key)) {
                    entries.add(
                        PriceHistoryEntry(
                            date = col0,
                            priceText = formattedPrice,
                            priceAmount = digits,
                        )
                    )
                }
            }
        }
        return entries.take(15)
    }

    private fun extractStructuredTextLines(cleanedContent: Element?): List<String> {
        if (cleanedContent == null) return emptyList()
        val lines = LinkedHashSet<String>()

        // Tables (e.g. 商品訊息 key-value rows: 原價 | 4999 元)
        cleanedContent.select("tr").forEach { tr ->
            val cells = tr.select("th, td").map { it.text().trim() }.filter { it.isNotBlank() }
            if (cells.size >= 2) {
                lines.add("${cells[0]}: ${cells.drop(1).joinToString(" ")}")
            } else if (cells.size == 1 && cells[0].length >= 2) {
                lines.add(cells[0])
            }
        }

        // Definition lists
        cleanedContent.select("dt").forEach { dt ->
            val dd = dt.nextElementSibling()?.takeIf { it.tagName().equals("dd", ignoreCase = true) }
            val dtText = dt.text().trim()
            val ddText = dd?.text()?.trim().orEmpty()
            if (dtText.isNotBlank() && ddText.isNotBlank()) {
                lines.add("$dtText: $ddText")
            }
        }

        // List items & paragraphs
        cleanedContent.select("li, p").forEach { el ->
            val text = el.text().trim()
            if (text.length in 3..400) {
                lines.add(text)
            }
        }

        // Compact div/span blocks containing product metadata keywords (原價/特價/售價/價格/貨號/更新時間)
        cleanedContent.select("div, span, dd").forEach { el ->
            if (el.childrenSize() <= 4) {
                val text = el.text().trim()
                if (text.length in 3..160 && (
                        text.contains("原價") ||
                            text.contains("特價") ||
                            text.contains("售價") ||
                            text.contains("價格") ||
                            text.contains("現折") ||
                            text.contains("折抵") ||
                            text.contains("貨號") ||
                            text.contains("更新時間") ||
                            text.contains("更新日期")
                        )
                ) {
                    lines.add(text)
                }
            }
        }

        return lines.take(50).toList()
    }

    private fun buildProductDescription(
        structuredLines: List<String>,
        ogDesc: String,
        sourceArticleTitle: String,
        title: String,
    ): String {
        val meaningful = structuredLines
            .filter { line ->
                line.length >= 4 &&
                    !line.equals(title, ignoreCase = true) &&
                    !line.startsWith("相關文章") &&
                    !line.startsWith("延伸閱讀")
            }
            .take(8)
        if (meaningful.isNotEmpty()) {
            return meaningful.joinToString("\n").take(900)
        }
        if (ogDesc.isNotBlank()) return ogDesc.take(600)
        return if (sourceArticleTitle.isNotBlank()) "整理自情報：$sourceArticleTitle" else title
    }

    fun isUtilityText(text: String): Boolean {
        val lower = text.trim().lowercase()
        return lower in utilityTitles || lower.startsWith("page ") || lower.matches(Regex("""^\d+$"""))
    }
}
