# Pixel 7 write sitting on KernelSU Next: the app, the WebUI and the real rule file

Date: 2026-11-30, 08:22–08:35 UTC. Build: main `66829dd` (the `readState` fix and its background
rescan), module zip `4c6d95ff…`, app `7f13ce45…`, the engine repo's fictional probe
`dev.isola.probe` (`51c5639c…`). Script: [`pixel7/isola-p7-writes.sh`](pixel7/isola-p7-writes.sh).

## Authority and data
- Owner, relayed by the coordinator and checked in its transcript:
  - the plan: "按计划执行 (Recommended)";
  - the WebUI: "我自己打开 (Recommended)";
  - the backup: "留在手机上 (Recommended)".
- Standing rules: the Pixel 7 rule in AGENTS.md, including "直接用真实规则" and
  "测前备份，测完恢复".
- **The rule file is the phone's real one.** This doc records its facts only (sha, size,
  owner, mode, label, mtime), never its contents or app names. The serial isn't recorded.
- **Every write touched only `dev.isola.probe`'s rule.** "Restart apps after a change" was on,
  and ActivityManager logged force-stops for the probe only.

## Phone
Pixel 7, SDK 37, locale zh-Hans-CN.
- KernelSU Next with NeoZygisk.
- Isola Engine 0.3.1: `host root=kernelsu zygisk=neozygisk`, MediaStore off by the kill switch.
- Storage Isolation removed.
- Isola's stored grant `allow_su: true`, checked with `ksud profile get`.

## R1 and W0
- **R1:** rule file 2201 B, `root:root` 666, `u:object_r:adb_data_file:s0`, sha `79de0046…`,
  engine rules 6/1/1. The guard app was checked by state only.
- **W0:** `/data/adb/isola-p7-sitting/` was created (`root:root` 700), and the file copied into
  it with `cp -p` and its label set. The copy's sha, size, owner, mode, mtime and label match
  R1. It stays on the phone (owner: "留在手机上").

## W1: module from main
- `ksud module install` took 6 s. `customize.sh` updated the app in place (version 210) and
  the grant stayed stored.
- One reboot (35 s). Afterwards the module's `sirm.sh` matches the repo's, and the engine
  read 6/1/1.
- After `boot_completed`, adb dropped for about 15 s, then came back. The keyguard was not
  showing.
- The test APK and the probe were installed (probe uid 10343).

## R2: RootTimingTest (50 runs after 5 warm-ups)
| Call | app p50 / p95 | root p50 / p95 | before the fix (KernelSU Next sitting), app p50 / p95 |
|---|---|---|---|
| `readState` | 4.41 / 7.66 ms | 1.87 / 4.78 ms | 37.9 / 39.7 ms |
| `engine.rules` | 1.75 / 2.98 ms | 0.56 / 1.28 ms | 2.1 / 3.9 ms |
| `listDirs`, top | 2.31 / 2.85 ms | — | 5.5 / 8.1 ms |
| `listDirs`, depth 2 | 6.75 / 7.80 ms | — | 14.2 / 18.6 ms |
| `manageStorageOps`, 1 package | 1.78 / 3.79 ms | — | 4.8 / 6.5 ms |
| `manageStorageOps`, 6 packages | 2.83 / 4.60 ms | — | 7.9 / 10.0 ms |

`readState` is about 9× faster than before the fix. Every call ran a few minutes after a
reboot, so the phone was likely still busy. App-side `readState` is still 2 ms above the
root side, for NA5.

## R3: UI tests
- 61 of 62 passed in the full run. `ExportsScreensTest.aFolderTheAppSeesIsFlaggedButCanBeSaved`
  failed with "No compose hierarchies found" before its first assertion. That class then
  passed twice (6 of 6 each), so the failure is a flake.
- `ListScreenTest` and `AppPageScreenTest`, which hold the two plural tests, passed 17 of 17
  under the Chinese locale.

## R4: read-only walk
- **S1:** no banner (Storage Isolation is gone). Then "Isolated · 1" and "Apps". Cold start
  711 ms.
- **S7:** Engine "v0.3.1 · PID 1372", Host "KernelSU · NeoZygisk", Rules "1/1 loaded",
  Protections "Always on", and the three settings rows.
- **S2 for the probe:** "No storage access · API 36", "Has no storage permission.", "Not
  isolated".
- **S5 for the probe:** "Private → real · 0", "No exports yet.".
- **Search:** typing worked this time (no IME problem).

## W2: writes through the app
| Step | Result |
|---|---|
| Probe on | the snackbar appeared |
| Undo, 3 s after the tap | the file is byte-identical to R1 again: sha `79de0046…`, 2201 B, root:root 666, label kept |
| Probe on again | 2288 B, sha `1cfa17f5…`, 666 and the label kept; engine rules 7/2/2; probe rule `state=active` |
| Probe launched | `Android/data/dev.isola.probe/sdcard` is mounted over `/storage/emulated/0` (and the `/mnt/user`, `installer`, `androidwritable` views) in its mountinfo; health grep: none |
| S2 status line | "Active in 1 process", so the plural fix works live under zh-CN |
| S3: Photos quick pick | 2323 B, sha `995b5f4c…`; probe rule `templates=BUILT_IN_PHOTOS real=DCIM,Pictures`; DCIM row "Visible via Photos" |
| S4 preview | "Isola probe sees", Real and Private tags, "Hidden · 14 real folders" |

## W3: writes through the WebUI
The owner opened Modules → Isola → WebUI in KernelSU Next. Nothing drove the manager's own
UI; the taps were on the WebUI's switch for `dev.isola.probe`.

| Step | Result |
|---|---|
| Probe off | 2324 B, sha `63b10051…`, 666 and the label kept; probe rule `enabled=0 state=disabled` |
| Probe on | sha `995b5f4c…`, the same bytes the app's writer produced in W2 |

So on the real file, the WebUI's `sirm.sh commit` and the app's Kotlin writer gave identical
bytes. Engine rules 7/2/2. Only the probe was force-stopped; health grep: none.

## W4: restore
- The W0 copy was checked against R1 again.
- It went to a temp file in the same folder: `cp -p`, `chown root:root`, `chmod 666`,
  `chcon u:object_r:adb_data_file:s0`, then `mv` over the live file.
- **The live file matches R1 exactly:** sha, size, owner, mode, mtime and label. No temp file
  is left.
- The app's Reload rules then read engine `rules state=ok total=6 enabled=1 active=1`, with no
  probe rule.

## W5 and exit checks
- The test APK and the probe were uninstalled. Isola stays installed.
- Exit checks:
  - the rule file matches R1;
  - the W0 backup is kept;
  - the only Isola package is the app;
  - the grant is stored;
  - engine 6/1/1, no probe rule;
  - `modules_update` is empty.
- The guard app is enabled and running. Its pid changed only through W1's reboot.
- **Left on the phone:**
  - the W0 backup;
  - Isola's own backups: 8 in `/data/adb/storage_isolation_rule_manager/backups`, 6 of them
    from this sitting, holding copies of the real file at each step. They are root-only and
    never pulled.

## Found before this sitting
Isola's backup list showed two writes at 01:13 phone time (08:13 UTC), after the KernelSU Next
sitting had ended (it reported no writes):
- one real app's rule was switched off and back on through Isola;
- the contents came back byte for byte (sha `79de0046…`), but the mtime moved to 08:13:24 UTC.

Who did it is not known here. If "Restart apps after a change" was on, that real app was
force-stopped twice. R1 and W0 were taken after it, so this sitting is unaffected.

## Not covered
- The both-running and standby banners, which need Storage Isolation's server or a standby
  engine; they're covered by unit and UI tests, and the WebUI mock.
- The MediaStore filter, which stays off by the kill switch.
- A real app's isolation, not in scope.
- Notifications (NA4.a).
