package com.pagekeep.app;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.ActionMode;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.Menu;
import android.view.MenuItem;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputMethodManager;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;

import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Shows one saved page exactly as it was saved, strictly offline.
 *
 * Normal mode: Chrome's own MHTML loader (WebView) opens the file, so the page renders exactly like Chrome renders
 * a saved page. Network loads are blocked and scripts are off: the snapshot already holds the finished page.
 *
 * Compatibility mode: for files that loader refuses, we parse the archive ourselves and answer every request the
 * page makes from it; anything not in the archive gets an empty reply, so nothing ever goes online.
 */
public class ViewerActivity extends Activity {
    static final String EXTRA_ID = "id";
    private static final String COMPAT_MAIN = "https://page.pagekeep.invalid/";
    private static final int ID_MARGINS = 0x7f0a1001;

    private final Handler main = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private JSONObject entry;
    private File file;
    private PageView web;
    private TextView title, subtitle, findCount;
    private LinearLayout findBar;
    private EditText findInput;

    private boolean compat, triedAutoCompat, dark;
    private volatile Mhtml.Archive archive;   // compatibility mode only
    private volatile String compatMainUrl = "";
    private int loadToken;

    @Override protected void onCreate(Bundle saved) {
        prefs = getSharedPreferences("viewer", MODE_PRIVATE);
        dark = prefs.getBoolean("dark", false);
        // The theme decides prefers-color-scheme for the page: light unless dark mode is chosen,
        // so pages look the way they were saved.
        setTheme(dark ? R.style.ViewerDark : R.style.ViewerLight);
        super.onCreate(saved);
        getWindow().setStatusBarColor(Color.parseColor(Ui.BRAND));

        entry = Library.get(this, getIntent().getStringExtra(EXTRA_ID));
        if (entry == null) { Actions.toast(this, "That page is no longer in your library."); finish(); return; }
        file = Library.file(this, entry);
        if (!file.exists()) { Actions.toast(this, "The saved file is missing."); finish(); return; }

        buildUi();
        configureWebView();
        compat = entry.optString("kind").equals("mhtml") && prefs.getBoolean("compat_" + entry.optString("id"), false);
        load();
    }

    // ------------------------------------------------------------------ UI

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setFitsSystemWindows(true);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setBackgroundColor(Color.parseColor(Ui.BRAND));
        bar.setPadding(Ui.dp(this, 4), 0, Ui.dp(this, 4), 0);
        bar.addView(Ui.icon(this, R.drawable.ic_back, "Back", new View.OnClickListener() {
            @Override public void onClick(View v) { finish(); }
        }));
        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 6), 0);
        title = Ui.text(this, entry.optString("title"), 16, Color.WHITE);
        title.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        subtitle = Ui.text(this, "", 12, Color.parseColor("#D6DEE8"));
        titles.addView(title);
        titles.addView(subtitle);
        titles.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showInfo(); }
        });
        bar.addView(titles, new LinearLayout.LayoutParams(0, Ui.dp(this, 56), 1));
        bar.addView(Ui.icon(this, R.drawable.ic_search, "Find in page", new View.OnClickListener() {
            @Override public void onClick(View v) { openFind(); }
        }));
        final ImageButton more = Ui.icon(this, R.drawable.ic_more, "More", null);
        more.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { showMenu(more); }
        });
        bar.addView(more);
        root.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 56)));

        findBar = new LinearLayout(this);
        findBar.setOrientation(LinearLayout.HORIZONTAL);
        findBar.setGravity(Gravity.CENTER_VERTICAL);
        findBar.setBackgroundColor(Color.parseColor(Ui.BRAND_DARK));
        findBar.setPadding(Ui.dp(this, 12), 0, Ui.dp(this, 4), 0);
        findBar.setVisibility(View.GONE);
        findInput = new EditText(this);
        findInput.setHint("Find in page");
        findInput.setSingleLine(true);
        findInput.setTextColor(Color.WHITE);
        findInput.setHintTextColor(Color.parseColor("#A9B6C6"));
        findInput.setBackgroundColor(Color.TRANSPARENT);
        findInput.setImeOptions(EditorInfo.IME_ACTION_SEARCH);
        findInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void onTextChanged(CharSequence s, int a, int b, int c) { }
            @Override public void afterTextChanged(Editable s) {
                if (s.length() == 0) { web.clearMatches(); findCount.setText(""); }
                else web.findAllAsync(s.toString());
            }
        });
        findInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override public boolean onEditorAction(TextView v, int id, KeyEvent ev) { web.findNext(true); return true; }
        });
        findBar.addView(findInput, new LinearLayout.LayoutParams(0, -2, 1));
        findCount = Ui.text(this, "", 13, Color.parseColor("#D6DEE8"));
        findBar.addView(findCount);
        findBar.addView(Ui.icon(this, R.drawable.ic_up, "Previous", new View.OnClickListener() {
            @Override public void onClick(View v) { web.findNext(false); }
        }));
        findBar.addView(Ui.icon(this, R.drawable.ic_down, "Next", new View.OnClickListener() {
            @Override public void onClick(View v) { web.findNext(true); }
        }));
        findBar.addView(Ui.icon(this, R.drawable.ic_close, "Close", new View.OnClickListener() {
            @Override public void onClick(View v) { closeFind(); }
        }));
        root.addView(findBar, new LinearLayout.LayoutParams(-1, Ui.dp(this, 52)));

        web = new PageView(this);
        root.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        setContentView(root);
        updateSubtitle();
    }

    private void updateSubtitle() {
        StringBuilder s = new StringBuilder("Offline");
        if (!entry.optString("site").isEmpty()) s.append(" · ").append(entry.optString("site"));
        s.append(" · saved ").append(Pages.formatDate(entry.optLong("savedAt")));
        if (compat) s.append(" · compatibility mode");
        subtitle.setText(s);
    }

    private void openFind() {
        findBar.setVisibility(View.VISIBLE);
        findInput.requestFocus();
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).showSoftInput(findInput, 0);
    }

    private void closeFind() {
        findBar.setVisibility(View.GONE);
        web.clearMatches();
        findInput.setText("");
        ((InputMethodManager) getSystemService(INPUT_METHOD_SERVICE)).hideSoftInputFromWindow(findInput.getWindowToken(), 0);
    }

    @Override public void onBackPressed() {
        if (findBar.getVisibility() == View.VISIBLE) closeFind();
        else super.onBackPressed();
    }

    private void showMenu(View anchor) {
        PopupMenu pm = new PopupMenu(this, anchor);
        Menu m = pm.getMenu();
        boolean hasUrl = !entry.optString("url").isEmpty();
        if (hasUrl) m.add(0, 1, 1, "Open original online");
        if (hasUrl) m.add(0, 2, 2, "Save live version again");
        m.add(0, 3, 3, "Share file");
        if (hasUrl) m.add(0, 4, 4, "Share link");
        m.add(0, 5, 5, "Dark mode").setCheckable(true).setChecked(dark);
        if (entry.optString("kind").equals("mhtml")) m.add(0, 6, 6, "Compatibility mode").setCheckable(true).setChecked(compat);
        m.add(0, 7, 7, "Page info");
        pm.setOnMenuItemClickListener(new PopupMenu.OnMenuItemClickListener() {
            @Override public boolean onMenuItemClick(MenuItem item) {
                switch (item.getItemId()) {
                    case 1: Actions.openOriginal(ViewerActivity.this, entry); break;
                    case 2: Actions.resave(ViewerActivity.this, entry); break;
                    case 3: Actions.shareFile(ViewerActivity.this, entry); break;
                    case 4: Actions.shareLink(ViewerActivity.this, entry); break;
                    case 5:
                        prefs.edit().putBoolean("dark", !dark).apply();
                        recreate();
                        break;
                    case 6:
                        compat = !compat;
                        prefs.edit().putBoolean("compat_" + entry.optString("id"), compat).apply();
                        load();
                        break;
                    case 7: showInfo(); break;
                }
                return true;
            }
        });
        pm.show();
    }

    private void showInfo() {
        StringBuilder s = new StringBuilder();
        s.append(entry.optString("title")).append("\n\n");
        if (!entry.optString("url").isEmpty()) s.append("Original: ").append(entry.optString("url")).append("\n");
        s.append("Saved to Pagekeep: ").append(Pages.formatDate(entry.optLong("savedAt"))).append("\n");
        if (!entry.optString("pageDate").isEmpty()) s.append("Snapshot date: ").append(entry.optString("pageDate")).append("\n");
        s.append("Size: ").append(Ui.size(entry.optLong("size"))).append("\n");
        s.append("Format: ").append(entry.optString("kind").equals("html") ? "single-file HTML" : "MHTML web archive").append("\n");
        s.append("Shown with: ").append(compat ? "compatibility mode (Pagekeep's own reader)" : "Chrome's page engine").append("\n\n");
        s.append("Viewing is offline: nothing on this page can reach the internet, and its scripts don't run.");
        new AlertDialog.Builder(this).setTitle("Page info").setMessage(s).setPositiveButton("OK", null).show();
    }

    // ------------------------------------------------------------------ WebView

    private void configureWebView() {
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(false);
        s.setDomStorageEnabled(false);
        s.setAllowFileAccess(true);              // needed to open our own saved file
        s.setAllowContentAccess(false);
        s.setAllowFileAccessFromFileURLs(false);
        s.setAllowUniversalAccessFromFileURLs(false);
        s.setGeolocationEnabled(false);
        s.setSaveFormData(false);
        s.setMediaPlaybackRequiresUserGesture(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setSupportZoom(true);
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        if (Build.VERSION.SDK_INT >= 26) s.setSafeBrowsingEnabled(false); // would look up the page's URL online
        applyDark(s);

        web.setFindListener(new WebView.FindListener() {
            @Override public void onFindResultReceived(int active, int count, boolean done) {
                if (!done) return;
                findCount.setText(count == 0 ? "No matches" : (active + 1) + "/" + count);
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return intercept(r.getUrl().toString());
            }

            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (!r.isForMainFrame()) return false; // frames inside the saved page
                return onLink(v, r.getUrl(), r.hasGesture());
            }

            @Override public void onPageFinished(WebView v, String url) {
                if (url != null && !url.startsWith("about:")) afterLoad(loadToken);
            }

            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError err) {
                if (r.isForMainFrame() && !compat) autoCompat();
            }
        });
    }

    private void applyDark(WebSettings s) {
        // Algorithmic darkening: setAlgorithmicDarkeningAllowed on Android 13+, setForceDark on 10-12.
        try {
            if (Build.VERSION.SDK_INT >= 33) {
                WebSettings.class.getMethod("setAlgorithmicDarkeningAllowed", boolean.class).invoke(s, dark);
            } else if (Build.VERSION.SDK_INT >= 29) {
                WebSettings.class.getMethod("setForceDark", int.class).invoke(s, dark ? 2 : 0);
            }
        } catch (Exception ignored) { }
        web.setBackgroundColor(dark ? Color.parseColor("#121212") : Color.WHITE);
    }

    private void load() {
        final int token = ++loadToken;
        updateSubtitle();
        web.stopLoading();
        if (!compat) {
            archive = null;
            web.getSettings().setBlockNetworkLoads(true);
            web.loadUrl(Uri.fromFile(file).toString());
            return;
        }
        web.getSettings().setBlockNetworkLoads(false); // every request is answered by intercept() instead
        web.loadUrl("about:blank");
        new Thread(new Runnable() { @Override public void run() {
            try {
                final Mhtml.Archive a = Mhtml.parse(Pages.readAll(file));
                main.post(new Runnable() { @Override public void run() {
                    if (token != loadToken) return;
                    if (a.main == null) { Actions.toast(ViewerActivity.this, "This file has no page in it."); return; }
                    String loc = a.main.location;
                    compatMainUrl = loc.startsWith("http://") || loc.startsWith("https://") ? loc : COMPAT_MAIN;
                    archive = a;
                    web.loadUrl(compatMainUrl);
                }});
            } catch (final Throwable t) {
                main.post(new Runnable() { @Override public void run() {
                    Actions.toast(ViewerActivity.this, "Couldn't read this file: " + t.getMessage());
                }});
            }
        }}).start();
    }

    private static final Map<String, String> NO_STORE = Collections.singletonMap("Cache-Control", "no-store");

    /** Called on a background thread for every request the page makes. */
    private WebResourceResponse intercept(String url) {
        Mhtml.Archive a = archive;
        if (a == null) {
            // Normal mode: the file itself (and Chrome's in-archive resources) load; network loads are blocked by
            // setBlockNetworkLoads. Other local files are refused.
            if (url.startsWith("file:") && !file.getPath().equals(Uri.parse(url).getPath())) return empty();
            return null;
        }
        if (url.startsWith("about:") || url.startsWith("data:") || url.startsWith("blob:")) return null;
        Mhtml.Part p = url.equals(compatMainUrl) || url.startsWith(compatMainUrl + "#") ? a.main : a.find(url);
        if (p == null) return empty(); // not in the archive: never fetched from the internet
        String type = p.type.isEmpty() ? "application/octet-stream" : p.type;
        Map<String, String> headers = new HashMap<>(NO_STORE);
        return new WebResourceResponse(type, Mhtml.servableCharset(p), 200, "OK", headers,
                new ByteArrayInputStream(Mhtml.servable(p)));
    }

    private static WebResourceResponse empty() {
        return new WebResourceResponse("text/plain", "utf-8", 404, "Not saved", NO_STORE, new ByteArrayInputStream(new byte[0]));
    }

    private static String noFragment(String u) {
        if (u == null) return "";
        int h = u.indexOf('#');
        return h < 0 ? u : u.substring(0, h);
    }

    private boolean onLink(WebView v, Uri uri, boolean gesture) {
        String url = uri.toString(), base = noFragment(url), frag = uri.getFragment();
        String current = noFragment(v.getUrl());
        if (frag != null) {
            // "#section" links: in a saved page they point at the original URL, which is this document.
            if (base.equals(current)) return false;
            if (base.equals(noFragment(entry.optString("url")))) {
                v.loadUrl(current + "#" + frag);
                return true;
            }
        }
        if (url.startsWith("about:")) return true;
        if (gesture) Actions.confirmLink(this, url); // redirects/meta-refresh without a tap are just dropped
        return true;
    }

    private void afterLoad(final int token) {
        main.postDelayed(new Runnable() { @Override public void run() {
            if (token != loadToken || isFinishing()) return;
            if (!compat && entry.optString("kind").equals("mhtml")) {
                // Chrome's loader shows nothing (or the file as text) for MHTML it can't read: switch over.
                String t = web.getTitle() == null ? "" : web.getTitle();
                if (web.getContentHeight() == 0 || t.endsWith(".mhtml") || t.startsWith("file:")) { autoCompat(); return; }
            }
            makeThumb();
        }}, 900);
    }

    private void autoCompat() {
        if (triedAutoCompat || compat || !entry.optString("kind").equals("mhtml")) return;
        triedAutoCompat = true;
        compat = true;
        Actions.toast(this, "Opened in compatibility mode");
        load();
    }

    private void makeThumb() {
        final String id = entry.optString("id");
        if (Library.thumb(this, id).exists() || web.getWidth() == 0 || web.getHeight() == 0 || web.getScrollY() != 0 || dark) return;
        try {
            int w = web.getWidth(), h = Math.min(web.getHeight(), Math.round(w * 0.75f));
            final Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.RGB_565);
            Canvas c = new Canvas(b);
            c.drawColor(Color.WHITE);
            web.draw(c);
            final Context app = getApplicationContext();
            new Thread(new Runnable() { @Override public void run() { Pages.saveThumb(app, id, b); } }).start();
        } catch (Throwable ignored) { }
    }

    @Override protected void onDestroy() {
        if (web != null) {
            web.stopLoading();
            web.destroy();
        }
        super.onDestroy();
    }

    // ------------------------------------------------------------------ "Save to Margins" in the selection menu

    /** WebView whose text-selection menu gets a "Margins" item that sends the passage along with this page's link. */
    private final class PageView extends WebView {
        PageView(Context c) { super(c); }

        @Override public ActionMode startActionMode(ActionMode.Callback cb, int type) {
            if (!Actions.marginsInstalled(getContext())) return super.startActionMode(cb, type);
            return super.startActionMode(new MarginsCallback(cb), type);
        }

        @Override public ActionMode startActionMode(ActionMode.Callback cb) {
            if (!Actions.marginsInstalled(getContext())) return super.startActionMode(cb);
            return super.startActionMode(new MarginsCallback(cb));
        }
    }

    private final class MarginsCallback extends ActionMode.Callback2 {
        private final ActionMode.Callback inner;
        private Menu menu;

        MarginsCallback(ActionMode.Callback inner) { this.inner = inner; }

        private void adjust(Menu m) {
            menu = m;
            // Margins' own "Margins" entry only receives the text; ours also sends the page title and link.
            for (int i = m.size() - 1; i >= 0; i--) {
                MenuItem it = m.getItem(i);
                if (it.getIntent() != null && it.getIntent().getComponent() != null
                        && Actions.MARGINS.equals(it.getIntent().getComponent().getPackageName())) m.removeItem(it.getItemId());
            }
            if (m.findItem(ID_MARGINS) == null) {
                m.add(Menu.NONE, ID_MARGINS, 2, "Margins").setShowAsAction(MenuItem.SHOW_AS_ACTION_IF_ROOM);
            }
        }

        @Override public boolean onCreateActionMode(ActionMode mode, Menu m) {
            boolean r = inner.onCreateActionMode(mode, m);
            adjust(m);
            return r;
        }

        @Override public boolean onPrepareActionMode(ActionMode mode, Menu m) {
            boolean r = inner.onPrepareActionMode(mode, m);
            adjust(m);
            return true;
        }

        @Override public boolean onActionItemClicked(ActionMode mode, MenuItem item) {
            if (item.getItemId() != ID_MARGINS) return inner.onActionItemClicked(mode, item);
            MenuItem copy = findCopy(menu);
            if (copy == null) { Actions.toast(ViewerActivity.this, "Couldn't read the selection."); return true; }
            final ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            final ClipData previous = cm.getPrimaryClip();
            inner.onActionItemClicked(mode, copy); // WebView copies the selection; we read it back below
            main.postDelayed(new Runnable() { @Override public void run() {
                ClipData clip = cm.getPrimaryClip();
                CharSequence text = clip != null && clip.getItemCount() > 0 ? clip.getItemAt(0).coerceToText(ViewerActivity.this) : null;
                if (previous != null) cm.setPrimaryClip(previous); // leave the clipboard as it was
                if (TextUtils.isEmpty(text)) { Actions.toast(ViewerActivity.this, "Couldn't read the selection."); return; }
                Actions.sendToMargins(ViewerActivity.this, text.toString(), entry);
            }}, 250);
            mode.finish();
            return true;
        }

        @Override public void onDestroyActionMode(ActionMode mode) { inner.onDestroyActionMode(mode); }

        @Override public void onGetContentRect(ActionMode mode, View view, Rect out) {
            if (inner instanceof ActionMode.Callback2) ((ActionMode.Callback2) inner).onGetContentRect(mode, view, out);
            else super.onGetContentRect(mode, view, out);
        }
    }

    private MenuItem findCopy(Menu m) {
        if (m == null) return null;
        MenuItem byId = m.findItem(android.R.id.copy);
        if (byId != null) return byId;
        String copy = getString(android.R.string.copy);
        for (int i = 0; i < m.size(); i++) {
            MenuItem it = m.getItem(i);
            if (it.getTitle() != null && it.getTitle().toString().equalsIgnoreCase(copy)) return it;
        }
        // WebView names its own ids "...copy"; look them up by resource name as a last resort.
        for (int i = 0; i < m.size(); i++) {
            MenuItem it = m.getItem(i);
            try {
                String name = getResources().getResourceEntryName(it.getItemId());
                if (name != null && name.toLowerCase(java.util.Locale.ROOT).endsWith("copy")) return it;
            } catch (Exception ignored) { }
        }
        return null;
    }
}
