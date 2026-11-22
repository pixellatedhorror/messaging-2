package com.pagekeep.app;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * The saved pages. Files live in files/pages/<id>.mhtml|.html, thumbnails in files/thumbs/<id>.jpg,
 * and the list itself in files/library.json:
 *
 *   { id, title, url, site, kind: "mhtml"|"html", file, size, hash, savedAt (ms), pageDate, origin: "file"|"shared"|"link" }
 */
final class Library {
    private Library() {}

    interface Listener { void onChanged(); }
    private static Listener listener;
    static void setListener(Listener l) { listener = l; }

    private static JSONArray cache;

    static File pagesDir(Context c) { File d = new File(c.getFilesDir(), "pages"); d.mkdirs(); return d; }
    static File thumbsDir(Context c) { File d = new File(c.getFilesDir(), "thumbs"); d.mkdirs(); return d; }
    static File thumb(Context c, String id) { return new File(thumbsDir(c), id + ".jpg"); }
    static File file(Context c, JSONObject e) { return new File(pagesDir(c), e.optString("file")); }

    static synchronized JSONArray all(Context c) {
        if (cache == null) {
            try {
                File f = new File(c.getFilesDir(), "library.json");
                cache = f.exists() ? new JSONArray(new String(Pages.readAll(f), "UTF-8")) : new JSONArray();
            } catch (Exception e) {
                cache = new JSONArray();
            }
        }
        return cache;
    }

    static synchronized JSONObject get(Context c, String id) {
        JSONArray a = all(c);
        for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i).optString("id").equals(id)) return a.optJSONObject(i);
        return null;
    }

    static synchronized JSONObject byHash(Context c, String hash) {
        JSONArray a = all(c);
        for (int i = 0; i < a.length(); i++) if (a.optJSONObject(i).optString("hash").equals(hash)) return a.optJSONObject(i);
        return null;
    }

    static String newId() { return UUID.randomUUID().toString().replace("-", "").substring(0, 16); }

    static void add(Context c, JSONObject e) throws Exception {
        synchronized (Library.class) {
            all(c).put(e);
            save(c);
        }
        changed();
    }

    static void rename(Context c, String id, String title) throws Exception {
        synchronized (Library.class) {
            JSONObject e = get(c, id);
            if (e == null) return;
            e.put("title", title.trim());
            save(c);
        }
        changed();
    }

    static void remove(Context c, String id) throws Exception {
        synchronized (Library.class) {
            JSONArray a = all(c), keep = new JSONArray();
            for (int i = 0; i < a.length(); i++) {
                JSONObject e = a.optJSONObject(i);
                if (e.optString("id").equals(id)) {
                    file(c, e).delete();
                    thumb(c, id).delete();
                } else keep.put(e);
            }
            cache = keep;
            save(c);
        }
        changed();
    }

    static void thumbSaved() { changed(); }

    private static void save(Context c) throws Exception {
        File f = new File(c.getFilesDir(), "library.json"), tmp = new File(c.getFilesDir(), "library.json.tmp");
        try (FileOutputStream o = new FileOutputStream(tmp)) {
            o.write(cache.toString().getBytes("UTF-8"));
            o.getFD().sync();
        }
        if (!tmp.renameTo(f)) throw new Exception("could not write the library");
    }

    private static void changed() {
        Listener l = listener;
        if (l != null) l.onChanged();
    }

    static List<JSONObject> list(Context c) {
        List<JSONObject> out = new ArrayList<>();
        JSONArray a = all(c);
        synchronized (Library.class) {
            for (int i = 0; i < a.length(); i++) out.add(a.optJSONObject(i));
        }
        return out;
    }
}
