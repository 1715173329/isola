# NA1.a: `sirm.sh commit`, the write-path tests, and the contract

Date: 2026-11-29 · native plan NA1.a (dossier W3 and W5) · All data below is fictional.
Contract: [`docs/architecture/sirm-contract.md`](../architecture/sirm-contract.md).
Decision: [ADR-0002](../architecture/ADR-0002-root-boundary.md) (proposed).

## Change
- `module/bin/sirm.sh`:
  - New `commit <sha> <bytes>`. The file comes raw on stdin. It stages into a
    per-process `commit.<pid>.json` in the data dir, removed on exit, and runs the
    same write steps as `apply`. Reply: `BACKUP=`, `NEW_SHA=`, `OK=1`, or `CONFLICT=1`
    and `ERROR=`.
  - `apply`'s size, shape, SHA, backup and install steps moved into
    `install_checked`, which `apply` and `commit` share. `apply`'s behaviour and
    output are unchanged, and `stage-begin` and `stage-append` are untouched.
  - `install_file` now removes the temp file when the copy into it fails. Before, a
    short write could leave `.configuration.json.sirm-tmp` behind, though the rule
    file stayed whole.
- `tests/sirm/write.sh`, sourced by `tests/sirm/run.sh`: 15 write-path cases. They
  stub `chown`, `chcon`, `ls -Z`, `cp`, `mv` and `base64`, so they can see the
  owner, the label, the order of the backup and the rename, and inject a failed
  copy or rename.
  - macOS `base64` reads a file only with `-i`, so the stub maps toybox's
    `base64 -d <file>` onto it.
- `scripts/check.sh`: one step runs `tests/sirm/run.sh`, and shellcheck now also
  covers the two test files.

## Host tests
`./scripts/check.sh` passes (OK). The test step:

```
sirm.sh host tests (shell: /bin/dash)
ok   logcat present writes the cache
ok   logcat rotated, cache hit
ok   PID changed gives unknown
ok   SHA changed gives unknown
ok   lines from an older server only give unknown, no cache
ok   server not running prints only SERVER_PID=
ok   restart writes the cache that loaded reads
ok   commit writes by backup, temp file and rename
ok   commit with a stale SHA writes nothing
ok   commit after another writer changed the file writes nothing
ok   apply with a stale SHA writes nothing
ok   a trailing newline is accepted and kept
ok   commit equals stage-begin, stage-append and apply byte for byte
ok   commit with fewer bytes than announced writes nothing
ok   commit refuses an empty or non-object file
ok   commit without a byte count is a usage error
ok   a failed temp-file write leaves the file whole
ok   a failed rename leaves the file whole
ok   commit with SHA none creates a missing file
ok   commit leaves a WebUI stage in progress alone
ok   stage-append rejects a bad chunk; apply needs a stage
ok   restore checks the SHA and backs up first
138 passed, 0 failed
```

That's 22 cases and 138 checks, up from 7 cases and 59 checks after S5. It also passes
with `SIRM_SH=/bin/sh`, which is macOS bash 3.2 in sh mode.

**The tests catch real breaks.** Each break below was made in a scratch copy of
`sirm.sh`, and the suite fails on every one:

| Break | Cases that fail |
|---|---|
| Backup after the write instead of before | 3 |
| No SHA check | 3 |
| Temp file not removed after a failed copy | 1 |
| Write in place instead of a rename | 2 |
| No `chcon` | 2 |
| No cleanup trap in `commit` | 4 |
| `commit` reads only 20 bytes of stdin | 10 |

## AVD run
Script: [`na1a-sirm-commit-2026-11-29.sh`](na1a-sirm-commit-2026-11-29.sh).

**Setup**
- AVD `emulator-5554`: `google/sdk_gphone64_arm64/emu64a:16/BE4B.251210.005`,
  userdebug, API 36, Magisk root. `/system/bin/sh` is `@(#)MIRBSD KSH R59 2020/10/31
  Android`.
- The whole sitting ran in one host bash process holding the engine project's
  `emu_lock emulator-5554`. The Isola control centre cleared it.
- `sirm.sh` and the script were pushed to `/data/local/tmp/na1a-sirm/`, and run as
  root with `SIRM_TEST_ROOT=/data/local/tmp/na1a-sirm/root`.
- The fixture starts as `root:root 600 u:object_r:adb_data_file:s0`, with fictional
  rules.
- No install, no reboot, no server restart, and nothing written under `/data/adb`.

**Runs.** There were two sittings, 2026-11-29 11:13 and 11:14. In the first one the
parity step failed before it reached `sirm.sh`, because toybox has no `fold`. The
script now cuts the chunks with `cut -c`. The second sitting:

| # | Case | Result |
|---|---|---|
| 1 | `commit <sha> <bytes> < new.json`, which ends in a newline | `BACKUP=…/backups/configuration-…json`, `NEW_SHA=ad2bb758…`, `OK=1`, exit 0. The file is `-rw------- root root u:object_r:adb_data_file:s0` and equals the input byte for byte, newline included. The backup equals the old file, and no temp file is left. PASS |
| 2 | `commit 000…0 …` (stale SHA) | `CONFLICT=1`, then `ERROR=configuration.json changed on disk…`, exit 1. The file is unchanged. PASS |
| 3 | The same start with `stage-begin`, 60-character `stage-append` chunks, and `apply` | `BACKUP=`, the same `NEW_SHA=ad2bb758…`, `OK=1`. The file is byte-identical to the result of `commit`. PASS |
| 4 | 20 `commit` runs, alternating two files, each with the current SHA | min 81 ms, median 96 ms, p95 109 ms, max 113 ms. The first sitting gave 82, 91, 110 and 110 |

The cost is measured in a root shell that is already running. It covers one `sh
sirm.sh commit` process plus one `wc` in the timing loop, and no `su`. ADR-0001
says to revisit at 100 ms p95 on the **Pixel**. The AVD is an emulator, so it doesn't
decide that, but it is close. Each commit runs `sync` twice, `sha256sum` twice, `ls
-Z`, `cp` three times, `chcon`, and the backup prune. P1 (NA1.d) measures `commit` on
the Pixel, and that is where it gets decided.

**Cleanup.** These checks ran inside the locked process before it released the lock,
and both sittings gave the same result:
1. `/data/local/tmp/na1a-sirm` is gone ("No such file or directory").
2. There's no `sirm.sh` anywhere under `/data/local/tmp`.
3. `sys.boot_completed` is 1.
4. The `pm list packages` hash is unchanged, `/data/adb/modules` is unchanged
   (`isola_engine`, `storage_isolation_rule_manager`), and `find /data/adb -newer
   <marker>` found nothing.

## Not checked
- `sirm.sh` under mksh beyond `commit`, `stage-begin`, `stage-append` and `apply`.
  The host has no mksh, so the rest of the suite ran under dash only.
- The engine backend, and the commands that need Android tools (`status`, `apps`,
  `dirs`, `mounts`, `force-stop`, the watcher). They are unchanged here, and the
  last device check was `engine-control-api-2026-11-28.md`.
- The WebUI on the phone, the server's "Added package" lines in logcat, and mounts in
  `/proc/<pid>/mountinfo`. No Pixel was used, and nothing was written under
  `/data/adb` on any device.
- `commit` from a RootService. That's NA1.d (probe) and NA2.
