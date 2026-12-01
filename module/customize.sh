# shellcheck shell=sh
# KernelSU / APatch / Magisk module installer hook (sourced by the installer).
# ISOLA_TEST_ROOT prefixes the absolute paths in the host tests; on a phone it is empty.
R=${ISOLA_TEST_ROOT:-}
SI_DIR=$R/data/adb/storage-isolation
DATA=$R/data/adb/storage_isolation_rule_manager
MODULES=$R/data/adb/modules
SI_PKG=moe.shizuku.redirectstorage

ui_print "- Isola: rules for Storage Isolation"
if [ ! -f "$SI_DIR/configuration.json" ]; then
  ui_print "! $SI_DIR/configuration.json not found."
  ui_print "! Install Storage Isolation and start its server once,"
  ui_print "! otherwise the WebUI has nothing to edit."
fi
mkdir -p "$DATA/backups" "$DATA/shim"
chmod 700 "$DATA" "$DATA/backups" "$DATA/shim"
set_perm_recursive "$MODPATH" 0 0 0755 0644
set_perm "$MODPATH/bin/sirm.sh" 0 0 0755
set_perm "$MODPATH/bin/install-app.sh" 0 0 0755
set_perm "$MODPATH/action.sh" 0 0 0755
set_perm "$MODPATH/service.sh" 0 0 0755
set_perm "$MODPATH/uninstall.sh" 0 0 0755

# True when a Zygisk implementation will load the shim: Magisk's built-in Zygisk, or an
# active NeoZygisk, Zygisk Next or ReZygisk module.
isola_has_zygisk() {
  if [ -n "${MAGISK_VER_CODE:-}" ] && command -v magisk >/dev/null 2>&1; then
    case "$(magisk --sqlite "SELECT value FROM settings WHERE key='zygisk'" 2>/dev/null)" in
      *value=1*) return 0 ;;
    esac
  fi
  for isola_prop in "$MODULES"/*/module.prop; do
    [ -f "$isola_prop" ] || continue
    isola_dir=${isola_prop%/module.prop}
    [ -e "$isola_dir/disable" ] || [ -e "$isola_dir/remove" ] && continue
    isola_id=$(sed -n 's/^id=//p' "$isola_prop" | head -n 1)
    isola_name=$(sed -n 's/^name=//p' "$isola_prop" | head -n 1)
    case "$isola_id" in
      zygisksu | zygisknext | zygisk_next | neozygisk | zygisk_neozygisk | rezygisk) return 0 ;;
    esac
    case "$isola_name" in
      *NeoZygisk* | *"Zygisk Next"* | *ZygiskNext* | *ReZygisk*) return 0 ;;
    esac
  done
  return 1
}

# Isola Engine 0.3.1 or older (versionCode below 5) doesn't stand by while Storage
# Isolation runs. A pending update in modules_update counts over the installed one.
isola_old_engine() {
  isola_eng=$MODULES/isola_engine
  [ -e "$isola_eng/disable" ] || [ -e "$isola_eng/remove" ] && return 1
  isola_prop=$R/data/adb/modules_update/isola_engine/module.prop
  [ -f "$isola_prop" ] || isola_prop=$isola_eng/module.prop
  [ -f "$isola_prop" ] || return 1
  isola_code=$(sed -n 's/^versionCode=//p' "$isola_prop" | head -n 1)
  case "$isola_code" in '' | *[!0-9]*) isola_code=0 ;; esac
  [ "$isola_code" -lt 5 ]
}

# The shim (ADR-0004): every check warns, none aborts.
if [ -d "$MODPATH/zygisk" ]; then
  if [ "${ARCH:-}" != arm64 ]; then
    ui_print "! Shim: this phone is ${ARCH:-not arm64}; the shim is arm64 only."
    ui_print "! It is left out. The WebUI still works."
    rm -rf "$MODPATH/zygisk" "$MODPATH/shim.dex"
  else
    if ! isola_has_zygisk; then
      ui_print "! Shim: no Zygisk found (Magisk's Zygisk, NeoZygisk"
      ui_print "! or Zygisk Next). Without one the shim can't load."
    fi
    if [ ! -d "$R/data/user_de/0/$SI_PKG" ]; then
      ui_print "! Shim: Storage Isolation's app isn't installed."
      ui_print "! The shim stays idle until it is."
    fi
    isola_sdk=${API:-$(getprop ro.build.version.sdk 2>/dev/null)}
    case "$isola_sdk" in '' | *[!0-9]*) isola_sdk=0 ;; esac
    if [ "$isola_sdk" -lt 37 ]; then
      ui_print "! Shim: Android SDK $isola_sdk. It stays idle below 37 (Android 17)."
    fi
  fi
fi
if isola_old_engine; then
  ui_print "! Isola Engine 0.3.1 or older is active. It doesn't"
  ui_print "! stand by while Storage Isolation runs, so both would"
  ui_print "! apply rules. Remove it and reboot, or update it to"
  ui_print "! 0.3.2, before using Storage Isolation."
fi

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
if [ -d "$MODPATH/zygisk" ]; then
  ui_print "- After the reboot, Storage Isolation's own app lists your apps."
fi
ui_print "- Open the module's WebUI from your root manager."
