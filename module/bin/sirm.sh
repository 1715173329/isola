#!/system/bin/sh
# Isola - root backend for the WebUI.
# Usage: sh sirm.sh <command> [args]
# All output is line-oriented "KEY=value" or tab-separated records so the
# WebUI (and humans over adb) can parse it without jq.

SI_DIR=/data/adb/storage-isolation
CONFIG=$SI_DIR/configuration.json
DATA_DIR=/data/adb/storage_isolation_rule_manager
BACKUP_DIR=$DATA_DIR/backups
STAGE=$DATA_DIR/staging.json
KEEP_BACKUPS=30
SERVER=storage_isolation
MODULE_ID=storage_isolation_rule_manager
SETTINGS=$DATA_DIR/settings
KNOWN=$DATA_DIR/known-apps
NEW_APPS=$DATA_DIR/new-apps
WATCH_PID=$DATA_DIR/watch.pid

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

cmd_status() {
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
  tmp=$SI_DIR/.configuration.json.sirm-tmp
  cp "$src" "$tmp" || die "cannot write $tmp"
  chown 0:0 "$tmp"
  chmod 600 "$tmp"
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
  last=$(tail -c 1 "$f")
  [ "$first" = "{" ] && [ "$last" = "}" ] || die "staged file is not a JSON object"
  grep -q '"packages"' "$f" || die "staged file has no packages field"
  grep -q '"mount_dirs_templates"' "$f" || die "staged file has no mount_dirs_templates field"
}

# apply <expected_current_sha> <expected_byte_count>
cmd_apply() {
  expected_sha=$1
  expected_len=$2
  [ -f "$STAGE.b64" ] || die "nothing staged"
  base64 -d "$STAGE.b64" > "$STAGE" 2>/dev/null || die "base64 decode failed"
  rm -f "$STAGE.b64"
  len=$(wc -c < "$STAGE" | tr -d ' ')
  [ "$len" = "$expected_len" ] || die "size mismatch: got $len, expected $expected_len"
  check_json_shape "$STAGE"
  current=$(sha_of "$CONFIG")
  if [ "$expected_sha" != "$current" ]; then
    echo "CONFLICT=1"
    die "configuration.json changed on disk since it was loaded (expected $expected_sha, found $current); reload first"
  fi
  backup_current
  install_file "$STAGE"
  rm -f "$STAGE"
  echo "OK=1"
}

# restart [expected_rule_count]
# Kills the server (the daemon respawns it) and reports every
# "Added package" line the new server logs.
cmd_restart() {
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
  report_server_log "$log" "$new"
  rm -f "$log"
  echo "OK=1"
}

# report_server_log <log file> <server pid>: what that server loaded.
report_server_log() {
  grep -qE "\( *$2\): config=Configuration" "$1" && echo "CONFIG_LOADED=1" || echo "CONFIG_LOADED=0"
  grep -E "\( *$2\): Added package " "$1" | sed -nE 's/.*Added package ([0-9]+:[^,]+),.*enabled=(true|false).*/ADDED=\1 \2/p'
  grep -E "\( *$2\): observer .* for package .* added" "$1" | sed -nE 's/.*: observer (.*) for package ([^ ]+) \(([0-9]+)\) added.*/OBSERVER=\3:\2 \1/p'
  grep -E "^E/[^(]*\( *$2\): " "$1" | grep -vE 'DenyList|magisk|SQLite|:[[:space:]]+at |Caused by|[.][.][.] [0-9]+ more' | head -5 | sed 's/^/SERVER_ERROR=/'
}

# loaded: what the running server loaded, from the logcat buffer (may have rotated).
cmd_loaded() {
  ensure_dirs
  pid=$(server_pid)
  echo "SERVER_PID=$pid"
  [ -n "$pid" ] || return 0
  log=$DATA_DIR/loaded.log
  logcat -d -v brief 'StorageRedirect:V' '*:S' > "$log" 2>/dev/null
  report_server_log "$log" "$pid"
  rm -f "$log"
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

# Post "New app" for one package. Tapping it opens this module's WebUI.
notify_new() {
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
  notify) cmd_notify "$1" ;;
  new-apps) cmd_new_apps ;;
  new-apps-clear) cmd_new_apps_clear "$@" ;;
  *)
    echo "usage: sirm.sh status|read|apps|appinfo <pkg>...|dirs <path> [1|2]|loaded|backup|backups|restart [n]|mounts <pkg>...|force-stop <pkg>...|restore <file> [sha]|notify on|off|new-apps|new-apps-clear [pkg...]|watch-start"
    exit 2
    ;;
esac
