# 賣場優惠情報 [![Android CI](https://github.com/lsteng/deal-scout-app/actions/workflows/android.yml/badge.svg)](https://github.com/lsteng/deal-scout-app/actions/workflows/android.yml)

[Google Play](https://play.google.com/store/apps/details?id=com.aistudio.dealscout.kvrpmw) · [GitHub](https://github.com/lsteng/deal-scout-app) · [作品入口](https://lsteng.github.io/) · [MIT License](LICENSE)

「賣場優惠情報」是一款專為台灣 Costco 好市多與大賣場消費者打造的 Android 應用程式，整理來自 `daybuy.tw` 的賣場優惠目擊情報與好市多特惠商品，集中呈現商品照片、價格、折抵金額、規格說明與優惠期限，協助使用者快速掌握未過期特價、收藏心儀商品並設定到期提醒。

- **Package ID（Application ID）**：`com.aistudio.dealscout.kvrpmw`

---

## 主要功能

- **Costco／大賣場優惠情報整理**
  - 鎖定 `daybuy.tw` 賣場優惠目擊情報與好市多優惠專區，解析商品圖片、商品名稱、優惠價／原價／現折金額、商品貨號、目擊分店、歷史價格紀錄與優惠期間。
  - **現場價牌照片關聯與裝置端 OCR 辨識**：目擊情報的優惠價來源為賣場現場價牌照片，App 解析文章時會自動對應各商品的價牌照片（首頁卡片與詳情頁皆可點擊進入全螢幕雙指縮放檢視），並於裝置端透過 ML Kit（on-device）辨識優惠價與原價（照片不上傳至第三方伺服器，無需任何雲端金鑰）。若價牌文字不易辨識或無法可靠確認，將顯示「**優惠價見價牌照片**」（不會自行捏造售價）；辨識結果僅供參考，一律以價牌照片為準（介面附註「**OCR 辨識僅供參考，以價牌照片為準**」）。
  - **OCR 修正與重試**：解析邏輯更新時，先前判定無價格（`NO_PRICE`）者會重置重辨識；中斷停留在待處理（`PENDING`）者自動復原；失敗（`FAILED`）者依退避間隔重試並設上限，批次處理至佇列清空；相同價牌僅共用成功（`SUCCESS`）結果。
  - **匯出清單（每週優惠摘要）**：可將本週（週一至週日，`Asia/Taipei`）到期的優惠匯出為 JSON 與 Markdown 清單檔案，內容含商品名稱、貨號、OCR 價格、到期日與採買備註。
  - 支援三層瀏覽體驗：優惠情報總覽 → 單篇情報與「優惠商品清單圖文」 → 點入商品連結解析該商品獨立頁面的多型態圖文內容（標題、圖片、段落、條列、規格表、引用區塊）。
  - 內建「網頁擷取」瀏覽器，遇到網站動態載入或驗證時，可於頁面載入完成後一鍵擷取商品資料。
- **篩選、搜尋與排序**
  - 提供「未過期／已過期／全部」狀態切換與視覺標示（優惠中、即將到期、已過期），快速區分有效與歷史特價。
  - 支援依資料來源（賣場目擊情報、好市多優惠、自訂目擊筆記）篩選、關鍵字搜尋（商品名稱、貨號、分店、說明）及多維度排序（最新情報、即將到期優先、折抵金額最高、特價由低到高）。
- **收藏、採買備註與到期提醒**
  - 一鍵收藏優惠商品至專屬清單，並為每件商品填寫個人採買備註（如購買數量、預計前往分店）。
  - 內建本地推播到期提醒（支援截止前 1 天、前 3 天、明天上午 09:00、1 小時後與立即測試通知），點擊通知可直接開啟該優惠商品詳情。
- **匯入網址與手動新增**
  - 支援直接貼上 `daybuy.tw` 文章網址自動解析匯入。
  - 支援手動建立賣場目擊筆記，並可透過 Android 系統 Photo Picker 選取相簿照片或輸入圖片網址，隨時補充現場商品圖文清單。

---

## 技術架構

- **平台與語言**：Android（Kotlin、Jetpack Compose、Material Design 3）
- **架構模式**：MVVM（`ViewModel` + `StateFlow`）與 Repository 分層架構
- **介面與導航**：Jetpack Compose、Navigation Compose（支援手機底部導覽列與平板側邊 `NavigationRail` 自適應排版）
- **本地資料庫**：Room Database（透過 KSP 編譯產生，離線保存優惠情報、商品清單、收藏與提醒狀態）
- **網路與網頁解析**：OkHttp、Jsoup、內建 `WebView` DOM 擷取腳本、Coil（非同步圖片載入）
- **裝置端圖片文字辨識**：Google ML Kit Text Recognition（`text-recognition-chinese`，完全於裝置端 on-device 離線執行，不需雲端金鑰，用於從賣場價牌照片辨識優惠價與原價並快取於本機資料庫）
- **使用分析與當機診斷**：Firebase Analytics 與 Firebase Crashlytics（搭配 `app/google-services.json`，啟動時以原始 `Settings.Secure.ANDROID_ID` 設定 User ID，第一階段僅啟用並設定 User ID，不埋設自訂事件）
- **提醒通知**：Android `AlarmManager`、`BroadcastReceiver` 與系統通知頻道（支援 Android 13+ `POST_NOTIFICATIONS` 權限流程）

---

## 開發與建置方式

### 環境需求

- JDK 11 以上
- Android SDK（`compileSdk 36`、`targetSdk 36`、`minSdk 24`）
- Android Studio（建議使用最新穩定版）或支援 Gradle Wrapper 的命令列環境

### 建置與測試指令

```bash
# 編譯 Debug APK
./gradlew :app:assembleDebug

# 執行本機 JVM 與 Robolectric 單元測試
./gradlew :app:testDebugUnitTest

# 編譯 Release App Bundle（.aab，需配置簽章環境變數）
./gradlew :app:bundleRelease
```

---

## 金鑰與隱私說明

- **不需額外自訂 API key**：本 App 不使用雲端 LLM 或雲端 OCR，`.env.example` 僅保留註解說明；Firebase 設定已透過 `app/google-services.json` 納入專案。
- **裝置端辨識**：優惠價 OCR 採用 Google ML Kit 裝置端（on-device）文字辨識，僅於使用者裝置本機執行，不會將價牌照片上傳至第三方伺服器。
- **使用分析與當機回報**：本 App 整合 Google Firebase Analytics 與 Firebase Crashlytics，蒐集基本使用分析與當機診斷資料，並於啟動時以原始 `Settings.Secure.ANDROID_ID` 執行 `setUserId` 以關聯裝置紀錄（第一階段僅啟用並設定 User ID，不埋設自訂事件）；詳情請參閱 [隱私權政策（PRIVACY.md）](./PRIVACY.md)。

---

## 應用程式識別資訊

- **App 名稱**：賣場優惠情報
- **Package ID（`applicationId`）**：`com.aistudio.dealscout.kvrpmw`

---

## Google Play Internal Testing（內部測試）說明

若要將本應用程式上架至 Google Play 進行內部測試，可參考以下流程：

1. **建立應用程式**：於 Google Play Console 建立新應用程式，並確認套件名稱對應 `com.aistudio.dealscout.kvrpmw`。
2. **建置簽章後的 `.aab` 檔案**：透過 AI Studio 匯出／發布流程，或於安全環境設定簽章環境變數（`KEYSTORE_PATH`、`STORE_PASSWORD`、`KEY_PASSWORD`）後執行 `./gradlew :app:bundleRelease` 產出 Android App Bundle（`.aab`）。
3. **建立內部測試版本**：於 Play Console 前往「測試 ＞ 內部測試」，建立新版本並上傳 `.aab`（每次更新版本需遞增 `versionCode`）。
4. **設定測試人員名單**：新增測試人員的 Google 帳號電子郵件清單，並複製內部測試加入連結分享給測試人員。
5. **安裝與驗證**：測試人員點選加入連結接受邀請後，即可透過 Google Play 商店下載並安裝內部測試版本。

---

## 資料來源與免責聲明

- 本應用程式所整理之賣場目擊情報與優惠商品資訊主要源自 `daybuy.tw` 公開網頁與使用者自行建立／匯入之筆記內容。
- 本應用程式為獨立開發之工具，與 Costco 好市多及 `daybuy.tw` 均無任何官方從屬、授權或合作關係。
- 所有商品價格、折扣金額、庫存狀況、限購規定與優惠起訖日期，**一律以各賣場現場標示、Costco 官方公告及原資料來源網站最新公告為準**；價牌照片之本機文字辨識結果（**OCR 辨識僅供參考，以價牌照片為準**）可能受反光、角度或字體影響，請以點開放大後之現場價牌照片為準。本應用程式不對資訊之即時性、完整性或交易結果負任何擔保責任。

---

## 文件索引

本專案文件與 Open Knowledge Format（OKF）知識包維護於以下路徑（本 README 不記錄版本號與商店審查狀態，發布與同步細節請見作業手冊）：

- [開發規範與程式碼風格（CODING_STYLE.md）](./CODING_STYLE.md)：Kotlin／Compose 慣例、架構分層、資料來源、Firebase 整合、版控與文件維護規則
- [專案知識包索引（docs/README.md）](./docs/README.md)：OKF（Markdown + YAML frontmatter）文件目錄
  - [產品總覽（docs/overview.md）](./docs/overview.md)：核心功能、瀏覽層級與使用流程
  - [系統架構（docs/architecture.md）](./docs/architecture.md)：MVVM／Repository 分層、Room 資料表、導航、權限與分析模組
  - [資料來源與 OCR 規則（docs/data-sources.md）](./docs/data-sources.md)：`daybuy.tw` 三層解析、價牌照片關聯、內建 WebView 擷取與裝置端 ML Kit OCR
  - [發布與維護手冊（docs/release.md）](./docs/release.md)：建置指令、AI Studio／GitHub 同步注意事項、`google-services.json` 檢查與 Play 發布流程
  - [隱私與資料合規（docs/privacy.md）](./docs/privacy.md)：本機資料、網路存取、裝置端 OCR 與 Firebase Analytics／Crashlytics 揭露
- [隱私權政策（PRIVACY.md）](./PRIVACY.md)：對外揭露之應用程式隱私權政策
- [開源授權（LICENSE）](./LICENSE)：MIT License 授權條款

---

## 開源授權

- 本專案程式碼以 **MIT License** 開源授權，詳見 [LICENSE](./LICENSE)。
- 本應用程式所呈現之第三方內容（包含但不限於商品圖片、品牌商標、商品說明與價格資訊等）之著作權與相關權利均歸原權利人所有，不在本專案 MIT License 授權範圍內。
- 關於資料處理與隱私保護說明，請參閱 [隱私權政策（PRIVACY.md）](./PRIVACY.md)。

## google-services.json（本機與 CI）

`app/google-services.json` 不進版控（已列入 `.gitignore`）。Clone 後本機建置需自備該檔，放在 `app/google-services.json`；GitHub Actions CI 則由 repository secret `GOOGLE_SERVICES_JSON_B64`（該檔內容的 Base64）在建置前解碼注入。請勿提交該檔。
