# Progress

## 2026-11-28 — sirm.sh on Isola Engine's control API (engine P6 step 0.2)
- `module/bin/sirm.sh` detects Isola Engine: `/data/adb/modules/isola_engine/bin/isolad` is executable, the module has no `disable` or `remove` file, and `isolad version` answers `api=1`. If so, `status`, `restart`, `loaded` and `mounts` use `isolad status`, `reload`, `rules` and `mounts`. Otherwise the Storage Isolation path runs as before.
- The old keys stay (`SERVER_PID`, `OLD_PID`/`NEW_PID`, `CONFIG_LOADED`, `ADDED`, `OBSERVER`, `MOUNT`). Engine output adds `BACKEND=engine`, `ENGINE_STATE` (running, stopped, refused, unsupported, error), `ENGINE_API`/`ENGINE_VERSION`/`ENGINE_DETAIL`, `RULES_*`, `HOST_*`, one `RULE=<user>:<pkg> <enabled> <state> <reason>` per rule, and a fourth `MOUNT` field with the engine's state. Restart with isolad down starts it the way the engine's `service.sh` does, then reloads.
- WebUI: the sheet is titled "Engine" and shows version and PID, the host, and "N/M loaded" (active/enabled, plus "· K not installed"). Its button is Reload rules or Start engine. Banners for stopped, refused and unsupported. A change fails only for an enabled rule the engine can't apply (unsupported, shadowed, invalid). With isolad down, changed apps are still restarted, because the engine isolates at app start.
- `dev/mock.js`: `#engine`, `#engine=stopped|refused|unsupported`.
- Checks: `./scripts/check.sh` OK; AVD runs (18/18 PASS) and the preview in both modes: `docs/evidence/engine-control-api-2026-11-28.md`.
- Found and fixed (separate commit): `check_json_shape` rejected a rule file that ends with a newline. It now accepts trailing whitespace after `}` and installs the bytes as staged. AVD cases N1–N9 pass.
- Not checked: the WebUI on a phone (Magisk has no WebUI bridge), KernelSU Next + NeoZygisk, Android 17, the real Pixel. Not committed; no version bump (no release).
