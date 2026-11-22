package com.pagekeep.app;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/** The library: every saved page. Also where files from "Open with" / Share land. */
public class MainActivity extends Activity {
    private static final int REQ_PICK = 1;
    private WebView web;
    private final Handler main = new Handler(Looper.getMainLooper());
    private boolean pageReady;

    @Override protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        getWindow().setStatusBarColor(Color.parseColor(Ui.BRAND));
        if (Build.VERSION.SDK_INT >= 26) getWindow().getDecorView().setSystemUiVisibility(0x10 /* LIGHT_NAVIGATION_BAR */);
        getWindow().setNavigationBarColor(Color.parseColor(Ui.PAPER));

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setBlockNetworkLoads(true);
        web.setBackgroundColor(Color.parseColor(Ui.PAPER));
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Actions.openInBrowser(MainActivity.this, r.getUrl().toString());
                return true;
            }
            @Override public void onPageFinished(WebView v, String url) { pageReady = true; }
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");

        Library.setListener(new Library.Listener() {
            @Override public void onChanged() { refresh(); }
        });
        if (saved == null) handleIntent(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleIntent(intent);
    }

    @Override protected void onResume() {
        super.onResume();
        refresh(); // thumbnails made while viewing
    }

    private void refresh() {
        main.post(new Runnable() { @Override public void run() {
            if (pageReady) web.evaluateJavascript("window.refresh && window.refresh()", null);
        }});
    }

    // ------------------------------------------------------------------ incoming files

    private void handleIntent(Intent in) {
        if (in == null || in.getAction() == null) return;
        List<Uri> uris = new ArrayList<>();
        String action = in.getAction();
        if (Intent.ACTION_VIEW.equals(action) && in.getData() != null) {
            uris.add(in.getData());
        } else if (Intent.ACTION_SEND.equals(action)) {
            Uri u = in.getParcelableExtra(Intent.EXTRA_STREAM);
            if (u != null) uris.add(u);
            else if (in.getCharSequenceExtra(Intent.EXTRA_TEXT) != null) {
                // A link shared as text: save the page.
                startActivity(new Intent(this, SaveActivity.class).setAction(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT, in.getCharSequenceExtra(Intent.EXTRA_TEXT)));
                return;
            }
        } else if (Intent.ACTION_SEND_MULTIPLE.equals(action)) {
            ArrayList<Uri> list = in.getParcelableArrayListExtra(Intent.EXTRA_STREAM);
            if (list != null) uris.addAll(list);
        }
        setIntent(new Intent(this, MainActivity.class)); // don't re-import on rotation
        if (!uris.isEmpty()) importAll(uris);
    }

    private void importAll(final List<Uri> uris) {
        Actions.toast(this, uris.size() == 1 ? "Opening…" : "Adding " + uris.size() + " pages…");
        new Thread(new Runnable() { @Override public void run() {
            int added = 0, dup = 0;
            String lastError = null, lastId = null;
            for (Uri u : uris) {
                try {
                    Pages.Imported r = Pages.importUri(getApplicationContext(), u);
                    lastId = r.entry.optString("id");
                    if (r.existed) dup++; else added++;
                } catch (Exception e) {
                    lastError = e.getMessage();
                }
            }
            final int a = added, d = dup, n = uris.size();
            final String err = lastError, id = lastId;
            main.post(new Runnable() { @Override public void run() {
                if (n == 1 && id != null) {
                    if (d == 1) Actions.toast(MainActivity.this, "Already in your library");
                    open(id);
                } else if (n == 1) {
                    Actions.toast(MainActivity.this, err == null ? "Couldn't open that file." : err);
                } else {
                    String msg = a + " added" + (d > 0 ? ", " + d + " already saved" : "") + (n - a - d > 0 ? ", " + (n - a - d) + " not web pages" : "");
                    Actions.toast(MainActivity.this, msg);
                }
            }});
        }}).start();
    }

    private void open(String id) {
        startActivity(new Intent(this, ViewerActivity.class).putExtra(ViewerActivity.EXTRA_ID, id));
    }

    @Override protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req != REQ_PICK || res != RESULT_OK || data == null) return;
        List<Uri> uris = new ArrayList<>();
        ClipData clip = data.getClipData();
        if (clip != null) for (int i = 0; i < clip.getItemCount(); i++) uris.add(clip.getItemAt(i).getUri());
        else if (data.getData() != null) uris.add(data.getData());
        if (!uris.isEmpty()) importAll(uris);
    }

    @Override public void onBackPressed() {
        web.evaluateJavascript("window.back ? window.back() : false", new android.webkit.ValueCallback<String>() {
            @Override public void onReceiveValue(String handled) {
                if (!"true".equals(handled)) MainActivity.super.onBackPressed();
            }
        });
    }

    @Override protected void onDestroy() {
        Library.setListener(null);
        super.onDestroy();
    }

    // ------------------------------------------------------------------ bridge for assets/index.html

    final class Bridge {
        private JSONObject entry(String id) { return Library.get(MainActivity.this, id); }

        @JavascriptInterface public String list() {
            JSONArray out = new JSONArray();
            for (JSONObject e : Library.list(MainActivity.this)) {
                try {
                    JSONObject c = new JSONObject(e.toString());
                    File t = Library.thumb(MainActivity.this, e.optString("id"));
                    c.put("thumb", t.exists() ? t.lastModified() : 0);
                    c.remove("hash");
                    out.put(c);
                } catch (Exception ignored) { }
            }
            return out.toString();
        }

        @JavascriptInterface public String thumb(String id) {
            try {
                File t = Library.thumb(MainActivity.this, id);
                if (!t.exists()) return "";
                return "data:image/jpeg;base64," + Base64.encodeToString(Pages.readAll(t), Base64.NO_WRAP);
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface public void open(final String id) {
            main.post(new Runnable() { @Override public void run() { MainActivity.this.open(id); } });
        }

        @JavascriptInterface public void pickFiles() {
            main.post(new Runnable() { @Override public void run() {
                Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                try {
                    startActivityForResult(i, REQ_PICK);
                } catch (Exception e) {
                    Actions.toast(MainActivity.this, "No file picker on this phone.");
                }
            }});
        }

        @JavascriptInterface public void saveLink(final String url) {
            main.post(new Runnable() { @Override public void run() {
                String u = url.trim();
                if (!u.matches("(?i)^https?://.*")) u = "https://" + u;
                startActivity(new Intent(MainActivity.this, SaveActivity.class).putExtra(SaveActivity.EXTRA_URL, u));
            }});
        }

        @JavascriptInterface public void rename(String id, String title) {
            try { if (!title.trim().isEmpty()) Library.rename(MainActivity.this, id, title); } catch (Exception ignored) { }
        }

        @JavascriptInterface public void remove(String id) {
            try { Library.remove(MainActivity.this, id); } catch (Exception ignored) { }
        }

        @JavascriptInterface public void action(final String id, final String what) {
            main.post(new Runnable() { @Override public void run() {
                JSONObject e = entry(id);
                if (e == null) return;
                switch (what) {
                    case "shareFile": Actions.shareFile(MainActivity.this, e); break;
                    case "shareLink": Actions.shareLink(MainActivity.this, e); break;
                    case "original": Actions.openOriginal(MainActivity.this, e); break;
                    case "resave": Actions.resave(MainActivity.this, e); break;
                }
            }});
        }

        @JavascriptInterface public String storage() {
            long total = 0;
            for (JSONObject e : Library.list(MainActivity.this)) total += e.optLong("size");
            return Ui.size(total);
        }
    }
}
