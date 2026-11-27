# Earshot: call recorder (plan, not built yet)

Records phone calls with the contacts you choose, automatically. Offline, no account; recordings stay on the phone.
Same look and Gradle-free build as ReadShelf and Margins. Target: Pixel 8 (Android 14+).

## Check this first: your Pixel may already do it
Google's own Phone app records calls on Pixels in some countries (including India): during a call, tap **Record**,
or set **Phone → Settings → Call recording → Always record selected numbers**. It records both sides clearly, but
plays an announcement to everyone on the call. If that's available to you and the announcement is fine, it beats any
third-party app. Earshot is for when it isn't available, or you want your own library, notes and search.

## How Earshot records (and its limits)
Since Android 10, ordinary apps can't record call audio. Earshot gets around this the way most sideloaded
recorders do:
* An **accessibility service** (Earshot's own, it reads nothing on screen) lets it keep the microphone during a call.
* It records from the **microphone**. **Your voice is clear. The other person is clear on speaker, and may be faint or
  silent through the earpiece.** Pixel's call noise suppression is the cause, and no app can avoid it without root.
* **This can't be confirmed until it runs on your phone.** The first build is a test build: make three test calls
  (earpiece, speaker, wired/Bluetooth headset) and tell me what each recording sounds like.
* It can't go on the Play Store (Google bans this use of accessibility), so it's installed from the APK.

## Setup on the phone (once)
1. Install the APK. Allow Phone, Contacts, Microphone, Notifications.
2. Android blocks accessibility for sideloaded apps: **Settings → Apps → Earshot → ⋮ → Allow restricted settings**.
3. **Settings → Accessibility → Earshot → On.** The app shows a checklist with a button for each step and goes
   green when everything is ready.
4. Battery: Earshot asks to be excluded from battery optimisation so Android doesn't stop it.

## Which calls
* **Only contacts you choose.** Pick contacts (or type a number) in **Record these**. Numbers are compared
  in any format (+91 98…, 098…, 98…).
* Incoming and outgoing. Recording starts when the call connects and stops when it ends; a notification shows
  "Recording call with Asha" with a **Stop** button (stops and keeps what's recorded so far) and **Discard**.
* Calls with anyone else are never touched.

## Recordings
* List, newest first: name, number, in/out, date, length. Grouped by day.
* **Search** by name, number or note. **Star** to keep. A filter for Starred.
* **Notes** on each recording.
* **Playback**: play/pause, seek bar, ±10 s, speed 1× / 1.5× / 2×, and **Boost** (raises quiet audio, useful for
  the other side's voice).
* **Share** one recording as an audio file (.m4a, AAC). **Export all** (or starred) to a folder you choose, with
  a CSV list of calls and notes.
* Delete one, or several at once.

## Not in the first version
WhatsApp/Telegram calls, auto-delete, cloud backup, transcription. Easy to add later.

## Legal
Recording a call without telling the other person is illegal in some places. Earshot doesn't announce itself.
An optional "I'm recording this call" reminder notification can be added if you want one.

## Build
`./build.sh`: aapt2 → javac → dx → zipalign → apksigner, as for Margins. Its own `release.keystore` (keep it).
Code: `CallWatcher` (an accessibility service that listens for call state and does the recording),
`Recorder` (MediaRecorder, AAC, mic source), `Store` (recordings index, JSON), `MainActivity` (WebView UI, as in Margins).

**Waiting for your go.** Tell me anything to change, or "go" to build it.
