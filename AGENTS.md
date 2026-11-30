# Isola agent contract

## Purpose and precedence
- A root module for Storage Isolation (by RikkaApps) on Android 17, where the
  official app shows an empty app list. From 2.2.0 it ships a system_server shim
  that makes the official app work again (ADR-0004). The 2.x WebUI stays as a frozen
  second editor of the rule file. The 3.0 native app in `android/` is parked and
  unshipped. The user's current request comes first, then this file, then the
  documents it points to.

## Authority
- Inspect, review, and plan requests are read-only. Change requests authorize
  scoped local edits and running `./scripts/check.sh`.
- Each of these needs explicit approval every time:
  - creating a remote, pushing, or publishing a release;
  - installing the module or the app on a device (`adb push`, `adb install`,
    `ksud module install`);
  - restarting the Storage Isolation server or force-stopping apps;
  - any write under `/data/adb` on a device;
  - deleting files or rewriting history.

  A connected device or a root shell is not permission.
- Standing exception (owner, 2026-11-29): the Pixel 7 test phone on USB is treated
  like the test emulators.
  - **Allowed without asking each step:**
    - installing and removing the module and the app;
    - temporary root grants, which the owner switches in the root manager's Superuser
      list personally ("我自己拨", decided under APatch; the list shows the owner's own root
      apps): send the coordinator the exact switches, check the state read-only, and never
      drive the root manager's UI;
    - writes under `/data/adb`;
    - restarting the server or the phone;
    - switching Zygisk.
  - **How:**
    - Use fictional data only, and report the results.
    - One exception (owner, 2026-11-29: "直接用真实规则"): the Pixel 7's own rule file
      may be read and used there. Never copy it, its app list, or its contents into git,
      the docs or messages.
    - A run that overwrites that file (owner: "测前备份，测完恢复") first copies it at rest
      on the phone, without reading it, and afterwards puts it back. Check that the restored
      file matches byte for byte, with the same mode, owner and label.
    - Before each sitting, check that `ro.product.model` is a Pixel 7.
    - Pin every `adb` call with `-s`, under the shared `emu_lock`.
    - Never put the serial in git.
  - **Never touch the owner's USB guard app:** don't remove it, stop it, or change its
    settings. If it blocks `adb`, stop and report.
  - **Never change the screen lock**, and never try to unlock the phone. If a step fails
    because the phone is locked, report it.
  - **Force-stops**, including "Restart apps after a change", touch only the fictional
    test apps.
  - **Still asked every time:** flashing, wiping, the bootloader, accounts, personal
    data and downloads.
  - Every other phone stays per-step, the Pixel 11 Pro and the OnePlus included.

## Product invariants
- Only edit `/data/adb/storage-isolation/configuration.json` and control the
  server. Never modify or replace any of Rikka's files, processes, app, server or
  Zygisk module.
  - The one exception is the shim (owner, 2026-11-30: "全走推荐方案", ADR-0004). In
    system_server only, it answers Storage Isolation's own app-list request (`activity`
    `0x5F5F5352`, action 7, from uid 0) when SI can't. It calls through to the existing
    handler for everything else. It sits in front of SI's handler in memory and changes
    no file of Rikka's.
  - The shim stays fail-safe and behind its crash breaker. No change may make an
    error in it fatal to system_server.
- Keep the file compatible with the official app: write back every field you do
  not edit, unchanged and in the same order.
- Every write does a SHA conflict check, takes a backup first, writes a temp file
  and renames it. It keeps `root:root`, the file's own mode (`600` for a new file),
  and the original SELinux label.
- Never ship Rikka code, layouts, strings, or assets, decompiled or otherwise. The
  shim's list wire format is reimplemented from RikkaX `parcelablelist` 2.0.1 (MIT)
  and ships with its notice.
  - Isolated reverse engineering (owner, 2026-11-30: "B 隔离反编译"): Rikka's app and
    binaries may be decompiled only in a dedicated research session working in
    `~/Research/si-rea/`, outside both repos. That session writes to neither repo. Its
    findings come back as plain-language facts, never code, decompiled text, or
    near-verbatim paraphrase. Decompiled output and pulled APKs stay in that folder.
- Never commit real device configs, backups, or personal app lists. `dev/` and
  the docs use fictional data. `backups/` is git-ignored.
- The module and the app make no network requests and collect no telemetry.

## Stack rules
- Backend scripts (`module/bin/sirm.sh`, `customize.sh`, `action.sh`,
  `service.sh`) run under Android's `/system/bin/sh` (mksh). Write POSIX sh: no
  bash-isms, no `jq`.
- Two writers implement the rule-file write, and both keep every write invariant
  above:
  - `sirm.sh`, for the 2.x WebUI, the module scripts and `adb`. It is also the
    reference implementation.
  - The app's RootService writer. It ships only while a byte-identical
    differential test against `sirm.sh commit` passes (ADR-0002 Amendment 1).

  Nothing else writes the file.
- The shim (ADR-0004) lives in `shim/`: C for the Zygisk library, built with the NDK,
  and Java for its dex, against android.jar only. `scripts/check.sh` builds and tests it
  when the NDK is present.
- The native app lives under `android/`: Kotlin, Jetpack Compose and Material 3,
  built with Gradle. `scripts/check.sh` runs `./gradlew check`.
  - It reaches root only through the libsu RootService. Until its own writer passes
    the differential test, it writes through the bundled `sirm.sh`.
  - It declares no `INTERNET` permission, and adds no dependency that brings one.
- The 2.x WebUI (`module/webroot/`) is plain HTML, CSS, and JS. It has no
  external resources and no build step, and reaches the backend only through
  `window.ksu.exec`.
- `module/module.prop` is the one version source: Gradle reads `version` and
  `versionCode` from it. Every release bumps both.
- Code, comments, and docs are in English.

## Workflow and artifacts
- Project profile: `docs/agents/project-profile.md`. Read it before choosing
  commands, artifact locations, or terminology. Skipping it brings back defaults
  that don't fit this project.
- Requirements: `docs/REQUIREMENTS.md`. Read it before adding or cutting a
  feature. It holds the feature inventory and the IDs (A1–J2) that the design and
  plans cite. Skipping it loses parity with the official app.
- Design: `design/DESIGN-DRAFT.md` (screens S1–S8, and the rules for controls,
  copy, and alignment), with the design canvas sources in `design/artifact/`.
  Read both before changing the WebUI or the app. Skipping them brings back patterns the
  owner rejected, such as divider lines, long copy, and uneven buttons.
- Architecture: `docs/architecture/README.md` indexes the ADRs. Read the
  matching ADR before changing the stack, the root boundary, or packaging.
  Skipping it reopens options the owner already rejected.
- Decisions, plans, and evidence go to the Locations listed in the profile.
  Update those files rather than keeping decisions only in conversation.

## Validation
- Run `./scripts/check.sh` before reporting a change complete.
- Name what it does not cover:
  - the WebUI or the app running on the phone;
  - the server's "Added package" lines in logcat;
  - mounts in `/proc/<pid>/mountinfo`.

  Device checks follow the Authority rules.

## Git
- The base branch is `main`. Do feature work on a branch. Commit only when asked.

## Maintenance
- Keep this file for durable rules. Status goes to the progress Location in the
  profile. A recurring failure becomes the smallest durable rule here.
