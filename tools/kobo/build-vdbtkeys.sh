#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Build the Bluetooth key bridge for Kobo (32-bit ARM userspace, static, no runtime dependencies).
# Needs an armhf cross compiler, e.g. on Debian/Ubuntu (or WSL): apt install gcc-arm-linux-gnueabihf
# Usage: tools/kobo/build-vdbtkeys.sh [OUT_DIR]   (default build/kobo-bin; pass it to build-release.sh as BIN_DIR / EXTRA_BIN_DIR)
set -e
TOP=$(cd "$(dirname "$0")/../.." && pwd)
OUT=${1:-$TOP/build/kobo-bin}
CC=${CC:-arm-linux-gnueabihf-gcc}
STRIP=${STRIP:-arm-linux-gnueabihf-strip}
command -v "$CC" >/dev/null 2>&1 || { echo "build-vdbtkeys: $CC not found (apt install gcc-arm-linux-gnueabihf)" >&2; exit 2; }
mkdir -p "$OUT"
"$CC" -O2 -static -Wall -o "$OUT/vdbtkeys" "$TOP/bluetooth/vdbtkeys.c"
"$STRIP" "$OUT/vdbtkeys" 2>/dev/null || true
echo "build-vdbtkeys: $OUT/vdbtkeys"
