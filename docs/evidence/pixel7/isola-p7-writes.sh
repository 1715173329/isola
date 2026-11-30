#!/usr/bin/env bash
# Isola's Pixel 7 write sitting on KernelSU Next (owner, 2026-11-30: "按计划执行",
# "我自己打开", "留在手机上"). Holds the shared lock, checks the preconditions, records the
# real rule file's facts (never its contents), then waits while the operator drives R1-R4
# and W0-W5 by hand. On exit it is the safety net: it puts the W0 backup back if the live
# file's facts differ, uninstalls the test APK and the fictional probe, and prints the exit
# checks. Usage: isola-p7-writes.sh <serial> <output dir outside the repo>
#
# Never: the screen lock, the guard app, the root manager's UI, a real app's rule, a
# force-stop of a real app, the serial or the rule file's contents in git.
# shellcheck disable=SC2016 # $vars inside su -c expand on the device.
set -euo pipefail
serial=${1:?usage: $0 <serial> <output dir>}
out=${2:?usage: $0 <serial> <output dir>}
pkg=io.github.nongfsq.isola
test_pkg=$pkg.test
probe=dev.isola.probe
guard=io.github.nongfsq.usbdebugguard
rules=/data/adb/storage-isolation/configuration.json
keep=/data/adb/isola-p7-sitting
isolad=/data/adb/modules/isola_engine/bin/isolad
mkdir -p "$out"
log=$out/p7w-$(date +%Y%m%d-%H%M%S).log
a() { adb -s "$serial" "$@"; }
asu() { a shell "su -c '$1'"; }
say() { echo "$*" | tee -a "$log"; }
stop() { say "STOP: $*"; exit 1; }
has_pkg() { a shell pm list packages "$1" | tr -d '\r' | grep -qx "package:$1"; }
# sha256, size, owner:group:mode, mtime and label of a file; never its contents.
facts() { asu "sha256sum $1 | cut -d\" \" -f1; stat -c \"%s %U:%G:%a %Y\" $1; ls -Z $1 | cut -d\" \" -f1" | tr -d '\r' | tr '\n' ' '; }
guard_state() { echo "pid=$(a shell pidof "$guard" | tr -d '\r') enabled=$(a shell pm list packages -e "$guard" | tr -d '\r' | grep -cx "package:$guard")"; }
grant() { asu "ksud profile get $pkg" | tr -d '\r' | grep -o '"allow_su": *[a-z]*' | head -1; }

# shellcheck source=/dev/null
. "$HOME/Github/isola-engine/scripts/lib/emu-lock.sh"
EMU_LOCK_COMMAND="isola Pixel 7 write sitting" emu_lock "$serial" "${P7_LOCK_WAIT:-3600}"

pre=
guard_before=
cleanup() {
  set +e
  say "## cleanup"
  now=$(facts "$rules")
  if [ -n "$pre" ] && [ "$now" != "$pre" ]; then
    if [ "$(facts "$keep/configuration.json" | cut -d' ' -f1)" = "${pre%% *}" ]; then
      say "cleanup: the live file differs from R1; putting the W0 backup back"
      lbl=$(echo "$pre" | awk '{print $5}')
      mode=$(echo "$pre" | awk '{print $3}' | cut -d: -f3)
      asu "cp -p $keep/configuration.json $rules.isola-restore && chown root:root $rules.isola-restore && chmod $mode $rules.isola-restore && chcon $lbl $rules.isola-restore && mv $rules.isola-restore $rules"
      asu "$isolad reload" | grep '^rules ' | cut -c1-80 | tee -a "$log"
    else
      say "cleanup: the live file differs and the W0 backup does not match R1; NOT restoring"
    fi
  fi
  for p in "$test_pkg" "$probe"; do
    has_pkg "$p" && say "uninstall_$p=$(a uninstall "$p" | tr -d '\r')"
  done
  a shell 'ls /data/local/tmp' | tr -d '\r' | grep -iE '^isola' | while read -r f; do a shell rm -f "/data/local/tmp/$f"; done
  say "check1_rule_facts_match_R1=$([ "$(facts "$rules")" = "$pre" ] && echo yes || echo NO)"
  say "check2_backup_kept=$(facts "$keep/configuration.json" | cut -d' ' -f1-3 | sed 's/^\(........\)[^ ]*/\1…/')"
  say "check3_packages=[$(a shell pm list packages | tr -d '\r' | grep -E "nongfsq\.isola|$probe" | tr '\n' ' ' || true)]"
  say "check4_guard=[$(guard_state)] before=[$guard_before]"
  say "check5_grant=$(grant)"
  say "check6_engine_rules=$(asu "$isolad status" | grep '^rules ' | grep -oE 'state=[a-z]+|total=[0-9]+|enabled=[0-9]+|active=[0-9]+' | tr '\n' ' ')"
  say "check7_probe_rules=$(asu "$isolad rules" | grep -c "pkg=$probe" || true)"
  say "check8_modules=$(asu 'ls /data/adb/modules' | tr '\r\n' '  ') update=[$(asu 'ls /data/adb/modules_update 2>/dev/null' | tr '\r\n' '  ')]"
  say "HOLD: lock held; touch $out/release to release it"
  for _ in $(seq 1 360); do [ -e "$out/release" ] && break; sleep 5; done
  say "# released $(date -u +%FT%TZ)"
  _emu_unlock
}

model=$(a shell getprop ro.product.model | tr -d '\r')
say "# date=$(date -u +%FT%TZ) model=$model sdk=$(a shell getprop ro.build.version.sdk | tr -d '\r') locale=$(a shell getprop persist.sys.locale | tr -d '\r')"
case "$model" in "Pixel 7") ;; *) stop "model is '$model', not a Pixel 7" ;; esac
has_pkg "$guard" || stop "the guard app is not installed"
guard_before=$(guard_state)
say "pre_guard=[$guard_before]"
case "$(grant)" in *true) ;; *) stop "Isola has no stored root grant" ;; esac
for p in "$test_pkg" "$probe"; do has_pkg "$p" && stop "$p is already installed"; done
pre=$(facts "$rules")
[ -n "${pre%% *}" ] || stop "cannot read the rule file's facts"
echo "$pre" >"$out/pre-facts.txt"
say "pre_rule_facts=$(echo "$pre" | cut -d' ' -f2-) sha=${pre:0:8}…"
rl=$(asu "$isolad status" | grep '^rules ' | tr -d '\r')
case "$rl" in *" state=ok "*) ;; *) stop "engine rules are not ok" ;; esac
say "pre_engine=$(asu "$isolad status" | grep -E '^(engine|host|mediastore) ' | cut -d' ' -f1-3 | tr -d '\r' | tr '\n' ' ')"
say "pre_rules=$(echo "$rl" | grep -oE 'total=[0-9]+|enabled=[0-9]+|active=[0-9]+' | tr '\n' ' ')"
say "pre_keyguard=$(a shell dumpsys window | grep -oE 'isKeyguardShowing=[a-z]+' | head -1)"
say "pre_isola=$(asu 'grep -E "^version" /data/adb/modules/storage_isolation_rule_manager/module.prop' | tr -d '\r' | tr '\n' ' ')"
trap cleanup EXIT

say "## ready: waiting for $out/done (up to 3 h)"
for _ in $(seq 1 2160); do [ -e "$out/done" ] && break; sleep 5; done
say "# operator done $(date -u +%FT%TZ)"
