<p align="center"><img src="docs/images/logo.svg" width="96" height="96" alt=""></p>

<h1 align="center">Isola</h1>

<p align="center">Makes <a href="https://sr.rikka.app/">Storage Isolation</a>'s own app work on Android 17. Also a WebUI for its rules.</p>

Storage Isolation gives each app its own private storage, so it can't litter
internal storage or read your files. On Android 17 its app shows an empty app
list, so you can't pick which apps to isolate.

Isola is a root module that fixes the list. Install it, reboot, and Storage
Isolation's own app lists your apps again: switches, shared folders, exports
and the rest work as before. Isola also keeps its WebUI, a second editor for
the same rules.

Isola is an independent project. It is not affiliated with RikkaApps and
contains no Storage Isolation code, layouts or assets. You still need Storage
Isolation installed and licensed.

## Requirements

| | |
|---|---|
| Android | 17 (SDK 37) on arm64. On earlier versions the fix stays off; it isn't needed there. |
| Root | A root manager with Zygisk: [KernelSU Next](https://github.com/KernelSU-Next/KernelSU-Next) with NeoZygisk is tested. Magisk's Zygisk or Zygisk Next should work. The WebUI needs a manager with WebUI support. |
| Storage Isolation | Installed for user 0, licensed (or on its trial), with its Zygisk module (Enhanced mode) on |
| Isola Engine | If you use it, remove it or update it to 0.3.2 first. Version 0.3.1 and older don't stand by while Storage Isolation runs. |

## Install

1. Download `Isola-v2.2.0.zip` from
   [Releases](https://github.com/Nongfsq/isola/releases).
2. In your root manager, install the zip as a module.
3. Reboot, then open Storage Isolation. Its app list fills.

The installer warns, and never stops, when something is missing: no arm64, no
Zygisk, no Storage Isolation app, Android older than 17, or an old Isola Engine.
Updating from 2.x keeps your rules and backups.

## Is it working?

The module's description in your root manager says what the fix is doing:

- **Shim active**: Storage Isolation's app lists apps on Android 17.
- **Shim idle**, with the reason: Android older than 17, no Storage Isolation app,
  the module turned off, or its safety state can't be saved.
- **Shim off by the crash breaker**: see below.

## Safety

The fix runs inside `system_server`, so it is built to fail safe.

- It answers one request and nothing else: Storage Isolation's own app-list
  request, from root, which Android 17 broke. Every other request passes through
  untouched.
- Any error passes the request through, which gives today's empty list, never a
  crash.
- **Crash breaker.** If `system_server` starts twice in one boot, or a boot
  never settles (60 s after it finishes), the fix turns itself off and stays off.
  The module and the WebUI keep working. To try again, delete
  `/data/adb/storage_isolation_rule_manager/shim/off` and reboot.
- Removing or turning off the module removes the fix at the next reboot.

## The WebUI

<p align="center">
  <img src="docs/images/list.png" width="200" alt="App list with isolated apps">
  <img src="docs/images/app.png" width="200" alt="App page">
  <img src="docs/images/folders.png" width="200" alt="Shared folders">
  <img src="docs/images/server.png" width="200" alt="Server and backups">
</p>

Open it from the module card in KernelSU Next. It edits the same rule file as
Storage Isolation's app. It gets fixes only, no new features.

- **Isolate apps** with one switch, from a searchable list. Filter system apps
  and sort by name, install or update time. Pull down to refresh the list.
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
- **Stay safe**: every change has Undo, a backup is made before every write, and
  changes made elsewhere are never overwritten.
- **Server status**: working mode, core service, how many rules the server
  actually loaded, and restart.

There's no Save button: every change applies by itself and is checked against
the server log. Turning an app's switch off keeps its folders and exports for
next time.

The full feature list is in [docs/REQUIREMENTS.md](docs/REQUIREMENTS.md).

## How it works

On Android 17 the hidden `IPackageManager.getInstalledPackages(long, int)`
returns `PackageInfoList`. Storage Isolation's server calls it with the old
signature and fails to link (`NoSuchMethodError`). Its fallback is a request to
its own Zygisk module in `system_server`, which fails the same way, so the list
comes back empty.

Isola adds a small Zygisk library that loads only in `system_server`. It sits in
front of the handler for that one fallback request. It answers with Android 17's
own method and passes everything else on to Storage Isolation's module. The
reply uses the list format of RikkaX `parcelablelist` 2.0.1 (MIT), reimplemented;
its notice ships as `NOTICE` in the zip. Isola changes no file of Storage
Isolation's.

The shared helper's upstream fix is
[RikkaW/HiddenApi#11](https://github.com/RikkaW/HiddenApi/pull/11). It was
merged on 2026-11-04 but, as of 2026-11-30, not yet published to Maven Central.
Shizuku tracks the same break in
[RikkaApps/Shizuku#1988](https://github.com/RikkaApps/Shizuku/issues/1988). Once
Storage Isolation ships a fixed server, its fallback request is never sent and
the shim stays idle.

The WebUI edits `/data/adb/storage-isolation/configuration.json` and restarts
the server. Each write:

1. checks the file's SHA-256 against what was loaded, and stops if it changed;
2. copies the current file to
   `/data/adb/storage_isolation_rule_manager/backups/` (the newest 30 are kept);
3. writes a temporary file with `root:root`, the old file's mode and its SELinux
   label, then renames it over the old one;
4. restarts the server and waits for an `Added package` log line for every rule;
5. optionally force-stops the changed apps, so they pick up the new mounts.

Fields Isola doesn't edit are written back unchanged and in the same order, so
Storage Isolation's app reads the file as its own.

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
shim/          the Android 17 shim: Zygisk library (C) and its dex (Java)
android/       the 3.0 native app, parked and not shipped
dev/           desktop preview with a fake KernelSU bridge and fictional data
design/        design draft and the canvas sources
docs/          requirements and agent notes
```

```bash
./scripts/check.sh
```

`check.sh` runs shellcheck, `node --check`, JSON checks, the host tests (the
shim's filter and crash breaker, its wire format, the module scripts), the
shim's NDK build when an NDK is present, and the build. A release zip is
`./build.sh --no-apk`. To
preview the WebUI on a desktop, run `python3 -m http.server` in the repository
and open `http://localhost:8000/dev/index.html`.

## Uninstall

Remove the module in your root manager and reboot. The shim and its state go;
your rules stay in `configuration.json`. To also delete the backups, remove
`/data/adb/storage_isolation_rule_manager`.

## Tested on

A Pixel 7 on Android 17 (SDK 37) with:

- KernelSU Next 3.4.2 (LKM) and NeoZygisk 2.4;
- Storage Isolation 8.8.1 (36842) from Google Play, with core service v355 and
  Enhanced mode v29.0.1.

The app list filled (386–388 apps, each answer under 70 ms), a test app was
isolated from Storage Isolation's app, and the phone rebooted cleanly with the
shim on. Details: [docs/evidence/shim-pixel7-2026-11-30.md](docs/evidence/shim-pixel7-2026-11-30.md).

## Licence

[MIT](LICENSE)
