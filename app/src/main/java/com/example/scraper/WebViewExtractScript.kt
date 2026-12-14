package com.example.scraper

import com.example.data.DealCategory
import com.example.data.DealEntity
import org.json.JSONArray
import org.json.JSONObject

object WebViewExtractScript {

    /**
     * JavaScript executed inside the in-app WebView to extract rendered deal cards
     * (photos, titles, descriptions, prices, dates, and URLs) from daybuy.tw pages
     * even when JavaScript rendering or anti-bot verification is active.
     */
    const val EXTRACT_DEALS_JS: String = """
        (function() {
          try {
            var items = [];
            var seen = {};
            function absUrl(u) {
              if (!u) return '';
              try { return new URL(u, window.location.href).href; } catch (e) { return ''; }
            }
            function bestImg(el) {
              var imgs = el.querySelectorAll('img');
              var urls = [];
              for (var i = 0; i < imgs.length; i++) {
                var img = imgs[i];
                var u = img.getAttribute('data-original') || img.getAttribute('data-lazy-src') || img.getAttribute('data-src') || img.currentSrc || img.src || '';
                u = absUrl(u);
                if (u && u.indexOf('http') === 0 && !/logo|avatar|emoji|icon|gravatar|\.svg/i.test(u)) {
                  if (urls.indexOf(u) === -1) urls.push(u);
                }
              }
              return urls;
            }
            var selectors = [
              'article', '.post', '.entry', '.news-item', '.deal-item',
              '.product-item', '.card', '.list-item', 'tbody[id^="normalthread"]',
              'li[class*="item"]', 'div[class*="post"]', 'div[class*="card"]'
            ];
            var nodes = [];
            for (var s = 0; s < selectors.length; s++) {
              var found = document.querySelectorAll(selectors[s]);
              for (var j = 0; j < found.length; j++) {
                if (nodes.indexOf(found[j]) === -1) nodes.push(found[j]);
              }
              if (nodes.length >= 15) break;
            }
            for (var k = 0; k < nodes.length; k++) {
              var el = nodes[k];
              var text = (el.innerText || '').trim();
              if (text.length < 8 || text.length > 2500) continue;
              var titleEl = el.querySelector('h1 a, h2 a, h3 a, h4 a, .title a, .entry-title a, a.xst')
                || el.querySelector('h1, h2, h3, h4, .title, .entry-title')
                || el.querySelector('a[href]');
              if (!titleEl) continue;
              var title = (titleEl.innerText || titleEl.getAttribute('title') || '').trim();
              if (title.length < 4) continue;
              var linkEl = titleEl.tagName === 'A' ? titleEl : (titleEl.querySelector('a[href]') || el.querySelector('a[href]'));
              var href = linkEl ? absUrl(linkEl.getAttribute('href')) : window.location.href;
              var key = href + '|' + title;
              if (seen[key]) continue;
              seen[key] = true;
              var images = bestImg(el);
              items.push({
                title: title.substring(0, 180),
                description: text.replace(title, '').trim().substring(0, 800),
                url: href,
                images: images.slice(0, 6)
              });
            }
            if (items.length === 0) {
              var links = document.querySelectorAll('a[href]');
              for (var m = 0; m < links.length; m++) {
                var a = links[m];
                var t = (a.getAttribute('title') || a.innerText || '').trim();
                var h = absUrl(a.getAttribute('href'));
                if (t.length >= 6 && h && (h.indexOf('/costco') !== -1 || h.indexOf('hypermarket') !== -1 || h.indexOf('thread') !== -1)) {
                  if (seen[h]) continue;
                  seen[h] = true;
                  var parent = a.parentElement || a;
                  items.push({
                    title: t.substring(0, 180),
                    description: (parent.innerText || t).trim().substring(0, 600),
                    url: h,
                    images: bestImg(parent).slice(0, 4)
                  });
                }
              }
            }
            if (items.length === 0) {
              var h1 = document.querySelector('#div_left h1') || document.querySelector('h1') || document.querySelector('.entry-title, .post-title');
              var pageTitle = (h1 ? h1.innerText : document.title || '').trim();
              var mainEl = document.querySelector('#div_left') || document.querySelector('article, main, .entry-content, .post-content') || document.body;
              if (pageTitle.length >= 4 && mainEl) {
                var subItems = [];
                var figs = mainEl.querySelectorAll('figure, tr, .product-card, .product-item, .deal-item, li');
                var subSeen = {};
                for (var f = 0; f < figs.length; f++) {
                  var fImgs = bestImg(figs[f]);
                  var fText = (figs[f].innerText || '').trim();
                  var fLinkEl = figs[f].querySelector('a[href]');
                  var fLink = fLinkEl ? absUrl(fLinkEl.getAttribute('href')) : '';
                  if (fLink === window.location.href) fLink = '';
                  if ((fImgs.length > 0 || fLink) && fText.length >= 4 && fText.length <= 600) {
                    var fName = fText.split('\n')[0].trim().substring(0, 90);
                    var subKey = fLink + '|' + (fImgs[0] || '') + '|' + fName;
                    if (subSeen[subKey]) continue;
                    subSeen[subKey] = true;
                    subItems.push({
                      name: fName,
                      description: fText.substring(0, 320),
                      imageUrl: fImgs[0] || '',
                      detailUrl: fLink
                    });
                  }
                }
                items.push({
                  title: pageTitle.substring(0, 180),
                  description: (mainEl.innerText || '').trim().substring(0, 1200),
                  url: window.location.href,
                  images: bestImg(mainEl).slice(0, 10),
                  productItems: subItems.slice(0, 35)
                });
              }
            }
            return JSON.stringify(items.slice(0, 40));
          } catch (err) {
            return JSON.stringify([]);
          }
        })();
    """

    /** Returns the full rendered HTML document string from WebView so Jsoup can parse Level 2 or Level 3 cleanly. */
    const val CAPTURE_DOCUMENT_HTML_JS: String =
        "(function(){ return document.documentElement ? document.documentElement.outerHTML : ''; })();"

    fun decodeJsStringResult(rawEvalResult: String?): String {
        if (rawEvalResult.isNullOrBlank() || rawEvalResult == "null") return ""
        return try {
            if (rawEvalResult.startsWith("\"") && rawEvalResult.endsWith("\"")) {
                JSONObject("{\"v\":$rawEvalResult}").getString("v")
            } else {
                rawEvalResult
            }
        } catch (_: Exception) {
            rawEvalResult
        }
    }

    fun parseExtractedJson(rawEvalResult: String?, pageUrl: String): List<DealEntity> {
        val unquoted = decodeJsStringResult(rawEvalResult)
        if (unquoted.isBlank()) return emptyList()
        return try {
            val array = JSONArray(unquoted)
            val now = System.currentTimeMillis()
            val defaultCategory = if (pageUrl.contains("hypermarket-news", ignoreCase = true)) {
                DealCategory.SIGHTINGS
            } else {
                DealCategory.COSTCO
            }

            buildList {
                for (i in 0 until array.length()) {
                    val obj = array.optJSONObject(i) ?: continue
                    val title = obj.optString("title").trim()
                    if (title.length < 4) continue
                    val description = obj.optString("description").trim()
                    val url = sanitizeHttpUrl(obj.optString("url")) ?: sanitizeHttpUrl(pageUrl) ?: ""
                    val imagesArray = obj.optJSONArray("images")
                    val images = buildList {
                        if (imagesArray != null) {
                            for (j in 0 until imagesArray.length()) {
                                sanitizeHttpUrl(imagesArray.optString(j))?.let { add(it) }
                            }
                        }
                    }.distinct()

                    val subItemsArr = obj.optJSONArray("productItems")
                    val productItems = buildList {
                        if (subItemsArr != null) {
                            for (p in 0 until subItemsArr.length()) {
                                val pObj = subItemsArr.optJSONObject(p) ?: continue
                                val pName = pObj.optString("name").trim()
                                val pDesc = pObj.optString("description").trim()
                                val pImg = sanitizeHttpUrl(pObj.optString("imageUrl"))
                                val pDetailUrl = sanitizeHttpUrl(pObj.optString("detailUrl"))
                                if (pName.length >= 2) {
                                    val pMeta = DealTextExtractor.extract(pName, pDesc, pDetailUrl ?: url)
                                    add(
                                        com.example.data.DealProductItem(
                                            id = DealTextExtractor.stableIdFromKey("wv_${url}_${p}_$pName"),
                                            name = pName,
                                            description = pDesc.ifBlank { pName },
                                            imageUrl = pImg,
                                            detailUrl = pDetailUrl,
                                            salePrice = pMeta.salePrice,
                                            originalPrice = pMeta.originalPrice,
                                            discountAmount = pMeta.discountAmount,
                                            itemCode = pMeta.itemCode,
                                        )
                                    )
                                }
                            }
                        }
                    }

                    val meta = DealTextExtractor.extract(
                        title = title,
                        body = description,
                        sourceUrl = url,
                        defaultCategory = defaultCategory,
                    )
                    val id = DealTextExtractor.canonicalProductId(
                        itemCode = meta.itemCode,
                        productUrl = if (url.isNotBlank() && url != pageUrl) url else "$pageUrl#$title",
                    )
                    val hasData = images.isNotEmpty() ||
                        meta.salePrice != null ||
                        meta.originalPrice != null ||
                        meta.discountAmount != null
                    add(
                        DealEntity(
                            id = id,
                            title = DayBuyProductParser.cleanTitle(title),
                            description = description.ifBlank { title },
                            imageUrl = images.firstOrNull(),
                            galleryUrls = images.joinToString("\n"),
                            itemsJson = com.example.data.DealProductItemCodec.encode(productItems),
                            salePrice = meta.salePrice,
                            originalPrice = meta.originalPrice,
                            discountAmount = meta.discountAmount,
                            priceText = meta.priceText,
                            itemCode = meta.itemCode,
                            storeName = meta.storeName,
                            category = meta.category.key,
                            sourceUrl = url,
                            startDateEpochDay = meta.startDateEpochDay,
                            endDateEpochDay = meta.endDateEpochDay,
                            dateRangeText = meta.dateRangeText,
                            isMarkedEnded = meta.isMarkedEnded,
                            publishedAtMillis = now - i * 1000L,
                            isProduct = hasData,
                            updatedAtText = meta.updatedAtText,
                            fetchedAtMillis = now,
                        )
                    )
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }
}
