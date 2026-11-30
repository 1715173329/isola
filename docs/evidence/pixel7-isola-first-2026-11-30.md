# Isola's first Pixel 7 sitting: 3.0 app, P1, packaging and settings on APatch

Date: 2026-11-30, 05:36–06:06 UTC. Builds: main `a97be14` (with keep-mode) for the module
zip (sha256 `5ae434a1…353571e`), the app (`4c7c9ded…b8d82e`) and the test APK; the P1
probe, libsu flavour (`5bad0d6d…ba96e3`). Script:
[`pixel7/isola-p7-sitting.sh`](pixel7/isola-p7-sitting.sh).

## Device and authority
- **Phone:** Pixel 7, Android 17 (SDK 37), patch 2026-10-05.
- **Root:** APatch 11282 on KernelPatch 0.13.9, `su` in `u:r:magisk:s0`.
- **Zygisk:** NeoZygisk v2.4, the module id still `zygisksu`. The owner switched to it from
  Zygisk Next and removed Shamiko.
- **Engine:** Isola Engine 0.3.1, which reports `host root=apatch zygisk=neozygisk`.
- **Authority:** the standing Pixel 7 rule in AGENTS.md, and the owner's plan answers
  ("A：在 APatch 列表里开关", "A：我解锁并保持亮屏").
- **Data:** fictional only. The serial is not recorded.
- **Storage Isolation:** the engine side had backed up SI's directory and disabled its
  module. The rule file was the fictional seed. Isola never read or wrote SI's live file.
- **Screens:** the owner's own apps showed in APatch's list and in S1's "Apps" group. Those
  screens were not kept, and no names are recorded.

## Preconditions (all passed)
- The model is a Pixel 7.
- `zygisk-storage-isolation` is disabled.
- The seed is `743c3069…efba457`, root:root 600 `adb_data_file`.
- The engine is running with `rules state=ok total=4 enabled=3 active=2`.
- The probes are installed.
- The guard app is installed and enabled, recorded by state only, never touched.

The phone was locked at the start. The owner unlocked it about 11 minutes later. In the
meantime only the screen-free steps ran.

## 1. Packaging on APatch
`apd module install` of the zip took 19 s. `customize.sh` → `install-app.sh` installed the
app with `pm install -r` and printed "Isola app installed (version 210)".

- **Copy nit:** `customize.sh` says "Open the module's WebUI from the KernelSU manager",
  even on APatch.
- **Module removal:** before a reboot, the module sits as a placeholder in `modules/` and a
  staged copy in `modules_update/`. `apd module uninstall` only flags the placeholder, so the
  sitting removed both directories. The module was never mounted.

## 2. Root grant through APatch's Superuser list
- Switching Isola and the P1 probe on worked, with no SuperKey prompt. Two early taps were
  lost while the list was still scrolling.
- At cleanup both were switched off, and no row for any Isola or probe package remains in
  `package_config` (checked by matching only those names).
- The file's sha still differs from the start (`17cc3e9a…` → `ccae7c3b…`). APatch rewrote
  the file when the switches changed. The owner's rows weren't read, so the difference isn't
  known.
- The Chinese input method can't take `adb input text`, so search was skipped and the rows
  were found by scrolling.

## 3. P1 on APatch (16 cold starts, then the full run)
| Measure | Pixel 7, APatch | AVD, Magisk (P1, NA1.d) |
|---|---|---|
| Cold start to Binder: median / p90 | 346 / 371 ms | 192 / 258 ms |
| AIDL ping, median | 0.046 ms | 0.086 ms |
| `isolad status` through the service, median / p90 | 22 / 26 ms | 2.5 ms |
| `sirm.sh status` through the service, median | 386 ms | 51 ms |
| `su -c true`, median | 15.5 ms | — |

Every number meets ADR-0001's targets (cold p90 ≤ 1 s, ping ≤ 1 ms). The app reads isolad
over its socket, so the CLI's 22 ms sits off the app's read path. `sirm.sh` costs about 7×
the AVD's time, which is one more reason the app moved off the script.

## 4. App smoke on the engine backend
- **Cold start:** `am start -W` TotalTime 838, 753, 756 and 751 ms.
- **Dynamic colour:** works, in dark theme with a wallpaper-derived blue accent instead of
  the teal fallback.
- **S1:** "Isolated · 3" holds the fictional rules (the shared-UID pair, and the two
  not-installed rules as "Not installed · rule kept").
- **S2 for the probe:**
  - "All files · API 36" and "Isolated", with the live line "Active in 1 processes". It
    matches `/proc/<pid>/mountinfo`: `/storage/emulated/0` comes from
    `Android/data/dev.isola.probe/sdcard`, with the shared folders mounted over it.
  - System providers reads "Default", because 0.3.1 reports `mediastore state=on`.
- **S6/S7:**
  - engine v0.3.1 and its PID; "2/3 loaded · 1 not installed";
  - Protections "Always on";
  - the Settings group showing "Notifications are off for Isola";
  - "No backups yet."
- **Copy diagnostics (419 ms):**
  - the versions, `isolad status`, and the rule file's sha, size, owner, mode and label;
  - the health grep: none;
  - no rule content and no package names; `packages` shows counts only.
- **Reload rules:** 605 ms root-side, against about 204 ms on 5556.

## 5. Writes on the fictional file ("Restart apps after a change" on)
| Step | Result |
|---|---|
| Probe rule off | sha `016d9f31…`, the same bytes as 5556's flip; commit 12 ms; reload 605 ms; "Force stopping dev.isola.probe appid=10339 user=0" and the process gone within 1 s; forceStop 204 ms |
| Undo | The snackbar had timed out before the tap, as on 5556 |
| Probe rule back on | sha `743c3069…efba457`, the seed byte for byte; root:root 600, label kept; rules 4/3/2; the probe force-stopped again |
| Probe relaunched | isolated again (mountinfo), and S2 is live |

Only the fictional probe was stopped.

## 6. "Ask about new apps"
- **Before:** no `settings` file, so notify defaults to on, and no watcher (the module was
  never active).
- **Off:** `notify=0`.
- **On:** the Android 17 prompt "允许"Isola"向您发送通知吗？" appeared, and Allow was tapped.
  Then `notify=1`, and the watcher started from the app's `sirm.sh` copy. That watcher is
  the known NA4.a item.

## 7. Instrumented tests
- **RootTimingTest, p50 / p95 on the app side:**

  | Call | p50 / p95 |
  |---|---|
  | `readState` | 2.25 / 2.70 ms |
  | `engine.rules` | 3.6 / 5.2 ms |
  | `listDirs`, top level | 7.4 / 12.2 ms |
  | `listDirs`, depth 2 | 19.1 / 25.5 ms |
  | `manageStorageOps`, 1 package | 4.8 / 6.5 ms |
  | `manageStorageOps`, 6 packages | 11.5 / 14.2 ms |

  The phone's real storage is much larger than the AVD's, so `listDirs` misses the 5 ms read
  target. This is for NA5.
- **UI tests: 58 of 60 pass.** The two failures share one real app defect, the plural
  strings in a non-English locale:
  - `ListScreenTest.aSearchIsOneFlatListWithACount` expects "1 app".
  - `AppPageScreenTest.theStatusLineReadsEachMountCheckResult` expects "Active in 1
    process".
  - The phone's locale is Chinese, which has only the plural form "other", so Android picks
    the English "other" strings: "1 apps", and "Active in 1 processes" on the real S2.
  - The phone's font scale is 1.3, but that's not the cause.

## 8. Engine health grep
`gives up|not isolated|could not isolate|starting unisolated|timed out`: none.
- Copy diagnostics ran the grep at about 22:57 local.
- A second logcat pass found none either, but that buffer only reaches back to 23:04, so the
  coverage is short.

## Cleanup and exit checks (in the lock)
- The app, the test APK and the P1 probe are uninstalled. Both APatch switches are off.
- The rule file is the seed, root:root 600 `adb_data_file`. The rules are ok 4/3/2. The
  engine has no rule for the app.
- Isola's data dir is back to its start: only an empty `backups/`, mode 700.
  - The two backups the sitting made were removed by exact name.
  - The app's `sirm.sh` copy, `settings`, `known-apps` and `watch.pid` were removed.
  - The watcher was stopped.
- The module list matches the start. Isola's module directories are removed, and an empty
  `modules_update` dir was removed too.
- The guard app is unchanged: not running, enabled.
- `/data/local/tmp` has no Isola files.
- `boot_completed=1`. No reboot by Isola.
- APatch's `package_config` sha differs (see step 2).
- The lock was released for the engine side's restore and reboot.

## Findings
1. **Plural strings under a non-English locale** (a real defect): "1 apps", "Active in 1
   processes". Possible fixes are English plural rules for English text, a per-app locale,
   or wording without plurals. This is the owner's call.
2. `listDirs` on a real phone takes 7–19 ms at p50, and Reload rules 605 ms. Both are for
   NA5.
3. The Undo snackbar times out within seconds of tool-driven taps. That may be fine for
   people, but it's worth a look in the design.
4. `customize.sh` names the KernelSU manager even on APatch.
5. APatch rewrites `package_config` when a switch changes.

## Not checked
- Storage Isolation's backend; its live file is off limits.
- A reboot with Isola's module active.
- Macrobenchmark (NA5).
- The signed build (NA6).
- KernelSU Next.

## Addendum: Storage Isolation's server was running too
The engine side reported that Rikka's app started its own server through root at 22:49 local
time, after the unlock and with SI's Zygisk module still disabled. So for almost the whole
UI part of this sitting (from about 22:50), SI's server and the engine both ran on the
fictional rule file. Isola never read or wrote SI's live file.

| Result | Affected? |
|---|---|
| Backend detection | No. `sirm.sh status` (P1's sample: `backend=engine engine_state=running`) and the app ("Backend: Isola Engine (running)") both took the engine path. Neither looks for SI's server on that path, so neither noticed it was running. |
| "2/3 loaded", the rules line, Copy diagnostics | No. These come from `isolad status` and `isolad rules`. |
| Reload rules (605 ms) | The app reloaded the engine only. Whether SI's server also re-read the changed file isn't known. The time could include contention, so the 605 ms may not be clean. |
| S2's live line and the probe's mountinfo | **Can't be attributed.** The mount source `Android/data/dev.isola.probe/sdcard` is the same for both systems (the layout Isola stays compatible with), and the engine's per-launch log lines had rotated out of the phone's logcat. The line shows the probe was isolated, not which system did it. |
| Force-stop | No. The app ran `am force-stop` itself. ActivityManager logged it for the probe only. |
| The two rule writes, and the bytes back to the seed | No sign of it. After each write the file held exactly the expected bytes: `016d9f31…` (5556's bytes for the same flip), then the seed. |
| P1 and RootTimingTest numbers | Possibly a little higher, from the extra root process. Not measured. |

**Gap:** with the engine installed, neither `sirm.sh` nor the app warns that Storage
Isolation's own server is also running. Two isolation systems on one rule file can conflict
at app start. A fix needs a design decision; see the control centre's report.

## After the sitting: the engine side's restore (engine repo `e105275`)
The engine side's read-only checks after its restore and reboot passed:
- **Modules:** as found before the engine run. `isola_engine` and
  `storage_isolation_rule_manager` are gone.
- **Isola's data dir:** `/data/adb/storage_isolation_rule_manager` is gone. It held only the
  seed's empty `backups/`.
- **Storage Isolation:** live again, from the byte-for-byte backup of its directory.
- **The rest:** the fictional probes are removed, and the guard app is untouched.

## Follow-ups decided (owner, 2026-11-30, through the coordinator)
- **Plurals:** "英文按英文规则". The app asks for plurals through English-configured
  resources.
- **Both running:** "加警告". Both are now shown:
  - S1 and S7 warn when Storage Isolation's server runs next to the engine (`SI_SERVER_PID`);
  - engine P8's standby appears as its own state.
- **Undo snackbar:** "延长到约 10 秒".
- **`customize.sh`:** now says "your root manager".
