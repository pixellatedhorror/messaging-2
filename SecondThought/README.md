# Second Thought

A pause before habit apps. When you open an app you've chosen to guard, Second Thought covers it with
**"Open Instagram? Did you mean to, or is it habit?"** You can tap **Don't open** straight away, but **Open** only
works after a short pause. Every choice is counted.

No internet permission, no account. Everything stays on your phone.

## Setup
1. Install `SecondThought.apk` and open it.
2. Tap **Accessibility settings** → **Second Thought** (sometimes under *Downloaded apps*) → switch it on.
   * Android 13+: if the switch is greyed out ("Restricted setting"), open **App info** → ⋮ → **Allow restricted
     settings**, then try again. Android does this for every app installed outside the Play Store.
3. Tap **+ Choose apps** and switch on the apps you open out of habit.

## The confirmation screen
* Appears whenever a guarded app comes to the front: from the home screen, a notification, Recents, a link,
  anywhere.
* **Don't open** (or Back) → home screen. **Open** unlocks after the pause (default 5 s, adjustable 0–30 s in ⚙).
* It asks **every time the app comes to the front**. Once you let it through, you're not asked again while you stay
  in it (its own screens, pop-ups, the keyboard, the share sheet, permission dialogs and the notification shade don't
  count as leaving). Going home or to another app and coming back asks again.
* Pressing Home or Recents on the confirmation screen counts as **not opened**. If the screen turns off while it's
  showing, it waits for you.
* It shows today's tally for that app: tries, let through, stopped.

## Stats
* **Today / Last 7 days / All time**: tries, let through, stopped, and % stopped, overall and per app.
* **Last 14 days** chart (stopped vs let through per day); tap a day for its numbers.
* Tap an app for its own table and chart, or to stop guarding it. Its history stays, listed under
  *No longer guarded*.
* ⚙ → **Export history (CSV)**: one row per try with date, time, app, package and decision.
  **Clear history** resets the counts (it keeps your apps and settings).

## Privacy
* The Accessibility service only gets window-change events: which app and which screen class came to the front.
  It doesn't read anything on screen (`canRetrieveWindowContent="false"`).
* No `INTERNET` permission, and the stats screen's WebView blocks network loads. Data is `files/events.csv`
  (`millis,package,1|0`) plus preferences, in the app's private storage.
* `QUERY_ALL_PACKAGES` is used to list your apps in the picker and to tell real apps apart from system pop-ups.

## Limits
* Android has no way to block a launch beforehand, so the app starts and is covered a moment later. You may see it
  for a split second.
* Some phones (Xiaomi, Huawei, OPPO…) kill background services aggressively. If the pause stops appearing, set
  Second Thought's battery usage to *Unrestricted*.

## Building
`./build.sh` builds `SecondThought.apk` without Gradle (aapt2 → javac → dx → zipalign → apksigner), the same way as
Margins. Needs Ubuntu's `aapt apksigner zipalign dalvik-exchange android-sdk-platform-23` packages; it compiles
against that API 23 `android.jar` (override with `$ANDROID_JAR`) and targets API 34.
`release.keystore` is the signing key and is committed on purpose, so every build installs over the last one.
Anyone with access to this repo can sign builds as this app; keep the repo private.
