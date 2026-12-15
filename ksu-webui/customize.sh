#!/system/bin/sh
# KernelSU runs this after extracting the module zip.
# KernelSU itself sets the webroot permissions/SELinux context; only make the
# boot scripts executable here.

ui_print "- ShortcutBlocker 白名单 WebUI: installing"

if [ -n "$MODPATH" ]; then
    chmod 755 "$MODPATH/service.sh" 2>/dev/null
    chmod 755 "$MODPATH/post-fs-data.sh" 2>/dev/null
    chmod 755 "$MODPATH/uninstall.sh" 2>/dev/null
fi
