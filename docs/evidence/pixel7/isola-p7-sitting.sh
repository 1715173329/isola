#!/usr/bin/env bash
# Isola's first Pixel 7 sitting: holds the shared emulator lock, checks the preconditions,
# then waits while the operator drives the plan's steps by hand (P1 probe, module install
# through APatch, app smoke, writes on the fictional file, settings), then cleans up and
# prints the exit checks. Usage: isola-p7-sitting.sh <serial> <output dir outside the repo>
#
# Standing rule (AGENTS.md, Authority): the Pixel 7 is a test device like the AVDs; the
# owner approved this plan and its two choices (root through APatch's Superuser list, the
# owner unlocks the phone). Never: the screen lock, the guard app, APatch's package_config
# (its sha is compared, its content never read), SI's own files, or the serial in git.
#
# Phases:
#   1. preconditions, each a STOP: model is a Pixel 7; SI's module is disabled; the rule
#      file's sha is the fictional seed (the content is never read); the engine is running
#      with rules ok; the guard app is installed. Records the state cleanup restores.
#   2. waits for <out>/done (up to 90 min) while the operator works.
#   3. cleanup: the rule file back to the seed if it is not (from the sitting's first backup,
#      with a temporary copy of sirm.sh); the app, test APK and P1 probe uninstalled; a
#      watcher the app started stopped; Isola's data dir removed if the sitting created it;
#      Isola's module marked for removal if the sitting installed it (the engine side's
#      restore reboot removes it); /data/local/tmp cleaned of Isola files; exit checks;
#      then waits for <out>/release before releasing the lock.
# shellcheck disable=SC2016 # $m and friends expand on the device, inside su -c.
set -euo pipefail
serial=${1:?usage: $0 <serial> <output dir>}
out=${2:?usage: $0 <serial> <output dir>}
here=$(cd "$(dirname "$0")/../../.." && pwd)
pkg=io.github.nongfsq.isola
test_pkg=$pkg.test
p1_pkg=app.isola.probe.p1
guard=io.github.nongfsq.usbdebugguard
rules=/data/adb/storage-isolation/configuration.json
data=/data/adb/storage_isolation_rule_manager
mod_id=storage_isolation_rule_manager
isolad=/data/adb/modules/isola_engine/bin/isolad
apcfg=/data/adb/ap/package_config
seed_sha=743c3069051e6ef05c54c94e9d6505279b858d00c32d1ccd7f178f7d0efba457
mkdir -p "$out"
log=$out/p7-$(date +%Y%m%d-%H%M%S).log
a() { adb -s "$serial" "$@"; }
asu() { a shell "su -c '$1'"; }
say() { echo "$*" | tee -a "$log"; }
sha_dev() { asu "sha256sum $rules 2>/dev/null" | cut -d' ' -f1 | tr -d '\r'; }
has_pkg() { a shell pm list packages "$1" | tr -d '\r' | grep -qx "package:$1"; }
guard_state() { echo "pid=$(a shell pidof "$guard" | tr -d '\r') enabled=$(a shell pm list packages -e "$guard" | tr -d '\r' | grep -cx "package:$guard")"; }
stop() { say "STOP: $*"; exit 1; }

# shellcheck source=/dev/null
. "$HOME/Github/isola-engine/scripts/lib/emu-lock.sh"
EMU_LOCK_COMMAND="isola Pixel 7 sitting" emu_lock "$serial" "${P7_LOCK_WAIT:-14400}"

data_before=
mod_before=
guard_before=
apcfg_before=
cleanup() {
  set +e
  say "## cleanup"
  if [ -n "$data_before" ] && [ "$(sha_dev)" != "$seed_sha" ]; then
    first=$(asu "ls $data/backups 2>/dev/null" | tr -d '\r' | sort | head -1)
    say "cleanup: rule file is not the seed; restoring from $first"
    a push "$here/module/bin/sirm.sh" /data/local/tmp/isola-restore-sirm.sh >/dev/null
    [ -n "$first" ] && asu "sh /data/local/tmp/isola-restore-sirm.sh restore $data/backups/$first $(sha_dev)" | tee -a "$log"
    asu "$isolad reload" | grep '^rules ' | tee -a "$log"
    a shell rm -f /data/local/tmp/isola-restore-sirm.sh
  fi
  for p in "$pkg" "$test_pkg" "$p1_pkg"; do
    a shell am force-stop "$p" >/dev/null 2>&1
    has_pkg "$p" && say "uninstall_$p=$(a uninstall "$p" | tr -d '\r')"
  done
  w=$(asu "cat $data/watch.pid 2>/dev/null" | tr -d '\r')
  if [ -n "$w" ]; then
    say "stopping the watcher the app started: $(asu "tr '\\\\0' ' ' </proc/$w/cmdline 2>/dev/null" | tr -d '\r')"
    asu "kill $w"
  fi
  if [ "$data_before" = 0 ]; then
    asu "rm -rf $data" && say "data_dir_removed=yes"
  else
    # Back to the entries it had (on 2026-11-30: only an empty backups/); the app adds app/,
    # settings, known-apps and watch.pid, and every commit adds a backup.
    asu "rm -rf $data/app; rm -f $data/settings $data/known-apps $data/new-apps $data/watch.pid"
    for name in $(asu "ls $data/backups 2>/dev/null" | tr -d '\r' | grep -vxF -f "$out/backups-start.txt" || true); do
      case "$name" in configuration-*.json) asu "rm -f $data/backups/$name" && say "removed_backup=$name" ;; esac
    done
  fi
  # A module installed this sitting was never mounted (no reboot): `apd module uninstall` only
  # flags the placeholder while the staged copy stays in modules_update, so remove both.
  if [ "$mod_before" = 0 ]; then
    asu "rm -rf /data/adb/modules_update/$mod_id /data/adb/modules/$mod_id" && say "module_removed=yes"
  fi
  a shell 'ls /data/local/tmp' | tr -d '\r' | grep -iE 'isola|sirm' | while read -r f; do a shell rm -rf "/data/local/tmp/$f"; done
  sleep 1
  say "check1_packages=[$(a shell pm list packages | tr -d '\r' | grep -E "nongfsq\.isola|$p1_pkg" || true)]"
  say "check2_rule_sha_is_seed=$([ "$(sha_dev)" = "$seed_sha" ] && echo yes || echo NO)"
  say "check3_rule_stat=$(asu "stat -c %U:%G:%a $rules" | tr -d '\r') $(asu "ls -Z $rules" | cut -d' ' -f1 | tr -d '\r')"
  say "check4_apatch_config_same=$([ "$(asu "sha256sum $apcfg" | cut -d' ' -f1 | tr -d '\r')" = "$apcfg_before" ] && echo yes || echo NO)"
  say "check5_guard=[$(guard_state)] before=[$guard_before]"
  say "check6_data_dir=$(asu "[ -e $data ] && echo present || echo absent" | tr -d '\r') before=$data_before"
  say "check7_modules=$(asu 'ls /data/adb/modules' | tr '\r\n' '  ') update=[$(asu 'ls /data/adb/modules_update 2>/dev/null' | tr '\r\n' '  ')]"
  say "check7b_isola_module_remove_flag=$(asu "[ -e /data/adb/modules/$mod_id/remove ] && echo set || echo -" | tr -d '\r')"
  say "check8_tmp=[$(a shell 'ls /data/local/tmp' | tr -d '\r' | grep -iE 'isola|sirm|probe[.]p1' | tr '\n' ' ' || true)]"
  say "check9_boot_completed=$(a shell getprop sys.boot_completed | tr -d '\r')"
  say "check10_engine_rules=$(asu "$isolad status" | grep '^rules ' | cut -c1-120 | tr -d '\r')"
  say "check11_engine_rule_for_app=[$(asu "$isolad rules" | grep -c "pkg=$pkg" || true)]"
  say "HOLD: lock held; touch $out/release to release it"
  for _ in $(seq 1 360); do [ -e "$out/release" ] && break; sleep 5; done
  say "# released $(date -u +%FT%TZ)"
  _emu_unlock
}

model=$(a shell getprop ro.product.model | tr -d '\r')
say "# date=$(date -u +%FT%TZ) model=$model sdk=$(a shell getprop ro.build.version.sdk | tr -d '\r') patch=$(a shell getprop ro.build.version.security_patch | tr -d '\r') build=$(git -C "$here" rev-parse --short HEAD)"
case "$model" in "Pixel 7") ;; *) stop "model is '$model', not a Pixel 7" ;; esac
say "pre_su_context=$(asu 'id -Z' | tr -d '\r') apatch=$(asu '/data/adb/apd -V 2>/dev/null || /data/adb/apd --version 2>/dev/null' | head -1 | tr -d '\r')"
say "pre_modules=$(asu 'ls /data/adb/modules' | tr '\r\n' '  ')"
# Rikka's module directories carry "storage-isolation" with hyphens (Isola's id uses underscores).
si_state=$(asu 'for m in /data/adb/modules/*storage-isolation*; do [ -d "$m" ] && echo "${m##*/}:$([ -e $m/disable ] && echo disabled || echo enabled)"; done' | tr '\r\n' '  ')
[ -n "${si_state// /}" ] || stop "no Storage Isolation module directory found; check the survey"
say "pre_si_modules=[$si_state]"
case "$si_state" in *enabled*) stop "Storage Isolation's module is not disabled" ;; esac
[ "$(sha_dev)" = "$seed_sha" ] || stop "the rule file is not the fictional seed (sha only was read)"
say "pre_rule_stat=$(asu "stat -c %U:%G:%a $rules" | tr -d '\r') $(asu "ls -Z $rules" | cut -d' ' -f1 | tr -d '\r')"
say "pre_engine=$(asu "$isolad version" | head -1 | tr -d '\r') isolad_sha=$(asu "sha256sum $isolad" | cut -c1-16)"
say "pre_engine_record=$(asu "$isolad status" | grep '^engine ' | tr -d '\r')"
say "pre_host=$(asu "$isolad status" | grep '^host ' | tr -d '\r')"
rl=$(asu "$isolad status" | grep '^rules ' | tr -d '\r')
say "pre_rules=$rl"
case "$rl" in *" state=ok "*) ;; *) stop "engine rules are not ok" ;; esac
has_pkg "$guard" || stop "the guard app is not installed"
guard_before=$(guard_state)
say "pre_guard=[$guard_before]"
for p in dev.isola.probe dev.isola.shared.a dev.isola.shared.b; do say "pre_probe_$p=$(has_pkg $p && echo installed || echo absent)"; done
for p in "$pkg" "$test_pkg" "$p1_pkg"; do has_pkg "$p" && stop "$p is already installed"; done
data_before=$(asu "[ -e $data ] && echo 1 || echo 0" | tr -d '\r')
mod_before=$(asu "[ -d /data/adb/modules/$mod_id ] && echo 1 || echo 0" | tr -d '\r')
apcfg_before=$(asu "sha256sum $apcfg" | cut -d' ' -f1 | tr -d '\r')
asu "ls $data/backups 2>/dev/null" | tr -d '\r' | sort >"$out/backups-start.txt"
say "pre_data_dir=$data_before pre_isola_module=$mod_before apatch_config_sha=${apcfg_before:0:16}"
say "pre_keyguard=$(a shell dumpsys window | grep -oE 'mDreamingLockscreen=[a-z]+|isKeyguardShowing=[a-z]+|mKeyguardShowing=[a-z]+' | head -2 | tr '\n' ' ')"
trap cleanup EXIT

say "## ready: waiting for $out/done (up to 90 min)"
for _ in $(seq 1 1080); do [ -e "$out/done" ] && break; sleep 5; done
say "# operator done $(date -u +%FT%TZ)"
