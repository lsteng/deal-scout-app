package com.example

import com.example.data.DealCategory
import com.example.ocr.OcrStatus
import com.example.ocr.OcrTextLine
import com.example.ocr.PriceTagTextParser
import com.example.scraper.DayBuyProductParser
import com.example.scraper.RoundupArticleCandidate
import org.jsoup.Jsoup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class PriceTagOcrAndPairingTest {

    @Test
    fun `pairs warehouse price-tag photo reliably from 290420-style HTML without mis-pairing`() {
        val html = """
            <html>
              <body>
                <div class="elementor-column penci-ercol-50">
                  <h1>Costco好市多 2026/12/19(六) 現場優惠情報</h1>
                  <div class="elementor-widget-container">
                    <p><img src="https://static.daybuy.tw/wp-content/uploads/2026/12/costco_sat_cover_20261219.jpg" /></p>
                    <p>今天好市多現場目擊多款隱藏特價商品整理如下。</p>
                    <table><tr><th>近期優惠情報</th></tr></table>

                    <p><img src="https://static.daybuy.tw/wp-content/uploads/2026/12/LINE_ALBUM_第二檔_261218_1.jpg" /></p>
                    <p><a href="https://www.daybuy.tw/costco/81651/">台灣去骨清雞腿真空包 #118583</a></p>

                    <p></p>
                    <div class="ad-slot"></div>
                    <img src="https://static.daybuy.tw/wp-content/uploads/2026/12/LINE_ALBUM_第二檔_261218_2.jpg" />
                    <p><a href="https://www.daybuy.tw/costco/36251/">RED DRAGON 紅龍冷凍紅燒牛肉麵 #91855</a></p>

                    <!-- Product with NO preceding price-tag photo must stay null (never steal previous photo!) -->
                    <p><a href="https://www.daybuy.tw/costco/255529/">BOSE 藍牙喇叭 #159899</a></p>

                    <!-- Promo banner after last product must never be paired -->
                    <p>美式賣場(新品/優惠)最速報Telegram頻道歡迎加入追蹤每日最新情報 <img src="https://static.daybuy.tw/wp-content/uploads/2021/05/050453jggegcmeweewmvbc.jpg" /></p>
                  </div>
                </div>
              </body>
            </html>
        """.trimIndent()

        val articleUrl = "https://www.daybuy.tw/costco/290420/"
        val candidate = RoundupArticleCandidate(
            url = articleUrl,
            title = "Costco好市多 2026/12/19(六) 現場優惠情報",
            defaultCategory = DealCategory.SIGHTINGS,
            publishedAtMillis = 1_766_100_000_000L,
        )

        val result = DayBuyProductParser.extractProductLinksFromArticleHtml(
            html = html,
            articleUrl = articleUrl,
            articleCandidate = candidate,
        )

        assertEquals(3, result.productLinks.size)
        val byUrl = result.productLinks.associateBy { it.productUrl }

        assertEquals(
            "https://static.daybuy.tw/wp-content/uploads/2026/12/LINE_ALBUM_第二檔_261218_1.jpg",
            byUrl["https://www.daybuy.tw/costco/81651/"]?.priceTagImageUrl,
        )
        assertEquals(
            "https://static.daybuy.tw/wp-content/uploads/2026/12/LINE_ALBUM_第二檔_261218_2.jpg",
            byUrl["https://www.daybuy.tw/costco/36251/"]?.priceTagImageUrl,
        )
        // Must NOT mis-pair photo #2 to BOSE #159899!
        assertNull(byUrl["https://www.daybuy.tw/costco/255529/"]?.priceTagImageUrl)
    }

    @Test
    fun `cover photo is never paired even if immediately before first product link`() {
        val html = """
            <div id="div_left">
              <h1>Costco好市多 2026/12/19(六) 現場優惠情報</h1>
              <div class="entry-content">
                <p><img src="https://static.daybuy.tw/wp-content/uploads/2026/12/costco_sat_cover_20261219.jpg" /></p>
                <p><a href="https://www.daybuy.tw/costco/81651/">台灣去骨清雞腿真空包 #118583</a></p>
              </div>
            </div>
        """.trimIndent()

        val result = DayBuyProductParser.extractProductLinksFromArticleHtml(
            html = html,
            articleUrl = "https://www.daybuy.tw/costco/290420/",
            articleCandidate = RoundupArticleCandidate(
                url = "https://www.daybuy.tw/costco/290420/",
                title = "Costco好市多 2026/12/19(六) 現場優惠情報",
                defaultCategory = DealCategory.SIGHTINGS,
                publishedAtMillis = 1_766_100_000_000L,
            ),
        )

        assertEquals(1, result.productLinks.size)
        assertNull(result.productLinks.first().priceTagImageUrl)
    }

    @Test
    fun `extracts historical prices table from product page`() {
        val productHtml = """
            <div id="div_left">
              <h1>台灣去骨清雞腿真空包 #118583</h1>
              <table>
                <thead><tr><th colspan="2">商品訊息</th></tr></thead>
                <tbody><tr><td>原價:</td><td>599 元</td></tr></tbody>
              </table>
              <table>
                <thead><tr><th colspan="2">歷史價格</th></tr></thead>
                <tbody>
                  <tr><td>2026/03/09</td><td>599</td></tr>
                  <tr><td>2025/11/02</td><td>569 元</td></tr>
                </tbody>
              </table>
            </div>
        """.trimIndent()

        val doc = Jsoup.parse(productHtml, "https://www.daybuy.tw/costco/81651/")
        val entries = DayBuyProductParser.extractPriceHistoryEntries(doc.body())
        assertEquals(2, entries.size)
        assertEquals("2026/03/09", entries[0].date)
        assertEquals("NT$599", entries[0].priceText)
        assertEquals(599, entries[0].priceAmount)
        assertEquals("2025/11/02", entries[1].date)
        assertEquals("NT$569", entries[1].priceText)
        assertEquals(569, entries[1].priceAmount)
    }

    @Test
    fun `ocr parser validates classic Costco yellow tag arithmetic and ignores unit price, date, and item code`() {
        val lines = listOf(
            OcrTextLine("118583", heightPx = 30),
            OcrTextLine("台灣去骨清雞腿真空包 2.4KG", heightPx = 36),
            OcrTextLine("每公斤 199.5", heightPx = 22),
            OcrTextLine("原價 599", heightPx = 34),
            OcrTextLine("折價 -120", heightPx = 34),
            OcrTextLine("$479", heightPx = 120),
            OcrTextLine("優惠期間 2026/12/14 ~ 2026/12/20", heightPx = 22),
        )

        val result = PriceTagTextParser.parse(
            lines = lines,
            originalPriceHint = 599,
            itemCodeHint = "118583",
        )

        assertEquals(OcrStatus.SUCCESS, result.status)
        assertEquals(479, result.salePrice)
        assertEquals(120, result.discountAmount)
    }

    @Test
    fun `ocr parser rejects implausible truncated price over 80 percent off`() {
        val lines = listOf(
            OcrTextLine("#159899 BOSE 藍牙喇叭", heightPx = 32),
            OcrTextLine("$499", heightPx = 110), // OCR missed trailing digit of 4,999!
            OcrTextLine("優惠期間 2026/12/19 ~ 2026/12/25", heightPx = 22),
        )

        val result = PriceTagTextParser.parse(
            lines = lines,
            originalPriceHint = 4999,
            itemCodeHint = "159899",
        )

        assertEquals(OcrStatus.NO_PRICE, result.status)
        assertNull(result.salePrice)
    }

    @Test
    fun `ocr parser ignores unit prices and never fabricates sale price when unclear`() {
        val lines = listOf(
            OcrTextLine("91855 紅龍冷凍紅燒牛肉麵 4入", heightPx = 30),
            OcrTextLine("每包 119.8", heightPx = 26),
            OcrTextLine("每100公克 24.5", heightPx = 24),
            OcrTextLine("2026/12/19", heightPx = 22),
        )

        val result = PriceTagTextParser.parse(
            lines = lines,
            originalPriceHint = 549,
            itemCodeHint = "91855",
        )

        assertEquals(OcrStatus.NO_PRICE, result.status)
        assertNull(result.salePrice)
    }

    @Test
    fun `ocr parser picks dominant bold sale price when compared against product page original price`() {
        val lines = listOf(
            OcrTextLine("154022", heightPx = 28),
            OcrTextLine("大金變頻冷暖大關", heightPx = 34),
            OcrTextLine("每台 36,999", heightPx = 22), // excluded by 每台
            OcrTextLine("3,999", heightPx = 140),
            OcrTextLine("原價 4,999", heightPx = 36),
        )

        val result = PriceTagTextParser.parse(
            lines = lines,
            originalPriceHint = 4999,
            itemCodeHint = "154022",
        )

        assertEquals(OcrStatus.SUCCESS, result.status)
        assertNotNull(result.salePrice)
        assertEquals(3999, result.salePrice)
        assertEquals(1000, result.discountAmount)
    }
}
