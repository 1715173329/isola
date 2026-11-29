# NA2w: the Kotlin rule-file writer against `sirm.sh commit`

Date: 2026-11-29 · decision: [ADR-0002](../architecture/ADR-0002-root-boundary.md)
Amendment 1 · contract: [`sirm-contract.md`](../architecture/sirm-contract.md) §4 · All
data below is fictional.

Status: phase A. The writer and the differential test are done, and every case matches
on the AVD. The app still writes through `sirm.sh`. The switch to the Kotlin writer
comes in phase B, after NA2 merges: then the writer implements NA2's `RuleWriter`, and
this test runs again.

## What was built

- `android/core/.../core/writer/` (pure Kotlin, JVM-tested):
  - `KotlinRuleWriter` does `sirm.sh commit`'s steps in the same order: usage,
    `ensure_dirs`, size, shape, the SHA check, the backup, the temp file, rename.
  - `RuleShape` holds the `check_json_shape` checks. `BackupPolicy` holds the backup
    name, the `-n` suffix loop and `ls -1t` retention of 30.
  - `WriteReply` gives the same `KEY=value` lines and exit code as `sirm.sh`, with the
    same messages.
  - `WriterFs` keeps the system calls behind an interface.
- Durability: `fsync` of the backup, of `backups/`, of the temp file, and of the rule
  directory after the rename. There is no global `sync`.
- `android/root/.../root/writer/OsWriterFs.kt`: `WriterFs` over `android.system.Os`.
  It compiles in `:root` once NA2's module is on main. Until then the harness builds it.
- `tests/kwriter/`: the differential test, which stays in the suite.
  - `build.gradle.kts` dexes the writer and a CLI (`DiffMain.kt`) against `android.jar`.
  - `diff.sh` runs as root under mksh.
  - `run-avd.sh` runs on the host under `emu_lock` and does the exit checks.
  - The writer runs through `app_process` under `su`, so no APK and no root grant are
    needed.
- JVM tests (`KotlinRuleWriterTest`, `BackupPolicyTest`, on `MemoryWriterFs` with failure
  injection) check:
  - the order of the steps, the reply, and the owner, mode and label;
  - conflicts, size, usage and shape errors;
  - a failed create, write, fsync, rename or backup;
  - the backup name, retention, a stale temp file, and the default label.

Deliberate differences from `sirm.sh`. Neither can happen in a working tree, and
neither changes a passing case:

- A failed `fsync` of the temp file fails the write. `sirm.sh` ignores the result of
  `sync`.
- A backup cut short by an error is removed. `cp` would leave the partial file.

Also, `sirm.sh` stages stdin into `commit.<pid>.json` and then removes it. The Kotlin
writer holds the bytes in memory instead, so the end state is the same.

## How the test compares

`diff.sh` builds each case's starting tree twice under
`/data/local/tmp/na2w-kwriter/work/<case>/`, once for each writer. It runs
`SIRM_TEST_ROOT=<tree> sh sirm.sh commit <sha> <len> < input` on one tree and
`app_process … DiffMainKt commit <tree> <sha> <len> < input` on the other. Then it
compares one snapshot of each tree:

- the exit code and the reply. The tree path becomes `$R`, and the backup timestamp
  becomes `TS`. A separate check confirms that each timestamp falls within that run, in
  the device's local time;
- for every file and directory: its type, mode, `uid:gid` and SELinux label;
- for every file: its size and sha256;
- for every file in `backups/`: its mtime and atime, to the microsecond.

Two notes on the comparison:

- **Times are compared to the microsecond, not the nanosecond.** `android.system.Os`
  has no `utimensat` or `futimens`, so the writer sets the backup's times through
  `java.nio`, and libcore keeps microseconds there: `.123456000` where `cp -p` keeps
  `.123456789`. Sitting 1 showed this, in 16 cases. Times are not part of the
  ADR's gate, which is the rule file, the backup, the owner, the mode, the label and
  the outcome. The control centre accepted microsecond precision for the extra time
  check. The difference could reorder `ls -1t` retention only between two backups
  whose times fall in the same microsecond.
- Failures are injected with `chattr +i`, only on files in the temp tree. The rule
  directory is made immutable for a failed temp write, the rule file for a failed
  rename, and `backups/` for a failed backup. Both writers get the same flags.

## AVD run

Two sittings on `emulator-5556` (`isola_pixel8_api36_b`, API 36, Magisk 31.1), each
under `emu_lock emulator-5556`, with the Isola control centre's all-clear.

- Sitting 1 (`47ccdd6`) matched on every gate item. It "failed" 16 cases on the extra
  time check described above, and two exit checks gave false readings: the `lsattr`
  filter matched directory headers, and `pgrep` matched its own wrapper. All of these
  were fixed in `5a9d691` and `bbf7880`.
- Sitting 2 (`bbf7880`; `kwriter.jar` sha256 `4bfde72e…`, `sirm.sh` sha256 `bb2fd3a4…`):

```
shell: @(#)MIRBSD KSH R59 2020/10/31 Android; id: 0; sdk: 36; context: u:r:magisk:s0; TZ: PST
mount: /dev/block/dm-54 /data ext4 rw,seclabel,nosuid,nodev,noatime,…
PASS ok_newline            PASS ok_no_newline         PASS ok_trailing_blanks
PASS ok_sample             PASS ok_pretty_2space      PASS ok_crlf_tabs
PASS ok_same_bytes         PASS ok_nul_byte           PASS ok_dirs_755
PASS ok_label_custom       PASS ok_owner_mode         PASS ok_stale_tmp
PASS ok_name_collision     PASS ok_prune              PASS ok_prune_self
PASS missing_none          PASS missing_with_sha      PASS conflict_stale
PASS conflict_uppercase    PASS conflict_none         PASS size_short
PASS size_long             PASS size_leading_zero     PASS usage_no_sha
PASS usage_len_text        PASS usage_no_len          PASS shape_empty
PASS shape_array           PASS shape_leading_space   PASS shape_trailing_comma
PASS shape_formfeed        PASS shape_no_packages     PASS shape_no_templates*
PASS fail_temp_write       PASS fail_rename           PASS fail_backup
PASS fail_data_dir
RESULT pass=37 fail=0
== exit checks
changed under /data/adb during the run (find -newer the start marker): (none)
immutable entries left in the temp dir: 0
rule-file paths on the device: unchanged
temp dir removed: yes
harness processes left: 0
boot_completed: 1; adb: device
```

The cases cover the brief's list:

| Brief's case | Test cases |
|---|---|
| success | `ok_*` (15 cases), including `dev/sample-configuration.json` and the `:core` fixtures with CRLF, tabs and trailing blanks |
| stale SHA | `conflict_stale`, `conflict_uppercase`, `conflict_none` |
| missing file with SHA `none` | `missing_none` (created, default label, no backup); also `missing_with_sha` |
| size mismatch | `size_short`, `size_long`, `size_leading_zero` (`sirm.sh` compares as text) |
| bad shape | `shape_*` |
| trailing newline | `ok_newline`, `ok_trailing_blanks`, `ok_crlf_tabs` |
| failed temp write | `fail_temp_write` |
| failed rename | `fail_rename` |
| beyond the brief | `fail_backup`, `fail_data_dir`, `ok_prune`, `ok_prune_self`, `ok_name_collision`, `ok_stale_tmp`, `ok_owner_mode`, `ok_label_custom` |

Details:

- `ok_prune`: 5 backups have the same time, and `ls -1t` breaks the tie by name.
- `ok_prune_self`: the new backup has the oldest time, so it is pruned at once in both
  writers, and `BACKUP=` names a file that is gone.
- `ok_owner_mode`: a 1000:1000 file with mode 644 gives a backup that keeps 1000:1000
  at mode 600, and a new root:root 600 rule file.
- Labels: backups take `backups/`'s default label in both writers (`cp -p` keeps no
  label), and the new rule file takes the old file's label.

\* `shape_no_templates` used `escapes.json`, which starts with a space. It therefore
tested the first-byte check, not the missing `"mount_dirs_templates"`. The JVM test
covers that error path. The suite now has a real no-templates fixture, and the old case
is renamed `shape_escapes_leading_space`. Both run in the phase B sitting.

## Timings (sitting 2, AVD)

| Writer | How | Median | p95 | Max |
|---|---|---|---|---|
| `sirm.sh commit` | one `sh` per commit, 30 runs, timed with `date +%s%N` from mksh | 89 ms | 142 ms | 142 ms |
| Kotlin | one long-lived process, commits 11–100, `System.nanoTime` | 2.5 ms | 3.3 ms | 5.4 ms |
| Kotlin | the first commit in a new process (cold) | 4.0 ms | | |

The Kotlin writer is below the ADR's 5–15 ms target, with four `fsync`s per commit on
the AVD's ext4. The Pixel's f2fs and real flash are not measured.

## Not covered

- The writer inside the app's RootService (libsu, a Binder thread), and NA2's
  `RuleWriter` interface. These come in phase B.
- The Pixel, KernelSU Next, and f2fs.
- A real `/data/adb/storage-isolation`: every write went to temp trees under
  `/data/local/tmp`, where new files get `shell_data_file`, not `adb_data_file`.
- Storage Isolation or the engine loading the written file: the server's "Added
  package" lines in logcat, and the mounts in `/proc/<pid>/mountinfo`.
- Power loss between the steps, so whether the `fsync`s are enough on f2fs.
- A failed `fsync`, and a backup cut short. These can't be injected on the device, so
  only the JVM tests cover them.
