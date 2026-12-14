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

    @Test
    fun originalPriceOnlyDoesNotFabricateFakeSalePrice() {
        val meta = DealTextExtractor.extract(
            title = "BOSE SoundLink Flex 藍牙喇叭 #255529",
            body = "商品訊息\n原價: 4999 元\n貨號: 1456789\n更新時間: 2026/11/20 10:30\n會員年費 1350 元起，滿 2000 元免運。",
            sourceUrl = "https://www.daybuy.tw/costco/255529/",
        )

        assertEquals(4999, meta.originalPrice)
        org.junit.Assert.assertNull(meta.salePrice)
        org.junit.Assert.assertNull(meta.discountAmount)
        assertEquals("原價 NT$4,999", meta.priceText)
        assertEquals("255529", meta.itemCode)
        assertEquals("2026/11/20 10:30", meta.updatedAtText)
    }

    @Test
    fun parsesColonPriceFormatAndComputesDiscountFromOriginalPrice() {
        val meta = DealTextExtractor.extract(
            title = "科克蘭冷凍藍莓 #112233",
            body = "商品訊息\n價格：399元\n原價: 499 元",
            sourceUrl = "https://www.daybuy.tw/costco/301001/",
        )

        assertEquals(399, meta.salePrice)
        assertEquals(499, meta.originalPrice)
        assertEquals(100, meta.discountAmount)
        assertEquals("112233", meta.itemCode)
    }

    @Test
    fun tier2RoundupExtractsProductLinksAndExcludesNavAndSelfLinks() {
        val articleUrl = "https://www.daybuy.tw/costco/288747/"
        val html = """
            <html>
              <head>
                <meta property="article:published_time" content="2026-11-22T09:00:00+08:00" />
              </head>
              <body>
                <header><nav><a href="https://www.daybuy.tw/costco/999999/">導覽推薦</a></nav></header>
                <article>
                  <h1>2026/11/20 ~ 2026/11/30 好市多賣場目擊優惠整理</h1>
                  <div class="entry-content">
                    <p>本週優惠期間 2026/11/20 ~ 2026/11/30，整理如下：</p>
                    <ul>
                      <li><a href="https://www.daybuy.tw/costco/255529/">BOSE 藍牙喇叭 #1456789</a></li>
                      <li><a href="/costco/255530/">科克蘭無鹽腰果 #887766 特價 $459</a></li>
                      <li><a href="https://www.daybuy.tw/costco/288747/">本文連結（應排除）</a></li>
                      <li><a href="https://www.daybuy.tw/costco/category/food/">分類頁（應排除）</a></li>
                    </ul>
                    <div class="related-posts">
                      <a href="https://www.daybuy.tw/costco/111111/">相關文章（應排除）</a>
                    </div>
                  </div>
                </article>
              </body>
            </html>
        """.trimIndent()

        val articleCandidate = com.example.scraper.RoundupArticleCandidate(
            url = articleUrl,
            title = "好市多賣場目擊優惠整理",
            defaultCategory = DealCategory.SIGHTINGS,
            publishedAtMillis = 1_700_000_000_000L,
        )
        val result = com.example.scraper.DayBuyProductParser.extractProductLinksFromArticleHtml(
            html = html,
            articleUrl = articleUrl,
            articleCandidate = articleCandidate,
        )

        assertEquals(2, result.productLinks.size)
        assertEquals("https://www.daybuy.tw/costco/255529/", result.productLinks[0].productUrl)
        assertEquals("1456789", result.productLinks[0].itemCode)
        assertEquals("https://www.daybuy.tw/costco/255530/", result.productLinks[1].productUrl)
        assertEquals("887766", result.productLinks[1].itemCode)
        assertEquals(459, result.productLinks[1].inlineSalePrice)
        assertEquals(ymdToEpochDay(2026, 11, 30), result.productLinks[0].inheritedEndDay)
    }

    @Test
    fun tier3ProductPagePrefersOgImageAndSupportsLazySrcsetAndRelativeFallback() {
        val candidate = com.example.scraper.ProductLinkCandidate(
            productUrl = "https://www.daybuy.tw/costco/255529/",
            linkTitle = "BOSE 藍牙喇叭 #1456789",
            itemCode = "1456789",
            previewImageUrl = null,
            inlineSalePrice = null,
            inlineOriginalPrice = null,
            inlineDiscountAmount = null,
            sourceArticleUrl = "https://www.daybuy.tw/costco/288747/",
            sourceArticleTitle = "本週目擊情報",
            inheritedCategory = DealCategory.SIGHTINGS,
            inheritedStoreName = "全台好市多",
            inheritedStartDay = ymdToEpochDay(2026, 11, 20),
            inheritedEndDay = ymdToEpochDay(2026, 11, 30),
            inheritedDateRangeText = "2026/11/20 ~ 2026/11/30",
            inheritedIsMarkedEnded = false,
            inheritedPublishedAtMillis = 1_795_000_000_000L,
            hasItemCodeInLink = true,
        )

        val boseHtml = """
            <html>
              <head>
                <meta property="og:image" content="https://www.daybuy.tw/wp-content/uploads/bose_real.jpg" />
              </head>
              <body>
                <article>
                  <h1>BOSE SoundLink Flex 藍牙喇叭 - daybuy 今購百科</h1>
                  <div class="entry-content">
                    <img src="/wp-content/uploads/site-logo.png" />
                    <img data-lazy-src="/wp-content/uploads/bose_angle2.jpg" srcset="/wp-content/uploads/bose_small.jpg 300w, /wp-content/uploads/bose_large.jpg 1024w" />
                    <table>
                      <tr><th>商品訊息</th><th>內容</th></tr>
                      <tr><td>原價</td><td>4999 元</td></tr>
                      <tr><td>貨號</td><td>1456789</td></tr>
                      <tr><td>更新時間</td><td>2026/11/21 08:15</td></tr>
                    </table>
                  </div>
                </article>
              </body>
            </html>
        """.trimIndent()

        val entity = com.example.scraper.DayBuyProductParser.parseProductPageAsDealEntity(
            html = boseHtml,
            finalUrl = "https://www.daybuy.tw/costco/255529/",
            candidate = candidate,
            nowMillis = 1_795_100_000_000L,
        )

        assertNotNull(entity)
        assertEquals("BOSE SoundLink Flex 藍牙喇叭", entity!!.title)
        assertEquals("https://www.daybuy.tw/wp-content/uploads/bose_real.jpg", entity.imageUrl)
        assertTrue(entity.galleryList.contains("https://www.daybuy.tw/wp-content/uploads/bose_angle2.jpg"))
        assertFalse(entity.galleryList.any { it.contains("site-logo") })
        assertEquals(4999, entity.originalPrice)
        org.junit.Assert.assertNull(entity.salePrice)
        assertEquals("原價 NT$4,999", entity.displayPriceSummary())
        assertEquals("1456789", entity.itemCode)
        assertEquals("2026/11/21 08:15", entity.updatedAtText)
        assertEquals(ymdToEpochDay(2026, 11, 30), entity.endDateEpochDay)
        assertTrue(entity.isProduct)

        // Test fallback when og:image is missing and only srcset + relative path exists
        val noOgHtml = """
            <html><body><article>
              <h1>科克蘭衛生紙</h1>
              <div class="entry-content">
                <img src="/images/logo.png" />
                <img srcset="/uploads/tissue_400.jpg 400w, /uploads/tissue_1200.jpg 1200w" />
                <p>價格：389元</p>
              </div>
            </article></body></html>
        """.trimIndent()
        val entity2 = com.example.scraper.DayBuyProductParser.parseProductPageAsDealEntity(
            html = noOgHtml,
            finalUrl = "https://www.daybuy.tw/costco/300001/",
            candidate = candidate.copy(productUrl = "https://www.daybuy.tw/costco/300001/", itemCode = null),
        )
        assertNotNull(entity2)
        assertEquals("https://www.daybuy.tw/uploads/tissue_1200.jpg", entity2!!.imageUrl)
        assertEquals(389, entity2.salePrice)
    }

    @Test
    fun deduplicatesProductsByItemCodeOrUrlKeepingLatestArticleDate() {
        val older = com.example.scraper.ProductLinkCandidate(
            productUrl = "https://www.daybuy.tw/costco/255529/",
            linkTitle = "BOSE 喇叭",
            itemCode = "1456789",
            previewImageUrl = null,
            inlineSalePrice = null,
            inlineOriginalPrice = 4999,
            inlineDiscountAmount = null,
            sourceArticleUrl = "https://www.daybuy.tw/costco/280001/",
            sourceArticleTitle = "舊文章",
            inheritedCategory = DealCategory.COSTCO,
            inheritedStoreName = "全台好市多",
            inheritedStartDay = ymdToEpochDay(2026, 11, 1),
            inheritedEndDay = ymdToEpochDay(2026, 11, 10),
            inheritedDateRangeText = "2026/11/01 ~ 2026/11/10",
            inheritedIsMarkedEnded = false,
            inheritedPublishedAtMillis = 1_000L,
            hasItemCodeInLink = true,
        )
        val newer = older.copy(
            sourceArticleUrl = "https://www.daybuy.tw/costco/288747/",
            sourceArticleTitle = "新文章",
            inheritedStartDay = ymdToEpochDay(2026, 11, 20),
            inheritedEndDay = ymdToEpochDay(2026, 11, 30),
            inheritedDateRangeText = "2026/11/20 ~ 2026/11/30",
            inheritedPublishedAtMillis = 2_000L,
        )

        val deduped = com.example.scraper.DayBuyProductParser.deduplicateProductCandidates(
            candidates = listOf(older, newer),
            maxProducts = 60,
        )

        assertEquals(1, deduped.size)
        assertEquals("新文章", deduped[0].sourceArticleTitle)
        assertEquals(ymdToEpochDay(2026, 11, 30), deduped[0].inheritedEndDay)
        assertEquals(4999, deduped[0].inlineOriginalPrice)
    }

    @Test
    fun tier2DoesNotRejectLinksWhenMainOrArticleHasSidebarOrCommentsClasses() {
        val articleUrl = "https://www.daybuy.tw/costco/288747/"
        val html = """
            <html>
              <body class="single-post has-sidebar right-sidebar">
                <header class="site-header"><nav><a href="https://www.daybuy.tw/costco/999999/">導覽</a></nav></header>
                <main id="content" class="site-main has-sidebar">
                  <article class="post status-publish comments-open">
                    <header class="entry-header">
                      <h1>Costco好市多 2026/12/12(六) 現場優惠情報</h1>
                    </header>
                    <div class="entry-content">
                      <p>今日目擊整理共 133 項：</p>
                      <div class="related-products">
                        <div class="product-row">
                          <a href="https://www.daybuy.tw/costco/255529/">
                            <img data-src="https://www.daybuy.tw/wp-content/uploads/bose.jpg" alt="BOSE SoundLink Flex 藍牙喇叭" />
                          </a>
                          <span>#159899 BOSE SoundLink Flex 藍牙喇叭</span>
                          <a href="https://www.daybuy.tw/costco/255529/">看詳情</a>
                        </div>
                        <p><a href="https://www.daybuy.tw/costco/255531/">科克蘭特級初榨橄欖油 #114455</a></p>
                      </div>
                      <aside class="sidebar">
                        <a href="https://www.daybuy.tw/costco/888888/">側欄熱門（應排除）</a>
                      </aside>
                    </div>
                  </article>
                </main>
              </body>
            </html>
        """.trimIndent()

        val candidate = com.example.scraper.RoundupArticleCandidate(
            url = articleUrl,
            title = "Costco好市多 2026/12/12(六) 現場優惠情報",
            defaultCategory = DealCategory.SIGHTINGS,
            publishedAtMillis = 1_797_000_000_000L,
        )
        val result = com.example.scraper.DayBuyProductParser.extractProductLinksFromArticleHtml(
            html = html,
            articleUrl = articleUrl,
            articleCandidate = candidate,
        )

        assertEquals(2, result.productLinks.size)
        assertEquals("https://www.daybuy.tw/costco/255529/", result.productLinks[0].productUrl)
        assertTrue(result.productLinks[0].linkTitle.contains("BOSE"))
        assertFalse(result.productLinks[0].linkTitle.contains("現場優惠情報"))
        assertEquals("159899", result.productLinks[0].itemCode)
        assertEquals("https://www.daybuy.tw/costco/255531/", result.productLinks[1].productUrl)
        assertFalse(result.productLinks.any { it.productUrl.contains("888888") })
        assertFalse(result.productLinks.any { it.productUrl.contains("999999") })
    }

    @Test
    fun roundupArticleWithNoLinksIsNeverEmittedAsStandaloneProduct() {
        val articleUrl = "https://www.daybuy.tw/costco/288999/"
        val html = """
            <html>
              <head><meta property="og:image" content="https://www.daybuy.tw/wp-content/uploads/collage.jpg" /></head>
              <body>
                <article>
                  <h1>Costco好市多 2026/12/12(六) 現場優惠情報</h1>
                  <div class="entry-content">
                    <p>本週現場目擊整理，請點選連結查看詳細資訊。</p>
                  </div>
                </article>
              </body>
            </html>
        """.trimIndent()

        val candidate = com.example.scraper.RoundupArticleCandidate(
            url = articleUrl,
            title = "Costco好市多 2026/12/12(六) 現場優惠情報",
            defaultCategory = DealCategory.SIGHTINGS,
            publishedAtMillis = 1_797_000_000_000L,
        )
        val result = com.example.scraper.DayBuyProductParser.extractProductLinksFromArticleHtml(
            html = html,
            articleUrl = articleUrl,
            articleCandidate = candidate,
        )

        assertTrue(result.productLinks.isEmpty())
        org.junit.Assert.assertNull(result.standaloneProduct)
        assertTrue(com.example.scraper.DayBuyProductParser.isRoundupArticleTitle(candidate.title))
    }

    @Test
    fun tier3ParsesSiblingProductInfoBoxDivSpansWithOriginalPrice4999() {
        val candidate = com.example.scraper.ProductLinkCandidate(
            productUrl = "https://www.daybuy.tw/costco/255529/",
            linkTitle = "BOSE 藍牙喇叭",
            itemCode = "159899",
            previewImageUrl = null,
            inlineSalePrice = null,
            inlineOriginalPrice = null,
            inlineDiscountAmount = null,
            sourceArticleUrl = "https://www.daybuy.tw/costco/288747/",
            sourceArticleTitle = "Costco好市多 2026/12/12(六) 現場優惠情報",
            inheritedCategory = DealCategory.SIGHTINGS,
            inheritedStoreName = "全台好市多",
            inheritedStartDay = ymdToEpochDay(2026, 12, 12),
            inheritedEndDay = ymdToEpochDay(2026, 12, 20),
            inheritedDateRangeText = "2026/12/12 ~ 2026/12/20",
            inheritedIsMarkedEnded = false,
            inheritedPublishedAtMillis = 1_797_000_000_000L,
            hasItemCodeInLink = true,
        )
        val html = """
            <html>
              <head>
                <meta property="og:image" content="https://www.daybuy.tw/wp-content/uploads/bose-flex.jpg" />
                <meta property="og:title" content="BOSE SoundLink Flex 攜帶型藍牙揚聲器 | daybuy" />
              </head>
              <body>
                <main>
                  <article>
                    <h1>BOSE SoundLink Flex 攜帶型藍牙揚聲器</h1>
                    <div class="entry-content">
                      <p>防水防塵設計，戶外露營好攜帶。</p>
                    </div>
                  </article>
                  <section class="product-meta-box">
                    <div class="meta-title">商品訊息</div>
                    <div class="meta-row"><span>原價:</span> <span>4999 元</span></div>
                    <div class="meta-row"><span>貨號:</span> <span>159899</span></div>
                  </section>
                </main>
              </body>
            </html>
        """.trimIndent()

        val entity = com.example.scraper.DayBuyProductParser.parseProductPageAsDealEntity(
            html = html,
            finalUrl = "https://www.daybuy.tw/costco/255529/",
            candidate = candidate,
        )

        assertNotNull(entity)
        assertEquals("BOSE SoundLink Flex 攜帶型藍牙揚聲器", entity!!.title)
        assertEquals(4999, entity.originalPrice)
        org.junit.Assert.assertNull(entity.salePrice)
        assertEquals("原價 NT$4,999", entity.displayPriceSummary())
        assertEquals("https://www.daybuy.tw/wp-content/uploads/bose-flex.jpg", entity.imageUrl)
    }

    @Test
    fun tier3ElementorDivLeftIgnoresTopTickerEntryTitleAndHistoricalPriceDates() {
        val candidate = com.example.scraper.ProductLinkCandidate(
            productUrl = "https://www.daybuy.tw/costco/40247/",
            linkTitle = "HADA LABO 肌研極潤保濕化妝水組 #406082",
            itemCode = "406082",
            previewImageUrl = null,
            inlineSalePrice = null,
            inlineOriginalPrice = null,
            inlineDiscountAmount = null,
            sourceArticleUrl = "https://www.daybuy.tw/costco/288747/",
            sourceArticleTitle = "Costco好市多 2026/12/12(六) 現場優惠情報",
            inheritedCategory = DealCategory.SIGHTINGS,
            inheritedStoreName = "全台好市多",
            inheritedStartDay = ymdToEpochDay(2026, 12, 12),
            inheritedEndDay = ymdToEpochDay(2026, 12, 20),
            inheritedDateRangeText = "2026/12/12 ~ 2026/12/20",
            inheritedIsMarkedEnded = false,
            inheritedPublishedAtMillis = 1_797_000_000_000L,
            hasItemCodeInLink = true,
        )
        val html = """
            <html>
              <head>
                <meta property="og:image" content="https://static.daybuy.tw/wp-content/uploads/2020/04/IMG_6146.jpeg" />
                <meta property="og:title" content="Costco好市多 HADA LABO 肌研極潤保濕化妝水組 #406082 - 今購百科Daybuy.tw" />
              </head>
              <body>
                <section class="recent-ticker">
                  <article>
                    <h2 class="entry-title">台灣安康豬特展 2026.12.07~2026.12.20</h2>
                    <div class="entry-content"><p>2026-12-08 by pinky</p></div>
                  </article>
                </section>
                <div class="comindex">
                  <div id="div_left" class="elementor-column">
                    <h1 class="elementor-heading-title">HADA LABO 肌研極潤保濕化妝水組 #406082</h1>
                    <p>四重玻尿酸，提升肌膚表層保水力，長效潤澤。</p>
                    <div>商品訊息 原價: 755 元 更新時間 2026-11-30</div>
                    <table>
                      <tr><th>歷史價格 目擊日期</th><th>價格</th></tr>
                      <tr><td>2026/03/09</td><td>755</td></tr>
                      <tr><td>2025/04/07</td><td>755</td></tr>
                    </table>
                  </div>
                </div>
              </body>
            </html>
        """.trimIndent()

        val entity = com.example.scraper.DayBuyProductParser.parseProductPageAsDealEntity(
            html = html,
            finalUrl = "https://www.daybuy.tw/costco/40247/",
            candidate = candidate,
        )

        assertNotNull(entity)
        assertEquals("HADA LABO 肌研極潤保濕化妝水組 #406082", entity!!.title)
        assertEquals(755, entity.originalPrice)
        org.junit.Assert.assertNull(entity.salePrice)
        org.junit.Assert.assertNull(entity.discountAmount)
        assertEquals("原價 NT$755", entity.displayPriceSummary())
        assertEquals("406082", entity.itemCode)
    }
}
