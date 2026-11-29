#!/system/bin/sh
# Device-side test of sirm.sh against Isola Engine (AVD only; writes /data/adb).
# Usage: adb -s emulator-5554 push <this> /data/local/tmp/t.sh, then
#   adb -s emulator-5554 shell su -c "sh /data/local/tmp/t.sh running|apply|stopped|refused|disabled|fake"
# Only the engine's fictional fixture packages appear; app and folder lists are counted.
SIRM=/data/adb/modules/storage_isolation_rule_manager/bin/sirm.sh
ISOLAD=/data/adb/modules/isola_engine/bin/isolad
CONFIG=/data/adb/storage-isolation/configuration.json
P=dev.isola.probe

run_() { echo "\$ sirm.sh $*"; sh $SIRM "$@"; echo "[rc=$?]"; }
cnt() { echo "\$ sirm.sh $* | wc -l"; o=$(sh $SIRM "$@"); c=$?; echo "$o" | grep -c . ; echo "[rc=$c]"; }
note() { echo "# $*"; }
ipid() { pidof isolad; }

case "$1" in
running)
  note "isolad pid $(ipid)"
  run_ status
  run_ loaded
  run_ restart 4
  run_ mounts $P dev.isola.shared.a com.example.chat 'bad;pkg'
  run_ force-stop $P
  run_ mounts $P
  am start -W -n $P/dev.isola.probe.Main >/dev/null 2>&1; sleep 1
  note "probe started again"
  run_ mounts $P
  echo "\$ sirm.sh read | head -1"; sh $SIRM read | head -1; echo "[bytes after SHA line: $(sh $SIRM read | tail -n +2 | wc -c)]"
  cnt apps
  run_ appinfo $P
  cnt dirs '' 1
  run_ new-apps
  run_ watch-start
  run_ notify off
  run_ notify on
  ;;
apply)
  mode0=$(stat -c %a $CONFIG)
  sha=$(sh $SIRM read | head -1 | cut -d= -f2)
  note "mode before: $mode0; sha $sha"
  # 1. the same rules without the trailing newline (check_json_shape rejects a final newline)
  printf '%s' "$(cat $CONFIG)" > /data/local/tmp/s.json
  len=$(wc -c < /data/local/tmp/s.json | tr -d ' ')
  run_ stage-begin
  echo "\$ sirm.sh stage-append <base64 of the file without its final newline>"; sh $SIRM stage-append "$(base64 -w 0 /data/local/tmp/s.json)"; echo "[rc=$?]"
  run_ apply "$sha" "$len"
  note "owner/mode/label after apply: $(stat -c '%U:%G %a' $CONFIG) $(ls -Z $CONFIG | cut -d' ' -f1)"
  run_ restart 4
  # 2. a rule the engine cannot apply (user 10)
  sed 's/"package_name":"com.example.chat","enabled":true,"user_id":0/"package_name":"com.example.chat","enabled":true,"user_id":10/' /data/local/tmp/s.json > /data/local/tmp/mod.json
  sha=$(sh $SIRM read | head -1 | cut -d= -f2)
  len=$(wc -c < /data/local/tmp/mod.json | tr -d ' ')
  run_ stage-begin
  echo "\$ sirm.sh stage-append <base64 of the file with com.example.chat as user 10>"; sh $SIRM stage-append "$(base64 -w 0 /data/local/tmp/mod.json)"; echo "[rc=$?]"
  run_ apply "$sha" "$len"
  run_ restart 5
  run_ loaded
  # 3. conflict check: stale sha
  run_ stage-begin
  sh $SIRM stage-append "$(base64 -w 0 /data/local/tmp/mod.json)" >/dev/null
  run_ apply 0000 "$len"
  rm -f /data/local/tmp/mod.json /data/local/tmp/s.json
  # 4. restore the newest backup (taken before step 2)
  cnt backups
  b=$(sh $SIRM backups | sed -n 1p | cut -f1)
  orig=$(sh $SIRM backups | sed -n 2p | cut -f1)
  echo "\$ sirm.sh show-backup <newest> | sha256sum"; sh $SIRM show-backup "$b" | sha256sum
  sha=$(sh $SIRM read | head -1 | cut -d= -f2)
  run_ restore "$b" "$sha"
  run_ restart 4
  # 5. put the engine fixture back byte for byte (with its newline and mode 666)
  cp "$orig" $CONFIG && chmod 666 $CONFIG
  $ISOLAD reload >/dev/null
  note "fixture put back: sha $(sha256sum $CONFIG | cut -d' ' -f1), $(stat -c '%U:%G %a' $CONFIG) $(ls -Z $CONFIG | cut -d' ' -f1)"
  ;;
newline)
  # check_json_shape fix: a final newline is accepted and kept; non-objects are refused.
  T=/data/local/tmp
  orig_sha=$(sha256sum $CONFIG | cut -d' ' -f1)
  cp $CONFIG $T/nl.json
  printf '%s' "$(cat $CONFIG)" > $T/plain.json
  note "nl.json $(wc -c < $T/nl.json) bytes sha $(sha256sum $T/nl.json | cut -d' ' -f1)"
  note "plain.json $(wc -c < $T/plain.json) bytes sha $(sha256sum $T/plain.json | cut -d' ' -f1)"
  printf '[1,2]\n' > $T/array.json
  { cat $T/plain.json; printf ' x\n'; } > $T/tail.json
  printf ' \n\n' > $T/blank.json
  stage() { # stage <file>: stage-begin, stage-append, apply with the current sha
    sha=$(sh $SIRM read | head -1 | cut -d= -f2)
    sh $SIRM stage-begin >/dev/null
    sh $SIRM stage-append "$(base64 -w 0 "$1")" >/dev/null
    echo "\$ sirm.sh apply <sha> $(wc -c < "$1" | tr -d ' ')   # staged $(basename "$1")"
    sh $SIRM apply "$sha" "$(wc -c < "$1" | tr -d ' ')"; echo "[rc=$?]"
  }
  stage $T/plain.json
  note "file sha now $(sha256sum $CONFIG | cut -d' ' -f1)"
  stage $T/nl.json
  note "file sha now $(sha256sum $CONFIG | cut -d' ' -f1)"
  for f in array tail blank; do stage $T/$f.json; done
  note "file sha after the refused ones $(sha256sum $CONFIG | cut -d' ' -f1)"
  # restore: newest backup is plain.json (taken before nl.json went in)
  b=$(sh $SIRM backups | sed -n 1p | cut -f1)
  note "restore newest backup ($(wc -c < "$b") bytes, no final newline)"
  run_ restore "$b" "$(sh $SIRM read | head -1 | cut -d= -f2)"
  # now the newest backup is nl.json (taken before the restore)
  b=$(sh $SIRM backups | sed -n 1p | cut -f1)
  note "restore newest backup ($(wc -c < "$b") bytes, final newline)"
  run_ restore "$b" "$(sh $SIRM read | head -1 | cut -d= -f2)"
  run_ restart 4
  chmod 666 $CONFIG
  $ISOLAD reload >/dev/null
  note "fixture back: sha $(sha256sum $CONFIG | cut -d' ' -f1) (was $orig_sha), $(stat -c '%U:%G %a' $CONFIG) $(ls -Z $CONFIG | cut -d' ' -f1)"
  rm -f $T/nl.json $T/plain.json $T/array.json $T/tail.json $T/blank.json
  ;;
stopped)
  kill "$(ipid)"; sleep 1
  note "killed isolad; pidof: '$(ipid)'"
  run_ status
  run_ loaded
  run_ mounts $P
  run_ restart 4
  run_ status
  ;;
refused)
  kill "$(ipid)"; sleep 1
  mkdir /data/adb/modules/zygisk-storage-isolation
  $ISOLAD daemon; note "isolad daemon rc=$? next to an empty zygisk-storage-isolation dir"
  run_ status
  run_ loaded
  run_ restart 4
  run_ mounts $P
  rmdir /data/adb/modules/zygisk-storage-isolation
  sh /data/adb/modules/isola_engine/service.sh; sleep 2
  note "dir removed, engine started by its service.sh"
  run_ status
  ;;
disabled)
  touch /data/adb/modules/isola_engine/disable
  note "touched isola_engine/disable (isolad still running until reboot: '$(ipid)')"
  run_ status
  run_ loaded
  run_ restart 4
  run_ mounts $P
  rm /data/adb/modules/isola_engine/disable
  note "disable removed"
  run_ status
  ;;
fake)
  F=/data/local/tmp/fake_engine
  mkdir -p $F/bin
  sed "s#^ENGINE_DIR=.*#ENGINE_DIR=$F#" $SIRM > $F/sirm.sh
  cat > $F/bin/isolad <<'EOF'
#!/system/bin/sh
m=$(cat /data/local/tmp/fake_engine/mode)
case "$m:$1" in
  api2:version) printf 'isolad api=2 version=9.0.0\nend\n' ;;
  api2:*) echo 'error code=usage message=api%202' >&2; exit 2 ;;
  *:version) printf 'isolad api=1 version=0.1.0\nend\n' ;;
  timeout:*) echo 'error code=timeout message=no%20reply%20in%2010%20s' >&2; exit 4 ;;
  trunc:*) printf 'isolad api=1 version=0.1.0\nengine state=running pid=1\n' ;;
esac
EOF
  chmod 755 $F/bin/isolad
  for m in api2 timeout trunc; do
    echo $m > $F/mode
    note "fake isolad mode $m"
    for c in status loaded "restart 4" "mounts $P"; do
      echo "\$ sirm.sh $c"
      # shellcheck disable=SC2086
      o=$(sh $F/sirm.sh $c); rc=$?
      echo "$o" | grep -v -e '^CONFIG_SHA=' -e '^NOTIFY=' -e '^WATCH_PID='; echo "[rc=$rc]"
    done
  done
  rm -rf $F
  ;;
esac
