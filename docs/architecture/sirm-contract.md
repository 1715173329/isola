# `sirm.sh` contract

Status: in force from 2.1 (written 2026-11-29, NA1.a). Decided by:
[ADR-0002](ADR-0002-root-boundary.md). Tests: [`tests/sirm/`](../../tests/sirm/), run by
`./scripts/check.sh`.

`module/bin/sirm.sh` is the root backend of Isola, and the only writer of
`/data/adb/storage-isolation/configuration.json`. This file is the contract between
`sirm.sh` and its callers:

- the 2.x WebUI (`window.ksu.exec`, one root shell per call);
- the 3.0 app's RootService, which runs the copy bundled in the APK;
- people over `adb shell su -c`.

Change this file first, then `sirm.sh` and its tests. CONTROL-API api=1
(isola-engine `docs/architecture/CONTROL-API.md`) is the model for the style.

## 1. Calling

```
sh sirm.sh <command> [args]
```

- It runs as root. As any other user it prints `ERROR=must run as root` and exits 1.
- It runs under Android's `/system/bin/sh` (mksh), and the host tests use dash.
- Arguments are plain words. Package names must match `[A-Za-z0-9._]+`. A
  package argument that doesn't match is skipped, with `SKIP=<arg>`, and is never
  passed to a tool.
- Only `commit` reads stdin. The other commands ignore it.
- `SIRM_TEST_ROOT` is for tests only, and is unset on a device. It puts a directory
  in front of every `/data/adb` path, so the tests can run against a temporary tree.
  It does not change `/data/media/0`, `/proc`, or the system tools.

Files, with `$R` standing for `${SIRM_TEST_ROOT}`:

| Path | What |
|---|---|
| `$R/data/adb/storage-isolation/configuration.json` | The rule file. `sirm.sh` writes it only through §4 |
| `$R/data/adb/storage-isolation/.configuration.json.sirm-tmp` | The temp file of one write. It exists only during a write |
| `$R/data/adb/storage_isolation_rule_manager/` | Isola's data dir, mode 700: backups, stage files, settings, caches |
| `…/backups/configuration-<YYYYMMDD-HHMMSS>[-n].json` | Backups, mode 600. The newest 30 are kept |
| `$R/data/adb/modules/isola_engine/bin/isolad` | The Isola Engine CLI (§3) |

## 2. Output and exit codes

**stdout** holds the reply: `KEY=value` lines, tab-separated records, or raw file
bytes, as listed for each command in §5. **stderr** is not part of the contract.
Android tools sometimes write noise there.

- **Lines.** `KEY` matches `[A-Z_]+`. The value is the rest of the line after the
  first `=`, and it can be empty or contain spaces. A key can repeat. `ADDED`,
  `RULE`, `OBSERVER`, `SERVER_ERROR`, `MOUNT`, `SKIP`, `STOPPED`, `MANAGE` and `NEW`
  are lists, in output order. For any other key, read the first value.
- **Records.** Tab-separated fields, one per line, in the field order listed. A
  field that has no value is `-`.
- **Errors.** `ERROR=<one-line message>` is the last line, and then the exit code is
  1. The message is for people, and its wording is not stable. Read keys, not
  messages.

| Exit | Meaning |
|---|---|
| 0 | Done. The reply is complete |
| 1 | `ERROR=` was printed. For the write commands (§4), the rule file is unchanged unless the reply already has `NEW_SHA=`. A backup can exist if the error came after step 4 |
| 2 | Unknown command. A usage line is printed and nothing was done |
| other | A system tool failed without an `ERROR=` line, for example `force-stop` when the last package fails. Treat it as a failure and read the keys you got |

A caller decides that a call succeeded when the exit code is 0 and there is no
`ERROR=` line. For `apply`, `commit` and `restore`, it also needs `OK=1`.

## 3. Backends

`sirm.sh` picks one backend on each call.

- **Isola Engine.** It is used when `isolad` is executable and `isola_engine` has no
  `disable` or `remove` file. Then `status`, `restart`, `loaded` and `mounts` come
  from `isolad` (api=1), and their replies start with `BACKEND=engine`. An engine
  whose api isn't 1 is reported, not used: `ENGINE_STATE=unsupported` in `status`,
  and an `ERROR=` from `restart`.
  - Engine 0.2.0 and later: a `disable` or `remove` file takes effect at the next
    reboot. While a running engine reports `pending=disable` or `pending=remove`,
    `sirm.sh` stays on the engine. Engine 0.1.0 with either file uses Storage
    Isolation, as in 2.1.
- **Storage Isolation**, Rikka's server, when the engine isn't there. Those four
  commands then use `pidof`, `logcat` and `/proc`, and print no `BACKEND` key.

Every other command does the same thing on both backends. That includes all the
writes: the rule file is the same file on both, and `sirm.sh` writes it the same
way. After a write, the caller asks the backend to load the file with `restart`.

## 4. The write path

`apply`, `commit` and `restore` all use the same steps, in this order:

1. **Size.** The new file must have exactly the announced byte count, or
   `ERROR=size mismatch…`. (`restore` has no count.)
2. **Shape.** The file must not be empty. Its first byte must be `{`, and its last
   byte that isn't whitespace must be `}`. It must contain `"packages"` and
   `"mount_dirs_templates"`. Whitespace after the `}`, such as a trailing newline,
   is allowed and is written as sent.
3. **SHA conflict check.** The caller passes the sha256 of the file it read (`SHA=`
   from `read`, `CONFIG_SHA=` from `status`, or `NEW_SHA=` from its last write). It
   passes `none` when there was no file. If the file on disk is different now, the
   reply is `CONFLICT=1`, then `ERROR=configuration.json changed on disk…`, and
   exit 1. Nothing is backed up, staged or written.
4. **Backup first.** The current file is copied to `backups/` with mode 600, and
   the reply gets `BACKUP=<path>`. With no current file there is no backup and no
   `BACKUP=` key. The backup is in place before step 5 starts.
5. **Temp file, then rename.** The new bytes go to `.configuration.json.sirm-tmp`
   in the same directory. It is set to `chown 0:0`, the current file's permission
   bits (`stat -c %a`; `600` for a new file, or when `%a` isn't three digits), and the
   current file's SELinux label (or `u:object_r:adb_data_file:s0` if the file has
   none), and synced. Then it is renamed over `configuration.json`. If the copy or the rename
   fails, the temp file is removed, the old file stays whole, and the reply is
   `ERROR=`.
6. The reply ends with `NEW_SHA=<sha256 of the installed file>` and `OK=1`.

**Detecting a conflict.** Look for a `CONFLICT=1` line. That is the only signal;
don't parse the message. The right reaction is to `read` again, rebase the edit, and
send it with the new SHA. A size or shape error is never a conflict, because steps 1
and 2 run before step 3.

**Not a lock.** The SHA check and the rename are two steps, not one atomic step.
Two writers that both pass the check at the same moment can both write, and the
second one wins (the first one's file is in its backup). Callers keep one write
in flight at a time.

## 5. Commands

"Writes" lists what a command changes on disk.

### Read only

| Command | Reply | Writes |
|---|---|---|
| `status` | Storage Isolation: `CONFIG_EXISTS=0\|1`, `CONFIG_SHA=<sha\|none>`, `SERVER_PID`, `SERVER_VERSION`, `DAEMON_PID`, `SDK`, `ZYGISK_MODULE=0\|1`, `ZYGISK_VERSION`, `NOTIFY=0\|1`, `WATCH_PID`. Engine: `CONFIG_EXISTS`, `CONFIG_SHA`, `BACKEND=engine`, `ENGINE_API`, `ENGINE_VERSION`, `ENGINE_STATE=running\|standby\|stopped\|refused\|error\|unsupported` (`standby`: engine P8 stepped aside while Storage Isolation's server runs, with `ENGINE_REASON=<reason>` and `ENGINE_DETAIL=<decoded detail>`, such as `server pid 1234`), `SERVER_PID` (isolad's PID; empty unless `running` or `standby`), with `running` or `standby`: `ENGINE_PENDING=-\|disable\|remove` (engine 0.2.0+ only; not `-` means the engine turns off at reboot), `RULES_STATE`, `RULES_TOTAL`, `RULES_ENABLED`, `RULES_ACTIVE`, `RULES_WATCHING`, `RULES_ERROR` (only when set), `HOST_ROOT`, `HOST_ZYGISK`, `HOST_DENYLIST`; with `refused` or `error`: `ENGINE_DETAIL`; then `SI_SERVER_PID` (Rikka's own server, empty when it isn't running; both apply rules at app start, so the UIs warn), `SDK`, `NOTIFY`, `WATCH_PID` | none |
| `read` | `SHA=<sha256>` on the first line, then the file's raw bytes unchanged. `ERROR=` if there is no file | none |
| `apps` | One record per package for user 0: `<user\|system>` `<package>` `<uid>` `<sharedUserId\|->` `<targetSdk>` `<perms\|->` `<firstInstall\|->` `<lastUpdate\|->`. `perms` letters: `R` read storage, `W` write storage, `M` any `READ_MEDIA_*`, `A` All files access | temp files in the data dir, removed |
| `appinfo <pkg>…` | `MANAGE=<pkg> <allow\|deny\|ignore\|default\|…>` (the `MANAGE_EXTERNAL_STORAGE` app-op), `SKIP=` | none |
| `dirs <rel> [1\|2]` | Folders under `/data/media/0/<rel>`, down to the given depth (default 1), hidden ones skipped: records `<rel path>` `<has subfolders 0\|1>`, sorted. `MISSING=1` if `<rel>` isn't there. `ERROR=` for `..`, `.`, `//`, a leading `/`, or a depth other than 1 or 2 | none |
| `loaded` | Storage Isolation: `SERVER_PID=` (empty: the reply ends here), `CONFIG_LOADED=1\|unknown`, `ADDED=<user>:<pkg> <true\|false>`, `OBSERVER=<user>:<pkg> <source>`, `SERVER_ERROR=<log line>`, `LOADED_SOURCE=logcat\|cache\|none`. Engine: `BACKEND=engine`, `SERVER_PID`, `RULES_*`, `HOST_*`, `CONFIG_LOADED=1\|0`, `RULE=<user>:<pkg> <1\|0> <state> <reason>` (every rule, in file order), `ADDED=<user>:<pkg> true` (active rules), `OBSERVER=`, `SERVER_ERROR=`. If the engine isn't running or its api isn't supported, only `BACKEND=engine` and `SERVER_PID=` | Storage Isolation: `loaded.cache` |
| `mounts <pkg>…` | For each running process, Storage Isolation: `MOUNT=<pkg> <pid> <source of /storage/emulated/0 \| ->`. Engine: `MOUNT=<pkg> <pid> <root> <state>` from the primary mount records, or the Storage Isolation format if `isolad` doesn't answer. `SKIP=` | none |
| `backups` | Newest first: records `<path>` `<bytes>` `<mtime, epoch seconds>` | none |
| `show-backup <path>` | The backup's raw bytes. `<path>` must be a `backups/configuration-*.json` path from `backups`, or `ERROR=` | none |
| `new-apps` | `NEW=<pkg>` for each app the watcher found since the last clear | none |

### Writes to the rule file (§4)

| Command | Input | Reply |
|---|---|---|
| `commit <sha> <bytes>` | The new file as **raw bytes on stdin**. The caller closes stdin after the last byte, and `<bytes>` is its exact length | `BACKUP=<path>` (when there was a file), `NEW_SHA=<sha256>`, `OK=1`. Errors: `ERROR=usage…` (a missing SHA, or a byte count that isn't a number), size, shape, `CONFLICT=1`, backup, temp-file write, rename |
| `stage-begin` | none | `OK=1`. It clears `staging.json` and `staging.json.b64` |
| `stage-append <chunk>` | One base64 chunk (`A-Z a-z 0-9 + / =`), appended to `staging.json.b64` | `OK=1`, or `ERROR=invalid base64 chunk` |
| `apply <sha> <bytes>` | The chunks staged since `stage-begin`, decoded | Same as `commit`, plus `ERROR=nothing staged` and `ERROR=base64 decode failed` |
| `restore <path> [<sha>]` | A backup path from `backups` | Same as `commit`, with no size step. Without `<sha>` the conflict check is skipped, so callers always pass it |

`commit` and `stage-begin` + `stage-append`… + `apply` install the same bytes, and
give the same backup, `NEW_SHA` and keys. The tests check this byte for byte.
`commit` stages into its own `commit.<pid>.json` in the data dir and removes it when it
exits, whatever the outcome. So it never touches a WebUI stage that is in progress.

### Other writes and actions

| Command | Reply | Writes |
|---|---|---|
| `backup` | `BACKUP=<path>`, or nothing when there is no file | a backup |
| `restart [n]` | Storage Isolation: kills the server so its daemon respawns it, and waits for up to `n` "Added package" lines. `OLD_PID`, `NEW_PID`, `CONFIG_LOADED=0\|1`, `ADDED=`, `OBSERVER=`, `SERVER_ERROR=`, `OK=1`. `ERROR=` if the daemon isn't running, or the server isn't back within 15 s. Engine: starts `isolad` if it is stopped (0.2.0+: `isolad start`; 0.1.0: `isolad daemon` as its `service.sh` did), then reloads: `BACKEND=engine`, `OLD_PID`, `NEW_PID`, `RULES_*`, `HOST_*`, then the `loaded` engine records, then `OK=1` | Storage Isolation: `loaded.cache` |
| `force-stop <pkg>…` | `STOPPED=<pkg>` for each app stopped for user 0, `SKIP=` | none (it stops apps) |
| `notify on\|off` | `NOTIFY=0\|1`, `WATCH_PID` | `settings`; `on` starts the watcher and clears `known-apps` |
| `watch-start` | `WATCH_PID` | starts the watcher when `notify` is on |
| `watch` | Internal. It is the watcher loop, started by `watch-start` and `service.sh`, and it runs until `notify` is off | `watch.pid`, `known-apps`, `new-apps`; it posts notifications |
| `scan-new` | Internal: one pass of the watcher's scan, for the host tests. A new app without a rule goes to `new-apps` and is announced: first as an explicit broadcast to the native app (`am broadcast -a io.github.nongfsq.isola.action.NEW_APP -n io.github.nongfsq.isola/.NewAppReceiver --include-stopped-packages --es package <pkg>`, which answers `result=1` when it posted, NA4.a); otherwise, with `result=0` or no app, the shell's notification as in 2.x | `known-apps`, `new-apps` |
| `new-apps-clear [pkg…]` | `OK=1` | `new-apps` |

## 6. Stability

**Stable.** It changes only with a new major version of Isola, and callers are
updated in the same release.

- Command names, arguments and their order. Stdin is read only by `commit`.
- Every key listed in §5, with its meaning and its value format.
- The field order of every record kind.
- The exit codes in §2, `CONFLICT=1`, and the order of the write steps in §4.
- The paths in §1.

**Additive only.** A minor release can make these changes, and callers must accept
them.

- New commands.
- New keys in any reply. Callers ignore keys they don't know.
- New trailing fields in a record. Callers read fields by position and ignore extra
  ones.
- New values for the state keys `ENGINE_STATE`, `RULES_STATE`, `LOADED_SOURCE`, the
  `RULE` state and reason, and `MOUNT` state. Callers treat a value they don't know
  as "not OK, show it as text". `CONFIG_LOADED` gained `unknown` this way in 2.1.
- Optional trailing arguments, if leaving them out keeps the old behaviour.

**Not part of the contract:** the text after `ERROR=` and `SERVER_ERROR=`, anything on
stderr, the usage line, the timing of `restart`, and file names inside the data dir
apart from `backups/`.

## 7. What the tests cover

`tests/sirm/run.sh` (with `write.sh`) runs `sirm.sh` under dash. It uses stubs for `id`,
`pidof`, `logcat`, `sha256sum`, `chown`, `chcon`, `ls -Z`, `cp`, `mv` and `base64`, so
no device and no root are needed.

- `commit`: the happy path. That checks the backup is taken before the rename; the
  write goes through the temp file and a rename (new inode); `chown 0:0`; the
  original label; the mode kept (600, 666 and 644 cases, and 600 for a new file); and
  that no temp or stage file is left.
- `commit` and `apply` with a stale SHA, and `commit` after another writer changed
  the file: `CONFLICT=1`, and nothing is written.
- A trailing newline, through `commit` and through `apply`.
- `commit` against stage, append and apply, byte for byte.
- `commit` with a short input, a bad shape, an empty file, and a missing byte count.
- A failed temp-file copy, and a failed rename.
- A missing file, with `none` as the SHA.
- A WebUI stage that is in progress when `commit` runs.
- `stage-append` with a bad chunk, and `apply` with nothing staged.
- `restore`: a conflict, a success, and a path outside `backups/`.
- `loaded` and `restart` on the Storage Isolation backend.

The tests don't cover:

- `status`, `apps`, `appinfo`, `dirs`, `mounts`, `backups`, `show-backup`,
  `force-stop`, the watcher, and the engine backend. These need Android tools, and
  were checked on the AVD in `docs/evidence/engine-control-api-2026-11-28.md`;
- mksh. The host has none, so the AVD run in
  `docs/evidence/na1a-sirm-commit-2026-11-29.md` checks it.
