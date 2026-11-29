#!/usr/bin/env bash
# NA2 round trip on the AVD: the slice's APK toggles one rule end to end, then every trace
# is removed. Usage: [NA2_SEED=1] na2-roundtrip.sh emulator-5556 <output dir outside the repo>
# Only emulator-5556 (isola_pixel8_api36_b, Magisk 31.1) is accepted; 5554 is the engine's.
#
# Run only with the control centre's OK for this exact plan (AGENTS.md, Authority). The
# whole sitting is one bash process inside the Isola Engine's emulator lock, and every adb
# call names the serial. On the device it:
#   - step 0 (NA2_SEED=1, owner-approved, kept afterwards): when there is no rule file, writes
#     the engine's fictional test/fixtures/p2-configuration.json as the rule file through
#     `sirm.sh commit none <n>` (temp file and rename), checks root:root 600 and the label,
#     and stops (STOP) unless `isolad status` shows `rules state=ok total=4 enabled=3`;
#   - installs io.github.nongfsq.isola (debug) and its test APK, and uninstalls both at the end;
#   - inserts one Magisk allow row for the app's uid (expiring after 30 min as a backstop),
#     and deletes it at the end, then shows the policies table equals its state before;
#   - through the app's UI, isolates the app itself (a new rule, appended), checks the file,
#     the backup, the SHA, owner, mode and label, and that isolad reports the rule active;
#   - flips it off and taps Undo, and checks the file is the "on" file byte for byte;
#   - restores the original file with `sirm.sh restore` from the first backup and reloads,
#     and checks the SHA equals the one before the sitting;
#   - runs the Compose UI tests (instrumentation, no root needed), then the root timing test
#     (readState and engine(rules), 50 runs each), and copies the sitting's IsolaTiming lines;
#   - removes the app's copy of sirm.sh (/data/adb/storage_isolation_rule_manager/app).
# It never boots, reboots, takes snapshots, clears logcat, or touches modules, the engine's
# probe APKs, or other apps' rules.
# The backups the sitting makes are deleted at the end by exact name (owner-approved): the
# backup dir is listed first, and only names that were not there are removed. Before the
# lock is released, it waits (up to 30 min) for <output dir>/release, so the exit checks
# reach the control centre first. Pulled rule files stay in the output dir, never in git.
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
sirm=/data/adb/modules/storage_isolation_rule_manager/bin/sirm.sh
isolad=/data/adb/modules/isola_engine/bin/isolad
apk=$here/android/app/build/outputs/apk/debug/app-debug.apk
test_apk=$here/android/app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
seed=$HOME/Github/isola-engine/test/fixtures/p2-configuration.json
seed_sha=743c3069051e6ef05c54c94e9d6505279b858d00c32d1ccd7f178f7d0efba457
[ "$(shasum -a 256 "$seed" | cut -d' ' -f1)" = "$seed_sha" ] || { echo "the seed fixture changed" >&2; exit 1; }
for f in "$apk" "$test_apk"; do [ -f "$f" ] || { echo "build first: ./gradlew assembleDebug assembleDebugAndroidTest" >&2; exit 1; }; done
mkdir -p "$out"
log=$out/na2-$serial-$(date +%Y%m%d-%H%M%S).log
a() { adb -s "$serial" "$@"; }
asu() { a shell "su -c '$1'"; }
say() { echo "$*" | tee -a "$log"; }
sha_dev() { asu "sha256sum $rules 2>/dev/null" | cut -d' ' -f1 | tr -d '\r'; }
backup_names() { asu "ls $data/backups 2>/dev/null" | tr -d '\r' | sort; }
rules_line() { asu "$isolad status" | grep '^rules ' | tr -d '\r'; }

# shellcheck source=/dev/null
. "$HOME/Github/isola-engine/scripts/lib/emu-lock.sh"
EMU_LOCK_COMMAND="isola NA2 round trip ($pkg)" emu_lock "$serial" "${NA2_LOCK_WAIT:-14400}"

uid=
backups_start=
inserted=
policies_before=
sha_before=
first_backup=
cleanup() {
  set +e
  say "## cleanup"
  a shell am force-stop "$pkg" >/dev/null 2>&1
  # The file must end as it started. If a step failed after a write, restore it here.
  if [ -n "$sha_before" ] && [ "$(sha_dev)" != "$sha_before" ] && [ -n "$first_backup" ]; then
    say "cleanup: rule file differs from before; restoring $first_backup"
    asu "sh $sirm restore $first_backup $(sha_dev)" | tee -a "$log"
    asu "sh $sirm restart" | grep -E '^(OK|ERROR|CONFIG_LOADED)=' | tee -a "$log"
  fi
  [ -z "$uid" ] && uid=$(a shell pm list packages -U "$pkg" 2>/dev/null | sed -n "s/^package:$pkg uid://p" | tr -d '\r')
  if [ -n "$uid" ] && [ -n "$inserted" ]; then asu "magisk --sqlite \"DELETE FROM policies WHERE uid=$uid\"" 2>&1 | tee -a "$log"; fi
  a uninstall "$test_pkg" >/dev/null 2>&1
  a uninstall "$pkg" 2>&1 | tee -a "$log"
  asu "rm -rf $data/app"
  # Delete exactly the backups this sitting made; names must look like sirm.sh's.
  if [ -f "$out/backups-start.txt" ]; then
    backup_names >"$out/backups-end.txt"
    local name
    for name in $(comm -13 "$out/backups-start.txt" "$out/backups-end.txt"); do
      case "$name" in configuration-*.json) asu "rm -f $data/backups/$name" && say "removed_backup=$name" ;; *) say "kept_unexpected=$name" ;; esac
    done
    say "backups_pruned_by_sirm=[$(comm -23 "$out/backups-start.txt" "$out/backups-end.txt" | tr '\n' ' ')]"
    say "backups_match_start=$([ "$(backup_names)" = "$(cat "$out/backups-start.txt")" ] && echo yes || echo NO)"
  fi
  sleep 1
  if [ -n "$inserted" ]; then
    local after
    after=$(asu 'magisk --sqlite "SELECT * FROM policies"' | tr -d '\r')
    if [ "$after" = "$policies_before" ]; then say "policies_match_before=yes"; else say "policies_match_before=NO [$after]"; fi
  fi
  # Exit checks for the control centre, inside the lock, before it is released.
  say "check1_pm_list=[$(a shell pm list packages | grep -E 'nongfsq' | tr -d '\r' || true)]"
  say "check2_policy_row=[$(asu "magisk --sqlite \"SELECT * FROM policies WHERE uid=${uid:-0}\"" | tr '\r\n' '  ')] uid=$uid"
  say "check3_rule_sha_same=$([ "$(sha_dev)" = "$sha_before" ] && echo yes || echo NO) sha=$(sha_dev)"
  say "check4_app_script=[$(asu "ls $data/app 2>&1" | tr '\r\n' '  ')]"
  say "check5_tmp=[$(asu 'ls -a /data/local/tmp' | grep -iE 'sirm|isola' | tr '\r\n' '  ' || true)]"
  say "check6_boot_completed=$(a shell getprop sys.boot_completed | tr -d '\r')"
  say "check7_modules=$(asu 'ls /data/adb/modules' | tr '\r\n' '  ')"
  say "check8_engine_rule=[$(asu "$isolad rules" | grep -c "pkg=$pkg" || true)]"
  say "final_rules_line=$(rules_line)"
  say "HOLD: lock held; touch $out/release to release it"
  for _ in $(seq 1 360); do [ -e "$out/release" ] && break; sleep 5; done
  say "# released $(date -u +%FT%TZ)"
  _emu_unlock
}
trap cleanup EXIT

dump() { a exec-out uiautomator dump /dev/tty 2>/dev/null | tr '>' '\n' || true; }
# center <attr> <value>: the centre of the first node whose attr is value, from a fresh dump
center() {
  dump | grep -F "$1=\"$2\"" | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p' |
    head -1 | awk '{ printf "%d %d", ($1 + $3) / 2, ($2 + $4) / 2 }'
}
wait_for() { # <attr> <value> <tries>
  for _ in $(seq 1 "$3"); do
    [ -n "$(center "$1" "$2")" ] && return 0
    sleep 0.5
  done
  return 1
}
wait_sha_change() { # <old sha>: waits up to 15 s for the rule file to change
  for _ in $(seq 1 75); do
    [ "$(sha_dev)" != "$1" ] && return 0
    sleep 0.2
  done
  return 1
}
pill_seen() { # watches the pill for 6 s: Applied, Not applied, or none
  for _ in $(seq 1 12); do
    local d
    d=$(dump)
    if printf '%s' "$d" | grep -q 'text="Not applied"'; then echo "Not applied"; return; fi
    if printf '%s' "$d" | grep -q 'text="Applied"'; then echo "Applied"; return; fi
    sleep 0.3
  done
  echo none
}
tap() { a shell input tap "$1" "$2"; }

say "# serial=$serial date=$(date -u +%FT%TZ) sdk=$(a shell getprop ro.build.version.sdk | tr -d '\r') magisk=$(asu 'magisk -v' | tr -d '\r')"
say "pre_boot_completed=$(a shell getprop sys.boot_completed | tr -d '\r')"
say "pre_modules=$(asu 'ls /data/adb/modules' | tr '\r\n' '  ')"
say "pre_app_installed=$(a shell pm list packages "$pkg" | grep -c "$pkg" || true)"
[ "$(a shell pm list packages "$pkg" | grep -c "$pkg" || true)" = 0 ] || { say "STOP: $pkg is already installed"; exit 1; }
say "pre_sirm_has_commit=$(asu "grep -c \"^  commit)\" $sirm" | tr -d '\r')"
pre_exists=$(asu "[ -f $rules ] && echo 1 || echo 0" | tr -d '\r')
say "pre_rule_exists=$pre_exists pre_rule_sha=$(sha_dev) pre_rules_line=$(rules_line)"
backup_names >"$out/backups-start.txt"
backups_start=$(wc -l <"$out/backups-start.txt" | tr -d ' ')
say "pre_backups=$backups_start [$(tr '\n' ' ' <"$out/backups-start.txt")]"

say "## 0. seed the fictional rule file (kept afterwards)"
if [ "$pre_exists" = 1 ] && [ "$(sha_dev)" = "$seed_sha" ]; then
  say "seed_already_present=yes"
elif [ "$pre_exists" = 1 ]; then
  say "STOP: a rule file exists and is not the seed; nothing installed"
  exit 1
elif [ "${NA2_SEED:-0}" != 1 ]; then
  say "STOP: no rule file and NA2_SEED is not 1; nothing installed"
  exit 1
else
  asu "mkdir -p /data/adb/storage-isolation"
  a shell "su -c 'sh $sirm commit none $(wc -c <"$seed" | tr -d ' ')'" <"$seed" | tr -d '\r' | tee -a "$log"
fi
say "seed_sha=$(sha_dev) seed_sha_expected=$seed_sha"
say "seed_ls=$(asu "ls -lZ $rules" | tr -d '\r')"
seed_line=
for _ in $(seq 1 30); do # the engine re-reads a changed file by itself
  seed_line=$(rules_line)
  case "$seed_line" in *" state=ok "*" total=4 enabled=3 "*) break ;; esac
  sleep 0.5
done
say "seed_rules_line=$seed_line"
case "$(asu "stat -c %U:%G:%a $rules" | tr -d '\r')" in "root:root:600") ;; *) say "STOP: seeded file owner or mode is wrong"; exit 1 ;; esac
[ "$(sha_dev)" = "$seed_sha" ] || { say "STOP: the seeded file is not the fixture"; exit 1; }
case "$seed_line" in *" state=ok "*" total=4 enabled=3 "*) ;; *) say "STOP: isolad does not show rules state=ok total=4 enabled=3"; exit 1 ;; esac
sha_before=$(sha_dev)
say "pre_rule_sha=$sha_before"
say "pre_rule_ls=$(asu "ls -lZ $rules" | tr -d '\r')"
say "pre_engine_rule_for_app=$(asu "$isolad rules" | grep -c "pkg=$pkg" || true)"
say "pre_engine_version=$(asu "$isolad version" | head -1 | tr -d '\r')"
say "pre_engine_record=$(asu "$isolad status" | grep '^engine ' | tr -d '\r')"
say "pre_engine_files=$(asu 'ls /data/adb/modules/isola_engine' | tr '\r\n' '  ')"
log_from=$(a shell date +%s | tr -d '\r').000 # logcat -T accepts seconds.millis
asu "cat $rules" >"$out/before.json"

a install -r "$apk" | tee -a "$log"
a install -r -t "$test_apk" | tee -a "$log"
uid=$(a shell pm list packages -U "$pkg" | sed -n "s/^package:$pkg uid://p" | tr -d '\r')
case "$uid" in '' | *[!0-9]*) say "bad uid '$uid'; stopping"; exit 1 ;; esac
policies_before=$(asu 'magisk --sqlite "SELECT * FROM policies"' | tr -d '\r')
until_s=$(($(a shell date +%s | tr -d '\r') + 1800))
inserted=1
asu "magisk --sqlite \"INSERT INTO policies (uid,policy,until,logging,notification) VALUES($uid,2,$until_s,0,0)\""
say "granted uid=$uid until=$until_s"

say "## A. launch and isolate the app itself"
a shell am start -W -n "$act" | grep -E 'TotalTime|WaitTime' | tr -d '\r' | tr '\n' ' ' | tee -a "$log" || true
echo | tee -a "$log"
if ! wait_for content-desc "Search apps" 40; then say "the list never showed"; exit 1; fi
for _ in $(seq 1 40); do # the live read ends the Loading pill
  d=$(dump)
  if printf '%s' "$d" | grep -q 'text="Root access needed"'; then say "S8b: root not granted; stopping"; exit 1; fi
  printf '%s' "$d" | grep -q 'content-desc="Server: Loading"\|content-desc="Engine: Loading"' || break
  sleep 0.5
done
read -r x y <<<"$(center content-desc "Search apps")"
tap "$x" "$y"
a shell input text Isola
wait_for content-desc "Isolate Isola" 20 || { say "no switch for Isola"; exit 1; }
read -r x y <<<"$(center content-desc "Isolate Isola")"
sha0=$(sha_dev)
tap "$x" "$y"
wait_sha_change "$sha0" || { say "the rule file did not change"; exit 1; }
say "A_pill=$(pill_seen)"
sleep 1
sha_on=$(sha_dev)
asu "cat $rules" >"$out/on.json"
first_backup=$(asu "ls -t $data/backups/configuration-*.json" | head -1 | tr -d '\r')
say "A_sha_on=$sha_on"
say "A_backup=$first_backup backup_is_before=$([ "$(asu "sha256sum $first_backup" | cut -d' ' -f1 | tr -d '\r')" = "$sha_before" ] && echo yes || echo NO)"
say "A_rule_ls=$(asu "ls -lZ $rules" | tr -d '\r')"
say "A_engine_rule=$(asu "$isolad rules" | grep "pkg=$pkg" | cut -c1-200 | tr -d '\r')"
# What 2.1 would have written: JSON.parse, push the rule, JSON.stringify (app.js toggleIso).
node -e '
const fs = require("fs");
const c = JSON.parse(fs.readFileSync(process.argv[1], "utf8"));
c.packages.push({ mount_dirs: { flags: 0 }, package_name: process.argv[2], enabled: true, user_id: 0 });
fs.writeFileSync(process.argv[3], JSON.stringify(c));
// The native app keeps the trailing whitespace of the file (2.1 drops it); compare that form too.
const tail = fs.readFileSync(process.argv[1], "utf8").match(/\s*$/)[0];
fs.writeFileSync(process.argv[3] + ".tail", JSON.stringify(c) + tail);
' "$out/before.json" "$pkg" "$out/on-2.1.json"
say "A_same_as_2.1_bytes=$(cmp -s "$out/on.json" "$out/on-2.1.json" && echo yes || echo NO)"
say "A_same_as_2.1_keeping_trailing_whitespace=$(cmp -s "$out/on.json" "$out/on-2.1.json.tail" && echo yes || echo NO)"
say "A_new_sha_matches_file=$([ "$(shasum -a 256 "$out/on.json" | cut -d' ' -f1)" = "$sha_on" ] && echo yes || echo NO)"

say "## B. flip it off, then Undo"
backups_a=$(backup_names | wc -l | tr -d ' ')
read -r x y <<<"$(center content-desc "Isolate Isola")"
tap "$x" "$y"
read -r ux uy <<<"$(center text "Undo")"
[ -n "${ux:-}" ] && tap "$ux" "$uy"
say "B_undo_tapped=$([ -n "${ux:-}" ] && echo yes || echo no)"
for _ in $(seq 1 50); do # the off and the Undo land as two writes, or as none when they were batched
  [ "$(sha_dev)" = "$sha_on" ] && [ "$(backup_names | wc -l | tr -d ' ')" -ge $((backups_a + 2)) ] && break
  sleep 0.3
done
sleep 2
say "B_undo_restored_on_bytes=$([ "$(sha_dev)" = "$sha_on" ] && echo yes || echo NO) sha=$(sha_dev)"
say "B_writes=$(($(backup_names | wc -l | tr -d ' ') - backups_a))"
say "B_pill=$(pill_seen)"

say "## C. restore the original file"
asu "sh $sirm restore $first_backup $(sha_dev)" | tee -a "$log"
asu "sh $sirm restart" | grep -E '^(OK|ERROR|CONFIG_LOADED|RULES_ACTIVE)=' | tee -a "$log"
say "C_rule_sha_same_as_before=$([ "$(sha_dev)" = "$sha_before" ] && echo yes || echo NO)"
say "C_rule_ls=$(asu "ls -lZ $rules" | tr -d '\r')"
say "C_engine_rule_for_app=$(asu "$isolad rules" | grep -c "pkg=$pkg" || true)"
say "C_backups_now=$(backup_names | wc -l | tr -d ' ')"

say "## D. Compose UI tests"
a shell am force-stop "$pkg"
runner=$test_pkg/androidx.test.runner.AndroidJUnitRunner
timing=io.github.nongfsq.isola.root.RootTimingTest
a shell am instrument -w -e notClass "$timing" "$runner" 2>&1 | tr -d '\r' | tail -15 | tee -a "$log"

say "## E. root timings (target: under 5 ms per read, ADR-0002 Amendment 1)"
a shell am instrument -w -e class "$timing" "$runner" 2>&1 | tr -d '\r' | tail -6 | tee -a "$log"
# Read only; logcat is never cleared. Per-call lines from A-B, then the test's summaries.
a logcat -d -T "$log_from" -s IsolaTiming 2>/dev/null | tr -d '\r' >"$out/timing.log" || true
say "E_calls=$(grep -c ' app_us=' "$out/timing.log" || true)"
grep -E ' (readState|commit|reload|engine\.[a-z]+) app_us=' "$out/timing.log" | head -30 | tee -a "$log" || true
grep 'summary ' "$out/timing.log" | tee -a "$log" || true
say "# done $(date -u +%FT%TZ)"
