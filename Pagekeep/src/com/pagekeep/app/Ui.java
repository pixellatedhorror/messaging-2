package com.pagekeep.app;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageButton;
import android.widget.TextView;

/** Small helpers for the screens built in code. */
final class Ui {
    private Ui() {}

    static final String BRAND = "#22384F", BRAND_DARK = "#1A2C3E", ACCENT = "#E0A458", PAPER = "#F5F2EC";

    static int dp(Context c, float v) { return Math.round(v * c.getResources().getDisplayMetrics().density); }

    static ImageButton icon(Context c, int res, String label, View.OnClickListener l) {
        ImageButton b = new ImageButton(c);
        b.setImageResource(res);
        b.setContentDescription(label);
        android.util.TypedValue tv = new android.util.TypedValue();
        c.getTheme().resolveAttribute(android.R.attr.selectableItemBackgroundBorderless, tv, true);
        b.setBackgroundResource(tv.resourceId);
        int s = dp(c, 48);
        b.setLayoutParams(new android.widget.LinearLayout.LayoutParams(s, s));
        if (l != null) b.setOnClickListener(l);
        return b;
    }

    static TextView text(Context c, String s, float sp, int color) {
        TextView t = new TextView(c);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    static String size(long b) {
        if (b < 1024) return b + " B";
        if (b < 1024 * 1024) return Math.round(b / 1024.0) + " KB";
        return String.format(java.util.Locale.getDefault(), "%.1f MB", b / 1048576.0);
    }

    static int color(String hex) { return Color.parseColor(hex); }
}
