# shellcheck shell=bash
# Write-path cases for sirm.sh: stage-begin, stage-append, apply, commit, restore.
# Sourced by tests/sirm/run.sh, which defines the harness (sirm, check, ok, reset)
# and the shared stubs. This file adds stubs for chown, chcon, ls -Z, cp and mv
# so the tests can see the owner, the label, and when the rename happens.
# Fictional data only.

REAL_LS=$(command -v ls)
REAL_CP=$(command -v cp)
REAL_MV=$(command -v mv)
REAL_BASE64=$(command -v base64)
export REAL_LS REAL_CP REAL_MV REAL_BASE64

# base64 -d <file>, as toybox takes it on Android; macOS base64 only reads a file with -i.
cat > "$STUB/bin/base64" <<'S'
#!/bin/sh
[ "$1" = -d ] && [ $# = 2 ] && exec "$REAL_BASE64" -d < "$2"
exec "$REAL_BASE64" "$@"
S

# chown and chcon only log: the host user cannot chown to root.
cat > "$STUB/bin/chown" <<'S'
#!/bin/sh
echo "$*" >> "$STUB/chown.log"
S
cat > "$STUB/bin/chcon" <<'S'
#!/bin/sh
echo "$*" >> "$STUB/chcon.log"
S
# ls -Z <file>: "<label> <file>", the label from $STUB/label. Anything else is the real ls.
cat > "$STUB/bin/ls" <<'S'
#!/bin/sh
if [ "$1" = -Z ]; then
  [ -e "$2" ] || exit 1
  echo "$(cat "$STUB/label") $2"
  exit 0
fi
exec "$REAL_LS" "$@"
S
# cp to the temp file: with $STUB/cp.fail, write half the source and fail (a short write).
cat > "$STUB/bin/cp" <<'S'
#!/bin/sh
for last in "$@"; do :; done
case "$last" in
  *.configuration.json.sirm-tmp)
    if [ -f "$STUB/cp.fail" ]; then
      n=$(($(wc -c < "$1") / 2))
      head -c "$n" "$1" > "$last"
      exit 1
    fi ;;
esac
exec "$REAL_CP" "$@"
S
# mv onto configuration.json: logs the move, whether a backup of the current file
# already exists (backup-first=1|0|none), and fails with $STUB/mv.fail.
cat > "$STUB/bin/mv" <<'S'
#!/bin/sh
for last in "$@"; do :; done
case "$last" in
  */storage-isolation/configuration.json)
    bd=$SIRM_TEST_ROOT/data/adb/storage_isolation_rule_manager/backups
    first=none
    if [ -f "$last" ]; then
      first=0
      for b in "$bd"/configuration-*.json; do
        [ -f "$b" ] && cmp -s "$b" "$last" && first=1
      done
    fi
    echo "mv $* backup-first=$first" >> "$STUB/mv.log"
    [ -f "$STUB/mv.fail" ] && exit 1 ;;
esac
exec "$REAL_MV" "$@"
S
chmod +x "$STUB/bin/"*

SID=$ROOTDIR/data/adb/storage-isolation
DDIR=$ROOTDIR/data/adb/storage_isolation_rule_manager
BDIR=$DDIR/backups
TMPF=$SID/.configuration.json.sirm-tmp
NEWF=$T/new.json
OLDF=$T/old.json

# reset, plus a fictional SELinux label and a copy of the starting file
wreset() {
  reset
  rm -f "$STUB"/*.log "$STUB"/*.fail
  echo u:object_r:fictional_rules_file:s0 > "$STUB/label"
  chmod 600 "$CFG"
  cp "$CFG" "$OLDF"
  printf '%s' '{"packages":[{"user_id":0,"package_name":"org.example.notes","enabled":false}],"mount_dirs_templates":[]}' > "$NEWF"
}

matches() { printf '%s\n' "$OUT" | grep -qs "$1"; }
hsha() { shasum -a 256 "$1" | cut -d' ' -f1; }
bytes() { wc -c < "$1" | tr -d ' '; }
mode() { stat -f %Lp "$1" 2>/dev/null || stat -c %a "$1"; }
inode() { "$REAL_LS" -i "$1" | awk '{ print $1 }'; }
nbackups() { find "$BDIR" -name 'configuration-*.json' 2>/dev/null | wc -l | tr -d ' '; }
lone_backup() { find "$BDIR" -name 'configuration-*.json' | head -n 1; }
# commit <sha> [len] with $NEWF on stdin; sets OUT and RC
commit_new() { OUT=$(sirm commit "$1" "${2:-$(bytes "$NEWF")}" < "$NEWF"); RC=$?; }
# stage-begin, stage-append in 8-char chunks, apply; sets OUT and RC of apply
stage_apply() {
  sirm stage-begin >/dev/null
  for c in $(base64 < "$NEWF" | tr -d '\n' | fold -w 8); do sirm stage-append "$c" >/dev/null; done
  OUT=$(sirm apply "$1" "${2:-$(bytes "$NEWF")}"); RC=$?
}
# nothing under storage-isolation but configuration.json, unchanged; no backup, no stage
untouched() {
  cmp -s "$CFG" "$OLDF" && [ "$(ls -A "$SID")" = configuration.json ] &&
    [ "$(nbackups)" = 0 ] && [ ! -e "$DDIR/staging.json" ] &&
    [ -z "$(find "$DDIR" -name 'commit.*' 2>/dev/null)" ] && [ ! -s "$STUB/chown.log" ]
}

t_commit_writes() {
  wreset
  old_ino=$(inode "$CFG")
  commit_new "$(hsha "$CFG")"
  check "commit: exit 0" test "$RC" = 0
  check "commit: OK" has 'OK=1'
  check "commit: NEW_SHA" has "NEW_SHA=$(hsha "$NEWF")"
  check "commit: file is the input" cmp -s "$CFG" "$NEWF"
  check "commit: one backup" test "$(nbackups)" = 1
  check "commit: BACKUP key" has "BACKUP=$(lone_backup)"
  check "commit: backup is the old file" cmp -s "$(lone_backup)" "$OLDF"
  check "commit: backup mode 600" test "$(mode "$(lone_backup)")" = 600
  check "commit: backup taken before the rename" grep -qs 'backup-first=1$' "$STUB/mv.log"
  check "commit: renamed from the temp file" grep -qs "^mv -f $TMPF $CFG " "$STUB/mv.log"
  check "commit: new inode (rename, not in place)" test "$(inode "$CFG")" != "$old_ino"
  check "commit: chown root:root" grep -qsx "0:0 $TMPF" "$STUB/chown.log"
  check "commit: original label" grep -qsx "u:object_r:fictional_rules_file:s0 $TMPF" "$STUB/chcon.log"
  check "commit: mode 600" test "$(mode "$CFG")" = 600
  check "commit: no temp file left" test ! -e "$TMPF"
  check "commit: no stage file left" test -z "$(find "$DDIR" -name 'commit.*')"
  check "commit: no ERROR" lacks '^ERROR='
  ok "commit writes by backup, temp file and rename"
}

t_commit_stale_sha() {
  wreset
  commit_new 0000000000000000000000000000000000000000000000000000000000000000
  check "stale commit: exit 1" test "$RC" = 1
  check "stale commit: CONFLICT" has 'CONFLICT=1'
  check "stale commit: ERROR" matches '^ERROR=configuration.json changed on disk'
  check "stale commit: nothing written" untouched
  check "stale commit: no rename" test ! -e "$STUB/mv.log"
  check "stale commit: no OK" lacks '^OK='
  ok "commit with a stale SHA writes nothing"
}

t_commit_changed_under_caller() {
  wreset
  sha=$(hsha "$CFG")
  # another writer changes the file after the caller read it
  printf '%s' '{"packages":[],"mount_dirs_templates":[]}' > "$CFG"
  cp "$CFG" "$OLDF"
  commit_new "$sha"
  check "changed: CONFLICT" has 'CONFLICT=1'
  check "changed: other writer's file kept" untouched
  ok "commit after another writer changed the file writes nothing"
}

t_apply_stale_sha() {
  wreset
  stage_apply 0000000000000000000000000000000000000000000000000000000000000000
  check "stale apply: exit 1" test "$RC" = 1
  check "stale apply: CONFLICT" has 'CONFLICT=1'
  check "stale apply: file unchanged" cmp -s "$CFG" "$OLDF"
  check "stale apply: no backup" test "$(nbackups)" = 0
  check "stale apply: no temp file" test "$(ls -A "$SID")" = configuration.json
  ok "apply with a stale SHA writes nothing"
}

t_trailing_newline() {
  wreset
  printf '%s\n' '{"packages":[],"mount_dirs_templates":[]}' > "$NEWF"
  commit_new "$(hsha "$CFG")"
  check "newline commit: OK" has 'OK=1'
  check "newline commit: installed as sent" cmp -s "$CFG" "$NEWF"
  check "newline commit: last byte is a newline" test "$(tail -c 1 "$CFG" | od -An -c | tr -d ' ')" = '\n'
  wreset
  printf '%s\n' '{"packages":[],"mount_dirs_templates":[]}' > "$NEWF"
  stage_apply "$(hsha "$CFG")"
  check "newline apply: OK" has 'OK=1'
  check "newline apply: installed as staged" cmp -s "$CFG" "$NEWF"
  ok "a trailing newline is accepted and kept"
}

# same start, same input: commit and stage+append+apply give the same file, backup, SHA, mode, keys
t_commit_equals_apply() {
  wreset
  printf '%s\n' '{"packages":[{"user_id":0,"package_name":"org.example.camera","enabled":true,"mount_dirs":["DCIM"]}],"mount_dirs_templates":[{"name":"Fictional"}],"version":2}' > "$NEWF"
  commit_new "$(hsha "$CFG")"
  rc_c=$RC
  keys_c=$(printf '%s\n' "$OUT" | sed 's/^BACKUP=.*/BACKUP=*/')
  cp "$CFG" "$T/commit.cfg"; cp "$(lone_backup)" "$T/commit.bak"; mode_c=$(mode "$CFG")
  wreset
  printf '%s\n' '{"packages":[{"user_id":0,"package_name":"org.example.camera","enabled":true,"mount_dirs":["DCIM"]}],"mount_dirs_templates":[{"name":"Fictional"}],"version":2}' > "$NEWF"
  stage_apply "$(hsha "$CFG")"
  keys_a=$(printf '%s\n' "$OUT" | sed 's/^BACKUP=.*/BACKUP=*/')
  check "parity: both exit 0" test "$rc_c:$RC" = 0:0
  check "parity: same file" cmp -s "$T/commit.cfg" "$CFG"
  check "parity: same backup" cmp -s "$T/commit.bak" "$(lone_backup)"
  check "parity: same mode" test "$mode_c" = "$(mode "$CFG")"
  check "parity: same output keys and NEW_SHA" test "$keys_c" = "$keys_a"
  ok "commit equals stage-begin, stage-append and apply byte for byte"
}

t_commit_short_input() {
  wreset
  commit_new "$(hsha "$CFG")" $(($(bytes "$NEWF") + 7))
  check "short: exit 1" test "$RC" = 1
  check "short: size mismatch" matches '^ERROR=size mismatch'
  check "short: not a conflict" lacks 'CONFLICT'
  check "short: nothing written" untouched
  ok "commit with fewer bytes than announced writes nothing"
}

t_commit_bad_shape() {
  wreset
  printf '%s' '[{"packages":[]}]' > "$NEWF"
  commit_new "$(hsha "$CFG")"
  check "shape: exit 1" test "$RC" = 1
  check "shape: ERROR" matches '^ERROR=staged file is not a JSON object'
  check "shape: nothing written" untouched
  : > "$NEWF"
  commit_new "$(hsha "$CFG")"
  check "empty: ERROR" matches '^ERROR=staged file is empty'
  check "empty: nothing written" untouched
  ok "commit refuses an empty or non-object file"
}

t_commit_usage() {
  wreset
  OUT=$(sirm commit "$(hsha "$CFG")" < "$NEWF"); RC=$?
  check "usage: exit 1" test "$RC" = 1
  check "usage: ERROR" matches '^ERROR=usage: commit'
  check "usage: nothing written" untouched
  ok "commit without a byte count is a usage error"
}

t_copy_fails() {
  wreset
  : > "$STUB/cp.fail"
  commit_new "$(hsha "$CFG")"
  check "short write: exit 1" test "$RC" = 1
  check "short write: ERROR" matches '^ERROR=cannot write'
  check "short write: file unchanged" cmp -s "$CFG" "$OLDF"
  check "short write: temp file removed" test ! -e "$TMPF"
  check "short write: never renamed" test ! -e "$STUB/mv.log"
  ok "a failed temp-file write leaves the file whole"
}

t_rename_fails() {
  wreset
  : > "$STUB/mv.fail"
  commit_new "$(hsha "$CFG")"
  check "rename: exit 1" test "$RC" = 1
  check "rename: ERROR" has 'ERROR=rename failed'
  check "rename: file unchanged" cmp -s "$CFG" "$OLDF"
  check "rename: temp file removed" test ! -e "$TMPF"
  check "rename: backup still there" test "$(nbackups)" = 1
  ok "a failed rename leaves the file whole"
}

t_commit_no_file_yet() {
  wreset
  rm -f "$CFG"
  commit_new none
  check "new file: OK" has 'OK=1'
  check "new file: no BACKUP" lacks '^BACKUP='
  check "new file: written" cmp -s "$CFG" "$NEWF"
  check "new file: default label" grep -qsx "u:object_r:adb_data_file:s0 $TMPF" "$STUB/chcon.log"
  check "new file: mode 600" test "$(mode "$CFG")" = 600
  ok "commit with SHA none creates a missing file"
}

# The file keeps its permission bits (Storage Isolation creates it 666); backups stay 600.
t_commit_keeps_mode() {
  for m in 666 644; do
    wreset
    chmod "$m" "$CFG"
    commit_new "$(hsha "$CFG")"
    check "keep mode $m: OK" has 'OK=1'
    check "keep mode $m: file mode" test "$(mode "$CFG")" = "$m"
    check "keep mode $m: backup mode 600" test "$(mode "$(lone_backup)")" = 600
    check "keep mode $m: chown root:root" grep -qsx "0:0 $TMPF" "$STUB/chown.log"
  done
  ok "commit keeps the file's mode"
}

t_commit_keeps_webui_stage() {
  wreset
  mkdir -p "$DDIR"
  printf '%s' 'eyJmaWN0aW9uYWwiOjF9' > "$DDIR/staging.json.b64"
  commit_new "$(hsha "$CFG")"
  check "webui stage: commit OK" has 'OK=1'
  check "webui stage: chunks kept" test "$(cat "$DDIR/staging.json.b64")" = eyJmaWN0aW9uYWwiOjF9
  ok "commit leaves a WebUI stage in progress alone"
}

t_stage_rules() {
  wreset
  OUT=$(sirm stage-append 'not base64!'); RC=$?
  check "chunk: exit 1" test "$RC" = 1
  check "chunk: ERROR" has 'ERROR=invalid base64 chunk'
  OUT=$(sirm apply "$(hsha "$CFG")" 10); RC=$?
  check "nothing staged: ERROR" has 'ERROR=nothing staged'
  check "nothing staged: file unchanged" cmp -s "$CFG" "$OLDF"
  ok "stage-append rejects a bad chunk; apply needs a stage"
}

t_restore() {
  wreset
  commit_new "$(hsha "$CFG")"
  b=$(lone_backup)
  cp "$CFG" "$OLDF"
  OUT=$(sirm restore "$b" 0000000000000000000000000000000000000000000000000000000000000000); RC=$?
  check "restore stale: CONFLICT" has 'CONFLICT=1'
  check "restore stale: file unchanged" cmp -s "$CFG" "$OLDF"
  check "restore stale: still one backup" test "$(nbackups)" = 1
  OUT=$(sirm restore "$b" "$(hsha "$CFG")"); RC=$?
  check "restore: OK" has 'OK=1'
  check "restore: old file back" cmp -s "$CFG" "$b"
  check "restore: backup of the replaced file" test "$(nbackups)" = 2
  OUT=$(sirm restore "$T/old.json" "$(hsha "$CFG")"); RC=$?
  check "restore outside backups: refused" has 'ERROR=not a backup file'
  ok "restore checks the SHA and backs up first"
}

write_cases() {
  t_commit_writes
  t_commit_stale_sha
  t_commit_changed_under_caller
  t_apply_stale_sha
  t_trailing_newline
  t_commit_equals_apply
  t_commit_short_input
  t_commit_bad_shape
  t_commit_usage
  t_copy_fails
  t_rename_fails
  t_commit_no_file_yet
  t_commit_keeps_mode
  t_commit_keeps_webui_stage
  t_stage_rules
  t_restore
}
