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
Pending. The sitting script is
[`na4b-packaging-2026-11-29.sh`](na4b-packaging-2026-11-29.sh). It runs on
`emulator-5556` under the shared emulator lock, once the owner approves the install
and the `/data/adb` writes.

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
