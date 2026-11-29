#!/usr/bin/env bash
# UI speed baseline: time the root commands behind the WebUI's actions on a rooted device.
# Usage: docs/evidence/ui-speed-baseline-2026-11-29.sh <adb serial>
#
# Read-only on the device except /data/local/tmp: it pushes a copy of module/bin/sirm.sh whose
# DATA_DIR points to /data/local/tmp/isola-bench, so nothing under /data/adb is written, and it
# never runs apply, restart, restore, force-stop or watch. It removes its files at the end.
# Run it on the owner's Pixel only with the owner's explicit go (AGENTS.md, Authority).
set -euo pipefail
serial=${1:?usage: $0 <adb serial>}
root=$(cd "$(dirname "$0")/../.." && pwd)
tmp=$(mktemp -d)
trap 'rm -rf "$tmp"' EXIT

sed 's|^DATA_DIR=.*|DATA_DIR=/data/local/tmp/isola-bench|' "$root/module/bin/sirm.sh" > "$tmp/sirm-bench.sh"
cat > "$tmp/bench.sh" <<'EOF'
ms() { echo $(( ($(date +%s%N) - $1) / 1000000 )); }
B=/data/local/tmp/sirm-bench.sh
echo "sdk=$(getprop ro.build.version.sdk) packages=$(pm list packages | wc -l) user=$(pm list packages -3 | wc -l)"
echo "dumpsys_package_bytes=$(su -c 'dumpsys package packages' | wc -c)"
for r in 1 2 3; do
  t=$(date +%s%N); for i in 1 2 3 4 5 6 7 8 9 10; do su -c true; done; echo "su_x10_ms=$(ms "$t")"
  t=$(date +%s%N); su -c 'dumpsys package packages >/dev/null'; echo "dumpsys_ms=$(ms "$t")"
done
for c in status read apps new-apps loaded backups; do
  line="$c"
  for r in 1 2 3; do
    t=$(date +%s%N); su -c "sh $B $c" > /data/local/tmp/isola-bench.out; line="$line $(ms "$t")"
  done
  echo "sirm_ms=$line bytes=$(wc -c < /data/local/tmp/isola-bench.out)"
done
rm -rf /data/local/tmp/isola-bench /data/local/tmp/isola-bench.out "$B" /data/local/tmp/isola-bench.sh
EOF
adb -s "$serial" push "$tmp/sirm-bench.sh" /data/local/tmp/sirm-bench.sh >/dev/null
adb -s "$serial" push "$tmp/bench.sh" /data/local/tmp/isola-bench.sh >/dev/null
adb -s "$serial" shell sh /data/local/tmp/isola-bench.sh
