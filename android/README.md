# Isola 3.0 native app (`android/`)

The Gradle project for the native app that replaces the WebUI
([ADR-0001](../docs/architecture/ADR-0001-ui-stack.md)).

| Module | Holds |
| --- | --- |
| `:app` | The single Compose Material 3 activity (an empty shell until NA2) |
| `:core` | Pure Kotlin/JVM: the rule-file tree, the CONTROL-API api=1 parser, folder rules, Undo |
| `:root`, `:baselineprofile` | Planned (NA2, NA5) |

## Commands

Needs JDK 17 and the Android SDK with platform `android-37.2` (`ANDROID_HOME`, or
`sdk.dir` in `local.properties`).

- `./gradlew check`: ktlint, detekt, Android lint, the `:core` JVM tests and the
  no-INTERNET check on every variant's merged manifest. `../scripts/check.sh` runs it.
- `./gradlew ktlintFormat`: rewrite Kotlin files to the ktlint style.
- `./gradlew :core:test`: the JVM tests alone.

Every version is pinned in `gradle/libs.versions.toml`. Dependencies come only from Google
Maven and Maven Central; the Gradle Plugin Portal is not used. The quality rules are in
[`docs/quality/standard.md`](../docs/quality/standard.md).

## The rule-file tree

ADR-0001 names kotlinx-serialization's `JsonObject` for the rule file. `:core` uses its
own small lossless tree instead (`core/json`). It keeps every token and every run of
whitespace, so an edit changes only the bytes of the edited member. `JsonObject`
re-serializes the whole file and drops formatting and escapes: for example, Gson's
`=` becomes `=` in fields Isola never touched. The tree has no dependencies.
