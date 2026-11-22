package com.pagekeep.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import java.io.File;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Share → Pagekeep from a browser (or "Save a link" in the app).
 *
 * Browsers share only the link, so we load the page here, scroll through it so lazy images load,
 * and save it with WebView's own web-archive writer (MHTML, the same format Chrome uses).
 * The page is visible while this happens: tap it (e.g. to close a cookie banner) and the automatic
 * save waits for you to tap Save.
 */
public class SaveActivity extends Activity {
    static final String EXTRA_URL = "url";
    private static final Pattern URL = Pattern.compile("https?://[^\\s<>\"]+", Pattern.CASE_INSENSITIVE);

    private final Handler main = new Handler(Looper.getMainLooper());
    private WebView web;
    private ProgressBar progress;
    private TextView status, host;
    private Button save, open, desktopBtn;
    private String url, origin;
    private boolean desktop, userTouched, saving, saved, loadFailed;
    private String mobileUa;
    private int steps;
    private String savedId;

    private final Runnable auto = new Runnable() { @Override public void run() { autoSave(); } };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.parseColor(Ui.BRAND));
        Intent in = getIntent();
        if (in.hasExtra(EXTRA_URL)) {
            url = in.getStringExtra(EXTRA_URL);
            origin = "link";
        } else {
            CharSequence t = in.getCharSequenceExtra(Intent.EXTRA_TEXT);
            Matcher m = URL.matcher(t == null ? "" : t);
            url = m.find() ? m.group() : null;
            origin = "shared";
        }
        if (url == null) {
            Actions.toast(this, "Nothing to save: share a web page link.");
            finish();
            return;
        }
        // Chrome's "link to highlight" fragments aren't part of the page.
        url = url.replaceFirst("#:~:text=.*$", "");
        buildUi();
        load();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);
        root.setBackgroundColor(Color.WHITE);

        LinearLayout bar = new LinearLayout(this);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.parseColor(Ui.BRAND));
        bar.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 8), 0);
        bar.addView(Ui.icon(this, R.drawable.ic_close, "Cancel", new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
        TextView t = Ui.text(this, "Save for offline", 16, Color.WHITE);
        t.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        host = Ui.text(this, Pages.siteOf(url), 12, Color.parseColor("#D6DEE8"));
        titles.addView(t);
        titles.addView(host);
        bar.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        desktopBtn = flatButton("Desktop site");
        desktopBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                desktop = !desktop;
                desktopBtn.setText(desktop ? "Mobile site" : "Desktop site");
                load();
            }
        });
        bar.addView(desktopBtn);
        root.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 56)));

        progress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);
        root.addView(progress, new LinearLayout.LayoutParams(-1, Ui.dp(this, 4)));

        web = new WebView(this);
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout bottom = new LinearLayout(this);
        bottom.setGravity(Gravity.CENTER_VERTICAL);
        bottom.setBackgroundColor(Color.parseColor(Ui.PAPER));
        bottom.setPadding(Ui.dp(this, 16), Ui.dp(this, 8), Ui.dp(this, 12), Ui.dp(this, 8));
        status = new TextView(this);
        status.setTextSize(14);
        status.setTextColor(Color.parseColor("#33414E"));
        bottom.addView(status, new LinearLayout.LayoutParams(0, -2, 1));
        open = accentButton("Open");
        open.setVisibility(View.GONE);
        open.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                startActivity(new Intent(SaveActivity.this, ViewerActivity.class).putExtra(ViewerActivity.EXTRA_ID, savedId));
                finish();
            }
        });
        bottom.addView(open);
        save = accentButton("Save");
        save.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                if (saved) finish(); else doSave();
            }
        });
        bottom.addView(save);
        root.addView(bottom, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);           // the live page needs its scripts to render
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        s.setSupportMultipleWindows(false);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        mobileUa = s.getUserAgentString();

        web.setOnTouchListener(new View.OnTouchListener() {
            @Override public boolean onTouch(View v, MotionEvent e) {
                if (e.getAction() == MotionEvent.ACTION_DOWN && !saving && !saved && !userTouched) {
                    userTouched = true;
                    main.removeCallbacks(auto);
                    setStatus("Tap Save when the page looks right.");
                }
                return false;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onProgressChanged(WebView v, int p) {
                progress.setProgress(p);
                progress.setVisibility(p >= 100 ? View.INVISIBLE : View.VISIBLE);
            }
            @Override public void onReceivedTitle(WebView v, String title) { if (!saved) host.setText(title); }
        });
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                String scheme = r.getUrl().getScheme();
                return !("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme)); // no app hand-offs
            }
            @Override public void onPageStarted(WebView v, String u, Bitmap icon) {
                main.removeCallbacks(auto);
                loadFailed = false;
            }
            @Override public void onPageFinished(WebView v, String u) {
                if (saving || saved) return;
                if (loadFailed) {
                    setStatus("Couldn't load the page. Check your connection, then tap Save to try anyway.");
                    return;
                }
                main.removeCallbacks(auto);
                if (!userTouched) {
                    setStatus("Loading the whole page…");
                    main.postDelayed(auto, 1500);
                }
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, android.webkit.WebResourceError e) {
                if (r.isForMainFrame()) loadFailed = true;
            }
        });
    }

    private Button accentButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.WHITE);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.parseColor(Ui.BRAND));
        g.setCornerRadius(Ui.dp(this, 20));
        b.setBackground(g);
        b.setMinHeight(Ui.dp(this, 40));
        b.setMinimumHeight(Ui.dp(this, 40));
        b.setPadding(Ui.dp(this, 20), 0, Ui.dp(this, 20), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, Ui.dp(this, 40));
        lp.leftMargin = Ui.dp(this, 8);
        b.setLayoutParams(lp);
        return b;
    }

    private Button flatButton(String label) {
        Button b = new Button(this, null, android.R.attr.borderlessButtonStyle);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(Color.parseColor(Ui.ACCENT));
        return b;
    }

    private void setStatus(String s) { status.setText(s); }

    private void load() {
        userTouched = false;
        steps = 0;
        WebSettings s = web.getSettings();
        s.setUserAgentString(desktop ? desktopUa(mobileUa) : mobileUa);
        setStatus("Loading…");
        web.loadUrl(url);
    }

    static String desktopUa(String ua) {
        return ua.replaceAll("\\(Linux; Android[^)]*\\)", "(X11; Linux x86_64)").replace(" Mobile", "").replace("; wv", "")
                .replaceAll("Version/[\\d.]+ ", "");
    }

    /** Scroll through the page so lazy-loaded images and sections load, then save. */
    private void autoSave() {
        if (userTouched || saving || saved) return;
        if (steps == 0) {
            web.evaluateJavascript("document.querySelectorAll('img[loading=lazy],iframe[loading=lazy]')"
                    + ".forEach(function(e){e.loading='eager'})", null);
        }
        float scale = web.getScale();
        int contentPx = Math.round(web.getContentHeight() * scale);
        int viewH = web.getHeight();
        if (steps < 60 && web.getScrollY() + viewH < contentPx - 4) {
            steps++;
            web.scrollBy(0, Math.max(200, Math.round(viewH * 0.9f)));
            setStatus("Loading the whole page… " + Math.min(99, Math.round(100f * (web.getScrollY() + viewH) / Math.max(1, contentPx))) + "%");
            main.postDelayed(auto, 250);
            return;
        }
        web.scrollTo(0, 0);
        setStatus("Saving…");
        main.postDelayed(new Runnable() { @Override public void run() { if (!userTouched) doSave(); } }, 1200);
    }

    private void doSave() {
        if (saving || saved) return;
        saving = true;
        main.removeCallbacks(auto);
        save.setEnabled(false);
        desktopBtn.setEnabled(false);
        setStatus("Saving…");
        final Bitmap thumb = snapshot();
        final File tmp = new File(Library.pagesDir(this), "capture-" + Library.newId() + ".mht");
        final String pageUrl = web.getUrl() == null ? url : web.getUrl();
        final String pageTitle = web.getTitle() == null ? "" : web.getTitle();
        web.saveWebArchive(tmp.getPath(), false, new ValueCallback<String>() {
            @Override public void onReceiveValue(final String path) {
                if (path == null || !tmp.exists() || tmp.length() == 0) {
                    tmp.delete();
                    failed("Couldn't save this page.");
                    return;
                }
                new Thread(new Runnable() { @Override public void run() {
                    try {
                        final Pages.Imported r = Pages.addFile(getApplicationContext(), tmp, origin, pageUrl, pageTitle);
                        tmp.delete();
                        if (!r.existed) Pages.saveThumb(getApplicationContext(), r.entry.optString("id"), thumb);
                        main.post(new Runnable() { @Override public void run() { done(r); } });
                    } catch (final Exception e) {
                        tmp.delete();
                        main.post(new Runnable() { @Override public void run() { failed("Couldn't save: " + e.getMessage()); } });
                    }
                }}).start();
            }
        });
    }

    private Bitmap snapshot() {
        try {
            int w = web.getWidth(), h = Math.min(web.getHeight(), Math.round(w * 0.75f));
            if (w == 0 || h == 0) return null;
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(b);
            c.drawColor(Color.WHITE);
            web.draw(c);
            return b;
        } catch (Throwable t) {
            return null;
        }
    }

    private void done(Pages.Imported r) {
        saving = false;
        saved = true;
        savedId = r.entry.optString("id");
        host.setText(r.entry.optString("title"));
        setStatus(r.existed ? "Already in your library (identical copy)." : "Saved ✓  Available offline (" + Ui.size(r.entry.optLong("size")) + ")");
        save.setText("Done");
        save.setEnabled(true);
        open.setVisibility(View.VISIBLE);
    }

    private void failed(String msg) {
        saving = false;
        save.setEnabled(true);
        desktopBtn.setEnabled(true);
        setStatus(msg + " Tap Save to try again.");
    }

    @Override protected void onDestroy() {
        main.removeCallbacksAndMessages(null);
        if (web != null) {
            web.stopLoading();
            web.destroy();
        }
        super.onDestroy();
    }
}
