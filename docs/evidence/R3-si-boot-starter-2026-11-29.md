# R3: what starts Storage Isolation's server at boot (Pixel, read-only)

Date: 2026-11-29 · Roadmap item R3 = engine P6 steps 1.2/2.2 · Owner approval, given to the
coordinator session: "批准，现在做" (one read-only run: process list, `/proc/<ppid>/cmdline`,
file names only).

## Device
- Pixel 11 Pro, SDK 37, KernelSU Next (`u:r:ksu:s0`), NeoZygisk (`zygisk-ptrace64` +
  `zygiskd64`). Serial selected explicitly; the attached emulator was not used.
- Nothing was written, opened, restarted or stopped. No Storage Isolation file was read;
  only names were listed (clean-room rule).

## Observations

Process list (`ps -A -o PID,PPID,USER,NAME`, Storage Isolation rows only):

```
 1456     1 root  storage_isolation_daemon
 1473  1456 root  storage_isolation
 1634   862 root  zygiskd64-zygisk-storage-isolation   (NeoZygisk companion, args: companion 16)
```

- The daemon's parent is PID 1 (`/system/bin/init second_stage`): it daemonized and was
  re-parented, so the PPID alone does not name the starter.
- `ps -o LABEL,ELAPSED`: daemon and server run as `u:r:ksu:s0`. Their elapsed time is 12:21:02
  against an uptime of 44 467 s, so they **started about 6 s after the kernel booted**. That is
  the module-script stage, before the boot animation ends and long before an app could
  run `su`.

File names:

| Location | Entries |
|---|---|
| `/data/adb/service.d` | `.zn_cleanup.sh` only (name points to the Zygisk host's cleanup, not Storage Isolation) |
| `/data/adb/post-fs-data.d` | does not exist |
| `/data/adb/modules/zygisk-storage-isolation` | `main.dex`, `module.prop`, `post-fs-data.sh`, `starter`, `uninstall.sh`, `zygisk/arm64-v8a.so`, `zygisk/armeabi-v7a.so` |

## Conclusion

**The starter is the module** (`zygisk-storage-isolation`): its `post-fs-data.sh` stage runs
at about 6 s, and a file named `starter` sits next to it. There is no `service.d` or
`post-fs-data.d` entry for Storage Isolation, and the start time rules out the app starting
it through root.

This is inferred from names, timing and process labels. The script was not opened. P6 step 2.3
proves it: with only the module disabled, a reboot must show no `storage_isolation*` pids.

For P6 step 2.2 this is the "module" case: step 2.1 (disable the module) is enough. No
`service.d` move is needed, and the app's root grant does not need to be revoked.
