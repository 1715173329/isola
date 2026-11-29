#!/system/bin/sh
# NA1.a AVD check: one `sirm.sh commit` run under Android's mksh, as root, against a
# temporary tree. SIRM_TEST_ROOT keeps every path under /data/local/tmp/na1a-sirm; nothing
# under /data/adb is read or written. Fictional data only.
# Host side:
#   adb -s emulator-5554 push module/bin/sirm.sh docs/evidence/na1a-sirm-commit-2026-11-29.sh /data/local/tmp/na1a-sirm/
#   adb -s emulator-5554 shell su -c 'sh /data/local/tmp/na1a-sirm/na1a-sirm-commit-2026-11-29.sh'
#   adb -s emulator-5554 shell su -c 'rm -rf /data/local/tmp/na1a-sirm'
D=/data/local/tmp/na1a-sirm
R=$D/root
SI=$R/data/adb/storage-isolation
CFG=$SI/configuration.json
BK=$R/data/adb/storage_isolation_rule_manager/backups
sirm() { SIRM_TEST_ROOT=$R sh "$D/sirm.sh" "$@"; }
sha() { sha256sum "$1" | cut -d' ' -f1; }
len() { wc -c < "$1" | tr -d ' '; }
res() { if "$@"; then echo "PASS"; else echo "FAIL"; fi; }

reset() {
  rm -rf "$R"
  mkdir -p "$SI"
  printf '%s' '{"packages":[{"user_id":0,"package_name":"org.example.notes","enabled":true}],"mount_dirs_templates":[]}' > "$CFG"
  chown 0:0 "$CFG"; chmod 600 "$CFG"; chcon u:object_r:adb_data_file:s0 "$CFG"
  cp "$CFG" "$D/old.json"
}
printf '%s\n' '{"packages":[{"user_id":0,"package_name":"org.example.notes","enabled":false},{"user_id":0,"package_name":"org.example.camera","enabled":true}],"mount_dirs_templates":[]}' > "$D/new.json"

echo "shell: $(readlink /system/bin/sh) ${KSH_VERSION:-?}; id: $(id -u); sdk: $(getprop ro.build.version.sdk)"

echo "== 1 commit"
reset
sirm commit "$(sha "$CFG")" "$(len "$D/new.json")" < "$D/new.json"; echo "exit=$?"
echo "file: $(ls -lZ "$CFG" | awk '{ print $1, $3, $4, $5 }')"
echo "installed = input (trailing newline kept): $(res cmp -s "$CFG" "$D/new.json")"
echo "backup = old file: $(res cmp -s "$(ls -1 "$BK"/configuration-*.json | head -n 1)" "$D/old.json")"
echo "no temp file: $(res test "$(ls -A "$SI")" = configuration.json)"
cp "$CFG" "$D/commit.out"

echo "== 2 stale SHA"
sirm commit 0000000000000000000000000000000000000000000000000000000000000000 "$(len "$D/old.json")" < "$D/old.json"; echo "exit=$?"
echo "file unchanged: $(res cmp -s "$CFG" "$D/commit.out")"

echo "== 3 stage-begin, stage-append, apply"
reset
sirm stage-begin >/dev/null
# 60-character chunks (toybox has no fold)
b=$(base64 -w 0 "$D/new.json")
i=1
while c=$(printf '%s' "$b" | cut -c "$i-$((i + 59))"); [ -n "$c" ]; do
  sirm stage-append "$c" >/dev/null
  i=$((i + 60))
done
sirm apply "$(sha "$CFG")" "$(len "$D/new.json")"; echo "exit=$?"
echo "same file as commit: $(res cmp -s "$CFG" "$D/commit.out")"

echo "== 4 commit cost, 20 runs"
reset
i=0
while [ $i -lt 20 ]; do
  if [ $((i % 2)) = 0 ]; then f=$D/new.json; else f=$D/old.json; fi
  s=$(sha "$CFG")
  t=$(date +%s%N)
  sirm commit "$s" "$(len "$f")" < "$f" > /dev/null || echo "run $i failed"
  echo $((($(date +%s%N) - t) / 1000000))
  i=$((i + 1))
done | sort -n | awk '{ a[NR] = $1 } END { print "ms: min " a[1] ", median " a[int((NR + 1) / 2)] ", p95 " a[int(NR * 0.95)] ", max " a[NR] }'
