---
title: 賣場優惠情報 知識包索引
type: index
tags:
  - okf
  - documentation
  - deal-scout
  - android
updated: 2026-12-26
summary: 整理「賣場優惠情報」Android 專案的 Open Knowledge Format (OKF) 技術與維運知識文件索引。
---

# 賣場優惠情報 知識包（docs/）

本目錄採用 **Open Knowledge Format（OKF）**（Markdown + YAML Frontmatter）整理「賣場優惠情報」（`com.aistudio.dealscout.kvrpmw`）的產品、架構、資料來源、發布流程與隱私合規知識，所有內容皆對應專案實際實作。

## 文件清單

| 文件 | 主題（`type`） | 說明 |
|---|---|---|
| [overview.md](./overview.md) | `overview` | 產品定位、核心功能、三層瀏覽體驗、權限與非目標邊界 |
| [architecture.md](./architecture.md) | `architecture` | 技術棧、MVVM + Repository 分層、Room v4 遷移、裝置端 OCR、提醒與 Firebase 遙測 |
| [data-sources.md](./data-sources.md) | `reference` | `daybuy.tw` 三層爬蟲、價牌照片配對規則、歷史價格解析與 OCR 防呆規則 |
| [release.md](./release.md) | `runbook` | 建置測試指令、版本號與簽章管理、Play 發布檢查、`google-services.json` 同步還原與商店素材原則 |
| [privacy.md](./privacy.md) | `policy` | 對應 `PRIVACY.md` 的資料流盤點、Firebase／`ANDROID_ID` 揭露、裝置端 OCR 與權限合規 |

## 相關根目錄文件

- [README.md](../README.md)：專案介紹與公開入口
- [CODING_STYLE.md](../CODING_STYLE.md)：程式碼風格、命名、架構與版控慣例
- [PRIVACY.md](../PRIVACY.md)：對外公開之隱私權政策全文
- [LICENSE](../LICENSE)：MIT 開源授權條款
