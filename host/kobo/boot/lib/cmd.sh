# SPDX-License-Identifier: GPL-3.0-or-later
# Host command listener ($X/ctl/cmd) for VeraDroid on Kobo.

numeric() { case "$1" in ''|*[!0-9]*) return 1 ;; esac; }
[ -f "$VD/boot/lib/appprof.sh" ] && . "$VD/boot/lib/appprof.sh"

fwd_off() { rm -f "$W/fwd.id"; }
fwd_on() {
    upload_dir_fix 2>/dev/null || true
    # Shared host network (wlan0) has no firewall blocking LAN ports on Kobo
    echo "host:$1" > "$W/fwd.id"
    t "fwd: port $1 reachable directly on $(kobo_wifi_ip):$1 (hostnet)"
}

rotate_apply() {
    rnew=$(rot_deg); rold=$(cat "$W/rotate" 2>/dev/null)
    if [ -z "$rold" ]; then
        # No rotation record (the display layer just restarted): as long as display and input are both running, re-align to the current setting,
        # so we never end up with "screen rotated but touch / page keys not", where picture and input don't match.
        if [ -f "$W/rotate.live" ] && alive "$W/input.pid" && alive "$W/epd.pid"; then
            gestures_write
            epd_send ROT "$rnew"
            echo "$rnew" > "$W/rotate"
            t "rotate -> $rnew (live, no previous state)"
        fi
        return 0
    fi
    [ "$rnew" = "$rold" ] && return 0
    if [ $((rnew % 180)) = $((rold % 180)) ] && [ -f "$W/rotate.live" ] && alive "$W/input.pid" && alive "$W/epd.pid"; then
        gestures_write
        epd_send ROT "$rnew"
        echo "$rnew" > "$W/rotate"
        t "rotate $rold -> $rnew (live)"
    else
        t "rotate $rold -> $rnew: restarting Android"
        do_restart
    fi
}

_subpid() {
    _sp=
    [ -r /proc/self/stat ] && read -r _sp _ < /proc/self/stat 2>/dev/null || true
    echo "${_sp:-$$}"
}

wifi_list() {
    # When supplicant has died the list only has the config file entries; bring it up first (fast: returns at once if the socket exists)
    kobo_wifi_up >/dev/null 2>&1 || true
    _tp="$X/ctl/wifi.list.tmp.$(_subpid)"
    cur=$(kobo_wifi_current)
    cur_hex=
    [ -n "$cur" ] && cur_hex=$(printf '%s' "$cur" | hexdump -v -e '1/1 "%02x"')
    kobo_wifi_saved | while IFS= read -r n; do
        n_hex=$(kobo_ssid_hex "$n")
        if [ -n "$cur_hex" ] && [ "$n_hex" = "$cur_hex" ]; then printf '*%s\n' "$n"; else printf ' %s\n' "$n"; fi
    done > "$_tp"
    chmod 644 "$_tp" 2>/dev/null
    mv -f "$_tp" "$X/ctl/wifi.list"
}

wifi_result() {
    _tp="$X/ctl/wifi.result.tmp.$(_subpid)"
    printf '%s\n' "$@" > "$_tp" && chmod 644 "$_tp" 2>/dev/null && mv -f "$_tp" "$X/ctl/wifi.result"
}

wifi_scan() {
    _tp="$X/ctl/wifi.scan.tmp.$(_subpid)"
    _mp="$X/ctl/wifi.scan.meta.tmp.$(_subpid)"
    if ! wifi_lock scan 40; then
        t "wifi: scan busy (connect in progress)"
        # Also tell the UI right away: write an empty result + meta so it doesn't wait for the timeout
        : > "$_tp"
        printf 'state=busy\ncount=0\ntime=%s\n' "$(date +%s)" > "$_mp"
        chmod 644 "$_tp" "$_mp" 2>/dev/null
        mv -f "$_mp" "$X/ctl/wifi.scan.meta"
        mv -f "$_tp" "$X/ctl/wifi.scan"
        return 1
    fi
    printf 'state=scanning\ncount=0\ntime=%s\n' "$(date +%s)" > "$_mp"
    chmod 644 "$_mp" 2>/dev/null
    mv -f "$_mp" "$X/ctl/wifi.scan.meta"
    if kobo_wifi_scan > "$_tp" 2>/dev/null; then _st=ok; else _st=noap; fi
    _n=$(awk 'NF { c++ } END { print c + 0 }' "$_tp" 2>/dev/null)
    if [ "${_n:-0}" -gt 0 ]; then _st=ok
    elif ! kobo_wifi_up >/dev/null 2>&1; then _st=nosupp
    fi
    t "wifi: scan result state=$_st count=${_n:-0}"
    printf 'state=%s\ncount=%s\ntime=%s\n' "$_st" "${_n:-0}" "$(date +%s)" > "$_mp"
    chmod 644 "$_tp" 2>/dev/null; chmod 644 "$_mp" 2>/dev/null
    mv -f "$_mp" "$X/ctl/wifi.scan.meta"
    mv -f "$_tp" "$X/ctl/wifi.scan"
    wifi_unlock
    return 0
}

wifi_connect_finish() { # $1 = essid hex, $2 = error (empty = success)
    if [ -z "$2" ]; then
        # An IP is not internet: if even the gateway is unreachable, don't report "connected", or the UI shows connected while nothing opens
        if type wifi_net_ok >/dev/null 2>&1 && ! wifi_net_ok; then
            t "wifi: $1 has an address but the gateway is unreachable, renewing once"
            kobo_wifi_dhcp >/dev/null 2>&1 || true
        fi
        if type wifi_net_ok >/dev/null 2>&1 && ! wifi_net_ok; then
            t "wifi: connect done err=nogw (address $(kobo_wifi_ip), no gateway)"
            wifi_result ok=0 "error=nogw" "essid=$1"
            wifi_state_write state=offline "err=nogw"
            wifi_list; status_write; wifi_unlock
            return 0
        fi
        hostnet_write 2>/dev/null || true
        type dns_apply >/dev/null 2>&1 && dns_apply 2>/dev/null || true
        wifi_result ok=1 "essid=$1"
        wifi_state_write state=online ssid="$(kobo_wifi_current)" ip="$(kobo_wifi_ip)"
    else
        wifi_result ok=0 "error=$2" "essid=$1"
        wifi_state_write state=offline "err=$2"
    fi
    t "wifi: connect done err=${2:-ok} after $(( $(date +%s) - ${WIFI_CONNECT_T0:-$(date +%s)} ))s"
    wifi_list; status_write
    wifi_unlock
}

wifi_connect() {
    rm -f "$X/ctl/wifi.result" 2>/dev/null || true
    hex=$1
    case "$hex" in ''|*[!0-9a-f]*) wifi_result ok=0 "error=bad name"; return 1 ;; esac
    dev=$(kobo_wifi_if)
    if ! wifi_lock connect 45; then
        t "wifi: connect busy"
        wifi_result ok=0 "error=busy" "essid=$hex"
        return 1
    fi
    WIFI_CONNECT_T0=$(date +%s)
    want=$(wifi_hex2str "$hex")
    psk=
    if [ -f "$W/wifi.psk" ]; then
        read -r phn php < "$W/wifi.psk" 2>/dev/null || true
        rm -f "$W/wifi.psk"
        if [ "$phn" = "$hex" ] && [ -n "$php" ]; then
            psk=$(wifi_hex2str "$php")
        fi
    fi

    # 1) supplicant / interface ready (often dead after wake-up)
    if ! kobo_wifi_up; then
        if [ ! -d "/sys/class/net/$dev" ]; then
            t "wifi: $dev missing before connect, WMT power on"
            type wifi_interface_recover >/dev/null 2>&1 && wifi_interface_recover
        else
            t "wifi: supplicant not ready before connect, hard recover"
            type wifi_hard_recover >/dev/null 2>&1 && wifi_hard_recover
        fi
        if ! kobo_wifi_up; then
            # Interface exists but supplicant won't start: do one radio cycle first (modules untouched), then retry
            t "wifi: supplicant not up, radio cycle then retry"
            type wifi_radio_cycle >/dev/null 2>&1 && wifi_radio_cycle
        fi
        if ! kobo_wifi_up; then
            type wifi_diag >/dev/null 2>&1 && wifi_diag "connect $want: no supplicant"
            wifi_connect_finish "$hex" nodev; return 1
        fi
    fi

    # 2) First make sure this SSID is really nearby: if not, report notfound at once,
    #    no waiting it out and certainly no module stack reload (that would kill Wi-Fi that was working fine)
    if ! kobo_wifi_ssid_near "$want"; then
        t "wifi: $want not in range, giving up early"
        wifi_connect_finish "$hex" notfound; return 0
    fi

    # 3) Select / create the network
    if [ -n "$psk" ]; then
        kobo_wifi_connect_new "$want" "$psk" || { wifi_connect_finish "$hex" create; return 0; }
    else
        kobo_wifi_select "$want" || kobo_wifi_connect_new "$want" "" || { wifi_connect_finish "$hex" create; return 0; }
    fi
    WIFI_LOG_MARK=$(wc -l < /var/log/messages 2>/dev/null || echo 0)
    r=$(kobo_wifi_wait_assoc 8)
    t "wifi: connect $want assoc=$r"

    if [ "$r" = auth ]; then wifi_connect_finish "$hex" auth; return 0; fi
    if [ "$r" != completed ]; then
        # Only do one hard recovery while the SSID is still nearby (restart supplicant only, modules untouched)
        if ! kobo_wifi_ssid_near "$want"; then
            t "wifi: $want disappeared after assoc timeout"
            wifi_connect_finish "$hex" notfound; return 0
        fi
        type wifi_diag >/dev/null 2>&1 && wifi_diag "connect $want: assoc failed ($r)"
        type wifi_hard_recover >/dev/null 2>&1 && wifi_hard_recover
        if [ -n "$psk" ]; then kobo_wifi_connect_new "$want" "$psk" || kobo_wifi_select "$want" || true
        else kobo_wifi_select "$want" || kobo_wifi_connect_new "$want" "" || true
        fi
        WIFI_LOG_MARK=$(wc -l < /var/log/messages 2>/dev/null || echo 0)
        r=$(kobo_wifi_wait_assoc 6)
        t "wifi: connect $want retry assoc=$r"
    fi
    if [ "$r" = auth ]; then wifi_connect_finish "$hex" auth; return 0; fi
    if [ "$r" != completed ]; then
        # Last safe recovery: clean radio cycle + supplicant restart (no module reload)
        t "wifi: connect $want: assoc still $r, clean radio cycle then last try"
        type wifi_diag >/dev/null 2>&1 && wifi_diag "connect $want: radio cycle (assoc=$r)"
        if type wifi_full_recover >/dev/null 2>&1 && wifi_full_recover; then
            if [ -n "$psk" ]; then kobo_wifi_connect_new "$want" "$psk" || kobo_wifi_select "$want" || true
            else kobo_wifi_select "$want" || kobo_wifi_connect_new "$want" "" || true
            fi
            WIFI_LOG_MARK=$(wc -l < /var/log/messages 2>/dev/null || echo 0)
            r=$(kobo_wifi_wait_assoc 10)
            t "wifi: connect $want final assoc=$r"
        fi
    fi
    if [ "$r" = auth ]; then wifi_connect_finish "$hex" auth; return 0; fi
    if [ "$r" != completed ]; then
        type wifi_diag >/dev/null 2>&1 && wifi_diag "connect $want: final (assoc=$r)"
        wifi_connect_finish "$hex" timeout; return 0
    fi

    # 3) Associated: get a fresh address (after switching networks the old lease must be released; this step was missing entirely before)
    dh=$(kobo_wifi_dhcp)
    if [ "$dh" != ok ] || [ -z "$(kobo_wifi_ip)" ]; then
        # Once more: some routers don't answer the first DHCP request
        /sbin/dhcpcd -k "$dev" >/dev/null 2>&1 || true
        sleep 1
        dh=$(kobo_wifi_dhcp)
    fi
    if [ "$dh" != ok ] || [ -z "$(kobo_wifi_ip)" ]; then
        type wifi_diag >/dev/null 2>&1 && wifi_diag "connect $want: no DHCP address"
        wifi_connect_finish "$hex" noip; return 0
    fi
    if ! wifi_route_ok; then
        # Just wait for the DHCP client to install the route; no full retry (a retry pokes dhcpcd again and once hung for minutes)
        _i=0; while [ "$_i" -lt 6 ] && ! wifi_route_ok; do sleep 1; _i=$((_i + 1)); done
    fi
    if ! wifi_route_ok; then
        type wifi_diag >/dev/null 2>&1 && wifi_diag "connect $want: no default route"
        wifi_connect_finish "$hex" noip; return 0
    fi
    wifi_connect_finish "$hex" ""
    return 0
}

opt_run() {
    r=$X/ctl/optimize.result
    b=$(awk '/^MemAvailable:/{print int($2/1024)}' /proc/meminfo)
    sync
    echo 1 > /proc/sys/vm/drop_caches 2>/dev/null || true
    [ -w /proc/sys/vm/compact_memory ] && echo 1 > /proc/sys/vm/compact_memory 2>/dev/null || true
    a=$(awk '/^MemAvailable:/{print int($2/1024)}' /proc/meminfo)
    zo=; zc=
    if [ -r /sys/block/zram0/mm_stat ]; then
        set -- $(cat /sys/block/zram0/mm_stat)
        zo=$(( ${1:-0} / 1048576 )); zc=$(( ${2:-0} / 1048576 ))
    fi
    cp=0; [ -s "$W/compile.queue" ] && cp=$(wc -l < "$W/compile.queue" | tr -d ' ')
    ck=0
    if [ "$cp" -gt 0 ] && kobo_is_charging && type compile_kick >/dev/null 2>&1; then compile_kick; ck=1; fi
    { echo "before=$b"; echo "after=$a"; echo "zram_orig_mb=$zo"; echo "zram_compr_mb=$zc"
      echo "compile_pending=$cp"; echo "compile_kicked=$ck"; } > "$r.tmp" && chmod 644 "$r.tmp" 2>/dev/null && mv -f "$r.tmp" "$r"
    t "optimize: MemAvailable $b -> $a MB, zram ${zo:-?}/${zc:-?} MB"
}

cmd_listen() {
    mkdir -p "$X/ctl"
    cmdfifo=$X/ctl/cmd
    i=0
    while [ ! -p "$cmdfifo" ] && [ $i -lt 20 ]; do
        rm -f "$cmdfifo"; mkfifo "$cmdfifo" 2>/dev/null || true; i=$((i + 1))
        [ -p "$cmdfifo" ] || usleep 100000
    done
    [ -p "$cmdfifo" ] || { t "cmd: cannot create $cmdfifo"; return 1; }
    chmod 666 "$cmdfifo"
    exec 3<>"$cmdfifo"
    while :; do
        read -r c a <&3 || { usleep 300000; continue; }
        case "$c" in
            stop|restart|reboot|poweroff|exit) t "cmd: $c ${a:-}" ;;
        esac
        case "$c" in
        exit)    do_exit ;;
        stop)    do_stop ;;
        restart) do_restart ;;
        reboot)  do_reboot ;;
        poweroff) do_poweroff ;;
        sleep)   [ -p "$W/power.fifo" ] && ( echo sleep > "$W/power.fifo" ) & ;;
        diag)    ( diag_save; touch "$X/ctl/diag.done"; chmod 644 "$X/ctl/diag.done" 2>/dev/null ) & ;;
        clear)   epd_send FULL ;;
        # When HostService is killed by LMK / frozen, nobody consumes ctl/act.*: gestures fall back to system keys / launching the panel directly.
        home)    ( adb_sh 'input keyevent KEYCODE_HOME' ) </dev/null >>"$LOG" 2>&1 & ;;
        back)    ( adb_sh 'input keyevent KEYCODE_BACK' ) </dev/null >>"$LOG" 2>&1 & ;;
        panel)   ( adb_sh 'am start -n com.veradroid.home/.PanelActivity' ) </dev/null >>"$LOG" 2>&1 & ;;
        screenshot)
            mkdir -p "$SYS/data/media/0/Screenshots"
            sf="$SYS/data/media/0/Screenshots/screen-$(date +%Y%m%d-%H%M%S).png"
            epd_send SHOT "$sf" && t "screenshot saved: $sf" ;;
        fg)      type appprof_fg >/dev/null 2>&1 && appprof_fg "$a"
                 type bgnice_tick >/dev/null 2>&1 && ( sleep 2; bgnice_tick ) </dev/null >>"$LOG" 2>&1 & ;;
        appset)  type appprof_set >/dev/null 2>&1 && appprof_set "$a" ;;
        appdisp)
            if [ "$a" = home ] && type appprof_fg >/dev/null 2>&1; then appprof_fg home; continue; fi
            apkg=${a%%|*}; aspec=${a#*|}
            rm -f "$SYS/settings.app"
            if [ "$apkg" != home ] && [ -n "$aspec" ] && [ "$aspec" != "$a" ]; then
                printf '%s\n' "$aspec" | tr ';' '\n' | grep -E '^KFB_(CONTRAST|DITHER|FLASH|INVERT|LIGHTF|DARKEN|MODE|SETTLE|HOLD|SMOOTH|PACE|CLEAN|REAGL_MIN|SCROLLDU|IMG|SCROLLDELAY|SCROLLSTYLE|GCN|NEWWIN|MONO|MAXDEFER|FLIPINPUT|ECLIPSE|DARKCRUSH|HEAVY_FLASH|IMG_DITHER|ANIM_MODE|ANIM_DIR|ANIM_STEPS|ANIM_MIN)=[0-9.]{1,6}$' > "$SYS/settings.app.tmp"
                [ -s "$SYS/settings.app.tmp" ] && mv -f "$SYS/settings.app.tmp" "$SYS/settings.app" || rm -f "$SYS/settings.app.tmp"
            fi
            settings_load 2>/dev/null || true
            settings_publish
            epd_send SET "$KFB_CONTRAST" "$KFB_DITHER" "$KFB_FLASH" "$KFB_INVERT" "$KFB_MODE" "$KFB_SETTLE" "${KFB_LIGHTF:-0}" "${KFB_DARKEN:-0}"
            epd_send HOLD "${KFB_HOLD:-70}"
            epd_send_scroll
            echo "$apkg" > "$W/appprof.pkg" ;;
        status)  status_write ;;
        bt)      type bt_cmd >/dev/null 2>&1 && bt_cmd "$a" ;;   # bt map/swap/bridge, scan/list/bond/connect/disconnect/unbond/enable/disable (bt.sh checks the arguments)
        apply)   settings_apply ;;
        rotate)
            case "$a" in 0|90|180|270)
                touch "$SYS/settings.conf"
                grep -v "^KFB_ROTATE=" "$SYS/settings.conf" > "$SYS/settings.conf.tmp" 2>/dev/null || true
                echo "KFB_ROTATE=$a" >> "$SYS/settings.conf.tmp"; mv -f "$SYS/settings.conf.tmp" "$SYS/settings.conf"
                settings_load; settings_publish; rotate_apply ;;
            esac ;;
        autorot)
            case "$a" in 0|90|180|270)
                touch "$SYS/settings.conf"
                grep -v "^KFB_ROTATE=" "$SYS/settings.conf" > "$SYS/settings.conf.tmp" 2>/dev/null || true
                echo "KFB_ROTATE=$a" >> "$SYS/settings.conf.tmp"; mv -f "$SYS/settings.conf.tmp" "$SYS/settings.conf"
                echo "$a" > "$W/rotate"
                settings_load; settings_publish; gestures_write ;;
            esac ;;
        invert)
            cur=$(sed -n 's/^KFB_INVERT=//p' "$X/settings" 2>/dev/null); [ "$cur" = 1 ] && n=0 || n=1
            echo "KFB_INVERT=$n" > "$X/ctl/settings.new"; settings_apply ;;
        light)   numeric "$a" && kobo_light_set "$a" && status_write ;;
        warmth)  numeric "$a" && kobo_warmth_set "$a" && status_write ;;
        sleeptime)
            if numeric "$a"; then
                touch "$SYS/settings.conf"
                grep -v "^SLEEP_TIMEOUT=" "$SYS/settings.conf" > "$SYS/settings.conf.tmp" 2>/dev/null || true
                echo "SLEEP_TIMEOUT=$a" >> "$SYS/settings.conf.tmp"; mv -f "$SYS/settings.conf.tmp" "$SYS/settings.conf"
                SLEEP_TIMEOUT=$a; status_write
            fi ;;
        fwd)     numeric "$a" && fwd_on "$a" ;;
        fwdoff)  fwd_off ;;
        appdirs)
            case "$a" in ''|*[!A-Za-z0-9._]*) ;; *)
                mkdir -p "$SYS/data/media/0/WeRead" "$SYS/data/media/0/Download" "$SYS/data/media/0/Android/data/$a" 2>/dev/null
                chmod 777 "$SYS/data/media/0" "$SYS/data/media/0/WeRead" "$SYS/data/media/0/Download" "$SYS/data/media/0/Android/data/$a" 2>/dev/null ;;
            esac ;;
        uninstallapp)
            case "$a" in ''|*[!A-Za-z0-9._]*) ;; *)
                rm -f "$X/ctl/uninst.$a" "$X/ctl/uninst.$a.tmp" 2>/dev/null || true
                ( type compile_hold >/dev/null 2>&1 && compile_hold
                  r=$(adb_sh "cmd package uninstall --user 0 $a" 2>&1 | tr '\n' ' ')
                  type compile_release >/dev/null 2>&1 && compile_release
                  printf '%s\n' "$r" > "$X/ctl/uninst.$a.tmp" && chmod 644 "$X/ctl/uninst.$a.tmp" 2>/dev/null
                  mv -f "$X/ctl/uninst.$a.tmp" "$X/ctl/uninst.$a" ) & ;;
            esac ;;
        install)
            case "$a" in
              /data/local/tmp/*|/data/media/0/.upload/*|/data/data/com.veradroid.home/files/upload/*) ipath=$a ;;
              ''|*[!A-Za-z0-9._]*) ipath= ;;
              *) ipath=/data/media/0/.upload/$a ;;
            esac
            case "$ipath" in *[!A-Za-z0-9._/-]*|*..*) ipath= ;; esac
            if [ -n "$ipath" ]; then
                iname=${ipath##*/}
                rm -f "$X/ctl/inst.$iname" "$X/ctl/inst.$iname.tmp" 2>/dev/null || true
                ( upload_dir_fix 2>/dev/null; chmod 777 "$SYS/data/local/tmp" 2>/dev/null
                  type compile_hold >/dev/null 2>&1 && compile_hold
                  sz=$(stat -c%s "$SYS$ipath" 2>/dev/null)
                  read -r ipid _ < /proc/self/stat; alive "$W/installing" || echo "$ipid" > "$W/installing"
                  r=$(adb_sh "cmd package install -r -d -g -S $sz < $ipath" 2>&1 | tr '\n' ' ')
                  [ "$(cat "$W/installing" 2>/dev/null)" = "$ipid" ] && rm -f "$W/installing"
                  adb_sh 'cmd package set-home-activity com.veradroid.home/.HomeActivity' >/dev/null 2>&1 || true
                  printf '%s\n' "$r" > "$X/ctl/inst.$iname.tmp" && chmod 644 "$X/ctl/inst.$iname.tmp" 2>/dev/null
                  mv -f "$X/ctl/inst.$iname.tmp" "$X/ctl/inst.$iname"
                  type compile_release >/dev/null 2>&1 && compile_release
                  case "$r" in *Success*) type compile_watch >/dev/null 2>&1 && compile_watch ;; esac ) &
            fi ;;
        saver)   type saver_cmd >/dev/null 2>&1 && saver_cmd "$a" ;;
        storage)
            type st_cmd >/dev/null 2>&1 && case "$a" in
                info) ( st_cmd info ) & ;;
                "resize "*) sa=${a#resize }; st_num "$sa" && ( st_cmd resize "$sa" ) & ;;
                "auto on"|"auto off") st_cmd auto "${a#auto }" ;;
            esac ;;
        wa)      type wa_request >/dev/null 2>&1 && wa_request "$a" ;;
        compile) type compile_cmd >/dev/null 2>&1 && compile_cmd "$a" ;;
        wrmaint) ( wrmaint_cmd "$a" ) </dev/null >>"$LOG" 2>&1 & ;;
        optimize) ( opt_run ) & ;;
        poke)    touch "$W/lastinput" "$X/lasttouch" 2>/dev/null || true; chmod 644 "$X/lasttouch" 2>/dev/null || true ;;
        wifi)
            case "$a" in
                0|1) (
                       if [ "$a" = 0 ]; then
                           touch "$SYS/wifi.off" 2>/dev/null
                           kobo_wifi_set 0
                           status_write
                           exit 0
                       fi
                       rm -f "$SYS/wifi.off" 2>/dev/null
                       status_write
                       # Only interface up + supplicant + DHCP, then one auto network select;
                       # no WMT radio cycle: while Android is awake it deadlocks netd.
                       kobo_wifi_set 1
                       if ! wifi_net_ok; then
                           type wifi_autoconnect >/dev/null 2>&1 && wifi_autoconnect
                       fi
                       hostnet_write 2>/dev/null || true
                       dns_apply 2>/dev/null || true
                       status_write ) </dev/null >>"$LOG" 2>&1 & ;;
                *)   status_write ;;
            esac ;;
        wifilist) ( wifi_list ) & ;;
        wifiscan) ( wifi_scan ) & ;;
        wifiopen) ( wifi_prepare_scan; wifi_scan; [ -z "$(kobo_wifi_ip)" ] && wifi_autoconnect ) </dev/null >>"$LOG" 2>&1 & ;;
        wififorget) ( wifi_forget "$a" ) </dev/null >>"$LOG" 2>&1 & ;;
        wificonnect) ( wifi_connect "$a" ) & ;;
        dns)
            case "$a" in
                auto|aliyun|tencent|google)
                    touch "$SYS/settings.conf"
                    grep -v "^DNS_MODE=" "$SYS/settings.conf" > "$SYS/settings.conf.tmp" 2>/dev/null || true
                    echo "DNS_MODE=$a" >> "$SYS/settings.conf.tmp"; mv -f "$SYS/settings.conf.tmp" "$SYS/settings.conf"
                    settings_load; settings_publish; dns_apply ;;
            esac ;;
        esac
    done
}

wrmaint_status() {
    _ma=$(awk '/^MemAvailable:/{printf "%.1f MB", $2/1024}' /proc/meminfo 2>/dev/null)
    _zr=$(awk '{printf "%.1f MB", $1/1024/1024}' /sys/block/zram0/compr_data_size 2>/dev/null)
    _cf=$(awk '{printf "%d MHz", $1/1000}' /sys/devices/system/cpu/cpu0/cpufreq/scaling_max_freq 2>/dev/null)
    _odex=$(ls -lh "$SYS"/data/app/com.tencent.weread.eink-*/oat/arm/base.odex 2>/dev/null | awk 'NR==1{print $5}')
    _wr="$SYS/data/data/com.tencent.weread.eink"
    _wal_b=0
    for _wf in "$_wr"/databases/*-wal "$_wr"/databases/*/*-wal; do
        [ -f "$_wf" ] || continue
        _sz=$(wc -c < "$_wf" 2>/dev/null || echo 0)
        _wal_b=$((_wal_b + _sz))
    done
    _wal_kb=$((_wal_b / 1024))
    _log_mb=$(du -sm "$_wr/files/log" 2>/dev/null | awk '{print $1}')
    _zip_mb=$(du -sm "$_wr/cache/downloader" 2>/dev/null | awk '{print $1}')
    _lps=$(cat /proc/net/rtl8723ds/wlan0/lps_info 2>/dev/null | awk '/lps_mode/{print $NF; exit}')
    {
        echo "$(L "Free memory: ${_ma:-?} (ZRAM compressed: ${_zr:-0 MB})" "可用内存：${_ma:-?}（ZRAM 已压缩：${_zr:-0 MB}）")"
        echo "$(L "CPU cap now: ${_cf:-?} (idle cap: ${IDLE_CAP_MS:-10000}ms / $(( ${IDLE_CAP_KHZ:-792000} / 1000 ))MHz)" "当前 CPU 上限：${_cf:-?}（静止限频：${IDLE_CAP_MS:-10000}ms / $(( ${IDLE_CAP_KHZ:-792000} / 1000 ))MHz）")"
        echo "$(L "WeRead hot-code package (base.odex): ${_odex:-not compiled}" "微信读书热点包 (base.odex)：${_odex:-未编译}")"
        echo "$(L "Database WAL: ${_wal_kb} KB | Logs: ${_log_mb:-0} MB | Leftover downloads: ${_zip_mb:-0} MB" "数据库 WAL：${_wal_kb} KB　|　日志：${_log_mb:-0} MB　|　下载包残留：${_zip_mb:-0} MB")"
        echo "$(L "Stroke darkening level: ${KFB_FONT_GAMMA:-2} | Smart image dithering: ${KFB_IMG_DITHER:-1}" "笔锋加黑档位：${KFB_FONT_GAMMA:-2}　|　插图智能抖动：${KFB_IMG_DITHER:-1}")"
        echo "$(L "Auto light-off when idle: ${FL_TIMEOUT:-0} s | Wi-Fi LPS: ${_lps:-auto}" "无操作自动息灯：${FL_TIMEOUT:-0} 秒　|　Wi-Fi LPS：${_lps:-auto}")"
    } > "$X/wrmaint.txt.tmp" && mv -f "$X/wrmaint.txt.tmp" "$X/wrmaint.txt"
}

wrmaint_cmd() {
    case "$1" in
        wal)
            echo "$(L "Cleaning WeRead logs / leftover packages and compacting SQLite WAL..." "正在清理微信读书日志/安装残包并压缩 SQLite WAL...")" > "$X/wrmaint.txt"
            _wr="$SYS/data/data/com.tencent.weread.eink"
            rm -rf "$_wr/files/log"/* \
                   "$_wr/files/logs"/* \
                   "$_wr/files/BusReport"/* \
                   "$_wr/files"/wr.log.* \
                   "$_wr/cache/downloader"/*.zip 2>/dev/null || true
            _lua=/mnt/onboard/.adds/koreader/luajit
            _sql=
            for _cand in /mnt/onboard/.adds/koreader/libs/libsqlite3.so.0 /mnt/onboard/.adds/koreader/libs/libsqlite3.so /usr/lib/libsqlite3.so.0; do
                [ -f "$_cand" ] && { _sql=$_cand; break; }
            done
            if [ -x "$_lua" ] && [ -n "$_sql" ]; then
                for _f in "$_wr"/databases/WRAccount "$_wr"/databases/*/WRBook "$_wr"/databases/*/WRReader "$_wr"/databases/WRBook "$_wr"/databases/WRReader; do
                    [ -f "$_f" ] || continue
                    WR_DB="$_f" "$_lua" -e '
                        local ffi = require("ffi")
                        ffi.cdef[[int sqlite3_open(const char*, void**); int sqlite3_exec(void*, const char*, void*, void*, char**); int sqlite3_close(void*);]]
                        local sq = ffi.load("'"$_sql"'")
                        local p = ffi.new("void*[1]")
                        if sq.sqlite3_open(os.getenv("WR_DB"), p) == 0 then
                            sq.sqlite3_exec(p[0], "PRAGMA busy_timeout=1500; PRAGMA wal_checkpoint(TRUNCATE); PRAGMA optimize;", nil, nil, nil)
                            sq.sqlite3_close(p[0])
                        end
                    ' 2>/dev/null || true
                done
            fi
            wrmaint_status
            echo "$(L "✔ Log / leftover cleanup and database WAL compaction done" "✔ 日志/残包清理与数据库 WAL 压缩已完成")" >> "$X/wrmaint.txt"
            [ -p "$X/epd.fifo" ] && echo "BADGE 1200 t clear DONE|$(L "WeRead maintenance done" "微信读书维护完成")" > "$X/epd.fifo" 2>/dev/null || true
            ;;
        profile)
            echo "$(L "Profiling hot code and refreshing WeRead speed-profile compilation (runs in background, about 1–2 min)..." "正在采集热点并刷新微信读书 speed-profile 编译（后台执行约 1–2 分钟）...")" > "$X/wrmaint.txt"
            if [ -f "$VD/boot/weread-speed-profile.sh" ]; then
                sh "$VD/boot/weread-speed-profile.sh" >>"$LOG" 2>&1 || true
            elif [ -f "$VD/tools/weread-speed-profile.sh" ]; then
                sh "$VD/tools/weread-speed-profile.sh" >>"$LOG" 2>&1 || true
            elif type weread_profile_refresh >/dev/null 2>&1; then
                weread_profile_refresh >>"$LOG" 2>&1 || true
            fi
            wrmaint_status
            echo "$(L "✔ WeRead hot-code compilation refreshed" "✔ 微信读书热点加速编译已刷新")" >> "$X/wrmaint.txt"
            [ -p "$X/epd.fifo" ] && echo "BADGE 1200 t clear DONE|$(L "Hot-code compilation refreshed" "热点编译刷新完成")" > "$X/epd.fifo" 2>/dev/null || true
            ;;
        *)
            wrmaint_status
            ;;
    esac
}
