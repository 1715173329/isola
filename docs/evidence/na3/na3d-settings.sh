#!/usr/bin/env bash
# NA3.d settings sitting on the AVD: "Ask about new apps" off and on again through the app
# (the POST_NOTIFICATIONS prompt, NOTIFY= and the watcher), and "Restart apps after a change"
# (the fictional probe's rule flipped off, its force-stop seen, then Undo).
# Usage: na3d-settings.sh emulator-5556 <output dir outside the repo>
# Only emulator-5556 (isola_pixel8_api36_b, Magisk 31.1) is accepted; 5554 is the engine's.
#
# Run only with the owner's OK for this exact plan (AGENTS.md, Authority). The owner
# approved it in the coordinator session ("允许"): 5556 only, the app and its test APK, a
# temporary root grant (30 min), the module's notify setting turned off and on and left as
# found, the probe's rule turned off and Undone (two rule writes, the bytes unchanged at the
# end) with its force-stop checked, the sitting's backups deleted, the UI tests re-run, then
# uninstall, the grant removed and the policies table checked; no reboot, no module change.
#
# One bash process holds the Isola Engine's emulator lock for the whole sitting, and every
# adb call names the serial. Phases:
#   1. checks the seeded rule file (SHA, root:root 600), records the module settings file,
#      the watcher, known-apps and new-apps, installs both APKs, inserts one Magisk allow row
#      for the app's uid (expiring after 30 min as a backstop), and launches the app;
#   2. waits for <out>/walked while the operator drives the two checks by hand;
#   3. runs the instrumented UI tests and the root timing test;
#   4. cleanup: if the rule file is not the seed, restores it from the sitting's first backup;
#      uninstalls both packages, deletes the policy row, puts the watcher back on the
#      module's own sirm.sh, removes a settings file the sitting created when it only says
#      notify=1 (the default), removes the app's sirm.sh copy if the sitting created it,
#      deletes the sitting's backups by exact name, and prints the exit checks; then it waits
#      for <out>/release before releasing the lock.
# It never boots, reboots, takes snapshots, clears logcat, or touches modules or other apps.
# shellcheck disable=SC2016 # $p and friends expand on the device, inside su -c.
set -euo pipefail
serial=${1:?usage: $0 emulator-5556 <output dir>}
out=${2:?usage: $0 emulator-5556 <output dir>}
[ "$serial" = emulator-5556 ] || { echo "only emulator-5556 is allowed for Isola sittings" >&2; exit 2; }
here=$(cd "$(dirname "$0")/../../.." && pwd)
pkg=io.github.nongfsq.isola
test_pkg=$pkg.test
act=$pkg/.MainActivity
rules=/data/adb/storage-isolation/configuration.json
data=/data/adb/storage_isolation_rule_manager
isolad=/data/adb/modules/isola_engine/bin/isolad
modsirm=/data/adb/modules/storage_isolation_rule_manager/bin/sirm.sh
apk=$here/android/app/build/outputs/apk/debug/app-debug.apk
test_apk=$here/android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
seed_sha=743c3069051e6ef05c54c94e9d6505279b858d00c32d1ccd7f178f7d0efba457
for f in "$apk" "$test_apk"; do [ -f "$f" ] || { echo "build first: ./gradlew assembleDebug assembleDebugAndroidTest" >&2; exit 1; }; done
mkdir -p "$out"
log=$out/na3d-$serial-$(date +%Y%m%d-%H%M%S).log
a() { adb -s "$serial" "$@"; }
asu() { a shell "su -c '$1'"; }
say() { echo "$*" | tee -a "$log"; }
sha_dev() { asu "sha256sum $rules 2>/dev/null" | cut -d' ' -f1 | tr -d '\r'; }
backup_names() { asu "ls $data/backups 2>/dev/null" | tr -d '\r' | sort; }
rules_line() { asu "$isolad status" | grep '^rules ' | tr -d '\r'; }

# shellcheck source=/dev/null
. "$HOME/Github/isola-engine/scripts/lib/emu-lock.sh"
EMU_LOCK_COMMAND="isola NA3.d settings sitting ($pkg)" emu_lock "$serial" "${NA3_LOCK_WAIT:-14400}"

uid=
inserted=
policies_before=
app_dir_before=
settings_before=
watch_cmd() { asu 'p=$(cat '"$data"'/watch.pid 2>/dev/null); [ -n "$p" ] && tr "\\0" " " </proc/$p/cmdline 2>/dev/null; echo'; }
cleanup() {
  set +e
  say "## cleanup"
  a shell am force-stop "$pkg" >/dev/null 2>&1
  if [ "$(sha_dev)" != "$seed_sha" ]; then
    first=$(comm -13 "$out/backups-start.txt" <(backup_names) | head -1)
    say "cleanup: rule file is not the seed; restoring $first"
    [ -n "$first" ] && asu "sh $modsirm restore $data/backups/$first $(sha_dev)" | tee -a "$log"
    asu "sh $modsirm restart" | grep -E '^(OK|ERROR|CONFIG_LOADED|RULES_ACTIVE)=' | tee -a "$log"
  fi
  [ -z "$uid" ] && uid=$(a shell pm list packages -U "$pkg" 2>/dev/null | sed -n "s/^package:$pkg uid://p" | tr -d '\r')
  if [ -n "$uid" ] && [ -n "$inserted" ]; then asu "magisk --sqlite \"DELETE FROM policies WHERE uid=$uid\"" 2>&1 | tee -a "$log"; fi
  a uninstall "$test_pkg" >/dev/null 2>&1
  a uninstall "$pkg" 2>&1 | tee -a "$log"
  # The watcher must run from the module's own script, as before the sitting.
  say "watcher_now=[$(watch_cmd | tr -d '\r')]"
  case "$(watch_cmd)" in
    *"$modsirm watch"*) say "watcher_restore=not-needed" ;;
    *)
      asu 'p=$(cat '"$data"'/watch.pid 2>/dev/null); [ -n "$p" ] && kill $p; rm -f '"$data"'/watch.pid'
      asu "setsid sh $modsirm watch </dev/null >/dev/null 2>&1 &"
      sleep 2
      say "watcher_restore=done [$(watch_cmd | tr -d '\r')]"
      ;;
  esac
  if [ "$settings_before" = absent ] && [ "$(asu "cat $data/settings 2>/dev/null" | tr -d '\r')" = "notify=1" ]; then
    asu "rm -f $data/settings"
    say "settings_file_removed=yes (it said only notify=1, the default)"
  fi
  # The root service installs its sirm.sh copy on first use; remove it only if it is ours.
  if [ "$app_dir_before" = 0 ]; then
    say "app_script_created=$(asu "[ -e $data/app ] && echo yes || echo no" | tr -d '\r')"
    asu "rm -rf $data/app"
  fi
  if [ -f "$out/backups-start.txt" ]; then
    for name in $(comm -13 "$out/backups-start.txt" <(backup_names)); do
      case "$name" in configuration-*.json) asu "rm -f $data/backups/$name" && say "removed_backup=$name" ;; *) say "kept_unexpected=$name" ;; esac
    done
  fi
  sleep 1
  if [ -n "$inserted" ]; then
    local after
    after=$(asu 'magisk --sqlite "SELECT * FROM policies"' | tr -d '\r')
    if [ "$after" = "$policies_before" ]; then say "policies_match_before=yes"; else say "policies_match_before=NO [$after]"; fi
  fi
  say "check1_pm_list=[$(a shell pm list packages | grep -E 'nongfsq' | tr -d '\r' || true)]"
  say "check2_policy_row=[$(asu "magisk --sqlite \"SELECT * FROM policies WHERE uid=${uid:-0}\"" | tr '\r\n' '  ')] uid=$uid"
  say "check3_rule_sha_is_seed=$([ "$(sha_dev)" = "$seed_sha" ] && echo yes || echo NO) sha=$(sha_dev)"
  say "check3b_rule_stat=$(asu "stat -c %U:%G:%a $rules" | tr -d '\r') $(asu "ls -Z $rules" | cut -d' ' -f1 | tr -d '\r')"
  say "check4_backups_match_start=$([ "$(backup_names)" = "$(cat "$out/backups-start.txt" 2>/dev/null)" ] && echo yes || echo NO)"
  say "check5_app_script=[$(asu "ls $data/app 2>&1" | tr '\r\n' '  ')] before=$app_dir_before"
  say "check6_tmp=[$(asu 'ls -a /data/local/tmp' | grep -iE 'sirm|isola' | tr '\r\n' '  ' || true)]"
  say "check7_boot_completed=$(a shell getprop sys.boot_completed | tr -d '\r')"
  say "check8_modules=$(asu 'ls /data/adb/modules' | tr '\r\n' '  ')"
  say "check10_settings=[$(asu "cat $data/settings 2>&1" | tr '\r\n' '  ')] before=$settings_before"
  say "check11_watcher=[$(watch_cmd | tr -d '\r')]"
  say "check12_known_apps_sha=$(asu "sha256sum $data/known-apps" | cut -c1-16) new_apps_sha=$(asu "sha256sum $data/new-apps" | cut -c1-16)"
  say "check9_engine_rule_for_app=[$(asu "$isolad rules" | grep -c "pkg=$pkg" || true)]"
  say "final_rules_line=$(rules_line)"
  say "HOLD: lock held; touch $out/release to release it"
  for _ in $(seq 1 360); do [ -e "$out/release" ] && break; sleep 5; done
  say "# released $(date -u +%FT%TZ)"
  _emu_unlock
}
trap cleanup EXIT

say "# serial=$serial date=$(date -u +%FT%TZ) sdk=$(a shell getprop ro.build.version.sdk | tr -d '\r') magisk=$(asu 'magisk -v' | tr -d '\r') build=$(git -C "$here" rev-parse --short HEAD)"
say "pre_boot_completed=$(a shell getprop sys.boot_completed | tr -d '\r')"
say "pre_modules=$(asu 'ls /data/adb/modules' | tr '\r\n' '  ')"
[ "$(a shell pm list packages "$pkg" | grep -c "$pkg" || true)" = 0 ] || { say "STOP: $pkg is already installed"; exit 1; }
[ "$(sha_dev)" = "$seed_sha" ] || { say "STOP: the rule file is not the seed"; exit 1; }
case "$(asu "stat -c %U:%G:%a $rules" | tr -d '\r')" in "root:root:600") ;; *) say "STOP: rule file owner or mode is wrong"; exit 1 ;; esac
say "pre_rule_sha=$(sha_dev) pre_rule_ls=$(asu "ls -lZ $rules" | tr -d '\r')"
say "pre_rules_line=$(rules_line)"
say "pre_engine_version=$(asu "$isolad version" | head -1 | tr -d '\r')"
say "pre_engine_record=$(asu "$isolad status" | grep '^engine ' | tr -d '\r')"
app_dir_before=$(asu "[ -e $data/app ] && echo 1 || echo 0" | tr -d '\r')
say "pre_app_script_dir=$app_dir_before"
settings_before=$(asu "[ -f $data/settings ] && cat $data/settings || echo absent" | tr -d '\r')
say "pre_settings=[$settings_before]"
say "pre_watcher=[$(watch_cmd | tr -d '\r')]"
say "pre_known_apps_sha=$(asu "sha256sum $data/known-apps" | cut -c1-16) pre_new_apps_sha=$(asu "sha256sum $data/new-apps" | cut -c1-16)"
say "pre_probe_running=$([ -n "$(a shell pidof dev.isola.probe | tr -d '\r')" ] && echo yes || echo no)"
backup_names >"$out/backups-start.txt"
say "pre_backups=$(wc -l <"$out/backups-start.txt" | tr -d ' ')"
log_from=$(a shell date +%s | tr -d '\r').000

a install -r "$apk" | tee -a "$log"
a install -r -t "$test_apk" | tee -a "$log"
uid=$(a shell pm list packages -U "$pkg" | sed -n "s/^package:$pkg uid://p" | tr -d '\r')
case "$uid" in '' | *[!0-9]*) say "bad uid '$uid'; stopping"; exit 1 ;; esac
policies_before=$(asu 'magisk --sqlite "SELECT * FROM policies"' | tr -d '\r')
until_s=$(($(a shell date +%s | tr -d '\r') + 1800))
inserted=1
asu "magisk --sqlite \"INSERT INTO policies (uid,policy,until,logging,notification) VALUES($uid,2,$until_s,0,0)\""
say "granted uid=$uid until=$until_s"
a shell am start -W -n "$act" | grep -E 'TotalTime|WaitTime' | tr -d '\r' | tr '\n' ' ' | tee -a "$log" || true
echo | tee -a "$log"

say "## walk: waiting for $out/walked (up to 25 min)"
for _ in $(seq 1 300); do [ -e "$out/walked" ] && break; sleep 5; done
say "walk_backups_made=$(comm -13 "$out/backups-start.txt" <(backup_names) | wc -l | tr -d ' ')"
say "walk_rule_sha_is_seed=$([ "$(sha_dev)" = "$seed_sha" ] && echo yes || echo NO)"

say "## instrumented UI tests"
a shell am force-stop "$pkg"
runner=$test_pkg/androidx.test.runner.AndroidJUnitRunner
timing=io.github.nongfsq.isola.root.RootTimingTest
a shell am instrument -w -e notClass "$timing" "$runner" 2>&1 | tr -d '\r' | tail -25 | tee -a "$log"

say "## root timings"
a shell am instrument -w -e class "$timing" "$runner" 2>&1 | tr -d '\r' | tail -6 | tee -a "$log"
a logcat -d -T "$log_from" -s IsolaTiming 2>/dev/null | tr -d '\r' >"$out/timing.log" || true
say "timing_calls=$(grep -c ' app_us=' "$out/timing.log" || true)"
grep 'summary ' "$out/timing.log" | tee -a "$log" || true
say "# done $(date -u +%FT%TZ)"
