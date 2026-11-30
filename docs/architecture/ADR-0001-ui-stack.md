# ADR-0001: UI stack — a native Android app (Jetpack Compose + Material 3)

Status: **accepted** 2026-11-29: native Jetpack Compose with Material 3, and 2.1 ships
as the last WebUI release. The owner picked both on this session's decision card. Date: 2026-11-29.
Type: existing-system refactor (UI runtime and root boundary).
Evidence: [`docs/evidence/ui-speed-baseline-2026-11-29.md`](../evidence/ui-speed-baseline-2026-11-29.md).
Dossier: [`docs/renovation/2026-11-29-dossier.md`](../renovation/2026-11-29-dossier.md).

## History

- **2026-11-29, first draft.** It recommended keeping the WebUI with a fast path
  (option A). On this session's decision card the owner picked A, in 2.2, before N7,
  with no Pixel probe.
- **2026-11-29, superseded.** The same day, in the coordinator session, the owner
  said: "至于 UI，我们肯定不能用 WebUI，一定要想办法做最优解：什么性能最好、体验最好，就用什么。不用去管什么开发成本，我们要的就是性能和体验"
  (relayed by the coordinator).
- **Effect:** the WebUI is out, and options are ranked **only by performance and user
  experience**. Development cost, toolchain size and migration effort are recorded
  for planning, but they aren't criteria. The fast path (FP1–FP7) is cancelled,
  except the `sirm.sh commit` command, which the native app reuses (see Decisions).
- **2026-11-29, [ADR-0002](ADR-0002-root-boundary.md) (proposed) narrows `commit`.** It takes the
  file on stdin and does the write only; the reload and force-stop stay separate calls
  from the RootService.

## Context

The 2.x UI is a KernelSU WebUI (`module/webroot/app.js`, 1,531 lines). It reaches root
only through `ksu.exec`. That call starts a new root shell each time and blocks the
page's JavaScript until the command ends, so `Promise.all` runs serially.

| Action | Shells per action |
|---|---|
| Refresh | 5 |
| Server button | up to 12 |
| One toggle | 6 |

On the AVD, the `apps` command takes 60 % of refresh time, mostly re-parsing ~1 MB of
`dumpsys` text (see the baseline evidence). A native app removes these costs by
construction:

- a persistent root process instead of a shell per call;
- in-process PackageManager instead of dump parsing;
- a GPU-rendered, virtualized list.

Fixed inputs:

- The engine is being rewritten in Rust. Its control interface stays CONTROL-API
  **api=1** (`isola-engine/docs/architecture/CONTROL-API.md`), and the app codes to
  that.
- The Storage Isolation path (Rikka's server) stays supported as the fallback.
- `AGENTS.md`'s rule-file invariants stay: SHA conflict check, backup first, temp file
  plus rename, `root:root` with the file's own mode (`600` for a new file; ADR-0002
  Amendment 2), the original SELinux label, and every unedited field
  written back unchanged and in order.
- No network, no telemetry, clean-room.

## Options (ranked by performance and experience only)

| | N1. Compose + Material 3 | N2. Compose + Miuix | N3. Views + Material Components | N4. Flutter |
|---|---|---|---|---|
| **Rendering and scroll** | Compose `LazyColumn` with stable keys and content types. With a Baseline Profile and R8, scroll frame times match RecyclerView in practice | Same engine as N1. Miuix's blur and glass surfaces (`miuix-blur`, `miuix-glass`) add per-frame GPU work while content moves under them | RecyclerView is the most mature list. The lowest frame-time floor, by a small margin | Impeller, its own renderer, also smooth. But it draws its own widgets, so it isn't the platform |
| **Cold start** | Compose runtime init plus the first composition. A Baseline Profile removes most JIT cost. Slightly behind N3 | Same as N1, plus the Compose Multiplatform layers Miuix builds on | The fastest: no Compose runtime | The slowest: the Flutter engine starts before the first frame |
| **Platform fidelity (UX)** | Material You **dynamic colour** matches the Pixel's system theme. Also: predictive back, Material 3 motion, standard accessibility, IME and haptics | A HyperOS look. On the owner's Pixel it doesn't follow the system theme and looks like another vendor's app. It fits on Xiaomi phones | Material Components for Views has Material 3 theming, but new components (Expressive motion, new sheets and lists) reach Compose first or only | Imitates Material. Gaps in IME, accessibility and system-gesture fidelity |
| **Stability, which is UX over time** | AndroidX, Google-maintained, stable releases | Self-described "experimental. APIs may change without notice". Version 0.9.5-rc02 (2026-11-27), on Compose Multiplatform 1.13.0-rc01. API churn turns into visual or behaviour regressions | Stable, but in maintenance | Stable. A second ecosystem |
| **Root and PackageManager access** | Native: libsu RootService and in-process PackageManager | Same as N1 | Same as N1 | Through platform channels to Kotlin code. Every call crosses a bridge again |
| **Licence** | Apache-2.0 | Apache-2.0 (checked 2026-11-29) | Apache-2.0 | BSD-3 |

**Pick: N1, Jetpack Compose with Material 3.**

- It gives the best overall experience on the target phone: system-consistent dynamic
  colour, predictive back, and current Material motion and components.
- Its runtime performance is within measurement noise of the fastest option (N3) once
  Baseline Profiles and R8 are on. Those are mandatory here, not optional.
- N3 wins only cold start, by a margin the cached-first-frame design below hides, and
  it loses on components and motion.
- N2 has the same performance class as N1, or worse with blur. Its look is foreign on
  a Pixel, and it is explicitly experimental.
- N4 loses on fidelity and adds a bridge.
- Revisit when: Macrobenchmark shows N1 missing the scroll or start targets below
  after profiling (then N3 for the list screen), or the owner wants a HyperOS look
  (then N2).

## Decisions

Each: selection · why · rejected · revisit when.

- **Frontend/runtime.** Kotlin, Jetpack Compose, Material 3 (Compose BOM, stable),
  single activity, Navigation for S1–S8.
  - Theme: dynamic colour by default. The isolation state uses `colorScheme.primary`,
    and the draft's teal is a fixed fallback scheme.
  - R8 full mode. A Baseline Profile generated by Macrobenchmark on the AVD.
  - SplashScreen API, and `reportFullyDrawn` once the list is live.
  - Rejected: N2, N3, N4 (see Options), and keeping the WebUI (owner decision).
  - Revisit: see Options.
- **Root boundary.** One **libsu RootService** (a root JVM process started through
  `su`, bound over AIDL) is the app's only root path.
  - The app binds it at `Application.onCreate`, off the critical path: the list
    renders from PackageManager and the cache before root is ready.
  - It stays bound while the app is visible. A Binder call costs about 0.1 ms, against
    a new shell per call today.
  - Fallback: libsu's persistent main shell for plain commands, if the service can't
    start.
  - Rejected: `su -c` per call (today's cost model), and a custom Isola daemon (one
    more boot-time process to own).
  - Revisit when: RootService can't start under a supported root manager (probe P1).
- **Root service interface (AIDL, versioned).** Every call is a coroutine on the app
  side.

  | Call | What it does |
  |---|---|
  | `readRules()` | The rule file's bytes plus its sha256, read directly (java.io, MessageDigest). No shell |
  | `backend()` | Detection per CONTROL-API §1: the `isolad` file is executable, and `isola_engine` has no `disable` or `remove` file |
  | `engine(args)` | Runs `/data/adb/modules/isola_engine/bin/isolad <args>` with ProcessBuilder in the root process. Returns stdout, stderr and the exit code. The app parses api=1 records by name, ignores unknown keys and kinds, and treats a reply without `end` as truncated (CONTROL-API §2, §4, §5) |
  | `commit(expectedSha, bytes, restart, stopPkgs)` | Runs the bundled `sirm.sh commit`, which does the stage, SHA check, backup, temp-plus-rename, mode, label, then reload or restart, then force-stop, in **one** process |
  | `legacy(cmd)` | Storage Isolation path: runs `sirm.sh status`, `restart`, `loaded` or `mounts` unchanged |
  | `listDirs(path, depth)` | Folder tree for S3–S6, by direct file I/O |
  | `backups()` / `readBackup(name)` / `restore(name, sha)` | Lists backups with their contents in one Binder call. Restore goes through `sirm.sh restore`; for the app, ADR-0002 Amendment 1 supersedes this: the backup is written through the `RuleWriter` |
  | `mounts(pkgs)` | `isolad mounts`, or reads `/proc/<pid>/mountinfo` directly on the legacy path |
  | `manageStorageOps()` | The `MANAGE_EXTERNAL_STORAGE` app-op for every package, via `AppOpsManager` as root. Falls back to the `appops` CLI |

  - Rejected: talking to `isolad.sock` directly. CONTROL-API calls the socket "for
    reference"; the CLI is the supported interface, and a Rust CLI starts in
    milliseconds.
  - Revisit when: P1 shows `isolad` start cost ≥ 20 ms per call. Then ask the engine
    centre to make the socket a supported api=1 interface (an additive change).
- **Writes stay in `sirm.sh`.** It remains the only writer of the rule file. It is
  bundled in the APK's assets (and in the module), so the invariants live in one place,
  shared with the CLI and the host tests.
  - It gains one command, `commit`, that does in one process what the WebUI did in six.
  - Cost: one `sh` process, a few tens of milliseconds, inside an apply that already
    includes an engine reload. The UI is optimistic, so the user never waits on it.
  - Rejected: reimplementing the writes in Kotlin. Two implementations of
    data-safety rules, and Java can't set the SELinux label without `chcon` or xattr
    calls anyway.
  - Revisit when: `commit`'s own cost exceeds 100 ms p95 on the Pixel.
- **Rule-file fidelity.** The app edits an order-preserving JSON tree
  (kotlinx-serialization `JsonObject`, LinkedHashMap; numbers kept as literal
  content). It writes back the original bytes when nothing changed, and keeps every
  unedited field and key order. That's the same contract as the WebUI's raw-text cache.
  - Rejected: typed data classes for the whole file (they drop unknown fields).
  - Revisit: never. This is an invariant.
- **App list.** `PackageManager.getInstalledPackages(GET_PERMISSIONS)` in the **app
  process**, with `QUERY_ALL_PACKAGES` declared. It's unprivileged, so it doesn't wait
  for root.
  - Fields: package, uid, sharedUserId, targetSdk, first install and last update,
    system flag, and storage grants (R, W, M) from `requestedPermissionsFlags`. The
    All-files (A) flag comes from `manageStorageOps()`.
  - On resume, `getChangedPackages(sequence)` reloads only what changed. A runtime
    receiver for package add, remove and replace runs while the app is open.
  - Labels load off the main thread and are cached on disk, keyed by
    (package, lastUpdateTime).
  - Rejected: `dumpsys` parsing (today's cost), and root-side PackageManager (not
    needed for user 0).
  - Revisit when: A4 multi-user needs other users' packages. That moves into the root
    service.
- **List virtualization.**
  - `LazyColumn`, keyed by package, with `contentType` per row kind and `@Immutable`
    row models.
  - Search and filters are computed off the main thread, on `Dispatchers.Default`,
    and exposed through `StateFlow`.
  - Sticky group headers (Isolated, Apps).
  - The design's frozen-order rule is kept in the view model, not by re-sorting during
    composition.
- **Icons.** An in-house loader (about 100 lines, no dependency): for each visible
  row, `loadUnbadgedIcon` at 40 dp × density on `Dispatchers.IO`, then a memory
  `LruCache<ImageBitmap>` plus a disk cache keyed by (package, lastUpdateTime). It
  prefetches one screen ahead.
  - Rejected: Coil (an extra dependency with network modules to exclude), and the
    manager's `getPackagesIcons` bridge (gone with the WebUI).
- **Startup.**
  - The first frame shows the **last snapshot** (rules, the app table, labels) from
    the app's private storage, marked stale. The live refresh replaces it once root
    and PackageManager answer.
  - The snapshot contains package names of isolated apps. It stays in app-private
    storage, is never exported, and is covered by "no network".
- **New-app notifications (F4).** The module's boot watcher stays: it works without
  the app running. When a new app arrives it sends an **explicit broadcast** to the
  app (`am broadcast -n <app>/.NewAppReceiver`), which posts a real notification with
  an **Isolate** action. If the app isn't installed, it falls back to today's shell
  notification.
- **Packaging.**
  - One release ships one module zip that **contains the APK**. `customize.sh`
    installs it with `pm install -r`. If that fails (for example a recovery install),
    `action.sh` installs it.
  - The same APK is attached to the release by itself. It bundles `sirm.sh`, so it
    works on any root manager (Magisk, KernelSU, KernelSU Next, APatch) without the
    module; the module adds the boot watcher, the CLI and the action button.
  - The module id `storage_isolation_rule_manager` is unchanged, so 2.x updates in
    place.
  - One version source: Gradle reads `version` and `versionCode` from
    `module/module.prop`, so the APK and the module always match.
  - Native starts at **3.0.0**, versionCode 300.
- **Signing.** A release keystore held by the owner, outside git, with an offline
  backup. Losing it forces users to uninstall to update. Debug builds use the debug key.
- **No network, no telemetry.** The APK declares no `INTERNET` permission.
  `check.sh` asserts this on the built APK (`aapt2 dump permissions`) and fails on any
  dependency that adds it. No analytics or crash SDKs.
- **Licences and clean-room.**
  - Dependencies: AndroidX Compose and Material 3, libsu, kotlinx-serialization and
    profileinstaller, all Apache-2.0. An in-app licences screen ships their notices.
  - Rikka's app is also a Material app. Screens come from `design/DESIGN-DRAFT.md`,
    never from the official app's layouts, strings or screenshots.
- **Design.** `design/DESIGN-DRAFT.md` stays the source for screens S1–S8, states,
  copy and control rules. A **native addendum** (owner skill `product-design`, then
  `ui-craft` and `ui-motion`) maps it to Compose:
  - the custom isolation switch becomes a custom composable;
  - group cards map to Material 3 containers, with no dividers;
  - the motion table maps to `spring` and `tween` specs, and reduced motion is honoured;
  - sheets become `ModalBottomSheet`;
  - the teal tokens become the fallback for dynamic colour.
- **Performance targets** (Pixel; measured with Macrobenchmark, first on the AVD, then
  on the Pixel with the owner's go):

  | Measure | Target |
  |---|---|
  | Cold start to first content (cached snapshot) | ≤ 500 ms (`timeToInitialDisplay`) |
  | Fully drawn with live data | ≤ 1 s |
  | Warm start | ≤ 200 ms |
  | 450-row fling, frame time | P95 ≤ 8.3 ms, P99 ≤ 16.7 ms (120 Hz) |
  | Tap to visible feedback | within 1 frame |
  | Toggle to *Applied*, engine running, before force-stop | ≤ 600 ms |
  | Resume refresh | ≤ 150 ms |

  These are pending measurement.
- **Testing.**
  - JVM tests: the api=1 record parser (fixtures taken from CONTROL-API's examples,
    including unknown keys and missing `end`), rule-file round-trip byte fidelity, and
    the folder rules (B4, design A3).
  - Compose UI tests and Macrobenchmark on the AVD. It runs Magisk, which an APK can
    use, so the UI is testable off the phone for the first time.
  - Host tests for `sirm.sh` `commit` and `restore` (dossier W3).
- **Gate.** `./scripts/check.sh` stays the single entry: shellcheck, the `sirm.sh`
  host tests, `./gradlew check assembleRelease`, the no-`INTERNET` assertion, and the
  module build. Local only, no hosted CI (not requested).
- **Observability.** An in-app diagnostics page (N7 "Copy diagnostics") with a timing
  ring per root call and Macrobenchmark results in `docs/performance/`. No telemetry.

## System Shape

- Runtime surfaces:
  - app process: UI, view models, PackageManager, icons, caches;
  - root process: the RootService;
  - `isolad`, or Rikka's server;
  - the module's boot watcher and CLI (`sirm.sh`, `action.sh`).
- Module boundaries (Gradle modules):

  | Module | Holds |
  |---|---|
  | `:app` | UI and navigation |
  | `:core` | Rules model and JSON tree, the api=1 parser, the domain logic. Pure Kotlin, JVM-testable |
  | `:root` | The AIDL interface and the RootService. The only code that runs as root |
  | `:baselineprofile` | Profile generation |

  `sirm.sh` stays in `module/bin/` and is copied into the APK assets at build time.
- Data flow:
  1. On launch, the cached snapshot renders, then PackageManager loads in parallel with
     binding the RootService.
  2. Next: `readRules()`, `backend()`, then `engine status` and `engine rules`.
  3. The live view model replaces the stale one.
  4. A toggle produces an optimistic UI change, then `commit()`, then the pill.
- External integrations: CONTROL-API api=1 (CLI), the Storage Isolation server through
  `sirm.sh`, and the root manager's `su`.
- Domain model source: `docs/REQUIREMENTS.md`.

## Pending Evidence

- **P1, root service under KernelSU Next.** Status: open, not blocking the stack pick.
  Questions:
  - Does libsu RootService start under KernelSU Next with NeoZygisk, and in what time?
  - What do one AIDL call, one `isolad status` and one `sirm.sh commit` cost on the
    Pixel?

  Method: a disposable `frank-prototype` APK. AVD first; then the Pixel, installed only
  with the owner's go and running read-only calls only (no commit there). If it fails
  under KernelSU Next, the fallback is libsu's persistent main shell, which keeps the
  persistent-root benefit.
- **P2, the Baseline Profile effect.** Status: open. Macrobenchmark of the first
  vertical slice, with and without the profile, on the AVD.

## Scaffold Plan

Created at execution, not now.

| Path | Holds |
|---|---|
| `android/settings.gradle.kts`, `android/gradle/libs.versions.toml` | Pinned versions |
| `android/app/` | Compose UI |
| `android/core/` | Model, parser, JVM tests |
| `android/root/` | AIDL, RootService |
| `android/baselineprofile/` | Profile generation |

Gradle copies `module/bin/sirm.sh` into the app's assets. `build.sh` builds the APK
and puts it in the module zip. Validation: `./scripts/check.sh`.

Toolchain:

- **Already on this Mac:** JDK 17, the SDK at `/opt/homebrew/share/android-commandlinetools`
  (build-tools 36, platforms 34 and 36), and a cached Gradle 9.5.1.
- **Needs the owner's approval to download:** AGP, Kotlin, the Compose BOM, libsu and
  kotlinx-serialization, from Google Maven and Maven Central.
- **Platform 37 (Android 17):** install only if needed.

## Migration and Rollout

- **Isola 2.1 — ship it as the last WebUI release.** rc1 is already on the Pixel and
  verified with the engine (R6). Shipping it gives existing 2.0 users engine support and
  the trailing-newline fix now, instead of leaving them on a `sirm.sh` that can't see
  the engine until 3.0.

  After 2.1, the WebUI gets critical fixes only. N7, N6 and N1 move to the native app.
  Rejected: skipping 2.1, which strands 2.0 users for the whole native build.
- **Stages:**
  1. Host tests for the `sirm.sh` write path, plus `commit`.
  2. The toolchain (with the owner's download approval) and the `:core` parser and
     model tests.
  3. First vertical slice, on the AVD: RootService, `readRules`, the list, one toggle
     through `commit`, and the engine reload.
  4. P1 on the Pixel (with the owner's go).
  5. Parity with 2.1's screens.
  6. N7, N6, N1.
  7. Baseline Profile and Macrobenchmark against the targets.
  8. Release 3.0.0.
- **Compatibility:** the 3.0 zip keeps `sirm.sh`'s old commands for CLI users. The
  rule-file format and backups are unchanged. The WebUI folder is removed in 3.0, so
  the manager shows no WebUI button.
- **Rollback:** reinstall the 2.1 zip and uninstall the APK. No data migration either
  way.
- **Rollback signal:** any rule-file byte difference in the round-trip tests, any apply
  refused that 2.1 accepts, or the targets missed by 2× after profiling.

## Implementation Sequence

- Foundation: `sirm.sh commit` and the host tests; the Gradle project; `:core` with the
  parser and the JSON tree, with tests.
- First vertical slice: list, toggle, commit and reload through the RootService. This
  exercises the riskiest decisions: root under KernelSU Next and the write path.
- Hardening:
  - all screens and states from the design draft;
  - icons and caches;
  - the notification receiver;
  - the Baseline Profile.
- Launch gates:
  - `check.sh` green, including the no-`INTERNET` assertion;
  - Macrobenchmark targets met on the Pixel;
  - R6-style checks on the Pixel with the owner's go;
  - the signed release.

## Verification

- Unit: the api=1 parser (unknown keys, unknown kinds, missing `end`, exit codes 3, 4
  and 6), JSON round-trip byte fidelity, folder rules, and frozen order.
- Contract: `sirm.sh commit` gives the same file, backup and SHA as 2.1's
  stage, append and apply sequence.
- Integration: the AVD runs the APK with Magisk root against the engine module
  installed there.
- Build: `./gradlew check assembleRelease` inside `check.sh`, and an `aapt2`
  permission dump.
- Smoke on the Pixel: cold start, toggle one app, server sheet, Reload rules (each with
  the owner's go).
- Observability: the diagnostics timing ring is filled after each root call.

## ADRs to Write

- ADR-0001 (this one): the native Compose + Material 3 app replaces the WebUI. Rejected:
  WebUI, Miuix, Views, Flutter.
- ADR-0002: the libsu RootService is the only root boundary, and `sirm.sh` is the only
  writer, bundled in the APK. Rejected: `su` per call, Kotlin writers, a custom daemon,
  the isolad socket. Revisit: P1 results.
- ADR-0003: the app plus module packaging, one version source, and signing-key custody.
  Rejected: an APK-only or module-only release.

## Risks And Assumptions

- Risks:
  - RootService under KernelSU Next with NeoZygisk (P1).
  - `pm install` from `customize.sh` fails on some install paths; there's a fallback
    through the action button.
  - Signing-key loss.
  - Compose Material 3 changes between versions; pin the BOM.
  - Dynamic colour against the design's teal state colour needs the owner's eye in the
    native addendum.
- Assumptions:
  - The target is the owner's Pixel on Android 17; minSdk 30 (Android 11), because
    the WebUI-era requirements assume 11+.
  - The engine keeps api=1 through the Rust rewrite (stated by the coordinator).
- Revisit triggers: P1 fails; targets missed after profiling; the owner wants a HyperOS
  look (N2).

## Decisions recorded (owner, 2026-11-29)

1. Component library: **Material 3** ("Material 3 (Recommended)").
2. Isola 2.1: **ship it as the last WebUI release** ("作为最后一版 WebUI 发布").
3. Dossier packages approved: W0, W3, W5, W4.

## Open Questions

1. **Dynamic colour or a fixed teal theme?** Default: dynamic colour with teal as the
   fallback. Settled in the native addendum (`product-design`).
2. **Toolchain downloads** (AGP, Kotlin, Compose, libsu): approve when the build
   starts. Default: ask at that step.
3. **Probe P1 on the Pixel:** installing the probe APK needs the owner's go. Default:
   ask after the AVD run.

## Handoff

- Status line: `docs/architecture/ADR-0001-ui-stack.md`, accepted. It replaces the
  earlier option-A record.
- Decisions awaiting the owner: none for the stack. The open questions above come up
  at their stages.
- For the coordinator: the roadmap swaps the fast path and the WebUI-based N7, N6 and
  N1 for the native track. This session doesn't edit the roadmap.
- Next step: approval, then `product-design` (native addendum) and `plan-tasks`
  (stages 1–3), with P1 as a `frank-prototype` probe.
