# صلاتي الأولى (Salati, kids' prayer app)

`index.html` is the whole app: the claude.ai artifact and the Android app (`android/`) are built from it.

## Build the Android app

```
powershell -ExecutionPolicy Bypass -File android\build.ps1
```

No Gradle: it uses the Android SDK's build tools (36.0.0, platform 34) and Android Studio's Java. It writes
`android\salati.apk` and `android\latest.json`, and copies both to `download\`. Every `.mp3`/`.wav` in `voice\` goes
into the app except the family's sample `my voice.*` (kept out of git too).

Install it on a new phone from https://raw.githubusercontent.com/manafbaba/kids-salah/main/download/salati.apk

The app is signed with `android\salati.keystore`. Keep a copy of it and never commit it: updates signed with another key
don't install over the old app.

## Updates (version 1.2 and newer)

The app updates itself. It reads `latest.json` from the address built into it (`-UpdateUrl`, default
`https://raw.githubusercontent.com/manafbaba/kids-salah/main/download/latest.json`, this public repository):

```
{"versionCode":3,"versionName":"1.2","url":"salati.apk"}
```

`url` is relative to `latest.json`, so `salati.apk` sits in the same folder.

- When the app is opened (at most every 6 hours) it checks; a newer version downloads in the background and installs
  when the app is closed.
- **التحقق من التحديثات** (long-press the app icon) checks and installs straight away.
- Android 12 and newer: after the app has updated itself once, later updates install with no question. Before that (and
  on older Android) Android asks to tap **Update**: on screen when the app is open, otherwise as a notification (if
  notifications are allowed) or the next time the app is opened. The first time Android also asks to allow installs
  from this app.
- Recordings and progress stay: they are kept in the app's own storage, which an update doesn't touch.
- Phones with version 1.1 or older install 1.2 by hand once; after that it is automatic.

To release an update:

1. Raise `android:versionCode` (and `versionName`) in `android\AndroidManifest.xml`.
2. Run `build.ps1`.
3. Commit `download\salati.apk` and `download\latest.json` and push. Phones find it within a few hours (GitHub may
   keep the old `latest.json` for about 5 minutes). To use another https folder instead, build with
   `build.ps1 -UpdateUrl https://<host>/<folder>/latest.json` and put both files there; apps already installed keep
   asking the old address until they get one build with the new address.
