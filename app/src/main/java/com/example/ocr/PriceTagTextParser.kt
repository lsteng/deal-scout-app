package com.example.ocr

import kotlin.math.abs

enum class OcrStatus(val key: String) {
    NONE("NONE"),
    PENDING("PENDING"),
    SUCCESS("SUCCESS"),
    NO_PRICE("NO_PRICE"),
    FAILED("FAILED");

    companion object {
        fun fromKey(key: String?): OcrStatus =
            entries.firstOrNull { it.key.equals(key, ignoreCase = true) } ?: NONE
    }
}

data class OcrTextLine(
    val text: String,
    val heightPx: Int = 0,
    val topPx: Int = 0,
)

data class PriceTagOcrResult(
    val salePrice: Int?,
    val originalPrice: Int?,
    val discountAmount: Int?,
    val status: OcrStatus,
    val reason: String,
)

/**
 * Pure-Kotlin parser and sanity validator for Costco Taiwan warehouse price-tag OCR output.
 *
 * Design principles:
 * - Strictly on-device; never fabricates a sale price when text is unclear or ambiguous.
 * - Filters out unit prices (每公斤/每100公克/每入/小數點), item codes (#貨號), dates (2026/12/19),
 *   weights/dimensions (500g/2入/32公分), and barcode numbers.
 * - Cross-checks candidates against original price and discount amounts so implausible values
 *   (e.g. >80% off due to truncated digits or unit prices) are rejected in favor of
 *   "優惠價見價牌照片".
 */
object PriceTagTextParser {

    /**
     * Explicit OCR parser/pipeline version. Incrementing this triggers a one-time reset
     * of cached NO_PRICE records back to NONE while preserving all SUCCESS results.
     */
    const val PARSER_VERSION = 2

    private const val MIN_VALID_PRICE = 15
    private const val MAX_VALID_PRICE = 150_000
    private const val MAX_PLAUSIBLE_DISCOUNT_RATIO = 0.80

    private val unitPriceKeywords = listOf(
        "每公斤", "每公克", "每100公克", "每100克", "每100g", "每百公克", "每百克",
        "每公升", "每100毫升", "每100ml", "每毫升",
        "每入", "每包", "每片", "每抽", "每顆", "每粒", "每盒", "每瓶", "每罐",
        "每支", "每隻", "每組", "每份", "每人", "每卡", "每個", "每袋", "每件", "每條",
        "每張", "每雙", "每對", "每次", "每台", "每組", "每捲", "每卷",
        "/kg", "/100g", "/100ml", "/g", "/ml", "/l",
        "unit price", "per kg", "per 100", "per ea", "per pc", "each",
    )

    private val promoContextKeywords = listOf(
        "折價", "現折", "折抵", "優惠", "特價", "促銷", "原價", "原售價",
        "折後", "現場價", "會員", "限時", "省", "off", "save", "nt$", "$",
    )

    private val dateStripRegex = Regex(
        """(?:20\d{2}\s*[/.\-年]\s*\d{1,2}(?:\s*[/.\-月]\s*\d{1,2}\s*日?)?|\d{1,2}\s*[/.\-]\s*\d{1,2}\s*[~～\-–至到]\s*\d{1,2}\s*[/.\-]\s*\d{1,2}|\d{1,2}/\d{1,2})"""
    )

    private val itemCodeStripRegex = Regex("""(?:#|貨號\s*[:：]?\s*|item\s*#?\s*)\d{4,8}""", RegexOption.IGNORE_CASE)

    private val decimalStripRegex = Regex("""\b\d+\.\d+\b""")

    private val quantityUnitStripRegex = Regex(
        """\d+(?:,\d{3})*\s*(?:kg|g|mg|ml|l|oz|lb|cm|mm|m|w|v|hz|mah|ct|pk|pcs|x\s*\d+|公克|公斤|毫升|公升|克|入|包|片|抽|顆|粒|盒|瓶|罐|組|件|支|隻|公分|吋|瓦|折|%|天|個月|月|年|小時|分鐘|卡|人)""",
        RegexOption.IGNORE_CASE,
    )

    private val labeledOriginalRegex = Regex(
        """(?:原價|原售價|原標價|定價|市價|建議售價|regular)\s*[:：]?\s*(?:NT\s*\$?|NTD|\$)?\s*(\d{2,3}(?:,\d{3})+|\d{2,6})""",
        RegexOption.IGNORE_CASE,
    )

    private val labeledSaleRegex = Regex(
        """(?:優惠價|特價|特惠價|折後價|折扣價|現場價|促銷價|會員價|限時價|活動價|結帳價|實付|只要|現省後)\s*[:：]?\s*(?:NT\s*\$?|NTD|\$)?\s*(\d{2,3}(?:,\d{3})+|\d{2,6})""",
        RegexOption.IGNORE_CASE,
    )

    private val labeledDiscountRegex = Regex(
        """(?:現折|折價|折抵|折讓|優惠折抵|優惠|現省|省|減|折|off|save)\s*[:：]?\s*[-－—–]?\s*(?:NT\s*\$?|NTD|\$)?\s*(\d{1,3}(?:,\d{3})+|\d{2,5})""",
        RegexOption.IGNORE_CASE,
    )

    private val negativeDiscountRegex = Regex(
        """(?:^|[\s(（])[-－—–]\s*(?:NT\s*\$?|NTD|\$)?\s*(\d{1,3}(?:,\d{3})+|\d{2,5})(?:\s*元)?(?=$|[\s)）,，。])"""
    )

    private val currencyAmountRegex = Regex(
        """(?:NT\s*\$?|NTD|\$)\s*(\d{1,3}(?:,\d{3})+|\d{2,6})|(\d{1,3}(?:,\d{3})+|\d{2,6})\s*元""",
        RegexOption.IGNORE_CASE,
    )

    private val standaloneIntegerRegex = Regex("""(?<![\d.,#\-－—–/])(\d{1,3}(?:,\d{3})+|\d{2,6})(?![\d.,/])""")

    private data class PriceCandidate(
        val value: Int,
        val hasCurrencySymbol: Boolean,
        val isStandaloneNumericLine: Boolean,
        val heightPx: Int,
        val isExplicitSaleLabel: Boolean,
    )

    fun parse(
        lines: List<OcrTextLine>,
        originalPriceHint: Int? = null,
        itemCodeHint: String? = null,
    ): PriceTagOcrResult {
        if (lines.isEmpty()) {
            return PriceTagOcrResult(null, originalPriceHint, null, OcrStatus.NO_PRICE, "empty_ocr")
        }

        val normalizedLines = lines
            .map { it.copy(text = normalizeOcrText(it.text)) }
            .filter { it.text.isNotBlank() }

        if (normalizedLines.isEmpty()) {
            return PriceTagOcrResult(null, originalPriceHint, null, OcrStatus.NO_PRICE, "blank_ocr")
        }

        val fullNormalizedText = normalizedLines.joinToString("\n") { it.text }
        val cleanItemCode = itemCodeHint?.filter { it.isDigit() }?.takeIf { it.length >= 4 }
        val maxLineHeight = normalizedLines.maxOfOrNull { it.heightPx } ?: 0

        val hasPromoContext = promoContextKeywords.any { kw ->
            fullNormalizedText.contains(kw, ignoreCase = true)
        }

        val excludedNumbers = buildSet {
            cleanItemCode?.toIntOrNull()?.let { add(it) }
            // Also extract any 5-7 digit item codes explicitly prefixed with # or 貨號
            itemCodeStripRegex.findAll(fullNormalizedText).forEach { m ->
                m.value.filter { it.isDigit() }.toIntOrNull()?.let { add(it) }
            }
        }

        var ocrOriginal: Int? = null
        var ocrDiscount: Int? = null
        val explicitSaleCandidates = mutableListOf<PriceCandidate>()
        val generalCandidates = mutableListOf<PriceCandidate>()

        for (line in normalizedLines) {
            val raw = line.text
            if (isUnitPriceLine(raw)) continue

            val stripped = stripNoiseTokens(raw, cleanItemCode)
            if (stripped.isBlank()) continue

            // 1. Original price label on tag
            labeledOriginalRegex.findAll(stripped).forEach { match ->
                val v = parseAmount(match.groupValues[1]) ?: return@forEach
                if (isPlausiblePrice(v, excludedNumbers)) {
                    if (ocrOriginal == null || v > ocrOriginal!!) {
                        ocrOriginal = v
                    }
                }
            }

            // 2. Discount label or negative discount (-120 / -$120)
            labeledDiscountRegex.findAll(stripped).forEach { match ->
                val v = parseAmount(match.groupValues[1]) ?: return@forEach
                if (v in 10..60_000 && v !in excludedNumbers) {
                    if (ocrDiscount == null) ocrDiscount = v
                }
            }
            if (ocrDiscount == null) {
                negativeDiscountRegex.findAll(stripped).forEach { match ->
                    val v = parseAmount(match.groupValues[1]) ?: return@forEach
                    if (v in 10..60_000 && v !in excludedNumbers) {
                        ocrDiscount = v
                    }
                }
            }

            // 3. Explicit sale price label (優惠價 / 特價 / 折後價 / 現場價)
            labeledSaleRegex.findAll(stripped).forEach { match ->
                val v = parseAmount(match.groupValues[1]) ?: return@forEach
                if (isPlausiblePrice(v, excludedNumbers)) {
                    explicitSaleCandidates.add(
                        PriceCandidate(
                            value = v,
                            hasCurrencySymbol = true,
                            isStandaloneNumericLine = false,
                            heightPx = line.heightPx,
                            isExplicitSaleLabel = true,
                        )
                    )
                }
            }

            // 4. Currency-prefixed numbers (e.g. $479, NT$1,299, 479元) excluding lines that are ONLY original/discount
            val lineWithoutOrigAndDisc = stripped
                .replace(labeledOriginalRegex, " ")
                .replace(labeledDiscountRegex, " ")
                .replace(negativeDiscountRegex, " ")
                .trim()

            if (lineWithoutOrigAndDisc.isNotBlank()) {
                val matchedCurrencyValues = mutableSetOf<Int>()
                currencyAmountRegex.findAll(lineWithoutOrigAndDisc).forEach { match ->
                    val token = match.groupValues[1].ifBlank { match.groupValues[2] }
                    val v = parseAmount(token) ?: return@forEach
                    if (isPlausiblePrice(v, excludedNumbers)) {
                        matchedCurrencyValues.add(v)
                        generalCandidates.add(
                            PriceCandidate(
                                value = v,
                                hasCurrencySymbol = true,
                                isStandaloneNumericLine = isPurePriceLine(lineWithoutOrigAndDisc),
                                heightPx = line.heightPx,
                                isExplicitSaleLabel = false,
                            )
                        )
                    }
                }

                // 5. Standalone big-font numeric lines (classic Costco yellow price tag final price, e.g. "479" or "1,299")
                val pureLine = isPurePriceLine(lineWithoutOrigAndDisc)
                if (pureLine) {
                    standaloneIntegerRegex.findAll(lineWithoutOrigAndDisc).forEach { match ->
                        val rawToken = match.groupValues[1]
                        // Skip 5-7 digit unformatted numbers (almost certainly Costco item codes like 118583 or 154022)
                        if (!rawToken.contains(",") && rawToken.length >= 5) return@forEach
                        val v = parseAmount(rawToken) ?: return@forEach
                        if (v !in matchedCurrencyValues && isPlausiblePrice(v, excludedNumbers)) {
                            generalCandidates.add(
                                PriceCandidate(
                                    value = v,
                                    hasCurrencySymbol = false,
                                    isStandaloneNumericLine = true,
                                    heightPx = line.heightPx,
                                    isExplicitSaleLabel = false,
                                )
                            )
                        }
                    }
                }
            }
        }

        // Resolve effective original price: product page originalPriceHint is authoritative when present;
        // if both exist and differ wildly (> 2.5x), prefer product page hint for sanity checks.
        val effectiveOriginal = originalPriceHint ?: ocrOriginal

        // Validate ocrDiscount against effectiveOriginal
        val validDiscount = ocrDiscount?.takeIf { disc ->
            if (effectiveOriginal != null) {
                disc in 10 until effectiveOriginal &&
                    disc.toDouble() / effectiveOriginal.toDouble() <= MAX_PLAUSIBLE_DISCOUNT_RATIO
            } else {
                disc in 10..50_000
            }
        }

        val allCandidateValues = (explicitSaleCandidates + generalCandidates).map { it.value }.toSet()

        // === Decision Rule 1: Arithmetic cross-check (Original - Discount == Sale) ===
        if (effectiveOriginal != null && validDiscount != null) {
            val expectedSale = effectiveOriginal - validDiscount
            if (isPlausibleSaleAgainstOriginal(expectedSale, effectiveOriginal)) {
                // Strongest case: expectedSale is ALSO directly observed on the tag!
                if (expectedSale in allCandidateValues) {
                    return PriceTagOcrResult(
                        salePrice = expectedSale,
                        originalPrice = effectiveOriginal,
                        discountAmount = validDiscount,
                        status = OcrStatus.SUCCESS,
                        reason = "arithmetic_verified_on_tag",
                    )
                }
                // Secondary arithmetic case: tag itself printed Original matching effectiveOriginal + Discount
                if (ocrOriginal != null && abs(ocrOriginal!! - effectiveOriginal) <= (effectiveOriginal * 0.10).toInt()) {
                    val computed = ocrOriginal!! - validDiscount
                    if (isPlausibleSaleAgainstOriginal(computed, ocrOriginal!!)) {
                        return PriceTagOcrResult(
                            salePrice = computed,
                            originalPrice = ocrOriginal,
                            discountAmount = validDiscount,
                            status = OcrStatus.SUCCESS,
                            reason = "tag_original_minus_discount",
                        )
                    }
                }
            }
        }

        // === Decision Rule 2: Explicitly labeled sale price (優惠價/特價/折後價/現場價) ===
        val validExplicitSales = explicitSaleCandidates
            .filter { cand ->
                cand.value != validDiscount &&
                    (effectiveOriginal == null || isPlausibleSaleAgainstOriginal(cand.value, effectiveOriginal))
            }
            .distinctBy { it.value }

        if (validExplicitSales.size == 1) {
            val chosen = validExplicitSales.first()
            val derivedDiscount = effectiveOriginal?.let { orig ->
                (orig - chosen.value).takeIf { it > 0 }
            } ?: validDiscount
            return PriceTagOcrResult(
                salePrice = chosen.value,
                originalPrice = effectiveOriginal,
                discountAmount = derivedDiscount,
                status = OcrStatus.SUCCESS,
                reason = "explicit_sale_label",
            )
        }

        // === Decision Rule 3: Costco warehouse tag prominent candidate validated against Original ===
        if (effectiveOriginal != null) {
            val plausibleCandidates = generalCandidates
                .filter { cand ->
                    cand.value != effectiveOriginal &&
                        cand.value != validDiscount &&
                        isPlausibleSaleAgainstOriginal(cand.value, effectiveOriginal)
                }

            val bestByValue = plausibleCandidates
                .groupBy { it.value }
                .mapValues { (_, group) ->
                    group.maxBy { c ->
                        var score = 0
                        if (c.hasCurrencySymbol) score += 30
                        if (c.isStandaloneNumericLine) score += 20
                        if (maxLineHeight > 0 && c.heightPx >= (maxLineHeight * 0.72).toInt()) score += 40
                        score + (c.heightPx / 10)
                    }
                }
                .values
                .toList()

            if (bestByValue.size == 1) {
                val chosen = bestByValue.first()
                val isTallest = maxLineHeight > 0 && chosen.heightPx >= (maxLineHeight * 0.65).toInt()
                if (chosen.hasCurrencySymbol || isTallest || (chosen.isStandaloneNumericLine && hasPromoContext)) {
                    val derivedDiscount = (effectiveOriginal - chosen.value).takeIf { it > 0 }
                    return PriceTagOcrResult(
                        salePrice = chosen.value,
                        originalPrice = effectiveOriginal,
                        discountAmount = derivedDiscount,
                        status = OcrStatus.SUCCESS,
                        reason = "single_plausible_sale_vs_original",
                    )
                }
            } else if (bestByValue.size > 1 && maxLineHeight > 0) {
                // Disambiguate ONLY if one candidate is clearly the largest bold price font (>= 1.35x taller than runner-up)
                val ranked = bestByValue.sortedByDescending { it.heightPx }
                val top = ranked[0]
                val runnerUp = ranked[1]
                if (top.heightPx >= (maxLineHeight * 0.75).toInt() &&
                    top.heightPx >= (runnerUp.heightPx * 1.35).toInt() &&
                    (top.hasCurrencySymbol || top.isStandaloneNumericLine)
                ) {
                    val derivedDiscount = (effectiveOriginal - top.value).takeIf { it > 0 }
                    return PriceTagOcrResult(
                        salePrice = top.value,
                        originalPrice = effectiveOriginal,
                        discountAmount = derivedDiscount,
                        status = OcrStatus.SUCCESS,
                        reason = "dominant_font_sale_vs_original",
                    )
                }
            }
        } else {
            // === Decision Rule 4: No originalPriceHint — require strict currency + promo context ===
            val strictCandidates = generalCandidates
                .filter { cand ->
                    cand.hasCurrencySymbol &&
                        cand.value != validDiscount &&
                        cand.value in 25..MAX_VALID_PRICE
                }
                .groupBy { it.value }
                .values
                .map { group -> group.maxBy { it.heightPx } }

            if (strictCandidates.size == 1 && hasPromoContext) {
                val chosen = strictCandidates.first()
                return PriceTagOcrResult(
                    salePrice = chosen.value,
                    originalPrice = null,
                    discountAmount = validDiscount,
                    status = OcrStatus.SUCCESS,
                    reason = "single_currency_with_promo_context",
                )
            }
        }

        // Uncertain or no reliable sale price found — never fabricate!
        return PriceTagOcrResult(
            salePrice = null,
            originalPrice = effectiveOriginal,
            discountAmount = validDiscount,
            status = OcrStatus.NO_PRICE,
            reason = "uncertain_or_ambiguous",
        )
    }

    private fun normalizeOcrText(raw: String): String {
        val sb = StringBuilder(raw.length)
        for (ch in raw) {
            val mapped = when (ch) {
                in '０'..'９' -> ('0'.code + (ch.code - '０'.code)).toChar()
                '，' -> ','
                '．' -> '.'
                '＄' -> '$'
                '：' -> ':'
                '＃' -> '#'
                '－', '—', '–', '−' -> '-'
                '～' -> '~'
                else -> ch
            }
            sb.append(mapped)
        }
        return sb.toString().replace(Regex("""\s+"""), " ").trim()
    }

    private fun isUnitPriceLine(line: String): Boolean {
        val lower = line.lowercase()
        return unitPriceKeywords.any { lower.contains(it) }
    }

    private fun stripNoiseTokens(line: String, cleanItemCode: String?): String {
        var s = line
        s = dateStripRegex.replace(s, " ")
        s = itemCodeStripRegex.replace(s, " ")
        s = decimalStripRegex.replace(s, " ")
        s = quantityUnitStripRegex.replace(s, " ")
        if (!cleanItemCode.isNullOrBlank()) {
            s = s.replace(cleanItemCode, " ")
        }
        return s.replace(Regex("""\s+"""), " ").trim()
    }

    private fun isPurePriceLine(text: String): Boolean {
        val cleaned = text.filter { ch ->
            !ch.isWhitespace() && ch != 'N' && ch != 'T' && ch != 'n' && ch != 't' &&
                ch != '$' && ch != '元' && ch != ','
        }
        return cleaned.isNotEmpty() && cleaned.all { it.isDigit() }
    }

    private fun parseAmount(token: String): Int? {
        val digits = token.replace(",", "").trim()
        if (digits.isEmpty() || digits.length > 6) return null
        return digits.toIntOrNull()
    }

    private fun isPlausiblePrice(value: Int, excludedNumbers: Set<Int>): Boolean {
        if (value !in MIN_VALID_PRICE..MAX_VALID_PRICE) return false
        if (value in excludedNumbers) return false
        // Reject bare calendar years (2020..2035)
        if (value in 2020..2035) return false
        return true
    }

    private fun isPlausibleSaleAgainstOriginal(salePrice: Int, originalPrice: Int): Boolean {
        if (salePrice !in MIN_VALID_PRICE until originalPrice) return false
        val discountRatio = (originalPrice - salePrice).toDouble() / originalPrice.toDouble()
        // Reject >80% off (usually unit price or missing trailing digit like 499 vs 4999)
        if (discountRatio > MAX_PLAUSIBLE_DISCOUNT_RATIO) return false
        // Reject tiny 1-2 NTD difference on expensive items (likely OCR noise)
        if (originalPrice >= 500 && (originalPrice - salePrice) < 5) return false
        return true
    }
}
