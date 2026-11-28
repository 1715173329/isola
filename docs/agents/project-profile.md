# Project profile

verified: 2026-11-28 (2.0 release) · owner rules: AGENTS.md · status tokens: off

## Identity
- Isola: KernelSU Next module and WebUI that manages Storage Isolation app rules on Android 17 (source: README.md)
- Audience: rooted Android power users; open source under MIT (source: LICENSE)

## Stack
- Backend: POSIX sh for Android mksh, no jq (source: module/bin/sirm.sh)
- WebUI: plain HTML/CSS/JS in a KernelSU Next WebView, `window.ksu` bridge (source: module/webroot/)
- Packaging: zip via build.sh; no package manager or dependencies (source: build.sh)
- Target: Android 17 (SDK 37), KernelSU Next, Storage Isolation server v355 (source: README.md)

## Commands
- validate: `./scripts/check.sh` (shellcheck, node --check, JSON, module.prop, build) (source: scripts/check.sh)
- build: `./build.sh` → `dist/Isola-<version>.zip` (source: build.sh)
- desktop preview: `python3 -m http.server`, then open `/dev/index.html` (source: README.md)
- device CLI: `adb shell 'su -c "sh /data/adb/modules/storage_isolation_rule_manager/bin/sirm.sh status"'` (source: README.md)

## Validation baseline
- default: `./scripts/check.sh` (source: scripts/check.sh)
- needs approval: install on a device, server restart, logcat and mountinfo checks (source: AGENTS.md)

## Conventions
- branches: base `main`, feature branches (source: user-stated 2026-11-28)
- language: English for code, comments, and docs (source: user-stated)

## Locations
- requirements: `docs/REQUIREMENTS.md` (source: docs/REQUIREMENTS.md)
- design draft and rules: `design/DESIGN-DRAFT.md`; canvas sources: `design/artifact/project/` (source: design/)
- product decisions: `docs/product/`; experience specs: `docs/product/experience/` (source: user-stated 2026-11-28)
- architecture and ADRs: `docs/architecture/`; research: `docs/research/` (source: user-stated 2026-11-28)
- plans: `docs/plans/`; validation evidence: `docs/evidence/`; progress: `docs/progress/` (source: user-stated 2026-11-28)
- prototypes: `docs/prototypes/`; renovation: `docs/renovation/`; quality: `docs/quality/` (source: user-stated 2026-11-28)

## Delivery
- gate: local — `./scripts/check.sh`; no hosted CI (source: scripts/check.sh)
- release: flashable zip from build.sh, attached to a GitHub release per `v*` tag; remote `github.com/Nongfsq/isola`, public (source: user-stated 2026-11-28)

## Skill applicability
- ui-craft, ui-motion, product-design: apply to the WebUI (source: module/webroot/)
- agent-ui: not applicable — no AI surface (source: README.md)
- database-engineering: not applicable — no database (source: README.md)
- runtime-performance: adapted — WebView on the phone; no web deploy (source: README.md)
- script-performance: deferred — 5 small scripts, check.sh runs in seconds; revisit if it grows (source: scripts/check.sh)
- code-quality: deferred — seed a standard before the next large change (source: design/DESIGN-DRAFT.md)

## Boundaries
- device writes, server restart, force-stop, install, push, release need approval (source: AGENTS.md)
- no Rikka code or assets; no real configs or app lists in git (source: AGENTS.md)

## Unknowns
- none open; owner decisions are recorded in design/DESIGN-DRAFT.md
