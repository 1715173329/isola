# Shim security review (SH3b), 2026-11-30

**Verdict (first pass, on `3e98979`): not ready for SH4 yet.** Two important problems in the native layer can make the shim fail open or crash: the re-entry guard can recurse without end, and the companion arms even when it can't write the breaker's state. A non-root caller can't get data out of system_server through the shim, or crash it.

- **Scope:** `main` at `3e98979`:
  - `shim/native/*`, `shim/java/**`, `shim/build.sh`;
  - the shim's parts of `build.sh`;
  - `module/customize.sh`, `module/service.sh`, `module/uninstall.sh`;
  - the tests in `tests/shim/` and `tests/packaging/run.sh`.
- **Method:** reading the code only. No device was used, and nothing under `~/Research/` was read.
- **Reviewer:** an independent subagent that didn't write the shim. It was given the code and the six focus areas, not the authors' conclusions.

The fixes and the re-check are at the end ("Fixes").

## Findings
| ID | Severity | Where | Issue | Exploit or failure scenario | Suggested fix |
|---|---|---|---|---|---|
| S1 | important | `shim/native/shim.c:95-98`, `:197` | On re-entry the guard calls `g_first`, which is whatever hook held the slot at the first wrap, not ART's own function. If that hook re-hooks later, its saved "next" becomes `hook_cbmv`. The guard also matches only the same `va_list.__stack`. | SI's module hooks first, so `g_first = S`. The shim wraps. S re-hooks once, so S's saved pointer is H and the slot is S. Every `execTransact` then runs S→H→S→H(guard)→`g_first`=S→H(guard)→… without end. The stack overflows, and system_server gets SIGSEGV on its first binder call. A hook that forwards a new `va_list` defeats the guard the same way. The breaker stops it after one crash, but this breaks ADR-0004's rule that nothing in the shim may be fatal to system_server. | Count re-entries per thread for the same transaction. On re-entry, call `Binder.execTransact` directly through `CallNonvirtualBooleanMethodV`, which doesn't go through the hooked slot. Fix the "below everyone" comment. Add a host test that simulates hook orders A, B and C. |
| S2 | important | `shim/native/companion.c:31-40`, `:62-63`, `:82-88` | `write_file()` and `mkdir()` ignore errors, and the verdict stays `SHIM_ARM`. | If `armed` or `last_boot` can't be saved, every system_server start sees neither and arms again. Causes: an SELinux denial in one Zygisk implementation's companion domain, `/data` read-only, `shim/` replaced by a file, or an I/O error. A crashing shim then bootloops and the breaker never trips. It fails open. | Have `write_file` return success; `fsync` the files and the folder. Don't arm unless both `armed` and `last_boot` were written. Add a host test with a folder that can't be written. |
| S3 | moderate | `shim/native/shim.c:171-190`, `:193-203`, `:207-217` | The shim reads the slot, then stores into it blindly, inside an mprotect +w, store, restore window. Another module writes the same page. The watchdog repeats this up to 300 times in 10 minutes. | (a) A lost update: a hook installed between `cur = …` and the store is overwritten, and that module's handler silently drops out. (b) One writer restores r-- while the other is about to store, which is a SIGSEGV in system_server. A module that re-asserts its hook gets a new chance every 2 s, and S1 becomes reachable. | Compare-and-swap the slot from `cur` to `hook_cbmv`. When the slot is taken away more than once or twice, stop the watchdog and log it. |
| S4 | minor (availability) | `shim/native/policy.c:16-17`, `module/service.sh:61-66`, `shim/native/companion.c:83-88` | The breaker trips on any system_server restart in the same boot, and on any reboot within 60 s of `boot_completed`. Arming is recorded before the dex loads and the hook goes in. | A soft reboot from the root manager, an unrelated framework crash, a Watchdog kill caused by binder flooding, or an app that can crash system_server turns the shim off for good, until `shim/off` is deleted. So does an early manual reboot, even if the shim never hooked. It fails safe, but a non-root app can cause it through a system_server crash bug. | Accept it and document it, or allow one restart. Record whether the hook went in, and trip only then. |
| S5 | minor | `shim/java/.../Shim.java:147-156`, `ListSlice.java:57-61` | The paging callback binder doesn't check its caller and doesn't catch errors. It also keeps the full list alive. | (a) Anyone holding the binder can page the list; today that's only the uid-0 caller, unless it passes the binder on. (b) A `java.lang.Error` (for example an OOM while writing a `PackageInfo`) escaping `onTransact` is fatal in `JavaBBinder` and aborts system_server. (c) The list and iterator stay in memory until the client's proxy is collected. | Check `getCallingUid() == 0`, catch `Throwable` and return `false`, and drop the iterator after the last slice. |
| S6 | minor | `shim/java/.../Shim.java:63-64` | Oneway calls are answered, because their `reply` is still a real local parcel. | A oneway action 7 from uid 0 runs `getInstalledPackages`, encodes the reply and builds a callback, then the reply is thrown away. Root only, and only wasted work. | Return `false` when `(txFlags & FLAG_ONEWAY) != 0`. |
| S7 | minor | `module/service.sh:49-56` | `module.prop` is rewritten in place (`cat "$tmp" > "$prop"`). | If the script is killed or the phone loses power mid-write, a truncated `module.prop` can make the root manager skip or hide the module. | Write a temp file in the same folder, then `mv`. Skip the write when nothing changed. |
| S8 | minor | `shim/native/companion.c:33`, `:44` | The state files are opened without `O_NOFOLLOW` and never `fsync`ed. | Only root can write the folder, so the symlink risk is small. A hard reset in the first seconds after arming can lose `armed`, and the next boot misses the "unsettled" trip. | Use `O_NOFOLLOW` and `fsync`, alongside the S2 fix. |
| S9 | info | `shim/native/shim.c:233-244` | The hidden-API exemption `"L"` covers all of system_server and replaces any existing exemption list. It runs only if the first `Shim.init` failed. | Other code in system_server, such as other modules' dex files, gets every hidden API. | Exempt only `Landroid/os/Parcel;`, `Landroid/os/ServiceManager;` and `Landroid/content/pm/IPackageManager`. |
| S10 | info | `shim/java/.../Shim.java:83`, `:119-130` | Every uid-0 process can get the answer: su clients, other modules, `adbd` on userdebug. That works on any system_server binder whose data carries the IActivityManager token, with any `userId` and `flags`, with the calling identity cleared. | System visibility, no package-visibility filtering, across users. Root already has this power. | None needed. Optionally refuse `userId < 0`. |
| S11 | info | `shim/java/.../Shim.java:72-73`, `:105` | Parcel wrappers from `Parcel.obtain(long)` aren't recycled. A successful answer skips `execTransact`'s observer, work-source and large-reply bookkeeping. | Garbage per call only, with no native leak; `JavaBBinder` restores StrictMode itself. | None needed. |
| S12 | info | `shim/native/shim.c:247-256` | Several JNI lookups in `load_shim` aren't checked: `sys`, `imcl` and `ctor`, and `load`. | A NULL method ID would abort system_server. These are core APIs, so the risk is low, and the breaker is already armed. | Check each one. |
| S13 | info | `shim/native/shim.c:87`, `:144`, `:200` | `g_table` is written and never read. `where()` logs an absolute `%p` address when `dladdr` fails. | None. Apps can't read system_server's logcat, and libart's layout is the same in every zygote child. | Remove `g_table` or use it. |
| S14 | info | `module/service.sh:65`, `:69` | `breaker.log` is created or replaced under the shell's umask (likely 0644), while the companion creates 0600 files. | None: the folder is root 0700. The log is bounded at 100 lines per boot, plus one line per start. | `umask 077` in `service.sh`. |

The SH3 run on emulator-5556 also found that `breaker.log` was created **0666** by the companion's `fopen` (zygiskd's umask). It's fixed together with S8 and S14.

## The six focus areas
1. **The uid-0 check.**
   - `Binder.getCallingUid()` reads `IPCThreadState`'s calling uid, which the binder driver sets from the sender's euid. It can't be forged.
   - In-process callers that aren't in a transaction, and RPC-binder contexts, both read 1000, never 0.
   - The check runs before the parcel is touched, and again after the action is read.
   - Only the callback binder is unchecked (S5). Its references can't be forged, so only the uid-0 caller holds it.
   - **No spoofing issue.**
2. **Parcel bounds.**
   - A short request reads zeros, and a wrong interface token throws and resets the position. Every early return resets the position, and the catch-all resets the reply's size and position.
   - The slice count is written back over a plain int, so no int overflow is possible.
   - An oversized reply fails when it's sent, and is logged with no crash.
   - **No bounds issue.**
3. **The JNI table swap.**
   - The tagged pointer is untagged for maps and `mprotect`, and the store goes through the tagged pointer. That is correct.
   - The maps parsing is fine.
   - The issues are S1, S3 and, in theory, a watchdog write into a freed heap copy.
4. **The breaker.**
   - A non-root app can't touch its state, because `/data/adb` is root-only and `adb_data_file`. It can trip the breaker only by crashing or hanging system_server (S4). It has no way to bypass it.
   - On the root side, failed writes make it fail open (S2). An unreadable `boot_id` disables the same-boot check, but `armed` still trips by the third start.
5. **The state folder.**
   - The folder is root 0700, and the companion's files are 0600.
   - Symlinks would need root (S8). The `module.prop` rewrite isn't atomic (S7).
   - The status text comes from fixed strings, so nothing can be injected.
   - `uninstall.sh` removes one fixed path.
6. **Reachability.**
   - A non-root caller sending `0x5F5F5352` reaches only the native code filter, one JNI upcall and `getCallingUid`, then passes through. It gets no data and has no crash path, and it can't cause more work than it sends.
   - Only the IActivityManager token from uid 0 gets an answer (S10). AOSP doesn't use that code.
   - Oneway calls: S6.

**Coverage gaps the reviewer named:**
- the hook chain and re-entry guard;
- `Shim.handle`'s uid check and reset paths;
- a companion whose writes fail;
- oneway calls;
- the callback's errors and its caller check.

## Fixes (`37a8df0`, then `shim-sh3` tip)
S1–S3, S5–S10 and S12–S14 are changed; S4 is accepted in ADR-0004; S11 needs nothing.
- **Host tests added:**
  - a hook-chain simulation through the real guard (orders A, B, C and a nested receiver);
  - companion cases where the state can't be saved;
  - the state files' modes;
  - the pager after the last slice;
  - the "idle no-state" description;
  - the atomic `module.prop` rewrite.
- **After the re-check**, two small follow-ups:
  - The companion deletes a stray `armed` when saving fails.
  - `to_jvalues` stops making JNI calls once an exception is pending.
- `check.sh` passes, including the NDK build with `-Werror`.

## Re-check (37a8df0)
**Verdict: both important findings are closed.** S1 (the re-entry recursion) and S2 (the breaker failing open) are fixed. The fixes add no new crash or recursion path. What remains is minor or goes on the Pixel 7 checklist.

| ID | Status | Notes |
|---|---|---|
| S1 | fixed | The guard keys on (receiver, method) and runs before the filter. `bottom()` calls the private `execTransact` non-virtually through another slot, so it can't come back into the hook. `to_jvalues` uses a local frame, caps the count at 16 and gets the promotions right, and it can't recurse. **Minor:** a real nested call on the same global ref and method on the same thread skips the hooks below it; the call itself is still made correctly. The reflection cost applies only while the chain loops. |
| S2 | fixed | The shim arms only with a real, owned folder, a boot id, and `armed` and `last_boot` written and synced. Otherwise it fails closed. The stray-`armed` residual was fixed after the re-check. |
| S3 | partly fixed | The CAS ends lost updates, and the watchdog stops after two takeovers. The window for a page-protection race remains, but only for about three writes in all, which is acceptable. |
| S5 | fixed | The callback checks uid 0, catches `Throwable` and resets the reply. The pager lets go of the list after the last slice. **Residual, functional only:** a client that stops paging part-way keeps the list alive until it drops the binder. |
| S6 | fixed | Oneway calls pass through. |
| S7 | fixed | Temp file, `chmod`, then `mv`; nothing is written when the text is unchanged. |
| S8 | fixed | `O_NOFOLLOW` and `fsync` on writes. Reads still follow symlinks, which is acceptable in a root-only folder. |
| S9 | fixed; check in SH4 | The exemption list is narrowed. It still replaces the whole list for the process. A retry might miss `getList`'s class, which fails closed. |
| S10 | fixed | A negative `userId` passes through. |
| S11 | accepted | Info only. |
| S12 | fixed | Every lookup is checked. |
| S13 | partly fixed | `g_table` is removed. The `%p` log line stays; it's harmless. |
| S14 | fixed | `umask 077`. `breaker.log` is 0600. |
| S4 | accepted | Documented in ADR-0004. |
| S15 | fixed (`27157ad`) | Found in SH4: the arming check read SI's folder under the credential-encrypted `/data/data`, which system_server can't see before the first unlock, so the shim never armed on a real phone. It now reads `/data/user_de/0/moe.shizuku.redirectstorage`. A host test checks that a folder only under `/data/data` doesn't count. Re-check below. |

**For the Pixel 7 sitting (SH4)**, nothing on the host tests these:
- **logcat (`IsolaShim`):** `answered action 7`, no `init failed`, and `loops=0` in the watchdog's final line;
- **state files:** 0600;
- **the Java changes for S5, S6 and S10:** exercised by SI's real list.

**Re-check S15: nothing that arms the shim depends on credential-encrypted storage** (`27157ad`). These are all the paths used up to the point the shim arms:
- **The companion:**
  - the module folder (`/data/adb/modules/storage_isolation_rule_manager`: `disable`, `remove`);
  - the state folder (`/data/adb/storage_isolation_rule_manager/shim/`);
  - `/proc/sys/kernel/random/boot_id`;
  - SI's device-encrypted folder (`/data/user_de/0/...`).
- **The library:** `shim.dex`, opened through the root manager's module-folder fd (under `/data/adb`), and `/proc/self/maps`.
- **`service.sh`:** `getprop sys.boot_completed`, `/proc/sys/kernel/random/boot_id`, and the state folder under `/data/adb`.
- **`customize.sh`:** it runs at install time, when the phone is unlocked. It now uses the same `user_de` path anyway.

`/data/adb` is device-wide storage, readable before the first unlock, and so is `/proc`. The Java side reads no files. Confirmed on the Pixel 7: before the first unlock, the companion wrote `active` and `armed`.
