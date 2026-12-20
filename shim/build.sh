#!/usr/bin/env bash
# Build the shim (ADR-0004) into build/shim/: arm64-v8a.so (NDK clang, -Werror, stripped)
# and shim.dex (javac --release 11 against android.jar, then d8).
#
# Finds the SDK from ANDROID_HOME, ANDROID_SDK_ROOT or android/local.properties, and the NDK
# from ANDROID_NDK_HOME or the newest <sdk>/ndk/*. Exits 3 with "skip: no NDK" (or no
# javac, d8 or android.jar) when a tool is missing, so check.sh can skip it.
# SHIM_OUT (default build/shim) picks the output folder.
set -euo pipefail
cd "$(dirname "$0")/.."

out=${SHIM_OUT:-build/shim}

skip() { echo "skip: $1"; exit 3; }

sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
if [ -z "$sdk" ] && [ -f android/local.properties ]; then
  sdk=$(sed -n 's/^sdk\.dir=//p' android/local.properties)
fi
ndk=${ANDROID_NDK_HOME:-}
if [ -z "$ndk" ] && [ -n "$sdk" ] && [ -d "$sdk/ndk" ]; then
  ndk=$(find "$sdk/ndk" -mindepth 1 -maxdepth 1 -type d | sort -V | tail -n 1)
fi
[ -n "$ndk" ] && [ -d "$ndk" ] || skip "no NDK"
bin=$(find "$ndk/toolchains/llvm/prebuilt" -mindepth 2 -maxdepth 2 -name bin -type d 2>/dev/null | head -n 1)
[ -n "$bin" ] && [ -x "$bin/aarch64-linux-android30-clang" ] || skip "no NDK (no aarch64 clang in $ndk)"
jar=$(find "$sdk/platforms" -mindepth 2 -maxdepth 2 -name android.jar 2>/dev/null | sort -V | tail -n 1)
[ -n "$jar" ] || skip "no android.jar in $sdk/platforms"
d8=$(find "$sdk/build-tools" -mindepth 2 -maxdepth 2 -name d8 -type f 2>/dev/null | sort -V | tail -n 1)
[ -n "$d8" ] || skip "no d8 in $sdk/build-tools"
command -v javac >/dev/null 2>&1 && javac -version >/dev/null 2>&1 || skip "no javac"

work=$(mktemp -d "${TMPDIR:-/tmp}/isola-shim.XXXXXX")
trap 'rm -rf "$work"' EXIT
mkdir -p "$out" "$work/classes" "$work/dex"

# Avoid native TLS lookups that can crash system_server under Zygisk.
"$bin/aarch64-linux-android30-clang" -std=c11 -O2 -Wall -Wextra -Werror -fPIC -shared \
  -fvisibility=hidden -femulated-tls -Wl,--gc-sections -Wl,-z,max-page-size=16384 \
  -o "$work/arm64-v8a.so" shim/native/shim.c shim/native/policy.c shim/native/companion.c -llog -ldl
"$bin/llvm-strip" --strip-unneeded "$work/arm64-v8a.so"

# shellcheck disable=SC2046 # the source list has no spaces
javac --release 11 -Xlint:all -Xlint:-options -Werror -classpath "$jar" -d "$work/classes" \
  $(find shim/java -name '*.java' | sort)
# shellcheck disable=SC2046
"$d8" --release --min-api 30 --lib "$jar" --output "$work/dex" $(find "$work/classes" -name '*.class' | sort)

cp "$work/arm64-v8a.so" "$out/arm64-v8a.so"
cp "$work/dex/classes.dex" "$out/shim.dex"
echo "shim: $(basename "$ndk") $(wc -c < "$out/arm64-v8a.so" | tr -d ' ') B so, $(wc -c < "$out/shim.dex" | tr -d ' ') B dex -> $out"
