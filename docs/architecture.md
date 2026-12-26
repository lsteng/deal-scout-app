---
title: 系統架構（Architecture）
type: architecture
tags:
  - architecture
  - mvvm
  - jetpack-compose
  - room
  - ml-kit
  - firebase
updated: 2026-12-26
summary: 說明「賣場優惠情報」的 Android 技術棧、MVVM + Repository 分層、Room v4 資料庫遷移、裝置端 OCR 管線與 Firebase 遙測架構。
---

# 系統架構

## 技術棧總覽

- **語言與平台**：Kotlin、Android SDK（`minSdk 24`、`targetSdk 36`、`compileSdk 36.1`、JDK 11）
- **UI 框架**：Jetpack Compose、Material Design 3、Navigation Compose（手機 `NavigationBar` 與寬螢幕 `NavigationRail` 自適應切換）
- **本地資料庫**：Room Database（透過 KSP 編譯產生，現行 Schema 版本為 **v4**）
- **網路與解析**：OkHttp（含記憶體 CookieJar 與重導向）、Jsoup、Coil（非同步圖片載入）、Android `WebView` DOM 擷取腳本
- **裝置端文字辨識**：Google ML Kit Text Recognition（`com.google.mlkit:text-recognition-chinese`）
- **分析與當機回報**：Firebase BoM、Firebase Analytics、Firebase Crashlytics（搭配 `google-services` 與 `firebase-crashlytics` Gradle plugins）
- **本地提醒**：Android `AlarmManager` + `DealReminderReceiver` + 系統通知頻道

## 套件分層與模組職責

```text
app/src/main/java/com/example/
├── MainActivity.kt              # Edge-to-edge 啟用、Firebase setUserId、深連結處理
├── data/
│   ├── DealEntity.kt            # Room Entity、PriceHistoryCodec、DealProductItemCodec、價格顯示邏輯
│   ├── AppDatabase.kt           # Room v4 單例與 MIGRATION_1_2 / 2_3 / 3_4
│   ├── DealDao.kt               # 查詢、OCR 快取檢索、upsertPreservingUserState
│   └── DealRepository.kt        # 整合爬蟲、Room 儲存、背景 OCR 佇列與提醒排程
├── scraper/
│   ├── DayBuyScraper.kt         # 三層抓取管線、併發控制、HTTP 請求與快取合併
│   ├── DayBuyProductParser.kt   # Jsoup 文章連結解析、價牌照配對、商品頁與歷史價格表解析
│   ├── DealTextExtractor.kt     # 價格、折抵、貨號、分店、日期區間正規式擷取
│   ├── WebViewExtractScript.kt  # 內建瀏覽器 DOM 擷取腳本與結果解碼
│   └── ArticleBlock.kt          # 第三層商品頁多型態圖文區塊模型
├── ocr/
│   ├── PriceTagOcrEngine.kt     # 圖片下載縮放 + ML Kit 裝置端辨識執行器
│   └── PriceTagTextParser.kt    # 純 Kotlin 價牌文字解析與嚴格防呆檢查
├── reminder/
│   ├── DealReminderScheduler.kt # 通知頻道與 AlarmManager 排程／取消
│   └── DealReminderReceiver.kt  # 到期廣播接收與通知點擊深連結
├── viewmodel/
│   └── DealViewModel.kt         # StateFlow 篩選／排序狀態、同步進度、OCR 觸發與事件
└── ui/
    ├── DealScoutApp.kt          # NavHost 路由、全域圖片檢視器與底部表單協調
    ├── screens/                 # DealsFeedScreen, FavoritesScreen, WebCaptureScreen, DealDetailScreen, ProductArticleScreen
    ├── components/              # DealCard, FullScreenImageViewer, DetailProductListSection, AddDealSheet, ReminderSheet
    └── theme/                   # Material 3 主題、語意色彩與字型設定
```

## 資料流設計

1. **情報同步流**：`DealViewModel.refreshFromDayBuy()` → `DealRepository.syncFromDayBuy()` → `DayBuyScraper.fetchAllDeals()` 分批回傳商品 → `DealDao.upsertPreservingUserState()` 寫入 Room → `observeAllDeals()` Flow 自動驅動 Compose 重繪。
2. **背景 OCR 流**：同步完成、匯入網址或開啟詳情頁時，`DealViewModel` 觸發非同步 `DealRepository.processPendingPriceTagOcr()`／`ensureDealPriceTagOcr()`：
   - 以 `Semaphore(2)` 限制併發並以 `inFlightOcrDealIds` 防止重複執行。
   - 先查 Room 快取（依 `itemCode + priceTagImageUrl` 或 `priceTagImageUrl`），命中即直接沿用。
   - 未命中時呼叫 `PriceTagOcrEngine.recognizePriceTag()` 於裝置本機辨識，結果寫回 Room 後 UI 即時更新；任何例外皆安全吞吐為 `FAILED`，不阻塞列表渲染。
3. **Firebase 遙測初始化（第一階段）**：
   - `MainActivity.onCreate()` 呼叫 `initFirebaseTelemetry()`，以 `runCatching` 包裹。
   - 讀取原始 `Settings.Secure.ANDROID_ID`（不雜湊），呼叫 `FirebaseAnalytics.getInstance(this).setUserId(androidId)` 與 `FirebaseCrashlytics.getInstance().setUserId(androidId)`。
   - 第一階段僅啟用基本統計與當機回報，不埋設自訂事件。

## Room 資料庫遷移歷程

- **v1 → v2（`MIGRATION_1_2`）**：新增 `itemsJson` 欄位保存文章商品清單。
- **v2 → v3（`MIGRATION_2_3`）**：新增 `isProduct`、`sourceArticleUrl`、`sourceArticleTitle`、`updatedAtText`、`fetchedAtMillis` 欄位以支援單一商品層級快取與過濾舊文章卡。
- **v3 → v4（`MIGRATION_3_4`）**：新增 `priceTagImageUrl`、`ocrSalePrice`、`ocrDiscountAmount`、`ocrStatus`、`ocrSourceImageUrl`、`priceHistoryJson` 欄位以支援現場價牌照、本機 OCR 快取與歷史價格紀錄。
