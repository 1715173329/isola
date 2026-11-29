# :core test fixtures

All data is fictional or uses public system package names.

- `rulefiles/`: rule files that exercise the order-preserving tree (pretty printing,
  CRLF and tabs, escapes, duplicate keys, number literals, a trailing tab and newline).
  The round-trip test also reads every `*.json` in the repository's `dev/`.
- `engine/`: isolad CLI replies copied unchanged from the engine's golden outputs
  (`isola-engine` `test/golden/isolad/`, commit a0e5136, 2026-11-29). Format: a `$`
  command line, `rc=<exit>`, then `--- stdout` and `--- stderr` sections. `<pid>`,
  `<t>` and `<dev>` are the golden files' placeholders for run-dependent values.
  `engine/v0.2.0/` holds the engine 0.2.0 replies (commit 17aebc3), whose `version` is the
  `<ver>` placeholder; `Fixtures.goldenOutput` fills `<ver>`, `<pid>` and `<t>`.
- `na2/`: small fictional rule files for the NA2 additions (`allRules`, `exportCount`,
  `withoutRule`, the S1 rows, and the rule file behind the engine golden `15-rules`).
  `edits*.json` have no trailing newline on purpose: their bytes are compared exactly.
  `status-pending-{disable,remove}.txt` are the 0.2.0 `14-status` golden with only the
  `pending` value changed (no golden of a turned-off engine exists).
  `p2-seed.json` is the engine's fictional `test/fixtures/p2-configuration.json`, copied
  unchanged: the rule file the AVD is seeded with.
