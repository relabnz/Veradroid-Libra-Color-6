<div align="center">

[English](README.md) | [简体中文](README_zh-CN.md) | **繁體中文**

</div>

# VeraDroid for Kobo Libra Colour (N428) —— Kobo OS 6 分支

*為 **Kobo Libra Colour (N428 / N428B)** 最佳化的 Android 7.1.1 閱讀環境（VeraDroid 移植版），已支援 **Kobo OS 6** —— NickelMenu + KOReader 雙入口、真正的 `mem` 深度休眠、Kaleido 3 彩色感知繪製、完全離線升級，以及英文 / 中文介面。*

VeraDroid 讓 Android 7.1.1（32 位元 ARMv7）以**容器方式**執行在 Kobo 閱讀器上。Android 位於獨立的 `ext4` 系統映像檔（`veradroid-sys.img`）與私有掛載命名空間中：**不需刷機、不替換 Kobo 核心、不更動 Kobo 系統分割區與原生書庫**。從 NickelMenu 或 KOReader 啟動；離開後會自動卸載映像檔與 loop 裝置，不影響 USB 傳書，隨時可回到 Kobo 原生介面（Nickel）或 KOReader。

> 目前 App 介面提供**英文**（預設）與**簡體中文**兩種語言；下文的介面名稱以英文為主，括號內為簡體中文介面上的文字。

## 關於本分支

本儲存庫 [relabnz/Veradroid-Libra-Color-6](https://github.com/relabnz/Veradroid-Libra-Color-6) 分支自 **[leechan/Veradroid-Libra-Color](https://github.com/leechan/Veradroid-Libra-Color)**（以其 v1.1.1 版為基礎）。Libra Colour 移植、VeraHome 桌面、顯示 / 輸入橋接以及打包流程皆來自上游；本分支新增：

- **支援 Kobo OS 6** —— 適用韌體 **6.0.279225**，核心 **4.9.77**。
  - 新的啟動腳本附帶韌體預檢：[`host/kobo/boot/kobo-os6-test.sh`](host/kobo/boot/kobo-os6-test.sh) 會檢查韌體版本、Libra Colour 機型 ID、核心版本，以及能否建立私有掛載命名空間，把結果寫入 `logs/kobo-os6-preflight.log`，通過後才啟動 `boot/veradroid.sh home`。
  - NickelMenu 選單項目（[`host/kobo/nm/Veradroid-LibraColour`](host/kobo/nm/Veradroid-LibraColour)）：只有一個 **LibraColor (Android)**，先預檢再啟動 Android；檢查未通過時不會啟動，原因寫在 `logs/kobo-os6-preflight.log`。如只想執行檢查，可透過 SSH / telnet 執行 `sh boot/kobo-os6-test.sh check`。
  - `boot/lib/*` 中針對 Kobo OS 6 的調整（容器、核心模組、框架、輸入等）；修補過的 `netd` 只有在兩個執行檔的雜湊值都與已知值相符時才會掛載。
- **修正 MTK Wi-Fi 喚醒問題** —— 深度休眠後 `wlan0` 有時再也不會出現。執行 `echo mem` 時，核心的 `wmt_core_suspend` 會繞過 `wmt_chrdev_wifi` 直接關閉 Wi-Fi / 藍牙，之後再執行 `echo 1 > /dev/wmtWifi` 會被當成「已經開啟」而忽略。現在 Wi-Fi 開啟前會先重設 `wmt_chrdev_wifi` 的旗標（寫入 `0`），再像 Nickel / KOReader 一樣透過 `wmt_dbg` 的 LPBK 開關替晶片供電，最後寫入 `1`。此外，`mem` 休眠前會經由 `/dev/wmtWifi` 正式關閉 Wi-Fi；`wlan0` 消失時會重新供電，並在背景持續重試，而不是直接放棄。
- **更省電**
  - 傳書頁面留下的過期旗標不會再讓 Android 整夜全速執行，也不會再阻止閒置自動休眠：現在只有 Wi-Fi 真的在傳輸資料時才算「傳書中」；傳輸結束後會凍結 Android 並進入深度休眠。
  - `SLEEP_KEEP_WIFI=0`（新增，預設）：Wi-Fi 開啟時也使用 `mem` 深度休眠，而不是 `freeze`；喚醒後 Wi-Fi 會重新供電並自動重新連線。設為 `SLEEP_KEEP_WIFI=1` 可恢復 v1.1.1 的行為（休眠時保持 Wi-Fi 連線，待機耗電較高）。
  - `IDLE_CAP_MS=60000`：60 秒無操作後把 CPU 限制在 1.5 GHz（`IDLE_CAP_KHZ=1500000`）。
  - 減少診斷記錄（`models/libracolour.conf` 中的 `DIAG_*` 間隔）。
- **預設英文的雙語介面** —— 桌面、設定和 Kobo 端的提示（啟動畫面、進度、NickelMenu / KOReader 輸出）預設為英文，中文為第二語言。在 **Settings → Display & refresh → Language / 语言**（或 **Me → Settings** 最上面一列）中切換，VeraHome 會重新啟動以套用。
- **藍牙翻頁器、鍵盤和三星手錶** —— 使用 Kobo 內建的 BlueZ 藍牙堆疊：在 Kobo 設定裡配對，或在 **Me → Settings → Network & storage → Bluetooth page turner** 裡配對，`bin/vdbtkeys` 把按鍵轉給 Android。**執行 PPT Controller 的三星 Galaxy Watch** 可以當翻頁器使用。藍牙開著時離開 Android 會重新啟動 Kobo（此時重新啟動 Nickel 會讓 MTK 的 Kobo 當機）。詳見 [docs/kobo-bluetooth.md](docs/kobo-bluetooth.md)。
- **在 Android 裡讀 Kobo 的書** —— Kobo 的 `books/` 資料夾在 Android 裡是 `KoboLibrary`（桌面中稱為「Kobo library（Kobo 书库）」），Kobo 內建字型是 `KoboFonts`。
- **莎士比亞十四行詩** —— 英文模式下，啟動畫面與首頁「每日詩詞」卡片會顯示莎士比亞十四行詩（中文模式仍為古典詩詞）。
- **安全的自我更新升級** —— 離線升級程式會從私有副本執行，升級套件則以 `localupdate.sh.new` 的形式附上新版升級程式，舊版升級程式不會在執行途中覆寫自己。

## 致謝

- **分支來源**：[leechan/Veradroid-Libra-Color](https://github.com/leechan/Veradroid-Libra-Color) —— 本分支所依據的 Kobo Libra Colour 移植。
- **原始專案**：[VeraDroid](https://github.com/xyc0677/veradroid)（`legacy` 分支，Android 7.1.1 / 32-bit ARMv7），作者 `ajie` · [veradroid.wenjin.jp](https://veradroid.wenjin.jp)。
- **Kobo 核心模組與閱讀器硬體調校**：沿用並整合自 `scokyfei` 的 [Koboweread](https://github.com/scokyfei/Koboweread)。
- **授權條款**：GPL-3.0-or-later（請見 [`LICENSE`](LICENSE)、[`NOTICE`](NOTICE)、[`THIRD_PARTY.md`](THIRD_PARTY.md)）。

> 本專案為社群開源專案，與 Rakuten Kobo、Google 或騰訊皆無關聯。安裝套件不含任何個人資料或第三方閉源 App 的 APK（如需微信讀書，請自行安裝）。

---

## 適用裝置與環境

| 項目 | 需求 |
|---|---|
| 裝置型號 | **Kobo Libra Colour (N428 / N428B)**（MediaTek MT8113T 雙核心 Cortex-A53，1 GB RAM，1264×1680 Kaleido 3 彩色電子紙螢幕） |
| 支援韌體 | **本分支：Kobo OS 6，韌體 6.0.279225**（核心 `4.9.77`）。上游 v1.1.1 支援 **4.42.23303** 與 **4.46.23852**（核心同為 `4.9.77`）。 |
| 啟動入口 | **NickelMenu**（可單獨使用，不需安裝 KOReader）或 **KOReader 外掛**（兩者可同時安裝） |
| 儲存空間 | 全新安裝時建議 Kobo 剩餘空間 **≥ 2.5 GB**（首次啟動會自動建立 2 GB 的 ext4 映像檔） |

> 本儲存庫只針對 Libra Colour；其他機型（包括 Libra 2）不在支援範圍內，請勿混用安裝套件。

---

## 主要功能

- **雙入口無縫切換**：同時提供 **NickelMenu** 入口與 **KOReader 外掛**入口；進入時自動暫停 Nickel / KOReader，離開時自動恢復原本的介面與影格緩衝區色深。
- **彩色電子紙顯示最佳化（`veradroid-epd`）**：
  - 依區域偵測色彩：彩色內容（封面、插圖、螢光標記）使用 MTK hwtcon 的 **GCC16/GLRC16 + CFA** 彩色波形，純文字區域使用快速灰階波形；
  - 原生 `1264×1680` 局部重新整理、REAGL / GL16 / A2 捲動波形、Eclipse 夜間波形與暗色背景壓黑；
  - 4 段即時文字筆畫加深（Skia NEON 加速）與 32×32 插圖智慧抖色；
  - 只在閱讀畫面啟用翻頁動畫、對話框 / 目錄關閉後自動清除殘影、大圖後自動消除殘影、每個 App 各自的顯示設定。
- **硬體操控與手勢（`veradroid-input`）**：
  - Elan 觸控螢幕 `--swap-xy --flip-y` 座標對應；
  - 實體翻頁鍵預設依右手方向互換，支援 **14 種長按快捷功能**；
  - 沿左右邊緣上下滑動，無段調整亮度與色溫（直接寫入 `mxc_msp430` / `lm3630a` sysfs）；
  - 從底部邊緣上滑直接返回、從頂部邊緣下拉快捷面板、雙指手勢、四角長按（預設長按左下角 2 秒返回 Kobo）。
- **低記憶體與深度省電**：
  - `512 MB` ZRAM（Libra Colour；Libra 2 為 `256 MB`）、1 GB 低記憶體回收門檻 + `vdsqueeze` 冷頁面預先壓縮 + 背景以 `speed-profile` / `speed` AOT 預先編譯 App；
  - 真正的 `mem` 深度休眠；閱讀靜止 15 秒後自動啟用 Wi-Fi LPS 省電、閒置時溫和限制 CPU 時脈、無操作時自動關閉前光；
  - 喚醒後自動恢復前光亮度與 Wi-Fi（含模組堆疊自我修復）。
- **VeraHome 桌面**：
  - 只有「Home / Me」（首页 / 我的）兩個分頁；Home 就是已安裝的 App，沒有 App 時會有引導；
  - 「Me」裡是分層設定：顯示與重新整理、手勢與按鍵、電源與睡眠、網路與儲存空間、系統與關於；
  - 從頂部邊緣下拉的快捷面板（預設 Wi-Fi / Transfer 傳輸 / 清除殘影 / 清除背景 App / 設定）；
  - 區域網路網頁傳書 / 安裝 / 檔案管理（PIN 保護）、離線閱讀器、閱讀時數統計、自訂螢幕保護程式與鎖定畫面。
- **完全離線，沒有線上服務**：
  - 不包含 App 商店、字型商店、天氣、線上系統更新、帳號綁定、診斷上傳等連網功能；
  - 唯一的網路行為是區域網路傳書網頁（以及你自己在傳書頁面貼上的下載網址）；
  - 升級只使用離線套件，增量升級會保留已安裝的 App、書籍、閱讀進度與設定。
- **預設值**：系統字型為內附的霞鶩文楷（桌面 / 設定 / 其他 App 共用）、字級「大」、翻頁鍵依右手方向互換、桌面名稱 `Colorful You`。

Libra Colour 的硬體差異、改造重點與已知限制請見：[`docs/kobo-libra-colour-port.md`](docs/kobo-libra-colour-port.md)。

> **顯示說明**：需要 **FBInk ≥ 1.25.0-544**（支援 N428），否則螢幕不會重新整理；核心模組對應 `4.9.77`，Kobo 韌體更新後若核心改變，需要重新取得模組。

---

## 安裝與升級

請從本儲存庫的 **[Releases](https://github.com/relabnz/Veradroid-Libra-Color-6/releases/latest)** 下載：

> 需要 Kobo Libra Colour (N428)，韌體 **6.0.279225**（核心 4.9.77）；使用 NickelMenu 入口需先安裝 NickelMenu（使用 KOReader 入口則需安裝 KOReader）。**LibraColor (Android)** 每次啟動前都會先檢查裝置。

- `Veradroid-LibraColour-<版本>-full.zip` —— 全新安裝的完整套件
- `Veradroid-LibraColour-<版本>-upgrade.zip` —— 增量升級套件

### 一、全新安裝（不需 SSH，透過 USB 解壓縮即可使用）

1. 確認 Kobo 剩餘空間 **≥ 2.5 GB**。
2. 用 USB 傳輸線連接電腦，開啟 Kobo 磁碟的根目錄（裝置上的 `/mnt/onboard`）。
3. 將 `-full.zip` 中的 `.adds` 資料夾完整解壓縮並合併到 Kobo 根目錄：
   ```text
   .adds/
   ├── Veradroid-LibraColour/                         # 主程式 + 乾淨的 Android rootfs
   ├── nm/Veradroid-LibraColour                       # NickelMenu 入口
   └── koreader/plugins/Veradroid-LibraColour.koplugin/  # KOReader 外掛入口
   ```
   如果之前安裝過舊版，建議先刪除舊的 `.adds/Veradroid-LibraColour` 再解壓縮，確保是乾淨的安裝。
4. 安全退出 USB，從以下任一入口啟動：
   - **NickelMenu**：右下角選單 → `LibraColor (Android)`（先執行 Kobo OS 6 預檢，再啟動 Android）。
   - **KOReader**：頂端選單 → 工具 → `Veradroid-LibraColour` → `Start Veradroid-LibraColour (Android)`（KOReader 為中文時顯示「启动 Veradroid-LibraColour (Android)」）
5. 首次啟動會自動建立 2 GB 的 ext4 系統映像檔（約 1–2 分鐘，螢幕上會顯示進度，請勿關機），完成後會自動刪除暫存的 `rootfs.tar.gz` 並進入 Android 桌面。

   > 習慣使用 SSH 的話，也可以在裝置上執行：`sh /mnt/onboard/.adds/Veradroid-LibraColour/install.sh`

### 二、增量升級（保留所有 App、書籍與設定）

- **方式 A（建議，自動驗證、失敗時自動還原）**：
  1. 把 `-upgrade.zip`（不要解壓縮）複製到 `.adds/Veradroid-LibraColour/update/`。
  2. 安全退出 USB 後，在 KOReader 點選「`Apply offline update package`」（应用离线升级包），或直接啟動 VeraDroid，系統會自動驗證 SHA-256 並完成升級。
- **方式 B（透過 USB 覆蓋解壓縮）**：
  - 把 `-upgrade.zip` 中的 `.adds` 資料夾直接解壓縮覆蓋到 Kobo 根目錄即可（升級套件不含 `veradroid-sys.img` 與 `settings.conf`，不會清除任何個人資料）。

### 三、安裝第三方 App（例如微信讀書電子紙版）

1. **區域網路傳書網頁**：在桌面開啟 **Me → Transfer**（我的 → 传输），用電腦或手機瀏覽器開啟裝置顯示的網址，上傳 APK 或電子書；
2. **透過 USB 自動安裝**：把 32 位元 ARM（`armeabi-v7a`）的 APK 放進 `.adds/Veradroid-LibraColour/apps/`，下次啟動時會自動安裝並刪除原本的 APK。

### 四、常用操作

- **返回 Kobo / KOReader**：長按螢幕**左下角 2 秒**，或從頂部下拉面板點選 **Back to Kobo**（返回 Kobo）。
- **實體翻頁鍵**：預設上鍵為下一頁、下鍵為上一頁；可在 **Me → Gestures & keys**（我的 → 手势与按键）中互換或設定長按功能。
- **無段調光 / 色溫**：沿螢幕左右邊緣上下滑動。
- **電源鍵**：短按進入休眠（深度待機），再按一次喚醒。
- **下拉面板**：從螢幕頂部邊緣向下拉出，預設包含 Wi-Fi、Transfer（传输）、清除殘影、清除背景 App 與設定。
- **介面語言**：在 **Display & refresh → Language / 语言**（或 **Me → Settings** 最上面一列）切換英文與中文。
- **藍牙翻頁器 / 三星手錶**：先在 Kobo 設定裡開啟藍牙，再進入 Android，**Me → Settings → Network & storage → Bluetooth page turner → Scan**，點選裝置即可（手錶上先開啟 PPT Controller 並點「連線」；找不到手錶就點 **Make Kobo visible**，再從手錶上連線）。手錶的投影片箭頭和錶圈用來翻頁，Esc / F5 會被忽略，不會把書關掉。長按裝置可選 **Use as** 翻頁器 / 鍵盤。下一頁 / 上一頁預設送出音量鍵，微信讀書需開啟「音量鍵翻頁」。
- **閱讀字型**：**Display & refresh → System font** 可選霞鶩文楷與思源宋體 Medium（Noto Serif SC），後者適合電子紙閱讀。

---

## 從原始碼編譯與打包

```sh
# 1. 交叉編譯 Kobo ARMv7 靜態執行檔（Zig 0.13；FBInk 需支援 N428）
ZIG=/path/to/zig FBINK_DIR=/path/to/fbink E2FSPROGS_TAR=/path/to/e2fsprogs-1.47.1.tar.xz \
  sh tools/kobo/build-kobo-bin.sh build/kobo-bin

# 2. 編譯 VeraHome.apk（需要 JDK 17 + android-25 android.jar + d8 + aapt2 + apksigner）
#    版本號自動取自 host/kobo/VERSION
TOOLS_DIR=/path/to/tools OUT_APK=VeraHome.apk sh tools/kobo/build-verahome.sh

# 3. 產生發行套件（full.zip + upgrade.zip + SHA256SUMS.txt，內建隱私稽核）
KOBO_MODEL=libracolour \
BIN_DIR=build/kobo-bin \
EXTRA_BIN_DIR=/path/to/extra-kobo-bins \
LEGACY_DIR=/path/to/veradroid-legacy/veradroid-pw6 \
  sh tools/kobo/build-release.sh dist
```

透過 SSH 部署開發版、從命令列啟動 / 停止，請見 [`host/kobo/README.md`](host/kobo/README.md)。

> `host/kobo/kmod/4.9.77/` 已隨儲存庫附上核心模組，可用 `sh tools/kobo/fetch-libra-colour-kmod.sh` 重新下載並驗證。
> FBInk 必須支援 N428（≥ 1.25.0-544），否則螢幕不會重新整理；`veradroid-epd` 必須用新版 FBInk 原始碼重新編譯（顯示橋接以靜態方式連結 FBInk，只替換腳本是不夠的）。

---

## 專案目錄概覽

| 路徑 | 說明 |
|---|---|
| [`host/kobo/`](host/kobo/) | 主機端腳本（容器、顯示、輸入、休眠、網路、編譯、離線升級、NickelMenu 與 KOReader 雙入口；機型設定檔為 `models/libracolour.conf`） |
| [`display/legacy/epd.c`](display/legacy/epd.c) | 電子紙顯示橋接（FBInk + NEON 灰階轉換 + 局部插圖抖色 + GCC16/GLRC16 彩色 CFA 路徑） |
| [`input/legacy/vinput.c`](input/legacy/vinput.c) | 觸控 / 實體翻頁鍵 / 邊緣滑動調光的輸入前端 |
| [`android/packages/VeraHome/`](android/packages/VeraHome/) | VeraHome 桌面與系統服務原始碼 |
| [`tools/kobo/`](tools/kobo/) | 編譯與打包腳本、Bionic `madvise` / Skia NEON 相容層與執行期最佳化腳本 |
| [`docs/kobo-libra-colour-port.md`](docs/kobo-libra-colour-port.md) | Libra Colour 移植差異、限制與疑難排解 |

## 致謝與授權

- 感謝 `leechan` 的 [Veradroid-Libra-Color](https://github.com/leechan/Veradroid-Libra-Color)，本分支以這份 Libra Colour 移植為基礎。
- 感謝 [VeraDroid](https://github.com/xyc0677/veradroid) 作者 `ajie` 打造出色的電子紙 Android 框架。
- 感謝 [NiLuJe/FBInk](https://github.com/NiLuJe/FBInk)、[KOReader](https://github.com/koreader/koreader)、[NickelMenu](https://github.com/pgaskin/NickelMenu) 與 [霞鶩文楷 (LXGW WenKai)](https://github.com/lxgw/LxgwWenKai)。
- 本專案採用 **GPL-3.0-or-later** 授權條款，詳見 [`LICENSE`](LICENSE) 與 [`THIRD_PARTY.md`](THIRD_PARTY.md)。
