#!/system/bin/sh
# Differential test of the rule-file writers (ADR-0002 Amendment 1), run as root on
# the AVD under Android's mksh: for every case, the same starting tree goes to
# `sirm.sh commit` and to the Kotlin writer (:root's InProcessRuleWriter, through
# app_process and WriterDiffMainKt), and the two results must be the same: the reply and
# exit code, the CommitOutcome each RuleWriter reports (SirmRuleWriter's reading of the
# sirm.sh reply, and InProcessRuleWriter's own), and every file and directory
# under the tree with its bytes, mode, owner and SELinux label, and each backup's times
# to the microsecond.
#
# Every path is under <dir>/work; nothing under /data/adb is read or written. Fictional
# data only. tests/kwriter/run-avd.sh pushes this file, sirm.sh, kwriter.jar (built by
# `android/gradlew :root:kwriterDexJar` from :root's release classes) and the
# fixtures, then runs:  su -c 'sh <dir>/diff.sh <dir>'
#
# Output: one "PASS <case>" or "FAIL <case>" line per case (with the diff), then
# "RESULT pass=<n> fail=<n>", then the timing lines of the bench.

D=${1:?usage: diff.sh <dir>}
FX=$D/fixtures
W=$D/work
KW=$D/kwriter.jar
SI_REL=data/adb/storage-isolation
CFG_REL=$SI_REL/configuration.json
DATA_REL=data/adb/storage_isolation_rule_manager
T0='2026-01-02 03:04:05.123456789'
PASS=0
FAIL=0
FAILED=

kw() { CLASSPATH=$KW app_process /system/bin io.github.nongfsq.isola.root.writer.WriterDiffMainKt "$@"; }
sha() { sha256sum "$1" | cut -d' ' -f1; }
us() { sed 's/\(\.[0-9]\{6\}\)[0-9]\{3\}/\1/'; }
len() { wc -c < "$1" | tr -d ' '; }

# ---- starting trees -----------------------------------------------------------
# base: the rule file as an Isola write leaves it: root:root 600, adb_data_file, a
# fixed time. No data dir yet, so every case is also a first run unless it adds one.
base() {
  mkdir -p "$1/$SI_REL"
  cp "$FX/old.json" "$1/$CFG_REL"
  chown 0:0 "$1/$CFG_REL"
  chmod 600 "$1/$CFG_REL"
  chcon u:object_r:adb_data_file:s0 "$1/$CFG_REL"
  touch -d "$T0" "$1/$CFG_REL"
}
bare() { mkdir -p "$1/$SI_REL"; }
dirs755() {
  base "$1"
  mkdir -p "$1/$DATA_REL/backups"
  chmod 755 "$1/$DATA_REL" "$1/$DATA_REL/backups"
}
label_custom() { base "$1"; chcon u:object_r:system_data_file:s0 "$1/$CFG_REL"; }
owner_mode() { base "$1"; chown 1000:1000 "$1/$CFG_REL"; chmod 644 "$1/$CFG_REL"; touch -d "$T0" "$1/$CFG_REL"; }
# the file keeps its permission bits: 666 as Storage Isolation creates it; 600 where
# `stat -c %a` is not three digits (a special bit, or no owner bits)
mode666() { base "$1"; chmod 666 "$1/$CFG_REL"; touch -d "$T0" "$1/$CFG_REL"; }
mode4666() { base "$1"; chmod 4666 "$1/$CFG_REL"; touch -d "$T0" "$1/$CFG_REL"; }
mode044() { base "$1"; chmod 044 "$1/$CFG_REL"; touch -d "$T0" "$1/$CFG_REL"; }
stale_tmp() {
  base "$1"
  printf 'half a file' > "$1/$SI_REL/.configuration.json.sirm-tmp"
  chown 1000:1000 "$1/$SI_REL/.configuration.json.sirm-tmp"
}
# backups named for the next 20 seconds, so the new one needs the -1 suffix
collide() {
  dirs755 "$1"
  now=$(date +%s)
  i=0
  while [ $i -lt 20 ]; do
    f=$1/$DATA_REL/backups/configuration-$(date -d "@$((now + i))" +%Y%m%d-%H%M%S).json
    printf 'x' > "$f"
    touch -d '2025-06-01 00:00:00' "$f"
    i=$((i + 1))
  done
}
# 31 old backups: 26 newer than the rule file, 5 older with the same time. With the
# new one that is 32; ls -1t keeps 30 and drops the two last by name among the tied.
prune() {
  dirs755 "$1"
  i=1
  while [ $i -le 31 ]; do
    f=$1/$DATA_REL/backups/configuration-old$(printf %02d $i).json
    printf 'backup %s\n' "$i" > "$f"
    chmod 600 "$f"
    if [ $i -le 5 ]; then touch -d '2025-01-01 00:00:00' "$f"; else touch -d "2026-03-01 00:$(printf %02d $i):00.5" "$f"; fi
    i=$((i + 1))
  done
}
# 30 backups newer than the rule file: the new backup has the oldest time and goes at once
prune_self() {
  dirs755 "$1"
  i=1
  while [ $i -le 30 ]; do
    f=$1/$DATA_REL/backups/configuration-new$(printf %02d $i).json
    printf 'backup %s\n' "$i" > "$f"
    touch -d "2026-03-01 01:$(printf %02d $i):00" "$f"
    i=$((i + 1))
  done
}
# Failure injection: an immutable file or directory refuses changes even to root.
fail_tmp() { base "$1"; chattr +i "$1/$SI_REL"; }
fail_rename() { base "$1"; chattr +i "$1/$CFG_REL"; }
fail_backup() { dirs755 "$1"; chattr +i "$1/$DATA_REL/backups"; }
fail_datadir() { base "$1"; printf 'not a directory' > "$1/$DATA_REL"; }

# ---- one case -----------------------------------------------------------------
# snap <root> <rc file> <out file> <before> <after> <outcome file>: everything the comparison sees
snap() {
  r=$1
  echo "rc=$(cat "$2")"
  sed -e "s|$r|\$R|g" -e 's/configuration-[0-9]\{8\}-[0-9]\{6\}/configuration-TS/g' "$3" | sed 's/^/out: /'
  sed -e "s|$r|\$R|g" -e 's/configuration-[0-9]\{8\}-[0-9]\{6\}/configuration-TS/g' "$6" | sed 's/^/outcome: /'
  # a new backup's name is local time within the run
  for ts in $(grep -o 'configuration-[0-9]\{8\}-[0-9]\{6\}' "$3"); do
    t=${ts#configuration-}
    if [ "$(printf '%s\n%s\n%s\n' "$4" "$t" "$5" | sort | sed -n 2p)" = "$t" ]; then echo "ts: in window"; else echo "ts: $t outside $4..$5"; fi
  done
  (
    cd "$r" || exit 1
    find . | while read -r f; do
      n=$(printf '%s' "$f" | sed 's/configuration-[0-9]\{8\}-[0-9]\{6\}/configuration-TS/')
      l=$(ls -Zd "$f" | cut -d' ' -f1)
      if [ -d "$f" ]; then
        echo "d $n $(stat -c '%a %u:%g' "$f") $l"
      else
        extra=
        # java.nio, the only way to set times from the root process, keeps microseconds
        case "$f" in */backups/*) extra=" m=$(stat -c %y "$f" | us) a=$(stat -c %x "$f" | us)" ;; esac
        echo "f $n $(stat -c '%a %u:%g %s' "$f") $l $(sha "$f")$extra"
      fi
    done | LC_ALL=C sort
  )
}

# run_case <name> <setup> <sha> <len> <input>
#   sha: a literal, =cfg (sha256 of the starting rule file), =CFG (the same in uppercase),
#        or =old (sha256 of fixtures/old.json, for a tree without a rule file)
#   len: a literal, =len (the input's size), =len-1, =len+1, or =0len (with a leading zero)
run_case() {
  name=$1 setup=$2 shaarg=$3 lenarg=$4 in=$FX/$5
  for w in sirm kw; do
    R=$W/$name/$w
    mkdir -p "$R/data/adb"
    $setup "$R"
    case "$shaarg" in
      =cfg) s=$(sha "$R/$CFG_REL") ;;
      =CFG) s=$(sha "$R/$CFG_REL" | tr a-f A-F) ;;
      =old) s=$(sha "$FX/old.json") ;;
      *) s=$shaarg ;;
    esac
    n=$(len "$in")
    case "$lenarg" in
      =len) l=$n ;;
      =len-1) l=$((n - 1)) ;;
      =len+1) l=$((n + 1)) ;;
      =0len) l=0$n ;;
      *) l=$lenarg ;;
    esac
    before=$(date +%Y%m%d-%H%M%S)
    if [ "$w" = sirm ]; then
      SIRM_TEST_ROOT=$R sh "$D/sirm.sh" commit "$s" "$l" < "$in" > "$R.out" 2> "$R.err"
      echo $? > "$R.rc"
      after=$(date +%Y%m%d-%H%M%S)
      # what SirmRuleWriter reports for this reply
      kw outcome "$(cat "$R.rc")" < "$R.out" > "$R.outcome" 2>> "$R.err"
    else
      kw commit "$R" "$s" "$l" "$R.outcome" < "$in" > "$R.out" 2> "$R.err"
      echo $? > "$R.rc"
      after=$(date +%Y%m%d-%H%M%S)
    fi
    chattr -R -i "$R" 2> /dev/null
    snap "$R" "$R.rc" "$R.out" "$before" "$after" "$R.outcome" > "$R.snap"
  done
  if cmp -s "$W/$name/sirm.snap" "$W/$name/kw.snap"; then
    PASS=$((PASS + 1))
    echo "PASS $name: $(grep -c . "$W/$name/kw.snap") lines; $(grep '^outcome:' "$W/$name/kw.snap" | sed 's/^outcome: //' | cut -c1-90)"
  else
    FAIL=$((FAIL + 1))
    FAILED="$FAILED $name"
    echo "FAIL $name"
    diff "$W/$name/sirm.snap" "$W/$name/kw.snap" | sed 's/^/  /'
    [ -s "$W/$name/kw.err" ] && sed 's/^/  kw stderr: /' "$W/$name/kw.err" | head -n 5
  fi
}

rm -rf "$W"
mkdir -p "$W"
echo "shell: $(readlink /system/bin/sh) ${KSH_VERSION:-?}; id: $(id -u); sdk: $(getprop ro.build.version.sdk); context: $(cat /proc/self/attr/current 2>/dev/null | tr -d '\0'); TZ: $(date +%Z)"
echo "mount: $(grep ' /data ' /proc/mounts | head -n 1)"

# success
run_case ok_newline base =cfg =len new-nl.json
run_case ok_no_newline base =cfg =len new.json
run_case ok_trailing_blanks base =cfg =len new-blanks.json
run_case ok_sample base =cfg =len sample-configuration.json
run_case ok_pretty_2space base =cfg =len pretty-2space.json
run_case ok_crlf_tabs base =cfg =len pretty-crlf-tabs.json
run_case ok_same_bytes base =cfg =len old.json
run_case ok_nul_byte base =cfg =len nul.json
run_case ok_dirs_755 dirs755 =cfg =len new-nl.json
run_case ok_label_custom label_custom =cfg =len new-nl.json
run_case ok_owner_mode owner_mode =cfg =len new-nl.json
run_case ok_mode_666 mode666 =cfg =len new-nl.json
run_case ok_mode_4666 mode4666 =cfg =len new-nl.json
run_case ok_mode_044 mode044 =cfg =len new-nl.json
run_case ok_stale_tmp stale_tmp =cfg =len new-nl.json
run_case ok_name_collision collide =cfg =len new-nl.json
run_case ok_prune prune =cfg =len new-nl.json
run_case ok_prune_self prune_self =cfg =len new-nl.json
# a missing file
run_case missing_none bare none =len new-nl.json
run_case missing_with_sha bare =old =len new-nl.json
# conflicts
run_case conflict_stale base 0000000000000000000000000000000000000000000000000000000000000000 =len new-nl.json
run_case conflict_uppercase base =CFG =len new-nl.json
run_case conflict_none base none =len new-nl.json
# size and usage
run_case size_short base =cfg =len-1 new-nl.json
run_case size_long base =cfg =len+1 new-nl.json
run_case size_leading_zero base =cfg =0len new-nl.json
run_case usage_no_sha base '' =len new-nl.json
run_case usage_len_text base =cfg 12a new-nl.json
run_case usage_no_len base =cfg '' new-nl.json
# shape
run_case shape_empty base =cfg 0 empty.json
run_case shape_array base =cfg =len array.json
run_case shape_leading_space base =cfg =len lead-space.json
run_case shape_trailing_comma base =cfg =len trailing-comma.json
run_case shape_formfeed base =cfg =len formfeed.json
run_case shape_no_packages base =cfg =len no-packages.json
run_case shape_no_templates base =cfg =len no-templates.json
run_case shape_escapes_leading_space base =cfg =len escapes.json
# failures
run_case fail_temp_write fail_tmp =cfg =len new-nl.json
run_case fail_rename fail_rename =cfg =len new-nl.json
run_case fail_backup fail_backup =cfg =len new-nl.json
run_case fail_data_dir fail_datadir =cfg =len new-nl.json

echo "RESULT pass=$PASS fail=$FAIL${FAILED:+ failed:$FAILED}"

# ---- bench --------------------------------------------------------------------
stats() { sort -n | awk '{ a[NR] = $1 } END { print "n " NR ", min " a[1] ", median " a[int((NR + 1) / 2)] ", p95 " a[int(NR * 0.95 + 0.5)] ", max " a[NR] }'; }
B=$W/bench
rm -rf "$B"
mkdir -p "$B/sirm/data/adb" "$B/kw/data/adb"
base "$B/sirm"
base "$B/kw"
i=0
while [ $i -lt 30 ]; do
  if [ $((i % 2)) = 0 ]; then f=$FX/new-nl.json; else f=$FX/old.json; fi
  s=$(sha "$B/sirm/$CFG_REL")
  t=$(date +%s%N)
  SIRM_TEST_ROOT=$B/sirm sh "$D/sirm.sh" commit "$s" "$(len "$f")" < "$f" > /dev/null || echo "sirm run $i failed"
  echo $((($(date +%s%N) - t) / 1000))
  i=$((i + 1))
done > "$B/sirm.us"
echo "BENCH sirm.sh commit, us, one sh per commit: $(stats < "$B/sirm.us")"
kw bench "$B/kw" 100 "$FX/new-nl.json" "$FX/old.json" > "$B/kw.us" 2> "$B/kw.err" || { echo "kw bench failed"; cat "$B/kw.err"; }
echo "BENCH (kotlin: InProcessRuleWriter.commit, the RuleWriter call RootOps makes)"
echo "BENCH kotlin first commit in a new process (cold), us: $(head -n 1 "$B/kw.us")"
echo "BENCH kotlin commits 11-100 in one process (warm), us: $(sed -n '11,100p' "$B/kw.us" | stats)"
echo "BENCH kotlin all 100, us: $(stats < "$B/kw.us")"
echo "BENCH backups kept: sirm $(ls "$B/sirm/$DATA_REL/backups" | wc -l), kotlin $(ls "$B/kw/$DATA_REL/backups" | wc -l)"
