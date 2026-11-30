#!/usr/bin/env bash
# RootTimingTest on emulator-5556 for one or more builds, in one locked sitting.
# Usage: root-timing.sh emulator-5556 <output dir outside the repo> <label>=<dir with app-debug.apk
#        and app-debug-androidTest.apk> ...
# For each build: install both APKs, grant root for 30 min in Magisk's policies table, run
# RootTimingTest, then uninstall and remove the grant. Read only: the rule file's sha256,
# owner, mode and label are checked to be unchanged at the end.
set -euo pipefail
here=$(cd "$(dirname "$0")/../../.." && pwd)
serial=${1:?usage: $0 emulator-5556 <output dir> <label>=<apk dir> ...}
out=${2:?usage: $0 emulator-5556 <output dir> <label>=<apk dir> ...}
shift 2
[ "$serial" = emulator-5556 ] || { echo "only emulator-5556 is allowed for Isola sittings" >&2; exit 2; }
[ $# -gt 0 ] || { echo "name at least one build" >&2; exit 2; }
pkg=io.github.nongfsq.isola
test_pkg=$pkg.test
rules=/data/adb/storage-isolation/configuration.json
data=/data/adb/storage_isolation_rule_manager
isolad=/data/adb/modules/isola_engine/bin/isolad
mkdir -p "$out"
log=$out/root-timing-$serial-$(date +%Y%m%d-%H%M%S).log
a() { adb -s "$serial" "$@"; }
asu() { a shell "su -c '$1'"; }
say() { echo "$*" | tee -a "$log"; }
rule_facts() { asu "sha256sum $rules 2>/dev/null; stat -c %U:%G:%a $rules 2>/dev/null; ls -Z $rules 2>/dev/null" | tr -d '\r' | awk '{print $1}' | tr '\n' ' '; }

# shellcheck source=/dev/null
. "$HOME/Github/isola-engine/scripts/lib/emu-lock.sh"
EMU_LOCK_COMMAND="isola root timing ($pkg)" emu_lock "$serial" "${TIMING_LOCK_WAIT:-3600}"

uid=
app_dir_before=
remove_build() {
  a shell am force-stop "$pkg" >/dev/null 2>&1 || true
  if [ -n "$uid" ]; then asu "magisk --sqlite \"DELETE FROM policies WHERE uid=$uid\"" >/dev/null 2>&1 || true; fi
  a uninstall "$test_pkg" >/dev/null 2>&1 || true
  a uninstall "$pkg" >/dev/null 2>&1 || true
  uid=
}
cleanup() {
  set +e
  say "## cleanup"
  remove_build
  if [ "$app_dir_before" = 0 ]; then asu "rm -rf $data/app"; fi
  say "check_pm_list=[$(a shell pm list packages | grep -E 'nongfsq' | tr -d '\r' || true)]"
  say "check_policies_match_before=$([ "$(asu 'magisk --sqlite "SELECT * FROM policies"' | tr -d '\r')" = "$policies_before" ] && echo yes || echo NO)"
  say "check_rule_file_unchanged=$([ "$(rule_facts)" = "$rule_before" ] && echo yes || echo NO)"
  say "check_app_script_dir=$(asu "[ -e $data/app ] && echo 1 || echo 0" | tr -d '\r') before=$app_dir_before"
  say "check_modules=$(asu 'ls /data/adb/modules' | tr '\r\n' '  ')"
  say "# released $(date -u +%FT%TZ)"
  _emu_unlock
}
trap cleanup EXIT

say "# serial=$serial date=$(date -u +%FT%TZ) sdk=$(a shell getprop ro.build.version.sdk | tr -d '\r') magisk=$(asu 'magisk -v' | tr -d '\r') repo=$(git -C "$here" rev-parse --short HEAD)"
[ "$(a shell pm list packages "$pkg" | grep -c "$pkg" || true)" = 0 ] || { say "STOP: $pkg is already installed"; exit 1; }
rule_before=$(rule_facts)
policies_before=$(asu 'magisk --sqlite "SELECT * FROM policies"' | tr -d '\r')
app_dir_before=$(asu "[ -e $data/app ] && echo 1 || echo 0" | tr -d '\r')
say "pre_engine_record=$(asu "$isolad status" | grep '^engine ' | tr -d '\r')"
say "pre_si_server_pid=[$(a shell pidof storage_isolation | tr -d '\r' || true)]"
say "pre_proc_pids=$(asu 'ls /proc' | tr -d '\r' | grep -c '^[0-9][0-9]*$' || true)"

runner=$test_pkg/androidx.test.runner.AndroidJUnitRunner
for build in "$@"; do
  label=${build%%=*}
  dir=${build#*=}
  say "## build $label ($(shasum "$dir/app-debug.apk" | cut -c1-12))"
  a install -r "$dir/app-debug.apk" >/dev/null
  a install -r -t "$dir/app-debug-androidTest.apk" >/dev/null
  uid=$(a shell pm list packages -U "$pkg" | sed -n "s/^package:$pkg uid://p" | tr -d '\r')
  case "$uid" in '' | *[!0-9]*) say "bad uid '$uid'; stopping"; exit 1 ;; esac
  until_s=$(($(a shell date +%s | tr -d '\r') + 1800))
  asu "magisk --sqlite \"INSERT INTO policies (uid,policy,until,logging,notification) VALUES($uid,2,$until_s,0,0)\""
  from=$(a shell date +%s | tr -d '\r').000
  a shell am instrument -w -e class io.github.nongfsq.isola.root.RootTimingTest "$runner" 2>&1 | tr -d '\r' | tail -3 | tee -a "$log"
  a logcat -d -T "$from" -s IsolaTiming 2>/dev/null | tr -d '\r' | grep 'summary ' | sed "s/^/$label /" | tee -a "$log" || true
  remove_build
done
say "# done $(date -u +%FT%TZ)"
