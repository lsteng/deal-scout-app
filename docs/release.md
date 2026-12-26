---
title: 建置、同步與發布作業手冊（Release Runbook）
type: runbook
tags:
  - release
  - google-play
  - gradle
  - github
  - google-services
updated: 2026-12-26
summary: 彙整建置測試指令、版本號管理、Google Play 內部測試與上架檢查、AI Studio 同步後 google-services.json 還原程序，以及商店素材存放原則。
---

# 建置、同步與發布作業手冊

## 本機開發與驗證指令

```bash
# 編譯 Debug APK
./gradlew :app:assembleDebug

# 執行本機 JVM 單元測試（涵蓋爬蟲、價牌配對、歷史價格與 OCR 防呆規則）
./gradlew :app:testDebugUnitTest

# 編譯 Release App Bundle（.aab，需配置簽章環境變數）
./gradlew :app:bundleRelease
```

環境需求：JDK 11 以上、Android SDK（`compileSdk 36`、`targetSdk 36`、`minSdk 24`）。

## 版本號與識別規則

- **單一事實來源**：版本號僅維護於 `app/build.gradle.kts` 的 `defaultConfig`（`versionCode` 與 `versionName`）。
- **版本遞增原則**：每次上傳新版本至 Google Play（內部測試或正式版）前，必須將 `versionCode` 遞增 `+1`，並依原格式調整 `versionName`。
- **`README.md` 不寫版本與審查狀態**：`README.md` 維持長期通用說明，不記錄當下版本號或 Google Play 審查進度，避免文件過時與衝突。
- **固定識別值**：`applicationId` 維持 `com.aistudio.dealscout.kvrpmw`，`namespace` 維持 `com.example`，簽章設定維持原樣。

## `app/google-services.json` 版控與還原程序（重要）

本專案整合 Firebase Analytics 與 Firebase Crashlytics，依賴 `app/google-services.json`（Firebase 專案 `dealscoutapp-e5e27`，對應套件 `com.aistudio.dealscout.kvrpmw`）：

1. **納入版本控制**：`app/google-services.json` 必須保留於 Git 儲存庫中，**不得**加入 `.gitignore`。
2. **AI Studio 同步注意**：透過 AI Studio 同步／推送至 GitHub 時，同步流程可能會將 `app/google-services.json` 移除。
3. **每次推送後檢查清單**：
   - 推送至 GitHub 後，立即確認 `app/google-services.json` 是否存在於最新 commit 與工作區。
   - 若發現遭刪除，立即以 Git 歷史還原（例如 `git checkout HEAD~1 -- app/google-services.json`）或重新放回備份檔案後補交 commit，避免後續 Gradle 建置缺少 Firebase 設定而使 Analytics／Crashlytics 失效。

## 商店素材存放原則

- Google Play 商店截圖、置頂大圖（Feature Graphic）、宣傳橫幅與商店文案等上架素材**不提交至本程式碼儲存庫**，請於專案外的素材目錄或 Play Console 管理，以保持儲存庫精簡。

## Google Play 發布檢查清單

1. 確認 `app/google-services.json` 存在且內容對應 `com.aistudio.dealscout.kvrpmw`。
2. 確認 `app/build.gradle.kts` 中 `versionCode` 已遞增、`applicationId`／`namespace`／`signingConfigs` 未被誤改。
3. 確認 `./gradlew :app:testDebugUnitTest` 與建置皆通過，無未清理之暫存測試檔。
4. 確認 `PRIVACY.md` 與 Play Console「資料安全性（Data Safety）」聲明一致（包含 Firebase Analytics、Firebase Crashlytics 與 `ANDROID_ID` 揭露）。
5. 產出簽章 `.aab`（需設定 `KEYSTORE_PATH`、`STORE_PASSWORD`、`KEY_PASSWORD` 環境變數），先上傳至 Google Play「內部測試」驗證安裝、商品抓取、價牌放大、OCR 與 Firebase 回報正常，再依規劃推進測試軌道或正式版。
