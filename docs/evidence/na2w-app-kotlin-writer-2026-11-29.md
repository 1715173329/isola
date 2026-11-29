# The app commits through the Kotlin writer (emulator-5556)

Date: 2026-11-29 · Build: main `9dbc671`, the na2w merge, where the root service's default
writer is `InProcessRuleWriter` · Script: [`na2/na2-roundtrip.sh`](na2/na2-roundtrip.sh),
unchanged from NA2.

The owner approved this run in the coordinator session ("合并后马上测"), with the same scope
as NA2's round trip:
- emulator-5556 only;
- the app and its test APK installed, then removed;
- a temporary Magisk policy row (30 min);
- one self-isolating rule, flipped off, Undone, and the file restored to the seeded file;
- the sitting's own backups deleted;
- no reboot, no module change.

The control centre ran it in one locked sitting.

## Did the app take the Kotlin path?
Yes. The app logged each commit's time in the root process (`IsolaTiming`):

| Commit | `root_us` |
|---|---|
| A, isolate | 8741 |
| B, off | 8357 |
| B, Undo | 3104 |

These are 3–9 ms. NA2's run with the `sirm.sh` writer measured 200–310 ms
(`na2-slice-2026-11-29.md`). The `sirm.sh` path can't run in under 10 ms: it starts
`sh` and about 10 tool processes.

## Round trip
| Step | Result |
|---|---|
| Seed before | `743c3069…efba457`, root:root 600 `adb_data_file`, `rules state=ok total=4 enabled=3 active=2` |
| A: isolate the app itself | pill "Applied"; new sha `7b97b899…` matches the file; backup equals the seed; root:root 600 with the label; `isolad rules`: the rule is active |
| A: bytes | equal to 2.1's output with the file's trailing newline kept (the known, intentional difference) |
| B: off, then Undo | 2 writes; the file is the "on" file byte for byte |
| C: restore and restart | `NEW_SHA` = the seed; `CONFIG_LOADED=1`, `RULES_ACTIVE=2`; no rule left for the app |
| Compose UI tests | OK (11) |
| RootTimingTest | `readState` p50 785 µs app / 252 µs root, p95 1021 / 428; `engine.rules` p50 615 / 118, p95 738 / 156 |

## Exit checks (in the lock, before release)
- The app and test package are uninstalled, and no policy row is left for uid 10230. The
  policies table matches its state before the sitting.
- Rule file sha equals the seed, `743c3069…efba457`. The final rules line again reads
  `state=ok total=4 enabled=3 active=2`.
- The 4 backups the sitting made were removed by exact name. The backup dir matches its
  state at the start (empty).
- The app's `sirm.sh` copy is gone. `/data/local/tmp` is clean.
- `boot_completed=1`. Modules: isola_engine and storage_isolation_rule_manager, as before.
- The engine has no rule for the app.

## Not checked
- KernelSU Next, NeoZygisk, and the Pixel.
- The fallback to `SirmRuleWriter` when the Kotlin writer fails (covered only by JVM tests).
- Two writers racing on the shared temp file name (noted for NA5).
