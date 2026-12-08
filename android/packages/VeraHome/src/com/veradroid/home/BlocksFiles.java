package com.veradroid.home;

import android.app.Dialog;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Blocks-style "Files" tab: Recent / Books / Images / Notes, turned page by page. Browse and open only, no deleting or editing
 * (deleting books is in the long-press menu, shared with the classic library).
 *  - Recent: books in the library index, most recently read / added first ({@link Lib}).
 *  - Books: browse Books, Download and the Kobo library by folder. Internal-storage folders are listed on the spot; the Kobo library
 *    goes through FUSE and can stall, so it is listed in the background and drawn when done.
 *  - Images: {@link Theme#findImages()} (searched in the background, cached). Tap one to view full screen; it can be set as wallpaper.
 *  - Notes: bookmarks of all books (the reader has no highlights / annotations yet). Tap one to open that book.
 */
final class BlocksFiles {
    private static final String[] SEGS = L.a(new String[] { "Recent", "Books", "Images", "Notes" }, new String[] { "最近", "书籍", "图片", "笔记" });
    /** Name of the "up one level" row (also how filtered() recognises it). */
    private static final String UP = L.s("Up one level", "上一级");
    private static final String ROOT = "";

    private final BlocksHome h;
    private final HomeActivity a;
    private int seg, page, perPage;
    /** Sort: 0 name, 1 time (newest first), 2 size (largest first). Search: keep only names containing the text. Multi-select: paths of the picked files. */
    private int sortBy;
    private String query = "";
    private boolean selecting;
    private final java.util.LinkedHashSet<String> picked = new java.util.LinkedHashSet<String>();
    private LinearLayout actionBar;
    private TextView actionCount;
    private String path = ROOT;
    private LinearLayout list;
    private TextView pathText, countText, capText;
    private Blocks.Pager pager;
    private Blocks.SegBar segBar;
    private final Map<String, File[]> dirCache = new HashMap<String, File[]>();
    private static List<File> images;
    private static boolean findingImages;
    private final Handler ui = new Handler(Looper.getMainLooper());

    BlocksFiles(BlocksHome home) { h = home; a = home.a; }

    private int dp(int v) { return Ui.dp(a, v); }

    String sig() { return String.valueOf(BlocksHome.storageUsed()); }

    void showSeg(int s) { seg = s; page = 0; if (segBar != null) segBar.select(s); render(); }

    /** "Files" tab tapped while already on the files page: go back to the top level of Books. */
    boolean toRoot() {
        if (seg == 1 && !ROOT.equals(path)) { path = ROOT; page = 0; render(); return true; }
        return false;
    }

    /** Back key: go up one level in Books. */
    boolean up() {
        if (seg != 1 || ROOT.equals(path)) return false;
        String p = path;
        for (String[] r : roots()) if (r[1].equals(p)) { path = ROOT; page = 0; render(); return true; }
        path = new File(p).getParent();
        if (path == null) path = ROOT;
        page = 0;
        render();
        return true;
    }

    private static String[][] roots() {
        return new String[][] { { L.s("Books (internal storage)", "Books（内部存储）"), Transfer.BOOKS }, { L.s("Download", "下载"), "/data/media/0/Download" }, { L.s("Kobo library", "Kobo 书库"), Transfer.KINDLE } };
    }

    View build() {
        LinearLayout pg = new LinearLayout(a);
        pg.setOrientation(LinearLayout.VERTICAL);
        LinearLayout head = Blocks.pageHead(a, "Local storage / " + BlocksHome.storageUsed() + "% used", L.s("Files", "文件"), Blocks.squareButton(a, Icons.Kind.MORE, new View.OnClickListener() {
            @Override public void onClick(View v) { menu(); }
        }));
        pg.addView(head);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(16), 0, dp(16), dp(6));
        segBar = new Blocks.SegBar(a, SEGS, seg, new Blocks.SegBar.Listener() {
            @Override public void onPick(int i) { seg = i; page = 0; render(); a.changed(); }
        });
        box.addView(segBar, Blocks.match());
        // Path bar: path on the left, item count on the right
        LinearLayout pb = new LinearLayout(a);
        pb.setGravity(Gravity.CENTER_VERTICAL);
        pb.setBackground(Blocks.frame(a));
        pb.setPadding(dp(10), dp(6), dp(10) + Blocks.shade(a), dp(6) + Blocks.shade(a));
        pathText = Ui.text(a, "", 14, true);
        pathText.setSingleLine(true);
        pathText.setEllipsize(TextUtils.TruncateAt.START);
        pb.addView(pathText, Blocks.weight(1));
        countText = Ui.text(a, "", 13, false);
        pb.addView(countText);
        box.addView(pb, Blocks.gap(a, 8));
        capText = Blocks.cap(a, "");
        list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setBackground(Blocks.frameDouble(a));
        int ip = dp(4) + Blocks.stroke(a);
        list.setPadding(ip, ip, ip + Blocks.shade(a), ip + Blocks.shade(a));
        PagedBox pbox = new PagedBox(a);
        pbox.setOrientation(LinearLayout.VERTICAL);
        pbox.setListener(new PagedBox.Listener() { @Override public void onPage(int dir) { turn(dir); } });
        pbox.addView(list, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1);
        lp.topMargin = dp(8);
        box.addView(pbox, lp);
        pager = new Blocks.Pager(a, new Blocks.Pager.Listener() { @Override public void onPage(int dir) { turn(dir); } });
        box.addView(pager, Blocks.gap(a, 8));
        // Row under the pager while multi-selecting: number selected, Move, Delete, Done
        actionBar = new LinearLayout(a);
        actionBar.setGravity(Gravity.CENTER_VERTICAL);
        actionCount = Ui.text(a, "", 15, true);
        actionBar.addView(actionCount, Blocks.weight(1));
        actionBar.addView(Blocks.button(a, L.s("Move…", "移动…"), false, new View.OnClickListener() { @Override public void onClick(View v) { moveDialog(new ArrayList<String>(picked)); } }));
        actionBar.addView(new View(a), Blocks.lp(dp(8), 1));
        actionBar.addView(Blocks.button(a, L.s("Delete…", "删除…"), false, new View.OnClickListener() { @Override public void onClick(View v) { deleteDialog(new ArrayList<String>(picked)); } }));
        actionBar.addView(new View(a), Blocks.lp(dp(8), 1));
        actionBar.addView(Blocks.button(a, L.s("Done", "完成"), true, new View.OnClickListener() { @Override public void onClick(View v) { endSelect(); } }));
        actionBar.setVisibility(View.GONE);
        box.addView(actionBar, Blocks.gap(a, 8));
        pg.addView(box, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        perPage = 0;
        pbox.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                int np = Math.max(3, (b - t - dp(12) - Blocks.shade(a)) / rowH());
                if (np != perPage && b - t > 0) { perPage = np; v.post(new Runnable() { @Override public void run() { render(); } }); }
            }
        });
        return pg;
    }

    private int rowH() { return dp(58); }

    private void turn(int dir) {
        int before = page;
        if (page + dir >= 0) Blocks.swipe(a, dir > 0 ? Blocks.DIR_UP : Blocks.DIR_DOWN, Blocks.KIND_LIST);
        page = Math.max(0, page + dir);
        render();
        if (page != before) a.changed();
    }

    /** One row: type on the left (folder icon / format badge), name in the middle, details on the right; the whole row is tappable. */
    private interface Item { String name(); String meta(); String type(); void open(); boolean folder(); File file(); }

    private void render() {
        if (list == null || perPage <= 0) return;
        List<Item> items = filtered(items());
        if (actionCount != null) {
            String ac = L.s("Selected: ", "已选 ") + picked.size() + L.s("", " 个");
            if (!ac.contentEquals(actionCount.getText())) actionCount.setText(ac);
            int av = selecting ? View.VISIBLE : View.GONE;
            if (actionBar.getVisibility() != av) actionBar.setVisibility(av);
        }
        int pages = Math.max(1, (items.size() + perPage - 1) / perPage);
        if (page >= pages) page = pages - 1;
        list.removeAllViews();
        int from = page * perPage, to = Math.min(items.size(), from + perPage);
        for (int i = from; i < to; i++) {
            if (i > from) list.addView(Blocks.hair(a));
            list.addView(row(items.get(i)), new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, rowH() - 1));
        }
        if (items.isEmpty()) list.addView(Blocks.empty(a, seg == 2 ? Icons.Kind.IMAGE : seg == 3 ? Icons.Kind.BOOKMARK : seg == 1 ? Icons.Kind.FOLDER : Icons.Kind.BOOK,
            query.length() > 0 ? L.s("Nothing found for \"", "没有找到“") + query + L.s("\"", "”") : empty(), query.length() > 0 ? L.s("Tap top right to clear the search", "点右上角，清除搜索") : emptyHint(), loading()), Blocks.match());
        String p = query.length() > 0 ? L.s("Search: ", "搜索：") + query : seg == 1 ? (ROOT.equals(path) ? "/" : shortPath(path))
            : seg == 0 ? L.s("/Library/Recent", "/书库/最近") : seg == 2 ? L.s("/Images", "/图片") : L.s("/Notes/Bookmarks", "/笔记/书签");
        if (!p.contentEquals(pathText.getText())) pathText.setText(p);
        String c = items.size() + L.s(" items", " 项");
        if (!c.contentEquals(countText.getText())) countText.setText(c);
        pager.set(page + 1, pages);
    }

    private boolean loading() { return (seg == 2 && findingImages) || (seg == 1 && !ROOT.equals(path) && path.startsWith(Transfer.KINDLE) && !dirCache.containsKey(path)); }

    private String empty() {
        if (loading()) return seg == 2 ? L.s("Looking for images", "正在查找图片") : L.s("Reading folder", "正在读取文件夹");
        switch (seg) {
        case 0: return a.libOn() ? L.s("No books in the library yet", "书库里还没有书") : L.s("Library is off", "书库已关闭");
        case 2: return L.s("No images found", "没有找到图片");
        case 3: return L.s("No bookmarks yet", "还没有书签");
        default: return L.s("This folder is empty", "这个文件夹是空的");
        }
    }

    private String emptyHint() {
        if (loading()) return L.s("The Kobo library is on another file system; the first read takes a while", "Kobo 书库在另一个文件系统上，第一次要读一会儿");
        switch (seg) {
        case 0: return a.libOn() ? L.s("Send books with the Transfer web page, or put them in the Books folder", "用传书网页传进来，或者放进 Books 文件夹")
            : L.s("Me → Home & appearance → More home & keyboard settings → Library", "我的 → 桌面与外观 → 更多桌面与输入法设置 → 书库");
        case 2: return L.s("Put them in Pictures, Download or VeraDroid/wallpaper", "放进 Pictures、Download 或 VeraDroid/wallpaper");
        case 3: return L.s("While reading, tap \"System / Add bookmark\" in the toolbar", "阅读时点工具栏“系统／加书签”");
        default: return "";
        }
    }

    /** Search + sort ("Up one level" always first, folders before files). */
    private List<Item> filtered(List<Item> in) {
        List<Item> keep = new ArrayList<Item>(), head = new ArrayList<Item>();
        String q = query.toLowerCase(Locale.CHINA);
        for (Item it : in) {
            if (UP.equals(it.name()) && it.file() == null) { head.add(it); continue; }
            if (q.length() > 0 && !it.name().toLowerCase(Locale.CHINA).contains(q)) continue;
            keep.add(it);
        }
        if (seg != 0 && seg != 3 && sortBy != 0) {
            java.util.Collections.sort(keep, new Comparator<Item>() { @Override public int compare(Item x, Item y) {
                if (x.folder() != y.folder()) return x.folder() ? -1 : 1;
                File fx = x.file(), fy = y.file();
                if (fx == null || fy == null) return 0;
                return sortBy == 1 ? Long.compare(fy.lastModified(), fx.lastModified()) : Long.compare(fy.length(), fx.length());
            } });
        }
        head.addAll(keep);
        return head;
    }

    private static String shortPath(String p) {
        if (p.startsWith(Transfer.KINDLE)) return L.s("/Kobo library", "/Kobo 书库") + p.substring(Transfer.KINDLE.length());
        if (p.startsWith("/data/media/0")) return p.substring("/data/media/0".length());
        return p;
    }

    private View row(final Item it) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        r.setPadding(dp(10), 0, dp(10), 0);
        FrameLayout ic = new FrameLayout(a);
        if (it.folder()) ic.addView(new Icons.IconView(a, Icons.Kind.FOLDER), new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        else ic.addView(Blocks.badge(a, it.type()), new FrameLayout.LayoutParams(dp(38), dp(26), Gravity.CENTER));
        r.addView(ic, Blocks.lp(dp(42), dp(42)));
        TextView n = BlocksCards.line(a, it.name(), 16, it.folder());
        n.setPadding(dp(10), 0, dp(8), 0);
        r.addView(n, Blocks.weight(1));
        String m = it.meta();
        if (m != null && m.length() > 0) r.addView(Ui.text(a, m, 13, false));
        final File f = it.file();
        if (selecting && f != null && !it.folder()) {
            boolean on = picked.contains(f.getAbsolutePath());
            View box = new View(a);
            box.setBackground(on ? Blocks.plainFilled(a) : Blocks.plain(a));
            LinearLayout.LayoutParams bp = Blocks.lp(dp(24), dp(24));
            bp.leftMargin = dp(8);
            r.addView(box, bp);
        }
        r.setClickable(true);
        r.setOnClickListener(new View.OnClickListener() { @Override public void onClick(View v) {
            if (selecting && f != null && !it.folder()) { String k = f.getAbsolutePath(); if (!picked.remove(k)) picked.add(k); render(); return; }
            it.open();
        } });
        if (f != null && !it.folder() && seg != 3) r.setOnLongClickListener(new View.OnLongClickListener() { @Override public boolean onLongClick(View v) { fileMenu(it); return true; } });
        else Blocks.fast(r);
        return r;
    }

    // ------------------------------------------------------------------ menu, multi-select, rename, move, delete

    private void menu() {
        // Compare the picked label with these strings (not by prefix), so it works in both languages
        final String mSearch = L.s("Search…", "搜索…"), mClear = L.s("Clear search", "清除搜索");
        final String mSort = L.s("Sort: ", "排序：") + L.a(new String[] { "name", "time", "size" }, new String[] { "名称", "时间", "大小" })[sortBy] + L.s(" (tap to change)", "（点一下换）");
        final String mEnd = L.s("End multi-select", "结束多选"), mMulti = L.s("Multi-select (move / delete in bulk)", "多选（批量移动 / 删除）");
        final String[] items = { mSearch, query.length() > 0 ? mClear : null, mSort,
            selecting ? mEnd : mMulti, L.s("More…", "更多…") };
        final List<String> shown = new ArrayList<String>();
        for (String x : items) if (x != null) shown.add(x);
        new VeraDialog.Builder(a).items(shown.toArray(new String[0]), new VeraDialog.OnPick() { @Override public void onPick(int w) {
            String x = shown.get(w);
            if (x.equals(mSearch)) searchDialog();
            else if (x.equals(mClear)) { query = ""; page = 0; render(); a.changed(); }
            else if (x.equals(mSort)) { sortBy = (sortBy + 1) % 3; page = 0; render(); a.changed(); }
            else if (x.equals(mEnd)) endSelect();
            else if (x.equals(mMulti)) { selecting = true; picked.clear(); render(); a.changed(); }
            else a.mainMenu();
        } }).show();
    }

    private void endSelect() { selecting = false; picked.clear(); render(); a.changed(); }

    private void searchDialog() {
        final android.widget.EditText in = new android.widget.EditText(a);
        in.setSingleLine(true);
        in.setTextSize(20);
        in.setTypeface(Fonts.typeface(a));
        in.setBackground(Blocks.plain(a));
        in.setPadding(dp(12), dp(10), dp(12), dp(10));
        in.setText(query);
        new VeraDialog.Builder(a).title(L.s("Search file names", "搜索文件名")).message(L.s("Searches only the current tab (", "只在当前这一栏（") + SEGS[seg] + L.s(").", "）里找。")).view(in).negative(L.s("Cancel", "取消"), null)
            .positive(L.s("Search", "搜索"), new Runnable() { @Override public void run() { query = in.getText().toString().trim(); page = 0; render(); a.changed(); } }).show();
    }

    private void fileMenu(final Item it) {
        final File f = it.file();
        new VeraDialog.Builder(a).title(f.getName()).items(L.a(new String[] { "Open", "Rename…", "Move to…", "Delete…", "Multi-select" }, new String[] { "打开", "重命名…", "移动到…", "删除…", "多选" }), new VeraDialog.OnPick() {
            @Override public void onPick(int w) {
                List<String> one = new ArrayList<String>(); one.add(f.getAbsolutePath());
                switch (w) {
                case 0: it.open(); break;
                case 1: renameDialog(f); break;
                case 2: moveDialog(one); break;
                case 3: deleteDialog(one); break;
                default: selecting = true; picked.clear(); picked.add(f.getAbsolutePath()); render(); a.changed(); break;
                }
            }
        }).negative(L.s("Cancel", "取消"), null).show();
    }

    private void renameDialog(final File f) {
        final android.widget.EditText in = new android.widget.EditText(a);
        in.setSingleLine(true);
        in.setTextSize(18);
        in.setTypeface(Fonts.typeface(a));
        in.setBackground(Blocks.plain(a));
        in.setPadding(dp(12), dp(10), dp(12), dp(10));
        in.setText(f.getName());
        new VeraDialog.Builder(a).title(L.s("Rename", "重命名")).view(in).negative(L.s("Cancel", "取消"), null).positive(L.s("Rename", "改名"), new Runnable() { @Override public void run() {
            String n = in.getText().toString().trim();
            if (n.length() == 0 || n.contains("/") || n.equals(f.getName())) return;
            File to = new File(f.getParentFile(), n);
            if (to.exists()) { VeraToast.show(a, L.s("A file with that name already exists", "已经有同名的文件")); return; }
            if (!f.renameTo(to)) { VeraToast.show(a, L.s("Could not rename (permission or read-only)", "改不了名（权限或只读）")); return; }
            changedOnDisk(f.getParentFile());
        } }).show();
    }

    /** Move to one of three places: Books, Download, Kobo library. */
    private void moveDialog(final List<String> paths) {
        if (paths.isEmpty()) { VeraToast.show(a, L.s("No files selected yet", "还没选文件")); return; }
        final String[][] r = roots();
        String[] names = new String[r.length];
        for (int i = 0; i < r.length; i++) names[i] = r[i][0];
        new VeraDialog.Builder(a).title(L.s("Move ", "把 ") + paths.size() + L.s(" files to", " 个文件移动到")).items(names, new VeraDialog.OnPick() { @Override public void onPick(final int w) {
            new VeraDialog.Builder(a).title(L.s("Confirm move", "确认移动")).message(paths.size() + L.s(" files will be moved to \"", " 个文件移动到“") + r[w][0] + L.s("\".", "”。")).negative(L.s("Cancel", "取消"), null)
                .positive(L.s("Move", "移动"), new Runnable() { @Override public void run() {
                    int ok = 0;
                    File dir = new File(r[w][1]);
                    dir.mkdirs();
                    for (String p : paths) {
                        File f = new File(p), to = new File(dir, f.getName());
                        if (to.exists()) continue;
                        if (f.renameTo(to) || (copy(f, to) && f.delete())) ok++;
                    }
                    VeraToast.show(a, L.s("Moved ", "移动了 ") + ok + " / " + paths.size() + L.s("", " 个"));
                    endSelectQuiet();
                    changedOnDisk(dir);
                } }).show();
        } }).negative(L.s("Cancel", "取消"), null).show();
    }

    private void deleteDialog(final List<String> paths) {
        if (paths.isEmpty()) { VeraToast.show(a, L.s("No files selected yet", "还没选文件")); return; }
        String first = new File(paths.get(0)).getName();
        new VeraDialog.Builder(a).title(L.s("Delete ", "删除 ") + paths.size() + L.s(" files?", " 个文件？"))
            .message(L.zh() ? (paths.size() == 1 ? "《" + first + "》" : "包括《" + first + "》") + "会从设备上删掉，不能恢复。"
                : (paths.size() == 1 ? "\"" + first + "\"" : "These files, including \"" + first + "\",") + " will be deleted from the device and cannot be recovered.")
            .negative(L.s("Cancel", "取消"), null)
            .positive(L.s("Delete", "删除"), new Runnable() { @Override public void run() {
                int ok = 0;
                for (String p : paths) {
                    Lib.Book b = known(p);
                    if (b != null ? Lib.delete(a, b) : new File(p).delete()) ok++;
                }
                VeraToast.show(a, L.s("Deleted ", "删除了 ") + ok + " / " + paths.size() + L.s("", " 个"));
                endSelectQuiet();
                changedOnDisk(null);
            } }).show();
    }

    private void endSelectQuiet() { selecting = false; picked.clear(); }

    /** Files changed: drop the folder cache, rescan the library in the background, redraw this page. */
    private void changedOnDisk(File dir) {
        dirCache.clear();
        images = null;
        Lib.scan(a, 0);
        render();
        a.changed();
    }

    private static boolean copy(File from, File to) {
        try {
            java.io.FileInputStream in = new java.io.FileInputStream(from);
            java.io.FileOutputStream out = new java.io.FileOutputStream(to);
            byte[] b = new byte[65536]; int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            in.close(); out.close();
            return to.length() == from.length();
        } catch (Throwable t) { to.delete(); return false; }
    }

    private List<Item> items() {
        List<Item> out = new ArrayList<Item>();
        switch (seg) {
        case 0:
            if (!a.libOn()) break;
            for (final Lib.Book b : Lib.sorted(Lib.SORT_RECENT, Lib.FILTER_ALL, null)) out.add(bookItem(b));
            break;
        case 1:
            if (ROOT.equals(path)) {
                for (final String[] r : roots()) out.add(folder(r[0], r[1]));
                break;
            }
            if (!ROOT.equals(path)) out.add(new Item() {
                public String name() { return UP; } public String meta() { return ""; } public String type() { return ""; }
                public boolean folder() { return true; } public void open() { up(); a.changed(); } public File file() { return null; } });
            File[] fs = list(path);
            if (fs == null) break;
            for (File f : fs) {
                if (f.getName().startsWith(".")) continue;
                if (f.isDirectory()) out.add(folder(f.getName(), f.getAbsolutePath()));
            }
            for (File f : fs) {
                if (f.getName().startsWith(".") || f.isDirectory()) continue;
                out.add(fileItem(f));
            }
            break;
        case 2:
            if (images == null) findImages();
            if (images != null) for (File f : images) out.add(fileItem(f));
            break;
        case 3:
            for (Map.Entry<String, ?> e : new java.util.TreeMap<String, Object>(Store.prefs(a, "reader").getAll()).entrySet()) {
                if (!e.getKey().startsWith("bm:") || !(e.getValue() instanceof String)) continue;
                final String bp = e.getKey().substring(3);
                final Lib.Book b = book(bp);
                int k = 0;
                for (final String mark : ((String) e.getValue()).split(";")) {
                    if (mark.length() == 0) continue;
                    final int no = ++k;
                    out.add(new Item() {
                        public String name() { return b.title; }
                        public String meta() { return markLabel(bp, mark, no); }
                        public String type() { return L.s("Bookmark", "书签"); }
                        public boolean folder() { return false; }
                        public File file() { return null; }
                        public void open() { if (b.file.isFile()) openAt(b, mark); else VeraToast.show(a, L.s("This book is no longer there", "这本书已经不在了")); }
                    });
                }
            }
            break;
        }
        return out;
    }

    private Item folder(final String name, final String p) {
        return new Item() {
            public String name() { return name; } public String meta() { return ""; } public String type() { return ""; }
            public boolean folder() { return true; }
            public void open() { path = p; page = 0; render(); a.changed(); }
            public File file() { return null; }
        };
    }

    private Item bookItem(final Lib.Book b) {
        return new Item() {
            public String name() { return b.title; }
            public String meta() { return b.percent >= 100 ? L.s("Finished", "已读完") : b.lastRead > 1 ? b.percent + "%" : BlocksCards.size(b.size); }
            public String type() { return b.ext(); }
            public boolean folder() { return false; }
            public void open() { Lib.open(a, b); }
            public File file() { return b.file; }
        };
    }

    private Item fileItem(final File f) {
        final String ext = Lib.ext(f.getName());
        final boolean book = Lib.isBook(f.getName());
        final boolean img = isImage(f.getName());
        return new Item() {
            public String name() { return f.getName(); }
            public String meta() { Lib.Book b = book ? known(f.getAbsolutePath()) : null; return b != null && b.lastRead > 1 ? b.percent + "%" : BlocksCards.size(f.length()); }
            public String type() { return ext.length() > 4 ? ext.substring(0, 4) : ext; }
            public boolean folder() { return false; }
            public File file() { return f; }
            public void open() {
                if (book) Lib.open(a, book(f.getAbsolutePath()));
                else if (img) viewImage(f);
                else VeraToast.show(a, L.s("This kind of file can only be listed here, not opened", "这种文件在这里只能看，不能打开"));
            }
        };
    }

    /** Bookmark description: "page n" for PDFs, "chapter n" for text books (chapters counted from 1). */
    private static String markLabel(String path, String mark, int no) {
        try {
            if (path.toLowerCase(Locale.US).endsWith(".pdf")) return L.s("Page ", "第 ") + (Integer.parseInt(mark) + 1) + L.s("", " 页");
            String[] f = mark.split(":");
            return L.s("Bookmark ", "书签 ") + no + L.s(" · Chapter ", " · 第 ") + (Integer.parseInt(f[0]) + 1) + L.s("", " 章");
        } catch (Throwable t) { return L.s("Bookmark ", "书签 ") + no; }
    }

    /** Open the book at this bookmark: set the resume position to the bookmark (chapter + character for text books, page for PDFs); the reader opens from the resume position as usual (one refresh). */
    private void openAt(Lib.Book b, String mark) {
        android.content.SharedPreferences.Editor e = Store.prefs(a, "reader").edit();
        try {
            if (b.path.toLowerCase(Locale.US).endsWith(".pdf")) e.putInt("p:" + b.path, Integer.parseInt(mark));
            else {
                String[] f = mark.split(":");
                e.putInt("c:" + b.path, Integer.parseInt(f[0])).putInt("o:" + b.path, Integer.parseInt(f[1]))
                    .remove("e:" + b.path).remove("fl:" + b.path);   // the saved EPUB chapter file name belongs to the old position: drop it and read the whole book first
            }
        } catch (Throwable ignored) { }
        e.commit();
        Lib.open(a, b);
    }

    private static boolean isImage(String n) {
        String s = n.toLowerCase(Locale.US);
        return s.endsWith(".jpg") || s.endsWith(".jpeg") || s.endsWith(".png") || s.endsWith(".webp") || s.endsWith(".bmp") || s.endsWith(".gif");
    }

    private static Lib.Book known(String p) { for (Lib.Book b : Lib.all()) if (b.path.equals(p)) return b; return null; }
    private static Lib.Book book(String p) { Lib.Book b = known(p); return b != null ? b : new Lib.Book(p); }

    /** List a folder: internal storage on the spot; the Kobo library (FUSE) in the background, drawing again when done. */
    private File[] list(final String p) {
        File[] c = dirCache.get(p);
        if (c != null) return c;
        if (!p.startsWith(Transfer.KINDLE)) { c = sorted(new File(p).listFiles()); dirCache.put(p, c); return c; }
        new Thread(new Runnable() { @Override public void run() {
            Ui.lowPriority();
            final File[] fs = sorted(new File(p).listFiles());
            ui.post(new Runnable() { @Override public void run() { dirCache.put(p, fs); if (p.equals(path) && seg == 1) { render(); a.changed(); } } });
        } }, "files-list").start();
        return null;
    }

    private static File[] sorted(File[] fs) {
        if (fs == null) return new File[0];
        final java.text.Collator zh = java.text.Collator.getInstance(Locale.CHINA);
        Arrays.sort(fs, new Comparator<File>() { @Override public int compare(File x, File y) { return zh.compare(x.getName(), y.getName()); } });
        return fs;
    }

    private void findImages() {
        if (findingImages) return;
        findingImages = true;
        new Thread(new Runnable() { @Override public void run() {
            Ui.lowPriority();
            final List<File> l = Theme.findImages();
            ui.post(new Runnable() { @Override public void run() { images = l; findingImages = false; if (seg == 2) { render(); a.changed(); } } });
        } }, "files-images").start();
    }

    /** After new books / images arrive, list again the next time the files page opens. */
    void forget() { dirCache.clear(); images = null; }

    private void viewImage(final File f) {
        final Dialog d = new Dialog(a, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackgroundColor(Color.WHITE);
        ImageView iv = new ImageView(a);
        iv.setScaleType(ImageView.ScaleType.FIT_CENTER);
        final Bitmap bm = Theme.decodeAtLeast(f, a.getResources().getDisplayMetrics().widthPixels);
        iv.setImageBitmap(bm);
        box.addView(iv, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1));
        LinearLayout bar = new LinearLayout(a);
        bar.setPadding(dp(16), dp(8), dp(16), dp(12));
        TextView name = BlocksCards.line(a, f.getName(), 14, false);
        bar.addView(name, Blocks.weight(1));
        bar.addView(Blocks.button(a, L.s("Set as wallpaper", "设为壁纸"), false, new View.OnClickListener() { @Override public void onClick(View v) {
            d.dismiss();
            Theme.setWallpaper(a, f, new Theme.Done() { @Override public void done(String err) { VeraToast.show(a, err == null ? L.s("Set as wallpaper (shown on the home page / Home tab)", "已设为壁纸（主页 / 首页标签显示）") : err); } });
        } }));
        View sp = new View(a);
        bar.addView(sp, Blocks.lp(dp(8), 1));
        bar.addView(Blocks.button(a, L.s("Close", "关闭"), true, new View.OnClickListener() { @Override public void onClick(View v) { d.dismiss(); } }));
        box.addView(bar);
        d.setContentView(box);
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() { @Override public void onDismiss(android.content.DialogInterface di) { if (bm != null) bm.recycle(); } });
        Window w = d.getWindow();
        if (w != null) { w.setBackgroundDrawable(new ColorDrawable(Color.WHITE)); w.setWindowAnimations(0); }
        d.show();
    }
}
