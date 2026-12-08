package com.secondthought.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Settings live in SharedPreferences; every decision is one line in files/events.csv: "millis,package,1|0"
 * (1 = let through, 0 = not). Everything stays on the phone.
 */
final class Store {
    private Store() {}

    static final int DEFAULT_DELAY = 5, MAX_DELAY = 30;

    static final class Event {
        final long t; final String pkg; final boolean allowed;
        Event(long t, String pkg, boolean allowed) { this.t = t; this.pkg = pkg; this.allowed = allowed; }
    }

    private static List<Event> events;          // loaded once, then appended to
    private static final Object LOCK = new Object();

    static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences("st", Context.MODE_PRIVATE);
    }

    // ------------------------------------------------------------------ settings

    static Set<String> guarded(Context c) {
        return new HashSet<String>(prefs(c).getStringSet("guarded", new HashSet<String>()));
    }

    static boolean isGuarded(Context c, String pkg) {
        return prefs(c).getStringSet("guarded", java.util.Collections.<String>emptySet()).contains(pkg);
    }

    static void setGuarded(Context c, String pkg, boolean on, String label) {
        Set<String> s = guarded(c);
        if (on) s.add(pkg); else s.remove(pkg);
        SharedPreferences.Editor e = prefs(c).edit().putStringSet("guarded", s);
        if (label != null && !label.isEmpty()) e.putString("label:" + pkg, label);
        e.apply();
    }

    static String savedLabel(Context c, String pkg) { return prefs(c).getString("label:" + pkg, null); }

    static JSONObject labels(Context c) {
        JSONObject o = new JSONObject();
        for (Map.Entry<String, ?> en : prefs(c).getAll().entrySet()) {
            if (en.getKey().startsWith("label:")) {
                try { o.put(en.getKey().substring(6), String.valueOf(en.getValue())); } catch (Exception ignored) {}
            }
        }
        return o;
    }

    static int delay(Context c) {
        return Math.max(0, Math.min(MAX_DELAY, prefs(c).getInt("delay", DEFAULT_DELAY)));
    }

    static void setDelay(Context c, int s) { prefs(c).edit().putInt("delay", Math.max(0, Math.min(MAX_DELAY, s))).apply(); }

    static boolean enabled(Context c) { return prefs(c).getBoolean("enabled", true); }

    static void setEnabled(Context c, boolean on) { prefs(c).edit().putBoolean("enabled", on).apply(); }

    // ------------------------------------------------------------------ events

    private static File file(Context c) { return new File(c.getApplicationContext().getFilesDir(), "events.csv"); }

    private static List<Event> load(Context c) {
        if (events != null) return events;
        List<Event> list = new ArrayList<Event>();
        File f = file(c);
        if (f.exists()) {
            try {
                BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
                String line;
                while ((line = r.readLine()) != null) {
                    String[] p = line.split(",");
                    if (p.length != 3) continue;
                    try { list.add(new Event(Long.parseLong(p[0]), p[1], "1".equals(p[2]))); }
                    catch (NumberFormatException ignored) {}
                }
                r.close();
            } catch (Exception ignored) {}
        }
        events = list;
        return list;
    }

    static void record(Context c, String pkg, boolean allowed) {
        synchronized (LOCK) {
            Event e = new Event(System.currentTimeMillis(), pkg, allowed);
            load(c).add(e);
            try {
                FileOutputStream os = new FileOutputStream(file(c), true);
                os.write((e.t + "," + pkg + "," + (allowed ? 1 : 0) + "\n").getBytes("UTF-8"));
                os.close();
            } catch (Exception ignored) {}
        }
    }

    static void clear(Context c) {
        synchronized (LOCK) {
            events = new ArrayList<Event>();
            //noinspection ResultOfMethodCallIgnored
            file(c).delete();
        }
    }

    static long startOfToday() {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, 0); cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0); cal.set(Calendar.MILLISECOND, 0);
        return cal.getTimeInMillis();
    }

    /** {attempts, let through} for one app since midnight. */
    static int[] today(Context c, String pkg) {
        long from = startOfToday();
        int n = 0, a = 0;
        synchronized (LOCK) {
            List<Event> l = load(c);
            for (int i = l.size() - 1; i >= 0; i--) {
                Event e = l.get(i);
                if (e.t < from) break;
                if (e.pkg.equals(pkg)) { n++; if (e.allowed) a++; }
            }
        }
        return new int[]{n, a};
    }

    /** All events as a compact JSON array: [[millis,"pkg",1],...]. */
    static String eventsJson(Context c) {
        synchronized (LOCK) {
            List<Event> l = load(c);
            StringBuilder b = new StringBuilder(l.size() * 40 + 2).append('[');
            for (int i = 0; i < l.size(); i++) {
                Event e = l.get(i);
                if (i > 0) b.append(',');
                b.append('[').append(e.t).append(',').append(JSONObject.quote(e.pkg)).append(',').append(e.allowed ? 1 : 0).append(']');
            }
            return b.append(']').toString();
        }
    }

    static int writeCsv(Context c, OutputStream os) throws Exception {
        List<Event> copy;
        synchronized (LOCK) { copy = new ArrayList<Event>(load(c)); }
        JSONObject labels = labels(c);
        SimpleDateFormat d = new SimpleDateFormat("yyyy-MM-dd", Locale.US), t = new SimpleDateFormat("HH:mm:ss", Locale.US);
        StringBuilder b = new StringBuilder("date,time,app,package,decision\n");
        for (Event e : copy) {
            Date dt = new Date(e.t);
            b.append(d.format(dt)).append(',').append(t.format(dt)).append(',')
             .append(csv(labels.optString(e.pkg, e.pkg))).append(',').append(e.pkg).append(',')
             .append(e.allowed ? "let through" : "not opened").append('\n');
        }
        os.write(b.toString().getBytes("UTF-8"));
        return copy.size();
    }

    private static String csv(String s) {
        return s.matches(".*[\",\\n].*") ? "\"" + s.replace("\"", "\"\"") + "\"" : s;
    }
}
