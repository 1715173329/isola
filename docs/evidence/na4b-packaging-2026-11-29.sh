#!/usr/bin/env bash
# NA4.b AVD sitting: install the module zip that carries isola.apk, check that the
# app got installed, take the Action-button fallback, then uninstall the module and
# the app. Runs only against emulator-5556, under the shared emulator lock, in one
# process with its cleanup. The AVD already has Isola 2.1 active: a boot-mode Magisk
# install stages the new module in modules_update/ and rewrites modules/<id>/module.prop
# and its flags, so the script snapshots modules/<id> first and restores it byte for
# byte. No reboot. The AVD has no Storage Isolation rule file; nothing reads a real one.
# Every comparison after cleanup prints a diff when it differs, and the script then
# stops: no further repair. Before it releases the lock it waits for $RELEASE_FILE
# (default: na4b.release next to $OUT_LOG) so the results can be reported first.
# Usage: docs/evidence/na4b-packaging-2026-11-29.sh dist/Isola-<version>.zip
set -uo pipefail
S=emulator-5556
ID=storage_isolation_rule_manager
PKG=io.github.nongfsq.isola
ZIP=${1:?usage: $0 <module zip>}
T=/data/local/tmp/na4b
RELEASE_FILE=${RELEASE_FILE:-${TMPDIR:-/tmp}/na4b.release}
# shellcheck source=/dev/null
. "$HOME/Github/isola-engine/scripts/lib/emu-lock.sh"
emu_lock "$S" 600 || exit 75

a() { adb -s "$S" "$@"; }
r() { a shell "su -c '$1'"; } # $1 must not contain a single quote
res() { if "$@"; then echo PASS; else echo FAIL; fi; }
app_code() { a shell "pm list packages --show-versioncode $PKG" | tr -d '\r' | sed -n "s/^package:$PKG versionCode://p"; }

echo "== 0 baseline"
echo "boot_completed: $(a shell getprop sys.boot_completed | tr -d '\r'); sdk: $(a shell getprop ro.build.version.sdk | tr -d '\r')"
echo "root: $(r 'magisk -V 2>/dev/null || ksud -V 2>/dev/null' | tr -d '\r'); shell: $(r 'readlink /system/bin/sh' | tr -d '\r')"
LIVE=/data/adb/modules/$ID
MOD=/data/adb/modules_update/$ID
DATA=/data/adb/$ID
tree() { r "cd $1 2>/dev/null || exit 0; find . -exec stat -c \"%n %a %u:%g %C\" {} + | sort; find . -type f -exec sha256sum {} + | sort" | tr -d '\r'; }
if [ -n "$(r "ls -d $MOD 2>/dev/null")" ]; then echo "abort: $MOD already staged on $S"; exit 1; fi
if [ -n "$(app_code)" ]; then echo "abort: $PKG is already installed on $S"; exit 1; fi
echo "active module: $(r "sed -n s/^version=//p $LIVE/module.prop 2>/dev/null" | tr -d '\r') ($(r "ls -A $LIVE 2>/dev/null | xargs echo" | tr -d '\r'))"
a shell "mkdir -p $T"
# Magisk rewrites module.prop and the update, disable and remove flags: keep those.
r "cp $LIVE/module.prop $T/module.prop.orig 2>/dev/null"
flags_before=$(r "cd $LIVE 2>/dev/null && ls -d update disable remove 2>/dev/null | xargs echo" | tr -d '\r')
live_before=$(tree "$LIVE")
data_before=$(tree "$DATA")
ENGINE=/data/adb/modules/isola_engine
RULES=/data/adb/storage-isolation/configuration.json
rules_sha() { r "sha256sum $RULES 2>/dev/null || echo absent" | tr -d '\r'; }
engine_before=$(tree "$ENGINE")
rules_before=$(rules_sha)
echo "rule file: $rules_before"
echo "isola_engine: $(printf '%s\n' "$engine_before" | grep -c .) lines of listing and hashes"
had_live=$(r "ls -d $LIVE 2>/dev/null" | tr -d '\r')
had_data=$(r "ls -d $DATA 2>/dev/null" | tr -d '\r')
echo "data dir before: ${had_data:-none}"

echo "== 1 module install (customize.sh installs the app)"
a push "$ZIP" "$T/isola.zip" >/dev/null
a shell "printf 'not an apk\n' > $T/bogus.apk"
r "magisk --install-module $T/isola.zip"; echo "exit=$?"
code=$(app_code)
echo "app installed by customize.sh, versionCode ${code:-none}: $(res test -n "$code")"
echo "no copy left in /data/local/tmp: $(res test -z "$(a shell "ls /data/local/tmp | grep isola-install-")")"
echo "isola.apk kept in the module: $(res test -n "$(r "ls $MOD/isola.apk 2>/dev/null")")"

echo "== 2 the app starts"
a shell "am start -W -n $PKG/.MainActivity" | tr -d '\r' | grep -E 'Status|LaunchState|TotalTime'
sleep 2
echo "process running: $(res test -n "$(a shell "pidof $PKG")")"

echo "== 3 Action fallback after the app is gone"
a shell "pm uninstall $PKG" | tr -d '\r'
r "sh $MOD/action.sh" | tr -d '\r' | sed -n '1,3p'
echo "app back after action.sh, versionCode $(app_code): $(res test -n "$(app_code)")"
echo "-- action.sh again (already current):"
r "sh $MOD/action.sh" | tr -d '\r' | sed -n '1p'

echo "== 4 install-app.sh failure under mksh (not an APK)"
r "sh $MOD/bin/install-app.sh install $T/bogus.apk"; echo "exit=$?"
echo "app untouched, versionCode $(app_code): $(res test -n "$(app_code)")"

echo "== 5 uninstall the app, unstage the module, restore modules/$ID"
a shell "pm uninstall $PKG" | tr -d '\r'
r "rm -rf $MOD"
if [ -n "$had_live" ]; then
  # cat into the existing file keeps its owner, mode and label.
  r "cat $T/module.prop.orig > $LIVE/module.prop"
  for f in update disable remove; do
    case " $flags_before " in
      *" $f "*) r "[ -e $LIVE/$f ] || touch $LIVE/$f" ;;
      *) r "rm -f $LIVE/$f" ;;
    esac
  done
else
  r "rm -rf $LIVE"
fi
[ -n "$had_data" ] || r "rm -rf $DATA"
drift=0
same() { # same <name> <before> <after>: PASS, or the diff and drift=1
  if [ "$2" = "$3" ]; then
    echo "$1: PASS"
  else
    echo "$1: DIFFERS"
    diff <(printf '%s\n' "$2") <(printf '%s\n' "$3")
    drift=1
  fi
}
echo "-- comparisons after cleanup"
same "app gone" "" "$(app_code)"
same "nothing staged" "" "$(r "ls -d $MOD 2>/dev/null" | tr -d '\r')"
same "modules/$ID as found (names, modes, owners, labels, sha256)" "$live_before" "$(tree "$LIVE")"
same "data dir as found" "$data_before" "$(tree "$DATA")"
same "modules/isola_engine as found" "$engine_before" "$(tree "$ENGINE")"
same "rule file sha256 as found" "$rules_before" "$(rules_sha)"
if [ "$drift" -eq 0 ]; then
  a shell "rm -rf $T"
  same "temp dir gone" "" "$(a shell "ls -d $T 2>/dev/null" | tr -d '\r')"
else
  echo "STOP: state differs from the baseline; no further repair. $T kept for inspection."
fi
echo "active module: $(r "sed -n s/^version=//p $LIVE/module.prop 2>/dev/null" | tr -d '\r') ($(r "ls -A $LIVE 2>/dev/null | xargs echo" | tr -d '\r'))"
echo "boot_completed: $(a shell getprop sys.boot_completed | tr -d '\r')"
echo "WAITING: lock held until $RELEASE_FILE exists (15 min at most)"
i=0
while [ ! -e "$RELEASE_FILE" ] && [ "$i" -lt 180 ]; do sleep 5; i=$((i + 1)); done
rm -f "$RELEASE_FILE"
echo "RELEASED"
exit "$drift"
