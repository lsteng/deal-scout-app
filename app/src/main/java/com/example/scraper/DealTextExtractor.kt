package com.example.scraper

import com.example.data.DealCategory
import com.example.data.epochDayToYmdString
import com.example.data.ymdToEpochDay
import java.net.URI
import java.security.MessageDigest
import java.util.Calendar
import java.util.TimeZone

data class ExtractedDealMetadata(
    val salePrice: Int?,
    val originalPrice: Int?,
    val discountAmount: Int?,
    val priceText: String,
    val itemCode: String?,
    val storeName: String,
    val category: DealCategory,
    val startDateEpochDay: Long?,
    val endDateEpochDay: Long?,
    val dateRangeText: String,
    val isMarkedEnded: Boolean,
    val updatedAtText: String = "",
)

object DealTextExtractor {

    private val taiwanStores = listOf(
        "內湖店", "汐止店", "中和店", "新莊店", "北投店",
        "桃園南崁店", "南崁店", "中壢店", "新竹店",
        "北台中店", "台中店", "嘉義店", "台南店",
        "高雄大順店", "高雄中華店", "大順店", "中華店",
        "好市多線上購物", "線上購物", "線上獨享",
    )

    private val fullDateRangeRegex = Regex(
        """(\d{4})[/.\-年](\d{1,2})[/.\-月](\d{1,2})日?\s*[~～\-－至到]+\s*(?:(\d{4})[/.\-年])?(\d{1,2})[/.\-月](\d{1,2})日?"""
    )
    private val shortDateRangeRegex = Regex(
        """(?<!\d)(\d{1,2})[/.\-月](\d{1,2})日?\s*[~～\-－至到]+\s*(\d{1,2})[/.\-月](\d{1,2})日?(?!\d)"""
    )
    private val singleEndDateFullRegex = Regex(
        """(?:至|到|截止[日期]?|期限[至到]?|特價[至到]|優惠[至到]|結束[日期]?)\s*[:：]?\s*(\d{4})[/.\-年](\d{1,2})[/.\-月](\d{1,2})日?"""
    )
    private val singleEndDateShortRegex = Regex(
        """(?:至|到|截止[日期]?|期限[至到]?|特價[至到]|優惠[至到]|結束[日期]?)\s*[:：]?\s*(\d{1,2})[/.\-月](\d{1,2})日?"""
    )
    private val singleFullDateRegex = Regex(
        """(\d{4})[/.\-年](\d{1,2})[/.\-月](\d{1,2})日?"""
    )
    private val updatedAtRegex = Regex(
        """(?:更新時間|更新日期|最後更新|資料更新)\s*[:：]?\s*(\d{4}[/\-年]\d{1,2}[/\-月]\d{1,2}日?(?:\s+\d{1,2}:\d{2}(?::\d{2})?)?)"""
    )

    // Matches 原價: 4999 元, 原價：4,999元, 定價 $599, 原價格: 4999, etc. (never matching dates like 2026/03/09)
    private val originalPriceRegex = Regex(
        """(?:原價格?|定價|市價|平常價|參考價格?)\s*[:：]?\s*(?:NT\$?|NTD|\$|新台幣)?\s*([1-9]\d{0,2}(?:,\d{3})+|[1-9]\d{1,5})(?!\d|[/.\-年:])\s*元?"""
    )

    // Matches 特價/優惠價/售價/價格 (explicitly excluding 原價/定價/市價/平常價/參考價/歷史價格 and date strings like 2026/03/09)
    private val salePriceRegex = Regex(
        """(?:特價|優惠價|折後價?|現場價|賣場價|出清價|只要|破盤價|促銷價|會員價|售價|(?<![原定市平參歷史])價格)\s*[:：]?\s*(?:NT\$?|NTD|\$|新台幣)?\s*([1-9]\d{0,2}(?:,\d{3})+|[1-9]\d{1,5})(?!\d|[/.\-年:])\s*元?"""
    )

    private val discountRegex = Regex(
        """(?:現折|現省|折價|折扣|省下?|減價|折抵|便宜)\s*[:：]?\s*(?:NT\$?|\$)?\s*([1-9]\d{0,2}(?:,\d{3})+|[1-9]\d{1,4})(?!\d|[/.\-年:])\s*元?"""
    )
    private val minusDiscountRegex = Regex(
        """-\s*(?:NT\$?|\$)\s*([1-9]\d{0,2}(?:,\d{3})+|[1-9]\d{1,4})(?!\d|[/.\-年:])"""
    )
    private val genericDollarRegex = Regex(
        """(?:NT\$?|NTD|\$)\s*([1-9]\d{0,2}(?:,\d{3})+|[1-9]\d{1,5})(?!\d|[/.\-年:])|([1-9]\d{0,2}(?:,\d{3})+|[1-9]\d{1,5})(?!\d|[/.\-年:])\s*元"""
    )
    private val itemCodeRegex = Regex(
        """(?:#(\d{5,8})|(?:商品)?(?:貨號|品號|編號)\s*[:：]?\s*#?(\d{4,8}))"""
    )
    private val dayBuyCostcoPostIdRegex = Regex(
        """^https?://(?:www\.|m\.)?daybuy\.tw/costco/(\d+)(?:/[^?#]*)?/?(?:\?.*|#.*)?$""",
        RegexOption.IGNORE_CASE,
    )

    fun extract(
        title: String,
        body: String,
        sourceUrl: String = "",
        defaultCategory: DealCategory = DealCategory.SIGHTINGS,
        referenceNowMillis: Long = System.currentTimeMillis(),
    ): ExtractedDealMetadata {
        val combined = "$title\n$body"
        val cal = Calendar.getInstance(TimeZone.getTimeZone("Asia/Taipei")).apply {
            timeInMillis = referenceNowMillis
        }
        val currentYear = cal.get(Calendar.YEAR)

        // 1. Prices & Discount
        var originalPrice = parseIntFromMatch(originalPriceRegex.find(combined), 1)
        var salePrice = parseIntFromMatch(salePriceRegex.find(combined), 1)
        var discountAmount = parseIntFromMatch(discountRegex.find(combined), 1)
            ?: parseIntFromMatch(minusDiscountRegex.find(combined), 1)

        // Only scan generic "$XXX" / "XXX元" when NEITHER salePrice NOR originalPrice was explicitly labeled.
        // This guarantees a product page with only "原價: 4999 元" never gets a fabricated salePrice.
        if (salePrice == null && originalPrice == null) {
            val genericPrices = genericDollarRegex.findAll(combined)
                .mapNotNull { match ->
                    val raw = match.groupValues[1].ifBlank { match.groupValues[2] }
                    parseCleanInt(raw)
                }
                .filter { it in 20..500_000 }
                .distinct()
                .toList()

            if (genericPrices.isNotEmpty()) {
                val filtered = genericPrices.filter { it != discountAmount }
                if (filtered.size >= 2) {
                    val sorted = filtered.sorted()
                    salePrice = sorted.first()
                    originalPrice = sorted.last()
                } else if (filtered.isNotEmpty()) {
                    salePrice = filtered.first()
                }
            }
        }

        // Cross-derive missing price field only when two legitimate fields exist
        if (salePrice != null && originalPrice != null && discountAmount == null && originalPrice > salePrice) {
            discountAmount = originalPrice - salePrice
        } else if (originalPrice != null && discountAmount != null && salePrice == null && originalPrice > discountAmount) {
            salePrice = originalPrice - discountAmount
        } else if (salePrice != null && discountAmount != null && originalPrice == null) {
            originalPrice = salePrice + discountAmount
        }

        val priceText = buildPriceText(salePrice, originalPrice, discountAmount)

        // 2. Dates, Expiry & Updated Time
        val updatedAtText = updatedAtRegex.find(combined)?.groupValues?.getOrNull(1)?.trim().orEmpty()

        var startDay: Long? = null
        var endDay: Long? = null
        var dateRangeText = ""

        val fullRange = fullDateRangeRegex.find(combined)
        if (fullRange != null) {
            val y1 = fullRange.groupValues[1].toIntOrNull()
            val m1 = fullRange.groupValues[2].toIntOrNull()
            val d1 = fullRange.groupValues[3].toIntOrNull()
            val y2Raw = fullRange.groupValues[4].toIntOrNull()
            val m2 = fullRange.groupValues[5].toIntOrNull()
            val d2 = fullRange.groupValues[6].toIntOrNull()
            if (y1 != null && isValidMonthDay(m1, d1) && isValidMonthDay(m2, d2)) {
                val y2 = y2Raw ?: if (m2!! < m1!!) y1 + 1 else y1
                startDay = ymdToEpochDay(y1, m1!!, d1!!)
                endDay = ymdToEpochDay(y2, m2!!, d2!!)
                dateRangeText = "${epochDayToYmdString(startDay)} ~ ${epochDayToYmdString(endDay)}"
            }
        }

        if (endDay == null) {
            val shortRange = shortDateRangeRegex.find(combined)
            if (shortRange != null) {
                val m1 = shortRange.groupValues[1].toIntOrNull()
                val d1 = shortRange.groupValues[2].toIntOrNull()
                val m2 = shortRange.groupValues[3].toIntOrNull()
                val d2 = shortRange.groupValues[4].toIntOrNull()
                if (isValidMonthDay(m1, d1) && isValidMonthDay(m2, d2)) {
                    val y1 = currentYear
                    val y2 = if (m2!! < m1!!) currentYear + 1 else currentYear
                    startDay = ymdToEpochDay(y1, m1!!, d1!!)
                    endDay = ymdToEpochDay(y2, m2!!, d2!!)
                    dateRangeText = "${epochDayToYmdString(startDay)} ~ ${epochDayToYmdString(endDay)}"
                }
            }
        }

        if (endDay == null) {
            val endFull = singleEndDateFullRegex.find(combined)
            if (endFull != null) {
                val y = endFull.groupValues[1].toIntOrNull()
                val m = endFull.groupValues[2].toIntOrNull()
                val d = endFull.groupValues[3].toIntOrNull()
                if (y != null && isValidMonthDay(m, d)) {
                    endDay = ymdToEpochDay(y, m!!, d!!)
                    dateRangeText = "優惠至 ${epochDayToYmdString(endDay)}"
                }
            }
        }

        if (endDay == null) {
            val endShort = singleEndDateShortRegex.find(combined)
            if (endShort != null) {
                val m = endShort.groupValues[1].toIntOrNull()
                val d = endShort.groupValues[2].toIntOrNull()
                if (isValidMonthDay(m, d)) {
                    endDay = ymdToEpochDay(currentYear, m!!, d!!)
                    dateRangeText = "優惠至 ${epochDayToYmdString(endDay)}"
                }
            }
        }

        if (dateRangeText.isBlank()) {
            val singleFull = singleFullDateRegex.find(combined)
            if (singleFull != null) {
                val y = singleFull.groupValues[1].toIntOrNull()
                val m = singleFull.groupValues[2].toIntOrNull()
                val d = singleFull.groupValues[3].toIntOrNull()
                if (y != null && isValidMonthDay(m, d)) {
                    startDay = ymdToEpochDay(y, m!!, d!!)
                    dateRangeText = "情報日期 ${epochDayToYmdString(startDay)}"
                }
            }
        }

        val isMarkedEnded = combined.contains("已結束") ||
            combined.contains("已過期") ||
            combined.contains("特價結束") ||
            combined.contains("活動已結束")

        // 3. Item Code
        val codeMatch = itemCodeRegex.find(combined)
        val itemCode = codeMatch?.let { m ->
            m.groupValues[1].ifBlank { m.groupValues[2] }.takeIf { it.isNotBlank() }
        }

        // 4. Store Name
        val matchedStore = taiwanStores.firstOrNull { combined.contains(it) }
        val storeName = when {
            matchedStore != null -> if (matchedStore.startsWith("好市多") || matchedStore.startsWith("線上")) {
                matchedStore
            } else {
                "好市多$matchedStore"
            }
            combined.contains("賣場") -> "全台好市多賣場"
            else -> "全台好市多"
        }

        // 5. Category
        val category = classifyCategory(combined, sourceUrl, defaultCategory)

        return ExtractedDealMetadata(
            salePrice = salePrice,
            originalPrice = originalPrice,
            discountAmount = discountAmount,
            priceText = priceText,
            itemCode = itemCode,
            storeName = storeName,
            category = category,
            startDateEpochDay = startDay,
            endDateEpochDay = endDay,
            dateRangeText = dateRangeText,
            isMarkedEnded = isMarkedEnded,
            updatedAtText = updatedAtText,
        )
    }

    fun buildPriceText(salePrice: Int?, originalPrice: Int?, discountAmount: Int?): String {
        return buildString {
            if (salePrice != null) append("NT$${"%,d".format(salePrice)}")
            if (discountAmount != null) {
                if (isNotEmpty()) append(" ")
                append("現折$${"%,d".format(discountAmount)}")
            }
            if (isEmpty() && originalPrice != null) {
                append("原價 NT$${"%,d".format(originalPrice)}")
            }
        }
    }

    fun extractItemCode(text: String): String? {
        val m = itemCodeRegex.find(text) ?: return null
        return m.groupValues[1].ifBlank { m.groupValues[2] }.takeIf { it.isNotBlank() }
    }

    fun extractDayBuyCostcoPostId(url: String): String? {
        return dayBuyCostcoPostIdRegex.find(url.trim())?.groupValues?.getOrNull(1)
    }

    fun normalizeDayBuyUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        return try {
            val uri = URI(trimmed)
            val scheme = (uri.scheme ?: "https").lowercase()
            val host = (uri.host ?: "").lowercase()
            val path = (uri.path ?: "").trimEnd('/')
            if (host.isBlank()) trimmed.trimEnd('/')
            else "$scheme://$host$path/"
        } catch (_: Exception) {
            trimmed.substringBefore('#').substringBefore('?').trimEnd('/') + "/"
        }
    }

    fun canonicalProductId(itemCode: String?, productUrl: String): String {
        val cleanCode = itemCode?.trim()?.takeIf { it.length >= 4 }
        if (cleanCode != null) return "product_code_$cleanCode"
        val postId = extractDayBuyCostcoPostId(productUrl)
        if (postId != null) return "product_daybuy_$postId"
        return "product_${stableIdFromKey(normalizeDayBuyUrl(productUrl))}"
    }

    private fun classifyCategory(
        combinedText: String,
        sourceUrl: String,
        defaultCategory: DealCategory,
    ): DealCategory {
        val lowerUrl = sourceUrl.lowercase()
        val hasSightingKeyword = combinedText.contains("目擊") ||
            combinedText.contains("現場") ||
            combinedText.contains("出清") ||
            combinedText.contains("降價") ||
            combinedText.contains("尾數7") ||
            combinedText.contains("店內")
        val hasOfficialCostcoKeyword = combinedText.contains("會員皮夾") ||
            combinedText.contains("會員護照") ||
            combinedText.contains("線上獨享") ||
            combinedText.contains("本期優惠") ||
            combinedText.contains("好市多優惠") ||
            combinedText.contains("限時優惠")

        return when {
            hasSightingKeyword -> DealCategory.SIGHTINGS
            hasOfficialCostcoKeyword -> DealCategory.COSTCO
            lowerUrl.contains("hypermarket-news") -> DealCategory.SIGHTINGS
            lowerUrl.contains("/costco/") -> DealCategory.COSTCO
            else -> defaultCategory
        }
    }

    fun parseIsoDateToEpochDay(isoDate: String): Long? {
        val trimmed = isoDate.trim()
        val match = Regex("""^(\d{4})[-/](\d{1,2})[-/](\d{1,2})$""").find(trimmed) ?: return null
        val y = match.groupValues[1].toIntOrNull() ?: return null
        val m = match.groupValues[2].toIntOrNull() ?: return null
        val d = match.groupValues[3].toIntOrNull() ?: return null
        if (!isValidMonthDay(m, d)) return null
        return ymdToEpochDay(y, m, d)
    }

    fun stableIdFromKey(key: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(key.toByteArray(Charsets.UTF_8))
        return digest.take(12).joinToString("") { "%02x".format(it) }
    }

    private fun isValidMonthDay(month: Int?, day: Int?): Boolean {
        return month != null && day != null && month in 1..12 && day in 1..31
    }

    private fun parseIntFromMatch(match: MatchResult?, groupIndex: Int): Int? {
        val raw = match?.groupValues?.getOrNull(groupIndex) ?: return null
        return parseCleanInt(raw)
    }

    private fun parseCleanInt(raw: String): Int? {
        val digits = raw.replace(",", "").trim()
        return digits.toIntOrNull()?.takeIf { it > 0 }
    }
}
