#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Build clean, privacy-scrubbed release packages for Veradroid on Kobo:
#   KOBO_MODEL=libra2      -> Veradroid-Libra2-<ver>-{full,upgrade}.zip      (N418)
#   KOBO_MODEL=libracolour -> Veradroid-LibraColour-<ver>-{full,upgrade}.zip (N428)
#
# Install path on Kobo: /mnt/onboard/.adds/<package>
# Dual entry points:
#   - NickelMenu: /mnt/onboard/.adds/nm/<package>
#   - KOReader:   /mnt/onboard/.adds/koreader/plugins/<package>.koplugin/
#
# Usage:
#   KOBO_MODEL=libracolour \
#   BIN_DIR=build/kobo-bin \
#   EXTRA_BIN_DIR=/path/to/extra-bins \
#   LEGACY_DIR=/path/to/veradroid-pw6 \
#   sh tools/kobo/build-release.sh [OUT_DIR]
set -eu

export COPYFILE_DISABLE=1

TOP=$(CDPATH= cd -- "$(dirname -- "$0")/../.." && pwd)
OUT_DIR=${1:-$TOP/dist}
BIN_DIR=${BIN_DIR:-$TOP/build/kobo-bin}
EXTRA_BIN_DIR=${EXTRA_BIN_DIR:-}
LEGACY_DIR=${LEGACY_DIR:-}
KOBO_MODEL=${KOBO_MODEL:-libra2}

case "$KOBO_MODEL" in
    libra2)
        PKG_NAME=Veradroid-Libra2
        MODEL_NAME="Kobo Libra 2"
        MODEL_CODE=N418
        PRODUCT_ID=veradroid-kobo-libra2
        KMOD_KERS="4.1.15-00868-g58a2758be07 4.1.15-00838-g349fbf5767c"
        FW_TEXT="4.38.23852 / 4.34.20097"
        KMOD_TEXT="Kobo 4.1.15 kernel modules"
        ;;
    libracolour)
        PKG_NAME=Veradroid-LibraColour
        MODEL_NAME="Kobo Libra Colour"
        MODEL_CODE=N428
        PRODUCT_ID=veradroid-kobo-libracolour
        KMOD_KERS="4.9.77"
        FW_TEXT="4.42.23303 (kernel 4.9.77)"
        KMOD_TEXT="Kobo 4.9.77 kernel modules (protocol-7 binder32)"
        ;;
    *)
        echo "build-release: KOBO_MODEL must be libra2 or libracolour (got $KOBO_MODEL)" >&2
        exit 2 ;;
esac
KMOD_DIR=${KMOD_DIR:-$TOP/host/kobo/kmod}
RAW_VER=$(head -1 "$TOP/host/kobo/VERSION" | tr -d '\r\n')
VER=$(printf '%s' "$RAW_VER" | sed 's/-.*//')
[ -n "$VER" ] || { echo "build-release: cannot read version from host/kobo/VERSION" >&2; exit 2; }
BUILD_DATE=$(date '+%Y-%m-%d')

[ -n "$LEGACY_DIR" ] && [ -f "$LEGACY_DIR/rootfs.tar.gz" ] || {
    echo "build-release: set LEGACY_DIR to clean legacy bundle containing rootfs.tar.gz" >&2
    exit 2
}
[ -n "$KMOD_DIR" ] && [ -d "$KMOD_DIR" ] || {
    echo "build-release: set KMOD_DIR to the directory containing $KMOD_TEXT" >&2
    exit 2
}
missing_kmod=
for kver in $KMOD_KERS; do
    [ -d "$KMOD_DIR/$kver" ] || missing_kmod="$missing_kmod $kver"
done
[ -z "$missing_kmod" ] || {
    echo "build-release: missing kernel modules for:$missing_kmod" >&2
    echo "               (expected under $KMOD_DIR; run tools/kobo/fetch-libra-colour-kmod.sh for N428)" >&2
    exit 2
}

find_bin() {
    name=$1
    if [ -f "$BIN_DIR/$name" ]; then
        echo "$BIN_DIR/$name"
    elif [ -n "$EXTRA_BIN_DIR" ] && [ -f "$EXTRA_BIN_DIR/$name" ]; then
        echo "$EXTRA_BIN_DIR/$name"
    elif [ -f "$LEGACY_DIR/bin/$name" ]; then
        echo "$LEGACY_DIR/bin/$name"
    else
        return 1
    fi
}

WORK=$TOP/build/release-work
rm -rf "$WORK"
mkdir -p "$WORK" "$OUT_DIR"

# Required binaries (must all exist — no silent omissions)
REQ_BINS="
VeraHome.apk
veradroid-epd
veradroid-input
pivot_init
vdlmk
vdloopdio
vdmkswap
vdnocap
vdsqueeze
e2fsck
mke2fs
resize2fs
fbink
fbdepth
fbink-img
fbink-png
kobo-sdcard
hwcomposer.kindle.so
libkobo_madvise.so
kobo-weread-opt.jar
ethernet-service-wifi.jar
"

# Libra Colour / MTK hostnet: the stock netd loops forever in its interface/netlink
# handler when the driver returns 0 (EOF) after a Wi-Fi resume. Patch the single
# `beq` at 0x1ae84 to a NOP so the handler returns instead of spinning. The patched
# binary is bind-mounted over /system/bin/netd by boot/lib/container.sh; deleting
# bin/netd-patched and rebooting is a full rollback.
NETD_PATCHED=
if [ "$KOBO_MODEL" = libracolour ]; then
    [ -f "$LEGACY_DIR/rootfs.tar.gz" ] || { echo "build-release: missing $LEGACY_DIR/rootfs.tar.gz for netd patch" >&2; exit 2; }
    tar -xOf "$LEGACY_DIR/rootfs.tar.gz" ./system/bin/netd > "$WORK/netd.orig" 2>/dev/null || {
        echo "build-release: cannot extract /system/bin/netd from rootfs.tar.gz" >&2; exit 2; }
    _cur=$(dd if="$WORK/netd.orig" bs=1 skip=$((0x1ae84)) count=2 2>/dev/null | od -An -tx1 | tr -d ' \n')
    [ "$_cur" = "f1d0" ] || { echo "build-release: unexpected netd bytes at 0x1ae84 ($_cur)" >&2; exit 2; }
    cp "$WORK/netd.orig" "$WORK/netd-patched"
    printf '\000\277' | dd of="$WORK/netd-patched" bs=1 seek=$((0x1ae84)) conv=notrunc 2>/dev/null
    _new=$(dd if="$WORK/netd-patched" bs=1 skip=$((0x1ae84)) count=2 2>/dev/null | od -An -tx1 | tr -d ' \n')
    [ "$_new" = "00bf" ] || { echo "build-release: netd patch failed ($_new)" >&2; exit 2; }
    NETD_PATCHED="$WORK/netd-patched"
    echo "  OK  netd-patched (hostnet EOF loop workaround)"
fi

echo "=== [1/5] Verifying required binaries & host scripts (${PKG_NAME} v${VER}) ==="
for b in $REQ_BINS; do
    p=$(find_bin "$b") || { echo "build-release: MISSING required binary: $b" >&2; exit 2; }
    printf '  OK  %-28s <- %s\n' "$b" "$p"
done

if [ "$KOBO_MODEL" = libracolour ]; then
    EPD=$(find_bin veradroid-epd) || true
    if [ -n "$EPD" ] && ! strings "$EPD" 2>/dev/null | grep -Eq 'Libra ?Colour|LibraColour|N428|monza'; then
        echo "  WARN veradroid-epd does not look like it was built against FBInk with" >&2
        echo "       Kobo Libra Colour support. The panel will not refresh on N428;" >&2
        echo "       rebuild it with FBInk >= 1.25.0-544 (tools/kobo/build-kobo-bin.sh)." >&2
    fi
    FB=$(find_bin fbink) || true
    if [ -n "$FB" ] && ! strings "$FB" 2>/dev/null | grep -Eq 'Libra ?Colour|LibraColour|N428|monza'; then
        echo "  WARN fbink does not look like it knows the Libra Colour (N428)." >&2
        echo "       Build FBInk >= 1.25.0-544 with FBINK_FOR_KOBO; an older FBInk prints" >&2
        echo "       'Unidentified Kobo device code' and the panel will not refresh." >&2
    fi
fi

for s in "$TOP"/host/kobo/install.sh "$TOP"/host/kobo/boot/*.sh "$TOP"/host/kobo/boot/lib/*.sh \
         "$TOP"/tools/kobo/weread-speed-profile.sh "$TOP"/tools/kobo/compile-boot-nodebug.sh; do
    [ -f "$s" ] || continue
    sh -n "$s" || { echo "build-release: shell syntax error in $s" >&2; exit 2; }
done
echo "  OK  All host shell scripts passed sh -n syntax check"

stage_common() {
    root=$1
    pkg_type=$2
    vd="$root/.adds/${PKG_NAME}"
    mkdir -p "$vd/bin" "$vd/boot" "$vd/models" "$vd/kmod" "$vd/koplugin" "$vd/nm" \
             "$vd/apps" "$vd/screensaver" "$vd/update" \
             "$root/.adds/nm" "$root/.adds/koreader/plugins"

    # Host scripts & configs
    cp "$TOP/host/kobo/VERSION" "$vd/VERSION"
    cp "$TOP/host/kobo/install.sh" "$vd/install.sh"
    cp -a "$TOP/host/kobo/boot/." "$vd/boot/"
    # Bundled default screensaver images: install into screensaver/ (visible right away on a fresh
    # install) and also into seed/screensaver/ (localupdate refreshes seed/, so upgraded users get them too).
    if [ -d "$TOP/host/kobo/screensaver" ]; then
        mkdir -p "$vd/seed/screensaver"
        cp -a "$TOP/host/kobo/screensaver/." "$vd/screensaver/"
        cp -a "$TOP/host/kobo/screensaver/." "$vd/seed/screensaver/"
    fi
    cp "$TOP/tools/kobo/weread-speed-profile.sh" "$vd/boot/weread-speed-profile.sh"
    # The diagnostics probe is a developer tool and is left out of release packages (included only with SHIP_DIAGNOSTICS=1)
    [ "${SHIP_DIAGNOSTICS:-0}" = 1 ] && [ -d "$TOP/diagnostics/kobo" ] && cp -a "$TOP/diagnostics/kobo" "$vd/diagnostics"
    # Ship only this model's profile: installing the wrong package then fails
    # loudly in install.sh instead of silently booting with wrong hardware paths.
    cp "$TOP/host/kobo/models/$KOBO_MODEL.conf" "$vd/models/"
    cp -a "$TOP/host/kobo/koplugin/${PKG_NAME}.koplugin" "$vd/koplugin/"
    cp "$TOP/host/kobo/nm/${PKG_NAME}" "$vd/nm/${PKG_NAME}"

    # Dual entry points installed directly into .adds/nm and .adds/koreader/plugins
    cp "$TOP/host/kobo/nm/${PKG_NAME}" "$root/.adds/nm/${PKG_NAME}"
    cp -a "$TOP/host/kobo/koplugin/${PKG_NAME}.koplugin" "$root/.adds/koreader/plugins/"

    # Binaries
    for b in $REQ_BINS; do
        p=$(find_bin "$b")
        cp "$p" "$vd/bin/$b"
    done
    # Optional: Bluetooth page-turner / keyboard bridge (bluetooth/vdbtkeys.c, built by tools/kobo/build-vdbtkeys.sh)
    if p=$(find_bin vdbtkeys); then
        cp "$p" "$vd/bin/vdbtkeys"; chmod 755 "$vd/bin/vdbtkeys"
    else
        echo "build-release: vdbtkeys not found (run tools/kobo/build-vdbtkeys.sh); Bluetooth page turners will not work" >&2
    fi
    if [ -n "$NETD_PATCHED" ] && [ "$KOBO_MODEL" = libracolour ]; then
        cp "$NETD_PATCHED" "$vd/bin/netd-patched"
    fi

    # Kernel modules for this model's verified firmware kernel(s)
    for kver in $KMOD_KERS; do
        if [ -d "$KMOD_DIR/$kver" ]; then
            mkdir -p "$vd/kmod/$kver"
            cp "$KMOD_DIR/$kver"/*.ko "$vd/kmod/$kver/"
            for mf in SHA256SUMS README.md firmware; do
                [ -f "$KMOD_DIR/$kver/$mf" ] && cp "$KMOD_DIR/$kver/$mf" "$vd/kmod/$kver/"
            done
        fi
    done

    # update/ README
    cat > "$vd/update/README.txt" <<EOF
${PKG_NAME} — offline upgrade folder

Put the incremental upgrade package (${PKG_NAME}-<version>-upgrade.zip) in this folder,
then use either of the following to upgrade automatically (all installed apps, books and settings are kept):
  1. Just start ${PKG_NAME} (it checks this folder at startup and applies the package);
  2. In KOReader, tap "Tools → ${PKG_NAME} → Apply offline upgrade package".
EOF

    # Permissions
    chmod 755 "$vd/install.sh" "$vd/boot/"*.sh "$vd/boot/lib/localupdate.sh"
    [ -d "$vd/diagnostics" ] && chmod 755 "$vd/diagnostics"/*.sh 2>/dev/null || true
    chmod 755 "$vd/bin/veradroid-epd" "$vd/bin/veradroid-input" "$vd/bin/pivot_init" \
              "$vd/bin/vdlmk" "$vd/bin/vdloopdio" "$vd/bin/vdmkswap" "$vd/bin/vdnocap" \
              "$vd/bin/vdsqueeze" "$vd/bin/e2fsck" "$vd/bin/mke2fs" "$vd/bin/resize2fs" \
              "$vd/bin/fbink" "$vd/bin/fbdepth" "$vd/bin/fbink-img" "$vd/bin/fbink-png" "$vd/bin/kobo-sdcard"
    [ -f "$vd/bin/netd-patched" ] && chmod 755 "$vd/bin/netd-patched"
    chmod 644 "$vd/bin/VeraHome.apk" "$vd/bin/hwcomposer.kindle.so" "$vd/bin/libkobo_madvise.so" \
              "$vd/bin/kobo-weread-opt.jar" "$vd/bin/ethernet-service-wifi.jar"

    # Root README for end users (ASCII filename avoids Windows/BusyBox unzip mojibake)
    MODEL_NOTE=
    if [ "$KOBO_MODEL" = libracolour ]; then
        MODEL_NOTE="
Notes (Libra Colour colour screen):
- The display bridge detects colour per region: colour content (covers, illustrations, highlights)
  uses the GCC16/GLRC16 + CFA colour waveforms, text-only regions use fast greyscale waveforms;
  no extra setup needed.
- fbink must be built from an FBInk that supports N428 / Libra Colour (>= 1.25.0-544);
  older FBInk reports "Unidentified Kobo device code" and the screen does not refresh.
- The kernel modules only match 4.9.77 (firmware 4.42.23303 / 4.46.23852); after a Kobo firmware
  update the matching modules must be fetched again.
- This system contains no online services (no app store / font store / weather / online updates / accounts);
  the only network feature is the LAN "Transfer" web page; system upgrades use offline packages only.
"
    fi
    cat > "$root/README-INSTALL.txt" <<EOF
================================================================
${PKG_NAME} (${MODEL_NAME} / ${MODEL_CODE})  v${VER} (${pkg_type})
Build date: ${BUILD_DATE}
Supported firmware / kernel: ${FW_TEXT}
Launch entries: NickelMenu (no KOReader needed) and KOReader plugin
================================================================

1. Fresh install (use the full package)
----------------------------------------------------------------
1. Make sure the ${MODEL_NAME} has >= 2.5 GB free.
2. Connect the Kobo to a computer with a USB cable and open the Kobo drive's root folder.
3. Extract the ".adds" folder from this archive and merge it into the Kobo root folder:
   - .adds/${PKG_NAME}/                                (main program and clean Android image)
   - .adds/nm/${PKG_NAME}                              (NickelMenu entry)
   - .adds/koreader/plugins/${PKG_NAME}.koplugin/      (KOReader plugin entry)
4. Safely eject USB, then start from either entry:
   - NickelMenu: NickelMenu (bottom right) → ${PKG_NAME} (Android)
   - KOReader: top menu → Tools → ${PKG_NAME} → Start ${PKG_NAME} (Android)
5. The first start creates a 2 GB ext4 system image (about 1–2 min, progress is shown on
   screen, do not power off). It then opens the Android launcher and deletes the temporary
   rootfs.tar.gz to free space.
   (If you prefer SSH, you can also run: sh /mnt/onboard/.adds/${PKG_NAME}/install.sh)

2. Incremental upgrade (use the upgrade package; all apps / books / settings are kept)
----------------------------------------------------------------
Option A (recommended, no folder overwrite):
  Put ${PKG_NAME}-${VER}-upgrade.zip directly into this folder on the Kobo:
    .adds/${PKG_NAME}/update/
  After ejecting USB, tap "Apply offline upgrade package" in KOReader, or just start ${PKG_NAME};
  the SHA-256 is verified and the upgrade applied automatically (rolled back on failure).

Option B (overwrite over USB):
  Extract the ".adds" folder from the upgrade package over the Kobo root folder.
  The upgrade package contains no veradroid-sys.img, so installed WeRead, books, settings and
  reading history are not removed.

3. Installing third-party apps (e.g. WeRead e-ink edition)
----------------------------------------------------------------
- This package is a clean system with no personal data or third-party apps.
- To install apps:
  1. In the launcher open "Me → Transfer", open the device address in a computer / phone
     browser and upload a 32-bit ARM (armeabi-v7a) APK;
  2. Or put the APK in .adds/${PKG_NAME}/apps/; it is installed automatically on the next start.

4. Exiting and common actions
----------------------------------------------------------------
- Back to Kobo / KOReader: long-press the bottom-left corner of the screen for 2 s, or tap
  "Back to Kobo" in the pull-down panel.
- Page keys: up = next page, down = previous page; long-press up for a full refresh to clear
  ghosting, long-press down for Back.
- Power button: short press to sleep (deep standby, saves power), press again to wake.
${MODEL_NOTE}
EOF
}

write_manifest_and_sums() {
    root=$1
    pkg_type=$2
    vd="$root/.adds/${PKG_NAME}"
    rootfs_sha=""
    if [ -f "$vd/rootfs.tar.gz" ]; then
        rootfs_sha=$(shasum -a 256 "$vd/rootfs.tar.gz" | awk '{print $1}')
    fi
    cat > "$vd/manifest.json" <<EOF
{
  "product": "${PRODUCT_ID}",
  "name": "${PKG_NAME}",
  "model": "${KOBO_MODEL}",
  "version": "${VER}",
  "raw_version": "${RAW_VER}",
  "type": "${pkg_type}",
  "build_date": "${BUILD_DATE}",
  "entries": ["nickelmenu", "koreader"],
  "rootfs_sha256": "${rootfs_sha}"
}
EOF
    find "$root" \( -name '.DS_Store' -o -name '._*' -o -name '*.idsig' \) -delete
    (
        cd "$vd"
        find . -type f ! -name 'SHA256SUMS' | sed 's|^\./||' | sort | while IFS= read -r rel; do
            shasum -a 256 "$rel"
        done > SHA256SUMS
    )
}

audit_stage() {
    root=$1
    label=$2
    vd="$root/.adds/${PKG_NAME}"
    echo "=== Auditing $label for personal data & forbidden files ==="
    bad_files=$(find "$root" \( \
        -name 'veradroid-sys.img' -o -name 'battery.log' -o -name 'settings.conf' -o \
        -name 'settings.apps' -o -name 'kobo-screen.raw' -o -name '*.log' -o \
        -name '.DS_Store' -o -name '._*' -o -name 'wpa_supplicant*' -o \
        -name '*weread*.apk' -o -name 'WRBook*' -o -name 'WRReader*' -o -name 'WRAccount*' \
    \) 2>/dev/null || true)
    if [ -n "$bad_files" ]; then
        echo "AUDIT FAILED ($label): forbidden files found:" >&2
        echo "$bad_files" >&2
        exit 10
    fi

    extra_apks=$(find "$root" -name '*.apk' ! -name 'VeraHome.apk' 2>/dev/null || true)
    if [ -n "$extra_apks" ]; then
        echo "AUDIT FAILED ($label): unexpected APK(s) found:" >&2
        echo "$extra_apks" >&2
        exit 10
    fi

    personal_pat='192\.168\.[0-9]+\.[0-9]+|/Users/[^/[:space:]]+|/home/[^/[:space:]]+'
    [ -n "${AUDIT_EXTRA_PATTERNS:-}" ] && personal_pat="${personal_pat}|${AUDIT_EXTRA_PATTERNS}"
    personal_hits=$(grep -rnI -E "$personal_pat" \
        "$vd/boot" \
        "$vd/models" \
        "$vd/nm" \
        "$vd/koplugin" \
        "$vd/install.sh" \
        "$vd/manifest.json" \
        "$root/.adds/nm" \
        "$root/.adds/koreader" \
        "$root/README-INSTALL.txt" 2>/dev/null || true)
    if [ -n "$personal_hits" ]; then
        echo "AUDIT FAILED ($label): personal string detected:" >&2
        echo "$personal_hits" >&2
        exit 11
    fi

    if [ -d "$vd/seed" ]; then
        seed_hits=$(grep -rnI -iE 'weread|6307b89fb17c2462' "$vd/seed" 2>/dev/null || true)
        if [ -n "$seed_hits" ]; then
            echo "AUDIT FAILED ($label): un-scrubbed entry in seed/:" >&2
            echo "$seed_hits" >&2
            exit 12
        fi
    fi

    if [ -f "$vd/rootfs.tar.gz" ]; then
        rfs_hits=$(tar -tzf "$vd/rootfs.tar.gz" | grep -iE 'weread|WRBook|WRReader|WRAccount|/data/app/|/data/data/' || true)
        if [ -n "$rfs_hits" ]; then
            echo "AUDIT FAILED ($label): unexpected data in rootfs.tar.gz:" >&2
            echo "$rfs_hits" >&2
            exit 13
        fi
    fi

    echo "  PASS  $label privacy & hygiene audit clean!"
}

# Noto Serif SC Medium (思源宋体, SIL OFL 1.1): book serif with Latin + Chinese, slightly heavier than
# Regular for e-ink contrast. Fetched at build time and pinned by SHA-256; skipped if it can't be fetched.
NOTO_SERIF_URL=https://github.com/notofonts/noto-cjk/raw/main/Serif/SubsetOTF/SC/NotoSerifSC-Medium.otf
NOTO_SERIF_SHA=e4e9beb5aaeb951e101aa8f122e2a6801ea9e48ac9f9b6bdfeef2436b55bc8ee
NOTO_LICENSE_URL=https://github.com/notofonts/noto-cjk/raw/main/Serif/LICENSE
NOTO_CACHE=${NOTO_CACHE:-$TOP/build/fonts}
add_noto_serif() {
    nf=$NOTO_CACHE/NotoSerifSC-Medium.otf
    mkdir -p "$NOTO_CACHE" "$1"
    if [ ! -f "$nf" ] || [ "$(sha256sum "$nf" | cut -d' ' -f1)" != "$NOTO_SERIF_SHA" ]; then
        curl -fsSL --retry 3 -o "$nf.part" "$NOTO_SERIF_URL" && curl -fsSL --retry 3 -o "$NOTO_CACHE/NotoSerifSC-OFL.txt" "$NOTO_LICENSE_URL"             && mv -f "$nf.part" "$nf" || { rm -f "$nf.part"; echo "  WARN  Noto Serif SC not fetched, package ships without it"; return 0; }
    fi
    [ "$(sha256sum "$nf" | cut -d' ' -f1)" = "$NOTO_SERIF_SHA" ] || { echo "  WARN  Noto Serif SC checksum mismatch, skipped"; return 0; }
    cp "$nf" "$NOTO_CACHE/NotoSerifSC-OFL.txt" "$1/"
}

# ==============================================================================
# Build 1: FULL package (Fresh Install + safe over existing install)
# ==============================================================================
echo "=== [2/5] Staging FULL package (Fresh Install) ==="
FULL_STAGE=$WORK/full
stage_common "$FULL_STAGE" "full"
FULL_VD="$FULL_STAGE/.adds/${PKG_NAME}"

mkdir -p "$FULL_VD/fonts" "$FULL_VD/seed/user0"
cp "$LEGACY_DIR/rootfs.tar.gz" "$FULL_VD/rootfs.tar.gz"
[ -f "$LEGACY_DIR/fonts/LXGWWenKai-Regular.ttf" ] && cp "$LEGACY_DIR/fonts/LXGWWenKai-Regular.ttf" "$FULL_VD/fonts/"
[ -f "$LEGACY_DIR/fonts/OFL.txt" ] && cp "$LEGACY_DIR/fonts/OFL.txt" "$FULL_VD/fonts/"
add_noto_serif "$FULL_VD/fonts"

# Copy and scrub clean user0 seed (strip WeRead stubs & static android_id; init-sysimg.sh generates fresh random ID)
cp "$LEGACY_DIR/user0.xml" "$FULL_VD/seed/user0.xml"
cp "$LEGACY_DIR/user0/"*.xml "$FULL_VD/seed/user0/"
python3 - "$FULL_VD/seed/user0" <<'PY'
import os, re, sys
d = sys.argv[1]
for fn in os.listdir(d):
    if not fn.endswith('.xml'):
        continue
    p = os.path.join(d, fn)
    s = open(p, 'r', encoding='utf-8').read()
    s = re.sub(r'[ \t]*<pkg\s+name="com\.tencent\.weread\.eink"[^>]*>.*?</pkg>\r?\n?', '', s, flags=re.S)
    s = re.sub(r'[ \t]*<(?:pkg|package)\s+name="com\.tencent\.weread\.eink"[^/>]*/>\r?\n?', '', s)
    s = re.sub(r'(name="android_id"\s+value=")[0-9a-fA-F]+(")', r'\g<1>0000000000000000\g<2>', s)
    open(p, 'w', encoding='utf-8').write(s)
PY
chmod 644 "$FULL_VD/seed/user0.xml" "$FULL_VD/seed/user0/"*.xml

write_manifest_and_sums "$FULL_STAGE" "full"
audit_stage "$FULL_STAGE" "FULL"

# ==============================================================================
# Build 2: UPGRADE package (Lightweight Incremental Upgrade)
# ==============================================================================
echo "=== [3/5] Staging UPGRADE package (Incremental Upgrade) ==="
UPG_STAGE=$WORK/upgrade
stage_common "$UPG_STAGE" "upgrade"
# New fonts only: localupdate.sh copies a font into fonts/ when it isn't there yet
add_noto_serif "$UPG_STAGE/.adds/${PKG_NAME}/fonts"
# Ship the updater as localupdate.sh.new: an older installed updater copies boot/ over itself while running
# (sh reads scripts in chunks) and would stop half-way. boot/veradroid.sh swaps it in by rename at the next start.
mv "$UPG_STAGE/.adds/${PKG_NAME}/boot/lib/localupdate.sh" "$UPG_STAGE/.adds/${PKG_NAME}/boot/lib/localupdate.sh.new"
write_manifest_and_sums "$UPG_STAGE" "upgrade"
audit_stage "$UPG_STAGE" "UPGRADE"

# ==============================================================================
# Zip archives cleanly (no macOS resource forks / extended attributes)
# ==============================================================================
echo "=== [4/5] Creating ZIP archives in $OUT_DIR ==="
FULL_ZIP="$OUT_DIR/${PKG_NAME}-${VER}-full.zip"
UPG_ZIP="$OUT_DIR/${PKG_NAME}-${VER}-upgrade.zip"
rm -f "$FULL_ZIP" "$UPG_ZIP" "$OUT_DIR/SHA256SUMS.txt"

( cd "$FULL_STAGE" && zip -q -r -X "$FULL_ZIP" .adds README-INSTALL.txt )
( cd "$UPG_STAGE"  && zip -q -r -X "$UPG_ZIP"  .adds README-INSTALL.txt )

(
    cd "$OUT_DIR"
    shasum -a 256 "${PKG_NAME}-${VER}-full.zip" "${PKG_NAME}-${VER}-upgrade.zip" > SHA256SUMS.txt
)

echo "=== [5/5] Verifying ZIP integrity ==="
unzip -tq "$FULL_ZIP"
unzip -tq "$UPG_ZIP"
rm -rf "$WORK"

echo ""
echo "Release packages built successfully:"
ls -lh "$FULL_ZIP" "$UPG_ZIP" "$OUT_DIR/SHA256SUMS.txt"
cat "$OUT_DIR/SHA256SUMS.txt"
