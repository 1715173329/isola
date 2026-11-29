# Evidence: sirm.sh on Isola Engine's control API (2026-11-28)

Isola Engine P6 step 0.2. `module/bin/sirm.sh` now serves `status`, `restart`,
`loaded` and `mounts` from `isolad` (control API 1) when the engine is installed. When
it is not installed, the Storage Isolation path runs unchanged.
Spec: isola-engine `docs/architecture/CONTROL-API.md`.

## Setup

- AVD `isola_pixel8_api36_gapis` (`emulator-5554`): `google/sdk_gphone64_arm64/emu64a:16/BE4B.251210.005`, userdebug, API 36, Magisk 31.1 with built-in Zygisk. Every adb call used `-s emulator-5554`. No physical phone was touched.
- Engine: `isola-engine-v0.1.0.zip` built by `scripts/build.sh` at isola-engine `f274115`. Its code is unchanged since `f88d069` (P5). Installed with `scripts/emu.sh install`, which rebooted the AVD.
- Isola: `dist/Isola-v2.0.0.zip` from this worktree's `./build.sh`, installed with `magisk --install-module` (the owner approved this in the session). Storage Isolation (RikkaApps) is not installed on the AVD.
- Rules: the engine's fictional fixture (`dev.isola.probe`, `shared-dev.isola.shared`, `com.example.chat`, `com.example.social`; 1609 bytes, SHA `743c3069…`, mode 666).
- Test script: [`engine-control-api-2026-11-28.sh`](engine-control-api-2026-11-28.sh), run as root on the AVD, one phase at a time. Below, app and folder lists are reduced to counts, and repeated `RULES_*`/`HOST_*` lines are trimmed.

## Results

| # | Case | Check | Result |
|---|---|---|---|
| 1 | Engine running | `status`: `BACKEND=engine`, `ENGINE_API=1`, `ENGINE_VERSION=0.1.0`, `ENGINE_STATE=running`, `SERVER_PID=<isolad pid>`, `RULES_STATE=ok`, `RULES_ENABLED=3`, `RULES_ACTIVE=2`, `HOST_ROOT=magisk`, `HOST_ZYGISK=magisk`, `HOST_DENYLIST=off` | PASS |
| 2 | | `loaded`: `CONFIG_LOADED=1`; one `RULE=` per rule in file order (`active`, `active`, `not-installed`, `disabled`); `ADDED=` only for the two active rules; `OBSERVER=0:dev.isola.probe Download/Probe` (the watching one only) | PASS |
| 3 | | `restart 4`: `OLD_PID` = `NEW_PID` (a reload keeps isolad), same records as `loaded`, `OK=1` | PASS |
| 4 | | `mounts dev.isola.probe dev.isola.shared.a com.example.chat 'bad;pkg'`: `SKIP=bad;pkg`, one `MOUNT=<pkg> <pid> /0/Android/data/<owner>/…/sdcard isolated` per running app (the shared rule maps to its `cache/sdcard` root); nothing for the uninstalled app | PASS |
| 5 | | `force-stop dev.isola.probe` → `mounts` empty → `am start` → `MOUNT=… isolated` with a new pid | PASS |
| 6 | | Other WebUI commands, unchanged: `read` (SHA and 1609 bytes), `apps` (257 records), `appinfo`, `dirs '' 1` (14 records), `new-apps`, `watch-start`, `notify off`/`on` | PASS |
| 7 | Writes | `stage-begin` / `stage-append` / `apply <sha> 1608`: `BACKUP=…`, `NEW_SHA=…`, `OK=1`; the file stays `root:root 600 u:object_r:adb_data_file:s0`; `restart 4` shows it loaded | PASS |
| 8 | | Apply a file with `com.example.chat` as user 10, then `restart 5`: `RULE=10:com.example.chat 1 unsupported only-user-0` (the WebUI reports it as "Not active: com.example.chat (only-user-0)") | PASS |
| 9 | | `apply 0000 …`: `CONFLICT=1` and the SHA error, exit 1 | PASS |
| 10 | | `backups` (2), `show-backup` (SHA matches the step-7 file), `restore <newest> <sha>`: `NEW_SHA` = the step-7 SHA; `restart 4` back to `0:com.example.chat … not-installed` | PASS |
| 11 | Engine stopped (exit 3) | `kill <isolad>`. `status`: `ENGINE_STATE=stopped`, `SERVER_PID=`; `loaded`: `SERVER_PID=` only; `mounts` still answers (`isolated`) | PASS |
| 12 | | `restart 4` with isolad down: starts `isolad daemon` like the engine's `service.sh`, then reloads: `OLD_PID=`, `NEW_PID=5132`, `CONFIG_LOADED=1`, `OK=1`; `status` says running | PASS |
| 13 | Engine refused (exit 6) | `isolad daemon` next to an empty `/data/adb/modules/zygisk-storage-isolation` exits 1 (the engine's own p4 method). `status`: `ENGINE_STATE=refused`, `ENGINE_DETAIL=module zygisk-storage-isolation`; `loaded`: `SERVER_PID=`; `restart 4`: `ERROR=Isola Engine refused to start: module zygisk-storage-isolation`, exit 1; `mounts` still answers. Directory removed, engine restarted by its `service.sh`. | PASS |
| 14 | Engine disabled | `touch isola_engine/disable`: every command takes the Storage Isolation path: `status` prints `SERVER_PID= SERVER_VERSION= DAEMON_PID= ZYGISK_MODULE=0 ZYGISK_VERSION=` and no `BACKEND`; `restart 4` says `ERROR=the Storage Isolation daemon is not running; reboot to start it`; `mounts` prints the old 3-field `MOUNT=` from mountinfo. `disable` removed → engine again. | PASS |
| 15 | Unsupported API (fake isolad) | A copy of sirm.sh pointed at a fake `isolad` that answers `api=2`: `ENGINE_STATE=unsupported`, `ENGINE_API=2`; `loaded`: `SERVER_PID=`; `restart`: `ERROR=Isola Engine API 2 is not supported by this Isola`; `mounts` falls back to mountinfo | PASS |
| 16 | Exit 4 (fake) | `error code=timeout` on stderr, exit 4: `ENGINE_STATE=error`, `ENGINE_DETAIL=timeout: no reply in 10 s` (percent-decoded); `restart`: `ERROR=Isola Engine: timeout: no reply in 10 s` | PASS |
| 17 | Truncated reply (fake) | exit 0 with no `end` line: treated as exit 4, `ENGINE_DETAIL=truncated` | PASS |
| 18 | Clean-up | The fixture is back byte for byte (SHA `743c3069…`, mode 666, same label); the engine is running; no `disable` file or fake directories are left. The two Isola backups stay in `/data/adb/storage_isolation_rule_manager/backups/`. | PASS |

### Excerpt: `loaded` with the engine running

```
BACKEND=engine
SERVER_PID=657
RULES_STATE=ok
RULES_TOTAL=4
RULES_ENABLED=3
RULES_ACTIVE=2
RULES_WATCHING=1
HOST_ROOT=magisk
HOST_ZYGISK=magisk
HOST_DENYLIST=off
CONFIG_LOADED=1
RULE=0:dev.isola.probe 1 active -
ADDED=0:dev.isola.probe true
RULE=0:shared-dev.isola.shared 1 active -
ADDED=0:shared-dev.isola.shared true
RULE=0:com.example.chat 1 not-installed -
RULE=0:com.example.social 0 disabled -
OBSERVER=0:dev.isola.probe Download/Probe
```

## Found along the way

- **Pre-existing Isola bug, fixed in a follow-up commit (below):** `check_json_shape`
  rejected a rule file that ends with a newline, because `$(tail -c 1 …)` strips it. The
  engine's fixture ends with one, so `apply` and `restore` failed with "staged file is not
  a JSON object" until the test staged the file without it. The same applied on the
  Storage Isolation path.
- The first test run used a shell function named `r`. mksh predefines `r` as an alias
  for `fc -e -`, so none of those calls ran and nothing changed on the device. The
  script now uses `run_`.

## Fix: trailing newline in `check_json_shape`

`check_json_shape` now takes the last byte that isn't whitespace
(`tr -d ' \t\r\n' < f | tail -c 1`), so whitespace after the closing `}` is accepted.
The file is still installed exactly as staged. The first byte must still be `{`.
The new `sirm.sh` was copied over the installed module's `bin/sirm.sh` on
`emulator-5554`, then the script's `newline` phase was run:

| # | Staged file | Result |
|---|---|---|
| N1 | Fixture without its final newline (1608 bytes) | `apply` OK, `NEW_SHA=512685b3…` (= staged bytes) — PASS |
| N2 | Fixture with its final newline (1609 bytes) | `apply` OK, `NEW_SHA=743c3069…` (= staged bytes, newline kept) — PASS |
| N3 | `[1,2]\n` | `ERROR=staged file is not a JSON object`, exit 1 — PASS |
| N4 | The fixture followed by ` x\n` | refused, same error — PASS |
| N5 | `" \n\n"` (whitespace only) | refused, same error — PASS |
| N6 | After N3–N5 | file unchanged (`743c3069…`) — PASS |
| N7 | `restore` a backup without a final newline (1608 bytes) | OK, `NEW_SHA=512685b3…` — PASS |
| N8 | `restore` a backup with a final newline (1609 bytes) | OK, `NEW_SHA=743c3069…` — PASS |
| N9 | `restart 4` after N8 | `CONFIG_LOADED=1`, the same four `RULE=` records as case 2 — PASS |

Clean-up: the fixture is back at `743c3069…`, `root:root`, mode 666, `adb_data_file`;
the scratch files in `/data/local/tmp` are gone. More backups were added to Isola's
backup directory.

## Desktop preview (dev/index.html)

Served with `python3 -m http.server` and checked in the built-in browser:

- `#engine`: sheet "Engine": `v0.1.0 · PID 4242`, `KernelSU · NeoZygisk`, `5/6 loaded · 1 not installed`; Reload rules → toast "Rules reloaded · 5 of 6 rules loaded", pill Applied.
- `#engine=stopped`: amber pill Stopped, banner "Engine stopped · Isolation applies. Exports are paused." Flipping a switch → toast "… Saved; exports resume when the engine starts." Start → "Engine started · 6 of 7 rules loaded", banner gone.
- `#engine=refused`: sheet `v0.1.0 · refused`, hint "Storage Isolation is active: module zygisk-storage-isolation"; Start engine → the refusal error.
- `#engine=unsupported`: banner "Engine version not supported · Update Isola."; sheet `unsupported API 2`, button disabled.
- No hash (Storage Isolation): sheet as before (`Enhanced · v29.0.1`, `v355 · PID …`, `7/7 loaded`, Restart server → "Server restarted · 7 of 7 rules loaded").
- App page in engine mode: "Active in 2 processes". No console errors.

## Not covered

- The real WebUI on the AVD: Magisk has no KernelSU WebUI bridge (`window.ksu`), so `app.js` ran only against `dev/mock.js`.
- The WebUI on a phone, the KernelSU Next + NeoZygisk host, Android 17 (SDK 37), and the real Pixel.
- Storage Isolation's own server: it isn't on the AVD. Its path was exercised only by
  case 14, with no server running, plus the unchanged mock.
- Storage Isolation's "Added package" lines in logcat were not checked (there is no
  server on the AVD). `/proc/<pid>/mountinfo` was not read separately: under the engine,
  `isolad mounts` reads it.
