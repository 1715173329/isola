#!/usr/bin/env bash
# Validation entry: run before reporting a change complete.
# Checks shell scripts, sirm.sh host tests, JavaScript syntax, JSON files, module.prop, and the build.
set -uo pipefail
cd "$(dirname "$0")/.." || exit 1

fail=0
step() { printf '== %s\n' "$1"; }
bad() { printf 'FAIL: %s\n' "$1"; fail=1; }

step "shellcheck (module scripts as POSIX sh; warnings and errors fail)"
if command -v shellcheck >/dev/null 2>&1; then
  shellcheck -S warning -s sh module/customize.sh module/action.sh module/service.sh module/bin/sirm.sh || bad shellcheck-module
  shellcheck -S warning build.sh scripts/check.sh tests/sirm/run.sh tests/sirm/write.sh tests/sirm/engine.sh || bad shellcheck-tools
else
  echo "skip: shellcheck not installed"
fi

step "sirm.sh host tests"
tests/sirm/run.sh || bad tests/sirm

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
if ! java -version >/dev/null 2>&1; then
  echo "skip: no JDK found (java -version failed); install JDK 17 to run it"
elif [ -z "${ANDROID_HOME:-${ANDROID_SDK_ROOT:-}}" ] && [ ! -f android/local.properties ]; then
  echo "skip: no Android SDK found (set ANDROID_HOME or write android/local.properties)"
else
  (cd android && ./gradlew --quiet --console=plain check) || bad gradle-check
fi

step "build"
./build.sh >/dev/null || bad build.sh

if [ "$fail" -eq 0 ]; then echo "OK"; else echo "FAILED"; fi
exit "$fail"
