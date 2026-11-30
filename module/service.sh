#!/system/bin/sh
# Late-start service: start the new-app watcher (it waits for boot to finish), then, for
# the shim (ADR-0004), write its status into the module description and mark the boot
# settled 60 s after boot_completed, the crash breaker's second half.
# ISOLA_TEST_ROOT prefixes the absolute paths in the host tests; on a phone it is empty.
MODDIR=${0%/*}
R=${ISOLA_TEST_ROOT:-}
# The shim's files are root's alone (security review S14).
umask 077
SHIM=$R/data/adb/storage_isolation_rule_manager/shim

sh "$MODDIR/bin/sirm.sh" watch-start >/dev/null 2>&1

until [ "$(getprop sys.boot_completed)" = 1 ]; do sleep 2; done

# The status sentence, from shim/status as the companion wrote it for this boot:
# "<boot_id> <state> <reason...>". The text never holds a "|".
shim_status() {
  if [ ! -f "$MODDIR/zygisk/arm64-v8a.so" ]; then
    echo "Shim left out (not arm64)."
    return
  fi
  boot=$(cat "$R/proc/sys/kernel/random/boot_id" 2>/dev/null)
  line=$(cat "$SHIM/status" 2>/dev/null)
  case "$line" in
    "$boot "*) ;;
    *)
      echo "Shim not loaded: needs Zygisk (Magisk's, NeoZygisk or Zygisk Next)."
      return
      ;;
  esac
  set -- ${line#"$boot "}
  case "$1 ${2:-}" in
    "active "*) echo "Shim active: Storage Isolation's app lists apps on Android 17." ;;
    "idle sdk") echo "Shim idle: Android SDK ${3:-?}, needs 37 (Android 17)." ;;
    "idle no-si") echo "Shim idle: Storage Isolation's app isn't installed." ;;
    "idle no-state") echo "Shim idle: its crash-breaker state can't be saved in $SHIM." ;;
    "idle disabled") echo "Shim idle: the module is off." ;;
    "off "*)
      case "$(cat "$SHIM/off" 2>/dev/null)" in
        restart) why="system_server restarted" ;;
        unsettled) why="a boot never settled" ;;
        *) why="tripped" ;;
      esac
      echo "Shim off by the crash breaker ($why). Delete $SHIM/off and reboot to retry."
      ;;
    *) echo "Shim status unknown." ;;
  esac
}

# Puts "<status> | " in front of the description from the zip, replacing an older status.
describe() {
  prop=$MODDIR/module.prop
  base=$(sed -n 's/^description=//p' "$prop" | head -n 1)
  case "$base" in "Shim "*"| "*) base=${base#*| } ;; esac
  tmp=$MODDIR/.module.prop.tmp
  # A whole new file renamed over the old one, so a cut-off write never leaves a truncated
  # module.prop (security review S7); nothing is written when the text is the same.
  if awk -v d="$1 | $base" '/^description=/ { print "description=" d; next } { print }' "$prop" > "$tmp" &&
    ! cmp -s "$tmp" "$prop"; then
    chmod 644 "$tmp" && mv -f "$tmp" "$prop"
  fi
  rm -f "$tmp"
}

describe "$(shim_status)"

[ -f "$MODDIR/zygisk/arm64-v8a.so" ] || exit 0
sleep 60
if [ -f "$SHIM/armed" ]; then
  rm -f "$SHIM/armed"
  echo "$(date +%s) settled" >> "$SHIM/breaker.log"
fi
# Keep the log short: the last 100 lines.
if [ -f "$SHIM/breaker.log" ] && [ "$(wc -l < "$SHIM/breaker.log")" -gt 100 ]; then
  tail -n 100 "$SHIM/breaker.log" > "$SHIM/breaker.log.tmp" && mv "$SHIM/breaker.log.tmp" "$SHIM/breaker.log"
fi
