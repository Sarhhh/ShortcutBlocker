#!/system/bin/sh
# Remove the system_server-readable mirrors on module uninstall.
# The canonical config under /data/adb/shortcut_blocker is user data and is kept.

rm -f /data/system/shortcut_blocker_config.txt 2>/dev/null
rm -f /data/local/tmp/shortcut_blocker_config.txt 2>/dev/null
exit 0
