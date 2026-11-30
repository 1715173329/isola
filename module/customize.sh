# shellcheck shell=sh
# KernelSU / APatch / Magisk module installer hook (sourced by the installer).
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
set_perm "$MODPATH/bin/install-app.sh" 0 0 0755
set_perm "$MODPATH/action.sh" 0 0 0755
set_perm "$MODPATH/service.sh" 0 0 0755

# The app (ADR-0003): a zip that carries isola.apk installs it now. Without Android
# running (a recovery install), or when pm refuses, the Action button installs it.
if [ -f "$MODPATH/isola.apk" ]; then
  if [ "${BOOTMODE:-false}" = true ]; then
    ui_print "- Installing the Isola app"
    sh "$MODPATH/bin/install-app.sh" install "$MODPATH/isola.apk" 2>&1 |
      while IFS= read -r line; do ui_print "  $line"; done
  else
    ui_print "! Android is not running: after the reboot,"
    ui_print "! press the module's Action button to install the app."
  fi
fi
ui_print "- Open the module's WebUI from your root manager."
