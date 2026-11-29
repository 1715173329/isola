#!/usr/bin/env bash
# Build the flashable module zip into dist/ (packaging: ADR-0003).
#
#   ./build.sh               build the app with Gradle (debug key) and put it in the zip
#   ./build.sh --no-apk      module/ alone, as in 2.x (no JDK or Android SDK needed)
#   ./build.sh --apk FILE    put an APK built elsewhere (an owner-signed release) in the zip
#
# The APK lands in the zip as isola.apk, next to module.prop. customize.sh installs it,
# and action.sh is the fallback. Its versionCode and versionName must match module.prop.
# DIST_DIR (default dist) picks the output folder; the host tests use it.
set -euo pipefail
cd "$(dirname "$0")"

mode=gradle
apk=
case "${1:-}" in
  "") ;;
  --no-apk) mode=none ;;
  --apk)
    mode=given
    apk=${2:?--apk needs a file}
    [ -f "$apk" ] || { echo "build.sh: no such APK: $apk" >&2; exit 2; }
    ;;
  *) echo "usage: build.sh [--no-apk | --apk FILE]" >&2; exit 2 ;;
esac

version=$(sed -n 's/^version=//p' module/module.prop)
version_code=$(sed -n 's/^versionCode=//p' module/module.prop)
dist=${DIST_DIR:-dist}
mkdir -p "$dist"
out_abs="$(cd "$dist" && pwd)/Isola-${version}.zip"
out=$out_abs
[ "$dist" = dist ] && out="dist/Isola-${version}.zip"

# aapt2 from the newest build-tools in the SDK, to check the APK's version.
find_aapt2() {
  local sdk=${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}
  if [ -z "$sdk" ] && [ -f android/local.properties ]; then
    sdk=$(sed -n 's/^sdk\.dir=//p' android/local.properties)
  fi
  [ -n "$sdk" ] || return 1
  find "$sdk/build-tools" -maxdepth 2 -name aapt2 -type f 2>/dev/null | sort -V | tail -n 1
}

if [ "$mode" = gradle ]; then
  (cd android && ./gradlew --quiet --console=plain :app:assembleDebug)
  apk=android/app/build/outputs/apk/debug/app-debug.apk
fi

# The APK must be the app of this module: same package and version as module.prop,
# no INTERNET permission (AGENTS.md), and, once it bundles sirm.sh (NA2), the same
# sirm.sh as module/bin (ADR-0002).
check_apk() {
  local aapt2 badging perms want
  aapt2=$(find_aapt2 || true)
  if [ -n "$aapt2" ]; then
    badging=$("$aapt2" dump badging "$apk")
    badging=${badging%%$'\n'*}
    want="name='io.github.nongfsq.isola' versionCode='${version_code}' versionName='${version#v}'"
    case "$badging" in
      *"$want"*) ;;
      *) echo "build.sh: $apk does not match module.prop ($want): $badging" >&2; return 1 ;;
    esac
    perms=$("$aapt2" dump permissions "$apk")
    case "$perms" in
      *"'android.permission.INTERNET'"*)
        echo "build.sh: $apk declares android.permission.INTERNET" >&2; return 1 ;;
    esac
  else
    echo "build.sh: warning: no aapt2 found, APK version and permissions not checked" >&2
  fi
  if unzip -l "$apk" assets/sirm/sirm.sh >/dev/null 2>&1; then
    if ! unzip -p "$apk" assets/sirm/sirm.sh | cmp -s - module/bin/sirm.sh; then
      echo "build.sh: the APK's assets/sirm/sirm.sh differs from module/bin/sirm.sh" >&2
      return 1
    fi
  fi
}
[ -z "$apk" ] || check_apk

rm -f "$out_abs"
(cd module && zip -qr -X "$out_abs" . -x '.*' -x '*/.*')
if [ -n "$apk" ]; then
  stage=$(mktemp -d "${TMPDIR:-/tmp}/isola-build.XXXXXX")
  trap 'rm -rf "$stage"' EXIT
  cp "$apk" "$stage/isola.apk"
  # -0: an APK is already compressed, and stored entries unzip faster on the phone.
  (cd "$stage" && zip -q -X -0 "$out_abs" isola.apk)
fi
echo "$out"
unzip -l "$out"
