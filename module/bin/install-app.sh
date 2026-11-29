#!/system/bin/sh
# Installs the Isola app bundled in the module zip (ADR-0003). customize.sh runs
# `install` at module install; action.sh runs `ensure` as the fallback. It never
# uninstalls the app and never downgrades it. POSIX sh for mksh: no bash-isms, no jq.
#
# Usage: install-app.sh install <apk>               pm install -r
#        install-app.sh ensure <apk> <versionCode>   install only if missing or older
# Exit: 0 installed or already current, 1 failed, 2 usage, 3 no APK bundled.
# ISOLA_APK_TMP (tests only) replaces /data/local/tmp, where the APK is copied so
# that the package installer can read it.
PKG=io.github.nongfsq.isola
APK_TMP=${ISOLA_APK_TMP:-/data/local/tmp}

installed_code() {
  pm list packages --show-versioncode "$PKG" 2>/dev/null |
    sed -n 's/^package:io\.github\.nongfsq\.isola versionCode:\([0-9][0-9]*\).*/\1/p'
}

do_install() {
  apk=$1
  if [ ! -f "$apk" ]; then
    echo "No app in this module zip."
    return 3
  fi
  if ! command -v pm >/dev/null 2>&1; then
    echo "pm not found: Android is not running."
    return 1
  fi
  tmp=$APK_TMP/isola-install-$$.apk
  if ! cp "$apk" "$tmp" 2>/dev/null; then
    rm -f "$tmp"
    echo "Could not copy the app to $APK_TMP."
    return 1
  fi
  chmod 644 "$tmp"
  res=$(pm install -r "$tmp" 2>&1)
  rc=$?
  rm -f "$tmp"
  case "$res" in
    *Success*)
      if [ "$rc" -eq 0 ]; then
        echo "Isola app installed (version $(installed_code))."
        return 0
      fi
      ;;
    *INSTALL_FAILED_VERSION_DOWNGRADE*)
      echo "A newer Isola app is installed (version $(installed_code)); kept it."
      return 0
      ;;
  esac
  # pm may print a Java stack trace; its "Failure [...]" line says why.
  why=$(printf '%s\n' "$res" | grep -m 1 'Failure \[')
  [ -n "$why" ] || why=$(printf '%s\n' "$res" | sed -n '$p')
  echo "App install failed: $why"
  case "$res" in
    *INSTALL_FAILED_UPDATE_INCOMPATIBLE*)
      echo "An Isola app signed with another key is installed."
      echo "Uninstall it, then press the module's Action button."
      ;;
    *)
      echo "Press the module's Action button to try again."
      ;;
  esac
  return 1
}

do_ensure() {
  apk=$1
  want=$2
  have=$(installed_code)
  if [ -n "$have" ] && [ "$have" -ge "$want" ]; then
    echo "Isola app is installed (version $have)."
    return 0
  fi
  do_install "$apk"
}

case "${1:-}" in
  install)
    [ "$#" -eq 2 ] || { echo "usage: install-app.sh install <apk>" >&2; exit 2; }
    do_install "$2"
    ;;
  ensure)
    [ "$#" -eq 3 ] || { echo "usage: install-app.sh ensure <apk> <versionCode>" >&2; exit 2; }
    case "$3" in
      ''|*[!0-9]*) echo "install-app.sh: versionCode must be a number" >&2; exit 2 ;;
    esac
    do_ensure "$2" "$3"
    ;;
  *)
    echo "usage: install-app.sh install <apk> | ensure <apk> <versionCode>" >&2
    exit 2
    ;;
esac
