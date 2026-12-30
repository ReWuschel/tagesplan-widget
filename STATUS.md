# Status

Live: https://bekloppt.rewuschel.de (download page) and GitHub releases (APK + version.json, used by the in-app updater).
Current: v1.8.1 (2026-12-30).

- Release: bump versionCode/versionName, `./gradlew assembleRelease`, commit, `NOTES="..." site/deploy.sh`
  (pushes master + tag, creates the GitHub release, uploads the page). Needs the `vps` ssh alias.
- Signing key: ~/.android/debug.keystore on the build machine (cert SHA-256 575fe685…c9c4). Back it up.
  Release signing is pinned to that path in app/build.gradle.kts: newer SDK tools made a second, wrong
  debug key in ~/.config/.android (2026-12-14). Check the cert with apksigner before each release.
- Known: APK responses on the page carry Content-Type twice (same value). Harmless.

- License: proprietary, source visible (LICENSE, since 2026-12-30). Keep the repo public: both updaters load from it.
- Plans for new features are not kept in this public repo.

## v1.1 (2026-11-30)
- Portal look (Nunito, yellow bands, striped rows, dark footer), no clinic logo or name.
- Exact alarm at each appointment start/end re-renders the widget; list scrolls to the current row.
- Cache keeps several days; notification on a new or changed day (not on first load).
- Hide entry types in the app (Termine ausblenden). Disclaimer in app footer and on the page.

## v1.2 (2026-11-30)
- Optional reminder 5/10/15/20/30 min before each visible appointment (default off).
- Update check against version.json on the page, at most every 6 h and on app open.
- Download page: Samsung Auto Blocker section.

## v1.3 (2026-11-30) bug hunt fixes
- Logout cancels work and alarms and clears per-account settings; empty plan page clears today;
  diff ignores hidden types; midnight tick; reminder re-arm on time change; login survives rotation;
  offline status; EncryptedSharedPreferences built once; refresh runs serialized.

## v1.4 (2026-12-01) plan change notifications
- Diff on the merged cache (fully cancelled days notify); heads-up channel `plan-change`.

## v1.5 (2026-12-02) security, change details, self-update
- Background refresh stops when the portal rejects the stored password (BadCredentials): password
  forgotten, periodic work cancelled, widget asks to log in again. Before, it retried every 30 min.
- Notifications are VISIBILITY_PRIVATE with a neutral public version (no appointment titles on the lock screen).
- Change notifications name each appointment: Entfällt / Neu / Verschoben / Geändert (Changes.kt).
- Self-update from GitHub releases via PackageInstaller (REQUEST_INSTALL_PACKAGES, InstallReceiver).
  The installer checks the signature; the app also checks package name and versionCode before committing.
- Release build (not debuggable), same signing key as before. Page fonts self-hosted, real name removed.

## iPhone script 1.0 (2026-12-08)
- `ios/Tagesplan.js` for the Scriptable app; page section "iPhone" with copy button, script also at /Tagesplan.js.
- Bug hunt round 2 (2026-12-08): user switch after rejected password, start-minute day switch,
  notification failures isolated, reminder ids, relative redirects, lock screen texts, login time budget
  (20 s in widgets), fallback to system redirects if `onRedirect = () => null` fails on the phone
  (remembered as `state.redirects`). Page: iPhone steps layout fixed, main button points iPhones to #iphone.
- Tested only under Node (`ios/test/`, fake portal + one live login). Not yet run on a real iPhone:
  first tester should confirm login (manual redirects via `onRedirect = () => null`), widget layout, notifications.
- Self-update reads `ios/version.json` on GitHub master. Release: bump VERSION in both, push master, `PAGE_ONLY=1 site/deploy.sh`.


## v1.6 (2026-12-14) journal ("Für dich", Android only)
- Daily check-in (0..10 scales, day note, fill in past days), notes for appointment types (on plan rows and
  in reminders), history curves with per-day view, plan archive from this version on, crisis plan with
  call buttons and launcher shortcut, optional app lock with the device credential.
- Encrypted on the device only (Vault.kt, Keystore AES-GCM). No backup or export yet.

## v1.7 (2026-12-15) tabs, goals, backup
- Bottom tabs (Plan, Tagebuch, Notizen, Ziele, Mehr), crisis chip in the top bar, settings in Mehr.
- Goals with 0..10 self-rating per day and a curve. Password backup file (PBKDF2 600k + AES-GCM) via
  the system picker; restore merges. With the lock on, export/restore/lock-off/delete need the PIN.
- Debug builds are signed with the pinned release key too, so test builds install over releases.

## v1.8 (2026-12-30) stay and reflection questions (Android only)
- Clinic stay in Mehr: arrival, departure (5 weeks by default), "+2 weeks" button. Stored in the journal, part of the backup.
- Reflection questions in Ziele, in rounds: every 2 weeks (default), weekly, only at the end, or off; the last
  round is 7 days before departure. Four questions before the last round, all eight in it. Notification around 18:00.
- "Erster Schritt" can be turned into a goal.
- Tested in the emulator: rounds and notification with a shifted clock, rotation, update from 1.7 with a goal.

## v1.8.1 (2026-12-30)
- Logout no longer turns off the app lock (it cleared the whole settings file). The last-backup date survives too.

## iPhone script 1.1 (2026-12-29)
- Tall portrait widget used the row limit of the large one (7 rows, half the widget empty); it now uses its own height.
- Time column widened (40 to 46 pt): 08:00 and 09:00 were cut off on a real iPhone.
- Seen on a real iPhone: login, plan fetch and widget work with 1.0. Layout of 1.1 not yet confirmed there.
