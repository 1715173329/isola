# Progress

## 2026-11-29 — R6 done: Isola's WebUI on the engine, on the Pixel
- Isola v2.1.0-rc1 (version bump uncommitted on `release/2.1.0-rc1`) runs on the Pixel with Isola Engine: `sirm.sh status` reports `BACKEND=engine`, and the Engine sheet shows "18/18 loaded". Evidence: `docs/evidence/R6-engine-webui-2026-11-29.md`. Not checked: Reload rules, rule edits on the engine path. Next: the soak ends, then the owner confirms P6, then 2.1.

## 2026-11-29 — engine P6 on the Pixel: steps 0.4–5.5 done, soak running (roadmap R5)
- The Pixel runs Isola Engine v0.1.0 in place of Storage Isolation (its module is disabled, not removed): 18/18 rules active and isolated, ADR-0007 checks 1–6 pass. The 2–3 day soak is with the owner. Evidence: engine `docs/evidence/P6-2026-11-29.md`. Next: R6 (Isola's WebUI with the engine on the Pixel), then 2.1 after the soak.

## 2026-11-29 — R3 done: what starts Storage Isolation's server at boot
- Read-only observation on the Pixel (owner-approved): the `zygisk-storage-isolation` module starts it, so P6 step 2.1 (disable the module) also covers step 2.2. Evidence: `docs/evidence/R3-si-boot-starter-2026-11-29.md`. Owner also decided P6 open point 1: a session runs the phone steps and asks the owner before each. Next: R5 (P6 on the Pixel).

## 2026-11-28 — engine P6 step 0.1 done (roadmap R4)
- Isola Engine rebuilt at `7a4cd2e`; all emulator suites pass (p1–p5, p5boot), zip sha256 `8d79750a…2889141`. Evidence in the engine repo: `docs/evidence/P6-step0.1-2026-11-28.md`. Next: R3 on the Pixel (needs the owner's approval) and P6 open point 1.

## 2026-11-28 — owner decisions R1, R2; R4 and N7 started
- R1 (P6 open point 0.3): accepted — no MediaStore isolation or enhanced-mode features between P6 and P7. R2 (open point 5.4): one MediaProvider restart on the Pixel to prove the guardian. Recorded in `docs/plans/2.x-roadmap.md`, which the coordinator session now owns.
- Started: R4 (engine rebuild and emulator reruns) and N7 (Copy diagnostics); N6, then N1 follow. Next: R3 when the Pixel is on USB.

## 2026-11-28 — 2.x roadmap recorded
- `docs/plans/2.x-roadmap.md`: the critical path through engine P6 (R1–R6), Isola features that work with either backend (N1–N7), those waiting for engine P7–P9 (E-P7, E-P8, E-P9), and parked ones (X1–X3).
- Next: owner decisions R1 and R2; R3 when the Pixel is connected.

## 2026-11-28 — sirm.sh on Isola Engine's control API (engine P6 step 0.2)
- `module/bin/sirm.sh` detects Isola Engine: `/data/adb/modules/isola_engine/bin/isolad` is executable, the module has no `disable` or `remove` file, and `isolad version` answers `api=1`. If so, `status`, `restart`, `loaded` and `mounts` use `isolad status`, `reload`, `rules` and `mounts`. Otherwise the Storage Isolation path runs as before.
- The old keys stay (`SERVER_PID`, `OLD_PID`/`NEW_PID`, `CONFIG_LOADED`, `ADDED`, `OBSERVER`, `MOUNT`). Engine output adds `BACKEND=engine`, `ENGINE_STATE` (running, stopped, refused, unsupported, error), `ENGINE_API`/`ENGINE_VERSION`/`ENGINE_DETAIL`, `RULES_*`, `HOST_*`, one `RULE=<user>:<pkg> <enabled> <state> <reason>` per rule, and a fourth `MOUNT` field with the engine's state. Restart with isolad down starts it the way the engine's `service.sh` does, then reloads.
- WebUI: the sheet is titled "Engine" and shows version and PID, the host, and "N/M loaded" (active/enabled, plus "· K not installed"). Its button is Reload rules or Start engine. Banners for stopped, refused and unsupported. A change fails only for an enabled rule the engine can't apply (unsupported, shadowed, invalid). With isolad down, changed apps are still restarted, because the engine isolates at app start.
- `dev/mock.js`: `#engine`, `#engine=stopped|refused|unsupported`.
- Checks: `./scripts/check.sh` OK; AVD runs (18/18 PASS) and the preview in both modes: `docs/evidence/engine-control-api-2026-11-28.md`.
- Found and fixed (separate commit): `check_json_shape` rejected a rule file that ends with a newline. It now accepts trailing whitespace after `}` and installs the bytes as staged. AVD cases N1–N9 pass.
- Not checked: the WebUI on a phone (Magisk has no WebUI bridge), KernelSU Next + NeoZygisk, Android 17, the real Pixel. Not committed; no version bump (no release).
