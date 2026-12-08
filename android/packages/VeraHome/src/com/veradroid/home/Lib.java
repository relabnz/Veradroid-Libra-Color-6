// SPDX-License-Identifier: GPL-3.0-or-later
package com.veradroid.home;

import android.app.Activity;
import android.app.ActivityManager;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.text.Collator;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Library data: one copy per process, used by the library page. Books are no longer on the home page, so the index is only read the first time the library opens (or when home pre-builds the library while idle).
 *
 * Why not keep it in the page: a page switch must be drawn in one frame, not as an empty page with books and covers filled in a few hundred ms later (that's two refreshes on e-ink).
 * So the book list, titles and authors are kept in an index (pref file libidx) that is read synchronously when the process starts; scanning directories (/mnt/us is FUSE and stalls)
 * always happens in the background, and if the result matches what we have nothing changes. Only the few dozen most recently used covers stay in memory; scaled PNGs are on disk
 * and decoded synchronously when turning to a new page (a few ms each); only covers never generated are made in the background, merged into a single redraw when done.
 *
 * Except for methods marked "background", everything is called on the main thread only.
 */
final class Lib {
    private Lib() { }

    static final int SORT_RECENT = 0, SORT_TITLE = 1, SORT_AUTHOR = 2, SORT_ADDED = 3;
    static final int FILTER_ALL = 0, FILTER_READING = 1, FILTER_UNREAD = 2, FILTER_DONE = 3;

    static final class Book {
        final String path;
        final File file;
        String title, author = "";
        long mtime, size;
        int percent;          // 0..100
        boolean done;         // user marked as read
        long lastRead;        // last opened time; 0 = never opened
        boolean noCover;      // generated, and really has no cover (TXT etc.)
        Book(String p) { path = p; file = new File(p); title = base(file.getName()); }
        String ext() { return Lib.ext(file.getName()); }
        /** For "Recent" sorting: read books by last opened, unread ones by when they were added. */
        long recent() { return Math.max(lastRead, mtime); }
        boolean builtin() {
            String n = path.toLowerCase(Locale.US);
            return n.endsWith(".txt") || n.endsWith(".epub") || n.endsWith(".pdf");
        }
    }

    interface Listener { void onLibraryChanged(boolean listChanged); }

    private static final List<Book> books = new ArrayList<Book>();
    private static final Map<String, Book> known = new HashMap<String, Book>();
    private static final List<Listener> listeners = new ArrayList<Listener>();
    private static final ExecutorService worker = Ui.lowExecutor("lib");
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static boolean loaded, scanning, scanAgain;
    private static long scannedAt;
    private static int version;

    static void addListener(Listener l) { if (!listeners.contains(l)) listeners.add(l); }
    static void removeListener(Listener l) { listeners.remove(l); }
    static int version() { return version; }
    static List<Book> all() { return books; }
    static boolean isEmpty() { return books.isEmpty(); }

    private static void changed(boolean list) {
        version++;
        for (Listener l : new ArrayList<Listener>(listeners)) l.onLibraryChanged(list);
    }

    // ------------------------------------------------------------------ index + progress

    /** First use after the process starts: read the book list synchronously from the index (no FUSE access), then read progress. */
    static void load(Context c) {
        if (loaded) return;
        loaded = true;
        try {
            SharedPreferences idx = Store.prefs(c, "libidx");
            for (Map.Entry<String, ?> e : idx.getAll().entrySet()) {
                String k = e.getKey();
                if (!k.startsWith("/") || !(e.getValue() instanceof String)) continue;
                String[] f = ((String) e.getValue()).split("\n", -1);
                if (f.length < 4) continue;
                Book b = new Book(k);
                try { b.mtime = Long.parseLong(f[0]); b.size = Long.parseLong(f[1]); } catch (Exception ex) { continue; }
                if (f[2].length() > 0) b.title = f[2];
                b.author = f[3];
                b.noCover = f.length > 4 && "1".equals(f[4]);
                books.add(b);
                known.put(k, b);
            }
        } catch (Throwable ignored) { }
        refreshProgress(c);
    }

    private static void saveIndex(Context c) {
        try {
            SharedPreferences.Editor e = Store.prefs(c, "libidx").edit().clear().putBoolean("__migrated", true);
            for (Book b : books) e.putString(b.path, b.mtime + "\n" + b.size + "\n" + b.title.replace('\n', ' ') + "\n"
                + (b.author == null ? "" : b.author.replace('\n', ' ')) + "\n" + (b.noCover ? "1" : "0"));
            e.apply();
        } catch (Throwable ignored) { }
    }

    /** Re-read reading progress (the reader writes it to the reader prefs). Returns whether anything changed. */
    static boolean refreshProgress(Context c) {
        boolean ch = false;
        try {
            SharedPreferences p = Store.prefs(c, "reader");
            for (Book b : books) {
                int at = p.getInt("p:" + b.path, 0), total = p.getInt("t:" + b.path, 0);
                boolean done = p.getBoolean("d:" + b.path, false);
                int pct = done ? 100 : total > 0 ? Math.min(100, (at + 1) * 100 / total) : 0;
                long r = p.getLong("r:" + b.path, total > 0 ? 1 : 0);   // books read by old versions have no time, only that they were read
                if (pct != b.percent || done != b.done || r != b.lastRead) ch = true;
                b.percent = pct; b.done = done; b.lastRead = r;
            }
        } catch (Throwable ignored) { }
        if (ch) version++;
        return ch;
    }

    static void markDone(Context c, Book b, boolean done) {
        Store.prefs(c, "reader").edit().putBoolean("d:" + b.path, done).apply();
        b.done = done;
        if (done) b.percent = 100; else refreshProgress(c);
        changed(false);
    }

    static void touch(Context c, Book b) {
        b.lastRead = System.currentTimeMillis();
        Store.prefs(c, "reader").edit().putLong("r:" + b.path, b.lastRead).apply();
        version++;
    }

    // ------------------------------------------------------------------ scan (background)

    /** Rescan the book directories in the background; nobody is notified if the result matches what we have. minAgeMs: skip if the last scan was less than this long ago. */
    static void scan(Context c, long minAgeMs) {
        final Context app = c.getApplicationContext();
        load(app);
        if (scanning) { scanAgain = minAgeMs == 0; return; }
        if (minAgeMs > 0 && System.currentTimeMillis() - scannedAt < minAgeMs) return;
        scanning = true;
        final Map<String, Book> snapshot = new HashMap<String, Book>(known);
        worker.execute(new Runnable() {
            @Override public void run() {
                final List<Book> found = new ArrayList<Book>();
                final List<Object[]> updates = new ArrayList<Object[]>();   // existing book file changed: {book, mtime, size, info}
                final boolean[] differs = { false };
                final java.util.HashSet<String> seen = new java.util.HashSet<String>();
                try {
                    File[] dirs = { new File(Transfer.BOOKS), new File("/data/media/0/Download"),
                                    new File(Transfer.KINDLE), new File(Transfer.KINDLE + "/Downloads") };
                    List<File[]> lists = new ArrayList<File[]>();
                    for (File dir : dirs) lists.add(dir.listFiles());
                    lists.add(history(app));   // books opened from other folders in "Files" also count as library books (otherwise "Recently read" would never show them)
                    for (File[] fs : lists) {
                        if (fs == null) continue;
                        for (File f : fs) {
                            if (!isBook(f.getName()) || !f.isFile()) continue;
                            String key = f.getAbsolutePath();
                            if (!seen.add(key)) continue;
                            long mt = f.lastModified(), sz = f.length();
                            Book b = snapshot.get(key);
                            if (b == null) {
                                b = new Book(key);
                                b.mtime = mt; b.size = sz;
                                Books.Info info = Books.info(f);
                                if (info.title != null && info.title.length() > 0) b.title = info.title;
                                b.author = info.author == null ? "" : info.author;
                                differs[0] = true;
                            } else if (b.mtime != mt || b.size != sz) {
                                updates.add(new Object[] { b, mt, sz, Books.info(f) });
                                differs[0] = true;
                            }
                            found.add(b);
                        }
                    }
                } catch (Throwable t) { android.util.Log.w("VeraHome", "lib scan: " + t); }
                if (found.size() != snapshot.size()) differs[0] = true;
                ui.post(new Runnable() {
                    @Override public void run() {
                        scanning = false;
                        scannedAt = System.currentTimeMillis();
                        if (differs[0]) {
                            for (Object[] u : updates) {
                                Book b = (Book) u[0];
                                b.mtime = (Long) u[1]; b.size = (Long) u[2];
                                Books.Info info = (Books.Info) u[3];
                                if (info.title != null && info.title.length() > 0) b.title = info.title;
                                b.author = info.author == null ? "" : info.author;
                                b.noCover = false;
                                covers.remove(b.path);
                            }
                            books.clear(); books.addAll(found);
                            known.clear();
                            for (Book b : found) known.put(b.path, b);
                            for (java.util.Iterator<String> it = covers.keySet().iterator(); it.hasNext(); ) if (!known.containsKey(it.next())) it.remove();
                            refreshProgress(app);
                            saveIndex(app);
                            changed(true);
                        }
                        if (scanAgain) { scanAgain = false; scan(app, 0); }
                    }
                });
            }
        });
    }

    /** Books the reader has read (have a last-read time) that still exist, in any folder. Called on a background thread. */
    private static File[] history(Context c) {
        List<File> out = new ArrayList<File>();
        try {
            for (String k : Store.prefs(c, "reader").getAll().keySet()) {
                if (!k.startsWith("r:/")) continue;
                File f = new File(k.substring(2));
                if (isBook(f.getName()) && f.isFile()) out.add(f);
            }
        } catch (Throwable t) { android.util.Log.w("VeraHome", "lib history: " + t); }
        return out.toArray(new File[0]);
    }

    /** A book not yet in the library was opened (another folder in "Files"): add it right away so it shows in "Recently read" back on home (without waiting for the next scan). */
    static void adopt(Context c, Book b) {
        if (!loaded || known.containsKey(b.path) || !isBook(b.file.getName())) return;
        try {
            b.mtime = b.file.lastModified(); b.size = b.file.length();
            Books.Info info = Books.info(b.file);
            if (info.title != null && info.title.length() > 0) b.title = info.title;
            b.author = info.author == null ? "" : info.author;
        } catch (Throwable ignored) { }
        books.add(b);
        known.put(b.path, b);
        saveIndex(c);
        version++;   // don't notify pages (the reader is about to open, home shouldn't redraw now); rebuilt by signature when returning home
    }

    /** "Recently read": read books by last read time (newest first); if fewer than n, fill up with the most recently added unread books. */
    static List<Book> recentlyRead(int n) {
        List<Book> read = new ArrayList<Book>(), unread = new ArrayList<Book>();
        for (Book b : books) (b.lastRead > 1 ? read : unread).add(b);
        Collections.sort(read, new Comparator<Book>() { @Override public int compare(Book a, Book b) {
            int r = Long.compare(b.lastRead, a.lastRead); return r != 0 ? r : a.path.compareTo(b.path); } });
        Collections.sort(unread, new Comparator<Book>() { @Override public int compare(Book a, Book b) {
            int r = Long.compare(b.mtime, a.mtime); return r != 0 ? r : a.path.compareTo(b.path); } });
        List<Book> out = new ArrayList<Book>();
        for (Book b : read) { if (out.size() >= n) break; out.add(b); }
        for (Book b : unread) { if (out.size() >= n) break; out.add(b); }
        return out;
    }

    // ------------------------------------------------------------------ views of the list

    static List<Book> sorted(final int sort, int filter, String query) {
        List<Book> out = new ArrayList<Book>();
        String q = query == null ? "" : query.trim().toLowerCase(Locale.US);
        for (Book b : books) {
            if (filter == FILTER_READING && !(b.lastRead > 0 && b.percent < 100)) continue;
            if (filter == FILTER_UNREAD && (b.lastRead > 0 || b.percent > 0)) continue;
            if (filter == FILTER_DONE && b.percent < 100) continue;
            if (q.length() > 0 && !b.title.toLowerCase(Locale.US).contains(q)
                && !(b.author != null && b.author.toLowerCase(Locale.US).contains(q))) continue;
            out.add(b);
        }
        final Collator zh = Collator.getInstance(Locale.CHINA);
        Collections.sort(out, new Comparator<Book>() {
            @Override public int compare(Book a, Book b) {
                int r = 0;
                switch (sort) {
                case SORT_TITLE: r = zh.compare(a.title, b.title); break;
                case SORT_AUTHOR: r = zh.compare(a.author == null ? "" : a.author, b.author == null ? "" : b.author);
                    if (r == 0) r = zh.compare(a.title, b.title); break;
                case SORT_ADDED: r = Long.compare(b.mtime, a.mtime); break;
                default: r = Long.compare(b.recent(), a.recent()); break;
                }
                return r != 0 ? r : a.path.compareTo(b.path);
            }
        });
        return out;
    }

    // ------------------------------------------------------------------ covers

    private static boolean lowRam(Context c) {
        try { return ((ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE)).isLowRamDevice(); } catch (Throwable t) { return false; }
    }

    /** Covers come in one size only (one cell wide in the 3-column library); the small covers in list view are scaled from it. */
    static int coverW(Context c) {
        int screen = c.getResources().getDisplayMetrics().widthPixels;
        int pad = Ui.dp(c, 14) * 2 + Ui.dp(c, 10) * 2;
        int natural = Math.max(120, (screen - pad - Ui.dp(c, 8) * 2) / 3);
        // Low-memory models used to be capped at 180 (back when every book kept one in memory); now at most twenty-odd are in memory, so use the real cell width instead of upscaling and blurring
        return Math.min(natural, 400);
    }
    static int coverH(Context c) { return coverW(c) * 3 / 2; }

    private static int capCovers = 18;
    /** Keep at most this many in memory (most recently used order): about 470 KB each on PW6, about 320 KB on 6-inch models; 18 on low-memory devices, 24 otherwise. */
    private static final LinkedHashMap<String, Bitmap> covers = new LinkedHashMap<String, Bitmap>(32, 0.75f, true) {
        @Override protected boolean removeEldestEntry(Map.Entry<String, Bitmap> e) { return size() > capCovers; }
        // Evicted ones are not recycled: one may still be attached to an invisible cell; GC reclaims it once replaced
    };

    private static File coverFile(Context c, Book b) {
        File dir = Store.cache("covers");
        String key = Integer.toHexString((b.path + ":" + b.mtime + ":" + b.size + ":" + coverW(c) + "x" + coverH(c)).hashCode());
        return new File(dir, key + ".png");
    }

    /** Get a cover synchronously: from memory if present, otherwise decode the scaled one on disk. Returns null if neither exists (call generate if needed). */
    static Bitmap cover(Context c, Book b) {
        Bitmap bm = covers.get(b.path);
        if (bm != null && !bm.isRecycled()) return bm;
        if (b.noCover) return null;
        try {
            File f = coverFile(c, b);
            if (!f.isFile()) return null;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inPreferredConfig = Bitmap.Config.RGB_565;   // 2 bytes per pixel; e-ink is greyscale only, no visible difference
            bm = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
            if (bm != null) covers.put(b.path, bm);
            return bm;
        } catch (Throwable t) { return null; }
    }

    /** This book's cover has never been generated (not on disk, and not marked "no cover"). */
    static boolean coverMissing(Context c, Book b) {
        if (b.noCover) return false;
        Bitmap bm = covers.get(b.path);
        return (bm == null || bm.isRecycled()) && !coverFile(c, b).isFile();
    }

    private static final java.util.HashSet<String> generating = new java.util.HashSet<String>();

    /** Generate cover thumbnails for these books in the background; notify only once when all are done (one redraw). */
    static void generate(Context c, List<Book> want) {
        final Context app = c.getApplicationContext();
        capCovers = lowRam(app) ? 18 : 24;
        final List<Book> todo = new ArrayList<Book>();
        for (Book b : want) if (coverMissing(app, b) && generating.add(b.path)) todo.add(b);
        if (todo.isEmpty()) return;
        final int cw = coverW(app), ch = coverH(app);
        worker.execute(new Runnable() {
            @Override public void run() {
                final Map<Book, Bitmap> made = new HashMap<Book, Bitmap>();
                for (Book b : todo) {
                    Bitmap bm = null;
                    try {
                        bm = Books.cover(b.file, cw, ch);
                        if (bm != null) {
                            File out = coverFile(app, b);
                            out.getParentFile().mkdirs();
                            FileOutputStream fo = new FileOutputStream(out);
                            bm.compress(Bitmap.CompressFormat.PNG, 100, fo);
                            fo.close();
                            if (bm.getConfig() != Bitmap.Config.RGB_565) {
                                Bitmap small = bm.copy(Bitmap.Config.RGB_565, false);
                                if (small != null) { bm.recycle(); bm = small; }
                            }
                        }
                    } catch (Throwable ignored) { }
                    made.put(b, bm);
                }
                prune(app);
                ui.post(new Runnable() {
                    @Override public void run() {
                        boolean any = false;
                        for (Map.Entry<Book, Bitmap> e : made.entrySet()) {
                            Book b = e.getKey();
                            generating.remove(b.path);
                            if (e.getValue() == null) b.noCover = true;
                            else { covers.put(b.path, e.getValue()); any = true; }
                        }
                        saveIndex(app);
                        if (any) changed(false);
                    }
                });
            }
        });
    }

    private static void prune(Context c) {
        try {
            File[] fs = Store.cache("covers").listFiles();
            int keep = lowRam(c) ? 120 : 300;
            if (fs == null || fs.length <= keep) return;
            java.util.Arrays.sort(fs, new Comparator<File>() {
                @Override public int compare(File a, File b) { return Long.compare(a.lastModified(), b.lastModified()); }
            });
            for (int i = 0; i < fs.length - keep; i++) fs[i].delete();
        } catch (Throwable ignored) { }
    }

    // ------------------------------------------------------------------ open / delete

    /** Tap a book: go straight into the reader at the last position. Only asks if the user chose "Ask every time" in the menu. */
    static void open(final Activity a, final Book b) {
        String def = Store.prefs(a, "home").getString("reader_default", "builtin");
        if (!b.builtin() || ("koreader".equals(def) && koreaderInstalled(a))) { openKoreader(a, b); return; }
        if ("ask".equals(def)) {
            new VeraDialog.Builder(a).title(b.title)
                .items(new String[] { L.s("Open in VeraDroid reader", "用 VeraDroid 阅读器"), koreaderInstalled(a) ? L.s("Open in KOReader", "用 KOReader 打开") : L.s("Install KOReader", "安装 KOReader") }, new VeraDialog.OnPick() {
                    @Override public void onPick(int which) {
                        if (which == 0) openBuiltin(a, b);
                        else if (koreaderInstalled(a)) openKoreader(a, b);
                        else VeraToast.show(a, L.s("KOReader isn't installed; install it from Me → Transfer first", "没有安装 KOReader，先从“我的 → 传输”装一个"));
                    }
                }).negative(L.s("Cancel", "取消"), null).show();
            return;
        }
        openBuiltin(a, b);
    }

    static void openBuiltin(Activity a, Book b) {
        adopt(a, b);
        touch(a, b);
        Intent i = new Intent(a, ReaderActivity.class);
        i.putExtra("path", b.path);
        i.putExtra("title", b.title);
        i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
        ReaderActivity.opening = true;   // the status bar appears together with the reader's first page (see HomeActivity.onPause)
        try { a.startActivity(i); } catch (RuntimeException e) { ReaderActivity.opening = false; throw e; }
        a.overridePendingTransition(0, 0);
    }

    static boolean koreaderInstalled(Context c) {
        try { c.getPackageManager().getPackageInfo("org.koreader.launcher", 0); return true; }
        catch (Exception e) { return false; }
    }

    static void openKoreader(Activity a, Book b) {
        String n = b.path.toLowerCase(Locale.US);
        String mime = n.endsWith(".epub") ? "application/epub+zip"
            : n.endsWith(".pdf") ? "application/pdf"
            : n.endsWith(".cbz") ? "application/x-cbz"
            : n.endsWith(".mobi") || n.endsWith(".azw3") || n.endsWith(".azw") ? "application/x-mobipocket-ebook"
            : "*/*";
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(Uri.fromFile(b.file), mime);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        // targetSdk 25: an Intent with file:// is blocked by StrictMode (FileUriExposedException) and no book opens.
        // KOReader / Moon+ Reader track progress by file path, so still pass file:// and relax this check only for this one startActivity (/sdcard is readable by all apps).
        android.os.StrictMode.VmPolicy vp = android.os.StrictMode.getVmPolicy();
        android.os.StrictMode.setVmPolicy(new android.os.StrictMode.VmPolicy.Builder().build());
        try { a.startActivity(i); adopt(a, b); touch(a, b); }
        catch (ActivityNotFoundException e) { VeraToast.show(a, b.builtin() ? L.s("KOReader isn't installed yet; install it from Me → Transfer", "还没装 KOReader，可从“我的 → 传输”安装") : L.s("This format needs KOReader; install it from Me → Transfer", "这种格式要用 KOReader 打开，可从“我的 → 传输”安装")); }
        catch (Exception e) { VeraToast.show(a, L.s("Can't open KOReader: ", "打不开 KOReader：") + e.getMessage()); }
        finally { android.os.StrictMode.setVmPolicy(vp); }
    }

    static boolean delete(Context c, Book b) {
        if (!b.file.delete()) return false;
        books.remove(b);
        known.remove(b.path);
        covers.remove(b.path);
        saveIndex(c);
        changed(true);
        return true;
    }

    // ------------------------------------------------------------------ names

    static boolean isBook(String n) {
        String s = n.toLowerCase(Locale.US);
        // Marker files that jailbreak tools put in the Kobo library are not books
        if (s.startsWith("jailbroken") || s.startsWith(".")) return false;
        // Crash reports Kobo itself drops into documents (KPPMainApp…_crash_….txt) are not books either
        if (s.contains("_crash_") || s.startsWith("kppmainapp")) return false;
        return s.endsWith(".epub") || s.endsWith(".pdf") || s.endsWith(".txt")
            || s.endsWith(".mobi") || s.endsWith(".azw3") || s.endsWith(".azw")
            || s.endsWith(".kfx") || s.endsWith(".prc");
    }

    static String base(String n) {
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(0, dot) : n;
    }

    static String ext(String n) {
        int dot = n.lastIndexOf('.');
        return dot > 0 ? n.substring(dot + 1).toUpperCase(Locale.US) : "BOOK";
    }
}
