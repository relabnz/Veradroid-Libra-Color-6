#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# Kobo Bluetooth host logic (host/kobo/boot/lib/bt.sh) against a fake bluetoothctl that prints BlueZ-style output
# (colour codes, carriage returns): device list / paired / connected parsing, BlueZ version switch for the paired list,
# status lines, address checks, settings commands, and the "reboot instead of restarting Nickel" guard.
set -u
TOP=$(cd "$(dirname "$0")/.." && pwd)
T=$(mktemp -d "${TMPDIR:-/tmp}/kobo-bt-test.XXXXXX")
trap 'rm -rf "$T"' EXIT
fail=0
ok()  { echo "ok   $1"; }
bad() { echo "FAIL $1"; fail=1; }
check() { if eval "$2"; then ok "$1"; else bad "$1"; fi; }

mkdir -p "$T/x/ctl" "$T/w" "$T/sys" "$T/bin"
cat > "$T/bin/bluetoothctl" <<'EOF'
#!/bin/sh
# fake BlueZ bluetoothctl; FAKE_BV = version, FAKE_POWER = yes|no
E=$(printf '\033')
case "$1" in
--version) echo "bluetoothctl: ${FAKE_BV:-5.65}"; exit 0 ;;
show) printf 'Controller 00:11:22:33:44:55 (public)\r\n\tName: Kobo\r\n\tPowered: %s\r\n' "${FAKE_POWER:-yes}" ;;
list) echo "Controller 00:11:22:33:44:55 Kobo [default]" ;;
devices)
    if [ "${2:-}" = Paired ]; then
        # BlueZ 5.65 ignores the argument and lists every device: the version switch must not use this form
        [ "${FAKE_BV:-5.65}" = 5.65 ] && { "$0" devices; exit 0; }
        echo "Device aa:bb:cc:dd:ee:01 Galaxy Watch6 (A1B2)"
        exit 0
    fi
    printf '%s[0;94mDevice%s[0m AA:BB:CC:DD:EE:01 Galaxy Watch6 (A1B2)\r\n' "$E" "$E"
    echo "Device AA:BB:CC:DD:EE:02 8BitDo Micro gamepad"
    echo "Device 4C:11:22:33:44:55 4C-11-22-33-44-55"
    echo "Device AA:BB:CC:DD:EE:03 Kobo Remote"
    for n in 04 06 07; do [ -f "${FAKE_DIR:-/nonexistent}/paired$n" ] && echo "Device AA:BB:CC:DD:EE:$n Galaxy Watch $n"; done
    exit 0 ;;
paired-devices)
    [ "${FAKE_BV:-5.65}" = 5.65 ] || { echo "Invalid command"; exit 0; }
    echo "Device AA:BB:CC:DD:EE:01 Galaxy Watch6 (A1B2)"
    echo "Device AA:BB:CC:DD:EE:03 Kobo Remote"
    for n in 04 06 07; do [ -f "${FAKE_DIR:-/nonexistent}/paired$n" ] && echo "Device AA:BB:CC:DD:EE:$n Galaxy Watch $n"; done
    exit 0 ;;
info)
    case "$2" in
        AA:BB:CC:DD:EE:01|aa:bb:cc:dd:ee:01) printf '\tPaired: yes\r\n\tConnected: yes\r\n' ;;
        AA:BB:CC:DD:EE:0[467]) [ -f "${FAKE_DIR:-/nonexistent}/paired${2##*:}" ] && printf '\tPaired: yes\n\tConnected: yes\n' || printf '\tPaired: no\n\tConnected: no\n' ;;
        AA:BB:CC:DD:EE:05) printf '\tPaired: no\n\tConnected: no\n' ;;
        *) printf '\tPaired: yes\n\tConnected: no\n' ;;
    esac ;;
"")
    # interactive session fed through a FIFO: log every command.
    #  pair 04: succeeds at once; pair 06: the device asks to confirm a passkey and pairs only after "yes";
    #  discoverable on: device 07 pairs from its own side a second later; any other pair fails.
    D=${FAKE_DIR:-/nonexistent}; want=
    while read -r line; do
        echo "$line" >> "$D/session.log"
        case "$line" in
            "pair AA:BB:CC:DD:EE:04") touch "$D/paired04"; echo "Pairing successful" ;;
            "pair AA:BB:CC:DD:EE:06") printf '[agent] Confirm passkey 123456 (yes/no): '; want=06 ;;
            yes) [ "$want" = 06 ] && { touch "$D/paired06"; echo; echo "Pairing successful"; }; want= ;;
            "discoverable on") ( sleep 1; touch "$D/paired07" ) & ;;
            "pair "*) echo "Failed to pair: org.bluez.Error.AuthenticationFailed" ;;
            quit) exit 0 ;;
        esac
    done ;;
esac
exit 0
EOF
chmod +x "$T/bin/bluetoothctl"

run() {  # run <shell snippet> with bt.sh loaded and the fake BlueZ in place
    ( VD=$T; X=$T/x; W=$T/w; SYS=$T/sys; LOG=$T/log
      t() { echo "$*" >> "$LOG"; }
      alive() { [ -f "$1" ] && kill -0 "$(cat "$1")" 2>/dev/null; }
      pidof() { case "$1" in bluetoothd) echo 123 ;; btservice) [ -n "${FAKE_BTSERVICE:-}" ] && echo 456 || return 1 ;; *) return 1 ;; esac; }
      status_write() { :; }
      command -v usleep >/dev/null 2>&1 || usleep() { sleep "$(awk -v u="$1" 'BEGIN { printf "%.2f", u / 1000000 }')"; }
      VD_BT_FORCE=1
      . "$TOP/host/kobo/boot/lib/bt.sh"
      BTCTL=$T/bin/bluetoothctl
      eval "$1" )
}

# 1. paired list on BlueZ 5.65 (paired-devices) and 5.66+ (devices Paired)
check "paired-devices on 5.65" '[ "$(run bt_paired_macs | tr "\n" " ")" = "AA:BB:CC:DD:EE:01 AA:BB:CC:DD:EE:03 " ]'
check "devices Paired on 5.72" '[ "$(FAKE_BV=5.72 run bt_paired_macs | tr "\n" " ")" = "AA:BB:CC:DD:EE:01 " ]'

# 2. bt.list: paired first, colour codes / CR stripped, unnamed nearby device dropped, connected from info
run bt_list_write
L=$T/x/ctl/bt.list
TAB=$(printf '\t')
check "list has 3 devices"            '[ "$(wc -l < "$L" | tr -d " ")" = 3 ]'
check "watch paired + connected"      'grep -qx "Galaxy Watch6 (A1B2)${TAB}AA:BB:CC:DD:EE:01${TAB}1${TAB}1${TAB}auto${TAB}" "$L"'
check "remote paired, not connected"  'grep -qx "Kobo Remote${TAB}AA:BB:CC:DD:EE:03${TAB}1${TAB}0${TAB}auto${TAB}" "$L"'
check "nearby device listed last"     '[ "$(tail -n 1 "$L")" = "8BitDo Micro gamepad${TAB}AA:BB:CC:DD:EE:02${TAB}0${TAB}0${TAB}auto${TAB}" ]'
check "unnamed beacon dropped"        '! grep -q 4C-11 "$L"'
check "no control characters"         '! grep -q "$(printf "\033")" "$L" && ! grep -q "$(printf "\r")" "$L"'
check "bt_is connected"               'run "bt_is AA:BB:CC:DD:EE:01 connected"'
check "bt_is not connected"           '! run "bt_is AA:BB:CC:DD:EE:03 connected"'

# 3. status lines
S=$(run bt_status_lines)
check "status btsupported/bton"       'echo "$S" | grep -qx btsupported=1 && echo "$S" | grep -qx bton=1'
check "status bton=0 when off"        'FAKE_POWER=no run bt_status_lines | grep -qx bton=0'
check "status defaults"               'echo "$S" | grep -qx btmap=volume && echo "$S" | grep -qx btswap=0 && echo "$S" | grep -qx btbridge=auto'

# 4. address check
check "upper-case MAC accepted"       'run "bt_mac_ok AA:BB:CC:DD:EE:01"'
check "lower-case MAC rejected"       '! run "bt_mac_ok aa:bb:cc:dd:ee:01"'
check "injection rejected"            '! run "bt_mac_ok \"AA:BB:CC:DD:EE:0;\""'
run 'bt_cmd "bond AA:BB;reboot"'
check "bad bond -> error=badmac"      'grep -qx error=badmac "$T/x/ctl/bt.result"'

# 5. settings commands write settings.conf
run 'bt_cmd "map page"; bt_cmd "swap 1"; bt_cmd "map nonsense"'
check "map/swap saved"                'grep -qx BT_PT_MAP=page "$T/sys/settings.conf" && grep -qx BT_PT_SWAP=1 "$T/sys/settings.conf"'
check "bad map ignored"               '! grep -q nonsense "$T/sys/settings.conf"'

# 6. exit guard: reboot only while Kobo's btservice runs, and BT_EXIT_REBOOT=0 turns it off
check "no btservice -> restart nickel" '! run bt_exit_needs_reboot'
check "btservice -> reboot"           'FAKE_BTSERVICE=1 run bt_exit_needs_reboot'
check "BT_EXIT_REBOOT=0 -> no reboot"  '! FAKE_BTSERVICE=1 run "BT_EXIT_REBOOT=0; bt_exit_needs_reboot"'

# 7. nothing runs bluetoothctl when bluetoothd is not running
check "no bluetoothd -> no output"    '[ -z "$(run "pidof() { return 1; }; bt_ctl 5 devices")" ]'

# 8. pairing session: own NoInputNoOutput agent, pair, trust; a refused pairing reports error=failed
export FAKE_DIR=$T
run 'bt_bond AA:BB:CC:DD:EE:04'
check "bond sends agent/pair/trust"   'grep -qx "agent NoInputNoOutput" "$T/session.log" && grep -qx default-agent "$T/session.log" && grep -qx "pair AA:BB:CC:DD:EE:04" "$T/session.log" && grep -qx "trust AA:BB:CC:DD:EE:04" "$T/session.log"'
check "bond result ok=1"              'grep -qx op=bond "$T/x/ctl/bt.result" && grep -qx ok=1 "$T/x/ctl/bt.result"'
check "session FIFO cleaned up"       '[ ! -e "$T/w/bt.in" ]'
: > "$T/session.log"
run 'bt_bond AA:BB:CC:DD:EE:05'
check "refused pairing -> failed"     'grep -qx error=failed "$T/x/ctl/bt.result" && ! grep -q "^trust" "$T/session.log"'
check "bond makes the adapter pairable" 'grep -qx "pairable on" "$T/session.log" && grep -qx "agent NoInputNoOutput" "$T/session.log"'
: > "$T/session.log"
run 'bt_bond AA:BB:CC:DD:EE:06'
check "passkey prompt answered yes"   'grep -qx yes "$T/session.log" && grep -qx "trust AA:BB:CC:DD:EE:06" "$T/session.log" && grep -qx ok=1 "$T/x/ctl/bt.result"'

# 8b. "Make Kobo visible": discoverable + pairable with our agent; a device that pairs from its side is trusted
: > "$T/session.log"
run 'bt_visible'
check "visible: discoverable on/off"  'grep -qx "discoverable on" "$T/session.log" && grep -qx "discoverable off" "$T/session.log" && grep -qx "pairable on" "$T/session.log"'
check "visible: new device trusted"   'grep -qx "trust AA:BB:CC:DD:EE:07" "$T/session.log" && grep -qx op=visible "$T/x/ctl/bt.result" && grep -qx count=1 "$T/x/ctl/bt.result"'

# 8c. "Use as" per device and the exit choice
run 'bt_cmd "mode AA:BB:CC:DD:EE:01 kbd"'
check "use as keyboard saved"         'grep -qx "BT_KBD_MACS=AA:BB:CC:DD:EE:01" "$T/sys/settings.conf" && grep -qx "BT_PT_MACS=" "$T/sys/settings.conf"'
run '. "$T/sys/settings.conf"; bt_cmd "mode AA:BB:CC:DD:EE:01 pt"; bt_cmd "mode AA:BB:CC:DD:EE:03 pt"'
check "use as page turner moves it"   'grep -qx "BT_KBD_MACS=" "$T/sys/settings.conf" && grep -qx "BT_PT_MACS=AA:BB:CC:DD:EE:01,AA:BB:CC:DD:EE:03" "$T/sys/settings.conf"'
run '. "$T/sys/settings.conf"; bt_list_write'
check "list shows use column"         'grep -q "^Kobo Remote${TAB}AA:BB:CC:DD:EE:03${TAB}1${TAB}0${TAB}pt" "$L"'
run '. "$T/sys/settings.conf"; bt_cmd "mode AA:BB:CC:DD:EE:01 auto"'
check "auto removes it"               'grep -qx "BT_PT_MACS=AA:BB:CC:DD:EE:03" "$T/sys/settings.conf"'
run 'bt_cmd "mode AA:BB:CC:DD:EE:01 evil"; bt_cmd "mode aa:bb kbd"'
check "bad mode / address ignored"    '! grep -q evil "$T/sys/settings.conf" && ! grep -qi "aa:bb,\|=aa:bb$" "$T/sys/settings.conf"'
run 'bt_cmd "exitreboot 0"'
check "exit choice saved"             'grep -qx BT_EXIT_REBOOT=0 "$T/sys/settings.conf" && run ". \"$T/sys/settings.conf\"; bt_status_lines" | grep -qx btexitreboot=0'

# 9. the hooks are wired in
check "input.sh sources bt.sh"        'grep -q "boot/lib/bt.sh" "$TOP/host/kobo/boot/lib/input.sh"'
check "cmd.sh dispatches bt"          'grep -q "bt_cmd \"\$a\"" "$TOP/host/kobo/boot/lib/cmd.sh"'
check "status.sh prints bt lines"     'grep -q bt_status_lines "$TOP/host/kobo/boot/lib/status.sh"'
check "stop.sh defers the reboot"     'grep -q "FW_DEFER_REBOOT=1 framework_start" "$TOP/host/kobo/boot/stop.sh" && grep -q "bt.reboot" "$TOP/host/kobo/boot/stop.sh"'

[ $fail = 0 ] && echo "kobo-bt-test OK" || { echo "kobo-bt-test FAILED"; exit 1; }
