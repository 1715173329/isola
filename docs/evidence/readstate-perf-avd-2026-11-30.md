# readState regression: the /proc scan for Rikka's server (emulator-5556)

Date: 2026-11-30 · Branch: `readstate-perf` against main `34e0487` · Script:
[`perf/root-timing.sh`](perf/root-timing.sh).

## Why
On the Pixel 7 sitting under KernelSU Next and engine 0.3.1, `readState` took 37.9 ms. The
APatch sitting measured 2.25 ms, on a build from before p7-fixes. p7-fixes added a lookup for
Storage Isolation's server on the engine path, so S1 and S7 can warn when both run. That
lookup was a full `ProcScan` on every read. With the server not running, the scan never
stops early and reads every `/proc/<pid>/cmdline`.

## Fix
`ProcessWatch` (`android/root/.../ProcScan.kt`) holds the server's pid:
- a pid it found is checked with one `cmdline` read; if that process ended, it scans again
  at once;
- a server that isn't running is scanned for at most once per 10 s, so one that starts shows
  up within 10 s.

The Storage Isolation backend path is unchanged: there the server's pid is the backend's own
state, so it is still scanned on every read.

## Sitting
- emulator-5556 only, in one `emu_lock` sitting, 08:11–08:11 UTC (about 5 s).
- Engine running, no Storage Isolation server, 375 pids in `/proc`.
- Each build installed, root granted for 30 min in Magisk's policies table, RootTimingTest
  run, then uninstalled with the grant removed.
- Read only. At the end, nothing of Isola was installed, the policies table matched the
  start, and the rule file's sha256, owner, mode and label were unchanged.

## RootTimingTest, 50 runs after 5 warm-ups (µs)
| Call | before: app p50 / p95 | before: root p50 / p95 | after: app p50 / p95 | after: root p50 / p95 |
|---|---|---|---|---|
| `readState` | 4090 / 4581 | 3626 / 4078 | 661 / 1214 | 234 / 660 |
| `engine.rules` | 553 / 770 | 110 / 177 | 555 / 674 | 113 / 145 |
| `listDirs("", 1)` | 565 / 786 | 562 / 783 | 590 / 648 | 586 / 646 |
| `listDirs("", 2)` | 638 / 729 | 634 / 725 | 675 / 865 | 671 / 862 |
| `manageStorageOps`, 1 package | 675 / 884 | 672 / 880 | 654 / 772 | 650 / 769 |
| `manageStorageOps`, 6 packages | 1425 / 1588 | 1422 / 1584 | 1422 / 1557 | 1419 / 1554 |

The before build reads 15× slower than NA3's 246 µs; the after build is back to it. The
other calls don't change.

detekt then asked for fewer returns in `ProcessWatch.pid`. The same logic, rewritten, was
built again and run in a second sitting at 08:12 UTC with the same checks: `readState` app
p50 / p95 667 / 1249, root 237 / 698.

## Follow-up: the rescan off the read path
Branch `readstate-bg`: `ProcessWatch` now rescans on a daemon thread. A read only checks a found
pid, or returns the cached 0, so only the first read in the root process scans in line. A
server that ends reads as 0 at once, and a new one shows up within 10 s plus one read.

On emulator-5556 (08:20 UTC, same script and checks, all clean), `readState` app p50 / p95
was 680 / 899 µs and root 221 / 414 µs. The 50 timed reads take under a second, so no 10 s
rescan falls inside them: this run shows only that nothing got slower. The win is the read
that used to land on a rescan, about 36 ms on the Pixel 7, once every 10 s.

## Not covered
- The Pixel 7: rerun RootTimingTest there in the next sitting.
- A server that starts beside the engine: the unit tests cover the 10 s interval and the
  rescan when a found server ends (`ProcessWatchTest`); no device run started one.
