# KENWOOD耳機EQ仿製App

雲端硬碟專案，`ROGNUC-5080` 與 `DARK_CP` 共用；同一時間只在一台操作。通用規範見上層 `..\CLAUDE.md`。

- 接手前先讀 `PROJECT_LOG.md` 開頭的「▶ 下次從這裡接續」；範圍與原則見 `README.md`。
- 完成重大進度後寫回 `PROJECT_LOG.md`，並更新 `..\_Claude同步\WORKSPACE_STATUS.md` 對應列。
- **版本保留上限**：本機 APK 與 GitHub Releases **最多只保留最新 5 版**；每次發新版後，超出 5 版的舊本機 APK 移至 Windows 資源回收桶，舊 Release 一併清理。
- 本 repo 是**公開的**：測試者的姓名、信箱、回報信內容（含曾配對裝置清單）、金鑰與密碼都不可寫進筆記、提交或 Release。

## 不可做
- 不含 OTA 韌體；不搬原廠的程式碼、函式庫、素材；不修改原廠 App，也不繞過它的地區或授權限制。
- 不對耳機寫入儲存區（NVKEY 寫入指令 `0x0A01`、`0x0A03`、`0x09FD`、`0x0E2B`）；不寫噪音增益（`0x0E06` 的 `0F`）；沒從耳機學到的通透代碼不可猜。
- `app\release.keystore`、`keystore.properties`、`私鑰備份\` 不可刪除、提交或外傳，遺失後已安裝的手機無法直接更新。
- FlyEQ 是 GPL-3，只能參考文件，不可搬程式碼或測試資料。
