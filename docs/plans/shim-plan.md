# Plan: the Android 17 shim release (ADR-0004)

Owner, 2026-11-30: "做垫片，停其余". The scope is fixed: requirements K1–K7 (`docs/REQUIREMENTS.md` §4c). The control centre owns the plan. One worker does the code.

Not in scope: the 3.0 app, WebUI features, Isola Engine, the test-workflow redesign, option A.

## Tasks
| ID | Task | Who | Done when |
|---|---|---|---|
| SH0 | The owner's choices (module, version, invariant wording, device sitting); accept ADR-0004; reword AGENTS.md's invariants after the coordinator's own AGENTS.md edits are committed | control centre | **done** 2026-11-30: "全走推荐方案" (Q1–Q5 all A, checked in the coordinator's transcript); ADR-0004 accepted; AGENTS.md reworded. `shim-port` started on main `c4e2959` |
| SH1 | Port the prototype into `shim/`, with tests | worker `shim-port` | as below; `check.sh` passes |
| SH2 | Packaging into Isola's module | worker `shim-port` | as below; `check.sh` passes |
| SH3 | AVD check on emulator-5556 | control centre | install, idle reason, no crash, WebUI and watcher unaffected, uninstall clean |
| SH3b | Security review of the merged shim: a gate before SH4 (owner, "两件都做") | a reviewer that didn't write the shim, run by the control centre | the report is in `docs/evidence/`; important findings are fixed and re-checked; the coordinator has a one-line verdict |
| SH4 | One Pixel 7 sitting, batched | control centre | **done** 2026-11-30: K1, K2, K3, K5 and K7 pass; the rule file restored byte for byte; the user_de arming fix (`27157ad`, review S15). Evidence: `docs/evidence/shim-pixel7-2026-11-30.md` |
| SH5 | Docs | control centre | **done** 2026-11-30: README, CHANGELOG, project profile and STATUS; the roadmap section is drafted for the coordinator, who owns that file |
| SH6 | Release | control centre | **done** 2026-12-01: v2.2.0 released on the Pixel 7 evidence, after the 11 Pro pull test stopped at SI's trial. After the owner restored the purchase, the 11 Pro moved to 2.2.0 and P6 passed; the notes were updated with the owner's OK ("改"). Evidence: `docs/evidence/shim-pixel11pro-2026-11-30.md` |

## SH1: port with tests (worker `shim-port`)
**Sources.**
- Use `~/Research/si-shim-proof/src/` (the native library and the dex) and its `RESULT.md`.
- The proof's session `local_dc75d11b-14a3-4f52-af4f-567d6a989214` answers questions.
- **Never open `~/Research/si-rea/`.**

**Layout.**
- `shim/native/shim.c`.
- `shim/java/io/github/nongfsq/isola/shim/*.java` (Java 11, android.jar only).
- `shim/build.sh`: NDK r30 clang with `-Werror`, then strip, javac and d8. It outputs `build/shim/arm64-v8a.so` and `build/shim/shim.dex`.

**Changes from the proof (ADR-0004 §3–5):**
- State lives in `/data/adb/storage_isolation_rule_manager/shim/`: `armed`, `breaker.log`, `off`, `status`.
- A breaker trip writes `shim/off`, never the module's `disable`.
- **Arming.** The root companion arms only when all of these hold:
  - SDK ≥ 37;
  - SI's data folder exists (`/data/user_de/0/moe.shizuku.redirectstorage`);
  - no `shim/off`.

  It records the idle reason in `shim/status`.
- **The filter stays exact:** `activity` code `0x5F5F5352`, action 7, uid 0. Everything else passes through.

**Tests**, run by `check.sh`:
- **Host C test** (host clang), on the breaker's decision table and on the filter's code, action and uid table.
- **Wire-format test**, on the JVM: the Java encoder writes into a fake parcel, and a reader ported from the MIT library reads it back. Cover:
  - an empty list;
  - one slice;
  - a list over 64 KiB that needs the callback binder.
- **`check.sh`** builds the shim when the NDK is present, and otherwise prints `skip: no NDK`, as it does for Gradle.

## SH2: packaging (worker `shim-port`)
**`build.sh`:**
- puts `zygisk/arm64-v8a.so`, `shim.dex`, `uninstall.sh` and `NOTICE` (the MIT text of `parcelablelist` 2.0.1) in the zip;
- builds the release with `--no-apk`;
- keeps the zip under 64 KB.

**`customize.sh`:**
- warns, never aborts, on: no arm64 (it then leaves `zygisk/` out), no Zygisk, no SI app, SDK below 37, and an active `isola_engine` with `versionCode` below 5 (0.3.1 or older: "remove it and reboot, or update it to 0.3.2, before using Storage Isolation");
- touches only `$MODPATH` and Isola's data folder, never `/data/adb/modules`' own mode.

**`service.sh`:**
- keeps the watcher start;
- after `boot_completed` + 60 s, clears `shim/armed`;
- writes the status line into `module.prop`'s description: active, idle and why, or off by the breaker.

**`uninstall.sh`:** removes `shim/` only.

**Versions:** `module.prop` 2.2.0 / 220 (Q2), the new description, and `tests/packaging` updated.

## SH3: AVD (emulator-5556, standing-allowed)
emulator-5556 runs SDK 36 with no SI, so it proves only the safe side:
- the zip installs through `magisk --install-module`;
- after the reboot the status is idle, with the reason "SDK 36";
- no system_server restart, and the crash buffer is clean;
- the WebUI's `sirm.sh status` and the new-app watcher still work;
- removing the module leaves no `zygisk/`, and `shim/` is gone;
- the rule file is untouched throughout.

Script: `docs/evidence/shim/avd.sh`, unattended, modelled on `perf/root-timing.sh`.

## SH3b: security review (gate before SH4)
**Scope:** the shim's C library, its dex, and the module scripts that touch it (`customize.sh`, `service.sh`, `uninstall.sh`, the `shim/` state). The review runs on the diff merged from `shim-port`.

**Reviewer:** not the shim's author. Run `/security-review` and `frank-code-review` at high effort in a fresh subagent or session. Give it the code, not our conclusions.

**Focus:**
- **The uid-0 caller check:** where the calling uid comes from, and whether a caller can spoof it or reach the shim through a path where the check is skipped.
- **Parcel bounds:** malformed, truncated or oversized request and reply data; integer overflow in counts, offsets and chunk sizes; the callback binder's paging.
- **The JNI table swap:** tagged pointers, races with other writers of the same slot (SI's module), re-entry, and what happens when the table moves.
- **The crash breaker:** can another app trip it (a denial of service on the shim) or bypass it (keep a crashing shim armed)?
- **The state folder:** owner, mode and label of `/data/adb/storage_isolation_rule_manager/shim/` and its files; symlink and race safety in the scripts that write there.
- **Reachability:** can any non-root caller reach the shim to get data out of system_server or crash it?

**Done when:**
- the report is at `docs/evidence/shim-security-review-<date>.md`;
- every finding rated important is fixed, with a test where one fits;
- the reviewer has re-checked the fixes;
- `check.sh` passes.

## SH4: one Pixel 7 sitting
Standing exception, one batched sitting per release. The owner unlocks once and flips one batched set of switches.
1. Run the preflight; back up the real rule file and SI's folder at rest.
2. **Engine first** (engine centre's rollout order): engine 0.3.1 doesn't stand by for SI.
   - Remove the `isola_engine` module and reboot.
   - Confirm isolad isn't running before SI or the shim goes in.
   - It stays off afterwards (owner, Q5).
3. Install the release zip and reboot. The owner unlocks.
4. **SI from Play plus its one root grant**, as the owner decides in Q4.
5. Run K1, K2 (the fictional probe only), K5 (timing) and K7, plus the installer's engine warning (step 2's state).
6. Do one more reboot for K3. The owner unlocks.
7. Remove the probe and its rule, and check that the rule file is back to step 1's facts. The Pixel 7 stays on SI's app plus the shim, without the engine (owner, Q5).
8. Check what the module's install path does to `/data/adb/modules`' mode: record it, change nothing.

## SH6: release
1. **Pixel 11 Pro pull test.** Per-step approval: install the zip, then check SI's list. That phone has no SI for user 0, so it needs the owner.
2. **Then, each with the owner's OK:** push main, tag `v2.2.0`, and publish the GitHub release with the zip.

## Order
SH0 → SH1 and SH2 (one worker, one branch) → SH3 → SH3b (security gate) → SH4 → SH5 → SH6.

All owner choices are made, so SH4 needs only the owner's two unlocks.
