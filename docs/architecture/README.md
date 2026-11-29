# Architecture decisions

Read the matching record before changing the UI stack, the root boundary, the
rule-file write path, or packaging.

## Records

| ID | Decision | Status |
|---|---|---|
| [ADR-0001](ADR-0001-ui-stack.md) | A native Android app (Kotlin, Jetpack Compose, Material 3) replaces the WebUI in 3.0; 2.1 is the last WebUI release | accepted 2026-11-29 |

## Planned

These files don't exist yet. The sessions named in
[`docs/plans/native-app-plan.md`](../plans/native-app-plan.md) write them.

| ID | Decision | Plan item |
|---|---|---|
| ADR-0002 | The libsu RootService is the app's only root path, and `sirm.sh`, bundled in the APK, is the only writer of the rule file | NA1.a |
| ADR-0003 | Packaging: one module zip that carries the APK, one version source (`module/module.prop`), signing-key custody | NA4.b |
| `sirm-contract.md` | The contract between the RootService and `sirm.sh`: every command (including `commit`), its keys and exit codes | NA1.a (dossier W5) |
