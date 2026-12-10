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
  - `bond` (making sure it is pairable): Nickel is not running, so nothing would answer the pairing request. The session registers its own `NoInputNoOutput` agent (`agent NoInputNoOutput`, `default-agent`, Just Works) and sets `pairable on` (Nickel may leave the adapter non-pairable outside its Bluetooth screen). A watcher answers the agent's prompts while the session runs: `(yes/no)` → `yes` (a watch or phone confirming a passkey, an incoming HID connection asking for authorization) and `Enter PIN code` → `0000` (older page turners / keyboards with legacy pairing). Then `pair`, then `trust` (BlueZ only accepts HID reconnects from trusted devices without asking, e.g. after sleep), then `connect`.
  - `visible` (**Make Kobo visible (2 min)** on the page): for devices that pair from their own side. The Kobo is `discoverable` (as "Kobo") and `pairable` for up to 120 s with the same agent and prompt watcher; every device that newly appears as paired is trusted and connected, and the window closes 5 s after the first one.
  - `mode MAC pt|kbd|auto` (**Use as** on long-press): saved as `BT_PT_MACS` / `BT_KBD_MACS`; `vdbtkeys` re-reads them on SIGHUP and re-adds a connected device whose kind changed. `bt.list` has two more columns: the chosen use and how the bridge treats the device right now.
  - `exitreboot auto|0`: the choice below.
  - `connect` / `disconnect` / `unbond` (`remove`) are single `bluetoothctl` calls with a time limit; nothing runs when `bluetoothd` is not running.
  - Paired list: `paired-devices` on BlueZ ≤ 5.65, `devices Paired` on 5.66+ (decided by `bluetoothctl --version`).
- **Turning Bluetooth on** from the page only powers an existing adapter (`bluetoothctl power on`). It never loads the MediaTek driver: loading it outside Nickel is what makes MTK Kobos crash-reboot later ([koreader/koreader#12739](https://github.com/koreader/koreader/issues/12739)). If there is no adapter, turn Bluetooth on once in Kobo's own settings first.

### Samsung Galaxy Watch (PPT Controller)

Samsung's PPT Controller (Tizen watches and the Wear OS version for Galaxy Watch 4 and later) makes the watch a **Bluetooth keyboard + mouse** that the other side pairs with ([Samsung support](https://www.samsung.com/us/support/answer/ANS10002920)). Because it reports a full keyboard, the bridge would normally pass its keys through unchanged as a keyboard. New in `vdbtkeys`:

- `BT_PT_NAMES` (default `watch,ppt,presenter`, case-insensitive name fragments; `--pt-names`), or **Use as → page turner** for one device: the device is a **strict page turner** even though it reports a full keyboard. PPT Controller's slideshow (PowerPoint) mode sends PowerPoint's own keys, which Samsung does not document; everything PowerPoint accepts for next / previous is handled: → ← ↓ ↑, Page Down / Up, Space, Enter, **N / P / Backspace**, and the **mouse wheel** (down = next). They are remapped like any page turner's (volume keys by default, which WeRead and most readers accept; KOReader also takes them). Everything else is dropped: **Esc** (end slideshow; Android would take it as Back and close the book), **F5** (start slideshow), **B / W** (black / white screen), letters, and touchpad clicks / movement.
- **Use as → keyboard** turns that off for one device (all keys go to Android, for typing).
- Scan-code fallback: on a Kobo Libra Colour a controller in keyboard mode produced only `EV_MSC/MSC_SCAN 0x7004b` for Page Up and no key event ([KOReader report](https://github.com/koreader/koreader/issues/12739)). The kernel sends `MSC_SCAN` only on a press when it drops the key event, so a report with a known HID usage and no `EV_KEY` is sent as a full click.

### Leaving Android with Bluetooth on

Restarting Nickel after Bluetooth has been turned on crash-reboots MTK Kobos and can remove NickelMenu (koreader#12739; Nickel is stopped and restarted by VeraDroid exactly like by KOReader). While Kobo's `btservice` is running, `framework_start` therefore does not restart Nickel; `stop.sh` finishes its cleanup (unmounts the system image) and then reboots the Kobo cleanly, showing "Restarting the Kobo (Bluetooth was on)…". Error paths that restart Nickel reboot immediately instead. The page's **Leaving Android with Bluetooth on** choice (**Restart the Kobo (safe)** / **Back to Kobo**, with a warning) sets `BT_EXIT_REBOOT`.

## 3. How to use it

1. **Kobo**: turn Bluetooth on in Kobo's settings (needed once per Kobo boot: it loads the driver). Pairing there also works (KOReader users pair page turners this way).
2. **Watch**: open **PPT Controller** on the watch and tap **Connect**, so the watch becomes visible.
3. **VeraDroid**: **Me → Settings → Network & storage → Bluetooth page turner** → **Scan** → tap the watch → accept on the watch if it asks → it pairs, is trusted and connects. If the watch does not show up, tap **Make Kobo visible (2 min)** and connect to "Kobo" from the watch.
4. In a reading app, use the slideshow arrows or the bezel (not touchpad mode). Long-press the watch in the list for **Use as** (page turner by default for watches). WeRead: turn on "turn pages with volume keys". If an app ignores volume keys, choose **Page keys** or **D-pad** on the same page; **Direction → Reversed** if it goes the wrong way.
5. Leaving Android while Bluetooth is on restarts the Kobo (see above).

Settings (`$SYS/settings.conf`, all set from the page except the name list): `BT_BRIDGE=auto|0`, `BT_PT_MAP=volume|page|dpad|raw`, `BT_PT_SWAP=0|1`, `BT_PT_MACS=` / `BT_KBD_MACS=` (Use as), `BT_EXIT_REBOOT=auto|0`, `BT_PT_NAMES=watch,ppt,presenter`.

## 4. Tested / not tested

- `tests/kobo-bt-test.sh` (Git Bash and BusyBox 1.36 applets): list / paired / connected parsing of `bluetoothctl` output with colour codes and CR, the BlueZ 5.65 / 5.66+ paired-list switch, status lines, address checks (injection rejected), settings commands, the FIFO pairing session (agent, `pairable on`, pair, trust; a passkey prompt answered `yes`; refused pairing → `error=failed`), visible mode (discoverable on / off, a device pairing from its side is trusted), Use as (`mode` moves an address between the lists, bad input ignored), the exit choice, the exit-reboot guard, and the hooks in `input.sh` / `cmd.sh` / `status.sh` / `stop.sh`.
- `tests/vdbtkeys-test.sh` (needs a C compiler; the end-to-end part needs root and `/dev/uinput`, run in WSL2): unit checks of the address lists, the Use-as order (address > name list > auto), strict keys and HID usages; then the real bridge with a fake Bluetooth "Galaxy Watch6" keyboard sending Right, Esc, F5, B, N, P, a touchpad tap, a wheel step and an MSC_SCAN-only Page Up: Android receives exactly next, next, previous, next, previous. Emptying the name list + SIGHUP turns the connected watch into a keyboard clone.
- `vdbtkeys` cross-compiles cleanly (`tools/kobo/build-vdbtkeys.sh`, static armhf). VeraHome builds with the new page.
- **Not yet tested on the device**: pairing the watch from VeraDroid with btservice's own agent also registered, the name the watch's HID device gets (expected to contain "Watch"), which keys PPT Controller sends (expected arrows or Page Down / Up; all are handled), reconnecting after the Kobo's deep sleep, and battery drain with Bluetooth on.
