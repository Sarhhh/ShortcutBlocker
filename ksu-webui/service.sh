#!/system/bin/sh
# ShortcutBlocker WebUI - late_start service script (runs as root).
#
# Ensures the whitelist config directory/file exist and never overwrites an
# existing config.txt. It also refreshes the system_server-readable mirrors
# used by the ShortcutBlocker LSPosed hook:
#   /data/system/shortcut_blocker_config.txt
#   /data/local/tmp/shortcut_blocker_config.txt
#
# /data/adb is 0700 root:root on this device, so system_server (uid 1000)
# cannot read the canonical config path directly.

CONFIG_DIR=/data/adb/shortcut_blocker
CONFIG_FILE=$CONFIG_DIR/config.txt
MIRROR_SYSTEM=/data/system/shortcut_blocker_config.txt
MIRROR_TMP=/data/local/tmp/shortcut_blocker_config.txt

mkdir -p "$CONFIG_DIR" 2>/dev/null

# First run only: create an empty config. Never truncate existing content.
if [ ! -e "$CONFIG_FILE" ]; then
    : > "$CONFIG_FILE" 2>/dev/null
fi

chmod 755 "$CONFIG_DIR" 2>/dev/null
chmod 644 "$CONFIG_FILE" 2>/dev/null

if [ -f "$CONFIG_FILE" ]; then
    cp -f "$CONFIG_FILE" "$MIRROR_SYSTEM" 2>/dev/null
    chmod 644 "$MIRROR_SYSTEM" 2>/dev/null
    chown system:system "$MIRROR_SYSTEM" 2>/dev/null
    restorecon "$MIRROR_SYSTEM" 2>/dev/null

    cp -f "$CONFIG_FILE" "$MIRROR_TMP" 2>/dev/null
    chmod 644 "$MIRROR_TMP" 2>/dev/null
    chown system:system "$MIRROR_TMP" 2>/dev/null
    restorecon "$MIRROR_TMP" 2>/dev/null
fi

exit 0
