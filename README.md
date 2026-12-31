# Mood

Two people share how they feel. On Android the partner's mood shows in a home screen widget.

- `docs/` – the web app. iPhone users open it in Safari and add it to their home screen. The Android app contains the same files.
- `android/` – the Android app (Android 10 or newer): shows `docs/`, plus the widget, a live connection that updates it at once, and a backup check about every 15 minutes.

## How moods travel

Each mood is encrypted on the phone (AES-256-GCM) and stored in your own free Firebase Realtime Database, whose address is in `docs/config.js`. Only each person's latest mood is kept. Only someone with the pairing code can find or read it, so treat the code like a password. `database.rules.json` holds the access rules to paste into the Firebase console.

After changing `docs/config.js`, rebuild the Android app too: it contains a copy.

## iPhone hosting

`docs/` must be on an `https://` address. It contains nothing private. Any static host works, for example GitHub Pages serving the `docs` folder.

## Building the Android app

With the Android SDK and JDK 17 or newer: `cd android && gradle assembleRelease`.

`android/signing/` holds the key that signs the app. Keep it private and keep a copy: without it, updates can't be installed over the existing app.
