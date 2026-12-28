#!/system/bin/sh
export PATH="/system/bin:/system/xbin:$PATH"
IP_BIN="/system/bin/ip"
[ -x "$IP_BIN" ] || IP_BIN="$(command -v ip 2>/dev/null)"

MODDIR=${0%/*}
STATE_DIR=/data/adb/galaxy_suite_companion
BACKUP_DIR=$STATE_DIR/migrated_scripts
CONFIG=$STATE_DIR/startup_script_settings

script_hash() {
    sha256sum "$1" 2>/dev/null | awk '{print $1}'
}

migrate_one() {
    file=$1
    expected=$2
    source=/data/adb/service.d/$file
    backup=$BACKUP_DIR/$file
    mkdir -p "$BACKUP_DIR" /data/adb/service.d 2>/dev/null
    chmod 700 "$STATE_DIR" "$BACKUP_DIR" 2>/dev/null
    if [ -f "$source" ]; then
        [ "$(script_hash "$source")" = "$expected" ] || return 1
        if [ ! -f "$backup" ]; then
            cp -p "$source" "$backup" 2>/dev/null || return 1
        fi
        [ "$(script_hash "$backup")" = "$expected" ] || return 1
        rm -f "$source" || return 1
        return 0
    fi
    [ "$(script_hash "$backup")" = "$expected" ]
}

ensure_default() {
    key=$1
    value=$2
    grep -q "^$key=" "$CONFIG" 2>/dev/null || printf '%s=%s\n' "$key" "$value" >> "$CONFIG"
}

initialize_config() {
    mkdir -p "$STATE_DIR" 2>/dev/null
    [ -f "$CONFIG" ] || : > "$CONFIG"
    chmod 600 "$CONFIG" 2>/dev/null
    ensure_default watchdog_shield "$1"
    ensure_default cpu_frequency "$2"
    ensure_default ppm_thermal_policy "$2"
    ensure_default rps_steering "$2"
    ensure_default irq_affinity "$2"
    ensure_default wifi_performance "$2"
    ensure_default memory_zram "$2"
    ensure_default conntrack_buffers "$2"
    ensure_default tcp_network "$2"
    ensure_default android_idle "$2"
    ensure_default samsung_gos "$2"
    ensure_default managed_optimizer "$2"
}

migrate() {
    watchdog=0
    optimizer=0
    migrate_one 00_watchdog_shield.sh 4eb27a9148b754545b2a3821139c959db17a3054dc9300c6fc8217d196d70f24 && watchdog=1
    migrate_one 99_router_super_optimizer.sh 8c88de907e1525dc05f50c7f060970ef96b998d8ebf323320a97c156aef93753 && optimizer=1
    initialize_config "$watchdog" "$optimizer"
}

get_setting() {
    key=$1
    value=$(sed -n "s/^$key=//p" "$CONFIG" 2>/dev/null | tail -n 1)
    case "$value" in 0|1) printf '%s' "$value" ;; *) printf '0' ;; esac
}

set_setting() {
    key=$1
    value=$2
    case "$key" in
        watchdog_shield|cpu_frequency|ppm_thermal_policy|rps_steering|irq_affinity|wifi_performance|memory_zram|conntrack_buffers|tcp_network|android_idle|samsung_gos|managed_optimizer) ;;
        *) return 2 ;;
    esac
    case "$value" in 0|1) ;; *) return 2 ;; esac
    mkdir -p "$STATE_DIR" 2>/dev/null
    [ -f "$CONFIG" ] || : > "$CONFIG"
    temp=$CONFIG.tmp.$$
    grep -v "^$key=" "$CONFIG" > "$temp" 2>/dev/null || :
    printf '%s=%s\n' "$key" "$value" >> "$temp"
    chmod 600 "$temp" 2>/dev/null
    mv "$temp" "$CONFIG"
}

apply_watchdog() {
    bb=/data/adb/busybox
    [ -x "$bb" ] || bb=/data/local/tmp/busybox
    [ -x "$bb" ] || bb=$MODDIR/system/bin/busybox
    if [ "$(get_setting watchdog_shield)" = 1 ]; then
        [ -x "$bb" ] || return 0
        for node in /dev/watchdog /dev/watchdog0 /dev/softdog; do
            "$bb" mount --bind /dev/null "$node" 2>/dev/null || true
        done
    else
        for node in /dev/watchdog /dev/watchdog0 /dev/softdog; do
            if awk -v target="$node" '$1 == "/dev/null" && $2 == target { found=1 } END { exit !found }' /proc/mounts 2>/dev/null; then
                if [ -x "$bb" ]; then
                    "$bb" umount "$node" 2>/dev/null || umount "$node" 2>/dev/null || true
                else
                    umount "$node" 2>/dev/null || true
                fi
            fi
        done
    fi
}

apply_optimizer() {
    if [ -d /sys/module/usb_f_rndis/parameters ]; then
        echo 36 > /sys/module/usb_f_rndis/parameters/rndis_dl_max_pkt_per_xfer 2>/dev/null
        echo 28 > /sys/module/usb_f_rndis/parameters/rndis_ul_max_pkt_per_xfer 2>/dev/null
    fi
    if [ "$(get_setting cpu_frequency)" = 1 ]; then
        for core in 6 7; do
            dir=/sys/devices/system/cpu/cpu$core/cpufreq
            if [ -d "$dir" ]; then
                chmod 666 "$dir/scaling_max_freq" 2>/dev/null
                echo 2000000 > "$dir/scaling_max_freq" 2>/dev/null
            fi
        done
    fi
    if [ "$(get_setting ppm_thermal_policy)" = 1 ] && [ -e /proc/ppm/policy_status ]; then
        echo 3 0 > /proc/ppm/policy_status 2>/dev/null
        echo 4 0 > /proc/ppm/policy_status 2>/dev/null
        echo 5 0 > /proc/ppm/policy_status 2>/dev/null
        echo 9 1 > /proc/ppm/policy_status 2>/dev/null
    fi
    if [ "$(get_setting rps_steering)" = 1 ]; then
        echo 32768 > /proc/sys/net/core/rps_sock_flow_entries 2>/dev/null
        for iface in rndis0 swlan0 rmnet0 rmnet1 ccmni-lan eth0 br0; do
            for queue in /sys/class/net/$iface/queues/rx-*; do
                [ -d "$queue" ] || continue
                echo c0 > "$queue/rps_cpus" 2>/dev/null
                echo 4096 > "$queue/rps_flow_cnt" 2>/dev/null
            done
            "$IP_BIN" link set dev "$iface" txqueuelen 4096 2>/dev/null || ifconfig "$iface" txqueuelen 4096 2>/dev/null
        done
    fi
    if [ "$(get_setting irq_affinity)" = 1 ]; then
        echo c0 > /proc/irq/162/smp_affinity 2>/dev/null
        echo c0 > /proc/irq/164/smp_affinity 2>/dev/null
        echo c0 > /proc/irq/183/smp_affinity 2>/dev/null
    fi
    if [ "$(get_setting wifi_performance)" = 1 ]; then
        echo 1 > /proc/net/wlan/setCAM 2>/dev/null
        echo 'ForceEnable:1' > /proc/net/wlan/autoPerfCfg 2>/dev/null
    fi
    if [ "$(get_setting memory_zram)" = 1 ]; then
        swapoff /dev/block/zram0 2>/dev/null
        echo 0 > /proc/sys/vm/swappiness 2>/dev/null
        echo 0 > /proc/sys/vm/page-cluster 2>/dev/null
        echo 20 > /proc/sys/vm/vfs_cache_pressure 2>/dev/null
        echo 20 > /proc/sys/vm/dirty_ratio 2>/dev/null
        echo 10 > /proc/sys/vm/dirty_background_ratio 2>/dev/null
        echo 3000 > /proc/sys/vm/dirty_expire_centisecs 2>/dev/null
        echo 500 > /proc/sys/vm/dirty_writeback_centisecs 2>/dev/null
    fi
    if [ "$(get_setting conntrack_buffers)" = 1 ]; then
        echo 4194304 > /proc/sys/net/netfilter/nf_conntrack_max 2>/dev/null
        echo 524288 > /sys/module/nf_conntrack/parameters/hashsize 2>/dev/null
        echo 7200 > /proc/sys/net/netfilter/nf_conntrack_tcp_timeout_established 2>/dev/null
        echo '786432 1048576 1572864' > /proc/sys/net/ipv4/tcp_mem 2>/dev/null
        echo '786432 1048576 1572864' > /proc/sys/net/ipv4/udp_mem 2>/dev/null
    fi
    if [ "$(get_setting tcp_network)" = 1 ]; then
        echo 0 > /proc/sys/net/ipv4/tcp_timestamps 2>/dev/null
        echo 0 > /proc/sys/net/ipv4/tcp_slow_start_after_idle 2>/dev/null
        echo 600 > /proc/sys/net/core/netdev_budget 2>/dev/null
        echo 4000 > /proc/sys/net/core/netdev_budget_usecs 2>/dev/null
        echo 3 > /proc/sys/net/ipv4/tcp_fastopen 2>/dev/null
        echo 1 > /proc/sys/net/ipv4/tcp_tw_reuse 2>/dev/null
        echo 1 > /proc/sys/net/ipv4/tcp_no_metrics_save 2>/dev/null
        echo 15 > /proc/sys/net/ipv4/tcp_fin_timeout 2>/dev/null
        echo 1 > /proc/sys/net/core/bpf_jit_enable 2>/dev/null
        echo 0 > /proc/sys/net/core/bpf_jit_harden 2>/dev/null
    fi
    if [ "$(get_setting android_idle)" = 1 ]; then
        dumpsys deviceidle disable 2>/dev/null
        settings put global soft_ap_timeout_enabled 0 2>/dev/null
        settings put system wifi_ap_timeout 0 2>/dev/null
        settings put secure wifi_ap_timeout 0 2>/dev/null
        settings put global app_standby_enabled 0 2>/dev/null
        settings put global low_power_back_data_off 0 2>/dev/null
        settings put global restricted_device_performance '0,0' 2>/dev/null
        settings put global cached_apps_freezer disabled 2>/dev/null
        setprop persist.sys.cached_apps_freezer disabled
    fi
    if [ "$(get_setting samsung_gos)" = 1 ]; then
        pm disable com.samsung.android.game.gos 2>/dev/null
        setprop dalvik.vm.dexopt.thermal-cutoff 0
    fi
}

show_status() {
    [ -f "$CONFIG" ] || initialize_config 0 0
    watchdog=0
    optimizer=0
    [ "$(script_hash "$BACKUP_DIR/00_watchdog_shield.sh")" = 4eb27a9148b754545b2a3821139c959db17a3054dc9300c6fc8217d196d70f24 ] && watchdog=1
    [ "$(script_hash "$BACKUP_DIR/99_router_super_optimizer.sh")" = 8c88de907e1525dc05f50c7f060970ef96b998d8ebf323320a97c156aef93753 ] && optimizer=1
    printf 'ready|1\nscript|watchdog|%s\nscript|optimizer|%s\n' "$watchdog" "$optimizer"
    for key in watchdog_shield cpu_frequency ppm_thermal_policy rps_steering irq_affinity wifi_performance memory_zram conntrack_buffers tcp_network android_idle samsung_gos managed_optimizer; do
        printf 'group|%s|%s\n' "$key" "$(get_setting "$key")"
    done
}

case "$1" in
    migrate)
        migrate
        ;;
    status)
        show_status
        ;;
    set)
        set_setting "$2" "$3"
        ;;
    apply)
        migrate
        apply_watchdog
        apply_optimizer
        ;;
    *)
        exit 2
        ;;
esac
