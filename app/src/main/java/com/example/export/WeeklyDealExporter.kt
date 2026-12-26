package com.example.export

import com.example.data.DealCategory
import com.example.data.DealEntity
import com.example.data.epochDayToYmdString
import com.example.data.formatNumber
import com.example.data.ymdToEpochDay
import com.example.scraper.DayBuyProductParser
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

enum class WeeklyExportFormat(
    val label: String,
    val extension: String,
    val mimeType: String,
) {
    JSON(label = "JSON (.json)", extension = "json", mimeType = "application/json"),
    MARKDOWN(label = "Markdown (.md)", extension = "md", mimeType = "text/markdown"),
}

data class WeeklyDateWindow(
    val exportEpochDay: Long,
    val weekStartEpochDay: Long,
    val weekEndEpochDay: Long,
) {
    val exportDateIso: String get() = epochDayToIsoString(exportEpochDay)
    val weekStartIso: String get() = epochDayToIsoString(weekStartEpochDay)
    val weekEndIso: String get() = epochDayToIsoString(weekEndEpochDay)
    val weekRangeDisplay: String
        get() = "${epochDayToYmdString(weekStartEpochDay)} ~ ${epochDayToYmdString(weekEndEpochDay)}"
}

data class WeeklyExportItem(
    val name: String,
    val itemCode: String?,
    val ocrPrice: Int?,
    val deadline: String?,
    val note: String?,
)

data class WeeklyExportPayload(
    val format: WeeklyExportFormat,
    val window: WeeklyDateWindow,
    val fileName: String,
    val mimeType: String,
    val content: String,
    val itemCount: Int,
)

/**
 * Builds and serializes the current-week deal list (Asia/Taipei, Monday through Sunday)
 * into valid JSON or Markdown table format.
 *
 * Each exported item strictly includes only:
 * - name (商品名)
 * - itemCode (貨號)
 * - ocrPrice (OCR 辨識優惠價; null in JSON / "—" in Markdown when absent)
 * - deadline (期限)
 * - note (備註)
 */
object WeeklyDealExporter {

    private const val TAIPEI_TZ_ID = "Asia/Taipei"
    const val MARKDOWN_EMPTY_PLACEHOLDER = "—"

    fun currentTaipeiWeekWindow(nowMillis: Long = System.currentTimeMillis()): WeeklyDateWindow {
        val tz = TimeZone.getTimeZone(TAIPEI_TZ_ID)
        val cal = Calendar.getInstance(tz).apply {
            timeInMillis = nowMillis
        }
        val todayEpochDay = ymdToEpochDay(
            cal.get(Calendar.YEAR),
            cal.get(Calendar.MONTH) + 1,
            cal.get(Calendar.DAY_OF_MONTH),
        )
        // Map Calendar.DAY_OF_WEEK (Sun=1, Mon=2, ..., Sat=7) to offset from Monday (Mon=0, ..., Sun=6)
        val dayOfWeek = cal.get(Calendar.DAY_OF_WEEK)
        val daysSinceMonday = if (dayOfWeek == Calendar.SUNDAY) 6 else (dayOfWeek - Calendar.MONDAY)
        val weekStart = todayEpochDay - daysSinceMonday.toLong()
        val weekEnd = weekStart + 6L
        return WeeklyDateWindow(
            exportEpochDay = todayEpochDay,
            weekStartEpochDay = weekStart,
            weekEndEpochDay = weekEnd,
        )
    }

    fun filterWeeklyDeals(
        deals: List<DealEntity>,
        window: WeeklyDateWindow = currentTaipeiWeekWindow(),
    ): List<DealEntity> {
        return deals
            .filter { deal -> isEligibleProductDeal(deal) && fallsInWeek(deal, window) }
            .sortedWith(
                compareBy<DealEntity> { it.endDateEpochDay ?: it.startDateEpochDay ?: Long.MAX_VALUE }
                    .thenByDescending { it.publishedAtMillis }
                    .thenBy { it.id }
            )
    }

    fun toExportItems(deals: List<DealEntity>): List<WeeklyExportItem> {
        return deals.map { deal ->
            WeeklyExportItem(
                name = deal.title.trim(),
                itemCode = deal.itemCode?.trim()?.takeIf { it.isNotBlank() },
                ocrPrice = deal.ocrSalePrice,
                deadline = resolveDeadlineText(deal),
                note = deal.reminderNote?.trim()?.takeIf { it.isNotBlank() },
            )
        }
    }

    fun buildFileName(
        window: WeeklyDateWindow,
        format: WeeklyExportFormat,
    ): String = "deal_scout_weekly_${window.exportDateIso}.${format.extension}"

    fun buildExportPayload(
        deals: List<DealEntity>,
        format: WeeklyExportFormat,
        nowMillis: Long = System.currentTimeMillis(),
    ): WeeklyExportPayload? {
        val window = currentTaipeiWeekWindow(nowMillis)
        val weeklyDeals = filterWeeklyDeals(deals, window)
        if (weeklyDeals.isEmpty()) return null
        val items = toExportItems(weeklyDeals)
        val content = when (format) {
            WeeklyExportFormat.JSON -> formatAsJson(items, window)
            WeeklyExportFormat.MARKDOWN -> formatAsMarkdown(items, window)
        }
        return WeeklyExportPayload(
            format = format,
            window = window,
            fileName = buildFileName(window, format),
            mimeType = format.mimeType,
            content = content,
            itemCount = items.size,
        )
    }

    fun formatAsJson(
        items: List<WeeklyExportItem>,
        window: WeeklyDateWindow,
    ): String {
        val itemsArray = JSONArray()
        items.forEach { item ->
            val obj = JSONObject()
            obj.put("name", item.name)
            obj.put("itemCode", item.itemCode ?: JSONObject.NULL)
            obj.put("ocrPrice", item.ocrPrice ?: JSONObject.NULL)
            obj.put("deadline", item.deadline ?: JSONObject.NULL)
            obj.put("note", item.note ?: JSONObject.NULL)
            itemsArray.put(obj)
        }
        val root = JSONObject().apply {
            put("exportedAt", window.exportDateIso)
            put("timezone", TAIPEI_TZ_ID)
            put("weekStart", window.weekStartIso)
            put("weekEnd", window.weekEndIso)
            put("count", items.size)
            put("items", itemsArray)
        }
        return root.toString(2)
    }

    fun formatAsMarkdown(
        items: List<WeeklyExportItem>,
        window: WeeklyDateWindow,
    ): String {
        return buildString {
            appendLine("# 賣場優惠情報 當週清單（${window.weekStartIso} ~ ${window.weekEndIso}）")
            appendLine()
            appendLine("匯出日期：${window.exportDateIso}（$TAIPEI_TZ_ID） · 共 ${items.size} 筆")
            appendLine()
            appendLine("| 商品名 | 貨號 | OCR 價格 | 期限 | 備註 |")
            appendLine("| --- | --- | --- | --- | --- |")
            items.forEach { item ->
                val nameCell = escapeMarkdownCell(item.name).ifBlank { MARKDOWN_EMPTY_PLACEHOLDER }
                val codeCell = item.itemCode?.let { escapeMarkdownCell(it) } ?: MARKDOWN_EMPTY_PLACEHOLDER
                val priceCell = item.ocrPrice?.let { "NT$${formatNumber(it)}" } ?: MARKDOWN_EMPTY_PLACEHOLDER
                val deadlineCell = item.deadline?.let { escapeMarkdownCell(it) } ?: MARKDOWN_EMPTY_PLACEHOLDER
                val noteCell = item.note?.let { escapeMarkdownCell(it) } ?: MARKDOWN_EMPTY_PLACEHOLDER
                appendLine("| $nameCell | $codeCell | $priceCell | $deadlineCell | $noteCell |")
            }
        }
    }

    fun escapeMarkdownCell(raw: String): String {
        return raw
            .replace("\r\n", "\n")
            .replace("\r", "\n")
            .replace("|", "\\|")
            .replace("\n", "<br>")
            .trim()
    }

    private fun isEligibleProductDeal(deal: DealEntity): Boolean {
        return deal.categoryEnum == DealCategory.MANUAL ||
            (deal.isProduct &&
                deal.hasVisualOrPriceData() &&
                !DayBuyProductParser.isRoundupArticleTitle(deal.title))
    }

    private fun fallsInWeek(deal: DealEntity, window: WeeklyDateWindow): Boolean {
        val start = deal.startDateEpochDay
        val end = deal.endDateEpochDay
        return when {
            start != null && end != null -> {
                val rangeStart = minOf(start, end)
                val rangeEnd = maxOf(start, end)
                rangeStart <= window.weekEndEpochDay && rangeEnd >= window.weekStartEpochDay
            }
            end != null -> end in window.weekStartEpochDay..window.weekEndEpochDay
            start != null -> start in window.weekStartEpochDay..window.weekEndEpochDay
            else -> false
        }
    }

    private fun resolveDeadlineText(deal: DealEntity): String? {
        val explicit = deal.dateRangeText.trim()
        if (explicit.isNotBlank()) return explicit
        val start = deal.startDateEpochDay
        val end = deal.endDateEpochDay
        return when {
            start != null && end != null -> "${epochDayToYmdString(start)} ~ ${epochDayToYmdString(end)}"
            end != null -> "優惠至 ${epochDayToYmdString(end)}"
            start != null -> epochDayToYmdString(start)
            else -> null
        }
    }
}

private fun epochDayToIsoString(epochDay: Long): String {
    return epochDayToYmdString(epochDay).replace('/', '-')
}
