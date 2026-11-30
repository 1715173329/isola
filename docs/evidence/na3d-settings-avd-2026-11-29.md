# NA3.d settings on the device (emulator-5556)

Date: 2026-11-29 (00:38–00:43 UTC on 11-30) · Build: main `2a6624f`, the NA3.d merge ·
Script: [`na3/na3d-settings.sh`](na3/na3d-settings.sh).

The owner approved this run in the coordinator session ("允许"). Its scope:
- emulator-5556 only;
- the app and its test APK installed, then removed;
- a temporary Magisk policy row (30 min);
- "Ask about new apps" turned off and on, and left as found;
- the probe's rule turned off and back, with two rule writes, the bytes unchanged at the end,
  and its force-stop checked;
- the sitting's backups deleted;
- the UI tests re-run;
- the grant removed and the policies table checked afterwards;
- no reboot, no module change, no real device.

The control centre ran it in one locked sitting and drove both checks by hand.

## "Ask about new apps"
| Step | Module state |
|---|---|
| Before | no `settings` file (notify defaults to 1); watcher `sirm.sh watch` from the module's script |
| S7 on a fresh install | the switch is on, "Notifications are off for Isola" and **Settings** shown (the blocked state) |
| Off | `settings` = `notify=0`; no watcher, no `watch.pid` |
| On | Android's "Allow Isola to send you notifications?" prompt; after Allow, `notify=1`, and a watcher started (from the app's `sirm.sh` copy) |
| After cleanup | `settings` removed, because it said only `notify=1`, the default; watcher restarted from the module's script; `known-apps` back to its sha before the sitting (`61df64e5…`) after the restored watcher's first rescan; `new-apps` unchanged (`553c9297…`) |

## "Restart apps after a change"
The setting was on, the default.
- **Write 1.** The probe's switch went off. The sha went from `743c3069…` to `016d9f31…` (1610
  bytes). ActivityManager logged "Force stopping dev.isola.probe … user=0", and the probe's
  process was gone within about 0.6 s.
- **Missed Undo.** The Undo snackbar had timed out before my tap, so the tap missed and nothing
  was written.
- **Write 2.** The switch went back on, in place. The sha is `743c3069…efba457` again, the seed
  byte for byte (1609 bytes, root:root 600). The rules line is again
  `total=4 enabled=3 active=2`. The probe was force-stopped a second time.
- **Root times per write:** commit 44 ms and then 12 ms; reload about 204 ms; forceStop about
  103 ms.
- Only the changed package was stopped. Neither Isola nor any other app was stopped.
- The probe was running before the sitting and is stopped after it.

## Instrumented tests
- **UI tests:** 60 of 60 pass. FoldersScreenTest passes all 10, including the fixed
  `conflictsShowInlineWithFixAndOnTheirRows`. SettingsScreensTest passes all 8, and
  LicencesScreenTest both.
- **RootTimingTest, p50 / p95 on the app side:**

  | Call | p50 / p95 |
  |---|---|
  | `listDirs`, top level | 0.72 / 1.78 ms |
  | `listDirs`, depth 2 | 0.72 / 0.86 ms |
  | `manageStorageOps`, 1 package | 0.73 / 0.89 ms |
  | `manageStorageOps`, 6 packages | 1.54 / 1.92 ms |
  | `readState` | 1.49 / 5.91 ms |
  | `engine.rules` | 1.09 / 3.56 ms |

  The p95 of `readState` is over the 5 ms target this time; in the read-only sitting it was
  1.24 ms. The restarted watcher's scans ran at the same moment. NA5 should measure on a quiet
  device.

## Exit checks (in the lock, before release)
- Both packages are uninstalled. No policy row is left for the app's uid, and the policies
  table matches its state before the sitting.
- The rule file's sha is the seed, `743c3069…efba457`, root:root 600 `adb_data_file`.
- The 2 backups the sitting made were removed by exact name. The backup dir matches its state
  at the start (empty).
- The app's `sirm.sh` copy was created by `setNotify`/`forceStop`/`legacy` and then removed.
- `/data/local/tmp` is clean.
- The `settings` file is absent, as before.
- The watcher is running from the module's script.
- `boot_completed=1`. Modules: isola_engine and storage_isolation_rule_manager, as before.
- The engine has no rule for the app.

## Notes
- The watcher that the app's "notify on" starts runs from the app's `sirm.sh` copy. That copy
  goes away when the app's data or copy is cleaned, though the running process keeps its open
  file. After a reboot, the module's `service.sh` starts its own watcher again.
  - A follow-up could have `setNotify` start the module's script when the module is installed.
  - This is for NA4.a, which owns notifications.
- The Undo snackbar lasted under about 20 s. That's fine for a person, but scripts must tap it
  at once.

## Not checked
- "Don't allow" on the prompt. The blocked state was seen on the fresh install, before the
  prompt.
- KernelSU Next, NeoZygisk and the Pixel.
