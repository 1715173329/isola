#!/usr/bin/env bash
# Host tests for the shim (ADR-0004): the C filter, breaker and companion test with the
# host compiler, and the wire-format test on the JVM. Each skips when its tool is missing.
# Usage: tests/shim/run.sh
set -u
cd "$(dirname "$0")/../.." || exit 1

T=$(mktemp -d "${TMPDIR:-/tmp}/shim-test.XXXXXX") || exit 1
trap 'rm -rf "$T"' EXIT
fail=0

cc=${CC:-cc}
if command -v "$cc" >/dev/null 2>&1; then
  if "$cc" -std=c11 -Wall -Wextra -Werror -o "$T/policy_test" \
      tests/shim/policy_test.c shim/native/policy.c shim/native/companion.c; then
    TMPDIR=$T "$T/policy_test" || fail=1
  else
    echo "FAIL: policy_test did not compile"; fail=1
  fi
else
  echo "skip: no host C compiler ($cc)"
fi

if command -v javac >/dev/null 2>&1 && javac -version >/dev/null 2>&1; then
  mkdir -p "$T/classes"
  if javac --release 11 -Xlint:all -Werror -d "$T/classes" \
      shim/java/io/github/nongfsq/isola/shim/ListSlice.java tests/shim/WireFormatTest.java; then
    java -cp "$T/classes" io.github.nongfsq.isola.shim.WireFormatTest || fail=1
  else
    echo "FAIL: WireFormatTest did not compile"; fail=1
  fi
else
  echo "skip: no JDK for the wire-format test"
fi

exit "$fail"
