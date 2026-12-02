# Tagesplan

Android home screen widget that shows today's therapy plan from the
"Mein Bereich" patient portal (meinbereich.dbkg.de).

- Each user logs in once in the app with their own portal email/username and password.
  Credentials stay on the phone in EncryptedSharedPreferences. Nothing is in the APK.
- The widget refreshes every 30 minutes (WorkManager) and on tap of the refresh icon.
  The running or next appointment is highlighted; finished ones are dimmed.
- Plan changes raise a notification that names each change ("Entfällt: 09:00–10:30 Therap. Gruppe").
  On the lock screen only a neutral line shows.
- Updates come from this repo's GitHub releases (`version.json` + `Tagesplan.apk`). With
  "install unknown apps" allowed for Tagesplan, the app downloads the APK and hands it to the
  system installer: one tap the first time, silent afterwards on Android 12+.

Unofficial private project, not affiliated with the clinic or the portal operator.

## How the portal works

Laravel + Inertia. `GET /` sets `XSRF-TOKEN` and gives the Inertia version in `data-page`.
Login is `POST /` with JSON `{username, password}` and headers `X-Inertia`, `X-Inertia-Version`,
`X-XSRF-TOKEN`. `GET /mein-therapieplan` with the same headers returns JSON;
`props.entries` maps `dd.MM.yyyy` to appointment lists (`startTime`, `endTime`,
`bezeichnung`, `ort`, `behandlerNachname`, `behandlerGeschlecht`, `terminBeschreibung`).
The portal only returns the current day.

## Build and release

    JAVA_HOME=<jdk17> ./gradlew testDebugUnitTest assembleRelease
    NOTES="..." site/deploy.sh   # after bumping versionCode/versionName

Release APKs are signed with the build machine's `~/.android/debug.keystore` (same key as the
first installs). Losing that key means users must uninstall once; keep a backup.

`LiveLoginTest` runs against the real portal only if `~/.config/planwidget.env`
(`DBKG_EMAIL=`, `DBKG_PASS=`) exists. Never commit that file.
