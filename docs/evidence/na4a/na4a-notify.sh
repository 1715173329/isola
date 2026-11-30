#!/usr/bin/env bash
# NA4.a on emulator-5556: a new app announced through the app's receiver, the shell
# fallback when Isola may not notify, and Isolate from the notification. Unattended.
# Usage: na4a-notify.sh emulator-5556 <output dir outside the repo>
#
# Fictional data only (the AVD's seed rule file). The "new app" is the test APK. The module's
# own watcher is paused for the run, and its known-apps and new-apps files are saved and put
# back; the seed is backed up at rest and restored. The only app force-stopped is the test APK
# (by "Restart apps after a change", after Isolate).
# shellcheck disable=SC2016 # $vars inside su -c expand on the device.
set -euo pipefail
here=$(cd "$(dirname "$0")/../../.." && pwd)
serial=${1:?usage: $0 emulator-5556 <output dir>}
out=${2:?usage: $0 emulator-5556 <output dir>}
[ "$serial" = emulator-5556 ] || { echo "only emulator-5556 is allowed for Isola sittings" >&2; exit 2; }
pkg=io.github.nongfsq.isola
test_pkg=$pkg.test
rules=/data/adb/storage-isolation/configuration.json
data=/data/adb/storage_isolation_rule_manager
module=/data/adb/modules/storage_isolation_rule_manager
save=/data/adb/isola-na4a-save
sirm=/data/local/tmp/isola-na4a-sirm.sh
apk=$here/android/app/build/outputs/apk/debug/app-debug.apk
test_apk=$here/android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
for f in "$apk" "$test_apk"; do [ -f "$f" ] || { echo "build first: ./gradlew assembleDebug assembleDebugAndroidTest" >&2; exit 1; }; done
mkdir -p "$out"
log=$out/na4a-$serial-$(date +%Y%m%d-%H%M%S).log
a() { adb -s "$serial" "$@"; }
asu() { a shell "su -c '$1'"; }
say() { echo "$*" | tee -a "$log"; }
stop() { say "STOP: $*"; exit 1; }
facts() { asu "sha256sum $1 | cut -d\" \" -f1; stat -c \"%s %U:%G:%a %Y\" $1; ls -Z $1 | cut -d\" \" -f1" | tr -d '\r' | tr '\n' ' '; }
# The watcher's pid, when that process is still `sirm.sh watch`.
watcher() {
  local p
  p=$(asu "cat $data/watch.pid 2>/dev/null" | tr -d '\r')
  [ -n "$p" ] && asu "cat /proc/$p/cmdline" 2>/dev/null | tr '\0' ' ' | grep -q 'sirm.sh watch' && echo "$p"
  return 0
}
posted_by() { a shell dumpsys notification --noredact | tr -d '\r' | grep -E 'NotificationRecord' | grep -E "$2" | grep -c "pkg=$1" || true; }
ui_tap() { # ui_tap <text regex>: tap the first node whose text matches
  a shell uiautomator dump /sdcard/isola-ui.xml >/dev/null 2>&1
  a pull /sdcard/isola-ui.xml "$out/ui.xml" >/dev/null 2>&1
  a shell rm -f /sdcard/isola-ui.xml
  local xy
  xy=$(python3 -I - "$out/ui.xml" "$1" <<'PY'
import re, sys, xml.etree.ElementTree as ET
pat = re.compile(sys.argv[2])
for n in ET.parse(sys.argv[1]).iter('node'):
    if pat.fullmatch(n.get('text') or '') or pat.fullmatch(n.get('content-desc') or ''):
        x1, y1, x2, y2 = map(int, re.findall(r'\d+', n.get('bounds')))
        print((x1 + x2) // 2, (y1 + y2) // 2)
        break
PY
)
  rm -f "$out/ui.xml"
  [ -n "$xy" ] || return 1
  # shellcheck disable=SC2086 # two numbers
  a shell input tap $xy
}

# shellcheck source=/dev/null
. "$HOME/Github/isola-engine/scripts/lib/emu-lock.sh"
EMU_LOCK_COMMAND="isola NA4.a notifications" emu_lock "$serial" "${NA4A_LOCK_WAIT:-3600}"

uid=
pre=
policies_before=
app_dir_before=
watcher_paused=
cleanup() {
  set +e
  say "## cleanup"
  a shell am force-stop "$pkg" >/dev/null 2>&1
  if [ -n "$pre" ] && [ "$(facts $rules)" != "$pre" ]; then
    asu "cp -p $save/configuration.json $rules.isola-restore && chown root:root $rules.isola-restore && chmod $(echo "$pre" | awk '{print $3}' | cut -d: -f3) $rules.isola-restore && chcon $(echo "$pre" | awk '{print $5}') $rules.isola-restore && mv $rules.isola-restore $rules"
    say "rule file restored from the backup"
    asu "/data/adb/modules/isola_engine/bin/isolad reload" | grep '^rules ' | cut -c1-80 | tee -a "$log"
  fi
  [ -n "$uid" ] && asu "magisk --sqlite \"DELETE FROM policies WHERE uid=$uid\"" >/dev/null
  a uninstall "$test_pkg" >/dev/null 2>&1
  a uninstall "$pkg" >/dev/null 2>&1
  [ "$app_dir_before" = 0 ] && asu "rm -rf $data/app"
  for f in known-apps new-apps; do asu "[ -f $save/$f ] && cp -p $save/$f $data/$f"; done

  if [ -n "$watcher_paused" ]; then asu "sh $module/bin/sirm.sh watch-start" | tr -d '\r' | tee -a "$log"; fi
  asu "rm -rf $save $sirm"
  say "check_rule_file_matches_start=$([ "$(facts $rules)" = "$pre" ] && echo yes || echo NO)"
  say "check_policies_match_start=$([ "$(asu 'magisk --sqlite "SELECT * FROM policies"' | tr -d '\r')" = "$policies_before" ] && echo yes || echo NO)"
  say "check_watcher_files=$(asu "sha256sum $data/known-apps $data/new-apps" | cut -c1-12 | tr '\r\n' '  ') start=$(cat "$out/watch-files.txt")"
  say "check_watcher_running=$([ -n "$(watcher)" ] && echo yes || echo no) paused_before=${watcher_paused:-no}"
  say "check_packages=[$(a shell pm list packages | tr -d '\r' | grep -E 'nongfsq' | tr '\n' ' ' || true)]"
  say "check_tmp=[$(a shell ls /data/local/tmp | tr -d '\r' | grep -E '^isola' | tr '\n' ' ' || true)]"
  say "# released $(date -u +%FT%TZ)"
  _emu_unlock
}
trap cleanup EXIT

say "# serial=$serial date=$(date -u +%FT%TZ) sdk=$(a shell getprop ro.build.version.sdk | tr -d '\r') build=$(git -C "$here" rev-parse --short HEAD)"
for p in "$pkg" "$test_pkg"; do [ "$(a shell pm list packages "$p" | tr -d '\r' | grep -cx "package:$p")" = 0 ] || stop "$p is already installed"; done
pre=$(facts $rules)
say "pre_rule=$(echo "$pre" | cut -d' ' -f2-) sha=${pre:0:8}"
policies_before=$(asu 'magisk --sqlite "SELECT * FROM policies"' | tr -d '\r')
app_dir_before=$(asu "[ -e $data/app ] && echo 1 || echo 0" | tr -d '\r')
asu "sha256sum $data/known-apps $data/new-apps" | cut -c1-12 | tr '\r\n' '  ' >"$out/watch-files.txt"
asu "mkdir -p $save && chmod 700 $save && cp -p $rules $save/configuration.json && for f in known-apps new-apps; do [ -f $data/\$f ] && cp -p $data/\$f $save/\$f; done; true"
[ "$(facts $save/configuration.json)" = "$pre" ] || stop "the backup does not match the rule file"
say "backup_matches=yes"
w=$(watcher)
if [ -n "$w" ]; then asu "kill $w"; watcher_paused=1; say "watcher_paused=$w"; fi

a install -r "$apk" >/dev/null
uid=$(a shell pm list packages -U "$pkg" | sed -n "s/^package:$pkg uid://p" | tr -d '\r')
case "$uid" in '' | *[!0-9]*) stop "bad uid '$uid'" ;; esac
asu "magisk --sqlite \"INSERT INTO policies (uid,policy,until,logging,notification) VALUES($uid,2,$(($(a shell date +%s | tr -d '\r') + 1800)),0,0)\""
a shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS
a push "$here/module/bin/sirm.sh" "$sirm" >/dev/null
asu "rm -f $data/known-apps; sh $sirm scan-new"
say "baseline_known=$(asu "wc -l < $data/known-apps" | tr -d '\r')"

say "## 1. through the app"
a install -r -t "$test_apk" >/dev/null
t0=$(date +%s)
asu "sh $sirm scan-new"
say "scan_s=$(($(date +%s) - t0))"
say "app_posted=$(posted_by "$pkg" "$test_pkg|New app")"
say "shell_posted=$(posted_by com.android.shell "isola-new-$test_pkg")"
say "title=$(a shell dumpsys notification --noredact | tr -d '\r' | grep -A30 "pkg=$pkg" | grep -oE 'android.title=String \([^)]*\)' | head -1)"
say "actions=$(a shell dumpsys notification --noredact | tr -d '\r' | grep -A40 "pkg=$pkg" | grep -oE '\"Isolate\"|Isolate' | head -1)"

say "## 2. the shell when Isola may not notify"
a shell pm revoke "$pkg" android.permission.POST_NOTIFICATIONS
asu "grep -vxF $test_pkg $data/known-apps > $data/known-apps.tmp; mv $data/known-apps.tmp $data/known-apps; sh $sirm scan-new"
say "app_posted=$(posted_by "$pkg" "$test_pkg")"
# The receiver's own answer, which sends the watcher to the shell's notification. That one
# shows only where com.android.shell may notify (not on this AVD's Android 16: no grant).
say "receiver_answer=$(asu "am broadcast --user 0 -a $pkg.action.NEW_APP -n $pkg/.NewAppReceiver --include-stopped-packages --es package $test_pkg" | tr -d '\r' | grep -oE 'result=[0-9]+')"
say "shell_posted=$(posted_by com.android.shell "isola-new-$test_pkg")"
a shell pm grant "$pkg" android.permission.POST_NOTIFICATIONS

say "## 3. Isolate from the notification"
asu "grep -vxF $test_pkg $data/known-apps > $data/known-apps.tmp; mv $data/known-apps.tmp $data/known-apps; sh $sirm scan-new"
from=$(a shell date +%s | tr -d '\r').000
a shell cmd statusbar expand-notifications
sleep 2
ui_tap 'Isolate|ISOLATE' || stop "no Isolate action in the shade"
say "tapped=Isolate"
sleep 12
now=$(facts $rules)
say "after_isolate=$(echo "$now" | cut -d' ' -f2,3,5) sha=${now:0:8}"
say "rule_for_test_apk=$(asu "/data/adb/modules/isola_engine/bin/isolad rules" | grep "pkg=$test_pkg" | grep -oE 'enabled=[0-9]|state=[a-z]+' | tr '\n' ' ')"
say "focus=$(a shell dumpsys window | grep -oE 'mCurrentFocus=[^ ]+ [^ ]+ [^ }]+' | head -1)"
say "notification_left=$(posted_by "$pkg" "$test_pkg")"
say "force_stops=[$(a logcat -d -T "$from" 2>/dev/null | tr -d '\r' | grep -oE 'Force stopping [a-z0-9._]+' | sort | uniq -c | tr -s ' ' | tr '\n' ';')]"
say "# done $(date -u +%FT%TZ)"
