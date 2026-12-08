# SPDX-License-Identifier: GPL-3.0-or-later
# Re-create installd profile / data dirs immediately before pm install.
# A clean 32-bit image (or a mid-boot race) can drop them; installd then
# fails with create_app_data -1 / "Failed to prepare .../profiles/cur/0/<pkg>"
# (WeRead on KT5 2022, user diag).
ensure_installd_dirs() {
    mkdir -p $SYS/data/misc/profiles/cur/0 $SYS/data/misc/profiles/ref              $SYS/data/data $SYS/data/app $SYS/data/app-lib $SYS/data/dalvik-cache 2>/dev/null
    chown 1000:1000 $SYS/data/misc/profiles $SYS/data/misc/profiles/cur         $SYS/data/misc/profiles/cur/0 $SYS/data/misc/profiles/ref 2>/dev/null
    chmod 0771 $SYS/data/misc/profiles $SYS/data/misc/profiles/cur         $SYS/data/misc/profiles/cur/0 $SYS/data/misc/profiles/ref         $SYS/data/data $SYS/data/app 2>/dev/null
}

# Post-boot work: wait for sys.boot_completed=1, install $VD/apps/*.apk into the system (deleted once installed), then open the launcher.
# Users just copy APKs over USB into veradroid/apps/ on the Kindle.
# Clipboard: TrustManager's "device locked" defaults to 1 and is only recomputed when the keyguard reports a state change; we have no SystemUI keyguard,
# so ClipboardService returns an empty clipboard to every app. Report once on the keyguard's behalf (ITrustManager method 5, reportKeyguardShowingChanged);
# it recomputes to unlocked since there's no password and no keyguard shown. Called after boot, after a system_server soft restart and after screensaver thaw (repeat calls are harmless).
trust_unlock() {
    adb_sh 'service call trust 5' >/dev/null 2>&1
}
# The launcher (VeraHome) and IME (VeraIME) are system apps in the image; boot dexopt only gives them verify-profile (interpreter + JIT):
# the tile home screen's first draw takes 1.5-2.2 s (Voyage emulator). Compiled to speed, the same device takes 0.9-1.05 s, later rebuilds 1.3-1.8 s -> 0.8-0.9 s, 0.6-0.7 -> 0.35 s.
# One compile takes ~10 s (Voyage emulator dex2oat, 3 MB odex); after an image change (upgrade) boot dexopt resets it to verify-profile, so every boot we check
# the odex filter in dalvik-cache (reading the OAT header directly, no JVM) and, if it isn't speed, compile once at low priority 90 s after boot. Not while frozen / in screensaver.
home_aot() {
    for ap in VeraHome:com.veradroid.home VeraIME:com.veradroid.ime; do
        # 2-core devices: don't run dex2oat while WeRead or another app is in front, or right after the user touched the screen.
        # It used to stop only under memory pressure; measured: compiling the launcher 90 s after boot while reading in WeRead took 38-64 s,
        # and the foreground app, starved of CPU, hit a TIME_TICK ANR. Compile only when the user is idle / on the launcher.
        _fg=$(cat "$X/fg" 2>/dev/null)
        case "$_fg" in
            ''|com.veradroid.home) ;;
            *) t "aot: ${ap#*:} skipped (foreground $_fg)"; continue ;;
        esac
        if [ -f "$W/lastinput" ]; then
            _li=$(stat -c %Y "$W/lastinput" 2>/dev/null || echo 0)
            _nw=$(date +%s)
            if [ "$_li" -gt 0 ] && [ $((_nw - _li)) -lt 300 ]; then
                t "aot: ${ap#*:} skipped (user active)"; continue
            fi
        fi
        o=$SYS/data/dalvik-cache/arm/system@priv-app@${ap%%:*}@${ap%%:*}.apk@classes.dex
        [ -f "$o" ] || o=$SYS/data/dalvik-cache/arm/system@app@${ap%%:*}@${ap%%:*}.apk@classes.dex
        [ -f "$o" ] || continue
        f=$(dd if="$o" bs=4096 count=4 2>/dev/null | tr '\0' '\n' | sed -n '/^compiler-filter$/{n;p;q;}')
        case "$f" in speed|everything) continue ;; esac
        # Only one dex2oat at a time: if app precompilation (compile.sh) is running or another dex2oat is active, wait for it (PW4 emulator: colliding with WeRead's compile
        # while paging, compiling the launcher took 1205 s vs 9 s alone; on the 0.98 gate PW6's first boot the two also overlapped). Workers merely queued waiting for the foreground
        # app don't count as busy (it used to wait on compile.pid and get blocked for the full 30 min). Wait at most 30 min; don't compile while frozen / in screensaver. While compiling, write $W/aot.pid
        # so precompile workers hold off starting the next one.
        hw=0
        while pidof dex2oat >/dev/null 2>&1 || [ "$(sed -n 's/^state=//p' $X/ctl/compile.status 2>/dev/null)" = running ] || [ -f $W/frozen ] || [ -f $W/saver_frozen ]; do
            hw=$((hw + 1)); [ $hw -gt 180 ] && { t "aot: ${ap#*:} skipped (compiler busy for 30 min)"; return 0; }
            sleep 10
        done
        read -r ah _ < /proc/self/stat; echo "$ah" > $W/aot.pid
        a0=$(cut -d' ' -f1 /proc/uptime)
        adb_sh "cmd package compile -m speed -f ${ap#*:}" > $W/aot.out 2>&1 &
        ac=$!
        # User opened WeRead / another app mid-compile: stop dex2oat immediately so the foreground app doesn't ANR
        ( while kill -0 "$ac" 2>/dev/null; do
              _f=$(cat "$X/fg" 2>/dev/null)
              case "$_f" in
                  ''|com.veradroid.home) ;;
                  *) type compile_preempt >/dev/null 2>&1 && compile_preempt >/dev/null 2>&1
                     kill "$ac" 2>/dev/null; break ;;
              esac
              sleep 2
          done ) &
        _aotmon=$!
        # Same as app precompilation: dex2oat at nice 19 + idle IO, stopped under memory danger (compile.sh)
        type compile_babysit >/dev/null 2>&1 && compile_babysit $ac   # no package name: the launcher is already in front; passing it would be treated as "came to foreground" and stopped
        wait $ac; kill "$_aotmon" 2>/dev/null; rm -f $W/aot.pid
        r=$(tr -d '\r' < $W/aot.out | tail -n 1)
        t "aot: ${ap#*:} ${f:-?} -> speed: $r ($(awk -v a=$a0 -v b=$(cut -d' ' -f1 /proc/uptime) 'BEGIN{printf "%.0f", b-a}') s)"
    done
}
adb_sh() {
    # Refresh into a live container; never run host sh if vd_in fails (empty prefix).
    pref=$(vd_in) || return 1
    [ -n "$pref" ] || return 1
    # am / pm / settings are ART processes: stack limit follows the running image (vd_art_stack, changed in a subshell so the caller is unaffected),
    # and Kobo 4.1.15 lacks CONFIG_ADVISE_SYSCALLS, so libkobo_madvise.so must be preloaded or app_process segfaults.
    ( vd_art_stack
      $pref /system/bin/sh -c "export PATH=/system/bin:/system/xbin ANDROID_DATA=/data ANDROID_ROOT=/system LD_PRELOAD=/system/lib/libvdshim.so:/system/lib/libkobo_madvise.so; $*" )
}

# Whether a package is installed: read PackageManager's own packages.list (read the file on the host; no JVM for one lookup)
pkg_installed() { grep -q "^$1 " $SYS/data/system/packages.list 2>/dev/null; }

# ---- APKs in the apps folder that can't be installed (user diag: an incompletely downloaded APK retried on every boot, and the user never knew why) ----
apk_size() { wc -c < "$1" 2>/dev/null | tr -d ' '; }
# Pre-install check: return 0 and print the reason = this file certainly can't be installed
apk_precheck() {
    sz=$(apk_size "$1")
    [ "${sz:-0}" -ge 1024 ] 2>/dev/null || { L "The file is empty or too small (${sz:-0} bytes); the download or copy probably didn't finish. Please download it again and put it back." "文件是空的或太小（${sz:-0} 字节），多半是下载或拷贝没有完成。请重新下载后再放进来。"; echo; return 0; }
    case "$(dd if="$1" bs=4 count=1 2>/dev/null | hexdump -v -e '1/1 "%02x"')" in
        504b0304) return 1 ;;
    esac
    L "This isn't an APK (the file doesn't start in ZIP format; it may be a web page, an archive or another file renamed). Please download the .apk again from the app's website." "这不是 APK 安装包（文件开头不是 ZIP 格式，可能是网页、压缩包或别的文件改了名字）。请从应用官网重新下载 .apk 文件。"; echo
    return 0
}
# PackageManager failure code -> reason shown to the user
apk_fail_reason() { # $1 = pm output  $2 = apk (optional, to tell which kind of "bad format" it is)
    case "$1" in
    *INSTALL_FAILED_OLDER_SDK*) L "This version needs a newer Android; VeraDroid is Android 7.1. Please use an older version that supports Android 7." "这个版本要求更新的 Android，VeraDroid 是 Android 7.1。请换一个支持 Android 7 的旧版本。"; echo ;;
    *INSTALL_FAILED_NO_MATCHING_ABIS*|*INSTALL_FAILED_CPU_ABI_INCOMPATIBLE*) L "This package is 64-bit or x86 only; Kobo can only run 32-bit ARM (armeabi-v7a) apps." "这个安装包只有 64 位或 x86 版本，Kobo 只能运行 32 位 ARM（armeabi-v7a）的应用。"; echo ;;
    *INSTALL_FAILED_INSUFFICIENT_STORAGE*) L "Not enough Android storage. Delete some apps or books, remove .failed from the end of the file name and restart VeraDroid to try again." "Android 的存储空间不够。删掉一些应用或书后，把文件名末尾的 .failed 去掉，重启 VeraDroid 会再装一次。"; echo ;;
    *INSTALL_FAILED_UPDATE_INCOMPATIBLE*|*INSTALL_FAILED_INCONSISTENT_CERTIFICATES*|*INSTALL_FAILED_SHARED_USER_INCOMPATIBLE*)
        L "The same app is already installed with a different signature (different source). Uninstall the old one from the launcher first." "已经装着同一个应用，但签名不一样（来源不同）。先在桌面上卸载旧的再装。"; echo ;;
    *INSTALL_FAILED_DUPLICATE_PERMISSION*|*INSTALL_FAILED_CONFLICTING_PROVIDER*) L "Conflicts with another installed app (same permission or content provider name)." "和已经装着的另一个应用冲突（同名的权限或内容提供者）。"; echo ;;
    *INSTALL_FAILED_MISSING_SPLIT*|*INSTALL_FAILED_INVALID_APK*) L "This is one part of a split package (APKS / XAPK) and can't be installed alone. Please download the complete single APK." "这是拆分安装包（APKS / XAPK）里的一部分，单独装不上。请下载完整的单个 APK。"; echo ;;
    *INSTALL_FAILED_MISSING_SHARED_LIBRARY*) L "This app needs Google services or components the system doesn't have; it can't run in VeraDroid." "这个应用需要 Google 服务或系统里没有的组件，VeraDroid 里不能运行。"; echo ;;
    *INSTALL_PARSE_FAILED_NO_CERTIFICATES*|*INSTALL_PARSE_FAILED_CERTIFICATE_ENCODING*|*INSTALL_PARSE_FAILED_INCONSISTENT_CERTIFICATES*)
        L "The package is unsigned or its signature is damaged, most likely an incomplete file. Please download it again." "安装包没有签名或签名损坏，多半是文件不完整。请重新下载。"; echo ;;
    *INSTALL_PARSE_FAILED_*|*INSTALL_FAILED_INVALID_URI*)
        # A ZIP that didn't finish downloading (central directory at the end missing; PackageManager says "zipro: Invalid file") and split packages (ZIP containing only a few .apk) get separate messages
        if [ -n "$2" ] && [ -f "$2" ]; then
            if ! tail -c 65558 "$2" 2>/dev/null | hexdump -v -e '1/1 "%02x"' | grep -q 504b0506; then
                L "The package is incomplete (the end of the file is missing; the download or copy was probably interrupted). Please download it again and put it back." "安装包不完整（文件结尾缺了一截，多半是下载或拷贝中断了）。请重新下载后再放进来。"; echo; return 0
            fi
            if command -v unzip >/dev/null 2>&1; then
                l=$(unzip -l "$2" 2>/dev/null | awk '$1 ~ /^[0-9]+$/ && NF >= 4 { print $NF }')
                if ! printf '%s\n' "$l" | grep -qx 'AndroidManifest.xml' && printf '%s\n' "$l" | grep -q '\.apk$'; then
                    L "This is a split package (APKS / XAPK, containing several APKs); VeraDroid can only install a single APK. Please download the complete APK version." "这是拆分安装包（APKS / XAPK，里面装着几个 APK），VeraDroid 只能装单个 APK。请下载完整的 APK 版本。"; echo; return 0
                fi
            fi
        fi
        L "The package is damaged or in the wrong format; Android 7.1 can't read its manifest. Please download it again, or try an older version." "安装包已损坏或格式不对，Android 7.1 读不了它的清单文件。请重新下载，或换一个旧一点的版本。"; echo ;;
    *) echo "$(L "Install failed: " "安装失败：")$(printf '%s' "$1" | sed -n 's/.*Failure \[\([A-Z_]*\).*/\1/p' | head -n 1)$(L "." "。")" ;;
    esac
}
# Retry counter (incremented only when no verdict was obtained): kept in the system directory, not in the user-visible apps folder
apk_tries_key() { printf '%s:%s' "$(basename "$1")" "$(apk_size "$1")" | tr -c 'A-Za-z0-9._:\n-' '_'; }
apk_tries_inc() {
    k=$(apk_tries_key "$1"); n=$(awk -v k="$k" '$1 == k { print $2 }' $SYS/apk-tries 2>/dev/null | tail -n 1)
    n=$(( ${n:-0} + 1 ))
    { grep -v "^$k " $SYS/apk-tries 2>/dev/null; echo "$k $n"; } > $SYS/apk-tries.tmp && mv -f $SYS/apk-tries.tmp $SYS/apk-tries
    echo $n
}
apk_tries_clear() { k=$(apk_tries_key "$1"); [ -f $SYS/apk-tries ] && { grep -v "^$k " $SYS/apk-tries > $SYS/apk-tries.tmp; mv -f $SYS/apk-tries.tmp $SYS/apk-tries; }; }
# Can't install: rename to <file name>.failed (no more retries on every boot), write an explanation next to it, and post a notification in Android (VeraHome's HostService reads ctl/notice.*)
apk_failed() { # $1 = apk  $2 = reason (user-facing text)  $3 = raw pm output (may be empty)
    nm=$(basename "$1")
    apk_tries_clear "$1"
    mv -f "$1" "$1.failed" 2>/dev/null
    {
        echo "$(L "$nm was not installed." "$nm 没有装上。")"
        echo
        echo "$(L "Reason: " "原因：")$2"
        echo
        echo "$(L "This file has been renamed to $nm.failed; VeraDroid won't install it automatically again." "这个文件已经改名为 $nm.failed，VeraDroid 不会再自动安装它。")"
        echo "$(L "Put a working package in this folder instead; to try again, remove .failed from the end of the file name." "换一个能用的安装包放进这个文件夹即可；想再试一次，就把文件名末尾的 .failed 去掉。")"
        [ -n "$3" ] && { echo; echo "$(L "System returned: " "系统返回：")$(printf '%s' "$3" | tr '\r\n' '  ' | cut -c1-300)"; }
    } > "$1.failed.txt" 2>/dev/null
    t "after_boot: install FAILED, renamed to $nm.failed: $2"
    notice "$(L "App not installed: " "应用没有装上：")$nm" "$2"
}
# Show the user a notification in Android (VeraHome's HostService: one entry in the notification shade + a dialog on screen). First line is the title, the rest is the body.
notice() {
    [ -d $X/ctl ] || return 0
    n=$(date +%s)$$
    printf '%s\n%s\n' "$1" "$2" > $X/ctl/notice.$n.tmp && chmod 666 $X/ctl/notice.$n.tmp && mv -f $X/ctl/notice.$n.tmp $X/ctl/notice.$n
}

# Post-boot data self-check (added after the 2026-11-13 incident):
#  1. Kindle library: every file in the pre-boot list (container_start's docs_snapshot) and in the installer's pre-install list (veradroid/state/docs-manifest)
#     must still exist; if any are missing, log loudly (veradroid.log, kernel log, veradroid/DOCUMENTS-LOSS.log) and restore from the pre-install backup.
#  2. PackageManager deleted user 0's data (new "Destroying user" in uiderrors.txt): also log loudly.
boot_data_check() {
    docs_verify $W/docs.before "after boot, list taken before the container started"
    bm=$VD/state/docs-manifest
    if [ -f $bm ]; then
        docs_verify $bm "after the first boot of a new install, list taken by the installer" && t "documents: all $(wc -l < $bm | tr -d ' ') files of the pre-install list are present"
        mv -f $bm $bm.checked 2>/dev/null
    fi
    ue=$SYS/data/system/uiderrors.txt; n0=$(cat $W/uiderr.lines 2>/dev/null); n0=${n0:-0}
    if [ -f $ue ] && tail -n +$((n0 + 1)) $ue 2>/dev/null | grep -q 'Destroying user'; then
        m="!!! ANDROID USER DATA DESTROYED by PackageManager during this boot: $(tail -n +$((n0 + 1)) $ue | grep 'Destroying user' | head -n 1 | cut -c1-200)"
        t "$m"; echo "veradroid: $m" > /dev/kmsg 2>/dev/null; echo "[$(date '+%F %T')] $m" >> $VD/DOCUMENTS-LOSS.log 2>/dev/null
    fi
    return 0
}
after_boot() {
    # Re-assert binder before waiting — covers init races that hide the node.
    binder_repair 2>/dev/null || true
    local i=0 w=2 n t0 el P0
    MEDIA_STOPPED=
    t0=$(cut -d. -f1 /proc/uptime); P0=$(cat $W/pid 2>/dev/null)
    # First boot after an upgrade re-dexopts every app (the installer clears dalvik-cache): with a big app such as
    # WeRead that took 11 min on a 5.17 emulator. Giving up after 5 min skipped the whole after_boot for that session
    # (no $W/booted -> no background compile, no IME / .vdhome / time format fixes). Keep waiting up to 30 min:
    # every 2 s for the first 5 min, then every 10 s. The loop still ends at once when the container goes away.
    while :; do
        # Re-read live pid each iteration (container may have been restarted; shell $P goes stale).
        P=$(cat $W/pid 2>/dev/null)
        [ -n "$P" ] && kill -0 "$P" 2>/dev/null || return 0
        # Android was restarted while we waited: the new start has its own after_boot.
        [ -z "$P0" ] || [ "$P" = "$P0" ] || return 0
        # Do not run settings before boot_completed: every adb_sh is an nsenter+Android shell.
        [ "$(adb_sh 'getprop sys.boot_completed' 2>/dev/null | tr -d '\r\n')" = 1 ] && break
        # Kernel without seccomp (none of the 3.0 / 4.1 Kindles enable it): mediacodec / mediaextractor abort as soon as they enter minijail, and init restarts them every few seconds.
        # Must stop them during boot: on the Oasis 3 emulator these two loops ate both cores and system_server hadn't finished booting after 15 min. They're unusable on these devices anyway.
        if [ -z "$MEDIA_STOPPED" ] && ! grep -q '^Seccomp:' /proc/self/status 2>/dev/null &&
           [ -n "$(adb_sh 'getprop init.svc.mediacodec' 2>/dev/null | tr -d '\r\n')" ]; then
            adb_sh 'setprop ctl.stop mediacodec; setprop ctl.stop mediaextractor' >/dev/null 2>&1 && { MEDIA_STOPPED=1; t "no seccomp: stopped mediacodec / mediaextractor"; }
        fi
        el=$(( $(cut -d. -f1 /proc/uptime) - t0 ))
        [ $el -ge 1800 ] && { t "after_boot: boot not completed after ${el}s"; return 0; }
        [ $el -ge 300 ] && w=10
        # Progress every ~30 s (every ~60 s after 5 min) so long first boots are diagnosable in veradroid.log
        i=$((i + 1)); n=15; [ $w = 10 ] && n=6
        [ $((i % n)) -eq 0 ] && t "after_boot: still waiting for boot_completed (${el}s)"
        sleep $w
    done
    t "after_boot: boot completed"
    # A local request is consumed once Android confirms the package is gone.
    local rednote_request="$VD/state/remove-rednote.request" rednote_packages
    if [ -f "$rednote_request" ]; then
        adb_sh 'cmd package uninstall --user 0 com.xingin.xhs' >>"$LOG" 2>&1 || true
        if rednote_packages=$(adb_sh 'cmd package list packages --user 0 com.xingin.xhs' 2>>"$LOG") &&
           ! printf '%s\n' "$rednote_packages" | tr -d '\r' | grep -Fxq 'package:com.xingin.xhs'; then
            rm -f "$rednote_request"
            t "RedNote: removal verified for Android user 0"
        else
            t "RedNote: removal pending; package still present or query failed"
        fi
    fi
    rm -f $SYS/sysfont.try       # boot completed with the system font (container.sh's sysfont_prepare)
    boot_data_check
    cut -d. -f1 /proc/uptime > $W/booted     # compile.sh: background precompilation starts only one minute after boot completes (watchdog)
    # On some models/emulators epd never receives Android's first frame, and splash_end's FULL may land before the e-ink is ready;
    # force one more full-page GC16 after boot so we don't get stuck on the native Kindle screen / a black screen.
    epd_send FULL
    sleep 1
    # Everything below is a setting that stays in effect once written to Android's database (settings / pm disable).
    # Done once per version; a factory reset wipes data, the marker goes with it, and it's redone naturally.
    ABV="$(cat $SYS/version 2>/dev/null)-kobo2"; ABM=$SYS/data/.vd-afterboot
    AB_ONCE=
    [ -n "$ABV" ] && [ "$(cat $ABM 2>/dev/null)" = "$ABV" ] || AB_ONCE=1
    if [ -n "$AB_ONCE" ]; then
        # AOSP crash dialogs (e.g. a transient media provider restart) cover the e-ink UI.
        adb_sh 'settings put global hide_error_dialogs 1; settings put global show_first_crash_dialog 0; settings put global show_restart_in_crash_dialog 0' >/dev/null 2>&1
        # No setup wizard (Provision) in the system: without marking setup complete, the HOME key is ignored (user setup is in progress) and quick settings are restricted
        adb_sh 'settings put global device_provisioned 1; settings put secure user_setup_complete 1' >/dev/null 2>&1
        # Unneeded background service: the notification ranker stays resident at ~9-37 MB
        adb_sh 'pm disable-user --user 0 android.ext.services' >/dev/null 2>&1
        ep=$(pidof android.ext.services 2>/dev/null)
        [ -n "$ep" ] && kill $ep 2>/dev/null || true
        slim_after_boot
        # All animations off + "Always allow Wi-Fi scanning" off: on e-ink every animation frame is a refresh and a CPU wakeup;
        # this used to be done only on 512 MB models (lowmem), so animations stayed on on the 1 GB Libra Colour.
        adb_sh 'settings put global window_animation_scale 0; settings put global transition_animation_scale 0; settings put global animator_duration_scale 0; settings put global wifi_scan_always_enabled 0; settings put global captive_portal_detection_enabled 0; settings put global wifi_wakeup_enabled 0; settings put global wifi_networks_available_notification_on 0; settings put global network_recommendations_enabled 0' >/dev/null 2>&1
        # Unneeded background apps: print / provisioning / calendar / camera / gallery / backup / system screensaver, all disabled (saves memory and background wakeups)
        extra_dis=
        for p in com.android.printspooler com.android.managedprovisioning com.android.companiondevicesupport \
                 com.android.bookmarkprovider com.android.providers.calendar com.android.calendar \
                 com.android.sharedstoragebackup com.android.camera2 com.android.gallery3d \
                 com.android.dreams.basic com.android.dreams.phototable com.android.wallpaper.livepicker \
                 com.android.printservice.recommendation; do
            pkg_installed "$p" && extra_dis="$extra_dis $p"
        done
        [ -n "$extra_dis" ] && adb_sh 'for p in'"$extra_dis"'; do pm disable-user --user 0 $p >/dev/null 2>&1; done' >/dev/null 2>&1
        t "perf: zero anim + scan-always off, disabled${extra_dis:- none}"
        set -- $(heap_values); hg=$1; hs=$2   # same as heap_fix (memory.sh)
        adb_sh "setprop dalvik.vm.heapgrowthlimit $hg; setprop dalvik.vm.heapsize $hs" >/dev/null 2>&1 || true
    fi
    type perf_snapshot >/dev/null 2>&1 && perf_snapshot   # boot performance snapshot (including WeRead's AOT filter)
    lmk_tune          # runtime parameters, not persistent: must run every boot
    proc_limit_apply  # model file's PROC_LIMIT (memory.sh): also not persistent
    trust_unlock      # make the clipboard readable (see trust_unlock)
    # Pin VeraHome as the default launcher (after installing an app with its own "home" entry, the system asks the user to choose again). cmd goes over binder, no JVM, ~0.1 s.
    adb_sh 'cmd package set-home-activity com.veradroid.home/.HomeActivity' >/dev/null 2>&1
    chmod 777 $SYS/data/media $SYS/data/media/0 2>/dev/null   # init / vold reset them to 770; transfer and reader apps both need access
    # Download staging directory for store / transfer / online update: the host always pm installs from here.
    # It used to be missing or have the wrong owner, and tapping "Install" in the store reported "Cannot create download directory".
    # /data/media/0 is 0771 root:sdcard_rw on a clean image; VeraHome's uid is
    # not in that group, so it cannot even traverse into .upload. Fix the parent
    # too, or every transfer fails with "Permission denied".
    # Offline update folder (lib/localupdate.sh): created with a README at install so users know where offline packages go
    if [ ! -f $VD/update/README.txt ]; then
        mkdir -p $VD/update 2>/dev/null && { echo "VeraDroid for Kobo"; echo
            L "Put Android packages (.apk) you want installed automatically into the apps/ folder one level up;
VeraDroid installs them on startup and deletes the original packages." "可将需要自动安装的 Android 安装包（.apk）放入上级目录的 apps/ 文件夹，
启动 VeraDroid 后将自动安装并删除原安装包。"; echo; } > $VD/update/README.txt 2>/dev/null
    fi
    upload_dir_fix || t "after_boot: upload staging dir $SYS/data/media/0/.upload is not usable ($(ls -ldn $SYS/data/media/0/.upload 2>&1))"
    # Launcher theme / state directory .vdhome: after a system reinstall VeraHome's uid may change (measured on Scribe 2 emulator: u0_a4 -> u0_a2);
    # while the directory still belongs to the old uid, wallpaper / custom icons can't be written. Hand it to the current VeraHome on every boot.
    hu=$(awk '$1 == "com.veradroid.home" { print $2; exit }' $SYS/data/system/packages.list 2>/dev/null)
    # /sdcard/VeraDroid (wallpaper gallery, custom icons) is also a 0700 directory created by VeraHome and needs the same owner change: on the rc089 matrix kt6-5192, after a reinstall
    # VeraHome went from 10006 to 10001 while this directory still belonged to 10006; uploading a wallpaper from the web page reported "Not enough space: 0 MB left" and icons in VeraDroid/icons didn't apply.
    case "$hu" in ''|*[!0-9]*) ;; *) for hd in .vdhome VeraDroid; do [ -d $SYS/data/media/0/$hd ] && chown -R "$hu" $SYS/data/media/0/$hd 2>/dev/null; done ;; esac
    # Screensaver directory: the host's saver migration may have created it as root (0755), so the launcher writing .vd-cache gets Permission denied,
    # showing every image in settings as "unusable / conversion failed". Hand it to the current VeraHome and open write permission.
    sd=$SYS/data/media/0/Screensaver
    mkdir -p "$sd" 2>/dev/null
    case "$hu" in ''|*[!0-9]*) ;; *) chown "$hu" "$sd" 2>/dev/null ;; esac
    chmod 777 "$sd" 2>/dev/null
    [ -d "$sd/.vd-cache" ] && { case "$hu" in ''|*[!0-9]*) ;; *) chown -R "$hu" "$sd/.vd-cache" 2>/dev/null ;; esac; chmod 777 "$sd/.vd-cache" 2>/dev/null; }
    # The web page's Fonts upload writes /data/media/0/Fonts: this directory used to be root:root 0755,
    # the launcher app (regular uid) couldn't write it and the web page reported Permission denied. Hand it to the current VeraHome at boot.
    mkdir -p "$VD/fonts" 2>/dev/null
    chmod 755 "$VD/fonts" 2>/dev/null
    find "$VD/fonts" -type f -print0 2>/dev/null | xargs -0 chmod 644 2>/dev/null

    # WeRead and other readers keep downloads under /sdcard/Android/data and
    # /sdcard/WeRead.  The parents are often 0770 root:root after a clean
    # install, so the app's DownloadService never finishes.
    mkdir -p $SYS/data/media/0/Android/data $SYS/data/media/0/Android/obb \
             $SYS/data/media/0/WeRead $SYS/data/media/0/Download 2>/dev/null
    chmod 777 $SYS/data/media/0/Android $SYS/data/media/0/Android/data \
              $SYS/data/media/0/Android/obb $SYS/data/media/0/WeRead \
              $SYS/data/media/0/Download 2>/dev/null
    # Books pushed by the host are root:root 0600; KOReader runs as an app uid
    # and cannot read them. Make the book directory readable on every boot.
    mkdir -p $SYS/data/media/0/Books 2>/dev/null
    chmod 777 $SYS/data/media/0/Books 2>/dev/null
    find $SYS/data/media/0/Books -type f -print0 2>/dev/null | xargs -0 chmod 644 2>/dev/null   # one chmod, not a fork per book
    # installd creates per-app profile dirs here; a clean 32-bit image may not have
    # them, and then every new APK fails with create_app_data -1.
    ensure_installd_dirs
    # Install with interpret-only only (fast installs; transfer / store installing the 127 MB WeRead doesn't wait for dex2oat during install);
    # afterwards compile.sh compiles to speed in the background at low priority (F6). With APP_COMPILE=off keep the old behaviour:
    # PW6 (957 MB) compiles speed at install time; 512 MB models interpret-only. No compiling during boot (dex2oat during boot is unreliable on QEMU).
    mt=$(awk '/^MemTotal:/{print $2}' /proc/meminfo)
    if [ "${APP_COMPILE:-auto}" != off ]; then
        adb_sh 'setprop pm.dexopt.install interpret-only; setprop pm.dexopt.bg-dexopt interpret-only' >/dev/null 2>&1
    elif [ "${mt:-0}" -ge 700000 ]; then
        adb_sh 'setprop pm.dexopt.install speed; setprop pm.dexopt.bg-dexopt speed' >/dev/null 2>&1
    else
        adb_sh 'setprop pm.dexopt.install interpret-only; setprop pm.dexopt.bg-dexopt interpret-only' >/dev/null 2>&1
    fi
    # The bundled WebView (Chromium 52, reads /data/local/tmp/webview-command-line; only debug builds have this hook).
    # When the image has a null GLES2 (libGLESv2_vdnull, docs/webview-nogpu.md): no --disable-gpu -- WebView then builds no synchronous compositor
    # and page content stays blank forever; the GPU thread creates a context on the null GLES2 and pages are drawn by the CPU. Disable video codec probing that needs media services (no mediaserver;
    # probing throws and crashes WebView), and disable accelerated canvas / WebGL that draw into GPU textures (null GLES2 draws nothing; pages fall back to software themselves).
    # Older images without this library: keep the old --disable-gpu (at least it doesn't crash).
    mkdir -p $SYS/data/local/tmp
    if [ -f $SYS/rootfs/system/lib/libGLESv2_vdnull.so ]; then
        echo "webview --skip-gpu-data-loading --disable-accelerated-video-decode --disable-webrtc-hw-encoding --disable-webrtc-hw-decoding --disable-accelerated-2d-canvas --disable-webgl --disable-gpu-rasterization" > $SYS/data/local/tmp/webview-command-line
    else
        echo "webview --skip-gpu-data-loading --disable-gpu" > $SYS/data/local/tmp/webview-command-line
    fi
    chmod 644 $SYS/data/local/tmp/webview-command-line
    local d=$VD/apps f
    # Packages that can't be deleted after install (on KT6 / Scribe 5.17+ encrypted storage, rm of Chinese file names fails: user diag,
    # WeRead got reinstalled on every entry into Android and force-closed mid-reading): record name, size, mtime and skip them later
    APK_DONE=$SYS/data/.vd-apk-done
    apk_key() { printf '%s %s %s' "$(basename "$1")" "$(apk_size "$1")" "$(stat -c %Y "$1" 2>/dev/null)"; }
    apk_done_has() { [ -f "$APK_DONE" ] && grep -qxF "$(apk_key "$1")" "$APK_DONE"; }
    for f in "$d"/*.apk; do
        [ -f "$f" ] || continue
        if apk_done_has "$f"; then t "after_boot: $(basename "$f") was installed before (file could not be removed), skip"; continue; fi
        # Never replace the system VeraHome/VeraIME with a data-app copy on every boot:
        # that force-stops Home, changes its code path and can leave the UI frozen.
        case "$(basename "$f")" in
            VeraHome.apk)
                if pkg_installed com.veradroid.home; then
                    t "after_boot: VeraHome already system app, skip"; continue
                fi ;;
            VeraIME.apk)
                if pkg_installed com.veradroid.ime; then
                    t "after_boot: VeraIME already installed, skip"; continue
                fi ;;
        esac
        t "after_boot: install $(basename "$f") ($(apk_size "$f") bytes)"
        # The file isn't a package at all (empty file, web page, incomplete download): no need to start pm, tell the user directly
        if bad=$(apk_precheck "$f"); then
            apk_failed "$f" "$bad" ""
            continue
        fi
        # /data/local/tmp is writable in the container; pm must be able to read the file
        ensure_installd_dirs
        mkdir -p $SYS/data/local/tmp 2>/dev/null
        cp "$f" $SYS/data/local/tmp/vdinst.apk
        # Don't freeze Android during install (sleep.sh checks this marker on screensaver / sleep): frozen mid-dex2oat, PackageManager's
        # threads stay stuck after thaw and system_server gets killed by its own Watchdog (user diag: thawed after 4.5 h of screensaver, Android restarted)
        read -r mypid _ < /proc/self/stat; echo "$mypid" > $W/installing    # this process (after_boot is a background subshell; $$ is the long-gone parent)
        type compile_hold >/dev/null 2>&1 && compile_hold      # background compilation holds the PackageManager lock: step aside first (compile.sh)
        type vp_kvw >/dev/null 2>&1 && vp_kvw $X/ctl/apkinst.status state=installing "name=$(basename "$f")" "start=$(date +%s)" from=apps
        sz=$(apk_size "$f")
        r=$(adb_sh "cmd package install -r -d -g -S $sz < /data/local/tmp/vdinst.apk" 2>&1)
        case "$r" in *Success*) ;; *) r=$(adb_sh 'pm install -r -d -g /data/local/tmp/vdinst.apk' 2>&1) ;; esac
        type compile_release >/dev/null 2>&1 && compile_release
        rm -f $W/installing
        printf '%s\n' "$r" | tail -n 3 >> $LOG
        ist=error; printf '%s' "$r" | grep -q Success && ist=done
        type vp_kvw >/dev/null 2>&1 && vp_kvw $X/ctl/apkinst.status "state=$ist" "name=$(basename "$f")" "result=$(printf '%s' "$r" | tail -n 1)" from=apps
        if printf '%s' "$r" | grep -q Success; then
            AB_ONCE=1      # something was installed (maybe an IME): redo the IME settings below
            apk_tries_clear "$f"
            rm -f "$f" 2>/dev/null; [ -e "$f" ] && mv -f "$f" "$f.installed" 2>/dev/null
            if [ -e "$f" ]; then
                apk_key "$f" >> "$APK_DONE"; echo >> "$APK_DONE"
                t "after_boot: installed; could not remove the apk, recorded so it is not installed again"
            else
                t "after_boot: installed, apk removed"
            fi
        elif printf '%s' "$r" | grep -q 'Failure \['; then
            # PackageManager explicitly rejected this file: retrying every boot won't change that, so rename to stop retries and tell the user why
            apk_failed "$f" "$(apk_fail_reason "$r" "$f")" "$r"
        else
            # No verdict from PackageManager (stopped midway / back to Kindle / system restart): keep it for the next boot, at most 3 tries
            n=$(apk_tries_inc "$f")
            if [ "$n" -ge 3 ]; then
                apk_failed "$f" "$(L "Installation didn't complete in $n boots in a row (the system stopped during install). You can upload it again from the transfer web page." "连续 $n 次开机都没能装完（安装过程中系统停止了）。可以在传书网页里重新上传安装。")" "$r"
            else
                t "after_boot: install interrupted ($n/3), apk kept for the next boot"
            fi
        fi
        rm -f $SYS/data/local/tmp/vdinst.apk
    done
    # IME: set VeraIME as default once installed (it's a data app; after reinstall/upgrade the secure setting isn't restored automatically)
    if [ -n "$AB_ONCE" ] && pkg_installed com.veradroid.ime; then
        adb_sh 'settings put secure enabled_input_methods com.veradroid.ime/.VeraImeService' >/dev/null 2>&1
        adb_sh 'settings put secure default_input_method com.veradroid.ime/.VeraImeService' >/dev/null 2>&1
        t "after_boot: VeraIME enabled"
    fi
    [ -n "$AB_ONCE" ] && [ -n "$ABV" ] && echo "$ABV" > $ABM
    ( sleep 90; home_aot ) </dev/null >>$LOG 2>&1 &
    ( sleep 30; weread_boot_prefetch ) </dev/null >>$LOG 2>&1 &
    # Optional DNS: reapply settings.conf's DNS_MODE to netd after boot (DHCP resets it to automatic)
    dns_apply
    # 12 / 24-hour format follows Kindle (tz.sh; not written if unchanged)
    type time_format_apply >/dev/null 2>&1 && time_format_apply
    type tz_sync_live >/dev/null 2>&1 && tz_sync_live       # timezone guessed from the offset before boot: replace it once the exact name has been looked up in the background
    type saver_seed_defaults >/dev/null 2>&1 && saver_seed_defaults     # bundled default screensaver images (added to screensaver/ on upgrade)
    type saver_migrate_rotate >/dev/null 2>&1 && saver_migrate_rotate   # screensaver default changed to random (migrated once)
    # ANRs from the previous boot (/data/anr/) copied to logs/: the new watchdog copies them itself; this catches old ones from before the first upgrade
    type anr_collect >/dev/null 2>&1 && anr_collect 2>/dev/null || true
}

# Warm Linux page cache for WeRead's compact odex and core native libs after boot
# (only when MemAvailable >= 180 MB; low priority so UI stays responsive).
weread_boot_prefetch() {
    [ -f "$W/frozen" ] || [ -f "$W/saver_frozen" ] && return 0
    # The user is already in WeRead: don't read 29 MB of odex/databases now competing for eMMC; let it warm naturally
    case "$(cat "$X/fg" 2>/dev/null)" in com.tencent.weread*) return 0 ;; esac
    avail=$(awk '/^MemAvailable:/{printf "%d", $2/1024}' /proc/meminfo 2>/dev/null)
    [ "${avail:-0}" -ge 180 ] || return 0
    renice -n 19 -p $$ >/dev/null 2>&1 || true
    wdir=
    for d in "$SYS"/data/app/com.tencent.weread.eink-*; do
        [ -d "$d" ] && { wdir=$d; break; }
    done
    [ -n "$wdir" ] || return 0
    bytes=0
    odex="$wdir/oat/arm/base.odex"
    if [ -f "$odex" ]; then
        # Warm up to 24 MB of base.odex (entire speed-profile odex, or hot prefix of full speed odex)
        # without evicting active working set on 512 MB RAM.
        dd if="$odex" of=/dev/null bs=262144 count=96 >/dev/null 2>&1 || true
        sz=$(wc -c < "$odex" 2>/dev/null || echo 0)
        [ "$sz" -gt 25165824 ] && sz=25165824
        bytes=$((bytes + sz))
    fi
    # Bookshelf/book metadata lives in WeRead's own databases: warm the file headers and index pages so a bookshelf with hundreds of books opens much faster the first time
    # (check the foreground again before reading databases: stop immediately if the user is already in WeRead, don't compete with layout/segmentation for eMMC -- opening a book right after boot,
    #  the 29 MB read-ahead competed with :seg for IO and was part of that series of ANRs)
    case "$(cat "$X/fg" 2>/dev/null)" in com.tencent.weread*) return 0 ;; esac
    for f in "$SYS"/data/data/com.tencent.weread.eink/databases/*.db \
             "$SYS"/data/data/com.tencent.weread.eink/databases/*/*.db; do
        [ -f "$f" ] || continue
        dd if="$f" of=/dev/null bs=65536 count=32 >/dev/null 2>&1 || true
        bytes=$((bytes + 2097152))
    done
    for f in "$wdir"/lib/arm/libleveldb-android.so \
             "$wdir"/lib/arm/libmoai-sqlite.so \
             "$wdir"/lib/arm/libc++_shared.so; do
        [ -f "$f" ] || continue
        sz=$(wc -c < "$f" 2>/dev/null || echo 0)
        dd if="$f" of=/dev/null bs=262144 >/dev/null 2>&1 || true
        bytes=$((bytes + sz))
    done
    [ "$bytes" -gt 0 ] && t "prefetch: warmed WeRead page cache ($((bytes / 1048576)) MB)"
    return 0
}

# Low-memory models (< 700 MB: PW5 / KT5 / KT6 / older): ActivityManager picks lmkd kill thresholds by "memory + screen size",
# and the Kindle's large screen put it in the large-phone tier: even the foreground app is killed when file cache drops below 72 MB. On 512 MB Kindles WeRead (e-ink edition)
# was killed every 12 s and restarted endlessly (measured on KT5 emulator). After boot, vdlmk lowers the thresholds (unit: pages = 4 KB):
# foreground 8 MB, visible 12 MB, perceptible 16 MB, backup 20 MB, cached 24-32 MB.
# 1 GB models set LMK_MINFREE in their model file (Libra Colour: 24-96 MB, see models/libracolour.conf);
# without it they keep Android's stock table. LMK_MINFREE=stock also keeps the stock table.
lmk_targets() {
    case "${LMK_MINFREE:-}" in
        stock|off|0) return 1 ;;
        '')
            mt=$(awk '/^MemTotal:/{print $2}' /proc/meminfo)
            [ -n "$mt" ] && [ "$mt" -lt 700000 ] || return 1
            echo "2048:0 3072:100 4096:200 5120:300 6144:900 8192:906" ;;
        *)
            lt_n=0
            for lt_p in $LMK_MINFREE; do
                case "$lt_p" in *[!0-9:-]*|:*|*:|*:*:*) return 1 ;; *:*) ;; *) return 1 ;; esac
                lt_n=$((lt_n + 1))
            done
            [ $lt_n -ge 1 ] && [ $lt_n -le 6 ] || return 1
            echo "$LMK_MINFREE" ;;
    esac
}
lmk_tune() {
    lt_t=$(lmk_targets) || return 0
    lmk_kernel_tune 2>/dev/null || true
    [ -x "$VD/bin/vdlmk" ] || { t "lmk: vdlmk missing"; return 0; }
    s=/proc/$P/root/dev/socket/lmkd
    i=0; while [ ! -S "$s" ] && [ $i -lt 30 ]; do sleep 1; i=$((i + 1)); done
    if [ -S "$s" ]; then
        "$VD/bin/vdlmk" "$s" $lt_t >>$LOG 2>&1             && t "lmk: lmkd thresholds set ($lt_t)" || t "lmk: vdlmk failed"
    else
        t "lmk: lmkd socket missing, kernel minfree only"
    fi
}
