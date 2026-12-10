<div align="center">

[English](README.md) | **简体中文** | [繁體中文](README_zh-TW.md)

</div>

# VeraDroid for Kobo Libra Colour (N428) —— Kobo OS 6 分支

*为 **Kobo Libra Colour (N428 / N428B)** 优化的 Android 7.1.1 阅读环境（VeraDroid 移植版），已适配 **Kobo OS 6** —— NickelMenu + KOReader 双入口、真 `mem` 深度休眠、Kaleido 3 彩色感知渲染、完全离线升级，以及英文 / 中文界面。*

VeraDroid 让 Android 7.1.1（32 位 ARMv7）以**容器方式**运行在 Kobo 阅读器上。Android 运行在独立的 `ext4` 系统镜像（`veradroid-sys.img`）与私有挂载命名空间内：**不刷机、不替换 Kobo 内核、不改动 Kobo 系统分区与原生书库**。从 NickelMenu 或 KOReader 启动；退出后自动卸载镜像与 loop 设备，不影响 USB 传书，随时返回 Kobo 原生界面（Nickel）或 KOReader。

## 关于本分支

本仓库 [relabnz/Veradroid-Libra-Color-6](https://github.com/relabnz/Veradroid-Libra-Color-6) 分支自 **[leechan/Veradroid-Libra-Color](https://github.com/leechan/Veradroid-Libra-Color)**（基于其 v1.1.1 版本）。Libra Colour 移植、VeraHome 桌面、显示/输入桥以及打包流程全部来自上游；本分支新增：

- **支持 Kobo OS 6** —— 适配固件 **6.0.279225**，内核 **4.9.77**。
  - 新的启动脚本带固件预检：[`host/kobo/boot/kobo-os6-test.sh`](host/kobo/boot/kobo-os6-test.sh) 检查固件版本、Libra Colour 机型 ID、内核版本以及能否创建私有挂载命名空间，把结果写入 `logs/kobo-os6-preflight.log`，通过后才启动 `boot/veradroid.sh home`。
  - NickelMenu 入口（[`host/kobo/nm/Veradroid-LibraColour`](host/kobo/nm/Veradroid-LibraColour)）：只有一个 **LibraColor (Android)**，先预检再启动 Android；检查不通过时不会启动，原因写在 `logs/kobo-os6-preflight.log`。如只想运行检查，可通过 SSH / telnet 执行 `sh boot/kobo-os6-test.sh check`。
  - `boot/lib/*` 中针对 Kobo OS 6 的调整（容器、内核模块、框架、输入等）；打过补丁的 `netd` 只有在两个二进制的哈希都与已知值一致时才会挂载。
- **修复 MTK Wi-Fi 唤醒问题** —— 深度休眠后 `wlan0` 有时再也回不来。执行 `echo mem` 时，内核的 `wmt_core_suspend` 会绕过 `wmt_chrdev_wifi` 直接关闭 Wi-Fi/蓝牙，之后再 `echo 1 > /dev/wmtWifi` 会被当作“已经开着”而忽略。现在 Wi-Fi 上电前会先复位 `wmt_chrdev_wifi` 的标志（写 `0`），再像 Nickel/KOReader 一样用 `wmt_dbg` 的 LPBK 开关给芯片上电，最后写 `1`。另外，`mem` 休眠前会通过 `/dev/wmtWifi` 正式关闭 Wi-Fi；`wlan0` 不见时会重新上电，并在后台持续重试，而不是直接放弃。
- **更省电**
  - 传书页面留下的过期标记不会再让 Android 整夜满频运行、也不会再阻止空闲自动休眠：现在只有 Wi-Fi 真的在传数据才算“正在传书”；传输结束后会冻结 Android 并进入深度休眠。
  - `SLEEP_KEEP_WIFI=0`（新增，默认）：Wi-Fi 开启时也使用 `mem` 深度休眠而不是 `freeze`；唤醒后 Wi-Fi 会重新上电并自动重连。设为 `SLEEP_KEEP_WIFI=1` 可恢复 v1.1.1 的行为（休眠时保持 Wi-Fi 连接，待机耗电更高）。
  - `IDLE_CAP_MS=60000`：60 秒无操作后把 CPU 限制在 1.5 GHz（`IDLE_CAP_KHZ=1500000`）。
  - 减少诊断日志（`models/libracolour.conf` 中的 `DIAG_*` 间隔）。
- **默认英文的双语界面** —— 桌面、设置和 Kobo 侧提示（启动画面、进度、NickelMenu/KOReader 输出）默认是英文，中文为第二语言。在 **设置 → 显示与刷新 → Language / 语言**（或 **我的 → 设置** 最上面一行）中切换，VeraHome 会重新启动以应用。
- **蓝牙翻页器、键盘和三星手表** —— 用 Kobo 自带的 BlueZ 蓝牙栈：在 Kobo 设置里配对，或在 **我的 → 设置 → 网络与存储 → 蓝牙翻页器** 里配对，`bin/vdbtkeys` 把按键转给 Android。**运行 PPT Controller 的三星 Galaxy Watch** 可以当翻页器用。蓝牙开着时离开 Android 会重启 Kobo（这时重启 Nickel 会让 MTK 的 Kobo 崩溃）。详见 [docs/kobo-bluetooth.md](docs/kobo-bluetooth.md)。
- **Android 里读 Kobo 的书** —— Kobo 的 `books/` 文件夹在 Android 里是 `KoboLibrary`（桌面里叫「Kobo 书库」），Kobo 自带字体是 `KoboFonts`。
- **莎士比亚十四行诗** —— 英文模式下，启动画面和首页「每日诗词」卡片显示莎士比亚十四行诗（中文模式仍为古典诗词）。
- **安全的自更新升级** —— 离线升级程序从私有副本运行，升级包以 `localupdate.sh.new` 的形式附带新版升级程序，旧版升级程序不会在运行中途覆盖自身。

## 致谢

- **分支来源**：[leechan/Veradroid-Libra-Color](https://github.com/leechan/Veradroid-Libra-Color) —— 本分支所基于的 Kobo Libra Colour 移植。
- **原始项目**：[VeraDroid](https://github.com/xyc0677/veradroid)（`legacy` 分支，Android 7.1.1 / 32-bit ARMv7），作者 `ajie` · [veradroid.wenjin.jp](https://veradroid.wenjin.jp)。
- **Kobo 内核模块与阅读器硬件调优**：复用并融合自 `scokyfei` 的 [Koboweread](https://github.com/scokyfei/Koboweread)。
- **开源协议**：GPL-3.0-or-later（见 [`LICENSE`](LICENSE)、[`NOTICE`](NOTICE)、[`THIRD_PARTY.md`](THIRD_PARTY.md)）。

> 本项目为社区开源项目，与 Rakuten Kobo、Google 或腾讯均无关联。安装包不含任何个人数据或第三方闭源应用 APK（如需微信读书，请自行安装）。

---

## 适用设备与环境

| 项目 | 要求 |
|---|---|
| 设备型号 | **Kobo Libra Colour (N428 / N428B)**（MediaTek MT8113T 双核 Cortex-A53，1 GB RAM，1264×1680 Kaleido 3 彩色墨水屏） |
| 支持固件 | **本分支：Kobo OS 6，固件 6.0.279225**（内核 `4.9.77`）。上游 v1.1.1 支持 **4.42.23303** 与 **4.46.23852**（内核同为 `4.9.77`）。 |
| 启动入口 | **NickelMenu**（可独立使用，无需安装 KOReader）或 **KOReader 插件**（两者可同时安装） |
| 存储空间 | 全新安装建议 Kobo 剩余空间 **≥ 2.5 GB**（首次启动自动创建 2 GB ext4 镜像） |

> 本仓库只针对 Libra Colour；其他机型（包括 Libra 2）不在支持范围内，不要混用安装包。

---

## 核心特性

- **双入口无缝切换**：同时提供 **NickelMenu** 入口与 **KOReader 插件** 入口；进入时自动暂停 Nickel / KOReader，退出时自动恢复原界面与帧缓冲色深。
- **彩色墨水屏显示优化 (`veradroid-epd`)**：
  - 按区域检测色度：彩色内容（封面、插图、高亮）走 MTK hwtcon 的 **GCC16/GLRC16 + CFA** 彩色波形，纯文字区域走快速灰度波形；
  - 原生 `1264×1680` 局部刷新、REAGL / GL16 / A2 滚动波形、Eclipse 夜间波形与暗底压黑；
  - 4 档实时文字笔锋加黑（Skia NEON 加速）与 32×32 插图智能抖动；
  - 阅读页翻页动画门控、弹窗/目录收起自动清残影、大图后自动消残影、单应用独立显示配置。
- **硬件操控与手势 (`veradroid-input`)**：
  - Elan 触摸屏 `--swap-xy --flip-y` 坐标映射；
  - 实体翻页键默认按右手方向互换，支持 **14 种长按快捷功能**；
  - 左右边缘上下滑动无级调亮度与色温（直写 `mxc_msp430` / `lm3630a` sysfs）；
  - 底边上滑直接返回、顶边下拉快捷面板、双指手势、四角长按（默认左下角长按 2 秒返回 Kobo）。
- **低内存与深度省电**：
  - `512 MB` ZRAM（Libra Colour；Libra 2 为 `256 MB`）、1 GB 低内存回收门槛 + `vdsqueeze` 冷页预挤压 + 后台应用 `speed-profile` / `speed` AOT 预编译；
  - 真 `mem` 深度休眠；阅读静止 15 秒自动 Wi-Fi LPS 省电、CPU 静止柔和限频、无操作自动息灯；
  - 唤醒后自动恢复前光亮度与 Wi-Fi（含模块栈自愈）。
- **VeraHome 桌面**：
  - 只有「首页 / 我的」两个标签；首页就是已安装应用，空状态有引导；
  - 「我的」内是分层设置：显示与刷新、手势与按键、电源与睡眠、网络与存储、系统与关于；
  - 顶边下拉快捷面板（默认 Wi-Fi / 传输 / 清残影 / 清后台 / 设置）；
  - 局域网网页传书 / 安装 / 文件管理（PIN 保护），离线阅读器，阅读时长统计，自定义屏保与锁屏。
- **完全离线、无在线服务**：
  - 不包含应用商店、字体商店、天气、在线系统更新、账号绑定、诊断上传等联网功能；
  - 唯一网络行为是局域网传书网页（以及你自己在传书页粘贴的下载地址）；
  - 升级只用离线包，增量升级保留已装应用、书籍、阅读进度与设置。
- **默认设置**：系统字体为随包的霞鹜文楷（桌面 / 设置 / 其他应用共用）、字号「大」、翻页键按右手方向互换、桌面名字 `Colorful You`。

Libra Colour 的硬件差异、改造点与已知限制见：[`docs/kobo-libra-colour-port.md`](docs/kobo-libra-colour-port.md)。

> **显示说明**：需要 **FBInk ≥ 1.25.0-544**（支持 N428），否则屏幕不会刷新；内核模块匹配 `4.9.77`，升级 Kobo 固件后若内核变化需重新获取模块。

---

## 安装与升级指南

从本仓库的 **[Releases](https://github.com/relabnz/Veradroid-Libra-Color-6/releases/latest)** 下载：

> 需要 Kobo Libra Colour (N428)，固件 **6.0.279225**（内核 4.9.77）；使用 NickelMenu 入口需先安装 NickelMenu（或用 KOReader 入口则需安装 KOReader）。**LibraColor (Android)** 每次启动前都会先检查设备。

- `Veradroid-LibraColour-<版本>-full.zip` —— 全新安装完整包
- `Veradroid-LibraColour-<版本>-upgrade.zip` —— 增量升级包

### 一、全新安装（免 SSH，USB 解压即用）

1. 确保 Kobo 剩余空间 **≥ 2.5 GB**。
2. 用 USB 数据线连接电脑，打开 Kobo U 盘根目录（设备上的 `/mnt/onboard`）。
3. 将 `-full.zip` 里的 `.adds` 文件夹完整解压合并到 Kobo 根目录：
   ```text
   .adds/
   ├── Veradroid-LibraColour/                         # 主程序 + 纯净 Android rootfs
   ├── nm/Veradroid-LibraColour                       # NickelMenu 入口
   └── koreader/plugins/Veradroid-LibraColour.koplugin/  # KOReader 插件入口
   ```
   如果之前装过旧版，建议先删除旧的 `.adds/Veradroid-LibraColour` 再解压，确保是干净安装。
4. 安全弹出 USB，从以下任一入口启动：
   - **NickelMenu**：右下角菜单 → `LibraColor (Android)`（先运行 Kobo OS 6 预检，再启动 Android）。
   - **KOReader**：顶部菜单 → 工具 → `Veradroid-LibraColour` → `启动 Veradroid-LibraColour (Android)`
5. 首次启动会自动创建 2 GB ext4 系统镜像（约 1–2 分钟，屏幕有进度提示，请勿关机），完成后自动删除临时 `rootfs.tar.gz` 并进入 Android 桌面。

   > 习惯 SSH 的话也可以在设备上执行：`sh /mnt/onboard/.adds/Veradroid-LibraColour/install.sh`

### 二、增量升级（保留全部应用、书籍与设置）

- **方式 A（推荐，自动校验、失败回滚）**：
  1. 把 `-upgrade.zip` 复制到 `.adds/Veradroid-LibraColour/update/`。
  2. 弹出 USB 后，点击 KOReader「`应用离线升级包`」，或直接启动 VeraDroid，系统会自动校验 SHA-256 并完成升级。
- **方式 B（USB 覆盖解压）**：
  - 把 `-upgrade.zip` 里的 `.adds` 目录直接解压覆盖到 Kobo 根目录即可（升级包不含 `veradroid-sys.img` 与 `settings.conf`，不会清除任何个人数据）。

### 三、安装第三方应用（如微信读书墨水屏版）

1. **局域网传书网页**：桌面「我的 → 传输」（英文界面为 **Me → Transfer**），在电脑/手机浏览器打开设备地址，上传 APK 或电子书；
2. **USB 自动安装**：把 32 位 ARM（`armeabi-v7a`）APK 放进 `.adds/Veradroid-LibraColour/apps/`，下次启动时自动安装并清理原 APK。

### 四、常用操作

- **返回 Kobo / KOReader**：长按屏幕**左下角 2 秒**，或从顶部下拉面板点击「返回 Kobo」。
- **实体翻页键**：默认上键下一页、下键上一页；可在「我的 → 手势与按键」里互换或设置长按功能。
- **无级调光 / 色温**：在屏幕左右边缘上下滑动。
- **电源键**：短按休眠进入深度待机，再按唤醒。
- **下拉面板**：从屏幕顶边向下拉出，默认有 Wi-Fi、传输、清残影、清后台、设置。
- **界面语言**：在 **显示与刷新 → Language / 语言**（或 **我的 → 设置** 最上面一行）切换英文与中文。
- **蓝牙翻页器 / 三星手表**：先在 Kobo 设置里打开蓝牙，再进 Android，**我的 → 设置 → 网络与存储 → 蓝牙翻页器 → 扫描**，点设备即可（手表上先打开 PPT Controller 并点「连接」；找不到手表就点 **让 Kobo 可被发现**，再从手表上连接）。手表的幻灯片箭头和表圈用来翻页，Esc / F5 会被忽略，不会把书关掉。长按设备可选 **用作** 翻页器 / 键盘。下一页 / 上一页默认发成音量键，微信读书要打开「音量键翻页」。
- **阅读字体**：**显示与刷新 → 系统字体** 可选霞鹜文楷和思源宋体 Medium（Noto Serif SC），后者适合墨水屏阅读。

---

## 从源码编译与打包

```sh
# 1. 交叉编译 Kobo ARMv7 静态二进制（Zig 0.13；FBInk 需支持 N428）
ZIG=/path/to/zig FBINK_DIR=/path/to/fbink E2FSPROGS_TAR=/path/to/e2fsprogs-1.47.1.tar.xz \
  sh tools/kobo/build-kobo-bin.sh build/kobo-bin

# 2. 编译 VeraHome.apk（需 JDK 17 + android-25 android.jar + d8 + aapt2 + apksigner）
#    版本号自动取自 host/kobo/VERSION
TOOLS_DIR=/path/to/tools OUT_APK=VeraHome.apk sh tools/kobo/build-verahome.sh

# 3. 生成发布包（full.zip + upgrade.zip + SHA256SUMS.txt，内置隐私审计）
KOBO_MODEL=libracolour \
BIN_DIR=build/kobo-bin \
EXTRA_BIN_DIR=/path/to/extra-kobo-bins \
LEGACY_DIR=/path/to/veradroid-legacy/veradroid-pw6 \
  sh tools/kobo/build-release.sh dist
```

通过 SSH 部署开发版、从命令行启动/停止，见 [`host/kobo/README.md`](host/kobo/README.md)。

> `host/kobo/kmod/4.9.77/` 已随仓库带好内核模块，可用 `sh tools/kobo/fetch-libra-colour-kmod.sh` 重新下载并校验。
> FBInk 必须支持 N428（≥ 1.25.0-544），否则屏幕不会刷新；`veradroid-epd` 必须用新版 FBInk 源码重新编译（显示桥静态链接 FBInk，只换脚本不够）。

---

## 项目目录概览

| 目录 | 说明 |
|---|---|
| [`host/kobo/`](host/kobo/) | 宿主机脚本（容器、显示、输入、休眠、网络、编译、离线升级、NickelMenu & KOReader 双入口；机型配置在 `models/libracolour.conf`） |
| [`display/legacy/epd.c`](display/legacy/epd.c) | 墨水屏显示桥（FBInk + NEON 灰度转换 + 局部插图抖动 + GCC16/GLRC16 彩色 CFA 路径） |
| [`input/legacy/vinput.c`](input/legacy/vinput.c) | 触摸 / 实体翻页键 / 边缘滑光输入前端 |
| [`android/packages/VeraHome/`](android/packages/VeraHome/) | VeraHome 桌面与系统服务源码 |
| [`tools/kobo/`](tools/kobo/) | 编译、打包、Bionic `madvise` / Skia NEON 垫片与运行时优化脚本 |
| [`docs/kobo-libra-colour-port.md`](docs/kobo-libra-colour-port.md) | Libra Colour 移植差异、限制与排查 |

## 致谢与许可

- 感谢 `leechan` 的 [Veradroid-Libra-Color](https://github.com/leechan/Veradroid-Libra-Color)，本分支基于这份 Libra Colour 移植。
- 感谢 [VeraDroid](https://github.com/xyc0677/veradroid) 作者 `ajie` 构建的优秀墨水屏 Android 框架。
- 感谢 [NiLuJe/FBInk](https://github.com/NiLuJe/FBInk)、[KOReader](https://github.com/koreader/koreader)、[NickelMenu](https://github.com/pgaskin/NickelMenu) 与 [霞鹜文楷 (LXGW WenKai)](https://github.com/lxgw/LxgwWenKai)。
- 本项目遵循 **GPL-3.0-or-later** 开源协议，详见 [`LICENSE`](LICENSE) 与 [`THIRD_PARTY.md`](THIRD_PARTY.md)。
