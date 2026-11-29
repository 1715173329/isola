#!/usr/bin/env bash
# Probe P1: install the probe APK, grant it root, time the root path, then remove every trace.
# Usage: run-probe.sh <adb serial> <hand|libsu> [cold runs, default 15; 0 = diagnose the grant step only]
#
# The whole sitting runs inside the Isola Engine's emulator lock (one bash process), so it
# never lands in the middle of an engine run. On the device it:
#   - installs, launches, force-stops and uninstalls only app.isola.probe.p1;
#   - gets root for the probe: taps Grant on the root manager's prompt, or with P1_GRANT=db
#     (the AVD, whose Magisk auto-denies app requests) inserts one allow row for the probe uid
#     into Magisk's policies table, expiring 30 min later as a backstop, and the trap deletes it
#     and shows the table equals its state before the insert (owner and engine centre approved,
#     2026-11-29);
#   - writes only the app's own files and /data/local/tmp/isola-p1, which it removes;
#   - at the end deletes the probe uid's row from Magisk's policies table and checks it is gone
#     (the one /data/adb write the engine centre allowed, for that uid only).
# It never clears logcat, reboots, or touches modules, the rule file or other apps.
# Run it on the owner's Pixel only with the owner's go (AGENTS.md, Authority).
set -euo pipefail
serial=${1:?usage: $0 <adb serial> <hand|libsu> [cold runs]}
flavor=${2:?usage: $0 <adb serial> <hand|libsu> [cold runs]}
runs=${3:-15}
pkg=app.isola.probe.p1
act=$pkg/.MainActivity
here=$(cd "$(dirname "$0")" && pwd)
apk=$here/app/build/outputs/apk/$flavor/release/app-$flavor-release.apk
[ -f "$apk" ] || { echo "build the APK first (gradle assembleRelease)" >&2; exit 1; }
mkdir -p "$here/runs"
log=$here/runs/p1-$flavor-$serial-$(date +%Y%m%d-%H%M%S).log
a() { adb -s "$serial" "$@"; }
asu() { a shell "su -c '$1'"; }
say() { echo "$*" | tee -a "$log"; }

# shellcheck source=/dev/null
. "$HOME/Github/isola-engine/scripts/lib/emu-lock.sh"
EMU_LOCK_COMMAND="isola P1 probe ($pkg, $flavor)" emu_lock "$serial" "${P1_LOCK_WAIT:-14400}"

uid=
policies_before=
inserted=
cleanup() {
  set +e
  say "## cleanup"
  [ -z "$uid" ] && uid=$(a shell pm list packages -U "$pkg" 2>/dev/null | sed -n "s/^package:$pkg uid://p" | tr -d '\r')
  a shell am force-stop "$pkg" >/dev/null 2>&1
  asu "rm -rf /data/local/tmp/isola-p1" >/dev/null 2>&1
  if [ -n "$uid" ]; then
    asu "magisk --sqlite \"DELETE FROM policies WHERE uid=$uid\"" 2>&1 | tee -a "$log"
  fi
  if [ -n "$inserted" ]; then
    local after
    after=$(asu 'magisk --sqlite "SELECT * FROM policies"' | tr -d '\r')
    say "policies_after=[$after]"
    if [ "$after" = "$policies_before" ]; then say "policies_match_before=yes"; else say "policies_match_before=NO"; fi
  fi
  a uninstall "$pkg" 2>&1 | tee -a "$log"
  sleep 1
  # The engine centre's four release checks, inside the lock, before it is released.
  say "check1_pm_list_probe=[$(a shell pm list packages | grep probe.p1 | tr -d '\r' || true)]"
  say "check2_policies=[$(asu 'magisk --sqlite "SELECT * FROM policies"' | tr '\r\n' '  ')] probe_uid=$uid"
  say "check3_tmp_sirm=[$(asu 'ls -a /data/local/tmp' | grep -iE 'sirm|isola-p1' | tr '\r\n' '  ' || true)]"
  say "check4_boot_completed=$(a shell getprop sys.boot_completed | tr -d '\r')"
  say "post_root_procs=$(a shell ps -A -o NAME | grep -c isola_p1_root || true)"
  say "post_modules=$(asu 'ls /data/adb/modules' | tr '\r\n' '  ')"
  _emu_unlock
}
trap cleanup EXIT

app_pid() { # waits up to 15 s for the probe's process
  local p
  for _ in $(seq 1 150); do
    p=$(a shell pidof "$pkg" | tr -d '\r' || true)
    [ -n "$p" ] && { echo "$p"; return 0; }
    sleep 0.1
  done
  return 1
}

wait_done() { # pid
  for _ in $(seq 1 600); do
    if a logcat -d --pid="$1" -s P1:V 2>/dev/null | grep -q 'DONE mode='; then return 0; fi
    sleep 0.1
  done
  say "timeout waiting for DONE (pid $1)"; return 1
}

launch() { # mode
  local pid
  a shell am force-stop "$pkg"
  sleep 1.5
  a shell am start -W -n "$act" --es mode "$1" | grep -E 'TotalTime|WaitTime' | tr -d '\r' | tr '\n' ' ' | tee -a "$log" || true
  echo | tee -a "$log"
  pid=$(app_pid || true)
  wait_done "$pid" || true
  a logcat -d --pid="$pid" -s P1:V | grep -E 'COLD|FIRST_CALL|RESULT|SAMPLE|ISOLAD|FAIL|DONE' | sed 's/^.* P1 *: //' | tee -a "$log" || true
}

grant() { # tap Grant on Magisk's su prompt
  for _ in $(seq 1 40); do
    local xml b
    xml=$(a exec-out uiautomator dump /dev/tty 2>/dev/null || true)
    b=$(printf '%s' "$xml" | tr '>' '\n' | grep -iE 'text="(grant|允许)"' | sed -n 's/.*bounds="\[\([0-9]*\),\([0-9]*\)\]\[\([0-9]*\),\([0-9]*\)\]".*/\1 \2 \3 \4/p' | head -1 || true)
    if [ -n "$b" ]; then
      set -- $b
      say "grant: tapping Grant at $(( ($1 + $3) / 2 )),$(( ($2 + $4) / 2 ))"
      printf '%s' "$xml" | tr '>' '\n' | grep -oE 'text="[^"]+"' | tr '\n' ' ' >>"$log" || true; echo >>"$log"
      a shell input tap $(( ($1 + $3) / 2 )) $(( ($2 + $4) / 2 ))
      return 0
    fi
    sleep 0.5
  done
  say "grant: no prompt found"; return 1
}

say "# serial=$serial date=$(date -u +%FT%TZ) sdk=$(a shell getprop ro.build.version.sdk | tr -d '\r') model=$(a shell getprop ro.product.model | tr -d '\r') magisk=$(asu 'magisk -v' | tr -d '\r')"
say "# host_loadavg=$(sysctl -n vm.loadavg)"
say "pre_boot_completed=$(a shell getprop sys.boot_completed | tr -d '\r')"
say "pre_modules=$(asu 'ls /data/adb/modules' | tr '\r\n' '  ')"
say "pre_policies=$(asu 'magisk --sqlite "SELECT uid,policy FROM policies"' | tr '\r\n' '  ')"
say "pre_old_probe_present=$(a shell pm list packages dev.isola.probe.p1 | grep -c dev.isola.probe.p1 || true)"

a install -r "$apk" | tee -a "$log"
uid=$(a shell pm list packages -U "$pkg" | sed -n "s/^package:$pkg uid://p" | tr -d '\r')
say "probe_uid=$uid"
if [ "${P1_GRANT:-ui}" = db ]; then
  case "$uid" in '' | *[!0-9]*) say "bad uid '$uid'; not granting"; exit 1 ;; esac
  policies_before=$(asu 'magisk --sqlite "SELECT * FROM policies"' | tr -d '\r')
  say "policies_before=[$policies_before]"
  until_s=$(( $(a shell date +%s | tr -d '\r') + 1800 ))
  inserted=1
  asu "magisk --sqlite \"INSERT INTO policies (uid,policy,until,logging,notification) VALUES($uid,2,$until_s,0,0)\"" 2>&1 | tee -a "$log"
  say "granted_by=db until=$until_s policies_now=[$(asu 'magisk --sqlite "SELECT * FROM policies"' | tr '\r\n' '  ')]"
fi

say "## grant run (numbers include the prompt; discarded)"
t0=$(a shell "date '+%m-%d %H:%M:%S.000'" | tr -d '\r')
a shell am start -n "$act" --es mode cold >/dev/null
if [ "$runs" = 0 ]; then
  sleep 4
  a exec-out screencap -p >"${P1_DIAG_DIR:-/tmp}/diag-$flavor-screen.png" || true
  say "diag_ui=$(a exec-out uiautomator dump /dev/tty 2>/dev/null | tr '>' '\n' | grep -oE '(text|resource-id)="[^"]+"' | tr '\n' ' ' || true)"
  say "diag_magisk_settings=$(asu 'magisk --sqlite "SELECT * FROM settings"' | tr '\r\n' '  ')"
  say "diag_logcat:"
  a logcat -d -T "$t0" | grep -iE ' P1 |magisk|su ?request|superuser|isola' | cut -c1-300 | tail -60 | tee -a "$log" || true
  exit 0
fi
[ "${P1_GRANT:-ui}" = db ] || grant
pid=$(app_pid || true)
wait_done "$pid" || true
first=$(a logcat -d --pid="$pid" -s P1:V | grep -E 'COLD|FAIL|DONE' | sed 's/^.* P1 *: //' || true)
say "$first"
case "$first" in *"COLD "*) ;; *) say "root not granted (su still rejected?); stopping as agreed"; exit 1 ;; esac

for i in $(seq 1 "$runs"); do
  say "## cold run $i"
  launch cold
done
say "## full run"
launch full
say "# host_loadavg_end=$(sysctl -n vm.loadavg)"
