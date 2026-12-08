package com.secondthought.app;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import android.os.SystemClock;
import android.provider.Settings;
import android.text.TextUtils;
import android.view.accessibility.AccessibilityEvent;
import android.view.inputmethod.InputMethodInfo;
import android.view.inputmethod.InputMethodManager;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Watches which app comes to the front (package and activity name only, never window content).
 * When a guarded app comes to the front, it covers it with {@link ConfirmActivity}.
 *
 * "Every time it comes to the front": once you let an app through it stays allowed only while you're in it.
 * Going to the home screen or another app ends that, so coming back asks again.
 * Pop-ups, the share sheet, permission dialogs, the keyboard and the notification shade don't count as leaving.
 */
public class GuardService extends AccessibilityService {
    /** The guarded app you just let through (null when none). */
    static volatile String allowedPkg;
    /** The app the confirmation screen is currently asking about. */
    static volatile String pendingPkg;

    private static final long CACHE_MS = 60 * 1000;
    private static final String[] TRANSIENT = {
            "com.android.systemui", "android", "com.android.intentresolver",
            "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.android.packageinstaller", "com.google.android.packageinstaller",
    };

    private final Map<String, Boolean> activityCache = new HashMap<String, Boolean>();
    private Set<String> apps = new HashSet<String>();   // launcher apps + home screens
    private Set<String> imes = new HashSet<String>();
    private long appsAt;

    @Override protected void onServiceConnected() {
        super.onServiceConnected();
        refresh();
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null || e.getEventType() != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
        if (e.getPackageName() == null || e.getClassName() == null) return;
        String pkg = e.getPackageName().toString(), cls = e.getClassName().toString();

        if (pkg.equals(getPackageName())) {
            // Our own confirmation screen is not "leaving"; our stats screen is.
            if (!cls.equals(ConfirmActivity.class.getName()) && isActivity(pkg, cls)) allowedPkg = null;
            return;
        }
        if (isTransient(pkg) || !isActivity(pkg, cls)) return;   // pop-ups, dialogs, toasts, keyboards

        if (Store.enabled(this) && Store.isGuarded(this, pkg)) {
            if (pkg.equals(allowedPkg)) return;
            if (pkg.equals(pendingPkg) && ConfirmActivity.showing) return;
            // Not yet asked, or the app covered the prompt: (re)show it. singleTask keeps it to one screen.
            allowedPkg = null;
            pendingPkg = pkg;
            Intent i = new Intent(this, ConfirmActivity.class)
                    .putExtra(ConfirmActivity.EXTRA_PKG, pkg)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(i);
        } else if (isApp(pkg)) {
            allowedPkg = null;   // you went somewhere else; the next visit asks again
        }
    }

    @Override public void onInterrupt() {}

    // ------------------------------------------------------------------ helpers

    private boolean isTransient(String pkg) {
        for (String t : TRANSIENT) if (t.equals(pkg)) return true;
        if (SystemClock.elapsedRealtime() - appsAt > CACHE_MS) refresh();
        return imes.contains(pkg);
    }

    private boolean isApp(String pkg) {
        if (!apps.contains(pkg) && SystemClock.elapsedRealtime() - appsAt > 5000) refresh();
        return apps.contains(pkg);
    }

    /** True when cls is a real activity of pkg (not a dialog, pop-up or overlay window). */
    private boolean isActivity(String pkg, String cls) {
        String key = pkg + "/" + cls;
        Boolean b = activityCache.get(key);
        if (b == null) {
            try {
                getPackageManager().getActivityInfo(new ComponentName(pkg, cls), 0);
                b = true;
            } catch (PackageManager.NameNotFoundException ex) {
                b = false;
            }
            if (activityCache.size() > 500) activityCache.clear();
            activityCache.put(key, b);
        }
        return b;
    }

    private void refresh() {
        appsAt = SystemClock.elapsedRealtime();
        PackageManager pm = getPackageManager();
        Set<String> s = new HashSet<String>();
        for (String cat : new String[]{Intent.CATEGORY_LAUNCHER, Intent.CATEGORY_HOME}) {
            List<ResolveInfo> l = pm.queryIntentActivities(new Intent(Intent.ACTION_MAIN).addCategory(cat), 0);
            for (ResolveInfo r : l) s.add(r.activityInfo.packageName);
        }
        apps = s;
        Set<String> k = new HashSet<String>();
        InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
        if (imm != null) for (InputMethodInfo i : imm.getEnabledInputMethodList()) k.add(i.getPackageName());
        imes = k;
    }

    static boolean isOn(Context c) {
        String on = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (on == null) return false;
        ComponentName me = new ComponentName(c, GuardService.class);
        TextUtils.SimpleStringSplitter sp = new TextUtils.SimpleStringSplitter(':');
        sp.setString(on);
        for (String s : sp) {
            ComponentName cn = ComponentName.unflattenFromString(s);
            if (me.equals(cn)) return true;
        }
        return false;
    }
}
