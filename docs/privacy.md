---
title: 隱私與資料合規說明（Privacy）
type: policy
tags:
  - privacy
  - firebase
  - analytics
  - crashlytics
  - play-policy
updated: 2026-12-26
summary: 對應根目錄 PRIVACY.md，盤點本 App 的資料流向、Firebase Analytics／Crashlytics 與 ANDROID_ID 揭露、裝置端 OCR 邊界及權限使用原則。
---

# 隱私與資料合規說明

本文件為開發與維運參考，對外公開之正式隱私權政策以專案根目錄 [PRIVACY.md](../PRIVACY.md) 為準。

## 資料流與處理盤點

| 資料類型 | 處理方式與存放位置 | 是否上傳外部伺服器 | 用途說明 |
|---|---|---|---|
| 收藏、採買備註、提醒時間、自訂目擊情報 | 本機 Room 資料庫（`deal_scout_db`） | 否（僅存於使用者裝置，刪除 App 即清除） | 保存使用者個人整理與採買清單 |
| 價牌照片 OCR 文字辨識 | 裝置端 Google ML Kit（`text-recognition-chinese`） | 否（離線於裝置本機辨識，結果快取於本機 Room） | 從現場價牌照辨識優惠價與原價 |
| 優惠情報與商品圖片抓取 | 連線 `daybuy.tw` 公開網頁與圖片主機 | 是（向公開來源發出標準 HTTP 請求，來源站依其政策處理 IP 等必要連線資訊） | 整理賣場優惠圖文與價格資訊 |
| 使用分析與當機診斷 | Firebase Analytics 與 Firebase Crashlytics | 是（傳送至 Google Firebase，依 Google／Firebase 隱私政策處理） | 基本使用統計、當機堆疊收集與穩定度改善 |
| 裝置識別碼（`Settings.Secure.ANDROID_ID`） | 於 `MainActivity` 啟動時讀取原始值並傳入 `setUserId` | 是（隨 Firebase Analytics 與 Crashlytics 上報） | 關聯同一裝置之分析與當機診斷紀錄 |

## 不蒐集與不包含之項目

- 不要求註冊或登入帳號。
- 不要求使用者提供姓名、電子郵件、電話號碼、精確位置或聯絡人資訊。
- 不整合任何第三方廣告 SDK。
- 目前（第一階段）Firebase Analytics 僅啟用基本統計與 `setUserId`，未埋設自訂追蹤事件。

## 權限最小化與 Play 政策對齊

- **媒體選取**：手動新增目擊筆記選取照片採用免權限的 Android Photo Picker（`ActivityResultContracts.PickVisualMedia`），不宣告 `READ_EXTERNAL_STORAGE`、`READ_MEDIA_IMAGES` 等廣域儲存權限。
- **通知權限**：僅宣告 `POST_NOTIFICATIONS`，且僅於使用者自行設定優惠到期提醒時使用。
- **網路安全**：`AndroidManifest.xml` 設定 `android:usesCleartextTraffic="false"`，禁止明文 HTTP 傳輸。
- **文件同步原則**：任何新增 SDK、追蹤事件或資料欄位前，必須同步更新根目錄 `PRIVACY.md`、`README.md`、本文件及 Google Play Console「資料安全性」表單，不可保留與實作不符的「完全不收集」絕對敘述。
