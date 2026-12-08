package com.veradroid.home;

import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Build;
import android.text.TextUtils;
import android.util.SparseArray;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;
import java.util.Map;

/**
 * The "blocks" UI style (Settings / UI style): four bottom tabs Home / Files / Apps / Me. Each tab and each settings page
 * under Me is a complete view tree in the same FrameLayout, and switching only changes visibility (like the classic home /
 * library: one refresh per page change). Each page keeps a "signature" (the data it uses); if unchanged the page is shown
 * as is, otherwise it is rebuilt synchronously before showing.
 *
 * All data comes from existing places: the library index and covers ({@link Lib}), reading progress (reader prefs),
 * reading time ({@link Stats}), the app list and icons ({@link HomeActivity}), the host status and settings files ({@link HostLink}).
 */
final class BlocksHome {
    static final int HOME = 0, FILES = 1, APPS = 2, ME = 3;
    static final int S_DISPLAY = 10, S_POWER = 11, S_STORAGE = 12, S_ABOUT = 13, S_CARDS = 14, S_LIBRARY = 15, S_CONTROLS = 16, S_UI = 17, S_DISPLAY_ADV = 18;
    /** Blocks settings pages made from the classic settings categories: S_CATS = category list (all settings), S_CATS + 1 + t = category t. Built only when opened, dropped when returning to a tab. */
    static final int S_CATS = 30;
    static int catKey(int t) { return S_CATS + 1 + Math.max(-1, Math.min(HomeActivity.CAT_COUNT - 1, t)); }
    static boolean isCat(int key) { return key >= S_CATS && key <= S_CATS + HomeActivity.CAT_COUNT; }
    /** Records the path when drilling into settings pages (System & about → All settings → Gestures) so Back steps out one level at a time. */
    private final java.util.ArrayList<Integer> trail = new java.util.ArrayList<Integer>();

    final HomeActivity a;
    final SharedPreferences prefs;
    private final FrameLayout shell;
    private final LinearLayout root;
    private final FrameLayout body;
    ColorHome colorHome;
    private final Blocks.Nav nav;
    private final TextView stLeft, stRight;
    private final Icons.IconView stWifi;
    private final SparseArray<View> pages = new SparseArray<View>();
    private final SparseArray<String> sigs = new SparseArray<String>();
    private int cur = -1;
    /** Where Back goes from a settings page / all-books page (usually Me; Home when entered from Home's "All"). */
    int backTo = ME;
    final BlocksFiles files;
    final BlocksSettings settings;

    BlocksHome(HomeActivity activity) {
        a = activity;
        prefs = Store.prefs(a, "home");
        files = new BlocksFiles(this);
        settings = new BlocksSettings(this);
        shell = new FrameLayout(a);
        root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        // no background: below is HomeActivity's page (white paper, or the wallpaper on the Home tab, see HomeActivity.blocksWall)
        // top line of small text: name on the left, time and battery on the right (changes only on page switches and on the minute)
        LinearLayout st = new LinearLayout(a);
        st.setOrientation(LinearLayout.HORIZONTAL);
        st.setGravity(Gravity.CENTER_VERTICAL);
        st.setPadding(dp(16), dp(5), dp(16), dp(4));
        st.setBackgroundColor(Color.WHITE);   // keep the top line of small text off the wallpaper
        Icons.IconView logo = new Icons.IconView(a, Icons.Kind.BOOK);
        if (Blocks.color(a)) logo.setColor(Palette.GREEN);
        st.addView(logo, Blocks.lp(dp(16), dp(16)));
        stLeft = Ui.text(a, "", 12, true);
        stLeft.setSingleLine(true);
        stLeft.setEllipsize(android.text.TextUtils.TruncateAt.END);
        stLeft.setPadding(dp(6), 0, dp(8), 0);
        st.addView(stLeft, Blocks.weight(1));
        stWifi = new Icons.IconView(a, Icons.Kind.WIFI);
        LinearLayout.LayoutParams wp = Blocks.lp(dp(15), dp(15));
        wp.rightMargin = dp(6);
        stWifi.setVisibility(View.GONE);
        st.addView(stWifi, wp);
        stRight = Ui.text(a, "", 12, false);
        if (Blocks.color(a)) { stLeft.setTextColor(Palette.INK); stRight.setTextColor(Palette.MUTED); }
        st.addView(stRight);
        root.addView(st);
        View stRule = Ui.rule(a, 1, Blocks.color(a) ? Palette.LINE : Color.BLACK);
        root.addView(stRule);
        if (Blocks.color(a)) { st.setVisibility(View.GONE); stRule.setVisibility(View.GONE); }
        body = new FrameLayout(a);
        root.addView(body, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        final boolean twoTabs = Blocks.color(a);
        nav = new Blocks.Nav(a,
            twoTabs ? L.a(new String[] { "Home", "Me" }, new String[] { "首页", "我的" })
                    : L.a(new String[] { "Home", "Files", "Apps", "Me" }, new String[] { "首页", "文件", "应用", "我的" }),
            twoTabs ? new Icons.Kind[] { Icons.Kind.HOME, Icons.Kind.USER }
                    : new Icons.Kind[] { Icons.Kind.HOME, Icons.Kind.FOLDER, Icons.Kind.GRID, Icons.Kind.USER },
            new Blocks.Nav.Listener() {
                @Override public void onTab(int i) {
                    int key = twoTabs ? (i == 0 ? HOME : ME) : i;
                    if (key == cur) { if (key == FILES && files.toRoot()) a.changed(); return; }
                    Blocks.swipe(a, order(key) > order(cur) ? Blocks.DIR_LEFT : Blocks.DIR_RIGHT, Blocks.KIND_PAGE);
                    show(key);
                    a.changed();
                    // no extra full-screen COLORFULL 220 ms after a tab switch any more (that was the visible "flash")
                }
            });
        shell.addView(root, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        FrameLayout.LayoutParams np = new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        np.gravity = Gravity.BOTTOM;
        shell.addView(nav, np);
        if (a.standalone) nav.setVisibility(View.GONE);   // settings shown over an app: no Home / Files / Apps tabs
    }

    View root() { return shell; }

    /** Tag of the continuously scrolling area on settings pages: page keys find it and scroll it. */
    static final String SCROLL_TAG = "vera-settings-scroll";

    /** Hardware page / volume keys in the launcher: scroll My, turn the app grid. */
    boolean scrollKey(int code) {
        int dir = 0;
        if (code == android.view.KeyEvent.KEYCODE_VOLUME_DOWN || code == android.view.KeyEvent.KEYCODE_PAGE_DOWN
                || code == android.view.KeyEvent.KEYCODE_DPAD_DOWN || code == android.view.KeyEvent.KEYCODE_DPAD_RIGHT) dir = 1;
        else if (code == android.view.KeyEvent.KEYCODE_VOLUME_UP || code == android.view.KeyEvent.KEYCODE_PAGE_UP
                || code == android.view.KeyEvent.KEYCODE_DPAD_UP || code == android.view.KeyEvent.KEYCODE_DPAD_LEFT) dir = -1;
        if (dir == 0) return false;
        if (cur == ME && meScroll != null) {
            meScroll.scrollBy(0, dir * Math.max(dp(100), meScroll.getHeight() * 3 / 4));
            return true;
        }
        if (cur == HOME && colorHome != null) { colorHome.pageKey(dir); return true; }
        if (cur >= 10) {
            View v = pages.get(cur);
            View sv = v == null ? null : v.findViewWithTag(SCROLL_TAG);
            if (sv instanceof android.widget.ScrollView) {
                sv.scrollBy(0, dir * Math.max(dp(100), sv.getHeight() * 3 / 4));
                return true;
            }
        }
        return false;
    }

    /** Direction of the page-change animation: tabs go left to right, settings pages are to the right of Me. */
    private static int order(int key) { return key < 0 ? 0 : key >= 10 ? 4 : key; }

    /** The user opens a page (settings category, all books…): wipe left; Back: wipe right. */
    /** Opens the blocks settings page for classic settings category t (-1 = the all-settings category list); Back returns to the current page. */
    void push(int key) {
        if (cur >= 10 && cur != key) trail.add(cur); else if (cur < 10) { trail.clear(); backTo = cur < 0 ? ME : cur; }
        go(key);
    }
    void openCat(int t) { push(catKey(t)); }

    void go(int key) { Blocks.swipe(a, order(key) >= order(cur) ? Blocks.DIR_LEFT : Blocks.DIR_RIGHT, Blocks.KIND_PAGE); show(key); a.changed(); }
    int current() { return cur < 0 ? HOME : cur; }
    int dp(int v) { return Ui.dp(a, v); }

    // ------------------------------------------------------------------ switching

    /** Shows a page: if its signature changed, rebuild it synchronously first, then make only it visible. */
    void show(int key) {
        Perf.measure(a.perfRoot(), "blocks " + key);
        if (!Blocks.color(a) && (key == HOME || key == FILES)) a.ensureLib();
        if (key < 10) dropCats();
        View v = page(key);
        for (int i = 0; i < body.getChildCount(); i++) {
            View c = body.getChildAt(i);
            int vis = c == v ? View.VISIBLE : View.GONE;
            if (c.getVisibility() != vis) c.setVisibility(vis);
        }
        int prevCur = cur;
        cur = key;
        a.blocksWall(key);
        if (Blocks.color(a)) {
            nav.setActive(key == HOME ? 0 : 1);
            nav.setVisibility(key >= 10 ? View.GONE : (a.standalone ? View.GONE : View.VISIBLE));
        }
        else nav.setActive(key == S_LIBRARY ? HOME : key >= 10 ? ME : key);
        if (key == HOME) { tickClock(); if (colorHome != null) colorHome.tick(); }
        if (key == ME) refreshMe();
        if (key == S_STORAGE && prevCur != S_STORAGE) HostLink.cmd("status");
        if (key == catKey(HomeActivity.CAT_XFER_)) a.updateTransferInfo();
    }

    /** When returning to the tabs, drop the pages made from the classic settings (rarely used, they would hold memory; 512 MB models must run too). */
    private void dropCats() {
        trail.clear();
        for (int k = S_CATS; k <= S_CATS + HomeActivity.CAT_COUNT; k++) {
            View v = pages.get(k);
            if (v == null) continue;
            body.removeView(v);
            pages.remove(k);
            sigs.remove(k);
        }
    }

    /** The current page's data may have changed (library scanned, covers made, apps installed / removed): rebuild the current page if its signature changed (one refresh); other pages wait until shown. */
    private final Runnable dataChangedLater = new Runnable() { @Override public void run() { dataChanged(); } };
    void dataChanged() {
        // not isShown(): in onResume after returning from an app the window is not shown yet, and that is exactly when the page should be swapped before the first frame
        if (cur < 0 || shell.getParent() == null || shell.getVisibility() != View.VISIBLE) return;
        if (a.touching()) { a.afterTouch(dataChangedLater); return; }   // finger still down: swap after release and tap handling (see HomeActivity.touching)
        String s = sig(cur);
        if (!s.equals(sigs.get(cur))) show(cur);
    }

    private View page(int key) {
        String s = sig(key);
        View v = pages.get(key);
        if (v != null && s.equals(sigs.get(key))) return v;
        // Home: if the card layout is unchanged, replace only the cards whose data changed (stats, new covers…) instead of rebuilding the page
        if (v != null && key == HOME && patchHome()) { sigs.put(key, s); return v; }
        View nv = build(key);
        if (v != null) body.removeView(v);
        nv.setVisibility(View.GONE);
        body.addView(nv, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        pages.put(key, nv);
        sigs.put(key, s);
        return nv;
    }

    /** When home is idle: build and measure the four tabs in advance (invisible) so the first tap on any of them only swaps a tree. */
    void prebuild(View warmTarget) {
        int[] list = prebuildList();
        for (int k : list) {
            View v = pages.get(k);
            if (v != null && sig(k).equals(sigs.get(k))) continue;
            v = page(k);
            a.warmIn(v, body);
            return;   // one page at a time; the next one at the next idle
        }
    }
    /** Pages prebuilt when idle: the four tabs and the settings pages under Me (prebuilt like the classic settings pages). */
    private int[] prebuildList() {
        if (Blocks.color(a)) return new int[] { HOME, ME };   // settings pages are heavy now that categories are inlined
        return Ui.ONE_CORE ? new int[] { HOME, FILES, APPS, ME }
                : new int[] { HOME, FILES, APPS, ME, S_DISPLAY, S_DISPLAY_ADV, S_CONTROLS, S_POWER, S_STORAGE, S_UI, S_ABOUT, S_CARDS };
    }
    private int[] PREBUILD = new int[] { HOME, ME };
    boolean prebuilt() { int[] list = prebuildList(); for (int k : list) if (pages.get(k) == null || !sig(k).equals(sigs.get(k))) return false; return true; }

    private String sig(int key) {
        String caps = Blocks.caps(a) + "/" + Fonts.weight(a);   // English captions or UI font weight changed: every page must be rebuilt
        switch (key) {
        case HOME: {
            Calendar c = Calendar.getInstance();
            if (Blocks.color(a)) {
                return caps + "|a|" + a.appsVersion() + "|" + prefs.getInt("sort", 0) + "|" + prefs.getInt("cols", 3)
                    + "|" + prefs.getString("blk_pins", "") + prefs.getString("blk_hidden", "")
                    + "|" + prefs.getString("name", "Colorful You") + "|" + c.get(Calendar.DAY_OF_YEAR);
            }
            return caps + "|" + Lib.version() + "|" + prefs.getString(BlocksCards.KEY, BlocksCards.DEFAULT) + "|" + Stats.weekMs(a) / 60000 + "|" + Stats.bookmarkCount(a)
                + "|" + prefs.getLong("la_time", 0) + "|" + c.get(Calendar.DAY_OF_YEAR)
                + "|" + a.appsVersion() + "|" + prefs.getString("blk_quick", "") + "|" + a.libOn() + "|" + prefs.getInt(Blocks.WALLCARD_KEY, 0);
        }
        case FILES: return caps + "|" + files.sig();
        case APPS: return appsSig(caps, a.appsVersion());
        case ME: return caps + "|" + prefs.getString("name", "Colorful You") + "|" + a.appsVersion() + "|" + storageUsed();
        case S_LIBRARY: return caps + "|" + Lib.version() + "|" + libSort;
        default: return caps + "|" + settings.sig(key);
        }
    }

    private String appsSig(String caps, long appsVer) {
        return caps + "|" + appsVer + "|" + prefs.getInt("cols", 3) + "|" + prefs.getInt("iconstyle", 0) + "|" + prefs.getString("blk_pins", "") + prefs.getString("blk_hidden", "") + showHidden + prefs.getInt("sort", 0);
    }

    private View build(int key) {
        switch (key) {
        case HOME: return buildHome();
        case FILES: return files.build();
        case APPS: return buildApps();
        case ME: return buildMe();
        case S_LIBRARY: return buildLibrary();
        default: return settings.build(key);
        }
    }

    /** Invalidates a built page (a setting changed its content); it is rebuilt the next time it is shown. */
    void invalidate(int key) { sigs.put(key, "x"); }

    boolean back() {
        if (Blocks.color(a)) {
            if (cur >= 10) {
                Blocks.swipe(a, Blocks.DIR_RIGHT, Blocks.KIND_PAGE);
                show(trail.isEmpty() ? backTo : trail.remove(trail.size() - 1));
                a.changed();
                return true;
            }
            if (cur != HOME) { Blocks.swipe(a, Blocks.DIR_RIGHT, Blocks.KIND_PAGE); show(HOME); a.changed(); }
            return true;
        }
        if (cur >= 10) {
            Blocks.swipe(a, Blocks.DIR_RIGHT, Blocks.KIND_PAGE);
            show(trail.isEmpty() ? backTo : trail.remove(trail.size() - 1));
            a.changed();
            return true;
        }
        if (cur == FILES && files.up()) { a.changed(); return true; }
        if (cur != HOME) { Blocks.swipe(a, Blocks.DIR_RIGHT, Blocks.KIND_PAGE); show(HOME); a.changed(); return true; }
        return true;
    }

    void refreshStatus(String clock, String state, boolean wifiConnected) {
        if (colorHome != null) colorHome.refreshStatus(clock, state, wifiConnected);
        String name = prefs.getString("name", "Colorful You");
        if (name.length() == 0) name = "Colorful You";
        if (!name.contentEquals(stLeft.getText())) stLeft.setText(name);
        int wvis = wifiConnected ? View.VISIBLE : View.GONE;
        if (stWifi.getVisibility() != wvis) stWifi.setVisibility(wvis);
        String r = state.length() == 0 ? clock : clock + "    " + state;
        if (!r.contentEquals(stRight.getText())) stRight.setText(r);
        refreshMe();
    }

    // ------------------------------------------------------------------ minute tick: only the clock card's text changes

    private final List<TextView> clocks = new ArrayList<TextView>();
    private int tickDay = -1;
    void tickClock() {
        String t = Ui.clock(a);
        for (TextView v : clocks) if (v.isAttachedToWindow() && !t.contentEquals(v.getText())) v.setText(t);
        if (colorHome != null) colorHome.tick();
        int day = Calendar.getInstance().get(Calendar.DAY_OF_YEAR);
        if (tickDay >= 0 && day != tickDay && cur == HOME) dataChanged();   // past midnight: date, calendar and poem all change (once a day)
        tickDay = day;
    }

    // ------------------------------------------------------------------ Home

    /** One card on Home: which card, where it hangs, and the data it was built from ({@link #cardSig}). view null = it could not be built then. */
    private static final class Slot { String id, sig; View view; }
    private final List<Slot> homeSlots = new ArrayList<Slot>();
    private String homeLayoutSig;

    /** Home layout: which cards, their order, orientation, font, card veil, the book count in the title. A change here rebuilds the whole page. */
    private String homeLayoutSig() {
        boolean wide = a.getResources().getDisplayMetrics().widthPixels > a.getResources().getDisplayMetrics().heightPixels;
        return Blocks.caps(a) + "/" + Fonts.weight(a) + "|" + prefs.getString(BlocksCards.KEY, BlocksCards.DEFAULT) + "|" + a.libOn()
            + "|" + prefs.getInt(Blocks.WALLCARD_KEY, 0) + "|" + wide + "|" + (a.libOn() ? Lib.all().size() : 0);
    }

    /** Data a card uses (matches the items in sig(HOME): each item lands on at least one card). */
    private String cardSig(String id) {
        int day = Calendar.getInstance().get(Calendar.DAY_OF_YEAR);
        if ("continue".equals(id)) return Lib.version() + "|" + prefs.getString("la_pkg", "") + prefs.getLong("la_time", 0) + "|" + a.appsVersion();
        if ("stats".equals(id)) return Stats.weekMs(a) / 60000 + "|" + Stats.bookmarkCount(a);
        if ("recent".equals(id)) return String.valueOf(Lib.version());

        if ("apps".equals(id)) return prefs.getString("blk_quick", "") + "|" + a.appsVersion();
        if (BlocksCards.isWidget(id)) return "";   // widgets update themselves; rebuilding would mean rebinding
        return String.valueOf(day);   // clock (date), calendar, poem
    }

    /**
     * Home's signature changed but its layout did not: rebuild only the cards whose data changed and put them in the same
     * place (other cards, the title and the pager stay). All replacements are built first and swapped together; if one cannot
     * be built, return false so the caller rebuilds the page. The caller ensures no finger is on the screen (dataChanged).
     */
    private boolean patchHome() {
        if (homeSlots.isEmpty() || !homeLayoutSig().equals(homeLayoutSig)) return false;
        List<Slot> todo = new ArrayList<Slot>();
        List<String> newSigs = new ArrayList<String>();
        for (Slot sl : homeSlots) {
            String cs = cardSig(sl.id);
            if (cs.equals(sl.sig)) continue;
            if (sl.view == null || !(sl.view.getParent() instanceof ViewGroup)) return false;
            todo.add(sl); newSigs.add(cs);
        }
        if (todo.isEmpty()) return true;
        List<View> made = new ArrayList<View>();
        for (Slot sl : todo) {
            View c = card(sl.id);
            if (c == null) return false;
            if (c.getBackground() == null) c.setBackground(new Blocks.Veil());
            made.add(c);
        }
        for (int i = 0; i < todo.size(); i++) {
            Slot sl = todo.get(i);
            ViewGroup parent = (ViewGroup) sl.view.getParent();
            int idx = parent.indexOfChild(sl.view);
            ViewGroup.LayoutParams lp = sl.view.getLayoutParams();
            dropClocksIn(sl.view);
            parent.removeViewAt(idx);
            parent.addView(made.get(i), idx, lp);
            sl.view = made.get(i);
            sl.sig = newSigs.get(i);
        }
        return true;
    }

    /** Clocks inside a replaced card stop receiving minute updates. */
    private void dropClocksIn(View old) {
        for (int i = clocks.size() - 1; i >= 0; i--) {
            View v = clocks.get(i);
            while (v != null && v != old) v = v.getParent() instanceof View ? (View) v.getParent() : null;
            if (v == old) clocks.remove(i);
        }
    }

    private View buildHome() {
        clocks.clear();
        homeSlots.clear();
        homeLayoutSig = homeLayoutSig();
        if (Blocks.color(a)) { colorHome = new ColorHome(this); return colorHome.build(); }
        colorHome = null;
        LinearLayout pg = new LinearLayout(a);
        pg.setOrientation(LinearLayout.VERTICAL);
        int n = a.libOn() ? Lib.all().size() : 0;
        LinearLayout head = Blocks.pageHead(a, "Library / " + n + " books", L.s("Home", "首页"), Blocks.squareButton(a, Icons.Kind.MORE, new View.OnClickListener() {
            @Override public void onClick(View v) { a.mainMenu(); }
        }));
        head.setBackground(new Blocks.Veil());   // with a wallpaper the title row also gets a white layer (as dense as the "card veil" setting)
        pg.addView(head);
        LinearLayout cards = new LinearLayout(a);
        cards.setOrientation(LinearLayout.VERTICAL);
        cards.setPadding(dp(16), 0, dp(16), dp(8));
        // landscape: two columns, cards alternate left and right (each column top to bottom); portrait: one column
        boolean wide = a.getResources().getDisplayMetrics().widthPixels > a.getResources().getDisplayMetrics().heightPixels;
        LinearLayout colL = cards, colR = null;
        if (wide) {
            LinearLayout two = new LinearLayout(a);
            two.setOrientation(LinearLayout.HORIZONTAL);
            colL = new LinearLayout(a); colL.setOrientation(LinearLayout.VERTICAL);
            colR = new LinearLayout(a); colR.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams lp1 = Blocks.weight(1); lp1.rightMargin = dp(8);
            LinearLayout.LayoutParams lp2 = Blocks.weight(1); lp2.leftMargin = dp(8);
            two.addView(colL, lp1); two.addView(colR, lp2);
            cards.addView(two, Blocks.match());
        }
        int n0 = 0;
        for (String id : BlocksCards.order(a)) {
            Slot sl = new Slot();
            sl.id = id;
            sl.sig = cardSig(id);
            homeSlots.add(sl);
            View c = card(id);
            sl.view = c;
            if (c == null) continue;
            if (c.getBackground() == null) c.setBackground(new Blocks.Veil());   // frameless cards (Recently read…) don't put text straight on the wallpaper
            LinearLayout col = colR != null && (n0 % 2 == 1) ? colR : colL;
            col.addView(c, Blocks.gap(a, col.getChildCount() == 0 ? 2 : 10));
            n0++;
            if (id.equals(flashCard) && Blocks.anim(a) > 0) flashOnce(c);
        }
        flashCard = null;
        if (n0 == 0) {
            LinearLayout e = Blocks.empty(a, Icons.Kind.WIDGET, L.s("No cards on Home", "首页上没有卡片"), L.s("Tap here to pick some: continue reading, clock, calendar, poem…", "点这里挑几张：继续阅读、时钟、日历、诗词……"), false);
            e.setClickable(true);
            e.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { backTo = HOME; go(S_CARDS); } });
            Blocks.fast(e);
            cards.addView(e, Blocks.match());
        }
        pg.addView(paged(cards), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return pg;
    }

    /** When content doesn't fit one screen, turn page by page (swipe or the pager below). The pager is hidden when it fits. */
    /** A card just added in "Home cards": the first time it appears it is inverted briefly and restored (two small refreshes) to show where it went. */
    String flashCard;
    private void flashOnce(final View v) {
        Paint p = new Paint();
        p.setColorFilter(new android.graphics.ColorMatrixColorFilter(new float[] { -1, 0, 0, 0, 255, 0, -1, 0, 0, 255, 0, 0, -1, 0, 255, 0, 0, 0, 1, 0 }));
        v.setLayerType(View.LAYER_TYPE_SOFTWARE, p);
        v.postDelayed(new Runnable() { @Override public void run() { v.setLayerType(View.LAYER_TYPE_NONE, null); } }, 450);
    }

    View paged(LinearLayout content) {
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        final PageScrollView sv = new PageScrollView(a);
        sv.addView(content);
        box.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        final Blocks.Pager pager = new Blocks.Pager(a, new Blocks.Pager.Listener() {
            @Override public void onPage(int dir) { Blocks.swipe(a, dir > 0 ? Blocks.DIR_UP : Blocks.DIR_DOWN, Blocks.KIND_LIST); if (sv.page(dir)) sv.firePage(); }
        });
        LinearLayout.LayoutParams pp = Blocks.match();
        pp.leftMargin = dp(16); pp.rightMargin = dp(16); pp.bottomMargin = dp(6);
        box.addView(pager, pp);
        final Runnable label = new Runnable() { @Override public void run() {
            pager.set(sv.currentPage(), sv.pages());
            int vis = sv.pages() > 1 ? View.VISIBLE : View.GONE;
            if (pager.getVisibility() != vis) pager.setVisibility(vis);
        } };
        pager.setVisibility(View.GONE);
        sv.setOnPage(new Runnable() { @Override public void run() { label.run(); a.changed(); } });
        // check the page count after every layout (the pager appearing / disappearing triggers another layout in the same frame)
        sv.getViewTreeObserver().addOnGlobalLayoutListener(new android.view.ViewTreeObserver.OnGlobalLayoutListener() {
            @Override public void onGlobalLayout() { if (sv.getHeight() > 0) label.run(); }
        });
        return box;
    }

    /** Long-press a card: move up / move down / remove / manage cards. Tappable things inside the card get the long-press too (otherwise they would swallow it). */
    private View card(final String id) {
        View v = card0(id);
        if (v != null && !BlocksCards.isWidget(id)) attachLong(v, new View.OnLongClickListener() { @Override public boolean onLongClick(View x) { cardMenu(id); return true; } });
        return v;
    }

    /**
     * Attached only to the card itself and to views that are already clickable. It used to go on every ViewGroup:
     * setOnLongClickListener makes a view long-clickable, and a long-clickable view swallows the whole touch, so taps never
     * reached the outer row's onClick and the Continue reading card did nothing (0.95 user diagnosis: the cover frame and the
     * right column covered the whole row and ate every tap). Long-presses on non-clickable areas bubble up to the card.
     */
    private static void attachLong(View v, View.OnLongClickListener l) { attachLong(v, l, true); }
    private static void attachLong(View v, View.OnLongClickListener l, boolean top) {
        if (top || v.isClickable()) v.setOnLongClickListener(l);
        if (v instanceof ViewGroup) { ViewGroup g = (ViewGroup) v; for (int i = 0; i < g.getChildCount(); i++) attachLong(g.getChildAt(i), l, false); }
    }

    private void cardMenu(final String id) {
        new VeraDialog.Builder(a).title(BlocksCards.name(a, id)).items(L.a(new String[] { "Move up", "Move down", "Remove from Home", "Manage Home cards…" },
                new String[] { "上移", "下移", "从首页移除", "管理首页卡片…" }), new VeraDialog.OnPick() {
            @Override public void onPick(int w) {
                List<String> l = BlocksCards.order(a);
                int i = l.indexOf(id);
                if (w == 3) { backTo = HOME; go(S_CARDS); return; }
                if (i < 0) return;
                if (w == 2) { if (BlocksCards.isWidget(id)) BlocksCards.removeWidget(a, BlocksCards.widgetId(id)); else { l.remove(i); BlocksCards.save(a, l); } }
                else { int j = i + (w == 0 ? -1 : 1); if (j < 0 || j >= l.size()) return; l.set(i, l.get(j)); l.set(j, id); BlocksCards.save(a, l); }
                show(HOME); a.changed();
            }
        }).negative(L.s("Cancel", "取消"), null).show();
    }

    private View card0(String id) {
        try {
            if ("continue".equals(id)) return continueCard();
            if ("stats".equals(id)) return statsCard();
            if ("recent".equals(id)) return recentCard();
            if ("clock".equals(id)) return clockCard();
            if ("calendar".equals(id)) return calendarCard();
            if ("poem".equals(id)) return poemCard();
            if ("apps".equals(id)) return quickAppsCard();
            if (BlocksCards.isWidget(id)) return widgetCard(BlocksCards.widgetId(id));
        } catch (Throwable t) { android.util.Log.w("VeraHome", "card " + id + ": " + t); }
        return null;
    }

    Lib.Book lastBook() {
        if (!a.libOn()) return null;
        Lib.Book best = null;
        for (Lib.Book b : Lib.all()) if (b.lastRead > 1 && b.percent < 100 && (best == null || b.lastRead > best.lastRead)) best = b;
        return best;
    }

    private View continueCard() {
        final Lib.Book book = lastBook();
        final String laPkg = prefs.getString("la_pkg", null);
        final long laTime = prefs.getLong("la_time", 0);
        final ResolveInfo app = laPkg == null || !BlocksCards.readers(a).contains(laPkg) ? null : a.findApp(laPkg);
        boolean appFirst = app != null && (book == null || laTime > book.lastRead);
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Blocks.frameDouble(a));
        int ip = dp(10);
        card.setPadding(ip, ip, ip + Blocks.shade(a), ip + Blocks.shade(a));
        if (book == null && app == null) card.addView(emptyRow());
        else card.addView(appFirst ? appRow(app, laPkg, laTime) : bookRow(book));
        // the other source has something too: a small line below that goes straight there
        if (appFirst && book != null) card.addView(alsoRow(L.s("Also reading: ", "也在读：") + "《" + book.title + "》 · " + BlocksCards.ago(book.lastRead), new View.OnClickListener() {
            @Override public void onClick(View v) { openBook(book); } }));
        else if (!appFirst && app != null) card.addView(alsoRow(L.s("Recently used: ", "最近用过：") + a.labelFor(app) + " · " + BlocksCards.ago(laTime), new View.OnClickListener() {
            @Override public void onClick(View v) { openApp(app); } }));
        return card;
    }

    /**
     * A row of the Continue reading card: a framed cover on the left (or the app's last screen), a white-on-black "Continue
     * reading" label at the top right, then title, progress, chapter, format · size · time, and at the bottom
     * "percentage … today" and a framed progress bar. The row height is fixed to the cover height (the right side is laid
     * out within it: top-aligned, progress bar at the bottom).
     */
    private LinearLayout continueRow(View coverOrThumb, String title, String l1, String l2, String l3, int pct, String when) {
        int cw = coverW(), ch = cw * 4 / 3;
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        FrameLayout cf = new FrameLayout(a);
        cf.setBackground(Blocks.frame(a));
        cf.setPadding(Blocks.stroke(a), Blocks.stroke(a), Blocks.stroke(a) + Blocks.shade(a), Blocks.stroke(a) + Blocks.shade(a));
        cf.addView(coverOrThumb, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        row.addView(cf, new LinearLayout.LayoutParams(cw + Blocks.shade(a), ch + Blocks.shade(a)));
        LinearLayout col = new LinearLayout(a);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(dp(14), 0, 0, 0);
        TextView chip = Blocks.chip(a, L.s("Continue reading", "继续阅读"));
        col.addView(chip, Blocks.match());
        TextView t = Ui.text(a, title, 19, true);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(0, dp(8), 0, 0);
        col.addView(t);
        if (l1 != null) col.addView(BlocksCards.line(a, l1, 15, true));
        if (l2 != null) { TextView c2 = BlocksCards.line(a, l2, 14, false); c2.setPadding(0, dp(6), 0, 0); col.addView(c2); }
        if (l3 != null) col.addView(BlocksCards.line(a, l3, 12, false));
        col.addView(new View(a), new LinearLayout.LayoutParams(1, 0, 1));
        LinearLayout foot = new LinearLayout(a);
        foot.addView(Ui.text(a, pct + "%", 12, false), Blocks.weight(1));
        foot.addView(Ui.text(a, when, 12, false));
        col.addView(foot);
        LevelBar bar = new LevelBar(a);
        bar.setEnabled(false);
        bar.setMax(100);
        bar.setValue(pct);
        col.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(12)));
        row.addView(col, new LinearLayout.LayoutParams(0, ch + Blocks.shade(a), 1));
        return row;
    }

    /** No book being read yet: the same frame with an empty cover. Tapping goes to Files. */
    private View emptyRow() {
        View empty = new View(a);
        empty.setBackgroundColor(Color.WHITE);
        LinearLayout row = continueRow(empty, L.s("No book in progress", "还没有在读的书"), L.s("Pick one in Files", "去“文件”里挑一本"), null, null, 0, "—");
        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { files.showSeg(0); show(FILES); a.changed(); } });
        Blocks.fast(row);
        return row;
    }

    private View alsoRow(String s, View.OnClickListener l) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, dp(8), 0, 0);
        r.addView(Blocks.hair(a));
        LinearLayout line = new LinearLayout(a);
        line.setGravity(Gravity.CENTER_VERTICAL);
        line.setPadding(0, dp(8), 0, 0);
        line.addView(BlocksCards.line(a, s, 14, false), Blocks.weight(1));
        line.addView(new Icons.IconView(a, Icons.Kind.CHEV_R), Blocks.lp(dp(16), dp(16)));
        r.addView(line);
        r.setClickable(true);
        r.setOnClickListener(l);
        Blocks.fast(r);
        return r;
    }

    private int coverW() { return Math.min(dp(130), a.getResources().getDisplayMetrics().widthPixels / 4); }

    private View bookRow(final Lib.Book b) {
        Bitmap bm = Lib.cover(a, b);
        if (bm == null && Lib.coverMissing(a, b)) { List<Lib.Book> one = new ArrayList<Lib.Book>(); one.add(b); Lib.generate(a, one); }
        String ch = Store.prefs(a, "reader").getString("ch:" + b.path, "");
        LinearLayout row = continueRow(new CoverView(a, b, bm, false), b.title, L.s("Read ", "读到 ") + b.percent + "%",
            ch.length() > 0 ? "【" + ch + "】" : null, b.ext() + " · " + BlocksCards.size(b.size) + " · " + BlocksCards.ago(b.lastRead), b.percent, BlocksCards.ago(b.lastRead));
        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openBook(b); } });
        Blocks.fast(row);
        row.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { a.bookMenu(b); return true; } });
        return row;
    }

    private View appRow(final ResolveInfo app, String pkg, long when) {
        Bitmap th = BlocksCards.lastAppThumb(a, pkg);
        View left;
        if (th != null) {
            ImageView iv = new ImageView(a);
            iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
            iv.setImageBitmap(th);
            left = iv;
        } else {
            ImageView iv = new ImageView(a);
            iv.setImageDrawable(a.iconFor(app));
            iv.setScaleType(ImageView.ScaleType.CENTER_INSIDE);
            iv.setBackgroundColor(Color.WHITE);
            left = iv;
        }
        LinearLayout row = continueRow(left, a.labelFor(app), L.s("Last used: ", "上次使用 ") + BlocksCards.ago(when), L.s("Third-party app · left: its screen when you left", "第三方应用 · 左边是离开时的画面"), L.s("Tap to return to this app", "点按回到这个应用"), 0, BlocksCards.ago(when));
        // a third-party app's progress is unknown: no progress bar
        LinearLayout col = (LinearLayout) row.getChildAt(1);
        col.getChildAt(col.getChildCount() - 1).setVisibility(View.GONE);
        col.getChildAt(col.getChildCount() - 2).setVisibility(View.INVISIBLE);
        row.setClickable(true);
        row.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { openApp(app); } });
        Blocks.fast(row);
        return row;
    }

    /** Continue reading: if the book file is gone (deleted / moved / storage not mounted), say so and rescan the library instead of doing nothing. */
    void openBook(Lib.Book b) {
        if (b.path == null || !new java.io.File(b.path).isFile()) {
            VeraToast.show(a, L.s("Can't find the file of ", "找不到") + "《" + b.title + "》" + L.s(". It may have been deleted or moved. Rescanning the library.", "的文件了，可能已被删除或移动。正在重新整理书库。"));
            Lib.scan(a, 0);
            return;
        }
        try { Lib.open(a, b); } catch (Throwable t) { VeraToast.show(a, L.s("Can't open this book: ", "打不开这本书：") + t.getMessage()); }
    }

    /** Continue reading: tell the user if the app was uninstalled / disabled instead of failing silently. */
    void openApp(ResolveInfo app) {
        String pkg = app.activityInfo.packageName;
        try {
            android.content.pm.ApplicationInfo ai = a.getPackageManager().getApplicationInfo(pkg, 0);
            if (!ai.enabled) { VeraToast.show(a, a.labelFor(app) + L.s(" is disabled. Enable it in Apps, then open it again.", " 已被停用，请到“应用”里启用后再打开。")); return; }
        } catch (Throwable t) { VeraToast.show(a, L.s("This app has been uninstalled.", "这个应用已经卸载了。")); prefs.edit().remove("la_pkg").apply(); show(HOME); a.changed(); return; }
        a.launch(app);
    }

    private View statsCard() {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        View.OnClickListener open = new View.OnClickListener() { @Override public void onClick(View v) {
            a.startActivity(new Intent(a, StatsActivity.class).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)); a.overridePendingTransition(0, 0); } };
        LinearLayout t1 = Blocks.tile(a, "This week", L.s("Reading time this week", "本周阅读时长"), Stats.shortDuration(Stats.weekMs(a)));
        LinearLayout t2 = Blocks.tile(a, "Bookmarks", L.s("Bookmarks & highlights", "书签与摘录"), String.valueOf(Stats.bookmarkCount(a)));
        for (LinearLayout t : new LinearLayout[] { t1, t2 }) { t.setClickable(true); t.setOnClickListener(open); Blocks.fast(t); }
        LinearLayout.LayoutParams p1 = Blocks.weight(1); p1.rightMargin = dp(5);
        LinearLayout.LayoutParams p2 = Blocks.weight(1); p2.leftMargin = dp(5);
        r.addView(t1, p1);
        r.addView(t2, p2);
        return r;
    }

    private View recentCard() {
        if (!a.libOn()) return null;
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.BOTTOM);
        head.addView(Blocks.titled(a, "Recent", L.s("Recently read", "最近阅读"), 17, true), Blocks.weight(1));
        // the system font has no › glyph: the arrow is drawn
        LinearLayout all = new LinearLayout(a);
        all.setGravity(Gravity.CENTER_VERTICAL);
        all.addView(Ui.text(a, L.s("All", "全部"), 15, false));
        all.addView(new Icons.IconView(a, Icons.Kind.CHEV_R), Blocks.lp(dp(14), dp(14)));
        all.setPadding(dp(12), dp(6), 0, dp(2));
        all.setClickable(true);
        all.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { backTo = HOME; go(S_LIBRARY); } });
        Blocks.fast(all);
        head.addView(all);
        box.addView(head);
        // the book just read comes first (even if the Continue reading card also shows it): this used to drop that book and sort
        // by "newer of last read and added time", so after reading a book the list looked unchanged while newly transferred /
        // rewritten files (e.g. status files in the Kobo library) came first
        List<Lib.Book> list = Lib.recentlyRead(3);
        if (list.isEmpty()) {
            box.addView(Blocks.empty(a, Icons.Kind.BOOK, L.s("No books in the library yet", "书库里还没有书"), L.s("Send some with the Transfer web page, or put them in the Books folder", "用传书网页传进来，或者放进 Books 文件夹"), false), Blocks.match());
            return box;
        }
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(0, dp(6), 0, 0);
        int colW = (a.getResources().getDisplayMetrics().widthPixels - dp(32) - dp(24)) / 3;
        int ch = Math.min(colW * 4 / 3, a.getResources().getDisplayMetrics().heightPixels / 4);   // landscape / small screens: covers must not fill the page
        List<Lib.Book> missing = new ArrayList<Lib.Book>();
        for (int i = 0; i < 3; i++) {
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1);
            if (i > 0) cp.leftMargin = dp(12);
            if (i < list.size()) {
                final Lib.Book b = list.get(i);
                Bitmap bm = Lib.cover(a, b);
                if (bm == null && Lib.coverMissing(a, b)) missing.add(b);
                FrameLayout cf = new FrameLayout(a);
                cf.setBackground(Blocks.frame(a));
                int st = Blocks.stroke(a), sh = Blocks.shade(a);
                cf.setPadding(st, st, st + sh, st + sh);
                cf.addView(new CoverView(a, b, bm, false), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
                col.addView(cf, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ch));
                TextView t = BlocksCards.line(a, b.title, 14, true);
                t.setPadding(0, dp(4), 0, 0);
                col.addView(t);
                LinearLayout meta = new LinearLayout(a);
                meta.addView(Ui.text(a, b.percent >= 100 ? L.s("Finished", "已读完") : b.percent + "%", 12, false), Blocks.weight(1));
                meta.addView(Ui.text(a, b.lastRead > 1 ? BlocksCards.ago(b.lastRead) : L.s("Unread", "未读"), 12, false));
                col.addView(meta);
                col.setClickable(true);
                col.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Lib.open(a, b); } });
                col.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { a.bookMenu(b); return true; } });
            }
            row.addView(col, cp);
        }
        if (!missing.isEmpty()) Lib.generate(a, missing);
        box.addView(row);
        return box;
    }

    private View clockCard() {
        LinearLayout card = Blocks.card(a);
        card.addView(Blocks.cap(a, "Clock"));
        TextView t = Ui.text(a, Ui.clock(a), 52, true);
        t.setGravity(Gravity.CENTER);
        clocks.add(t);
        card.addView(t, Blocks.match());
        TextView d = Ui.text(a, BlocksCards.dateLine(), 15, false);
        d.setGravity(Gravity.CENTER);
        card.addView(d, Blocks.match());
        return card;
    }

    private View calendarCard() {
        LinearLayout card = Blocks.card(a);
        Calendar now = Calendar.getInstance();
        int y = now.get(Calendar.YEAR), m = now.get(Calendar.MONTH) + 1, today = now.get(Calendar.DAY_OF_MONTH);
        String[] lun = Lunar.lunar(y, m, today);
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.BOTTOM);
        head.addView(Blocks.titled(a, "Calendar", L.zh() ? y + "年" + m + "月" : new java.text.SimpleDateFormat("MMMM yyyy", java.util.Locale.US).format(now.getTime()), 18, true), Blocks.weight(1));
        head.addView(Ui.text(a, (lun != null ? L.s("Lunar ", "农历") + lun[0] + lun[1] : "") + "  " + BlocksCards.weekdayLabel(now), 14, false));
        card.addView(head);
        Calendar first = (Calendar) now.clone();
        first.set(Calendar.DAY_OF_MONTH, 1);
        int lead = first.get(Calendar.DAY_OF_WEEK) - 1;   // Sunday is leftmost
        int days = now.getActualMaximum(Calendar.DAY_OF_MONTH);
        String[] labels = BlocksCards.monthLabels(y, m, days);
        LinearLayout wk = new LinearLayout(a);
        wk.setPadding(0, dp(6), 0, dp(2));
        for (String s : L.a(new String[] { "S", "M", "T", "W", "T", "F", "S" }, new String[] { "日", "一", "二", "三", "四", "五", "六" })) {
            TextView t = Ui.text(a, s, 13, true);
            t.setGravity(Gravity.CENTER);
            wk.addView(t, Blocks.weight(1));
        }
        card.addView(wk);
        card.addView(Blocks.hair(a));
        int cells = ((lead + days + 6) / 7) * 7;
        LinearLayout row = null;
        for (int i = 0; i < cells; i++) {
            if (i % 7 == 0) { row = new LinearLayout(a); card.addView(row); }
            int d = i - lead + 1;
            LinearLayout cell = new LinearLayout(a);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(0, dp(2), 0, dp(2));
            if (d >= 1 && d <= days) {
                boolean on = d == today;
                TextView n = Ui.text(a, String.valueOf(d), 15, on);
                TextView l = Ui.text(a, labels[d], 9, false);
                l.setSingleLine(true);
                n.setGravity(Gravity.CENTER);   // children of a vertical LinearLayout fill its width by default: centre the text itself
                l.setGravity(Gravity.CENTER);
                if (on) { cell.setBackgroundColor(Color.BLACK); n.setTextColor(Color.WHITE); l.setTextColor(Color.WHITE); }
                cell.addView(n);
                cell.addView(l);
            }
            row.addView(cell, new LinearLayout.LayoutParams(0, dp(42), 1));
        }
        return card;
    }

    private View poemCard() {
        String[] p = BlocksCards.poemOfDay(a);
        if (p == null) return null;
        LinearLayout card = Blocks.card(a);
        card.addView(Blocks.cap(a, "Daily poem"));
        // Two lines: for a sonnet, its opening couplet. In English a trailing , ; : becomes an ellipsis, since the sentence goes on.
        String second = p[3];
        if (!L.zh() && second.matches(".*[,;:]$")) second = second.substring(0, second.length() - 1) + "…";
        TextView t = Ui.text(a, p[2] + "\n" + second, 17, false);
        t.setGravity(Gravity.CENTER);
        t.setLineSpacing(0, 1.3f);
        t.setPadding(0, dp(4), 0, dp(4));
        card.addView(t, Blocks.match());
        TextView w = Ui.text(a, L.zh() ? "—— " + p[1] + "《" + p[0] + "》" : "— " + p[1] + ", " + p[0], 13, false);
        w.setGravity(Gravity.RIGHT);
        card.addView(w, Blocks.match());
        return card;
    }

    private View quickAppsCard() {
        LinearLayout card = Blocks.card(a);
        card.addView(Blocks.titled(a, "Quick apps", L.s("Quick apps", "快捷应用"), 17, true));
        LinearLayout row = new LinearLayout(a);
        row.setPadding(0, dp(6), 0, 0);
        int n = 0;
        for (String pkg : prefs.getString("blk_quick", "").split(",")) {
            final ResolveInfo ri = pkg.length() == 0 ? null : a.findApp(pkg);
            if (ri == null) continue;
            LinearLayout c = new LinearLayout(a);
            c.setOrientation(LinearLayout.VERTICAL);
            c.setGravity(Gravity.CENTER_HORIZONTAL);
            ImageView iv = new ImageView(a);
            iv.setImageDrawable(a.iconFor(ri));
            c.addView(iv, Blocks.lp(dp(52), dp(52)));
            TextView t = BlocksCards.line(a, a.labelFor(ri), 13, false);
            t.setGravity(Gravity.CENTER);
            c.addView(t, Blocks.match());
            c.setClickable(true);
            c.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { a.launch(ri); } });
            Blocks.fast(c);
            row.addView(c, Blocks.weight(1));
            if (++n == 5) break;
        }
        if (n == 0) { card.addView(Blocks.empty(a, Icons.Kind.GRID, L.s("No apps picked yet", "还没挑应用"), L.s("Me / Home cards / Quick apps", "我的／首页卡片／快捷应用"), false), Blocks.match()); return card; }
        for (; n < 5; n++) row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        card.addView(row);
        return card;
    }

    private View widgetCard(int id) {
        LinearLayout card = Blocks.card(a);
        card.setPadding(dp(4), dp(4), dp(4), dp(4));
        View w = BlocksCards.widgetView(a, id);
        if (w == null) { card.addView(Ui.text(a, L.s("This widget is gone (app uninstalled?). Remove it in Me / Home cards.", "这个小部件已经不在了（应用被卸载？）。在“我的／首页卡片”里移除。"), 14, false)); return card; }
        card.addView(w, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(BlocksCards.widgetHeightDp(a, id))));
        return card;
    }

    // ------------------------------------------------------------------ all books ("All" on Home's Recently read)

    private int libSort, libPage, libPer;
    private LinearLayout libGrid;
    private Blocks.Pager libPager;

    private View buildLibrary() {
        LinearLayout pg = new LinearLayout(a);
        pg.setOrientation(LinearLayout.VERTICAL);
        pg.addView(Blocks.pageHead(a, "Library / " + Lib.all().size() + " books", L.s("All books", "全部书"), Blocks.squareButton(a, Icons.Kind.BACK, new View.OnClickListener() {
            @Override public void onClick(View v) { back(); } })));
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), 0, dp(16), dp(6));
        box.addView(new Blocks.SegBar(a, L.a(new String[] { "Recent", "Title", "Author", "Added" }, new String[] { "最近", "书名", "作者", "最近添加" }), libSort, new Blocks.SegBar.Listener() {
            @Override public void onPick(int i) { libSort = i; libPage = 0; renderLibrary(); a.changed(); } }), Blocks.match());
        PagedBox grid = new PagedBox(a);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setListener(new PagedBox.Listener() { @Override public void onPage(int dir) { turnLibrary(dir); } });
        libGrid = grid;
        LinearLayout.LayoutParams gp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        gp.topMargin = dp(10);
        box.addView(grid, gp);
        libPager = new Blocks.Pager(a, new Blocks.Pager.Listener() { @Override public void onPage(int dir) { turnLibrary(dir); } });
        box.addView(libPager, Blocks.gap(a, 8));
        pg.addView(box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        libPer = 0;
        grid.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                int rows = Math.max(1, (b - t) / libCellH());
                int np = rows * 3;
                if (np != libPer && b - t > 0) { libPer = np; v.post(new Runnable() { @Override public void run() { renderLibrary(); } }); }
            }
        });
        return pg;
    }

    private int libCellH() {
        int w = (a.getResources().getDisplayMetrics().widthPixels - dp(32) - dp(24)) / 3;
        // at least two rows per page: cover height at most half of (screen height - header, segments, pager)
        int avail = a.getResources().getDisplayMetrics().heightPixels - dp(300);
        return Math.min(w * 4 / 3 + dp(44) + Blocks.shade(a), Math.max(dp(160), avail / 2));
    }

    private void turnLibrary(int dir) {
        int before = libPage;
        if (libPage + dir >= 0) Blocks.swipe(a, dir > 0 ? Blocks.DIR_UP : Blocks.DIR_DOWN, Blocks.KIND_LIST);
        libPage = Math.max(0, libPage + dir);
        renderLibrary();
        if (before != libPage) a.changed();
    }

    private void renderLibrary() {
        if (libGrid == null || libPer <= 0) return;
        libGrid.removeAllViews();
        List<Lib.Book> all = Lib.sorted(libSort, Lib.FILTER_ALL, null);
        int pages = Math.max(1, (all.size() + libPer - 1) / libPer);
        if (libPage >= pages) libPage = pages - 1;
        List<Lib.Book> missing = new ArrayList<Lib.Book>();
        LinearLayout row = null;
        int from = libPage * libPer, to = Math.min(all.size(), from + libPer);
        for (int i = from; i < to; i++) {
            if ((i - from) % 3 == 0) { row = new LinearLayout(a); libGrid.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, libCellH())); }
            final Lib.Book b = all.get(i);
            Bitmap bm = Lib.cover(a, b);
            if (bm == null && Lib.coverMissing(a, b)) missing.add(b);
            LinearLayout col = new LinearLayout(a);
            col.setOrientation(LinearLayout.VERTICAL);
            FrameLayout cf = new FrameLayout(a);
            cf.setBackground(Blocks.frame(a));
            int st = Blocks.stroke(a), sh = Blocks.shade(a);
            cf.setPadding(st, st, st + sh, st + sh);
            cf.addView(new CoverView(a, b, bm, true), new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            col.addView(cf, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
            TextView t = BlocksCards.line(a, b.title, 14, true);
            t.setPadding(0, dp(4), 0, 0);
            col.addView(t);
            col.addView(BlocksCards.line(a, (b.author == null || b.author.length() == 0 ? b.ext() : b.author), 12, false));
            col.setClickable(true);
            col.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { Lib.open(a, b); } });
            col.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { a.bookMenu(b); return true; } });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            cp.setMargins((i - from) % 3 == 0 ? 0 : dp(6), dp(4), (i - from) % 3 == 2 ? 0 : dp(6), dp(8));
            row.addView(col, cp);
        }
        if (row != null) for (int k = (to - from) % 3; k != 0 && k < 3; k++) row.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        if (all.isEmpty()) libGrid.addView(Blocks.empty(a, Icons.Kind.BOOK, L.s("No books in the library yet", "书库里还没有书"), L.s("Send some with the Transfer web page, or put them in the Books folder", "用传书网页传进来，或者放进 Books 文件夹"), false), Blocks.match());
        if (!missing.isEmpty()) Lib.generate(a, missing);
        libPager.set(libPage + 1, pages);
    }

    // ------------------------------------------------------------------ Apps

    private int appPage;
    private LinearLayout appGrid;
    private Blocks.Pager appPager;
    private int appPerPage;

    private View buildApps() {
        appsHeadN = a.appList().size();
        appsVerBuilt = a.appsVersion();
        LinearLayout pg = new LinearLayout(a);
        pg.setOrientation(LinearLayout.VERTICAL);
        pg.addView(Blocks.pageHead(a, "Apps / " + a.appList().size() + " installed", L.s("Apps", "应用"), null));
        // a tool row: sort (tap for the next order), show hidden apps
        LinearLayout tools = new LinearLayout(a);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        tools.setPadding(dp(16), 0, dp(16), dp(4));
        final String[] sorts = L.a(new String[] { "Recently used", "Least recently used", "Name", "Package", "Recently installed" }, new String[] { "最近使用", "最久未用", "名称", "包名", "最近安装" });
        TextView sortBtn = Blocks.button(a, L.s("Sort: ", "排序：") + sorts[Math.max(0, Math.min(4, prefs.getInt("sort", 0)))], false, new View.OnClickListener() {
            @Override public void onClick(View v) { a.setAppSort((prefs.getInt("sort", 0) + 1) % 5); } });
        tools.addView(sortBtn);
        tools.addView(new View(a), new LinearLayout.LayoutParams(0, 1, 1));
        int nh = hidden().size();
        if (nh > 0) tools.addView(Blocks.button(a, showHidden ? L.s("Hide hidden apps", "藏起隐藏的应用") : L.s("Show hidden (", "显示隐藏的（") + nh + L.s(")", "）"), false, new View.OnClickListener() {
            @Override public void onClick(View v) { showHidden = !showHidden; invalidate(APPS); show(APPS); a.changed(); } }));
        pg.addView(tools);
        PagedBox grid = new PagedBox(a);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setPadding(dp(16), dp(2), dp(16), dp(4));
        grid.setListener(new PagedBox.Listener() { @Override public void onPage(int dir) { turnApps(dir); } });
        appGrid = grid;
        pg.addView(grid, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        appPager = new Blocks.Pager(a, new Blocks.Pager.Listener() { @Override public void onPage(int dir) { turnApps(dir); } });
        LinearLayout.LayoutParams pp = Blocks.match();
        pp.leftMargin = dp(16); pp.rightMargin = dp(16); pp.bottomMargin = dp(6);
        pg.addView(appPager, pp);
        appPerPage = 0;
        grid.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                int rows = Math.max(1, (b - t - v.getPaddingTop() - v.getPaddingBottom()) / appCellH());
                int np = rows * appCols();
                if (np != appPerPage && b - t > 0) { appPerPage = np; v.post(new Runnable() { @Override public void run() { renderApps(); } }); }
            }
        });
        return pg;
    }

    private int appCols() { return Math.max(2, Math.min(5, prefs.getInt("cols", 3))); }
    private int appCellH() { return dp(150); }

    private void turnApps(int dir) {
        int before = appPage;
        if (appPage + dir >= 0) Blocks.swipe(a, dir > 0 ? Blocks.DIR_UP : Blocks.DIR_DOWN, Blocks.KIND_LIST);
        appPage = Math.max(0, appPage + dir);
        renderApps();
        if (before != appPage) a.changed();
    }

    private void renderApps() {
        if (appGrid == null || appPerPage <= 0) return;
        appGrid.removeAllViews();
        List<ResolveInfo> apps = visibleApps();
        int total = apps.size();
        int pages = Math.max(1, (total + appPerPage - 1) / appPerPage);
        if (appPage >= pages) appPage = pages - 1;
        int c = appCols(), from = appPage * appPerPage, to = Math.min(total, from + appPerPage);
        LinearLayout row = null;
        for (int i = from; i < to; i++) {
            if ((i - from) % c == 0) {
                row = new LinearLayout(a);
                LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, appCellH());
                appGrid.addView(row, rp);
            }
            View cell = appTile(apps.get(i));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1);
            lp.setMargins(dp(5), dp(5), dp(5), dp(5));
            row.addView(cell, lp);
        }
        if (row != null) for (int k = (to - from) % c; k != 0 && k < c; k++) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, 1, 1);
            lp.setMargins(dp(5), dp(5), dp(5), dp(5));
            row.addView(new View(a), lp);
        }
        appPager.set(appPage + 1, pages);
        appPager.setVisibility(pages > 1 ? View.VISIBLE : View.INVISIBLE);
    }

    private View appTile(final ResolveInfo ri) {
        LinearLayout c = new LinearLayout(a);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setGravity(Gravity.CENTER);
        c.setBackground(Blocks.frame(a));
        c.setPadding(dp(4), dp(8), dp(4) + Blocks.shade(a), dp(6) + Blocks.shade(a));
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        iv.setImageDrawable(a.iconFor(ri));
        c.addView(iv, Blocks.lp(dp(64), dp(64)));
        TextView t = Ui.text(a, a.labelFor(ri), 15, true);
        t.setGravity(Gravity.CENTER);
        t.setMaxLines(2);
        t.setEllipsize(TextUtils.TruncateAt.END);
        t.setPadding(0, dp(6), 0, 0);
        c.addView(t, Blocks.match());
        c.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { a.launch(ri); } });
        c.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { appMenu(ri); return true; } });
        if (pins().contains(ri.activityInfo.packageName) || hidden().contains(ri.activityInfo.packageName)) {
            TextView tag = Ui.text(a, hidden().contains(ri.activityInfo.packageName) ? L.s("Hidden", "已隐藏") : L.s("Pinned", "置顶"), 10, true);
            tag.setTextColor(Color.WHITE);
            tag.setBackgroundColor(Color.BLACK);
            tag.setPadding(dp(4), 0, dp(4), 0);
            c.addView(tag, 0);
        }
        return c;
    }

    private boolean showHidden;
    private List<String> list(String key) { List<String> l = new ArrayList<String>(); for (String x : prefs.getString(key, "").split(",")) if (x.length() > 0) l.add(x); return l; }
    List<String> pins() { return list("blk_pins"); }
    List<String> hidden() { return list("blk_hidden"); }

    /** Pinned apps first (in pin order), hidden ones left out (unless "Show hidden" is on), the rest in the app sort order. */
    private List<ResolveInfo> visibleApps() {
        List<String> pin = pins(), hid = hidden();
        List<ResolveInfo> top = new ArrayList<ResolveInfo>(), rest = new ArrayList<ResolveInfo>();
        for (String p : pin) { ResolveInfo ri = a.findApp(p); if (ri != null && (showHidden || !hid.contains(p))) top.add(ri); }
        for (ResolveInfo ri : a.appList()) { String p = ri.activityInfo.packageName; if (!pin.contains(p) && (showHidden || !hid.contains(p))) rest.add(ri); }
        top.addAll(rest);
        return top;
    }

    private void toggleIn(String key, String pkg) {
        List<String> l = list(key);
        if (!l.remove(pkg)) l.add(pkg);
        prefs.edit().putString(key, TextUtils.join(",", l)).apply();
        if (Blocks.color(a)) { invalidate(HOME); show(HOME); }
        else { invalidate(APPS); show(APPS); }
        a.changed();
    }

    private void appMenu(final ResolveInfo ri) {
        final String pkg = ri.activityInfo.packageName;
        String[] items = Blocks.color(a)
            ? new String[] { L.s("Open", "打开"), pins().contains(pkg) ? L.s("Unpin", "取消置顶") : L.s("Pin", "置顶"), L.s("More (icon, name, app tuning, uninstall…)", "更多（图标、名字、应用优化、卸载…）") }
            : new String[] { L.s("Open", "打开"), pins().contains(pkg) ? L.s("Unpin", "取消置顶") : L.s("Pin", "置顶"), hidden().contains(pkg) ? L.s("Unhide", "取消隐藏") : L.s("Hide", "隐藏"),
                    L.s("More (icon, name, app tuning, keep in background, uninstall…)", "更多（图标、名字、应用优化、保持后台、卸载…）") };
        new VeraDialog.Builder(a).title(a.labelFor(ri)).items(items,
            new VeraDialog.OnPick() { @Override public void onPick(int w) {
                switch (w) {
                case 0: a.launch(ri); break;
                case 1: toggleIn("blk_pins", pkg); break;
                case 2: if (Blocks.color(a)) a.appMenu(ri); else toggleIn("blk_hidden", pkg); break;
                default: a.appMenu(ri); break;
                }
            } }).negative(L.s("Cancel", "取消"), null).show();
    }

    /**
     * The app list changed (install / uninstall, rename, new icon). If the Apps page is showing and the count in its title is
     * unchanged, only re-lay the grid (no page rebuild, no double layout). The view tree is not touched while a finger is
     * down (done after release, see HomeActivity.touching).
     */
    private final Runnable appsChangedLater = new Runnable() { @Override public void run() { appsChanged(); } };
    void appsChanged() {
        if (a.touching()) { a.afterTouch(appsChangedLater); return; }
        if (pages.get(APPS) != null && appPerPage > 0 && cur == APPS && appsHeadN == a.appList().size()) {
            String old = sigs.get(APPS), caps = Blocks.caps(a) + "/" + Fonts.weight(a);
            // only the app list version differs (sort, columns, pinned / hidden unchanged)
            if (old != null && old.equals(appsSig(caps, appsVerBuilt)) && appsVerBuilt != a.appsVersion()) {
                renderApps();
                appsVerBuilt = a.appsVersion();
                sigs.put(APPS, sig(APPS));
            }
        }
        dataChanged();
    }
    private int appsHeadN = -1;
    private long appsVerBuilt = -1;

    // ------------------------------------------------------------------ Me

    private TextView meBattery, meBatterySub;
    private Icons.IconView meWifi;
    private ColorHome.Battery meBatIcon;
    private TextView meBatPct, meClock;
    private android.widget.ScrollView meScroll;

    private View buildMe() {
        LinearLayout content = new LinearLayout(a);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(16), dp(12), dp(16), dp(100));
        LinearLayout pg = new LinearLayout(a);
        pg.setOrientation(LinearLayout.VERTICAL);

        // top: date + status at the top right (Wi-Fi / battery / time), same as Home; no "Me" title any more
        Calendar meNow = Calendar.getInstance();
        LinearLayout head = new LinearLayout(a);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(dp(16), dp(6), dp(16), dp(8));
        TextView meDate = Ui.text(a, L.zh() ? meNow.get(Calendar.YEAR) + "年" + (meNow.get(Calendar.MONTH) + 1) + "月"
                + meNow.get(Calendar.DAY_OF_MONTH) + "日  " + BlocksCards.weekdayLabel(meNow)
                : new java.text.SimpleDateFormat("EEEE, MMMM d, yyyy", java.util.Locale.US).format(meNow.getTime()), 12, false);
        meDate.setTextColor(Palette.MUTED);
        head.addView(meDate, Blocks.weight(1));
        int[] meLive = Ui.liveBattery(a);
        int mePct = meLive != null ? meLive[0] : 60;
        boolean meChg = meLive != null && meLive[1] == 1;
        LinearLayout status = new LinearLayout(a);
        status.setGravity(Gravity.CENTER_VERTICAL);
        meWifi = new Icons.IconView(a, Icons.Kind.WIFI);
        meWifi.setColor(Palette.INK);
        meWifi.setVisibility(View.GONE);
        status.addView(meWifi, Blocks.lp(dp(17), dp(17)));
        meBatIcon = new ColorHome.Battery(a, mePct, meChg);
        LinearLayout.LayoutParams mbp = Blocks.lp(dp(28), dp(14));
        mbp.leftMargin = dp(8);
        status.addView(meBatIcon, mbp);
        meBatPct = Ui.text(a, mePct + "%", 11.5f, true);
        meBatPct.setTextColor(Palette.INK);
        meBatPct.setPadding(dp(5), 0, dp(9), 0);
        status.addView(meBatPct);
        meClock = Ui.text(a, Ui.clock(a), 14, true);
        meClock.setTextColor(Palette.INK);
        clocks.add(meClock);
        status.addView(meClock);
        if (a.standalone) status.addView(Blocks.squareButton(a, Icons.Kind.CLOSE, new View.OnClickListener() {
            @Override public void onClick(View v) { a.finish(); }
        }));
        head.addView(status);
        pg.addView(head, Blocks.match());   // the top bar stays fixed and does not scroll with the content

        // device card: model / battery / storage / version
        LinearLayout devBox = new LinearLayout(a);
        devBox.setOrientation(LinearLayout.VERTICAL);
        devBox.setBackground(Palette.roundStroke(a, Palette.PAPER, Palette.INK, 3, 24));
        int ip = dp(10);
        devBox.setPadding(ip, ip, ip, ip);
        LinearLayout dev = new LinearLayout(a);
        dev.setGravity(Gravity.CENTER_VERTICAL);
        dev.setPadding(dp(8), dp(6), dp(8), dp(7));
        FrameLayout ib = new FrameLayout(a);
        ib.setBackground(Palette.circle(a, Palette.SOFT_MINT));
        ColorHome.Mascot devIcon = new ColorHome.Mascot(a, Palette.SOFT_PEACH);
        ib.addView(devIcon, new FrameLayout.LayoutParams(dp(38), dp(38), Gravity.CENTER));
        dev.addView(ib, Blocks.lp(dp(52), dp(52)));
        LinearLayout dc = new LinearLayout(a);
        dc.setOrientation(LinearLayout.VERTICAL);
        dc.setPadding(dp(12), 0, 0, 0);
        TextView cap = Blocks.cap(a, "Local device");
        cap.setTextColor(Palette.GREEN);
        dc.addView(cap);
        // name + a pencil: tap to rename (not a sub-page, so no right arrow)
        LinearLayout nameRow = new LinearLayout(a);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        nameRow.addView(BlocksCards.line(a, prefs.getString("name", "Colorful You").length() > 0 ? prefs.getString("name", "Colorful You") : "Colorful You", 18, true));
        Icons.IconView edit = new Icons.IconView(a, Icons.Kind.EDIT);
        edit.setColor(Palette.MUTED);
        FrameLayout editBox = new FrameLayout(a);
        editBox.addView(edit, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        editBox.setPadding(dp(6), dp(6), dp(6), dp(6));
        LinearLayout.LayoutParams ep = Blocks.lp(dp(28), dp(28));
        ep.leftMargin = dp(4);
        nameRow.addView(editBox, ep);
        // only the pencil renames: the name itself no longer responds to taps
        editBox.setClickable(true);
        editBox.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) { a.titleDialog(); } });
        Blocks.fast(editBox);
        dc.addView(nameRow, Blocks.match());
        dc.addView(BlocksCards.line(a, model() + " · Android " + Build.VERSION.RELEASE, 12, false));
        dev.addView(dc, Blocks.weight(1));
        devBox.addView(dev);

        LinearLayout r1 = new LinearLayout(a);
        Map<String, String> st = HostLink.kv(HostLink.CTL + "status");
        int[] live = Ui.liveBattery(a);
        String initBat = live != null ? String.valueOf(live[0]) : Ui.clampBat(st.get("battery"));
        boolean initChg = live != null ? (live[1] == 1) : "1".equals(st.get("charging"));
        String[][] cells = { { (initBat == null ? "—" : initBat) + "%", initChg ? L.s("Charging", "充电中") : L.s("Battery left", "剩余电量"), "Battery" },
            { storageUsed() + "%", L.s("Storage used", "存储已用"), "Storage" }, { version(), L.s("Launcher version", "桌面版本"), "Version" } };
        // three values: background is a light tint of one hue and the main text a darker shade of the same hue, so they match
        int[] cellHue = { Palette.GREEN, Palette.AMBER, Palette.SKY };
        for (int i = 0; i < 3; i++) {
            int bg = Palette.blend(cellHue[i], Palette.PAPER, 0.82f);
            int ink = Palette.blend(cellHue[i], Palette.INK, 0.30f);
            LinearLayout cl = new LinearLayout(a);
            cl.setOrientation(LinearLayout.VERTICAL);
            cl.setGravity(Gravity.CENTER);
            cl.setBackground(Palette.round(a, bg, 18));
            cl.setPadding(dp(6), dp(10), dp(6), dp(10));
            TextView v = BlocksCards.line(a, cells[i][0], 19, true);
            v.setTextColor(ink);
            v.setGravity(Gravity.CENTER);
            TextView sub = BlocksCards.line(a, cells[i][1], 12, false);
            sub.setTextColor(Palette.MUTED);   // small text is always gray, not the cell colour
            sub.setGravity(Gravity.CENTER);
            if (i == 0) { meBattery = v; meBatterySub = sub; }
            cl.addView(v);
            cl.addView(sub);
            LinearLayout.LayoutParams cp = Blocks.weight(1);
            if (i > 0) cp.leftMargin = dp(8);
            r1.addView(cl, cp);
        }
        devBox.addView(r1, Blocks.gap(a, 8));
        content.addView(devBox, Blocks.gap(a, 2));

        content.addView(TaskCards.strip(a), Blocks.match());

        // common features: Transfer / Screensaver
        content.addView(section(L.s("Common", "常用")), Blocks.gap(a, 12));
        LinearLayout common = Blocks.group(a, null);
        addMeRow(common, Icons.Kind.UPLOAD, Palette.GREEN, L.s("Transfer", "传输"), L.s("Wireless transfer · apps, wallpapers, fonts", "网络传输 · 应用、壁纸、字体"), new View.OnClickListener() {
            @Override public void onClick(View v) { a.startActivity(new Intent(a, TransferActivity.class).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION)); a.overridePendingTransition(0, 0); }
        });
        addMeRow(common, Icons.Kind.IMAGE, Palette.PLUM, L.s("Screensaver", "屏保"), L.s("Wallpaper shown during sleep", "休眠时显示的壁纸"), new View.OnClickListener() {
            @Override public void onClick(View v) {
                a.startActivity(new Intent(a, ScreensaverActivity.class).addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION));
                a.overridePendingTransition(0, 0);
            }
        });
        content.addView(common, Blocks.gap(a, 4));

        // device and settings
        content.addView(section(L.s("Settings", "设置")), Blocks.gap(a, 12));
        LinearLayout list = Blocks.group(a, null);
        // Language / 语言: always labelled in both languages so it can be found whichever one is active
        addMeRow(list, Icons.Kind.FONT, Palette.PLUM, "Language / 语言", L.s("English · 中文 — now: ", "English · 中文 — 当前：") + L.name(L.code()), new View.OnClickListener() {
            @Override public void onClick(View v) {
                final String[] codes = { L.EN, L.ZH };
                new VeraDialog.Builder(a).title("Language / 语言").selected(L.zh() ? 1 : 0)
                    .items(new String[] { L.name(L.EN), L.name(L.ZH) }, new VeraDialog.OnPick() {
                        @Override public void onPick(int w) { L.set(a, codes[w]); }
                    }).negative(L.s("Cancel", "取消"), null).show();
            }
        });
        String[][] rows = {
            { L.s("Display & refresh", "显示与刷新"), L.s("Language · Refresh · Contrast · System font", "语言 · 刷新 · 对比度 · 系统字体") },
            { L.s("Gestures & buttons", "手势与按键"), L.s("Page keys · Bottom-edge swipe · Rotation", "翻页键 · 底边上滑 · 屏幕旋转") },
            { L.s("Power & sleep", "电源与睡眠"), L.s("Auto sleep · Front light timeout · Background apps · Date & time", "自动休眠 · 前光超时 · 后台应用 · 时间日期") },
            { L.s("Network & storage", "网络与存储"), BluetoothActivity.supported() ? L.s("Wi-Fi · Bluetooth · DNS · Transfer · Storage", "Wi-Fi · 蓝牙 · DNS · 传书 · 存储空间") : L.s("Wi-Fi · DNS · Transfer · Storage", "Wi-Fi · DNS · 传书 · 存储空间") },
            { L.s("System & about", "系统与关于"), L.s("WeRead maintenance · System & performance · Usage stats · Version", "微信读书维护 · 系统与性能 · 使用统计 · 版本") } };
        final int[] keys = { S_DISPLAY, S_CONTROLS, S_POWER, S_STORAGE, S_ABOUT };
        final Icons.Kind[] icons = { Icons.Kind.SUN_L, Icons.Kind.SWIPE, Icons.Kind.POWER, Icons.Kind.WIFI, Icons.Kind.INFO };
        final int[] inks = { Palette.AMBER, Palette.TEAL, Palette.GREEN, Palette.SKY, Palette.MUTED };
        for (int i = 0; i < rows.length; i++) {
            final int k = keys[i];
            addMeRow(list, icons[i], inks[i], rows[i][0], rows[i][1], new View.OnClickListener() {
                @Override public void onClick(View v) { trail.clear(); backTo = ME; go(k); }
            });
        }
        content.addView(list, Blocks.gap(a, 4));

        // power: moved from the pull-down panel into Me
        content.addView(section(L.s("Power", "电源")), Blocks.gap(a, 12));
        LinearLayout power = Blocks.group(a, null);
        addMeRow(power, Icons.Kind.EXIT, Palette.SKY, L.s("Back to Kobo", "返回 Kobo"), L.s("Quit VeraDroid and return to the Kobo system", "退出 VeraDroid，回到 Kobo 系统"), new View.OnClickListener() {
            @Override public void onClick(View v) { confirm(L.s("Back to Kobo?", "返回 Kobo？"), L.s("VeraDroid will quit and return to the Kobo system.", "VeraDroid 将退出，回到 Kobo 系统。"), "exit"); }
        });
        addMeRow(power, Icons.Kind.ANDROID, Palette.GREEN, L.s("Restart Android", "重启安卓"), L.s("Shut down and restart Android", "关闭并重新启动 Android"), new View.OnClickListener() {
            @Override public void onClick(View v) { confirm(L.s("Restart Android?", "重启 Android？"), L.s("Running apps will be closed.", "正在运行的应用会被关闭。"), "restart"); }
        });
        addMeRow(power, Icons.Kind.POWER, Palette.PLUM, L.s("Reboot device", "重启机器"), L.s("Reboot the whole Kobo", "重启整台 Kobo"), new View.OnClickListener() {
            @Override public void onClick(View v) { confirm(L.s("Reboot device?", "重启机器？"), L.s("The Kobo will restart.", "Kobo 会重新启动。"), "reboot"); }
        });
        content.addView(power, Blocks.gap(a, 4));

        android.widget.ScrollView sv = new android.widget.ScrollView(a);
        meScroll = sv;
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.setSmoothScrollingEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        sv.addView(content, new android.widget.ScrollView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        pg.addView(sv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        return pg;
    }

    private TextView section(String s) {
        TextView t = Blocks.header(a, s);
        t.setPadding(0, dp(4), 0, dp(6));
        return t;
    }

    private void addMeRow(LinearLayout g, Icons.Kind icon, int accent, String zh, String hint, View.OnClickListener l) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(12), dp(7), dp(10), dp(7));
        r.setMinimumHeight(dp(58));

        FrameLayout chip = new FrameLayout(a);
        chip.setBackground(Palette.round(a, Palette.blend(accent, Palette.PAPER, 0.84f), 12));
        Icons.IconView iv = new Icons.IconView(a, icon);
        iv.setColor(accent);
        chip.addView(iv, new FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        r.addView(chip, new LinearLayout.LayoutParams(dp(38), dp(38)));

        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.LEFT);
        mid.setPadding(dp(11), 0, 6, 0);
        TextView t = Ui.text(a, zh, 16, true);
        t.setGravity(Gravity.LEFT);
        mid.addView(t, Blocks.match());
        if (hint != null) {
            TextView h = Ui.text(a, hint, 11, false);
            h.setTextColor(Palette.MUTED);
            h.setGravity(Gravity.LEFT);
            h.setSingleLine(true);
            h.setEllipsize(TextUtils.TruncateAt.END);
            mid.addView(h, Blocks.match());
        }
        r.addView(mid, Blocks.weight(1));

        Icons.IconView chev = new Icons.IconView(a, Icons.Kind.CHEV_R);
        chev.setColor(Palette.INK);   // row-end arrows are always black (same as the settings pages)
        r.addView(chev, Blocks.lp(dp(16), dp(16)));

        r.setClickable(true);
        r.setOnClickListener(l);
        Blocks.fast(r);
        Blocks.addRow(g, r);
    }

    private void confirm(String title, String message, final String cmd) {
        new VeraDialog.Builder(a).title(title).message(message).negative(L.s("Cancel", "取消"), null).positive(L.s("OK", "确定"), new Runnable() {
            @Override public void run() { HostLink.cmd(cmd); }
        }).show();
    }

    /** Compact stat cells and settings rows for Me, so the whole page (including all of "Device & settings") fits on one screen. */
    private LinearLayout meStat(String value, String zh, String en) {
        LinearLayout t = new LinearLayout(a);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setBackground(Blocks.frame(a));
        t.setPadding(dp(10), dp(6), dp(8) + Blocks.shade(a), dp(6) + Blocks.shade(a));
        TextView v = Ui.text(a, value, 18, true);
        v.setSingleLine(true);
        t.addView(v);
        TextView z = Ui.text(a, zh, 12, false);
        z.setSingleLine(true);
        t.addView(z);
        t.addView(Blocks.cap(a, en));
        return t;
    }

    private LinearLayout meNavRow(String zh, String hint, View.OnClickListener l) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(12), dp(6), dp(8), dp(6));
        r.setMinimumHeight(dp(56));
        LinearLayout mid = new LinearLayout(a);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView t = Ui.text(a, zh, 17, true);
        t.setGravity(Gravity.CENTER);
        mid.addView(t);
        if (hint != null) {
            TextView h = Ui.text(a, hint, 12, false);
            h.setGravity(Gravity.CENTER);
            h.setSingleLine(true);
            h.setEllipsize(android.text.TextUtils.TruncateAt.END);
            mid.addView(h);
        }
        r.addView(mid, Blocks.weight(1));
        r.addView(new Icons.IconView(a, Icons.Kind.CHEV_R), Blocks.lp(dp(18), dp(18)));
        r.setClickable(true);
        r.setOnClickListener(l);
        Blocks.fast(r);
        return r;
    }

    private LinearLayout.LayoutParams cell(int i) {
        LinearLayout.LayoutParams p = Blocks.weight(1);
        if (i > 0) p.leftMargin = dp(8);
        return p;
    }

    /** Battery updates live on every visit to Me or battery broadcast: only that cell's text changes. */
    private void refreshMe() {
        if (meBattery == null) return;
        int[] live = Ui.liveBattery(a);
        Map<String, String> st = HostLink.kv(HostLink.CTL + "status");
        String b = live != null ? String.valueOf(live[0]) : Ui.clampBat(st.get("battery"));
        boolean chg = live != null ? (live[1] == 1) : "1".equals(st.get("charging"));
        String s = (b == null ? "—" : b) + "%";
        if (!s.contentEquals(meBattery.getText())) meBattery.setText(s);
        if (meBatterySub != null) {
            String sub = chg ? L.s("Charging", "充电中") : L.s("Battery left", "剩余电量");
            if (!sub.contentEquals(meBatterySub.getText())) meBatterySub.setText(sub);
        }
        // top status: the same Wi-Fi / battery / time as Home
        int pct = live != null ? live[0] : 60;
        if (meBatIcon != null) meBatIcon.set(pct, chg);
        if (meBatPct != null) {
            String ps = pct + "%";
            if (!ps.contentEquals(meBatPct.getText())) meBatPct.setText(ps);
        }
        String lanip = st.get("lanip");
        boolean wifi = "1".equals(st.get("wifi")) && lanip != null && lanip.trim().length() > 0;
        if (meWifi != null) meWifi.setVisibility(wifi ? View.VISIBLE : View.GONE);
        if (meClock != null) {
            String cs = Ui.clock(a);
            if (!cs.contentEquals(meClock.getText())) meClock.setText(cs);
        }
    }

    String model() {
        String m = null;
        try { m = new java.io.BufferedReader(new java.io.FileReader("/dev/kfb/model")).readLine(); } catch (Throwable ignored) { }
        return m != null && m.trim().length() > 0 ? m.trim() : Build.MODEL;
    }

    String version() {
        try {
            String v = a.getPackageManager().getPackageInfo(a.getPackageName(), 0).versionName;
            if (v == null) return "?";
            int i = v.indexOf('-');            // 1.1.6-kobo-multi -> 1.1.6 (Me shows only the version number)
            return i > 0 ? v.substring(0, i) : v;
        } catch (Throwable t) { return "?"; }
    }

    String buildDate() {
        try { return new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date(a.getPackageManager().getPackageInfo(a.getPackageName(), 0).lastUpdateTime)); }
        catch (Throwable t) { return "?"; }
    }

    static int storageUsed() {
        try {
            android.os.StatFs s = new android.os.StatFs("/data/media/0");
            long total = s.getTotalBytes(), free = s.getAvailableBytes();
            return total <= 0 ? 0 : (int) ((total - free) * 100 / total);
        } catch (Throwable t) { return 0; }
    }
}
