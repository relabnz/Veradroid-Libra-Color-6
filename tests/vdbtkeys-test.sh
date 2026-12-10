#!/bin/sh
# SPDX-License-Identifier: GPL-3.0-or-later
# vdbtkeys (bluetooth/vdbtkeys.c): device kinds and the Samsung watch / PowerPoint key handling.
#  1. Unit checks (needs a C compiler): address lists, "Use as" order (address > name list > auto), strict keys, HID usages.
#  2. End to end (also needs root and /dev/uinput, e.g. Linux or WSL2; skipped otherwise): a fake Bluetooth "Galaxy Watch6"
#     keyboard sends Right, Esc, F5, B, N, P, a touchpad tap, a wheel step and a Page Up that only arrives as MSC_SCAN;
#     veradroid-btkeys must emit exactly next, next, previous, next, previous (volume keys). Then BT_PT_NAMES is emptied
#     and SIGHUP sent: the watch must become a keyboard clone.
set -u
TOP=$(cd "$(dirname "$0")/.." && pwd)
CC=${CC:-cc}
command -v "$CC" >/dev/null 2>&1 || { echo "vdbtkeys-test: SKIP (no C compiler)"; exit 0; }
T=$(mktemp -d "${TMPDIR:-/tmp}/vdbtkeys-test.XXXXXX")
cleanup() {
    [ -n "${VP:-}" ] && kill "$VP" 2>/dev/null; [ -n "${FP:-}" ] && kill "$FP" 2>/dev/null
    [ -n "${NP:-}" ] && kill "$NP" 2>/dev/null; [ -n "${MADE_DEVINPUT:-}" ] && { sleep 0.3; rm -rf /dev/input; }
    rm -rf "$T"
}
trap cleanup EXIT
fail=0
ok()  { echo "ok   $1"; }
bad() { echo "FAIL $1"; fail=1; }

# ---- 1. unit checks: include the bridge with its main() renamed ----
cat > "$T/unit.c" <<EOF
#define main vdbtkeys_main
#include "$TOP/bluetooth/vdbtkeys.c"
#undef main
static int fails;
#define CHECK(name, cond) do { if (cond) printf("ok   %s\n", name); else { printf("FAIL %s\n", name); fails++; } } while (0)
int main(void) {
    int k, s;
    CHECK("mac_in exact", mac_in("AA:BB:CC:DD:EE:01,AA:BB:CC:DD:EE:02", "aa:bb:cc:dd:ee:02"));
    CHECK("mac_in no prefix match", !mac_in("AA:BB:CC:DD:EE:011", "AA:BB:CC:DD:EE:01"));
    CHECK("mac_in empty address", !mac_in("AA:BB:CC:DD:EE:01", ""));
    kind_of("Galaxy Watch6 (A1B2)", "", 26, 0, &k, &s);           CHECK("watch by name: strict page turner", !k && s);
    kind_of("Logitech K380", "", 26, 0, &k, &s);                  CHECK("keyboard: auto keyboard", k && !s);
    kind_of("8BitDo Micro", "", 3, 0, &k, &s);                    CHECK("page turner: auto page turner", !k && !s);
    snprintf(kbdmacs, sizeof kbdmacs, "AA:BB:CC:DD:EE:01");
    kind_of("Galaxy Watch6 (A1B2)", "aa:bb:cc:dd:ee:01", 26, 0, &k, &s); CHECK("Use as keyboard beats the name list", k && !s);
    kbdmacs[0] = 0; snprintf(ptmacs, sizeof ptmacs, "AA:BB:CC:DD:EE:03");
    kind_of("Logitech K380", "AA:BB:CC:DD:EE:03", 26, 0, &k, &s);   CHECK("Use as page turner on a keyboard", !k && s);
    ptmacs[0] = 0; snprintf(ptnames, sizeof ptnames, "%s", "");
    kind_of("Galaxy Watch6 (A1B2)", "", 26, 0, &k, &s);           CHECK("empty BT_PT_NAMES: watch is a keyboard", k && !s);
    kind_of("kindle-input-pt", "", 0, 1, &k, &s);                 CHECK("kindle-input-pt never strict", !k && !s);
    CHECK("strict: N next, P / Backspace previous", strict_key(KEY_N) == KEY_PAGEDOWN && strict_key(KEY_P) == KEY_PAGEUP && strict_key(KEY_BACKSPACE) == KEY_PAGEUP);
    CHECK("strict: arrows / Page / Space pass", strict_key(KEY_RIGHT) == KEY_RIGHT && strict_key(KEY_PAGEUP) == KEY_PAGEUP && strict_key(KEY_SPACE) == KEY_SPACE);
    CHECK("strict: Esc, F5, B, BTN_LEFT dropped", !strict_key(KEY_ESC) && !strict_key(KEY_F5) && !strict_key(KEY_B) && !strict_key(BTN_LEFT));
    CHECK("usage Page Up / N", usage_key(0x7004b) == KEY_PAGEUP && usage_key(0x70011) == KEY_N && usage_key(0x70004) == 0);
    return fails ? 1 : 0;
}
EOF
if "$CC" -O1 -w -o "$T/unit" "$T/unit.c" 2>"$T/cc.log"; then
    "$T/unit" || fail=1
else
    cat "$T/cc.log"; bad "unit harness compiles"
fi

# ---- 2. end to end with uinput ----
if [ "$(id -u)" != 0 ] || [ ! -w /dev/uinput ]; then
    echo "vdbtkeys-test: end-to-end part SKIPPED (needs root and /dev/uinput)"
else
    "$CC" -O1 -w -o "$T/vdbtkeys" "$TOP/bluetooth/vdbtkeys.c" && "$CC" -O1 -w -o "$T/fake" "$TOP/tests/bt-fakewatch.c" || { bad "build"; exit 1; }
    # WSL2 has uinput but no devtmpfs nodes for input devices: stand in for devtmpfs (mknod new eventN nodes from sysfs)
    if [ ! -d /dev/input ]; then
        mkdir -p /dev/input; MADE_DEVINPUT=1
        ( while :; do
              for s in /sys/class/input/event*; do
                  [ -e "$s/dev" ] || continue; n=/dev/input/${s##*/}
                  [ -e "$n" ] || { d=$(cat "$s/dev"); mknod "$n" c "${d%%:*}" "${d##*:}" 2>/dev/null; }
              done
              for n in /dev/input/event*; do [ -e "$n" ] && [ ! -e "/sys/class/input/${n##*/}" ] && rm -f "$n"; done
              sleep 0.1
          done ) &
        NP=$!
    fi
    printf 'BT_PT_MAP=volume\n' > "$T/conf"
    "$T/vdbtkeys" "$T/log" --map volume --no-kindle-pt --conf "$T/conf" --state "$T/state" </dev/null >/dev/null 2>&1 &
    VP=$!
    "$T/fake" read veradroid-btkeys 9 > "$T/keys" 2>"$T/read.err" &
    RP=$!
    i=0; while ! grep -q ready "$T/keys" 2>/dev/null && [ $i -lt 50 ]; do sleep 0.1; i=$((i + 1)); done
    "$T/fake" watch > "$T/fake.out" 2>&1 &
    FP=$!
    wait $RP
    got=$(grep -v ready "$T/keys" | tr '\n' ' ')
    # volume map: next = 114 (VOLUMEDOWN), previous = 115 (VOLUMEUP)
    if [ "$got" = "114 114 115 114 115 " ]; then ok "watch: Right, N, P, wheel, MSC_SCAN Page Up -> next next prev next prev; Esc/F5/B/tap dropped"
    else bad "watch keys (got: $got; log: $(tr '\n' '|' < "$T/log"))"; fi
    grep -q 'strict' "$T/log" && ok "watch added as strict page turner" || bad "strict in log"
    grep -q 'key 1 dropped' "$T/log" && ok "Esc logged as dropped" || bad "Esc dropped in log"
    # Use as keyboard: empty name list + SIGHUP -> the connected watch is re-added as a keyboard clone
    printf 'BT_PT_MAP=volume\nBT_PT_NAMES=\n' > "$T/conf"
    kill -HUP $VP; sleep 1
    grep -q 'kind changed' "$T/log" && ok "SIGHUP re-adds a device whose kind changed" || bad "kind changed (log: $(tail -n 5 "$T/log" | tr '\n' '|'))"
    grep -q '^keyboard' "$T/state" && ok "watch is now a keyboard clone" || bad "keyboard after SIGHUP (state: $(cat "$T/state" 2>/dev/null))"
fi

[ $fail = 0 ] && echo "vdbtkeys-test OK" || { echo "vdbtkeys-test FAILED"; exit 1; }
