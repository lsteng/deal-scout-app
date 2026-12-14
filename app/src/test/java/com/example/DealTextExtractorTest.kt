package com.example

import com.example.data.DealCategory
import com.example.data.ExpiryStatus
import com.example.data.ymdToEpochDay
import com.example.scraper.DayBuyScraper
import com.example.scraper.DealTextExtractor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DealTextExtractorTest {

    @Test
    fun extractsPricesDiscountItemCodeStoreAndActiveExpiry() {
        val meta = DealTextExtractor.extract(
            title = "【目擊】科克蘭無鹽綜合堅果 #123456 內湖店特價 $479 現折 $120",
            body = "優惠期間：2026/11/16 ~ 2026/11/26，原價 $599，現場目擊架上存貨充足。",
            sourceUrl = "https://www.daybuy.tw/costco/hypermarket-news/12345/",
        )

        assertEquals(479, meta.salePrice)
        assertEquals(599, meta.originalPrice)
        assertEquals(120, meta.discountAmount)
        assertEquals("123456", meta.itemCode)
        assertEquals("好市多內湖店", meta.storeName)
        assertEquals(DealCategory.SIGHTINGS, meta.category)
        assertEquals(ymdToEpochDay(2026, 11, 16), meta.startDateEpochDay)
        assertEquals(ymdToEpochDay(2026, 11, 26), meta.endDateEpochDay)
        assertFalse(meta.isMarkedEnded)
    }

    @Test
    fun distinguishesExpiredAndActiveDealsAccurately() {
        val scraper = DayBuyScraper()
        val html = """
            <html><body>
              <article class="post">
                <h2><a href="https://www.daybuy.tw/costco/hypermarket-news/active-item">好市多賣場目擊 鮮奶特價 $239 現折 $40</a></h2>
                <img data-src="https://www.daybuy.tw/uploads/milk.jpg" />
                <p>優惠期間 2026/11/15 ~ 2026/11/25 中和店</p>
              </article>
              <article class="post">
                <h2><a href="https://www.daybuy.tw/costco/old-item">會員皮夾 衛生紙優惠 原價 $389 現折 $70</a></h2>
                <img src="https://www.daybuy.tw/uploads/tissue.jpg" />
                <p>特價期間 2026/10/01 ~ 2026/10/10 全台好市多</p>
              </article>
            </body></html>
        """.trimIndent()

        val deals = scraper.parseHtmlListing(
            html = html,
            baseUrl = DayBuyScraper.HYPERMARKET_NEWS_URL,
            defaultCategory = DealCategory.SIGHTINGS,
        )
        assertEquals(2, deals.size)

        val today = ymdToEpochDay(2026, 11, 20)
        val activeDeal = deals.first { it.title.contains("鮮奶") }
        val expiredDeal = deals.first { it.title.contains("衛生紙") }

        assertFalse(activeDeal.isExpired(today))
        assertEquals(ExpiryStatus.ACTIVE, activeDeal.expiryStatus(today))
        assertEquals("https://www.daybuy.tw/uploads/milk.jpg", activeDeal.imageUrl)

        assertTrue(expiredDeal.isExpired(today))
        assertEquals(ExpiryStatus.EXPIRED, expiredDeal.expiryStatus(today))
        assertEquals(319, expiredDeal.salePrice)
        assertEquals(DealCategory.COSTCO, expiredDeal.categoryEnum)
        assertNotNull(expiredDeal.endDateEpochDay)
    }

    @Test
    fun extractsMultipleProductItemsWithImagesLinksAndPricesFromArticle() {
        val scraper = DayBuyScraper()
        val articleHtml = """
            <article class="entry-content">
              <figure>
                <a href="https://www.daybuy.tw/costco/product-coffee-991122/">
                  <img src="https://www.daybuy.tw/uploads/coffee.jpg" />
                </a>
                <figcaption>星巴克黃金烘焙咖啡豆 #991122 特價 $549 原價 $699 現折 $150</figcaption>
              </figure>
              <figure>
                <a href="https://www.daybuy.tw/costco/product-oliveoil/">
                  <img data-src="https://www.daybuy.tw/uploads/oliveoil.jpg" />
                </a>
                <figcaption>科克蘭特級初榨橄欖油 2L 特價 $619 現折 $100</figcaption>
              </figure>
            </article>
        """.trimIndent()

        val doc = org.jsoup.Jsoup.parse(articleHtml, "https://www.daybuy.tw/costco/280607/")
        val items = scraper.extractProductItemsFromContent(
            contentRoot = doc.selectFirst("article")!!,
            sourceUrl = "https://www.daybuy.tw/costco/280607/",
        )

        assertEquals(2, items.size)
        assertEquals("https://www.daybuy.tw/uploads/coffee.jpg", items[0].imageUrl)
        assertEquals("https://www.daybuy.tw/costco/product-coffee-991122/", items[0].detailUrl)
        assertEquals(549, items[0].salePrice)
        assertEquals(150, items[0].discountAmount)
        assertEquals("991122", items[0].itemCode)

        assertEquals("https://www.daybuy.tw/uploads/oliveoil.jpg", items[1].imageUrl)
        assertEquals("https://www.daybuy.tw/costco/product-oliveoil/", items[1].detailUrl)
        assertEquals(619, items[1].salePrice)
        assertEquals(100, items[1].discountAmount)
    }

    @Test
    fun parsesLevel3ProductPageIntoMultiTypeArticleBlocks() {
        val scraper = DayBuyScraper()
        val productHtml = """
            <html>
              <head><meta property="og:image" content="https://www.daybuy.tw/uploads/cover.jpg" /></head>
              <body>
                <article>
                  <h1>星巴克黃金烘焙咖啡豆 #991122 特價 $549</h1>
                  <div class="entry-content">
                    <h2>商品特色介紹</h2>
                    <p>原價 $699，本檔期現折 $150，優惠期間 2026/11/16 ~ 2026/11/26。</p>
                    <figure>
                      <img src="https://www.daybuy.tw/uploads/coffee_detail.jpg" />
                      <figcaption>賣場架上實拍標價牌</figcaption>
                    </figure>
                    <ul>
                      <li>容量：1.13 公斤</li>
                      <li>烘焙度：淺焙黃金烘焙</li>
                    </ul>
                    <table>
                      <tr><th>項目</th><th>價格</th></tr>
                      <tr><td>原價</td><td>$699</td></tr>
                      <tr><td>特價</td><td>$549</td></tr>
                    </table>
                    <blockquote>網友回報內湖店貨量充足。</blockquote>
                  </div>
                </article>
              </body>
            </html>
        """.trimIndent()

        val page = scraper.parseProductArticleHtml(
            html = productHtml,
            url = "https://www.daybuy.tw/costco/product-coffee-991122/",
        )

        assertEquals(549, page.salePrice)
        assertEquals(699, page.originalPrice)
        assertEquals(150, page.discountAmount)
        assertEquals("991122", page.itemCode)
        assertTrue(page.blocks.any { it is com.example.scraper.ArticleBlock.Heading })
        assertTrue(page.blocks.any { it is com.example.scraper.ArticleBlock.Paragraph })
        assertTrue(page.blocks.any { it is com.example.scraper.ArticleBlock.Image })
        assertTrue(page.blocks.any { it is com.example.scraper.ArticleBlock.BulletList })
        assertTrue(page.blocks.any { it is com.example.scraper.ArticleBlock.SpecTable })
        assertTrue(page.blocks.any { it is com.example.scraper.ArticleBlock.Quote })
    }
}
