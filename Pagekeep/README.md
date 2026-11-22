# Pagekeep

Opens saved web pages (`.mhtml`, `.mht`, single-file `.html`) exactly as they looked online, fully offline.
Offline, no account. Everything stays on your phone.

## Getting pages in
* **Share → Pagekeep** from any browser (shows as "Save offline"). Browsers only share the link, so Pagekeep loads
  the page itself, scrolls through it so lazy images load, and saves it as MHTML with WebView's own archive writer
  (the format Chrome uses). The page is visible while this happens: tap it (e.g. to close a cookie banner) and the
  automatic save waits for you to tap **Save**. **Desktop site** reloads it with a desktop browser identity first.
  Pagekeep doesn't use your browser's sign-ins, so pages are saved as a signed-out visitor sees them.
* **Open with → Pagekeep** on an `.mhtml` / `.mht` / `.html` file (Files, Downloads, mail, chat), or share the file to it.
* In the app: **Add page → Open a saved file** (pick several at once), or paste a link to save.
* The same file twice isn't duplicated; it just opens the copy already saved.

Making `.mhtml` files elsewhere:
* **Chrome on Android**: ⋮ → ↓ (download). The page lands in Downloads as `.mhtml`.
* **Chrome / Edge on a computer**: Ctrl+S → "Webpage, Single File (.mhtml)".
* **Firefox**: no MHTML; the SingleFile add-on saves one self-contained `.html`, which Pagekeep also opens.

## Viewing
* Rendered by Chrome's own MHTML loader (Android WebView), so a page looks the way Chrome shows a saved page.
* **Strictly offline**: network loads are blocked and page scripts don't run (the snapshot already holds the
  finished page). Videos aren't stored, and moving parts stay as they were captured.
* **Compatibility mode**: if WebView can't read a file (some tools write MHTML it's strict about), Pagekeep switches
  automatically to its own reader (`Mhtml.java`), which answers every request from the archive and gives anything
  not in it an empty reply. It can also be turned on per page from ⋮.
* Links ask before leaving the app: open in browser, or **save offline**. `#section` links jump within the page.
* Pinch zoom, **find in page**, **dark mode** (off by default, since it changes how the page looks), page info.
* Select text → **Margins** sends the passage to the Margins app along with this page's title and original link
  (shown only when Margins is installed; the clipboard is restored afterwards).

## Library
Newest / oldest / title / by site / largest, search, thumbnails, and per page: open, open original online, save the
live version again (keeps the old copy), share the file, share the link, rename, delete.

## Building
`./build.sh` builds `Pagekeep.apk` without Gradle (aapt2 → javac → dx → zipalign → apksigner), same toolchain as
Margins. Needs Ubuntu's `aapt apksigner zipalign dalvik-exchange` packages and an `android.jar` (API 34) at
`$ANDROID_JAR` (default `/tmp/ap/android-34/android.jar`). Without it, the script links resources against Ubuntu's
`android-sdk-platform-23` and compiles against Robolectric's Android 14 jar at `/tmp/ap/all34.jar`
(Maven Central: `org.robolectric:android-all:14-robolectric-10818077`).
`release.keystore` is the signing key: keep it, or future versions won't install over this one.

`test/run.sh [file.mhtml [dumpDir]]` runs the MHTML reader's checks on the JVM (and optionally dumps a file's parts).
