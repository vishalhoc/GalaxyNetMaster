#!/system/bin/sh
export PATH="/system/bin:/system/xbin:$PATH"
IP_BIN="/system/bin/ip"
[ -x "$IP_BIN" ] || IP_BIN="$(command -v ip 2>/dev/null)"
IPT_BIN="/system/bin/iptables"
[ -x "$IPT_BIN" ] || IPT_BIN="$(command -v iptables 2>/dev/null)"

ui_print() {
    echo "$@"
}

STATE_DIR=/data/adb/galaxy_suite_companion
MODDIR=${0%/*}
if [ -x "$MODDIR/system/bin/gnm_bridge_ctl.sh" ]; then
    sh "$MODDIR/system/bin/gnm_bridge_ctl.sh" stop >> /data/local/tmp/galaxy_suite_companion.log 2>&1 || true
fi
if [ -x /data/adb/wake_master ]; then
    sh /data/adb/wake_master stop >/dev/null 2>&1 || true
fi
if [ -f "$MODDIR/system/bin/tether_bridge.jar" ]; then
    CLASSPATH=/apex/com.android.tethering/javalib/framework-tethering.jar:/apex/com.android.tethering/javalib/framework-connectivity.jar:"$MODDIR/system/bin/tether_bridge.jar" \
        app_process /system/bin TetherBridge stop >/dev/null 2>&1
fi
rm -f "$STATE_DIR/ethernet_tether.enabled" "$STATE_DIR/ethernet_tether.disabled" "$STATE_DIR/adb_ethernet.disabled"

if [ -x "$MODDIR/system/bin/lan_relay_ctl.sh" ]; then
    sh "$MODDIR/system/bin/lan_relay_ctl.sh" stop >/dev/null 2>&1 || true
else
    relay_pid=$(cat /data/local/tmp/lan_discovery_relay.pid 2>/dev/null)
    case "$relay_pid" in
        ''|*[!0-9]*) ;;
        *)
            if [ -r "/proc/$relay_pid/cmdline" ] && tr '\000' ' ' < "/proc/$relay_pid/cmdline" 2>/dev/null | grep -Fq 'lan_discovery_relay eth0 '; then
                kill "$relay_pid" 2>/dev/null || true
                rm -f /data/local/tmp/lan_discovery_relay.pid
            fi
            ;;
    esac
fi

restore_state() {
    [ -f "$STATE_DIR/restore_state" ] || return 0
    while IFS='|' read -r kind key value; do
        case "$kind" in
            prop)
                if [ "$value" = "__NULL__" ]; then
                    resetprop -d "$key" 2>/dev/null || setprop "$key" ""
                else
                    resetprop "$key" "$value" 2>/dev/null || setprop "$key" "$value"
                fi
                ;;
            setting)
                namespace=${key%%:*}
                setting=${key#*:}
                if [ "$value" = "__NULL__" ]; then
                    settings delete "$namespace" "$setting" >/dev/null 2>&1
                else
                    settings put "$namespace" "$setting" "$value" >/dev/null 2>&1
                fi
                ;;
            package)
                if [ "$value" = "enabled" ]; then
                    pm enable "$key" >/dev/null 2>&1
                fi
                ;;
        esac
    done < "$STATE_DIR/restore_state"
}
restore_state

restore_files() {
    [ -f "$STATE_DIR/restore_files" ] || return 0
    while IFS='|' read -r kind key value; do
        [ "$kind" = "file" ] || continue
        [ -e "$key" ] && [ -w "$key" ] || continue
        printf '%s\n' "$value" > "$key" 2>/dev/null || true
    done < "$STATE_DIR/restore_files"
}
restore_files

restore_migrated_scripts() {
    backup_dir="$STATE_DIR/migrated_scripts"
    [ -d "$backup_dir" ] || return 0
    mkdir -p /data/adb/service.d 2>/dev/null || return 0
    for name in 00_watchdog_shield.sh 99_router_super_optimizer.sh; do
        backup="$backup_dir/$name"
        target="/data/adb/service.d/$name"
        case "$name" in
            00_watchdog_shield.sh) expected=4eb27a9148b754545b2a3821139c959db17a3054dc9300c6fc8217d196d70f24 ;;
            99_router_super_optimizer.sh) expected=8c88de907e1525dc05f50c7f060970ef96b998d8ebf323320a97c156aef93753 ;;
        esac
        [ -f "$backup" ] || continue
        [ "$(sha256sum "$backup" 2>/dev/null | awk '{print $1}')" = "$expected" ] || {
            ui_print "Preserved unrecognized backup $backup; it was not restored automatically."
            continue
        }
        if [ -e "$target" ]; then
            ui_print "Preserved $backup; $target already exists and was not overwritten."
            continue
        fi
        if cp -p "$backup" "$target" 2>/dev/null; then
            chmod 0755 "$target" 2>/dev/null || true
            rm -f "$backup"
        fi
    done
    rmdir "$backup_dir" 2>/dev/null || true
}
restore_migrated_scripts

restore_iptables() {
    [ -f "$STATE_DIR/restore_iptables" ] || return 0
    while IFS='|' read -r kind first second third arguments present; do
        case "$kind" in
            rule)
                [ "$present" = "0" ] || continue
                set -- $arguments
                "$first" -w 2 -t "$second" -D "$third" "$@" 2>/dev/null || true
                ;;
            route)
                [ "$third" = "0" ] || continue
                "$IP_BIN" rule del pref "$first" to "$second" lookup main 2>/dev/null || true
                ;;
        esac
    done < "$STATE_DIR/restore_iptables"
}
restore_iptables

for marker in "$STATE_DIR"/owns_GNM_ADB_*; do
    [ -f "$marker" ] || continue
    chain=${marker##*/owns_}
    while "$IPT_BIN" -w 2 -D INPUT -j "$chain" 2>/dev/null; do :; done
    for iface in eth0 eth1 swlan0 ap0 wlan0 wlan1 rndis0 usb0; do
        while "$IPT_BIN" -w 2 -D INPUT -i "$iface" -j "$chain" 2>/dev/null; do :; done
    done
    "$IPT_BIN" -w 2 -F "$chain" 2>/dev/null || true
    "$IPT_BIN" -w 2 -X "$chain" 2>/dev/null || true
    rm -f "$marker"
done

rm -f /data/local/tmp/gnm_adb_restart_at /data/local/tmp/lan_discovery_relay.log /data/local/tmp/galaxy_suite_companion.log
if [ -f /data/local/tmp/tether_bridge.jar ] && [ "$(sha256sum /data/local/tmp/tether_bridge.jar 2>/dev/null | awk '{print tolower($1)}')" = "ad4e48224406f9599d659644bfa6561fd66124ab54b072c4af542c66ca768cd8" ]; then
    rm -f /data/local/tmp/tether_bridge.jar
fi

for pair in '/data/local/tmp/busybox:owns_busybox' '/data/adb/wake_master:owns_wake_master' '/data/adb/wake_sensor.dex:owns_wake_sensor_dex'; do
    file=${pair%%:*}
    marker=${pair#*:}
    [ -f "$STATE_DIR/$marker" ] && rm -f "$file"
done
for marker in "$STATE_DIR"/owns_tether_helper_*; do
    [ -f "$marker" ] || continue
    helper_hash=${marker##*_}
    helper_path="/data/local/tmp/gnm_tether_iface_$helper_hash.jar"
    if [ "$(sha256sum "$helper_path" 2>/dev/null | awk '{print $1}')" = "$helper_hash" ]; then
        rm -f "$helper_path"
    fi
    rm -f "$marker"
done
rm -f "$STATE_DIR/restore_state" "$STATE_DIR/restore_files" "$STATE_DIR/restore_iptables" "$STATE_DIR/eth0_mtu_override" "$STATE_DIR/startup_script_settings" "$STATE_DIR/owns_busybox" "$STATE_DIR/owns_wake_master" "$STATE_DIR/owns_wake_sensor_dex"
rmdir "$STATE_DIR" 2>/dev/null || true

ui_print "Galaxy Suite owned services and firewall rules were cleaned up."
ui_print "Recorded properties, settings, and readable kernel controls were restored."
ui_print "Files without ownership records were left untouched."
