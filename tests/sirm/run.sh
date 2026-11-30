#!/usr/bin/env bash
# Host tests for sirm.sh: `loaded` and `restart` on the Storage Isolation backend,
# the write path (stage-begin, stage-append, apply, commit, restore) in write.sh,
# the engine path (pending, isolad start) in engine.sh, and new-app notifications in notify.sh.
# Runs sirm.sh under a POSIX shell (dash if installed) with stub id, pidof,
# logcat and sha256sum on PATH and SIRM_TEST_ROOT pointing at a temp dir.
# No device, no root. Fictional data only.
# Usage: tests/sirm/run.sh   (SIRM_SH=mksh tests/sirm/run.sh to pick a shell)
set -u
cd "$(dirname "$0")/../.." || exit 1
SIRM=$PWD/module/bin/sirm.sh
SH=${SIRM_SH:-$(command -v dash || echo sh)}

T=$(mktemp -d "${TMPDIR:-/tmp}/sirm-test.XXXXXX") || exit 1
trap 'rm -rf "$T"' EXIT
STUB=$T/stub
mkdir -p "$STUB/bin"

# --- stubs -------------------------------------------------------------------
cat > "$STUB/bin/id" <<'S'
#!/bin/sh
[ "$1" = -u ] && { echo 0; exit 0; }
exec /usr/bin/id "$@"
S
# pidof <name>: storage_isolation prints $STUB/server.pid. With $STUB/server.next,
# the first call prints nothing (no old server, so restart kills nothing) and later
# calls move it over server.pid (a server that came up).
cat > "$STUB/bin/pidof" <<'S'
#!/bin/sh
case "$1" in
  storage_isolation)
    if [ -f "$STUB/server.next" ]; then
      [ -f "$STUB/server.asked" ] || { : > "$STUB/server.asked"; exit 1; }
      mv "$STUB/server.next" "$STUB/server.pid"
    fi
    cat "$STUB/server.pid" 2>/dev/null ;;
  storage_isolation_daemon) echo 100 ;;
  *) exit 1 ;;
esac
S
# logcat -d: the buffer in $STUB/logcat.txt. logcat -T: $STUB/logcat.new, then stays open.
cat > "$STUB/bin/logcat" <<'S'
#!/bin/sh
case " $* " in
  *" -d "*) cat "$STUB/logcat.txt" 2>/dev/null ;;
  *" -T "*) cat "$STUB/logcat.new" 2>/dev/null; exec sleep 30 ;;
esac
S
# stat -c %a <file>, as toybox takes it on Android; BSD stat (macOS) spells it -f %Lp.
REAL_STAT=$(command -v stat)
export REAL_STAT
cat > "$STUB/bin/stat" <<'S'
if [ "$1" = -c ] && [ "$2" = %a ] && [ $# = 3 ]; then
  "$REAL_STAT" -c %a "$3" 2>/dev/null || "$REAL_STAT" -f %Lp "$3" 2>/dev/null
  exit
fi
exec "$REAL_STAT" "$@"
S
cat > "$STUB/bin/sha256sum" <<'S'
#!/bin/sh
if command -v shasum >/dev/null 2>&1; then exec shasum -a 256 "$@"; fi
exec /usr/bin/sha256sum "$@"
S
chmod +x "$STUB/bin/"*

ROOTDIR=$T/root
CFG=$ROOTDIR/data/adb/storage-isolation/configuration.json
CACHE=$ROOTDIR/data/adb/storage_isolation_rule_manager/loaded.cache

reset() {
  rm -rf "$ROOTDIR" "$STUB"/server.* "$STUB"/logcat.*
  mkdir -p "$(dirname "$CFG")"
  printf '%s' '{"packages":[{"user_id":0,"package_name":"org.example.notes","enabled":true}],"mount_dirs_templates":[]}' > "$CFG"
}

# fictional server log lines for <pid>, in logcat -v brief form
server_log() {
  printf 'I/StorageRedirect( %s): config=Configuration{fictional}\n' "$1"
  printf 'I/StorageRedirect( %s): Added package 0:org.example.notes, fictional, enabled=true\n' "$1"
  printf 'I/StorageRedirect( %s): Added package 0:org.example.camera, fictional, enabled=false\n' "$1"
}

export STUB
sirm() { SIRM_TEST_ROOT=$ROOTDIR PATH="$STUB/bin:$PATH" "$SH" "$SIRM" "$@" 2>&1; }

pass=0
fail=0
OUT=
has() { printf '%s\n' "$OUT" | grep -qxF "$1"; }
lacks() { ! printf '%s\n' "$OUT" | grep -q "$1"; }
casefail=0
check() {
  name=$1; shift
  if "$@"; then pass=$((pass + 1)); else fail=$((fail + 1)); casefail=$((casefail + 1)); printf 'FAIL: %s\n--- output:\n%s\n---\n' "$name" "$OUT"; fi
}
ok() {
  if [ "$casefail" -eq 0 ]; then printf 'ok   %s\n' "$1"; else printf 'FAIL %s\n' "$1"; fi
  casefail=0
}

# shellcheck source=tests/sirm/write.sh
. "$PWD/tests/sirm/write.sh"
# shellcheck source=tests/sirm/engine.sh
. "$PWD/tests/sirm/engine.sh"
# shellcheck source=tests/sirm/notify.sh
. "$PWD/tests/sirm/notify.sh"

# --- cases -------------------------------------------------------------------

t_logcat_present() {
  reset
  echo 4242 > "$STUB/server.pid"
  server_log 4242 > "$STUB/logcat.txt"
  OUT=$(sirm loaded)
  check "logcat: CONFIG_LOADED=1" has 'CONFIG_LOADED=1'
  check "logcat: ADDED notes" has 'ADDED=0:org.example.notes true'
  check "logcat: ADDED camera" has 'ADDED=0:org.example.camera false'
  check "logcat: source" has 'LOADED_SOURCE=logcat'
  check "logcat: cache written" test -f "$CACHE"
  check "logcat: cache keyed by pid" test "$(sed -n 1p "$CACHE")" = PID=4242
  check "logcat: cache keyed by sha" test "$(sed -n 2p "$CACHE")" = "SHA=$(shasum -a 256 "$CFG" | cut -d' ' -f1)"
  check "logcat: cache mode 600" test "$(stat -f %Lp "$CACHE" 2>/dev/null || stat -c %a "$CACHE")" = 600
  check "logcat: nothing new under storage-isolation" test "$(ls -A "$(dirname "$CFG")")" = configuration.json
  ok "logcat present writes the cache"
}

t_rotated_cache_hit() {
  t_logcat_present >/dev/null
  : > "$STUB/logcat.txt"
  OUT=$(sirm loaded)
  check "cache: CONFIG_LOADED=1" has 'CONFIG_LOADED=1'
  check "cache: ADDED notes" has 'ADDED=0:org.example.notes true'
  check "cache: source" has 'LOADED_SOURCE=cache'
  check "cache: no unknown" lacks 'CONFIG_LOADED=unknown'
  ok "logcat rotated, cache hit"
}

t_pid_changed() {
  t_logcat_present >/dev/null
  : > "$STUB/logcat.txt"
  echo 5353 > "$STUB/server.pid"
  OUT=$(sirm loaded)
  check "pid: SERVER_PID" has 'SERVER_PID=5353'
  check "pid: unknown" has 'CONFIG_LOADED=unknown'
  check "pid: source none" has 'LOADED_SOURCE=none'
  check "pid: no stale ADDED" lacks '^ADDED='
  check "pid: not 0" lacks '^CONFIG_LOADED=0'
  ok "PID changed gives unknown"
}

t_sha_changed() {
  t_logcat_present >/dev/null
  : > "$STUB/logcat.txt"
  printf '%s' '{"packages":[],"mount_dirs_templates":[]}' > "$CFG"
  OUT=$(sirm loaded)
  check "sha: unknown" has 'CONFIG_LOADED=unknown'
  check "sha: source none" has 'LOADED_SOURCE=none'
  check "sha: no stale ADDED" lacks '^ADDED='
  ok "SHA changed gives unknown"
}

t_other_pid_lines_only() {
  reset
  echo 4242 > "$STUB/server.pid"
  server_log 3131 > "$STUB/logcat.txt"
  OUT=$(sirm loaded)
  check "other pid: unknown" has 'CONFIG_LOADED=unknown'
  check "other pid: no cache" test ! -f "$CACHE"
  ok "lines from an older server only give unknown, no cache"
}

t_server_down() {
  reset
  OUT=$(sirm loaded)
  check "down: SERVER_PID empty" test "$OUT" = 'SERVER_PID='
  ok "server not running prints only SERVER_PID="
}

t_restart_writes_cache() {
  reset
  echo 6060 > "$STUB/server.next"
  server_log 6060 > "$STUB/logcat.new"
  OUT=$(sirm restart 2)
  check "restart: no old server" has 'OLD_PID='
  check "restart: NEW_PID" has 'NEW_PID=6060'
  check "restart: OK" has 'OK=1'
  check "restart: CONFIG_LOADED=1" has 'CONFIG_LOADED=1'
  check "restart: no source key" lacks 'LOADED_SOURCE'
  check "restart: cache pid" test "$(sed -n 1p "$CACHE" 2>/dev/null)" = PID=6060
  : > "$STUB/logcat.txt"
  OUT=$(sirm loaded)
  check "restart then rotated: cache" has 'LOADED_SOURCE=cache'
  check "restart then rotated: ADDED" has 'ADDED=0:org.example.notes true'
  ok "restart writes the cache that loaded reads"
}

echo "sirm.sh host tests (shell: $SH)"
t_logcat_present
t_rotated_cache_hit
t_pid_changed
t_sha_changed
t_other_pid_lines_only
t_server_down
t_restart_writes_cache
write_cases
engine_cases
notify_cases
printf '%s passed, %s failed\n' "$pass" "$fail"
[ "$fail" -eq 0 ]
