# 開發規範與程式碼風格（CODING_STYLE.md）

本文件規範「賣場優惠情報」（`com.aistudio.dealscout.kvrpmw`）的 Kotlin、Jetpack Compose、架構分層、資料來源解析、遙測與版本控制慣例。所有變更應優先維持既有功能的正確性與穩定度。

---

## 1. 專案識別與不可隨意更動項目

- **Application ID**：`com.aistudio.dealscout.kvrpmw`（不可更動，對應 Google Play 與 `app/google-services.json`）。
- **Namespace**：`com.example`（維持不變，對應產生之 `R` 類別與原始碼目錄結構 `app/src/main/java/com/example/`）。
- **簽章設定**：不可移除或修改 `app/build.gradle.kts` 中的 `signingConfigs`（`release` / `debugConfig`）與 `buildTypes` 對應關係，也不可修改 `debug.keystore`／`debug.keystore.base64`。
- **相依版本**：集中由 `gradle/libs.versions.toml`（Version Catalog）管理，於 `build.gradle.kts` 以 dot-notation 引用（例如 `libs.firebase.analytics`）。未使用的依賴維持註解以控制 APK／AAB 體積。

---

## 2. Kotlin 與 Jetpack Compose 慣例

### 語言與非同步
- 全專案採用 **Kotlin**，非同步工作使用 **Kotlin Coroutines** 與 **Flow**（網路、爬蟲、Room 與圖片解碼均放在 `Dispatchers.IO`）。
- UI 狀態以 `StateFlow` 搭配 `collectAsStateWithLifecycle()` 訂閱，避免直接於 Composable 執行 I/O 或阻塞操作。
- 錯誤邊界：外部網路解析、OCR 圖片解碼與遙測初始化皆須防禦性處理（如 `runCatching` 或 `try/catch`），失敗不可造成列表或畫面崩潰。

### Jetpack Compose UI 與無障礙
- 全面採用 **Jetpack Compose + Material Design 3**，色彩與字型統一透過 `ui/theme/` 與 `MaterialTheme.colorScheme` 取得，避免在 Composable 內寫死業務色碼。
- 強制啟用 `enableEdgeToEdge()`，並透過 `Scaffold(contentWindowInsets = WindowInsets.safeDrawing)` 正確處理系統列安全區域。
- 支援自適應排版：使用 `BoxWithConstraints` 依可用寬度在底部 `NavigationBar`（手機）與側邊 `NavigationRail`（寬螢幕／平板）之間切換，不使用固定像素寬高。
- **觸控目標與無障礙**：所有可點擊元件（含圖示按鈕、縮圖入口、提醒按鈕）維持至少 `48.dp` 觸控範圍；所有非裝飾性 `Image`／`IconButton` 皆提供清楚的 `contentDescription`。
- **介面文字與測試標籤**：
  - 使用者可見字串盡量定義於 `app/src/main/res/values/strings.xml`，使用具語意的 `snake_case` ID（如 `ocr_disclaimer`、`price_see_tag_photo`）。
  - 主要互動元件加上唯一的 `Modifier.testTag("snake_case_name")` 以便自動化測試定位。

---

## 3. 命名與目錄架構分層

採用 **MVVM + Repository** 分層架構，單檔建議控制在 500 行以內並依職責拆檔：

| 套件目錄 | 職責 | 命名慣例 |
|---|---|---|
| `com.example` | 應用程式進入點 | `MainActivity.kt` |
| `com.example.data` | Room 實體、DAO、資料庫遷移、Repository | `*Entity.kt`, `*Dao.kt`, `AppDatabase.kt`, `*Repository.kt` |
| `com.example.scraper` | `daybuy.tw` 三層解析、文字擷取、WebView 腳本 | `DayBuy*.kt`, `DealTextExtractor.kt`, `WebViewExtractScript.kt`, `ArticleBlock.kt` |
| `com.example.ocr` | 裝置端 ML Kit OCR 引擎與純 Kotlin 價牌防呆解析 | `PriceTagOcrEngine.kt`, `PriceTagTextParser.kt` |
| `com.example.reminder` | 本地推播排程與廣播接收器 | `DealReminderScheduler.kt`, `DealReminderReceiver.kt` |
| `com.example.viewmodel` | UI 狀態聚合、篩選排序、協程派發 | `DealViewModel.kt` |
| `com.example.ui` | 導航外殼與路由常數（`ROUTE_*`） | `DealScoutApp.kt` |
| `com.example.ui.screens` | 頁面層級 Composable | `*Screen.kt` |
| `com.example.ui.components` | 可重用卡片、底部表單、全螢幕檢視器 | `DealCard.kt`, `*Sheet.kt`, `*Viewer.kt` |
| `com.example.ui.theme` | M3 色彩、字型、語意色延伸 | `Theme.kt`, `Color.kt`, `Type.kt` |

### Room 資料庫規範
- 任何 Schema 變更必須遞增 `@Database(version = ...)` 並實作明確的 `Migration(old, new)`（`ALTER TABLE ...`），**禁止**使用 `fallbackToDestructiveMigration()` 以免清除使用者收藏與採買筆記。
- 更新資料時一律透過 `DealDao.upsertPreservingUserState()` 保留使用者的收藏狀態、到期提醒、備註與有效 OCR 快取。

---

## 4. 資料來源、價格誠信與裝置端 OCR 規範

- **資料來源**：以 `daybuy.tw` 公開賣場目擊情報與好市多優惠頁為主（三層抓取：最新情報文 → 內文商品連結與價牌照配對 → 單一商品頁圖文／原價／歷史價格），並保留內建 `WebView` 擷取作為動態驗證後備方案。
- **價牌照片配對原則**：僅依可靠 DOM 結構配對（單一商品區塊內圖，或緊鄰前一圖片節點且未跨過其他商品連結／標題／表格／長段文字），同時排除封面拼圖、Telegram／QR 宣傳圖與已配對 URL；無法可靠關聯時一律留空（`null`），寧缺勿錯。
- **絕不捏造價格**：
  - 商品頁僅有「原價」時不可推算或捏造「特價」。
  - 裝置端 OCR（Google ML Kit `text-recognition-chinese`）必須通過 `PriceTagTextParser` 的防呆驗證（排除單位價、貨號、日期、規格重量、條碼與不合理折扣），不確定或辨識失敗時一律顯示「**優惠價見價牌照片**」。
  - 所有 OCR 產生的優惠價均須並排顯示免責提示「**OCR 辨識僅供參考，以價牌照片為準**」，並將結果快取於本機 Room 資料庫（依價牌圖 URL／貨號）避免重複辨識。

---

## 5. Firebase Analytics 與 Crashlytics 規範

- **第一階段範圍**：僅啟用 Firebase Analytics 與 Crashlytics 基本統計與當機回報，**不埋設自訂事件**（後續若擴充自訂事件須另行評估並同步更新隱私文件）。
- **User ID 設定方式**：於 `MainActivity.onCreate()` 透過 `initFirebaseTelemetry()` 執行，直接讀取裝置原始 **`Settings.Secure.ANDROID_ID`（不雜湊）** 呼叫 `FirebaseAnalytics.setUserId(...)` 與 `FirebaseCrashlytics.setUserId(...)`。
- **錯誤防護**：整個初始化區塊必須以 `runCatching { ... }` 包裹，確保在測試環境（如 Robolectric）或系統異常時不影響 App 啟動。

---

## 6. 版本控制、檔案與文件維護慣例

- **`app/google-services.json` 必須不進版控，CI 由 Secret 注入**：
  - 不可將 `app/google-services.json` 加入 `.gitignore`。
  - **AI Studio 同步注意事項**：從 AI Studio 同步推送至 GitHub 時，平台同步流程可能會刪除 `app/google-services.json`；每次同步或推送後必須檢查該檔案是否存在，若遺失須立即自備份或 Git 歷史還原。
- **商店素材不進 Repo**：Google Play 商店截圖、置頂大圖（Feature Graphic）、宣傳素材與商店上架文案等檔案不提交至本程式碼儲存庫。
- **`README.md` 不寫版本號與審查狀態**：
  - `README.md` 僅作為專案長期入口與文件索引，不記載特定版本號（如 `3.0`／`3.1`／`3.2`）或 Play 審查進度（如「送審中」）。
  - 實際版本號以 `app/build.gradle.kts` 的 `versionCode`／`versionName` 為單一事實來源，發版作業流程記載於 `docs/release.md`。
- **機密保護**：`.env`、上傳金鑰（`.jks`）、`debug.keystore` 皆不可提交至版本控制；`.env.example` 僅保留無需 API key 的註解說明。
- **測試要求**：解析器（`DayBuyProductParser`、`DealTextExtractor`、`PriceTagTextParser`）維持純 Kotlin 可在 JVM 直接執行單元測試，修改解析或資料邏輯後應執行 `./gradlew :app:testDebugUnitTest` 驗證。

## google-services.json（本機與 CI）

`app/google-services.json` 不進版控（已列入 `.gitignore`）。Clone 後本機建置需自備該檔，放在 `app/google-services.json`；GitHub Actions CI 則由 repository secret `GOOGLE_SERVICES_JSON_B64`（該檔內容的 Base64）在建置前解碼注入。請勿提交該檔。

## 文件同步更新

- 每次功能更新或修復，AI Studio 必須檢查 `README.md` 與 `docs/` 文件是否受影響，並同步更新受影響內容，確保文件與實際功能、行為及設定一致。
- `README.md` 與 `docs/` 文件不記載版本號或審查狀態。
