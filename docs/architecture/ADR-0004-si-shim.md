# ADR-0004: Isola becomes the Android 17 shim for Storage Isolation's own app

Status: **accepted** 2026-11-30. The owner chose every recommendation ("全走推荐方案"):
- Q1: the existing module, with the WebUI frozen and no APK;
- Q2: version 2.2.0;
- Q3: the invariant wording below, now in AGENTS.md;
- Q4: the Pixel 7 sitting installs SI and flips its grant itself, and the owner only unlocks;
- Q5: after the sitting the Pixel 7 stays on SI plus the shim, without the engine.

Supersedes ADR-0001 and ADR-0003 for the next release: neither is reverted, but nothing from them ships.

## Context
- **What's broken.** On Android 17 (SDK 37) Storage Isolation's (SI's) official app shows an empty app list.
- **The cause** (plain facts from the isolated REA session, owner "B 隔离反编译"):
  - The hidden `IPackageManager.getInstalledPackages(long, int)` now returns `PackageInfoList`.
  - SI's server calls it with the old return type and fails to link.
  - Its fallback fails the same way. That fallback is a private `activity` binder transaction, code `0x5F5F5352`, action 7, answered by SI's Zygisk module in system_server.
  - SI swallows the error and returns an empty list.
- **Every server list path goes through action 7**, so one correct answer to it fixes them all.
- **A 12.5 KB prototype is proven** on the Pixel 7 (`~/Research/si-shim-proof/RESULT.md`).
  - It is a Zygisk library that loads only in system_server, plus a small dex.
  - It answers action 7 from uid 0 with Android 17's own method, in the RikkaX `parcelablelist` 2.0.1 wire format (MIT, reimplemented), and passes everything else through.
  - With SI's own module on and the shim in front (option B):
    - SI 8.8.1 listed 386–388 apps, at 22–39 ms per answer;
    - it isolated a fictional probe; the rule file is byte-identical to Isola's writer output, and the mounts are live;
    - one full reboot passed with no system_server crash.
- **Owner, 2026-11-30: "做垫片，停其余".** The shim becomes Isola's next release. The 3.0 native app (NA5, NA6) and Isola Engine stop: no new features, nothing deleted.

## Decision
1. **What Isola is.** The next release makes SI's own app work on Android 17. Users manage rules in SI's app again.
   - Isola's 2.x WebUI stays, frozen, as a second editor for the same rule file. It gets no new features, only fixes for breakage.
2. **Where it ships.** In Isola's existing module, id `storage_isolation_rule_manager`, so 2.x installs update in place (owner, Q1).
   - The zip gains `zygisk/arm64-v8a.so` and `shim.dex`.
   - The release zip carries **no APK**: `build.sh --no-apk`. `customize.sh` already skips the app when there is none.
   - The 3.0 app's code stays in `android/` on main, unbuilt for release, and nothing is deleted.
3. **What the shim does, and nothing more:**
   - It loads only in system_server. In every other process the Zygisk library unloads itself.
   - It arms only on SDK ≥ 37 and only when SI's app is installed. Otherwise it stays idle.
   - It acts only on `activity` transaction `0x5F5F5352`, action 7, with calling uid 0. It answers with `getInstalledPackages` through the Android 17 signature, calling identity cleared, in the `parcelablelist` wire format. Every other transaction, and every action it can't answer, passes through unchanged.
   - It sits in front of whoever holds the JNI `CallBooleanMethodV` slot (with SI's module on, that is SI's own handler) and calls through to it for everything else. It changes no file of Rikka's and no other process.
   - If SI fixes its server, the fallback is never sent and the shim stays idle.
4. **Fail-safe and crash breaker:**
   - Any error passes the transaction through, which means today's empty list.
   - The root companion refuses to arm when system_server started twice in one boot, or when the previous boot never settled. `service.sh` marks the boot settled 60 s after `boot_completed`.
   - A trip turns off **the shim only**, through `shim/off` in Isola's data folder. The WebUI and the new-app watcher keep running.
   - Breaker state lives in `/data/adb/storage_isolation_rule_manager/shim/`, which survives module updates, never in the module folder.
5. **Install-time checks** (`customize.sh`). Each one warns and never aborts:
   - **The ABI is arm64.** On other ABIs the shim is left out.
   - **A Zygisk implementation is present:** Magisk's built-in Zygisk, or a NeoZygisk/ZygiskNext module. Without one the shim can't load, and the installer says so.
   - **SI's app is installed** (`moe.shizuku.redirectstorage`, user 0). Without it the shim idles.
   - **The SDK.** Below 37 the shim idles.
   - **Isola Engine older than 0.3.2.** Its module `isola_engine` is active (no `disable` or `remove`) with `versionCode` below 5. Engine 0.3.1 doesn't stand by while SI runs, so both would apply rules. The warning says to remove it and reboot, or to update it to 0.3.2, before using SI (engine centre, 2026-11-30).
   - The installer never changes the permissions of `/data/adb/modules` (on the Pixel 7 that folder is 777, origin unknown).
6. **Uninstall.** Removing the module in the root manager removes the shim at the next reboot.
   - A new `uninstall.sh` removes only the `shim/` state folder. The rule file, backups and settings stay, as they do when 2.x is removed today.
   - Turning the module off (`disable`) unloads the shim at the next reboot.
7. **The status the user sees.** `service.sh` writes one line into the module's description: shim active, idle (with the reason), or off by the breaker. The WebUI's code doesn't change.
8. **Licences and sources.**
   - The wire format is reimplemented from RikkaX `parcelablelist` 2.0.1 (MIT). Its notice ships in the zip as `NOTICE`.
   - The code comes from jni.h, the Zygisk ABI, AOSP behaviour, that MIT library, and REA's plain facts.
   - No decompiled text and no SI file goes into the repo. Decompiled material stays in `~/Research/si-rea/`.
9. **The version comes from `module/module.prop`**: 2.2.0 / 220 (owner, Q2).

## Invariants that change
AGENTS.md "Product invariants" was reworded on acceptance (owner, Q3).
- **Was:** "Only edit configuration.json and control the server. Never patch or replace Rikka's server, app, or Zygisk module."
  **Becomes:**
  - Edit only the rule file and control the server.
  - Never modify or replace Rikka's files, server, app or Zygisk module.
  - The one exception is the shim: in system_server only, it answers SI's own list request (action 7) when SI can't, and calls through to the existing handler for everything else.
- **Was:** "Never ship Rikka code…". **Unchanged.** Adds: the reimplemented `parcelablelist` wire format ships under its MIT notice.
- **New:** the shim must stay fail-safe and behind the crash breaker. No change may make an error in it fatal to system_server.
- **Unchanged:** no network or telemetry; the rule-file write invariants; the device authority rules.

## Consequences
- SI's app is the main UI again. Enhanced mode stays, since SI's module stays on.
- Isola now carries native code in system_server, the riskiest place on the phone. The guards:
  - the breaker;
  - the narrow filter;
  - the re-entry guard that ends a hook chain looping back to the shim;
  - the device proof;
  - the security review (`docs/evidence/shim-security-review-2026-11-30.md`).
- **The breaker trips on purpose, broadly** (security review S4, accepted). These all turn the shim off, while the module stays on:
  - any system_server restart in the same boot (a soft reboot, an unrelated framework crash);
  - a reboot within 60 s of `boot_completed`;
  - state that can't be saved, which also never arms it.

  The fix is to delete `/data/adb/storage_isolation_rule_manager/shim/off` and reboot. The module description says so.
- **Testing changes:**
  - Host tests cover the wire format and the filter logic.
  - The AVD (SDK 36) can check only install, idle and pass-through, because it has no Android 17 and no SI.
  - The real proof is one Pixel 7 sitting. The release's final pull test runs on the Pixel 11 Pro.
- The 3.0 app, Isola Engine and the test-workflow redesign stay parked, with nothing deleted.

## Alternatives rejected
- **A: SI's module off plus the shim.** It works in principle, but loses Enhanced mode and isn't needed.
- **The shim inside Isola Engine.** That reverses ADR-0013 (the engine stands by while SI runs), and the engine's `.so` budget is nearly spent.
- **Wait for Rikka.** Left open: the owner may still report the root cause to Rikka. That's outward-facing, so it's the owner's call.
