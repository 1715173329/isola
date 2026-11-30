# Architecture decisions

Read the matching record before changing the UI stack, the root boundary, the
rule-file write path, or packaging.

## Records

| ID | Decision | Status |
|---|---|---|
| [ADR-0001](ADR-0001-ui-stack.md) | A native Android app (Kotlin, Jetpack Compose, Material 3) replaces the WebUI in 3.0; 2.1 is the last WebUI release | accepted 2026-11-29 |
| [ADR-0002](ADR-0002-root-boundary.md) | The libsu RootService is the app's only root path, and `sirm.sh`, bundled in the APK, is the only writer of the rule file; `commit` takes the file on stdin and does the write only. Amendment 1: the app reads in process and gets a Kotlin writer, gated by a differential test against `sirm.sh commit`. Amendment 2: both writers keep the rule file's mode, 600 only for a new file | accepted, amended 2026-11-29 and 2026-11-30 |
| [ADR-0003](ADR-0003-packaging.md) | One module zip carries the app as `isola.apk`; `install-app.sh` installs it from `customize.sh`, with `action.sh` as the fallback; one version source (`module/module.prop`); the owner holds the release key outside git | proposed 2026-11-29 |
| [ADR-0004](ADR-0004-si-shim.md) | The next release is a system_server shim in Isola's module that answers Storage Isolation's own package-list request (action 7) on Android 17, so SI's app works again; WebUI frozen, no APK shipped, the 3.0 app and the engine parked | accepted 2026-11-30 |
| [`sirm-contract.md`](sirm-contract.md) | The contract between the RootService and `sirm.sh`: every command (including `commit`), its keys, records and exit codes, both backends, and what is stable | in force from 2.1 |
| [`root-service.md`](root-service.md) | How `android/root/` carries out ADR-0002 and Amendment 1: the AIDL calls, reads without `sirm.sh` (isolad's socket first, CLI fallback), engine 0.2.0's `pending`, the `RuleWriter` contract, where the bundled script goes | built in NA2 |

## Planned

None. The shim release is planned in [`docs/plans/shim-plan.md`](../plans/shim-plan.md); the parked 3.0 plan is [`docs/plans/native-app-plan.md`](../plans/native-app-plan.md).
