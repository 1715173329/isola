#!/usr/bin/env bash
# Host tests for packaging (ADR-0003): build.sh's zip layout and APK checks,
# install-app.sh against a stub pm, and the customize.sh and action.sh hooks.
# Module scripts run under a POSIX shell (dash if installed). No device, no Gradle:
# a fake aapt2 in a fake SDK stands in for the real one. Fictional data only.
# Usage: tests/packaging/run.sh   (PKG_SH=mksh tests/packaging/run.sh to pick a shell)
set -u
cd "$(dirname "$0")/../.." || exit 1
ROOT=$PWD
SH=${PKG_SH:-$(command -v dash || echo sh)}
INSTALL=$ROOT/module/bin/install-app.sh
VERSION=$(sed -n 's/^version=//p' module/module.prop)
CODE=$(sed -n 's/^versionCode=//p' module/module.prop)

T=$(mktemp -d "${TMPDIR:-/tmp}/pkg-test.XXXXXX") || exit 1
trap 'rm -rf "$T"' EXIT
export T

pass=0
fail=0
casefail=0
OUT=
RC=0
has() { printf '%s\n' "$OUT" | grep -qF -- "$1"; }
lacks() { ! printf '%s\n' "$OUT" | grep -qF -- "$1"; }
rc_is() { [ "$RC" -eq "$1" ]; }
check() {
  name=$1; shift
  if "$@"; then pass=$((pass + 1)); else fail=$((fail + 1)); casefail=$((casefail + 1)); printf 'FAIL: %s (rc %s)\n--- output:\n%s\n---\n' "$name" "$RC" "$OUT"; fi
}
ok() {
  if [ "$casefail" -eq 0 ]; then printf 'ok   %s\n' "$1"; else printf 'FAIL %s\n' "$1"; fi
  casefail=0
}

# --- build.sh ------------------------------------------------------------------

# A fake SDK whose aapt2 prints $T/badging.txt and $T/perms.txt.
SDK=$T/sdk
mkdir -p "$SDK/build-tools/99.0.0"
cat > "$SDK/build-tools/99.0.0/aapt2" <<'S'
#!/bin/sh
case "$1 $2" in
  "dump badging") cat "$T/badging.txt" ;;
  "dump permissions") cat "$T/perms.txt" ;;
  *) exit 1 ;;
esac
S
chmod +x "$SDK/build-tools/99.0.0/aapt2"
good_badging() {
  printf "package: name='io.github.nongfsq.isola' versionCode='%s' versionName='%s' platformBuildVersionName='17'\n" "$CODE" "${VERSION#v}" > "$T/badging.txt"
  printf "sdkVersion:'30'\n" >> "$T/badging.txt"
  printf "package: io.github.nongfsq.isola\n" > "$T/perms.txt"
}
# A fake APK: any zip; with $1 = sirm, it carries assets/sirm/sirm.sh ($2: its source).
fake_apk() {
  rm -rf "$T/apkdir" "$T/fake.apk"
  mkdir -p "$T/apkdir/assets/sirm"
  echo "fictional dex" > "$T/apkdir/classes.dex"
  if [ "${1:-}" = sirm ]; then cp "$2" "$T/apkdir/assets/sirm/sirm.sh"; fi
  (cd "$T/apkdir" && zip -qr "$T/fake.apk" .)
}
build() {
  rm -rf "$T/dist"
  OUT=$(ANDROID_HOME=$SDK ANDROID_SDK_ROOT='' DIST_DIR=$T/dist ./build.sh "$@" 2>&1)
  RC=$?
}
ZIP=$T/dist/Isola-$VERSION.zip
in_zip() { unzip -l "$ZIP" 2>/dev/null | awk '{print $4}' | grep -qx -- "$1"; }
not_in_zip() { ! in_zip "$1"; }

t_build_no_apk() {
  build --no-apk
  check "no-apk: exit 0" rc_is 0
  check "no-apk: module.prop" in_zip module.prop
  check "no-apk: sirm.sh" in_zip bin/sirm.sh
  check "no-apk: install-app.sh" in_zip bin/install-app.sh
  check "no-apk: webroot" in_zip webroot/index.html
  check "no-apk: no isola.apk" not_in_zip isola.apk
  check "no-apk: no dotfiles" not_in_zip .DS_Store
  ok "build.sh --no-apk: module/ alone, as in 2.x"
}

t_build_given_apk() {
  good_badging
  fake_apk
  build --apk "$T/fake.apk"
  check "apk: exit 0" rc_is 0
  check "apk: isola.apk" in_zip isola.apk
  check "apk: module.prop" in_zip module.prop
  check "apk: same bytes" sh -c 'unzip -p "$1" isola.apk | cmp -s - "$2"' _ "$ZIP" "$T/fake.apk"
  check "apk: stored, not deflated" sh -c 'unzip -v "$1" isola.apk | grep -q " Stored "' _ "$ZIP"
  ok "build.sh --apk FILE puts the APK in the zip as isola.apk"
}

t_build_version_mismatch() {
  good_badging
  sed -i.bak "s/versionCode='$CODE'/versionCode='1'/" "$T/badging.txt"
  fake_apk
  build --apk "$T/fake.apk"
  check "mismatch: exit 1" rc_is 1
  check "mismatch: says why" has "does not match module.prop"
  check "mismatch: no zip" test ! -f "$ZIP"
  ok "build.sh refuses an APK whose version differs from module.prop"
}

t_build_internet() {
  good_badging
  printf "uses-permission: name='android.permission.INTERNET'\n" >> "$T/perms.txt"
  fake_apk
  build --apk "$T/fake.apk"
  check "internet: exit 1" rc_is 1
  check "internet: says why" has "declares android.permission.INTERNET"
  check "internet: no zip" test ! -f "$ZIP"
  ok "build.sh refuses an APK that declares INTERNET"
}

t_build_sirm_bundled() {
  good_badging
  fake_apk sirm module/bin/sirm.sh
  build --apk "$T/fake.apk"
  check "sirm same: exit 0" rc_is 0
  printf '# changed\n' | cat module/bin/sirm.sh - > "$T/other-sirm.sh"
  fake_apk sirm "$T/other-sirm.sh"
  build --apk "$T/fake.apk"
  check "sirm differs: exit 1" rc_is 1
  check "sirm differs: says why" has "differs from module/bin/sirm.sh"
  ok "build.sh checks the APK's bundled sirm.sh against module/bin"
}

t_build_usage() {
  build --apk "$T/missing.apk"
  check "missing apk: exit 2" rc_is 2
  build --bogus
  check "bad flag: exit 2" rc_is 2
  ok "build.sh usage errors"
}

# --- install-app.sh --------------------------------------------------------------

# Stub pm: `list packages --show-versioncode` prints $T/pm.installed (a versionCode)
# if it exists; `install -r <file>` logs the call, checks the file is readable and
# answers with $T/pm.answer (default Success). Success writes $T/pm.newcode.
STUB=$T/stub
mkdir -p "$STUB/bin"
cat > "$STUB/bin/pm" <<'S'
#!/bin/sh
case "$1 $2" in
  "list packages")
    [ -f "$T/pm.installed" ] && echo "package:io.github.nongfsq.isola versionCode:$(cat "$T/pm.installed")"
    exit 0 ;;
  "install -r")
    echo "$*" >> "$T/pm.log"
    [ -r "$3" ] || { echo "Failure [INSTALL_FAILED_INVALID_URI]"; exit 1; }
    ls -l "$3" | cut -c1-10 > "$T/pm.mode"
    answer=$(cat "$T/pm.answer" 2>/dev/null || echo Success)
    echo "$answer"
    case "$answer" in
      Success) cat "$T/pm.newcode" > "$T/pm.installed"; exit 0 ;;
      *) exit 1 ;;
    esac ;;
esac
exit 1
S
chmod +x "$STUB/bin/pm"
APK_TMP=$T/local-tmp

pm_reset() {
  rm -rf "$T"/pm.* "$APK_TMP"
  mkdir -p "$APK_TMP"
  echo 300 > "$T/pm.newcode"
  echo "fictional apk" > "$T/app.apk"
}
app() {
  OUT=$(ISOLA_APK_TMP=$APK_TMP PATH="$STUB/bin:$PATH" "$SH" "$INSTALL" "$@" 2>&1)
  RC=$?
}
pm_calls() { if [ -f "$T/pm.log" ]; then wc -l < "$T/pm.log" | tr -d ' '; else echo 0; fi; }
tmp_empty() { [ -z "$(ls -A "$APK_TMP")" ]; }

t_install_fresh() {
  pm_reset
  app install "$T/app.apk"
  check "fresh: exit 0" rc_is 0
  check "fresh: message" has "Isola app installed (version 300)."
  check "fresh: pm install -r" test "$(pm_calls)" = 1
  check "fresh: from the tmp dir" grep -q "install -r $APK_TMP/isola-install-" "$T/pm.log"
  check "fresh: copy readable by all" test "$(cat "$T/pm.mode")" = "-rw-r--r--"
  check "fresh: tmp copy removed" tmp_empty
  ok "install: pm install -r from a world-readable copy, then cleaned up"
}

t_install_incompatible() {
  pm_reset
  echo 210 > "$T/pm.installed"
  echo "Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE: Existing package signatures do not match]" > "$T/pm.answer"
  app install "$T/app.apk"
  check "incompatible: exit 1" rc_is 1
  check "incompatible: failure line" has "App install failed: Failure [INSTALL_FAILED_UPDATE_INCOMPATIBLE"
  check "incompatible: advice" has "signed with another key is installed"
  check "incompatible: tmp copy removed" tmp_empty
  check "incompatible: old app kept" test "$(cat "$T/pm.installed")" = 210
  ok "install: another signing key fails with advice, never uninstalls"
}

t_install_downgrade() {
  pm_reset
  echo 400 > "$T/pm.installed"
  echo "Failure [INSTALL_FAILED_VERSION_DOWNGRADE]" > "$T/pm.answer"
  app install "$T/app.apk"
  check "downgrade: exit 0" rc_is 0
  check "downgrade: kept" has "A newer Isola app is installed (version 400); kept it."
  ok "install: a newer installed app is kept"
}

t_install_other_failure() {
  pm_reset
  echo "Failure [INSTALL_FAILED_INSUFFICIENT_STORAGE]" > "$T/pm.answer"
  app install "$T/app.apk"
  check "other: exit 1" rc_is 1
  check "other: failure line" has "INSTALL_FAILED_INSUFFICIENT_STORAGE"
  check "other: points to Action" has "Action button"
  ok "install: other failures point to the Action button"
}

t_install_stack_trace() {
  pm_reset
  # The shape pm printed on the AVD for a file that is not an APK.
  printf '%s\n' 'Exception occurred while executing '"'"'install'"'"':' \
    'Failure [INSTALL_PARSE_FAILED_NOT_APK: Failed to parse fictional.apk]' \
    '	at com.android.server.pm.Example.run(Example.java:1)' '	... 12 more' > "$T/pm.answer"
  app install "$T/app.apk"
  check "trace: exit 1" rc_is 1
  check "trace: the Failure line" has "App install failed: Failure [INSTALL_PARSE_FAILED_NOT_APK"
  check "trace: not the last line" lacks "12 more"
  ok "install: a stack trace still reports pm's Failure line"
}

t_install_no_apk() {
  pm_reset
  app install "$T/none.apk"
  check "no apk: exit 3" rc_is 3
  check "no apk: no pm call" test "$(pm_calls)" = 0
  ok "install: no APK bundled exits 3"
}

t_install_no_pm() {
  pm_reset
  OUT=$(ISOLA_APK_TMP=$APK_TMP PATH=/usr/bin:/bin "$SH" "$INSTALL" install "$T/app.apk" 2>&1)
  RC=$?
  check "no pm: exit 1" rc_is 1
  check "no pm: message" has "pm not found"
  ok "install: no pm (Android not running) exits 1"
}

t_install_tmp_unwritable() {
  pm_reset
  OUT=$(ISOLA_APK_TMP=$T/no/such/dir PATH="$STUB/bin:$PATH" "$SH" "$INSTALL" install "$T/app.apk" 2>&1)
  RC=$?
  check "no tmp: exit 1" rc_is 1
  check "no tmp: message" has "Could not copy the app"
  check "no tmp: no pm call" test "$(pm_calls)" = 0
  ok "install: an unwritable tmp dir fails before pm"
}

t_ensure() {
  pm_reset
  echo 300 > "$T/pm.installed"
  app ensure "$T/app.apk" 300
  check "current: exit 0" rc_is 0
  check "current: message" has "Isola app is installed (version 300)."
  check "current: no pm install" test "$(pm_calls)" = 0

  pm_reset
  echo 210 > "$T/pm.installed"
  app ensure "$T/app.apk" 300
  check "older: exit 0" rc_is 0
  check "older: installed" has "Isola app installed (version 300)."
  check "older: one pm install" test "$(pm_calls)" = 1

  pm_reset
  app ensure "$T/app.apk" 300
  check "missing: exit 0" rc_is 0
  check "missing: one pm install" test "$(pm_calls)" = 1
  ok "ensure: installs only when missing or older"
}

t_usage() {
  pm_reset
  app
  check "no args: exit 2" rc_is 2
  app install
  check "install no apk arg: exit 2" rc_is 2
  app ensure "$T/app.apk" 3x0
  check "ensure bad code: exit 2" rc_is 2
  check "usage: no pm call" test "$(pm_calls)" = 0
  ok "install-app.sh usage errors"
}

# --- customize.sh and action.sh ------------------------------------------------

# A fake installed module: the real hooks, with install-app.sh and sirm.sh stubs
# that log their arguments.
fake_module() {
  M=$T/mod
  rm -rf "$M" "$T/hook.log"
  mkdir -p "$M/bin"
  cp module/customize.sh module/action.sh module/module.prop "$M/"
  printf '#!/bin/sh\necho "install-app $*" >> "$T/hook.log"\necho "Isola app installed (version 300)."\n' > "$M/bin/install-app.sh"
  printf '#!/bin/sh\necho "sirm $*" >> "$T/hook.log"\n' > "$M/bin/sirm.sh"
}
# Sources customize.sh like the installer does, with its helpers stubbed and
# mkdir and chmod shadowed so nothing outside $T is touched.
customize() {
  OUT=$(MODPATH=$M BOOTMODE=$1 "$SH" -c '
    ui_print() { echo "$1"; }
    set_perm() { :; }
    set_perm_recursive() { :; }
    mkdir() { :; }
    chmod() { :; }
    . "$MODPATH/customize.sh"' 2>&1)
  RC=$?
}
hook_log_has() { grep -qxF -- "$1" "$T/hook.log" 2>/dev/null; }
hook_log_empty() { [ ! -s "$T/hook.log" ]; }

t_customize() {
  fake_module
  : > "$M/isola.apk"
  customize true
  check "customize boot: exit 0" rc_is 0
  check "customize boot: install called" hook_log_has "install-app install $M/isola.apk"
  check "customize boot: result shown" has "  Isola app installed (version 300)."

  fake_module
  : > "$M/isola.apk"
  customize false
  check "customize recovery: no install" hook_log_empty
  check "customize recovery: points to Action" has "press the module's Action button to install the app."

  fake_module
  customize true
  check "customize no apk: no install" hook_log_empty
  check "customize no apk: no app line" lacks "Installing the Isola app"
  ok "customize.sh installs the bundled app only when Android is running"
}

t_action() {
  fake_module
  : > "$M/isola.apk"
  OUT=$("$SH" "$M/action.sh" 2>&1)
  RC=$?
  check "action: ensure with module versionCode" hook_log_has "install-app ensure $M/isola.apk $CODE"
  check "action: then status" hook_log_has "sirm status"

  fake_module
  OUT=$("$SH" "$M/action.sh" 2>&1)
  check "action no apk: no install" sh -c '! grep -q install-app "$1"' _ "$T/hook.log"
  check "action no apk: status" hook_log_has "sirm status"
  ok "action.sh is the install fallback, then prints the status"
}

echo "packaging host tests (shell: $SH)"
t_build_no_apk
t_build_given_apk
t_build_version_mismatch
t_build_internet
t_build_sirm_bundled
t_build_usage
t_install_fresh
t_install_incompatible
t_install_downgrade
t_install_other_failure
t_install_stack_trace
t_install_no_apk
t_install_no_pm
t_install_tmp_unwritable
t_ensure
t_usage
t_customize
t_action
printf '%s passed, %s failed\n' "$pass" "$fail"
[ "$fail" -eq 0 ]
