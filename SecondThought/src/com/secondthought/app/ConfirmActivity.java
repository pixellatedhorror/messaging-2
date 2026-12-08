package com.secondthought.app;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Covers a guarded app the moment it opens. "Open" only works after the pause set in settings;
 * "Don't open" (or Back) goes to the home screen. Leaving this screen without choosing counts as "not opened".
 */
public class ConfirmActivity extends Activity {
    static final String EXTRA_PKG = "pkg";

    private static final int BG = 0xFF1F2A30, INK = 0xFFF6F3EE, MUTED = 0xFF9AA6AE, ACCENT = 0xFFE07A3F, LINE = 0xFF3A4850;

    private final Handler main = new Handler(Looper.getMainLooper());
    private String pkg, label;
    private boolean decided;
    private int remaining;
    private Button openBtn;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (remaining > 0) remaining--;
            updateOpen();
            if (remaining > 0) main.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        show(getIntent());
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        String p = intent.getStringExtra(EXTRA_PKG);
        if (p == null) return;
        if (p.equals(pkg)) { restartPause(); return; }   // brought back to the front: pause again
        if (!decided && pkg != null) Store.record(this, pkg, false);   // switched to another guarded app instead
        setIntent(intent);
        show(intent);
    }

    private void show(Intent intent) {
        pkg = intent.getStringExtra(EXTRA_PKG);
        if (pkg == null) { finish(); return; }
        decided = false;
        GuardService.pendingPkg = pkg;

        PackageManager pm = getPackageManager();
        Drawable icon = null;
        label = Store.savedLabel(this, pkg);
        try {
            ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
            label = String.valueOf(pm.getApplicationLabel(ai));
            icon = pm.getApplicationIcon(ai);
        } catch (PackageManager.NameNotFoundException ignored) {}
        if (label == null) label = pkg;

        int[] today = Store.today(this, pkg);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(28), dp(24), dp(28), dp(28));

        View top = new View(this);
        root.addView(top, new LinearLayout.LayoutParams(1, 0, 1f));

        if (icon != null) {
            ImageView iv = new ImageView(this);
            iv.setImageDrawable(icon);
            root.addView(iv, new LinearLayout.LayoutParams(dp(72), dp(72)));
        }

        TextView title = text("Open " + label + "?", 26, INK, true);
        title.setPadding(0, dp(20), 0, dp(10));
        root.addView(title, wrap());

        root.addView(text("Did you mean to, or is it habit?", 17, INK, false), wrap());

        String stat;
        if (today[0] == 0) stat = "First try today";
        else stat = "Today: tried " + times(today[0]) + " · let through " + today[1] + " · stopped " + (today[0] - today[1]);
        TextView st = text(stat, 14, MUTED, false);
        st.setPadding(0, dp(18), 0, 0);
        root.addView(st, wrap());

        View bottom = new View(this);
        root.addView(bottom, new LinearLayout.LayoutParams(1, 0, 1.3f));

        Button dont = button("Don't open", true);
        dont.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { dontOpen(); }
        });
        root.addView(dont, full(dp(56)));

        openBtn = button("", false);
        openBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { if (remaining == 0) open(); }
        });
        LinearLayout.LayoutParams lp = full(dp(52));
        lp.topMargin = dp(12);
        root.addView(openBtn, lp);

        setContentView(root);
        restartPause();
    }

    private void restartPause() {
        main.removeCallbacks(tick);
        remaining = Store.delay(this);
        updateOpen();
        if (remaining > 0) main.postDelayed(tick, 1000);
    }

    private void updateOpen() {
        boolean ready = remaining == 0;
        openBtn.setEnabled(ready);
        openBtn.setText(ready ? "Open " + label : "Open " + label + " in " + remaining + "s");
        openBtn.setTextColor(ready ? INK : MUTED);
        openBtn.setAlpha(ready ? 1f : 0.7f);
    }

    private void open() {
        if (decided) return;
        decided = true;
        Store.record(this, pkg, true);
        GuardService.allowedPkg = pkg;
        GuardService.pendingPkg = null;
        finish();
        overridePendingTransition(0, 0);
    }

    private void dontOpen() {
        if (decided) return;
        decided = true;
        Store.record(this, pkg, false);
        GuardService.pendingPkg = null;
        goHome();
        finish();
        overridePendingTransition(0, 0);
    }

    private void goHome() {
        Intent h = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try { startActivity(h); } catch (Exception ignored) {}
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() { dontOpen(); }

    /** True while this screen is in front; the service brings it back if the guarded app covers it. */
    static volatile boolean showing;

    @Override protected void onResume() { super.onResume(); showing = true; }

    @Override protected void onPause() { showing = false; super.onPause(); }

    /** Home or Recents instead of choosing: you didn't open it. */
    @Override protected void onUserLeaveHint() {
        super.onUserLeaveHint();
        if (decided) return;
        decided = true;
        Store.record(this, pkg, false);
        GuardService.pendingPkg = null;
        finish();
    }

    @Override protected void onDestroy() {
        main.removeCallbacks(tick);
        if (!decided && pkg != null && pkg.equals(GuardService.pendingPkg)) GuardService.pendingPkg = null;
        super.onDestroy();
    }

    // ------------------------------------------------------------------ views

    private static String times(int n) { return n == 1 ? "once" : n + " times"; }

    private TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextColor(color);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setGravity(Gravity.CENTER);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return t;
    }

    private Button button(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, primary ? 18 : 16);
        b.setTextColor(primary ? Color.WHITE : INK);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setStateListAnimator(null);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(28));
        if (primary) g.setColor(ACCENT);
        else { g.setColor(Color.TRANSPARENT); g.setStroke(dp(1), LINE); }
        b.setBackground(g);
        return b;
    }

    private LinearLayout.LayoutParams wrap() {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    private LinearLayout.LayoutParams full(int h) {
        return new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, h);
    }

    private int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}
