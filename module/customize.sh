# shellcheck shell=sh
# KernelSU / Magisk module installer hook (sourced by the installer).
SI_DIR=/data/adb/storage-isolation

ui_print "- Isola: rules for Storage Isolation"
if [ ! -f "$SI_DIR/configuration.json" ]; then
  ui_print "! $SI_DIR/configuration.json not found."
  ui_print "! Install Storage Isolation and start its server once,"
  ui_print "! otherwise the WebUI has nothing to edit."
fi
mkdir -p /data/adb/storage_isolation_rule_manager/backups
chmod 700 /data/adb/storage_isolation_rule_manager /data/adb/storage_isolation_rule_manager/backups
set_perm_recursive "$MODPATH" 0 0 0755 0644
set_perm "$MODPATH/bin/sirm.sh" 0 0 0755
set_perm "$MODPATH/action.sh" 0 0 0755
set_perm "$MODPATH/service.sh" 0 0 0755
ui_print "- Open the module's WebUI from the KernelSU manager."
