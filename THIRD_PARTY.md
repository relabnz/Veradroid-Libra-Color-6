# Third-party components

This document lists the third-party components that VeraDroid's packages and this repository contain, link or distribute, with their licences and where to get their source.
VeraDroid's own code is GPL-3.0-or-later (see `LICENSE`).
This repository is mainly source: apart from the kernel modules in `host/kobo/kmod/4.9.77/`, which were verified on a real Kobo Libra Colour, prebuilt binaries, APKs, fonts and system images are not committed. The "Where" column below refers to the location inside the package.

Entries marked "unconfirmed" are information the maintainers have not verified yet; do not treat them as conclusions. If you find an error, please open an issue.

## Overview

| Component | Version | Licence | Where | Form |
|---|---|---|---|---|
| FBInk | v1.25.0-543-g886f25f + local patch | GPL-3.0-or-later | `bin/fbink`; statically linked into `veradroid-epd` | static binary |
| slirp4netns | v1.3.7 | GPL-2.0-or-later | `bin/slirp4netns` (source in `third_party/README.md`) | official static binary, unmodified |
| GNU C Library (glibc) | 2.23 (Ubuntu 16.04) / 2.19 (Ubuntu 14.04) | LGPL-2.1-or-later | statically linked into all self-built host programs | static linking |
| GCC runtime library (libgcc) | GCC 5.4 / 4.8 | GPL-3.0-or-later + GCC runtime library exception | same as above | static linking |
| AOSP | android-7.1.1_r61 | mainly Apache-2.0, plus various others | `rootfs.tar.gz`, `libandroid_runtime.so` | build output (with this project's patches) |
| Mozilla root certificates | version at build time | MPL-2.0 | added to the rootfs at `/system/etc/security/cacerts` | data files |
| LXGW WenKai | 1.510 | SIL OFL 1.1 | `fonts/LXGWWenKai-Regular.ttf` (downloaded from upstream at build time) | font file, unmodified |
| Noto Serif SC Medium (思源宋体) | 2.003 | SIL OFL 1.1 | `fonts/NotoSerifSC-Medium.otf` (downloaded from upstream at build time, SHA-256 pinned) | font file, unmodified |
| pinyin-data, phrase-pinyin-data, jieba word frequencies | version at build time | MIT | `android/packages/VeraIME/assets/pinyin.tsv` | extracted data |
| Dropbear SSH | 2026.92 (KOReader build) | MIT-style (with a few other permissive licences) | separately released SSH debugging package | prebuilt binary |
| e2fsprogs (e2fsck, resize2fs) | 1.47.1 | GPL-2.0-only (library parts LGPL-2.1 / BSD / MIT) | `bin/e2fsck`, `bin/resize2fs` (resizing the system image) | static build of the official source tarball, unmodified; build script `tools/cross/build-e2fs.sh` |
| Linux binder driver and its headers | AOSP `kernel/common` `deprecated/android-3.0`; NXP `rel_imx_3.0.35_4.1.0_ga_caf` | GPL-2.0-only | external kernel modules for older devices (built by `tools/kmod/`, not committed) | kernel modules |
| Kobo Libra Colour 4.9.77 kernel modules | `binder32` protocol-7 binder, `kobo_madvise`, `kobo_pagecache` | GPL-2.0-only | `host/kobo/kmod/4.9.77/*.ko` (kernel 4.9.77 / firmware 4.42.23303) | prebuilt kernel modules (source in `host/kobo/kmod/4.9.77/README.md`; re-fetch with `tools/kobo/fetch-libra-colour-kmod.sh`) |

Used only during development and not shipped in packages: eink-emulator (QEMU, for testing), Ubuntu packages in the Docker build images (under their own licences).

**busybox**: this project does not ship busybox. The host scripts use the busybox / system tools that come with the Kindle firmware; the Android side uses AOSP's own toybox and mksh.

## Details

### FBInk (GPL-3.0-or-later)

- Upstream: https://github.com/NiLuJe/FBInk , commit `886f25f` (`v1.25.0-543-g886f25f`).
- Local patch: `patches/fbink-state-dump-args.patch`. Upstream `fbink_state_dump()` passes one argument too few on non-Kobo builds, so `fbink -e` segfaults on the Kindle; the patch adds the argument.
- Usage: the standalone `fbink` static binary (boot screen, status text), and `display/epd.c` statically linking `libfbink.a` (built with `MINIMAL=1 IMAGE=1 DRAW=1`).
  So `veradroid-epd` as a whole is distributed under GPL-3.0-or-later.
- The FBInk source bundles some third-party code (image decoding, fonts, etc.); see the notices in the FBInk repository. This project has not checked them one by one: **unconfirmed**.
- Corresponding source: the upstream commit + this repository's patch + `display/epd.c`.

### slirp4netns (GPL-2.0-or-later)

- Source: the official armv7l static binary from https://github.com/rootless-containers/slirp4netns/releases/tag/v1.3.7 , unmodified.
  SHA-256 `91b54c16e093208b40e93f8e13bcbaf932016b800895f245c1f62bd711c753f5` (see `third_party/README.md`).
- Corresponding source: https://github.com/rootless-containers/slirp4netns/archive/refs/tags/v1.3.7.tar.gz
- This static binary also contains libslirp (BSD-3-Clause) and other libraries statically linked by the upstream build (according to the upstream build scripts these should include glib, libcap, libseccomp, etc.,
  mostly LGPL-2.1-or-later). The exact list is defined by upstream's release build scripts; this project has **not confirmed them one by one**.

### glibc and the GCC runtime library

The host programs (`veradroid-epd`, `veradroid-input`, `pivot_init`, `slirpctl`, `vdlmk`, `vdshutwatch`, `vdxattr`, the Bluetooth helpers) are statically compiled with Ubuntu cross toolchains:
newer devices use GCC 5.4 + glibc 2.23 from Ubuntu 16.04, older devices use `tools/cross/Dockerfile.legacy` (GCC 5 + glibc 2.19 from Ubuntu 14.04);
some programs were built with GCC 4.8 (per the compiler tag in the binary). glibc is LGPL-2.1-or-later: since all of this project's source is public, users can relink with their own modified glibc.
glibc source is available from Ubuntu's source packages (`apt-get source glibc` for the matching release) or https://www.gnu.org/software/libc/ .

### AOSP 7.1.1 (Apache-2.0 and others)

- Base: `android-7.1.1_r61`, https://android.googlesource.com/ (`repo init -b android-7.1.1_r61`).
- All of this project's changes are in `android/`: device configuration `android/device/veradroid/`, whole-file overlays `android/overlay/` (keeping the licence of the overlaid file, e.g.
  `gralloc/framebuffer.cpp` is Apache-2.0), and small exact-string-replacement patches `android/small-patches.py`.
- The system image (`rootfs.tar.gz` in the package) and `libandroid_runtime.so` are built from the sources above. AOSP consists of many projects with different licences,
  including GPL / LGPL components (e.g. user-space tools such as iptables; the `NOTICE` files in the build output are authoritative; **not confirmed one by one**).
  When the system image is distributed, the source is offered as: the AOSP upstream tag + all patches under this repository's `android/`.
- The image uses AOSP's own test signing keys (`build/target/product/security/`); see `SECURITY.md`.
- Current Mozilla root certificates (MPL-2.0) are added to the rootfs, because the 2016 root certificates are expired or missing. The source and snapshot date are up to the builder (`android/mk-rootfs.sh` reads `cacerts-extra/`).

### LXGW WenKai (SIL OFL 1.1)

- Upstream: https://github.com/lxgw/LxgwWenKai ; the font's name table states version 1.510 (2025-01-16). It is based on Klee One (also OFL 1.1).
- Licence text: `fonts/OFL.txt` (`fonts/OFL.txt` in the package). The font is unmodified and distributed together with the licence text as the OFL requires; this repository does not contain the font file itself, it is downloaded from upstream at build time.

### Noto Serif SC (SIL OFL 1.1)

- Upstream: https://github.com/notofonts/noto-cjk (`Serif/SubsetOTF/SC/NotoSerifSC-Medium.otf`); the font's name table states Version 2.003. Same design as Adobe's Source Han Serif SC.
- Chosen as an e-ink reading font: a book serif covering Latin and Chinese, in Medium weight for better contrast than Regular on e-ink.
- Licence text: `fonts/NotoSerifSC-OFL.txt` in the package. The font is unmodified; this repository does not contain the font file, `tools/kobo/build-release.sh` downloads it and checks its SHA-256.

### VeraIME pinyin data (MIT)

`android/packages/VeraIME/assets/pinyin.tsv` is generated by `tools/gen_dict.py` from characters, words, pinyin and word frequencies extracted from the following MIT projects; see `assets/NOTICE-pinyin.txt`:

- https://github.com/mozillazg/pinyin-data
- https://github.com/mozillazg/phrase-pinyin-data
- https://github.com/fxsjy/jieba

The MIT licence requires keeping the copyright notices: when releasing the APK, the LICENSE texts of these three projects should go into `NOTICE-pinyin.txt` or a separate file (currently only the project URLs are listed; to be completed).

### Dropbear (MIT-style)

- The `dropbear` in the SSH debugging package is KOReader's build for Kindle (binary identifier `dropbear_2026.92 (KOReader)`), dynamically linked.
- Upstream: https://github.com/mkj/dropbear (licence in its `LICENSE`: mainly MIT-style, some files from libtomcrypt / libtommath etc. are public domain or permissively licensed);
  for how KOReader builds it see https://github.com/koreader/koreader-base .
- Only in the debugging SSH package, not in the main package; this repository does not contain the binary.

### Kernel modules for older devices (GPL-2.0-only)

`tools/kmod/build-binder.sh` and `build.sh` use the AOSP `kernel/common` binder driver, NXP i.MX kernel headers and kernel.org sources to build external modules for Kindle kernels without binder / tun / uinput.
These modules and `tools/kmod/vd_compat.h`, `vd_uaccess.h` (glue code compiled into the modules) are bound by the kernel's GPL-2.0-only;
so these two headers do not carry this project's GPL-3.0 identifier and are provided under GPL-2.0-only. The built `.ko` files are not committed.

### e2fsprogs (GPL-2.0-only)

- Upstream: https://mirrors.edge.kernel.org/pub/linux/kernel/people/tytso/e2fsprogs/v1.47.1/e2fsprogs-1.47.1.tar.gz , unpatched.
- Build: `tools/cross/build-e2fs.sh` (Docker cross-compile image `vdcross-legacy:gcc5-glibc219`, statically linked, `-Os`). The script prints the tarball's SHA-256.
- Corresponding source = the tarball above + this build script.

### Self-built hwcomposer and system libraries

- `bin/hwcomposer.kindle.so` in the package is built from `android/hwcomposer/hwc_kindle.c` (this project's own code);
  `libandroid_runtime.so` is AOSP 7.1.1's `libandroid_runtime` plus this project's patches (`android/overlay/`, `android/small-patches.py`).
- No Amazon files are included: the repository contains no Amazon firmware, kernel image, kernel module (`.ko`) or library extracted from firmware.
  Steps that need Amazon's kernel GPL source (`tools/kmod/build-*.sh`) require users to download `Kindle_src_*.tar.gz` themselves.

## How source is offered for GPL components

The GPL binaries distributed by this project are FBInk, the display bridge `veradroid-epd`, slirp4netns, e2fsprogs and (for older devices) kernel modules; the system image also contains AOSP's own GPL user-space components.
Approach:

1. Every released package corresponds to a public git tag; this repository contains all of our own source, build scripts and patches.
2. Upstream source URLs and exact versions are listed in this document; the release page gives the same links.
3. If an upstream URL disappears, the maintainers must attach an archive of the corresponding source to the release page (GPL-3.0 section 6, GPL-2.0 section 3).

## Other resources

- `host/*/boot/poems.txt`: famous lines of classical Chinese poetry and prose shown on the boot screen; all authors are historical figures, so they are in the public domain.
- `host/kobo/boot/poems-en.txt` and `android/packages/VeraHome/assets/poems-en.txt`: the 154 sonnets of William Shakespeare (1609), shown on the boot screen and the home "Daily poem" card when the UI is in English. Public domain; curly quotes converted to ASCII.
- Interface icons are drawn in code by `VeraHome`'s `Icons.java`; no third-party icons are included.
