# Namaz Tracker

A simple, offline Android app to keep track of daily prayers.

- **Today** – mark each prayer (Fajr, Dhuhr, Asr, Maghrib, Isha, Witr) as prayed or missed, with live prayer times and a countdown before a prayer becomes qaza.
- **Qaza** – every missed prayer is added to a list; tap "+1 prayed" when you make one up. Older missed prayers can be added in Settings.
- **History** – monthly calendar of prayed and missed prayers.
- **Exercise** – a short daily home workout with sets, reps and a 30-minute timer.

Prayer times are calculated on the phone, no internet needed (Hanafi / Karachi method by default, Shafi / MWL optional), for cities in Germany and Pakistan. On a phone set to Pakistan time the app starts with Karachi selected.

All data stays on the phone. Settings → Backup copies it as text.

## Download

Get the latest APK from the [Releases](../../releases) page and open it on your Android phone (allow "Install unknown apps" if asked).

## Build it yourself

Built with plain HTML/CSS/JavaScript (`www/index.html`) wrapped with [Capacitor](https://capacitorjs.com).

```bash
npm ci
npx cap sync android
cd android && ./gradlew assembleRelease
```

GitHub Actions (`.github/workflows/build-apk.yml`) builds the APK on every push and publishes a release for every `v*` tag. Signing uses the `KEYSTORE_BASE64` and `KEYSTORE_PASSWORD` repository secrets; the key itself is never committed.
