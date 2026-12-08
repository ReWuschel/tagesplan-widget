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

## iPhone (ios/)

`ios/Tagesplan.js` is the same widget as a script for the free Scriptable app (Apple allows
app installs only from the App Store). Users copy the script from the download page into
Scriptable, run it once to log in, then add a Scriptable widget and pick the script.

- Login, cookie and redirect handling mirror `PlanClient`; redirects are followed by hand so
  the session cookie set on the login redirect is kept. Credentials live in the iOS Keychain.
- Plan cache and settings: `state.json` in Scriptable's local library folder (not iCloud).
- iOS decides when widgets reload. A widget run logs in at most every 15 minutes.
  Plan-change notifications fire on such a run. Reminders are scheduled as pending notifications.
- Rows per widget follow Apple's widget size table by screen height (`widgetHeight`).
- Updates: the script reads `ios/version.json` from this repo's master branch and offers the
  update in its menu. The user confirms; the script then replaces itself with `ios/Tagesplan.js`.
  Release = bump `VERSION` in the script and `ios/version.json`, push master.
- Tests run under Node with a stand-in for the Scriptable APIs (`ios/test/shim.mjs`):
  `TZ=Europe/Berlin node --test ios/test/` (offline, fake portal), `node ios/test/live.mjs`
  (one real login with `~/.config/planwidget.env`), `node ios/test/shots.mjs out.html`
  (widget sizes with invented appointments, for screenshots).

Unofficial private project, not affiliated with the clinic or the portal operator.

## Build and release

    JAVA_HOME=<jdk17> ./gradlew testDebugUnitTest assembleRelease
    NOTES="..." site/deploy.sh   # after bumping versionCode/versionName

Release APKs are signed with the build machine's `~/.android/debug.keystore` (same key as the
first installs). Losing that key means users must uninstall once; keep a backup.

`LiveLoginTest` runs against the real portal only if `~/.config/planwidget.env`
(`DBKG_EMAIL=`, `DBKG_PASS=`) exists. Never commit that file.
