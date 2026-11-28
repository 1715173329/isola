#!/usr/bin/env bash
# Build the flashable module zip into dist/.
set -euo pipefail
cd "$(dirname "$0")"
version=$(sed -n 's/^version=//p' module/module.prop)
out="dist/Isola-${version}.zip"
mkdir -p dist
rm -f "$out"
(cd module && zip -qr -X "../$out" . -x '.*' -x '*/.*')
echo "$out"
unzip -l "$out"
