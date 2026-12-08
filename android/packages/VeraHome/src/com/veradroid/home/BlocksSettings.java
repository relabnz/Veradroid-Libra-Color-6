package com.veradroid.home;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.os.Build;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Settings pages under Me in the blocks style: "‹ value ›" steppers and block level bars instead of sliders; a few
 * groups with header bars per page. Only the most used options live here, with the existing pref keys and host settings
 * keys (KFB_SMOOTH / KFB_FLASH / KFB_CONTRAST / KFB_INVERT / RETURN_MODE / TIME_12_24, and the light / warmth / sleeptime
 * commands); everything else is reached via "More…" at the bottom of each page, in the matching classic settings category.
 */
final class BlocksSettings {
    private final BlocksHome h;
    private final HomeActivity a;
    private final SharedPreferences prefs;

    static final String[] SMOOTH_L = L.a(new String[] { "Custom", "Smooth", "Balanced", "Quality" }, new String[] { "跟随", "流畅", "均衡", "画质" });
    static final String[] FLASH_L = L.a(new String[] { "Off", "Every page", "3 pages", "6 pages", "8 pages", "10 pages", "20 pages" },
        new String[] { "不按页数", "每页", "3 页", "6 页", "8 页", "10 页", "20 页" });
    static final String[] FLASH_V = { "0", "1", "3", "6", "8", "10", "20" };
    static final String[] CONTRAST_L = L.a(new String[] { "1.0 Soft", "1.3 Standard", "1.6 Darker", "1.9 Very dark", "2.2 Darkest" },
        new String[] { "1.0 柔和", "1.3 标准", "1.6 较黑", "1.9 很黑", "2.2 最黑" });
    static final String[] CONTRAST_V = { "1.0", "1.3", "1.6", "1.9", "2.2" };
    static final String[] SLEEP_L = L.a(new String[] { "5 min", "10 min", "15 min", "30 min", "1 h", "Never" },
        new String[] { "5 分钟", "10 分钟", "15 分钟", "30 分钟", "1 小时", "永不" });
    static final int[] SLEEP_S = { 300, 600, 900, 1800, 3600, 0 };
    static final String[] RETURN_L = L.a(new String[] { "Suspend", "Close" }, new String[] { "挂起", "关闭" });
    static final String[] RETURN_V = { "freeze", "off" };
    static final String[] TIME_L = L.a(new String[] { "Follow Kobo", "24-hour", "12-hour" }, new String[] { "跟随 Kobo", "24 小时", "12 小时" });
    static final String[] TIME_V = { "auto", "24", "12" };
    static final String[] MODE_L = L.a(new String[] { "Balanced", "Best grays", "Fastest", "Auto" }, new String[] { "均衡", "灰度最准", "最快", "自动" });
    static final String[] MODE_V = { "0", "1", "2", "3" };
    static final String[] DARKCRUSH_L = L.a(new String[] { "Off", "Light", "Standard", "Strong" }, new String[] { "关", "轻", "标准", "强" });
    static final String[] DARKCRUSH_V = { "0", "24", "36", "48" };
    static final String[] FONTGAMMA_L = L.a(new String[] { "Off", "Light", "Medium", "Strong" }, new String[] { "关", "轻度", "适中", "浓郁" });
    static final String[] FONTGAMMA_V = { "0", "1", "2", "3" };
    static final String[] KEYLONG_L = L.a(new String[] { "Off", "Full refresh", "Back", "Quick panel", "Home", "Switch apps", "Front light on/off", "Front light +", "Front light −", "Screenshot", "Wi-Fi on/off", "Sleep now", "Back to Kobo" },
        new String[] { "关", "全刷消残影", "返回", "快捷面板", "回桌面", "切换应用", "开关前光", "前光调亮", "前光调暗", "截屏", "开关Wi-Fi", "立即休眠", "返回Kobo" });
    static final String[] KEYLONG_V = { "none", "clear", "back", "panel", "home", "switch", "frontlight", "light+", "light-", "screenshot", "wifi", "sleep", "kindle" };
    static final String[] KEYLONG_MS_L = L.a(new String[] { "0.35 s", "0.5 s", "0.7 s", "1.0 s" }, new String[] { "0.35 秒", "0.5 秒", "0.7 秒", "1.0 秒" });
    static final String[] KEYLONG_MS_V = { "350", "500", "700", "1000" };
    static final String[] FLTO_L = L.a(new String[] { "Off", "1 min", "2 min", "3 min", "5 min", "10 min" }, new String[] { "关", "1 分钟", "2 分钟", "3 分钟", "5 分钟", "10 分钟" });
    static final String[] FLTO_V = { "0", "60", "120", "180", "300", "600" };
    static final String[] IDLECAP_L = L.a(new String[] { "Off", "10 s (default)", "20 s", "30 s" }, new String[] { "关", "10 秒（默认）", "20 秒", "30 秒" });
    static final String[] IDLECAP_V = { "0", "10000", "20000", "30000" };
    static final String[] ROTATE_L = L.a(new String[] { "Portrait 0°", "Upside down 180°", "Landscape 90°", "Landscape 270°" }, new String[] { "竖屏 0°", "倒过来 180°", "横屏 90°", "横屏 270°" });
    static final String[] ROTATE_V = { "0", "180", "90", "270" };
    static final String[] REAGL_L = L.a(new String[] { "30%", "Page turn (default)", "Half", "70%", "Nearly full" }, new String[] { "三成", "翻页（默认）", "一半", "七成", "接近整屏" });
    static final String[] REAGL_V = { "30", "35", "50", "70", "85" };
    static final String[] SETTLE_L = L.a(new String[] { "Off", "Fast 50 ms", "Standard 120 ms", "Strong 250 ms" }, new String[] { "关", "快 50ms", "标准 120ms", "强 250ms" });
    static final String[] SETTLE_V = { "0", "50", "120", "250" };
    static final String[] ANIMSTEP_L = L.a(new String[] { "Fastest (4 steps)", "Fast (6 steps)", "Standard (8 steps)", "Fine (12 steps)", "Slow (24 steps)" },
        new String[] { "极速（4 步）", "快（6 步）", "标准（8 步）", "细腻（12 步）", "慢（24 步）" });
    static final String[] ANIMSTEP_V = { "4", "6", "8", "12", "24" };
    static final String[] ANIMDIR_L = L.a(new String[] { "Follow gesture", "Swipe left", "Swipe right", "Swipe up", "Swipe down" }, new String[] { "跟随手势", "左滑", "右滑", "上滑", "下滑" });
    static final String[] ANIMDIR_V = { "1", "2", "3", "4", "5" };
    static final String[] DITHER_L = L.a(new String[] { "Off", "Floyd", "Atkinson", "Ordered" }, new String[] { "关", "Floyd", "Atkinson", "有序点阵" });
    static final String[] DITHER_V = { "0", "1", "2", "3" };
    static final String[] DNS_L = L.a(new String[] { "Auto", "Alibaba DNS", "Tencent DNS", "Google DNS" }, new String[] { "自动", "阿里 DNS", "腾讯 DNS", "Google DNS" });
    static final String[] DNS_V = { "auto", "aliyun", "tencent", "google" };
    static final String[] XFER_IDLE_L = L.a(new String[] { "15 min", "30 min", "1 h" }, new String[] { "15 分钟", "30 分钟", "1 小时" });
    static final int[] XFER_IDLE_V = { 15, 30, 60 };
    static final String[] GCN_L = L.a(new String[] { "Off", "Every 20", "Every 30", "Every 50" }, new String[] { "关", "20 次", "30 次", "50 次" });
    static final String[] GCN_V = { "0", "20", "30", "50" };
    static final String[] FONT_L = L.a(new String[] { "Small", "Standard", "Large", "Extra large" }, new String[] { "小", "标准", "大", "特大" });
    static final float[] FONT_S = { 0.85f, 1.0f, 1.15f, 1.3f };

    BlocksSettings(BlocksHome home) { h = home; a = home.a; prefs = home.prefs; }

    private int dp(int v) { return Ui.dp(a, v); }

    static final String[] CAT_EN = { "Wi-Fi & Bluetooth", "Display & refresh", "Gestures", "Apps & home", "Transfer", "Device & manage", "About" };

    String sig(int key) {
        if (BlocksHome.isCat(key)) {
            int t = key - BlocksHome.S_CATS - 1;
            // the About page shows free memory: recomputed every minute; others use the settings file + prefs (same signature as the classic settings page)
            return a.settingsSig() + (t == HomeActivity.CAT_ABOUT_ ? "|" + System.currentTimeMillis() / 60000 : "");
        }
        Map<String, String> st = HostLink.kv(HostLink.CTL + "status");
        String cfg = new java.util.TreeMap<String, String>(HostLink.kv(HostLink.KFB + "settings")).toString();
        switch (key) {
        case BlocksHome.S_DISPLAY: return cfg + AppFont.user(a) + st.get("light") + st.get("warmth") + st.get("lightmax") + st.get("haslight") + st.get("haswarmth");
        case BlocksHome.S_DISPLAY_ADV: return cfg + "|" + prefs.getBoolean("flashui", false) + "|" + prefs.getString("system_font_name", "") + "|" + prefs.getBoolean("system_font_all", true);
        case BlocksHome.S_CONTROLS: return cfg;
        case BlocksHome.S_POWER: return cfg + st.get("sleep") + prefs.getBoolean("clock12", false) + "|" + prefs.getInt(Cleaner.LIMIT_KEY, Cleaner.defaultLimit()) + "|" + java.util.Calendar.getInstance().get(java.util.Calendar.DAY_OF_YEAR);
        case BlocksHome.S_STORAGE: return cfg + "|" + st.get("wifi") + "|" + st.get("lanip") + "|" + st.get("ssh") + "|" + Transfer.get(a).running() + "|" + prefs.getInt("xfer_idle", 30) + "|" + AdbWifi.on() + "|" + BlocksHome.storageUsed();
        case BlocksHome.S_UI: return prefs.getString("name", "Colorful You") + "|" + prefs.getString("quick", "") + "|" + prefs.getString("panelname", "") + "|" + Fonts.weight(a) + "|" + Blocks.caps(a) + "|" + Blocks.anim(a) + "|" + Blocks.on(a);
        case BlocksHome.S_CARDS: return prefs.getString(BlocksCards.KEY, BlocksCards.DEFAULT) + prefs.getString("blk_quick", "") + prefs.getString("blk_readers", "") + a.appsVersion();
        default: return prefs.getString("name", "Colorful You") + "|" + (System.currentTimeMillis() / 60000);
        }
    }

    View build(int key) {
        if (BlocksHome.isCat(key)) {
            int t = key - BlocksHome.S_CATS - 1;
            return shell(t < 0 ? "All settings" : CAT_EN[t], HomeActivity.catName(t), (LinearLayout) a.blocksCategory(t));
        }
        switch (key) {
        case BlocksHome.S_DISPLAY: return display();
        case BlocksHome.S_DISPLAY_ADV: return displayAdv();
        case BlocksHome.S_CONTROLS: return controls();
        case BlocksHome.S_POWER: return power();
        case BlocksHome.S_STORAGE: return storage();
        case BlocksHome.S_UI: return appearance();
        case BlocksHome.S_CARDS: return cards();
        default: return about();
        }
    }

    /** Settings page shell: title area (Back block on the right) + scrollable content. */
    private LinearLayout shell(String en, String zh, LinearLayout content) {
        LinearLayout pg = new LinearLayout(a);
        pg.setOrientation(LinearLayout.VERTICAL);
        pg.addView(Blocks.pageHead(a, en, zh, Blocks.squareButton(a, Icons.Kind.BACK, new View.OnClickListener() {
            @Override public void onClick(View v) { h.back(); }
        })));
        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        sv.setTag(BlocksHome.SCROLL_TAG);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.setSmoothScrollingEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(content, new android.widget.ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        pg.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return pg;
    }

    private LinearLayout content() {
        LinearLayout l = new LinearLayout(a);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setPadding(dp(16), 0, dp(16), dp(8));
        return l;
    }

    /** A group: header bar + frame, rows separated by thin rules. */
    private LinearLayout group(LinearLayout content, String title) {
        LinearLayout g = new LinearLayout(a);
        g.setOrientation(LinearLayout.VERTICAL);
        g.setBackground(Blocks.frame(a));
        int st = Blocks.stroke(a), sh = Blocks.shade(a);
        g.setPadding(st, st, st + sh, st + sh);
        g.addView(Blocks.header(a, title));
        content.addView(g, Blocks.gap(a, content.getChildCount() == 0 ? 4 : 14));
        return g;
    }

    private void add(LinearLayout g, View row) {
        if (g.getChildCount() > 1) g.addView(Blocks.hair(a));
        g.addView(row, Blocks.match());
    }

    /** A row with the label on the left and a wide control (level bar / segments) filling the right. */
    private LinearLayout wideRow(String zh, String en, View control) {
        LinearLayout r = new LinearLayout(a);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(12), dp(8), dp(10), dp(8));
        r.setMinimumHeight(dp(60));
        LinearLayout left = new LinearLayout(a);
        left.setOrientation(LinearLayout.VERTICAL);
        left.addView(Ui.text(a, zh, 17, true));
        left.addView(Blocks.cap(a, en));
        r.addView(left, Blocks.lp(dp(104), ViewGroup.LayoutParams.WRAP_CONTENT));
        r.addView(control, Blocks.weight(1));
        return r;
    }

    private static int idx(String[] vals, String cur, int def) {
        for (int i = 0; i < vals.length; i++) if (vals[i].equals(cur)) return i;
        return def;
    }

    private void host(String kv) { if (!HostLink.settings(kv + "\n")) VeraToast.show(a, L.s("Could not save", "保存失败")); }

    private View toggle(boolean on, Icons.Toggle.Listener l) { return new Blocks.Switch(a, on, l); }

    // ------------------------------------------------------------------ 1. display and reading quality

    private View display() {
        LinearLayout c = content();
        final Map<String, String> st = HostLink.kv(HostLink.CTL + "status");
        final Map<String, String> cfg = HostLink.kv(HostLink.KFB + "settings");
        // Language / 语言: labelled in both languages so it can be found whichever one is active; VeraHome restarts to apply it
        LinearLayout lg = group(c, "Language / 语言");
        final String[] langs = { L.EN, L.ZH };
        add(lg, Blocks.row(a, "Language / 语言", "English · 中文", new Blocks.Stepper(a, new String[] { L.name(L.EN), L.name(L.ZH) }, L.zh() ? 1 : 0, new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { L.set(a, langs[i]); } })));
        LinearLayout g = group(c, L.s("Refresh & quality", "刷新与画质"));
        int sm = Math.max(0, Math.min(3, HostLink.num(cfg, "KFB_SMOOTH", 0)));
        LinearLayout smRow = new LinearLayout(a);
        smRow.setOrientation(LinearLayout.VERTICAL);
        smRow.setPadding(dp(12), dp(8), dp(10), dp(10));
        smRow.addView(Ui.text(a, L.s("Refresh profile", "刷新档位"), 17, true));
        smRow.addView(Blocks.cap(a, "Refresh profile"));
        TextView smHint = Ui.text(a, L.s("Smooth: fast update, then fill in grays · Balanced: one pass · Quality: cleanest (Custom = use advanced display settings)",
            "流畅：先快刷再补灰度 · 均衡：一次刷完 · 画质：最干净（跟随 = 用高级显示设置）"), 12, false);
        smHint.setPadding(0, dp(2), 0, dp(6));
        smRow.addView(smHint);
        smRow.addView(new Blocks.SegBar(a, SMOOTH_L, sm, new Blocks.SegBar.Listener() { @Override public void onPick(int i) { host("KFB_SMOOTH=" + i); } }), Blocks.match());
        add(g, smRow);
        add(g, Blocks.row(a, L.s("Full refresh period", "全刷周期"), "Full refresh period", new Blocks.Stepper(a, FLASH_L, idx(FLASH_V, cfg.get("KFB_FLASH"), 3), new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { host("KFB_FLASH=" + FLASH_V[i]); } })));
        add(g, Blocks.row(a, L.s("Contrast", "对比度"), "Contrast", new Blocks.Stepper(a, CONTRAST_L, idx(CONTRAST_V, cfg.get("KFB_CONTRAST"), 1), new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { host("KFB_CONTRAST=" + CONTRAST_V[i]); } })));
        int am = HostLink.num(cfg, "KFB_ANIM_MODE", 0);
        final int[] animLast = { am > 0 ? am : 1 };
        add(g, Blocks.row(a, L.s("Page-turn animation", "翻页动画"), "Reading page turns only", toggle(am > 0, new Icons.Toggle.Listener() {
            @Override public void onToggle(boolean on) { host("KFB_ANIM_MODE=" + (on ? animLast[0] : 0)); } })));
        add(g, Blocks.row(a, L.s("Full refresh now", "立即整屏刷新"), "Clear ghosting", Blocks.button(a, L.s("Refresh", "刷新"), false, new View.OnClickListener() {
            @Override public void onClick(View v) { HostLink.cmd("clear"); } })));
        fontGroup(c, cfg);
        LinearLayout fg = group(c, L.s("Text & images", "文字与插图"));
        if (HostLink.isKobo()) {
            add(fg, Blocks.row(a, L.s("Darker text edges", "文字笔锋加黑"), "E-Ink glyph-edge Gamma (images untouched)", new Blocks.Stepper(a, FONTGAMMA_L, idx(FONTGAMMA_V, cfg.get("KFB_FONT_GAMMA"), 2), new Blocks.Stepper.Listener() {
                @Override public void onStep(int i) { host("KFB_FONT_GAMMA=" + FONTGAMMA_V[i]); } })));
            add(fg, Blocks.row(a, L.s("Smart image dithering", "插图智能抖动"), "Bayer dither for grayscale images only (text untouched)", toggle(!"0".equals(cfg.get("KFB_IMG_DITHER")), new Icons.Toggle.Listener() {
                @Override public void onToggle(boolean on) { host("KFB_IMG_DITHER=" + (on ? 1 : 0)); } })));
        }
        float fs = AppFont.user(a);
        int fi = 0;
        for (int i = 0; i < FONT_S.length; i++) if (Math.abs(FONT_S[i] - fs) < Math.abs(FONT_S[fi] - fs)) fi = i;
        add(fg, Blocks.row(a, L.s("App font size", "应用字号"), "App font size", new Blocks.Stepper(a, FONT_L, fi, new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { AppFont.setUser(a, FONT_S[i]); } })));
        add(fg, Blocks.navRow(a, L.s("App optimization", "应用优化"), L.s("Refresh, full refresh, contrast, font size and keep-in-background for one app", "单独给某个应用设刷新、全刷、对比度、字号、保持后台"), new View.OnClickListener() {
            @Override public void onClick(View v) { appDisplayPicker(); } }));
        LinearLayout ui = group(c, L.s("Interface & panel", "界面与面板"));
        add(ui, Blocks.row(a, L.s("UI font weight", "界面字重"), "UI font weight", new Blocks.Stepper(a, Fonts.WEIGHT_L, Fonts.weight(a), new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { prefs.edit().putInt(Fonts.WEIGHT_KEY, i).commit(); a.reloadBlocks(BlocksHome.S_DISPLAY); } })));
        add(ui, Blocks.row(a, L.s("English captions", "英文小字"), "English captions", toggle(Blocks.caps(a), new Icons.Toggle.Listener() {
            @Override public void onToggle(boolean on) { prefs.edit().putBoolean(Blocks.CAPS_KEY, on).commit(); h.show(BlocksHome.S_DISPLAY); a.changed(); } })));
        add(ui, Blocks.navRow(a, L.s("Panel quick toggles", "下拉面板快捷开关"), L.s("Up to 5: ", "最多 5 个：") + quickNames(), new View.OnClickListener() {
            @Override public void onClick(View v) { a.quickDialog(); } }));
        add(ui, Blocks.navRow(a, L.s("Panel name", "面板名称"), prefs.getString("panelname", "").length() == 0 ? L.s("(not shown)", "（不显示）") : prefs.getString("panelname", ""), new View.OnClickListener() {
            @Override public void onClick(View v) { a.textDialog(L.s("Panel name", "面板名称"), L.s("Up to 16 characters; leave empty to hide.", "最多 16 个字；留空就不显示。"), "panelname", "", 16); } }));
        LinearLayout adv = displayAdvContent();
        adv.setPadding(0, 0, 0, 0);
        c.addView(Blocks.header(a, L.s("Advanced display settings", "高级显示设置")), Blocks.gap(a, 14));
        c.addView(adv, Blocks.match());
        return shell("Display", L.s("Display & refresh", "显示与刷新"), c);
    }

    // ------------------------------------------------------------------ 1b. advanced display settings

    /** Text rendering and system font: a block of its own, the second group after "Refresh & quality". */
    private LinearLayout fontGroup(LinearLayout c, Map<String, String> cfg) {
        LinearLayout sf = group(c, L.s("Text rendering & system font", "文字渲染与系统字体"));
        if (HostLink.isKobo()) {
            add(sf, Blocks.row(a, L.s("Global NEON text & glyph acceleration", "全局 NEON 文字与字形加速"), "Skia NEON & glyph cache for all apps", toggle(!"0".equals(cfg.get("KFB_SKIA_OPT")), new Icons.Toggle.Listener() {
                @Override public void onToggle(boolean on) { host("KFB_SKIA_OPT=" + (on ? 1 : 0)); } })));
        }
        add(sf, Blocks.navRow(a, L.s("System font", "系统字体"), L.s("Current: ", "当前：") + prefs.getString("system_font_name", L.s("System default", "系统默认")) + L.s(" (launcher, settings and reader change together)", "（桌面、设置、阅读器一起换）"), new View.OnClickListener() {
            @Override public void onClick(View v) { a.fontDialog(); } }));
        add(sf, Blocks.row(a, L.s("Apply to all apps", "应用到所有应用"), "Apply system font to all apps (restart)", toggle(prefs.getBoolean("system_font_all", true), new Icons.Toggle.Listener() {
            @Override public void onToggle(boolean on) {
                prefs.edit().putBoolean("system_font_all", on).commit();
                a.systemFontAll(on ? prefs.getString("system_font_path", null) : null);
            } })));
        add(sf, Blocks.navRow(a, L.s("Import fonts", "导入字体"), L.s(".ttf / .otf uploaded on the Transfer web page go into the font library", "在传输网页上传 .ttf / .otf 自动进入字体库"), new View.OnClickListener() {
            @Override public void onClick(View v) { a.startActivity(new Intent(a, TransferActivity.class)); } }));
        return sf;
    }

    private LinearLayout displayAdvContent() {
        LinearLayout c = content();
        final Map<String, String> cfg = HostLink.kv(HostLink.KFB + "settings");
        if (HostLink.isKobo()) {
            LinearLayout ng = group(c, L.s("Night mode & ghosting", "夜间与残影"));
            add(ng, Blocks.row(a, L.s("Native night waveform", "夜间原生波形"), "Eclipse GLKW16 / GCK16", toggle(!"0".equals(cfg.get("KFB_ECLIPSE")), new Icons.Toggle.Listener() {
                @Override public void onToggle(boolean on) { host("KFB_ECLIPSE=" + (on ? 1 : 0)); } })));
            add(ng, Blocks.row(a, L.s("Crush dark backgrounds to black", "暗底压纯黑"), "Dark background crush", new Blocks.Stepper(a, DARKCRUSH_L, idx(DARKCRUSH_V, cfg.get("KFB_DARKCRUSH"), 2), new Blocks.Stepper.Listener() {
                @Override public void onStep(int i) { host("KFB_DARKCRUSH=" + DARKCRUSH_V[i]); } })));
            add(ng, Blocks.row(a, L.s("Clear ghosting after large images", "大图后自动清残影"), "Auto flash after images", toggle(!"0".equals(cfg.get("KFB_HEAVY_FLASH")), new Icons.Toggle.Listener() {
                @Override public void onToggle(boolean on) { host("KFB_HEAVY_FLASH=" + (on ? 1 : 0)); } })));
            add(ng, Blocks.row(a, L.s("Periodic full refresh (non-reading)", "非翻页定时全刷"), "UI ghosting cleanup", new Blocks.Stepper(a, GCN_L, idx(GCN_V, cfg.get("KFB_GCN"), 0), new Blocks.Stepper.Listener() {
                @Override public void onStep(int i) { host("KFB_GCN=" + GCN_V[i]); } })));
            add(ng, Blocks.row(a, L.s("Full refresh on app switch", "切换应用首屏全刷"), "Full refresh on app switch", toggle("1".equals(cfg.get("KFB_NEWWIN")), new Icons.Toggle.Listener() {
                @Override public void onToggle(boolean on) { host("KFB_NEWWIN=" + (on ? 1 : 0)); } })));
            add(ng, Blocks.row(a, L.s("Full refresh after page change", "换页后整屏刷新"), "Full flash on launcher page flip", toggle(prefs.getBoolean("flashui", false), new Icons.Toggle.Listener() {
                @Override public void onToggle(boolean on) { prefs.edit().putBoolean("flashui", on).commit(); } })));
        }
        LinearLayout wf = group(c, L.s("Image & waveform details", "画面与波形细节"));
        int smNow = HostLink.num(cfg, "KFB_SMOOTH", 0);
        if (smNow > 0) {
            TextView smn = Ui.text(a, L.s("Note: the refresh profile is a preset (not “Custom”), so it controls the partial update mode and full-page threshold. To fine-tune them, first set the refresh profile to “Custom” on the previous page.",
                "提示：当前「刷新档位」处于预设模式（非“跟随”），局部刷新方式与整页阈值由档位接管；如需单独微调，请先到上一页将刷新档位设为“跟随”。"), 12, false);
            smn.setPadding(dp(12), dp(8), dp(12), dp(8));
            add(wf, smn);
        }
        add(wf, Blocks.row(a, L.s("Partial update mode", "局部刷新方式"), "Partial update", new Blocks.Stepper(a, MODE_L, idx(MODE_V, cfg.get("KFB_MODE"), 0), new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { host("KFB_MODE=" + MODE_V[i]); } })));
        add(wf, Blocks.row(a, L.s("Fast scrolling", "快速滑动"), "Scroll with DU then clean up", toggle(!"0".equals(cfg.get("KFB_SCROLLDU")) && cfg.get("KFB_SCROLLDU") != null, new Icons.Toggle.Listener() {
            @Override public void onToggle(boolean on) { host("KFB_SCROLLDU=" + (on ? 300 : 0)); } })));
        add(wf, Blocks.row(a, L.s("Image grayscale", "图片灰度"), "16-level gray for partial image regions", toggle(!"0".equals(cfg.get("KFB_IMG")) && cfg.get("KFB_IMG") != null, new Icons.Toggle.Listener() {
            @Override public void onToggle(boolean on) { host("KFB_IMG=" + (on ? 25 : 0)); } })));
        add(wf, Blocks.row(a, L.s("Full-page threshold", "多大算整页"), "REAGL full-page threshold", new Blocks.Stepper(a, REAGL_L, idx(REAGL_V, cfg.get("KFB_REAGL_MIN"), 1), new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { host("KFB_REAGL_MIN=" + REAGL_V[i]); } })));
        add(wf, Blocks.row(a, L.s("Merge scroll updates", "滑动刷新合并"), "Frame settle coalescing", new Blocks.Stepper(a, SETTLE_L, idx(SETTLE_V, cfg.get("KFB_SETTLE"), 1), new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { host("KFB_SETTLE=" + SETTLE_V[i]); } })));
        add(wf, Blocks.row(a, L.s("Page-turn animation direction", "翻页动画方向"), "Page-turn wipe direction (reading only)", new Blocks.Stepper(a, ANIMDIR_L, idx(ANIMDIR_V, cfg.get("KFB_ANIM_MODE"), 0), new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { host("KFB_ANIM_MODE=" + ANIMDIR_V[i]); } })));
        add(wf, Blocks.row(a, L.s("Page-turn animation speed", "翻页动画速度"), "Page-turn wipe steps", new Blocks.Stepper(a, ANIMSTEP_L, idx(ANIMSTEP_V, cfg.get("KFB_ANIM_STEPS"), 2), new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { host("KFB_ANIM_STEPS=" + ANIMSTEP_V[i]); } })));
        add(wf, Blocks.row(a, L.s("Global dithering", "全局灰度抖动"), "Global dithering (off = smart image dither)", new Blocks.Stepper(a, DITHER_L, idx(DITHER_V, cfg.get("KFB_DITHER"), 0), new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { host("KFB_DITHER=" + DITHER_V[i]); } })));
        add(wf, Blocks.row(a, L.s("Light-colour filter", "浅色过滤"), "Light-colour filter", new Blocks.Stepper(a, Panel.LIGHTF_L, idx(Panel.LIGHTF_V, cfg.get("KFB_LIGHTF"), 0), new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { host("KFB_LIGHTF=" + Panel.LIGHTF_V[i]); } })));
        add(wf, Blocks.row(a, L.s("Darken light text", "深色加深"), "Darken light text", toggle("1".equals(cfg.get("KFB_DARKEN")), new Icons.Toggle.Listener() {
            @Override public void onToggle(boolean on) { host("KFB_DARKEN=" + (on ? 1 : 0)); } })));
        return c;
    }

    private View displayAdv() {
        return shell("Display / advanced", L.s("Advanced display settings", "高级显示设置"), displayAdvContent());
    }

    // ------------------------------------------------------------------ 2. buttons and gestures

    private View controls() {
        LinearLayout c = content();
        // rotation, page keys, edge dimming, two-finger gestures and corner long-presses are all in the category below; not repeated here
        c.addView(Blocks.header(a, L.s("Gestures & buttons", "手势与按键")), Blocks.gap(a, 14));
        // left-hand mode: only rotates the screen; page keys keep the model default (Libra Colour: up = previous page, down = next page)
        Map<String, String> cfg = HostLink.kv(HostLink.KFB + "settings");
        final boolean left = "180".equals(cfg.get("KFB_ROTATE"));
        LinearLayout hand = group(c, L.s("Screen & page keys", "屏幕与翻页键"));
        add(hand, Blocks.row(a, L.s("Screen rotation (hand)", "屏幕旋转（使用手）"),
            L.s("Right hand: keep the current orientation; left hand: rotate the screen 180°, touch rotates with it. Page keys keep the system default (up = previous page, down = next page).",
                "右手：保持当前方向；左手：屏幕转 180°，触摸随屏幕旋转。翻页键保持系统默认（上键上一页、下键下一页）。"),
            new Blocks.Stepper(a, L.a(new String[] { "Right (0°)", "Left (180°)" }, new String[] { "右手（0°）", "左手（180°）" }), left ? 1 : 0, new Blocks.Stepper.Listener() {
                @Override public void onStep(int i) {
                    // only changes the screen orientation, not the page keys: the Libra Colour default is PAGE_KEYS_SWAP=1
                    // (up = previous page, down = next page). This used to force 0, which reversed the correct mapping.
                    String kv = i == 0 ? "KFB_ROTATE=0\n" : "KFB_ROTATE=180\n";
                    if (!HostLink.settings(kv)) { VeraToast.show(a, L.s("Could not save", "保存失败")); return; }
                    h.show(BlocksHome.S_CONTROLS);
                }
            })));
        LinearLayout cat = (LinearLayout) a.blocksCategory(2);
        cat.setPadding(0, 0, 0, 0);
        c.addView(cat, Blocks.match());
        return shell("System / gestures", L.s("Gestures & buttons", "手势与按键"), c);
    }

    // ------------------------------------------------------------------ 5. launcher and appearance

    private View appearance() {
        LinearLayout c = content();
        LinearLayout hm = group(c, L.s("Home & quick panel", "首页与快捷面板"));
        add(hm, Blocks.navRow(a, L.s("Panel quick toggles", "下拉面板的快捷开关"), L.s("Up to 5: ", "最多 5 个：") + quickNames(), new View.OnClickListener() {
            @Override public void onClick(View v) { a.quickDialog(); } }));
        add(hm, Blocks.navRow(a, L.s("Panel name", "面板名称"), prefs.getString("panelname", "").length() == 0 ? L.s("(not shown)", "（不显示）") : prefs.getString("panelname", ""), new View.OnClickListener() {
            @Override public void onClick(View v) { a.textDialog(L.s("Panel name", "面板名称"), L.s("Up to 16 characters; leave empty to hide.", "最多 16 个字；留空就不显示。"), "panelname", "", 16); } }));
        LinearLayout ui = group(c, L.s("UI style & fonts", "界面风格与字体"));
        add(ui, Blocks.row(a, L.s("UI font weight", "界面字重"), "UI font weight", new Blocks.Stepper(a, Fonts.WEIGHT_L, Fonts.weight(a), new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { prefs.edit().putInt(Fonts.WEIGHT_KEY, i).commit(); a.reloadBlocks(BlocksHome.S_DISPLAY); } })));
        add(ui, Blocks.row(a, L.s("English captions", "英文小字"), "English captions", toggle(Blocks.caps(a), new Icons.Toggle.Listener() {
            @Override public void onToggle(boolean on) { prefs.edit().putBoolean(Blocks.CAPS_KEY, on).commit(); h.show(BlocksHome.S_DISPLAY); a.changed(); } })));
        return shell("System / desktop", L.s("Home & panel", "桌面与面板"), c);
    }

    // ------------------------------------------------------------------ 3. power and power saving

    private View power() {
        LinearLayout c = content();
        Map<String, String> st = HostLink.kv(HostLink.CTL + "status");
        Map<String, String> cfg = HostLink.kv(HostLink.KFB + "settings");
        LinearLayout g = group(c, L.s("Sleep & power saving", "休眠与省电"));
        if (HostLink.num(st, "hassleeptime", 1) == 1) {
            int sl = HostLink.num(st, "sleep", 600), bi = 1;
            if (sl <= 0) bi = SLEEP_S.length - 1;
            else for (int i = 0; i < SLEEP_S.length - 1; i++) if (Math.abs(SLEEP_S[i] - sl) < Math.abs(SLEEP_S[bi] - sl)) bi = i;
            add(g, Blocks.row(a, L.s("Auto sleep", "自动休眠"), "Auto sleep (also sleeps while charging)", new Blocks.Stepper(a, SLEEP_L, bi, new Blocks.Stepper.Listener() {
                @Override public void onStep(int i) { HostLink.cmd("sleeptime " + SLEEP_S[i]); } })));
        }
        if (HostLink.isKobo()) {
            add(g, Blocks.row(a, L.s("Front light idle timeout", "无操作自动息灯"), "Frontlight idle timeout (wakes on touch)", new Blocks.Stepper(a, FLTO_L, idx(FLTO_V, cfg.get("FL_TIMEOUT"), 0), new Blocks.Stepper.Listener() {
                @Override public void onStep(int i) { host("FL_TIMEOUT=" + FLTO_V[i]); } })));
        }
        if (!HostLink.isKobo()) {
            add(g, Blocks.row(a, L.s("Back to Kobo", "回到 Kobo"), "Return mode", new Blocks.Stepper(a, RETURN_L, idx(RETURN_V, cfg.get("RETURN_MODE"), 0), new Blocks.Stepper.Listener() {
                @Override public void onStep(int i) { host("RETURN_MODE=" + RETURN_V[i]); } })));
        }
        LinearLayout bg = group(c, L.s("Background apps", "后台应用"));
        LinearLayout tools = new LinearLayout(a);
        tools.setPadding(dp(10), dp(10), dp(10), dp(10));
        tools.addView(Blocks.button(a, L.s("Switch apps", "切换应用"), false, new View.OnClickListener() { @Override public void onClick(View v) {
            a.startActivity(new Intent(a, SwitcherActivity.class).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)); a.overridePendingTransition(0, 0); } }), Blocks.weight(1));
        View s3 = new View(a); tools.addView(s3, Blocks.lp(dp(8), 1));
        final TextView clean = Blocks.button(a, L.s("Clean up", "清理后台"), false, null);
        clean.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            clean.setText(L.s("Cleaning…", "清理中…"));
            Cleaner.run(a, null, new Cleaner.Done() { @Override public void done(int stopped, long freedMb) { clean.setText(stopped == 0 ? L.s("No background apps", "没有后台应用")
                : L.s("Stopped ", "已清理 ") + stopped + L.s(" · about ", " 个 · 约 ") + freedMb + " MB"); } });
        } });
        tools.addView(clean, Blocks.weight(1));
        add(bg, tools);
        LinearLayout bk = new LinearLayout(a);
        bk.setOrientation(LinearLayout.VERTICAL);
        bk.addView(Blocks.row(a, L.s("Apps kept in background", "后台保留应用"), "Background apps", new Blocks.Stepper(a, Cleaner.LIMIT_L, Math.max(0, Math.min(4, prefs.getInt(Cleaner.LIMIT_KEY, Cleaner.defaultLimit()))), new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { prefs.edit().putInt(Cleaner.LIMIT_KEY, i).apply(); } })), Blocks.match());
        TextView bkHint = Ui.text(a, L.s("How many user-installed apps may stay in the background besides the foreground one; extra ones (least recently used) are stopped 3 s after switching apps to save memory. Apps set to Keep in background (long-press an app) don't count.",
            "前台以外最多留几个自己装的应用在后台，多出来的（最久没用的）在换应用 3 秒后停掉，省内存。应用长按 → 保持后台 的不算。"), 12, false);
        bkHint.setPadding(dp(12), 0, dp(12), dp(10));
        bk.addView(bkHint);
        add(bg, bk);
        LinearLayout t = group(c, L.s("Date & time", "时间与日期"));
        add(t, Blocks.row(a, L.s("Time format", "制式"), "Format", new Blocks.Stepper(a, TIME_L, idx(TIME_V, cfg.get("TIME_12_24"), 0), new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) {
                host("TIME_12_24=" + TIME_V[i]);
                prefs.edit().putBoolean("clock12", i == 2).apply();
                a.refreshStatusNow();
            } })));
        java.util.TimeZone tz = java.util.TimeZone.getDefault();
        int off = tz.getOffset(System.currentTimeMillis()) / 60000;
        add(t, Blocks.row(a, L.s("Time zone", "时区"), "Time zone", Ui.text(a, "GMT" + (off >= 0 ? "+" : "-") + Math.abs(off) / 60 + (off % 60 != 0 ? ":" + Math.abs(off % 60) : "") + L.s(" (from Kobo)", "（跟随 Kobo）"), 15, false)));
        java.util.Calendar cal = java.util.Calendar.getInstance();
        add(t, Blocks.row(a, L.s("Date", "日期"), "Date", Ui.text(a, L.zh() ? cal.get(java.util.Calendar.YEAR) + " 年 " + (cal.get(java.util.Calendar.MONTH) + 1) + " 月 " + cal.get(java.util.Calendar.DAY_OF_MONTH) + " 日"
            : new java.text.SimpleDateFormat("MMMM d, yyyy", java.util.Locale.US).format(cal.getTime()), 15, false)));
        TextView note = Ui.text(a, L.s("Date, time and time zone follow Kobo (Kobo sets the time when online). To change them, go back to Kobo: Settings → Date and time.",
            "日期、时间和时区跟 Kobo 同步（Kobo 联网自动对时）。要改请回到 Kobo 的“设置 → 日期和时间”。"), 12, false);
        note.setPadding(dp(12), dp(6), dp(12), dp(10));
        add(t, note);
        return shell("Power", L.s("Power & sleep", "电源与睡眠"), c);
    }

    // ------------------------------------------------------------------ 4. network, transfer and storage

    private View storage() {
        LinearLayout c = content();
        LinearLayout n = group(c, L.s("Connections", "连接"));
        final Map<String, String> st = HostLink.kv(HostLink.CTL + "status");
        final Map<String, String> cfg = HostLink.kv(HostLink.KFB + "settings");
        boolean wifiOn = HostLink.num(st, "wifi", 1) == 1;
        String ip = st.get("lanip");
        add(n, Blocks.row(a, "Wi-Fi", "Wireless", toggle(wifiOn, new Icons.Toggle.Listener() {
            @Override public void onToggle(boolean on) { HostLink.cmd("wifi " + (on ? 1 : 0)); HostLink.cmd("status"); } })));
        add(n, Blocks.navRow(a, L.s("Wi-Fi networks", "Wi-Fi 网络"), L.s("Switch between saved networks or join a new one nearby", "切换已保存的网络，或连接附近的新网络"), new View.OnClickListener() {
            @Override public void onClick(View v) { WifiActivity.open(a); } }));
        int sshPort = HostLink.num(st, "ssh", 0);
        String ipPart = !wifiOn ? L.s("Not connected (Wi-Fi off)", "未连接（Wi-Fi 已关）") : (ip == null || ip.trim().length() == 0 ? L.s("Not connected", "未连接") : ip.trim());
        String sshPart = sshPort > 0 ? L.s("SSH running (:", "SSH 运行中 (:") + sshPort + ")" : L.s("SSH not running", "SSH 未运行");
        add(n, Blocks.row(a, L.s("IP / SSH", "当前 IP / SSH"), "IP address · SSH", Ui.text(a, ipPart + "  ·  " + sshPart, 14, false)));
        if (BluetoothActivity.supported()) add(n, Blocks.navRow(a, L.s("Bluetooth page turner", "蓝牙翻页器"), L.s("Scan, pair, connect", "扫描、配对、连接"), new View.OnClickListener() {
            @Override public void onClick(View v) { BluetoothActivity.open(a); } }));
        add(n, Blocks.row(a, "DNS", "Domain name resolver", new Blocks.Stepper(a, DNS_L, idx(DNS_V, cfg.get("DNS_MODE"), 0), new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { host("DNS_MODE=" + DNS_V[i]); } })));
        LinearLayout w = group(c, L.s("Web file manager", "Web 文件管理"));
        final Transfer t = Transfer.get(a);
        add(w, Blocks.row(a, L.s("Web transfer", "网页传书"), "Web file manager", toggle(t.running(), new Icons.Toggle.Listener() {
            @Override public void onToggle(boolean on) {
                if (on) { t.setIdleMinutes(prefs.getInt("xfer_idle", 30)); if (!t.start()) VeraToast.show(a, L.s("Could not start the transfer service: ", "打不开传输服务：") + t.lastError()); } else t.stop();
                HostLink.cmd("status");
                a.handler().postDelayed(new Runnable() { @Override public void run() { if (h.current() == BlocksHome.S_STORAGE) { h.show(BlocksHome.S_STORAGE); a.changed(); } } }, 900);
            } })));
        int xi = 1;
        for (int i = 0; i < XFER_IDLE_V.length; i++) if (XFER_IDLE_V[i] == prefs.getInt("xfer_idle", 30)) xi = i;
        add(w, Blocks.row(a, L.s("Auto stop", "自动关闭"), "Stop web transfer after idle", new Blocks.Stepper(a, XFER_IDLE_L, xi, new Blocks.Stepper.Listener() {
            @Override public void onStep(int i) { prefs.edit().putInt("xfer_idle", XFER_IDLE_V[i]).commit(); t.setIdleMinutes(XFER_IDLE_V[i]); } })));
        TextView addr = Ui.text(a, t.running() ? (ip == null || ip.length() == 0 ? L.s("Getting address…", "正在获取地址…") : "http://" + ip + ":" + t.port()) + "\nPIN  " + t.pin()
            : L.s("Once on, connect your phone and the Kobo to the same Wi-Fi and enter the address and PIN shown here in a browser.", "打开后，手机和 Kobo 连同一个 Wi-Fi，在浏览器里输入这里显示的地址和 PIN。"), t.running() ? 20 : 13, t.running());
        addr.setPadding(dp(12), dp(8), dp(12), dp(10));
        add(w, addr);
        add(w, Blocks.navRow(a, L.s("Transfer page", "传书页面"), L.s("Address and PIN in large type", "大字显示地址和 PIN"), new View.OnClickListener() {
            @Override public void onClick(View v) { a.startActivity(new Intent(a, TransferActivity.class).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)); a.overridePendingTransition(0, 0); } }));
        if (!HostLink.isKobo()) {
            // wireless debugging (adb): needs kernel IPv6 support; the Kobo 4.1.15 kernel has IPv6 disabled, so it is hidden there
            add(w, Blocks.row(a, L.s("Wireless debugging (adb)", "无线调试 (adb)"), "adb over Wi-Fi", toggle(AdbWifi.on(), new Icons.Toggle.Listener() {
                @Override public void onToggle(boolean on) {
                    AdbWifi.set(a, on, 30, new Runnable() { @Override public void run() { if (h.current() == BlocksHome.S_STORAGE) { h.show(BlocksHome.S_STORAGE); a.changed(); } } });
                } })));
            TextView adbNote = Ui.text(a, AdbWifi.DESC, 13, false);
            adbNote.setPadding(dp(12), dp(4), dp(12), dp(10));
            add(w, adbNote);
        }
        LinearLayout g = group(c, L.s("Storage", "存储"));
        LinearLayout use = new LinearLayout(a);
        use.setOrientation(LinearLayout.VERTICAL);
        use.setPadding(dp(12), dp(10), dp(12), dp(10));
        long total = 0, free = 0;
        try { android.os.StatFs s = new android.os.StatFs("/data/media/0"); total = s.getTotalBytes(); free = s.getAvailableBytes(); } catch (Throwable ignored) { }
        use.addView(Ui.text(a, L.s("Used ", "已用 ") + gb(total - free) + L.s(" of ", " / 共 ") + gb(total) + L.s(", ", "，剩 ") + gb(free) + L.s(" free", ""), 16, true));
        Blocks.BlockBar bar = new Blocks.BlockBar(a, 20);
        bar.setMax(100);
        bar.setValue(BlocksHome.storageUsed());
        LinearLayout.LayoutParams bp = Blocks.match(); bp.topMargin = dp(6);
        use.addView(bar, bp);
        add(g, use);
        add(g, Blocks.navRow(a, L.s("Storage space", "存储空间"), L.s("Resize Android's space; grows automatically when nearly full", "调大调小 Android 的空间、快满时自动扩大"), new View.OnClickListener() {
            @Override public void onClick(View v) { a.startActivity(new Intent(a, StorageActivity.class)); } }));
        return shell("Network", L.s("Network & storage", "网络与存储"), c);
    }

    private String quickNames() {
        StringBuilder sb = new StringBuilder();
        int n = 0;
        for (String id : prefs.getString("quick", Panel.QUICK_DEFAULT).split(",")) {
            for (int i = 0; i < Panel.QUICK_ID.length; i++) if (Panel.QUICK_ID[i].equals(id.trim()) && n < BlocksPanel.MAX_TILES) {
                if ("bt".equals(id.trim()) && !BluetoothActivity.supported()) continue;
                if (sb.length() > 0) sb.append(" · ");
                sb.append(Panel.QUICK_NAME[i]); n++;
            }
        }
        return sb.toString();
    }

    /** Per-app display settings: pick an app and open its display page (the same page as long-press app icon → Display). */
    private void appDisplayPicker() {
        final List<ResolveInfo> apps = new java.util.ArrayList<ResolveInfo>(a.appList());
        if (apps.isEmpty()) { VeraToast.show(a, L.s("No apps installed yet", "还没有安装应用")); return; }
        // newer host (appprof.sh): show what each app currently uses; apps with their own settings come first, with "Reset all to defaults" at the top
        final boolean nh = AppProf.host();
        final java.util.Map<String, String[]> t = nh ? AppProf.table() : null;
        int users = 0;
        if (nh) {
            java.util.List<ResolveInfo> mine = new java.util.ArrayList<ResolveInfo>(), rest = new java.util.ArrayList<ResolveInfo>();
            for (ResolveInfo ri : apps) (AppProf.lookup(t, ri.activityInfo.packageName)[0].startsWith("u") ? mine : rest).add(ri);
            users = mine.size();
            apps.clear(); apps.addAll(mine); apps.addAll(rest);
        }
        final int off = users > 0 ? 1 : 0;
        String[] names = new String[apps.size() + off];
        if (off > 0) names[0] = L.s("Reset all to defaults (", "全部恢复默认（") + users + L.s(" apps with their own settings)", " 个单独设置过的应用）");
        for (int i = 0; i < apps.size(); i++) {
            String n = a.labelFor(apps.get(i));
            if (nh) {
                String[] r = AppProf.lookup(t, apps.get(i).activityInfo.packageName);
                if (r[0].startsWith("u")) n += L.s("  · Custom: ", "  · 已单独设置：") + AppProf.summary(r[1]);
                else if (r[0].equals("b")) n += L.s("  · Recommended: ", "  · 推荐：") + AppProf.summary(r[1]);
            }
            names[i + off] = n;
        }
        new VeraDialog.Builder(a).title(L.s("Tune which app?", "优化哪个应用")).items(names, new VeraDialog.OnPick() {
            @Override public void onPick(int w) {
                if (off > 0 && w == 0) {
                    new VeraDialog.Builder(a).title(L.s("Reset all to defaults", "全部恢复默认")).message(L.s("All apps with their own settings go back to the built-in recommendations / global settings (per-app font sizes are kept).", "单独设置过的应用都回到内置推荐 / 全局设置（字号的单独设置不变）。"))
                        .negative(L.s("Cancel", "取消"), null).positive(L.s("Reset", "恢复"), new Runnable() { @Override public void run() {
                            AppProf.save("*", ""); VeraToast.show(a, L.s("Defaults restored", "已恢复默认")); } }).show();
                    return;
                }
                ResolveInfo ri = apps.get(w - off);
                Intent i = new Intent(a, AppDisplayActivity.class);
                i.putExtra("pkg", ri.activityInfo.packageName);
                i.putExtra("label", a.labelFor(ri));
                a.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION));
                a.overridePendingTransition(0, 0);
            }
        }).negative(L.s("Cancel", "取消"), null).show();
    }

    private static String gb(long b) { return b >= 1073741824L ? String.format(java.util.Locale.US, "%.1f GB", b / 1073741824.0) : (b / 1048576) + " MB"; }

    // ------------------------------------------------------------------ device and about

    private View about() {
        LinearLayout c = content();
        LinearLayout m = group(c, L.s("Maintenance & performance", "维护与性能"));
        boolean kobo = HostLink.isKobo();
        if (kobo) {
            add(m, Blocks.navRow(a, L.s("WeRead maintenance & status", "微信读书维护与状态看板"), L.s("Memory / hot packages / WAL; clean logs and refresh the speed-up compile in one tap", "查看内存 / 热点包 / WAL，一键清理日志与刷新加速编译"), new View.OnClickListener() {
                @Override public void onClick(View v) { wrMaintDialog(); } }));
        }
        String[][] rows = {
            { L.s("System & performance", "系统与性能"), kobo ? L.s("Low-memory mode · App precompile · Optimize now", "小内存模式 · 应用预编译 · 立即优化") : L.s("Wi-Fi power saving · Low memory · Kobo UI · App compile", "Wi-Fi 省电 · 低内存 · Kobo 界面 · 应用编译") },
            { L.s("Usage stats", "使用统计"), L.s("Battery and reading time, on this device only", "电量和阅读时长，只在本机") },
            { L.s("Device & management", "设备与管理"), L.s("Export full system log · Reset settings", "导出完整系统日志 · 恢复默认设置") } };
        for (int i = 0; i < rows.length; i++) {
            if (i == 2) continue;
            final int k = i;
            add(m, Blocks.navRow(a, rows[i][0], rows[i][1], new View.OnClickListener() { @Override public void onClick(View v) {
                switch (k) {
                case 0: HostSettingsActivity.open(a, "system"); break;
                case 1: a.startActivity(new Intent(a, StatsActivity.class)); a.overridePendingTransition(0, 0); break;
                default: h.openCat(5); break;
                }
            } }));
        }
        // system update progress (the host writes ctl/update.status; takes no space when no update is running)
        c.addView(new TaskCards.Update(a, false), Blocks.gap(a, 14));
        LinearLayout cat = (LinearLayout) a.blocksCategory(5);
        cat.setPadding(0, 0, 0, 0);   // same width as the page, no double side margins
        c.addView(cat, Blocks.match());
        LinearLayout g = group(c, L.s("Device info", "设备信息"));
        android.app.ActivityManager am = (android.app.ActivityManager) a.getSystemService(android.content.Context.ACTIVITY_SERVICE);
        android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
        am.getMemoryInfo(mi);
        add(g, Blocks.row(a, L.s("Model", "机型"), "Model", Ui.text(a, h.model(), 15, false)));
        add(g, Blocks.row(a, L.s("System", "系统"), "Android", Ui.text(a, "Android " + Build.VERSION.RELEASE, 15, false)));
        add(g, Blocks.row(a, L.s("Launcher version", "桌面版本"), "Launcher", Ui.text(a, h.version() + " · " + h.buildDate(), 15, false)));
        add(g, Blocks.row(a, L.s("Memory", "内存"), "Memory", Ui.text(a, (mi.availMem >> 20) + " / " + (mi.totalMem >> 20) + L.s(" MB free", " MB 可用"), 15, false)));
        add(g, Blocks.row(a, L.s("Original author", "原作者"), "Original author", Ui.text(a, "ajie · wenjin.jp", 15, false)));
        add(g, Blocks.row(a, L.s("Kobo port & optimization", "kobo系统移植优化"), "Kobo port", Ui.text(a, "Scokyfei", 15, false)));
        add(g, Blocks.row(a, L.s("Kobo Libra Colour port & polish", "Kobo Libra Colour 移植美化"), "Port & polish", Ui.text(a, "夜漫长", 15, false)));
        return shell("System", L.s("System & about", "系统与关于"), c);
    }

    private static String readWrMaint() {
        try {
            java.io.BufferedReader r = new java.io.BufferedReader(new java.io.FileReader(HostLink.KFB + "wrmaint.txt"));
            StringBuilder sb = new StringBuilder();
            String ln;
            while ((ln = r.readLine()) != null) { if (sb.length() > 0) sb.append('\n'); sb.append(ln); }
            r.close();
            return sb.toString();
        } catch (Throwable ignored) { return ""; }
    }

    private void wrMaintDialog() {
        HostLink.cmd("wrmaint status");
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(0, dp(4), 0, 0);
        String init = readWrMaint();
        final TextView info = Ui.text(a, init.length() > 0 ? init : L.s("Reading system and WeRead status…", "正在读取系统与微信读书运行状态…"), 15, false);
        info.setMinLines(6);
        info.setLineSpacing(dp(4), 1.0f);
        info.setPadding(dp(12), dp(10), dp(12), dp(10));
        info.setBackground(Blocks.plain(a));
        box.addView(info, Blocks.match());
        final android.os.Handler hd = new android.os.Handler(android.os.Looper.getMainLooper());
        final Runnable readStatus = new Runnable() {
            @Override public void run() {
                String s = readWrMaint();
                if (s.length() > 0 && !s.contentEquals(info.getText())) info.setText(s);
            }
        };
        LinearLayout row = new LinearLayout(a);
        row.setPadding(0, dp(12), 0, 0);
        row.addView(Blocks.button(a, L.s("Clean logs / compact DB", "清理日志 / 压库"), false, new View.OnClickListener() {
            @Override public void onClick(View v) {
                info.setText(L.s("Cleaning WeRead logs and leftover packages and compacting the database WAL…", "正在清理微信读书日志、残包并压缩数据库 WAL…"));
                HostLink.cmd("wrmaint wal");
                hd.removeCallbacks(readStatus);
                hd.postDelayed(readStatus, 1800);
                hd.postDelayed(readStatus, 4000);
            }
        }), Blocks.weight(1));
        row.addView(new View(a), Blocks.lp(dp(8), 1));
        row.addView(Blocks.button(a, L.s("Refresh hot compile", "刷新热点编译"), false, new View.OnClickListener() {
            @Override public void onClick(View v) {
                info.setText(L.s("Hot compile started in the background (about 1–2 min; a notice appears when done)…", "已提交后台热点编译任务（约 1–2 分钟，完成后弹出提示）…"));
                HostLink.cmd("wrmaint profile");
                hd.removeCallbacks(readStatus);
                hd.postDelayed(readStatus, 1500);
            }
        }), Blocks.weight(1));
        box.addView(row, Blocks.match());
        LinearLayout row2 = new LinearLayout(a);
        row2.setPadding(0, dp(8), 0, 0);
        row2.addView(Blocks.button(a, L.s("Refresh status", "刷新状态"), false, new View.OnClickListener() {
            @Override public void onClick(View v) {
                HostLink.cmd("wrmaint status");
                hd.removeCallbacks(readStatus);
                hd.postDelayed(readStatus, 600);
            }
        }), Blocks.weight(1));
        box.addView(row2, Blocks.match());
        android.app.Dialog d = new VeraDialog.Builder(a)
            .title(L.s("WeRead maintenance & status", "微信读书维护与状态看板"))
            .view(box)
            .positive(L.s("Close", "关闭"), null)
            .show();
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override public void onDismiss(android.content.DialogInterface dialog) {
                hd.removeCallbacks(readStatus);
            }
        });
        hd.postDelayed(readStatus, 700);
    }

    // ------------------------------------------------------------------ home cards

    private View cards() {
        LinearLayout c = content();
        final List<String> order = BlocksCards.order(a);
        List<String> rows = new ArrayList<String>(order);
        for (String id : BlocksCards.IDS) if (!rows.contains(id)) rows.add(id);
        LinearLayout g = group(c, L.s("Home cards (top to bottom)", "首页卡片（从上到下）"));
        for (final String id : rows) {
            final boolean on = order.contains(id);
            LinearLayout r = new LinearLayout(a);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(12), dp(6), dp(8), dp(6));
            r.setMinimumHeight(dp(60));
            LinearLayout left = new LinearLayout(a);
            left.setOrientation(LinearLayout.VERTICAL);
            TextView name = BlocksCards.line(a, BlocksCards.name(a, id), 16, on);
            left.addView(name);
            left.addView(Blocks.cap(a, BlocksCards.en(id)));
            r.addView(left, Blocks.weight(1));
            if (BlocksCards.isWidget(id)) {
                final int wid = BlocksCards.widgetId(id);
                r.addView(Blocks.squareButton(a, Icons.Kind.MORE, new View.OnClickListener() { @Override public void onClick(View v) { widgetMenu(wid); } }));
            } else {
                r.addView(toggle(on, new Icons.Toggle.Listener() { @Override public void onToggle(boolean v) {
                    List<String> l = BlocksCards.order(a);
                    if (v && !l.contains(id)) { l.add(id); h.flashCard = id; } else if (!v) l.remove(id);
                    saveOrder(l);
                } }));
            }
            if (on) {
                View sp = new View(a); r.addView(sp, Blocks.lp(dp(8), 1));
                r.addView(Blocks.squareButton(a, Icons.Kind.CHEV_U, new View.OnClickListener() { @Override public void onClick(View v) { move(id, -1); } }));
                View sp2 = new View(a); r.addView(sp2, Blocks.lp(dp(6), 1));
                r.addView(Blocks.squareButton(a, Icons.Kind.CHEV_D, new View.OnClickListener() { @Override public void onClick(View v) { move(id, 1); } }));
            }
            add(g, r);
        }
        LinearLayout more = group(c, L.s("Card content", "卡片内容"));
        add(more, Blocks.navRow(a, L.s("Add Android widget", "添加 Android 小部件"), L.s("Widgets from installed apps, updated at most once a minute", "已安装应用提供的小部件，更新最多一分钟一次"), new View.OnClickListener() {
            @Override public void onClick(View v) { BlocksCards.pickWidget(a, new Runnable() { @Override public void run() { refresh(); } }); } }));
        add(more, Blocks.navRow(a, L.s("Reading apps for Continue reading", "继续阅读认哪些应用"), L.s("", "已认 ") + installedReaders() + L.s(" installed reading apps counted (browsers such as EinkBro are not by default)", " 个已安装的阅读应用（EinkBro 等浏览器默认不算）"), new View.OnClickListener() {
            @Override public void onClick(View v) { readersDialog(); } }));
        String q = prefs.getString("blk_quick", "");
        add(more, Blocks.navRow(a, L.s("Quick apps", "快捷应用"), q.length() == 0 ? L.s("None picked yet", "还没挑") : L.s("", "已挑 ") + q.split(",").length + L.s(" picked", " 个"), new View.OnClickListener() {
            @Override public void onClick(View v) { quickApps(); } }));
        return shell("Home / cards", L.s("Home cards", "首页卡片"), c);
    }

    private void refresh() { h.invalidate(BlocksHome.HOME); if (h.current() == BlocksHome.S_CARDS) { h.show(BlocksHome.S_CARDS); a.changed(); } }

    private void saveOrder(List<String> l) {
        BlocksCards.save(a, l);
        if (BlocksCards.hasWidgets(a)) BlocksCards.startListening(a);
        refresh();
    }

    private void move(String id, int dir) {
        List<String> l = BlocksCards.order(a);
        int i = l.indexOf(id), j = i + dir;
        if (i < 0 || j < 0 || j >= l.size()) return;
        l.set(i, l.get(j));
        l.set(j, id);
        saveOrder(l);
    }

    private void widgetMenu(final int id) {
        int sz = prefs.getInt("wsz_" + id, 1);
        new VeraDialog.Builder(a).title(BlocksCards.name(a, "w" + id))
            .items(L.a(new String[] { "Height: small", "Height: medium", "Height: large", "Remove this widget" }, new String[] { "高度：小", "高度：中", "高度：大", "移除这个小部件" }), new VeraDialog.OnPick() {
                @Override public void onPick(int w) {
                    if (w < 3) prefs.edit().putInt("wsz_" + id, w).apply();
                    else BlocksCards.removeWidget(a, id);
                    refresh();
                }
            }).selected(sz).negative(L.s("Cancel", "取消"), null).show();
    }

    private int installedReaders() { int n = 0; for (String p : BlocksCards.readers(a)) if (a.findApp(p) != null) n++; return n; }

    /** Which apps count for Continue reading: lists installed apps; tap to check / uncheck. */
    private void readersDialog() {
        final List<ResolveInfo> apps = a.appList();
        if (apps.isEmpty()) { VeraToast.show(a, L.s("No apps installed yet", "还没有安装应用")); return; }
        final List<String> chosen = BlocksCards.readers(a);
        final LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        final TextView[] rows = new TextView[apps.size()];
        final Runnable paint = new Runnable() { @Override public void run() {
            for (int i = 0; i < rows.length; i++) rows[i].setText((chosen.contains(apps.get(i).activityInfo.packageName) ? "[x] " : "[  ] ") + a.labelFor(apps.get(i)));
        } };
        for (int i = 0; i < rows.length; i++) {
            final String pkg = apps.get(i).activityInfo.packageName;
            TextView r = Ui.text(a, "", 18, false);
            r.setPadding(dp(8), dp(9), dp(8), dp(9));
            r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { if (!chosen.remove(pkg)) chosen.add(pkg); paint.run(); } });
            rows[i] = r;
            box.addView(r);
        }
        paint.run();
        PageScrollView sv = new PageScrollView(a);
        sv.addView(box);
        sv.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.min(dp(420), a.getResources().getDisplayMetrics().heightPixels / 2)));
        new VeraDialog.Builder(a).title(L.s("Reading apps for Continue reading", "继续阅读认哪些应用")).message(L.s("When you return to Home from one of these apps, the Continue reading card remembers it and its last screen.", "从这些应用回到桌面时，首页“继续阅读”会记下它和离开时的画面。")).view(sv)
            .negative(L.s("Reset", "恢复默认"), new Runnable() { @Override public void run() { prefs.edit().remove("blk_readers").apply(); refresh(); } })
            .positive(L.s("Save", "保存"), new Runnable() { @Override public void run() { prefs.edit().putString("blk_readers", android.text.TextUtils.join(",", chosen)).apply(); refresh(); } }).show();
    }

    /** Quick apps: tap to add (in tap order), tap again to remove; at most 5. */
    private void quickApps() {
        final List<ResolveInfo> apps = a.appList();
        if (apps.isEmpty()) { VeraToast.show(a, L.s("No apps installed yet", "还没有安装应用")); return; }
        final List<String> chosen = new ArrayList<String>();
        for (String s : prefs.getString("blk_quick", "").split(",")) if (s.length() > 0) chosen.add(s);
        final LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        final TextView[] rows = new TextView[apps.size()];
        final Runnable paint = new Runnable() { @Override public void run() {
            for (int i = 0; i < rows.length; i++) {
                int at = chosen.indexOf(apps.get(i).activityInfo.packageName);
                rows[i].setText((at >= 0 ? "[" + (at + 1) + "] " : "[  ] ") + a.labelFor(apps.get(i)));
            }
        } };
        for (int i = 0; i < rows.length; i++) {
            final String pkg = apps.get(i).activityInfo.packageName;
            TextView r = Ui.text(a, "", 18, false);
            r.setPadding(dp(8), dp(9), dp(8), dp(9));
            r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
                if (chosen.contains(pkg)) chosen.remove(pkg); else if (chosen.size() < 5) chosen.add(pkg); else VeraToast.show(a, L.s("At most 5", "最多 5 个"));
                paint.run();
            } });
            rows[i] = r;
            box.addView(r);
        }
        paint.run();
        PageScrollView sv = new PageScrollView(a);
        sv.addView(box);
        sv.setLayoutParams(new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, Math.min(dp(420), a.getResources().getDisplayMetrics().heightPixels / 2)));
        new VeraDialog.Builder(a).title(L.s("Quick apps", "快捷应用")).message(L.s("Tap to add (the number is the order), tap again to remove. At most 5.", "点一下加入（数字是顺序），再点一下拿掉。最多 5 个。")).view(sv).negative(L.s("Cancel", "取消"), null)
            .positive(L.s("Save", "保存"), new Runnable() { @Override public void run() {
                prefs.edit().putString("blk_quick", android.text.TextUtils.join(",", chosen)).apply();
                if (!BlocksCards.order(a).contains("apps") && !chosen.isEmpty()) { List<String> l = BlocksCards.order(a); l.add("apps"); BlocksCards.save(a, l); }
                refresh();
            } }).show();
    }

}
