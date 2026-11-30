<p align="center"><img src="docs/images/logo.svg" width="96" height="96" alt=""></p>

<h1 align="center">Isola</h1>

<p align="center">Manage <a href="https://sr.rikka.app/">Storage Isolation</a> rules on Android 17, from a KernelSU WebUI.</p>

<p align="center">
  <img src="docs/images/list.png" width="200" alt="App list with isolated apps">
  <img src="docs/images/app.png" width="200" alt="App page">
  <img src="docs/images/folders.png" width="200" alt="Shared folders">
  <img src="docs/images/server.png" width="200" alt="Server and backups">
</p>

Storage Isolation gives each app its own private storage, so it can't litter
internal storage or read your files. On Android 17 its app can't list your apps,
so you can't manage rules there. Isola is a KernelSU module that edits the same
rule file instead.

Flip a switch to isolate an app. If it needs to, open the app and choose which
real folders it can see, or which of its own files get copied out. There's no
Save button: every change applies by itself, is checked against the server log,
and can be undone.

Isola is an independent project. It is not affiliated with RikkaApps and
contains no Storage Isolation code, layouts or assets. You still need Storage
Isolation installed and licensed.

## Requirements

| | |
|---|---|
| Android | 17 (SDK 37). Earlier versions should work but aren't tested. |
| Root | [KernelSU Next](https://github.com/KernelSU-Next/KernelSU-Next) with WebUI support |
| Storage Isolation | Installed, licensed, and opened once, so `/data/adb/storage-isolation/configuration.json` exists |
| Enhanced mode | The Storage Isolation Zygisk module, with Zygisk enabled. Needed for exports and system providers. |

## What you can do

- **Isolate apps** with one switch, from a searchable list. Filter system apps
  and sort by name, install or update time. Pull down to refresh the list.
- **Ask about new apps**: when you install an app, a notification opens Isola,
  where the app waits at the top of the list for you to decide.
- **Choose shared folders**: quick picks (Photos, Music, Downloads), plus any
  folder from a tree of your real storage. Picks that conflict, such as a folder
  inside one that's already shared, are merged for you.
- **Preview** what an app sees: each top-level folder is tagged Real, Private
  or Mixed, with a list of the real folders hidden from it.
- **Export files** from an app's private storage to a real folder, so saved
  photos and downloads still reach the gallery.
- **Route system providers** per app: follow the global setting, share the real
  files, or keep the app's private view.
- **See it working**: the app page shows whether isolation is active in the
  app's running processes, read from `/proc/<pid>/mountinfo`.
- **Stay safe**:
  - every change has Undo, which restores the previous file byte for byte;
  - a backup is made before every write, and you can restore any of them;
  - each backup says what changed ("+ WeChat", "QQ: folders");
  - changes made elsewhere are never overwritten.
- **Server status**: working mode, core service, how many rules the server
  actually loaded, and restart.

Turning an app's switch off keeps its folders and exports for next time.

The full feature list, with what is planned for 2.x, is in
[docs/REQUIREMENTS.md](docs/REQUIREMENTS.md). The design rules are in
[design/DESIGN-DRAFT.md](design/DESIGN-DRAFT.md).

## Install

1. Download `Isola-v2.1.0.zip` from
   [Releases](https://github.com/Nongfsq/isola/releases).
2. In KernelSU Next, go to **Modules → Install** and pick the zip.
3. Reboot, then open Isola's WebUI from the module card.

Updating from 1.x keeps your rules and backups.

## How it works

Storage Isolation's server reads its rules from
`/data/adb/storage-isolation/configuration.json`. On Android 17 the server's
call to list installed apps fails, because
`IPackageManager.getInstalledPackages` now returns a different type. The app's
rule screen is empty, but everything else still works.

For developers: Android 17 changed the hidden `IPackageManager.getInstalledPackages(long, int)`
to return `PackageInfoList`, so code built against the old signature fails to link
(`NoSuchMethodError`). The shared helper's fix is
[RikkaW/HiddenApi#11](https://github.com/RikkaW/HiddenApi/pull/11). It was merged on 2026-11-04,
but as of 2026-11-30 it wasn't yet published to Maven Central. Shizuku tracks the same break in
[RikkaApps/Shizuku#1988](https://github.com/RikkaApps/Shizuku/issues/1988).

Isola edits that file and restarts the server. Each write:

1. checks the file's SHA-256 against what was loaded, and stops if it changed;
2. copies the current file to
   `/data/adb/storage_isolation_rule_manager/backups/` (the newest 30 are kept);
3. writes a temporary file with `root:root`, the old file's mode and its SELinux
   label, then renames it over the old one;
4. restarts the server and waits for an `Added package` log line for every rule;
5. optionally force-stops the changed apps, so they pick up the new mounts.

Fields Isola doesn't edit are written back unchanged and in the same order, so
the official app can read the file again once it's fixed.

## Command line

The backend works over adb too:

```bash
adb shell 'su -c "sh /data/adb/modules/storage_isolation_rule_manager/bin/sirm.sh status"'
```

| Command | What it does |
|---|---|
| `status` | Config SHA-256, server and daemon PIDs, versions, Enhanced mode |
| `read` | `SHA=<sha256>`, then the config file |
| `apps` | Installed apps for user 0: kind, package, UID, shared UID, target SDK, storage permissions, install and update times |
| `appinfo <pkg>...` | All-files access per package |
| `dirs <path> [1\|2]` | Folders under internal storage, one or two levels deep |
| `mounts <pkg>...` | How `/storage/emulated/0` is mounted in each running process |
| `loaded` | What the running server loaded, from logcat |
| `restart [n]` | Restart the server and list the rules it loads |
| `backup` / `backups` | Make a backup / list backups |
| `restore <backup> [sha]` | Back up the current file, then restore the given one |
| `force-stop <pkg>...` | Force-stop apps for user 0 |
| `notify on\|off` | Ask about new apps: starts or stops the background watcher |
| `new-apps` / `new-apps-clear [pkg...]` | Apps installed since they were last dismissed |

## Development

```text
module/        the flashable module (zipped by build.sh)
  bin/sirm.sh  root backend: POSIX sh for Android's mksh, no jq
  webroot/     the WebUI: plain HTML, CSS and JS, no external resources
dev/           desktop preview with a fake KernelSU bridge and fictional data
design/        design draft and the canvas sources
docs/          requirements and agent notes
```

```bash
./scripts/check.sh
```

`check.sh` runs shellcheck, `node --check`, JSON checks, and the build. To
preview the WebUI on a desktop, run `python3 -m http.server` in the repository
and open `http://localhost:8000/dev/index.html`.

## Uninstall

Remove the module in KernelSU Next. Your rules stay in `configuration.json`. To
also delete the backups, remove `/data/adb/storage_isolation_rule_manager`.

## Tested on

A Pixel phone on Android 17 (SDK 37) with:

- KernelSU Next (LKM) and NeoZygisk;
- Storage Isolation 8.8.1, with core service v355 and Enhanced mode v29.0.1.

## Licence

[MIT](LICENSE)
