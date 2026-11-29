#!/usr/bin/env bash
# Host side of the writer differential test (ADR-0002 Amendment 1; tests/kwriter/diff.sh).
# Builds the harness, takes the emulator lock, pushes everything to a temp dir under
# /data/local/tmp, runs diff.sh as root, removes the temp dir and prints the exit checks.
# No APK is installed, nothing under /data/adb is written, and only $ISOLA_SERIAL is used.
#
#   ISOLA_SERIAL=emulator-5556 tests/kwriter/run-avd.sh [log file]
#
# Needs: ANDROID_HOME, adb, an AVD where `adb shell su -c` is root, and isola-engine's
# scripts/lib/emu-lock.sh (ISOLA_ENGINE, default ~/Github/isola-engine).
set -euo pipefail

SERIAL=${ISOLA_SERIAL:?set ISOLA_SERIAL, for example emulator-5556}
case "$SERIAL" in emulator-*) ;; *) echo "refusing $SERIAL: emulators only" >&2; exit 2 ;; esac
HERE=$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)
REPO=$(cd "$HERE/../.." && pwd)
ENGINE=${ISOLA_ENGINE:-$HOME/Github/isola-engine}
LOG=${1:-$HERE/build/diff-$SERIAL.log}
DEV=/data/local/tmp/na2w-kwriter
FX=$HERE/build/fixtures

A() { adb -s "$SERIAL" "$@"; }
SU() { A shell su -c "$1"; }

# ---- build (no device) --------------------------------------------------------------
"$REPO/android/gradlew" -q -p "$HERE" dexJar 2> >(grep -v -e 'Kotlin metadata' -e '^\s*at com.android.tools.r8' -e '^com.android.tools.r8' -e '^\s*at java.base' -e '^$' >&2)
rm -rf "$FX"
mkdir -p "$FX"
notes='{"packages":[{"user_id":0,"package_name":"org.example.notes","enabled":'
tail='}],"mount_dirs_templates":[]}'
printf '%s' "${notes}true${tail}" > "$FX/old.json"
printf '%s' "${notes}false${tail}" > "$FX/new.json"
printf '%s\n' "${notes}false${tail}" > "$FX/new-nl.json"
printf '%s\r\n\t \n' "${notes}false${tail}" > "$FX/new-blanks.json"
printf '{"x":"\000","packages":[],"mount_dirs_templates":[]}' > "$FX/nul.json"
: > "$FX/empty.json"
printf '[{"packages":[],"mount_dirs_templates":[]}]' > "$FX/array.json"
printf ' {"packages":[],"mount_dirs_templates":[]}' > "$FX/lead-space.json"
printf '{"packages":[],"mount_dirs_templates":[]},' > "$FX/trailing-comma.json"
printf '{"packages":[],"mount_dirs_templates":[]}\f' > "$FX/formfeed.json"
printf '{"mount_dirs_templates":[]}' > "$FX/no-packages.json"
cp "$REPO/dev/sample-configuration.json" "$FX/"
cp "$REPO/android/core/src/test/resources/rulefiles/"{pretty-2space,pretty-crlf-tabs,escapes}.json "$FX/"

# ---- device, under the lock ----------------------------------------------------------
# shellcheck source=/dev/null
source "$ENGINE/scripts/lib/emu-lock.sh"
emu_lock "$SERIAL"

mkdir -p "$(dirname "$LOG")"
{
  echo "serial: $SERIAL; boot_completed: $(A shell getprop sys.boot_completed | tr -d '\r'); host: $(date -u +%FT%TZ)"
  echo "commit: $(git -C "$REPO" rev-parse --short HEAD)$(git -C "$REPO" diff --quiet HEAD -- android tests module || echo '+dirty')"
  echo "kwriter.jar sha256: $(shasum -a 256 "$HERE/build/kwriter.jar" | cut -d' ' -f1)"
  echo "sirm.sh sha256: $(shasum -a 256 "$REPO/module/bin/sirm.sh" | cut -d' ' -f1)"
  # the rule-file paths on the real tree, before (they must not change)
  isola_before=$(SU 'ls -laZ /data/adb/storage-isolation /data/adb/storage_isolation_rule_manager 2>&1; sha256sum /data/adb/storage-isolation/* 2>&1' | tr -d '\r')

  SU "rm -rf $DEV && mkdir -p $DEV/fixtures && chmod 777 $DEV $DEV/fixtures"
  A push "$REPO/module/bin/sirm.sh" "$HERE/diff.sh" "$HERE/build/kwriter.jar" "$DEV/" > /dev/null
  A push "$FX/." "$DEV/fixtures/" > /dev/null
  SU "touch $DEV/.marker && sh $DEV/diff.sh $DEV" | tr -d '\r'

  echo "== exit checks"
  echo "changed under /data/adb during the run (find -newer, informational):"
  SU "find /data/adb -newer $DEV/.marker 2>/dev/null" | tr -d '\r' | sed 's/^/  /'
  SU "chattr -R -i $DEV 2>/dev/null; rm -rf $DEV"
  isola_after=$(SU 'ls -laZ /data/adb/storage-isolation /data/adb/storage_isolation_rule_manager 2>&1; sha256sum /data/adb/storage-isolation/* 2>&1' | tr -d '\r')
  if [ "$isola_before" = "$isola_after" ]; then echo "rule-file paths on the device: unchanged"; else echo "rule-file paths on the device: CHANGED"; fi
  echo "temp dir removed: $(SU "[ -e $DEV ] && echo no || echo yes" | tr -d '\r')"
  echo "harness processes left: $(SU 'pgrep -f DiffMainKt | wc -l' | tr -d '\r ')"
  echo "boot_completed: $(A shell getprop sys.boot_completed | tr -d '\r'); adb: $(A get-state)"
} 2>&1 | tee "$LOG"
grep -q '^RESULT pass=[0-9]* fail=0$' "$LOG"
