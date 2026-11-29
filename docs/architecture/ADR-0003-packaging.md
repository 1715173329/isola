# ADR-0003: Packaging: one module zip that carries the APK

Status: **proposed** 2026-11-29 (NA4.b), for review at merge. It carries out
ADR-0001's accepted "Packaging" and "Signing" decisions and settles the details they
left open: where the APK sits in the zip, how it gets installed, how the version is
read, and how the build is checked.
Type: packaging and release.
Tests: [`tests/packaging/`](../../tests/packaging/).
Evidence: [`docs/evidence/na4b-packaging-2026-11-29.md`](../evidence/na4b-packaging-2026-11-29.md).

## Context

ADR-0001 decided that 3.0 ships one module zip that contains the APK, that
`customize.sh` installs it with `pm install -r` and `action.sh` is the fallback, that
Gradle reads the version from `module/module.prop`, and that the owner holds the
release key. ADR-0002 adds that the APK and the zip carry the same `sirm.sh`, and that
packaging checks this.

Constraints:

- 2.1.0 is cut from `main` while the app is still being built. A host without a JDK
  or the Android SDK must still be able to build a module-only zip.
- The module scripts run under Android's `/system/bin/sh` (mksh), or under the
  manager's busybox at install time. They are POSIX sh, with no jq.
- No release keystore exists yet, and none may go into git.

## Decisions

Each: selection · why · rejected · revisit when.

### 1. The APK rides in the zip as `isola.apk`
- **Selection.** `build.sh` adds the APK at the zip root as `isola.apk`, next to
  `module.prop`. It is stored, not deflated. The manager copies it to
  `/data/adb/modules/storage_isolation_rule_manager/isola.apk` with the rest of the
  module, which is where `action.sh` finds it later. The module id stays
  `storage_isolation_rule_manager`, so 2.x updates in place.
- **Why.** It's one download and one install for the user, and the fallback always
  has the matching APK at hand. An APK is already compressed, so deflating it again
  only slows the unzip on the phone.
- **Rejected.** See Options P2 and P3.
- **Revisit when.** The zip gets too large for the managers' installers, or an app
  store ships the APK.

### 2. `install-app.sh` installs the app; it never uninstalls or downgrades
- **Selection.** One POSIX sh helper, `module/bin/install-app.sh`, does the install
  for both hooks:
  - `install <apk>`: copy the APK to `/data/local/tmp` (mode 644), run
    `pm install -r` on the copy, then remove the copy.
  - `ensure <apk> <versionCode>`: install only if the app is missing, or older than
    the module's `versionCode` (`pm list packages --show-versioncode`).
  - `customize.sh` runs `install` when `BOOTMODE` is `true` (installed from the
    manager while Android runs). From recovery it prints that the Action button
    installs the app after the reboot.
  - `action.sh` runs `ensure` first, then prints the status as before.
  - Exit codes: 0 installed or already current, 1 failed, 2 usage, 3 no APK in the
    zip. A newer installed app (`INSTALL_FAILED_VERSION_DOWNGRADE`) counts as current
    and is kept. Another signing key (`INSTALL_FAILED_UPDATE_INCOMPATIBLE`) fails with
    advice to uninstall the app and press Action.
- **Why.** The copy in `/data/local/tmp` is how `adb install` hands the installer a
  file, so the package installer reads a file it is allowed to read on every root
  manager. Uninstalling or downgrading on the user's behalf would delete the app's
  data, so the helper leaves both to the user.
- **Rejected.** See Options I2 to I5.
- **Revisit when.** A manager refuses `pm` in `customize.sh`, or Android 17+ blocks
  `pm install` from a root shell.

### 3. One version source: `module/module.prop`
- **Selection.** `android/app/build.gradle.kts` reads `module.prop` through
  `providers.fileContents` (tracked by the configuration cache).
  - `versionName` is `version` without the leading `v` (`v3.0.0` gives `3.0.0`).
  - `versionCode` is copied as is.
  - The build fails if `version` doesn't look like `v1.2.3` or `v1.2.3-rc1`, or if
    `versionCode` isn't a positive integer.
  - Every release bumps both in `module.prop` (AGENTS.md); nothing in `android/`
    holds a version.
- **Why.** The APK and the module always match, which `ensure` relies on: it compares
  the installed app against the module's `versionCode`.
- **Rejected.** A version in `gradle.properties` or a version catalog, copied into
  `module.prop` by `build.sh`. That puts the source in two places again.
- **Revisit when.** The app ships apart from the module on a different cadence.

### 4. `build.sh` builds the debug APK by default and checks every APK it packs
- **Selection.**
  - `./build.sh`: `./gradlew :app:assembleDebug`, then the zip with the APK.
  - `./build.sh --no-apk`: `module/` alone, as in 2.x, with no JDK or SDK needed.
  - `./build.sh --apk FILE`: pack an APK built elsewhere, such as the owner-signed
    release at NA6.
  - Before packing, `build.sh` checks the APK with the SDK's `aapt2`:
    - the package is `io.github.nongfsq.isola`, and `versionCode` and `versionName`
      match `module.prop`;
    - it declares no `android.permission.INTERNET` (ADR-0001's built-APK check, M2
      in `docs/quality/standard.md`);
    - when it carries `assets/sirm/sirm.sh` (`:root`, NA2), that file is
      byte-identical to `module/bin/sirm.sh` (ADR-0002 Consequences).

    Any failure stops the build before the zip is written. Without `aapt2` it warns
    and skips the first two checks.
  - `scripts/check.sh` runs `./build.sh` when the Gradle step runs, and asserts the
    zip holds `isola.apk`. Without a JDK or SDK it runs `./build.sh --no-apk`.
- **Why debug for now.** The release key doesn't exist yet (decision 5), and the
  release build's R8 rules for libsu and AIDL are checked at NA6. The debug APK is
  unminified (about 33 MB today), so the zip is large until then.
- **Rejected.** Falling back to `--no-apk` silently when Gradle fails. A release zip
  would then lack the app without anyone noticing. The fallback is an explicit flag.
- **Revisit when.** NA6: the default becomes the signed release build, and the size
  drops.

### 5. Signing: the owner holds the release key, outside git
- **Selection.**
  - No keystore, password, or signing config is committed. `.gitignore` blocks
    `*.jks`, `*.keystore`, `*.p12` and `keystore.properties`.
  - Debug builds use the Android Gradle plugin's debug key on the build machine.
  - At NA6 the owner creates the release keystore and keeps an offline backup. The
    release APK is signed either by a Gradle `signingConfig` that reads a properties
    file outside the repository, or by the owner with `apksigner`, then packed with
    `build.sh --apk`. NA6 picks one with the owner.
- **Why.** Losing the key forces every user to uninstall to update (ADR-0001), so it
  never leaves the owner's hands.
- **Consequences of the debug key.** Each Mac has its own debug key, so a debug APK
  from one machine won't update one from another, and testers move from the debug
  app to the 3.0 release app by uninstalling once. `install-app.sh` says so when
  `pm` refuses.
- **Revisit when.** The owner moves to Play App Signing or another custody model.

### 6. The package name is `io.github.nongfsq.isola`
- **Selection.** `applicationId` and the Kotlin namespace stay
  `io.github.nongfsq.isola`, the placeholder from NA1.c, now fixed.
- **Why.** It sits under the owner's GitHub namespace, and it can't change after 3.0
  ships without breaking updates.
- **Revisit when.** Never after 3.0.0 is released.

## Options considered

### Where the app ships (decision 1)

| | Option | Verdict |
|---|---|---|
| P1 | **The APK inside the module zip, installed by the hooks** | **Chosen** (ADR-0001) |
| P2 | The APK as a separate download only | Rejected for the zip. Two installs, and the module's boot watcher, CLI and Action button would ship without the app. The APK is still attached to the release by itself (ADR-0001) |
| P3 | The APK as a system app (`system/priv-app` overlay) | Rejected. It needs a reboot and a mounted overlay, gives privileges the app doesn't need, and ties the app's life to the module |

### How it installs (decision 2)

| | Option | Verdict |
|---|---|---|
| I1 | **Copy to `/data/local/tmp`, then `pm install -r`; `customize.sh` plus `action.sh`** | **Chosen** |
| I2 | `pm install -r` straight from the module directory | Rejected. The package installer would read a file under `/data/adb`, whose label only root may read. Untested on KernelSU Next, so not worth the risk |
| I3 | Install from `service.sh` at every boot | Rejected. It races the package manager at boot and hides failures. Action is explicit |
| I4 | `uninstall.sh` removes the app with the module | Rejected. The app works without the module (ADR-0001), and removing it deletes its data. The user uninstalls it like any app |
| I5 | `pm install -r -d` (allow downgrade) or uninstall on a key mismatch | Rejected. Both can lose the app's data without asking |

## Consequences

- The 2.1 release is built from its own branch with its own `build.sh`. On `main`,
  `./build.sh --no-apk` still gives a zip with the 2.x layout.
- Until NA6 removes `webroot/`, a zip built on `main` carries both the WebUI and the
  app, and `customize.sh` still mentions the WebUI.
- The zip is about 33 MB while it carries the debug APK.
- NA6 checklist: bump `module.prop` to `v3.0.0` / `300`; build the release APK signed
  with the owner's key; pack it with `build.sh` (decision 5); check R8 on the
  release build; confirm the zip's `isola.apk` and the separately attached APK are the
  same file.
- Not covered by this ADR: the app's runtime behaviour, and where the RootService
  copies its bundled `sirm.sh` (NA2).
- Device evidence so far comes from the Magisk AVD. KernelSU Next on the Pixel is
  checked at NA6, with the owner's go.
