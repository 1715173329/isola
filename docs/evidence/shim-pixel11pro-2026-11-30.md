# SH6: the Pixel 11 Pro pull test (stopped at the licence gate)

Date: 2026-12-01, 04:02–04:10 UTC. Per-step approval from the owner, in batches relayed by the coordinator and checked in its transcript: "先关闭pixel7的常亮，然后我接上pixel11pro之后，再做这个推荐任务", then "A", then "全部走推荐方案".

**One line:** not run. Storage Isolation (SI) on this phone shows its trial, so the test stopped before any change to how the owner's rules are enforced. 2.2.0 is released on the Pixel 7 evidence alone (`shim-pixel7-2026-11-30.md`). The phone is back to its state at the start.

## What P0 found (read-only)
- Pixel 11 Pro, Android 17 (SDK 37), one user, KernelSU Next 3.4.2 and NeoZygisk.
- Isola 2.1.0-rc1 and Isola Engine 0.1.0. The engine applies the owner's real rules: 18 total, 18 enabled, 18 active.
- **SI's own Zygisk module is not installed, and no SI server runs.** It was moved aside during the engine migration, and a copy is on the phone.
- `/data/adb/modules` is 755.
- The owner's rule file is 2,535 B, root:root 600, `adb_data_file`.

The release setup (ADR-0004, option B) needs SI's module and server. Restoring the module, and moving 18 real rules from the engine to SI, wasn't in the approved list, so the run stopped and asked.

## Steps
| Step | Result |
|---|---|
| P1 | The rule file, a `tar --selinux` of SI's folder, and an 18-entry manifest (read twice the same) were copied at rest to `/data/adb/isola-p11-sitting/` (root 700). |
| Owner choice "A": the licence gate | SI 8.8.1 (36842) from Play for user 0: a free install with no extra prompts. Its one Superuser switch was turned on. SI's home screen reads "试用" (trial); nothing on it was pressed. Under A that means stop: a trial covers three apps, and the phone has 18 rules. |
| Owner choice B ("全部走推荐方案") | SI's switch was turned off, then SI was uninstalled. The root allowlist hash is back to its P0 value. |
| Display | At the owner's request the phone was kept awake during the run. It reports AC power, not USB, so the stay-awake setting needed all plug types. Stay-awake, brightness mode and screen timeout are back to their saved values. Under adaptive brightness the level reads 8 against a saved 10, because adaptive brightness sets the level itself. |

## The phone afterwards
- The rule file is byte-identical to P0, with the same size, owner, mode, mtime and label. SI's folder manifest is identical to P0.
- **Modules:** the same list and versions as P0, with no `modules_update`. The engine runs with 18/18/18. `/data/adb/modules` is 755.
- SI is not installed. The backup folder stays on the phone.

## Findings
- A fresh Play install of SI shows "试用" on both phones. Whether the owner's account holds the full version isn't known from here, and purchases are the owner's.
- Pulling the 11 Pro onto 2.2.0 later means three things: restoring SI's module from the on-phone copy, moving the rules from the engine to SI, and SI's full version.
