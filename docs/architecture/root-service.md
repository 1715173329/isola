# The root service as built (NA2)

How `android/root/` carries out [ADR-0002](ADR-0002-root-boundary.md) and its
Amendment 1. This note records choices made while building; it changes no decision in
the ADR. Contract for `sirm.sh`: [`sirm-contract.md`](sirm-contract.md). Engine contract:
`isola-engine` `docs/architecture/CONTROL-API.md` (api=1, engine 0.2.0).

## The interface

`IIsolaRoot.aidl`, version 2 (NA3.c's five calls, then NA3.b's `listDirs` and `manageStorageOps`, then NA3.d's `setNotify` and `forceStop`), not released yet. Once released, calls are only added,
never changed, and `VERSION` goes up with each addition (ADR-0001's `legacy`,
`listDirs`, `backups`, `mounts` and `manageStorageOps` come with NA3).

| Call | Runs | Returns |
| --- | --- | --- |
| `readState()` | java.io read and sha256 of the rule file; `isolad status` (and `isolad version` when `status` gave no complete reply); the engine module's `disable` / `remove` files; when the engine is not the backend, a `/proc/<pid>/cmdline` scan for `storage_isolation` and `storage_isolation_daemon`, and `.server_version` | `StateBlob` |
| `engine(command)` | `isolad status`, `rules` or `version`; anything else is refused with exit 2 and nothing runs | `ExecResult` |
| `commit(sha, bytes)` | the `RuleWriter` (below) | `CommitResult` |
| `reload(n)` | `sh <bundled sirm.sh> restart <n>` | `ExecResult` |

Version 2 appends NA3.c's five calls (`ServerOps` holds them, and `:core`'s `ServerGateway`
is their app-side view), then NA3.b's two (in `RootOps`, through `RootGateway`):

| Call | Runs | Returns |
| --- | --- | --- |
| `legacy()` | `sh <bundled sirm.sh> status`, then `loaded`: Storage Isolation's server facts, with `LOADED_SOURCE` (roadmap S5) | `ExecResult` |
| `backups()` | java.io: `backups/configuration-*.json` by `sirm.sh`'s name scheme, newest first by mtime (as `ls -t`); the newest 10 with their bytes, within a 512 KiB reply budget | `BackupsBlob` |
| `restore(file, sha)` | `sirm.sh restore`'s checks (a backup name, inside `backups/` by real path, no link), then the backup's bytes through `RootOps.commit`: the same `RuleWriter`, SHA check, backup first and write lock as every write | `CommitResult` |
| `mounts(pkgs)` | `sirm.sh mounts` semantics: `isolad mounts` primary records when the engine is the backend, else `/proc/<pid>/mountinfo`; `SKIP=` for bad names | `ExecResult` |
| `diagnostics()` | N7's report (`DiagnosticsReport`): the backend, `isolad status` and `version`, the rule file's sha256, size, owner, mode and label (never its content), the engine health grep over `logcat -d -s IsolaEngine`, or Storage Isolation's `E/` lines | `String` |
| `listDirs(path, depth)` | `sirm.sh dirs` semantics by java.io under `/data/media/0` (`DirLister`): depth 1 or 2, hidden folders skipped, each with whether it has a visible subfolder, sorted by UTF-8 bytes | `DirsResult` |
| `manageStorageOps(pkgs)` | the `MANAGE_EXTERNAL_STORAGE` app-op per valid package: AppOpsManager as root, with `cmd appops get` as the fallback for a package where that fails | `AppOpsResult` |
| `setNotify(on)` | `sirm.sh notify on\|off`: the module's "Ask about new apps" setting; `on` also starts the new-app watcher. While Isola's module is active (no `disable` or `remove`), it runs the module's own `sirm.sh`, so the watcher is the one `service.sh` starts at boot (NA4.a); otherwise the bundled copy. The reply has `NOTIFY=` and `WATCH_PID=`; S7 reads the setting back from `legacy()` (`sirm.sh status`) | `ExecResult` |
| `forceStop(pkgs)` | the bundled `sirm.sh force-stop` for the valid package names (user 0), each once; other names get `SKIP=` here and nothing runs for them. The app calls it after a saved change, behind "Restart apps after a change" | `ExecResult` |

- **No `sirm.sh` on the read path** (Amendment 1). `:core`'s
  `BackendStatus.from(BackendProbe, …)` judges the facts `readState` collects with the
  rules of `sirm.sh status` on main (`engine_installed`, `engine_status`), and
  `BackendProbeTest` checks the two agree on the engine's golden replies.
- **isolad's socket first.** `status` and `rules` ask `/data/adb/isola-engine/isolad.sock`
  (CONTROL-API §1) and use the reply only when it is a complete `isolad … end` reply.
  Anything else (no daemon, an `error` record, a cut reply, a 2 s read timeout) runs the
  CLI, the supported interface, so every failure the app sees carries the CLI's exit code
  and error record. The socket avoids starting a process from the root JVM, which is
  what the 5 ms read target needs. `version` always runs the CLI (it works without the
  daemon).
- **Engine 0.2.0.** The running `engine` record's `pending=disable|remove` keeps the
  engine as the backend while a `disable` or `remove` file exists, and the app says
  "Engine turns off at reboot". `pending` is read only from engines at 0.2.0 or later
  (`EngineVersion.atLeast`, the same comparison as `sirm.sh`'s `ver_ge`). The app never
  calls `isolad start`; a start or reload goes through `sirm.sh restart`.
- **Narrow calls, checked in the root process.** `commit` refuses a SHA that isn't 64
  lower-case hex digits or `none` before the writer runs. No call takes a free-form
  command. Commits and reloads are serialised in the root process.
- **`listDirs`** checks its arguments as `sirm.sh dirs` does (no leading `/`, no empty, `.`
  or `..` segment, depth 1 or 2) and returns `REFUSED` before reading anything. Like `find`,
  it doesn't follow symbolic links below the listed folder. One hardening beyond the script:
  a path that resolves outside `/data/media/0` through a link reads as missing.
- **`manageStorageOps`** reads the raw mode the platform enforces
  (`unsafeCheckOpRawNoThrow`): the uid mode when one is set, else the package mode.
  Settings' *All files access* sets the uid mode, so this is right where `sirm.sh appinfo`
  (which reads only the package line of `appops get`) can say `default`. The fallback,
  `cmd appops get`, reads the output the way `sirm.sh appinfo` does.
- **Timings.** `RootConnection` logs every call as `<call> app_us=<n> root_us=<n>` under
  the logcat tag `IsolaTiming` (no data, only times). `RootTimingTest` (device test)
  logs p50 and p95 of `readState`, `engine(rules)`, `listDirs` and `manageStorageOps` over 50
  runs.

## The writer

`RuleWriter` (`root/.../RuleWriter.kt`) is the one way the service writes the rule file.
Its KDoc is the contract: input (the expected SHA and the complete new bytes), outcome
(`Saved` with the new SHA and the backup path, `Conflict` with nothing written, or
`Failed` with whether the file may have changed), and the backup-first guarantee.
There are two implementations:

- **`InProcessRuleWriter`** (`root/.../writer/`) is the one `IsolaRootService` uses. It
  wraps `:core`'s `KotlinRuleWriter` over `android.system.Os` (`OsWriterFs`). It does
  `sirm.sh commit`'s steps in process, with `fsync` of the files and directories instead
  of a global `sync`, and it prints the same reply.
  - It reads that reply with the same `CommitOutcome.from` that `SirmRuleWriter` uses.
  - An unexpected exception becomes `Failed(written = true)`.
  - About 2.3 ms per commit on the AVD, against about 80 ms for `sirm.sh`.
- **`SirmRuleWriter`** runs `sh <bundled sirm.sh> commit <sha> <n>` with the bytes on
  stdin. It is the fallback and `RootOps`'s default. To go back, pass
  `writer = SirmRuleWriter(script)` in `IsolaRootService.onBind`.

The switch followed Amendment 1's differential test. `tests/kwriter/run-avd.sh` runs
`sirm.sh commit` and the Kotlin writer on the same temp trees on the AVD, and compares:

- the reply and the outcome;
- every file's bytes, mode, owner and label;
- the backups' times.

The jar under test comes from `:root:kwriterDexJar`. It holds this module's release
classes, `:core`'s jar, and the test-source CLI `WriterDiffMain`, which never ships.
Results are in `docs/evidence/na2w-writer-diff-2026-11-29.md`. A change to either
writer reruns that test, with the control centre's all-clear for the AVD. The AIDL and
the app did not change.

## The bundled script

`/data/adb/storage_isolation_rule_manager/app/sirm.sh`, inside Isola's own data dir
(mode 700, root-only, sirm-contract §1). The file is mode 600 and only ever run as `sh
<file>`. The build copies `module/bin/sirm.sh` into the APK and writes its sha256 into
the generated `BundledSirm`; before every run the service compares the installed copy
with it and reinstalls it by temp file and rename when it differs. The name is not part
of the contract (§6).

- Rejected: the app's private files dir (the app uid could swap the script under the root
  process), and passing the script with `sh -c` (no file, but it changes `$0`, which
  `watch-start` uses).
- The branch that built NA2 was cut before main's engine-0.2.0 `sirm.sh`; the APK carries
  whichever `module/bin/sirm.sh` its commit has, so the merge brings the 0.2.0-aware one.

## The client

`RootConnection` binds at `Application.onCreate` on a background thread, turns each call
into a suspend call on `Dispatchers.IO`, and maps a denied root, a service that doesn't
start in 20 s, or a dead service to `RootUnavailableException`, which the app shows as
S8b. The libsu main shell is used only to start the service; the fallback to it named in
decision 1 isn't built, pending probe P1.
