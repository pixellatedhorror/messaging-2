package com.secondthought.app;

import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Base64;
import android.view.View;
import android.view.Window;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class MainActivity extends Activity {
    private static final int REQ_EXPORT = 1;
    private WebView web;
    private final Handler main = new Handler(Looper.getMainLooper());

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Window w = getWindow();
        w.setStatusBarColor(Color.parseColor("#2F4858"));
        w.setNavigationBarColor(Color.parseColor("#F6F3EE"));
        if (android.os.Build.VERSION.SDK_INT >= 26)
            w.getDecorView().setSystemUiVisibility(0x10); // SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR

        web = new WebView(this);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setBlockNetworkLoads(true);
        web.setBackgroundColor(Color.parseColor("#F6F3EE"));
        web.addJavascriptInterface(new Bridge(), "Android");
        web.setWebChromeClient(new WebChromeClient());
        web.setWebViewClient(new WebViewClient() {
            @Override @SuppressWarnings("deprecation")
            public boolean shouldOverrideUrlLoading(WebView v, String url) { return true; }   // no web pages, ever
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override protected void onResume() {
        super.onResume();
        web.evaluateJavascript("window.refresh && window.refresh()", null);
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        web.evaluateJavascript("window.handleBack ? window.handleBack() : false", new ValueCallback<String>() {
            @Override public void onReceiveValue(String v) {
                if (!"true".equals(v)) MainActivity.super.onBackPressed();
            }
        });
    }

    private void toast(final String msg) {
        main.post(new Runnable() { @Override public void run() { Toast.makeText(MainActivity.this, msg, Toast.LENGTH_LONG).show(); } });
    }

    private void js(final String code) {
        main.post(new Runnable() { @Override public void run() { web.evaluateJavascript(code, null); } });
    }

    private void startSafely(Intent i) {
        try { startActivity(i); } catch (ActivityNotFoundException e) { toast("Couldn't open settings on this phone"); }
    }

    // ------------------------------------------------------------------ apps & icons

    private String iconData(Drawable d) {
        try {
            int px = 96;
            Bitmap b = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888);
            Canvas c = new Canvas(b);
            d.setBounds(0, 0, px, px);
            d.draw(c);
            ByteArrayOutputStream os = new ByteArrayOutputStream();
            b.compress(Bitmap.CompressFormat.PNG, 100, os);
            b.recycle();
            return "data:image/png;base64," + Base64.encodeToString(os.toByteArray(), Base64.NO_WRAP);
        } catch (Exception e) {
            return "";
        }
    }

    private String loadApps() {
        PackageManager pm = getPackageManager();
        JSONArray out = new JSONArray();
        Set<String> seen = new HashSet<String>();
        List<ResolveInfo> l = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0);
        for (ResolveInfo r : l) {
            String p = r.activityInfo.packageName;
            if (p.equals(getPackageName()) || !seen.add(p)) continue;
            try {
                ApplicationInfo ai = pm.getApplicationInfo(p, 0);
                JSONObject o = new JSONObject();
                o.put("pkg", p);
                o.put("label", String.valueOf(pm.getApplicationLabel(ai)));
                o.put("icon", iconData(pm.getApplicationIcon(ai)));
                out.put(o);
            } catch (Exception ignored) {}
        }
        return out.toString();
    }

    // ------------------------------------------------------------------ export

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_EXPORT || resultCode != RESULT_OK || data == null || data.getData() == null) return;
        final Uri uri = data.getData();
        new Thread(new Runnable() { @Override public void run() {
            try {
                OutputStream os = getContentResolver().openOutputStream(uri, "wt");
                if (os == null) throw new Exception("Can't write file");
                int n = Store.writeCsv(MainActivity.this, os);
                os.close();
                toast("Exported " + n + (n == 1 ? " entry" : " entries"));
            } catch (Exception e) {
                toast("Export failed: " + e.getMessage());
            }
        }}).start();
    }

    // ------------------------------------------------------------------ JS bridge

    final class Bridge {
        @JavascriptInterface public String state() {
            try {
                JSONObject o = new JSONObject();
                o.put("serviceOn", GuardService.isOn(MainActivity.this));
                o.put("enabled", Store.enabled(MainActivity.this));
                o.put("delay", Store.delay(MainActivity.this));
                o.put("maxDelay", Store.MAX_DELAY);
                o.put("guarded", new JSONArray(Store.guarded(MainActivity.this)));
                o.put("labels", Store.labels(MainActivity.this));
                o.put("restricted", android.os.Build.VERSION.SDK_INT >= 33);
                o.put("events", new JSONArray(Store.eventsJson(MainActivity.this)));
                return o.toString();
            } catch (Exception e) {
                return "{}";
            }
        }

        /** Lists launcher apps with icons in the background, then calls window.onApps(list). */
        @JavascriptInterface public void requestApps() {
            new Thread(new Runnable() { @Override public void run() {
                js("window.onApps && window.onApps(" + loadApps() + ")");
            }}).start();
        }

        @JavascriptInterface public void setGuarded(String pkg, boolean on, String label) {
            Store.setGuarded(MainActivity.this, pkg, on, label);
        }

        @JavascriptInterface public void setDelay(int s) { Store.setDelay(MainActivity.this, s); }

        @JavascriptInterface public void setEnabled(boolean on) { Store.setEnabled(MainActivity.this, on); }

        @JavascriptInterface public void clearHistory() { Store.clear(MainActivity.this); }

        @JavascriptInterface public void openAccessibility() {
            main.post(new Runnable() { @Override public void run() {
                startSafely(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
            }});
        }

        @JavascriptInterface public void openAppInfo() {
            main.post(new Runnable() { @Override public void run() {
                startSafely(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName())));
            }});
        }

        @JavascriptInterface public void exportCsv() {
            main.post(new Runnable() { @Override public void run() {
                Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("text/csv");
                String day = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date());
                i.putExtra(Intent.EXTRA_TITLE, "SecondThought-" + day + ".csv");
                try { startActivityForResult(i, REQ_EXPORT); }
                catch (ActivityNotFoundException e) { toast("No file picker available"); }
            }});
        }

        @JavascriptInterface public void toast(String msg) { MainActivity.this.toast(msg); }
    }
}
