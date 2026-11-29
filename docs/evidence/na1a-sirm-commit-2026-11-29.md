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

- It runs as root under Android's mksh, with `SIRM_TEST_ROOT=/data/local/tmp/na1a/root`.
- It covers: one `commit`; a stale SHA; stage, append and apply compared with
  `commit`; and 20 timed `commit` runs.
- Nothing under `/data/adb`.

**Status: waiting.** The AVD all-clear was asked of the Isola control centre on
2026-11-29, and no answer had come when this was committed.

## Not checked
- `sirm.sh` under mksh: the host has none. The AVD run above covers this once it
  happens.
- The engine backend, and the commands that need Android tools (`status`, `apps`,
  `dirs`, `mounts`, `force-stop`, the watcher). They are unchanged here, and the
  last device check was `engine-control-api-2026-11-28.md`.
- The WebUI on the phone, the server's "Added package" lines in logcat, and mounts in
  `/proc/<pid>/mountinfo`. No Pixel was used, and nothing was written under
  `/data/adb` on any device.
- `commit` from a RootService. That's NA1.d (probe) and NA2.
