# shellcheck shell=bash
# shellcheck disable=SC2034  # OUT is read by run.sh's has and lacks
# Engine-path cases for sirm.sh: detection with a pending disable or remove, the
# ENGINE_PENDING key, and how `restart` starts a stopped engine (0.1.0 vs 0.2.0+).
# Sourced by tests/sirm/run.sh, which defines the harness (sirm, check, ok, reset).
# A fake isolad answers from files in $STUB. Fictional data only.

ENGDIR=$ROOTDIR/data/adb/modules/isola_engine

# setsid <cmd>...: run it in the foreground (the host may have no setsid).
cat > "$STUB/bin/setsid" <<'S'
#!/bin/sh
exec "$@"
S
chmod +x "$STUB/bin/setsid"

# engine_reset <version> <state> [pending]: a rule file plus a fake isolad.
#   state: running | standby | stopped | refused   (what status/reload/rules answer;
#   standby is engine P8, stepped aside while Storage Isolation's server runs)
#   $STUB/isolad.startres: what `start` brings up (running, the default, or refused/stopped)
engine_reset() {
  reset
  rm -f "$STUB"/isolad.*
  mkdir -p "$ENGDIR/bin"
  echo "$1" > "$STUB/isolad.version"
  echo "$2" > "$STUB/isolad.state"
  [ $# -ge 3 ] && echo "$3" > "$STUB/isolad.pending"
  cat > "$ENGDIR/bin/isolad" <<'S'
#!/bin/sh
echo "$*" >> "$STUB/isolad.calls"
ver=$(cat "$STUB/isolad.version")
state=$(cat "$STUB/isolad.state")
running() {
  if [ "$state" = standby ]; then
    echo "engine state=standby reason=storage-isolation-running detail=server%20pid%20777 pid=4321 started=1 reloaded=1 generation=1 exported=0 pending=- since=2"
  elif [ "$ver" = 0.1.0 ]; then
    echo "engine state=running reason=- detail=- pid=4321 started=1 reloaded=1 generation=1 exported=0"
  else
    echo "engine state=running reason=- detail=- pid=4321 started=1 reloaded=1 generation=1 exported=0 pending=$(cat "$STUB/isolad.pending" 2>/dev/null || echo -)"
  fi
  echo "rules state=ok total=1 enabled=1 active=1 warnings=0 watching=0 error=-"
  echo "rule user=0 pkg=org.example.notes enabled=1 state=active reason=-"
  echo "host root=kernelsu zygisk=neozygisk denylist=-"
  echo end
}
answer() {
  case "$1" in
    running|standby) running ;;
    refused) echo "error code=refused message=fictional%20module" >&2; exit 6 ;;
    *) echo "error code=not-running message=-" >&2; exit 3 ;;
  esac
}
case "$1" in
  version) echo "isolad api=1 version=$ver"; echo end ;;
  status|reload|rules) answer "$state" ;;
  start)
    [ "$ver" = 0.1.0 ] && { echo "error code=usage message=-" >&2; exit 2; }
    r=$(cat "$STUB/isolad.startres" 2>/dev/null || echo running)
    [ "$r" = running ] && echo running > "$STUB/isolad.state"
    answer "$r" ;;
  daemon) echo running > "$STUB/isolad.state" ;;
  *) exit 2 ;;
esac
S
  chmod +x "$ENGDIR/bin/isolad"
}

called() { grep -qx "$1" "$STUB/isolad.calls" 2>/dev/null; }
not_called() { ! called "$1"; }

t_engine_pending_none() {
  engine_reset 0.2.0 running
  OUT=$(sirm status)
  check "engine status" has "BACKEND=engine"
  check "pending - is passed on" has "ENGINE_PENDING=-"
  ok "0.2.0 running, nothing pending: ENGINE_PENDING=-"
}

t_engine_pending_disable() {
  engine_reset 0.2.0 running disable
  : > "$ENGDIR/disable"
  OUT=$(sirm status)
  check "stays on the engine" has "BACKEND=engine"
  check "pending disable" has "ENGINE_PENDING=disable"
  check "engine pid" has "SERVER_PID=4321"
  ok "0.2.0 with a disable file and pending=disable stays on the engine"
}

t_engine_pending_remove_loaded() {
  engine_reset 0.2.0 running remove
  : > "$ENGDIR/remove"
  OUT=$(sirm loaded)
  check "loaded from the engine" has "BACKEND=engine"
  check "rules loaded" has "CONFIG_LOADED=1"
  ok "0.2.0 with a remove file: loaded still asks the engine"
}

t_engine_disabled_not_running() {
  engine_reset 0.2.0 stopped
  : > "$ENGDIR/disable"
  OUT=$(sirm status)
  check "falls back to Storage Isolation" lacks "BACKEND=engine"
  ok "0.2.0 disabled and not running: Storage Isolation path"
}

t_engine_010_disabled() {
  engine_reset 0.1.0 running
  : > "$ENGDIR/disable"
  OUT=$(sirm status)
  check "0.1.0 disabled is not the engine" lacks "BACKEND=engine"
  check "status not asked" not_called status
  ok "0.1.0 with a disable file: Storage Isolation path, as in 2.1"
}

t_engine_010_no_pending_key() {
  engine_reset 0.1.0 running
  OUT=$(sirm status)
  check "engine" has "BACKEND=engine"
  check "no pending key on 0.1.0" lacks "ENGINE_PENDING"
  ok "0.1.0 running: no ENGINE_PENDING"
}

t_restart_020_uses_start() {
  engine_reset 0.2.0 stopped
  OUT=$(sirm restart)
  check "restart ok" has "OK=1"
  check "isolad start was used" called start
  check "no raw daemon start" not_called daemon
  check "new pid" has "NEW_PID=4321"
  ok "0.2.0 stopped: restart runs isolad start, then reloads"
}

t_restart_020_start_refused() {
  engine_reset 0.2.0 stopped
  echo refused > "$STUB/isolad.startres"
  OUT=$(sirm restart)
  check "refused is an error" has "ERROR=Isola Engine refused to start: fictional module"
  check "no reload after a failed start" not_called reload
  ok "0.2.0 start refused: ERROR, no reload"
}

t_restart_020_start_timeout() {
  engine_reset 0.2.0 stopped
  echo stopped > "$STUB/isolad.startres"
  OUT=$(sirm restart)
  check "not running is an error" has "ERROR=Isola Engine is not running"
  ok "0.2.0 start gives up: ERROR not running"
}

t_restart_010_uses_daemon() {
  engine_reset 0.1.0 stopped
  OUT=$(sirm restart)
  check "restart ok" has "OK=1"
  check "daemon start as in 2.1" called daemon
  check "no start command on 0.1.0" not_called start
  ok "0.1.0 stopped: restart starts isolad daemon, as in 2.1"
}

# Rikka's own server next to the engine: status says so, and stays on the engine
t_engine_si_also_running() {
  engine_reset 0.3.1 running
  echo 777 > "$STUB/server.pid"
  OUT=$(sirm status)
  check "si: stays on the engine" has "BACKEND=engine"
  check "si: engine running" has "ENGINE_STATE=running"
  check "si: SI_SERVER_PID" has "SI_SERVER_PID=777"
  check "si: SERVER_PID is the engine's" has "SERVER_PID=4321"
  ok "engine running while Storage Isolation's server runs: SI_SERVER_PID"
}

t_engine_si_not_running() {
  engine_reset 0.3.1 running
  OUT=$(sirm status)
  check "no si: empty SI_SERVER_PID" has "SI_SERVER_PID="
  ok "engine alone: SI_SERVER_PID is empty"
}

# engine P8: isolad stays up but steps aside
t_engine_standby() {
  engine_reset 0.3.1 standby
  echo 777 > "$STUB/server.pid"
  OUT=$(sirm status)
  check "standby: engine path" has "BACKEND=engine"
  check "standby: state" has "ENGINE_STATE=standby"
  check "standby: reason" has "ENGINE_REASON=storage-isolation-running"
  check "standby: detail decoded" has "ENGINE_DETAIL=server pid 777"
  check "standby: engine pid kept" has "SERVER_PID=4321"
  check "standby: not running" lacks "^ENGINE_STATE=running"
  ok "engine standby (P8): ENGINE_STATE=standby with the reason"
}

t_restart_020_running_no_start() {
  engine_reset 0.2.0 running
  OUT=$(sirm restart)
  check "restart ok" has "OK=1"
  check "running engine is not started" not_called start
  check "reloaded" called reload
  ok "0.2.0 running: restart only reloads"
}

engine_cases() {
  t_engine_pending_none
  t_engine_pending_disable
  t_engine_pending_remove_loaded
  t_engine_disabled_not_running
  t_engine_010_disabled
  t_engine_010_no_pending_key
  t_restart_020_uses_start
  t_restart_020_start_refused
  t_restart_020_start_timeout
  t_restart_010_uses_daemon
  t_restart_020_running_no_start
  t_engine_si_also_running
  t_engine_si_not_running
  t_engine_standby
}
