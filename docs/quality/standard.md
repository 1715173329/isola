# Quality standard: Isola

Status: proposed · Date: 2026-11-29 · HEAD: 2379e8f (before this change)
Re-analysis triggers: see section 5 · Previous: none
Precedence: owner rules and `AGENTS.md` > ranked scenarios below > the Android "product"
tier (Android lint, detekt defaults, ktlint) and ShellCheck warnings > local consistency >
pack preference.

Scope: the native app under `android/` (Kotlin: `:app`, `:core`, and later `:root` and
`:baselineprofile`, per ADR-0001), and `module/bin/sirm.sh` with the other module scripts
(POSIX sh). `module/webroot/app.js` is frozen after 2.1: critical fixes only, still checked
by `node --check`. Mode: scaffold (W4 in `docs/renovation/2026-11-29-dossier.md`).

## 1. Signals

| Signal | Value | Source |
| --- | --- | --- |
| Stage and audience | Released product (2.0 public, 2.1 rc), rooted power users. 3.0 is a rewrite of the UI as a native app | `README.md`, `module/module.prop`, ADR-0001 |
| Domain and criticality | Edits a root-owned rule file that decides storage isolation for every app. A bad write can expose or hide user files, or break the official app's parser | `AGENTS.md` product invariants, `docs/REQUIREMENTS.md` C1–C4 |
| Owner invariants | Untouched fields written back unchanged and in order; SHA check, backup, temp plus rename, `root:root` 600 and the SELinux label; `sirm.sh` the only writer; no network, no telemetry; clean-room | `AGENTS.md`, ADR-0001 |
| Product type | Android app (Compose UI, root service over AIDL) plus shell scripts run as root | ADR-0001 System Shape |
| Dynamism | High: 12 commits in 3 days, the UI stack replaced on 2026-11-29 | `git log` |
| Team and review | One owner, every source commit agent co-authored, no hosted CI, no PR review | `hotspots.py`, `AGENTS.md` |
| Toolchain and current tier | Before this change: ShellCheck (`-S warning`), `node --check`, JSON validity. Added here: Android lint, detekt, ktlint, Kotlin warnings as errors, JVM tests | `scripts/check.sh`, `android/` |
| Measurement rung used | Project tools (lint and test counts) and `hotspots.py`; Kotlin has no history yet, so attribute ratings for Kotlin are judgment | this run |

Hotspots (whole history, `hotspots.py`): `module/webroot/app.js` 0.75, `module/bin/sirm.sh`
0.50, `dev/mock.js` 0.15; the three co-change in every feature commit. Kotlin is new code.

### 1.1 Sources

| Source | URL | Version or edition | Seen | Checked by | Read level | Shaped |
| --- | --- | --- | --- | --- | --- | --- |
| Android lint | developer.android.com/studio/write/lint | AGP 9.5.3 | 2026-11-29 | recorded (version from Google Maven metadata) | summary | 3.1 lint floor |
| detekt | detekt.dev | 1.23.8 (latest stable; 2.0 is alpha.6) | 2026-11-29 | Maven Central metadata | summary | 3.1, 5 (watch) |
| ktlint | pinterest.github.io/ktlint | 1.8.0, `ktlint_official` style | 2026-11-29 | Maven Central metadata | summary | 3.1 formatter |
| Kotlin coding conventions | kotlinlang.org/docs/coding-conventions.html | Kotlin 2.4.21 | not checked | not fetched this run; bundled JVM pack used | — | 3.2 |
| ShellCheck | shellcheck.net | installed version | 2026-11-29 | recorded (`check.sh` already runs it) | summary | 3.1 shell floor |
| CONTROL-API api=1 | `isola-engine/docs/architecture/CONTROL-API.md` | api=1, 2026-11-28 | 2026-11-29 | full text | full text | Q3 |

Pinned tool versions: AGP 9.5.3, Kotlin 2.4.21, Gradle 9.9.3, detekt-cli 1.23.8 (`-all`
jar), ktlint-cli 1.8.0 (`-all` jar), JUnit 6.1.3, JDK 17 (`android/gradle/libs.versions.toml`).
Watch: detekt 2.0 (alpha; it parses current Kotlin, 1.23.8 parses with Kotlin 2.0.21).

## 2. Ranked quality attributes

| ID | Attribute | Scenario (source, stimulus, artifact, environment, response, measure) | Importance | Risk | Evidence | Check |
| --- | --- | --- | --- | --- | --- | --- |
| Q1 | Compatibility (file fidelity) | The app parses a rule file the official app wrote, the user edits one rule, Isola writes it; every other byte is unchanged and an untouched file is byte-identical | H | H | `AGENTS.md` invariant; 2.0 shipped a trailing-newline bug in `sirm.sh` (P4 hand-over) | `:core` `JsonDocumentTest`, `RuleFileTest` (every `dev/*.json`, with and without a trailing newline) |
| Q2 | Data safety (writes) | A write races an edit made elsewhere, or fails half way; nothing is overwritten, a backup exists first, the file keeps owner, mode and label | H | H | `AGENTS.md`; `sirm.sh` hotspot 0.50 | `sirm.sh` host tests (NA1.a, `tests/sirm/`); ShellCheck; review of every write path |
| Q3 | Interoperability (engine contract) | A newer engine adds a key, a record kind or a state, or a reply is cut short; the app ignores what it does not know and reports a truncated reply as such | H | M | CONTROL-API §5 additive-only rule | `:core` `EngineReplyTest` over the engine's golden replies |
| Q4 | Privacy (no network) | A dependency update adds `android.permission.INTERNET`; the build fails before an APK exists | H | M | `AGENTS.md`, ADR-0001 | `:app:check<Variant>NoInternet` in `./gradlew check`; later `aapt2 dump permissions` on the release APK (M2) |
| Q5 | Recoverability (Undo) | The user taps Undo within 5 s; the previous file is restored byte for byte, and Undo is refused if the file changed since | H | M | `REQUIREMENTS.md` H2, design A5 | `:core` `UndoStateTest` (SHA-256) |
| Q6 | Responsiveness | A root call or a PackageManager scan runs during scrolling; frames stay within budget and no root I/O runs on the main thread | H | M (no UI code yet) | ADR-0001 performance targets | Review now; Macrobenchmark budgets from `runtime-performance` (NA5) become fitness functions |
| Q7 | Concurrency safety | Coroutines and Binder callbacks update UI state; state is changed in one place and models are immutable | M | M (no UI code yet) | ADR-0001 data flow | Review; immutable `:core` models by construction |
| Q8 | Modifiability (boundaries) | `:core` stays pure Kotlin so its rules are tested on the JVM; root code lives only in `:root` | M | L | ADR-0001 module table | `:core` uses the Kotlin JVM plugin, so Android APIs do not compile there |

Not ranked here, and why: binary size and cold-start numbers (owned by `runtime-performance`
with measured budgets, NA5); accessibility and copy (owned by the design addendum and
`better-*` reviews); security of the root service interface (an architecture decision in
ADR-0002, NA1.a).

## 3. Standard

### 3.1 Floor

All of it runs in `./gradlew check` (inside `./scripts/check.sh`) and gates at zero.

- Formatter: ktlint 1.8.0, `ktlint_official` style, `max_line_length = 120`
  (`android/.editorconfig`). Fix with `./gradlew ktlintFormat`; `ktlintCheck` never writes.
- Static analysis: detekt 1.23.8 default rules plus `android/config/detekt.yml` (four
  reasoned changes, listed in section 5). Any finding fails.
- Android lint on `:app` and `:core` (`com.android.lint`): `abortOnError`,
  `warningsAsErrors`, `checkDependencies` on `:app`.
- Kotlin compiler: `allWarningsAsErrors` in every module; `explicitApi()` in `:core`, so
  its public surface is deliberate.
- Dependency integrity (NA2): `android/gradle/verification-metadata.xml` pins the sha256
  of every resolved artifact and its metadata; JitPack serves only the libsu group. A
  changed or unknown artifact fails resolution. Robolectric (test-only, owner approved
  2026-11-29) runs offline: its Android SDK jar is a Gradle dependency like any other, so
  it is pinned too, and Robolectric never downloads at test time. The NA2 additions were
  also checked against Maven Central's own `.sha256` / `.sha1` files (69 of 69 equal).
- Shell: ShellCheck `-s sh -S warning` on the module scripts, `-S warning` on the tools
  (`scripts/check.sh`, already in place).
- Ratchet: none needed. Every tool reports zero today, so the gate is zero findings
  (`docs/quality` holds no baseline files). Add a native baseline file only if a tool
  upgrade brings findings that cannot be fixed in the same change.

### 3.2 Practices that apply here

| Practice | Protects | Applies where | Does not apply where | Check |
| --- | --- | --- | --- | --- |
| Lossless parse, local edit: keep every token and whitespace, edit by returning a new tree | Q1 | The rule file (`core/json`, `core/rules`) | Engine records, which are read-only and parsed by name | Round-trip and edit-locality tests |
| Strict input, total output: the rule-file parser rejects anything outside RFC 8259 (and malformed UTF-8) instead of guessing; the engine parser never throws on content and classifies the reply | Q1, Q3 | `JsonDocument.parse`; `EngineReply.parse` | — | `JsonDocumentTest` invalid cases; `EngineReplyTest` unknown and truncated cases |
| One writer: only `sirm.sh` writes the rule file; Kotlin builds bytes and hands them over | Q2 | All rule-file writes | Reads (`readRules()` reads directly) | Review: no `FileOutputStream` or `Files.write` on the rule file in Kotlin |
| Look up by name, ignore the unknown | Q3 | Every api=1 record and key; unknown `state` values map to `UNKNOWN` and count as not active | — | `EngineReplyTest` |
| Immutable models, state changed in one place | Q5, Q7 | `:core` values; view models expose `StateFlow` | Compose-internal `remember` state | Review |
| No blocking work on the main thread: root calls, file I/O and PackageManager scans run on `Dispatchers.IO` or `Default` | Q6 | `:app`, `:root` from NA2 | `:core` (pure, called from workers) | Review; StrictMode in debug builds (M3) |
| Guard clauses first, then one result expression | readability | All Kotlin | — | detekt `ReturnCount` with guard clauses excluded |
| No `!!` on data from outside the process (files, engine output, Binder, PackageManager) | Q1, Q3 | Production code | Tests, where a failed assumption should crash | Review |
| A characterization test before any refactor of `sirm.sh` | Q2 | `sirm.sh` | New Kotlin code, which is written with its tests | NA1.a host tests |

### 3.3 Practices that do not apply here

- Coverage targets: no global number. Changed code ships with the tests that pin its
  attribute (section 2); Kover changed-line coverage can be added if gaps appear (M5).
- Line or function-size caps beyond detekt's defaults: sizes are read in hotspots, not
  gated. The one exception is recorded in section 5.
- ArchUnit-style boundary tests: two modules, and Gradle dependencies already enforce the
  boundary. Revisit when `:root` arrives.
- New linting for `app.js`: it is frozen after 2.1.

### 3.4 Comments

- English; few. Only the non-obvious why, invariants and units, contracts at trust
  boundaries (the rule file, CONTROL-API, AIDL), and KDoc on `:core`'s public API with its
  failure modes. A comment that states a contract is re-checked when that code changes.
  No owner-stated exception.

### 3.5 Thresholds

| Metric | Baseline | Rule | Source of baseline |
| --- | --- | --- | --- |
| ktlint findings | 0 | stays 0 | `./gradlew check`, 2026-11-29 |
| detekt findings | 0 | stays 0 | `./gradlew check`, 2026-11-29 |
| Android lint issues (`:app`, `:core`) | 0 errors, 0 warnings | stays 0 | `./gradlew check`, 2026-11-29 |
| Kotlin compiler warnings | 0 | stays 0 (warnings are errors) | same |
| ShellCheck warnings on module scripts | 0 | stays 0 | `./scripts/check.sh`, 2026-11-29 |
| `:core` JVM tests | 92 pass, 0 skipped | no skipped or disabled tests | `./gradlew check`, 2026-11-29 (NA2; 48 before) |
| `:root` JVM tests | 14 pass, 0 skipped | no skipped or disabled tests | same (NA2) |
| `:app` JVM tests | 31 pass, 0 skipped: 20 plain, 11 Compose UI tests on Robolectric (API 35) | no skipped or disabled tests | same (NA2) |
| `:app` device tests | 11 Compose UI tests and the root timing test: all pass on emulator-5556 | run on the AVD with the control centre's OK | NA2 sitting, 2026-11-29 |
| Merged manifests declaring INTERNET | 0 of 2 variants | stays 0 | `:app:check{Debug,Release}NoInternet` |

## 4. Modification plan

Hotspots (whole history): `module/webroot/app.js` (0.75, frozen), `module/bin/sirm.sh`
(0.50), `dev/mock.js` (0.15, follows `app.js`).

| Step | Target | Protects | Kind | Preservation check | Depends on | Owner Skill | Effort |
| --- | --- | --- | --- | --- | --- | --- | --- |
| M1 | `module/bin/sirm.sh` write path and `commit` | Q2 | test | Host tests written first against 2.1 behaviour | — | NA1.a (`system-architecture`, then `qa`) | M |
| M2 | Release APK permissions: `aapt2 dump permissions` in `check.sh` once `assembleRelease` joins the gate | Q4 | rule | The merged-manifest check stays as the first line | NA4.b | `qa` | S |
| M3 | StrictMode (thread and VM policies, death on network) in debug builds | Q6, Q4 | rule | Debug-only; release unchanged | NA2 first screen | `frank-system-architecture` for the policy, then `qa` | S |
| M4 | Macrobenchmark budgets as fitness functions | Q6 | rule | Budgets come from measured numbers with their fingerprint | NA5 | `runtime-performance` | M |
| M5 | Kover changed-line coverage report (informational) | Q1–Q5 | rule | Report only, no gate | when gaps appear | `qa` | S |

Left alone on purpose: `app.js` and `dev/mock.js` (frozen with the WebUI after 2.1; cold
once 3.0 ships).

## 5. Maintenance plan

- Ratchets: none; every count is zero and gated at zero (section 3.5).
- Fitness functions: the round-trip test over every `dev/*.json` and the no-INTERNET check
  run on every `./scripts/check.sh`. Refresh the engine golden replies in
  `android/core/src/test/resources/engine/` whenever the engine's goldens change (per
  engine release).
- Suppressions and relaxations (each with its reason; review at every re-analysis):
  - detekt `FunctionNaming` ignores `@Composable`: Compose functions are PascalCase.
  - detekt `UnusedPrivateMember` ignores `@Preview`: previews are used by the IDE.
  - detekt `ReturnCount` excludes guard clauses: early-return validation reads best.
  - detekt `MagicNumber` ignores enum arguments: an enum argument is the constant's
    definition (CONTROL-API exit codes).
  - detekt `MagicNumber` ignores property declarations (NA2): a named property is the
    constant's definition too. It covers the design-token tables (the colour roles
    generated from `design/native/teal-scheme.json`, easing curves, tile colours).
  - `@Suppress("TooManyFunctions")` on `RulesController` (NA2): it is one state machine
    confined to the main thread; splitting it would spread its invariants (one write in
    flight, batching, rollback, Undo, the B11 replay) across classes.
  - `@Suppress("TooManyFunctions")` on `JsonText.Parser`: a recursive-descent parser has one
    function per grammar rule.
  - `@Suppress("TooManyFunctions")` on `RootConnection` (NA3.c): it is the one Binder client,
    with one small function per AIDL call; the calls grow with the interface.
  - `@Suppress("TooManyFunctions")` on `RootImpl` (NA3.b, after the NA3.c merge): one
    override per AIDL call, each one line over `RootOps` or `ServerOps`.
  - `@Suppress("TooManyFunctions")` on `FoldersViewModel` (NA3.b): one function per S3/S4
    action, each a few lines over `:core`.
  - `@Suppress("DEPRECATION")` on `AppOpsManager.unsafeCheckOpRawNoThrow` (NA3.b): the
    AttributionSource form that replaces it at API 37 doesn't exist at minSdk 30.
  - Android lint `GradleDependency`, `NewerVersionAvailable`, `AndroidGradlePluginVersion`
    disabled: they look up newer versions over the network; versions are pinned and change
    in their own commits.
- Re-analysis triggers (`:root` and the first Compose screens arrived with NA2, so a
  re-analysis is due before NA3 ends): `:root` or `:baselineprofile` added; the first Compose screens
  (NA3); any AGP, Kotlin, detekt or ktlint bump; detekt 2.0 stable (then move off 1.23.8);
  a defect found in `:core` or `sirm.sh` (add a check for its class); the owner rejects a
  rule.
- Rejected suggestions: none yet.

## 6. Measurement and limits

- Ran, in place (owner-approved change task): `./gradlew check` and
  `./gradlew check --rerun-tasks` (green); `./scripts/check.sh` (OK); the no-INTERNET
  check against a manifest with INTERNET injected (failed as intended, then reverted);
  `hotspots.py --ext sh` (read-only).
- Not run: anything on a device (the app on the phone, logcat, mountinfo); Macrobenchmark;
  `assembleRelease` and R8 (not part of this gate yet); the Kotlin coding-conventions page
  was not fetched.
- Inference: the importance and risk of Q6 and Q7 are judgment, since no UI or root code
  exists yet.
