// SPDX-License-Identifier: GPL-3.0-or-later
package com.veradroid.home;

import android.content.Context;
import android.graphics.Typeface;
import android.widget.TextView;

import java.io.File;

/**
 * VeraDroid launcher's own UI fonts.
 *
 * - If "System font" was chosen in Settings (LXGW WenKai and the like, key system_font_path): always use it; bold is its synthetic bold (as before);
 *   with Blocks style UI weight "Bold", body text also uses its synthetic bold (such fonts usually have only one weight, no real bold to switch to).
 * - Classic style: system default fonts (Roboto + DroidSansFallback), as before.
 * - Blocks style: UI weight (Display & refresh → UI font weight, key ui_weight: 0 regular / 1 medium / 2 bold, default 2).
 *   Medium / bold use real bold glyphs, not thin glyphs stroked thicker: Latin and digits use Kobo's built-in Amazon Ember (Medium / Bold / Heavy),
 *   Chinese uses Kobo's built-in STHeiti (STHeitiMedium / STHeitiBold). These fonts are only read from the device at runtime
 *   (the host mounts the device font folder read-only at /data/media/0/KoboFonts, KindleFonts on Kindle); they are not copied into the image or the repo.
 *   Without these fonts on the device it falls back to the system Roboto Bold + DroidSansFallback (Chinese in synthetic bold).
 *
 * Typefaces are all cached: every TextView used to parse the 18 MB Kai font again, and the UI visibly stuttered. Font files are mmapped and don't use the Java heap.
 */
final class Fonts {
    private Fonts() { }

    static final String WEIGHT_KEY = "ui_weight";
    static final String[] WEIGHT_L = L.a(new String[] { "Regular", "Medium", "Bold" }, new String[] { "常规", "中粗", "粗" });
    /** The device's built-in fonts (KoboFonts on Kobo, KindleFonts on Kindle), mounted read-only by the host. */
    static final String KINDLE = "/data/media/0/" + Transfer.FONTS_NAME + "/";

    /** 0 regular, 1 medium, 2 bold (default). Only applies in Blocks style when no system font is chosen. */
    static int weight(Context c) {
        try { return Math.max(0, Math.min(2, Store.prefs(c, "home").getInt(WEIGHT_KEY, 2))); } catch (Throwable t) { return 2; }
    }

    private static String cachedKey;
    private static Typeface cached, cachedBold;
    /** Using the composed bold (Amazon Ember has larger line height than Roboto): drop the font's own top/bottom padding so line height stays about the same and pages don't gain an extra page from the font change. */
    private static boolean tight;
    /**
     * Whether body / bold roles get "fake bold" (Skia's fake bold, adds an outline to each stroke when drawing). Single-weight fonts (a chosen system font,
     * DroidSansFallback when there's no STHeiti) rely on it to look bold. Typeface.create(tf, BOLD) on 7.1 doesn't always fake-bold such file-loaded fonts
     * (measured on a real device: body text didn't get bolder), so it's turned on directly on the paint.
     */
    private static boolean bodyFake, boldFake;
    private static boolean lastRealCjk;

    private static synchronized void load(Context c) {
        String p = "";
        boolean blocks = false;
        int w = 0;
        android.content.SharedPreferences sp = null;
        try {
            sp = Store.prefs(c, "home");
            p = sp.getString("system_font_path", "");
            // Kobo folders were called KindleFonts before 1.2.1
            if (p != null && Transfer.KOBO_NAMES && p.startsWith("/data/media/0/KindleFonts/")) p = KINDLE + p.substring("/data/media/0/KindleFonts/".length());
            blocks = Blocks.on(c);
            w = weight(c);
        } catch (Throwable ignored) { }
        if (p == null) p = "";
        // New installs default to the bundled LXGW WenKai (it used to apply only if chosen manually). Once the user has chosen a font / chosen "System default",
        // font_choice_made=true and it's no longer overridden. The font file is bind-mounted by the host to /data/media/0/Fonts.
        String fn = "";
        try { fn = sp == null ? "" : sp.getString("system_font_name", ""); } catch (Throwable ignored) { }
        // empty system_font_name = never chosen; after choosing "System default" the name is "System default", don't override the user's choice
        if (p.length() == 0 && fn.length() == 0 && sp != null && !sp.getBoolean("font_choice_made", false)) {
            File wf = new File("/data/media/0/Fonts/LXGWWenKai-Regular.ttf");
            if (wf.isFile()) {
                p = wf.getPath();
                try {
                    sp.edit().putString("system_font_path", p)
                        .putString("system_font_name", "霞鹜文楷")
                        .putString("reader_font_path", p)
                        .putString("reader_font_name", "霞鹜文楷")
                        .putBoolean("font_choice_made", true).apply();
                } catch (Throwable ignored) { }
            }
        }
        String key = p + "|" + blocks + "|" + w;
        if (key.equals(cachedKey) && cached != null) return;
        cachedKey = key;
        cached = null; cachedBold = null; tight = false; bodyFake = false; boldFake = false;
        if (p.length() > 0) {
            try { cached = Typeface.createFromFile(p); } catch (Throwable ignored) { }
            // A system font is chosen (LXGW WenKai and the like, single weight): in Blocks style bold is fake-bolded; with UI weight "Bold" body text is fake-bolded too
            if (cached != null && blocks) { boldFake = w > 0; bodyFake = w == 2; if (w > 0) cachedBold = cached; }
        } else if (blocks && w > 0) {
            // Which glyph weight each of the body / bold roles uses
            cached = family(w == 2 ? "Bold" : "Medium", w == 2 ? "STHeitiBold" : "STHeitiMedium");
            bodyFake = cached != null && !lastRealCjk && w == 2;
            cachedBold = family(w == 2 ? "Heavy" : "Bold", "STHeitiBold");
            boldFake = cachedBold != null && !lastRealCjk;
            tight = cached != null;
        }
        if (cached == null) { cached = Typeface.DEFAULT; bodyFake = false; }
        if (cachedBold == null) { cachedBold = Typeface.create(cached, Typeface.BOLD); boldFake = false; }
    }

    /**
     * A Typeface composed of several fonts: Latin first (a weight of Amazon Ember, otherwise Roboto Bold), then Chinese (a weight of STHeiti),
     * followed by the system fallback fonts (Japanese, symbols…). Each character uses the first font that has it.
     * Android 7.1's FontFamily / createFromFamiliesWithDefault are hidden APIs, called via reflection (we're a platform-signed system app).
     * Without STHeiti on the device lastRealCjk = false, and the caller enables fake bold for that role (Chinese is DroidSansFallback).
     */
    private static Typeface family(String emberWeight, String heiti) {
        lastRealCjk = false;
        try {
            String latin = KINDLE + "Amazon-Ember-" + emberWeight + ".ttf";
            if (!new File(latin).canRead()) latin = "/system/fonts/Roboto-Bold.ttf";
            String cjk = KINDLE + heiti + ".ttf";
            boolean realCjk = new File(cjk).canRead();
            Class<?> ff = Class.forName("android.graphics.FontFamily");
            java.lang.reflect.Method add = ff.getMethod("addFont", String.class, int.class);
            java.util.List<Object> fams = new java.util.ArrayList<Object>();
            Object a = ff.newInstance();
            if ((Boolean) add.invoke(a, latin, 0)) fams.add(a);
            if (realCjk) { Object b = ff.newInstance(); if ((Boolean) add.invoke(b, cjk, 0)) fams.add(b); else realCjk = false; }
            if (fams.isEmpty()) return null;
            Object arr = java.lang.reflect.Array.newInstance(ff, fams.size());
            for (int i = 0; i < fams.size(); i++) java.lang.reflect.Array.set(arr, i, fams.get(i));
            Typeface t = (Typeface) Typeface.class.getMethod("createFromFamiliesWithDefault", arr.getClass()).invoke(null, arr);
            lastRealCjk = realCjk;
            return t;
        } catch (Throwable e) {
            android.util.Log.w("VeraHome", "ui font: " + e);
            return null;
        }
    }

    static Typeface typeface(Context c) { load(c); return cached; }

    /**
     * Change the system font (Settings' "System font" goes through here): launcher / settings / reader change together; with "Apply to all apps" on,
     * tell the host (SYSTEM_FONT), and if it differs from what the host currently uses, ask whether to restart Android. path = null: back to system default.
     */
    static void setSystem(final android.app.Activity a, String path, String name) {
        android.content.SharedPreferences prefs = Store.prefs(a, "home");
        prefs.edit().putString("system_font_path", path).putString("system_font_name", name)
            .putString("reader_font_path", path).putString("reader_font_name", name)
            .putBoolean("font_choice_made", true).commit();
        if (!prefs.getBoolean("system_font_all", true)) return;
        HostLink.settings("SYSTEM_FONT=" + (path == null ? "default" : path) + "\n");
        String live = HostLink.kv(HostLink.KFB + "settings").get("SYSTEM_FONT_LIVE");
        if ((path == null ? "" : path).equals(live == null ? "" : live)) return;
        new VeraDialog.Builder(a).title(L.s("Restart Android", "重启 Android")).message(L.s("Android needs to restart for other apps to use this font too (about 15 s). The launcher and reader have already switched.", "需要重启 Android 才能让其他应用也用这个字体（约 15 秒）。桌面和阅读器已经换好了。"))
            .negative(L.s("Later", "稍后"), null).positive(L.s("Restart now", "现在重启"), new Runnable() { @Override public void run() { HostLink.cmd("restart"); } }).show();
    }

    /** Change only the reader's body font (also update the copy saved in the reader's own settings, otherwise it keeps the last choice). path = null: system default. */
    static void setReader(Context c, String path, String name) {
        Store.prefs(c, "home").edit().putString("reader_font_path", path).putString("reader_font_name", name).commit();
        Store.prefs(c, "reader").edit().putString("font", path).putString("fontName", name).commit();
    }

    static Typeface bold(Context c) { load(c); return cachedBold; }

    static void apply(TextView t, boolean bold) {
        load(t.getContext());
        t.setTypeface(bold ? cachedBold : cached);
        boolean fake = bold ? boldFake : bodyFake;
        if (fake || t.getPaint().isFakeBoldText()) t.getPaint().setFakeBoldText(fake);
        if (tight) t.setIncludeFontPadding(false);
    }
}
