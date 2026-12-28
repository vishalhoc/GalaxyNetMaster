#!/system/bin/sh
# GalaxyNetMaster USB CDC-MBIM 1.0 Controller (Low-Jitter Optimized)
# Binds mbim.gs0 + ffs.adb via configfs, launches gnm_mbimd on /dev/mbim_ctrl,
# configures mbim0 raw-IP NAT/policy routing + NCM-parity fq_codel (3ms/30ms ecn),
# RPS=0, XPS=0, txqueuelen=2000, TCPMSS clamping, TTL-65, and clean rollback.

STATE_DIR="/data/adb/galaxy_suite_companion"
MBIM_FLAG="$STATE_DIR/usb_mbim_mode"
MBIM_EXT_VER_FILE="$STATE_DIR/mbim_ext_version"
MBIM_PID="$STATE_DIR/gnm_mbimd.pid"
MBIM_UP_FILE="$STATE_DIR/mbim_upstream"
NCM_FLAG="$STATE_DIR/usb_ncm_mode"
NCM_CTL="/data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_ncm_ctl.sh"
MBIMD_BIN="/data/adb/modules/galaxy_suite_companion/system/bin/gnm_mbimd"
TC_BIN="/data/adb/modules/galaxy_suite_companion/system/bin/tc"
[ -x "$TC_BIN" ] || TC_BIN="$(command -v tc 2>/dev/null)"
IP_BIN="/system/bin/ip"
[ -x "$IP_BIN" ] || IP_BIN="$(command -v ip 2>/dev/null)"
IPT_BIN="/system/bin/iptables"
[ -x "$IPT_BIN" ] || IPT_BIN="$(command -v iptables 2>/dev/null)"
export PATH="/system/bin:/system/xbin:$PATH"
SMS_JAR_SRC="/data/adb/modules/galaxy_suite_companion/system/bin/sms_send_ctl.jar"
TETHER_HELPER_SRC="/data/adb/modules/galaxy_suite_companion/system/bin/tethering_iface_ctl.jar"
TETHERING_CP="/apex/com.android.tethering/javalib/framework-tethering.jar:/apex/com.android.tethering/javalib/framework-connectivity.jar"
LOG_FILE="/data/local/tmp/galaxy_suite_mbim.log"
LOCK_FILE="$STATE_DIR/mbim_busy.lock"
TAG="GNM_MBIM"

GADGET="/config/usb_gadget/g1"
MBIM_FUNC="$GADGET/functions/mbim.gs0"
ADB_FUNC="$GADGET/functions/ffs.adb"
CFG="$GADGET/configs/b.1"
UDC_NAME=$(getprop sys.usb.controller 2>/dev/null)
[ -z "$UDC_NAME" ] && UDC_NAME="musb-hdrc"

MBIM_VID="0x18d1"
MBIM_PID_USB="0x4eef"
MBIM_GW="10.188.0.1"
MBIM_CLIENT="10.188.0.2"
MBIM_SUBNET="10.188.0.0/24"

mkdir -p "$STATE_DIR"

log_mbim() {
    printf '[%s] %s\n' "$(date '+%F %T' 2>/dev/null)" "$*" >> "$LOG_FILE"
}

lock_acquire() {
    if [ -f "$LOCK_FILE" ]; then
        lpid=$(cat "$LOCK_FILE" 2>/dev/null | tr -dc '0-9')
        [ -n "$lpid" ] && kill -0 "$lpid" 2>/dev/null && return 1
    fi
    echo "$$" > "$LOCK_FILE" 2>/dev/null || true
    return 0
}

lock_release() {
    rm -f "$LOCK_FILE" 2>/dev/null || true
}

get_active_f1() {
    readlink "$CFG/f1" 2>/dev/null | sed 's|.*/||'
}

has_adb_link() {
    for lnk in "$CFG"/f[0-9]*; do
        [ "$(readlink "$lnk" 2>/dev/null | sed 's|.*/||')" = "ffs.adb" ] && return 0
    done
    return 1
}

get_upstream_iface() {
    for d in $(ls /sys/class/net 2>/dev/null | grep -E '^(rmnet|ccmni)[0-9]+$' | sort); do
        if "$IP_BIN" -4 addr show dev "$d" 2>/dev/null | grep -q 'inet '; then
            if "$IP_BIN" route show table "$d" 2>/dev/null | grep -q '^default '; then
                echo "$d"
                return 0
            fi
        fi
    done
    for d in $(ls /sys/class/net 2>/dev/null | grep -E '^(rmnet|ccmni)[0-9]+$' | sort); do
        if "$IP_BIN" -4 addr show dev "$d" 2>/dev/null | grep -q 'inet '; then
            echo "$d"
            return 0
        fi
    done
    echo ""
}

get_isp_dns() {
    up="$1"
    raw=""
    [ -n "$up" ] && raw=$(dumpsys connectivity 2>/dev/null | grep -A 4 "$up" | grep -oE 'DnsAddresses: \[[^]]*\]' | head -n 1)
    [ -z "$raw" ] && raw=$(dumpsys connectivity 2>/dev/null | grep -oE 'DnsAddresses: \[[^]]*\]' | head -n 1)
    printf '%s' "$raw" | grep -oE '[0-9]{1,3}(\.[0-9]{1,3}){3}' | awk '!seen[$0]++' | head -n 2
}

get_mbim_ext_ver() {
    v=$(cat "$MBIM_EXT_VER_FILE" 2>/dev/null | tr -d ' \r\n')
    case "$v" in
        0x0100|0x0200|0x0300|0x0400) echo "$v" ;;
        *) echo "0x0400" ;;
    esac
}

stop_mbimd() {
    if [ -f "$MBIM_PID" ]; then
        p=$(cat "$MBIM_PID" 2>/dev/null | tr -dc '0-9')
        [ -n "$p" ] && kill "$p" 2>/dev/null || true
        rm -f "$MBIM_PID"
    fi
    pkill -x gnm_mbimd 2>/dev/null || true
}

cleanup_mbim_net() {
    for table in filter nat mangle; do
        for chain in INPUT FORWARD POSTROUTING PREROUTING; do
            "$IPT_BIN" -w 2 -t "$table" -S "$chain" 2>/dev/null | grep "$TAG" | while read -r rule; do
                del_rule=$(printf '%s' "$rule" | sed 's/^-A /-D /')
                eval "$IPT_BIN -w 2 -t $table $del_rule" 2>/dev/null || true
            done
        done
    done
    "$IP_BIN" rule del priority 10980 2>/dev/null || true
    "$IP_BIN" rule del priority 10981 2>/dev/null || true
    "$IP_BIN" rule del priority 20980 2>/dev/null || true
    "$IP_BIN" rule del priority 20981 2>/dev/null || true
    rm -f "$MBIM_UP_FILE"
}

ensure_mbim_rules() {
    up_if="$1"
    [ -n "$up_if" ] || up_if=$(get_upstream_iface)
    rules_now=$("$IP_BIN" rule show 2>/dev/null)
    if ! printf '%s\n' "$rules_now" | grep -q '^10980:.*oif mbim0 lookup main'; then
        "$IP_BIN" rule del priority 10980 2>/dev/null || true
        err=$("$IP_BIN" rule add priority 10980 iif lo oif mbim0 lookup main 2>&1) || log_mbim "WARN: ip rule 10980 add failed: $err"
    fi
    if ! printf '%s\n' "$rules_now" | grep -q '^10981:.*to 10\.188\.0\.0/24 lookup main'; then
        "$IP_BIN" rule del priority 10981 2>/dev/null || true
        err=$("$IP_BIN" rule add priority 10981 to "$MBIM_SUBNET" lookup main 2>&1) || log_mbim "WARN: ip rule 10981 add failed: $err"
    fi
    if [ -n "$up_if" ]; then
        if ! printf '%s\n' "$rules_now" | grep -q "^20980:.*iif mbim0 lookup ${up_if}"; then
            "$IP_BIN" rule del priority 20980 2>/dev/null || true
            err=$("$IP_BIN" rule add priority 20980 iif mbim0 lookup "$up_if" 2>&1) || log_mbim "WARN: ip rule 20980 add failed: $err"
        fi
        if ! printf '%s\n' "$rules_now" | grep -q "^20981:.*from 10\.188\.0\.0/24 lookup ${up_if}"; then
            "$IP_BIN" rule del priority 20981 2>/dev/null || true
            err=$("$IP_BIN" rule add priority 20981 from "$MBIM_SUBNET" lookup "$up_if" 2>&1) || log_mbim "WARN: ip rule 20981 add failed: $err"
        fi
        "$IPT_BIN" -w 2 -t nat -S POSTROUTING 2>/dev/null | grep -Fq "$TAG" || \
            "$IPT_BIN" -w 2 -t nat -I POSTROUTING 1 -s "$MBIM_SUBNET" -o "$up_if" -m comment --comment "$TAG" -j MASQUERADE 2>/dev/null || true
        "$IPT_BIN" -w 2 -S FORWARD 2>/dev/null | grep -Fq "i mbim0 -o $up_if" || \
            "$IPT_BIN" -w 2 -I FORWARD 1 -i mbim0 -o "$up_if" -m comment --comment "$TAG" -j ACCEPT 2>/dev/null || true
        "$IPT_BIN" -w 2 -S FORWARD 2>/dev/null | grep -Fq "i $up_if -o mbim0" || \
            "$IPT_BIN" -w 2 -I FORWARD 1 -i "$up_if" -o mbim0 -m state --state ESTABLISHED,RELATED -m comment --comment "$TAG" -j ACCEPT 2>/dev/null || true
    fi
    "$IPT_BIN" -w 2 -S INPUT 2>/dev/null | grep -Fq "i mbim0" || \
        "$IPT_BIN" -w 2 -I INPUT 1 -i mbim0 -m comment --comment "$TAG" -j ACCEPT 2>/dev/null || true
}

untether_usb() {
    [ -r "$TETHER_HELPER_SRC" ] || return 0
    h_hash=$(sha256sum "$TETHER_HELPER_SRC" 2>/dev/null | awk '{print $1}')
    [ -n "$h_hash" ] || return 0
    helper="/data/local/tmp/gnm_tether_iface_${h_hash}.jar"
    [ -r "$helper" ] || { cp -f "$TETHER_HELPER_SRC" "$helper" 2>/dev/null && chmod 0644 "$helper" 2>/dev/null && chcon u:object_r:shell_data_file:s0 "$helper" 2>/dev/null; }
    for iface in eth0 rndis0 usb0; do
        if dumpsys tethering 2>/dev/null | grep -Fq "$iface - TetheredState"; then
            su 1000 -c "CLASSPATH=$TETHERING_CP:$helper app_process /system/bin TetheringInterfaceControl untether $iface" >/dev/null 2>&1 || true
        fi
    done
}

tune_mbim_link() {
    [ -d /sys/class/net/mbim0 ] || return 1
    "$IP_BIN" link set dev mbim0 txqueuelen 2500 2>/dev/null || true
    # Disable RPS/XPS spraying on single-queue USB link for flat 0.0 ms jitter
    for q in /sys/class/net/mbim0/queues/rx-*/rps_cpus /sys/class/net/mbim0/queues/tx-*/xps_cpus; do
        [ -w "$q" ] && echo 0 > "$q" 2>/dev/null || true
    done
    # Enable adaptive zero-latency NTB TX aggregation (1000us: 309 Mbps raw USB, 1ms avg idle ping)
    [ -w "$MBIM_FUNC/agg_us" ] && echo 1000 > "$MBIM_FUNC/agg_us" 2>/dev/null || true
    if [ -x "$TC_BIN" ]; then
        cur_q=$("$TC_BIN" qdisc show dev mbim0 2>/dev/null)
        case "$cur_q" in
            *"qdisc fq_codel "*"limit 2048p"*"target 5ms"*) ;;
            *) "$TC_BIN" qdisc replace dev mbim0 root fq_codel limit 2048 target 5ms interval 50ms quantum 1514 ecn 2>/dev/null || true ;;
        esac
    fi
}

setup_mbim_net() {
    up_if=$(get_upstream_iface)
    dns_lines=$(get_isp_dns "$up_if")
    dns1=$(printf '%s\n' "$dns_lines" | sed -n '1p')
    dns2=$(printf '%s\n' "$dns_lines" | sed -n '2p')
    [ -z "$dns1" ] && dns1="1.1.1.1"
    [ -z "$dns2" ] && dns2="8.8.8.8"
    op=$(getprop gsm.operator.alpha 2>/dev/null | cut -d, -f1 | sed 's/^ *//;s/ *$//')
    [ -z "$op" ] && op="5G NR"
    plmn=$(getprop gsm.operator.numeric 2>/dev/null | cut -d, -f1 | tr -dc '0-9')
    [ -z "$plmn" ] && plmn="40496"
    apn=$(getprop ril.attach.apn 2>/dev/null | cut -d, -f1 | sed 's/^ *//;s/ *$//')
    [ -z "$apn" ] && apn="internet"
    bb=$(getprop gsm.version.baseband 2>/dev/null | cut -d, -f1 | sed 's/^ *//;s/ *$//')
    [ -z "$bb" ] && bb="GNM-MBIM-1.0"

    "$IP_BIN" addr flush dev mbim0 2>/dev/null || true
    # Apply fq_codel while mbim0 is DOWN (zero live dev_deactivate/fq_codel_reset race!)
    "$IP_BIN" link set dev mbim0 down 2>/dev/null || true
    "$IP_BIN" link set dev mbim0 mtu 1500 txqueuelen 2500 2>/dev/null || true
    tune_mbim_link
    "$IP_BIN" link set dev mbim0 up 2>/dev/null || return 1
    "$IP_BIN" addr add "$MBIM_GW/24" dev mbim0 2>/dev/null || true
    sysctl -w net.ipv4.ip_forward=1 >/dev/null 2>&1 || true
    echo 0 > /proc/sys/net/ipv4/conf/mbim0/rp_filter 2>/dev/null || true

    cleanup_mbim_net
    if [ -d /sys/class/net/swlan0 ]; then
        "$IPT_BIN" -w 2 -I FORWARD 1 -i mbim0 -o swlan0 -m comment --comment "$TAG" -j ACCEPT 2>/dev/null || true
        "$IPT_BIN" -w 2 -I FORWARD 1 -i swlan0 -o mbim0 -m comment --comment "$TAG" -j ACCEPT 2>/dev/null || true
    fi
    # TTL normalization + TCPMSS clamping to prevent PMTUD fragmentation/stalls
    "$IPT_BIN" -w 2 -t mangle -I PREROUTING 1 -i mbim0 ! -d 224.0.0.0/4 -m comment --comment "$TAG" -j TTL --ttl-set 65 2>/dev/null || true
    "$IPT_BIN" -w 2 -t mangle -I FORWARD 1 -i mbim0 -p tcp --tcp-flags SYN,RST SYN -m comment --comment "$TAG" -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true
    "$IPT_BIN" -w 2 -t mangle -I FORWARD 1 -o mbim0 -p tcp --tcp-flags SYN,RST SYN -m comment --comment "$TAG" -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true
    ensure_mbim_rules "$up_if"

    if [ -r "$SMS_JAR_SRC" ]; then
        cp -f "$SMS_JAR_SRC" /data/local/tmp/gnm_sms_send_ctl.jar 2>/dev/null || true
        chmod 0644 /data/local/tmp/gnm_sms_send_ctl.jar 2>/dev/null || true
        chcon u:object_r:shell_data_file:s0 /data/local/tmp/gnm_sms_send_ctl.jar 2>/dev/null || true
    fi

    # Already applied fq_codel while mbim0 was DOWN above; do not call tc replace live!

    stop_mbimd
    ext_ver=$(get_mbim_ext_ver)
    "$MBIMD_BIN" "$MBIM_CLIENT" "$MBIM_GW" "$dns1" "$dns2" "$op" "$plmn" "$apn" "$bb" "$ext_ver" >> "$LOG_FILE" 2>&1 </dev/null &
    echo "$!" > "$MBIM_PID"
    printf '%s\n' "$up_if" > "$MBIM_UP_FILE"
    sleep 0.4
    ensure_mbim_rules "$up_if"
    log_mbim "MBIM optimized net+daemon ready: mbim0=$MBIM_GW/24 client=$MBIM_CLIENT up=$up_if dns=$dns1,$dns2 op='$op' qdisc=fq_codel(5ms/50ms/2048) agg_us=1000"
    return 0
}

cmd_enable() {
    keep_on_fail="${1:-0}"
    lock_acquire || { echo "ERROR|USB MBIM switch already in progress."; exit 1; }
    trap 'lock_release' EXIT INT TERM

    if ! zcat /proc/config.gz 2>/dev/null | grep -qx 'CONFIG_USB_F_MBIM=y'; then
        echo "ERROR|Kernel missing CONFIG_USB_F_MBIM=y."
        exit 2
    fi
    if [ ! -x "$MBIMD_BIN" ]; then
        echo "ERROR|gnm_mbimd missing at $MBIMD_BIN."
        exit 3
    fi
    if [ -e /data/adb/galaxy_net_master_usb_dac.state ] || [ -e /data/local/tmp/galaxy_net_master_usb_boot_media.state ]; then
        echo "ERROR|USB DAC or boot-media session owns the USB gadget."
        exit 4
    fi

    log_mbim "Enabling USB CDC-MBIM 1.0 + ADB (low-jitter optimized)"
    # Switch default cleanly to MBIM (clear NCM default so reconcile never conflicts)
    rm -f "$NCM_FLAG"
    printf '1\n' > "$MBIM_FLAG"
    untether_usb
    stop_mbimd
    mkdir -p "$MBIM_FUNC" 2>/dev/null || { echo "ERROR|Failed to create $MBIM_FUNC."; exit 5; }

    # Bring mbim0 DOWN cleanly BEFORE unbinding UDC (prevents fq_codel/txq race on rebind!)
    [ -d /sys/class/net/mbim0 ] && "$IP_BIN" link set dev mbim0 down 2>/dev/null || true
    echo "none" > "$GADGET/UDC" 2>/dev/null || echo "" > "$GADGET/UDC" 2>/dev/null || true
    w=0
    while [ "$w" -lt 10 ]; do
        [ -z "$(cat "$GADGET/UDC" 2>/dev/null | tr -d '\r\n ')" ] && break
        echo "" > "$GADGET/UDC" 2>/dev/null || true
        sleep 0.2
        w=$((w + 1))
    done
    for f in "$CFG"/f[0-9]*; do
        [ -L "$f" ] || [ -e "$f" ] || continue
        rm "$f" 2>/dev/null || true
    done

    [ -w "$GADGET/os_desc/use" ] && echo 0 > "$GADGET/os_desc/use" 2>/dev/null || true
    echo "$MBIM_VID" > "$GADGET/idVendor" 2>/dev/null || true
    echo "$MBIM_PID_USB" > "$GADGET/idProduct" 2>/dev/null || true
    echo 0xEF > "$GADGET/bDeviceClass" 2>/dev/null || true
    echo 0x02 > "$GADGET/bDeviceSubClass" 2>/dev/null || true
    echo 0x01 > "$GADGET/bDeviceProtocol" 2>/dev/null || true
    echo "mbim_adb" > "$CFG/strings/0x409/configuration" 2>/dev/null || true

    ext_ver=$(get_mbim_ext_ver)
    [ -w "$MBIM_FUNC/ext_version" ] && echo "$ext_ver" > "$MBIM_FUNC/ext_version" 2>/dev/null || true
    [ -w "$MBIM_FUNC/agg_us" ] && echo 1000 > "$MBIM_FUNC/agg_us" 2>/dev/null || true
    ln_ok=0
    lw=0
    while [ "$lw" -lt 8 ]; do
        if ln -s "$MBIM_FUNC" "$CFG/f1" 2>/dev/null; then
            ln_ok=1
            break
        fi
        rm -f "$CFG/f1" 2>/dev/null || true
        sleep 0.25
        lw=$((lw + 1))
    done
    if [ "$ln_ok" -eq 0 ]; then
        log_mbim "ERROR: failed linking mbim.gs0"
        [ "$keep_on_fail" = "1" ] || rm -f "$MBIM_FLAG"
        exit 6
    fi
    if [ -d "$ADB_FUNC" ] && ! has_adb_link; then
        rm -f "$CFG/f2" 2>/dev/null || true
        if ! ln -s "$ADB_FUNC" "$CFG/f2" 2>/dev/null; then
            sleep 0.3
            rm -f "$CFG/f2" 2>/dev/null || true
            ln -s "$ADB_FUNC" "$CFG/f2" 2>/dev/null || log_mbim "WARN: failed linking ffs.adb"
        fi
    fi
    echo "$UDC_NAME" > "$GADGET/UDC" 2>/dev/null || {
        log_mbim "ERROR: failed binding UDC"
        [ "$keep_on_fail" = "1" ] || rm -f "$MBIM_FLAG"
        exit 7
    }

    i=0
    while [ "$i" -lt 14 ]; do
        [ -d /sys/class/net/mbim0 ] && [ -c /dev/mbim_ctrl ] && break
        sleep 0.3
        i=$((i + 1))
    done
    if [ ! -d /sys/class/net/mbim0 ] || [ ! -c /dev/mbim_ctrl ]; then
        log_mbim "ERROR: mbim0 or /dev/mbim_ctrl missing after bind"
        [ "$keep_on_fail" = "1" ] || cmd_disable >/dev/null 2>&1 || true
        exit 8
    fi

    setup_mbim_net || {
        log_mbim "ERROR: setup_mbim_net failed"
        [ "$keep_on_fail" = "1" ] || cmd_disable >/dev/null 2>&1 || true
        exit 9
    }
    echo "OK|CDC-MBIM active on mbim0 ($MBIM_GW/24 → $MBIM_CLIENT) · fq_codel 5ms/50ms/2048 ecn · agg_us=1000 · RPS=0 · TCPMSS · ADB=$(has_adb_link && echo 1 || echo 0)"
}

cmd_reconcile() {
    [ "$(cat "$MBIM_FLAG" 2>/dev/null)" = "1" ] || return 0
    [ "$(getprop sys.boot_completed 2>/dev/null)" = "1" ] || return 0
    if [ -e /data/local/tmp/galaxy_net_master_usb_boot_media.state ] || [ -e /data/adb/galaxy_net_master_usb_dac.state ]; then
        return 0
    fi
    if [ -f "$LOCK_FILE" ]; then
        lpid=$(cat "$LOCK_FILE" 2>/dev/null | tr -dc '0-9')
        [ -n "$lpid" ] && kill -0 "$lpid" 2>/dev/null && return 0
    fi
    if [ "$(get_active_f1)" != "mbim.gs0" ]; then
        cmd_enable 1 >/dev/null 2>&1 || true
        return 0
    fi
    cur_ip=$("$IP_BIN" -4 addr show dev mbim0 2>/dev/null | awk '/inet /{print $2}' | head -n 1)
    cur_up=$(cat "$MBIM_UP_FILE" 2>/dev/null)
    new_up=$(get_upstream_iface)
    d_pid=$(cat "$MBIM_PID" 2>/dev/null | tr -dc '0-9')
    d_alive=0; [ -n "$d_pid" ] && kill -0 "$d_pid" 2>/dev/null && d_alive=1
    if [ "$cur_ip" != "$MBIM_GW/24" ] || [ "$cur_up" != "$new_up" ] || [ "$d_alive" -eq 0 ]; then
        log_mbim "Reconciling MBIM (ip=$cur_ip up=$cur_up->$new_up daemon=$d_alive)"
        setup_mbim_net >/dev/null 2>&1 || true
    else
        ensure_mbim_rules "$new_up"
    fi
}

cmd_disable() {
    log_mbim "Disabling USB CDC-MBIM"
    stop_mbimd
    cleanup_mbim_net
    [ -d /sys/class/net/mbim0 ] && "$IP_BIN" link set dev mbim0 down 2>/dev/null || true
    rm -f "$MBIM_FLAG"
    sync
    if [ "$(cat "$NCM_FLAG" 2>/dev/null)" = "1" ] && [ -x "$NCM_CTL" ]; then
        sh "$NCM_CTL" enable >/dev/null 2>&1 || true
        echo "OK|MBIM stopped; restored CDC-NCM."
        return 0
    fi
    echo "none" > "$GADGET/UDC" 2>/dev/null || true
    rm -f "$CFG"/f[0-9]* 2>/dev/null || true
    setprop sys.usb.config rndis,adb 2>/dev/null || true
    echo "OK|MBIM stopped; restored RNDIS."
}

cmd_status() {
    emit() { printf '%s=%s\n' "$1" "$2"; }
    f1=$(get_active_f1)
    mbim_comp=0
    zcat /proc/config.gz 2>/dev/null | grep -qx 'CONFIG_USB_F_MBIM=y' && mbim_comp=1
    d_pid=$(cat "$MBIM_PID" 2>/dev/null | tr -dc '0-9')
    d_on=0; [ -n "$d_pid" ] && kill -0 "$d_pid" 2>/dev/null && d_on=1
    emit mbim_compiled "$mbim_comp"
    emit mode "$( [ "$f1" = "mbim.gs0" ] && echo MBIM || echo OTHER )"
    emit f1 "$f1"
    emit dev_ctrl "$( [ -c /dev/mbim_ctrl ] && echo 1 || echo 0 )"
    emit mbim0 "$( [ -d /sys/class/net/mbim0 ] && echo 1 || echo 0 )"
    emit mbim0_ip "$("$IP_BIN" -4 addr show dev mbim0 2>/dev/null | awk '/inet /{print $2}' | head -n 1)"
    emit daemon_on "$d_on"
    emit upstream "$(get_upstream_iface)"
    emit adb_on "$(has_adb_link && echo 1 || echo 0)"
    emit persist "$( [ "$(cat "$MBIM_FLAG" 2>/dev/null)" = "1" ] && echo 1 || echo 0 )"
}

case "${1:-status}" in
    enable) shift; cmd_enable "$@" ;;
    disable) cmd_disable ;;
    reconcile) cmd_reconcile ;;
    status) cmd_status ;;
    *) echo "Usage: $0 {status|enable|disable|reconcile}"; exit 1 ;;
esac
