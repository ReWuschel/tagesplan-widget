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

## App layout

Bottom tabs: Plan · Tagebuch · Notizen · Ziele · Mehr. The crisis plan is a chip in the top bar on
every tab. `LoginActivity` is the tab host (old name kept so launcher icons and shortcuts stay valid);
each tab is a `Page` built in code from the `Kit` blocks (Kit.kt). Notifications and the widget open
`LoginActivity.open(ctx, tab, extras)`.

## Journal

Works with or without portal login. Android only for now.

- Daily check-in: chosen 0..10 scales (Stimmung, Anspannung, Schlaf, Antrieb, Angst) and a note.
  Any past day can be filled in later; the entry keeps the day it is about and when it was saved.
- Notes for coming appointments: tied to an appointment title from the plan (or general).
  Open notes show on the plan rows in the app and in the reminder notification; tap a row to
  write one. Notes get marked as discussed.
- History: one curve per scale (14/30/90 days/all), tap a point to open that day: check-in,
  notes, and that day's plan from the archive.
- Plan archive: every refresh folds the plan cache into the archive, so past days stay
  (the cache only keeps today and later). Days before the first refresh with this version are not there.
- Crisis plan: safety-plan sections, call buttons for numbers found in the text, fixed emergency
  numbers. Never behind the app lock. App icon long press opens it (static shortcut).
- Storage: `files/journal.bin` and `files/archive.bin`, AES-256-GCM with a key in the Android
  Keystore (`Vault.kt`). No backup (`allowBackup=false`): uninstalling deletes it.
- Goals (tab Ziele): self-rating 0..10 per day ("how close am I"), any past day, curve per goal,
  rename keeps history, close when reached or put aside.
- Stay (tab Mehr, `Stay` in Reflection.kt): arrival and departure, 5 weeks by default, "+2 weeks" button.
- Reflection questions (tab Ziele): open questions, any of them may stay empty, earlier answers show
  below each field. During the stay they come up in rounds: every 2 weeks (default), weekly, only at
  the end, or never. The last round is always 7 days before departure and moves with it. Rounds before
  it ask the four questions that look back; the last one asks all eight. A round sends one notification
  around 18:00 and stays as a card in the tab until answered. The "first step" can be turned into a goal.
- Backup (tab Mehr): file sealed with a user password (PBKDF2-HMAC-SHA256, 600k iterations,
  AES-256-GCM; `Backup.kt`), saved and opened through the system file picker. Restore merges:
  per day / note / goal the newer save wins, goal ratings combine per day, the phone's crisis plan
  wins unless empty. The diary tab nudges when no backup exists or the last is two weeks old.
- Optional app lock: tabs Tagebuch, Notizen, Ziele and the journal screens ask for the device
  credential after 2 min in the background; FLAG_SECURE while on.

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
  The tall portrait widget (`extraLargePortrait`) counts as three medium widgets plus gaps.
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

## License

Proprietary, all rights reserved: see [LICENSE](LICENSE) (German, with an English summary).
The source is public so that anyone can check what the app does. It is not open source.

- Private individuals: free personal use of the official releases.
- Clinics and other organisations: reading and testing for evaluation is fine. Operational use,
  changes, redistribution or integration need a written agreement.
- Third-party parts keep their own licenses: [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
