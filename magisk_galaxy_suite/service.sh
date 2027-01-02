#!/system/bin/sh
# ============================================================
# Galaxy Suite Companion Magisk Module - Master Boot Orchestrator
# Device: Samsung Galaxy M32 5G (SM-M326B / MT6853 Dimensity 720)
# Android 13 One UI 5.1
# ============================================================

MODDIR=${0%/*}
export PATH="/system/bin:/system/xbin:$PATH"
# Override BusyBox ash standalone ip/iptables applets with full Android binaries
if [ -x /system/bin/ip ]; then ip() { /system/bin/ip "$@"; }; fi
if [ -x /system/bin/iptables ]; then iptables() { /system/bin/iptables "$@"; }; fi
if [ -x /system/bin/ip6tables ]; then ip6tables() { /system/bin/ip6tables "$@"; }; fi
PKG=com.galaxynetmaster
LOG=/data/local/tmp/galaxy_suite_companion.log
REARM_ONLY=0
[ "$1" = "--rearm" ] && REARM_ONLY=1

rotate_log() {
    if [ -f "$LOG" ] && [ "$(wc -c < "$LOG" 2>/dev/null || echo 0)" -gt 262144 ]; then
        tail -n 400 "$LOG" > "$LOG.tmp" 2>/dev/null && mv "$LOG.tmp" "$LOG"
    fi
}

# Prefer modern static tc (iproute2 7.x with CAKE/TBF/PIE support) over legacy Android /system/bin/tc
TC_BIN=""
for cand in /debug_ramdisk/tc "$MODDIR/system/bin/tc" /system/bin/tc; do
    if [ -x "$cand" ]; then
        TC_BIN="$cand"
        break
    fi
done
[ -z "$TC_BIN" ] && TC_BIN=tc

# Ensure log is bounded even on boot start
rotate_log

DEVICE_MODEL=$(getprop ro.product.model 2>/dev/null)
DEVICE_CODENAME=$(getprop ro.product.device 2>/dev/null)
if [ "$DEVICE_MODEL" != "SM-M326B" ] || { [ "$DEVICE_CODENAME" != "a32x" ] && [ "$DEVICE_CODENAME" != "a32xins" ]; }; then
    echo "Unsupported device: $DEVICE_MODEL/$DEVICE_CODENAME" >> "$LOG"
    exit 0
fi

until [ "$(getprop sys.boot_completed)" = "1" ]; do sleep 2; done
sleep 3

echo "[$(date)] Galaxy Suite Companion starting master boot sequence" > "$LOG"

if [ -x "$MODDIR/startup_scripts.sh" ]; then
    sh "$MODDIR/startup_scripts.sh" migrate >> "$LOG" 2>&1
fi

# ── 1. Deploy & Verify Core Binaries ─────────────────────────────────────────
mkdir -p /data/adb 2>/dev/null
mkdir -p /data/local/tmp 2>/dev/null
mkdir -p /data/adb/galaxy_suite_companion 2>/dev/null
ETH_STATE=/data/adb/galaxy_suite_companion

startup_profile_value() {
    sed -n "s/^$1=//p" "$ETH_STATE/startup_script_settings" 2>/dev/null | tail -n 1
}
should_apply_profile_group() {
    [ "$(startup_profile_value managed_optimizer)" != "1" ] || [ "$(startup_profile_value "$1")" = "1" ]
}

snapshot_prop() {
    key=$1
    value=$(getprop "$key" 2>/dev/null)
    [ -z "$value" ] && value=__NULL__
    printf 'prop|%s|%s\n' "$key" "$value" >> "$ETH_STATE/restore_state"
}
snapshot_setting() {
    namespace=$1
    key=$2
    value=$(settings get "$namespace" "$key" 2>/dev/null)
    [ "$value" = "null" ] && value=__NULL__
    printf 'setting|%s:%s|%s\n' "$namespace" "$key" "$value" >> "$ETH_STATE/restore_state"
}
snapshot_file() {
    key=$1
    [ -r "$key" ] || return 0
    grep -Fq "file|$key|" "$ETH_STATE/restore_files" 2>/dev/null && return 0
    value=$(cat "$key" 2>/dev/null) || return 0
    printf 'file|%s|%s\n' "$key" "$value" >> "$ETH_STATE/restore_files"
}
snapshot_sysctl() {
    snapshot_file "/proc/sys/$(printf '%s' "$1" | tr . /)"
}
snapshot_package() {
    package=$1
    grep -Fq "package|$package|" "$ETH_STATE/restore_state" 2>/dev/null && return 0
    if pm list packages -d 2>/dev/null | grep -Fxq "package:$package"; then
        state=disabled
    else
        state=enabled
    fi
    printf 'package|%s|%s\n' "$package" "$state" >> "$ETH_STATE/restore_state"
}
snapshot_iptables_rule() {
    family=$1
    table=$2
    chain=$3
    arguments=$4
    grep -Fq "rule|$family|$table|$chain|$arguments|" "$ETH_STATE/restore_iptables" 2>/dev/null && return 0
    if "$family" -w 2 -t "$table" -C "$chain" $arguments 2>/dev/null; then
        present=1
    else
        present=0
    fi
    printf 'rule|%s|%s|%s|%s|%s\n' "$family" "$table" "$chain" "$arguments" "$present" >> "$ETH_STATE/restore_iptables"
    chmod 600 "$ETH_STATE/restore_iptables" 2>/dev/null
}
snapshot_route_rule() {
    priority=$1
    subnet=$2
    grep -Fq "route|$priority|$subnet|" "$ETH_STATE/restore_iptables" 2>/dev/null && return 0
    if ip rule show 2>/dev/null | grep -Eq "^${priority}:.*to ${subnet} lookup main"; then
        present=1
    else
        present=0
    fi
    printf 'route|%s|%s|%s\n' "$priority" "$subnet" "$present" >> "$ETH_STATE/restore_iptables"
    chmod 600 "$ETH_STATE/restore_iptables" 2>/dev/null
}
if [ ! -f "$ETH_STATE/restore_state" ]; then
    : > "$ETH_STATE/restore_state"
    for key in service.adb.tcp.port persist.adb.tcp.port persist.sys.adb.support persist.service.adb.enable net.tethering.noprovisioning persist.sys.tether.noprovisioning persist.sys.tether_provisioning persist.gnm.ethernet_tether; do snapshot_prop "$key"; done
    for pair in 'secure:wifi_ap_smart_power_save' 'global:wifi_ap_smart_power_save' 'global:wifi_power_save' 'system:wifi_power_save' 'global:sem_wifi_power_saving_mode' 'global:wifi_carrier_coex_enabled' 'global:softap_timeout' 'global:tether_dun_required' 'global:tether_dun_apn' 'global:tether_entitlement_check_state' 'global:private_dns_mode' 'global:persistent_wifi_ap_smart_tethering'; do
        namespace=${pair%%:*}
        key=${pair#*:}
        snapshot_setting "$namespace" "$key"
    done
    chmod 600 "$ETH_STATE/restore_state" 2>/dev/null
fi
if ! grep -q '^prop|persist.gnm.ethernet_tether|' "$ETH_STATE/restore_state" 2>/dev/null; then
    snapshot_prop persist.gnm.ethernet_tether
fi
for key in net.core.somaxconn net.core.netdev_budget fs.inotify.max_user_watches fs.inotify.max_user_instances net.ipv4.ip_forward net.core.rmem_max net.core.wmem_max net.core.rmem_default net.core.wmem_default net.ipv4.tcp_rmem net.ipv4.tcp_wmem net.ipv4.tcp_window_scaling net.ipv4.tcp_fastopen net.ipv4.tcp_slow_start_after_idle net.ipv4.udp_rmem_min net.ipv4.udp_wmem_min net.ipv4.udp_mem net.netfilter.nf_conntrack_max net.netfilter.nf_conntrack_buckets net.core.netdev_max_backlog net.ipv4.tcp_congestion_control net.core.default_qdisc net.ipv4.tcp_low_latency net.ipv4.tcp_autocorking net.ipv4.ip_default_ttl net.ipv6.conf.all.hop_limit net.ipv6.conf.default.hop_limit net.ipv4.tcp_timestamps; do
    snapshot_sysctl "$key"
done
snapshot_package com.sec.mhs.smarttethering
snapshot_package com.samsung.android.smarttethering
snapshot_iptables_rule iptables mangle POSTROUTING '-j TTL --ttl-set 64'
for iface in swlan0 ap0 wlan1 rndis0 usb0 eth0 eth1; do
    snapshot_iptables_rule iptables mangle PREROUTING "-i $iface -j TTL --ttl-set 64"
done
snapshot_iptables_rule ip6tables mangle POSTROUTING '-p tcp -j HL --hl-set 64'
snapshot_iptables_rule ip6tables mangle POSTROUTING '-p udp -j HL --hl-set 64'
snapshot_iptables_rule iptables mangle FORWARD '-p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu'
snapshot_iptables_rule ip6tables mangle FORWARD '-p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu'

install_owned_file() {
    source_file=$1
    target_file=$2
    marker_file=$3
    if [ ! -e "$target_file" ] && [ -f "$source_file" ]; then
        if cp "$source_file" "$target_file" 2>/dev/null; then
            chmod 755 "$target_file" 2>/dev/null
            touch "$marker_file" 2>/dev/null
        fi
    fi
}
if [ ! -f /data/adb/galaxy_suite_companion/ethernet_tether.enabled ] && [ ! -f /data/adb/galaxy_suite_companion/ethernet_tether.disabled ]; then
    touch /data/adb/galaxy_suite_companion/ethernet_tether.enabled 2>/dev/null
fi

BB=""
for cand in "$MODDIR/system/bin/busybox" /system/bin/busybox /data/local/tmp/busybox /data/adb/magisk/busybox $(which busybox 2>/dev/null); do
    if [ -f "$cand" ] && "$cand" --help >/dev/null 2>&1; then
        BB="$cand"
        break
    fi
done

if [ -f "$MODDIR/system/bin/busybox" ] && [ ! -e /data/local/tmp/busybox ]; then
    install_owned_file "$MODDIR/system/bin/busybox" /data/local/tmp/busybox "$ETH_STATE/owns_busybox"
    chcon u:object_r:shell_data_file:s0 /data/local/tmp/busybox 2>/dev/null || true
    BB="/data/local/tmp/busybox"
fi
[ -z "$BB" ] && BB="/data/local/tmp/busybox"
echo "Core BusyBox initialized: $BB" >> "$LOG"

# Deploy Wake Master & DEX
if [ -f "$MODDIR/system/bin/wake_master" ]; then
    install_owned_file "$MODDIR/system/bin/wake_master" /data/adb/wake_master "$ETH_STATE/owns_wake_master"
fi
if [ -f "$MODDIR/wake_sensor.dex" ]; then
    install_owned_file "$MODDIR/wake_sensor.dex" /data/adb/wake_sensor.dex "$ETH_STATE/owns_wake_sensor_dex"
fi

# ── 2. Grant App Permissions ──────────────────────────────────────────────────
if pm list packages 2>/dev/null | grep -q "$PKG"; then
    pm grant $PKG android.permission.READ_PHONE_STATE 2>/dev/null
    pm grant $PKG android.permission.ACCESS_FINE_LOCATION 2>/dev/null
    appops set $PKG READ_PHONE_STATE allow 2>/dev/null
    appops set $PKG WRITE_SETTINGS allow 2>/dev/null
    appops set $PKG PROJECT_MEDIA allow 2>/dev/null
    echo "[$PKG] Granted telephony/location permissions and configured appops" >> "$LOG"
fi

# ── 3. Hardware Sysfs Wakeup Pins & Keypad Power ──────────────────────────────
if [ -f /sys/class/sec/sec_key/wakeup_keys ]; then
    snapshot_file /sys/class/sec/sec_key/wakeup_keys
    echo "114,115,116,172" > /sys/class/sec/sec_key/wakeup_keys 2>/dev/null
    echo "Set sec_key wakeup_keys to 114,115,116,172 (Power, VolUp, VolDown, Home)" >> "$LOG"
fi
if [ -f /sys/devices/platform/10010000.kp/power/control ]; then
    snapshot_file /sys/devices/platform/10010000.kp/power/control
    echo "on" > /sys/devices/platform/10010000.kp/power/control 2>/dev/null
fi
for w in /sys/class/input/input*/device/power/wakeup \
         /sys/class/input/input*/power/wakeup \
         /sys/class/wakeup/wakeup*/enable \
         /sys/devices/platform/*kpd*/power/wakeup \
         /sys/devices/platform/*gpio*keys*/power/wakeup; do
    if [ -f "$w" ]; then
        snapshot_file "$w"
        echo "enabled" > "$w" 2>/dev/null
    fi
done

# ── 3B. Network backlog, low-latency BBR & anti-bufferbloat tuning ────────────
echo 4096 > /proc/sys/net/core/somaxconn 2>/dev/null
if should_apply_profile_group tcp_network; then
    echo 300 > /proc/sys/net/core/netdev_budget 2>/dev/null
    echo 2000 > /proc/sys/net/core/netdev_budget_usecs 2>/dev/null
    echo 8192 > /proc/sys/net/core/netdev_max_backlog 2>/dev/null
    if [ ! -f "$ETH_STATE/tcp_notsent_lowat_override" ] && [ -w /proc/sys/net/ipv4/tcp_notsent_lowat ]; then
        echo 32768 > /proc/sys/net/ipv4/tcp_notsent_lowat 2>/dev/null
    fi
fi
if should_apply_profile_group conntrack_buffers; then
    echo 16777216 > /proc/sys/net/core/rmem_max 2>/dev/null
    echo 262144 > /proc/sys/net/core/rmem_default 2>/dev/null
    echo 16384 > /proc/sys/net/ipv4/udp_rmem_min 2>/dev/null
    if [ -w /proc/sys/net/netfilter/nf_conntrack_timestamp ]; then
        echo 1 > /proc/sys/net/netfilter/nf_conntrack_timestamp 2>/dev/null
    fi
fi
if should_apply_profile_group rps_steering; then
    echo 32768 > /proc/sys/net/core/rps_sock_flow_entries 2>/dev/null
fi
echo 1 > /proc/sys/net/ipv4/ip_forward_use_pmtu 2>/dev/null
# Default eth0 NCM MTU mode to "auto" (tracks live active SIM MTU: Jio CLAT 1372, Airtel 1400/1500, any carrier)
[ -e "$ETH_STATE/eth0_mtu_override" ] || echo auto > "$ETH_STATE/eth0_mtu_override" 2>/dev/null || true

# Ensure static ethtool is accessible globally when bundled in ramdisk or module
if [ -x /debug_ramdisk/ethtool ] && [ ! -x /system/bin/ethtool ]; then
    ln -sf /debug_ramdisk/ethtool /data/adb/ethtool 2>/dev/null || true
fi

# Tune USB RNDIS multi-packet aggregation (default DL=36/UL=28 <65532B GPD_BUF_SIZE; <256B real-time bypasses hold queue)
apply_rndis_tuning() {
    RNDIS_CONF="$ETH_STATE/rndis_tuning"
    DL_PKT=36; UL_PKT=28; RNDIS_GSO=1; TX_WAKE=32; RNDIS_QMULT=""
    if [ -r "$RNDIS_CONF" ]; then
        v=$(sed -n 's/^dl_max_pkt=//p' "$RNDIS_CONF" | tail -n 1); case "$v" in ''|*[!0-9]*) ;; *) [ "$v" -ge 1 ] && [ "$v" -le 36 ] && DL_PKT=$v ;; esac
        v=$(sed -n 's/^ul_max_pkt=//p' "$RNDIS_CONF" | tail -n 1); case "$v" in ''|*[!0-9]*) ;; *) [ "$v" -ge 1 ] && [ "$v" -le 28 ] && UL_PKT=$v ;; esac
        v=$(sed -n 's/^rndis_gso=//p' "$RNDIS_CONF" | tail -n 1); case "$v" in 0|1) RNDIS_GSO=$v ;; esac
        v=$(sed -n 's/^tx_wakeup_threshold=//p' "$RNDIS_CONF" | tail -n 1); case "$v" in ''|*[!0-9]*) ;; *) [ "$v" -ge 1 ] && [ "$v" -le 128 ] && TX_WAKE=$v ;; esac
        v=$(sed -n 's/^qmult=//p' "$RNDIS_CONF" | tail -n 1); case "$v" in ''|*[!0-9]*) ;; *) [ "$v" -ge 4 ] && [ "$v" -le 128 ] && RNDIS_QMULT=$v ;; esac
    fi
    [ -w /sys/module/usb_f_rndis/parameters/rndis_dl_max_pkt_per_xfer ] && [ "$(cat /sys/module/usb_f_rndis/parameters/rndis_dl_max_pkt_per_xfer 2>/dev/null)" != "$DL_PKT" ] && echo "$DL_PKT" > /sys/module/usb_f_rndis/parameters/rndis_dl_max_pkt_per_xfer 2>/dev/null || true
    [ -w /sys/module/f_rndis/parameters/rndis_dl_max_pkt_per_xfer ] && [ "$(cat /sys/module/f_rndis/parameters/rndis_dl_max_pkt_per_xfer 2>/dev/null)" != "$DL_PKT" ] && echo "$DL_PKT" > /sys/module/f_rndis/parameters/rndis_dl_max_pkt_per_xfer 2>/dev/null || true
    [ -w /sys/module/usb_f_rndis/parameters/rndis_ul_max_pkt_per_xfer ] && [ "$(cat /sys/module/usb_f_rndis/parameters/rndis_ul_max_pkt_per_xfer 2>/dev/null)" != "$UL_PKT" ] && echo "$UL_PKT" > /sys/module/usb_f_rndis/parameters/rndis_ul_max_pkt_per_xfer 2>/dev/null || true
    [ -w /sys/module/f_rndis/parameters/rndis_ul_max_pkt_per_xfer ] && [ "$(cat /sys/module/f_rndis/parameters/rndis_ul_max_pkt_per_xfer 2>/dev/null)" != "$UL_PKT" ] && echo "$UL_PKT" > /sys/module/f_rndis/parameters/rndis_ul_max_pkt_per_xfer 2>/dev/null || true
    [ -w /sys/module/u_ether/parameters/rndis_gso ] && [ "$(cat /sys/module/u_ether/parameters/rndis_gso 2>/dev/null)" != "$RNDIS_GSO" ] && echo "$RNDIS_GSO" > /sys/module/u_ether/parameters/rndis_gso 2>/dev/null || true
    [ -w /sys/module/u_ether/parameters/tx_wakeup_threshold ] && [ "$(cat /sys/module/u_ether/parameters/tx_wakeup_threshold 2>/dev/null)" != "$TX_WAKE" ] && echo "$TX_WAKE" > /sys/module/u_ether/parameters/tx_wakeup_threshold 2>/dev/null || true
    if [ -n "$RNDIS_QMULT" ]; then
        # Configfs qmult controls u_ether ring size (DEFAULT_QLEN=64 -> clamp 1..16 = 64..1024 reqs)
        SAFE_QMULT=$RNDIS_QMULT
        [ "$SAFE_QMULT" -gt 16 ] && SAFE_QMULT=16
        [ -w /config/usb_gadget/g1/functions/rndis.gs4/qmult ] && [ "$(cat /config/usb_gadget/g1/functions/rndis.gs4/qmult 2>/dev/null)" != "$SAFE_QMULT" ] && echo "$SAFE_QMULT" > /config/usb_gadget/g1/functions/rndis.gs4/qmult 2>/dev/null || true
    fi
}
tune_rndis_link() {
    [ -d /sys/class/net/rndis0 ] || return 0
    ip link set dev rndis0 txqueuelen 3000 2>/dev/null || true
    for q in /sys/class/net/rndis0/queues/rx-*/rps_cpus /sys/class/net/rndis0/queues/tx-*/xps_cpus; do
        [ -w "$q" ] && echo 0 > "$q" 2>/dev/null || true
    done
    local tc_bin="$MODDIR/system/bin/tc"
    [ -x "$tc_bin" ] || tc_bin="$(command -v tc 2>/dev/null)"
    if [ -x "$tc_bin" ]; then
        local cur_q
        cur_q=$("$tc_bin" qdisc show dev rndis0 2>/dev/null)
        case "$cur_q" in
            *"qdisc fq_codel "*"limit 4096p"*"flows 2048"*"quantum 300"*"target 3ms"*) ;;
            *)
                if ! "$tc_bin" qdisc replace dev rndis0 root fq_codel limit 4096 flows 2048 target 3ms interval 40ms quantum 300 ecn 2>/dev/null; then
                    "$tc_bin" qdisc replace dev rndis0 root pfifo_fast 2>/dev/null || true
                    "$tc_bin" qdisc replace dev rndis0 root fq_codel limit 4096 flows 2048 target 3ms interval 40ms quantum 300 ecn 2>/dev/null || true
                fi
                ;;
        esac
    fi
}
apply_rndis_tuning
tune_rndis_link

# Steer network packet processing to CPUs 2-7 (mask fc) unless overridden, ultra_stable_profile active,
# or single-queue USB gadget (mbim0 / NCM eth0) which performs best with RPS=0
if [ ! -f "$ETH_STATE/watchdog_skip_rps" ] && [ ! -f "$ETH_STATE/ultra_stable_profile" ]; then
    for q in /sys/class/net/*/queues/rx-*/rps_cpus; do
        [ -f "$q" ] || continue
        dev=$(echo "$q" | awk -F/ '{print $5}')
        [ "$dev" = "mbim0" ] && continue
        [ "$dev" = "eth0" ] && [ "$(cat "$ETH_STATE/usb_ncm_mode" 2>/dev/null)" = "1" ] && continue
        [ -f "$ETH_STATE/interface_overrides/$dev/rps_cpus" ] && continue
        echo "fc" > "$q" 2>/dev/null
    done
    for q in /sys/class/net/*/queues/rx-*/rps_flow_cnt; do
        [ -f "$q" ] || continue
        dev=$(echo "$q" | awk -F/ '{print $5}')
        [ "$dev" = "mbim0" ] && continue
        [ "$dev" = "eth0" ] && [ "$(cat "$ETH_STATE/usb_ncm_mode" 2>/dev/null)" = "1" ] && continue
        [ -f "$ETH_STATE/interface_overrides/$dev/rps_cpus" ] && continue
        echo 4096 > "$q" 2>/dev/null
    done
fi
echo 'Network interface & gaming low-latency softirq tuning applied' >> "$LOG"

# ── 4. Persistent Wireless & Ethernet ADB (Port 5555) ─────────────────────────
setup_adb_network() {
    [ -f /data/adb/galaxy_adb_disabled.flag ] && return 0
    ADB_PORT=$(getprop persist.adb.tcp.port 2>/dev/null)
    case "$ADB_PORT" in ''|*[!0-9]*) ADB_PORT=5555 ;; esac
    if [ "$ADB_PORT" -lt 1024 ] || [ "$ADB_PORT" -gt 65535 ]; then ADB_PORT=5555; fi
    ADB_CHAIN=GNM_ADB_$ADB_PORT
    setprop service.adb.tcp.port "$ADB_PORT"
    setprop persist.adb.tcp.port "$ADB_PORT"
    setprop persist.sys.adb.support 1
    setprop persist.service.adb.enable 1

    if ! iptables -w 2 -S "$ADB_CHAIN" >/dev/null 2>&1; then
        iptables -w 2 -N "$ADB_CHAIN" 2>/dev/null && touch "$ETH_STATE/owns_$ADB_CHAIN"
    elif iptables -w 2 -C "$ADB_CHAIN" -p tcp --dport "$ADB_PORT" -j ACCEPT 2>/dev/null && iptables -w 2 -C "$ADB_CHAIN" -j RETURN 2>/dev/null; then
        touch "$ETH_STATE/owns_$ADB_CHAIN"
    fi
    snapshot_iptables_rule iptables filter "$ADB_CHAIN" "-p tcp --dport $ADB_PORT -j ACCEPT"
    snapshot_iptables_rule iptables filter "$ADB_CHAIN" '-j RETURN'
    iptables -w 2 -C "$ADB_CHAIN" -p tcp --dport "$ADB_PORT" -j ACCEPT 2>/dev/null || iptables -w 2 -A "$ADB_CHAIN" -p tcp --dport "$ADB_PORT" -j ACCEPT 2>/dev/null || true
    iptables -w 2 -C "$ADB_CHAIN" -j RETURN 2>/dev/null || iptables -w 2 -A "$ADB_CHAIN" -j RETURN 2>/dev/null || true
    while iptables -w 2 -D INPUT -p tcp --dport "$ADB_PORT" -j ACCEPT 2>/dev/null; do :; done
    for net_path in /sys/class/net/*; do
        [ -e "$net_path" ] || continue
        iface=${net_path##*/}
        case "$iface" in eth*|swlan*|ap*|wlan*|rndis[0-9]*|usb[0-9]*) ;; *) continue ;; esac
        [ -d "/sys/class/net/$iface" ] || continue
        snapshot_iptables_rule iptables filter INPUT "-i $iface -j $ADB_CHAIN"
        while iptables -w 2 -D INPUT -i "$iface" -p tcp --dport "$ADB_PORT" -j ACCEPT 2>/dev/null; do :; done
        if [ "$iface" = "eth0" ] && [ -f /data/adb/galaxy_suite_companion/adb_ethernet.disabled ]; then
            while iptables -w 2 -D INPUT -i eth0 -j "$ADB_CHAIN" 2>/dev/null; do :; done
            continue
        fi
        iptables -w 2 -C INPUT -i "$iface" -j "$ADB_CHAIN" 2>/dev/null || iptables -w 2 -I INPUT 1 -i "$iface" -j "$ADB_CHAIN" 2>/dev/null || true
    done

    ADB_LISTENER=$(ss -ltn 2>/dev/null | grep -E "(^|[[:space:]])(\\*|0\\.0\\.0\\.0|\\[::\\]|::):${ADB_PORT}([[:space:]]|$)" | head -1)
    if [ -z "$ADB_LISTENER" ]; then
        ADB_LISTENER=$(netstat -tuln 2>/dev/null | grep -E "(^|[[:space:]])(0\\.0\\.0\\.0|:::):${ADB_PORT}([[:space:]]|$)" | head -1)
    fi
    if [ -z "$ADB_LISTENER" ]; then
        NOW=$(date +%s 2>/dev/null)
        LAST_RESTART=$(cat /data/local/tmp/gnm_adb_restart_at 2>/dev/null)
        case "$NOW" in ''|*[!0-9]*) NOW=0 ;; esac
        case "$LAST_RESTART" in ''|*[!0-9]*) LAST_RESTART=0 ;; esac
        if [ "$NOW" -gt 0 ] && [ "$NOW" -ge "$LAST_RESTART" ] && [ $((NOW - LAST_RESTART)) -ge 15 ]; then
            echo "$NOW" > /data/local/tmp/gnm_adb_restart_at
            stop adbd 2>/dev/null
            sleep 0.5
            start adbd 2>/dev/null
            setprop ctl.restart adbd 2>/dev/null
            sleep 1
            ADB_LISTENER=$(ss -ltn 2>/dev/null | grep -E "(^|[[:space:]])(\\*|0\\.0\\.0\\.0|\\[::\\]|::):${ADB_PORT}([[:space:]]|$)" | head -1)
            if [ -z "$ADB_LISTENER" ]; then
                echo "adbd did not bind wildcard port $ADB_PORT; will retry after interfaces settle" >> "$LOG"
            else
                echo "adbd rebound to all addresses on port $ADB_PORT" >> "$LOG"
            fi
        fi
    fi
    if [ "$ADB_LOG_ONCE" != "1" ]; then
        echo "Configured authenticated ADB on port $ADB_PORT for active interfaces" >> "$LOG"
        ADB_LOG_ONCE=1
    fi
}

setup_adb_network

# ── 5. IPC Namespace & POSIX Container Subsystems ─────────────────────────────
if [ -f "$MODDIR/proc_config/config.gz" ] && [ -f /proc/config.gz ]; then
    if ! gunzip -c /proc/config.gz 2>/dev/null | grep -q "CONFIG_IPC_NS=y"; then
        mount --bind "$MODDIR/proc_config/config.gz" /proc/config.gz 2>>"$LOG"
    fi
fi

mkdir -p /dev/shm 2>/dev/null
if ! mount | grep -q " /dev/shm "; then
    mount -t tmpfs -o mode=1777,size=512m tmpfs /dev/shm 2>>"$LOG"
    chmod 1777 /dev/shm 2>/dev/null
fi

mkdir -p /dev/mqueue 2>/dev/null
if ! mount | grep -q " /dev/mqueue "; then
    mount -t mqueue none /dev/mqueue 2>>"$LOG" || mount -t tmpfs -o mode=1777 none /dev/mqueue 2>>"$LOG"
    chmod 1777 /dev/mqueue 2>/dev/null
fi

if [ ! -d /sys/fs/cgroup/devices ]; then
    mkdir -p /sys/fs/cgroup/devices 2>/dev/null
    mount -t cgroup -o devices none /sys/fs/cgroup/devices 2>>"$LOG"
fi
if [ ! -d /sys/fs/cgroup/freezer ]; then
    mkdir -p /sys/fs/cgroup/freezer 2>/dev/null
    mount -t cgroup -o freezer none /sys/fs/cgroup/freezer 2>>"$LOG"
fi

echo 1048576 > /proc/sys/fs/inotify/max_user_watches 2>/dev/null
echo 1024 > /proc/sys/fs/inotify/max_user_instances 2>/dev/null
echo "Mounted IPC namespaces and cgroup subsystems" >> "$LOG"

# ── 6. MediaTek Low-Latency Anti-Bufferbloat Sysctls (300+ Mbps ready) ───────
if should_apply_profile_group conntrack_buffers; then
    sysctl -w net.core.rmem_max=16777216 2>/dev/null
    sysctl -w net.core.wmem_max=16777216 2>/dev/null
    sysctl -w net.core.rmem_default=262144 2>/dev/null
    sysctl -w net.core.wmem_default=262144 2>/dev/null
    sysctl -w net.ipv4.tcp_rmem="4096 262144 16777216" 2>/dev/null
    sysctl -w net.ipv4.tcp_wmem="4096 131072 8388608" 2>/dev/null
    sysctl -w net.ipv4.udp_rmem_min=16384 2>/dev/null
    sysctl -w net.ipv4.udp_wmem_min=16384 2>/dev/null
    sysctl -w net.ipv4.udp_mem="65536 131072 262144" 2>/dev/null
    sysctl -w net.netfilter.nf_conntrack_max=262144 2>/dev/null
    if [ -w /sys/module/nf_conntrack/parameters/hashsize ]; then
        cur_hs=$(cat /sys/module/nf_conntrack/parameters/hashsize 2>/dev/null || echo 0)
        case "$cur_hs" in ''|*[!0-9]*) cur_hs=0 ;; esac
        [ "$cur_hs" -lt 65536 ] && echo 65536 > /sys/module/nf_conntrack/parameters/hashsize 2>/dev/null
    fi
fi
if should_apply_profile_group tcp_network && [ ! -f "$ETH_STATE/ultra_stable_profile" ]; then
    sysctl -w net.ipv4.tcp_window_scaling=1 2>/dev/null
    sysctl -w net.ipv4.tcp_fastopen=3 2>/dev/null
    sysctl -w net.ipv4.tcp_slow_start_after_idle=0 2>/dev/null
    sysctl -w net.core.netdev_budget=1200 2>/dev/null
    sysctl -w net.core.netdev_budget_usecs=8000 2>/dev/null
    sysctl -w net.ipv4.tcp_notsent_lowat=131072 2>/dev/null
    sysctl -w net.ipv4.tcp_limit_output_bytes=262144 2>/dev/null
fi
if [ ! -f "$ETH_STATE/ultra_stable_profile" ]; then
    sysctl -w net.core.netdev_max_backlog=8192 2>/dev/null
    sysctl -w net.core.default_qdisc=fq_codel 2>/dev/null
    if grep -qw bbr2 /proc/sys/net/ipv4/tcp_available_congestion_control 2>/dev/null; then
        sysctl -w net.ipv4.tcp_congestion_control=bbr2 2>/dev/null
    else
        sysctl -w net.ipv4.tcp_congestion_control=bbr 2>/dev/null
    fi
fi
sysctl -w net.ipv4.tcp_low_latency=1 2>/dev/null
sysctl -w net.ipv4.tcp_autocorking=0 2>/dev/null
# Suppress noisy debug-level kernel printk (e.g. u_ether eth_start_xmit burst callbacks)
[ -w /proc/sys/kernel/printk ] && echo "4 4 1 7" > /proc/sys/kernel/printk 2>/dev/null || true
# Release stuck 2.0 GHz PPM min-freq floor & max-freq cap on boot
if [ ! -f "$ETH_STATE/keep_cpu_min_lock" ]; then
    if [ -w /proc/ppm/policy/userlimit_min_cpu_freq ]; then
        echo "0 -1" > /proc/ppm/policy/userlimit_min_cpu_freq 2>/dev/null || true
        echo "1 -1" > /proc/ppm/policy/userlimit_min_cpu_freq 2>/dev/null || true
    fi
    if [ -w /proc/ppm/policy/userlimit_max_cpu_freq ]; then
        echo "0 -1" > /proc/ppm/policy/userlimit_max_cpu_freq 2>/dev/null || true
        echo "1 -1" > /proc/ppm/policy/userlimit_max_cpu_freq 2>/dev/null || true
    fi
fi

# Schedutil latency hint (500us when ultra_stable_profile active to avoid 0us thrash)
SCHED_UP=0
[ -f "$ETH_STATE/ultra_stable_profile" ] && SCHED_UP=500
for d in /sys/devices/system/cpu/cpu*/cpufreq/schedutil; do
    [ -d "$d" ] && echo "$SCHED_UP" > "$d/up_rate_limit_us" 2>/dev/null
done

# IRQ Affinity: when ultra_stable_profile is active, split modem/USB/Wi-Fi across distinct cores
# (DPMAIF_AP->CPU7/0x80, musb-hdrc->CPU6/0x40, wlan0->CPU5/0x20) to eliminate cross-IRQ contention.
pin_net_irqs_big() {
    if [ -f "$ETH_STATE/ultra_stable_profile" ]; then
        for irq in $(awk -F: '/DPMAIF_AP/ {print $1}' /proc/interrupts 2>/dev/null | tr -d ' '); do
            [ -w "/proc/irq/$irq/smp_affinity" ] && [ "$(cat /proc/irq/$irq/smp_affinity 2>/dev/null)" != "80" ] && echo "80" > "/proc/irq/$irq/smp_affinity" 2>/dev/null || true
        done
        for irq in $(awk -F: '/musb-hdrc/ {print $1}' /proc/interrupts 2>/dev/null | tr -d ' '); do
            [ -w "/proc/irq/$irq/smp_affinity" ] && [ "$(cat /proc/irq/$irq/smp_affinity 2>/dev/null)" != "40" ] && echo "40" > "/proc/irq/$irq/smp_affinity" 2>/dev/null || true
        done
        for irq in $(awk -F: '/wlan0/ {print $1}' /proc/interrupts 2>/dev/null | tr -d ' '); do
            [ -w "/proc/irq/$irq/smp_affinity" ] && [ "$(cat /proc/irq/$irq/smp_affinity 2>/dev/null)" != "20" ] && echo "20" > "/proc/irq/$irq/smp_affinity" 2>/dev/null || true
        done
        return 0
    fi
    for irq in $(awk -F: '/DPMAIF|wlan|wifi|musb|ccci|rmnet|conn|MD_|mtk_cmdq/ {print $1}' /proc/interrupts 2>/dev/null | tr -d ' '); do
        if [ -w "/proc/irq/$irq/smp_affinity" ]; then
            cur_aff=$(cat "/proc/irq/$irq/smp_affinity_list" 2>/dev/null)
            [ "$cur_aff" = "6-7" ] || echo "c0" > "/proc/irq/$irq/smp_affinity" 2>/dev/null || true
        fi
    done
}
if should_apply_profile_group irq_affinity; then
    pin_net_irqs_big
fi
echo "Applied MTK Extreme Bandwidth tuning & IRQ affinity" >> "$LOG"

# ── 7. Thermal and power safeguards ───────────────────────────────────────────
echo "Core service leaves thermal policy under vendor control; migrated profile controls optional PPM overrides" >> "$LOG"

# ── 8. Battery Charging Safety & ACC Hardware Failsafe ────────────────────────
BATT="/sys/class/power_supply/battery"
echo 1 > $BATT/batt_high_current_usb 2>/dev/null
echo 100 > $BATT/siop_level 2>/dev/null
echo "0 0" > /proc/mtk_battery_cmd/current_cmd 2>/dev/null
echo 1 > /proc/mtk_battery_cmd/en_power_path 2>/dev/null

ACC_CONF="/data/adb/galaxy_acc.conf"
if [ -f "$ACC_CONF" ]; then
    . "$ACC_CONF" 2>/dev/null
    if [ "${BYPASS:-0}" = "1" ]; then
        CUR_CAP=$(cat "$BATT/capacity" 2>/dev/null || echo "")
        case "$CUR_CAP" in ''|*[!0-9]*) CUR_CAP=0 ;; esac
        if [ "$CUR_CAP" -gt 15 ]; then
            echo 1 > "$BATT/normal_mode_bypass" 2>/dev/null
            echo 1 > "$BATT/batt_slate_mode" 2>/dev/null
        else
            echo 100 > "$BATT/batt_full_capacity" 2>/dev/null
            echo 0 > "$BATT/normal_mode_bypass" 2>/dev/null
            echo 0 > "$BATT/batt_slate_mode" 2>/dev/null
        fi
    elif [ "${ENABLED:-0}" = "1" ] && [ -n "$PAUSE_CAP" ] && [ -n "$RESUME_CAP" ]; then
        CUR_CAP=$(cat "$BATT/capacity" 2>/dev/null || echo "")
        case "$CUR_CAP" in ''|*[!0-9]*) CUR_CAP=0 ;; esac
        if [ "$CUR_CAP" -le 15 ]; then
            echo 100 > "$BATT/batt_full_capacity" 2>/dev/null
            echo 0 > "$BATT/normal_mode_bypass" 2>/dev/null
            echo 0 > "$BATT/batt_slate_mode" 2>/dev/null
        else
            echo "$PAUSE_CAP" > $BATT/batt_full_capacity 2>/dev/null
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
        pb=$(settings get global protect_battery 2>/dev/null || echo 0)
        if [ "$pb" = "1" ]; then
            echo 85 > "$BATT/batt_full_capacity" 2>/dev/null
        else
            echo 100 > "$BATT/batt_full_capacity" 2>/dev/null
        fi
    fi
    if [ "${BYPASS:-0}" = "1" ]; then
        echo 100 > $BATT/siop_level 2>/dev/null
    fi
    chmod 0666 $BATT/normal_mode_bypass 2>/dev/null || true
    chmod 0666 $BATT/batt_slate_mode 2>/dev/null || true
    chmod 0666 $BATT/batt_full_capacity 2>/dev/null || true
fi

# ── 9. Supported Wi-Fi aggregation tuning ────────────────────────────────────
if [ -f /proc/net/wlan/driver ]; then
    echo "SET_AMPDU_TX 1" > /proc/net/wlan/driver 2>/dev/null
    echo "SET_AMPDU_RX 1" > /proc/net/wlan/driver 2>/dev/null
    echo "SET_AMSDU_TX 1" > /proc/net/wlan/driver 2>/dev/null
    echo "SET_AMSDU_RX 1" > /proc/net/wlan/driver 2>/dev/null
fi
settings put secure wifi_ap_smart_power_save 0 2>/dev/null
settings put global wifi_ap_smart_power_save 0 2>/dev/null
settings put global wifi_power_save 0 2>/dev/null
settings put system wifi_power_save 0 2>/dev/null
settings put global sem_wifi_power_saving_mode 0 2>/dev/null
settings put global wifi_carrier_coex_enabled 0 2>/dev/null
settings put global softap_timeout 0 2>/dev/null
echo "Applied supported Wi-Fi aggregation tuning; regulatory power, channel and thermal limits remain vendor-managed" >> "$LOG"

WIFI_CONF="/data/adb/wifi_turbo.conf"
if [ -f "$WIFI_CONF" ]; then
    if grep -q "QAM=1" "$WIFI_CONF" 2>/dev/null; then
        echo "Probe256QAM 1" > /proc/net/wlan/cfg 2>/dev/null
        echo "SapOverwriteAcsChnlBw 0" > /proc/net/wlan/cfg 2>/dev/null
        echo "SET_AMPDU_TX 1" > /proc/net/wlan/driver 2>/dev/null
        echo "SET_AMPDU_RX 1" > /proc/net/wlan/driver 2>/dev/null
        echo "SET_AMSDU_TX 1" > /proc/net/wlan/driver 2>/dev/null
        echo "SET_AMSDU_RX 1" > /proc/net/wlan/driver 2>/dev/null
        echo "Restored 256-QAM TurboQAM from config" >> "$LOG"
    fi
    if grep -q "CAM=1" "$WIFI_CONF" 2>/dev/null; then
        echo 1 > /proc/net/wlan/setCAM 2>/dev/null
        echo "SET_PWR_CTRL 0" > /proc/net/wlan/driver 2>/dev/null
        echo "Restored CAM Zero-Jitter Mode from config" >> "$LOG"
    fi
    if grep -q "AUTOPERF=1" "$WIFI_CONF" 2>/dev/null; then
        echo "ForceEnable:1" > /proc/net/wlan/autoPerfCfg 2>/dev/null
        echo "Restored AutoPerf Boost from config" >> "$LOG"
    fi
fi

# ── 11. Saved band request and target-cell modem status ──────────────────────
STATE_DIR="/data/adb/modem_master_state"
if [ -f "$STATE_DIR/band_lock.conf" ]; then
    echo "Saved band-lock state retained (SM-M326B modem persists *#2263# band locks in NV itself; no fake vendor props replayed)." >> "$LOG"
fi

if [ -f "$STATE_DIR/target_cell.conf" ]; then
    echo "Note: target_cell.conf present, skipping legacy /dev/ttyC_AT write (stock MD1 firmware does not expose CCCI_AT channel 258/259)." >> "$LOG"
fi

# ── 12. Galaxy Wake Master Daemon Launch ───────────────────────────────────────
if [ -f "/data/adb/wake_master" ]; then
    sh /data/adb/wake_master start >> "$LOG" 2>&1
    echo "Launched Galaxy Wake Master daemon" >> "$LOG"
elif [ -f "$MODDIR/system/bin/wake_master" ]; then
    sh "$MODDIR/system/bin/wake_master" start >> "$LOG" 2>&1
    echo "Launched Galaxy Wake Master from module bin" >> "$LOG"
fi

# ── 13. Carrier Hotspot & Tethering Anti-Detection & DPI Stealth Engine ───────
if [ "$(cat "$ETH_STATE/usb_raw_passthrough" 2>/dev/null | tr -d ' \r\n')" = "1" ]; then
    echo "Raw Passthrough mode enabled: skipping global TTL/HL/TCPMSS & tc egress rewrites" >> "$LOG"
else
sysctl -w net.ipv4.ip_default_ttl=64 2>/dev/null
sysctl -w net.ipv6.conf.all.hop_limit=64 2>/dev/null
sysctl -w net.ipv6.conf.default.hop_limit=64 2>/dev/null
for hl_file in /proc/sys/net/ipv6/conf/*/hop_limit; do
    case "$hl_file" in
        */rmnet*/hop_limit|*/v4-rmnet*/hop_limit|*/swlan*/hop_limit|*/rndis*/hop_limit|*/mbim*/hop_limit|*/eth0/hop_limit|*/ccmni*/hop_limit)
            echo 64 > "$hl_file" 2>/dev/null || true
            ;;
    esac
done

# Remove rogue CLASSIFY & duplicate TCPMSS/TTL/HL rules (Android tetherctrl_mangle_FORWARD already clamps TCPMSS)
while iptables -w 2 -t mangle -D FORWARD -o rndis0 -j CLASSIFY --set-class 0000:0001 2>/dev/null; do :; done
while iptables -w 2 -t mangle -D FORWARD -i rndis0 -j CLASSIFY --set-class 0000:0001 2>/dev/null; do :; done
while iptables -w 2 -t mangle -D FORWARD -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null; do :; done
for wan_pat in 'rmnet+' 'v4-rmnet+' 'ccmni+'; do
    while iptables -w 2 -t mangle -D POSTROUTING -o "$wan_pat" -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null; do :; done
    while ip6tables -w 2 -t mangle -D POSTROUTING -o "$wan_pat" -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null; do :; done
done
# Keep exactly ONE IPv6 TCPMSS clamp (Android tetherctrl_mangle_FORWARD only clamps IPv4)
while ip6tables -w 2 -t mangle -D FORWARD -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null; do :; done
ip6tables -w 2 -t mangle -I FORWARD 1 -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true

# Clean IPv4 TTL rules (skip multicast 224.0.0.0/4; PREROUTING=65 -> FORWARD=64 -> POSTROUTING=64)
while iptables -w 2 -t mangle -D POSTROUTING -j TTL --ttl-set 64 2>/dev/null; do :; done
while iptables -w 2 -t mangle -D POSTROUTING ! -d 224.0.0.0/4 -j TTL --ttl-set 64 2>/dev/null; do :; done
for wan_pat in 'rmnet+' 'v4-rmnet+' 'ccmni+'; do
    while iptables -w 2 -t mangle -D POSTROUTING -o "$wan_pat" -j TTL --ttl-set 64 2>/dev/null; do :; done
done
iptables -w 2 -t mangle -I POSTROUTING 1 ! -d 224.0.0.0/4 -j TTL --ttl-set 64 2>/dev/null || true
for iface in swlan0 ap0 wlan1 rndis0 usb0 eth0 eth1; do
    while iptables -w 2 -t mangle -D PREROUTING -i "$iface" -j TTL --ttl-set 64 2>/dev/null; do :; done
    while iptables -w 2 -t mangle -D PREROUTING -i "$iface" -j TTL --ttl-set 65 2>/dev/null; do :; done
    iptables -w 2 -t mangle -C PREROUTING -i "$iface" ! -d 224.0.0.0/4 -j TTL --ttl-set 65 2>/dev/null || \
        iptables -w 2 -t mangle -I PREROUTING 1 -i "$iface" ! -d 224.0.0.0/4 -j TTL --ttl-set 65 2>/dev/null || true
done

# Clean IPv6 HL rules via dedicated GNM_HL chain (covers ALL protocols incl. ICMPv6 echo/errors,
# while preserving multicast ff00::/8, link-local fe80::/10, and NDP RS/RA/NS/NA/Redirect hlim=255)
setup_gnm_hl_chain() {
    while ip6tables -w 2 -t mangle -D POSTROUTING -p tcp -j HL --hl-set 64 2>/dev/null; do :; done
    while ip6tables -w 2 -t mangle -D POSTROUTING -p udp -j HL --hl-set 64 2>/dev/null; do :; done
    while ip6tables -w 2 -t mangle -D POSTROUTING -j HL --hl-set 64 2>/dev/null; do :; done
    for wan_pat in 'rmnet+' 'ccmni+'; do
        while ip6tables -w 2 -t mangle -D POSTROUTING -o "$wan_pat" -p tcp -j HL --hl-set 64 2>/dev/null; do :; done
        while ip6tables -w 2 -t mangle -D POSTROUTING -o "$wan_pat" -p udp -j HL --hl-set 64 2>/dev/null; do :; done
    done
    ip6tables -w 2 -t mangle -N GNM_HL 2>/dev/null || ip6tables -w 2 -t mangle -F GNM_HL 2>/dev/null || true
    ip6tables -w 2 -t mangle -A GNM_HL -d ff00::/8 -j RETURN 2>/dev/null || true
    ip6tables -w 2 -t mangle -A GNM_HL -d fe80::/10 -j RETURN 2>/dev/null || true
    ip6tables -w 2 -t mangle -A GNM_HL -s fe80::/10 -j RETURN 2>/dev/null || true
    for ndp_type in 133 134 135 136 137; do
        ip6tables -w 2 -t mangle -A GNM_HL -p icmpv6 --icmpv6-type "$ndp_type" -j RETURN 2>/dev/null || true
    done
    ip6tables -w 2 -t mangle -A GNM_HL -m hl ! --hl-eq 64 -j HL --hl-set 64 2>/dev/null || true
    while ip6tables -w 2 -t mangle -D POSTROUTING -j GNM_HL 2>/dev/null; do :; done
    ip6tables -w 2 -t mangle -I POSTROUTING 1 -j GNM_HL 2>/dev/null || true
}
setup_gnm_hl_chain

# Wire-speed tc clsact egress TTL/HL clamp on all cellular WAN interfaces (rmnet*, v4-rmnet*, ccmni*).
# Runs AFTER Android's BPF tether_upstream6_ether / tether_upstream4_ether offload redirect,
# so ZERO packets from tethered/hotspot clients (even behind extenders with hlim=62/127) escape !=64,
# while keeping Android BPF offload enabled and leaving all clsact ingress / clatd filters untouched.
apply_egress_ttl_hl_tc() {
    [ -x "$TC_BIN" ] || return 0
    for dev_path in /sys/class/net/rmnet* /sys/class/net/v4-rmnet* /sys/class/net/ccmni*; do
        [ -d "$dev_path" ] || continue
        dev=${dev_path##*/}
        if ! "$TC_BIN" qdisc show dev "$dev" 2>/dev/null | grep -q 'qdisc clsact '; then
            "$TC_BIN" qdisc add dev "$dev" clsact 2>/dev/null || continue
        fi
        # IPv6 Hop Limit=64 guard (skip multicast, link-local, NDP 133-137, already-64)
        if ! "$TC_BIN" filter show dev "$dev" egress 2>/dev/null | grep -q 'pref 109 '; then
            for p in 100 101 102 103 104 105 106 107 108 109; do
                "$TC_BIN" filter del dev "$dev" egress pref "$p" protocol ipv6 2>/dev/null || true
            done
            "$TC_BIN" filter add dev "$dev" egress pref 100 protocol ipv6 u32 match ip6 dst ff00::/8 action ok 2>/dev/null || true
            "$TC_BIN" filter add dev "$dev" egress pref 101 protocol ipv6 u32 match ip6 dst fe80::/10 action ok 2>/dev/null || true
            "$TC_BIN" filter add dev "$dev" egress pref 102 protocol ipv6 u32 match ip6 src fe80::/10 action ok 2>/dev/null || true
            "$TC_BIN" filter add dev "$dev" egress pref 103 protocol ipv6 u32 match u8 58 0xff at 6 match u8 133 0xff at 40 action ok 2>/dev/null || true
            "$TC_BIN" filter add dev "$dev" egress pref 104 protocol ipv6 u32 match u8 58 0xff at 6 match u8 134 0xff at 40 action ok 2>/dev/null || true
            "$TC_BIN" filter add dev "$dev" egress pref 105 protocol ipv6 u32 match u8 58 0xff at 6 match u8 135 0xff at 40 action ok 2>/dev/null || true
            "$TC_BIN" filter add dev "$dev" egress pref 106 protocol ipv6 u32 match u8 58 0xff at 6 match u8 136 0xff at 40 action ok 2>/dev/null || true
            "$TC_BIN" filter add dev "$dev" egress pref 107 protocol ipv6 u32 match u8 58 0xff at 6 match u8 137 0xff at 40 action ok 2>/dev/null || true
            "$TC_BIN" filter add dev "$dev" egress pref 108 protocol ipv6 u32 match u8 0x40 0xff at 7 action ok 2>/dev/null || true
            "$TC_BIN" filter add dev "$dev" egress pref 109 protocol ipv6 u32 match u32 0 0 action pedit ex munge ip6 hoplimit set 64 ok 2>/dev/null || true
        fi
        # IPv4 TTL=64 + IP header checksum guard (skip multicast 224.0.0.0/4, already-64)
        if ! "$TC_BIN" filter show dev "$dev" egress 2>/dev/null | grep -q 'pref 112 '; then
            for p in 110 111 112; do
                "$TC_BIN" filter del dev "$dev" egress pref "$p" protocol ip 2>/dev/null || true
            done
            "$TC_BIN" filter add dev "$dev" egress pref 110 protocol ip u32 match ip dst 224.0.0.0/4 action ok 2>/dev/null || true
            "$TC_BIN" filter add dev "$dev" egress pref 111 protocol ip u32 match u8 0x40 0xff at 8 action ok 2>/dev/null || true
            "$TC_BIN" filter add dev "$dev" egress pref 112 protocol ip u32 match u32 0 0 action pedit ex munge ip ttl set 64 pipe action csum ip 2>/dev/null || true
        fi
    done
}
apply_egress_ttl_hl_tc
fi

# Rate-limit excessive local ICMP echo spam on swlan0 INPUT (e.g. extender probes) without affecting FORWARD gaming traffic
iptables -w 2 -C INPUT -i swlan0 -p icmp --icmp-type echo-request -m limit --limit 20/sec --limit-burst 40 -j ACCEPT 2>/dev/null || iptables -w 2 -I INPUT 1 -i swlan0 -p icmp --icmp-type echo-request -m limit --limit 20/sec --limit-burst 40 -j ACCEPT 2>/dev/null || true
iptables -w 2 -C INPUT -i swlan0 -p icmp --icmp-type echo-request -j DROP 2>/dev/null || iptables -w 2 -I INPUT 2 -i swlan0 -p icmp --icmp-type echo-request -j DROP 2>/dev/null || true

# Prevent off-channel Wi-Fi background scanning from stalling active 5GHz swlan0 hotspot clients
settings put global wifi_scan_always_enabled 0 2>/dev/null || true

# Multi-device fairness & anti-bufferbloat AQM (dynamically covers active rmnet*/v4-rmnet* interfaces,
# respects Packet Optimizer interface_overrides/*, preserves Android clsact BPF offload & Wi-Fi WMM mq queues)
has_qdisc_override() {
    ov="$ETH_STATE/interface_overrides/$1"
    [ -r "$ov/qdisc_custom" ] || [ -r "$ov/qdisc_fq_codel" ] || [ -r "$ov/qdisc_tbf" ] || [ -r "$ov/qdisc_htb" ] || [ -r "$ov/qdisc" ]
}
apply_transport_override() {
    tf="$ETH_STATE/packet_optimizer/transport.override"
    [ -r "$tf" ] || return 0
    while IFS='=' read -r k v; do
        case "$k" in
            tcp_fastopen) p=/proc/sys/net/ipv4/tcp_fastopen ;;
            tcp_slow_start_after_idle) p=/proc/sys/net/ipv4/tcp_slow_start_after_idle ;;
            tcp_notsent_lowat) p=/proc/sys/net/ipv4/tcp_notsent_lowat ;;
            netdev_budget) p=/proc/sys/net/core/netdev_budget ;;
            netdev_budget_usecs) p=/proc/sys/net/core/netdev_budget_usecs ;;
            rps_sock_flow_entries) p=/proc/sys/net/core/rps_sock_flow_entries ;;
            busy_read) p=/proc/sys/net/core/busy_read ;;
            busy_poll) p=/proc/sys/net/core/busy_poll ;;
            *) continue ;;
        esac
        case "$v" in ''|*[!0-9]*) continue ;; esac
        [ -w "$p" ] && [ "$(cat "$p" 2>/dev/null)" != "$v" ] && echo "$v" > "$p" 2>/dev/null || true
    done < "$tf"
}
apply_rmnet_default_aqm() {
    rdev="$1"
    if ! "$TC_BIN" qdisc replace dev "$rdev" root handle 1: mq 2>/dev/null; then
        "$TC_BIN" qdisc replace dev "$rdev" root fq_codel limit 1024 flows 1024 target 3ms interval 40ms quantum 1400 noecn 2>/dev/null || true
        return 0
    fi
    for i in 1 2; do
        "$TC_BIN" qdisc replace dev "$rdev" parent 1:$i fq_codel limit 1024 flows 1024 target 3ms interval 40ms quantum 1400 noecn 2>/dev/null || true
    done
}
apply_multi_device_aqm() {
    [ -x "$TC_BIN" ] || return 0
    for rdev_path in /sys/class/net/rmnet[0-9]*; do
        [ -d "$rdev_path" ] || continue
        rdev=${rdev_path##*/}
        ip addr show dev "$rdev" 2>/dev/null | grep -q 'inet' || continue
        if [ -f "$ETH_STATE/ultra_stable_profile" ]; then
            ip link set dev "$rdev" txqueuelen 2000 2>/dev/null || true
            for q in "$rdev_path"/queues/rx-*; do [ -w "$q/rps_cpus" ] && echo 0 > "$q/rps_cpus" 2>/dev/null || true; done
            has_qdisc_override "$rdev" && continue
            "$TC_BIN" qdisc replace dev "$rdev" parent 1:1 fq_codel limit 1024 target 2ms interval 25ms ecn 2>/dev/null || apply_rmnet_default_aqm "$rdev"
            "$TC_BIN" qdisc replace dev "$rdev" parent 1:2 fq_codel limit 1024 target 2ms interval 25ms ecn 2>/dev/null || true
        else
            ip link set dev "$rdev" txqueuelen 1000 2>/dev/null || true
            for q in "$rdev_path"/queues/rx-*; do [ -w "$q/rps_cpus" ] && echo fc > "$q/rps_cpus" 2>/dev/null || true; done
            has_qdisc_override "$rdev" && continue
            apply_rmnet_default_aqm "$rdev"
        fi
    done
    for v4_path in /sys/class/net/v4-rmnet[0-9]*; do
        [ -d "$v4_path" ] || continue
        v4dev=${v4_path##*/}
        ip link set dev "$v4dev" txqueuelen 500 2>/dev/null || true
        for q in "$v4_path"/queues/rx-*; do [ -w "$q/rps_cpus" ] && echo fc > "$q/rps_cpus" 2>/dev/null || true; done
        has_qdisc_override "$v4dev" && continue
        "$TC_BIN" qdisc replace dev "$v4dev" root fq_codel limit 1024 flows 1024 target 3ms interval 40ms quantum 1372 noecn 2>/dev/null || true
    done
    if [ -d /sys/class/net/rndis0 ]; then
        if [ -f "$ETH_STATE/ultra_stable_profile" ]; then
            ip link set dev rndis0 txqueuelen 2000 2>/dev/null || true
            for q in /sys/class/net/rndis0/queues/rx-*; do [ -w "$q/rps_cpus" ] && echo 0 > "$q/rps_cpus" 2>/dev/null || true; done
            has_qdisc_override rndis0 || "$TC_BIN" qdisc replace dev rndis0 root fq_codel limit 1024 target 3ms interval 30ms quantum 1514 ecn 2>/dev/null || true
        else
            ip link set dev rndis0 txqueuelen 1000 2>/dev/null || true
            has_qdisc_override rndis0 || "$TC_BIN" qdisc replace dev rndis0 root fq_codel limit 1024 flows 1024 target 3ms interval 40ms quantum 1514 noecn 2>/dev/null || true
        fi
        apply_rndis_tuning
    fi
    if [ -d /sys/class/net/swlan0 ]; then
        ip link set dev swlan0 txqueuelen 1000 2>/dev/null || true
        for q in /sys/class/net/swlan0/queues/rx-*; do [ -w "$q/rps_cpus" ] && echo fc > "$q/rps_cpus" 2>/dev/null || true; done
        if ! has_qdisc_override swlan0; then
            "$TC_BIN" qdisc replace dev swlan0 root handle 1: mq 2>/dev/null || true
            for i in 1 2 3 4; do
                "$TC_BIN" qdisc replace dev swlan0 parent 1:$i fq_codel limit 1024 flows 1024 target 3ms interval 40ms quantum 1514 noecn 2>/dev/null || true
            done
        fi
    fi
    apply_transport_override
}
reconcile_multi_device_aqm() {
    [ -x "$TC_BIN" ] || return 0
    for v4_path in /sys/class/net/v4-rmnet[0-9]*; do
        [ -d "$v4_path" ] || continue
        v4dev=${v4_path##*/}
        cur_v4_rps=$(cat "$v4_path/queues/rx-0/rps_cpus" 2>/dev/null)
        if [ "$cur_v4_rps" != "fc" ]; then
            for q in "$v4_path"/queues/rx-*; do [ -w "$q/rps_cpus" ] && echo fc > "$q/rps_cpus" 2>/dev/null || true; done
        fi
        has_qdisc_override "$v4dev" && continue
        if ! "$TC_BIN" qdisc show dev "$v4dev" 2>/dev/null | grep -q 'fq_codel .*limit 1024p'; then
            "$TC_BIN" qdisc replace dev "$v4dev" root fq_codel limit 1024 flows 1024 target 3ms interval 40ms quantum 1372 noecn 2>/dev/null || true
        fi
    done
    for rdev_path in /sys/class/net/rmnet[0-9]*; do
        [ -d "$rdev_path" ] || continue
        rdev=${rdev_path##*/}
        ip addr show dev "$rdev" 2>/dev/null | grep -q 'inet' || continue
        has_qdisc_override "$rdev" && continue
        if [ -f "$ETH_STATE/ultra_stable_profile" ]; then
            [ "$(cat "/sys/class/net/$rdev/tx_queue_len" 2>/dev/null)" = "2000" ] || ip link set dev "$rdev" txqueuelen 2000 2>/dev/null || true
            for q in "$rdev_path"/queues/rx-*; do [ -w "$q/rps_cpus" ] && [ "$(cat "$q/rps_cpus" 2>/dev/null)" != "00" ] && echo 0 > "$q/rps_cpus" 2>/dev/null || true; done
            if ! "$TC_BIN" qdisc show dev "$rdev" 2>/dev/null | grep -q 'target 2ms interval 25ms'; then
                "$TC_BIN" qdisc replace dev "$rdev" parent 1:1 fq_codel limit 1024 target 2ms interval 25ms ecn 2>/dev/null || true
                "$TC_BIN" qdisc replace dev "$rdev" parent 1:2 fq_codel limit 1024 target 2ms interval 25ms ecn 2>/dev/null || true
            fi
        elif ! "$TC_BIN" qdisc show dev "$rdev" 2>/dev/null | grep -q 'fq_codel .*limit 1024p'; then
            ip link set dev "$rdev" txqueuelen 1000 2>/dev/null || true
            for q in "$rdev_path"/queues/rx-*; do [ -w "$q/rps_cpus" ] && echo fc > "$q/rps_cpus" 2>/dev/null || true; done
            apply_rmnet_default_aqm "$rdev"
        fi
    done
    if [ -d /sys/class/net/rndis0 ]; then
        if [ -f "$ETH_STATE/ultra_stable_profile" ]; then
            [ "$(cat /sys/class/net/rndis0/tx_queue_len 2>/dev/null)" = "2000" ] || ip link set dev rndis0 txqueuelen 2000 2>/dev/null || true
            for q in /sys/class/net/rndis0/queues/rx-*; do [ -w "$q/rps_cpus" ] && [ "$(cat "$q/rps_cpus" 2>/dev/null)" != "00" ] && echo 0 > "$q/rps_cpus" 2>/dev/null || true; done
            if ! has_qdisc_override rndis0 && ! "$TC_BIN" qdisc show dev rndis0 2>/dev/null | grep -q 'target 3ms interval 30ms'; then
                "$TC_BIN" qdisc replace dev rndis0 root fq_codel limit 1024 target 3ms interval 30ms quantum 1514 ecn 2>/dev/null || true
            fi
        elif ! has_qdisc_override rndis0 && ! "$TC_BIN" qdisc show dev rndis0 2>/dev/null | grep -q 'fq_codel .*limit 1024p'; then
            ip link set dev rndis0 txqueuelen 1000 2>/dev/null || true
            "$TC_BIN" qdisc replace dev rndis0 root fq_codel limit 1024 flows 1024 target 3ms interval 40ms quantum 1514 noecn 2>/dev/null || true
        fi
        apply_rndis_tuning
    fi
    if [ -d /sys/class/net/swlan0 ] && ! has_qdisc_override swlan0 && ! "$TC_BIN" qdisc show dev swlan0 2>/dev/null | grep -q 'fq_codel .*limit 1024p'; then
        for q in /sys/class/net/swlan0/queues/rx-*; do [ -w "$q/rps_cpus" ] && echo fc > "$q/rps_cpus" 2>/dev/null || true; done
        "$TC_BIN" qdisc replace dev swlan0 root handle 1: mq 2>/dev/null || true
        for i in 1 2 3 4; do
            "$TC_BIN" qdisc replace dev swlan0 parent 1:$i fq_codel limit 1024 flows 1024 target 3ms interval 40ms quantum 1514 noecn 2>/dev/null || true
        done
    fi
    # Keep hop_limit=64 on any newly created cellular/tether interface and re-verify GNM_HL + tc egress TTL/HL clamp
    # unless Raw Passthrough mode is active!
    if [ "$(cat "$ETH_STATE/usb_raw_passthrough" 2>/dev/null | tr -d ' \r\n')" != "1" ]; then
    for hl_file in /proc/sys/net/ipv6/conf/*/hop_limit; do
        case "$hl_file" in
            */rmnet*/hop_limit|*/v4-rmnet*/hop_limit|*/swlan*/hop_limit|*/rndis*/hop_limit|*/mbim*/hop_limit|*/eth0/hop_limit|*/ccmni*/hop_limit)
                [ "$(cat "$hl_file" 2>/dev/null)" = "64" ] || echo 64 > "$hl_file" 2>/dev/null || true
                ;;
        esac
    done
    ip6tables -w 2 -t mangle -C POSTROUTING -j GNM_HL 2>/dev/null || setup_gnm_hl_chain
    apply_egress_ttl_hl_tc
    fi
    # Protect TCP buffers from ConnectivityService shrinking tcp_wmem max down to 1 MB unless user saved custom socket tuning
    if should_apply_profile_group conntrack_buffers && [ ! -f "$ETH_STATE/packet_optimizer/socket_custom" ]; then
        cur_wmax=$(sysctl -n net.ipv4.tcp_wmem 2>/dev/null | awk '{print $3}')
        cur_rmax=$(sysctl -n net.ipv4.tcp_rmem 2>/dev/null | awk '{print $3}')
        case "$cur_wmax" in ''|*[!0-9]*) cur_wmax=0 ;; esac
        case "$cur_rmax" in ''|*[!0-9]*) cur_rmax=0 ;; esac
        [ "$cur_rmax" -lt 16777216 ] && sysctl -w net.ipv4.tcp_rmem="4096 262144 16777216" >/dev/null 2>&1 || true
        [ "$cur_wmax" -lt 8388608 ] && sysctl -w net.ipv4.tcp_wmem="4096 131072 8388608" >/dev/null 2>&1 || true
    fi
    if [ -r "$ETH_STATE/packet_optimizer/transport.override" ]; then
        apply_transport_override
    elif [ -f "$ETH_STATE/ultra_stable_profile" ]; then
        [ "$(sysctl -n net.core.rmem_max 2>/dev/null)" = "16777216" ] || sysctl -w net.core.rmem_max=16777216 net.core.wmem_max=16777216 net.core.rmem_default=262144 net.core.wmem_default=262144 >/dev/null 2>&1 || true
        [ "$(sysctl -n net.core.netdev_budget_usecs 2>/dev/null)" = "2000" ] || sysctl -w net.core.netdev_budget_usecs=2000 >/dev/null 2>&1 || true
        [ "$(sysctl -n net.core.netdev_budget 2>/dev/null)" = "300" ] || sysctl -w net.core.netdev_budget=300 >/dev/null 2>&1 || true
        [ "$(sysctl -n net.core.netdev_max_backlog 2>/dev/null)" = "8192" ] || sysctl -w net.core.netdev_max_backlog=8192 >/dev/null 2>&1 || true
        [ "$(sysctl -n net.core.busy_poll 2>/dev/null)" = "0" ] || sysctl -w net.core.busy_poll=0 net.core.busy_read=0 >/dev/null 2>&1 || true
        [ "$(sysctl -n net.ipv4.tcp_notsent_lowat 2>/dev/null)" = "32768" ] || sysctl -w net.ipv4.tcp_notsent_lowat=32768 >/dev/null 2>&1 || true
        [ "$(sysctl -n net.ipv4.tcp_limit_output_bytes 2>/dev/null)" = "131072" ] || sysctl -w net.ipv4.tcp_limit_output_bytes=131072 >/dev/null 2>&1 || true
        [ "$(sysctl -n net.netfilter.nf_conntrack_max 2>/dev/null)" = "262144" ] || sysctl -w net.netfilter.nf_conntrack_max=262144 >/dev/null 2>&1 || true
        pin_net_irqs_big
    elif should_apply_profile_group tcp_network; then
        [ "$(sysctl -n net.core.netdev_budget_usecs 2>/dev/null)" = "8000" ] || sysctl -w net.core.netdev_budget_usecs=8000 >/dev/null 2>&1 || true
        [ "$(sysctl -n net.core.netdev_budget 2>/dev/null)" = "1200" ] || sysctl -w net.core.netdev_budget=1200 >/dev/null 2>&1 || true
        [ -f "$ETH_STATE/packet_optimizer/socket_custom" ] || [ "$(sysctl -n net.core.netdev_max_backlog 2>/dev/null)" = "8192" ] || sysctl -w net.core.netdev_max_backlog=8192 >/dev/null 2>&1 || true
        [ "$(sysctl -n net.ipv4.tcp_notsent_lowat 2>/dev/null)" = "131072" ] || sysctl -w net.ipv4.tcp_notsent_lowat=131072 >/dev/null 2>&1 || true
    fi
    if [ ! -f "$ETH_STATE/ultra_stable_profile" ] && should_apply_profile_group irq_affinity; then
        pin_net_irqs_big
    fi
    reconcile_cdrx_keepawake
    # Only run full stealth.conf rebuild if file changed or an enabled DNS redirect rule is missing (prevents 30s iptables churn!)
    SC_FILE="$ETH_STATE/stealth.conf"
    SC_SIG=$(cksum "$SC_FILE" 2>/dev/null | awk '{print $1":"$2}')
    SC_NEED_DNS=0
    if grep -q '^DNS_REDIRECT=1$' "$SC_FILE" 2>/dev/null && \
       ! iptables -w 2 -t nat -L PREROUTING -n 2>/dev/null | grep -q "dpt:53 "; then
        SC_NEED_DNS=1
    fi
    if [ ! -f "$SC_FILE" ] || [ "$SC_SIG" != "$LAST_STEALTH_SIG" ] || [ "$SC_NEED_DNS" = "1" ]; then
        apply_stealth_conf
        LAST_STEALTH_SIG=$(cksum "$SC_FILE" 2>/dev/null | awk '{print $1":"$2}')
    fi
    # Keep IPv4 FORWARD & WAN POSTROUTING free of duplicate TCPMSS outside tetherctrl_mangle_FORWARD and exactly one IPv6 TCPMSS
    while iptables -w 2 -t mangle -D FORWARD -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null; do :; done
    for wan_pat in 'rmnet+' 'v4-rmnet+' 'ccmni+'; do
        while iptables -w 2 -t mangle -D POSTROUTING -o "$wan_pat" -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null; do :; done
        while ip6tables -w 2 -t mangle -D POSTROUTING -o "$wan_pat" -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null; do :; done
    done
    ip6tables -w 2 -t mangle -C FORWARD -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || ip6tables -w 2 -t mangle -I FORWARD 1 -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true
}
apply_multi_device_aqm

# Persistent multi-device stealth profile (/data/adb/galaxy_suite_companion/stealth.conf)
# Managed by GalaxyNetMaster TetherStealthManager and reconciled on boot & periodically.
apply_stealth_conf() {
    STEALTH_CONF="$ETH_STATE/stealth.conf"
    if [ ! -f "$STEALTH_CONF" ]; then
        cat > "$STEALTH_CONF" <<'EOF'
TTL_ENABLED=1
TTL_VALUE=64
DUN_BYPASS=1
IPV6_NAT66=0
IPV4_ONLY_TETHER=0
DNS_REDIRECT=0
DNS_SERVER=1.1.1.1
BLOCK_DOT_853=0
OS_PROBE_SHIELD=1
LAN_LEAK_BLOCK=1
TCP_TS_ZERO=0
BLOCK_DOH_443=0
BLOCK_QUIC_UDP443=0
BLOCK_HOTSPOT_RA=0
ICMP_TRACEROUTE_BLOCK=0
DSCP_NORMALIZE=0
EOF
        chmod 600 "$STEALTH_CONF" 2>/dev/null || true
    fi
    # Defaults
    S_TTL_EN=1; S_TTL=64; S_DUN=1; S_NAT66=0; S_V4ONLY=0; S_DNS=0; S_DNS_IP=1.1.1.1; S_DOT=0; S_PROBE=1; S_LAN=1; S_TS0=0
    S_DOH=0; S_QUIC=0; S_RA=0; S_ICMP=0; S_DSCP=0
    while IFS='=' read -r k v; do
        case "$k" in
            TTL_ENABLED) S_TTL_EN=$v ;;
            TTL_VALUE) S_TTL=$v ;;
            DUN_BYPASS) S_DUN=$v ;;
            IPV6_NAT66) S_NAT66=$v ;;
            IPV4_ONLY_TETHER) S_V4ONLY=$v ;;
            DNS_REDIRECT) S_DNS=$v ;;
            DNS_SERVER) S_DNS_IP=$v ;;
            BLOCK_DOT_853) S_DOT=$v ;;
            OS_PROBE_SHIELD) S_PROBE=$v ;;
            LAN_LEAK_BLOCK) S_LAN=$v ;;
            TCP_TS_ZERO) S_TS0=$v ;;
            BLOCK_DOH_443) S_DOH=$v ;;
            BLOCK_QUIC_UDP443) S_QUIC=$v ;;
            BLOCK_HOTSPOT_RA) S_RA=$v ;;
            ICMP_TRACEROUTE_BLOCK) S_ICMP=$v ;;
            DSCP_NORMALIZE) S_DSCP=$v ;;
        esac
    done < "$STEALTH_CONF"

    # Match IPv6 DNS server to selected IPv4 DNS profile
    case "$S_DNS_IP" in
        8.8.*) S_DNS6="2001:4860:4860::8888" ;;
        94.140.*) S_DNS6="2a10:50c0::ad1:ff" ;;
        9.9.9.*) S_DNS6="2620:fe::fe" ;;
        *) S_DNS6="2606:4700:4700::1111" ;;
    esac

    # Carrier DUN APN & Entitlement Bypass
    if [ "$S_DUN" = "1" ]; then
        settings put global tether_dun_required 0 2>/dev/null
        settings put global tether_dun_apn "" 2>/dev/null
        settings put global tether_entitlement_check_state 0 2>/dev/null
        setprop net.tethering.noprovisioning true 2>/dev/null
        setprop persist.sys.tether.noprovisioning true 2>/dev/null
        setprop persist.sys.tether_provisioning 0 2>/dev/null
        pm disable com.sec.mhs.smarttethering >/dev/null 2>&1 || true
        pm disable com.samsung.android.smarttethering >/dev/null 2>&1 || true
        settings put global persistent_wifi_ap_smart_tethering 0 2>/dev/null
    fi

    # BPF Offload coordination (needed when IPV6_NAT66 or IPV4_ONLY_TETHER is enabled)
    if [ "$S_NAT66" = "1" ] || [ "$S_V4ONLY" = "1" ]; then
        [ "$(settings get global tether_offload_disabled 2>/dev/null)" = "1" ] || settings put global tether_offload_disabled 1 2>/dev/null
    fi

    # IPv4-Only Tether Mode (collapses ALL 5-6 devices behind single phone IPv4/CLAT address; phone keeps native IPv6)
    ip6tables -w 2 -N GNM_V4ONLY 2>/dev/null || ip6tables -w 2 -F GNM_V4ONLY 2>/dev/null || true
    while ip6tables -w 2 -D FORWARD -j GNM_V4ONLY 2>/dev/null; do :; done
    if [ "$S_V4ONLY" = "1" ]; then
        for cif in 'swlan+' 'rndis+' 'ap+' 'usb+' 'eth+'; do
            for wif in 'rmnet+' 'ccmni+'; do
                ip6tables -w 2 -A GNM_V4ONLY -i "$cif" -o "$wif" -j DROP 2>/dev/null || true
            done
        done
        ip6tables -w 2 -I FORWARD 1 -j GNM_V4ONLY 2>/dev/null || true
    fi

    # Single-IP IPv6 NAT66 Masquerade (hides all client IPv6 IIDs & EUI-64 ff:fe MAC addresses behind phone IPv6)
    if [ "$S_NAT66" = "1" ] && [ "$S_V4ONLY" != "1" ]; then
        for wan_pat in 'rmnet+' 'ccmni+'; do
            ip6tables -w 2 -t nat -C POSTROUTING -o "$wan_pat" -j MASQUERADE 2>/dev/null || \
                ip6tables -w 2 -t nat -A POSTROUTING -o "$wan_pat" -j MASQUERADE 2>/dev/null || true
        done
    else
        for wan_pat in 'rmnet+' 'ccmni+'; do
            while ip6tables -w 2 -t nat -D POSTROUTING -o "$wan_pat" -j MASQUERADE 2>/dev/null; do :; done
        done
    fi

    # Downstream IPv4 + IPv6 DNS Redirection
    while iptables -w 2 -t nat -D PREROUTING -p udp --dport 53 -j DNAT --to-destination 1.1.1.1:53 2>/dev/null; do :; done
    while iptables -w 2 -t nat -D PREROUTING -p tcp --dport 53 -j DNAT --to-destination 1.1.1.1:53 2>/dev/null; do :; done
    if [ "$S_DNS" = "1" ]; then
        for iface in swlan0 ap0 wlan1 rndis0 usb0 eth0 eth1; do
            iptables -w 2 -t nat -C PREROUTING -i "$iface" -p udp --dport 53 -j DNAT --to-destination "$S_DNS_IP:53" 2>/dev/null || iptables -w 2 -t nat -I PREROUTING 1 -i "$iface" -p udp --dport 53 -j DNAT --to-destination "$S_DNS_IP:53" 2>/dev/null || true
            iptables -w 2 -t nat -C PREROUTING -i "$iface" -p tcp --dport 53 -j DNAT --to-destination "$S_DNS_IP:53" 2>/dev/null || iptables -w 2 -t nat -I PREROUTING 1 -i "$iface" -p tcp --dport 53 -j DNAT --to-destination "$S_DNS_IP:53" 2>/dev/null || true
            ip6tables -w 2 -t nat -C PREROUTING -i "$iface" -p udp --dport 53 -j DNAT --to-destination "[$S_DNS6]:53" 2>/dev/null || ip6tables -w 2 -t nat -I PREROUTING 1 -i "$iface" -p udp --dport 53 -j DNAT --to-destination "[$S_DNS6]:53" 2>/dev/null || true
            ip6tables -w 2 -t nat -C PREROUTING -i "$iface" -p tcp --dport 53 -j DNAT --to-destination "[$S_DNS6]:53" 2>/dev/null || ip6tables -w 2 -t nat -I PREROUTING 1 -i "$iface" -p tcp --dport 53 -j DNAT --to-destination "[$S_DNS6]:53" 2>/dev/null || true
        done
        for wan_pat in 'rmnet+' 'ccmni+'; do
            ip6tables -w 2 -t nat -C POSTROUTING -o "$wan_pat" -p udp --dport 53 -j MASQUERADE 2>/dev/null || ip6tables -w 2 -t nat -A POSTROUTING -o "$wan_pat" -p udp --dport 53 -j MASQUERADE 2>/dev/null || true
            ip6tables -w 2 -t nat -C POSTROUTING -o "$wan_pat" -p tcp --dport 53 -j MASQUERADE 2>/dev/null || ip6tables -w 2 -t nat -A POSTROUTING -o "$wan_pat" -p tcp --dport 53 -j MASQUERADE 2>/dev/null || true
        done
    fi

    # Optional: Block client DoT port 853 so hardcoded DoT falls back to redirected port 53
    iptables -w 2 -N GNM_DOT_BLOCK 2>/dev/null || iptables -w 2 -F GNM_DOT_BLOCK 2>/dev/null || true
    ip6tables -w 2 -N GNM_DOT_BLOCK 2>/dev/null || ip6tables -w 2 -F GNM_DOT_BLOCK 2>/dev/null || true
    while iptables -w 2 -D FORWARD -j GNM_DOT_BLOCK 2>/dev/null; do :; done
    while ip6tables -w 2 -D FORWARD -j GNM_DOT_BLOCK 2>/dev/null; do :; done
    if [ "$S_DOT" = "1" ]; then
        for cif in 'swlan+' 'rndis+' 'ap+' 'usb+' 'eth+'; do
            iptables -w 2 -A GNM_DOT_BLOCK -i "$cif" -p tcp --dport 853 -j REJECT --reject-with tcp-reset 2>/dev/null || true
            iptables -w 2 -A GNM_DOT_BLOCK -i "$cif" -p udp --dport 853 -j DROP 2>/dev/null || true
            ip6tables -w 2 -A GNM_DOT_BLOCK -i "$cif" -p tcp --dport 853 -j REJECT --reject-with tcp-reset 2>/dev/null || true
            ip6tables -w 2 -A GNM_DOT_BLOCK -i "$cif" -p udp --dport 853 -j DROP 2>/dev/null || true
        done
        iptables -w 2 -I FORWARD 1 -j GNM_DOT_BLOCK 2>/dev/null || true
        ip6tables -w 2 -I FORWARD 1 -j GNM_DOT_BLOCK 2>/dev/null || true
    fi

    # OS / Windows NCSI / Captive-Portal Probe Shield (IPv4 + IPv6 HTTP port 80)
    while iptables -w 2 -D FORWARD -p tcp --dport 80 -m string --string "msftconnecttest" --algo bm -j DROP 2>/dev/null; do :; done
    while iptables -w 2 -D FORWARD -p tcp --dport 80 -m string --string "msftncsi" --algo bm -j DROP 2>/dev/null; do :; done
    iptables -w 2 -N GNM_PROBES 2>/dev/null || iptables -w 2 -F GNM_PROBES 2>/dev/null || true
    ip6tables -w 2 -N GNM_PROBES 2>/dev/null || ip6tables -w 2 -F GNM_PROBES 2>/dev/null || true
    while iptables -w 2 -D FORWARD -j GNM_PROBES 2>/dev/null; do :; done
    while ip6tables -w 2 -D FORWARD -j GNM_PROBES 2>/dev/null; do :; done
    if [ "$S_PROBE" = "1" ]; then
        for sig in msftconnecttest msftncsi captive.apple.com captive.g.aaplimg.com nmcheck.gnome.org connectivity-check.ubuntu.com connectivitycheck.gstatic.com clients3.google.com detectportal.firefox.com network-test.debian.org; do
            iptables -w 2 -A GNM_PROBES -p tcp --dport 80 -m string --string "$sig" --algo bm -j DROP 2>/dev/null || true
            ip6tables -w 2 -A GNM_PROBES -p tcp --dport 80 -m string --string "$sig" --algo bm -j DROP 2>/dev/null || true
        done
        iptables -w 2 -I FORWARD 1 -j GNM_PROBES 2>/dev/null || true
        ip6tables -w 2 -I FORWARD 1 -j GNM_PROBES 2>/dev/null || true
    fi

    # Optional: Block Client DoH (TCP/UDP 443 to well-known public DNS IPs)
    iptables -w 2 -N GNM_DOH_BLOCK 2>/dev/null || iptables -w 2 -F GNM_DOH_BLOCK 2>/dev/null || true
    ip6tables -w 2 -N GNM_DOH_BLOCK 2>/dev/null || ip6tables -w 2 -F GNM_DOH_BLOCK 2>/dev/null || true
    while iptables -w 2 -D FORWARD -j GNM_DOH_BLOCK 2>/dev/null; do :; done
    while ip6tables -w 2 -D FORWARD -j GNM_DOH_BLOCK 2>/dev/null; do :; done
    if [ "$S_DOH" = "1" ]; then
        for cif in 'swlan+' 'rndis+' 'ap+' 'usb+' 'eth+'; do
            for dip4 in 1.1.1.1 1.0.0.1 8.8.8.8 8.8.4.4 9.9.9.9 149.112.112.112 94.140.14.14 94.140.15.15 208.67.222.222 208.67.220.220; do
                iptables -w 2 -A GNM_DOH_BLOCK -i "$cif" -d "$dip4" -p tcp --dport 443 -j REJECT --reject-with tcp-reset 2>/dev/null || true
                iptables -w 2 -A GNM_DOH_BLOCK -i "$cif" -d "$dip4" -p udp --dport 443 -j DROP 2>/dev/null || true
            done
            for dip6 in 2606:4700:4700::1111 2606:4700:4700::1001 2001:4860:4860::8888 2001:4860:4860::8844 2620:fe::fe 2620:fe::9 2a10:50c0::ad1:ff 2a10:50c0::ad2:ff; do
                ip6tables -w 2 -A GNM_DOH_BLOCK -i "$cif" -d "$dip6" -p tcp --dport 443 -j REJECT --reject-with tcp-reset 2>/dev/null || true
                ip6tables -w 2 -A GNM_DOH_BLOCK -i "$cif" -d "$dip6" -p udp --dport 443 -j DROP 2>/dev/null || true
            done
        done
        iptables -w 2 -I FORWARD 1 -j GNM_DOH_BLOCK 2>/dev/null || true
        ip6tables -w 2 -I FORWARD 1 -j GNM_DOH_BLOCK 2>/dev/null || true
    fi

    # Optional: Block Client QUIC / HTTP3 (UDP 443) so browsers fall back to TCP TLS 1.3
    iptables -w 2 -N GNM_QUIC_BLOCK 2>/dev/null || iptables -w 2 -F GNM_QUIC_BLOCK 2>/dev/null || true
    ip6tables -w 2 -N GNM_QUIC_BLOCK 2>/dev/null || ip6tables -w 2 -F GNM_QUIC_BLOCK 2>/dev/null || true
    while iptables -w 2 -D FORWARD -j GNM_QUIC_BLOCK 2>/dev/null; do :; done
    while ip6tables -w 2 -D FORWARD -j GNM_QUIC_BLOCK 2>/dev/null; do :; done
    if [ "$S_QUIC" = "1" ]; then
        for cif in 'swlan+' 'rndis+' 'ap+' 'usb+' 'eth+'; do
            iptables -w 2 -A GNM_QUIC_BLOCK -i "$cif" -p udp --dport 443 -j REJECT --reject-with icmp-port-unreachable 2>/dev/null || true
            ip6tables -w 2 -A GNM_QUIC_BLOCK -i "$cif" -p udp --dport 443 -j REJECT --reject-with icmp6-port-unreachable 2>/dev/null || true
        done
        iptables -w 2 -I FORWARD 1 -j GNM_QUIC_BLOCK 2>/dev/null || true
        ip6tables -w 2 -I FORWARD 1 -j GNM_QUIC_BLOCK 2>/dev/null || true
    fi

    # Optional: Block Hotspot/Tether IPv6 Router Advertisements (ICMPv6 type 134)
    ip6tables -w 2 -N GNM_RA_BLOCK 2>/dev/null || ip6tables -w 2 -F GNM_RA_BLOCK 2>/dev/null || true
    while ip6tables -w 2 -D OUTPUT -j GNM_RA_BLOCK 2>/dev/null; do :; done
    if [ "$S_RA" = "1" ]; then
        for cif in 'swlan+' 'rndis+' 'ap+' 'usb+' 'eth+'; do
            ip6tables -w 2 -A GNM_RA_BLOCK -o "$cif" -p icmpv6 --icmpv6-type 134 -j DROP 2>/dev/null || true
        done
        ip6tables -w 2 -I OUTPUT 1 -j GNM_RA_BLOCK 2>/dev/null || true
    fi

    # Optional: Suppress outbound forwarded ICMP/ICMPv6 time-exceeded (traceroute / hop leak)
    iptables -w 2 -N GNM_ICMP_LEAK 2>/dev/null || iptables -w 2 -F GNM_ICMP_LEAK 2>/dev/null || true
    ip6tables -w 2 -N GNM_ICMP_LEAK 2>/dev/null || ip6tables -w 2 -F GNM_ICMP_LEAK 2>/dev/null || true
    while iptables -w 2 -D FORWARD -j GNM_ICMP_LEAK 2>/dev/null; do :; done
    while ip6tables -w 2 -D FORWARD -j GNM_ICMP_LEAK 2>/dev/null; do :; done
    if [ "$S_ICMP" = "1" ]; then
        for wp in 'rmnet+' 'v4-rmnet+' 'ccmni+'; do
            iptables -w 2 -A GNM_ICMP_LEAK -o "$wp" -p icmp --icmp-type time-exceeded -j DROP 2>/dev/null || true
        done
        for wp in 'rmnet+' 'ccmni+'; do
            ip6tables -w 2 -A GNM_ICMP_LEAK -o "$wp" -p icmpv6 --icmpv6-type 3 -j DROP 2>/dev/null || true
        done
        iptables -w 2 -I FORWARD 1 -j GNM_ICMP_LEAK 2>/dev/null || true
        ip6tables -w 2 -I FORWARD 1 -j GNM_ICMP_LEAK 2>/dev/null || true
    fi

    # Optional: Normalize DSCP/TOS to 0 (CS0) for forwarded WAN traffic
    iptables -w 2 -t mangle -N GNM_DSCP_NORM 2>/dev/null || iptables -w 2 -t mangle -F GNM_DSCP_NORM 2>/dev/null || true
    ip6tables -w 2 -t mangle -N GNM_DSCP_NORM 2>/dev/null || ip6tables -w 2 -t mangle -F GNM_DSCP_NORM 2>/dev/null || true
    while iptables -w 2 -t mangle -D POSTROUTING -j GNM_DSCP_NORM 2>/dev/null; do :; done
    while ip6tables -w 2 -t mangle -D POSTROUTING -j GNM_DSCP_NORM 2>/dev/null; do :; done
    if [ "$S_DSCP" = "1" ]; then
        for wp in 'rmnet+' 'v4-rmnet+' 'ccmni+'; do
            iptables -w 2 -t mangle -A GNM_DSCP_NORM -o "$wp" -m dscp ! --dscp 0 -j DSCP --set-dscp 0 2>/dev/null || true
        done
        for wp in 'rmnet+' 'ccmni+'; do
            ip6tables -w 2 -t mangle -A GNM_DSCP_NORM -o "$wp" -m dscp ! --dscp 0 -j DSCP --set-dscp 0 2>/dev/null || true
        done
        iptables -w 2 -t mangle -I POSTROUTING 1 -j GNM_DSCP_NORM 2>/dev/null || true
        ip6tables -w 2 -t mangle -I POSTROUTING 1 -j GNM_DSCP_NORM 2>/dev/null || true
    fi

    # LAN / Camera / IoT Discovery Leak Blocker (prevents forwarding mDNS/SSDP/LLMNR/NetBIOS/SMB to cellular WAN)
    iptables -w 2 -N GNM_LAN_LEAK 2>/dev/null || iptables -w 2 -F GNM_LAN_LEAK 2>/dev/null || true
    ip6tables -w 2 -N GNM_LAN_LEAK 2>/dev/null || ip6tables -w 2 -F GNM_LAN_LEAK 2>/dev/null || true
    while iptables -w 2 -D FORWARD -j GNM_LAN_LEAK 2>/dev/null; do :; done
    while ip6tables -w 2 -D FORWARD -j GNM_LAN_LEAK 2>/dev/null; do :; done
    if [ "$S_LAN" = "1" ]; then
        for wp in 'rmnet+' 'v4-rmnet+' 'ccmni+'; do
            for lport in 137 138 139 445 1900 5353 5355; do
                iptables -w 2 -A GNM_LAN_LEAK -o "$wp" -p udp --dport "$lport" -j DROP 2>/dev/null || true
                iptables -w 2 -A GNM_LAN_LEAK -o "$wp" -p tcp --dport "$lport" -j DROP 2>/dev/null || true
            done
        done
        for wp in 'rmnet+' 'ccmni+'; do
            for lport in 137 138 139 445 1900 5353 5355; do
                ip6tables -w 2 -A GNM_LAN_LEAK -o "$wp" -p udp --dport "$lport" -j DROP 2>/dev/null || true
                ip6tables -w 2 -A GNM_LAN_LEAK -o "$wp" -p tcp --dport "$lport" -j DROP 2>/dev/null || true
            done
        done
        iptables -w 2 -I FORWARD 1 -j GNM_LAN_LEAK 2>/dev/null || true
        ip6tables -w 2 -I FORWARD 1 -j GNM_LAN_LEAK 2>/dev/null || true
    fi

    # TCP Timestamps (user override via stealth.conf or legacy tcp_timestamps_override)
    if should_apply_profile_group tcp_network; then
        if [ "$S_TS0" = "1" ] || { [ -f "$ETH_STATE/tcp_timestamps_override" ] && [ "$(cat "$ETH_STATE/tcp_timestamps_override" 2>/dev/null)" = "0" ]; }; then
            sysctl -w net.ipv4.tcp_timestamps=0 2>/dev/null
        else
            sysctl -w net.ipv4.tcp_timestamps=1 2>/dev/null
        fi
    fi
}
apply_stealth_conf

echo "Applied Carrier Hotspot & Tethering Anti-Detection Stealth Engine" >> "$LOG"

# ── 14. Samsung USB Ethernet Auto-Rename & Routing Engine ─────────────────────
fix_usbeth() {
    if [ -f "$ETH_STATE/bridge_owner" ] || [ -f "$ETH_STATE/bridge_active" ]; then
        return 0
    fi
    for iface in /sys/class/net/usb*; do
        [ -d "$iface" ] || continue
        dev=$(basename "$iface")
        target="eth0"
        [ -d "/sys/class/net/eth0" ] && target="eth1"
        ip link set "$dev" down 2>/dev/null
        ip link set "$dev" name "$target" 2>/dev/null
        ip link set "$target" up 2>/dev/null
        echo "Renamed $dev -> $target" >> "$LOG"
    done
}
[ -e /data/local/tmp/galaxy_net_master_usb_boot_media.state ] || [ "$(cat "$ETH_STATE/usb_ncm_mode" 2>/dev/null)" = "1" ] || [ "$(cat "$ETH_STATE/usb_mbim_mode" 2>/dev/null)" = "1" ] || fix_usbeth

setup_eth0_tether() {
    if [ -f "$ETH_STATE/bridge_owner" ] || [ -f "$ETH_STATE/bridge_active" ]; then
        return 0
    fi
    [ -d /sys/class/net/eth0 ] || return 0
    if [ "$(cat /sys/class/net/eth0/address 2>/dev/null)" = "02:4e:43:4d:00:01" ]; then
        return 0
    fi
    ip link set dev eth0 up 2>/dev/null
    if should_apply_profile_group rps_steering; then
        echo "c0" > /sys/class/net/eth0/queues/rx-0/rps_cpus 2>/dev/null
        echo 4096 > /sys/class/net/eth0/queues/rx-0/rps_flow_cnt 2>/dev/null
    fi
    if [ "$(getprop persist.gnm.ethernet_tether 2>/dev/null)" = "0" ]; then
        return 0
    fi
    if ! dumpsys ethernet 2>/dev/null | grep -q "Tethering interface mode: 2"; then
        HELPER="$MODDIR/system/bin/tether_bridge.jar"
        if [ -f "$HELPER" ]; then
            CLASSPATH=/apex/com.android.tethering/javalib/framework-tethering.jar:/apex/com.android.tethering/javalib/framework-connectivity.jar:"$HELPER" \
                app_process /system/bin TetherBridge start >> "$LOG" 2>&1
        fi
    fi
    sleep 2
    if dumpsys ethernet 2>/dev/null | grep -q "Tethering interface mode: 2"; then
        mtu_override="$ETH_STATE/eth0_mtu_override"
        if [ -r "$mtu_override" ]; then
            desired_mtu=$(tr -d ' \r\n' < "$mtu_override" 2>/dev/null)
            case "$desired_mtu" in
                ''|auto|AUTO|*[!0-9]*) ;;
                *)
                    if [ "$desired_mtu" -ge 1280 ] && [ "$desired_mtu" -le 1500 ]; then
                        current_mtu=$(cat /sys/class/net/eth0/mtu 2>/dev/null)
                        [ "$current_mtu" = "$desired_mtu" ] || ip link set dev eth0 mtu "$desired_mtu" 2>/dev/null
                    else
                        echo "Ignoring invalid eth0 MTU override: $desired_mtu" >> "$LOG"
                    fi
                    ;;
            esac
        fi
        return 0
    fi
    echo "Native Ethernet tethering request failed; leaving interface and Android network settings untouched" >> "$LOG"
    return 0
}

qdisc_log_fail() {
    fail_key="$1"
    fail_msg="$2"
    fail_flag="$ETH_STATE/qdisc_fail_$fail_key"
    if [ ! -f "$fail_flag" ]; then
        echo "$fail_msg" >> "$LOG"
        touch "$fail_flag" 2>/dev/null
    fi
}

qdisc_clear_fail() {
    rm -f "$ETH_STATE/qdisc_fail_$1" 2>/dev/null
}

qdisc_state_snapshot() {
    "$TC_BIN" qdisc show dev "$1" 2>/dev/null | awk '
        $1 == "qdisc" && ($4 == "root" || $4 == "parent") {
            $2 = ""
            line = ""
            for (i = 1; i <= NF; i++) {
                if ($i == "refcnt") { i++; continue }
                if ($i != "") line = line (line == "" ? "" : " ") $i
            }
            if (line != "") print line
        }
    ' | sort
}

qdisc_state_is_current() {
    iface="$1"
    override="$2"
    saved="$override/qdisc_state"
    [ -r "$saved" ] || return 1
    current=$(qdisc_state_snapshot "$iface")
    [ -n "$current" ] && [ "$current" = "$(cat "$saved" 2>/dev/null)" ]
}

save_qdisc_state() {
    iface="$1"
    override="$2"
    current=$(qdisc_state_snapshot "$iface")
    [ -n "$current" ] || return 1
    printf '%s\n' "$current" > "$override/qdisc_state.tmp" \
        && chmod 600 "$override/qdisc_state.tmp" \
        && mv "$override/qdisc_state.tmp" "$override/qdisc_state"
}

apply_saved_qdisc_override() {
    iface="$1"
    override="$2"
    [ -r "$override/qdisc_custom" ] || [ -r "$override/qdisc_fq_codel" ] \
        || [ -r "$override/qdisc_tbf" ] || [ -r "$override/qdisc_htb" ] \
        || [ -r "$override/qdisc" ] || return 0
    qdisc_state_is_current "$iface" "$override" && return 0

    qdisc_output=$("$TC_BIN" qdisc show dev "$iface" 2>/dev/null)
    root_kind=$(printf '%s\n' "$qdisc_output" | awk '$1 == "qdisc" && $4 == "root" { print $2; exit }')
    [ -n "$root_kind" ] || { qdisc_log_fail "$iface" "No root qdisc reported for $iface; saved qdisc was not applied"; return 0; }

    if [ -r "$override/qdisc_custom" ]; then
        IFS='|' read -r kind args < "$override/qdisc_custom"
        case "$kind" in fq|fq_codel|cake|htb|tbf|pie|mqprio|multiq|netem|red|gred|sfq|hhf|hfsc|drr|qfq|choke|sfb|dsmark|teql|prio|codel|pfifo|bfifo|pfifo_head_drop) ;; *) echo "Ignoring invalid saved qdisc name for $iface" >> "$LOG"; return 0 ;; esac
        [ "${#args}" -le 512 ] || { echo "Ignoring oversized saved qdisc options for $iface" >> "$LOG"; return 0; }
        printf '%s\n' "$args" | grep -Eq '^[A-Za-z0-9_.:/,@%+= -]*$' || { echo "Ignoring unsafe saved qdisc options for $iface" >> "$LOG"; return 0; }
        [ "$root_kind" != mq ] || { qdisc_log_fail "${iface}_custom" "Skipped saved root qdisc on multiqueue interface $iface"; return 0; }
        set -- $args
        if "$TC_BIN" qdisc replace dev "$iface" root "$kind" "$@" 2>/dev/null && save_qdisc_state "$iface" "$override"; then
            qdisc_clear_fail "${iface}_custom"
            echo "Reapplied saved $kind qdisc on $iface" >> "$LOG"
        else
            qdisc_log_fail "${iface}_custom" "Could not reapply saved $kind qdisc on $iface"
        fi
        return 0
    fi

    if [ -r "$override/qdisc_fq_codel" ]; then
        IFS=, read -r limit flows target_ms interval_ms quantum ecn_enabled < "$override/qdisc_fq_codel"
        case "$limit:$flows:$target_ms:$interval_ms:$quantum:$ecn_enabled" in *[!0-9:]*) limit= ;; esac
        if [ -z "$limit" ] || [ "$limit" -lt 64 ] || [ "$limit" -gt 100000 ] \
            || [ "$flows" -lt 16 ] || [ "$flows" -gt 65536 ] \
            || [ "$target_ms" -lt 1 ] || [ "$target_ms" -gt 100 ] \
            || [ "$interval_ms" -lt 10 ] || [ "$interval_ms" -gt 10000 ] \
            || [ "$quantum" -lt 256 ] || [ "$quantum" -gt 65535 ] \
            || [ "$ecn_enabled" -gt 1 ]; then
            echo "Ignoring invalid saved FQ-CoDel parameters for $iface" >> "$LOG"
            return 0
        fi
        ecn_mode=noecn
        [ "$ecn_enabled" -eq 1 ] && ecn_mode=ecn
        applied=1
        if [ "$root_kind" = mq ]; then
            parents=$(printf '%s\n' "$qdisc_output" | awk '$1 == "qdisc" && $4 == "parent" { print $5 }')
            [ -n "$parents" ] || { echo "No TX child queues reported for $iface" >> "$LOG"; return 0; }
            for parent in $parents; do
                "$TC_BIN" qdisc replace dev "$iface" parent "$parent" fq_codel limit "$limit" flows "$flows" target "${target_ms}ms" interval "${interval_ms}ms" quantum "$quantum" "$ecn_mode" 2>/dev/null || applied=0
            done
        elif [ "$root_kind" = fq ] || [ "$root_kind" = fq_codel ]; then
            "$TC_BIN" qdisc replace dev "$iface" root fq_codel limit "$limit" flows "$flows" target "${target_ms}ms" interval "${interval_ms}ms" quantum "$quantum" "$ecn_mode" 2>/dev/null || applied=0
        else
            qdisc_log_fail "${iface}_fqcodel" "FQ-CoDel override on $iface left unchanged because the root is $root_kind"
            return 0
        fi
        if [ "$applied" -eq 1 ] && save_qdisc_state "$iface" "$override"; then
            qdisc_clear_fail "${iface}_fqcodel"
            echo "Reapplied saved FQ-CoDel settings on $iface" >> "$LOG"
        else
            qdisc_log_fail "${iface}_fqcodel" "Could not reapply saved FQ-CoDel settings on $iface"
        fi
        return 0
    fi

    if [ -r "$override/qdisc_tbf" ]; then
        IFS=, read -r rate_mbps burst_kib latency_ms < "$override/qdisc_tbf"
        case "$rate_mbps" in ''|*[!0-9]*) rate_mbps= ;; esac
        case "$burst_kib" in ''|*[!0-9]*) burst_kib= ;; esac
        case "$latency_ms" in ''|*[!0-9]*) latency_ms= ;; esac
        if [ -n "$rate_mbps" ] && [ -n "$burst_kib" ] && [ -n "$latency_ms" ] \
            && [ "$rate_mbps" -ge 1 ] && [ "$rate_mbps" -le 1000 ] \
            && [ "$burst_kib" -ge 4 ] && [ "$burst_kib" -le 4096 ] \
            && [ "$latency_ms" -ge 10 ] && [ "$latency_ms" -le 2000 ] \
            && [ "$root_kind" != mq ]; then
            if "$TC_BIN" qdisc replace dev "$iface" root tbf rate "${rate_mbps}mbit" burst "${burst_kib}kb" latency "${latency_ms}ms" 2>/dev/null && save_qdisc_state "$iface" "$override"; then
                qdisc_clear_fail "${iface}_tbf"
                echo "Reapplied saved TBF settings on $iface" >> "$LOG"
            else
                qdisc_log_fail "${iface}_tbf" "Could not reapply saved TBF settings on $iface"
            fi
        else
            echo "Ignoring invalid or unsupported saved TBF settings for $iface" >> "$LOG"
        fi
        return 0
    fi

    if [ -r "$override/qdisc_htb" ]; then
        IFS=, read -r rate_mbps burst_kib < "$override/qdisc_htb"
        case "$rate_mbps:$burst_kib" in *[!0-9:]*) rate_mbps= ;; esac
        if [ -n "$rate_mbps" ] && [ "$rate_mbps" -ge 1 ] && [ "$rate_mbps" -le 1000 ] \
            && [ "$burst_kib" -ge 4 ] && [ "$burst_kib" -le 4096 ] && [ "$root_kind" != mq ]; then
            if "$TC_BIN" qdisc replace dev "$iface" root handle 1: htb default 10 2>/dev/null \
                && "$TC_BIN" class replace dev "$iface" parent 1: classid 1:10 htb rate "${rate_mbps}mbit" ceil "${rate_mbps}mbit" burst "${burst_kib}kb" 2>/dev/null \
                && "$TC_BIN" qdisc replace dev "$iface" parent 1:10 handle 10: fq_codel 2>/dev/null \
                && save_qdisc_state "$iface" "$override"; then
                qdisc_clear_fail "${iface}_htb"
                echo "Reapplied saved HTB settings on $iface" >> "$LOG"
            else
                qdisc_log_fail "${iface}_htb" "Could not reapply saved HTB settings on $iface"
            fi
        else
            echo "Ignoring invalid or unsupported saved HTB settings for $iface" >> "$LOG"
        fi
        return 0
    fi

    desired=$(cat "$override/qdisc" 2>/dev/null)
    case "$desired" in fq|fq_codel|cake) ;; *) return 0 ;; esac
    applied=1
    if [ "$root_kind" = mq ]; then
        parents=$(printf '%s\n' "$qdisc_output" | awk '$1 == "qdisc" && $4 == "parent" { print $5 }')
        [ -n "$parents" ] || { echo "No TX child queues reported for $iface" >> "$LOG"; return 0; }
        for parent in $parents; do
            current=$(printf '%s\n' "$qdisc_output" | awk -v p="$parent" '$1 == "qdisc" && $4 == "parent" && $5 == p { print $2; exit }')
            [ "$current" = "$desired" ] || "$TC_BIN" qdisc replace dev "$iface" parent "$parent" "$desired" 2>/dev/null || applied=0
        done
    elif [ "$root_kind" != "$desired" ]; then
        "$TC_BIN" qdisc replace dev "$iface" root "$desired" 2>/dev/null || applied=0
    fi
    if [ "$applied" -eq 1 ] && save_qdisc_state "$iface" "$override"; then
        qdisc_clear_fail "${iface}_${desired}"
        echo "Reapplied saved $desired qdisc on $iface" >> "$LOG"
    else
        qdisc_log_fail "${iface}_${desired}" "Could not reapply saved $desired qdisc on $iface"
    fi
}

apply_saved_tc_filter() {
    iface="$1"
    override="$2"
    direction="$3"
    case "$direction" in ingress) preference=65000 ;; egress) preference=65001 ;; *) return 0 ;; esac
    handle=0x474e4d
    saved="$override/tc_filter_$direction"
    [ -r "$saved" ] || return 0
    IFS='|' read -r protocol classifier matches actions < "$saved"
    case "$protocol" in ip|ip6|all) ;; *) echo "Ignoring invalid saved filter protocol on $iface/$direction" >> "$LOG"; return 0 ;; esac
    case "$classifier" in flower|fw|matchall|cgroup|bpf|basic|u32|flow|route|tcindex) ;; *) echo "Ignoring invalid saved classifier on $iface/$direction" >> "$LOG"; return 0 ;; esac
    handle=0x474e4d
    classifier_args=$matches
    if [ "$classifier" = fw ]; then
        case "$matches" in ''|*[!0-9]*)
            case "$matches" in 0x*[!0-9A-Fa-f]*|0x|'') echo "Ignoring invalid saved fw mark on $iface/$direction" >> "$LOG"; return 0 ;; esac
            ;;
        esac
        handle=$matches
        classifier_args=
    fi
    [ "${#matches}" -le 384 ] && [ "${#actions}" -le 384 ] || { echo "Ignoring oversized saved filter on $iface/$direction" >> "$LOG"; return 0; }
    printf '%s\n' "$matches" | grep -Eq '^[A-Za-z0-9_.:/,@%+= -]*$' || { echo "Ignoring unsafe saved match expression on $iface/$direction" >> "$LOG"; return 0; }
    printf '%s\n' "$actions" | grep -Eq '^[A-Za-z0-9_.:/,@%+= -]*$' || { echo "Ignoring unsafe saved action expression on $iface/$direction" >> "$LOG"; return 0; }
    case "$actions" in skbedit\ *|gact\ *|pedit\ *|csum\ *|nat\ *|bpf\ *|mirred\ *|police\ *|connmark\ *|skbmod\ *|vlan\ *|tunnel_key\ *|sample\ *|ipt\ *|simp\ *) ;; *) echo "Ignoring invalid saved action on $iface/$direction" >> "$LOG"; return 0 ;; esac
    [ -d "/sys/class/net/$iface" ] || return 0
    qdisc_output=$("$TC_BIN" qdisc show dev "$iface" 2>/dev/null)
    if ! printf '%s\n' "$qdisc_output" | grep -q 'qdisc clsact '; then
        "$TC_BIN" qdisc add dev "$iface" clsact 2>/dev/null || { qdisc_log_fail "${iface}_clsact" "Could not restore clsact on $iface"; return 0; }
    fi
    current=$("$TC_BIN" filter show dev "$iface" "$direction" 2>/dev/null)
    printf '%s\n' "$current" | grep -qi "handle $handle" && return 0
    if printf '%s\n' "$current" | grep -q "pref $preference"; then
        qdisc_log_fail "${iface}_flt_${direction}" "Saved filter on $iface/$direction conflicts with an existing preference; left it untouched"
        return 0
    fi
    if "$TC_BIN" filter replace dev "$iface" "$direction" protocol "$protocol" pref "$preference" handle "$handle" "$classifier" $classifier_args action $actions 2>/dev/null; then
        qdisc_clear_fail "${iface}_flt_${direction}"
        echo "Reapplied saved TC filter on $iface/$direction" >> "$LOG"
    else
        qdisc_log_fail "${iface}_flt_${direction}" "Could not reapply saved TC filter on $iface/$direction"
    fi
}

apply_saved_network_overrides() {
    override_root=/data/adb/galaxy_suite_companion/interface_overrides
    for override in "$override_root"/*; do
        [ -d "$override" ] || continue
        iface=${override##*/}
        case "$iface" in ''|*[!A-Za-z0-9_.:-]*) continue ;; esac
        [ -d "/sys/class/net/$iface" ] || continue

        if [ -r "$override/mtu" ]; then
            desired=$(cat "$override/mtu" 2>/dev/null)
            case "$desired" in ''|*[!0-9]*) desired= ;; esac
            if [ -n "$desired" ] && [ "$desired" -ge 576 ] && [ "$desired" -le 9000 ]; then
                current=$(cat "/sys/class/net/$iface/mtu" 2>/dev/null)
                [ "$current" = "$desired" ] || ip link set dev "$iface" mtu "$desired" 2>/dev/null
            fi
        fi

        if [ -r "$override/txqueuelen" ]; then
            desired=$(cat "$override/txqueuelen" 2>/dev/null)
            case "$desired" in ''|*[!0-9]*) desired= ;; esac
            if [ -n "$desired" ] && [ "$desired" -le 1000000 ]; then
                current=$(cat "/sys/class/net/$iface/tx_queue_len" 2>/dev/null)
                [ "$current" = "$desired" ] || ip link set dev "$iface" txqueuelen "$desired" 2>/dev/null
            fi
        fi

        if [ -r "$override/rps_cpus" ]; then
            desired=$(cat "$override/rps_cpus" 2>/dev/null)
            case "$desired" in ''|*[!0-9a-fA-F]*) desired= ;; esac
            if [ -n "$desired" ]; then
                for queue in /sys/class/net/$iface/queues/rx-*; do
                    [ -d "$queue" ] || continue
                    current=$(cat "$queue/rps_cpus" 2>/dev/null)
                    [ "$current" = "$desired" ] || echo "$desired" > "$queue/rps_cpus" 2>/dev/null
                done
            fi
        fi

        if [ -r "$override/rps_flow_cnt" ]; then
            desired=$(cat "$override/rps_flow_cnt" 2>/dev/null)
            case "$desired" in ''|*[!0-9]*) desired= ;; esac
            if [ -n "$desired" ] && [ "$desired" -le 65536 ]; then
                for queue in /sys/class/net/$iface/queues/rx-*; do
                    [ -d "$queue" ] || continue
                    current=$(cat "$queue/rps_flow_cnt" 2>/dev/null)
                    [ "$current" = "$desired" ] || echo "$desired" > "$queue/rps_flow_cnt" 2>/dev/null
                done
            fi
        fi

        if [ -r "$override/alias" ]; then
            desired=$(cat "$override/alias" 2>/dev/null)
            if [ "${#desired}" -le 255 ]; then
                current=$(cat "/sys/class/net/$iface/ifalias" 2>/dev/null)
                [ "$current" = "$desired" ] || ip link set dev "$iface" alias "$desired" 2>/dev/null
            fi
        fi

        if command -v "$TC_BIN" >/dev/null 2>&1 || [ -x "$TC_BIN" ]; then
            apply_saved_qdisc_override "$iface" "$override"
            apply_saved_tc_filter "$iface" "$override" ingress
            apply_saved_tc_filter "$iface" "$override" egress
        fi
    done

    default_qdisc_file=/data/adb/galaxy_suite_companion/default_qdisc_override
    if [ -r "$default_qdisc_file" ]; then
        desired=$(cat "$default_qdisc_file" 2>/dev/null)
        case "$desired" in fq|fq_codel|cake|pie)
            current=$(cat /proc/sys/net/core/default_qdisc 2>/dev/null)
            [ "$current" = "$desired" ] || echo "$desired" > /proc/sys/net/core/default_qdisc 2>/dev/null
            ;;
        esac
    fi

    tcp_cc_file=/data/adb/galaxy_suite_companion/tcp_cc_override
    if [ -r "$tcp_cc_file" ]; then
        desired_cc=$(cat "$tcp_cc_file" 2>/dev/null)
        if [ -n "$desired_cc" ] && grep -qw "$desired_cc" /proc/sys/net/ipv4/tcp_available_congestion_control 2>/dev/null; then
            cur_cc=$(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null)
            [ "$cur_cc" = "$desired_cc" ] || sysctl -w "net.ipv4.tcp_congestion_control=$desired_cc" >/dev/null 2>&1
        fi
    fi
}

# 5G/LTE CDRX Anti-Sleep UL-Only Keep-Awake (zero external traffic, ~5-9 kbps to carrier GW)
reconcile_cdrx_keepawake() {
    ms_file="$ETH_STATE/cdrx_keepawake_ms"
    pid_file="$ETH_STATE/cdrx_keepawake.pid"
    gw_file="$ETH_STATE/cdrx_keepawake.gw"
    ms=0
    [ -r "$ms_file" ] && ms=$(cat "$ms_file" 2>/dev/null | tr -dc '0-9')
    [ -z "$ms" ] && ms=0
    if [ "$ms" -lt 20 ] || [ "$ms" -gt 100 ]; then
        if [ -f "$pid_file" ]; then
            old_pid=$(cat "$pid_file" 2>/dev/null)
            [ -n "$old_pid" ] && kill "$old_pid" 2>/dev/null || true
            rm -f "$pid_file"
        fi
        if [ -f "$gw_file" ]; then
            old_gw=$(cat "$gw_file" 2>/dev/null)
            [ -n "$old_gw" ] && iptables -w 2 -t mangle -D OUTPUT -d "$old_gw" -p icmp -j ACCEPT 2>/dev/null || true
            rm -f "$gw_file"
        fi
        return 0
    fi
    gw=$(ip route show dev rmnet0 2>/dev/null | awk '/proto kernel.*src/{print $1}' | head -n 1 | sed 's|\.[0-9]*/.*|.1|')
    [ -n "$gw" ] || return 0
    old_pid=$(cat "$pid_file" 2>/dev/null || echo "")
    old_gw=$(cat "$gw_file" 2>/dev/null || echo "")
    if [ -n "$old_pid" ] && [ "$old_gw" = "$gw" ] && kill -0 "$old_pid" 2>/dev/null; then
        return 0
    fi
    [ -n "$old_pid" ] && kill "$old_pid" 2>/dev/null || true
    [ -n "$old_gw" ] && [ "$old_gw" != "$gw" ] && iptables -w 2 -t mangle -D OUTPUT -d "$old_gw" -p icmp -j ACCEPT 2>/dev/null || true
    iptables -w 2 -t mangle -C OUTPUT -d "$gw" -p icmp -j ACCEPT 2>/dev/null || iptables -w 2 -t mangle -I OUTPUT 1 -d "$gw" -p icmp -j ACCEPT 2>/dev/null || true
    printf '%s\n' "$gw" > "$gw_file"
    iv="0.0${ms}"
    [ "$ms" -eq 100 ] && iv="0.10"
    nohup ping -i "$iv" -s 0 -t 1 -q "$gw" >/dev/null 2>&1 </dev/null &
    echo $! > "$pid_file"
}

[ -e /data/local/tmp/galaxy_net_master_usb_boot_media.state ] || [ "$(cat "$ETH_STATE/usb_ncm_mode" 2>/dev/null)" = "1" ] || [ "$(cat "$ETH_STATE/usb_mbim_mode" 2>/dev/null)" = "1" ] || setup_eth0_tether

if [ -x "$MODDIR/startup_scripts.sh" ]; then
    sh "$MODDIR/startup_scripts.sh" apply >> "$LOG" 2>&1
fi
apply_saved_network_overrides
reconcile_cdrx_keepawake

enforce_acc_limits() {
    ACC_CONF=/data/adb/galaxy_acc.conf
    [ -r "$ACC_CONF" ] || return 0
    . "$ACC_CONF" 2>/dev/null
    CUR_CAP=$(cat "$BATT/capacity" 2>/dev/null || echo "")
    case "$CUR_CAP" in ''|*[!0-9]*) return 0 ;; esac
    if [ "${BYPASS:-0}" = "1" ]; then
        if [ "$CUR_CAP" -le 15 ]; then
            echo 100 > "$BATT/batt_full_capacity" 2>/dev/null
            echo 0 > "$BATT/normal_mode_bypass" 2>/dev/null
            echo 0 > "$BATT/batt_slate_mode" 2>/dev/null
        else
            echo 1 > "$BATT/normal_mode_bypass" 2>/dev/null
            echo 1 > "$BATT/batt_slate_mode" 2>/dev/null
        fi
        return 0
    fi
    [ "${ENABLED:-0}" = "1" ] || return 0
    case "${PAUSE_CAP:-}" in ''|*[!0-9]*) return 0 ;; esac
    case "${RESUME_CAP:-}" in ''|*[!0-9]*) return 0 ;; esac
    [ "$PAUSE_CAP" -ge 50 ] && [ "$PAUSE_CAP" -le 100 ] || return 0
    [ "$RESUME_CAP" -ge 20 ] && [ "$RESUME_CAP" -le 95 ] && [ "$RESUME_CAP" -le "$((PAUSE_CAP - 5))" ] || return 0
    if [ "$CUR_CAP" -le 15 ]; then
        echo 100 > "$BATT/batt_full_capacity" 2>/dev/null
        echo 0 > "$BATT/normal_mode_bypass" 2>/dev/null
        echo 0 > "$BATT/batt_slate_mode" 2>/dev/null
        return 0
    fi
    CUR_FULL=$(cat "$BATT/batt_full_capacity" 2>/dev/null || echo 100)
    [ "$CUR_FULL" = "$PAUSE_CAP" ] || echo "$PAUSE_CAP" > "$BATT/batt_full_capacity" 2>/dev/null
    SLATE=$(cat "$BATT/batt_slate_mode" 2>/dev/null || echo 0)
    [ "$SLATE" = "0" ] || echo 0 > "$BATT/batt_slate_mode" 2>/dev/null
    BYPASS_NOW=$(cat "$BATT/normal_mode_bypass" 2>/dev/null || echo "")
    if [ "$CUR_CAP" -ge "$PAUSE_CAP" ] && [ "$BYPASS_NOW" != "1" ]; then
        echo 1 > "$BATT/normal_mode_bypass" 2>/dev/null
    elif [ "$CUR_CAP" -le "$RESUME_CAP" ] && [ "$BYPASS_NOW" != "0" ]; then
        echo 0 > "$BATT/normal_mode_bypass" 2>/dev/null
    fi
}

# ── 15. Background Hotplug & Guardian Daemon (Singleton) ──────────────────────
if [ "$REARM_ONLY" = "1" ]; then
    echo "[$(date)] Galaxy Suite Companion re-arm completed (no duplicate daemon spawned)" >> "$LOG"
    exit 0
fi

GUARDIAN_PIDFILE="$ETH_STATE/guardian.pid"
GUARDIAN_BOOTID=$(cat /proc/sys/kernel/random/boot_id 2>/dev/null)
if [ -f "$GUARDIAN_PIDFILE" ]; then
    OLD_RAW=$(cat "$GUARDIAN_PIDFILE" 2>/dev/null)
    OLD_GPID=${OLD_RAW%%:*}
    OLD_BOOTID=${OLD_RAW#*:}
    [ "$OLD_BOOTID" = "$OLD_RAW" ] && OLD_BOOTID=""
    case "$OLD_GPID" in ''|*[!0-9]*) OLD_GPID="" ;; esac
    # Verify BOTH matching boot_id (if recorded) AND actual service.sh cmdline so a reused PID like media.codec never blocks boot!
    if [ -n "$OLD_GPID" ] && kill -0 "$OLD_GPID" 2>/dev/null && \
       { [ -z "$OLD_BOOTID" ] || [ "$OLD_BOOTID" = "$GUARDIAN_BOOTID" ]; } && \
       tr '\0' ' ' < "/proc/$OLD_GPID/cmdline" 2>/dev/null | grep -q "galaxy_suite_companion/service.sh"; then
        echo "[$(date)] Guardian loop already running (PID $OLD_GPID); exiting duplicate" >> "$LOG"
        exit 0
    fi
    rm -f "$GUARDIAN_PIDFILE" 2>/dev/null || true
fi

(
    acc_ticks=0
    maint_ticks=0
    is_screen_on() {
        for bl in /sys/class/leds/lcd-backlight/brightness /sys/class/backlight/*/brightness; do
            if [ -r "$bl" ]; then
                bv=$(cat "$bl" 2>/dev/null | tr -dc '0-9')
                [ -n "$bv" ] && [ "$bv" -gt 0 ] && return 0 || return 1
            fi
        done
        return 0
    }
    enforce_volte_off_slots() {
        local off_file="$ETH_STATE/volte_off_slots"
        [ -s "$off_file" ] || return 0
        local both_off=1
        grep -qx '0' "$off_file" 2>/dev/null || both_off=0
        grep -qx '1' "$off_file" 2>/dev/null || both_off=0
        if [ "$both_off" = "1" ]; then
            [ "$(getprop persist.dbg.volte_avail_ovr 2>/dev/null)" != "0" ] && (resetprop persist.dbg.volte_avail_ovr 0 2>/dev/null || setprop persist.dbg.volte_avail_ovr 0 2>/dev/null || true)
            [ "$(getprop persist.dbg.ims_volte_enable 2>/dev/null)" != "0" ] && (resetprop persist.dbg.ims_volte_enable 0 2>/dev/null || setprop persist.dbg.ims_volte_enable 0 2>/dev/null || true)
            [ "$(getprop persist.vendor.mtk.volte.enable 2>/dev/null)" != "0" ] && (resetprop persist.vendor.mtk.volte.enable 0 2>/dev/null || setprop persist.vendor.mtk.volte.enable 0 2>/dev/null || true)
        fi
        while read -r sl; do
            case "$sl" in 0|1) ;; *) continue ;; esac
            local fb="rmnet1" vkey="voicecall_type" tkey="videocall_type" mprop="persist.sys.ims.supportmmtel1"
            if [ "$sl" = "1" ]; then
                fb="rmnet5"; vkey="voicecall_type2"; tkey="videocall_type2"; mprop="persist.sys.ims.supportmmtel2"
            fi
            local iif=""
            [ -r "$ETH_STATE/ims_iface_slot$sl" ] && iif=$(cat "$ETH_STATE/ims_iface_slot$sl" 2>/dev/null | tr -d ' \r\n')
            [ -z "$iif" ] && iif="$fb"
            if [ "$(getprop "$mprop" 2>/dev/null)" != "0" ]; then
                resetprop "$mprop" 0 2>/dev/null || setprop "$mprop" 0 2>/dev/null || true
            fi
            local need_down=0
            local xml="/data/user_de/0/com.sec.imsservice/shared_prefs/imsswitch_$sl.xml"
            if [ -f "$xml" ] && grep -q 'name="enableIms" value="true"' "$xml" 2>/dev/null; then
                sed -i \
                    -e 's/\(<boolean name="enableIms" value="\)true\("\)/\1false\2/' \
                    -e 's/\(<boolean name="enableServiceVolte" value="\)true\("\)/\1false\2/' \
                    -e 's/\(<boolean name="enableServiceVowifi" value="\)true\("\)/\1false\2/' \
                    -e 's/\(<boolean name="mmtel" value="\)true\("\)/\1false\2/' \
                    -e 's/\(<boolean name="mmtel-video" value="\)true\("\)/\1false\2/' \
                    "$xml" 2>/dev/null || true
                [ "$sl" = "1" ] && sed -i 's/\(<int name="voicecall_type_RJIL_IN" value="\)0\("\)/\11\2/' "$xml" 2>/dev/null || true
                chown system:system "$xml" 2>/dev/null || true
                chmod 660 "$xml" 2>/dev/null || true
                local ipid
                ipid=$(pidof com.sec.imsservice 2>/dev/null)
                [ -n "$ipid" ] && kill -9 "$ipid" 2>/dev/null || true
                need_down=1
            fi
            if [ -d "/sys/class/net/$iif" ]; then
                local flg
                flg=$(cat "/sys/class/net/$iif/flags" 2>/dev/null)
                if [ -n "$flg" ] && [ $((flg & 1)) -ne 0 ]; then
                    need_down=1
                fi
            fi
            if [ "$need_down" = "1" ]; then
                settings put system "$vkey" 1 2>/dev/null || true
                settings put system "$tkey" 1 2>/dev/null || true
                cmd phone ims disable -s "$sl" </dev/null 2>/dev/null || true
                if [ -d "/sys/class/net/$iif" ]; then
                    /system/bin/ip -6 addr flush dev "$iif" scope global 2>/dev/null || true
                    /system/bin/ip link set dev "$iif" down 2>/dev/null || true
                fi
            fi
        done < "$off_file"
    }
    enforce_ims_rcs_vilte_off() {
        [ -f "$ETH_STATE/keep_ims_rcs_vilte" ] && return 0
        local changed=0 sl xml
        for sl in 0 1; do
            xml="/data/user_de/0/com.sec.imsservice/shared_prefs/imsswitch_$sl.xml"
            [ -f "$xml" ] || continue
            if grep -qE 'name="(enableServiceVilte|enableServiceRcs|enableServiceRcschat|rcs)" value="true"|name="rcs_user_setting_[^"]*" value="1"' "$xml" 2>/dev/null; then
                sed -i \
                    -e 's/\(name="enableServiceVilte" value="\)true"/\1false"/' \
                    -e 's/\(name="enableServiceRcs" value="\)true"/\1false"/' \
                    -e 's/\(name="enableServiceRcschat" value="\)true"/\1false"/' \
                    -e 's/\(name="rcs" value="\)true"/\1false"/' \
                    -e 's/\(name="rcs_user_setting_[^"]*" value="\)1"/\10"/g' \
                    "$xml" 2>/dev/null || true
                chown system:system "$xml" 2>/dev/null || true
                chmod 660 "$xml" 2>/dev/null || true
                changed=1
            fi
        done
        if [ "$changed" = "1" ]; then
            local ipid
            ipid=$(pidof com.sec.imsservice 2>/dev/null)
            [ -n "$ipid" ] && kill -9 "$ipid" 2>/dev/null || true
        fi
    }
    while true; do
        if is_screen_on; then
            sleep 8
        else
            sleep 20
        fi
        enforce_ims_rcs_vilte_off
        enforce_volte_off_slots
        PREF_PROTO=$(cat "$ETH_STATE/usb_preferred_protocol" 2>/dev/null | tr -d ' \r\n')
        if [ -z "$PREF_PROTO" ]; then
            if [ "$(cat "$ETH_STATE/usb_mbim_mode" 2>/dev/null)" = "1" ]; then PREF_PROTO="MBIM"
            elif [ "$(cat "$ETH_STATE/usb_ncm_mode" 2>/dev/null)" = "1" ]; then PREF_PROTO="NCM"
            else PREF_PROTO="RNDIS"; fi
        fi
        BRIDGE_CTL="$MODDIR/system/bin/gnm_bridge_ctl.sh"
        if [ -x "$BRIDGE_CTL" ] && [ -f "$ETH_STATE/bridge_enabled" ]; then
            sh "$BRIDGE_CTL" reconcile >> "$LOG" 2>&1
        fi
        MBIM_CTL="$MODDIR/system/bin/gnm_usb_mbim_ctl.sh"
        if [ -x "$MBIM_CTL" ] && [ "$PREF_PROTO" = "MBIM" ]; then
            sh "$MBIM_CTL" reconcile >> "$LOG" 2>&1
        fi
        NCM_CTL="$MODDIR/system/bin/gnm_usb_ncm_ctl.sh"
        if [ -x "$NCM_CTL" ] && [ "$PREF_PROTO" = "NCM" ]; then
            sh "$NCM_CTL" reconcile >> "$LOG" 2>&1
        fi
        if [ ! -e /data/local/tmp/galaxy_net_master_usb_boot_media.state ] && [ "$PREF_PROTO" = "RNDIS" ]; then
            fix_usbeth
            setup_eth0_tether
            apply_rndis_tuning
            tune_rndis_link
        fi
        maint_ticks=$((maint_ticks + 1))
        if [ "$maint_ticks" -ge 5 ]; then
            apply_saved_network_overrides
            reconcile_cdrx_keepawake
            setup_adb_network
            maint_ticks=0
        fi
        acc_ticks=$((acc_ticks + 1))
        if [ "$acc_ticks" -ge 10 ]; then
            reconcile_multi_device_aqm
            enforce_acc_limits
            rotate_log
            acc_ticks=0
        fi
    done
) &
echo "$!:$GUARDIAN_BOOTID" > "$GUARDIAN_PIDFILE"

# ── 16. Auto-Enable USB Tethering on Boot (One-Shot) ─────────────────────────
auto_usb_tether_boot() {
    if [ -r "$ETH_STATE/usb_cdrom_boot_persist" ] && [ -x "$MODDIR/system/bin/gnm_usb_cdrom_ctl.sh" ]; then
        sleep 4
        echo "Auto-USB-CDROM: mounting persisted boot ISO" >> "$LOG"
        sh "$MODDIR/system/bin/gnm_usb_cdrom_ctl.sh" boot >> "$LOG" 2>&1 || true
        return 0
    fi
    [ "$(cat "$ETH_STATE/auto_usb_tether" 2>/dev/null)" = "1" ] || return 0
    if [ -e /data/adb/galaxy_net_master_usb_dac.state ] || [ -e /data/local/tmp/galaxy_net_master_usb_boot_media.state ]; then
        echo "Auto-USB-tether skipped: USB DAC or boot-media session active" >> "$LOG"
        return 0
    fi
    if [ ! -d /sys/class/net/rndis0 ] && [ ! -d /sys/class/net/usb0 ] && \
       [ -d /sys/class/net/eth0 ] && [ "$(cat /sys/class/net/eth0/carrier 2>/dev/null)" = "1" ]; then
        echo "Auto-USB-tether skipped: active USB-Ethernet link detected" >> "$LOG"
        return 0
    fi

    PREF_PROTO=$(cat "$ETH_STATE/usb_preferred_protocol" 2>/dev/null | tr -d ' \r\n')
    if [ -z "$PREF_PROTO" ]; then
        if [ "$(cat "$ETH_STATE/usb_mbim_mode" 2>/dev/null)" = "1" ]; then PREF_PROTO="MBIM"
        elif [ "$(cat "$ETH_STATE/usb_ncm_mode" 2>/dev/null)" = "1" ]; then PREF_PROTO="NCM"
        else PREF_PROTO="RNDIS"; fi
    fi

    if [ "$PREF_PROTO" = "MBIM" ]; then
        MBIM_CTL="$MODDIR/system/bin/gnm_usb_mbim_ctl.sh"
        if [ -x "$MBIM_CTL" ]; then
            sleep 5
            echo "Auto-USB-tether: starting sticky USB CDC-MBIM+ADB mode" >> "$LOG"
            sh "$MBIM_CTL" enable 1 >> "$LOG" 2>&1 || true
            return 0
        fi
    fi

    if [ "$PREF_PROTO" = "NCM" ]; then
        NCM_CTL="$MODDIR/system/bin/gnm_usb_ncm_ctl.sh"
        if [ -x "$NCM_CTL" ]; then
            sleep 5
            echo "Auto-USB-tether: starting sticky USB CDC-NCM+ADB mode" >> "$LOG"
            sh "$NCM_CTL" enable 1 >> "$LOG" 2>&1 || true
            return 0
        fi
    fi

    sleep 5
    HELPER_SRC="$MODDIR/system/bin/tethering_iface_ctl.jar"
    if [ ! -r "$HELPER_SRC" ]; then
        echo "Auto-USB-tether skipped: tethering_iface_ctl.jar missing" >> "$LOG"
        return 0
    fi

    find_rndis() {
        for c in rndis0 usb0; do
            [ -d "/sys/class/net/$c" ] && { echo "$c"; return 0; }
        done
        return 1
    }

    TETHER_IF=$(find_rndis || true)
    if [ -z "$TETHER_IF" ]; then
        echo "Auto-USB-tether: requesting RNDIS via svc usb setFunctions rndis" >> "$LOG"
        svc usb setFunctions rndis 2>/dev/null || true
    fi

    i=0
    reset_done=0
    while [ "$i" -lt 25 ]; do
        TETHER_IF=$(find_rndis || true)
        [ -n "$TETHER_IF" ] && break
        if [ "$i" -eq 6 ] && [ "$reset_done" -eq 0 ]; then
            reset_done=1
            echo "Auto-USB-tether: rndis0 missing (state=$(getprop sys.usb.state)); cycling USB gadget" >> "$LOG"
            svc usb setFunctions 2>/dev/null || setprop sys.usb.config none 2>/dev/null || true
            sleep 1
            svc usb setFunctions rndis 2>/dev/null || true
            sleep 1
            setprop sys.usb.config rndis,adb 2>/dev/null || true
        fi
        sleep 1
        i=$((i + 1))
    done

    if [ -z "$TETHER_IF" ]; then
        echo "Auto-USB-tether failed: RNDIS interface did not appear (state=$(getprop sys.usb.state))" >> "$LOG"
        return 1
    fi

    if dumpsys tethering 2>/dev/null | grep -Fq "$TETHER_IF - TetheredState"; then
        echo "Auto-USB-tether: $TETHER_IF already tethered" >> "$LOG"
        return 0
    fi

    H_HASH=$(sha256sum "$HELPER_SRC" 2>/dev/null | awk '{print $1}')
    [ -z "$H_HASH" ] && return 1
    HELPER="/data/local/tmp/gnm_tether_iface_${H_HASH}.jar"
    if [ "$(sha256sum "$HELPER" 2>/dev/null | awk '{print $1}')" != "$H_HASH" ]; then
        cp -f "$HELPER_SRC" "$HELPER" 2>/dev/null || return 1
        chown 0:0 "$HELPER" 2>/dev/null || true
        chmod 0644 "$HELPER" 2>/dev/null || true
        chcon u:object_r:shell_data_file:s0 "$HELPER" 2>/dev/null || true
    fi

    TCP=/apex/com.android.tethering/javalib/framework-tethering.jar:/apex/com.android.tethering/javalib/framework-connectivity.jar
    try=0
    while [ "$try" -lt 6 ]; do
        if dumpsys tethering 2>/dev/null | grep -Fq "$TETHER_IF - TetheredState"; then
            echo "Auto-USB-tether: SUCCESS ($TETHER_IF tethered)" >> "$LOG"
            return 0
        fi
        OUT=$(su 1000 -c "CLASSPATH=$TCP:$HELPER app_process /system/bin TetheringInterfaceControl tether $TETHER_IF" 2>&1)
        RC=$?
        if [ "$RC" -eq 0 ] && printf '%s\n' "$OUT" | grep -Fq "RESULT|tether|$TETHER_IF|0"; then
            sleep 2
            if dumpsys tethering 2>/dev/null | grep -Fq "$TETHER_IF - TetheredState"; then
                echo "Auto-USB-tether: SUCCESS ($TETHER_IF tethered on attempt $((try + 1)))" >> "$LOG"
                return 0
            fi
        fi
        try=$((try + 1))
        sleep 3
    done
    echo "Auto-USB-tether: FAILED after retries ($TETHER_IF)" >> "$LOG"
    return 1
}
auto_usb_tether_boot &

# ── 17. Auto-Enable Hotspot if Configured ─────────────────────────────────────
if [ -f /data/adb/galaxy_auto_hotspot.flag ]; then
    echo "Auto-hotspot requested, but no saved start parameters are available to the boot service; leaving hotspot state unchanged" >> "$LOG"
fi

echo "[$(date)] Galaxy Suite Companion fully active & persistent" >> "$LOG"
exit 0
