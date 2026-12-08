# Bluetooth page turners, keyboards and the Samsung watch on Kobo

Added 2026-12-09 (branch `feat/kobo-bluetooth`). The Kindle design this reuses is in [bluetooth.md](bluetooth.md) (Chinese).

Goal: a Bluetooth page turner, a Bluetooth keyboard, or a **Samsung Galaxy Watch running PPT Controller** turns pages in Android apps (KOReader, WeRead, …) on the Kobo Libra Colour.

## 1. What the Kobo provides

Checked in the Kobo firmware 6.0.279225 rootfs and the Libra Colour (`monza`) kernel config:

| Piece | Kobo Libra Colour |
|---|---|
| Bluetooth stack | Standard **BlueZ 5.65**: `/usr/libexec/bluetooth/bluetoothd` (D-Bus `org.bluez`), `/usr/bin/bluetoothctl`, `/var/lib/bluetooth` |
| Driver | MediaTek combo chip; Nickel loads `/drivers/mt8113t-ntx/mt66xx/wmt_cdev_bt_bluez.ko` and powers `org.bluez.Adapter1` when Bluetooth is turned on. `btservice` runs from then on |
| Kernel | `CONFIG_BT_HIDP=y` (classic HID), `CONFIG_UHID=y` (BLE HID via bluetoothd), `CONFIG_INPUT_UINPUT=y`, `CONFIG_HID_GENERIC=y`, `CONFIG_HID_SAMSUNG=y` |
| Reconnect | `/etc/bluetooth/main.conf`: `ReconnectUUIDs` includes HID (`0x1124`), `ReconnectAttempts=10` |

A connected HID device becomes an ordinary input device (`/dev/input/eventN`, bus `0005`), on its own as well as after Nickel has been stopped (this is what KOReader page-turner guides rely on).

## 2. Design

The same as on Kindle, with BlueZ in place of Kindle's `lipc` (`host/kobo/boot/lib/bt.sh`):

```
page turner / keyboard / watch ──BR/EDR or BLE──> BlueZ + hidp/uhid ──> /dev/input/eventN (bus 0005)
                                                          │ bin/vdbtkeys grabs it (EVIOCGRAB)
                                                          ▼
   page turners: remapped on veradroid-btkeys (mknod into the container) ──> Android
   keyboards:    cloned as veradroid-btkbd (mknod into the container)       ──> Android
```

- **Key bridge** (`bluetooth/vdbtkeys.c`, unchanged design): started in the background once Android's root is in place, only if a device is paired or a Bluetooth input device is connected (`BT_BRIDGE=auto`). No process at all when nothing is paired.
- **Pairing page** (VeraHome **Me → Settings → Network & storage → Bluetooth page turner**, or the Bluetooth button in the pull-down panel): the host implements the same command protocol as on Kindle (`bt list|scan|bond|connect|disconnect|unbond|enable|disable`, results in `ctl/bt.list` / `ctl/bt.result`) with `bluetoothctl`:
  - `scan`: a `bluetoothctl` session fed through a FIFO (`scan on` only lasts as long as the client), the list is rewritten every 3 s for 18 s. Nearby devices without a name (BLE beacons, shown by BlueZ as `AA-BB-…`) are left out.
  - `bond`: Nickel is not running, so nothing would answer the pairing request: the session registers its own `NoInputNoOutput` agent (`agent NoInputNoOutput`, `default-agent`), then `pair`, then `trust` (so BlueZ lets it reconnect after sleep or going out of range), then `connect`.
  - `connect` / `disconnect` / `unbond` (`remove`) are single `bluetoothctl` calls with a time limit; nothing runs when `bluetoothd` is not running.
  - Paired list: `paired-devices` on BlueZ ≤ 5.65, `devices Paired` on 5.66+ (decided by `bluetoothctl --version`).
- **Turning Bluetooth on** from the page only powers an existing adapter (`bluetoothctl power on`). It never loads the MediaTek driver: loading it outside Nickel is what makes MTK Kobos crash-reboot later ([koreader/koreader#12739](https://github.com/koreader/koreader/issues/12739)). If there is no adapter, turn Bluetooth on once in Kobo's own settings first.

### Samsung Galaxy Watch (PPT Controller)

Samsung's PPT Controller (Tizen watches and the Wear OS version for Galaxy Watch 4 and later) makes the watch a **Bluetooth keyboard + mouse** that the other side pairs with ([Samsung support](https://www.samsung.com/us/support/answer/ANS10002920)). Because it reports a full keyboard, the bridge would normally pass its keys through unchanged as a keyboard. New in `vdbtkeys`:

- `BT_PT_NAMES` (default `watch,ppt,presenter`, case-insensitive name fragments; `--pt-names`): a full-keyboard device whose name matches is treated as a **page turner**, so its next / previous keys (→ ← ↓ ↑, Page Down / Up, Space, Enter) are remapped like any page turner's (volume keys by default, which WeRead and most readers accept; KOReader also takes them). Its touchpad (mouse) events are dropped.
- Scan-code fallback: on a Kobo Libra Colour a controller in keyboard mode produced only `EV_MSC/MSC_SCAN 0x7004b` for Page Up and no key event ([KOReader report](https://github.com/koreader/koreader/issues/12739)). The kernel sends `MSC_SCAN` only on a press when it drops the key event, so a report with a known HID usage and no `EV_KEY` is sent as a full click.

### Leaving Android with Bluetooth on

Restarting Nickel after Bluetooth has been turned on crash-reboots MTK Kobos and can remove NickelMenu (koreader#12739; Nickel is stopped and restarted by VeraDroid exactly like by KOReader). While Kobo's `btservice` is running, `framework_start` therefore does not restart Nickel; `stop.sh` finishes its cleanup (unmounts the system image) and then reboots the Kobo cleanly, showing "Restarting the Kobo (Bluetooth was on)…". Error paths that restart Nickel reboot immediately instead. `BT_EXIT_REBOOT=0` in `settings.conf` turns this off.

## 3. How to use it

1. **Kobo**: turn Bluetooth on in Kobo's settings (needed once per Kobo boot: it loads the driver). Pairing there also works (KOReader users pair page turners this way).
2. **Watch**: open **PPT Controller** on the watch and tap **Connect**, so the watch becomes visible.
3. **VeraDroid**: **Me → Settings → Network & storage → Bluetooth page turner** → **Scan** → tap the watch → it pairs, is trusted and connects.
4. In a reading app, use the watch's next / previous controls (bezel or touch). WeRead: turn on "turn pages with volume keys". If an app ignores volume keys, choose **Page keys** or **D-pad** on the same page; **Direction → Reversed** if it goes the wrong way.
5. Leaving Android while Bluetooth is on restarts the Kobo (see above).

Settings (`$SYS/settings.conf`): `BT_BRIDGE=auto|0`, `BT_PT_MAP=volume|page|dpad|raw`, `BT_PT_SWAP=0|1`, `BT_PT_NAMES=watch,ppt,presenter`, `BT_EXIT_REBOOT=auto|0`.

## 4. Tested / not tested

- `tests/kobo-bt-test.sh` (Git Bash and BusyBox 1.36 applets): list / paired / connected parsing of `bluetoothctl` output with colour codes and CR, the BlueZ 5.65 / 5.66+ paired-list switch, status lines, address checks (injection rejected), settings commands, the FIFO pairing session (agent, pair, trust; refused pairing → `error=failed`), the exit-reboot guard, and the hooks in `input.sh` / `cmd.sh` / `status.sh` / `stop.sh`.
- `vdbtkeys` cross-compiles cleanly (`tools/kobo/build-vdbtkeys.sh`, static armhf).
- **Not yet tested on the device**: pairing the watch from VeraDroid with btservice's own agent also registered, the name the watch's HID device gets (expected to contain "Watch"), which keys PPT Controller sends (expected arrows or Page Down / Up; all are handled), reconnecting after the Kobo's deep sleep, and battery drain with Bluetooth on.
