# The Pixel 11 Pro: the SH6 pull test, then the move to 2.2.0

Date: 2026-12-01, 04:02–04:19 UTC. Each step had the owner's approval, relayed by the coordinator and checked in its transcript:
- "先关闭pixel7的常亮，然后我接上pixel11pro之后，再做这个推荐任务";
- "A";
- "全部走推荐方案";
- after the release, "恢复购买不就行了" and "好了已经".

**One line:** the 11 Pro now runs the released 2.2.0 with SI's own app.
- SI's list fills: 18 rules, Enhanced mode, licensed.
- The shim armed before the first unlock, with no crash, and the boot settled.
- One cold answer took 179 ms; the rest took 8–58 ms.
- The rule file is unchanged.

The first pass stopped at SI's trial, and 2.2.0 was released on the Pixel 7 evidence (`shim-pixel7-2026-11-30.md`). The owner then restored their SI purchase, and the phone moved to 2.2.0.

## What P0 found (read-only)
- Pixel 11 Pro, Android 17 (SDK 37), one user, KernelSU Next 3.4.2 and NeoZygisk.
- Isola 2.1.0-rc1 and Isola Engine 0.1.0. The engine applied the owner's real rules: 18 total, 18 enabled, 18 active.
- **SI's own Zygisk module wasn't installed, and no SI server ran.** It had been moved aside during the engine migration; a copy with a SHA256SUMS file was on the phone.
- `/data/adb/modules` is 755.
- The owner's rule file is 2,535 B, root:root 600, `adb_data_file`.

## Steps
| Step | Result |
|---|---|
| P1 | The rule file, a `tar --selinux` of SI's folder and an 18-entry manifest (read twice the same) were copied at rest to `/data/adb/isola-p11-sitting/` (root 700). |
| Licence gate, first pass | SI 8.8.1 (36842) from Play for user 0, a free install. Its one Superuser switch went on, and its home screen read "试用" (trial). It stopped there: a trial covers three apps, and the phone has 18 rules. |
| Cleanup ("全部走推荐方案") | SI's switch was turned off and SI uninstalled. The allowlist went back to its P0 hash; the rule file and SI's folder were identical to P0. 2.2.0 was then released. |
| Purchase restore | SI was reinstalled (the owner installed it, and the coordinator set stay-awake). The owner restored the purchase personally. SI's title no longer shows "试用". Opening SI's app had started SI's server in restricted mode, and it loaded the 18 rules beside the engine. The rule file stayed byte-identical. The reboot below ended the overlap. |
| Move to 2.2.0 | SI's Superuser switch on. SI's module restored from the on-phone copy (its sha checked against SHA256SUMS), unchanged, no `disable` flag, `system_file`. `isola_engine` flagged `remove`. The released `Isola-v2.2.0.zip` installed: sha256 `9f929934…`, as published, with no installer warnings. |
| Reboot | Before the unlock: the shim was `active` and armed (`init: … PackageInfoList`, armed in 1.6 ms). No isolad. SI's server started by its own module. No crash. The boot settled 69 s after arming. |
| After the unlock (P6) | SI's home: 运行中, 增强模式 v29.0.1 (Zygisk), "已为 18 个应用启用隔离", no trial label. The list fills. The description reads "Shim active". The rule file is byte-identical to P0, with the same size, mode, mtime and label. |
| Answer times | 8 answers, 448–450 packages, 66,368 B first slice: 8.8 and 8.4 ms before the unlock. Then 179.1 ms on the first list after the unlock, followed by 57.9, 35.7, 15.5, 9.3 and 9.3 ms. |
| Display | Restored from the state file and read back: stay-awake off, adaptive brightness, level 10, timeout 30000. |

## The phone afterwards
- **Installed:** Isola 2.2.0 with the shim active, SI 8.8.1 (licensed) with its root grant, and SI's Zygisk module.
- **Gone:** Isola Engine (its module was removed at the reboot).
- **Unchanged:** the rule file, identical to P0, and `/data/adb/modules` at 755.
- **Left on the phone:** the backup folder and the migration copy.

## Findings
1. **K5 on this phone: the first answer after the unlock took 179 ms,** over the 100 ms target. Every other answer took 8–58 ms. The slow one is the first list request after the unlock, when caches are cold. It doesn't block, but it should be watched.
2. **The hook order differs from the Pixel 7.**
   - Here the shim's first wrap already found SI's hook in the slot (`next=/memfd:zygisk-module`). On the Pixel 7 it found libart, and the watchdog wrapped SI's hook later.
   - In the four minutes of log captured here, no "loops back to us" warning appeared. On the Pixel 7 that warning came within 2 s of boot.
   - The watchdog's final line (`loops=`) wasn't captured: the phone left USB at 04:19Z, before it was due.
3. **Opening SI's app starts its server even without its module.** It started in restricted mode and ran beside the engine until the reboot. Anyone moving from the engine to SI should remove the engine and reboot right after opening SI.
4. **A fresh Play install of SI shows "试用" until the owner restores the purchase.**
