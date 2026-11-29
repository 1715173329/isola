# R6: Isola WebUI with Isola Engine on the Pixel

Date: 2026-11-29 · Roadmap item R6 (plus the P6 step 5.5 attempt) · Owner approval for
each phone step, given in the Isola control centre session.

## Setup
- Pixel, Android 17 (SDK 37), KernelSU Next + NeoZygisk, Isola Engine v0.1.0 (P6 done).
- Before this run the phone had Isola v2.0.0, whose `sirm.sh` predates the engine
  integration: `status` showed no `BACKEND`, empty `SERVER_PID`, and `loaded` printed only
  `SERVER_PID=`. Isola **v2.1.0-rc1** (versionCode 201, built from `main` at 5bf946e plus the
  version bump; zip sha256 `2ef3e81e…0b8fdc`) was installed with `ksud module install`
  and applied by one full reboot.
- After the reboot, the live `bin/sirm.sh` and `webroot/app.js` hashes match the local build.

## P6 step 5.5 (pre-unlock blocker): not exercised
Read-only step 1 of the engine centre's procedure: 21 packages have a
`LOCKED_BOOT_COMPLETED` receiver and 18 rules are `state=active` (matched on both `pkg=` and
`owner=`). The two lists have no app in common. No isolated app starts before unlock on this
phone, so the blocker has nothing to block. Owner's decision: record as not exercised and
reboot for R6 only. The engine records the same in its P6 evidence.

## Soak checks after unlock
| Check | Result |
|---|---|
| `am get-started-user-state 0` | `RUNNING_LOCKED` after boot, `RUNNING_UNLOCKED` after the owner unlocked |
| `isolad status` | `engine state=running`; `rules state=ok total=18 enabled=18 active=18 warnings=0`; `host root=kernelsu zygisk=neozygisk denylist=-` |
| `logcat -s IsolaEngine` for `gives up`, `not isolated`, `timed out` | none |
| `logcat -b crash` for `FATAL` | none |

## R6: sirm.sh
| Command | Result | |
|---|---|---|
| `sirm.sh status` | `BACKEND=engine`, `ENGINE_API=1`, `ENGINE_VERSION=0.1.0`, `ENGINE_STATE=running`, `SERVER_PID`=isolad pid, `RULES_ENABLED=18`, `RULES_ACTIVE=18`, `HOST_ROOT=kernelsu`, `HOST_ZYGISK=neozygisk`; `CONFIG_SHA` unchanged from before P6 (`26fc05aa…753e`) | PASS |
| `sirm.sh loaded` | `CONFIG_LOADED=1`, 18 `RULE=… active` lines, 18 `ADDED=` lines | PASS |

## R6: WebUI server sheet (screenshot taken over adb, not kept in git)
| Element | Shown | Expected | |
|---|---|---|---|
| Sheet title | Engine | Engine | PASS |
| Engine row | v0.1.0 · PID 1305 | version and isolad pid | PASS |
| Host row | KernelSU · NeoZygisk | host record | PASS |
| Rules row | 18/18 loaded | active/enabled | PASS |
| Button | Reload rules | Reload rules (engine running) | PASS |
| Status pill / banners | none | none when all is well | PASS |

## Not checked
- The Reload rules button (an `isolad reload`); it needs the owner's separate go.
- The app page and rule edits from the WebUI on the engine path.
- The pre-unlock blocker on this phone (step 5.5, above).
