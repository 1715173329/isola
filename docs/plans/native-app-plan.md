# Plan: Isola 3.0 native app

Date: 2026-11-29 · Status: **draft for the coordinator and the owner; nothing started.**
Sources: `docs/architecture/ADR-0001-ui-stack.md` (accepted) and
`docs/renovation/2026-11-29-dossier.md` (W0, W3, W4, W5 approved), both on branch
`claude/distracted-hodgkin-3edc48` until merged. CONTROL-API api=1 is the engine contract
throughout; the engine's Rust rewrite does not change it.

## Phases

Each phase lists its sessions and gates. "∥" marks sessions that may run at the same time.
Every session works in its own worktree and branch, commits there, and does not merge.
The Isola control centre merges, in the order given, after the owner's OK.

### NA0. Close out the WebUI line (control centre, no new sessions)
| ID | Step | Gate |
|---|---|---|
| NA0.1 | Audit session commits its branch; control centre merges it (ADR-0001, dossier, UI baseline) | owner OK in the audit session, then for the merge |
| NA0.2 | Commit the rc1 version bump and the R6 evidence on `release/2.1.0-rc1`, merge into main | owner OK |
| NA0.3 | Optional for 2.1: R6b (one real rule edit plus reload on the Pixel) and S5 (`loaded` empty after logcat rotation on the Storage Isolation path; a `sirm.sh` fix that helps every 2.1 user) | owner decides each |
| NA0.4 | Final 2.1.0 (versionCode 210) build, then push and tag after the soak ends | owner's go for push and tag |
| NA0.5 | W0: re-verify the project profile (engine backend, AVD limits, `docs/performance/`), and change AGENTS.md's stack rules from "WebUI, no build step" to the native stack (Kotlin and Compose under `android/`, Gradle in `check.sh`, no `INTERNET`, `sirm.sh` as the only writer) | owner OK for AGENTS.md |

The native work starts after NA0.2: the dossier notes that W2 overlaps the uncommitted
`module.prop`.

### NA1. Foundations: three sessions ∥, plus the probe
| ID | Session | Files it owns | Done when |
|---|---|---|---|
| NA1.a | **`sirm.sh` contract and tests** (W5 + W3): `docs/architecture/sirm-contract.md`; ADR-0002 (RootService plus `sirm.sh` as the only writer); the `commit` command; a test-only `SI_DIR`/`DATA_DIR` override; host tests in `check.sh` (SHA conflict, backup first, rename, trailing newline, `commit` = stage+append+apply) | `module/bin/sirm.sh`, `tests/sirm/`, `scripts/check.sh`, `docs/architecture/` | `check.sh` runs the tests green, and the AVD passes one `commit` run |
| NA1.b | **Native design addendum** (`product-design`, then `ui-craft` and `ui-motion`): S1–S8 and states mapped to Material 3 Compose. Dynamic colour vs teal, the isolation switch, sheets, motion specs, reduced motion | `design/` | owner signs off on the addendum (decision: dynamic colour vs fixed teal) |
| NA1.c | **Gradle scaffold and `:core`** (+ W4): `android/` with pinned versions, `:core` (order-preserving JSON tree, api=1 record parser, folder rules, Undo model) with JVM tests; the quality standard in `docs/quality/`; lint floor; no-`INTERNET` assertion | `android/`, `docs/quality/`, `scripts/check.sh` (merged **after** NA1.a) | `./gradlew check` green; round-trip of an untouched rule file is byte-identical |
| NA1.d | **Probe P1** (`frank-prototype`): disposable APK in `docs/prototypes/`; libsu RootService start time, one AIDL call, `isolad status`, `sirm.sh commit` cost; AVD first | `docs/prototypes/p1-rootservice/` | AVD numbers recorded. The Pixel run (read-only calls) waits for the owner's go |

Gates: NA1.c and NA1.d need the owner's approval to download AGP, Kotlin, the Compose BOM,
libsu and kotlinx-serialization (Google Maven, Maven Central). `check.sh` is shared:
I merge NA1.a first, then NA1.c rebases onto it.

### NA2. First vertical slice (one session)
`:root` (AIDL, RootService), `readRules`, `backend`, `engine`, `commit`; the app list
from PackageManager; one toggle through `commit` plus an engine reload; the cached first
frame. AVD with Magisk and the engine.
Done when: on the AVD, a toggle round-trips with the file, backup and SHA identical to
2.1, and the engine shows the rule active. Then **P1 on the Pixel** (read-only calls,
probe APK install): the owner's go.

### NA3. Parity with 2.1, plus N1, N6, N7: up to three sessions ∥
NA2 creates the shared theme, components and navigation. After that, each session owns
one feature package under `android/app/src/.../feature/<area>/`. I merge navigation
changes in order.
| ID | Area | Includes |
|---|---|---|
| NA3.a | List (S1) | search, filters and sort (**N1**), groups, frozen order, icons and label cache, new-app flags |
| NA3.b | App page, shared folders, preview (S2–S4) | warnings, shared-UID members, folder tree (B2/B4 rules), system providers (S3 note: wording per engine ADR-0008 D2, live after engine P7), inline conflict checks (**N6**, E2) |
| NA3.c | Exports, server sheet, backups (S5–S7) | engine and Storage Isolation backends, banners, Reload, Undo, backups and restore, **N7** Copy diagnostics, S4 fix (engine without a rule file) |
Done when: every design state renders in light and dark at 360 dp; Compose UI tests
pass on the AVD.

### NA4. Platform and packaging: two sessions ∥
| ID | Session | Includes |
|---|---|---|
| NA4.a | Notifications (F4) | `NewAppReceiver` and its Isolate action; the module watcher sends an explicit broadcast, with the shell notification as fallback. **Built** 2026-11-30 on `na4a-notify`: the receiver answers `result=1` when it posted; **Isolate** acts on S2 with Undo; `setNotify` runs the module's script while the module is active |
| NA4.b | Packaging (ADR-0003) | `build.sh` builds the APK into the module zip; `customize.sh` `pm install -r` with `action.sh` fallback; Gradle reads the version from `module.prop`; 3.0.0 / 300; the release keystore |
Gate: **the owner creates and holds the release keystore** outside git, with an offline
backup.

### NA5. Performance (one session, `runtime-performance`)
Baseline Profile; Macrobenchmark against the ADR-0001 targets on the AVD, then on the
Pixel (owner's go); results in `docs/performance/`.

Already done ahead of NA5 (2026-11-30, [evidence](../evidence/readstate-perf-avd-2026-11-30.md)):
`readState` on the engine path no longer scans `/proc` for Storage Isolation's server. A found
pid is checked with one `cmdline` read, and a rescan runs in the background at most every 10 s,
so no read pays for a scan except the first one in the root process. On emulator-5556 the read went
from 3.6 ms back to 0.24 ms root-side. The Pixel 7 rerun is still to do (37.9 ms there before).

### NA6. Release 3.0.0 (control centre)
`check.sh` green; R6-style smoke on the Pixel (cold start, toggle, server sheet, Reload,
each with the owner's go); signed build; push and tag with the owner's go. Rollback:
reinstall the 2.1 zip and uninstall the APK.

## Parallel sessions at a glance

| Wave | Sessions | Why it's safe |
|---|---|---|
| 1 | NA1.a ∥ NA1.b ∥ NA1.c ∥ NA1.d | disjoint folders; `check.sh` merged in a fixed order |
| 2 | NA2 alone | it creates the shared base everything else builds on |
| 3 | NA3.a ∥ NA3.b ∥ NA3.c | one feature package each; navigation merged by the control centre |
| 4 | NA4.a ∥ NA4.b, then NA5 | different files; performance needs the finished app |

## Owner decisions, in the order they come up
1. Merge the audit branch (NA0.1); commit and merge rc1 plus the R6 evidence (NA0.2).
2. For 2.1: R6b and S5, yes or no (NA0.3); then push and tag after the soak (NA0.4).
3. AGENTS.md stack-rule change (NA0.5).
4. Toolchain downloads (NA1.c, NA1.d).
5. Dynamic colour or fixed teal (NA1.b).
6. Each Pixel step: P1, smoke, Macrobenchmark (NA2, NA5, NA6).
7. Release keystore custody (NA4.b); push and tag 3.0.0 (NA6).

## Engine coupling
- Code only to CONTROL-API api=1.
- Engine health checks (R6b soak checks, 2.1 docs, the NA3.c diagnostics and health view,
  evidence templates) match `gives up|not isolated|could not isolate|starting unisolated|timed out`,
  per the engine's `docs/architecture/LOG-EVENTS.md` (stable texts, kept byte for byte).
  Roadmap S7. The R6 evidence used the narrower grep, so rerun it once with the wide one
  at the next Pixel check. An api gap goes to the coordinator for the engine
  centre, never into `~/Github/isola-engine`.
- Engine P7, P8 and P9 (after its Rust R4) add the `mediastore` record, export
  notifications and the monitor command. Each becomes a native follow-up (E-P7, E-P8,
  E-P9) after 3.0.
