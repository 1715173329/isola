# The writer differential gate after "keep the rule file's mode" (emulator-5556)

Date: 2026-11-30 (04:21 UTC) · Build: main `236346a` (ADR-0002 Amendment 2) · Harness:
`tests/kwriter/run-avd.sh` with `diff.sh`.

**Run and scope.** The owner approved this run in the coordinator session ("A：改成保留原权限",
with a rerun of the differential test on 5556 using fictional data). The harness takes the
lock and works only in a temp root under `/data/local/tmp`. It writes nothing under
`/data/adb`.

- **kwriter.jar sha256:** `9c4f24c2…71cc898`
- **sirm.sh sha256:** `ea3ec15e…91d88ba`

## Result
**41 pass, 0 fail.** These are the 38 earlier cases plus three new ones. The harness
compares the rule file, the backup, owner, mode, label and reply between `sirm.sh commit`
and `InProcessRuleWriter.commit`.

| New case | Start | Both writers leave |
|---|---|---|
| `ok_mode_666` | 666, as Storage Isolation creates it | 666 |
| `ok_mode_4666` | 4666, so `%a` has four digits | 600 |
| `ok_mode_044` | 044, so `%a` has two digits | 600 |

`ok_owner_mode`, which starts at 1000:1000 with mode 644, now leaves root:root with mode
644. Before Amendment 2 it left mode 600.

## Timing (unchanged)
| Writer | Median | p95 |
|---|---|---|
| `sirm.sh commit` | 93 ms | 111 ms |
| Kotlin writer, warm | 2.4 ms | 2.9 ms |

The Kotlin writer's cold commit took 4.5 ms.

## Exit checks
- Nothing changed under `/data/adb`, and the rule-file paths are unchanged (seed
  `743c3069…`).
- The temp dir was removed, and no harness process is left.
- `boot_completed=1`.

## Not checked
- A real Storage Isolation file at 666 on a phone. On the Pixel 7, the live file is off
  limits.
- The official app's behaviour.
