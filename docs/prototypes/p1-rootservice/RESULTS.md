# Probe P1: root service start and call costs

Status: **blocked** on the AVD. No timing numbers yet: Magisk on `emulator-5554`
refuses root to every app without a prompt (see Blocker). Date: 2026-11-29. Task:
NA1.d in `docs/plans/native-app-plan.md`. Decision owner: ADR-0001 (root boundary),
via the control centre.

This is a disposable `frank-prototype` probe. Its code is not a start on `:root`.

## Question and evidence contract

- **Decision question.** Do root-process start and per-call costs fit ADR-0001's budget?
  The root path is one persistent root JVM process (libsu RootService) reached over
  Binder, with `isolad` and `sirm.sh` run inside it. Or does NA2 need a different
  root boundary or startup plan?
- **Hypothesis.**
  - Starting the root process takes a few hundred ms. That is fine, because the
    ADR keeps it off the first frame: the first frame comes from the cached snapshot.
  - One Binder call is ≪ 1 ms.
  - `isolad status` is < 20 ms per call, the ADR's revisit trigger for the socket.
  - A `sirm.sh` call is a few tens of ms.
- **Discriminating observations.** Each number below, compared with the ADR's
  targets.

  | Measure | Pass | Fail, and what it means |
  |---|---|---|
  | Cold start (bind to Binder), p90 | ≤ 1 s | Over 1 s, "fully drawn with live data ≤ 1 s" can't be met. NA2 then keeps root warm, or shows live data later |
  | Binder ping, median | ≤ 1 ms | Over 1 ms, batch the calls |
  | `isolad status` per call | < 20 ms | ≥ 20 ms is the ADR's trigger to ask for the socket API |
  | `sirm.sh` call through the service | well under the 600 ms toggle budget | If not, `commit` must be lighter than one `sh` process |

- **Controls.**
  - `su -c` per call, today's cost model.
  - A persistent root shell, the ADR's fallback.
  - `/system/bin/true` spawned in the service, the floor for spawning any process.
- **Cannot prove.** The Pixel and KernelSU Next with NeoZygisk, which is ADR
  question P1's real target. The AVD runs Magisk. Also: end-to-end Compose first
  frame, `sirm.sh commit` (it doesn't exist yet; NA1.a adds it), and load on a daily
  phone.

## Artifact

`docs/prototypes/p1-rootservice/` is a standalone Gradle project, not `android/`. It
builds with AGP 9.2.1 and Gradle 9.5.1, and it is Java only. One APK per product
flavor, both with package **`app.isola.probe.p1`**, outside `dev.isola.*`, as the
engine centre requires:

| Flavor | Root path | Dependencies |
|---|---|---|
| `hand` | A persistent `su --mount-master` shell starts `app_process` with the APK on `CLASSPATH`. `RootMain` gets a system Context and returns its Binder to the app in an explicit broadcast, checked with a random token. It exits when the app's pid goes away. This is the "persistent su plus app_process service" fallback | none |
| `libsu` | libsu 6.0.0 `Shell` main shell, then `RootService.bind` | `com.github.topjohnwu.libsu:core` and `service` 6.0.0 from JitPack, approved by the owner 2026-11-29 and content-filtered to that group |

- **Dependency integrity.** `gradle/verification-metadata.xml` holds sha256 for every
  artifact, written on first resolve. The libsu AARs' sha1 matches JitPack's
  published `.sha1` (core `03021946…`, service `d3a76162…`).
- **Shared measurement code.** `app/src/main/`: `Probe.java`, `RootImpl.java` (the
  Binder object) and `IProbe.aidl`.
- **What it measures** (logcat tag `P1`; one `RESULT name n= min= median= p90= p99=
  max= mean=` line per measure):
  1. Cold start, one per app launch. Root shell ready, launch to Binder, and the
     total, plus process start to Binder.
  2. Root process restart with the shell already open, 10 times.
  3. Binder `ping` ×1000 after warm-up, and payloads of 2 KB, 64 KB and 512 KB.
  4. A `readRules()` stand-in: read plus sha256 of
     `/data/adb/storage-isolation/configuration.json` in the root process, ×50.
     The digest is redacted in logs.
  5. Spawns from the root process with ProcessBuilder: `/system/bin/true`;
     `isolad status` and `isolad version`, if `isolad` is executable; and
     `sh sirm.sh status`, ×20–30 each. Both round-trip time and in-service time are
     recorded.
  6. Comparisons: the persistent shell (`true`, `sirm.sh status`, `isolad status`)
     and `su -c` per call (`true`, `sirm.sh status`).
- **`sirm.sh status`, a stand-in for `sirm.sh commit`.** The APK bundles
  `module/bin/sirm.sh`. The app rewrites `DATA_DIR=` to `/data/local/tmp/isola-p1`
  when it extracts the script, so the probe never writes under `/data/adb`. It
  deletes that directory at the end.
- **No permissions.** `aapt2 dump permissions` lists none; in particular there is
  no `INTERNET`.

Build:

```bash
cd docs/prototypes/p1-rootservice
"$(ls -d ~/.gradle/wrapper/dists/gradle-9.5.1-bin/*/gradle-9.5.1)/bin/gradle" assembleHandRelease assembleLibsuRelease
```

Run (one locked sitting; never outside the lock):

```bash
./run-probe.sh emulator-5554 hand 15
```

`run-probe.sh` does everything in one bash process:

- takes the Isola Engine's `emu_lock emulator-5554 3600` and holds it;
- installs the APK and gets root (see Blocker);
- runs one discarded warm-up launch, then N cold launches (it force-stops only the
  probe between launches), then one full launch;
- writes `runs/p1-<flavor>-<serial>-<time>.log`.

Its EXIT trap:

- uninstalls the APK;
- deletes the probe uid's row from Magisk's policies;
- prints the engine centre's four release checks:
  1. `pm list packages | grep probe.p1` is empty;
  2. no policy row for the uid;
  3. no sirm or isola copy in `/data/local/tmp`;
  4. `sys.boot_completed` = 1.

It releases the lock only after that. It never clears logcat, reboots, or touches
modules, the rule file or other apps. `runs=0` is a diagnostic sitting: one launch,
the UI dump, Magisk's settings (read-only) and logcat.

## Run ledger

The AVD is `isola_pixel8_api36_gapis` (`sdk_gphone64_arm64`, SDK 36, Magisk
31.1). Its modules were `isola_engine` and `storage_isolation_rule_manager`, the same
before and after every sitting. Raw logs stay local in `runs/` (the repo ignores `*.log`); this ledger summarises them.

| # | Time (UTC) | APK | Outcome | Cleanup |
|---|---|---|---|---|
| 1 | 17:29 | `app.isola.probe.p1`, pre-flavor fallback build | Script bug: a `grep` with no match inside `$(…)` tripped `set -e` at the grant step | APK gone, no policy rows, modules unchanged, boot_completed = 1 |
| 2 | 17:29 | same | "grant: no prompt found" after 20 s | same |
| 3 | 17:33 | `hand` | Script bug: the device `date` call was quoted wrong | same |
| 4 | 17:40 | `hand`, diagnostic (`runs=0`) | `Magisk: su: request rejected (10226)` at the first `su`. No prompt UI. The probe logged `root shell closed` | same |

- The host load average was 2–3 for sittings 1–2 and about 121 for sittings 3–4,
  while the engine centre's runs were busy. Record it next to any future numbers.
- `dev.isola.probe.p1` was never installed. Sittings 1–2 already used
  `app.isola.probe.p1`.
- Sittings 1–4 predate the explicit `check3`. The probe never got root in any of
  them, so it could not have extracted `sirm.sh` into `/data/local/tmp`; its copy
  lives in the app's own files directory. Later sittings print all four checks.
- **Protocol slip.** One read-only `adb -s emulator-5554 shell date` ran outside the
  lock at 17:33 UTC, between engine runs. It was reported to the control centre.

## Blocker

Magisk's daemon on this AVD denies every app's su request at once, without a prompt.
Read-only checks inside the lock:

- the Magisk app `com.topjohnwu.magisk` (uid 10223) is installed;
- the `strings` table is empty, so there is no hidden-manager entry;
- `settings` holds only `zygisk=1`, `denylist=0`, `bootloop=0`;
- `policies` is empty;
- `adb shell su` works (shell uid).

The likeliest cause: magiskd doesn't recognise the installed app as its manager, so
it can't show a prompt and denies. Repairing that changes the Magisk setup, which is
outside this task.

The narrowest unblock is one `INSERT INTO policies` allow row for the probe uid,
written after install and deleted by the trap before the lock is released. That is a
write under `/data/adb` (Magisk's database). The control centre has put it to the
owner and the engine centre; it is **not approved yet**. `run-probe.sh` has it
behind `P1_GRANT=db`, off by default.

## Results

Pending. Neither path has produced numbers yet.

| Measure | ADR-0001 target or trigger | hand (fallback) | libsu 6.0.0 |
|---|---|---|---|
| Cold start: bind to Binder, median / p90 | Off the first frame. Must fit "fully drawn with live data ≤ 1 s" | pending | pending |
| Root process restart, shell open, median / p90 | — | pending | pending |
| One Binder call (ping), median / p99 | "about 0.1 ms" | pending | pending |
| `readRules()` stand-in, median | inside the 1 s fully-drawn budget | pending | pending |
| `isolad status` through the service, median / p90 | < 20 ms (the socket trigger is ≥ 20 ms) | pending | pending |
| `sirm.sh status` through the service, median / p90 (stand-in for `commit`) | toggle to Applied ≤ 600 ms; `commit` revisit trigger > 100 ms p95 on the Pixel | pending | pending |
| Persistent shell: `sirm.sh status` | the ADR fallback | pending | pending |
| `su -c sirm.sh status` | the 2.x baseline: 53–54 ms, host quiet | pending | pending |

## Fidelity ledger

| Dimension | Real | Simulated | Omitted | Why sufficient |
|---|---|---|---|---|
| Root path | `su`, `app_process`, Binder, libsu 6.0.0 | the hand path's broadcast handoff (libsu has its own) | KernelSU Next and NeoZygisk (Pixel) | It gives the cost shape on Magisk. The Pixel run answers the KernelSU question |
| Calls | `isolad status` and `version` against the real engine; `sirm.sh status` | `status` stands in for `commit` | the write path, engine reload | `commit` doesn't exist yet. Re-measure in NA2 |
| App | Application.onCreate start, off the main thread | a TextView screen | Compose, the snapshot cache, PackageManager | The question is root cost only |
| Timing | `System.nanoTime` on both ends; nearest-rank percentiles | — | Macrobenchmark | Enough for budget-fit. NA5 does the real benchmarks |

## Disposition

**Retain as evidence**, owned by NA1.d. Not production code. Once the unblock is
approved, run one sitting per flavor and fill in Results. Then hand off to the
control centre for ADR-0001 and ADR-0002, and for NA2's `:root` design. The Pixel
run (read-only calls) waits for the owner's go, and it can't use `P1_GRANT=db`:
under KernelSU Next the grant is the owner's own tap.
