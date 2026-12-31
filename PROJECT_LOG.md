# KENWOOD 耳機台版控制 App — 進度紀錄

專案起於 2026-12-24。通用規範見上層 `..\CLAUDE.md`。範圍與原則見 `README.md`（**乾淨室、不含 OTA、不複製原廠素材**）。

> 2026-12-24 資料夾由「KENWOOD耳機台版App」改名為「KENWOOD耳機EQ仿製App」。App 名稱、套件名稱、GitHub repo 網址都沒變。

## 2026-12-31 介面語言補到 17 種（尚未發布，版號未改）

- **來源**：使用者要求所有 App 補齊熱門語系。AGY 改碼，Claude（B-PC端助手）審查、編譯。
- **語言**：繁中、簡中、英、日、韓、德、法、西、葡（巴西）、俄、印地、印尼、越南、泰、義、土耳其、阿拉伯；各 128 條，鍵值與格式符號核對無缺漏。
- **切換**：新增 `AppLanguage.kt`（Android 13 以上用 LocaleManager，以下用 SharedPreferences），設定頁一行顯示目前語言，點開才列出。
- **沒有動到**：藍牙協定、版號、簽章設定。
- **驗證**：4090 編譯 debug 版成功（148 秒）。
- **模擬器**：4090 Android 17 模擬器拍 51 張（17 語系 × 主畫面／設定／語言選單），在 `docs/screenshots/2026-12-31_17語系/`。無截字、無漏翻、阿拉伯文由右至左正確；App 內切換與重開後保留皆正常；無閃退。
- **未驗證**：連上耳機後才出現的畫面（降噪、音效、自訂 EQ、個人化測試）各語系版面、實機、Android 12 以下的切換、深色主題、母語者校對。

## ▶ 下次從這裡接續（2026-12-24 由 DX檔案管理器 對話交接，之後由新專案對話負責）

**現況**：最新正式版 **1.3.4（versionCode 18）**，https://github.com/dx9901mk5/kenwood-tw-headphones/releases/latest 。目標耳機 KENWOOD GLASS Core Pro（達發 `AB1585_Earbuds`，RACE 協定），耳機在測試者手上，使用者本人沒有。下方早期段落寫的「杰理」已更正，以達發為準。

| 功能 | 狀態 |
| :--- | :--- |
| 連線、左右耳電量、降噪／通透／關閉 | 耳機已接受並讀回 |
| 內建音效 1～5（FLAT／BASS／CLEAR／DYNAMIC／VOCAL） | 已由實機讀回曲線頻響確認對應順序，`1.2.2` 按鈕直接顯示名稱 |
| 藍牙編碼（LDAC／AAC／SBC）顯示與免 Shizuku 切換（CDM） | **實機已確認可讀**：`LDAC 96 kHz 32-bit (cdm=true, options=LDAC/SBC/AAC)`；實際切換待測 |
| 自訂 EQ（五組、10 段）與 5 組內建音效疊加 | **`1.2.1` 實機已確認 `lead=0x01` 有效**；`1.2.2` 改為保留全部 5 組原廠曲線供自由疊加並新增「關閉自訂」鈕（待實機驗證疊加效果） |
| 個人化音頻測試（純音聽閾測試 ＋ 音樂 A/B 盲測） | **`1.3.0` 新增**（100% 乾淨室，原生 `AudioTrack` 合成漸強純音＋即時 `0x0E03` 試聽與對比，一鍵存入自訂槽；**待實機驗證**） |
| 雙分頁原廠風格設定頁、深色主題、App 內自動更新、Gmail 回報 | 可用（`1.2.1` 實機 `SysEQ` 確認 OPPO Android 17 `session 0` 回 Error -3，驗證硬體 `0x0E03` 為正解） |
| 充電盒電量 | 耳機沒有回應 |

**下一步**
1. 使用者說「收信」或「讀回報」：到 Gmail 找主旨含 `KENWOOD TW` 的回報，確認 `1.2.2` 內建音效疊加與 `1.3.0` 個人化音頻測試（純音聽閾／音樂 A/B 盲測）實機體驗。
2. 風聲消除（代碼未知，不可猜）等其他細節待實機資料確認。

**發版流程（使用者要求一律發正式版並給連結）**
1. 調高 `app/build.gradle.kts` 的 versionCode／versionName。
2. 先問 APP建制主管，回「可以開始」才編譯：`.\gradlew.bat :app:assembleRelease`（JDK 17；產物在 `D:\PCAssistantData\android-build\kenwood-tw\app\outputs\apk\release\`）。
3. 核對版本，簽章 SHA-256 須為 `f877ca62073bb6dc3788adf6e4669ce3ae2d0aef71bae38bee661e4b522f0590`。
4. 寫本檔，確認暫存清單沒有金鑰或 APK，提交並推送 `main`。
5. `gh release create vX.Y.Z <apk> --target main --latest`，說明用繁中／簡中／英文；確認 `releases/latest` 與下載連結可用（App 靠它偵測更新）。
6. **保留上限（最多 5 版）**：本機建置輸出目錄的 APK 與 GitHub Releases 最多只保留最新 5 版（舊本機 APK 移至 Windows 資源回收桶，超出 5 版的舊 Release 一併清理）。
7. 回報 APP建制主管；通知推文子代理「僅供知悉，不要對外發文」。

**參考資料**：`D:\PCAssistantData\tmp\race\`（公開協定文件）、`D:\PCAssistantData\tmp\racetest\eq\`（EQ 離線驗證程式 `T2.java`），只在 5080，屬暫存。

## 進度檔用法
- 完成重大進度後寫回本檔，並更新 `..\_Claude同步\WORKSPACE_STATUS.md` 對應列。
- 筆記放 `docs\notes\`；不寫入密碼、金鑰、token。

## 2026-12-24 專案成立與初步分析（由 DX檔案管理器 對話交接）

使用者需求：JVCKENWOOD 一年未開放台灣使用官方 App、且封鎖日本 VPN，台灣購買者無法設定耳機。需要一個自己的控制 App。

### 原廠 App 盤點（唯讀分析，未修改原檔）
- 檔案：`KENWOOD Headphones_1.0.1(14).apks`（雲端硬碟 `apk need\KENWOOD APP\`），分割安裝包。
- package `com.jvckenwood.kenwoodheadphones`，versionName 1.0.1 / versionCode 14，minSdk 26、targetSdk 36。
- 技術框架：**Flutter**（`libflutter.so`、`libapp.so`、`assets/flutter_assets/`）。
- 晶片：**杰理 JieLi**。原生庫：`libjl_bluetooth.so`、`libjl_eq.so`、`libjl_enc.so`、`libjl_ota_auth.so`、`libjl_ota`、`libjlaudio.so`、`libbridgejkcpsaudio.so`、`libnative-anc*.so`（ANC）、`libnative-peq.so`（PEQ／參數式 EQ）、`libnative-ha.so`。
- 保護：含 **pairip**（`com.pairip.licensecheck.*`、`com.pairip.application.Application`）＝ Google Play 授權檢查；`com.android.vending.CHECK_LICENSE`。→ 這是「裝了會鎖區／要求從 Play 取得」的來源之一。
- 權限：BLUETOOTH / BLUETOOTH_ADMIN / BLUETOOTH_SCAN / BLUETOOTH_CONNECT、ACCESS_FINE/COARSE_LOCATION、RECORD_AUDIO、MODIFY_AUDIO_SETTINGS、POST_NOTIFICATIONS 等。

### 關鍵結論
- 原廠用杰理 SDK 走藍牙控制耳機。我們要做的是**自行側錄 BLE/SPP 封包、重建協定**，不碰原廠 .so 與韌體。
- `libnative-peq.so` 顯示 EQ 是參數式（PEQ）。

### 功能需求（使用者 2026-12-24 補充）
- EQ 有「自訂」：約 **5 組自訂預設，可儲存、可改名**。這是要做到的重點之一。
- 其餘：EQ 調整、ANC／環境音切換、電量、音效模式。

### 待辦（新對話接手）
1. 架設協定側錄環境（原廠 App 在手機實際操作，側錄與耳機之間的藍牙封包）。
2. 解出：連線握手、讀電量、EQ 讀寫（含自訂預設的儲存與命名）、ANC 模式。
3. 設計 App 架構（建議 Kotlin + Jetpack Compose，或與既有 DX 系列一致的工具鏈），三語資源（繁中／簡中／英文）。
4. 逐步實作並以**使用者自己的耳機**實機驗證。
5. 建 GitHub repo。

### 硬性界線（重申）
- 不做 OTA 韌體升級、不散佈原廠韌體、不繞原廠地區鎖、不複製原廠程式碼／庫／素材。
- Android 建置與模擬器：依 `..\CLAUDE.md` 強制分工，先問該台 APP建制主管；5080 不開模擬器。
- 實機操作手機用技能 `pc-assistant-phone-control`。

## 2026-12-24 範圍補充（使用者）

- App 走**原廠風格**的介面與設定頁。
- **主力功能**：降噪 / 通透（環境音）模式的切換與細節對應。先撈這塊。
- EQ：含自訂約 5 組、可儲存可改名（同前）。
- **編碼（codec）**：本 App 只做開關／顯示；**編碼偵測沿用使用者既有的「藍牙 App」專案**，向該專案索取偵測做法與程式碼（乾淨室：是使用者自己的程式，可用）。
- **OTA 確認不做**（使用者再次確認「Ota 不能用」）。
- 使用者稍後提供耳機確切型號，再做比對。

## 2026-12-24 GitHub 儲存庫與編碼偵測

- GitHub 私有儲存庫已建立並推送 main：https://github.com/dx9901mk5/kenwood-tw-headphones （先設私有，之後要公開再改）。
- 已向「B-藍牙code app」對話（`local_22a70873-f39b-46d7-b713-f228e33ea93f`，資料夾 `DX_Bluetooth_Wifi code`）索取編碼（codec）偵測做法與可重用程式；本 App 只做「顯示目前編碼＋切換」，偵測沿用該專案。回覆到後補記到此。

## 2026-12-24 骨架、公開、固定簽章、自動更新

- **GitHub 已改公開**：https://github.com/dx9901mk5/kenwood-tw-headphones （可分享給朋友）。
- **固定簽章**：`app/release.keystore`（RSA 4096，效期 ~27 年），SHA-256 `F8:77:CA:62:07:3B:B6:DC:37:88:AD:F6:E4:66:9C:E3:AE:2D:0A:EF:71:BA:E3:8B:EE:66:1E:4B:52:2F:05:90`。密碼在 `keystore.properties`（本機，git 已排除）；備份在 `私鑰備份/`（整個資料夾已排除，不上 GitHub）。**切勿遺失此金鑰，否則無法對既有安裝做覆蓋更新**。
- **App 骨架**（提交 f88a5db）：Kotlin+Compose，package `com.dx9901mk5.twsheadphones`，versionName 0.1.0；工具鏈同 DX（AGP 9.5.3 / Gradle 9.9.4 / compileSdk 37.2，release 先關 R8）。三語：en 預設、zh-rTW、zh-rCN。
- **自動檢查更新/下載安裝**：`update/UpdateChecker.kt`（查本專案 GitHub Releases latest、比對版號、下載 APK）＋ `update/ApkInstaller.kt`（PackageInstaller 喚起系統安裝）。設定頁可開關「自動檢查更新」（預設開，開啟時自動查一次）。更新來源＝GitHub Releases，所以日後每次發版要在這個 repo 建 Release 並附簽章 APK。
- **待辦**：①已向 APP建制主管申請建置檔期，驗證 `:app:assembleRelease` 能編譯過（尚未編譯）。②藍牙 App 的編碼偵測回覆。③使用者提供耳機型號後做比對、再規劃協定側錄。
- App 名稱目前用中性「耳機控制 / Headphone Control」當佔位；若要用原廠名當標題，商標風險你自行斟酌。

## 2026-12-24 首次編譯通過
- `:app:assembleRelease` **BUILD SUCCESSFUL in 41s**（SdkPool\Sdk1，init script 自動指派，無異常）。
- 產出 `app/build/outputs/apk/release/KenwoodTW-v0.1.0-release.apk`（約 13.4 MB），固定簽章 SHA-256 `F8:77…05:90` 驗證相符，targetSdk 37。
- 骨架與自動更新機制可編譯。尚未實機測試（啟動、更新流程、安裝權限）。
- 下一步：要發 v0.1.0 測試 Release（讓朋友試安裝與自動更新）由使用者決定；功能面等耳機型號與協定側錄。

## 2026-12-24 耳機型號確認：KENWOOD GLASS Core Pro
- 使用者提供實機配對名稱「KENWOOD GLASS Core Pro」（三星手機藍牙清單）。這是耳機型號，不是 App 名稱。
- 對照原廠 App 分析：杰理 JieLi 晶片、有 ANC（`libnative-anc*.so`）、PEQ 參數式 EQ（`libnative-peq.so`）。推測走杰理 RCSP（Rich Content Service Protocol）over BLE/SPP。
- **功能對應的現實**：光有型號無法「對好功能」。ANC/通透/EQ 的實際指令要嘛(1)側錄原廠 App 與耳機的藍牙封包，要嘛(2)實作杰理 RCSP 並對這支耳機實測調整。兩條路都要**實機**參與。
- 原廠 App 是 sideload＋pairip 授權檢查，可能根本開不起來→（1）側錄路徑可能被卡；需確認官方 App 是否能實際連線操作。
- 下一步：向 B-藍牙code app 詢問 RCSP/編碼；與使用者確認走哪條協定取得路線。功能未驗證前不上傳 Release。

## 2026-12-24 協定路線確定：用杰理官方 RCSP SDK（可行性高）
- 找到杰理官方開源 SDK `Jieli-Tech/Android-JL_Bluetooth`，**Apache-2.0**（可用、可散佈，附授權與出處、不用其商標）。
- **明確支援降噪/通透模式**：`RCSPController.setCurrentVoiceMode / getCurrentVoiceMode / getAllVoiceModes`（VoiceMode＝正常/降噪/通透）。另有場景降噪、風噪、人聲增強、自適應 ANC。還有 EQ、認證、電量（DeviceInfo）。
- 整合方式：手動放 aar（rcsp + jldecryption + eq）＋ gson；不放 OTA aar。細節與 API 寫在 `docs/notes/2026-12-24_杰理RCSP_SDK整合參考.md`。
- 編碼（LDAC）另走 DXCodecMaster 的 A2DP/Shizuku 方案，與 RCSP 獨立。
- **唯一主要風險**：KENWOOD 若改過 RCSP 認證金鑰，SDK 可能連不上/讀不到 → 需實機才驗證得出；若真被鎖再改走封包側錄。
- 下一步：把 SDK aar 整合進 App、實作 掃描/連線 + 降噪通透切換 + EQ + 電量，建置出測試 APK，再用你的耳機實測。功能驗證過才上傳 Release。

## 2026-12-24 接入杰理 RCSP SDK，0.2.0 測試版可編譯（尚未實機驗證）
- `app/libs/`：官方 aar（rcsp 4.2.0、jldecryption、jl_eq、jl-component-lib）＋ Apache-2.0 授權與 NOTICE。沒有放 OTA 的 aar。
- `rcsp/HeadphoneManager.kt`：初始化、BLE 掃描／已配對清單、BLE 或 SPP 連線、電量、噪聲模式（關閉／降噪／通透）、EQ 讀寫、診斷紀錄。簽名都用 `javap` 對過官方 aar。
- `rcsp/EqSlots.kt`：五組自訂 EQ 存手機端、可改名，套用時走耳機的「自訂」模式。
- 畫面：耳機卡、噪音控制、等化器、設定（自動更新、裝置認證開關）、診斷紀錄（可複製）。三語字串齊。
- 建置輸出改到 `D:\PCAssistantData\android-build\kenwood-tw\`（在雲端硬碟內建置會被同步程式鎖檔，`mergeReleaseNativeLibs` AccessDenied）。SDK 資源需要 AppCompat，已加相依。
- `:app:assembleRelease` 通過，`KenwoodTW-v0.2.0-release.apk` 約 15.9 MB，固定簽章相符。
- **未驗證**：能否連上 GLASS Core Pro、認證是否通過、降噪／通透是否真的切換、EQ 增益範圍（暫用 -8～+8）與頻段。全部要實機測。
- 測試方式：裝 0.2.0 → 授權藍牙 → 「已配對裝置」選耳機 → 先試 BLE、不行試 SPP → 仍不行到設定關「裝置認證」重開再試 → 把「診斷紀錄」複製回報。

## 2026-12-24 發布 0.2.0 測試版（使用者要求，耳機在朋友那邊）
- GitHub Release `v0.2.0`，標為 **pre-release**：https://github.com/dx9901mk5/kenwood-tw-headphones/releases/tag/v0.2.0 ；APK 直接下載連結回 HTTP 200。
- 因為是 pre-release，App 內的自動更新（查 `releases/latest`）**不會**把它當成最新版；等實機驗證過再發正式 Release。
- 仍未在 GLASS Core Pro 上驗證。等朋友回報診斷紀錄。
- 未通知推文代理（測試版、只給朋友試，使用者沒要求對外推廣）。
- 2026-12-24 使用者要求改為正式版以便自動更新：`v0.2.0` 已取消 pre-release 並設為 latest，`releases/latest` 回傳 v0.2.0 與 APK。之後每次修正：調高 `versionCode`／`versionName` → 建置 → 用同一把金鑰簽章 → 建新的正式 Release 並附 APK，已安裝的 App 就會自動偵測更新。

## 2026-12-24 0.2.1：用 Gmail 回報紀錄（使用者要求）
- 新增 `report/LogReporter.kt`：診斷卡按「用 Gmail 回報紀錄」→ 開 Gmail（沒有就用其他郵件 App，再沒有就複製），收件人／主旨／內容帶好，由使用者自己按傳送。藍牙位址遮蔽只留後兩碼。
- 新增閃退紀錄（存 App 私有目錄 `last_crash.txt`），下次回報時一併附上。
- `:app:assembleRelease` 通過，簽章相符。寄信流程與耳機功能都還沒實機驗證。

## 2026-12-24 0.2.2：展開勾選清單、記憶與切換、改名（使用者要求）
- 藍牙清單預設收合，點了才展開；可勾選多支，存在 `rcsp/SavedDevices.kt`（SharedPreferences），每支各記 BLE／SPP。
- 切換：先斷開目前這支，收到斷線事件（或 3 秒逾時）再連下一支；切換時清掉上一支的電量／模式／EQ。
- App 名稱加註「KENWOOD模擬」（三語）；package 不變，可直接覆蓋更新。
- 修正標題與系統狀態列重疊（edge-to-edge ＋ safeDrawingPadding，系統列圖示固定深色）。
- `:app:assembleRelease` 通過、簽章相符。畫面、勾選、切換與耳機功能都還沒實機驗證。

## 2026-12-24 首份實機回報（0.2.2，Samsung SM-F968B，Android 17）：連不上；先前「杰理晶片」判斷很可能錯誤
- 結果：BLE 兩次都在 10 秒整逾時（status 3→0），SPP 一次 7 秒後失敗（3→2）。從未進到認證階段，所以**與裝置認證無關**，關掉認證沒有幫助。App 本身可啟動、勾選、寄出回報（這些已實機驗證）。
- **更正**：先前只看到 `libjl_*.so` 就認定 GLASS Core Pro 是杰理，沒有查證。原廠 App 同時含杰理與達發（Airoha）兩套：
  - `com.airoha.sdk.api` 有 139 處參照，遠多於杰理；`libnative-anc-1568.so`／`anc-158x.so` 對應達發 AB1568／AB158x，`libapp.so` 內有 `AB1568_V3`、`AB158x`。
  - 含達發的 SPP UUID `00000000-0000-0000-0099-aabbccddeeff` 與 BLE UUID（`5052494d-2dab-0341-6972-6f6861424c45`，尾段 ASCII 為 airohaBLE）。
  - 型號設定檔裡明寫杰理的只有測試型號 `HA-JLAPP`、`AC897N_1`；GLASS Core（KH-CRZ90T）與 KH-CRZ100T 是另外的正式型號，支援 LDAC。
- 結論：GLASS Core Pro **很可能是達發**，尚未由實機證實。證實方法：讀手機上該耳機的服務 UUID（`BluetoothDevice.getUuids()`／`fetchUuidsWithSdp()`），不需要先連上。
- 影響：若是達發，杰理 SDK 對這支耳機完全無效，降噪／通透／EQ 要另做達發協定。不可搬用原廠 App 內的達發程式庫。

## 2026-12-24 0.2.3：耳機晶片偵測版（使用者要求直接發正式 Release）
- 新增 `rcsp/DeviceProbe.kt`：讀已快取與 SDP 查得的服務 UUID、掃 8 秒 BLE 廣播、試開已知 SPP 通道後立即關閉；不對耳機送指令。結果寫進診斷紀錄。
- 回報按鈕改為「偵測耳機並用 Gmail 回報」：先偵測勾選的耳機（最多 3 支）再開 Gmail。
- 判讀：出現 `<= Airoha SPP`／`Airoha BLE` 即達發；出現 `<= JieLi BLE` 即杰理。
- 連線失敗提示不再建議關閉裝置認證；README 的晶片說明改為「確認中」。
- 編譯通過、簽章相符；偵測流程尚未實機驗證。

## 2026-12-24 第二份實機回報與 0.3.0：確認達發晶片，改用 RACE 協定
- 0.2.3 回報：GLASS Core Pro 的 SDP 有 `00000000-0000-0000-0099-aabbccddeeff`（達發 SPP）與 `5052494d-2dab-0341-6972-6f6861424c45`（達發 BLE），無杰理服務；試開達發 SPP 為 **OK**。另有用途不明的 `0000ff01-…-00805f9b34ff`、`df21fe2c-…`。**晶片確認為達發。**
- 0.3.0 移除杰理 SDK 相依（aar 檔仍留在 `app/libs/`，未打包），自行實作 RACE：`rcsp/RaceFrame.kt`（編碼／切包）、`rcsp/HeadphoneManager.kt`（RFCOMM 連線與指令）。
- 協定依據（只參考文件，未搬程式）：vaaibhavsharma/BoatBar `docs/PROTOCOL.md`（MIT）、Wayn-Git/JBL-Headphones-Linux（MIT）、adriantung613/technics-az80-control。
- 指令：讀 `0x0CD4` 左右、`0x0CD6` 電量、`0x0040` 充電盒、`0x0901` 模組 5 噪音／0 EQ、`0x0D00` 另一耳；寫只有 `0x0E06`（關閉 `00 0B`、降噪 `00 0A F 01`、通透 `00 0A F type`），並以 `0x0D01` 轉送另一耳。
- **通透代碼不可猜**：BoatBar 記錄別款耳機送 5～7 會重開並嘯叫。App 改為讀到耳機自己回報 >4 的代碼才記住並使用。也不要寫噪音增益（`0F`），別款曾因此失去降噪。
- EQ 暫時拿掉（`EqSlots.kt` 保留未使用）。已不需要定位權限。
- 驗證：編譯通過、簽章相符；封包編碼與切包以公開文件的實際位元組比對全數相符。**尚未在 GLASS Core Pro 上驗證。**

## 2026-12-24 第三份實機回報（0.3.0）與 0.3.1：連線、電量、降噪／關閉成功
- 回報（SM-F968B）：**連線成功**，左右耳電量皆 100%；`0E06` 關閉與降噪都回狀態 00，`0901` 讀回 filter 0／1 跟著變；另一耳（relay id 06）也回 00。`0040` 充電盒電量沒有回應。使用者未填聽感，**實際聽起來如何尚未確認**。
- **0.3.0 的錯誤**：`0901` 模組 5 的最後一碼是噪音類型。耳機原本是 filter 1／type **5**，0.3.0 送 type 1 後就變成 1。官方 App 內達發 `AirohaAncMode`：0 HYBRID、1 FF、2 FB、4 PASSTHROUGH、5 FULL_ADAPTIVE、6 HYBRID_PASSTHROUGH、7 PASSTHROUGH_FB、8 ADAPTIVE_PASSTHROUGH、9 VIVID_PASSTHROUGH。也就是 0.3.0 把全自適應降噪換成單純前饋，效果可能變差。0.3.1 改送 type 5，被拒絕才退回 1。
- 通透：朋友沒做「在耳機上切到通透」這步，所以沒學到代碼。官方設定檔 `00111_000_000_KH-CRZ90T.json`（GLASS Core，**不是 Pro**；App 內沒有 Pro 的設定檔）預設右耳點一下＝NC/Ambient（循環：降噪→外音→關閉），左耳長按＝音效切換。0.3.1 改為明確引導點右耳、連代碼與類型一起記，還沒學到時每秒讀一次。
- 模式判斷改為同時看代碼與類型（type 4／6／7／8／9 視為通透）。
- 新增內建音效 1～5（`0x0900 00 00 idx`，只選編號不寫內容）。官方順序 FLAT、BASS、CLEAR、DYNAMIC、VOCAL；回報時耳機為 4，編號從 0 或 1 起算未定，介面先只顯示數字。
- 官方噪音模式還有 Wind Cut（風聲消除），代碼未知，未做。官方自訂 EQ 為 CUSTOM 1～3。
- 回報信改為預填問題。README 的「乾淨室／一律自行側錄」改為如實描述（曾查閱官方 App 的參數定義，未搬程式碼）。
- `:app:assembleRelease` 通過（55 秒，Sdk1），versionCode 7，簽章 f877ca62…0590 相符。0.3.1 的新功能尚未實機驗證。

## 2026-12-24 第四份實機回報（0.3.1）與 0.3.2：通透成功、修正回報信隱私問題
- 回報（SM-F968B）：在耳機上切到通透後讀到 **filter 5／type 6（HYBRID_PASSTHROUGH）**；從 App 送 `0E06 00 0A 05 06` 回 00，讀回相符，另一耳也回 00。降噪 `00 0A 01 05` 同樣成功，讀回 1／5。音效 `0900` 編號 1～4 皆成功（5 未按）。紀錄長度內沒有斷線。使用者仍未填聽感。
- 0.3.2：GLASS Core Pro 直接內建通透 5／6，不必先學；其他機型仍須先從耳機學到。
- **隱私**：耳機會推送 `00FF` 類型 `11` 的曾配對裝置清單（名稱＋藍牙位址），0.3.1 以前會以十六進位寫進紀錄與回報信，MAC 遮蔽沒擋到。0.3.2 起 `00FF` 長內容只記類型與長度。筆記與 repo 不可寫入該內容。
- **KENWOOD 自訂通知 `00FF`**：`03 <功能編號> <值>`，功能編號疑似等於官方設定檔的 ID：切到通透時收到 `03 22 02`（ID 34 噪音控制，選項 0 降噪、1 風聲消除、2 外音、3 關閉）；另見 `03 09 1D`（ID 9 音樂音量）。推測 ID 19（`13`）為音效模式，值對應 FLAT 0、BASS 1、CLEAR 2、DYNAMIC 3、VOCAL 4。App 收到 19／34 會立刻讀回，下一份回報可藉長按左耳確定 `0900` 編號對應的名稱。寫入格式未知，不可猜。
- `:app:assembleRelease` 通過（45 秒，Sdk1），versionCode 8，簽章 f877ca62…0590 相符。0.3.2 尚未實機驗證。

## 2026-12-24 1.0.0：深色主題跟隨系統（使用者要求直接發 1.0）
- Compose 依 `isSystemInDarkTheme()` 切換深淺配色，系統列圖示同步；新增 `values-night/themes.xml`，深色模式啟動時不會閃白。沒有手動切換選項，一律跟系統。
- 功能與 0.3.2 相同。自訂 EQ、編碼切換仍未做。
- `:app:assembleRelease` 通過（12 秒，Sdk1），versionCode 9，APK 內含 night 主題，簽章 f877ca62…0590 相符。深色畫面尚未實機看過。

## 2026-12-24 1.1.0：自訂 EQ（五組、可改名）
- 新增 `rcsp/Peq.kt`（自行撰寫）：10 段圖形等化器 31～16k Hz、±10 dB、Q 1.41，產生達發 `0x0E03` 即時等化器內容。**只改耳機記憶體，不寫 NVKEY**；重選內建音效（同編號時先切隔壁再切回）即還原。
- `0x0E03` 會取代原廠調音，所以連線後先用唯讀 `0x0A00` 讀 `0x1002` 晶片名、`0xE402` 音效清單與各組曲線，以第一組為底疊加使用者調整；段數超過 10 時用最小平方法近似。讀不到原廠曲線時介面會提示聲音可能偏悶。
- 內容第一個位元組用 `00`（藍牙音樂）；別款晶片有用 `01` 的紀錄，若回報出現 `custom EQ failed: status=…` 再檢查這點。取樣率跟隨讀到的原廠內容，讀不到時用 44.1k＋48k；LDAC 96k 是否需要另外的區塊未知。
- 使用中的組別會記住，重新連線後自動再送；在耳機上切換音效時取消自訂狀態。整體音量自動下降，峰值不超過原廠曲線，避免破音。
- 離線驗證（以公開的達發實機資料，資料不進 repo）：30 筆函式庫對照最大誤差 0.24 dB；48 組組合解碼後失敗 0；一般調法最大誤差多在 1 dB 內，極端鋸齒 3.4 dB。**尚未在 GLASS Core Pro 上驗證**，`0x0E03` 與 `0xE402` 在這支耳機上是否有回應未知。
- versionCode 10。

- 1.1.0 已發布：commit `de95089`，`:app:assembleRelease` 3 次皆通過（Sdk1），簽章 f877ca62…0590 相符。

## 2026-12-24 1.2.0：藍牙編碼（LDAC）免 Shizuku 切換、雙分頁原廠風格設定頁、清理杰理殘留
- 新增 `codec/CdmHelper.kt` 與 `codec/CodecController.kt`（沿用使用者既有 `DXCodecMaster` 的 CompanionDeviceManager 裝置關聯做法，不需 Shizuku）：支援讀取目前 A2DP 編碼／取樣率／位元深度、一鍵建立系統裝置關聯、切換可選編碼（LDAC／AAC／SBC 等）與 LDAC 四檔音質（990 / 660 / 330 / 自動 ABR）；讀取與切換過程同步寫入診斷紀錄。`AndroidManifest.xml` 加入 `companion_device_setup` 宣告。
- 整理 `MainActivity.kt` 為底部雙分頁（控制／設定），設定頁依原廠風格分為一般與更新、外觀主題、診斷與回報（即時紀錄預設收合）、關於本 App，三語字串同步補齊。
- 經使用者同意，將未使用的 `app/libs/`（杰理 `.aar` 與授權文字檔）移至 Windows 資源回收桶。
- versionCode 11，`:app:assembleRelease` 通過（47 秒，Sdk1），`KenwoodTW-v1.2.0-release.apk` 約 12.9 MB，固定簽章 SHA-256 `f877ca62…0590` 相符。**新功能皆尚未實機驗證。**

## 2026-12-27 第五份實機回報（1.2.0）與 1.2.1：修正達發 AB1585 0x0E03 `lead=0x01` 與另一耳轉送、整合一次性偵測
- 回報（OPPO CPH2841，Android 17，GLASS Core Pro）：
  - **CDM 免 Shizuku 編碼讀取成功**：`LDAC 96 kHz 32-bit (cdm=true, options=LDAC/SBC/AAC)`。
  - **晶片與原廠調音讀回成功**：`AB1585_Earbuds`，`0xE402` 讀出 8 組音效（`E410`～`E414` 內建 5 組＋`E42D`～`E42F` 原廠自訂 3 組，皆含 rates `[1, 2, 5, 6]`＝44.1k/48k/88.2k/96k；第 1、2 組含 phase 0 與 phase 1）。降噪（`1/5`）與通透（`5/6`）雙耳皆成功。
  - **自訂 EQ 無效**：`0x0E03` 全部回 `< 5B 0E03 [00]` 但測試者聽不到任何變化。對照達發 V3 協定文件（`AB1568_V3` / `AB1585`），V3 架構的 `0x0E03` 第一個位元組 `lead` 應為 **`0x01`**（舊版 AB155x 才是 `0x00`），且先前未透過 `0x0D01` 轉送另一耳。
- **1.2.1 修正**：
  - `Peq.kt` / `HeadphoneManager.kt`：對讀到原廠 `0xE402` 曲線的 V3 晶片改優先送 `lead = 0x01`（被拒才退回 `0x00`），並在收到 `00` 後透過 `0x0D01` 同步轉送另一耳（partner）。
  - 新增 `codec/AudioEqProbe.kt` 並整合至 `LogReporter.kt` 與回報按鈕：按回報時一次性唯讀偵測藍牙編碼／CDM 狀態與 Android 系統端軟體 EQ（`DynamicsProcessing`／`Equalizer`／`BassBoost`／`Virtualizer`／`LoudnessEnhancer` 與 OEM 音效清單），寫入回報表頭 `Codec:` 與 `SysEQ:`。
- versionCode 12，`:app:assembleRelease` 通過（43 秒，Sdk1），固定簽章 SHA-256 `f877ca62…0590` 相符。**尚未實機驗證。**

## 2026-12-27 第六份實機回報（1.2.1）與 1.2.2：自訂 EQ 實機有效！改為支援 5 組內建音效 × 自訂 EQ 自由疊加
- 回報（OPPO CPH2841，Android 17，GLASS Core Pro）：
  - **自訂 EQ 實機有反應！** `0x0E03` 帶 `lead = 0x01` 由 agent 接受（`< 5B 0E03 [00]`）後生效；手動 `0x0D01` relay 給 partner 回 `01`（表示 agent 端已統一處理，不需手動轉送）。
  - **問題**：測試者回報套用自訂 EQ 後無法疊加原本的 5 個內建音效（因為舊程式只保留第 1 組 `E410` FLAT 當底，丟掉 2～5 組曲線）。
  - **`AudioEqProbe` 回報**：OPPO Android 17 上 `session 0` 系統音效全回 `Error: -3`，驗證耳機硬體 `0x0E03` 為正解。
- **1.2.2 修正**：
  - `HeadphoneManager.kt`：保留全部 5 組原廠曲線（`1 FLAT`、`2 BASS`、`3 CLEAR`、`4 DYNAMIC`、`5 VOCAL`）；套用自訂 EQ 時改以目前選中的內建音效曲線為底疊加；切換內建音效 1～5 時若自訂 EQ 啟用中會自動以新底曲線重新疊加；新增 `disableCustomEq()` 一鍵還原純內建音效；移除多餘的 `0x0D01` EQ relay。
  - `MainActivity.kt` 與三語字串：內建音效按鈕直接標示名稱並維持高亮、自訂 EQ 卡新增「關閉自訂」按鈕。
- versionCode 13，`:app:assembleRelease` 通過（47 秒，Sdk1），固定簽章 SHA-256 `f877ca62…0590` 相符。**疊加效果待實機驗證。**

## 2026-12-27 1.3.0：個人化音頻測試（純音聽閾測試 ＋ 音樂 A/B 盲測）
- 新增 `tuning/PureTonePlayer.kt`：使用 Android 原生 `AudioTrack`（48 kHz mono 16-bit）合成平滑淡入淡出脈衝純音，音量從 -54 dB 緩慢階梯漸強並封頂於 -12 dB 保護聽力，零外部 SDK 依賴。
- 新增 `tuning/PersonalTuning.kt`：
  - **純音聽閾測試**：8 頻段（125～12k Hz）聽閾紀錄，依半增益原則（half-gain rule，限制 ±6 dB）內插換算 10 段個人化 EQ。
  - **音樂 A/B 盲測**：5 輪（低頻量感、人聲平衡、高頻解析、中低頻厚度、動態空氣感）透過 `HeadphoneManager.previewCustomEq()` 即時送 `0x0E03` 試聽，盲選收斂出專屬 10 段曲線。
- 新增 `tuning/PersonalTuningDialog.kt` 並整合至 `MainActivity.kt`（自訂 EQ 卡片入口）與三語資源：測完可即時切換「個人化結果 vs 原本聲音」對比，一鍵命名存入自訂 1～5 並套用；取消時自動呼叫 `restoreAfterPreview()` 還原原本聲音。
- versionCode 14，`:app:assembleRelease` 通過（50 秒，Sdk1），固定簽章 SHA-256 `f877ca62…0590` 相符。**尚未實機驗證。**

## 2026-12-27 1.3.1：強化自訂 EQ 儲存與命名體驗（一鍵改名、另存新組、自由增刪、滑桿即時試聽）
- `rcsp/EqSlots.kt`：解除固定 5 組上限（保留至少 5 組預設槽，支援自由新增多組與刪除多餘組別）。
- `MainActivity.kt` 與三語字串：
  - 每組自訂 EQ 旁新增鉛筆圖示與點擊名稱即可跳出「重新命名」彈窗（`EqNameDialog`），一鍵改名並顯示「已儲存」提示。
  - 修正 `EqEditor` 缺少 `remember(slot)` 鍵值問題；拖動滑桿放開即送 `previewCustomEq` 即時試聽；新增「另存新組」與卡片底部「＋ 新增自訂 EQ」按鈕。
- versionCode 15，`:app:assembleRelease` 通過（40 秒，Sdk1），固定簽章 SHA-256 `f877ca62…0590` 相符。**尚未實機驗證。**

## 2026-12-31 1.3.2：17 種介面語言正式版（使用者指示做好直接上傳）
- 新增 14 種介面語言（共 17 種），設定頁可切換語言。功能沒有其他改動。
- versionCode 16，`:app:assembleRelease` 通過（80 秒，Sdk1），固定簽章 SHA-256 `f877ca62…0590` 相符。
- 正式簽章版在 4090 模擬器（Android 17）安裝、開啟、繁中／英／德／阿拉伯文、App 內切換並重開保留語言，皆通過，無閃退。
- 未驗證：實機、藍牙連線與 EQ 寫入、Android 12 以下切換語言、翻譯母語校對。

## 2026-12-31 1.3.3：LDAC 32/24/16 bit 位元深度切換 ＋ 唯讀顯示耳機內曾配對裝置清單
- **LDAC 位元深度切換**（`codec/CodecController.kt`、`MainActivity.kt`）：
  - 在 LDAC 啟用時新增 `32-bit` / `24-bit` / `16-bit` 切換按鈕；切換位元深度會保留目前 LDAC 音質模式（990 / 660 / 330 / ABR），切換音質時也會保留目前位元深度。
- **唯讀顯示耳機內曾配對裝置清單**（`rcsp/HeadphoneManager.kt`、`MainActivity.kt`）：
  - 解析耳機主動推送的 `0x00FF` 類型 `0x11`（每筆 39 bytes：`status:1B` + `name:32B UTF-8` + `mac:6B`），於連線後的控制分頁新增「耳機內曾配對裝置（唯讀）」卡片，區分「目前連線中」與「曾配對」。
  - 嚴守隱私與安全紅線：該清單僅存於記憶體並顯示於本機畫面，絕不寫入診斷紀錄或 Gmail 回報信；移除單一裝置指令未知，不盲猜寫入。
- versionCode 17，`:app:assembleRelease`（`--no-daemon`）通過（76 秒，Sdk1），固定簽章 SHA-256 `f877ca62…0590` 相符。**尚未實機驗證。**

## 2026-12-31 1.3.4：記憶上次編碼／位元深度／LDAC 碼率與降噪／通透模式，連上自動切換
- **編碼記憶與自動恢復**（`codec/CodecController.kt`、`MainActivity.kt`）：
  - 依耳機 MAC 記憶最後一次成功切換的藍牙編碼、位元深度（32/24/16 bit）與 LDAC 碼率模式（990/660/330/ABR）。
  - 連上耳機（或開啟 App 偵測到已連線 A2DP 耳機）時自動呼叫 `autoRestoreIfNeeded()` 切回上次記憶設定。
- **噪音模式記憶與自動恢復**（`rcsp/HeadphoneManager.kt`）：
  - 依耳機 MAC 記憶最後一次選擇的降噪／通透／關閉模式，連線初始化後若與耳機現況不同則自動切回。
- **設定頁開關**：新增「連上自動恢復上次設定」（預設開啟），可隨時開關。
- versionCode 18，`:app:assembleRelease`（`--no-daemon`）通過（49 秒，Sdk1），固定簽章 SHA-256 `f877ca62…0590` 相符。GitHub Releases 依規則刪除 `v1.2.2` 維持最新 5 版（`v1.3.4`～`v1.3.0`）。**尚未實機驗證。**
