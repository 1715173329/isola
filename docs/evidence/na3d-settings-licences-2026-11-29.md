# NA3.d: S7 Settings rows and S9 Licences (host evidence, 2026-11-29)

Branch `claude/na3d-settings-licences-bc3863`, cut from main `8946277`. Host only; no device
sitting. All data in tests is fictional.

## What was built

S7 already had the Protections "Always on" row from NA3.c, so it was not built again.

| Item | Where | What it does |
| --- | --- | --- |
| Settings group (G7 item 3) | `feature/settings/SettingsSection.kt`, `SettingsRows.kt` | Three rows, each a stock `Switch`, and each row toggles as a whole. While a value is still unknown its switch is disabled |
| "Ask about new apps" [F4] | `ServerViewModel.setNotify`, AIDL `setNotify` | Runs `sirm.sh notify on\|off` and reads `NOTIFY=` back from `sirm.sh status`. On Android 13+, turning it on asks for `POST_NOTIFICATIONS` first. While the setting is on and notifications are blocked, the row shows "Notifications are off for Isola" and a **Settings** button that opens the app's notification settings |
| "Show system apps" | `ListPrefs.systemApps` | This is the same preference as S1's filter-menu *System apps*: one store. S1 watches it, so a change in S7 shows on S1 at once |
| "Restart apps after a change" | `SettingsPrefs`, `AppRestarter`, `RulesController.AppliedHook`, AIDL `forceStop` | On by default, as in 2.1. After the pump saves an edit or an Undo, it force-stops the installed packages of the changed rules, user 0 only. The rules follow 2.1's `changedNames` and `stopApps` (`:core` `RestartApps`) |
| Licences row (G7 item 6) | `LicencesRow` | A text row at the end of the sheet. It closes the sheet and opens S9 |
| S9 Licences (G9) | `feature/licences/` | `TopAppBar` "Licences". Then one group per shipped Maven group (34 today), with its modules and versions and the licence name, in `bodySmall`. Each licence's full text appears once, at the end |
| Licence check | `app/build.gradle.kts` `generate<Variant>Licences`, `app/licences/notices.txt` | Reads the variant's resolved runtime classpath. BOMs are left out because they ship nothing. Any external group that has no entry in `notices.txt` fails the build and `check`. The task writes `assets/licences/`. Test-only dependencies are not on that classpath, so they never show |

### When apps are stopped (2.1 parity)

- Apps are stopped once the backend has loaded the change.
- They are also stopped when the change was only saved and the backend is Isola Engine with
  `isolad` stopped, because the engine isolates each app when it starts.
- They are never stopped after a failed write or a failed load, or while Storage
  Isolation's server is stopped.
- Restoring a backup from S7 does not stop apps. 2.1 doesn't either.
- Isola itself and the KernelSU managers are never stopped.

## Other changes

- **`FoldersScreenTest.conflictsShowInlineWithFixAndOnTheirRows`:** before each click, the
  test now calls `performScrollTo()` on **Fix** and on **Remove**. This fixes the device run
  on a phone-sized screen. The change is in the test only, and the test still passes on
  Robolectric.
- **`privateRoots`:** `ExportEditor.privateRoots` now delegates to `AccessFile.privateRoots`,
  so there is one source.
- **AIDL:** `setNotify(boolean)` and `forceStop(String[])` are appended after NA3.b's calls,
  and `VERSION` stays at 2. In the root process they run as `SettingsOps`, through the
  bundled `sirm.sh`. A name that is not a package name gets `SKIP=` and reaches no program.
- **Manifest:** adds `POST_NOTIFICATIONS`.

## Interpretations

- **Reading `NOTIFY=`.** The sheet reads it from the one `legacy()` call
  (`sirm.sh status` + `loaded`). That call now also runs on the engine backend. Two
  concurrent `loaded` runs would race on `loaded.log`, so the settings code never makes a
  second call.
- **The blocked line.** It shows only while the setting is on. Turning the setting on asks
  for the permission, and the setting turns on whatever the answer is. If the answer was no,
  the blocked line and **Settings** then show.
- **The licence text in S9.** Each group names its licence rather than repeating the full
  Apache-2.0 text 34 times. The full text appears once, under "Licence texts". libsu's POM
  names no licence. Its repository is Apache-2.0, and `notices.txt` notes this.

## Checks

- `./scripts/check.sh`: OK. JVM tests: `:core` 162, `:root` 35, `:app` 117, none failing.
- New tests:
  - `:core` `RestartAppsTest` (8): changed names, targets and when apps are stopped.
  - `:root` `RootOpsTest` (+3): `setNotify` and `forceStop` arguments and `SKIP=`.
  - `:app` `AppRestarterTest` (8), through the real `RulesController` on `FakeRoot`:
    - only the changed packages are stopped, including shared-UID members;
    - nothing is stopped when the preference is off, after a failed write, or after a
      failed load;
    - an engine-stopped save does stop apps;
    - a lost root process is not an error;
    - Undo stops apps too.
  - `:app` `SettingsScreensTest` (8), at 360 dp in light and dark:
    - every switch on, and every switch off, with each row toggling;
    - notifications blocked, with **Settings**;
    - blocked while the setting is off, which shows nothing;
    - not yet read, and busy;
    - the sheet's order, with Settings before Backups and Licences last;
    - no Licences action, so no row.
  - `:app` `LicencesScreenTest` (2): loading, and the groups followed by the text.
  - `:app` `LicencesAssetsTest` (2): the real generated assets load, and every group has its
    licence text.

## Not covered

- The app on a device:
  - the `POST_NOTIFICATIONS` prompt;
  - `sirm.sh notify on` starting the watcher from the bundled copy;
  - a real `am force-stop` and the next launch getting the new mounts.
- The server's "Added package" lines in logcat, and `/proc/<pid>/mountinfo`.
- TalkBack, and font scale 2.0.

A device sitting is proposed to the control centre and has not run.
