#!/usr/bin/env bash
# Host side of the writer differential test (ADR-0002 Amendment 1; tests/kwriter/diff.sh).
# Builds the harness, takes the emulator lock, pushes everything to a temp dir under
# /data/local/tmp, runs diff.sh as root, removes the temp dir and prints the exit checks.
# No APK is installed, nothing under /data/adb is written, and only $ISOLA_SERIAL is used.
#
#   ISOLA_SERIAL=emulator-5556 tests/kwriter/run-avd.sh [log file]
#
# ISOLA_LOCK_WAIT: seconds to queue for the lock (default 3600). ISOLA_HOLD_FILE: after the
# exit checks, keep the lock until this host file exists (at most 30 min), so the checks
# can be sent on before another session takes the emulator.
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
# :root's release classes, :core's jar and the test-source CLI (android/root/build.gradle.kts)
JAR=$REPO/android/root/build/kwriter/kwriter.jar

A() { adb -s "$SERIAL" "$@"; }
# One root command line. adb joins its arguments into one string, so `adb shell su -c 'a; b'`
# would run only `a` as root: quote the whole line for su. $1 must not hold a single quote.
SU() { A shell "su -c '$1'"; }

# ---- build (no device) --------------------------------------------------------------
mkdir -p "$HERE/build"
# d8 prints pages of Kotlin-metadata notes on stderr: keep them in a file, show them on failure
"$REPO/android/gradlew" -q -p "$REPO/android" :root:kwriterDexJar 2> "$HERE/build/gradle.log" ||
  { tail -n 40 "$HERE/build/gradle.log" >&2; exit 1; }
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
printf '{"packages":[]}\n' > "$FX/no-templates.json"
cp "$REPO/dev/sample-configuration.json" "$FX/"
cp "$REPO/android/core/src/test/resources/rulefiles/"{pretty-2space,pretty-crlf-tabs,escapes}.json "$FX/"

# ---- device, under the lock ----------------------------------------------------------
# shellcheck source=/dev/null
source "$ENGINE/scripts/lib/emu-lock.sh"
emu_lock "$SERIAL" "${ISOLA_LOCK_WAIT:-3600}"
# Even after a failure: clear the immutable flags of the injected failures, then remove
# the temp dir; then the lock goes (emu_lock's own EXIT trap, kept here).
cleanup() { SU "chattr -R -i $DEV 2>/dev/null; rm -rf $DEV" > /dev/null 2>&1 || true; }
trap 'cleanup; _emu_unlock' EXIT

mkdir -p "$(dirname "$LOG")"
{
  set +e # a failed step must not skip the exit checks
  echo "serial: $SERIAL; boot_completed: $(A shell getprop sys.boot_completed | tr -d '\r'); host: $(date -u +%FT%TZ)"
  echo "commit: $(git -C "$REPO" rev-parse --short HEAD)$(git -C "$REPO" diff --quiet HEAD -- android tests module || echo '+dirty')"
  echo "kwriter.jar sha256: $(shasum -a 256 "$JAR" | cut -d' ' -f1)"
  echo "sirm.sh sha256: $(shasum -a 256 "$REPO/module/bin/sirm.sh" | cut -d' ' -f1)"
  # the rule-file paths on the real tree, before (they must not change)
  snapshot='ls -laZ /data/adb/storage-isolation /data/adb/storage_isolation_rule_manager 2>&1; sha256sum /data/adb/storage-isolation/* 2>&1'
  isola_before=$(SU "$snapshot" | tr -d '\r')
  echo "rule-file paths before:"
  printf '%s\n' "$isola_before" | sed 's/^/  /'

  SU "rm -rf $DEV && mkdir -p $DEV/fixtures && chmod 777 $DEV $DEV/fixtures"
  A push "$REPO/module/bin/sirm.sh" "$HERE/diff.sh" "$JAR" "$DEV/" > /dev/null
  A push "$FX/." "$DEV/fixtures/" > /dev/null
  SU "touch $DEV/.marker && sh $DEV/diff.sh $DEV" | tr -d '\r'

  echo "== exit checks"
  echo "changed under /data/adb during the run (find -newer the start marker):"
  SU "find /data/adb -newer $DEV/.marker 2>/dev/null" | tr -d '\r' | sed 's/^/  /'
  SU "chattr -R -i $DEV 2>/dev/null"
  immutable=$(SU "lsattr -R $DEV 2>/dev/null | grep -c -- \"^[-a-zA-Z]*i[-a-zA-Z]* /\"" | tr -d '\r ')
  echo "immutable entries left in the temp dir: $immutable"
  isola_after=$(SU "$snapshot" | tr -d '\r')
  stop=
  [ "$immutable" = 0 ] || stop=1
  if [ "$isola_before" = "$isola_after" ]; then
    echo "rule-file paths on the device: unchanged"
  else
    echo "rule-file paths on the device: CHANGED"
    printf '%s\n' "$isola_after" | sed 's/^/  /'
    stop=1
  fi
  if [ -n "$stop" ]; then
    echo "STOP: keeping the temp tree's results in $HERE/build/evidence"
    rm -rf "$HERE/build/evidence"
    A pull "$DEV/work" "$HERE/build/evidence" > /dev/null 2>&1 || true
  fi
  SU "rm -rf $DEV"
  echo "temp dir removed: $(SU "[ -e $DEV ] && echo no || echo yes" | tr -d '\r')"
  procs=$(SU 'pgrep -f [W]riterDiffMainKt | wc -l' | tr -d '\r ')
  echo "harness processes left: $procs"
  [ "$procs" = 0 ] || echo "STOP: harness processes left"
  echo "boot_completed: $(A shell getprop sys.boot_completed | tr -d '\r'); adb: $(A get-state)"
  echo "== exit checks end"
} 2>&1 | tee "$LOG"

if [ -n "${ISOLA_HOLD_FILE:-}" ]; then
  echo "holding the lock until $ISOLA_HOLD_FILE exists"
  for _ in $(seq 1 360); do [ -e "$ISOLA_HOLD_FILE" ] && break; sleep 5; done
fi
grep -q '^RESULT pass=[0-9]* fail=0$' "$LOG"
