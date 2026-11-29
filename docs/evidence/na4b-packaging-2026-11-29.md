# NA4.b: the app APK in the module zip

Date: 2026-11-29 · native plan NA4.b · All data below is fictional.
Decision: [ADR-0003](../architecture/ADR-0003-packaging.md) (proposed).
Branch: `claude/na4b-packaging-3fb4fa`, based on `088efd8`.

## Change
- `build.sh` builds `:app:assembleDebug` and adds the APK to the zip as `isola.apk`,
  stored. `--no-apk` builds `module/` alone, as in 2.x. `--apk FILE` packs an APK
  built elsewhere. Every packed APK is checked with `aapt2`:
  - its package, `versionCode` and `versionName` match `module.prop`;
  - it declares no `INTERNET`;
  - its `assets/sirm/sirm.sh`, if any, is the same file as `module/bin/sirm.sh`.

  `DIST_DIR` moves the output folder, for the tests.
- `module/bin/install-app.sh` (POSIX sh) has two commands:
  - `install` copies the APK to `/data/local/tmp`, runs `pm install -r`, and
    removes the copy;
  - `ensure` installs only when the app is missing or older than the module.

  It never uninstalls or downgrades.
- `customize.sh` runs `install` when `BOOTMODE=true`. `action.sh` runs `ensure`
  before the status.
- `android/app/build.gradle.kts` reads `versionName` (without the `v`) and
  `versionCode` from `module/module.prop`, and fails on a malformed value. It's one
  block under `plugins {}` plus the two lines in `defaultConfig`.
- `tests/packaging/run.sh`: the host tests. `scripts/check.sh` runs them and
  shellchecks the new files. When the Gradle step runs, it builds the zip with the
  APK and fails if `isola.apk` is missing from it; otherwise it runs
  `./build.sh --no-apk`.
- `.gitignore` blocks `*.jks`, `*.keystore`, `*.p12` and `keystore.properties`.

## Host results
`./scripts/check.sh` passes (OK). The packaging step:

```
packaging host tests (shell: /bin/dash)
ok   build.sh --no-apk: module/ alone, as in 2.x
ok   build.sh --apk FILE puts the APK in the zip as isola.apk
ok   build.sh refuses an APK whose version differs from module.prop
ok   build.sh refuses an APK that declares INTERNET
ok   build.sh checks the APK's bundled sirm.sh against module/bin
ok   build.sh usage errors
ok   install: pm install -r from a world-readable copy, then cleaned up
ok   install: another signing key fails with advice, never uninstalls
ok   install: a newer installed app is kept
ok   install: other failures point to the Action button
ok   install: no APK bundled exits 3
ok   install: no pm (Android not running) exits 1
ok   install: an unwritable tmp dir fails before pm
ok   ensure: installs only when missing or older
ok   install-app.sh usage errors
ok   customize.sh installs the bundled app only when Android is running
ok   action.sh is the install fallback, then prints the status
69 passed, 0 failed
```

After the AVD fix below, the step has 18 cases and 72 checks.

The tests fail when the code breaks. Each of these mutations made two checks fail,
and the code was restored afterwards:

| Mutation | Failed cases |
|---|---|
| `install-app.sh` keeps its `/data/local/tmp` copy | fresh install, incompatible key |
| `ensure` treats an equal `versionCode` as older (`-gt`) | ensure |
| `customize.sh` installs without `BOOTMODE=true` | customize |

The built APK (`aapt2 dump badging`):

```
package: name='io.github.nongfsq.isola' versionCode='201' versionName='2.1.0-rc1' ...
```

`module.prop` here says `v2.1.0-rc1` / `201`. The version wasn't changed (the bump to
3.0.0 / 300 is NA6). `aapt2 dump permissions` lists no `INTERNET`. `apksigner` shows
the debug certificate (`CN=Android Debug`). The zip is 32 MB, almost all of it the
unminified debug APK (33 515 016 bytes, stored).

## AVD results
One sitting on `emulator-5556`: AVD `isola_pixel8_api36_b`, Android 16, Magisk 31.1,
with `isola_engine` v0.2.0 and Isola v2.1.0 / 210 active. The owner approved it in
the coordinator, and the control centre gave the go. It ran in one bash process
under `emu_lock emulator-5556 600`, with no reboot. The script is
[`na4b-packaging-2026-11-29.sh`](na4b-packaging-2026-11-29.sh), run on
`dist/Isola-v2.1.0-rc1.zip` from this branch. Output (the scratch path shortened):

```
== 0 baseline
boot_completed: 1; sdk: 36
root: 31100; shell: 
active module: v2.1.0 (action.sh bin module.prop service.sh webroot)
rule file: absent
isola_engine: 17 lines of listing and hashes
data dir before: /data/adb/storage_isolation_rule_manager
== 1 module install (customize.sh installs the app)
dist/Isola-v2.1.0-rc1.zip: 1 file pushed, 0 skipped. 548.7 MB/s (33553935 bytes in 0.058s)
- Device is system-as-root
************
 Isola 
 by Nongfsq 
************
*******************
 Powered by Magisk 
*******************
- Extracting module files
- Isola: rules for Storage Isolation
! /data/adb/storage-isolation/configuration.json not found.
! Install Storage Isolation and start its server once,
! otherwise the WebUI has nothing to edit.
- Installing the Isola app
  Isola app installed (version 201).
- Open the module's WebUI from the KernelSU manager.
- Done
exit=0
app installed by customize.sh, versionCode 201: PASS
no copy left in /data/local/tmp: PASS
isola.apk kept in the module: PASS
== 2 the app starts
Status: ok
LaunchState: COLD
TotalTime: 560
process running: PASS
== 3 Action fallback after the app is gone
Success
Isola app installed (version 201).

CONFIG_EXISTS=0
app back after action.sh, versionCode 201: PASS
-- action.sh again (already current):
Isola app is installed (version 201).
== 4 install-app.sh failure under mksh (not an APK)
App install failed: 	... 12 more
Press the module's Action button to try again.
exit=1
app untouched, versionCode 201: PASS
== 5 uninstall the app, unstage the module, restore modules/storage_isolation_rule_manager
Success
-- comparisons after cleanup
app gone: PASS
nothing staged: PASS
modules/storage_isolation_rule_manager as found (names, modes, owners, labels, sha256): PASS
data dir as found: PASS
modules/isola_engine as found: PASS
rule file sha256 as found: PASS
temp dir gone: PASS
active module: v2.1.0 (action.sh bin module.prop service.sh webroot)
boot_completed: 1
WAITING: lock held until <scratch>/na4b.release exists (15 min at most)
RELEASED
script exit=0
```

Findings:
- In boot mode (`BOOTMODE=true`) the Magisk install ran `customize.sh`, and
  `pm install -r` from the `/data/local/tmp` copy worked as root under Magisk's su.
- The Action fallback (`ensure`) works on its own: it reinstalled the app after
  `pm uninstall`, and left the current one alone.
- `pm` answers a file that isn't an APK with a Java stack trace, so the last line
  (`... 12 more`) didn't say why the install failed. Fixed after the sitting:
  `install-app.sh` now prints pm's `Failure [...]` line. A host test
  (`t_install_stack_trace`, 72 checks now) covers it. That was a message-only change,
  so no second sitting was run.
- The restore put the module and data folders back exactly, and the comparisons
  after cleanup all match the baseline: the active module's files, modes, owners,
  labels and sha256; the data dir; `isola_engine`; and the rule file (absent before
  and after).
- `readlink /system/bin/sh` printed nothing under Magisk's su (the `shell:` field), so
  the run doesn't show which shell ran `install-app.sh` in step 4. `customize.sh` ran
  under Magisk's busybox, as every module installer does.

## Not covered
- KernelSU Next and the Pixel: the AVD runs Magisk. That check comes at NA6, with the
  owner's go.
- A recovery install: only the host test covers the message telling the user to
  press Action.
- The release build: R8, the owner's key, and the size after minifying (NA6).
- The app's behaviour beyond starting, the server's "Added package" lines, and
  mountinfo.
- The bundled `sirm.sh` check against a real APK: `:root` (NA2) adds
  `assets/sirm/sirm.sh`. Until NA2 merges, only the host test with a fake APK covers
  it.
