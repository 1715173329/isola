# Probe P1: root service start and call costs

Status: **informative** on the AVD (Magisk). Both root paths fit ADR-0001's targets
with wide margins; see Conclusion. Not yet run on the Pixel or under KernelSU Next.
Date: 2026-11-29. Task:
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
| 5 | 18:13 | `hand`, `P1_GRANT=db` | Script bug: `am start` without `-W` returned before the process existed, so `pidof` was empty and the run stopped. Root was not the problem | policies matched the before state, plus the four checks |
| 6 | 18:15 | `hand`, `P1_GRANT=db` | **Measured**: 15 cold launches and one full run. Host load average 5.5 → 10.2 | policies `[]` → row for uid 10227 → `[]` (matches before); APK gone; `/data/local/tmp` clean; boot_completed = 1 |
| 7 | 18:16 | `libsu`, `P1_GRANT=db` | **Measured**: 15 cold launches and one full run. Host load average 6.1 → 7.2 | policies `[]` → row for uid 10228 → `[]` (matches before); APK gone; `/data/local/tmp` clean; boot_completed = 1 |

- The host load average was 2–3 for sittings 1–2 and about 121 for sittings 3–4,
  while the engine centre's runs were busy. Record it next to any future numbers.
- `dev.isola.probe.p1` was never installed. Sittings 1–2 already used
  `app.isola.probe.p1`.
- In sittings 5–7, check 3 matched only `sirm` or `isola-p1`. `/data/local/tmp`
  also holds `isola-stderr`, which belongs to the engine's `emu-check.sh`.
- Sittings 1–4 predate the explicit `check3`. The probe never got root in any of
  them, so it could not have extracted `sirm.sh` into `/data/local/tmp`; its copy
  lives in the app's own files directory. Later sittings print all four checks.
- **Protocol slip.** One read-only `adb -s emulator-5554 shell date` ran outside the
  lock at 17:33 UTC, between engine runs. It was reported to the control centre.

## Blocker (resolved by a temporary policy row)

Magisk's daemon on this AVD denies every app's su request at once, without a prompt.
Read-only checks inside the lock:

- the Magisk app `com.topjohnwu.magisk` (uid 10223) is installed;
- the `strings` table is empty, so there is no hidden-manager entry;
- `settings` holds only `zygisk=1`, `denylist=0`, `bootloop=0`;
- `policies` is empty;
- `adb shell su` works (shell uid).

The likeliest cause: magiskd doesn't recognise the installed app as its manager, so
it can't show a prompt and denies. Repairing that would change the Magisk setup, which
is outside this task. It is not investigated further.

**Unblock, approved 2026-11-29.** The owner chose "允许" in the control centre, and the
engine centre agreed. With `P1_GRANT=db`, `run-probe.sh` does this inside the locked
sitting, after the install:

1. it records `SELECT * FROM policies`;
2. it reads the probe uid at run time;
3. it inserts `(uid, policy=2, until=now+1800, logging=0, notification=0)`. The
   `until` time is a backstop in case a SIGKILL skips the trap.

The EXIT trap deletes that uid's row. It then shows that the table equals the before
state, uninstalls the APK, and prints the four checks. Nothing else in Magisk was
changed.

## Results

Sittings 6 (`hand`) and 7 (`libsu`), on `emulator-5554`. Times are ms.

- **Cold start** is one app launch from `am force-stop`. There are 15 cold launches
  plus the full run, so n = 16. The discarded first launch is excluded.
- **Other measures** come from the full run.
- **Percentiles** are nearest-rank.
- **What it ran against.** The engine backend was running, so `sirm.sh status` took
  the engine path. The rule file was 1609 bytes.

| Measure | ADR-0001 target or trigger | hand (fallback) | libsu 6.0.0 |
|---|---|---|---|
| **Cold start**: Application.onCreate to Binder in hand, median / p90 / max | Off the first frame. Must fit "fully drawn with live data ≤ 1 s" | **167 / 190 / 198** | **192 / 258 / 323** |
| … of which the `su` shell is ready | — | 12 / 17 | 12 / 17 |
| … of which root process launch to Binder | — | 151 / 177 | 160 / 231 |
| … of which, root side, `app_process` to a system Context | — | 47 / 50 | n/a |
| Process start to Binder, median / p90 | — | 177 / 195 | 199 / 268 |
| `am start -W` TotalTime (TextView activity, for scale), median / p90 | first content ≤ 500 ms | 131 / 156 | 130 / 164 |
| Root process restart with the shell open, median / p90 | — | 117 / 143 | 114 / 152 |
| First Binder call after connect, median / p90 | — | 0.2 / 0.9 | 0.2 / 0.5 |
| **One Binder call** (ping, n = 1000), median / p99 | "about 0.1 ms" | **0.083 / 0.166** | **0.086 / 0.216** |
| Binder 2 KB / 64 KB / 512 KB reply, median | — | 0.090 / 0.135 / 0.399 | 0.089 / 0.140 / 0.440 |
| `readRules()` stand-in (java.io read plus sha256, 1609 B), median / p99 | inside the 1 s fully-drawn budget | 0.128 / 0.336 | 0.121 / 0.610 |
| Spawn floor: `/system/bin/true` from the service, median / p90 | — | 2.7 / 3.1 | 2.8 / 3.0 |
| **`isolad status`** through the service, median / p90 / p99 | < 20 ms (the socket trigger is ≥ 20 ms) | **2.4 / 3.0 / 3.8** | **2.5 / 2.8 / 3.5** |
| `isolad version` through the service, median | — | 2.4 | 2.3 |
| **`sirm.sh status`** through the service, median / p90 / p99 (stand-in for `commit`) | toggle to Applied ≤ 600 ms; `commit` revisit trigger > 100 ms p95 on the Pixel | **48.2 / 51.7 / 59.4** | **50.9 / 55.3 / 57.1** |
| Persistent shell: `true` / `isolad status` / `sirm.sh status`, median | the ADR fallback | 0.09 / 2.3 / 48.9 | 0.26 / 2.6 / 49.8 |
| `su -c true` / `su -c sh sirm.sh status`, median | the 2.x cost model. Baseline: 53–54 ms for `status`, host quiet | 5.0 / 53.4 | 4.7 / 52.6 |

`isolad status` returned `rc=0`, 7 lines, ending in `end`, so the reply is complete
per CONTROL-API api=1.

## Conclusion

On the AVD, with Magisk:

- **Supported: root startup fits.**
  - A cold root process is ready about 170–190 ms (median) after Application.onCreate,
    with p90 ≤ 260 ms. That is about 40–60 ms after the first frame of a trivial
    activity.
  - The ADR starts root off the critical path and renders the cached snapshot first,
    so the first frame doesn't depend on it.
  - It leaves about 750 ms of the "fully drawn with live data ≤ 1 s" budget for
    PackageManager, `readRules()` (0.13 ms) and `engine status` (2.5 ms).
- **Supported: Binder calls cost what the ADR assumed.** A ping is about 0.085 ms, and
  a 64 KB reply about 0.14 ms. Batching calls doesn't matter at this size.
- **Supported: the `isolad` CLI is cheap.** It takes 2.3–2.5 ms per call, about 8× under
  the 20 ms socket trigger. Talking to `isolad.sock` directly isn't needed. The cost is
  almost all process spawn (the floor is 2.7 ms).
- **Supported: the `sirm.sh` cost is the `sh` script, not the transport.** `status`
  takes 48–51 ms through the service, the persistent shell, or `su -c`.
  - A persistent root saves only about 5 ms per call over `su -c` (`su -c true` is
    5 ms; the persistent shell's `true` is 0.1–0.3 ms).
  - The native app gains by doing fewer calls (one `commit` instead of six) and by
    in-process reads (0.13 ms against the 2.x `read` at 17 ms), not by making each
    `sh` call faster.
  - One `sh` call of about 50 ms fits the 600 ms toggle budget. Whether `commit` stays
    under the 100 ms p95 trigger depends on its own work. Measure it in NA2.
- **Supported: libsu and the hand-rolled path cost the same within noise** for calls,
  restart and spawns. libsu's cold-start tail is longer (p90 258 vs 190 ms, max 323 ms
  in one launch), and its shell round trip is 0.26 against 0.09 ms. Neither matters
  for the ADR's targets.
  - This doesn't argue against libsu, which the ADR picks for its maintenance,
    `linkToDeath` and multi-manager support.
  - The hand path shows the fallback is viable, if libsu ever fails under a root
    manager.
- **Unresolved.**
  - Everything on the Pixel: KernelSU Next with NeoZygisk, the real CPU, and a daily
    phone's package count.
  - `sirm.sh commit`'s real cost, and the engine reload inside a toggle.
  - Compose and the snapshot cache in the first-frame path.
  - The host was lightly loaded (load average 5–10). Earlier engine runs reached about
    121, and the numbers would rise under that.
- **Not tested.** Security of the hand path's broadcast handoff (token-checked only),
  reliability over long sessions, and root-manager prompts other than this AVD's
  Magisk.

## Fidelity ledger

| Dimension | Real | Simulated | Omitted | Why sufficient |
|---|---|---|---|---|
| Root path | `su`, `app_process`, Binder, libsu 6.0.0 | the hand path's broadcast handoff (libsu has its own) | KernelSU Next and NeoZygisk (Pixel) | It gives the cost shape on Magisk. The Pixel run answers the KernelSU question |
| Calls | `isolad status` and `version` against the real engine; `sirm.sh status` | `status` stands in for `commit` | the write path, engine reload | `commit` doesn't exist yet. Re-measure in NA2 |
| App | Application.onCreate start, off the main thread | a TextView screen | Compose, the snapshot cache, PackageManager | The question is root cost only |
| Timing | `System.nanoTime` on both ends; nearest-rank percentiles | — | Macrobenchmark | Enough for budget-fit. NA5 does the real benchmarks |

## Disposition

**Retain as evidence**, owned by NA1.d. Not production code: NA2 builds `:root` from
ADR-0001 and the libsu RootService, not from this probe.

Hand-off to the control centre:

- ADR-0001 and ADR-0002 can record P1 as **answered on the AVD**: RootService
  start, Binder and `isolad` costs fit the targets, and the socket trigger is not hit.
- ADR-0001's Pending Evidence still has the Pixel run open. It waits for the owner's
  go and uses read-only calls only. It can't use `P1_GRANT=db`: under KernelSU Next,
  the grant is the owner's own tap on the manager's prompt, and the `grant()` UI step
  would need to match that manager's button.
- NA2 should time `sirm.sh commit` through the service on the AVD, against the
  100 ms p95 trigger.
