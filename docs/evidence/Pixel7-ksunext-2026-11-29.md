# Pixel 7 becomes the development phone: APatch → KernelSU Next, Storage Isolation out, Isola and Engine 0.3.1 in

Date: 2026-11-29 23:28 to 2026-11-30 01:12 (phone time, UTC−7). Brief: the coordinator's
`pixel7-ksunext-brief.md`. Owner decisions, relayed by the coordinator: "批准全部步骤
(Recommended)", SI "卸载", the rule file "直接用真实规则". Later steps: the MediaStore filter
off ("先关，在旁监督测一次再开 (Recommended)"), the click on Google's terms ("允许它点
(Recommended)"), the root leftovers ("先备份到 Mac 再删 (Recommended)").

The phone's serial, the rule file's contents and the owner's app list are not recorded here.
Every adb and fastboot call was pinned to the serial, under `emu_lock <serial>`, after
`ro.product.model` read `Pixel 7`. The guard app was not touched, and neither was the screen lock.
The owner flipped every root grant by hand.

## Result
- The Pixel 7 runs KernelSU Next v3.4.2 (kernel 33355, LKM mode, KMI `android14-6.1`) on
  `CP3A.261005.002.A1`, slot `_b`. The data is intact and nothing was wiped.
- Isola Engine 0.3.1 is running:
  `engine state=running`, `host root=kernelsu zygisk=neozygisk denylist=-`,
  `rules state=ok file=/data/adb/storage-isolation/configuration.json size=2201`, and
  `mediastore state=disabled reason=kill-switch`.
- Isola (module `storage_isolation_rule_manager` v2.1.0, app 210) is installed with root. The app
  opens on the engine backend and shows its list.
- NeoZygisk v2.4, Sui and LSPosed load under KernelSU Next with no metamodule.
- Storage Isolation (SI) is gone: its app and its Zygisk module are removed, and its data folder stays.
- The rule file is unchanged through every step: sha256 `79de0046…5b072217`, 2201 B,
  `root:root` 666, `u:object_r:adb_data_file:s0`, mtime 2025-11-07 10:02:07 −0800.

## Files and shas
| File | Size | sha256 |
|---|---|---|
| `KernelSU_Next_v3.4.2_33355-release.apk` (GitHub release) | 16,682,167 B | `774a5511…364e4c58` (as the brief) |
| `panther-cp3a.261005.002.a1-factory-857f0cec.zip` (dl.google.com) | 3,901,375,870 B | `857f0cec…379555bf` (as Google's page lists it) |
| stock `boot.img` (from the factory zip) | 67,108,864 B | `3efb15a9…53ffb65f` |
| stock `init_boot.img` (from the factory zip) | 8,388,608 B | `fa9bcf68…73c3e5b5`, byte-identical to the phone's `init_boot_b` before the flash |
| patched `init_boot` (KernelSU Next LKM) | 8,388,608 B | `974a286f…7409ba34` |
| `boot_b` before the flash (APatch-patched, kept as a rollback) | 67,108,864 B | `2d7fcf32…0e11955bb6` |
| Isola module zip, from `main` `e205fd4` via `./build.sh` | 37,168,711 B | `8fcebd54…34af27` (its `isola.apk` `7dabfe4c…2f96be05`) |
| Isola Engine 0.3.1 zip, rebuilt from engine `main` `3f160d3` | 506,606 B | `c53438fa…3ab9ea`, as the brief |
| P1 probe, libsu flavour (test only, removed) | 109,133 B | `9f9ca8f3…55c4ef84c8` |

The downloads and images are in `~/.cache/isola-pixel7/`, one directory each. Only `boot.img` and
`init_boot.img` were extracted from the factory zip, and none of its scripts ran.

## Steps and timings
1. **SI's app removed first** (23:31), so it cannot start its server through root again. The rule
   file was copied to the backup before that. Then SI's module got its `disable` flag, and a
   reboot (27 s) left no SI process and no mount under its folder.
2. **SI backup at rest** (23:33), to `~/Github/isola/backups/pixel7-si-2026-11-29/` (git-ignored):
   - `tar --selinux --numeric-owner` of `storage-isolation/` and the module folder;
   - a manifest of 28 entries (type, mode, owner, size, label, sha256);
   - the manifest was the same before and after the tar;
   - on the Mac: 28 of 28 entries match, 0 mismatches; tar `c130476b…50439f31`, the same on the phone.
   - **Pitfall:** `su -c` under `adb exec-out` turns LF into CRLF on this phone, under APatch.
     The first, streamed copy was corrupt, so it was discarded and redone as a file on the phone,
     then `adb pull`. The rule file's pre-uninstall copy has no LF, and its sha matched.
3. **Downloads.** The APK took 1 s and the factory zip 16 s.
   - In the built-in browser the device tables were visible, and no Acknowledge button showed.
     The only click was "No thanks" on the cookie banner.
   - Build 16269273 is the phone's own fingerprint.
4. **Patch** on the phone, with the APK's own `libksud.so boot-patch -b init_boot.stock.img --kmi
   android14-6.1 --partition init_boot`. It needed no magiskboot and no other download. The
   manager was installed with `adb install`. SI's module got its `remove` flag under APatch.
5. **Flash** (23:57).
   - The slot read `b` again in fastboot.
   - `fastboot flash boot_b` (stock) took 0.24 s, and `flash init_boot_b` (patched) 0.03 s.
   - The phone reached the lock screen 42 s after `fastboot reboot`.
6. **After boot.**
   - **Shell root:** the owner granted it at 00:07; `su` then runs in `u:r:ksu:s0`.
   - **First boot:** `/data/adb/ksud` did not exist yet, so no module script ran.
   - **Second boot (34 s):** it removed SI's module and started NeoZygisk (`zygisk-ptrace64`,
     `zygiskd64`), Sui and LSPosed. SI's `uninstall.sh` left `/data/adb/storage-isolation`
     in place.
   - **APatch app:** uninstalled.
7. **Kill switch and modules** (00:09).
   - `/data/adb/isola-engine/` was created `root:root` 0700, and `mediastore.disabled` in it, empty,
     `root:root` 0600 `adb_data_file`. Both came before the engine's first boot.
   - Then `ksud module install` of the Isola zip (its `customize.sh` installed the app) and of the
     engine zip.
   - After the reboot (34 s), isolad reported the records above.
8. **Root leftovers** (00:15), backed up and then removed:
   - `/data/adb/ap` 154,295,300 B, `apd` 3,714,528 B, `magisk` 4,003,807 B (files), `magisk.db`
     40,960 B;
   - the manifest matched on the Mac: 37 of 37 entries, 0 mismatches; tar `8668c655…1269b864`;
   - backup in `~/Github/isola/backups/pixel7-root-leftovers-2026-11-30/`;
   - before the removal no process ran from these paths and none was mounted;
   - only those four entries left `/data/adb`.
9. **Grants for Isola and the P1 probe.**
   - Two "Done" rounds left both at `stored:false allow_su:false` in `ksud profile get`, while
     Shell read `stored:true allow_su:true`. `.allowlist` stayed at 00:07.
   - A read-only diagnosis found:
     - the kernel had crowned `com.rifsxd.ksunext` (uid 10255) at boot;
     - there is one user, and only one root manager is installed;
     - there was no denial for `/data/adb/ksu`.
   - The third round, during a live log watch, saved both: `.allowlist` was written at 01:05:52.
   - Cause not established. The manager wrote the file only after the owner left the page.

## P1 timings on KernelSU Next (01:07 to 01:10)
| Measure | KernelSU Next (this sitting) | APatch (2026-11-30 sitting) |
|---|---|---|
| Probe cold start to Binder, median / p90 (16 runs) | 298 / 322 ms | 346 / 371 ms |
| Probe `su` shell | 16.8 ms | — |
| AIDL ping, median | 0.084 ms | 0.046 ms |
| `isolad status` through the service, median / p90 | 11.1 / 24.0 ms | 22 / 26 ms |
| `sirm.sh status` through the service, median | 441 ms | 386 ms |
| `su -c true`, median | 15.9 ms | 15.5 ms |
| Isola cold start, `am start -W` TotalTime (first launch after boot) | 802 ms | 751–838 ms |

RootTimingTest passed (1 test, 4.7 s). p50 / p95 on the app side:

| Call | KernelSU Next | APatch sitting |
|---|---|---|
| `readState` | 37.9 / 39.7 ms | 2.25 / 2.70 ms |
| `engine.rules` | 2.1 / 3.9 ms | 3.6 / 5.2 ms |
| `listDirs`, top | 5.5 / 8.1 ms | 7.4 / 12.2 ms |
| `listDirs`, depth 2 | 14.2 / 18.6 ms | 19.1 / 25.5 ms |
| `manageStorageOps`, 1 package | 4.8 / 6.5 ms | 4.8 / 6.5 ms |
| `manageStorageOps`, 6 packages | 7.9 / 10.0 ms | 11.5 / 14.2 ms |

The probe read the rule file's sha once (`readRules_sha`, redacted) and wrote nothing. Nothing
wrote the rule file in this sitting.

## Engine phone suites
- `scripts/emu-check.sh gate` passed with 0 failures, run from a clean export of engine `main`
  `9a32a6c`, under the held lock. It reported:
  - `kind=phone root=su -c`;
  - `host … kernelsu neozygisk`;
  - the install command `/data/adb/ksud module install`;
  - no SI module folder;
  - `isolad api=1 version=0.3.1`.
- Not run: p1–p7, g1, emu-test and golden. On the phone they need `ISOLA_PHONE_RULES=scratch`,
  because they replace and delete the rule file, and here it is the real one.

## Findings
1. **`readState` is about 17× slower than in the APatch sitting** (37.9 ms p50).
   - That sitting ran `a97be14` on the fictional file. This one runs `e205fd4` on the real file.
   - `readState` runs `isolad status` as a process, and since `e205fd4` also scans `/proc` for
     SI's server while the engine is installed.
   - Which part costs the time is not measured. This is for NA5.
2. **Grants on KernelSU Next:** a manager switch can look on without reaching the kernel. Check
   `ksud profile get <pkg>` (`allow_su`) after every grant, not the manager's list.
3. **`su` under `adb exec-out` turns LF into CRLF under APatch.** Copy binary data as a file plus
   `adb pull`, and compare shas on both ends.
4. **First boot after a patched `init_boot` runs no module scripts** (no `/data/adb/ksud` yet).
   Modules, and pending `remove` flags, take effect from the second boot.
5. **The `IsolaTiming` log has no root-connect line**, so only the P1 probe measures connect time.

## Not checked
- The WebUI in KernelSU Next's manager.
- Writes through the app or `sirm.sh` on the real file (not allowed here).
- Isolation of a real app at launch: no "Added package" or mount line was checked in
  `/proc/<pid>/mountinfo`.
- The MediaStore filter: off by the kill switch until a supervised sitting.
- p1–p7, emu-test and golden on the phone. The 60 instrumented UI tests.
- Whether the guard app needs root: it did not ask, and nothing was granted to it.

## Left on the phone and the Mac
- Phone: the KernelSU Next manager. Isola (app with its grant, module). The engine and
  `/data/adb/isola-engine/` with the kill switch. `/data/adb/storage-isolation/` (SI's data with
  the rule file).
  - APatch-era files in `/data/local/tmp` were not created by this sitting and were left alone:
    `apatch-test.img`, `aptest`, `kp132`, `kpatch`, `kptools`, `magiskboot`.
- Mac:
  - `~/.cache/isola-pixel7/`: the APK, the factory zip (3.9 GB), the extracted images, the
    patched image and the pre-flash dumps;
  - the two backup folders under `~/Github/isola/backups/`.
