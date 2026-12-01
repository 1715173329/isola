# Changelog

## 2.2.0 (unreleased)

Storage Isolation's own app works on Android 17 again. 2.1.0 was never published, so its
changes ship here too.

### New
- **The Android 17 fix.** A small Zygisk library in `system_server` answers Storage Isolation's
  app-list request, which Android 17 broke. After a reboot, Storage Isolation's app lists your
  apps, and isolation, shared folders and exports work from it as before. Storage Isolation's
  own Zygisk module stays on, and Isola changes none of its files.
- **Status in the module description:** active, idle with the reason, or off by the crash
  breaker.
- **Crash breaker:** a second `system_server` start in one boot, or a boot that never settles,
  turns the fix off and leaves the module and the WebUI running. Delete
  `/data/adb/storage_isolation_rule_manager/shim/off` and reboot to try again.
- **Installer warnings** (it never aborts):
  - no arm64;
  - no Zygisk;
  - no Storage Isolation app;
  - Android older than 17;
  - an active Isola Engine 0.3.1 or older.
- `uninstall.sh` removes the fix's state folder only. Rules, backups and settings stay.

### WebUI and backend (from 2.1.0)
- The WebUI is now frozen: fixes only.
- **Isola Engine as a backend:**
  - `sirm.sh` serves `status`, `restart`, `loaded` and `mounts` from the engine when it is
    installed and enabled;
  - the WebUI shows an Engine sheet;
  - it warns when Storage Isolation's server runs beside the engine.
- **Writes keep the rule file's mode.** Only a new file gets `600`.
- **A rule file that ends with a newline is accepted.**
- **`sirm.sh loaded`** still answers after logcat rotates.
- **`sirm.sh commit`** writes a whole staged file with the usual checks.
- **New-app watcher:** the list marks newly installed apps, and pull-to-refresh works.
- English plurals, a faster menu, and a 10 s Undo.

### Known issues
- The fix is tested on one Pixel 7 with KernelSU Next and NeoZygisk. Magisk's Zygisk and
  Zygisk Next are expected to work but untested.
- Without the Isola app (not shipped in 2.2.0), the "New app" notification is posted as the
  shell. Android 13 and later may not show it. The WebUI's list still marks new apps.

## 2.0.0 (2026-11-28)
- First public release: the WebUI for Storage Isolation's rules on Android 17.
