# Namaz Tracker

A free, offline Android app for tracking daily prayers, qaza (missed prayers) and a short daily workout.

**Download:** [abrarkhan009.github.io/namaz-tracker](https://abrarkhan009.github.io/namaz-tracker/) · direct APK: [NamazTracker.apk](https://abrarkhan009.github.io/namaz-tracker/download/NamazTracker.apk)

## Features

- **Today:** mark Fajr, Dhuhr, Asr, Maghrib, Isha and Witr as prayed or missed, with live prayer times and a countdown before a prayer becomes qaza.
- **Qaza:** every missed prayer is added to a list; older missed prayers can be entered in Settings.
- **History:** monthly calendar of prayed and missed prayers with simple stats.
- **Exercise:** a short home workout with sets, reps, a 30-minute timer and a 14-day overview.
- **Prayer times on the device:** Hanafi (Karachi method) by default, Shafi / MWL optional, for cities in Germany and Pakistan. Phones set to Pakistan time start with Karachi.
- **Private:** all data stays on the phone. Settings → Backup copies it as text.
- **Self-updating:** the app checks for updates when opened and offers them in a dialog.

## How it works

| Part | Location |
| --- | --- |
| App UI and logic (HTML/CSS/JS) | `www/index.html` |
| Android shell (WebView + updater) | `android/app/src/main/java/app/namaztracker/share/MainActivity.java` |
| Website, APK and update files (GitHub Pages) | `docs/` |
| Release helper | `scripts/publish.py` |

The Android app is a small native WebView shell. It loads the UI with `loadDataWithBaseURL` on a fixed origin, so saved data survives every update.

On each launch, and when the app returns to the foreground (at most every 5 minutes), it reads `docs/version.json`:

- **Newer APK** (`apkVersionCode`): shows *Update available* with **Download update** / **Later**.
- **Newer content** (`contentVersion`): downloads `docs/app/index.html`, checks its size, SHA-256 and version marker, then shows *Update available* with **Update now** / **Later**.

**Later** hides the dialog until the app is opened again. Content-only changes update without installing a new APK.

## Building

Requirements: Node.js 22, JDK 21, Android SDK (platform 35).

```bash
npm ci
npx cap sync android
cd android && ./gradlew assembleRelease
```

Release builds are signed with a private key that is **not** part of this repository (`keystore/` is git-ignored). Without it, Gradle produces an unsigned APK.

## Releasing

1. Raise `<meta name="content-version">` in `www/index.html` for UI changes; raise `versionCode` / `versionName` in `android/app/build.gradle` for native changes.
2. Build and sign the APK (native changes only).
3. `python3 scripts/publish.py "What's new" [--apk android/app/build/outputs/apk/release/app-release.apk]`
4. Commit and push. GitHub Pages serves `docs/`.

## License

Personal project. Fonts: Figtree and Amiri (SIL Open Font License).
