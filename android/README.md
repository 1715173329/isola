# Isola 3.0 native app (`android/`)

The Gradle project for the native app that replaces the WebUI
([ADR-0001](../docs/architecture/ADR-0001-ui-stack.md)). The design it builds is
[`design/NATIVE-ADDENDUM.md`](../design/NATIVE-ADDENDUM.md) on top of
[`design/DESIGN-DRAFT.md`](../design/DESIGN-DRAFT.md).

| Module | Holds |
| --- | --- |
| `:app` | The single Compose Material 3 activity: theme, shared components, navigation, the rules pipeline, S1 and the slice's S2 |
| `:core` | Pure Kotlin/JVM: the rule-file tree, the CONTROL-API api=1 parser, `sirm.sh` replies, the load check, the S1 list model, the snapshot codec, folder rules, Undo |
| `:root` | The root boundary ([ADR-0002](../docs/architecture/ADR-0002-root-boundary.md) and Amendment 1, as built: [`root-service.md`](../docs/architecture/root-service.md)): the AIDL interface, the libsu RootService, the `RuleWriter`, the app-side client, and the bundled `sirm.sh` |
| `:baselineprofile` | Planned (NA5) |

## Commands

Needs JDK 17 and the Android SDK with platform `android-37.2` (`ANDROID_HOME`, or
`sdk.dir` in `local.properties`).

- `./gradlew check`: ktlint, detekt, Android lint, the JVM tests of all three modules
  (the Compose UI tests among them, on Robolectric), the no-INTERNET check on every
  variant's merged manifest, and a build of the device test APK. `../scripts/check.sh`
  runs it.
- `./gradlew ktlintFormat`: rewrite Kotlin files to the ktlint style.
- `./gradlew :core:test :root:testDebugUnitTest :app:testDebugUnitTest`: the JVM tests alone.
- The Compose UI tests live in `app/src/sharedTest/`: `check` runs them on the host with
  Robolectric (API 35, offline; its SDK jar is a pinned Gradle dependency), and the device
  test APK carries them too, with `RootTimingTest`. On the shared AVD a device run is a
  locked sitting with the control centre's OK (AGENTS.md); use
  `docs/evidence/na2/na2-roundtrip.sh`, not `connectedAndroidTest`, which can pick up
  other devices.

Every version is pinned in `gradle/libs.versions.toml`. Dependencies come from Google
Maven and Maven Central, plus libsu from JitPack, which `settings.gradle.kts` limits to
the `com.github.topjohnwu.libsu` group. `gradle/verification-metadata.xml` pins the
sha256 of every artifact and its metadata, so a changed or new artifact fails the build.
After a deliberate version change, regenerate it and review the diff:

```bash
./gradlew --write-verification-metadata sha256 check assembleRelease assembleDebug
```

The quality rules are in [`docs/quality/standard.md`](../docs/quality/standard.md).

## How the app works

Startup (ADR-0001 data flow, addendum B11):

1. `IsolaApplication` builds `data/AppContainer` and starts three things off the main
   thread: the snapshot load, PackageManager, and the root service (`RootConnection`).
2. The splash screen stays until the snapshot is showing, so the first frame has the
   last list, with live switches and the *Loading* pill. With no snapshot, it shows
   skeleton rows.
3. The live read replaces it: one `readState` call (the rule file, `isolad status` over
   the engine's socket, the backend facts; no `sirm.sh`). The snapshot is written again a
   second after the live state settles.

A toggle (`data/RulesController`): the switch flips in the same frame and the Undo
snackbar shows. After 150 ms (so quick successive toggles batch into one write) one pump
runs `commit` (the `RuleWriter`: `sirm.sh commit <sha> <bytes>`, file on stdin),
`readState`, `sirm.sh restart <n>`, and the load check (`isolad rules` through the api=1
parser, or the server's `ADDED=` lines). Edits made meanwhile join its next commit; none
is refused. The pill goes *Applying*, then *Applied*, *Stopped* or *Not applied*. A
failed write rolls the switches back and says why, with **Retry**. A conflict overwrites
nothing and raises *Rules changed elsewhere*. Undo restores the previous bytes exactly.
An engine that is turned off but still running (`pending`, engine 0.2.0) stays the
backend, with the *Engine turns off at reboot* banner.

## The root boundary (`:root`)

`IIsolaRoot.aidl`, version 1 (not released yet; once released, calls are only added).
The details and the reasons are in
[`docs/architecture/root-service.md`](../docs/architecture/root-service.md).

| Call | Runs | Notes |
| --- | --- | --- |
| `readState()` | java.io read and sha256 of the rule file; `isolad status` (socket first, CLI fallback); the engine's `disable`/`remove` files; a `/proc` scan for Storage Isolation when the engine isn't the backend | No `sirm.sh`; target under 5 ms on the AVD |
| `engine(command)` | `isolad status`, `rules` (socket first) or `version` (CLI) | Anything else is refused with exit 2 before it runs |
| `commit(sha, bytes)` | the `RuleWriter`; today `SirmRuleWriter`: `sh <bundled sirm.sh> commit <sha> <n>`, bytes on stdin | `sha` must be 64 hex digits or `none`; one write at a time; returns `Saved`, `Conflict` or `Failed` |
| `reload(n)` | `sh <bundled sirm.sh> restart <n>` | |

`RuleWriter`'s KDoc is the writer contract; the Kotlin writer of Amendment 1 implements
the same interface, so swapping it changes nothing outside `:root`. Every call is logged
with its time under the logcat tag `IsolaTiming`.

- The build copies `module/bin/sirm.sh` into the APK's assets and writes its sha256
  into the generated `BundledSirm` (`:root:bundle*Sirm`), so the APK and the module zip
  of one commit carry the same script.
- The root service installs that copy at
  `/data/adb/storage_isolation_rule_manager/app/sirm.sh` (mode 600, in Isola's own
  700 data dir) and checks its sha256 against `BundledSirm` before every run. It is
  never executed directly, only as `sh <file>`.
- No other app code runs `su`, opens a root shell or touches `/data/adb`.

## For NA3: where things go

Each NA3 session owns one feature package; the shared base below is used, not copied.

| Path (under `app/src/main/kotlin/io/github/nongfsq/isola/`) | What | Owner after NA2 |
| --- | --- | --- |
| `ui/theme/` | `IsolaTheme` (dynamic colour, teal fallback from `teal-scheme.json`), `IsolaTheme.colors` (`page`, `group`, `field`, `track`, the caution roles), type, `IsolaShapes`, `IsolaMotion` (I1 tokens, `*For(reduced)`), `LocalReducedMotion` | shared; change by agreement |
| `ui/components/` | `IsolationSwitch` (list and page sizes), `StatusPill`, `IsolaBanner`, `IsolaSnackbarHost`, `GroupCard`, `GroupLabel`, `Modifier.groupItem` (a group drawn one lazy item at a time), `SkeletonRow`, `SearchField` (trailing slot: S1's filter button), `AppIcon` (real icon from `LocalIconSource`, letter tile until it lands), `FullScreenState`, `IsolaIcons`, `IsolaLayout` | shared; add new components here |
| `ui/nav/` | `Routes` and `IsolaNavHost` with the screen motion (I2) | each NA3 session adds its own `composable(...)` block; the control centre merges |
| `ui/IsolaApp.kt` | S8 / S8b, and the one snackbar host with the event texts | shared |
| `data/` | `RulesController` (every rule edit goes through `edit(RuleEdit)`), `RulesState` (phase, file, backend, engine, pill), `Edits`, `PackageSource` (with `LabelCache`), `IconLoader`, `SnapshotStore`, `AppContainer` | shared; add edits to `Edits` |
| `feature/list/` | S1: search, the filter menu (`ListOptions`, `ListModels`), the *New* group (`NewApps`), frozen order | NA3.a |
| `feature/app/` | S2: header, permission label, warnings, isolation card (status line, shared-UID members), the Access group and the system-providers sheet; `PageStatus` and the page banners S2 and S3 share | NA3.b |
| `feature/folders/` | S3 and S4: quick picks, the folder tree from `listDirs`, crumbs, custom folders by path (add, rename, remove), the N6 conflicts banner, the preview | NA3.b |
| `feature/server/`, `feature/backup/`, `feature/exports/` | S5–S7: exports, the server sheet, backups, diagnostics | NA3.c |
| `feature/settings/` | S7's Settings rows (`SettingsRows`, the `POST_NOTIFICATIONS` ask), `SettingsPrefs`, `AppRestarter` (the `RulesController` hook behind "Restart apps after a change"), the Licences row | NA3.d |
| `feature/licences/` | S9: the notices `generate<Variant>Licences` writes from the resolved runtime classpath (`app/licences/notices.txt` maps each Maven group to its licence; a shipped group without one fails the build) | NA3.d |

Conventions the slice follows, and NA3 keeps:

- A screen's own notice that isn't a rule change (a locked folder's reason) goes through
  `LocalIsolaSnackbar`, which `IsolaApp` provides; rule changes keep using the
  `RulesController` events.
- Rule edits are `RuleEdit(names, message, transform)`, applied through
  `RulesController.edit`. Never write the file any other way. `names` are the rule names
  the edit touches; B11 uses them.
- Screens read `RulesState` and `PackageSource.apps`; heavy work (rows, filters) runs on
  `Dispatchers.Default` in the view model.
- Copy lives in `res/values/strings.xml`, 2.1 wording first.
- No divider lines, no check marks on selections, equal-width paired buttons, and every
  target at least 48 dp (addendum A, NA-A3, NA-A9).
- Motion comes from `IsolaMotion`; check `IsolaTheme.reducedMotion` for anything that
  moves through space or repeats.

What the slice left open is built: S7 (NA3.c), force-stopping changed apps after a change
(NA3.d, 2.1's "Restart apps after a change", through `RulesController`'s `AppliedHook`), and
the All-files (A) grant (NA3.b's `manageStorageOps()`). "Show system apps" in S7 and the
filter menu's *System apps* are one preference (`ListPrefs.systemApps`). NA3.a added icons, the label cache, the filter menu and the package-change
receiver (S1 only, while it is alive).

## The rule-file tree

ADR-0001 names kotlinx-serialization's `JsonObject` for the rule file. `:core` uses its
own small lossless tree instead (`core/json`). It keeps every token and every run of
whitespace, so an edit changes only the bytes of the edited member. `JsonObject`
re-serializes the whole file and drops formatting and escapes: for example, Gson's
`\u003d` becomes `=` in fields Isola never touched. The tree has no dependencies.
