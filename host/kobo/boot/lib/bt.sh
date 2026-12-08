# SPDX-License-Identifier: GPL-3.0-or-later
# Bluetooth page turners / keyboards on Kobo (host side). Design: docs/bluetooth.md (Kindle) + the Kobo notes below.
#
# Kobo Libra Colour (MT8113, firmware 4.38+ / 6.x) runs standard BlueZ 5.65: bluetoothd on D-Bus (org.bluez), bluetoothctl,
# the kernel has BT_HIDP (classic HID: keyboards, the Samsung watch "PPT Controller") and UHID (BLE page turners built
# by bluetoothd). /etc/bluetooth/main.conf already reconnects HID devices (ReconnectUUIDs includes 0x1124).
# Nickel loads the MediaTek Bluetooth driver (wmt_cdev_bt_bluez.ko) and powers the adapter; btservice runs while it is on.
#
# Two parts, same protocol as the Kindle host so VeraHome's "Bluetooth page turner" page works unchanged:
#  1. Pairing / connecting: VeraHome sends "bt scan|list|bond|connect|disconnect|unbond|enable|disable" over the command
#     FIFO; here they become bluetoothctl calls. Results go to $X/ctl/bt.list and $X/ctl/bt.result.
#     Nickel is not running while Android is, so nothing answers pairing requests: during "bond" we register our own
#     NoInputNoOutput agent (Just Works pairing, the usual case for page turners, keyboards and the watch).
#  2. Key bridge bin/vdbtkeys: a connected HID device becomes a kernel input device (bus 0005). The container has a
#     private /dev, so vdbtkeys grabs it and re-emits it inside Android (page turners remapped to volume keys by default;
#     keyboards cloned; full-keyboard devices named in BT_PT_NAMES, e.g. a Galaxy Watch, treated as page turners).
#
# Turning Bluetooth on from here only works when the driver is already loaded (Bluetooth was on in Kobo's settings at
# some point since boot). Loading the MediaTek driver outside Nickel is what makes MTK Kobos crash-reboot later
# (koreader/koreader#12739), so we never insmod it: if there is no adapter, the page says to use Kobo's settings.
# For the same reason, leaving Android while Kobo's Bluetooth service is running reboots the Kobo cleanly instead of
# restarting Nickel (bt_exit_needs_reboot, used by framework_start). BT_EXIT_REBOOT=0 turns that off.
#
# Settings ($SYS/settings.conf): BT_BRIDGE=auto|1|0, BT_PT_MAP=volume|page|dpad|raw, BT_PT_SWAP=0|1,
#   BT_PT_NAMES=watch,ppt,presenter (case-insensitive name fragments), BT_EXIT_REBOOT=auto|0.
BTCTL=/usr/bin/bluetoothctl

bt_supported() {
    [ "${VD_BT_FORCE:-}" = 1 ] && return 0
    [ -x "$BTCTL" ] && [ -x /usr/libexec/bluetooth/bluetoothd ]
}
bt_mode() { case "${BT_BRIDGE:-auto}" in 0|off) echo 0 ;; *) echo auto ;; esac; }   # 1 = auto on Kobo (no boot-time bind)

# bluetoothctl with a time limit (seconds). Nothing at all when bluetoothd is not running (it would wait forever).
# Colour codes and carriage returns are stripped.
bt_ctl() {
    bcs=$1; shift
    pidof bluetoothd >/dev/null 2>&1 || return 1
    bce=$(printf '\033')
    { "$BTCTL" "$@" </dev/null 2>/dev/null & bcp=$!
      ( sleep "$bcs"; kill "$bcp" 2>/dev/null ) >/dev/null 2>&1 &
      bck=$!
      wait "$bcp"; bcr=$?
      kill "$bck" 2>/dev/null
      exit $bcr
    } | sed -e "s/$bce\[[0-9;]*m//g" -e 's/\r//g'
}

# A bluetoothctl session fed through a FIFO (for scan / pair, which only live as long as the client):
# bt_sess_start; bt_say "scan on"; ...; bt_sess_end. Output in $W/bt.sess.out.
bt_sess_start() {
    rm -f $W/bt.in; mkfifo $W/bt.in || return 1
    "$BTCTL" < $W/bt.in > $W/bt.sess.out 2>&1 &
    bsp=$!
    exec 7> $W/bt.in
    sleep 1                                      # let it connect to bluetoothd before the first command
}
bt_say() { echo "$*" >&7 2>/dev/null; }
bt_sess_end() {
    bt_say quit; exec 7>&- 2>/dev/null
    i=0; while kill -0 "$bsp" 2>/dev/null && [ $i -lt 30 ]; do usleep 100000; i=$((i + 1)); done
    kill "$bsp" 2>/dev/null
    rm -f $W/bt.in
}

# Start vdbtkeys and wait for veradroid-btkeys; on success btn = its eventN (with a host node)
bt_launch() {
    [ -x "$VD/bin/vdbtkeys" ] || { t "bt: vdbtkeys missing"; return 1; }
    bt_stop                                      # leftover from an interrupted run
    case "$BT_PT_MAP" in volume|page|dpad|raw) btm=$BT_PT_MAP ;; *) btm=volume ;; esac
    bts=; [ "$BT_PT_SWAP" = 1 ] && bts=--swap
    chmod 666 /dev/uinput /dev/input/uinput 2>/dev/null
    : > $W/bt.log
    # Not in the freezer group (like veradroid-input), so it still gets release / grab signals while Android is frozen
    $VD/bin/vdbtkeys $W/bt.log --map $btm $bts --no-kindle-pt --pt-names "${BT_PT_NAMES-watch,ppt,presenter}" \
        --conf $SYS/settings.conf --pidfile $W/pid --state $W/bt.state \
        --drop-flag $W/frozen --drop-flag $W/saver_frozen --action $VD/boot/action.sh </dev/null >/dev/null 2>&1 &
    echo $! > $W/bt.pid
    i=0; btn=
    while [ $i -lt 15 ]; do
        btn=$(input_sysname veradroid-btkeys); [ -n "$btn" ] && break
        usleep 200000; i=$((i + 1))
    done
    [ -n "$btn" ] || { t "bt: veradroid-btkeys did not appear, bridge off"; bt_stop; return 1; }
    if [ ! -e /dev/input/$btn ]; then
        dev=$(cat /sys/class/input/$btn/dev 2>/dev/null)
        [ -n "$dev" ] && mknod /dev/input/$btn c ${dev%%:*} ${dev##*:}
    fi
    [ -c /dev/input/$btn ] || { t "bt: no node for $btn, bridge off"; bt_stop; return 1; }
    chmod 666 /dev/input/$btn
    return 0
}

# Boot (before container_start): never delays boot. In the background, once Android's root is in place, start the
# bridge if anything is paired or a Bluetooth input device is already connected.
bt_start() {
    KFB_BTKEYS=; export KFB_BTKEYS
    rm -f $W/bt.state $W/bt.node
    bt_supported || return 0
    [ "$(bt_mode)" = 0 ] && { t "bt: bridge off (BT_BRIDGE=0)"; return 0; }
    bt_late_bg boot
}

# Android is (being) started: mknod veradroid-btkeys into the container's /dev/input; EventHub picks it up via inotify.
bt_late_start() {
    alive $W/bt.pid && return 0
    bt_launch || return 1
    dev=$(cat /sys/class/input/$btn/dev 2>/dev/null)
    p=$(cat $W/pid 2>/dev/null); R=/proc/$p/root
    if [ -z "$p" ] || [ ! -f $R/system/build.prop ] || [ -z "$dev" ]; then
        t "bt: android not running, bridge not started"; bt_stop; return 1
    fi
    if [ "$(stat -c %d:%i $R/dev/input 2>/dev/null)" != "$(stat -c %d:%i /dev/input 2>/dev/null)" ]; then
        n=
        for e in event10 event11 event12 event13 event14 event15 event16; do [ -e $R/dev/input/$e ] || { n=$e; break; }; done
        [ -n "$n" ] && mknod -m 666 $R/dev/input/$n c ${dev%%:*} ${dev##*:} 2>/dev/null || { t "bt: cannot publish $btn into android"; bt_stop; return 1; }
        echo "$p $n" > $W/bt.node
    fi
    # Kobo in front (Android frozen): release now; input_grab grabs again when Android comes back
    [ -f $W/frozen ] && [ ! -d $W/thawing ] && kill -USR1 "$(cat $W/bt.pid)" 2>/dev/null
    t "bt: bridge up, keys ${n:-$btn} map=$btm${bts:+ swap} pt-names=${BT_PT_NAMES-watch,ppt,presenter}"
    status_write 2>/dev/null
    return 0
}

bt_late_bg() {
    [ "$(bt_mode)" = auto ] && bt_supported || return 0
    alive $W/bt.pid && return 0
    (
        echo $$ > $W/bt.auto 2>/dev/null
        i=0
        while [ $i -lt 90 ]; do
            [ -f $W/bt.auto ] || exit 0          # stop.sh is already stopping
            p=$(cat $W/pid 2>/dev/null)
            [ -n "$p" ] && [ -f /proc/$p/root/system/build.prop ] && break
            sleep 2; i=$((i + 1))
        done
        [ -f $W/bt.auto ] || exit 0
        if bt_input_present || [ -n "$(bt_paired_macs)" ]; then
            bt_late_start
        else
            t "bt: nothing paired, bridge not started ($1)"
        fi
        rm -f $W/bt.auto
    ) </dev/null >>${LOG:-/dev/null} 2>&1 &
}
# A Bluetooth input device is connected right now (bus 0005, not one of our veradroid-* devices)
bt_input_present() {
    for d in /sys/class/input/input*; do
        [ "$(cat $d/id/bustype 2>/dev/null)" = 0005 ] || continue
        case "$(cat $d/name 2>/dev/null)" in veradroid-*) ;; *) return 0 ;; esac
    done
    return 1
}

bt_release() { alive $W/bt.pid && kill -USR1 "$(cat $W/bt.pid)" 2>/dev/null; return 0; }
bt_grab() {
    if alive $W/bt.pid; then kill -USR2 "$(cat $W/bt.pid)" 2>/dev/null; else bt_late_bg grab; fi
    return 0
}
bt_stop() {
    rm -f $W/bt.auto
    p=$(cat $W/bt.pid 2>/dev/null)
    if [ -n "$p" ] && kill -0 "$p" 2>/dev/null; then
        kill "$p" 2>/dev/null
        i=0; while kill -0 "$p" 2>/dev/null && [ $i -lt 10 ]; do usleep 100000; i=$((i + 1)); done
        kill -9 "$p" 2>/dev/null
    fi
    if [ -f $W/bt.node ]; then
        set -- $(cat $W/bt.node)
        [ -n "$2" ] && [ -c /proc/$1/root/dev/input/$2 ] && rm -f /proc/$1/root/dev/input/$2
    fi
    rm -f $W/bt.pid $W/bt.state $W/bt.node
    return 0
}

# Leaving Android: restarting Nickel after Bluetooth was used crash-reboots MTK Kobos and can lose NickelMenu
# (koreader/koreader#12739). While Kobo's Bluetooth service is running, reboot cleanly instead.
bt_exit_needs_reboot() {
    [ "${BT_EXIT_REBOOT:-auto}" != 0 ] || return 1
    pidof btservice >/dev/null 2>&1
}

bt_on() { bt_ctl 5 show | grep -q 'Powered: yes'; }
bt_has_adapter() { bt_ctl 5 list | grep -q '^Controller '; }
# BlueZ 5.65 (Kobo 6.0) has "paired-devices"; 5.66+ replaced it with "devices Paired". 5.65 might ignore the
# argument and list every device it has seen, so the version decides which one to use.
bt_paired_macs() {
    if [ -z "${BT_PAIRED_CMD:-}" ]; then
        set -- $("$BTCTL" --version 2>/dev/null | sed -n 's/.* \([0-9][0-9]*\)\.\([0-9][0-9]*\).*/\1 \2/p')
        if [ "${1:-5}" -gt 5 ] 2>/dev/null || { [ "${1:-5}" = 5 ] && [ "${2:-65}" -ge 66 ] 2>/dev/null; }; then
            BT_PAIRED_CMD="devices Paired"
        else
            BT_PAIRED_CMD=paired-devices
        fi
    fi
    bt_ctl 5 $BT_PAIRED_CMD | sed -n 's/^Device \([0-9A-Fa-f:]\{17\}\) .*/\1/p' | tr a-f A-F | sort -u
}

bt_status_lines() {
    if ! bt_supported; then echo "btsupported=0"; echo "bt=0"; return 0; fi
    echo "btsupported=1"
    if alive $W/bt.pid; then echo "bt=1"; else echo "bt=0"; fi
    bt_on && echo "bton=1" || echo "bton=0"
    echo "btdev=$(awk -F'\t' '{printf "%s%s:%s", (NR>1?",":""), $1, $2}' $W/bt.state 2>/dev/null)"
    echo "btmap=${BT_PT_MAP:-volume}"
    echo "btswap=${BT_PT_SWAP:-0}"
    echo "btbridge=$(bt_mode)"
}

# $X/ctl/bt.list: name<TAB>MAC<TAB>paired<TAB>connected, paired first. Nearby devices without a name are left out
# (BLE beacons etc.; BlueZ shows them as AA-BB-CC-...). Only paired devices need "info" (connected state).
bt_list_write() {
    mkdir -p $X/ctl
    pm=" $(bt_paired_macs | tr '\n' ' ') "
    bt_ctl 8 devices | sed -n 's/^Device \([0-9A-Fa-f:]\{17\}\) \(.*\)$/\1 \2/p' | while read -r m nm; do
        M=$(echo "$m" | tr a-f A-F)
        nm=$(printf '%s' "$nm" | tr -d '\000-\037' | cut -c1-64)
        case "$pm" in
            *" $M "*)
                c=0; bt_ctl 5 info "$m" | grep -q 'Connected: yes' && c=1
                printf '%s\t%s\t1\t%s\n' "${nm:-$M}" "$M" "$c" ;;
            *)
                case "$nm" in ''|??-??-??-??-??-??) continue ;; esac
                printf '%s\t%s\t0\t0\n' "$nm" "$M" ;;
        esac
    done > $X/ctl/bt.list.all
    # paired first, keeping BlueZ's order inside each group
    { awk -F'\t' '$3 == 1' $X/ctl/bt.list.all; awk -F'\t' '$3 != 1' $X/ctl/bt.list.all; } > $X/ctl/bt.list.tmp
    rm -f $X/ctl/bt.list.all
    mv -f $X/ctl/bt.list.tmp $X/ctl/bt.list
}
bt_is() {  # bt_is <MAC> paired|connected (from the last bt.list)
    case "$2" in paired) f=3 ;; *) f=4 ;; esac
    awk -F'\t' -v m="$1" -v f=$f 'toupper($2) == m && $f == 1 { found = 1 } END { exit !found }' $X/ctl/bt.list 2>/dev/null
}

bt_result() { printf '%s\n' "$@" > $X/ctl/bt.result.tmp && mv -f $X/ctl/bt.result.tmp $X/ctl/bt.result; }
bt_lock() {
    if ! mkdir $W/bt.op 2>/dev/null; then
        op=$(cat $W/bt.op/pid 2>/dev/null)
        if [ -n "$op" ] && kill -0 "$op" 2>/dev/null; then return 1; fi
        mkdir -p $W/bt.op
    fi
    sh -c 'echo $PPID' > $W/bt.op/pid
    return 0
}
bt_unlock() { rm -rf $W/bt.op; }
bt_mac_ok() {
    case "$1" in ''|*[!0-9A-F:]*) return 1 ;; esac
    [ ${#1} -eq 17 ] && printf '%s\n' "$1" | grep -qE '^([0-9A-F]{2}:){5}[0-9A-F]{2}$'
}
bt_wait() {  # bt_wait <seconds> <condition…>: checked once a second, by wall clock
    end=$(( $(date +%s) + $1 )); shift
    while [ $(date +%s) -lt $end ]; do "$@" && return 0; sleep 1; done
    "$@"
}
bt_has() { bt_list_write; bt_is "$1" "$2"; }
bt_hasnt() { bt_list_write; ! bt_is "$1" "$2"; }

bt_scan() {
    bt_on || { bt_list_write; bt_result state=done op=scan ok=0 error=off; t "bt: scan refused, bluetooth is off"; return 1; }
    bt_result state=running op=scan secs=25
    t "bt: scan"
    bt_sess_start || { bt_result state=done op=scan ok=0 error=lipc; return 1; }
    bt_say "scan on"
    i=0; while [ $i -lt 6 ]; do sleep 3; bt_list_write; i=$((i + 1)); done
    bt_say "scan off"; sleep 1
    bt_sess_end
    bt_list_write
    bt_result state=done op=scan ok=1 "count=$(wc -l < $X/ctl/bt.list 2>/dev/null | tr -d ' ')"
}

# Pair with our own NoInputNoOutput agent (Nickel is not there to answer), then trust (so BlueZ reconnects it after
# sleep / range loss) and connect.
bt_bond() {
    mac=$1
    bt_on || { bt_result state=done op=bond "mac=$mac" ok=0 error=off; return 1; }
    bt_result state=running op=bond "mac=$mac" secs=45
    t "bt: bond $mac"
    bt_sess_start || { bt_result state=done op=bond "mac=$mac" ok=0 error=lipc; return 1; }
    bt_say "agent NoInputNoOutput"; bt_say "default-agent"
    bt_say "pair $mac"
    ok=; err=timeout; end=$(( $(date +%s) + 35 ))
    while [ $(date +%s) -lt $end ]; do
        sleep 1
        grep -qE 'Failed to pair|AuthenticationFailed|AuthenticationRejected|AuthenticationCanceled' $W/bt.sess.out 2>/dev/null && { err=failed; break; }
        bt_ctl 5 info "$mac" | grep -q 'Paired: yes' && { ok=1; break; }
    done
    if [ -n "$ok" ]; then bt_say "trust $mac"; sleep 1; fi
    bt_sess_end
    [ -n "$ok" ] || { bt_result state=done op=bond "mac=$mac" ok=0 error=$err; t "bt: bond $mac failed ($err): $(tr '\n' ' ' < $W/bt.sess.out | tail -c 300)"; return 1; }
    t "bt: bonded and trusted $mac"
    bt_list_write
    bt_connect_wait "$mac" bond
}
bt_connect_wait() {  # MAC op
    bt_result state=running op=$2 "mac=$1" secs=20
    bt_is "$1" connected || { bt_ctl 15 connect "$1" >/dev/null; bt_wait 5 bt_has "$1" connected; }
    if bt_is "$1" connected; then
        [ "$(bt_mode)" != 0 ] && ! alive $W/bt.pid && bt_late_start
        bt_result state=done op=$2 "mac=$1" ok=1
        t "bt: connected $1"
    else
        # Paired but not connected: many page turners connect on their next key press; start the bridge anyway
        [ "$2" = bond ] && [ "$(bt_mode)" != 0 ] && ! alive $W/bt.pid && bt_late_start
        bt_result state=done op=$2 "mac=$1" ok=0 error=notconnected
        t "bt: $1 not connected"
    fi
}
bt_connect() {
    mac=$1
    bt_on || { bt_result state=done op=connect "mac=$mac" ok=0 error=off; return 1; }
    bt_list_write
    bt_is "$mac" paired || { bt_result state=done op=connect "mac=$mac" ok=0 error=notpaired; return 1; }
    t "bt: connect $mac"
    bt_connect_wait "$mac" connect
}
bt_disconnect() {
    mac=$1
    bt_result state=running op=disconnect "mac=$mac" secs=10
    t "bt: disconnect $mac"
    bt_ctl 8 disconnect "$mac" >/dev/null
    if bt_wait 8 bt_hasnt "$mac" connected; then bt_result state=done op=disconnect "mac=$mac" ok=1
    else bt_result state=done op=disconnect "mac=$mac" ok=0 error=timeout; fi
}
bt_unbond() {
    mac=$1
    bt_result state=running op=unbond "mac=$mac" secs=15
    t "bt: unbond $mac"
    bt_ctl 10 remove "$mac" >/dev/null
    if bt_wait 10 bt_hasnt "$mac" paired; then bt_result state=done op=unbond "mac=$mac" ok=1
    else bt_result state=done op=unbond "mac=$mac" ok=0 error=timeout; fi
}
# Power the adapter on / off (same as Kobo's switch: org.bluez Adapter1.Powered). Never loads the driver (see top).
bt_power() {
    bt_result state=running op=power "on=$1" secs=15
    t "bt: power $1"
    if ! bt_has_adapter; then
        t "bt: no Bluetooth adapter (driver not loaded: turn Bluetooth on in Kobo's settings first)"
        status_write 2>/dev/null
        bt_result state=done op=power "on=$1" ok=0 error=timeout
        return 1
    fi
    if [ "$1" = 1 ]; then bt_ctl 10 power on >/dev/null; bt_wait 10 bt_on
    else bt_ctl 10 power off >/dev/null; bt_wait 10 eval '! bt_on'; fi
    r=$?; bt_list_write
    status_write 2>/dev/null
    if [ $r = 0 ]; then bt_result state=done op=power "on=$1" ok=1; else bt_result state=done op=power "on=$1" ok=0 error=timeout; fi
}

# Command FIFO (one line; the argument string is split here):
#   bt map volume|page|dpad|raw / bt swap 0|1   saved in settings.conf, SIGHUP makes vdbtkeys re-read it
#   bt bridge auto|1|0                          key bridge on (auto) / off
#   bt list | scan | enable | disable
#   bt bond|connect|disconnect|unbond <MAC>     MAC must be upper-case AA:BB:CC:DD:EE:FF, otherwise nothing happens
# Slow operations run in the background (the FIFO must not block), one at a time; busy -> error=busy.
bt_cmd() {
    sub=${1%% *}; arg=; [ "$sub" != "$1" ] && arg=${1#* }
    case "$sub" in
        map|swap|bridge)
            case "$sub:$arg" in
                map:volume|map:page|map:dpad|map:raw) k=BT_PT_MAP ;;
                swap:0|swap:1) k=BT_PT_SWAP ;;
                bridge:auto|bridge:0|bridge:1) k=BT_BRIDGE ;;
                *) t "bt: bad argument"; return 1 ;;
            esac
            { grep -v "^$k=" $SYS/settings.conf 2>/dev/null; echo "$k=$arg"; } > $SYS/settings.conf.tmp && mv -f $SYS/settings.conf.tmp $SYS/settings.conf
            case "$k" in BT_PT_MAP) BT_PT_MAP=$arg ;; BT_PT_SWAP) BT_PT_SWAP=$arg ;; BT_BRIDGE) BT_BRIDGE=$arg ;; esac
            alive $W/bt.pid && kill -HUP "$(cat $W/bt.pid)" 2>/dev/null
            if [ "$k" = BT_BRIDGE ] && bt_supported; then
                case "$arg" in
                    0) bt_stop ;;
                    *) alive $W/bt.pid || ( bt_late_start ) </dev/null >>${LOG:-/dev/null} 2>&1 & ;;
                esac
            fi
            t "bt: $k=$arg"
            status_write 2>/dev/null
            return 0 ;;
    esac
    bt_supported || { bt_result state=done "op=$sub" ok=0 error=unsupported; return 1; }
    case "$sub" in
        list|scan|enable|disable) [ -z "$arg" ] || { t "bt: bad argument"; return 1; } ;;
        bond|connect|disconnect|unbond)
            bt_mac_ok "$arg" || { t "bt: $sub rejected (bad address)"; bt_result state=done "op=$sub" ok=0 error=badmac; return 1; } ;;
        *) t "bt: unknown command"; return 1 ;;
    esac
    (
        bt_lock || { bt_result state=done "op=$sub" "mac=$arg" ok=0 error=busy; exit 1; }
        trap bt_unlock EXIT
        case "$sub" in
            list) bt_list_write; bt_result state=done op=list ok=1 ;;
            scan) bt_scan ;;
            enable) bt_power 1 ;;
            disable) bt_power 0 ;;
            bond) bt_bond "$arg" ;;
            connect) bt_connect "$arg" ;;
            disconnect) bt_disconnect "$arg" ;;
            unbond) bt_unbond "$arg" ;;
        esac
    ) </dev/null >>${LOG:-/dev/null} 2>&1 &
    return 0
}
