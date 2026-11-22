package com.pagekeep.app;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Bitmap;
import android.net.Uri;
import android.provider.OpenableColumns;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/** Bringing pages into the library: from a file another app hands us, or from a capture we just made. */
final class Pages {
    private Pages() {}

    static final class NotAPage extends Exception {
        NotAPage() { super("That file isn't a saved web page (.mhtml, .mht or .html)."); }
    }

    /** Result of an import: the entry, and whether it was already in the library. */
    static final class Imported {
        final JSONObject entry; final boolean existed;
        Imported(JSONObject e, boolean x) { entry = e; existed = x; }
    }

    /** Copies a file from another app (Open with / Share / picker) into the library. */
    static Imported importUri(Context c, Uri uri) throws Exception {
        String name = displayName(c, uri);
        File tmp = new File(Library.pagesDir(c), "incoming-" + Library.newId());
        try (InputStream in = c.getContentResolver().openInputStream(uri); OutputStream out = new FileOutputStream(tmp)) {
            if (in == null) throw new Exception("Couldn't read the file.");
            copy(in, out);
        }
        try {
            return addFile(c, tmp, "file", "", stripExt(name));
        } finally {
            tmp.delete();
        }
    }

    /**
     * Moves a page file into the library (or finds the identical page already there).
     * title/url are hints (from WebView when capturing); the file's own metadata fills any gaps.
     */
    static Imported addFile(Context c, File src, String origin, String urlHint, String titleHint) throws Exception {
        byte[] head = new byte[16384];
        int n;
        try (InputStream in = new FileInputStream(src)) { n = readUpTo(in, head); }
        byte[] h = java.util.Arrays.copyOf(head, Math.max(0, n));
        String kind;
        if (Mhtml.looksLikeMhtml(h)) kind = "mhtml";
        else if (looksLikeHtml(h)) kind = "html";
        else throw new NotAPage();

        String hash = sha1(src);
        JSONObject existing = Library.byHash(c, hash);
        if (existing != null) return new Imported(existing, true);

        String title = "", url = "", pageDate = "";
        byte[] data = readAll(src);
        if (kind.equals("mhtml")) {
            Mhtml.Archive a = Mhtml.parse(data);
            title = a.title(); url = a.url; pageDate = a.date;
            if (a.main == null || a.main.body.length == 0) throw new NotAPage();
        } else {
            String html = new String(data, Mhtml.charset(sniffCharset(h)));
            title = Mhtml.htmlTitle(html); url = Mhtml.htmlUrl(html);
        }
        if (!urlHint.isEmpty()) url = urlHint;
        if (title.isEmpty()) title = titleHint;
        if (title.isEmpty()) title = siteOf(url).isEmpty() ? "Untitled page" : siteOf(url);
        if (!url.startsWith("http")) url = ""; // e.g. a file:// path from the computer it was saved on

        String id = Library.newId(), fname = id + (kind.equals("mhtml") ? ".mhtml" : ".html");
        File dest = new File(Library.pagesDir(c), fname);
        if (!src.renameTo(dest)) {
            try (InputStream in = new FileInputStream(src); OutputStream out = new FileOutputStream(dest)) { copy(in, out); }
        }
        JSONObject e = new JSONObject();
        e.put("id", id).put("title", title).put("url", url).put("site", siteOf(url)).put("kind", kind).put("file", fname)
         .put("size", dest.length()).put("hash", hash).put("savedAt", System.currentTimeMillis())
         .put("pageDate", pageDate).put("origin", origin);
        Library.add(c, e);
        return new Imported(e, false);
    }

    static void saveThumb(Context c, String id, Bitmap full) {
        if (full == null) return;
        try {
            int w = 360, h = Math.min(Math.round(full.getHeight() * (w / (float) full.getWidth())), 270);
            Bitmap scaled = Bitmap.createScaledBitmap(full, w, Math.round(full.getHeight() * (w / (float) full.getWidth())), true);
            Bitmap crop = Bitmap.createBitmap(scaled, 0, 0, w, Math.min(h, scaled.getHeight()));
            try (OutputStream o = new FileOutputStream(Library.thumb(c, id))) { crop.compress(Bitmap.CompressFormat.JPEG, 72, o); }
            Library.thumbSaved();
        } catch (Exception ignored) { /* a page without a thumbnail is fine */ }
    }

    // ------------------------------------------------------------------ helpers

    static String siteOf(String url) {
        try {
            String host = Uri.parse(url).getHost();
            if (host == null) return "";
            return host.startsWith("www.") ? host.substring(4) : host;
        } catch (Exception e) {
            return "";
        }
    }

    static boolean looksLikeHtml(byte[] head) {
        String s = new String(head, Mhtml.LATIN1).toLowerCase(Locale.ROOT);
        return s.contains("<html") || s.contains("<!doctype html") || s.contains("<head") || s.contains("<body");
    }

    private static String sniffCharset(byte[] head) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("(?i)<meta[^>]+charset\\s*=\\s*[\"']?([\\w-]+)")
                .matcher(new String(head, Mhtml.LATIN1));
        return m.find() ? m.group(1) : "utf-8";
    }

    static String displayName(Context c, Uri uri) {
        if ("file".equals(uri.getScheme())) return new File(uri.getPath()).getName();
        try (Cursor cur = c.getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (cur != null && cur.moveToFirst() && !cur.isNull(0)) return cur.getString(0);
        } catch (Exception ignored) { }
        String last = uri.getLastPathSegment();
        return last == null ? "" : last;
    }

    static String stripExt(String name) {
        return name.replaceFirst("(?i)\\.(mhtml|mht|html|htm)$", "").replace('_', ' ').trim();
    }

    /** A file name for sharing a page out: "Page title.mhtml". */
    static String exportName(JSONObject e) {
        String t = e.optString("title").replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]+", " ").replaceAll("\\s+", " ").trim();
        if (t.length() > 80) t = t.substring(0, 80).trim();
        if (t.isEmpty()) t = "page";
        return t + (e.optString("kind").equals("html") ? ".html" : ".mhtml");
    }

    static String formatDate(long ms) {
        return new SimpleDateFormat("d MMM yyyy, HH:mm", Locale.getDefault()).format(new Date(ms));
    }

    static void copy(InputStream in, OutputStream out) throws java.io.IOException {
        byte[] buf = new byte[65536];
        int r;
        while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
    }

    private static int readUpTo(InputStream in, byte[] buf) throws java.io.IOException {
        int n = 0, r;
        while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
        return n;
    }

    static byte[] readAll(File f) throws java.io.IOException {
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream((int) Math.max(0, Math.min(f.length(), Integer.MAX_VALUE)));
            copy(in, b);
            return b.toByteArray();
        }
    }

    private static String sha1(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) > 0) md.update(buf, 0, r);
        }
        StringBuilder s = new StringBuilder();
        for (byte b : md.digest()) s.append(String.format("%02x", b));
        return s.toString();
    }
}
