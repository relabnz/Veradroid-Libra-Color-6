<div align="center">

**English** | [简体中文](README_zh-CN.md) | [繁體中文](README_zh-TW.md)

</div>

# VeraDroid for Kobo Libra Colour (N428) — Kobo OS 6 fork

*An optimised Android 7.1.1 reading environment (VeraDroid port) for the **Kobo Libra Colour (N428 / N428B)**, updated for **Kobo OS 6** — NickelMenu + KOReader entries, true `mem` deep sleep, Kaleido 3 colour-aware rendering, fully offline upgrades, and an English / 中文 interface.*

VeraDroid runs Android 7.1.1 (32-bit ARMv7) **in a container** on the Kobo e-reader. Android lives in its own `ext4` system image (`veradroid-sys.img`) inside a private mount namespace: **no flashing, no replacement of the Kobo kernel, no changes to the Kobo system partition or your Kobo library**. You start it from NickelMenu or KOReader; on exit the image and loop device are unmounted automatically, USB transfer keeps working, and you are back in the native Kobo interface (Nickel) or KOReader.

## About this fork

This repository, [relabnz/Veradroid-Libra-Color-6](https://github.com/relabnz/Veradroid-Libra-Color-6), is a fork of **[leechan/Veradroid-Libra-Color](https://github.com/leechan/Veradroid-Libra-Color)** (based on its v1.1.1 release). All of the Libra Colour port, the VeraHome launcher, the display/input bridges and the packaging come from upstream; this fork adds:

- **Kobo OS 6 support** — targets firmware **6.0.279225** with kernel **4.9.77**.
  - New launcher with a firmware preflight: [`host/kobo/boot/kobo-os6-test.sh`](host/kobo/boot/kobo-os6-test.sh) checks the firmware version, the Libra Colour model ID, the kernel version and that a private mount namespace can be created, writes the result to `logs/kobo-os6-preflight.log`, and only then starts `boot/veradroid.sh home`.
  - One NickelMenu entry ([`host/kobo/nm/Veradroid-LibraColour`](host/kobo/nm/Veradroid-LibraColour)): **LibraColor (Android)** runs the preflight and then starts Android. If a check fails, Android is not started and the reason is in `logs/kobo-os6-preflight.log`. To run only the checks, use `sh boot/kobo-os6-test.sh check` over SSH or telnet.
  - Kobo OS 6 adjustments in `boot/lib/*` (container, kernel modules, framework, input, …); the patched `netd` is only bind-mounted when both binaries match known hashes.
- **MTK Wi-Fi resume fix** — `wlan0` sometimes never came back after deep sleep. During `echo mem` the kernel's `wmt_core_suspend` powers Wi-Fi/BT off behind `wmt_chrdev_wifi`'s back, so a later `echo 1 > /dev/wmtWifi` was ignored as "already on". Wi-Fi power-on now resets the `wmt_chrdev_wifi` flag (writes `0`), powers the chip up with the `wmt_dbg` LPBK toggle the way Nickel/KOReader do, then writes `1`. Wi-Fi is also powered off through `/dev/wmtWifi` before `mem` suspend, re-powered when `wlan0` is missing, and retried in the background instead of giving up.
- **Battery savings**
  - A stale transfer-page flag no longer keeps Android running at full clock all night or blocks idle auto-sleep: "transfer busy" now requires real Wi-Fi traffic; once it stops, Android is frozen and the device deep-sleeps.
  - `SLEEP_KEEP_WIFI=0` (new, default): with Wi-Fi on, the device now uses `mem` deep sleep instead of `freeze`; Wi-Fi is re-powered and reconnected on wake. Set `SLEEP_KEEP_WIFI=1` for the v1.1.1 behaviour (Wi-Fi stays associated, higher standby drain).
  - `IDLE_CAP_MS=60000`: the CPU is capped at 1.5 GHz (`IDLE_CAP_KHZ=1500000`) after 60 s without input.
  - Reduced diagnostic logging (`DIAG_*` intervals in `models/libracolour.conf`).
- **English-default bilingual UI** — the launcher, settings and Kobo-side messages (splash, progress, NickelMenu/KOReader output) are in English by default, with Chinese as the second language. Switch in **Settings → Display & refresh → Language / 语言** (also at the top of **Me → Settings**); VeraHome restarts to apply it.
- **Shakespeare's sonnets** — in English mode the boot screen and the home "Daily poem" card show Shakespeare's sonnets (Chinese mode keeps the classical Chinese poems).
- **Kobo books in Android** — your Kobo `books/` folder appears in Android as `KoboLibrary` ("Kobo library" in the launcher) and the Kobo's built-in fonts as `KoboFonts`.
- **Bluetooth page turners, keyboards and the Samsung watch** — the Kobo's own BlueZ stack is used: pair in Kobo's settings or in **Me → Settings → Network & storage → Bluetooth page turner**, and `bin/vdbtkeys` forwards the keys into Android. A **Samsung Galaxy Watch running PPT Controller** works as a page turner. Leaving Android while Bluetooth is on restarts the Kobo, because restarting Nickel then crashes MTK Kobos. Details: [docs/kobo-bluetooth.md](docs/kobo-bluetooth.md).
- **Safe self-updating upgrades** — the offline updater runs from a private copy, and upgrade packages ship it as `localupdate.sh.new`, so an older installed updater never overwrites itself mid-run.

## Credits

- **Upstream fork source**: [leechan/Veradroid-Libra-Color](https://github.com/leechan/Veradroid-Libra-Color) — the Kobo Libra Colour port this fork is built on.
- **Original project**: [VeraDroid](https://github.com/xyc0677/veradroid) (`legacy` branch, Android 7.1.1 / 32-bit ARMv7), by `ajie` · [veradroid.wenjin.jp](https://veradroid.wenjin.jp).
- **Kobo kernel modules and reader hardware tuning**: reused and merged from `scokyfei`'s [Koboweread](https://github.com/scokyfei/Koboweread).
- **Licence**: GPL-3.0-or-later (see [`LICENSE`](LICENSE), [`NOTICE`](NOTICE), [`THIRD_PARTY.md`](THIRD_PARTY.md)).

> This is a community open-source project, not affiliated with Rakuten Kobo, Google or Tencent. The packages contain no personal data and no closed-source third-party APKs (install WeRead yourself if you want it).

---

## Supported devices and environment

| Item | Requirement |
|---|---|
| Device | **Kobo Libra Colour (N428 / N428B)** (MediaTek MT8113T dual-core Cortex-A53, 1 GB RAM, 1264×1680 Kaleido 3 colour e-ink) |
| Firmware | **This fork: Kobo OS 6, firmware 6.0.279225** (kernel `4.9.77`). Upstream v1.1.1 supported **4.42.23303** and **4.46.23852** (also kernel `4.9.77`). |
| Launch entry | **NickelMenu** (works on its own, KOReader not needed) or the **KOReader plugin** (both can be installed together) |
| Storage | For a fresh install, keep **≥ 2.5 GB** free on the Kobo (the first start creates a 2 GB ext4 image) |

> This repository only targets the Libra Colour; other models (including the Libra 2) are not supported. Do not mix packages.

---

## Features

- **Two seamless entry points**: a **NickelMenu** entry and a **KOReader plugin** entry; Nickel / KOReader is paused on entry and the original interface and framebuffer depth are restored on exit.
- **Colour e-ink display optimisation (`veradroid-epd`)**:
  - Per-region chroma detection: colour content (covers, illustrations, highlights) uses MTK hwtcon's **GCC16/GLRC16 + CFA** colour waveforms, text-only regions use fast greyscale waveforms;
  - Native `1264×1680` partial refresh, REAGL / GL16 / A2 scroll waveforms, Eclipse night waveforms and dark-background crushing;
  - 4-level live text darkening (Skia NEON accelerated) and smart 32×32 illustration dithering;
  - Page-turn animation gated to reading views, automatic ghosting cleanup when dialogs/TOC close and after large images, per-app display profiles.
- **Hardware controls and gestures (`veradroid-input`)**:
  - Elan touchscreen `--swap-xy --flip-y` coordinate mapping;
  - Page keys swapped for right-hand use by default, with **14 long-press shortcuts**;
  - Stepless brightness and colour temperature by swiping up/down along the left/right edges (writing `mxc_msp430` / `lm3630a` sysfs directly);
  - Swipe up from the bottom edge to go back, pull down from the top edge for the quick panel, two-finger gestures, corner long-press (by default a 2-second long-press in the bottom-left corner returns to Kobo).
- **Low memory use and deep power saving**:
  - `512 MB` ZRAM (Libra Colour; `256 MB` on Libra 2), 1 GB low-memory kill thresholds + `vdsqueeze` cold-page pre-squeeze + background `speed-profile` / `speed` AOT compilation of apps;
  - True `mem` deep sleep; automatic Wi-Fi LPS power saving after 15 s of idle reading, gentle CPU capping when idle, automatic front-light off when idle;
  - Front-light brightness and Wi-Fi restored automatically after wake (including module stack self-healing).
- **VeraHome launcher**:
  - Just two tabs, Home and Me; Home is your installed apps, with guidance when empty;
  - Me holds layered settings: display & refresh, gestures & keys, power & sleep, network & storage, system & about;
  - Top-edge pull-down quick panel (default: Wi-Fi / Transfer / Clear ghosting / Clear background apps / Settings);
  - LAN web transfer / install / file manager (PIN protected), offline reader, reading time statistics, custom screensaver and lock screen.
- **Fully offline, no online services**:
  - No app store, font store, weather, online system updates, account binding, diagnostic upload or other online features;
  - The only network feature is the LAN transfer web page (plus any download URLs you paste into it yourself);
  - Upgrades use offline packages only; incremental upgrades keep installed apps, books, reading progress and settings.
- **Defaults**: the bundled LXGW WenKai is the system font (shared by the launcher, settings and other apps), font size "Large", page keys swapped for right-hand use, launcher name `Colorful You`.

Libra Colour hardware differences, changes and known limitations: [`docs/kobo-libra-colour-port.md`](docs/kobo-libra-colour-port.md).

> **Display note**: **FBInk ≥ 1.25.0-544** (with N428 support) is required, otherwise the screen won't refresh. The kernel modules match `4.9.77`; if a Kobo firmware update changes the kernel, the modules must be fetched again.

---

## Installation and upgrade

Download from this repository's **[Releases](https://github.com/relabnz/Veradroid-Libra-Color-6/releases/latest)**:

> Requires a Kobo Libra Colour (N428) on Kobo firmware **6.0.279225** (kernel 4.9.77) with NickelMenu installed for the NickelMenu entry (or KOReader for the KOReader entry). **LibraColor (Android)** checks your device each time before it starts Android.

- `Veradroid-LibraColour-<version>-full.zip` — full package for a fresh install
- `Veradroid-LibraColour-<version>-upgrade.zip` — incremental upgrade package

### 1. Fresh install (no SSH needed, just extract over USB)

1. Make sure the Kobo has **≥ 2.5 GB** free.
2. Connect the Kobo to your computer with a USB cable and open the root of the Kobo drive (`/mnt/onboard` on the device).
3. Extract the `.adds` folder from the `-full.zip` and merge it into the Kobo root folder:
   ```text
   .adds/
   ├── Veradroid-LibraColour/                         # main program + clean Android rootfs
   ├── nm/Veradroid-LibraColour                       # NickelMenu entry
   └── koreader/plugins/Veradroid-LibraColour.koplugin/  # KOReader plugin entry
   ```
   If an older version was installed before, delete the old `.adds/Veradroid-LibraColour` first for a clean install.
4. Safely eject USB and start from either entry:
   - **NickelMenu**: menu at the bottom right → `LibraColor (Android)` (runs the Kobo OS 6 preflight, then starts Android).
   - **KOReader**: top menu → Tools → `Veradroid-LibraColour` → `Start Veradroid-LibraColour (Android)`
5. The first start creates a 2 GB ext4 system image automatically (about 1–2 minutes, with progress on screen; do not power off). The temporary `rootfs.tar.gz` is then deleted and the Android launcher opens.

   > If you prefer SSH, you can also run on the device: `sh /mnt/onboard/.adds/Veradroid-LibraColour/install.sh`

### 2. Incremental upgrade (keeps all apps, books and settings)

- **Option A (recommended; verified automatically, rolled back on failure)**:
  1. Copy the `-upgrade.zip` into `.adds/Veradroid-LibraColour/update/`.
  2. After ejecting USB, tap `Apply offline update package` in KOReader, or just start VeraDroid; the SHA-256 is verified and the upgrade applied automatically.
- **Option B (overwrite over USB)**:
  - Extract the `.adds` folder from the `-upgrade.zip` over the Kobo root folder (the upgrade package contains no `veradroid-sys.img` or `settings.conf`, so no personal data is removed).

### 3. Installing third-party apps (e.g. WeRead e-ink edition)

1. **LAN transfer web page**: in the launcher open **Me → Transfer** (我的 → 传输), open the device address in a computer/phone browser, and upload APKs or e-books;
2. **Automatic install over USB**: put 32-bit ARM (`armeabi-v7a`) APKs into `.adds/Veradroid-LibraColour/apps/`; they are installed on the next start and the original APKs are removed.

### 4. Everyday use

- **Back to Kobo / KOReader**: long-press the **bottom-left corner of the screen for 2 seconds**, or tap **Back to Kobo** in the top pull-down panel.
- **Page keys**: by default the up key is next page and the down key previous page; swap them or set long-press actions under **Me → Gestures & keys**.
- **Brightness / colour temperature**: swipe up/down along the left or right edge of the screen.
- **Power button**: short press to sleep (deep standby), press again to wake.
- **Pull-down panel**: pull down from the top edge of the screen; by default it has Wi-Fi, Transfer, Clear ghosting, Clear background apps and Settings.
- **Language**: **Display & refresh → Language / 语言** (or the top row of **Me → Settings**) switches between English and 中文.
- **Bluetooth page turner / Samsung watch**: turn Bluetooth on in Kobo's settings, start Android, then **Me → Settings → Network & storage → Bluetooth page turner → Scan** and tap the device (on the watch, open PPT Controller and tap Connect first; if the watch doesn't show up, tap **Make Kobo visible** and connect from the watch). The watch's slideshow arrows and bezel turn pages; Esc / F5 are ignored so they can't close the book. Long-press a device for **Use as** page turner / keyboard. Next / previous are sent as volume keys by default; WeRead needs "turn pages with volume keys" on.
- **Reading font**: **Display & refresh → System font** offers LXGW WenKai and Noto Serif SC Medium (思源宋体), a book serif chosen for e-ink.

---

## Building from source and packaging

```sh
# 1. Cross-compile the static Kobo ARMv7 binaries (Zig 0.13; FBInk must support N428)
ZIG=/path/to/zig FBINK_DIR=/path/to/fbink E2FSPROGS_TAR=/path/to/e2fsprogs-1.47.1.tar.xz \
  sh tools/kobo/build-kobo-bin.sh build/kobo-bin

# 2. Build VeraHome.apk (needs JDK 17 + android-25 android.jar + d8 + aapt2 + apksigner)
#    The version is taken from host/kobo/VERSION
TOOLS_DIR=/path/to/tools OUT_APK=VeraHome.apk sh tools/kobo/build-verahome.sh

# 3. Build the release packages (full.zip + upgrade.zip + SHA256SUMS.txt, with a built-in privacy audit)
KOBO_MODEL=libracolour \
BIN_DIR=build/kobo-bin \
EXTRA_BIN_DIR=/path/to/extra-kobo-bins \
LEGACY_DIR=/path/to/veradroid-legacy/veradroid-pw6 \
  sh tools/kobo/build-release.sh dist
```

For development deployment over SSH and starting/stopping from a shell, see [`host/kobo/README.md`](host/kobo/README.md).

> The kernel modules ship in the repository under `host/kobo/kmod/4.9.77/`; `sh tools/kobo/fetch-libra-colour-kmod.sh` re-downloads and verifies them.
> FBInk must support N428 (≥ 1.25.0-544), otherwise the screen won't refresh; `veradroid-epd` must be rebuilt from the newer FBInk source (the display bridge links FBInk statically, so replacing the scripts alone is not enough).

---

## Repository layout

| Path | Contents |
|---|---|
| [`host/kobo/`](host/kobo/) | Host scripts (container, display, input, sleep, network, compilation, offline upgrade, NickelMenu & KOReader entries; the model profile is `models/libracolour.conf`) |
| [`display/legacy/epd.c`](display/legacy/epd.c) | E-ink display bridge (FBInk + NEON greyscale conversion + local illustration dithering + GCC16/GLRC16 colour CFA path) |
| [`input/legacy/vinput.c`](input/legacy/vinput.c) | Touch / page key / edge light-swipe input front end |
| [`android/packages/VeraHome/`](android/packages/VeraHome/) | VeraHome launcher and system service source |
| [`tools/kobo/`](tools/kobo/) | Build and packaging scripts, Bionic `madvise` / Skia NEON shims and runtime optimisation scripts |
| [`docs/kobo-libra-colour-port.md`](docs/kobo-libra-colour-port.md) | Libra Colour port differences, limitations and troubleshooting |

## Acknowledgements and licence

- Thanks to `leechan` for [Veradroid-Libra-Color](https://github.com/leechan/Veradroid-Libra-Color), the Libra Colour port this fork builds on.
- Thanks to `ajie`, author of [VeraDroid](https://github.com/xyc0677/veradroid), for an excellent Android framework for e-ink devices.
- Thanks to [NiLuJe/FBInk](https://github.com/NiLuJe/FBInk), [KOReader](https://github.com/koreader/koreader), [NickelMenu](https://github.com/pgaskin/NickelMenu) and [LXGW WenKai](https://github.com/lxgw/LxgwWenKai).
- This project is licensed under **GPL-3.0-or-later**; see [`LICENSE`](LICENSE) and [`THIRD_PARTY.md`](THIRD_PARTY.md).
