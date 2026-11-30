#!/usr/bin/env bash
# Validation entry: run before reporting a change complete.
# Checks shell scripts, sirm.sh and packaging host tests, JavaScript syntax, JSON files,
# module.prop, the Android app, and the module zip with the APK in it.
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

fail=0
step() { printf '== %s\n' "$1"; }
bad() { printf 'FAIL: %s\n' "$1"; fail=1; }

step "shellcheck (module scripts as POSIX sh; warnings and errors fail)"
if command -v shellcheck >/dev/null 2>&1; then
  shellcheck -S warning -s sh module/customize.sh module/action.sh module/service.sh module/bin/sirm.sh module/bin/install-app.sh || bad shellcheck-module
  shellcheck -S warning build.sh scripts/check.sh tests/sirm/run.sh tests/sirm/write.sh tests/sirm/engine.sh tests/sirm/notify.sh tests/packaging/run.sh || bad shellcheck-tools
else
  echo "skip: shellcheck not installed"
fi

step "sirm.sh host tests"
tests/sirm/run.sh || bad tests/sirm

step "packaging host tests (build.sh, install-app.sh, customize.sh, action.sh)"
tests/packaging/run.sh || bad tests/packaging

step "node --check (WebUI and desktop mock)"
for f in module/webroot/app.js dev/mock.js; do
  node --check "$f" || bad "$f"
done

step "JSON validity"
for f in dev/sample-configuration.json design/artifact/project/canvas.json; do
  python3 -I -m json.tool "$f" >/dev/null || bad "$f"
done

step "module.prop fields"
for k in id name version versionCode author description; do
  grep -q "^$k=" module/module.prop || bad "module.prop missing $k"
done

# Native app (android/): :core JVM tests, Android lint, ktlint, detekt, no-INTERNET.
step "gradle check (android/)"
android=0
if ! java -version >/dev/null 2>&1; then
  echo "skip: no JDK found (java -version failed); install JDK 17 to run it"
elif [ -z "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}" ] && [ ! -f android/local.properties ]; then
  echo "skip: no Android SDK found (set ANDROID_HOME or write android/local.properties)"
else
  android=1
  (cd android && ./gradlew --quiet --console=plain check) || bad gradle-check
fi

# Packaging (ADR-0003): with the toolchain, the zip carries the debug APK, and build.sh
# checks its version, permissions and bundled sirm.sh. Without it, module/ alone.
# The check builds into a temp folder, never dist/: dist/ holds deliberate builds, and a
# release zip there must not be overwritten by a later check run.
check_dist=$(mktemp -d "${TMPDIR:-/tmp}/isola-check-dist.XXXXXX")
if [ "$android" -eq 1 ]; then
  step "build (module zip with the APK)"
  DIST_DIR=$check_dist ./build.sh >/dev/null || bad build.sh
  zip_file=$check_dist/Isola-$(sed -n 's/^version=//p' module/module.prop).zip
  unzip -l "$zip_file" isola.apk >/dev/null 2>&1 || bad "isola.apk missing from $zip_file"
else
  step "build (module zip without the APK; no Android toolchain)"
  DIST_DIR=$check_dist ./build.sh --no-apk >/dev/null || bad build.sh
fi
rm -rf "$check_dist"

if [ "$fail" -eq 0 ]; then echo "OK"; else echo "FAILED"; fi
exit "$fail"
