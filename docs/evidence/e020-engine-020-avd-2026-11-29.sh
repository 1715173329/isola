#!/usr/bin/env bash
# Device check for sirm.sh's engine 0.2.0 support (commit d59b683) on emulator-5556:
# `restart` brings a stopped engine back through `isolad start`, and a disable or
# remove file keeps sirm.sh on the engine while it reports pending=.
# Owner-approved scope (coordinator, 2026-11-29): emulator-5556 only; the
# isola_engine disable/remove files are created and removed; isolad is stopped
# and restarted; no other /data/adb write, no rule-file write, no reboot.
#
# sirm.sh runs from /data/local/tmp with SIRM_TEST_ROOT. In that test root the engine
# module and the rule-file dir are symlinks to the real ones, and Isola's data dir is a
# temp dir, so sirm.sh's own scratch files stay out of /data/adb.
# Usage: bash docs/evidence/e020-engine-020-avd-2026-11-29.sh   (from the repo root)
set -u
cd "$(dirname "$0")/../.." || exit 1
S=emulator-5556
T=/data/local/tmp/e020
EM=/data/adb/modules/isola_engine
# shellcheck source=/dev/null
. "$HOME/Github/isola-engine/scripts/lib/emu-lock.sh"
emu_lock "$S" 1800 || exit 75

R() { adb -s "$S" shell "su -c '$1'"; }
SIRM() { R "SIRM_TEST_ROOT=$T/root sh $T/sirm.sh $1"; }
keys() { grep -E "^($1)=" || true; }
modlist() { R "cd $EM && find . -type f | sort | while read -r f; do echo \$(stat -c %a:%U:%G \$f) \$(ls -Z \$f | cut -d\" \" -f1) \$(sha256sum \$f); done"; }
fail=0
expect() { if printf '%s\n' "$2" | grep -qxF "$3"; then echo "PASS $1"; else echo "FAIL $1 (wanted $3)"; fail=1; fi; }
lacks() { if printf '%s\n' "$2" | grep -q "$3"; then echo "FAIL $1 (found $3)"; fail=1; else echo "PASS $1"; fi; }
cleanup() {
  R "rm -f $EM/disable $EM/remove; rm -rf $T"
}
trap 'cleanup; _emu_unlock' EXIT   # keep the lock's own release

echo '== baseline'
echo "boot_completed=$(R 'getprop sys.boot_completed')"
if R "ls $EM/disable $EM/remove" 2>/dev/null | grep -q .; then echo "STOP: a disable or remove file already exists"; trap _emu_unlock EXIT; exit 1; fi
base_mod=$(modlist)
base_cfg=$(R "sha256sum /data/adb/storage-isolation/configuration.json 2>/dev/null || echo absent" | cut -d' ' -f1)
echo "isolad pid before: $(R 'pidof isolad')"
R "$EM/bin/isolad version" | head -1
R "$EM/bin/isolad status" | grep '^engine' | sed 's/started=[^ ]*//; s/reloaded=[^ ]*//'

echo '== setup'
adb -s "$S" push module/bin/sirm.sh /data/local/tmp/e020-sirm.sh >/dev/null
R "mkdir -p $T/root/data/adb/modules $T/root/data/adb/storage_isolation_rule_manager && mv /data/local/tmp/e020-sirm.sh $T/sirm.sh && ln -s $EM $T/root/data/adb/modules/isola_engine && ln -s /data/adb/storage-isolation $T/root/data/adb/storage-isolation"

echo '== 1. running, nothing pending'
o=$(SIRM status); printf '%s\n' "$o" | keys 'BACKEND|ENGINE_VERSION|ENGINE_STATE|ENGINE_PENDING'
expect "engine backend" "$o" "BACKEND=engine"
expect "pending -" "$o" "ENGINE_PENDING=-"

echo '== 2. stop isolad, then restart through isolad start'
R 'pkill -TERM -x isolad; i=0; while pidof isolad >/dev/null && [ $i -lt 50 ]; do sleep 0.1; i=$((i+1)); done'
o=$(SIRM status); printf '%s\n' "$o" | keys 'ENGINE_STATE'
expect "stopped" "$o" "ENGINE_STATE=stopped"
o=$(SIRM restart); printf '%s\n' "$o" | keys 'OLD_PID|NEW_PID|CONFIG_LOADED|OK|ERROR'
expect "restart ok" "$o" "OK=1"
o=$(SIRM status); expect "running again" "$o" "ENGINE_STATE=running"

echo '== 3. disable file: stays on the engine with pending=disable'
R "touch $EM/disable"
o=$(SIRM status); printf '%s\n' "$o" | keys 'BACKEND|ENGINE_STATE|ENGINE_PENDING'
expect "engine backend" "$o" "BACKEND=engine"
expect "pending disable" "$o" "ENGINE_PENDING=disable"
o=$(SIRM loaded); printf '%s\n' "$o" | keys 'BACKEND|CONFIG_LOADED'
expect "loaded from engine" "$o" "BACKEND=engine"

echo '== 4. disable file with the engine stopped: Storage Isolation path'
R 'pkill -TERM -x isolad; i=0; while pidof isolad >/dev/null && [ $i -lt 50 ]; do sleep 0.1; i=$((i+1)); done'
o=$(SIRM status); lacks "no engine backend" "$o" "BACKEND=engine"
R "rm -f $EM/disable"
o=$(SIRM restart); printf '%s\n' "$o" | keys 'NEW_PID|OK|ERROR'
expect "restart ok" "$o" "OK=1"

echo '== 5. remove file: pending=remove'
R "touch $EM/remove"
o=$(SIRM status); printf '%s\n' "$o" | keys 'BACKEND|ENGINE_PENDING'
expect "pending remove" "$o" "ENGINE_PENDING=remove"
R "rm -f $EM/remove"
o=$(SIRM status); expect "pending back to -" "$o" "ENGINE_PENDING=-"

echo '== cleanup and exit checks'
cleanup; trap _emu_unlock EXIT
echo "disable/remove files: $(R "ls $EM/disable $EM/remove 2>/dev/null" | wc -l | tr -d ' ')"
echo "isolad pid after: $(R 'pidof isolad')"
R "$EM/bin/isolad status" | grep '^engine' | sed 's/started=[^ ]*//; s/reloaded=[^ ]*//'
echo "sirm.sh left in /data/local/tmp: $(R 'find /data/local/tmp -maxdepth 2 -name "*sirm*"' | wc -l | tr -d ' ')"
echo "boot_completed=$(R 'getprop sys.boot_completed')"
if [ "$(modlist)" = "$base_mod" ]; then echo "PASS isola_engine module unchanged"; else echo "FAIL isola_engine module changed"; fail=1; fi
cfg=$(R "sha256sum /data/adb/storage-isolation/configuration.json 2>/dev/null || echo absent" | cut -d' ' -f1)
if [ "$cfg" = "$base_cfg" ]; then echo "PASS rule file unchanged"; else echo "FAIL rule file changed"; fail=1; fi
echo "RESULT=$([ $fail = 0 ] && echo PASS || echo FAIL)"
