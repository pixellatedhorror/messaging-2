package com.pagekeep.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import org.json.JSONObject;

/** Things you can do with a saved page, from the library and from the viewer. */
final class Actions {
    private Actions() {}

    static final String MARGINS = "com.margins.app";

    static void shareFile(Activity a, JSONObject e) {
        Uri uri = PageProvider.uriFor(e);
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(e.optString("kind").equals("html") ? "text/html" : "multipart/related");
        i.putExtra(Intent.EXTRA_STREAM, uri);
        i.putExtra(Intent.EXTRA_SUBJECT, e.optString("title"));
        i.setClipData(ClipData.newRawUri(e.optString("title"), uri));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        start(a, Intent.createChooser(i, "Share saved page"));
    }

    static void shareLink(Activity a, JSONObject e) {
        if (e.optString("url").isEmpty()) { toast(a, "This page has no original link."); return; }
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, e.optString("url"));
        i.putExtra(Intent.EXTRA_SUBJECT, e.optString("title"));
        start(a, Intent.createChooser(i, "Share link"));
    }

    static void openOriginal(Activity a, JSONObject e) {
        if (e.optString("url").isEmpty()) { toast(a, "This page has no original link."); return; }
        openInBrowser(a, e.optString("url"));
    }

    static void openInBrowser(Activity a, String url) {
        start(a, new Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE));
    }

    /** Load the live page again and save a fresh copy (kept as a new entry; the old one stays). */
    static void resave(Activity a, JSONObject e) {
        if (e.optString("url").isEmpty()) { toast(a, "This page has no original link."); return; }
        a.startActivity(new Intent(a, SaveActivity.class).putExtra(SaveActivity.EXTRA_URL, e.optString("url")));
    }

    /** A link tapped inside a saved page: nothing leaves the app without asking. */
    static void confirmLink(final Activity a, final String url) {
        String scheme = Uri.parse(url).getScheme();
        final boolean web = "http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme);
        AlertDialog.Builder b = new AlertDialog.Builder(a)
                .setTitle(web ? "Open this link online?" : "Open with another app?")
                .setMessage(url)
                .setPositiveButton(web ? "Open in browser" : "Open", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) { openInBrowser(a, url); }
                })
                .setNegativeButton("Cancel", null)
                .setNeutralButton(web ? "Save offline" : "Copy link", new DialogInterface.OnClickListener() {
                    @Override public void onClick(DialogInterface d, int w) {
                        if (web) {
                            a.startActivity(new Intent(a, SaveActivity.class).putExtra(SaveActivity.EXTRA_URL, url));
                        } else {
                            ClipboardManager cm = (ClipboardManager) a.getSystemService(Context.CLIPBOARD_SERVICE);
                            cm.setPrimaryClip(ClipData.newPlainText("link", url));
                            toast(a, "Link copied");
                        }
                    }
                });
        b.show();
    }

    static boolean marginsInstalled(Context c) {
        try {
            c.getPackageManager().getPackageInfo(MARGINS, 0);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    /** Hands a passage to Margins in the same shape Chrome shares a highlight, so Margins files it under this page. */
    static void sendToMargins(Activity a, String text, JSONObject e) {
        String body = "\"" + text.trim() + "\"";
        if (!e.optString("url").isEmpty()) body += "\n" + e.optString("url");
        Intent i = new Intent(Intent.ACTION_SEND).setType("text/plain").setClassName(MARGINS, MARGINS + ".CaptureActivity");
        i.putExtra(Intent.EXTRA_TEXT, body);
        i.putExtra(Intent.EXTRA_SUBJECT, e.optString("title"));
        start(a, i);
    }

    static void start(Activity a, Intent i) {
        try {
            a.startActivity(i);
        } catch (ActivityNotFoundException ex) {
            toast(a, "No app on this phone can do that.");
        }
    }

    static void toast(Context c, String s) { Toast.makeText(c, s, Toast.LENGTH_SHORT).show(); }
}
