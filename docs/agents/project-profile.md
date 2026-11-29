# Project profile

verified: 2026-11-29 (2379e8f, 2.1.0-rc1) · owner rules: AGENTS.md · status tokens: off

## Identity
- Isola: KernelSU Next module that manages Storage Isolation app rules on Android 17; 2.x has a WebUI, 3.0 a native app (source: README.md; docs/architecture/ADR-0001-ui-stack.md)
- Audience: rooted Android power users; open source under MIT (source: LICENSE)

## Stack
- Backend: POSIX sh for Android mksh, no jq; `sirm.sh` is the only rule-file writer (source: module/bin/sirm.sh; AGENTS.md)
- Backends in `sirm.sh`: Isola Engine (`isolad`, CONTROL-API api=1) when `isola_engine` is installed and enabled, printing `BACKEND=engine`; else Rikka's Storage Isolation server v355 (source: module/bin/sirm.sh:48-60; README.md)
- WebUI (2.x; critical fixes only after 2.1): plain HTML/CSS/JS in a KernelSU Next WebView, `window.ksu` bridge (source: module/webroot/; ADR-0001 Migration)
- Native app (3.0, planned): Kotlin, Jetpack Compose, Material 3, Gradle under `android/`; libsu RootService; minSdk 30 (decided: ADR-0001)
- Packaging: zip via build.sh, 3.0 adds the APK; one version source, `module/module.prop` (now v2.1.0-rc1 / 201) (source: build.sh; module/module.prop; decided: ADR-0001 Packaging)
- Target: Pixel on Android 17 (SDK 37), KernelSU Next + NeoZygisk (source: README.md; docs/evidence/R6-engine-webui-2026-11-29.md)

## Commands
- validate: `./scripts/check.sh` (shellcheck, node --check, JSON, module.prop, build); `./gradlew check` joins it with `android/` (source: scripts/check.sh; planned: docs/plans/native-app-plan.md NA1.c)
- build: `./build.sh` → `dist/Isola-<version>.zip` (source: build.sh)
- desktop preview: `python3 -m http.server`, then open `/dev/index.html` (source: README.md)
- device CLI: `adb shell 'su -c "sh /data/adb/modules/storage_isolation_rule_manager/bin/sirm.sh status"'` (source: README.md)
- AVD: `isola_pixel8_api36_gapis`, serial `emulator-5554`, Android 16, Magisk 31.1 root; pass `-s emulator-5554` to every adb call (source: docs/evidence/engine-control-api-2026-11-28.md:10)
- performance runs: Macrobenchmark on the AVD, then the Pixel with the owner's go (decided: ADR-0001 Performance targets)

## Validation baseline
- default: `./scripts/check.sh` (source: scripts/check.sh)
- needs approval: install on a device, server restart, logcat and mountinfo checks, every Pixel step (source: AGENTS.md)
- AVD limits: Magisk has no KernelSU WebUI bridge, so the real WebUI never runs there, only `dev/mock.js`; no Storage Isolation server on it; it is shared with the isola-engine project, which installs its engine zip and reboots it (source: docs/evidence/engine-control-api-2026-11-28.md:10-12,110; docs/evidence/ui-speed-baseline-2026-11-29.md:94)

## Conventions
- branches: base `main`, feature branches, the Isola control centre merges; English for code, comments, and docs (source: user-stated 2026-11-28; docs/plans/native-app-plan.md)

## Locations
- requirements: `docs/REQUIREMENTS.md`; design draft and rules: `design/DESIGN-DRAFT.md`; canvas sources: `design/artifact/project/` (source: docs/, design/)
- architecture and ADRs: `docs/architecture/` (index: README.md) (source: docs/architecture/)
- plans: `docs/plans/`; evidence: `docs/evidence/`; progress: `docs/progress/STATUS.md`; renovation: `docs/renovation/` (source: docs/)
- prototypes: `docs/prototypes/`; quality standard: `docs/quality/`; performance records: `docs/performance/` (planned: native-app-plan.md NA1.c, NA1.d; ADR-0001 Observability)
- native app source: `android/` (`:app`, `:core`, `:root`, `:baselineprofile`) (planned: ADR-0001 Scaffold Plan)
- product decisions: `docs/product/`; experience specs: `docs/product/experience/`; research: `docs/research/` (not created yet; user-stated 2026-11-28)

## Delivery
- gate: local — `./scripts/check.sh`; no hosted CI (source: scripts/check.sh; ADR-0001 Gate)
- release: module zip attached to a GitHub release per `v*` tag (last: v2.0.0); remote `github.com/Nongfsq/isola`, public; 3.0 also attaches the APK, signed with an owner-held key (source: git remote -v; git tag; decided: ADR-0001)

## Skill applicability
- ui-craft, ui-motion, product-design: apply to the WebUI and the native app (source: module/webroot/; design/)
- runtime-performance: adapted — Macrobenchmark on AVD then Pixel; no web deploy (source: ADR-0001)
- prototype: applies — probe P1 (RootService under KernelSU Next) (source: ADR-0001 Pending Evidence)
- code-quality: scheduled — standard seeded in `docs/quality/` with the Gradle scaffold (W4) (source: docs/renovation/2026-11-29-dossier.md)
- script-performance: not applicable — 5 small scripts, check.sh runs in seconds (source: scripts/check.sh; dossier W0)
- agent-ui, database-engineering: not applicable — no AI surface, no database (source: README.md)

## Boundaries
- device writes, server restart, force-stop, install, push, release need approval (source: AGENTS.md)
- no Rikka code or assets; no real configs or app lists in git; never edit `~/Github/isola-engine` (source: AGENTS.md; docs/plans/2.x-roadmap.md)

## Unknowns
- Pixel timings: KernelSU's per-shell cost, RootService start and per-call cost under KernelSU Next (probe P1)
- KernelSU or a WebUI host on the AVD: owner's call, needs a download approval (dossier RV11)
- Pinned AGP, Kotlin, Compose BOM, libsu versions: set by the Gradle scaffold (NA1.c)
