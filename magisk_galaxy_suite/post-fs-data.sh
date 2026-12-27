#!/system/bin/sh
# ============================================================
# Galaxy Suite Companion - Early Post-FS-Data Boot Initialization
# Device: Samsung Galaxy M32 5G (SM-M326B / MT6853)
# ============================================================

MODDIR=${0%/*}

DEVICE_MODEL=$(getprop ro.product.model 2>/dev/null)
DEVICE_CODENAME=$(getprop ro.product.device 2>/dev/null)
if [ "$DEVICE_MODEL" != "SM-M326B" ] || { [ "$DEVICE_CODENAME" != "a32x" ] && [ "$DEVICE_CODENAME" != "a32xins" ]; }; then
    exit 0
fi

STATE_DIR=/data/adb/galaxy_suite_companion
mkdir -p "$STATE_DIR" 2>/dev/null
snapshot_file() {
    key=$1
    [ -r "$key" ] || return 0
    grep -Fq "file|$key|" "$STATE_DIR/restore_files" 2>/dev/null && return 0
    value=$(cat "$key" 2>/dev/null) || return 0
    printf 'file|%s|%s\n' "$key" "$value" >> "$STATE_DIR/restore_files"
    chmod 600 "$STATE_DIR/restore_files" 2>/dev/null
}

for key in /sys/class/sec/sec_key/wakeup_keys /sys/devices/platform/10010000.kp/power/control /sys/class/power_supply/battery/siop_level /sys/class/power_supply/battery/batt_high_current_usb /sys/class/power_supply/battery/batt_full_capacity /sys/class/power_supply/battery/batt_slate_mode /proc/sys/net/ipv4/ip_forward; do
    snapshot_file "$key"
done
for key in /sys/class/input/input*/device/power/wakeup /sys/class/input/input*/power/wakeup /sys/class/wakeup/wakeup*/enable /sys/devices/platform/*kpd*/power/wakeup /sys/devices/platform/*gpio*keys*/power/wakeup; do
    [ -f "$key" ] && snapshot_file "$key"
done

# 1. Open AT command and modem device nodes
for dev in /dev/ttyC_AT /dev/ttyC_AT1 /dev/ttyC_AT2 /dev/umolc0 /dev/ccci_ipc_uart; do
    [ -c "$dev" ] && chmod 666 "$dev" && chown root:radio "$dev" 2>/dev/null
done

# 2. Open RILD sockets for telephony IPC
for sock in /dev/socket/rild /dev/socket/rild-debug /dev/socket/rild2; do
    [ -S "$sock" ] && chmod 777 "$sock" 2>/dev/null
done

# 3. Hardware Sysfs Wakeup Pins & Keypad Power (Early Arm)
if [ -f /sys/class/sec/sec_key/wakeup_keys ]; then
    echo "114,115,116,172" > /sys/class/sec/sec_key/wakeup_keys 2>/dev/null
fi
if [ -f /sys/devices/platform/10010000.kp/power/control ]; then
    echo "on" > /sys/devices/platform/10010000.kp/power/control 2>/dev/null
fi
for w in /sys/class/input/input*/device/power/wakeup \
         /sys/class/input/input*/power/wakeup \
         /sys/devices/platform/*kpd*/power/wakeup \
         /sys/devices/platform/*gpio*keys*/power/wakeup; do
    [ -f "$w" ] && echo "enabled" > "$w" 2>/dev/null
done

# 4. Early Battery Safety / ACC Failsafe
BATT="/sys/class/power_supply/battery"
echo "0 0" > /proc/mtk_battery_cmd/current_cmd 2>/dev/null
echo 1 > /proc/mtk_battery_cmd/en_power_path 2>/dev/null
echo 100 > $BATT/siop_level 2>/dev/null
echo 1 > $BATT/batt_high_current_usb 2>/dev/null

CONF="/data/adb/galaxy_acc.conf"
if [ -f "$CONF" ]; then
    . "$CONF" 2>/dev/null
    CUR_CAP=$(cat "$BATT/capacity" 2>/dev/null || echo "")
    case "$CUR_CAP" in ''|*[!0-9]*) CUR_CAP=0 ;; esac
    if [ "${BYPASS:-0}" = "1" ] && [ "$CUR_CAP" -gt 15 ]; then
        echo 1 > "$BATT/normal_mode_bypass" 2>/dev/null
        echo 1 > "$BATT/batt_slate_mode" 2>/dev/null
    elif [ "${ENABLED:-0}" = "1" ] && [ -n "$PAUSE_CAP" ] && [ -n "$RESUME_CAP" ]; then
        if [ "$CUR_CAP" -le 15 ]; then
            echo 100 > "$BATT/batt_full_capacity" 2>/dev/null
            echo 0 > "$BATT/normal_mode_bypass" 2>/dev/null
            echo 0 > "$BATT/batt_slate_mode" 2>/dev/null
        else
            echo "$PAUSE_CAP" > "$BATT/batt_full_capacity" 2>/dev/null
            echo 0 > "$BATT/batt_slate_mode" 2>/dev/null
            if [ "$CUR_CAP" -ge "$PAUSE_CAP" ]; then
                echo 1 > "$BATT/normal_mode_bypass" 2>/dev/null
            elif [ "$CUR_CAP" -le "$RESUME_CAP" ]; then
                echo 0 > "$BATT/normal_mode_bypass" 2>/dev/null
            fi
        fi
    else
        echo 0 > "$BATT/normal_mode_bypass" 2>/dev/null
        echo 0 > "$BATT/batt_slate_mode" 2>/dev/null
    fi
fi

# 5. Ensure core binaries exist and are executable in /data/local/tmp and /data/adb
if [ -f "$MODDIR/system/bin/busybox" ] && [ ! -f /data/local/tmp/busybox ]; then
    if cp "$MODDIR/system/bin/busybox" /data/local/tmp/busybox 2>/dev/null; then
        chmod 755 /data/local/tmp/busybox 2>/dev/null
        mkdir -p /data/adb/galaxy_suite_companion 2>/dev/null
        touch /data/adb/galaxy_suite_companion/owns_busybox 2>/dev/null
        chcon u:object_r:shell_data_file:s0 /data/local/tmp/busybox 2>/dev/null || true
    fi
fi
if [ -f "$MODDIR/system/bin/wake_master" ] && [ ! -f /data/adb/wake_master ]; then
    if cp "$MODDIR/system/bin/wake_master" /data/adb/wake_master 2>/dev/null; then
        chmod 755 /data/adb/wake_master 2>/dev/null
        mkdir -p /data/adb/galaxy_suite_companion 2>/dev/null
        touch /data/adb/galaxy_suite_companion/owns_wake_master 2>/dev/null
    fi
fi
if [ -f "$MODDIR/wake_sensor.dex" ] && [ ! -f /data/adb/wake_sensor.dex ]; then
    if cp "$MODDIR/wake_sensor.dex" /data/adb/wake_sensor.dex 2>/dev/null; then
        chmod 644 /data/adb/wake_sensor.dex 2>/dev/null
        mkdir -p /data/adb/galaxy_suite_companion 2>/dev/null
        touch /data/adb/galaxy_suite_companion/owns_wake_sensor_dex 2>/dev/null
    fi
fi

exit 0
