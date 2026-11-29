# NA3 combined read-only sitting (emulator-5556)

Date: 2026-11-29 · Build: main `d4ff329` (NA3.a, NA3.b and NA3.c merged) · Script:
[`na3/na3-readonly.sh`](na3/na3-readonly.sh).

The owner approved this run in the coordinator session ("合并后测一次"). Its scope:
- emulator-5556 only;
- the app and its test APK installed, then removed;
- a temporary Magisk policy row (30 min);
- read only, with no rule-file write;
- the policies table checked afterwards;
- no reboot, no module change, no real device.

The control centre ran it in one locked sitting, 22:31–22:36 UTC. It walked S1–S7 by hand
with read-only taps. It never tapped a switch, Restore, Reload, Start, Save or Create. The
New export sheet was opened and dismissed. Screens stay outside git.

## Root timings (RootTimingTest, 50 runs after 5 warm-ups)
| Call | app p50 / p95 (µs) | root p50 / p95 (µs) |
|---|---|---|
| `readState` | 709 / 1236 | 246 / 366 |
| `engine.rules` | 612 / 775 | 121 / 178 |
| `listDirs("", 1)` | 606 / 745 | 603 / 742 |
| `listDirs("", 2)` | 686 / 847 | 683 / 842 |
| `manageStorageOps`, 1 package | 692 / 782 | 689 / 779 |
| `manageStorageOps`, 6 packages | 1436 / 1708 | 1432 / 1704 |

For `listDirs` and `manageStorageOps` the test can only time the typed reply on the app
side, so both columns hold the same round trip. Every read is under the 5 ms target of
ADR-0002 Amendment 1.

The calls the walk made, timed once each:
- `mounts`: 103 ms. S2 reads the live mount state.
- `diagnostics`: 309 ms. N7 runs the logcat health grep.
- `readState`, `listDirs`, `manageStorageOps`, `backups` and `engine.rules`: 0.5–10 ms each.

`mounts` and `diagnostics` are for NA5 to look at.

## Screens
| Screen | Result |
|---|---|
| S1 list | "Isolated · 3" group (the shared-UID pair as one row, the two not-installed rules as "Not installed · rule kept"), then "Apps"; filter menu opens |
| S2 app page | header, "Has no storage permission." warning, Isolated card with "Running unisolated · restart the app", Access rows; System providers reads "Not available with Isola Engine yet" |
| S3 shared folders | quick picks (Photos selected), the real-storage tree from `listDirs`, "Always private" on Android, "Novels inside is visible" on Books |
| S4 preview | "Isola probe sees" Books (Mixed), DCIM and Pictures (Real), Documents and Download (Private); "Hidden · 10 real folders" |
| S5 exports | explainer, "Private → real · 1", the export row; the To (real) picker lists device folders, Books/Novels included (`listDirs` depth 2) |
| S6/S7 engine sheet | v0.2.0 and PID, "Magisk · built-in Zygisk", "2/3 loaded · 1 not installed", Reload rules; Protections "Always on"; "No backups yet."; Copy diagnostics |

## N7 Copy diagnostics
The report shown after "Copied" holds:
- the app and Android versions;
- the backend;
- `isolad version` and `isolad status`, which contain only counts (`app_ids`, `shared_users`);
- the rule file's sha256, size, owner, mode and label;
- the health grep with the exact pattern (none found);
- the collection time.

It holds no rule content, no package names and no package list. The app version line reads
"Isola 2.1.0 (210)", because `module.prop` is still 2.1.0 until the 3.0 bump.

## Instrumented tests
- RootTimingTest: OK.
- The other 50 tests: 49 pass and 1 fails.
  - The failure is `FoldersScreenTest.conflictsShowInlineWithFixAndOnTheirRows`, line 155:
    `removed` is null.
  - The "Fix" click in the same test registered. The likely cause is that the "Remove
    Books/Novels" row sits below the fold on a phone-sized window, so the click lands outside
    it. The test passes under Robolectric.
  - This looks like a test defect, not an app defect, but no device run has confirmed it.

## Side effects seen
- The engine's `generation` went from 39 to 40 right after the app's first `readState`, with
  the rule file's mtime unchanged. This matches isolad re-reading `packages.list` after the
  two installs (engine ADR-0005). It's a re-read, not a write.
- The 2.1 module's own `sirm.sh watch` (running since boot, notify on) rescanned after the
  installs and rewrote `known-apps`. It will rescan again after the uninstalls.
  - `new-apps` already held both test packages from the NA2 sitting, so it stayed unchanged
    and no notification was posted.
  - The app wrote nothing under `/data/adb`, and its `sirm.sh` copy was never created.

## Exit checks (in the lock, before release)
- Both packages are uninstalled. No policy row is left for the app's uid, and the policies
  table matches its state before the sitting.
- The rule file's sha is the seed, `743c3069…efba457`, with root:root 600 `adb_data_file`.
  The rules line still reads `state=ok total=4 enabled=3 active=2`.
- The backup dir matches its state at the start (empty).
- `/data/local/tmp` is clean.
- `boot_completed=1`. Modules: isola_engine and storage_isolation_rule_manager, as before.
- The engine has no rule for the app.

## Not checked
- Any write path: toggles, folder edits, exports, restore, reload or start.
- KernelSU Next, NeoZygisk and the Pixel.
- A device run of the fixed `FoldersScreenTest`.
