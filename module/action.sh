#!/system/bin/sh
# Action button: install the bundled app if it is missing or older (ADR-0003), then
# print a short status. Edit rules in the WebUI.
MODDIR=${0%/*}
if [ -f "$MODDIR/isola.apk" ]; then
  code=$(sed -n 's/^versionCode=//p' "$MODDIR/module.prop")
  sh "$MODDIR/bin/install-app.sh" ensure "$MODDIR/isola.apk" "$code"
  echo
fi
sh "$MODDIR/bin/sirm.sh" status
echo
CONFIG=/data/adb/storage-isolation/configuration.json
if [ -f "$CONFIG" ]; then
  echo "Rules (package enabled):"
  tr '{' '\n' < "$CONFIG" | sed -nE 's/.*"package_name":"([^"]+)","enabled":(true|false),"user_id":([0-9]+).*/  \3:\1 \2/p'
fi
echo
echo "Open the WebUI to add, remove or change rules."
