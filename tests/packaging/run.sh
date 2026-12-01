#!/usr/bin/env bash
# Host tests for packaging (ADR-0003, ADR-0004): build.sh's zip layout, APK and shim
# checks, install-app.sh against a stub pm, the customize.sh, action.sh, service.sh and
# uninstall.sh hooks.
# Module scripts run under a POSIX shell (dash if installed). No device, no Gradle:
# a fake aapt2 in a fake SDK stands in for the real one, and fake shim files for the NDK
# build. Fictional data only.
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
# Fake shim build output; build() passes it as SHIM_DIR unless SHIM_FAKE is empty.
SHIM_FAKE=$T/shim
mkdir -p "$SHIM_FAKE"
echo "fictional so" > "$SHIM_FAKE/arm64-v8a.so"
echo "fictional dex" > "$SHIM_FAKE/shim.dex"
build() {
  rm -rf "$T/dist"
  OUT=$(ANDROID_HOME=$SDK ANDROID_SDK_ROOT='' DIST_DIR=$T/dist SHIM_DIR=$SHIM_FAKE ./build.sh "$@" 2>&1)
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
  check "no-apk: uninstall.sh" in_zip uninstall.sh
  check "no-apk: shim library" in_zip zygisk/arm64-v8a.so
  check "no-apk: shim dex" in_zip shim.dex
  check "no-apk: NOTICE" in_zip NOTICE
  check "no-apk: same shim bytes" sh -c 'unzip -p "$1" zygisk/arm64-v8a.so | cmp -s - "$2"' _ "$ZIP" "$SHIM_FAKE/arm64-v8a.so"
  check "no-apk: NOTICE is the MIT notice" sh -c 'unzip -p "$1" NOTICE | grep -q "Copyright (c) 2017 Rikka"' _ "$ZIP"
  check "no-apk: under 64 KiB" test "$(wc -c < "$ZIP")" -lt 65536
  ok "build.sh --no-apk: module/ and the shim, the release zip"
}

t_build_no_shim() {
  build --no-apk --no-shim
  check "no-shim: exit 0" rc_is 0
  check "no-shim: module.prop" in_zip module.prop
  check "no-shim: no library" not_in_zip zygisk/arm64-v8a.so
  check "no-shim: no dex" not_in_zip shim.dex
  check "no-shim: no NOTICE" not_in_zip NOTICE
  ok "build.sh --no-shim leaves the shim out"
}

t_build_shim_missing() {
  rm -rf "$T/empty-shim"
  mkdir -p "$T/empty-shim"
  rm -rf "$T/dist"
  OUT=$(DIST_DIR=$T/dist SHIM_DIR=$T/empty-shim ./build.sh --no-apk 2>&1)
  RC=$?
  check "shim missing: exit 1" rc_is 1
  check "shim missing: says which" has "no $T/empty-shim/arm64-v8a.so"
  check "shim missing: no zip" test ! -f "$ZIP"
  ok "build.sh refuses a shim folder without the built files"
}

t_build_size_limit() {
  rm -rf "$T/big-shim"
  mkdir -p "$T/big-shim"
  head -c 70000 /dev/urandom > "$T/big-shim/arm64-v8a.so"
  cp "$SHIM_FAKE/shim.dex" "$T/big-shim/shim.dex"
  rm -rf "$T/dist"
  OUT=$(DIST_DIR=$T/dist SHIM_DIR=$T/big-shim ./build.sh --no-apk 2>&1)
  RC=$?
  check "too big: exit 1" rc_is 1
  check "too big: says why" has "must stay under 64 KiB"
  check "too big: no zip" test ! -f "$ZIP"
  ok "build.sh keeps a zip without the APK under 64 KiB"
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
  build --apk
  check "apk without a file: exit 2" rc_is 2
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
  cp module/customize.sh module/action.sh module/service.sh module/uninstall.sh module/module.prop "$M/"
  printf '#!/bin/sh\necho "install-app $*" >> "$T/hook.log"\necho "Isola app installed (version 300)."\n' > "$M/bin/install-app.sh"
  printf '#!/bin/sh\necho "sirm $*" >> "$T/hook.log"\n' > "$M/bin/sirm.sh"
}
# The phone's paths under a test root (ISOLA_TEST_ROOT): fictional modules and apps.
ROOT_T=$T/root
fake_root() {
  rm -rf "$ROOT_T"
  mkdir -p "$ROOT_T/data/adb/modules" "$ROOT_T/data/user_de/0"
  chmod 777 "$ROOT_T/data/adb/modules"
}
# A fictional installed module under the test root: fake_mod <id> <versionCode> [name].
fake_mod() {
  mkdir -p "$ROOT_T/data/adb/modules/$1"
  printf 'id=%s\nname=%s\nversionCode=%s\n' "$1" "${3:-$1}" "$2" > "$ROOT_T/data/adb/modules/$1/module.prop"
}
# Sources customize.sh like the installer does, with its helpers stubbed. Its paths
# point under $ROOT_T. ARCH and API come from CZ_ARCH and CZ_API (default arm64, 37).
customize() {
  OUT=$(MODPATH=$M BOOTMODE=$1 ARCH=${CZ_ARCH:-arm64} API=${CZ_API:-37} ISOLA_TEST_ROOT=$ROOT_T \
    PATH="$STUB/bin:$PATH" "$SH" -c '
    unset MAGISK_VER_CODE
    [ -n "${CZ_MAGISK:-}" ] && MAGISK_VER_CODE=$CZ_MAGISK
    ui_print() { echo "$1"; }
    abort() { echo "ABORT $1"; exit 1; }
    set_perm() { :; }
    set_perm_recursive() { :; }
    . "$MODPATH/customize.sh"' 2>&1)
  RC=$?
}
hook_log_has() { grep -qxF -- "$1" "$T/hook.log" 2>/dev/null; }
hook_log_empty() { [ ! -s "$T/hook.log" ]; }

t_customize() {
  fake_root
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

# A module from a release zip: the shim's files are in it.
fake_shim_module() {
  fake_module
  mkdir -p "$M/zygisk"
  echo "fictional so" > "$M/zygisk/arm64-v8a.so"
  echo "fictional dex" > "$M/shim.dex"
}
# A phone where the shim can arm: Zygisk Next, SI's app, SDK 37.
good_phone() {
  fake_root
  fake_mod zygisksu 500 "Zygisk Next"
  mkdir -p "$ROOT_T/data/user_de/0/moe.shizuku.redirectstorage"
}
mode_of() { ls -ld "$1" | cut -c1-10; }

t_customize_shim_ok() {
  good_phone
  fake_shim_module
  customize true
  check "shim ok: exit 0" rc_is 0
  check "shim ok: no shim warning" lacks "! Shim"
  check "shim ok: no engine warning" lacks "Isola Engine"
  check "shim ok: library kept" test -f "$M/zygisk/arm64-v8a.so"
  check "shim ok: after-reboot line" has "Storage Isolation's own app lists your apps"
  check "shim ok: state folder 700" test "$(mode_of "$ROOT_T/data/adb/storage_isolation_rule_manager/shim")" = drwx------
  check "shim ok: modules mode untouched" test "$(mode_of "$ROOT_T/data/adb/modules")" = drwxrwxrwx
  ok "customize.sh: a ready phone gets no shim warning, and /data/adb/modules keeps its mode"
}

t_customize_shim_warnings() {
  good_phone
  fake_shim_module
  CZ_ARCH=x86_64 customize true
  check "x86_64: exit 0" rc_is 0
  check "x86_64: warns" has "! Shim: this phone is x86_64; the shim is arm64 only."
  check "x86_64: library removed" test ! -e "$M/zygisk"
  check "x86_64: dex removed" test ! -e "$M/shim.dex"
  check "x86_64: no after-reboot line" lacks "lists your apps"

  fake_root
  mkdir -p "$ROOT_T/data/user_de/0/moe.shizuku.redirectstorage"
  fake_mod zygisk-storage-isolation 1 "Storage Isolation Zygisk"
  fake_mod zygisksu 500 "Zygisk Next"
  : > "$ROOT_T/data/adb/modules/zygisksu/disable"
  fake_shim_module
  customize true
  check "no zygisk: exit 0" rc_is 0
  check "no zygisk: warns" has "! Shim: no Zygisk found"
  check "no zygisk: library kept" test -f "$M/zygisk/arm64-v8a.so"

  for z in "rezygisk ReZygisk" "zygisk_neozygisk NeoZygisk" "zygisknext Zygisk-Next-fictional"; do
    fake_root
    mkdir -p "$ROOT_T/data/user_de/0/moe.shizuku.redirectstorage"
    set -- $z
    fake_mod "$1" 1 "$2"
    fake_shim_module
    customize true
    check "zygisk $1: found" lacks "no Zygisk found"
  done
  fake_root
  mkdir -p "$ROOT_T/data/user_de/0/moe.shizuku.redirectstorage"
  fake_mod fictional_zygisk 1 "NeoZygisk (fictional build)"
  fake_shim_module
  customize true
  check "zygisk by name: found" lacks "no Zygisk found"

  fake_root
  mkdir -p "$ROOT_T/data/user_de/0/moe.shizuku.redirectstorage"
  printf '#!/bin/sh\n[ "$1" = --sqlite ] && echo "value=1"\n' > "$STUB/bin/magisk"
  chmod +x "$STUB/bin/magisk"
  fake_shim_module
  CZ_MAGISK=28000 customize true
  check "magisk zygisk: found" lacks "no Zygisk found"
  printf '#!/bin/sh\n[ "$1" = --sqlite ] && echo "value=0"\n' > "$STUB/bin/magisk"
  CZ_MAGISK=28000 customize true
  check "magisk zygisk off: warns" has "no Zygisk found"
  rm -f "$STUB/bin/magisk"

  good_phone
  rm -rf "$ROOT_T/data/user_de/0/moe.shizuku.redirectstorage"
  fake_shim_module
  customize true
  check "no SI: exit 0" rc_is 0
  check "no SI: warns" has "! Shim: Storage Isolation's app isn't installed."

  good_phone
  fake_shim_module
  CZ_API=36 customize true
  check "SDK 36: exit 0" rc_is 0
  check "SDK 36: warns" has "! Shim: Android SDK 36. It stays idle below 37 (Android 17)."
  check "SDK 36: library kept" test -f "$M/zygisk/arm64-v8a.so"
  check "never aborts" lacks "ABORT"
  ok "customize.sh warns, never aborts: not arm64, no Zygisk, no SI app, SDK below 37"
}

t_customize_engine() {
  good_phone
  fake_mod isola_engine 4
  fake_shim_module
  customize true
  check "engine 0.3.1: exit 0" rc_is 0
  check "engine 0.3.1: warns" has "! Isola Engine 0.3.1 or older is active."
  check "engine 0.3.1: says what to do" has "! 0.3.2, before using Storage Isolation."

  good_phone
  fake_mod isola_engine 5
  fake_shim_module
  customize true
  check "engine 0.3.2: no warning" lacks "Isola Engine"

  good_phone
  fake_mod isola_engine 4
  : > "$ROOT_T/data/adb/modules/isola_engine/disable"
  fake_shim_module
  customize true
  check "engine disabled: no warning" lacks "Isola Engine"

  good_phone
  fake_mod isola_engine 4
  : > "$ROOT_T/data/adb/modules/isola_engine/remove"
  fake_shim_module
  customize true
  check "engine being removed: no warning" lacks "Isola Engine"

  good_phone
  fake_mod isola_engine 4
  mkdir -p "$ROOT_T/data/adb/modules_update/isola_engine"
  printf 'id=isola_engine\nversionCode=5\n' > "$ROOT_T/data/adb/modules_update/isola_engine/module.prop"
  fake_shim_module
  customize true
  check "engine update pending: no warning" lacks "Isola Engine"
  ok "customize.sh warns about an active Isola Engine below versionCode 5"
}

# --- service.sh and uninstall.sh ------------------------------------------------

# Stubs for service.sh: getprop says the boot completed, sleep only logs.
printf '#!/bin/sh\n[ "$1" = sys.boot_completed ] && echo 1\n' > "$STUB/bin/getprop"
printf '#!/bin/sh\necho "sleep $*" >> "$T/hook.log"\n' > "$STUB/bin/sleep"
chmod +x "$STUB/bin/getprop" "$STUB/bin/sleep"
SH_STATE=$ROOT_T/data/adb/storage_isolation_rule_manager/shim

# service_run <status line or ""> [boot id]: one boot with that shim/status.
service_run() {
  mkdir -p "$ROOT_T/proc/sys/kernel/random" "$SH_STATE"
  echo "${2:-boot-1}" > "$ROOT_T/proc/sys/kernel/random/boot_id"
  if [ -n "$1" ]; then echo "$1" > "$SH_STATE/status"; else rm -f "$SH_STATE/status"; fi
  OUT=$(ISOLA_TEST_ROOT=$ROOT_T PATH="$STUB/bin:$PATH" "$SH" "$M/service.sh" 2>&1)
  RC=$?
}
desc() { sed -n 's/^description=//p' "$M/module.prop"; }
desc_is() { [ "$(desc)" = "$1 | $BASE_DESC" ]; }
BASE_DESC=$(sed -n 's/^description=//p' module/module.prop)

t_service() {
  fake_root
  fake_shim_module
  mkdir -p "$SH_STATE"
  : > "$SH_STATE/armed"
  grep -v '^description=' module/module.prop > "$T/prop.rest"
  service_run "boot-1 active"
  check "active: exit 0" rc_is 0
  check "active: watcher started" hook_log_has "sirm watch-start"
  check "active: description" desc_is "Shim active: Storage Isolation's app lists apps on Android 17."
  check "active: other lines kept" sh -c 'grep -v "^description=" "$1" | cmp -s - "$2"' _ "$M/module.prop" "$T/prop.rest"
  check "active: waited 60 s" hook_log_has "sleep 60"
  check "active: armed cleared" test ! -e "$SH_STATE/armed"
  check "active: settled logged" grep -q " settled$" "$SH_STATE/breaker.log"

  service_run "boot-2 idle sdk 36" boot-2
  check "sdk: replaces, never stacks" desc_is "Shim idle: Android SDK 36, needs 37 (Android 17)."
  service_run "boot-2 idle no-si" boot-2
  check "no SI" desc_is "Shim idle: Storage Isolation's app isn't installed."
  service_run "boot-2 idle disabled" boot-2
  check "disabled" desc_is "Shim idle: the module is off."
  service_run "boot-2 idle no-state" boot-2
  check "no state" desc_is "Shim idle: its crash-breaker state can't be saved in $SH_STATE."
  check "rewrite leaves no temp file" test ! -e "$M/.module.prop.tmp"
  ino=$(ls -i "$M/module.prop" | awk '{print $1}')
  service_run "boot-2 idle no-state" boot-2
  check "same text: module.prop not rewritten" test "$(ls -i "$M/module.prop" | awk '{print $1}')" = "$ino"
  service_run "boot-2 idle no-si" boot-2
  check "new text: module.prop replaced by rename" test "$(ls -i "$M/module.prop" | awk '{print $1}')" != "$ino"
  service_run "boot-1 active" boot-2
  check "stale status: not loaded" desc_is "Shim not loaded: needs Zygisk (Magisk's, NeoZygisk or Zygisk Next)."
  service_run "" boot-2
  check "no status: not loaded" desc_is "Shim not loaded: needs Zygisk (Magisk's, NeoZygisk or Zygisk Next)."

  echo restart > "$SH_STATE/off"
  service_run "boot-3 off restart" boot-3
  check "off restart" desc_is "Shim off by the crash breaker (system_server restarted). Delete $SH_STATE/off and reboot to retry."
  echo unsettled > "$SH_STATE/off"
  service_run "boot-4 off breaker" boot-4
  check "off unsettled" desc_is "Shim off by the crash breaker (a boot never settled). Delete $SH_STATE/off and reboot to retry."
  check "off: never the module's disable" test ! -e "$M/disable"

  i=0
  while [ "$i" -lt 150 ]; do echo "$i armed" >> "$SH_STATE/breaker.log"; i=$((i + 1)); done
  service_run "boot-5 active" boot-5
  check "log trimmed to 100 lines" test "$(wc -l < "$SH_STATE/breaker.log" | tr -d ' ')" = 100

  fake_module
  rm -f "$T/hook.log"
  service_run "boot-6 active" boot-6
  check "no library: left out" desc_is "Shim left out (not arm64)."
  check "no library: no settle wait" sh -c '! grep -q "sleep 60" "$1"' _ "$T/hook.log"
  ok "service.sh writes the shim status into the description and settles the boot"
}

t_uninstall() {
  fake_root
  d=$ROOT_T/data/adb/storage_isolation_rule_manager
  mkdir -p "$d/shim" "$d/backups" "$ROOT_T/data/adb/storage-isolation"
  : > "$d/shim/armed"; : > "$d/shim/off"; : > "$d/backups/fictional.json"; : > "$d/settings"
  echo '{}' > "$ROOT_T/data/adb/storage-isolation/configuration.json"
  OUT=$(ISOLA_TEST_ROOT=$ROOT_T "$SH" module/uninstall.sh 2>&1)
  RC=$?
  check "uninstall: exit 0" rc_is 0
  check "uninstall: shim state gone" test ! -e "$d/shim"
  check "uninstall: backups kept" test -f "$d/backups/fictional.json"
  check "uninstall: settings kept" test -f "$d/settings"
  check "uninstall: rule file kept" test -f "$ROOT_T/data/adb/storage-isolation/configuration.json"
  ok "uninstall.sh removes the shim's state only"
}

echo "packaging host tests (shell: $SH)"
t_build_no_apk
t_build_no_shim
t_build_shim_missing
t_build_size_limit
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
t_customize_shim_ok
t_customize_shim_warnings
t_customize_engine
t_action
t_service
t_uninstall
printf '%s passed, %s failed\n' "$pass" "$fail"
[ "$fail" -eq 0 ]
