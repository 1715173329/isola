# shellcheck shell=bash
# shellcheck disable=SC2034 # OUT is read by run.sh's has() and check().
# New-app notifications (F4, NA4.a): `scan-new`, one pass of the watcher. Sourced by run.sh.
# Stub pm lists $STUB/pm.list and has the packages in $STUB/pm.installed; stub am logs to
# $STUB/am.log and answers result=$(cat $STUB/am.result); stub cmd logs to $STUB/cmd.log.
# Fictional packages only.

cat > "$STUB/bin/pm" <<'S'
#!/bin/sh
case "$1" in
  list) sed 's/^/package:/' "$STUB/pm.list" 2>/dev/null ;;
  path) grep -qxF "$2" "$STUB/pm.installed" 2>/dev/null && echo "package:/data/app/$2/base.apk" ;;
  *) exit 1 ;;
esac
S
cat > "$STUB/bin/am" <<'S'
#!/bin/sh
echo "$*" >> "$STUB/am.log"
echo "Broadcasting: Intent { fictional }"
echo "Broadcast completed: result=$(cat "$STUB/am.result" 2>/dev/null || echo 0)"
S
cat > "$STUB/bin/cmd" <<'S'
#!/bin/sh
echo "$*" >> "$STUB/cmd.log"
S
chmod +x "$STUB/bin/pm" "$STUB/bin/am" "$STUB/bin/cmd"

NEW=$ROOTDIR/data/adb/storage_isolation_rule_manager/new-apps

nreset() {
  reset
  rm -f "$STUB"/pm.* "$STUB"/am.* "$STUB"/cmd.*
  printf '%s\n' org.example.notes org.example.camera > "$STUB/pm.list"
  sirm scan-new >/dev/null # the first scan only records the known apps
  echo org.example.reader >> "$STUB/pm.list"
}
log() { cat "$STUB/$1.log" 2>/dev/null; }

t_notify_first_scan_records_only() {
  nreset
  check "first scan: no broadcast" test -z "$(log am)"
  check "first scan: no shell notification" test -z "$(log cmd)"
  ok "the first scan only records the apps"
}

t_notify_through_the_app() {
  nreset
  echo io.github.nongfsq.isola > "$STUB/pm.installed"
  echo 1 > "$STUB/am.result"
  OUT=$(sirm scan-new)
  OUT=$(log am)
  check "app: explicit broadcast to the receiver" has 'broadcast --user 0 -a io.github.nongfsq.isola.action.NEW_APP -n io.github.nongfsq.isola/.NewAppReceiver --include-stopped-packages --es package org.example.reader'
  check "app: one broadcast" test "$(log am | wc -l | tr -d ' ')" = 1
  check "app: no shell notification" test -z "$(log cmd)"
  check "app: listed as new" test "$(cat "$NEW")" = org.example.reader
  ok "a new app is announced through the app's receiver"
}

t_notify_app_declines() {
  nreset
  echo io.github.nongfsq.isola > "$STUB/pm.installed"
  echo 0 > "$STUB/am.result" # Isola may not notify
  sirm scan-new >/dev/null
  OUT=$(log cmd)
  check "declined: shell notification" has 'notification post -S bigtext -t New app: org.example.reader isola-new-org.example.reader Open Isola to choose whether to isolate it.'
  ok "the shell posts it when the app answers 0"
}

t_notify_without_the_app() {
  nreset
  echo 10 > "$STUB/am.result" # never asked: result=10 must not pass as 1
  sirm scan-new >/dev/null
  check "no app: no broadcast" test -z "$(log am)"
  check "no app: shell notification" test "$(log cmd | grep -c 'notification post')" = 1
  ok "without the app the shell posts it, as 2.x"
}

t_notify_skips_ruled_apps() {
  nreset
  echo io.github.nongfsq.isola > "$STUB/pm.installed"
  echo 1 > "$STUB/am.result"
  # The rule file has a rule for org.example.notes; reinstalling it is not new.
  printf '%s\n' org.example.camera > "$STUB/pm.list"
  sirm scan-new >/dev/null
  printf '%s\n' org.example.camera org.example.notes > "$STUB/pm.list"
  sirm scan-new >/dev/null
  check "ruled: no broadcast" test -z "$(log am)"
  check "ruled: no shell notification" test -z "$(log cmd)"
  ok "an app that has a rule is not announced"
}

notify_cases() {
  t_notify_first_scan_records_only
  t_notify_through_the_app
  t_notify_app_declines
  t_notify_without_the_app
  t_notify_skips_ruled_apps
}
