#!/system/bin/sh
# GalaxyNetMaster USB NCM Controller
# Safely switches USB gadget between stock RNDIS+ADB and CDC-NCM+ADB.
# Uses Android's native Tethering service (Java DhcpServer, DNS proxy to live ISP DNS,
# IPv4 NAT, IPv6 SLAAC, BPF offload, and swlan0 LAN compat) with zero dual-DHCP conflicts,
# plus low-jitter fq_codel + RPS=0 + txqueuelen=2000 tuning and automatic rollback to RNDIS.

STATE_DIR="/data/adb/galaxy_suite_companion"
FLAG_FILE="$STATE_DIR/usb_ncm_mode"
QMULT_FILE="$STATE_DIR/ncm_qmult"
OLD_PID_FILE="$STATE_DIR/ncm_dhcp.pid"
OLD_UDHCPD_CONF="$STATE_DIR/ncm_udhcpd.conf"
OLD_LEASE_FILE="$STATE_DIR/ncm_dhcp.leases"
IFACE_FILE="$STATE_DIR/ncm_iface"
UP_FILE="$STATE_DIR/ncm_upstream"
DNS_FILE="$STATE_DIR/ncm_dns"
LOG_FILE="/data/local/tmp/galaxy_suite_ncm.log"
LOCK_FILE="$STATE_DIR/ncm_busy.lock"
HELPER_SRC="/data/adb/modules/galaxy_suite_companion/system/bin/tethering_iface_ctl.jar"
TETHERING_CP="/apex/com.android.tethering/javalib/framework-tethering.jar:/apex/com.android.tethering/javalib/framework-connectivity.jar"
TC_BIN="/data/adb/modules/galaxy_suite_companion/system/bin/tc"
[ -x "$TC_BIN" ] || TC_BIN="$(command -v tc 2>/dev/null)"
IP_BIN="/system/bin/ip"
[ -x "$IP_BIN" ] || IP_BIN="$(command -v ip 2>/dev/null)"
IPT_BIN="/system/bin/iptables"
[ -x "$IPT_BIN" ] || IPT_BIN="$(command -v iptables 2>/dev/null)"
export PATH="/system/bin:/system/xbin:$PATH"

GADGET="/config/usb_gadget/g1"
NCM_FUNC="$GADGET/functions/ncm.gs0"
RNDIS_FUNC="$GADGET/functions/rndis.gs4"
ADB_FUNC="$GADGET/functions/ffs.adb"
CFG="$GADGET/configs/b.1"
UDC_NAME=$(getprop sys.usb.controller 2>/dev/null)
[ -z "$UDC_NAME" ] && UDC_NAME="musb-hdrc"

NCM_DEV_MAC="02:4e:43:4d:00:01"
NCM_HOST_MAC="02:4e:43:4d:00:02"
NCM_VID="0x18d1"
NCM_PID="0x4eec"
STOCK_VID="0x04e8"
STOCK_PID="0x6864"
TAG="GNM_NCM"

mkdir -p "$STATE_DIR"

log_ncm() {
    printf '[%s] %s\n' "$(date '+%F %T' 2>/dev/null)" "$*" >> "$LOG_FILE"
}

get_ncm_qmult() {
    v=$(cat "$QMULT_FILE" 2>/dev/null | tr -dc '0-9')
    case "$v" in
        1|2|4|8|16|32) echo "$v" ;;
        *) echo "4" ;;
    esac
}

cmd_set_qmult() {
    val=$(printf '%s' "$1" | tr -dc '0-9')
    case "$val" in
        1|2|4|8|16|32) ;;
        *) echo "ERROR|Invalid qmult ($1). Choose 1, 2, 4, 8, 16, or 32."; exit 1 ;;
    esac
    reapply="${2:-0}"
    printf '%s\n' "$val" > "$QMULT_FILE"
    [ -w "$NCM_FUNC/qmult" ] && echo "$val" > "$NCM_FUNC/qmult" 2>/dev/null || true
    log_ncm "Saved ncm.gs0/qmult=$val (reapply=$reapply)"
    if [ "$reapply" = "1" ] && [ "$(get_active_f1)" = "ncm.gs0" ]; then
        # Force gadget rebind so u_ether reallocates BOTH RX (UL) & TX (DL) request rings!
        unbind_note=$(echo "none" > "$GADGET/UDC" 2>&1 || true)
        sleep 0.3
        [ -w "$NCM_FUNC/qmult" ] && echo "$val" > "$NCM_FUNC/qmult" 2>/dev/null || true
        echo "$UDC_NAME" > "$GADGET/UDC" 2>/dev/null || true
        sleep 1
        ncm_if=$(get_ncm_iface || true)
        [ -n "$ncm_if" ] && ncm_if=$(ensure_eth0_name "$ncm_if")
        [ -n "$ncm_if" ] && ensure_native_tether "$ncm_if" >/dev/null 2>&1 || true
        echo "OK|Applied NCM qmult=$val (DL & UL queues reallocated on ${ncm_if:-eth0})."
        return 0
    fi
    echo "OK|Saved NCM qmult=$val (applies on next NCM bind/switch)."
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

get_ncm_iface() {
    if [ -r "$NCM_FUNC/ifname" ]; then
        n=$(cat "$NCM_FUNC/ifname" 2>/dev/null | tr -d '\r\n')
        case "$n" in
            ""|*"unnamed"*) ;;
            *) [ -d "/sys/class/net/$n" ] && { echo "$n"; return 0; } ;;
        esac
    fi
    for c in eth0 usb0 ncm0; do
        [ -d "/sys/class/net/$c" ] && { echo "$c"; return 0; }
    done
    return 1
}

ensure_eth0_name() {
    cur="$1"
    [ "$cur" = "eth0" ] && { echo "eth0"; return 0; }
    if [ -n "$cur" ] && [ -d "/sys/class/net/$cur" ] && [ ! -d "/sys/class/net/eth0" ]; then
        "$IP_BIN" link set dev "$cur" down 2>/dev/null || true
        if "$IP_BIN" link set dev "$cur" name eth0 2>/dev/null; then
            log_ncm "Renamed NCM interface $cur -> eth0 for native Android Tethering"
            echo "eth0"
            return 0
        fi
    fi
    [ -d "/sys/class/net/eth0" ] && { echo "eth0"; return 0; }
    echo "$cur"
}

get_upstream_iface() {
    for d in $(ls /sys/class/net 2>/dev/null | grep -E '^(v4-)?(rmnet|ccmni)[0-9]+$' | sort); do
        if "$IP_BIN" -4 addr show dev "$d" 2>/dev/null | grep -q 'inet '; then
            if "$IP_BIN" route show table "$d" 2>/dev/null | grep -q '^default '; then
                echo "$d"
                return 0
            fi
        fi
    done
    for d in $(ls /sys/class/net 2>/dev/null | grep -E '^(v4-)?(rmnet|ccmni)[0-9]+$' | sort); do
        if "$IP_BIN" -4 addr show dev "$d" 2>/dev/null | grep -q 'inet '; then
            echo "$d"
            return 0
        fi
    done
    for d in $(ls /sys/class/net 2>/dev/null | grep -E '^(rmnet|ccmni)[0-9]+$' | sort); do
        if "$IP_BIN" -6 addr show dev "$d" scope global 2>/dev/null | grep -q 'inet6 '; then
            echo "$d"
            return 0
        fi
    done
    echo ""
}

get_isp_ipv4_dns() {
    up="$1"
    raw=""
    if [ -n "$up" ]; then
        raw=$(dumpsys connectivity 2>/dev/null | grep -A 4 "$up" | grep -oE 'DnsAddresses: \[[^]]*\]' | head -n 1)
    fi
    [ -z "$raw" ] && raw=$(dumpsys connectivity 2>/dev/null | grep -oE 'DnsAddresses: \[[^]]*\]' | head -n 1)
    dns=$(printf '%s' "$raw" | grep -oE '[0-9]{1,3}(\.[0-9]{1,3}){3}' | awk '!seen[$0]++' | head -n 2 | tr '\n' ',' | sed 's/,$//')
    echo "$dns"
}

get_tether_helper() {
    [ -r "$HELPER_SRC" ] || return 1
    h_hash=$(sha256sum "$HELPER_SRC" 2>/dev/null | awk '{print $1}')
    [ -n "$h_hash" ] || return 1
    helper="/data/local/tmp/gnm_tether_iface_${h_hash}.jar"
    if [ ! -r "$helper" ] || [ "$(sha256sum "$helper" 2>/dev/null | awk '{print $1}')" != "$h_hash" ]; then
        cp -f "$HELPER_SRC" "$helper" 2>/dev/null || return 1
        chown 0:0 "$helper" 2>/dev/null || true
        chmod 0644 "$helper" 2>/dev/null || return 1
        chcon u:object_r:shell_data_file:s0 "$helper" 2>/dev/null || true
    fi
    echo "$helper"
}

tether_ctl() {
    action="$1"
    iface="$2"
    helper=$(get_tether_helper) || return 1
    su 1000 -c "CLASSPATH=$TETHERING_CP:$helper app_process /system/bin TetheringInterfaceControl $action $iface" 2>&1
}

is_android_tethered() {
    dumpsys tethering 2>/dev/null | grep -Fq "$1 - TetheredState"
}

cleanup_legacy_ncm_net() {
    if [ -f "$OLD_PID_FILE" ]; then
        old_pid=$(cat "$OLD_PID_FILE" 2>/dev/null | tr -dc '0-9')
        if [ -n "$old_pid" ] && kill -0 "$old_pid" 2>/dev/null; then
            kill "$old_pid" 2>/dev/null || true
            sleep 0.2
            kill -9 "$old_pid" 2>/dev/null || true
        fi
        rm -f "$OLD_PID_FILE"
    fi
    pkill -f "ncm_udhcpd.conf" 2>/dev/null || true
    rm -f "$OLD_UDHCPD_CONF" "$OLD_LEASE_FILE"
    for table in filter nat mangle; do
        for chain in INPUT FORWARD POSTROUTING PREROUTING; do
            "$IPT_BIN" -w 2 -t "$table" -S "$chain" 2>/dev/null | grep "$TAG" | while read -r rule; do
                del_rule=$(printf '%s' "$rule" | sed 's/^-A /-D /')
                eval "$IPT_BIN -w 2 -t $table $del_rule" 2>/dev/null || true
            done
        done
    done
    "$IP_BIN" rule del priority 20990 2>/dev/null || true
    "$IP_BIN" rule del priority 10990 2>/dev/null || true
    "$IP_BIN" rule del priority 10991 2>/dev/null || true
}

tune_ncm_link() {
    ncm_if="$1"
    [ -d "/sys/class/net/$ncm_if" ] || return 1
    # Never flush IP addresses — Android Tethering owns DHCP/IP/NAT/BPF offload!
    "$IP_BIN" link set dev "$ncm_if" txqueuelen 2500 2>/dev/null || true
    for q in /sys/class/net/"$ncm_if"/queues/rx-*/rps_cpus; do
        [ -w "$q" ] && echo 0 > "$q" 2>/dev/null || true
    done
    if [ -x "$TC_BIN" ]; then
        cur_q=$("$TC_BIN" qdisc show dev "$ncm_if" 2>/dev/null)
        case "$cur_q" in
            *"qdisc fq_codel "*"limit 2048p"*"target 5ms"*) ;;
            *) "$TC_BIN" qdisc replace dev "$ncm_if" root fq_codel limit 2048 target 5ms interval 50ms quantum 1514 ecn 2>/dev/null || true ;;
        esac
    fi
}

ensure_native_tether() {
    ncm_if="$1"
    # Clean up any leftover legacy custom udhcpd / GNM_NCM rules first
    cleanup_legacy_ncm_net

    # Always ensure IPv4 forwarding is enabled
    sysctl -w net.ipv4.ip_forward=1 >/dev/null 2>&1 || true

    # Ask Android's native Tethering service to own the interface.
    # If Android reports TetheredState yet the interface lost its IPv4, cycle untether -> tether cleanly.
    cur_ip=$("$IP_BIN" -4 addr show dev "$ncm_if" 2>/dev/null | awk '/inet /{print $2}' | head -n 1)
    if is_android_tethered "$ncm_if" && [ -z "$cur_ip" ]; then
        tether_ctl untether "$ncm_if" >/dev/null 2>&1 || true
        sleep 1
    fi
    if ! is_android_tethered "$ncm_if"; then
        out=$(tether_ctl tether "$ncm_if" || true)
        log_ncm "Requested native Android tether on $ncm_if: $(printf '%s' "$out" | tr '\n' ' ')"
    fi

    # Wait up to 8s for TetheredState + IPv4 address
    w=0
    ip_addr=""
    while [ "$w" -lt 16 ]; do
        ip_addr=$("$IP_BIN" -4 addr show dev "$ncm_if" 2>/dev/null | awk '/inet /{print $2}' | head -n 1)
        if is_android_tethered "$ncm_if" && [ -n "$ip_addr" ]; then
            break
        fi
        sleep 0.5
        w=$((w + 1))
    done

    if [ -z "$ip_addr" ]; then
        log_ncm "WARN: $ncm_if has no IPv4 yet after native tether request"
        return 1
    fi

    tune_ncm_link "$ncm_if"
    up_if=$(get_upstream_iface)
    isp_dns=$(get_isp_ipv4_dns "$up_if")
    printf '%s\n' "$ncm_if" > "$IFACE_FILE"
    printf '%s\n' "$up_if" > "$UP_FILE"
    printf '%s\n' "$isp_dns" > "$DNS_FILE"
    return 0
}

cmd_cleanup() {
    cleanup_legacy_ncm_net
    for iface in eth0 usb0; do
        if [ -d "/sys/class/net/$iface" ]; then
            is_android_tethered "$iface" && tether_ctl untether "$iface" >/dev/null 2>&1 || true
            "$IP_BIN" addr flush dev "$iface" 2>/dev/null || true
            "$IP_BIN" link set dev "$iface" down 2>/dev/null || true
        fi
    done
    rm -f "$FLAG_FILE" "$IFACE_FILE" "$UP_FILE" "$DNS_FILE"
}

restore_rndis_gadget() {
    keep_flag="${1:-0}"
    log_ncm "Restoring stock RNDIS+ADB gadget (keep_flag=$keep_flag)"
    cleanup_legacy_ncm_net
    if [ "$keep_flag" != "1" ]; then
        rm -f "$FLAG_FILE" "$IFACE_FILE" "$UP_FILE" "$DNS_FILE"
    fi

    cur_if=$(get_ncm_iface || true)
    if [ -n "$cur_if" ] && is_android_tethered "$cur_if"; then
        tether_ctl untether "$cur_if" >/dev/null 2>&1 || true
    fi
    if [ -n "$cur_if" ] && [ -d "/sys/class/net/$cur_if" ]; then
        "$IP_BIN" addr flush dev "$cur_if" 2>/dev/null || true
        "$IP_BIN" link set dev "$cur_if" down 2>/dev/null || true
    fi

    echo "none" > "$GADGET/UDC" 2>/dev/null || echo "" > "$GADGET/UDC" 2>/dev/null || true
    sleep 0.5
    rm -f "$CFG"/f[0-9]* 2>/dev/null || true
    echo "$STOCK_VID" > "$GADGET/idVendor" 2>/dev/null || true
    echo "$STOCK_PID" > "$GADGET/idProduct" 2>/dev/null || true
    echo 0x00 > "$GADGET/bDeviceClass" 2>/dev/null || true
    echo 0x00 > "$GADGET/bDeviceSubClass" 2>/dev/null || true
    echo 0x00 > "$GADGET/bDeviceProtocol" 2>/dev/null || true
    [ -w "$GADGET/os_desc/use" ] && echo 1 > "$GADGET/os_desc/use" 2>/dev/null || true
    echo "rndis_adb" > "$CFG/strings/0x409/configuration" 2>/dev/null || true

    svc usb setFunctions rndis 2>/dev/null || true
    sleep 1
    setprop sys.usb.config rndis,adb 2>/dev/null || true

    i=0
    while [ "$i" -lt 6 ]; do
        cur_udc=$(cat "$GADGET/UDC" 2>/dev/null)
        [ -n "$cur_udc" ] && [ -d /sys/class/net/rndis0 ] && break
        sleep 0.5
        i=$((i + 1))
    done
    if [ ! -d /sys/class/net/rndis0 ] && [ -d "$RNDIS_FUNC" ] && [ -d "$ADB_FUNC" ]; then
        rm -f "$CFG"/f[0-9]* 2>/dev/null || true
        ln -s "$RNDIS_FUNC" "$CFG/f1" 2>/dev/null || true
        ln -s "$ADB_FUNC" "$CFG/f2" 2>/dev/null || true
        echo "$UDC_NAME" > "$GADGET/UDC" 2>/dev/null || true
    fi

    if [ -d /sys/class/net/rndis0 ]; then
        tether_ctl tether rndis0 >/dev/null 2>&1 || true
    fi
}

lock_acquire() {
    if [ -f "$LOCK_FILE" ]; then
        lpid=$(cat "$LOCK_FILE" 2>/dev/null | tr -dc '0-9')
        if [ -n "$lpid" ] && kill -0 "$lpid" 2>/dev/null; then
            return 1
        fi
    fi
    echo "$$" > "$LOCK_FILE" 2>/dev/null || true
    return 0
}

lock_release() {
    rm -f "$LOCK_FILE" 2>/dev/null || true
}

cmd_enable() {
    keep_on_fail="${1:-0}"
    lock_acquire || { echo "ERROR|USB NCM switch is already in progress."; exit 1; }
    trap 'lock_release' EXIT INT TERM
    if ! zcat /proc/config.gz 2>/dev/null | grep -q '^CONFIG_USB_F_NCM=y'; then
        echo "ERROR|Kernel missing CONFIG_USB_F_NCM=y."
        exit 2
    fi
    if [ -e /data/adb/galaxy_net_master_usb_dac.state ] || [ -e /data/local/tmp/galaxy_net_master_usb_boot_media.state ]; then
        echo "ERROR|USB DAC or boot-media session owns the USB gadget."
        exit 3
    fi

    log_ncm "Enabling USB CDC-NCM + ADB mode (native Android Tethering)"
    cleanup_legacy_ncm_net

    if [ -d /sys/class/net/rndis0 ]; then
        tether_ctl untether rndis0 >/dev/null 2>&1 || true
        "$IP_BIN" addr flush dev rndis0 2>/dev/null || true
        "$IP_BIN" link set dev rndis0 down 2>/dev/null || true
    fi

    # Keep wireless ADB backup reachable during USB re-enumeration
    [ -z "$(getprop service.adb.tcp.port 2>/dev/null)" ] && setprop service.adb.tcp.port 5555 2>/dev/null || true

    # Fully clean up MBIM (daemon + mbim0 IP + ip rules + GNM_MBIM iptables) before claiming NCM
    if [ -x /data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_mbim_ctl.sh ]; then
        sh /data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_mbim_ctl.sh cleanup >/dev/null 2>&1 || true
    fi
    pkill -x gnm_mbimd 2>/dev/null || true
    rm -f "$STATE_DIR/usb_mbim_mode" "$STATE_DIR/gnm_mbimd.pid" "$STATE_DIR/mbim_upstream" "$STATE_DIR/mbim_net_sig"
    # Move sys.usb.config off rndis,adb BEFORE touching UDC/f1 so init (PID 549) never races!
    setprop sys.usb.config gnm_ncm 2>/dev/null || true
    sleep 0.2
    # Set NCM flag BEFORE binding UDC so service.sh never races with us
    printf '1\n' > "$FLAG_FILE"

    # If already on ncm.gs0 and interface exists, ensure eth0 name + native Android tether + tuning
    if [ "$(get_active_f1)" = "ncm.gs0" ]; then
        ncm_if=$(get_ncm_iface || true)
        if [ -n "$ncm_if" ]; then
            ncm_if=$(ensure_eth0_name "$ncm_if")
            if ensure_native_tether "$ncm_if"; then
                ip_addr=$("$IP_BIN" -4 addr show dev "$ncm_if" 2>/dev/null | awk '/inet /{print $2}' | head -n 1)
                up_if=$(get_upstream_iface)
                isp_dns=$(get_isp_ipv4_dns "$up_if")
                adb_ok=0
                has_adb_link && adb_ok=1
                echo "OK|NCM active on $ncm_if ($ip_addr) · Native Android DHCP/DNS/NAT/BPF · Upstream ${up_if:-none}${isp_dns:+ · ISP DNS $isp_dns} · ADB=${adb_ok}"
                return 0
            fi
        fi
    fi

    mkdir -p "$NCM_FUNC" 2>/dev/null || {
        echo "ERROR|Failed to create $NCM_FUNC."
        exit 4
    }
    ncm_qmult=$(get_ncm_qmult)
    [ -w "$NCM_FUNC/qmult" ] && echo "$ncm_qmult" > "$NCM_FUNC/qmult" 2>/dev/null || true
    [ -w "$NCM_FUNC/dev_addr" ] && echo "$NCM_DEV_MAC" > "$NCM_FUNC/dev_addr" 2>/dev/null || true
    [ -w "$NCM_FUNC/host_addr" ] && echo "$NCM_HOST_MAC" > "$NCM_FUNC/host_addr" 2>/dev/null || true

    echo "none" > "$GADGET/UDC" 2>/dev/null || echo "" > "$GADGET/UDC" 2>/dev/null || true
    w=0
    while [ "$w" -lt 10 ]; do
        cur_udc=$(cat "$GADGET/UDC" 2>/dev/null | tr -d '\r\n ')
        [ -z "$cur_udc" ] && break
        echo "" > "$GADGET/UDC" 2>/dev/null || true
        sleep 0.2
        w=$((w + 1))
    done
    for f in "$CFG"/f[0-9]*; do
        [ -L "$f" ] || [ -e "$f" ] || continue
        tgt=$(readlink "$f" 2>/dev/null | sed 's|.*/||')
        [ "$tgt" = "ffs.adb" ] && continue
        rm "$f" 2>/dev/null || log_ncm "WARN: rm $f failed"
    done

    # Switch sys.usb.config off rndis,adb so init.mt6853.usb.rc never rewrites PID=0x6864 / rndis_adb
    setprop sys.usb.config gnm_ncm 2>/dev/null || true
    [ -w "$GADGET/os_desc/use" ] && echo 0 > "$GADGET/os_desc/use" 2>/dev/null || true
    echo "$NCM_VID" > "$GADGET/idVendor" 2>/dev/null || true
    echo "$NCM_PID" > "$GADGET/idProduct" 2>/dev/null || true
    sleep 0.1
    echo "$NCM_PID" > "$GADGET/idProduct" 2>/dev/null || true
    echo 0xEF > "$GADGET/bDeviceClass" 2>/dev/null || true
    echo 0x02 > "$GADGET/bDeviceSubClass" 2>/dev/null || true
    echo 0x01 > "$GADGET/bDeviceProtocol" 2>/dev/null || true
    echo "ncm_adb" > "$CFG/strings/0x409/configuration" 2>/dev/null || true

    rm -f "$CFG/f1" 2>/dev/null || true
    ln_err=$(ln -s "$NCM_FUNC" "$CFG/f1" 2>&1) || {
        log_ncm "ERROR: failed linking ncm.gs0: $ln_err"
        restore_rndis_gadget "$keep_on_fail"
        echo "ERROR|Failed linking ncm.gs0 ($ln_err) — rolled back to RNDIS+ADB."
        exit 5
    }
    if [ -d "$ADB_FUNC" ] && ! has_adb_link; then
        rm -f "$CFG/f2" 2>/dev/null || true
        if ! ln -s "$ADB_FUNC" "$CFG/f2" 2>/dev/null; then
            sleep 0.3
            rm -f "$CFG/f2" 2>/dev/null || true
            ln -s "$ADB_FUNC" "$CFG/f2" 2>/dev/null || log_ncm "WARN: failed linking ffs.adb after retry"
        fi
    fi

    # Retry UDC bind to avoid transient musb-hdrc teardown races
    bind_ok=0
    udc_err=""
    bw=0
    while [ "$bw" -lt 3 ]; do
        udc_err=$(echo "$UDC_NAME" > "$GADGET/UDC" 2>&1) && { bind_ok=1; break; }
        sleep 0.35
        bw=$((bw + 1))
    done
    if [ "$bind_ok" -eq 0 ]; then
        log_ncm "ERROR: UDC bind failed for $UDC_NAME after 3 tries: $udc_err"
        restore_rndis_gadget "$keep_on_fail"
        echo "ERROR|UDC bind failed ($udc_err) — rolled back to RNDIS+ADB."
        exit 6
    fi
    # Re-assert NCM VID/PID/config_str after UDC bind
    echo "$NCM_VID" > "$GADGET/idVendor" 2>/dev/null || true
    echo "$NCM_PID" > "$GADGET/idProduct" 2>/dev/null || true
    echo "ncm_adb" > "$CFG/strings/0x409/configuration" 2>/dev/null || true

    i=0
    ncm_if=""
    while [ "$i" -lt 16 ]; do
        ncm_if=$(get_ncm_iface || true)
        [ -n "$ncm_if" ] && break
        sleep 0.5
        i=$((i + 1))
    done

    if [ -z "$ncm_if" ]; then
        log_ncm "ERROR: NCM interface never appeared after UDC bind"
        restore_rndis_gadget "$keep_on_fail"
        echo "ERROR|NCM net interface did not appear — rolled back to RNDIS+ADB."
        exit 7
    fi

    # Android 13 Tethering rejects usb0 (error 1) on SM-M326B; rename usb0 -> eth0 cleanly!
    ncm_if=$(ensure_eth0_name "$ncm_if")

    if ! ensure_native_tether "$ncm_if"; then
        log_ncm "ERROR: native Android tethering failed on $ncm_if (keep_on_fail=$keep_on_fail)"
        if [ "$keep_on_fail" = "1" ]; then
            echo "ERROR|Transient boot failure on $ncm_if — keeping NCM default flag for retry."
            exit 8
        fi
        restore_rndis_gadget 0
        echo "ERROR|Native Android tethering failed on $ncm_if — rolled back to RNDIS+ADB."
        exit 8
    fi

    ip_addr=$("$IP_BIN" -4 addr show dev "$ncm_if" 2>/dev/null | awk '/inet /{print $2}' | head -n 1)
    up_if=$(get_upstream_iface)
    isp_dns=$(get_isp_ipv4_dns "$up_if")
    adb_ok=0
    has_adb_link && adb_ok=1
    log_ncm "SUCCESS: NCM active iface=$ncm_if ip=$ip_addr upstream=$up_if isp_dns=$isp_dns adb_link=$adb_ok"
    echo "OK|NCM active on $ncm_if ($ip_addr) · Native Android DHCP/DNS/NAT/BPF · Upstream ${up_if:-none}${isp_dns:+ · ISP DNS $isp_dns} · ADB=${adb_ok}"
}

cmd_reconcile() {
    [ "$(cat "$FLAG_FILE" 2>/dev/null)" = "1" ] || return 0
    [ "$(getprop sys.boot_completed 2>/dev/null)" = "1" ] || return 0
    # Never hijack USB while CD-ROM / USB boot-media, USB DAC, or CDC-MBIM owns the gadget!
    if [ -e /data/local/tmp/galaxy_net_master_usb_boot_media.state ] || [ -e /data/adb/galaxy_net_master_usb_dac.state ] || [ "$(cat "$STATE_DIR/usb_mbim_mode" 2>/dev/null)" = "1" ]; then
        return 0
    fi
    if [ -f "$LOCK_FILE" ]; then
        lpid=$(cat "$LOCK_FILE" 2>/dev/null | tr -dc '0-9')
        [ -n "$lpid" ] && kill -0 "$lpid" 2>/dev/null && return 0
    fi
    f1=$(get_active_f1)
    if [ "$f1" != "ncm.gs0" ]; then
        # Pass keep_on_fail=1 so a transient boot race retries cleanly instead of wiping usb_ncm_mode!
        cmd_enable 1 >/dev/null 2>&1 || true
        return 0
    fi
    ncm_if=$(get_ncm_iface || true)
    [ -n "$ncm_if" ] || return 0
    ncm_if=$(ensure_eth0_name "$ncm_if")
    # Remove legacy custom udhcpd / GNM_NCM rules if an older version left them behind
    if [ -f "$OLD_PID_FILE" ] || "$IPT_BIN" -w 2 -t nat -S POSTROUTING 2>/dev/null | grep -q "$TAG"; then
        log_ncm "Migrating $ncm_if off legacy udhcpd/GNM_NCM to native Android Tethering"
        cleanup_legacy_ncm_net
        tether_ctl untether "$ncm_if" >/dev/null 2>&1 || true
        sleep 0.5
        ensure_native_tether "$ncm_if" >/dev/null 2>&1 || true
        return 0
    fi
    cur_ip=$("$IP_BIN" -4 addr show dev "$ncm_if" 2>/dev/null | awk '/inet /{print $2}' | head -n 1)
    if [ -z "$cur_ip" ] || ! is_android_tethered "$ncm_if"; then
        log_ncm "Reconciling native NCM tether on $ncm_if (ip=$cur_ip)"
        ensure_native_tether "$ncm_if" >/dev/null 2>&1 || true
    else
        tune_ncm_link "$ncm_if"
    fi
}

cmd_status() {
    emit() { printf '%s=%s\n' "$1" "$2"; }
    f1=$(get_active_f1)
    f2=""
    for lnk in "$CFG"/f[0-9]*; do
        tgt=$(readlink "$lnk" 2>/dev/null | sed 's|.*/||')
        [ "$tgt" = "ffs.adb" ] && f2="ffs.adb"
    done
    [ -z "$f2" ] && f2=$(readlink "$CFG/f2" 2>/dev/null | sed 's|.*/||')
    mode="OTHER"
    mbim_comp=0
    zcat /proc/config.gz 2>/dev/null | grep -q '^CONFIG_USB_F_MBIM=y' && mbim_comp=1
    mbim_persist=0
    [ "$(cat "$STATE_DIR/usb_mbim_mode" 2>/dev/null)" = "1" ] && mbim_persist=1
    case "$f1" in
        ncm.gs0) mode="NCM" ;;
        mbim.gs0) mode="MBIM" ;;
        rndis.gs4) mode="RNDIS" ;;
    esac
    ncm_comp=0
    zcat /proc/config.gz 2>/dev/null | grep -q '^CONFIG_USB_F_NCM=y' && \
    zcat /proc/config.gz 2>/dev/null | grep -q '^CONFIG_USB_CONFIGFS_NCM=y' && ncm_comp=1
    iface=""
    if [ "$mode" = "NCM" ]; then
        iface=$(get_ncm_iface || true)
    elif [ "$mode" = "MBIM" ]; then
        iface="mbim0"
    elif [ -d /sys/class/net/rndis0 ]; then
        iface="rndis0"
    fi
    ip_addr=""
    oper="down"
    [ -n "$iface" ] && ip_addr=$("$IP_BIN" -4 addr show dev "$iface" 2>/dev/null | awk '/inet /{print $2}' | head -n 1)
    [ -n "$iface" ] && oper=$(cat "/sys/class/net/$iface/operstate" 2>/dev/null || echo down)
    adb_on=0
    has_adb_link && pidof adbd >/dev/null 2>&1 && adb_on=1
    dhcp_on=0
    if [ "$mode" = "MBIM" ]; then
        pidof gnm_mbimd >/dev/null 2>&1 && dhcp_on=1
    elif [ -n "$iface" ] && is_android_tethered "$iface" && [ -n "$ip_addr" ]; then
        dhcp_on=1
    elif pidof dnsmasq >/dev/null 2>&1 && [ -n "$ip_addr" ]; then
        dhcp_on=1
    fi
    up_if=$(get_upstream_iface)
    nat_on=0
    if "$IPT_BIN" -w 2 -t nat -S tetherctrl_nat_POSTROUTING 2>/dev/null | grep -q 'MASQUERADE'; then
        nat_on=1
    elif "$IPT_BIN" -w 2 -t nat -S POSTROUTING 2>/dev/null | grep -qE 'MASQUERADE|tetherctrl_nat_POSTROUTING'; then
        nat_on=1
    fi
    dns_now=""
    gw_ip=${ip_addr%%/*}
    isp_dns=$(get_isp_ipv4_dns "$up_if")
    if [ -n "$gw_ip" ] && [ -n "$isp_dns" ]; then
        dns_now="$gw_ip (proxy → $isp_dns)"
    elif [ -n "$gw_ip" ]; then
        dns_now="$gw_ip (proxy)"
    else
        dns_now="$isp_dns"
    fi
    persist=0
    [ "$(cat "$FLAG_FILE" 2>/dev/null)" = "1" ] && persist=1
    live_qmult=$(cat "$NCM_FUNC/qmult" 2>/dev/null | tr -dc '0-9')
    [ -z "$live_qmult" ] && live_qmult=$(get_ncm_qmult)

    emit mode "$mode"
    emit f1 "$f1"
    emit f2 "$f2"
    emit ncm_compiled "$ncm_comp"
    emit iface "$iface"
    emit ip_addr "$ip_addr"
    emit oper "$oper"
    emit adb_on "$adb_on"
    emit dhcp_on "$dhcp_on"
    emit nat_on "$nat_on"
    emit upstream "$up_if"
    emit dns "$dns_now"
    emit persist "$persist"
    emit mbim_compiled "$mbim_comp"
    emit mbim_persist "$mbim_persist"
    emit qmult "$live_qmult"
    emit vid_pid "$(cat "$GADGET/idVendor" 2>/dev/null):$(cat "$GADGET/idProduct" 2>/dev/null)"
    emit config_str "$(cat "$CFG/strings/0x409/configuration" 2>/dev/null)"
}

case "${1:-status}" in
    enable) cmd_enable ;;
    disable)
        if [ -x /data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_mbim_ctl.sh ]; then
            sh /data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_mbim_ctl.sh cleanup >/dev/null 2>&1 || true
        fi
        restore_rndis_gadget 0
        echo "OK|Restored stock RNDIS+ADB mode."
        ;;
    cleanup) cmd_cleanup ;;
    reconcile) cmd_reconcile ;;
    set-qmult) shift; cmd_set_qmult "$@" ;;
    status) cmd_status ;;
    *) echo "Usage: $0 {status|enable|disable|cleanup|reconcile|set-qmult <1|2|4|8|16|32> [0|1]}"; exit 1 ;;
esac
