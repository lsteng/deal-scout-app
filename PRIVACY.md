# 賣場優惠情報 隱私權政策

最後更新：2026-12-23

「賣場優惠情報」由 Reson Teng 開發。本 App 不要求註冊或登入，也不包含第三方廣告；我們不會要求您提供姓名、電子郵件、電話、精確位置或聯絡人資訊。為維持應用程式穩定運作並改善使用體驗，本 App 使用 Google Firebase Analytics 與 Firebase Crashlytics 蒐集基本使用分析與當機診斷資料。

## 資料處理與蒐集方式

- **使用分析與當機回報（Firebase Analytics 與 Firebase Crashlytics）**：
  - 本 App 整合 Google 提供的 Firebase Analytics 與 Firebase Crashlytics，在您使用 App 時自動記錄基本互動統計、裝置／系統環境資訊與當機堆疊紀錄，用於問題排查與效能改善。
  - 為關聯同一裝置之分析與當機紀錄，App 於啟動時會讀取裝置識別碼（Android ID，`Settings.Secure.ANDROID_ID`）並設定為 Firebase Analytics 與 Crashlytics 的 User ID。
  - 上述資料將傳送至 Google Firebase 伺服器，並依 [Google 隱私權政策](https://policies.google.com/privacy) 與 [Firebase 隱私權與安全性說明](https://firebase.google.com/support/privacy) 處理。
- **本機儲存資料**：收藏、採買筆記、提醒設定與自行建立的情報僅儲存在您的裝置本機，不會上傳至開發者伺服器；刪除 App 即會清除這些本機資料。
- **裝置端文字辨識（OCR）**：賣場價牌照片的優惠價文字辨識完全於您的裝置本機透過 Google ML Kit 離線執行，不會將價牌照片上傳至開發者或第三方伺服器。
- **公開網頁連線**：App 會連線至 `daybuy.tw` 公開網頁以整理賣場優惠資訊並載入商品圖片。此連線會使該網站依其政策處理必要的網路資訊（例如 IP 位址）。
- **通知權限**：通知權限僅用於您自行設定的優惠到期提醒。

## 資料來源聲明

本 App 為獨立開發工具，與 Costco 好市多及 daybuy.tw 無官方從屬、授權或合作關係。價格與優惠資訊以賣場現場標示及原資料來源最新公告為準。

## 聯絡方式

如有隱私權相關問題，請聯絡 reson.teng@gmail.com，或透過 GitHub 專案 Issues：https://github.com/lsteng/deal-scout-app/issues