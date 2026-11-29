# ADR-0002: Root boundary: one RootService, and `sirm.sh` as the only writer

Status: **proposed** 2026-11-29 (NA1.a), for review at merge. Decisions 1 and 2 carry
out ADR-0001's accepted "Root boundary" and "Writes stay in `sirm.sh`" decisions.
Decision 3 narrows ADR-0001's `commit` row to the write alone, and that is the new
choice to review.
Type: existing-system refactor (root boundary and rule-file write path).
Contract: [`sirm-contract.md`](sirm-contract.md). Tests: [`tests/sirm/`](../../tests/sirm/).
Evidence: [`docs/evidence/na1a-sirm-commit-2026-11-29.md`](../evidence/na1a-sirm-commit-2026-11-29.md).

## Context

The 3.0 app (ADR-0001) needs root for three things:

- reading and writing `/data/adb/storage-isolation/configuration.json`;
- talking to the backend (`isolad`, or Rikka's server through `sirm.sh`);
- a few system queries: app-ops, `/proc/<pid>/mountinfo`, and `/data/media/0`.

The invariants in `AGENTS.md` for the write are a SHA conflict check, backup first,
a temp file and rename, `root:root` with mode 600, and the original SELinux label.
2.x has them in one place, `sirm.sh`, which the WebUI drives in six shell calls per
write (`stage-begin`, the `stage-append` chunks, `apply`). The 2.x WebUI keeps
working through 2.1, and the module keeps shipping `sirm.sh` for it and for `adb`.

## Decisions

Each: selection · why · rejected · revisit when.

### 1. One libsu RootService is the app's only root path
- **Selection.** The app binds one libsu `RootService` (a root process started
  through `su`, bound over AIDL) and makes every root call through it. No other app
  code runs `su`, opens a root shell, or touches `/data/adb`. The one fallback is
  libsu's main shell when the service can't start (ADR-0001), and it runs the same
  `sirm.sh` commands.
- **Why.** It is one audited entry point for root. Each call is a Binder call
  (about 0.1 ms), not a new shell (tens of ms each). Bytes and exit codes cross AIDL
  as values, so there is no quoting or base64 layer.
- **Rejected.** See Options A2 to A4.
- **Revisit when.** Probe P1 (NA1.d) shows RootService can't start under KernelSU
  Next or Magisk.

### 2. `sirm.sh`, bundled in the APK, is the only writer of the rule file
- **Selection.** The RootService reads the rule file directly (java.io, sha256 in
  `MessageDigest`), but never writes it. It writes by running `sh <bundled
  sirm.sh> commit <sha> <bytes>` and streaming the new file to stdin. The APK
  carries `sirm.sh` as an asset, from the same source file as the module zip
  (ADR-0003 packaging), so the app and the script it runs always come from one
  release.
  - The RootService copies the asset into a directory that only root can write.
    It checks the copy's sha256 against a value fixed at build time before each
    run. NA2 picks the directory.
  - `restore` goes through `sirm.sh restore`. The engine and legacy calls follow
    ADR-0001's root service table.
- **Why.** The data-safety rules live in one implementation, which the host tests
  check (`tests/sirm/`), the WebUI uses, and `adb` users use. Java can't set the
  SELinux label without `chcon` or xattr calls, so a Kotlin writer would still
  shell out.
- **Rejected.** See Options W2 and W3.
- **Revisit when.** `commit` costs more than 100 ms p95 on the Pixel (ADR-0001), or
  the engine gains a supported write command in its control API.

### 3. `commit <sha> <bytes>` takes the new file as raw bytes on stdin
- **Selection.** `commit` is one call that does what stage-begin, stage-append and
  apply do. The expected SHA and the exact byte count are arguments, and the file
  comes on stdin; the caller closes stdin after the last byte. It runs the same
  `install_checked` steps as `apply`: size, shape, SHA conflict check, backup, temp
  file, `chown 0:0`, mode 600, the original label, then rename. So the output keys
  are the same, and the result is byte-identical (tested). It stages into its own
  per-process file, which it removes on exit, so a WebUI stage in progress is not
  touched. `stage-begin`, `stage-append` and `apply` are unchanged for the WebUI.
- **Why stdin.** It has no argument-length limit (Linux caps one argument at
  128 KiB, which is why the WebUI sends 60 000-character chunks). It is
  binary-safe with `ProcessBuilder`, needs no encode or decode step, and no file
  sits on disk for another process to swap. The byte count catches a stream that
  was cut short. Without it, a half-written stdin could pass the shape check.
- **Why the write only.** ADR-0001's sketch had `commit(expectedSha, bytes, restart,
  stopPkgs)` do the reload and force-stop in the same process. This ADR keeps
  `commit` to the write. The RootService calls `restart` (or `isolad reload` through
  `engine()`) and `force-stop` next, as separate calls.
  - `commit`'s exit code and keys then describe the write alone. A saved file is
    never reported as failed because a reload failed, and the UI can show "Saved"
    and "Applied" as two states.
  - The extra cost is one more `sh` process, a few tens of ms, behind an
    optimistic UI.
  - Revisit when P1 or NA5 shows that this second process breaks the apply budget.
    Then add optional trailing arguments to `commit`, which is an additive change
    under the contract's §6.
- **Rejected.** See Options I2 to I4.

### 4. Conflicts are reported, not locked
- **Selection.** A caller detects a conflict by the `CONFLICT=1` line (exit 1).
  Nothing is backed up, staged or written in that case. It then reads again,
  rebases its edit, and retries with the new SHA. The app keeps one write in
  flight at a time.
- **Why.** That's 2.x behaviour, and the official app and the WebUI don't take a
  lock. A lock file left behind by a killed process would block every later write.
- **Rejected.** A `mkdir` lock in the data dir: a stale lock blocks the WebUI, and
  the window it closes is milliseconds wide between two Isola writers.
- **Revisit when.** Two Isola writers can run at once on one device, for example
  if a 3.x module still ships the WebUI next to the app.

## Options considered

### Root path (decision 1)

| | Option | Verdict |
|---|---|---|
| A1 | **libsu RootService over AIDL**, plus `sirm.sh` for writes | **Chosen** |
| A2 | `su -c` per call, the 2.x cost model | Rejected. A new root shell per call is what made the WebUI slow (ADR-0001 Context) |
| A3 | libsu main shell only (`Shell.cmd`) as the primary path | Kept as the fallback only. It is a text protocol over one shell, so binary data needs quoting or base64, and calls are serialized |
| A4 | A custom Isola root daemon with its own socket | Rejected. One more boot-time process, with its own authentication of callers, for no gain over a service bound to the app |

### Writer (decision 2)

| | Option | Verdict |
|---|---|---|
| W1 | **`sirm.sh` bundled in the APK** (same file as the module's) | **Chosen** |
| W2 | Reimplement the write in Kotlin in the RootService | Rejected. Two implementations of the data-safety rules, and the SELinux label still needs `chcon` |
| W3 | Run the module's installed `sirm.sh` | Rejected as the primary path. The module and the APK can be updated apart, which gives version skew between the app and the contract it codes to. The bundled copy comes from the same release |
| W4 | Write through `isolad` | Not available. CONTROL-API api=1 has no write command, and the Storage Isolation backend needs `sirm.sh` anyway |

### `commit` input (decision 3)

| | Option | Verdict |
|---|---|---|
| I1 | **Raw bytes on stdin, plus SHA and byte count as arguments** | **Chosen** |
| I2 | The whole file as one base64 argument | Rejected. One argument is capped at 128 KiB, and base64 adds a third |
| I3 | A path to a file the app wrote | Rejected. The file can change between the check and the copy, a stray file can be left behind, and it needs a directory both sides can reach |
| I4 | Base64 on stdin | Rejected. It adds a third to the size and a decode step, and buys nothing, because stdin over `ProcessBuilder` is binary-safe |

## Consequences

- `docs/architecture/sirm-contract.md` is the interface. A change to `sirm.sh`
  output updates that file and `tests/sirm/` in the same change, and follows its
  stability rules (§6).
- `./scripts/check.sh` runs the host tests, so a change that breaks a write
  invariant fails the gate.
- The RootService's `commit()` maps the result as follows:
  - `OK=1` gives the new SHA;
  - `CONFLICT=1` is a conflict;
  - any other `ERROR=` is a failure, and the rule file is unchanged unless the
    reply already has `NEW_SHA=`.
- Packaging (ADR-0003) ships one `sirm.sh` in both the module zip and the APK, and
  checks that they are identical.
- Not covered by this ADR when it was written: the AIDL interface itself, and where
  the bundled script is copied to. NA2 settled both; see the next section.

## NA2 follow-through (2026-11-29)

Built in `android/root/` by the first vertical slice. These carry out decisions 1–4;
nothing in them changes a decision above.

- **The interface.** `IIsolaRoot.aidl`, version 1, with structured parcelables
  `RulesBlob` and `ExecResult` (exit code, raw stdout and stderr bytes). Calls:
  `readRules()`, `backend()` (`sirm.sh status`), `engine(command)`, `commit(sha, bytes)`
  and `reload(n)` (`sirm.sh restart <n>`). Calls are only added, never changed, and
  `VERSION` goes up with each addition (ADR-0001's `legacy`, `listDirs`, `backups`,
  `mounts` and `manageStorageOps` come with NA3).
- **Narrow calls, checked in the root process.** `engine` runs only `status`, `rules` or
  `version`; anything else is refused with exit 2 and nothing runs. `commit` refuses a
  SHA that isn't 64 lower-case hex digits or `none`. No call takes a free-form command.
  Commits and reloads are serialised in the root process as well as in the app.
- **Where the bundled script goes.** `/data/adb/storage_isolation_rule_manager/app/sirm.sh`,
  inside Isola's own data dir (mode 700, root-only, sirm-contract §1). The file is mode
  600 and only ever run as `sh <file>`. The build writes the asset's sha256 into the
  generated `BundledSirm`; before every run the service compares the installed copy
  with it and reinstalls it by temp file and rename when it differs. The name is not
  part of the contract (§6).
  - Rejected: the app's private files dir (the app uid could swap the script under the
    root process), and passing the script with `sh -c` (no file at all, but it changes
    `$0`, which `watch-start` uses, and moves away from the decision 2 text).
- **The client.** `RootConnection` binds at `Application.onCreate` on a background
  thread, turns each call into a suspend call on `Dispatchers.IO`, and maps a denied
  root, a service that doesn't start in 20 s, or a dead service to
  `RootUnavailableException`, which the app shows as S8b. The libsu main shell is used
  only to start the service; the fallback to it named in decision 1 isn't built, pending
  probe P1.
