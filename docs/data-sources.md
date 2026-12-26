---
title: 資料來源、解析與 OCR 規則（Data Sources）
type: reference
tags:
  - data-sources
  - scraper
  - daybuy
  - ocr
  - ml-kit
updated: 2026-12-26
summary: 說明 daybuy.tw 三層抓取流程、現場價牌照片配對規則、歷史價格表解析與裝置端 ML Kit OCR 防呆驗證機制。
---

# 資料來源、解析與 OCR 規則

## 公開來源端點

本 App 主要連線 `daybuy.tw` 公開頁面取得賣場目擊與好市多優惠資料（備援來源依序為 WordPress REST API 與 RSS）：

- 賣場優惠目擊情報：`https://www.daybuy.tw/costco/hypermarket-news/`
- 好市多優惠專區：`https://www.daybuy.tw/costco/`
- 備援來源：`wp-json/wp/v2/posts`、`/costco/hypermarket-news/feed/`、`/feed/`
- 動態驗證後備：內建 `WebView`（`WebCaptureScreen` + `WebViewExtractScript`）

所有 HTTP 請求皆帶標準行動版瀏覽器 `User-Agent`、`Referer`、CookieJar 與自動轉址；遇到 JS 驗證頁時回報 `ScrapeResult.BlockedOrDynamic` 引導使用者改用內建瀏覽器擷取。

## 三層解析流程（`DayBuyScraper` + `DayBuyProductParser`）

1. **Tier 1（情報文章清單）**：抓取最新賣場目擊與好市多文章列表（至少 3 篇、上限 5 篇，優先處理整理／目擊情報文）。
2. **Tier 2（文章內文商品連結與價牌照配對）**：
   - 鎖定文章主內容容器（`#div_left` 或 `<h1>` 對應 Elementor 內容欄），排除導覽列、側邊欄、相關文章、留言與自身連結。
   - 擷取所有獨立商品連結（`daybuy.tw/costco/<id>/`）與 `#貨號`，依貨號或標準化 URL 去重，單次同步上限約 60 件。
3. **Tier 3（單一商品頁抓取與結構化解析）**：
   - 以 4 併發、每批 8 件的方式抓取個別商品頁，6 小時內有效商品資料優先沿用本機快取並合併最新情報日期與價牌照。
   - 商品名稱取自商品頁 `<h1>`／`og:title` 或連結商品名（絕不以情報文章標題替代）。
   - 商品主圖優先取 `og:image`，其次取內文首張非 logo 圖片（支援 `data-original`、`data-lazy-src`、`data-src`、`srcset` 與相對路徑）。
   - 結構化解析 `商品訊息` 表格與內文中的原價、售價、現折、貨號與更新時間，並解析 `歷史價格` 表格（日期＋價格列）儲存於 `priceHistoryJson`。

## 現場價牌照片配對規則（防誤配機制）

針對 `daybuy.tw` 目擊情報文（實測案例包含 `290420`、`288070`），優惠價常僅出現於現場拍攝的 `LINE_ALBUM_*.jpg` 價牌照片中，商品頁僅提供原價與歷史價格。`DayBuyProductParser.findReliablePriceTagImage()` 採嚴格配對規則：

- **規則 A（單一商品區塊內圖）**：若包裹該商品連結的單一區塊（`<p>`、`<li>`、`<figure>`、`<tr>` 等，且僅含同一商品連結）內含唯一有效圖片，直接配對。
- **規則 B（緊鄰前一圖片節點）**：往回走訪 `previousElementSibling()`，最多略過 3 個無文字無圖的空白段落或空廣告容器；若緊鄰節點為獨立 `<img>` 或純圖片容器（文字少於 35 字且無其他商品連結），即配對該圖片。
- **防誤配邊界**：
  - 遇到另一個商品連結、標題（`h1`–`h4`）、表格（`<table>`）、分隔線（`<hr>`）或長段文字立即中止並回傳 `null`。
  - 排除封面拼圖（`*_cover*`）、`banner`、`telegram`、`qrcode`、`line_oa` 與已知推廣橫幅圖檔。
  - 每張圖片 URL 僅能配對一次（`assignedUrls`），無法可靠關聯時留空不亂配。

當商品同時具備商品主圖與現場價牌照時，兩者皆納入 `galleryList`：首頁卡片主圖顯示商品照並於右下角提供可點擊的「價牌照」縮圖入口，詳情頁輪播同時包含兩者並附「查看價牌照片」快捷按鈕。

## 裝置端 OCR 與價格防呆檢查（`PriceTagOcrEngine` + `PriceTagTextParser`）

- **完全本機執行**：由 `PriceTagOcrEngine` 下載價牌圖並安全縮放（最長邊 1600px 以內）後，交由 Google ML Kit `ChineseTextRecognizerOptions` 於裝置端辨識，不將圖片傳送至第三方伺服器。
- **防呆過濾規則**：
  - 排除單位價列（`每公斤`、`每100公克`、`每100克`、`每公升`、`每入`、`每包`、`每片`、`每抽`、`每顆`、`/kg`、`unit price` 等）。
  - 排除小數點數字、日期（`2026/12/19`、`12/14~12/20`）、西元年份（`2020–2035`）、`#貨號`、重量／規格數量（`500g`、`2.4kg`、`4入`）與無千分位之 5 位數以上編碼／條碼。
- **交叉驗證順序**：
  1. **算術驗證**：若 `原價 - 折價` 符合合理範圍且該數值亦出現在價牌文字中（或價牌本身同時印出相符原價與折價），採信為優惠價。
  2. **明確標籤**：解析 `優惠價`／`特價`／`折後價`／`現場價` 等標記數值並與原價交叉檢核。
  3. **大字體顯著候選**：搭配 ML Kit 文字框高度（`boundingBox.height()`），在有原價對照的前提下辨識最醒目的大字體售價。
  4. **合理區間檢查**：優惠價必須介於 `15..150,000` 且低於原價，折扣幅度超過 80%（例如 `4999` 漏讀末碼變成 `499`）一律拒收。
- **誠信顯示原則**：辨識不確定、失敗或無價格時一律回傳 `NO_PRICE`／`FAILED`，介面顯示「**優惠價見價牌照片**」（絕不捏造售價）；凡由 OCR 辨識出的優惠價，一律附註「**OCR 辨識僅供參考，以價牌照片為準**」。
