#!/usr/bin/env bash
# SH3 (ADR-0004): the 2.2.0 module zip with the shim on emulator-5556, unattended.
# SDK 36 and no Storage Isolation, so this proves the safe side only: install with the
# warnings, the shim idle with its reason, no system_server restart, the WebUI backend and
# the watcher still working, removal deleting only shim/, then a reinstall. The AVD ends on
# 2.2.0. Usage: avd.sh emulator-5556 <zip> <output dir outside the repo>
# shellcheck disable=SC2016 # $vars inside su -c expand on the device.
set -euo pipefail
serial=${1:?usage: $0 emulator-5556 <zip> <output dir>}
zip=${2:?usage: $0 emulator-5556 <zip> <output dir>}
out=${3:?usage: $0 emulator-5556 <zip> <output dir>}
[ "$serial" = emulator-5556 ] || { echo "only emulator-5556 is allowed for Isola sittings" >&2; exit 2; }
[ -f "$zip" ] || { echo "no zip: $zip" >&2; exit 1; }
id=storage_isolation_rule_manager
mod=/data/adb/modules/$id
shim=/data/adb/storage_isolation_rule_manager/shim
rules=/data/adb/storage-isolation/configuration.json
mkdir -p "$out"
log=$out/shim-avd-$(date +%Y%m%d-%H%M%S).log
a() { adb -s "$serial" "$@"; }
# Root through adbd (`adb root`, as the engine's AVD scripts do): Magisk may refuse su for
# adb's shell uid once a timed grant has lapsed. adbd drops root on every reboot.
asu() { a shell "$1"; }
root_adb() {
  a root >/dev/null 2>&1 || true
  a wait-for-device
  [ "$(a shell id -u | tr -d '\r')" = 0 ] || stop "adbd is not root"
}
say() { echo "$*" | tee -a "$log"; }
stop() { say "STOP: $*"; exit 1; }
facts() { asu "sha256sum $rules | cut -d\" \" -f1; stat -c \"%s %U:%G:%a %Y\" $rules; ls -Z $rules | cut -d\" \" -f1" | tr -d '\r' | tr '\n' ' '; }
reboot_wait() {
  local t0=$SECONDS
  a reboot
  a wait-for-device
  until [ "$(a shell getprop sys.boot_completed 2>/dev/null | tr -d '\r')" = 1 ]; do sleep 2; done
  say "reboot_s=$((SECONDS - t0))"
  root_adb
}
install() {
  a push "$zip" /data/local/tmp/isola-shim.zip >/dev/null
  asu "magisk --install-module /data/local/tmp/isola-shim.zip" 2>&1 | tr -d '\r' | sed 's/^/  | /' | tee -a "$log"
  a shell rm -f /data/local/tmp/isola-shim.zip
}
state() { # one line of shim facts after a boot
  say "  status=[$(asu "cat $shim/status 2>/dev/null" | tr -d '\r')] boot=[$(a shell cat /proc/sys/kernel/random/boot_id | tr -d '\r')]"
  say "  description=$(asu "sed -n s/^description=//p $mod/module.prop" | tr -d '\r' | cut -c1-120)"
  say "  shim_dir=$(asu "ls -lZd $shim 2>/dev/null; ls -lZ $shim 2>/dev/null" | tr -d '\r' | awk '{print $1, $3, $4, $5, $NF}' | tr '\n' ';')"
  say "  logcat=[$(a logcat -d -s IsolaShim 2>/dev/null | tr -d '\r' | sed -E 's/^.{31}//' | tail -3 | tr '\n' ';')]"
}

# shellcheck source=/dev/null
. "$HOME/Github/isola-engine/scripts/lib/emu-lock.sh"
EMU_LOCK_COMMAND="isola SH3 shim AVD check" emu_lock "$serial" "${SH3_LOCK_WAIT:-3600}"
trap '_emu_unlock' EXIT
root_adb

say "# serial=$serial date=$(date -u +%FT%TZ) sdk=$(a shell getprop ro.build.version.sdk | tr -d '\r') magisk=$(asu 'magisk -v' | tr -d '\r') zip=$(shasum -a 256 "$zip" | cut -c1-16)"
say "pre_zygisk=$(asu 'magisk --sqlite "SELECT value FROM settings WHERE key=\"zygisk\""' | tr -d '\r')"
say "pre_modules=$(asu "grep -H ^versionCode= /data/adb/modules/*/module.prop" | tr -d '\r' | sed 's#/data/adb/modules/##g' | tr '\n' ' ')"
modmode_before=$(asu 'stat -c %a /data/adb/modules' | tr -d '\r')
pre=$(facts)
say "pre_rule=$(echo "$pre" | cut -d' ' -f2-) sha=${pre:0:8} modules_mode=$modmode_before"

say "## 1. install over 2.1.0"
install
say "modules_mode_after_install=$(asu 'stat -c %a /data/adb/modules' | tr -d '\r')"
reboot_wait
ss1=$(a shell pidof system_server | tr -d '\r')
state
say "  version=$(asu "grep ^versionCode= $mod/module.prop" | tr -d '\r') zygisk_lib=$(asu "ls $mod/zygisk" | tr -d '\r') dex=$(asu "ls $mod/shim.dex" | tr -d '\r')"
say "  sirm_status=$(asu "sh $mod/bin/sirm.sh status" | tr -d '\r' | grep -E '^(BACKEND|ENGINE_STATE|NOTIFY|WATCH_PID)=' | tr '\n' ' ')"
say "## 2. settle: wait past 60 s after boot_completed"
sleep 75
ss2=$(a shell pidof system_server | tr -d '\r')
say "  system_server_same=$([ "$ss1" = "$ss2" ] && echo yes || echo NO) pid=$ss2 crash_buffer=$(a logcat -d -b crash 2>/dev/null | grep -c system_server || true)"
say "  armed_left=$(asu "[ -e $shim/armed ] && echo yes || echo no" | tr -d '\r') breaker_log=[$(asu "tail -3 $shim/breaker.log" | tr -d '\r' | tr '\n' ';')]"
[ "$(facts)" = "$pre" ] || stop "the rule file changed"

say "## 3. removal"
asu "touch $mod/remove"
reboot_wait
say "  module_gone=$(asu "[ -d $mod ] && echo NO || echo yes" | tr -d '\r') shim_dir_gone=$(asu "[ -d $shim ] && echo NO || echo yes" | tr -d '\r')"
say "  data_left=$(asu 'ls /data/adb/storage_isolation_rule_manager' | tr -d '\r' | tr '\n' ' ')"
say "  rule_file_unchanged=$([ "$(facts)" = "$pre" ] && echo yes || echo NO)"

say "## 4. reinstall (the AVD ends on 2.2.0)"
install
reboot_wait
state
say "  rule_file_unchanged=$([ "$(facts)" = "$pre" ] && echo yes || echo NO) modules_mode=$(asu 'stat -c %a /data/adb/modules' | tr -d '\r') before=$modmode_before"
say "  watcher=$(asu "sh $mod/bin/sirm.sh status" | tr -d '\r' | grep -E '^WATCH_PID=')"
say "# done $(date -u +%FT%TZ)"
