#!/system/bin/sh
# ============================================================
# Galaxy Master Suite Companion - Magisk Module Installer
# Device: Samsung Galaxy M32 5G (SM-M326B / MT6853 Dimensity 720)
# ============================================================

DEVICE_MODEL=$(getprop ro.product.model 2>/dev/null)
DEVICE_CODENAME=$(getprop ro.product.device 2>/dev/null)
if [ "$DEVICE_MODEL" != "SM-M326B" ] || { [ "$DEVICE_CODENAME" != "a32x" ] && [ "$DEVICE_CODENAME" != "a32xins" ]; }; then
    abort "Unsupported device: $DEVICE_MODEL/$DEVICE_CODENAME. This module is for SM-M326B only."
fi

ui_print "=================================================="
ui_print "       Galaxy Master Suite Companion v1.45        "
ui_print "   Hardware-Level Root & 5G Performance Engine    "
ui_print "=================================================="
ui_print " "
ui_print "• Target Architecture: arm64-v8a (MediaTek MT6853)"
ui_print "• System: Android 13 One UI 5.1"
ui_print " "

# 1. Set full directory and file permissions
ui_print "• Setting system permissions & binary execution bits..."
set_perm_recursive "$MODPATH" root root 0755 0644
set_perm_recursive "$MODPATH/system/bin" root root 0755 0755
set_perm_recursive "$MODPATH/system/lib64" root root 0755 0644
set_perm_recursive "$MODPATH/system/usr" root root 0755 0644
set_perm_recursive "$MODPATH/system/vendor" root root 0755 0644

set_perm "$MODPATH/service.sh" root root 0755
set_perm "$MODPATH/post-fs-data.sh" root root 0755
set_perm "$MODPATH/customize.sh" root root 0755
[ -f "$MODPATH/startup_scripts.sh" ] && set_perm "$MODPATH/startup_scripts.sh" root root 0755
[ -f "$MODPATH/uninstall.sh" ] && set_perm "$MODPATH/uninstall.sh" root root 0755
[ -f "$MODPATH/system.prop" ] && set_perm "$MODPATH/system.prop" root root 0644
[ -f "$MODPATH/sepolicy.rules" ] && set_perm "$MODPATH/sepolicy.rules" root root 0644
[ -f "$MODPATH/wake_sensor.dex" ] && set_perm "$MODPATH/wake_sensor.dex" root root 0644

# 2. Deploy core binaries to /data/local/tmp and /data/adb for immediate live execution
ui_print "• Priming execution environment..."
mkdir -p /data/adb 2>/dev/null
mkdir -p /data/local/tmp 2>/dev/null
STATE_DIR=/data/adb/galaxy_suite_companion
mkdir -p "$STATE_DIR" 2>/dev/null
# Seed dynamic per-SIM eth0 NCM MTU mode ("auto" tracks active SIM: Jio CLAT 1372, Airtel 1400/1500, any carrier)
[ -e "$STATE_DIR/eth0_mtu_override" ] || echo auto > "$STATE_DIR/eth0_mtu_override" 2>/dev/null || true

if [ -x "$MODPATH/startup_scripts.sh" ]; then
    ui_print "• Migrating only verified Galaxy Suite service.d scripts..."
    sh "$MODPATH/startup_scripts.sh" migrate
fi

# Stage BusyBox
if [ -f "$MODPATH/system/bin/busybox" ]; then
    if [ ! -e /data/local/tmp/busybox ] && cp "$MODPATH/system/bin/busybox" /data/local/tmp/busybox; then
        chmod 755 /data/local/tmp/busybox
        touch "$STATE_DIR/owns_busybox"
        chcon u:object_r:shell_data_file:s0 /data/local/tmp/busybox 2>/dev/null || true
    fi
fi

# Stage Wake Master Daemon & DEX engine
if [ -f "$MODPATH/system/bin/wake_master" ]; then
    if [ ! -e /data/adb/wake_master ] && cp "$MODPATH/system/bin/wake_master" /data/adb/wake_master; then
        chmod 755 /data/adb/wake_master
        touch "$STATE_DIR/owns_wake_master"
    fi
fi
if [ -f "$MODPATH/wake_sensor.dex" ]; then
    if [ ! -e /data/adb/wake_sensor.dex ] && cp "$MODPATH/wake_sensor.dex" /data/adb/wake_sensor.dex; then
        chmod 644 /data/adb/wake_sensor.dex
        touch "$STATE_DIR/owns_wake_sensor_dex"
    fi
fi

ui_print " "
ui_print "✓ Companion Module successfully installed and primed!"
ui_print "✓ Hardware wake pins, BusyBox, and daemons are ready."
ui_print "=================================================="
