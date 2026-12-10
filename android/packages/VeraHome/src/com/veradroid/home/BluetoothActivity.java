// SPDX-License-Identifier: GPL-3.0-or-later
package com.veradroid.home;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.FileObserver;
import android.os.Handler;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Bluetooth page turner: scan, pair, connect, unpair, make the Kobo visible, choose how each device is used and which key the
 * page-turn buttons send. The Bluetooth chip and stack belong to the host (Kindle: com.lab126.btfd; Kobo: BlueZ / bluetoothctl);
 * Android has no Bluetooth service (BluetoothAdapter finds nothing), so this is only a UI: commands go to the host via the FIFO
 * ("bt scan" / "bt bond MAC" / "bt visible" / "bt mode MAC pt|kbd|auto" / "bt exitreboot auto|0" …, see host/&#42;/boot/lib/bt.sh),
 *   ctl/bt.list    name\tMAC\tpaired\tconnected[\tuse pt|kbd|auto\tkind now pt|kbd], one per line (rewritten every 3 s while scanning)
 *   ctl/bt.result  current operation: state=running|done, op, mac, ok, error, secs
 *   ctl/status     btsupported, bton, bt (key bridge running), btdev, btmap, btswap, btbridge, btexitreboot (Kobo)
 * No polling: inotify waits for the files to be replaced. The list is rebuilt as a whole (one frame) only when its content changed.
 */
public class BluetoothActivity extends Activity {
    private static final String[] MAP_V = { "volume", "page", "dpad", "raw" };
    private static final String[] MAP_L = L.a(new String[] { "Volume keys", "Page keys", "D-pad", "As is" }, new String[] { "音量键", "翻页键", "方向键", "原样" });
    private static final java.util.regex.Pattern MAC = java.util.regex.Pattern.compile("^([0-9A-F]{2}:){5}[0-9A-F]{2}$");

    private final Handler handler = new Handler();
    private LinearLayout list;
    private TextView status, power, bridge, exitLabel, exitHint;
    private View powerBtn, bridgeBtn, visibleRow;
    private Seg map, swap, exitSeg;
    private CtlWatch.Listener watch;
    private String lastList = null, lastStatus = null, lastResult = null;
    private boolean busy;              // the host is running a Bluetooth operation
    private long busySince;
    private int busySecs;
    private String busyOp = "", busyName = "";
    private final List<String[]> devices = new ArrayList<String[]>();

    static void open(Context c) {
        Intent i = new Intent(c, BluetoothActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
        c.startActivity(i);
    }

    /** The host reports this device has Kobo's Bluetooth stack (older hosts lack this key: treated as no). */
    static boolean supported() {
        return "1".equals(HostLink.kv(HostLink.CTL + "status").get("btsupported"));
    }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Window w = getWindow();
        w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.WHITE));
        w.setWindowAnimations(0);
        w.clearFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);
        root.setPadding(dp(18), dp(12), dp(18), dp(12));
        blk = Blocks.on(this);
        if (blk) Blocks.headInto(this, root, "Bluetooth / page turner", L.s("Page turner", "蓝牙翻页器"), Blocks.button(this, L.s("Scan", "扫描"), true, new View.OnClickListener() {
            @Override public void onClick(View v) { scan(); }
        }));
        else {
        LinearLayout hd = new LinearLayout(this);
        hd.setOrientation(LinearLayout.HORIZONTAL); hd.setGravity(Gravity.CENTER_VERTICAL);
        hd.addView(Icons.bar(this, Icons.Kind.BACK, 28, new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }));
        TextView t = Ui.text(this, L.s("Bluetooth page turner", "蓝牙翻页器"), 24, true); t.setPadding(dp(10), 0, 0, 0);
        hd.addView(t, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        hd.addView(Ui.button(this, L.s("Scan", "扫描"), 16, true, new View.OnClickListener() {
            @Override public void onClick(View v) { scan(); }
        }));
        root.addView(hd);
        root.addView(Ui.rule(this, 2, Color.BLACK));
        }

        // Bluetooth on/off
        LinearLayout pr = new LinearLayout(this);
        pr.setOrientation(LinearLayout.HORIZONTAL); pr.setGravity(Gravity.CENTER_VERTICAL);
        pr.setPadding(0, dp(8), 0, dp(4));
        power = Ui.text(this, "", 16, true);
        pr.addView(power, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        powerBtn = Ui.button(this, L.s("Turn on Bluetooth", "打开蓝牙"), 15, false, new View.OnClickListener() {
            @Override public void onClick(View v) {
                boolean on = "1".equals(HostLink.kv(HostLink.CTL + "status").get("bton"));
                send(on ? "disable" : "enable", null, on ? L.s("Turning Bluetooth off…", "正在关闭蓝牙…") : L.s("Turning Bluetooth on… (up to 15 s)", "正在打开蓝牙…（最多 15 秒）"));
            }
        });
        pr.addView(powerBtn);
        root.addView(pr);

        // Kobo: make the Kobo visible for devices that pair from their own side (a watch or phone app that lists hosts)
        LinearLayout vr = new LinearLayout(this);
        vr.setOrientation(LinearLayout.HORIZONTAL); vr.setGravity(Gravity.CENTER_VERTICAL);
        vr.setPadding(0, dp(2), 0, dp(4));
        vr.addView(Ui.text(this, L.s("Pairing from the other device", "从对方设备发起配对"), 15, false), new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        vr.addView(Ui.button(this, L.s("Make Kobo visible (2 min)", "让 Kobo 可被发现（2 分钟）"), 15, false, new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!"1".equals(HostLink.kv(HostLink.CTL + "status").get("bton"))) { status.setText(L.s("Bluetooth is off: tap \"Turn on Bluetooth\" above first.", "蓝牙没有打开：先点上面的“打开蓝牙”。")); return; }
                send("visible", null, L.s("The Kobo is visible as \"Kobo\" for 2 minutes: pair it from the other device now…", "Kobo 以“Kobo”的名字可被发现 2 分钟：现在在对方设备上配对…"));
            }
        }));
        visibleRow = vr;
        vr.setVisibility(HostLink.isKobo() ? View.VISIBLE : View.GONE);
        root.addView(vr);

        status = Ui.text(this, L.s("Reading…", "正在读取…"), 15, false); status.setPadding(0, dp(6), 0, dp(6));
        root.addView(status);
        root.addView(Ui.rule(this, 1, Color.BLACK));

        list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        PageScrollView sv = new PageScrollView(this);
        sv.addView(list, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));

        // Key mapping (host bt map / bt swap, written to settings.conf; the key bridge switches at once, no restart needed)
        root.addView(Ui.rule(this, 1, Color.BLACK));
        TextView ml = Ui.text(this, L.s("The page turner's \"next / previous page\" is sent to apps as", "翻页器的“下一页 / 上一页”发给应用的是"), 15, true); ml.setPadding(0, dp(10), 0, dp(6));
        root.addView(ml);
        map = new Seg(this, MAP_L, 15, new Seg.Listener() {
            @Override public void onPick(int i) { HostLink.cmd("bt map " + MAP_V[i]); }
        });
        root.addView(map);
        LinearLayout sr = new LinearLayout(this);
        sr.setOrientation(LinearLayout.HORIZONTAL); sr.setGravity(Gravity.CENTER_VERTICAL);
        sr.setPadding(0, dp(8), 0, 0);
        sr.addView(Ui.text(this, L.s("Direction", "方向"), 15, true), new LinearLayout.LayoutParams(dp(L.zh() ? 56 : 84), ViewGroup.LayoutParams.WRAP_CONTENT));
        swap = new Seg(this, L.a(new String[] { "Normal", "Reversed" }, new String[] { "正常", "反过来" }), 15, new Seg.Listener() {
            @Override public void onPick(int i) { HostLink.cmd("bt swap " + i); }
        });
        sr.addView(swap, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(sr);
        TextView mh = Ui.text(this, L.s("WeRead and other reading apps: turn on \"turn pages with volume keys\" in their reading settings. If an app ignores volume keys, switch to \"Page keys\" or \"D-pad\".",
            "微信读书等阅读应用：在阅读设置里打开“音量键翻页”。应用不认音量键时改成“翻页键”或“方向键”。"), 13, false);
        mh.setPadding(0, dp(6), 0, dp(2));
        root.addView(mh);
        LinearLayout br = new LinearLayout(this);
        br.setOrientation(LinearLayout.HORIZONTAL); br.setGravity(Gravity.CENTER_VERTICAL);
        br.setPadding(0, dp(4), 0, 0);
        bridge = Ui.text(this, "", 14, false);
        br.addView(bridge, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        bridgeBtn = Ui.button(this, L.s("Turn on", "打开"), 14, false, new View.OnClickListener() {
            @Override public void onClick(View v) { HostLink.cmd("bt bridge auto"); }
        });
        br.addView(bridgeBtn);
        root.addView(br);

        // Kobo: leaving Android while Bluetooth is on (restarting Nickel then crash-reboots MTK Kobos, koreader#12739)
        LinearLayout er = new LinearLayout(this);
        er.setOrientation(LinearLayout.HORIZONTAL); er.setGravity(Gravity.CENTER_VERTICAL);
        er.setPadding(0, dp(8), 0, 0);
        exitLabel = Ui.text(this, L.s("Leaving Android with Bluetooth on", "蓝牙开着时离开 Android"), 15, true);
        er.addView(exitLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        root.addView(er);
        exitSeg = new Seg(this, L.a(new String[] { "Restart the Kobo (safe)", "Back to Kobo" }, new String[] { "重启 Kobo（稳妥）", "直接回 Kobo" }), 15, new Seg.Listener() {
            @Override public void onPick(int i) {
                if (i == 0) { HostLink.cmd("bt exitreboot auto"); return; }
                exitSeg.select(0);
                new VeraDialog.Builder(BluetoothActivity.this).title(L.s("Back to Kobo directly?", "直接回 Kobo？"))
                        .message(L.s("On Kobos with this chip, restarting the Kobo reading screen after Bluetooth was on can crash and reboot the Kobo, and may remove NickelMenu (then copy KoboRoot.tgz into .kobo again). Restarting the Kobo instead avoids that.",
                            "这款芯片的 Kobo 在蓝牙开过之后重新打开 Kobo 阅读界面可能会崩溃重启，还可能让 NickelMenu 消失（之后要把 KoboRoot.tgz 再放进 .kobo）。改成重启 Kobo 就不会这样。"))
                        .negative(L.s("Keep restarting", "保持重启"), null)
                        .positive(L.s("Back to Kobo", "直接回 Kobo"), new Runnable() { @Override public void run() { exitSeg.select(1); HostLink.cmd("bt exitreboot 0"); } })
                        .show();
            }
        });
        root.addView(exitSeg);
        exitHint = Ui.text(this, L.s("Only while Kobo's Bluetooth is on; otherwise leaving Android goes straight back to Kobo.", "只在 Kobo 的蓝牙开着时才会这样；蓝牙关着时离开 Android 直接回 Kobo。"), 13, false);
        exitHint.setPadding(0, dp(4), 0, dp(2));
        root.addView(exitHint);
        boolean kobo = HostLink.isKobo();
        er.setVisibility(kobo ? View.VISIBLE : View.GONE); exitSeg.setVisibility(kobo ? View.VISIBLE : View.GONE); exitHint.setVisibility(kobo ? View.VISIBLE : View.GONE);

        setContentView(root);
        w.setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);

        renderStatus(true);
        renderList(read("bt.list"));
        watch = new CtlWatch.Listener() {
            @Override public void onCtl(final String path) {
                if (!"bt.list".equals(path) && !"bt.result".equals(path) && !"status".equals(path)) return;
                handler.post(new Runnable() { @Override public void run() { changed(path); } });
            }
        };
        CtlWatch.add(watch);
        // An operation still unfinished (e.g. left during a scan and came back): keep showing its progress
        File rf = new File(HostLink.CTL + "bt.result");
        Map<String, String> r = HostLink.kv(rf.getPath());
        if ("running".equals(r.get("state")) && System.currentTimeMillis() - rf.lastModified() < (HostLink.num(r, "secs", 30) + 5) * 1000L) result();
        else status.setText("");
        HostLink.cmd("status");
        HostLink.cmd("bt list");
        // Host did not answer status (older host): judge from the existing files after a few seconds
        handler.postDelayed(new Runnable() { @Override public void run() { renderStatus(true); } }, 5000);
    }

    @Override protected void onDestroy() {
        if (watch != null) CtlWatch.remove(watch);
        handler.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    private void changed(String file) {
        if (isFinishing()) return;
        if ("bt.list".equals(file)) renderList(read("bt.list"));
        else if ("bt.result".equals(file)) result();
        else renderStatus(false);
    }

    // ---- host status: Bluetooth on/off, key bridge, mapping ----
    private void renderStatus(boolean initial) {
        Map<String, String> st = HostLink.kv(HostLink.CTL + "status");
        String key = new java.util.TreeMap<String, String>(st).toString();
        if (key.equals(lastStatus) && !initial) return;
        lastStatus = key;
        String sup = st.get("btsupported");
        if (sup == null) {
            power.setText(L.s("The host is too old to pair from here", "宿主程序太旧，不支持在这里配对"));
            powerBtn.setVisibility(View.GONE);
            status.setText(L.s("Please update VeraDroid first, or go back to Kobo and pair in \"Settings → Bluetooth devices\".", "请先更新 VeraDroid；或回到 Kobo，在“设置 → 蓝牙设备”里配对。"));
            return;
        }
        if (!"1".equals(sup)) {
            power.setText(L.s("This Kobo has no Bluetooth", "这台 Kobo 没有蓝牙"));
            powerBtn.setVisibility(View.GONE);
            return;
        }
        boolean on = "1".equals(st.get("bton"));
        set(power, on ? L.s("Bluetooth: on", "蓝牙：已打开") : L.s("Bluetooth: off", "蓝牙：已关闭"));
        ((android.widget.Button) powerBtn).setText(on ? L.s("Turn off", "关闭") : L.s("Turn on Bluetooth", "打开蓝牙"));
        powerBtn.setVisibility(View.VISIBLE);
        String m = st.get("btmap");
        int mi = 0;
        for (int i = 0; i < MAP_V.length; i++) if (MAP_V[i].equals(m)) mi = i;
        map.select(mi);
        swap.select("1".equals(st.get("btswap")) ? 1 : 0);
        exitSeg.select("0".equals(st.get("btexitreboot")) ? 1 : 0);
        String dev = st.get("btdev"), names = "";
        if (dev != null && dev.length() > 0) {
            for (String d : dev.split(",")) {
                int c = d.indexOf(':');
                String n = c >= 0 ? d.substring(c + 1) : d;
                if (n.equals("kindle-input-pt")) n = L.s("Kobo page turner", "Kobo 翻页器");
                names += (names.length() > 0 ? L.s(", ", "、") : "") + n;
            }
        }
        String bb = st.get("btbridge");
        if ("1".equals(st.get("bt"))) {
            set(bridge, names.length() > 0 ? L.s("Key forwarding: running, receiving from ", "按键转发：运行中，正在接收 ") + names
                : L.s("Key forwarding: running, waiting for the page turner (press one of its keys)", "按键转发：运行中，等翻页器连上（按一下它的键）"));
            bridgeBtn.setVisibility(View.GONE);
        } else if ("0".equals(bb)) {
            set(bridge, L.s("Key forwarding: off", "按键转发：已关闭"));
            bridgeBtn.setVisibility(View.VISIBLE);
        } else {
            set(bridge, L.s("Key forwarding: not started (starts automatically after pairing or connecting a page turner)", "按键转发：未启动（配对或连上翻页器后自动启动）"));
            bridgeBtn.setVisibility(View.GONE);
        }
    }

    // ---- device list ----
    private void renderList(String raw) {
        if (raw.equals(lastList)) return;
        lastList = raw;
        devices.clear();
        for (String l : raw.split("\n")) {
            String[] f = l.split("\t", -1);
            if (f.length < 4 || !MAC.matcher(f[1]).matches()) continue;
            devices.add(f);
        }
        list.removeAllViews();
        int np = 0, nn = 0;
        for (String[] d : devices) if ("1".equals(d[2])) np++; else nn++;
        header(L.s("Paired", "已配对"));
        if (np == 0) hint(L.s("No paired devices yet.", "还没有配对过的设备。"));
        for (String[] d : devices) if ("1".equals(d[2])) list.addView(row(d));
        header(L.s("Nearby devices", "附近的设备"));
        if (nn == 0) hint(busy && "scan".equals(busyOp) ? L.s("Searching…", "正在找…")
            : L.s("Put the page turner in pairing mode (usually hold the power or pair key for a few seconds until the light blinks fast), then tap \"Scan\" at top right.",
                "让翻页器进入配对模式（多数是长按开关键或配对键几秒，指示灯快闪），再点右上角“扫描”。"));
        for (String[] d : devices) if (!"1".equals(d[2])) list.addView(row(d));
        if (HostLink.isKobo()) hint(L.s("Samsung Galaxy Watch: open PPT Controller on the watch and tap Connect, then tap \"Scan\" here and tap the watch (accept on the watch if it asks). Use the slideshow arrows or the bezel to turn pages; touchpad mode is not used. If the watch does not show up, tap \"Make Kobo visible\" and connect from the watch.",
            "三星 Galaxy Watch：在手表上打开 PPT Controller 并点“连接”，然后在这里点“扫描”、点手表（手表上询问时点同意）。用幻灯片的左右箭头或旋转表圈翻页；不使用触控板模式。找不到手表时点“让 Kobo 可被发现”，再从手表上连接。"));
        hint(L.s("Tap a device to pair / connect; tap a connected device to disconnect; long-press a paired device for \"Use as\" and unpairing.", "点设备：配对 / 连接；点已连接的设备：断开；长按已配对的设备：选择“用作”或取消配对。"));
    }

    private boolean blk;

    private void header(String s) {
        if (blk) {
            TextView h = Blocks.header(this, s);
            LinearLayout.LayoutParams lp = Blocks.gap(this, 12);
            lp.bottomMargin = dp(2);
            list.addView(h, lp);
            return;
        }
        TextView h = Ui.text(this, s, 14, true);
        h.setPadding(0, dp(14), 0, dp(4));
        list.addView(h);
    }

    private void hint(String s) {
        TextView t = Ui.text(this, s, 14, false);
        t.setPadding(0, dp(8), 0, dp(8));
        list.addView(t);
    }

    private View row(final String[] d) {
        final String name = d[0], mac = d[1];
        final boolean paired = "1".equals(d[2]), conn = "1".equals(d[3]);
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(dp(4), dp(12), dp(4), dp(12));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView tn = Ui.text(this, name, 19, conn);
        tn.setSingleLine(true);
        tn.setEllipsize(android.text.TextUtils.TruncateAt.END);
        col.addView(tn);
        final String use = d.length > 4 ? d[4] : "";
        String kind = d.length > 5 ? d[5] : "";
        String how = "pt".equals(use) ? L.s("Page turner", "翻页器") : "kbd".equals(use) ? L.s("Keyboard", "键盘")
            : !paired || use.length() == 0 ? "" : "kbd".equals(kind) ? L.s("Auto: keyboard", "自动：键盘") : "pt".equals(kind) ? L.s("Auto: page turner", "自动：翻页器") : L.s("Auto", "自动");
        col.addView(Ui.text(this, how.length() > 0 ? mac + "  ·  " + how : mac, 13, false));
        line.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1));
        line.addView(Ui.text(this, conn ? L.s("Connected", "已连接") : paired ? L.s("Not connected · tap to connect", "未连接 · 点击连接") : L.s("Tap to pair", "点击配对"), 16, conn));
        r.addView(line);
        r.addView(blk ? Blocks.hair(this) : Ui.rule(this, 1, Color.BLACK));
        if (blk) Blocks.fast(r);
        r.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (!paired) send("bond " + mac, name, L.s("Pairing ", "正在配对 ") + name + L.s("… (up to 45 s; some page turners need a key press first)", "…（最多 45 秒；有的翻页器要先按一下键）"));
                else if (!conn) send("connect " + mac, name, L.s("Connecting ", "正在连接 ") + name + L.s("… (if nothing happens, press a key on the page turner)", "…（没反应就按一下翻页器的键）"));
                else new VeraDialog.Builder(BluetoothActivity.this).title(name).message(L.s("Connected. After disconnecting, pressing a key on the page turner usually reconnects it.", "已连接。断开后按翻页器的键通常会自己再连上。"))
                        .negative(L.s("Cancel", "取消"), null)
                        .positive(L.s("Disconnect", "断开"), new Runnable() { @Override public void run() { send("disconnect " + mac, name, L.s("Disconnecting ", "正在断开 ") + name + "…"); } })
                        .show();
            }
        });
        if (paired) r.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                if (use.length() == 0) { unpair(name, mac); return true; }   // older host without "Use as"
                final String[] vals = { "pt", "kbd", "auto" };
                int sel = "pt".equals(use) ? 0 : "kbd".equals(use) ? 1 : 2;
                new VeraDialog.Builder(BluetoothActivity.this).title(name)
                        .items(L.a(new String[] { "Use as page turner (next / previous only: watch, presenter)", "Use as keyboard (all keys, for typing)", "Automatic (by device type)", "Unpair…" },
                                new String[] { "用作翻页器（只传下一页 / 上一页：手表、翻页笔）", "用作键盘（所有按键，用来打字）", "自动（按设备类型）", "取消配对…" }), new VeraDialog.OnPick() {
                            @Override public void onPick(int i) {
                                if (i == 3) { unpair(name, mac); return; }
                                HostLink.cmd("bt mode " + mac + " " + vals[i]);
                                status.setText(name + L.s(": ", "：") + (i == 0 ? L.s("used as a page turner", "用作翻页器") : i == 1 ? L.s("used as a keyboard", "用作键盘") : L.s("automatic", "自动")));
                            }
                        }).selected(sel)
                        .negative(L.s("Cancel", "取消"), null)
                        .show();
                return true;
            }
        });
        return r;
    }

    private void unpair(final String name, final String mac) {
        new VeraDialog.Builder(BluetoothActivity.this).title(L.s("Unpair", "取消配对"))
                .message(L.s("Unpair \"", "取消和“") + name + L.s("\"? To use it again you must pair again (the page turner has to enter pairing mode again).", "”的配对？以后要用得重新配对（翻页器要再进入配对模式）。"))
                .negative(L.s("No", "不了"), null)
                .positive(L.s("Unpair", "取消配对"), new Runnable() { @Override public void run() { send("unbond " + mac, name, L.s("Unpairing ", "正在取消配对 ") + name + "…"); } })
                .show();
    }

    // ---- operations ----
    private void scan() {
        Map<String, String> st = HostLink.kv(HostLink.CTL + "status");
        if (st.get("btsupported") == null) { status.setText(L.s("The host is too old to scan. Please update VeraDroid first.", "宿主程序太旧，不支持扫描。请先更新 VeraDroid。")); return; }
        if (!"1".equals(st.get("bton"))) { status.setText(L.s("Bluetooth is off: tap \"Turn on Bluetooth\" above first.", "蓝牙没有打开：先点上面的“打开蓝牙”。")); return; }
        send("scan", null, L.s("Scanning for nearby devices…", "正在扫描附近的设备…"));
    }

    private void send(String cmd, String name, String msg) {
        if (busy && System.currentTimeMillis() - busySince < (busySecs + 10) * 1000L) {
            status.setText(L.s("Please wait for the current operation to finish (", "请等当前操作做完（") + opName(busyOp) + L.s(")", "）"));
            return;
        }
        String[] p = cmd.split(" ");
        if (p.length > 1 && !MAC.matcher(p[1]).matches()) { status.setText(L.s("Invalid device address", "设备地址不对")); return; }
        busy = true; busySince = System.currentTimeMillis(); busySecs = "scan".equals(p[0]) ? 18 : 45;
        busyOp = p[0]; busyName = name == null ? "" : name;
        status.setText(msg);
        HostLink.cmd("bt " + cmd);
        tick();
    }

    /** Progress: update the seconds in the status line every 3 s (e-ink refreshes only that line); stops when the host writes the result. */
    private final Runnable ticker = new Runnable() { @Override public void run() { tick(); } };
    private void tick() {
        handler.removeCallbacks(ticker);
        if (!busy) return;
        int s = (int) ((System.currentTimeMillis() - busySince) / 1000);
        if (s > busySecs + 15) {   // the host never answered: stop waiting
            busy = false;
            status.setText(opName(busyOp) + L.s(": no response. The host may be too old, or Kobo's Bluetooth service is not responding.", "没有回应。宿主程序可能太旧，或 Kobo 的蓝牙服务没响应。"));
            return;
        }
        if (s >= 3) {
            String base = status.getText().toString().replaceAll("(（已等 \\d+ 秒）| \\(waited \\d+ s\\))$", "");
            status.setText(base + L.s(" (waited ", "（已等 ") + (s / 3 * 3) + L.s(" s)", " 秒）"));
        }
        handler.postDelayed(ticker, 3000);
    }

    private void result() {
        Map<String, String> r = HostLink.kv(HostLink.CTL + "bt.result");
        String key = new java.util.TreeMap<String, String>(r).toString();
        if (key.equals(lastResult)) return;
        lastResult = key;
        String op = r.get("op") == null ? "" : r.get("op");
        String name = nameOf(r.get("mac"));
        if ("running".equals(r.get("state"))) {
            // The host has started (possibly started by someone else before this page opened): wait for the duration the host gives
            if (!busy) { busy = true; busySince = System.currentTimeMillis(); busyOp = op; status.setText(opName(op) + L.s(" in progress…", "中…")); }
            busySecs = HostLink.num(r, "secs", busySecs);
            tick();
            return;
        }
        boolean wasBusy = busy;
        busy = false;
        handler.removeCallbacks(ticker);
        boolean ok = "1".equals(r.get("ok"));
        String e = r.get("error") == null ? "" : r.get("error");
        String msg;
        if ("busy".equals(e)) { msg = L.s("The host is busy with another Bluetooth operation; please wait and try again.", "宿主正在做另一项蓝牙操作，请稍等再试。"); busy = wasBusy; }
        else if ("off".equals(e)) msg = L.s("Bluetooth is off: tap \"Turn on Bluetooth\" above first.", "蓝牙没有打开：先点上面的“打开蓝牙”。");
        else if ("unsupported".equals(e)) msg = L.s("This Kobo has no Bluetooth.", "这台 Kobo 没有蓝牙。");
        else if ("lipc".equals(e)) msg = L.s("Kobo's Bluetooth service is not responding; please try again later. If it keeps failing, turn Bluetooth off and on in Kobo's settings.", "Kobo 的蓝牙服务没有响应，请稍后再试；一直不行就回 Kobo 的设置里关开一次蓝牙。");
        else if ("badmac".equals(e)) msg = L.s("Invalid device address.", "设备地址不对。");
        else if ("scan".equals(op)) msg = ok ? L.s("Scan finished: found ", "扫描完成：找到 ") + devices.size() + L.s(" devices. If the page turner is missing, put it in pairing mode again and scan again.", " 个设备。没看到翻页器就让它重新进入配对模式再扫一次。") : L.s("Scan failed.", "扫描失败。");
        else if ("bond".equals(op)) {
            if (ok) msg = L.s("Paired and connected: ", "已配对并连接：") + name + L.s(". Open a reading app and try the page turner.", "。打开阅读应用按翻页器试试。");
            else if ("notconnected".equals(e)) msg = L.s("Paired: ", "已配对：") + name + L.s(". Press a key on the page turner to connect it.", "。按一下翻页器的键让它连上。");
            else if ("failed".equals(e)) msg = L.s("Pairing failed: ", "配对失败：") + name + L.s(" refused to pair. Put it in pairing mode again and tap once more.", " 拒绝了配对。让它重新进入配对模式再点一次。");
            else msg = L.s("Pairing timed out: make sure ", "配对超时：确认 ") + name + L.s(" is in pairing mode (light blinking fast) and tap again.", " 在配对模式（指示灯快闪），再点一次。");
        }
        else if ("connect".equals(op)) msg = ok ? L.s("Connected: ", "已连接：") + name : "notpaired".equals(e) ? L.s("Not paired yet: tap it to pair first.", "还没配对，先点它配对。")
            : L.s("Could not connect ", "没连上 ") + name + L.s(": press a key on the page turner to wake it, then tap again.", "：按一下翻页器的键唤醒它，再点一次。");
        else if ("disconnect".equals(op)) msg = ok ? L.s("Disconnected: ", "已断开：") + name : L.s("Disconnect timed out.", "断开超时。");
        else if ("visible".equals(op)) {
            int cnt = HostLink.num(r, "count", 0);
            String nm = nameOf(r.get("mac"));
            msg = !ok ? L.s("Could not make the Kobo visible; turn Bluetooth off and on in Kobo's settings and try again.", "没能让 Kobo 可被发现；在 Kobo 设置里把蓝牙关掉再打开后重试。")
                : cnt > 0 ? L.s("Paired and trusted: ", "已配对并信任：") + nm + L.s(". Open a reading app and try it.", "。打开阅读应用试试。")
                : L.s("Nothing paired in 2 minutes. On the watch: PPT Controller → Connect, then pick \"Kobo\"; or tap \"Scan\" here instead.", "2 分钟内没有设备配对。手表上：PPT Controller → 连接，再选“Kobo”；或者改在这里点“扫描”。");
        }
        else if ("unbond".equals(op)) msg = ok ? L.s("Unpaired: ", "已取消配对：") + name : L.s("Unpairing timed out; please try again.", "取消配对超时，请再试一次。");
        else if ("power".equals(op)) msg = ok ? ("1".equals(r.get("on")) ? L.s("Bluetooth is on.", "蓝牙已打开。") : L.s("Bluetooth is off.", "蓝牙已关闭。")) : L.s("Bluetooth on/off did not respond; please try in Kobo's settings.", "蓝牙开关没有响应，请回 Kobo 的设置里试试。");
        else msg = "";
        status.setText(msg);
        HostLink.cmd("status");
    }

    private String nameOf(String mac) {
        if (mac == null) return "";
        for (String[] d : devices) if (d[1].equals(mac)) return d[0];
        return busyName.length() > 0 ? busyName : mac;
    }

    private static String opName(String op) {
        if ("scan".equals(op)) return L.s("Scan", "扫描");
        if ("visible".equals(op)) return L.s("Visible for pairing", "可被发现");
        if ("bond".equals(op)) return L.s("Pairing", "配对");
        if ("connect".equals(op)) return L.s("Connecting", "连接");
        if ("disconnect".equals(op)) return L.s("Disconnecting", "断开");
        if ("unbond".equals(op)) return L.s("Unpairing", "取消配对");
        if ("enable".equals(op) || "disable".equals(op) || "power".equals(op)) return L.s("Bluetooth on/off", "开关蓝牙");
        return L.s("Bluetooth operation", "蓝牙操作");
    }

    private static void set(TextView t, String s) { if (!s.contentEquals(t.getText())) t.setText(s); }

    private String read(String name) {
        StringBuilder sb = new StringBuilder();
        try {
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(HostLink.CTL + name), "UTF-8"));
            String l;
            while ((l = r.readLine()) != null) sb.append(l).append('\n');
            r.close();
        } catch (Exception ignored) { }
        return sb.toString();
    }

    private int dp(int v) { return Ui.dp(this, v); }

    @Override public void onBackPressed() { finish(); }
}
