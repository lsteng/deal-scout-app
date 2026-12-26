package com.example

import com.example.data.DealCategory
import com.example.data.DealEntity
import com.example.data.ymdToEpochDay
import com.example.export.WeeklyDealExporter
import com.example.export.WeeklyExportFormat
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Calendar
import java.util.TimeZone

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class WeeklyDealExporterTest {

    private fun taipeiMillis(year: Int, month: Int, day: Int, hour: Int = 12, minute: Int = 0): Long {
        return Calendar.getInstance(TimeZone.getTimeZone("Asia/Taipei")).apply {
            clear()
            set(year, month - 1, day, hour, minute, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun makeDeal(
        id: String,
        title: String,
        itemCode: String? = null,
        salePrice: Int? = null,
        ocrSalePrice: Int? = null,
        originalPrice: Int? = 599,
        startDay: Long? = null,
        endDay: Long? = null,
        dateRangeText: String = "",
        reminderNote: String? = null,
        isProduct: Boolean = true,
    ): DealEntity = DealEntity(
        id = id,
        title = title,
        description = "說明 $title",
        imageUrl = "https://static.daybuy.tw/$id.jpg",
        salePrice = salePrice,
        ocrSalePrice = ocrSalePrice,
        originalPrice = originalPrice,
        itemCode = itemCode,
        category = DealCategory.SIGHTINGS.key,
        startDateEpochDay = startDay,
        endDateEpochDay = endDay,
        dateRangeText = dateRangeText,
        reminderNote = reminderNote,
        isProduct = isProduct,
    )

    @Test
    fun `computes Asia Taipei Monday-to-Sunday window accurately including Sunday edge case`() {
        // 2026-12-26 is Saturday -> Mon 2026-12-21 .. Sun 2026-12-27
        val satWindow = WeeklyDealExporter.currentTaipeiWeekWindow(taipeiMillis(2026, 12, 26, 14, 0))
        assertEquals("2026-12-26", satWindow.exportDateIso)
        assertEquals("2026-12-21", satWindow.weekStartIso)
        assertEquals("2026-12-27", satWindow.weekEndIso)

        // 2026-12-27 is Sunday -> still Mon 2026-12-21 .. Sun 2026-12-27
        val sunWindow = WeeklyDealExporter.currentTaipeiWeekWindow(taipeiMillis(2026, 12, 27, 23, 30))
        assertEquals("2026-12-27", sunWindow.exportDateIso)
        assertEquals("2026-12-21", sunWindow.weekStartIso)
        assertEquals("2026-12-27", sunWindow.weekEndIso)
    }

    @Test
    fun `exports valid JSON with strictly 5 fields, explicit nulls, and OCR-only price`() {
        val now = taipeiMillis(2026, 12, 26, 15, 0) // Week: 2026-12-21 .. 2026-12-27
        val deals = listOf(
            // Overlapping this week with OCR price and note
            makeDeal(
                id = "in_week_ocr",
                title = "台灣去骨清雞腿真空包",
                itemCode = "118583",
                ocrSalePrice = 479,
                startDay = ymdToEpochDay(2026, 12, 18),
                endDay = ymdToEpochDay(2026, 12, 24),
                dateRangeText = "2026/12/18 ~ 2026/12/24",
                reminderNote = "買 2 包",
            ),
            // In this week, has non-OCR salePrice=299 but NO ocrSalePrice -> ocrPrice MUST be null
            makeDeal(
                id = "in_week_missing_fields",
                title = "無貨號無備註商品",
                itemCode = null,
                salePrice = 299,
                ocrSalePrice = null,
                endDay = ymdToEpochDay(2026, 12, 27),
                dateRangeText = "",
                reminderNote = "   ",
            ),
            // Outside this week (last week) -> excluded
            makeDeal(
                id = "last_week",
                title = "上週過期商品",
                itemCode = "999999",
                ocrSalePrice = 199,
                startDay = ymdToEpochDay(2026, 12, 10),
                endDay = ymdToEpochDay(2026, 12, 20),
            ),
            // Outside this week (next week) -> excluded
            makeDeal(
                id = "next_week",
                title = "下週預告商品",
                startDay = ymdToEpochDay(2026, 12, 28),
                endDay = ymdToEpochDay(2027, 1, 3),
            ),
            // No dates at all -> excluded
            makeDeal(
                id = "no_date",
                title = "無期限商品",
                ocrSalePrice = 150,
            ),
        )

        val payload = WeeklyDealExporter.buildExportPayload(
            deals = deals,
            format = WeeklyExportFormat.JSON,
            nowMillis = now,
        )
        assertNotNull(payload)
        payload!!

        assertEquals("deal_scout_weekly_2026-12-26.json", payload.fileName)
        assertEquals(2, payload.itemCount)

        val root = JSONObject(payload.content)
        assertEquals("2026-12-26", root.getString("exportedAt"))
        assertEquals("Asia/Taipei", root.getString("timezone"))
        assertEquals("2026-12-21", root.getString("weekStart"))
        assertEquals("2026-12-27", root.getString("weekEnd"))
        assertEquals(2, root.getInt("count"))

        val items = root.getJSONArray("items")
        assertEquals(2, items.length())

        val first = items.getJSONObject(0)
        assertEquals(setOf("name", "itemCode", "ocrPrice", "deadline", "note"), first.keys().asSequence().toSet())
        assertEquals("台灣去骨清雞腿真空包", first.getString("name"))
        assertEquals("118583", first.getString("itemCode"))
        assertEquals(479, first.getInt("ocrPrice"))
        assertEquals("2026/12/18 ~ 2026/12/24", first.getString("deadline"))
        assertEquals("買 2 包", first.getString("note"))

        val second = items.getJSONObject(1)
        assertEquals(setOf("name", "itemCode", "ocrPrice", "deadline", "note"), second.keys().asSequence().toSet())
        assertEquals("無貨號無備註商品", second.getString("name"))
        assertTrue(second.isNull("itemCode"))
        assertTrue(second.isNull("ocrPrice"))
        assertEquals("優惠至 2026/12/27", second.getString("deadline"))
        assertTrue(second.isNull("note"))
    }

    @Test
    fun `exports Markdown table escaping pipes and newlines and handling missing values`() {
        val now = taipeiMillis(2026, 12, 26, 15, 0)
        val deals = listOf(
            makeDeal(
                id = "md_1",
                title = "BOSE 喇叭 | 黑色版\n第二行",
                itemCode = "159899",
                ocrSalePrice = 3999,
                endDay = ymdToEpochDay(2026, 12, 26),
                dateRangeText = "優惠至 2026/12/26",
                reminderNote = "內湖店 | 限量\r\n週六早上去看",
            ),
            makeDeal(
                id = "md_2",
                title = "缺值測試商品",
                itemCode = null,
                ocrSalePrice = null,
                endDay = ymdToEpochDay(2026, 12, 27),
                dateRangeText = "",
                reminderNote = null,
            ),
        )

        val payload = WeeklyDealExporter.buildExportPayload(
            deals = deals,
            format = WeeklyExportFormat.MARKDOWN,
            nowMillis = now,
        )
        assertNotNull(payload)
        payload!!

        assertEquals("deal_scout_weekly_2026-12-26.md", payload.fileName)
        assertTrue(payload.content.contains("| 商品名 | 貨號 | OCR 價格 | 期限 | 備註 |"))
        assertTrue(payload.content.contains("| --- | --- | --- | --- | --- |"))

        val dataRows = payload.content.lines().filter { it.startsWith("| ") }.drop(2)
        assertEquals(2, dataRows.size)

        // Row 1: pipes escaped as \| and newlines replaced with <br>
        assertEquals(
            "| BOSE 喇叭 \\| 黑色版<br>第二行 | 159899 | NT$3,999 | 優惠至 2026/12/26 | 內湖店 \\| 限量<br>週六早上去看 |",
            dataRows[0],
        )
        assertFalse(dataRows[0].contains("\n"))

        // Row 2: missing code, ocrPrice, note rendered as "—"
        assertEquals(
            "| 缺值測試商品 | — | — | 優惠至 2026/12/27 | — |",
            dataRows[1],
        )
    }

    @Test
    fun `returns null payload when no deals fall in current week`() {
        val now = taipeiMillis(2026, 12, 26, 15, 0)
        val outOfWeekDeals = listOf(
            makeDeal(
                id = "old",
                title = "舊商品",
                endDay = ymdToEpochDay(2026, 12, 10),
            )
        )
        assertNull(WeeklyDealExporter.buildExportPayload(outOfWeekDeals, WeeklyExportFormat.JSON, now))
        assertNull(WeeklyDealExporter.buildExportPayload(emptyList(), WeeklyExportFormat.MARKDOWN, now))
    }
}
