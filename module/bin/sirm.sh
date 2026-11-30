#!/system/bin/sh
# Isola - root backend for the WebUI (2.x) and the native app's RootService (3.0).
# Usage: sh sirm.sh <command> [args]
# All output is line-oriented "KEY=value" or tab-separated records so the
# callers (and humans over adb) can parse it without jq.
# Contract: docs/architecture/sirm-contract.md. Change it there first.

# Test-only: tests/sirm/run.sh points this at a temp dir. Unset on a device.
ROOT=${SIRM_TEST_ROOT:-}
SI_DIR=$ROOT/data/adb/storage-isolation
CONFIG=$SI_DIR/configuration.json
DATA_DIR=$ROOT/data/adb/storage_isolation_rule_manager
BACKUP_DIR=$DATA_DIR/backups
STAGE=$DATA_DIR/staging.json
KEEP_BACKUPS=30
SERVER=storage_isolation
MODULE_ID=storage_isolation_rule_manager
SETTINGS=$DATA_DIR/settings
KNOWN=$DATA_DIR/known-apps
NEW_APPS=$DATA_DIR/new-apps
WATCH_PID=$DATA_DIR/watch.pid
LOADED_CACHE=$DATA_DIR/loaded.cache

umask 077

die() {
  echo "ERROR=$*"
  exit 1
}

need_root() {
  [ "$(id -u)" = "0" ] || die "must run as root"
}

ensure_dirs() {
  mkdir -p "$BACKUP_DIR" || die "cannot create $BACKUP_DIR"
  chmod 700 "$DATA_DIR" "$BACKUP_DIR"
}

sha_of() {
  if [ -f "$1" ]; then
    sha256sum "$1" | cut -d' ' -f1
  else
    echo none
  fi
}

server_pid() {
  pidof "$SERVER" 2>/dev/null | cut -d' ' -f1
}

# ---- Isola Engine (isolad control API 1) ----------------------------------
# When the engine module is installed and enabled, status, restart, loaded and
# mounts come from `isolad` (spec: isola-engine docs/architecture/CONTROL-API.md)
# instead of pidof and logcat. Without it, the Storage Isolation path below is
# unchanged. The engine's output keys add BACKEND=engine and ENGINE_*/RULES_*/
# HOST_* and keep the old keys (SERVER_PID, CONFIG_LOADED, ADDED, MOUNT).

ENGINE_DIR=$ROOT/data/adb/modules/isola_engine
ISOLAD=$ENGINE_DIR/bin/isolad
ENGINE_API_OK=1

engine_installed() {
  [ -x "$ISOLAD" ] || return 1
  [ ! -e "$ENGINE_DIR/disable" ] && [ ! -e "$ENGINE_DIR/remove" ] && return 0
  # Engine 0.2.0+: a disable or remove file takes effect at the next reboot, and the
  # running engine keeps isolating until then. Stay on it while it says pending=.
  engine_pending_running
}

# 0 when engine >= 0.2.0 is running with pending=disable or pending=remove.
engine_pending_running() {
  { engine_probe && ver_ge "$EVERSION" 0.2.0; } || return 1
  p=$("$ISOLAD" status 2>/dev/null | rec_val engine pending)
  [ -n "$p" ] && [ "$p" != - ]
}

# ver_ge <a> <b>: dotted version a >= b (numeric parts; "0.2.0-rc1" counts as 0.2.0)
ver_ge() {
  awk -v a="$1" -v b="$2" 'BEGIN {
    split(a, x, "."); split(b, y, ".")
    for (i = 1; i <= 3; i++) { p = x[i] + 0; q = y[i] + 0; if (p != q) exit !(p > q) }
    exit 0 }'
}

# value of <key> in the first record of kind <kind>, from stdin
rec_val() {
  awk -v kind="$1" -v key="$2=" '
    $1 == kind { for (i = 2; i <= NF; i++) if (index($i, key) == 1) { print substr($i, length(key) + 1); exit } }'
}

# Sets EAPI and EVERSION from `isolad version`; returns 0 only for a supported api.
engine_probe() {
  v=$("$ISOLAD" version 2>/dev/null)
  EAPI=$(printf '%s\n' "$v" | rec_val isolad api)
  EVERSION=$(printf '%s\n' "$v" | rec_val isolad version)
  [ "$EAPI" = "$ENGINE_API_OK" ]
}

# isolad <args>: stdout in $EOUT, exit code in $ERC, error record decoded in $ECODE/$EMSG.
engine_call() {
  ensure_dirs
  ef=$DATA_DIR/isolad.err.$$
  EOUT=$("$ISOLAD" "$@" 2>"$ef")
  ERC=$?
  ECODE=$(rec_val error code < "$ef" 2>/dev/null)
  EMSG=$(rec_val error message < "$ef" 2>/dev/null | pct_ascii)
  rm -f "$ef"
  # a reply that does not end with `end` is not a reply
  if [ "$ERC" = 0 ] && [ "$(printf '%s\n' "$EOUT" | tail -n 1)" != end ]; then
    ERC=4
    ECODE=truncated
  fi
}

# Decode %XX for printable ASCII other than % itself; anything else stays encoded.
pct_ascii() {
  awk '
    function hex(c) { return index("0123456789ABCDEF", c) - 1 }
    {
      s = $0; out = ""
      while (match(s, /%[0-9A-F][0-9A-F]/)) {
        n = hex(substr(s, RSTART + 1, 1)) * 16 + hex(substr(s, RSTART + 2, 1))
        out = out substr(s, 1, RSTART - 1) ((n >= 32 && n < 127 && n != 37) ? sprintf("%c", n) : substr(s, RSTART, 3))
        s = substr(s, RSTART + 3)
      }
      print out s
    }'
}

# KEY=value lines for the isolad/engine/rules/packages/host records on stdin.
engine_summary() {
  awk '
    function v(k,   i) { for (i = 2; i <= NF; i++) if (index($i, k "=") == 1) return substr($i, length(k) + 2); return "" }
    $1 == "engine" { print "SERVER_PID=" v("pid"); if (v("pending") != "") print "ENGINE_PENDING=" v("pending") }
    $1 == "rules" {
      print "RULES_STATE=" v("state"); print "RULES_TOTAL=" v("total"); print "RULES_ENABLED=" v("enabled")
      print "RULES_ACTIVE=" v("active"); print "RULES_WATCHING=" v("watching")
      if (v("error") != "-") print "RULES_ERROR=" v("error")
    }
    $1 == "host" { print "HOST_ROOT=" v("root"); print "HOST_ZYGISK=" v("zygisk"); print "HOST_DENYLIST=" v("denylist") }'
}

# What the engine loaded, from `isolad rules` or `reload` output on stdin:
#   CONFIG_LOADED=1|0           rules state=ok
#   RULE=<user>:<pkg> <enabled 1|0> <state> <reason>   every rule record, in file order
#   ADDED=<user>:<pkg> true     rule records with state=active
#   OBSERVER=<user>:<pkg> <source>  observer records with state=watching
#   SERVER_ERROR=<text>         rules error and warning records
engine_report() {
  awk '
    function v(k,   i) { for (i = 2; i <= NF; i++) if (index($i, k "=") == 1) return substr($i, length(k) + 2); return "" }
    $1 == "rules" { print "CONFIG_LOADED=" (v("state") == "ok" ? 1 : 0) }
    $1 == "rule" {
      k = v("user") ":" v("pkg")
      print "RULE=" k " " v("enabled") " " v("state") " " v("reason")
      if (v("state") == "active") print "ADDED=" k " true"
    }
    $1 == "observer" && v("state") == "watching" { print "OBSERVER=" v("user") ":" v("pkg") " " v("source") }
    $1 == "warning" { print "SERVER_ERROR=" v("message") }' | pct_ascii
}

# One ERROR line for a failed isolad call.
engine_die() {
  case "$ERC" in
    3) die "Isola Engine is not running" ;;
    6) die "Isola Engine refused to start: ${EMSG:-Storage Isolation is active}" ;;
    7) die "Isola Engine needs root" ;;
    *) die "Isola Engine: ${ECODE:-exit $ERC}${EMSG:+: $EMSG}" ;;
  esac
}

engine_status() {
  echo "BACKEND=engine"
  if ! engine_probe; then
    echo "ENGINE_STATE=unsupported"
    echo "ENGINE_API=$EAPI"
    echo "ENGINE_VERSION=$EVERSION"
    echo "SERVER_PID="
    return 0
  fi
  echo "ENGINE_API=$EAPI"
  echo "ENGINE_VERSION=$EVERSION"
  engine_call status
  case "$ERC" in
    0)
      # the record's own state: running, or (engine P8) standby while Storage Isolation runs
      st=$(printf '%s\n' "$EOUT" | rec_val engine state)
      case "$st" in
        standby)
          echo "ENGINE_STATE=standby"
          echo "ENGINE_REASON=$(printf '%s\n' "$EOUT" | rec_val engine reason)"
          echo "ENGINE_DETAIL=$(printf '%s\n' "$EOUT" | rec_val engine detail | pct_ascii)"
          ;;
        *) echo "ENGINE_STATE=running" ;;
      esac
      printf '%s\n' "$EOUT" | engine_summary | pct_ascii
      ;;
    3) echo "ENGINE_STATE=stopped"; echo "SERVER_PID=" ;;
    6) echo "ENGINE_STATE=refused"; echo "ENGINE_DETAIL=$EMSG"; echo "SERVER_PID=" ;;
    *) echo "ENGINE_STATE=error"; echo "ENGINE_DETAIL=${ECODE:-exit $ERC}${EMSG:+: $EMSG}"; echo "SERVER_PID=" ;;
  esac
}

# restart under the engine: start isolad if it is not running, then reload.
engine_restart() {
  echo "BACKEND=engine"
  engine_probe || die "Isola Engine API ${EAPI:-?} is not supported by this Isola"
  engine_call status
  old=
  [ "$ERC" = 0 ] && old=$(printf '%s\n' "$EOUT" | rec_val engine pid)
  echo "OLD_PID=$old"
  if [ "$ERC" = 3 ] && ver_ge "$EVERSION" 0.2.0; then
    # 0.2.0+: `isolad start` brings the daemon up and waits up to 5 s for it
    # (exit 0 running, 3 not running, 6 refused, 7 not root)
    engine_call start
  elif [ "$ERC" = 3 ]; then
    # 0.1.0: the same start as its service.sh
    setsid "$ISOLAD" daemon </dev/null >/dev/null 2>&1 &
    i=0
    while [ $i -lt 50 ]; do
      sleep 0.2
      engine_call status
      [ "$ERC" = 3 ] || break
      i=$((i + 1))
    done
  fi
  [ "$ERC" = 0 ] || engine_die
  engine_call reload
  [ "$ERC" = 0 ] || engine_die
  echo "NEW_PID=$(printf '%s\n' "$EOUT" | rec_val engine pid)"
  printf '%s\n' "$EOUT" | engine_summary | pct_ascii | grep -v '^SERVER_PID='
  printf '%s\n' "$EOUT" | engine_report
  echo "OK=1"
}

engine_loaded() {
  echo "BACKEND=engine"
  if ! engine_probe; then echo "SERVER_PID="; return 0; fi
  engine_call rules
  if [ "$ERC" != 0 ]; then echo "SERVER_PID="; return 0; fi
  printf '%s\n' "$EOUT" | engine_summary | pct_ascii
  printf '%s\n' "$EOUT" | engine_report
}

# MOUNT=<pkg> <pid> <root> <state> from the primary=1 records (the view apps use).
# Falls back to reading mountinfo directly when isolad cannot answer.
engine_mounts() {
  pk=
  for p in "$@"; do
    if valid_pkg "$p"; then pk="$pk $p"; else echo "SKIP=$p"; fi
  done
  [ -n "$pk" ] || return 0
  # shellcheck disable=SC2086  # package names are validated, split on purpose
  if engine_probe && { engine_call mounts $pk; [ "$ERC" = 0 ]; }; then
    printf '%s\n' "$EOUT" | awk '
      function v(k,   i) { for (i = 2; i <= NF; i++) if (index($i, k "=") == 1) return substr($i, length(k) + 2); return "" }
      $1 == "mount" && v("primary") == "1" && v("pid") != "-" { print "MOUNT=" v("pkg") " " v("pid") " " v("root") " " v("state") }'
    return 0
  fi
  # shellcheck disable=SC2086
  proc_mounts $pk
}

cmd_status() {
  if engine_installed; then
    echo "CONFIG_EXISTS=$([ -f "$CONFIG" ] && echo 1 || echo 0)"
    echo "CONFIG_SHA=$(sha_of "$CONFIG")"
    engine_status
    # Rikka's own server next to the engine: both apply rules at app start (WebUI and app warn)
    echo "SI_SERVER_PID=$(server_pid)"
    echo "SDK=$(getprop ro.build.version.sdk)"
    echo "NOTIFY=$(setting notify 1)"
    echo "WATCH_PID=$(watch_pid)"
    return 0
  fi
  echo "CONFIG_EXISTS=$([ -f "$CONFIG" ] && echo 1 || echo 0)"
  echo "CONFIG_SHA=$(sha_of "$CONFIG")"
  echo "SERVER_PID=$(server_pid)"
  echo "SERVER_VERSION=$(cat "$SI_DIR/.server_version" 2>/dev/null)"
  echo "DAEMON_PID=$(pidof storage_isolation_daemon 2>/dev/null)"
  echo "SDK=$(getprop ro.build.version.sdk)"
  zm=/data/adb/modules/zygisk-storage-isolation
  echo "ZYGISK_MODULE=$([ -d $zm ] && [ ! -e $zm/disable ] && [ ! -e $zm/remove ] && echo 1 || echo 0)"
  echo "ZYGISK_VERSION=$(sed -n 's/^version=//p' $zm/module.prop 2>/dev/null)"
  echo "NOTIFY=$(setting notify 1)"
  echo "WATCH_PID=$(watch_pid)"
}

# First line: SHA=<sha256>, then the raw file.
cmd_read() {
  [ -f "$CONFIG" ] || die "$CONFIG not found"
  echo "SHA=$(sha_of "$CONFIG")"
  cat "$CONFIG"
}

# One record per package for user 0, tab-separated:
# <user|system> <package> <uid> <sharedUserId or -> <targetSdk> <perms or -> <firstInstall> <lastUpdate>
# perms letters: R read storage, W write storage, M any READ_MEDIA_* (granted for user 0),
# A All files access (MANAGE_EXTERNAL_STORAGE appop allowed).
cmd_apps() {
  ensure_dirs
  t=$DATA_DIR/apps
  dumpsys package packages > "$t.dump" 2>/dev/null
  pm list packages -3 -U --user 0 2>/dev/null | sed 's/^/user /' > "$t.list"
  pm list packages -s -U --user 0 2>/dev/null | sed 's/^/system /' >> "$t.list"
  appops query-op --user 0 MANAGE_EXTERNAL_STORAGE allow 2>/dev/null | sed 's/^/ALLFILES /' >> "$t.dump"
  awk -F'\t' '
    FNR == NR {
      if ($0 ~ /^ALLFILES /) { v = substr($0, 10); pm[v] = pm[v] "A"; next }
      if ($0 ~ /^  Package \[/) {
        p = $0; sub(/^  Package \[/, "", p); sub(/\].*/, "", p)
        if (p in seen) { p = ""; next }
        seen[p] = 1; u0 = 0; next
      }
      if (p == "") next
      if ($0 ~ /^    sharedUser=SharedUserSetting\{/) {
        s = $0; sub(/.*SharedUserSetting\{[^ ]* /, "", s); sub(/\/[0-9]+\}.*/, "", s); sh[p] = s; next
      }
      if ($0 ~ /^    versionCode=.*targetSdk=/) { v = $0; sub(/.*targetSdk=/, "", v); sub(/ .*/, "", v); ts[p] = v; next }
      if ($0 ~ /^    lastUpdateTime=/) { v = $0; sub(/.*lastUpdateTime=/, "", v); lu[p] = v; next }
      if ($0 ~ /^    User [0-9]+:/) { u0 = ($0 ~ /^    User 0:/); next }
      if (u0 && $0 ~ /^      firstInstallTime=/) { v = $0; sub(/.*firstInstallTime=/, "", v); fi[p] = v; next }
      if (u0 && $0 ~ /^        android\.permission\.[A-Z_]+: granted=true/) {
        n = $0; sub(/^ *android\.permission\./, "", n); sub(/:.*/, "", n)
        c = ""
        if (n == "READ_EXTERNAL_STORAGE") c = "R"
        else if (n == "WRITE_EXTERNAL_STORAGE") c = "W"
        else if (n ~ /^READ_MEDIA_(IMAGES|VIDEO|AUDIO|VISUAL_USER_SELECTED)$/) c = "M"
        if (c != "" && index(pm[p], c) == 0) pm[p] = pm[p] c
      }
      next
    }
    {
      kind = $0; sub(/ .*/, "", kind)
      pkg = $0; sub(/^[a-z]+ package:/, "", pkg); sub(/ .*/, "", pkg)
      uid = $0; sub(/.*uid:/, "", uid); sub(/,.*/, "", uid)
      if (pkg == "") next
      printf "%s\t%s\t%s\t%s\t%s\t%s\t%s\t%s\n", kind, pkg, uid, (pkg in sh) ? sh[pkg] : "-", \
        (pkg in ts) ? ts[pkg] : "0", (pkg in pm) ? pm[pkg] : "-", (pkg in fi) ? fi[pkg] : "-", (pkg in lu) ? lu[pkg] : "-"
    }' "$t.dump" "$t.list"
  rm -f "$t.dump" "$t.list"
}

# appinfo <pkg>... : All-files access (appop) per package.
cmd_appinfo() {
  for p in "$@"; do
    valid_pkg "$p" || { echo "SKIP=$p"; continue; }
    m=$(appops get "$p" MANAGE_EXTERNAL_STORAGE 2>/dev/null | sed -n 's/^MANAGE_EXTERNAL_STORAGE: \([a-z]*\).*/\1/p' | head -n 1)
    echo "MANAGE=$p ${m:-default}"
  done
}

# dirs <relative path> [depth 1|2] : folders under internal storage (/data/media/0).
# One record per folder: <relative path>\t<has subfolders 0|1>. Hidden folders are skipped.
cmd_dirs() {
  rel=$1
  depth=${2:-1}
  case "$depth" in 1|2) ;; *) die "invalid depth" ;; esac
  case "/$rel/" in
    *//*|*/../*|*/./*) [ -z "$rel" ] || die "invalid path" ;;
  esac
  case "$rel" in
    /*) die "invalid path" ;;
  esac
  base=/data/media/0
  [ -n "$rel" ] && base=$base/$rel
  [ -d "$base" ] || { echo "MISSING=1"; return 0; }
  find "$base" -mindepth 1 -maxdepth $((depth + 1)) -type d 2>/dev/null | awk -v b="$base/" -v d="$depth" '
    {
      r = substr($0, length(b) + 1)
      n = split(r, parts, "/")
      for (i = 1; i <= n; i++) if (substr(parts[i], 1, 1) == ".") next
      if (n <= d) keep[r] = 1
      if (n >= 2) { par = r; sub(/\/[^\/]*$/, "", par); kids[par] = 1 }
    }
    END { for (r in keep) print r "\t" ((r in kids) ? 1 : 0) }' | sort
}

valid_pkg() {
  case "$1" in
    ''|*[!A-Za-z0-9._]*) return 1 ;;
  esac
  return 0
}

cmd_stage_begin() {
  ensure_dirs
  : > "$STAGE" || die "cannot write $STAGE"
  echo "OK=1"
}

# Append one base64 chunk (A-Z a-z 0-9 + / = only) to the staging file.
cmd_stage_append() {
  case "$1" in
    *[!A-Za-z0-9+/=]*) die "invalid base64 chunk" ;;
  esac
  printf '%s' "$1" >> "$STAGE.b64" || die "cannot append chunk"
  echo "OK=1"
}

timestamp() {
  date +%Y%m%d-%H%M%S
}

backup_current() {
  ensure_dirs
  [ -f "$CONFIG" ] || return 0
  b=$BACKUP_DIR/configuration-$(timestamp).json
  n=1
  while [ -e "$b" ]; do
    b=$BACKUP_DIR/configuration-$(timestamp)-$n.json
    n=$((n + 1))
  done
  cp -p "$CONFIG" "$b" || die "backup failed"
  chmod 600 "$b"
  echo "BACKUP=$b"
  # prune: keep the newest $KEEP_BACKUPS
  ls -1t "$BACKUP_DIR"/configuration-*.json 2>/dev/null | tail -n +$((KEEP_BACKUPS + 1)) | while read -r old; do
    rm -f "$old"
  done
}

# install_file <source> : atomically replace $CONFIG with <source>
install_file() {
  src=$1
  ctx=$(ls -Z "$CONFIG" 2>/dev/null | cut -d' ' -f1)
  [ -n "$ctx" ] && [ "$ctx" != "?" ] || ctx=u:object_r:adb_data_file:s0
  # Keep the file's permission bits (Storage Isolation creates it 666); 600 for a new file.
  perm=$(stat -c %a "$CONFIG" 2>/dev/null)
  case "$perm" in [0-7][0-7][0-7]) ;; *) perm=600 ;; esac
  tmp=$SI_DIR/.configuration.json.sirm-tmp
  cp "$src" "$tmp" || { rm -f "$tmp"; die "cannot write $tmp"; }
  chown 0:0 "$tmp"
  chmod "$perm" "$tmp"
  chcon "$ctx" "$tmp" 2>/dev/null
  sync
  mv -f "$tmp" "$CONFIG" || { rm -f "$tmp"; die "rename failed"; }
  sync
  echo "NEW_SHA=$(sha_of "$CONFIG")"
}

check_json_shape() {
  f=$1
  [ -s "$f" ] || die "staged file is empty"
  first=$(head -c 1 "$f")
  # last byte that is not whitespace, so a final newline is accepted (the file is installed as staged)
  last=$(tr -d ' \t\r\n' < "$f" | tail -c 1)
  [ "$first" = "{" ] && [ "$last" = "}" ] || die "staged file is not a JSON object"
  grep -q '"packages"' "$f" || die "staged file has no packages field"
  grep -q '"mount_dirs_templates"' "$f" || die "staged file has no mount_dirs_templates field"
}

# install_checked <file> <expected_current_sha> <expected_byte_count>
# The write path shared by apply and commit: size, shape, SHA conflict check,
# backup, then install_file. Nothing is written before the SHA check passes.
install_checked() {
  len=$(wc -c < "$1" | tr -d ' ')
  [ "$len" = "$3" ] || die "size mismatch: got $len, expected $3"
  check_json_shape "$1"
  current=$(sha_of "$CONFIG")
  if [ "$2" != "$current" ]; then
    echo "CONFLICT=1"
    die "configuration.json changed on disk since it was loaded (expected $2, found $current); reload first"
  fi
  backup_current
  install_file "$1"
}

# apply <expected_current_sha> <expected_byte_count>
cmd_apply() {
  [ -f "$STAGE.b64" ] || die "nothing staged"
  base64 -d "$STAGE.b64" > "$STAGE" 2>/dev/null || die "base64 decode failed"
  rm -f "$STAGE.b64"
  install_checked "$STAGE" "$1" "$2"
  rm -f "$STAGE"
  echo "OK=1"
}

# commit <expected_current_sha> <expected_byte_count> < new file
# stage-begin, stage-append and apply in one call, for the native app. The new
# file comes raw on stdin; the caller closes stdin after the last byte. It is
# staged in a per-process file, so a WebUI stage in progress is not touched.
cmd_commit() {
  [ -n "$1" ] || die "usage: commit <expected_sha> <byte_count> < file"
  case "$2" in ''|*[!0-9]*) die "usage: commit <expected_sha> <byte_count> < file" ;; esac
  ensure_dirs
  cstage=$DATA_DIR/commit.$$.json
  trap 'rm -f "$cstage"' EXIT
  cat > "$cstage" || die "cannot write $cstage"
  install_checked "$cstage" "$1" "$2"
  rm -f "$cstage"
  echo "OK=1"
}

# restart [expected_rule_count]
# Kills the server (the daemon respawns it) and reports every
# "Added package" line the new server logs.
cmd_restart() {
  if engine_installed; then engine_restart; return; fi
  expected=${1:-0}
  ensure_dirs
  log=$DATA_DIR/restart.log
  : > "$log"
  old=$(server_pid)
  logcat -v brief -T 1 'StorageRedirect:V' '*:S' > "$log" 2>/dev/null &
  lp=$!
  sleep 0.3
  echo "OLD_PID=$old"
  if [ -z "$(pidof storage_isolation_daemon 2>/dev/null)" ]; then
    kill $lp 2>/dev/null
    die "the Storage Isolation daemon is not running; reboot to start it"
  fi
  if [ -n "$old" ]; then
    kill "$old"
  fi
  new=
  i=0
  while [ $i -lt 75 ]; do
    new=$(server_pid)
    [ -n "$new" ] && [ "$new" != "$old" ] && break
    new=
    sleep 0.2
    i=$((i + 1))
  done
  echo "NEW_PID=$new"
  if [ -z "$new" ]; then
    kill $lp 2>/dev/null
    die "server did not come back within 15 s (is storage_isolation_daemon running?)"
  fi
  # Wait for the config line, then for the Added count to reach the
  # expected value or stop growing.
  i=0
  last=-1
  stable=0
  while [ $i -lt 100 ]; do
    if grep -qE "\( *$new\): config=Configuration" "$log" 2>/dev/null; then
      count=$(grep -cE "\( *$new\): Added package " "$log" 2>/dev/null)
      [ "$count" -ge "$expected" ] && [ "$count" -gt 0 ] && break
      if [ "$count" = "$last" ]; then
        stable=$((stable + 1))
        [ $stable -ge 10 ] && break
      else
        stable=0
      fi
      last=$count
    fi
    sleep 0.2
    i=$((i + 1))
  done
  sleep 0.3
  kill $lp 2>/dev/null
  rep=$DATA_DIR/restart.rep
  report_server_log "$log" "$new" > "$rep"
  cat "$rep"
  grep -qx 'CONFIG_LOADED=1' "$rep" && save_loaded "$rep" "$new"
  rm -f "$log" "$rep"
  echo "OK=1"
}

# report_server_log <log file> <server pid>: what that server loaded.
report_server_log() {
  grep -qE "\( *$2\): config=Configuration" "$1" && echo "CONFIG_LOADED=1" || echo "CONFIG_LOADED=0"
  grep -E "\( *$2\): Added package " "$1" | sed -nE 's/.*Added package ([0-9]+:[^,]+),.*enabled=(true|false).*/ADDED=\1 \2/p'
  grep -E "\( *$2\): observer .* for package .* added" "$1" | sed -nE 's/.*: observer (.*) for package ([^ ]+) \(([0-9]+)\) added.*/OBSERVER=\3:\2 \1/p'
  grep -E "^E/[^(]*\( *$2\): " "$1" | grep -vE 'DenyList|magisk|SQLite|:[[:space:]]+at |Caused by|[.][.][.] [0-9]+ more' | head -5 | sed 's/^/SERVER_ERROR=/'
}

# The last report that had the server's config line, keyed by server PID and
# rule file SHA, so `loaded` still answers after logcat rotates:
#   PID=<pid>  SHA=<sha256>  then the report_server_log lines.
# save_loaded <report file> <pid>
save_loaded() {
  { echo "PID=$2"; echo "SHA=$(sha_of "$CONFIG")"; cat "$1"; } > "$LOADED_CACHE.tmp" &&
    mv -f "$LOADED_CACHE.tmp" "$LOADED_CACHE"
}

# cached_loaded <pid>: print the cached report if it is for this PID and the current file.
cached_loaded() {
  [ -f "$LOADED_CACHE" ] || return 1
  [ "$(sed -n 1p "$LOADED_CACHE")" = "PID=$1" ] || return 1
  [ "$(sed -n 2p "$LOADED_CACHE")" = "SHA=$(sha_of "$CONFIG")" ] || return 1
  tail -n +3 "$LOADED_CACHE"
}

# loaded: what the running server loaded. From the logcat buffer when it still
# has the server's config line, else from the cache, else CONFIG_LOADED=unknown.
# LOADED_SOURCE=logcat|cache|none says which.
cmd_loaded() {
  if engine_installed; then engine_loaded; return; fi
  ensure_dirs
  pid=$(server_pid)
  echo "SERVER_PID=$pid"
  [ -n "$pid" ] || return 0
  log=$DATA_DIR/loaded.log
  rep=$DATA_DIR/loaded.rep
  logcat -d -v brief 'StorageRedirect:V' '*:S' > "$log" 2>/dev/null
  report_server_log "$log" "$pid" > "$rep"
  rm -f "$log"
  if grep -qx 'CONFIG_LOADED=1' "$rep"; then
    cat "$rep"
    echo "LOADED_SOURCE=logcat"
    save_loaded "$rep" "$pid"
  elif cached_loaded "$pid"; then
    echo "LOADED_SOURCE=cache"
  else
    echo "CONFIG_LOADED=unknown"
    grep '^SERVER_ERROR=' "$rep"
    echo "LOADED_SOURCE=none"
  fi
  rm -f "$rep"
}

# force-stop <pkg>... (user 0) so the next launch picks up the new mounts
cmd_force_stop() {
  for p in "$@"; do
    valid_pkg "$p" || { echo "SKIP=$p"; continue; }
    am force-stop --user 0 "$p" && echo "STOPPED=$p"
  done
}

# mounts <pkg>... : how /storage/emulated/0 is mounted in each running process.
# MOUNT=<pkg> <pid> <mount source or ->
cmd_mounts() {
  if engine_installed; then engine_mounts "$@"; return; fi
  proc_mounts "$@"
}

proc_mounts() {
  for p in "$@"; do
    valid_pkg "$p" || { echo "SKIP=$p"; continue; }
    for pid in $(pidof "$p" 2>/dev/null); do
      src=$(awk '$5 == "/storage/emulated/0" { print $4; exit }' "/proc/$pid/mountinfo" 2>/dev/null)
      echo "MOUNT=$p $pid ${src:--}"
    done
  done
}

# backups: <file>\t<bytes>\t<mtime epoch>
cmd_backups() {
  ensure_dirs
  ls -1t "$BACKUP_DIR"/configuration-*.json 2>/dev/null | while read -r f; do
    printf '%s\t%s\t%s\n' "$f" "$(wc -c < "$f" | tr -d ' ')" "$(stat -c %Y "$f")"
  done
}

# show-backup <file>
cmd_show_backup() {
  f=$1
  case "$f" in
    "$BACKUP_DIR"/configuration-*.json) ;;
    *) die "not a backup file" ;;
  esac
  case "$f" in *..*) die "invalid path" ;; esac
  [ -f "$f" ] || die "no such backup"
  cat "$f"
}

# restore <file> <expected_current_sha>
cmd_restore() {
  f=$1
  case "$f" in
    "$BACKUP_DIR"/configuration-*.json) ;;
    *) die "not a backup file" ;;
  esac
  case "$f" in *..*) die "invalid path" ;; esac
  [ -f "$f" ] || die "no such backup"
  check_json_shape "$f"
  current=$(sha_of "$CONFIG")
  if [ -n "$2" ] && [ "$2" != "$current" ]; then
    echo "CONFLICT=1"
    die "configuration.json changed on disk since it was loaded; reload first"
  fi
  ensure_dirs
  cp "$f" "$STAGE"
  backup_current
  install_file "$STAGE"
  rm -f "$STAGE"
  echo "OK=1"
}

# ---- settings and the new-app watcher -------------------------------------

# setting <key> <default>
setting() {
  v=$(sed -n "s/^$1=//p" "$SETTINGS" 2>/dev/null | tail -n 1)
  echo "${v:-$2}"
}

set_setting() {
  ensure_dirs
  { grep -v "^$1=" "$SETTINGS" 2>/dev/null; echo "$1=$2"; } > "$SETTINGS.tmp" && mv "$SETTINGS.tmp" "$SETTINGS"
}

watch_pid() {
  p=$(cat "$WATCH_PID" 2>/dev/null)
  [ -n "$p" ] && [ -r "/proc/$p/cmdline" ] && tr '\0' ' ' < "/proc/$p/cmdline" | grep -q 'sirm.sh watch' && echo "$p"
}

has_rule() {
  pat=$(echo "$1" | sed 's/[.]/[.]/g')
  grep -q "\"package_name\" *: *\"$pat\"" "$CONFIG" 2>/dev/null
}

manager_pkg() {
  for m in com.rifsxd.ksunext me.weishu.kernelsu; do
    pm path "$m" >/dev/null 2>&1 && { echo "$m"; return 0; }
  done
  return 1
}

# The native app (3.0) posts the notification itself, with an Isolate action
# (ADR-0001 "New-app notifications"). Its receiver answers result=1 when it posted;
# it answers 0 when it may not notify, and an older or missing app doesn't answer.
APP_PKG=io.github.nongfsq.isola
APP_RECEIVER=$APP_PKG/.NewAppReceiver
NEW_APP_ACTION=$APP_PKG.action.NEW_APP

app_notify() {
  pm path "$APP_PKG" >/dev/null 2>&1 || return 1
  am broadcast --user 0 -a "$NEW_APP_ACTION" -n "$APP_RECEIVER" --include-stopped-packages \
    --es package "$1" 2>/dev/null | grep -qE 'completed: result=1($|[^0-9])'
}

# Post "New app" for one package: through the app when it answers, otherwise as the
# shell, where tapping it opens this module's WebUI.
notify_new() {
  app_notify "$1" && return 0
  tag="isola-new-$1"
  title="New app: $1"
  text="Open Isola to choose whether to isolate it."
  mgr=$(manager_pkg)
  if [ -n "$mgr" ] && cmd notification post -S bigtext -t "$title" \
      -c activity -a android.intent.action.VIEW -d "kernelsu://webui/$MODULE_ID" \
      --es id "$MODULE_ID" --es name Isola --ez from_webui_shortcut true "$mgr/.ui.webui.WebUIActivity" \
      "$tag" "$text" >/dev/null 2>&1; then
    return 0
  fi
  cmd notification post -S bigtext -t "$title" "$tag" "$text" >/dev/null 2>&1
}

# Compare third-party apps for user 0 with the last scan. The first scan only records.
scan_new() {
  cur=$(pm list packages -3 --user 0 2>/dev/null | sed -n 's/^package://p' | sort)
  [ -n "$cur" ] || return 0
  if [ ! -f "$KNOWN" ]; then
    printf '%s\n' "$cur" > "$KNOWN"
    return 0
  fi
  added=$(printf '%s\n' "$cur" | grep -vxF -f "$KNOWN")
  printf '%s\n' "$cur" > "$KNOWN.tmp" && mv "$KNOWN.tmp" "$KNOWN"
  for p in $added; do
    valid_pkg "$p" || continue
    has_rule "$p" && continue
    grep -qxF "$p" "$NEW_APPS" 2>/dev/null || echo "$p" >> "$NEW_APPS"
    notify_new "$p"
  done
}

# watch: runs in the background while notify=1. Rescans once /data/app has been
# quiet for one tick after a change (installs and removals change its mtime).
cmd_watch() {
  ensure_dirs
  [ -z "$(watch_pid)" ] || die "watcher already running"
  echo $$ > "$WATCH_PID"
  while [ "$(getprop sys.boot_completed)" != 1 ]; do sleep 10; done
  last=
  dirty=1
  while [ "$(setting notify 1)" = 1 ]; do
    m=$(stat -c %Y /data/app 2>/dev/null)
    if [ "$m" != "$last" ]; then
      last=$m
      dirty=1
    elif [ "$dirty" = 1 ]; then
      dirty=0
      scan_new
    fi
    sleep 5
  done
  rm -f "$WATCH_PID"
}

start_watch() {
  [ -n "$(watch_pid)" ] && return 0
  [ "$(setting notify 1)" = 1 ] || return 0
  setsid sh "$0" watch </dev/null >/dev/null 2>&1 &
  sleep 1
}

# notify on|off : ask about new apps. Turning it on starts fresh, so apps
# installed while it was off are not reported.
cmd_notify() {
  case "$1" in
    on)
      set_setting notify 1
      [ -n "$(watch_pid)" ] || { rm -f "$KNOWN"; start_watch; }
      ;;
    off)
      set_setting notify 0
      p=$(watch_pid)
      [ -n "$p" ] && kill "$p"
      rm -f "$WATCH_PID"
      ;;
    *) die "usage: notify on|off" ;;
  esac
  echo "NOTIFY=$(setting notify 1)"
  echo "WATCH_PID=$(watch_pid)"
}

# new-apps: NEW=<pkg> for each app installed since it was last cleared.
cmd_new_apps() {
  [ -f "$NEW_APPS" ] || return 0
  sed -n 's/^\([A-Za-z0-9._]*\)$/NEW=\1/p' "$NEW_APPS"
}

# new-apps-clear [pkg...] : forget the given apps, or all of them.
cmd_new_apps_clear() {
  [ -f "$NEW_APPS" ] || { echo "OK=1"; return 0; }
  if [ $# -eq 0 ]; then
    rm -f "$NEW_APPS"
  else
    for p in "$@"; do
      valid_pkg "$p" || continue
      grep -vxF "$p" "$NEW_APPS" > "$NEW_APPS.tmp"
      mv "$NEW_APPS.tmp" "$NEW_APPS"
    done
  fi
  echo "OK=1"
}

need_root
cmd=$1
[ $# -gt 0 ] && shift
case "$cmd" in
  status) cmd_status ;;
  read) cmd_read ;;
  apps) cmd_apps ;;
  stage-begin) rm -f "$STAGE.b64"; cmd_stage_begin ;;
  stage-append) cmd_stage_append "$1" ;;
  apply) cmd_apply "$1" "$2" ;;
  commit) cmd_commit "$1" "$2" ;;
  backup) backup_current ;;
  restart) cmd_restart "$1" ;;
  force-stop) cmd_force_stop "$@" ;;
  mounts) cmd_mounts "$@" ;;
  appinfo) cmd_appinfo "$@" ;;
  dirs) cmd_dirs "$1" "$2" ;;
  loaded) cmd_loaded ;;
  backups) cmd_backups ;;
  show-backup) cmd_show_backup "$1" ;;
  restore) cmd_restore "$1" "$2" ;;
  watch) cmd_watch ;;
  watch-start) start_watch; echo "WATCH_PID=$(watch_pid)" ;;
  scan-new) ensure_dirs; scan_new ;;
  notify) cmd_notify "$1" ;;
  new-apps) cmd_new_apps ;;
  new-apps-clear) cmd_new_apps_clear "$@" ;;
  *)
    echo "usage: sirm.sh status|read|commit <sha> <bytes> < file|apps|appinfo <pkg>...|dirs <path> [1|2]|loaded|backup|backups|restart [n]|mounts <pkg>...|force-stop <pkg>...|restore <file> [sha]|notify on|off|new-apps|new-apps-clear [pkg...]|watch-start"
    exit 2
    ;;
esac
