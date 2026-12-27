# KENWOOD 耳機台版控制 App（獨立互通實作）

> 繁體中文 · 简体中文 · English — 三語介面
> JVCKENWOOD 一年未開放台灣地區使用官方 App、且封鎖日本 VPN，台灣購買者無法使用耳機設定功能。本專案為**獨立實作**，讓使用者操控自己擁有的耳機。

---

## 繁體中文

### 這是什麼
一個獨立開發的藍牙耳機控制 App，針對使用者自己購買的 KENWOOD 耳機（達發／Airoha 晶片），提供 EQ、降噪（ANC）、電量、音效模式等日常控制。**不是**原廠 App 的修改版或破解版。

### 做法原則（不可違反）
1. **獨立實作**：程式碼全部自行撰寫。協定依據為公開的達發 RACE 文件、耳機實際回應，以及為了互通而查閱官方 App 的參數定義（只讀數值，不搬程式碼）。**禁止**把原廠 App 的原生函式庫（`libjl_*.so`）、資源、圖示或任何受著作權保護的素材搬進本專案。
2. **不含 OTA 韌體升級**：原廠 OTA 帶驗證與加密（`libjl_ota_auth.so`、`libjl_enc.so`），重寫等於繞過技術保護措施，且刷錯會使耳機變磚。本專案**不做**韌體升級，也不散佈任何原廠韌體檔。
3. **僅限使用者自己擁有的裝置**：互通性用途。
4. 功能可行性取決於協定側錄結果，無法事先保證每項功能都能重現。

### 功能範圍（規劃）
> 走原廠風格的介面與設定；功能實際能做到哪些取決於協定側錄結果。
- [x] 連線狀態顯示（已實機確認）
- [x] 左右耳電量顯示（已實機確認；充電盒電量耳機沒有回應）
- [x] 降噪／通透／關閉切換（已實機確認耳機接受並讀回）
- [x] 內建音效切換（編號 1～4 已實機確認；編號與名稱的對應待確認）
- [x] 自訂 EQ：10 段、五組可儲存可改名、可疊加在全部 5 組內建音效上（1.2.1 實機確認達發 AB1585 生效；只改耳機記憶體，不寫入儲存區）
- [x] 個人化音頻測試：8 頻段純音聽閾測試 ＋ 5 輪音樂 A/B 盲測（1.3.0 起，原生合成純音與即時 `0x0E03` 試聽，尚未實機確認）
- [x] 編碼（codec）開關／顯示（1.2.0 起，沿用使用者既有藍牙 App 的免 Shizuku 裝置關聯做法，尚未實機確認）
- [x] 原廠風格的設定頁（1.2.0 起，底部雙分頁分類呈現）
- [x] 三語介面（繁中 / 簡中 / 英文）

### 明確不做
- ❌ OTA 韌體升級 / 刷機 / 降版
- ❌ 繞過原廠地區鎖的任何手段（本 App 不碰原廠 App）
- ❌ 複製原廠程式碼、函式庫、韌體或素材

---

## 简体中文

### 这是什么
一个独立开发的蓝牙耳机控制 App，针对用户自己购买的 KENWOOD 耳机（达发／Airoha 芯片），提供 EQ、降噪（ANC）、电量、音效模式等日常控制。**不是**原厂 App 的修改版或破解版。

### 原则（不可违反）
1. **独立实现**：代码全部自行编写。协议依据为公开的达发 RACE 文档、耳机实际响应，以及为了互通而查阅官方 App 的参数定义（只读数值，不搬代码）。**禁止**把原厂 App 的原生库（`libjl_*.so`）、资源、图标或任何受版权保护的素材放入本项目。
2. **不含 OTA 固件升级**：原厂 OTA 带验证与加密，重写等于绕过技术保护措施，刷错会变砖。本项目**不做**固件升级，也不分发任何原厂固件。
3. **仅限用户自己拥有的设备**：互通用途。
4. 功能可行性取决于协议抓包结果，无法事先保证每项功能都能复现。

### 明确不做
- ❌ OTA 固件升级 / 刷机 / 降级
- ❌ 绕过原厂地区锁的任何手段
- ❌ 复制原厂代码、库、固件或素材

---

## English

### What this is
An independently developed Bluetooth headphone controller app for KENWOOD headphones (Airoha chipset) that the user **personally owns**, providing day-to-day control such as EQ, ANC, battery level, and sound modes. This is **not** a modified or cracked build of the official app.

### Principles (must not be violated)
1. **Independent implementation.** All code is written from scratch. The protocol is based on public Airoha RACE documentation, the headphones' own replies, and, for interoperability, parameter definitions looked up in the official app (values only, no code). The official app's native libraries (`libjl_*.so`), resources, icons, or any copyrighted assets **must not** be copied into this project.
2. **No OTA firmware updates.** The official OTA uses authentication and encryption; re-implementing it would circumvent a technical protection measure and a failed flash can brick the device. This project does **not** perform firmware updates and does **not** distribute any official firmware.
3. **User-owned devices only** — interoperability use.
4. Feature feasibility depends on protocol capture; not every feature is guaranteed to be reproducible.

### Explicitly out of scope
- ❌ OTA firmware update / flashing / downgrade
- ❌ Any means of bypassing the vendor's region lock
- ❌ Copying the vendor's code, libraries, firmware, or assets

---

協定參考 / Protocol references: [BoatBar](https://github.com/vaaibhavsharma/BoatBar) (MIT), [JBL-Headphones-Linux](https://github.com/Wayn-Git/JBL-Headphones-Linux) (MIT), [technics-az80-control](https://github.com/adriantung613/technics-az80-control)
