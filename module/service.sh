#!/system/bin/sh
# Late-start service: start the new-app watcher (it waits for boot to finish).
MODDIR=${0%/*}
sh "$MODDIR/bin/sirm.sh" watch-start >/dev/null 2>&1
