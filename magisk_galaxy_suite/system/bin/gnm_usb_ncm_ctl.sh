#!/system/bin/sh
# GalaxyNetMaster USB NCM Controller
# Safely switches USB gadget between stock RNDIS+ADB and CDC-NCM+ADB.
# Uses Android's native Tethering service (Java DhcpServer, DNS proxy to live ISP DNS,
# IPv4 NAT, IPv6 SLAAC, BPF offload, and swlan0 LAN compat) with zero dual-DHCP conflicts,
# plus low-jitter fq_codel + RPS=0 + txqueuelen=2000 tuning and automatic rollback to RNDIS.

STATE_DIR="/data/adb/galaxy_suite_companion"
PREF_PROTO_FILE="$STATE_DIR/usb_preferred_protocol"
RAW_MODE_FILE="$STATE_DIR/usb_raw_passthrough"
FLAG_FILE="$STATE_DIR/usb_ncm_mode"
QMULT_FILE="$STATE_DIR/ncm_qmult"
NCM_AGG_FILE="$STATE_DIR/ncm_agg_us"
NCM_MAX_NTB_FILE="$STATE_DIR/ncm_max_ntb_size"
NCM_QDISC_FILE="$STATE_DIR/ncm_qdisc"
NCM_FASTPATH_FILE="$STATE_DIR/ncm_fastpath"
NCM_RECON_TS_FILE="$STATE_DIR/ncm_recon_ts"
OLD_PID_FILE="$STATE_DIR/ncm_dhcp.pid"
OLD_UDHCPD_CONF="$STATE_DIR/ncm_udhcpd.conf"
OLD_LEASE_FILE="$STATE_DIR/ncm_dhcp.leases"
IFACE_FILE="$STATE_DIR/ncm_iface"
UP_FILE="$STATE_DIR/ncm_upstream"
DNS_FILE="$STATE_DIR/ncm_dns"
LOG_FILE="/data/local/tmp/galaxy_suite_ncm.log"
LOCK_FILE="$STATE_DIR/ncm_busy.lock"
HELPER_SRC="/data/adb/modules/galaxy_suite_companion/system/bin/tethering_iface_ctl.jar"
BRIDGE_JAR="/data/adb/modules/galaxy_suite_companion/system/bin/tether_bridge.jar"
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
        1|2|4|8|16) echo "$v" ;;
        32) echo "16" ;;
        *) echo "8" ;;
    esac
}

get_ncm_agg_us() {
    v=$(cat "$NCM_AGG_FILE" 2>/dev/null | tr -dc '0-9')
    case "$v" in
        '' ) echo "300" ;;
        * ) [ "$v" -le 10000 ] && echo "$v" || echo "300" ;;
    esac
}

get_ncm_max_ntb() {
    v=$(cat "$NCM_MAX_NTB_FILE" 2>/dev/null | tr -dc '0-9')
    case "$v" in
        '' ) echo "61440" ;;
        * ) [ "$v" -ge 2048 ] && [ "$v" -le 61440 ] && echo "$v" || echo "61440" ;;
    esac
}

get_ncm_qdisc() {
    v=$(cat "$NCM_QDISC_FILE" 2>/dev/null | tr -d ' \r\n')
    case "$v" in
        fq_codel|fq_pie|cake|pfifo_fast) echo "$v" ;;
        *) echo "fq_codel" ;;
    esac
}

cmd_set_agg_us() {
    val=$(printf '%s' "$1" | tr -dc '0-9')
    case "$val" in '' ) echo "ERROR|Invalid agg_us ($1)."; exit 1 ;; esac
    [ "$val" -gt 10000 ] && val=10000
    printf '%s\n' "$val" > "$NCM_AGG_FILE"
    [ -w "$NCM_FUNC/agg_us" ] && echo "$val" > "$NCM_FUNC/agg_us" 2>/dev/null || true
    log_ncm "Saved ncm_agg_us=$val"
    echo "OK|NCM aggregation window set to ${val} µs."
}

cmd_set_max_ntb() {
    val=$(printf '%s' "$1" | tr -dc '0-9')
    case "$val" in '' ) echo "ERROR|Invalid max_ntb_size ($1)."; exit 1 ;; esac
    [ "$val" -lt 2048 ] && val=2048
    [ "$val" -gt 61440 ] && val=61440
    printf '%s\n' "$val" > "$NCM_MAX_NTB_FILE"
    [ -w "$NCM_FUNC/max_ntb_size" ] && echo "$val" > "$NCM_FUNC/max_ntb_size" 2>/dev/null || true
    log_ncm "Saved ncm_max_ntb_size=$val"
    echo "OK|NCM max NTB size set to ${val} bytes."
}

get_ncm_fastpath() {
    v=$(cat "$NCM_FASTPATH_FILE" 2>/dev/null | tr -dc '0-9')
    [ "$v" = "1" ] && echo "1" || echo "0"
}

cmd_set_fastpath() {
    val=$(printf '%s' "$1" | tr -dc '0-9')
    case "$val" in
        0|1) ;;
        *) echo "ERROR|Invalid fastpath ($1). Choose 0 or 1."; exit 1 ;;
    esac
    if [ ! -w "$NCM_FUNC/fastpath" ]; then
        echo "ERROR|Kernel does not expose $NCM_FUNC/fastpath (requires v62+ kernel)."
        exit 1
    fi
    echo "$val" > "$NCM_FUNC/fastpath" 2>/dev/null || { echo "ERROR|Failed writing fastpath=$val"; exit 1; }
    printf '%s\n' "$val" > "$NCM_FASTPATH_FILE"
    log_ncm "Set and persisted ncm fastpath=$val"
    echo "OK|NCM dpmaif/ccmni fast-path set to $val (live + persisted)."
}

cmd_set_qdisc() {
    val=$(printf '%s' "$1" | tr -d ' \r\n')
    case "$val" in
        fq_codel|fq_pie|cake|pfifo_fast) ;;
        *) echo "ERROR|Invalid qdisc ($1). Choose fq_codel, fq_pie, cake, or pfifo_fast."; exit 1 ;;
    esac
    printf '%s\n' "$val" > "$NCM_QDISC_FILE"
    ncm_if=$(get_ncm_iface || true)
    [ -n "$ncm_if" ] && tune_ncm_link "$ncm_if"
    echo "OK|NCM qdisc set to $val."
}

cmd_set_qmult() {
    val=$(printf '%s' "$1" | tr -dc '0-9')
    case "$val" in
        1|2|4|8|16) ;;
        *) echo "ERROR|Invalid qmult ($1). Choose 1, 2, 4, 8, or 16."; exit 1 ;;
    esac
    reapply="${2:-0}"
    printf '%s\n' "$val" > "$QMULT_FILE"
    [ -w "$NCM_FUNC/qmult" ] && echo "$val" > "$NCM_FUNC/qmult" 2>/dev/null || true
    log_ncm "Saved ncm.gs0/qmult=$val (reapply=$reapply)"
    if [ "$reapply" = "1" ] && [ "$(get_active_f1)" = "ncm.gs0" ]; then
        setprop sys.usb.config gnm_ncm 2>/dev/null || true
        echo "none" > "$GADGET/UDC" 2>/dev/null || true
        uw=0
        while [ "$uw" -lt 8 ]; do
            [ -z "$(cat "$GADGET/UDC" 2>/dev/null | tr -d '\r\n ')" ] && break
            sleep 0.2
            uw=$((uw + 1))
        done
        [ -w "$NCM_FUNC/qmult" ] && echo "$val" > "$NCM_FUNC/qmult" 2>/dev/null || true
        [ -w "$NCM_FUNC/agg_us" ] && echo "$(get_ncm_agg_us)" > "$NCM_FUNC/agg_us" 2>/dev/null || true
        [ -w "$NCM_FUNC/max_ntb_size" ] && echo "$(get_ncm_max_ntb)" > "$NCM_FUNC/max_ntb_size" 2>/dev/null || true
        echo "$UDC_NAME" > "$GADGET/UDC" 2>/dev/null || true
        sleep 1.2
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

# Dynamic per-SIM MTU (works for Jio CLAT 1372, Airtel 1400/1500, Vi/BSNL, roaming, or any SIM).
# Returns explicit numeric override from eth0_mtu_override if pinned (1280..1500);
# otherwise ("auto" or missing) reads min(v4_mtu, base_v6_mtu) from the active cellular iface.
detect_optimal_mtu() {
    ov_file="$STATE_DIR/eth0_mtu_override"
    if [ -r "$ov_file" ]; then
        ov=$(tr -d ' \r\n' < "$ov_file" 2>/dev/null)
        case "$ov" in
            ''|auto|AUTO) ;;
            *[!0-9]*) ;;
            *)
                if [ "$ov" -ge 1280 ] && [ "$ov" -le 1500 ]; then
                    echo "$ov"
                    return 0
                fi
                ;;
        esac
    fi
    up="${1:-$(get_upstream_iface)}"
    best=""
    if [ -n "$up" ] && [ -r "/sys/class/net/$up/mtu" ]; then
        best=$(tr -dc '0-9' < "/sys/class/net/$up/mtu" 2>/dev/null)
        base="${up#v4-}"
        if [ "$base" != "$up" ] && [ -r "/sys/class/net/$base/mtu" ]; then
            bm=$(tr -dc '0-9' < "/sys/class/net/$base/mtu" 2>/dev/null)
            case "$bm" in ''|*[!0-9]*) ;; *)
                if [ -z "$best" ] || [ "$bm" -lt "$best" ]; then best="$bm"; fi
            ;; esac
        elif [ -r "/sys/class/net/v4-$up/mtu" ]; then
            cm=$(tr -dc '0-9' < "/sys/class/net/v4-$up/mtu" 2>/dev/null)
            case "$cm" in ''|*[!0-9]*) ;; *)
                if [ -z "$best" ] || [ "$cm" -lt "$best" ]; then best="$cm"; fi
            ;; esac
        fi
    fi
    case "$best" in ''|*[!0-9]*) best=1372 ;; esac
    [ "$best" -lt 1280 ] && best=1280
    [ "$best" -gt 1500 ] && best=1500
    echo "$best"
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

tether_bridge_ctl() {
    action="$1" # start | stop
    [ -r "$BRIDGE_JAR" ] || return 1
    CLASSPATH="$TETHERING_CP:$BRIDGE_JAR" app_process /system/bin TetherBridge "$action" 2>&1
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

is_raw_mode() {
    [ "$(cat "$RAW_MODE_FILE" 2>/dev/null | tr -d ' \r\n')" = "1" ] && echo "1" || echo "0"
}

find_ethtool() {
    for cand in /debug_ramdisk/ethtool /data/adb/ethtool /data/adb/modules/galaxy_suite_companion/system/bin/ethtool /system/bin/ethtool; do
        [ -x "$cand" ] && { echo "$cand"; return 0; }
    done
    command -v ethtool 2>/dev/null
}

# CRITICAL SM-M326B 4.14.186 fix: rmnet0 GRO coalesces 5G NSA packets into 66KB super-packets
# (> f_ncm max_ntb_size 61440B), collapsing Android BPF-offloaded NCM from ~200+ Mbps to ~8-10 Mbps!
# Disabling GRO on cellular upstreams while NCM is active gives 22x+ speedup (8.9 -> 208+ Mbps, 0 new drops).
set_upstream_gro() {
    want="$1" # off | on
    et=$(find_ethtool || true)
    [ -n "$et" ] || return 0
    # Only touch active INTERNET cellular interfaces (skip IMS/VoLTE interfaces!)
    ims_ifs=$(dumpsys connectivity 2>/dev/null | grep 'NetworkAgentInfo{' | grep 'Transports: CELLULAR' | grep 'IMS' | sed -n 's/.*InterfaceName: \([^ ]*\).*/\1/p' | tr '\n' ' ')
    for d in $(ls /sys/class/net 2>/dev/null | grep -E '^(rmnet|ccmni)[0-9]+$'); do
        case " $ims_ifs " in *" $d "*) continue ;; esac
        "$IP_BIN" addr show dev "$d" 2>/dev/null | grep -q 'inet' || continue
        cur=$("$et" -k "$d" 2>/dev/null | awk '/^generic-receive-offload:/ {print $2}')
        if [ "$cur" != "$want" ] && [ -n "$cur" ]; then
            "$et" -K "$d" gro "$want" >/dev/null 2>&1 || true
            log_ncm "Set $d GRO $cur -> $want"
        fi
    done
}

sync_dual_sim_fastpath_and_aqm() {
    up_in=$(get_upstream_iface)
    base="${up_in#v4-}"
    is_clat=0
    case "$up_in" in v4-*) is_clat=1 ;; esac
    case "$base" in
        rmnet[0-9]*)
            idx="${base#rmnet}"
            want_fp_idx="$idx"
            want_ncm_fp=$(get_ncm_fastpath)
            if [ "$is_clat" -eq 1 ]; then
                want_fp_idx="-1"
                want_ncm_fp="0"
            fi
            if [ -w /sys/module/eccmni/parameters/fastpath_ccmni_idx ]; then
                cur_idx=$(cat /sys/module/eccmni/parameters/fastpath_ccmni_idx 2>/dev/null | tr -dc '0-9-')
                [ "$cur_idx" != "$want_fp_idx" ] && echo "$want_fp_idx" > /sys/module/eccmni/parameters/fastpath_ccmni_idx 2>/dev/null || true
            fi
            if [ -w "$NCM_FUNC/fastpath" ]; then
                cur_nfp=$(cat "$NCM_FUNC/fastpath" 2>/dev/null | tr -dc '0-9')
                [ "$cur_nfp" != "$want_ncm_fp" ] && echo "$want_ncm_fp" > "$NCM_FUNC/fastpath" 2>/dev/null || true
            fi
            printf '%s\n' "$want_fp_idx" > "$STATE_DIR/fastpath_ccmni_idx" 2>/dev/null || true
            if [ -d "/sys/class/net/$base" ]; then
                "$IP_BIN" link set dev "$base" txqueuelen 2000 2>/dev/null || true
                if [ -x "$TC_BIN" ]; then
                    mtu_val=$(cat "/sys/class/net/$base/mtu" 2>/dev/null | tr -dc '0-9')
                    [ -z "$mtu_val" ] && mtu_val=1400
                    [ "$mtu_val" -gt 1400 ] && mtu_val=1400
                    cur_q=$("$TC_BIN" qdisc show dev "$base" 2>/dev/null)
                    case "$cur_q" in
                        *"target 2ms"*"interval 25ms"*) ;;
                        *"qdisc mq "*)
                            "$TC_BIN" qdisc replace dev "$base" parent :1 fq_codel limit 1024 flows 1024 target 3ms interval 40ms quantum "$mtu_val" 2>/dev/null || true
                            "$TC_BIN" qdisc replace dev "$base" parent :2 fq_codel limit 1024 flows 1024 target 2ms interval 25ms quantum "$mtu_val" ecn 2>/dev/null || true
                            ;;
                        *)
                            "$TC_BIN" qdisc replace dev "$base" root fq_codel limit 1024 flows 1024 target 2ms interval 25ms quantum "$mtu_val" ecn 2>/dev/null || true
                            ;;
                    esac
                fi
            fi
            ;;
    esac
}

tune_ncm_link() {
    ncm_if="$1"
    [ -d "/sys/class/net/$ncm_if" ] || return 1
    raw_on=$(is_raw_mode)
    set_upstream_gro off
    sync_dual_sim_fastpath_and_aqm
    # Never flush IP addresses — Android Tethering owns DHCP/IP/NAT/BPF offload!
    "$IP_BIN" link set dev "$ncm_if" txqueuelen 3000 2>/dev/null || true
    for q in /sys/class/net/"$ncm_if"/queues/rx-*/rps_cpus /sys/class/net/"$ncm_if"/queues/tx-*/xps_cpus; do
        [ -w "$q" ] && echo 0 > "$q" 2>/dev/null || true
    done
    if [ "$raw_on" = "1" ]; then
        [ -w "$NCM_FUNC/agg_us" ] && echo 0 > "$NCM_FUNC/agg_us" 2>/dev/null || true
    else
        [ -w "$NCM_FUNC/agg_us" ] && echo "$(get_ncm_agg_us)" > "$NCM_FUNC/agg_us" 2>/dev/null || true
    fi
    [ -w "$NCM_FUNC/max_ntb_size" ] && echo "$(get_ncm_max_ntb)" > "$NCM_FUNC/max_ntb_size" 2>/dev/null || true
    want_fp=$(get_ncm_fastpath)
    [ -w "$NCM_FUNC/fastpath" ] && [ "$(cat "$NCM_FUNC/fastpath" 2>/dev/null | tr -dc '0-9')" != "$want_fp" ] && \
        echo "$want_fp" > "$NCM_FUNC/fastpath" 2>/dev/null || true
    if [ -x "$TC_BIN" ]; then
        if [ "$raw_on" = "1" ]; then
            want_q="pfifo_fast"
        else
            want_q=$(get_ncm_qdisc)
        fi
        cur_q=$("$TC_BIN" qdisc show dev "$ncm_if" 2>/dev/null)
        case "$want_q" in
            fq_pie)
                printf '%s\n' "$cur_q" | grep -q 'qdisc fq_pie ' || "$TC_BIN" qdisc replace dev "$ncm_if" root fq_pie limit 1024 target 5ms 2>/dev/null || true
                ;;
            cake)
                printf '%s\n' "$cur_q" | grep -q 'qdisc cake ' || "$TC_BIN" qdisc replace dev "$ncm_if" root cake diffserv4 nat rtt 20ms 2>/dev/null || true
                ;;
            pfifo_fast)
                printf '%s\n' "$cur_q" | grep -q 'qdisc pfifo_fast ' || "$TC_BIN" qdisc replace dev "$ncm_if" root pfifo_fast 2>/dev/null || true
                ;;
            *)
                case "$cur_q" in
                    *"qdisc fq_codel "*"limit 4096p"*"flows 2048"*"quantum 300"*"target 3ms"*) ;;
                    *)
                        if ! "$TC_BIN" qdisc replace dev "$ncm_if" root fq_codel limit 4096 flows 2048 target 3ms interval 40ms quantum 300 ecn 2>/dev/null; then
                            "$TC_BIN" qdisc replace dev "$ncm_if" root pfifo_fast 2>/dev/null || true
                            "$TC_BIN" qdisc replace dev "$ncm_if" root fq_codel limit 4096 flows 2048 target 3ms interval 40ms quantum 300 ecn 2>/dev/null || true
                        fi
                        ;;
                esac
                ;;
        esac
    fi
}

ensure_native_tether() {
    ncm_if="$1"
    # Clean up any leftover legacy custom udhcpd / GNM_NCM rules first
    cleanup_legacy_ncm_net

    # Always ensure IPv4 forwarding is enabled
    sysctl -w net.ipv4.ip_forward=1 >/dev/null 2>&1 || true

    # Bring interface UP BEFORE calling Android TetheringService (prevents ServiceSpecificException: Network is down / code 100 / lastError=6!)
    "$IP_BIN" link set dev "$ncm_if" up 2>/dev/null || true
    sleep 0.2

    # Ask Android's native Tethering service to own eth0 via TetherBridge (TETHERING_ETHERNET).
    # Legacy TetheringManager.tether/untether returns 3 (unsupported) on eth0 once created.
    cur_ip=$("$IP_BIN" -4 addr show dev "$ncm_if" 2>/dev/null | awk '/inet /{print $2}' | head -n 1)
    if is_android_tethered "$ncm_if" && [ -z "$cur_ip" ]; then
        b_stop=$(tether_bridge_ctl stop || true)
        log_ncm "Stopped stale Ethernet tether on $ncm_if (no IPv4): $(printf '%s' "$b_stop" | tr '\n' ' ')"
        sleep 0.5
        "$IP_BIN" link set dev "$ncm_if" up 2>/dev/null || true
    fi
    if ! is_android_tethered "$ncm_if" || [ -z "$cur_ip" ]; then
        if [ "$ncm_if" = "eth0" ] && [ -r "$BRIDGE_JAR" ]; then
            out=$(tether_bridge_ctl start || true)
            log_ncm "Started TetherBridge on $ncm_if: $(printf '%s' "$out" | tr '\n' ' ')"
        else
            out=$(tether_ctl tether "$ncm_if" || true)
            log_ncm "Requested native Android tether on $ncm_if: $(printf '%s' "$out" | tr '\n' ' ')"
        fi
    fi

    # Wait up to 8s for TetheredState + IPv4 address (retry TetherBridge once if needed)
    w=0
    retried_up=0
    ip_addr=""
    while [ "$w" -lt 16 ]; do
        ip_addr=$("$IP_BIN" -4 addr show dev "$ncm_if" 2>/dev/null | awk '/inet /{print $2}' | head -n 1)
        if is_android_tethered "$ncm_if" && [ -n "$ip_addr" ]; then
            break
        fi
        if [ "$w" -eq 6 ] && [ "$retried_up" -eq 0 ] && [ -z "$ip_addr" ]; then
            retried_up=1
            "$IP_BIN" link set dev "$ncm_if" up 2>/dev/null || true
            if [ "$ncm_if" = "eth0" ] && [ -r "$BRIDGE_JAR" ]; then
                tether_bridge_ctl stop >/dev/null 2>&1 || true
                sleep 0.4
                tether_bridge_ctl start >/dev/null 2>&1 || true
            else
                tether_ctl untether "$ncm_if" >/dev/null 2>&1 || true
                sleep 0.4
                tether_ctl tether "$ncm_if" >/dev/null 2>&1 || true
            fi
        fi
        sleep 0.5
        w=$((w + 1))
    done

    if [ -z "$ip_addr" ]; then
        log_ncm "WARN: $ncm_if has no IPv4 yet after native tether request"
        return 1
    fi

    ensure_local_network_route "$ncm_if"
    tune_ncm_link "$ncm_if"
    up_if=$(get_upstream_iface)
    isp_dns=$(get_isp_ipv4_dns "$up_if")
    printf '%s\n' "$ncm_if" > "$IFACE_FILE"
    printf '%s\n' "$up_if" > "$UP_FILE"
    printf '%s\n' "$isp_dns" > "$DNS_FILE"
    return 0
}

# Self-heal Android netd dropping eth0's IPv4 subnet from table local_network
# after UDC unbind / down->mtu->up (otherwise replies to PC route out v4-rmnet*!).
ensure_local_network_route() {
    local nif="$1"
    [ -n "$nif" ] || return 0
    local sub
    sub=$("$IP_BIN" -4 route show dev "$nif" proto kernel scope link 2>/dev/null | awk '{print $1}' | head -n 1)
    [ -n "$sub" ] || return 0
    if ! "$IP_BIN" -4 route show table local_network 2>/dev/null | grep -Fq "$sub dev $nif"; then
        "$IP_BIN" -4 route replace "$sub" dev "$nif" proto static scope link table local_network 2>/dev/null && \
            log_ncm "Restored missing $sub dev $nif in table local_network" || true
    fi
}

cmd_cleanup() {
    cleanup_legacy_ncm_net
    set_upstream_gro on
    [ -r "$BRIDGE_JAR" ] && tether_bridge_ctl stop >/dev/null 2>&1 || true
    for iface in eth0 usb0; do
        if [ -d "/sys/class/net/$iface" ]; then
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
    set_upstream_gro on
    [ -r "$BRIDGE_JAR" ] && tether_bridge_ctl stop >/dev/null 2>&1 || true
    if [ "$keep_flag" != "1" ]; then
        rm -f "$FLAG_FILE" "$IFACE_FILE" "$UP_FILE" "$DNS_FILE"
    fi

    cur_if=$(get_ncm_iface || true)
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
        if [ -n "$lpid" ] && kill -0 "$lpid" 2>/dev/null && \
           tr '\0' ' ' < "/proc/$lpid/cmdline" 2>/dev/null | grep -q 'gnm_usb_ncm_ctl'; then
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
    force_rebind="${2:-0}"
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
    # Persist canonical sticky protocol + legacy flag BEFORE binding UDC so service.sh never races with us
    printf 'NCM\n' > "$PREF_PROTO_FILE"
    printf '1\n' > "$FLAG_FILE"

    # If already on ncm.gs0, UDC is bound, interface exists, and MTU already matches target, ensure tether + tuning
    if [ "$force_rebind" != "1" ] && [ "$(get_active_f1)" = "ncm.gs0" ] && [ -n "$(cat "$GADGET/UDC" 2>/dev/null | tr -d '\r\n ')" ]; then
        ncm_if=$(get_ncm_iface || true)
        if [ -n "$ncm_if" ]; then
            ncm_if=$(ensure_eth0_name "$ncm_if")
            cur_mtu_e=$(tr -dc '0-9' < "/sys/class/net/$ncm_if/mtu" 2>/dev/null)
            opt_mtu_e=$(detect_optimal_mtu)
            if [ -n "$cur_mtu_e" ] && [ "$cur_mtu_e" = "$opt_mtu_e" ] && ensure_native_tether "$ncm_if"; then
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
    ncm_agg=$(get_ncm_agg_us)
    ncm_max_ntb=$(get_ncm_max_ntb)
    [ -w "$NCM_FUNC/qmult" ] && echo "$ncm_qmult" > "$NCM_FUNC/qmult" 2>/dev/null || true
    [ -w "$NCM_FUNC/agg_us" ] && echo "$ncm_agg" > "$NCM_FUNC/agg_us" 2>/dev/null || true
    [ -w "$NCM_FUNC/max_ntb_size" ] && echo "$ncm_max_ntb" > "$NCM_FUNC/max_ntb_size" 2>/dev/null || true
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
    # Remove ALL f[0-9]* links so configfs insertion order is ALWAYS deterministic:
    # f1 -> ncm.gs0 (MI_00/MI_01), f2 -> ffs.adb (MI_02). Keeping an old f2 puts
    # ffs.adb ahead of ncm.gs0 in cfg->func_list and swaps Windows MI_00/MI_02!
    for f in "$CFG"/f[0-9]*; do
        [ -L "$f" ] || [ -e "$f" ] || continue
        rm "$f" 2>/dev/null || log_ncm "WARN: rm $f failed"
    done

    # Apply dynamic per-SIM MTU (or pinned eth0_mtu_override) while UDC is unbound so dev->port_usb == NULL
    # (ueth_change_mtu returns -EBUSY while USB is bound). Also mirror into rndis_mtu for fresh setups.
    up_pre=$(get_upstream_iface)
    desired_mtu=$(detect_optimal_mtu "$up_pre")
    case "$desired_mtu" in ''|*[!0-9]*) desired_mtu=1372 ;; esac
    [ -w /sys/module/u_ether/parameters/rndis_mtu ] && echo "$desired_mtu" > /sys/module/u_ether/parameters/rndis_mtu 2>/dev/null || true
    if [ -d /sys/class/net/eth0 ]; then
        "$IP_BIN" link set dev eth0 down 2>/dev/null || true
        mtu_err=$("$IP_BIN" link set dev eth0 mtu "$desired_mtu" 2>&1) && log_ncm "Applied eth0 MTU=$desired_mtu (upstream=${up_pre:-none}) while unbound" || log_ncm "WARN: eth0 MTU=$desired_mtu failed: $mtu_err"
    else
        log_ncm "No eth0 while unbound; rndis_mtu=$desired_mtu set (upstream=${up_pre:-none})"
    fi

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
        printf 'RNDIS\n' > "$PREF_PROTO_FILE"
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
    pref=$(cat "$PREF_PROTO_FILE" 2>/dev/null | tr -d ' \r\n')
    [ "$pref" = "NCM" ] || [ "$(cat "$FLAG_FILE" 2>/dev/null)" = "1" ] || return 0
    [ "$pref" = "MBIM" ] && return 0
    [ "$pref" = "RNDIS" ] && return 0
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
    cur_udc=$(cat "$GADGET/UDC" 2>/dev/null | tr -d '\r\n ')
    if [ "$f1" != "ncm.gs0" ] || [ -z "$cur_udc" ]; then
        # Sticky redirect when Media->Tethering triggers RNDIS (or empty/unbound UDC with auto_usb_tether=1);
        # never yank user out of intentional MTP/PTP/charging media mode!
        case "$f1" in
            rndis*)
                log_ncm "Redirecting Android RNDIS ($f1) -> sticky CDC-NCM"
                cmd_enable 1 >/dev/null 2>&1 || true
                ;;
            ncm.gs0|""|"none")
                if [ "$(cat "$STATE_DIR/auto_usb_tether" 2>/dev/null)" = "1" ] || [ "$f1" = "ncm.gs0" ]; then
                    log_ncm "Re-binding NCM (f1=$f1 udc='$cur_udc')"
                    cmd_enable 1 >/dev/null 2>&1 || true
                fi
                ;;
        esac
        return 0
    fi
    ncm_if=$(get_ncm_iface || true)
    [ -n "$ncm_if" ] || return 0
    ncm_if=$(ensure_eth0_name "$ncm_if")
    # Fast path (zero dumpsys forks!) when IP is assigned & checked within 30s
    cur_ip=$("$IP_BIN" -4 addr show dev "$ncm_if" 2>/dev/null | awk '/inet /{print $2}' | head -n 1)
    [ -n "$cur_ip" ] && ensure_local_network_route "$ncm_if"
    now_s=$(date +%s 2>/dev/null || echo 0)
    last_s=$(cat "$NCM_RECON_TS_FILE" 2>/dev/null | tr -dc '0-9')
    [ -z "$last_s" ] && last_s=0
    if [ -n "$cur_ip" ] && [ $((now_s - last_s)) -lt 30 ]; then
        return 0
    fi
    printf '%s\n' "$now_s" > "$NCM_RECON_TS_FILE" 2>/dev/null || true

    # Remove legacy custom udhcpd / GNM_NCM rules if an older version left them behind
    if [ -f "$OLD_PID_FILE" ] || "$IPT_BIN" -w 2 -t nat -S POSTROUTING 2>/dev/null | grep -q "$TAG"; then
        log_ncm "Migrating $ncm_if off legacy udhcpd/GNM_NCM to native Android Tethering"
        cleanup_legacy_ncm_net
        tether_ctl untether "$ncm_if" >/dev/null 2>&1 || true
        sleep 0.5
        ensure_native_tether "$ncm_if" >/dev/null 2>&1 || true
        return 0
    fi
    if [ -z "$cur_ip" ] || ! is_android_tethered "$ncm_if"; then
        log_ncm "Reconciling native NCM tether on $ncm_if (ip=$cur_ip)"
        ensure_native_tether "$ncm_if" >/dev/null 2>&1 || true
    else
        # Auto-adapt eth0 MTU on SIM switch (e.g. Jio CLAT 1372 <-> Airtel 1400/1500) with 60s cooldown
        ov_mode=$(tr -d ' \r\n' < "$STATE_DIR/eth0_mtu_override" 2>/dev/null || echo "auto")
        if [ -z "$ov_mode" ] || [ "$ov_mode" = "auto" ] || [ "$ov_mode" = "AUTO" ]; then
            up_now=$(get_upstream_iface)
            if [ -n "$up_now" ]; then
                opt_mtu=$(detect_optimal_mtu "$up_now")
                cur_mtu=$(tr -dc '0-9' < "/sys/class/net/$ncm_if/mtu" 2>/dev/null)
                if [ -n "$opt_mtu" ] && [ -n "$cur_mtu" ] && [ "$opt_mtu" != "$cur_mtu" ]; then
                    mtu_ts_file="$STATE_DIR/ncm_mtu_switch_ts"
                    last_mtu_s=$(cat "$mtu_ts_file" 2>/dev/null | tr -dc '0-9')
                    [ -z "$last_mtu_s" ] && last_mtu_s=0
                    if [ $((now_s - last_mtu_s)) -ge 60 ]; then
                        printf '%s\n' "$now_s" > "$mtu_ts_file" 2>/dev/null || true
                        log_ncm "SIM MTU changed ($cur_mtu -> $opt_mtu on $up_now) — re-binding NCM"
                        cmd_enable 1 1 >/dev/null 2>&1 || true
                        return 0
                    fi
                fi
            fi
        fi
        tune_ncm_link "$ncm_if"
    fi
}

cmd_stop_keep_pref() {
    cur_if=$(get_ncm_iface || true)
    if [ -n "$cur_if" ] && is_android_tethered "$cur_if"; then
        tether_ctl untether "$cur_if" >/dev/null 2>&1 || true
    fi
    svc usb setFunctions mtp 2>/dev/null || setprop sys.usb.config mtp,adb 2>/dev/null || true
    echo "OK|NCM stopped (MTP active). Next tether toggle will return to CDC-NCM."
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

    pref_proto=$(cat "$PREF_PROTO_FILE" 2>/dev/null | tr -d ' \r\n')
    if [ -z "$pref_proto" ]; then
        if [ "$mbim_persist" = "1" ]; then pref_proto="MBIM"
        elif [ "$persist" = "1" ]; then pref_proto="NCM"
        else pref_proto="RNDIS"; fi
    fi
    MBIM_FUNC="$GADGET/functions/mbim.gs0"
    mbim_ext_ver=$(cat "$MBIM_FUNC/ext_version" 2>/dev/null | tr -d ' \r\n')
    [ -z "$mbim_ext_ver" ] && mbim_ext_ver=$(cat "$STATE_DIR/mbim_ext_version" 2>/dev/null | tr -d ' \r\n')
    [ -z "$mbim_ext_ver" ] && mbim_ext_ver="0x0400"
    mbim_agg=$(cat "$MBIM_FUNC/agg_us" 2>/dev/null | tr -dc '0-9')
    [ -z "$mbim_agg" ] && mbim_agg=$(cat "$STATE_DIR/mbim_agg_us" 2>/dev/null | tr -dc '0-9')
    [ -z "$mbim_agg" ] && mbim_agg="2000"
    mbim_max_ntb=$(cat "$MBIM_FUNC/max_ntb_size" 2>/dev/null | tr -dc '0-9')
    [ -z "$mbim_max_ntb" ] && mbim_max_ntb=$(cat "$STATE_DIR/mbim_max_ntb_size" 2>/dev/null | tr -dc '0-9')
    [ -z "$mbim_max_ntb" ] && mbim_max_ntb="61440"
    mbim_stats=""
    [ -r "$MBIM_FUNC/stats" ] && mbim_stats=$(cat "$MBIM_FUNC/stats" 2>/dev/null)
    ncm_agg=$(cat "$NCM_FUNC/agg_us" 2>/dev/null | tr -dc '0-9')
    [ -z "$ncm_agg" ] && ncm_agg=$(get_ncm_agg_us)
    ncm_max_ntb=$(cat "$NCM_FUNC/max_ntb_size" 2>/dev/null | tr -dc '0-9')
    [ -z "$ncm_max_ntb" ] && ncm_max_ntb=$(get_ncm_max_ntb)
    ncm_has_adv=0; [ -w "$NCM_FUNC/agg_us" ] && ncm_has_adv=1
    ncm_stats=""
    [ -r "$NCM_FUNC/stats" ] && ncm_stats=$(cat "$NCM_FUNC/stats" 2>/dev/null)
    rndis_dl=$(cat /sys/module/usb_f_rndis/parameters/rndis_dl_max_pkt_per_xfer 2>/dev/null | tr -dc '0-9')
    rndis_ul=$(cat /sys/module/usb_f_rndis/parameters/rndis_ul_max_pkt_per_xfer 2>/dev/null | tr -dc '0-9')
    rndis_gso=$(cat /sys/module/u_ether/parameters/rndis_gso 2>/dev/null | tr -dc '0-9')
    rndis_qmult=$(cat "$GADGET/functions/rndis.gs4/qmult" 2>/dev/null | tr -dc '0-9')
    sms_last=$(cat "$STATE_DIR/mbim_last_sms_id" 2>/dev/null | tr -dc '0-9')
    mbim_apn=$(cat "$STATE_DIR/mbim_net_sig" 2>/dev/null | cut -d'|' -f5)
    mbim_slot=$(cat "$STATE_DIR/mbim_net_sig" 2>/dev/null | cut -d'|' -f4)
    mbim_mtu=$(cat /sys/class/net/mbim0/mtu 2>/dev/null | tr -dc '0-9')
    raw_mode=$(is_raw_mode)
    if [ "$raw_mode" = "1" ]; then
        ncm_agg="0"
        eff_ncm_qdisc="pfifo_fast"
    else
        eff_ncm_qdisc="$(get_ncm_qdisc)"
    fi
    dnat_cnt=$("$IPT_BIN" -w 2 -t nat -S PREROUTING 2>/dev/null | grep -cE ' -i (mbim0|eth0|usb0|rndis0) .*--dport 53 .*-j DNAT')
    ttl_cnt=$("$IPT_BIN" -w 2 -t mangle -S 2>/dev/null | grep -v 'tetherctrl' | grep -vE ' -i (wlan1|ap0|swlan0) ' | grep -cE 'TTL --ttl-set|TCPMSS --clamp-mss-to-pmtu')
    blk_cnt=$("$IPT_BIN" -w 2 -S 2>/dev/null | grep -cE '^-A (GNM_LAN_LEAK|GNM_ICMP_LEAK|GNM_DOT_BLOCK|GNM_DOH_BLOCK|GNM_QUIC_BLOCK) ')
    v4only_blk=$(sed -n 's/^IPV4_ONLY_TETHER=//p' "$STATE_DIR/stealth.conf" 2>/dev/null | tail -n 1 | tr -d ' \r\n')
    [ -z "$v4only_blk" ] && v4only_blk=0
    mbim_qdisc=""
    [ -x "$TC_BIN" ] && [ -d /sys/class/net/mbim0 ] && mbim_qdisc=$("$TC_BIN" qdisc show dev mbim0 2>/dev/null | awk '{print $2; exit}')
    mbim_fp_supported=0; [ -w "$MBIM_FUNC/fastpath" ] && mbim_fp_supported=1
    mbim_fp=$(cat "$MBIM_FUNC/fastpath" 2>/dev/null | tr -dc '0-9')
    [ -z "$mbim_fp" ] && mbim_fp=0
    mbim_fp_pkts=$(sed -n 's/^pkts=//p' "$MBIM_FUNC/fastpath_stats" 2>/dev/null | tr -dc '0-9')
    mbim_fp_fb=$(sed -n 's/^fallback=//p' "$MBIM_FUNC/fastpath_stats" 2>/dev/null | tr -dc '0-9')
    ncm_fp_supported=0; [ -w "$NCM_FUNC/fastpath" ] && ncm_fp_supported=1
    ncm_fp=$(cat "$NCM_FUNC/fastpath" 2>/dev/null | tr -dc '0-9')
    [ -z "$ncm_fp" ] && ncm_fp=0
    ncm_fp_pkts=$(sed -n 's/^pkts=//p' "$NCM_FUNC/fastpath_stats" 2>/dev/null | tr -dc '0-9')
    ncm_fp_fb=$(sed -n 's/^fallback=//p' "$NCM_FUNC/fastpath_stats" 2>/dev/null | tr -dc '0-9')

    emit raw_passthrough "$raw_mode"
    emit dns_dnat_rules "${dnat_cnt:-0}"
    emit mangle_mod_rules "${ttl_cnt:-0}"
    emit block_filter_rules "${blk_cnt:-0}"
    emit ipv4_only_block "$v4only_blk"
    emit mbim_qdisc "$mbim_qdisc"
    emit mbim_fp_supported "$mbim_fp_supported"
    emit mbim_fastpath "$mbim_fp"
    emit mbim_fp_pkts "${mbim_fp_pkts:-0}"
    emit mbim_fp_fallback "${mbim_fp_fb:-0}"
    emit ncm_fp_supported "$ncm_fp_supported"
    emit ncm_fastpath "$ncm_fp"
    emit ncm_fp_pkts "${ncm_fp_pkts:-0}"
    emit ncm_fp_fallback "${ncm_fp_fb:-0}"
    emit preferred_protocol "$pref_proto"
    emit mode "$mode"
    emit f1 "$f1"
    emit f2 "$f2"
    emit ncm_compiled "$ncm_comp"
    emit ncm_adv_supported "$ncm_has_adv"
    emit ncm_agg_us "$ncm_agg"
    emit ncm_max_ntb_size "$ncm_max_ntb"
    emit ncm_qdisc "$eff_ncm_qdisc"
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
    emit mbim_ext_version "$mbim_ext_ver"
    emit mbim_agg_us "$mbim_agg"
    emit mbim_max_ntb_size "$mbim_max_ntb"
    emit mbim_mtu "$mbim_mtu"
    emit mbim_apn "$mbim_apn"
    emit mbim_sim_slot "$mbim_slot"
    emit mbim_sms_last_id "$sms_last"
    emit rndis_dl_pkt "$rndis_dl"
    emit rndis_ul_pkt "$rndis_ul"
    emit rndis_gso "$rndis_gso"
    emit rndis_qmult "$rndis_qmult"
    emit qmult "$live_qmult"
    emit vid_pid "$(cat "$GADGET/idVendor" 2>/dev/null):$(cat "$GADGET/idProduct" 2>/dev/null)"
    emit config_str "$(cat "$CFG/strings/0x409/configuration" 2>/dev/null)"
    [ -n "$mbim_stats" ] && printf '%s\n' "$mbim_stats" | grep -vE '^(agg_us|max_ntb_size)=' | sed 's/^/mbim_/'
    [ -n "$ncm_stats" ] && printf '%s\n' "$ncm_stats" | grep -vE '^(agg_us|max_ntb_size|qmult)=' | sed 's/^/ncm_/'
}

case "${1:-status}" in
    enable) shift; cmd_enable "$@" ;;
    disable)
        if [ -x /data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_mbim_ctl.sh ]; then
            sh /data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_mbim_ctl.sh cleanup >/dev/null 2>&1 || true
        fi
        printf 'RNDIS\n' > "$PREF_PROTO_FILE"
        rm -f "$FLAG_FILE" "$STATE_DIR/usb_mbim_mode"
        restore_rndis_gadget 0
        echo "OK|Restored stock RNDIS+ADB mode (sticky default set to RNDIS)."
        ;;
    stop) cmd_stop_keep_pref ;;
    cleanup) cmd_cleanup ;;
    reconcile) cmd_reconcile ;;
    set-qmult) shift; cmd_set_qmult "$@" ;;
    set-agg-us) shift; cmd_set_agg_us "$@" ;;
    set-max-ntb) shift; cmd_set_max_ntb "$@" ;;
    set-qdisc) shift; cmd_set_qdisc "$@" ;;
    set-fastpath) shift; cmd_set_fastpath "$@" ;;
    set-raw-mode) shift; sh /data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_mbim_ctl.sh set-raw-mode "$@" ;;
    status) cmd_status ;;
    *) echo "Usage: $0 {status|enable|disable|stop|cleanup|reconcile|set-qmult|set-agg-us|set-max-ntb|set-qdisc|set-fastpath|set-raw-mode}"; exit 1 ;;
esac
