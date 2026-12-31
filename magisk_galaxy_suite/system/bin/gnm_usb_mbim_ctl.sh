#!/system/bin/sh
# GalaxyNetMaster USB CDC-MBIM 1.0 / MBIMEx 4.0 Controller
# Full dual-SIM & dual-stack (IPv4 / IPv4+IPv6 / IPv6+CLAT) support,
# adaptive zero-latency NTB TX aggregation (agg_us=2000 -> 326 Mbps USB 2.0 ceiling),
# clean cross-protocol teardown (RNDIS / NCM <-> MBIM), zero duplicate iptables rules.

STATE_DIR="/data/adb/galaxy_suite_companion"
PREF_PROTO_FILE="$STATE_DIR/usb_preferred_protocol"
RAW_MODE_FILE="$STATE_DIR/usb_raw_passthrough"
MBIM_FLAG="$STATE_DIR/usb_mbim_mode"
MBIM_EXT_VER_FILE="$STATE_DIR/mbim_ext_version"
MBIM_AGG_FILE="$STATE_DIR/mbim_agg_us"
MBIM_MAX_NTB_FILE="$STATE_DIR/mbim_max_ntb_size"
MBIM_FASTPATH_FILE="$STATE_DIR/mbim_fastpath"
MBIM_RECON_TS_FILE="$STATE_DIR/mbim_recon_ts"
MBIM_PID="$STATE_DIR/gnm_mbimd.pid"
MBIM_UP_FILE="$STATE_DIR/mbim_upstream"
MBIM_SIG_FILE="$STATE_DIR/mbim_net_sig"
MBIM_LAST_SMS_FILE="$STATE_DIR/mbim_last_sms_id"
NCM_FLAG="$STATE_DIR/usb_ncm_mode"
NCM_CTL="/data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_ncm_ctl.sh"
MBIMD_BIN="/data/adb/modules/galaxy_suite_companion/system/bin/gnm_mbimd"
STEALTH_CONF="$STATE_DIR/stealth.conf"
TC_BIN="/data/adb/modules/galaxy_suite_companion/system/bin/tc"
[ -x "$TC_BIN" ] || TC_BIN="$(command -v tc 2>/dev/null)"
IP_BIN="/system/bin/ip"
[ -x "$IP_BIN" ] || IP_BIN="$(command -v ip 2>/dev/null)"
IPT_BIN="/system/bin/iptables"
[ -x "$IPT_BIN" ] || IPT_BIN="$(command -v iptables 2>/dev/null)"
IP6T_BIN="/system/bin/ip6tables"
[ -x "$IP6T_BIN" ] || IP6T_BIN="$(command -v ip6tables 2>/dev/null)"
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
RNDIS_FUNC="$GADGET/functions/rndis.gs4"
CFG="$GADGET/configs/b.1"
UDC_NAME=$(getprop sys.usb.controller 2>/dev/null)
[ -z "$UDC_NAME" ] && UDC_NAME="musb-hdrc"

MBIM_VID="0x18d1"
MBIM_PID_USB="0x4eef"
STOCK_VID="0x04e8"
STOCK_PID="0x6864"
MBIM_GW="10.188.0.1"
MBIM_CLIENT="10.188.0.2"
MBIM_SUBNET="10.188.0.0/24"
MBIM_GW6="fd00:188::1"
MBIM_SUBNET6="fd00:188::/64"

mkdir -p "$STATE_DIR"

log_mbim() {
    printf '[%s] %s\n' "$(date '+%F %T' 2>/dev/null)" "$*" >> "$LOG_FILE"
}

lock_acquire() {
    if [ -f "$LOCK_FILE" ]; then
        lpid=$(cat "$LOCK_FILE" 2>/dev/null | tr -dc '0-9')
        if [ -n "$lpid" ] && kill -0 "$lpid" 2>/dev/null && \
           tr '\0' ' ' < "/proc/$lpid/cmdline" 2>/dev/null | grep -q 'gnm_usb_mbim_ctl'; then
            return 1
        fi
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

is_raw_mode() {
    [ "$(cat "$RAW_MODE_FILE" 2>/dev/null | tr -d ' \r\n')" = "1" ] && echo "1" || echo "0"
}

is_v4_only_stealth() {
    # Raw passthrough bypasses IPv4-only blocking so ISP IPv6 passes through unmodified
    [ "$(is_raw_mode)" = "1" ] && { echo "0"; return; }
    [ -r "$STEALTH_CONF" ] || { echo "0"; return; }
    v=$(sed -n 's/^IPV4_ONLY_TETHER=//p' "$STEALTH_CONF" 2>/dev/null | tail -n 1 | tr -d ' \r\n')
    [ "$v" = "1" ] && echo "1" || echo "0"
}

update_stealth_key() {
    key="$1"; val="$2"
    [ -f "$STEALTH_CONF" ] || return 0
    if grep -q "^${key}=" "$STEALTH_CONF" 2>/dev/null; then
        sed -i "s/^${key}=.*/${key}=${val}/" "$STEALTH_CONF" 2>/dev/null || true
    else
        printf '%s=%s\n' "$key" "$val" >> "$STEALTH_CONF" 2>/dev/null || true
    fi
}

clear_usb_interference_rules() {
    # 1. Remove ALL custom DNS DNAT hijacks (1.1.1.1 / 2606:4700:4700::1111) on USB & tether interfaces
    for iface in mbim0 eth0 eth1 usb0 rndis0; do
        "$IPT_BIN" -w 2 -t nat -S PREROUTING 2>/dev/null | grep -E " -i ${iface} .*--dport 53 .*-j DNAT" | while read -r r; do
            dr=$(printf '%s' "$r" | sed 's/^-A /-D /')
            eval "$IPT_BIN -w 2 -t nat $dr" 2>/dev/null || true
        done
        if [ -x "$IP6T_BIN" ]; then
            "$IP6T_BIN" -w 2 -t nat -S PREROUTING 2>/dev/null | grep -E " -i ${iface} .*--dport 53 .*-j DNAT" | while read -r r; do
                dr=$(printf '%s' "$r" | sed 's/^-A /-D /')
                eval "$IP6T_BIN -w 2 -t nat $dr" 2>/dev/null || true
            done
        fi
    done

    # 2. Remove ALL TTL / HL / TCPMSS mangle packet rewrites on USB interfaces & cellular egress
    for iface in mbim0 eth0 eth1 usb0 rndis0; do
        for t in 64 65; do
            while "$IPT_BIN" -w 2 -t mangle -D PREROUTING -i "$iface" ! -d 224.0.0.0/4 -j TTL --ttl-set "$t" 2>/dev/null; do :; done
            while "$IPT_BIN" -w 2 -t mangle -D PREROUTING -i "$iface" -j TTL --ttl-set "$t" 2>/dev/null; do :; done
            while "$IPT_BIN" -w 2 -t mangle -D PREROUTING -i "$iface" ! -d 224.0.0.0/4 -m comment --comment "$TAG" -j TTL --ttl-set "$t" 2>/dev/null; do :; done
        done
    done
    while "$IPT_BIN" -w 2 -t mangle -D POSTROUTING ! -d 224.0.0.0/4 -j TTL --ttl-set 64 2>/dev/null; do :; done
    while "$IPT_BIN" -w 2 -t mangle -D POSTROUTING -j TTL --ttl-set 64 2>/dev/null; do :; done
    for ln in $("$IPT_BIN" -w 2 -t mangle -L FORWARD -n --line-numbers 2>/dev/null | awk '/TCPMSS/ && !/tetherctrl/ {print $1}' | sort -rn); do
        "$IPT_BIN" -w 2 -t mangle -D FORWARD "$ln" 2>/dev/null || true
    done
    for wan_pat in 'rmnet+' 'v4-rmnet+' 'ccmni+'; do
        while "$IPT_BIN" -w 2 -t mangle -D POSTROUTING -o "$wan_pat" -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null; do :; done
    done
    if [ -x "$IP6T_BIN" ]; then
        while "$IP6T_BIN" -w 2 -t mangle -D POSTROUTING -j GNM_HL 2>/dev/null; do :; done
        "$IP6T_BIN" -w 2 -t mangle -F GNM_HL 2>/dev/null || true
        for ln in $("$IP6T_BIN" -w 2 -t mangle -L FORWARD -n --line-numbers 2>/dev/null | awk '/TCPMSS/ && !/tetherctrl/ {print $1}' | sort -rn); do
            "$IP6T_BIN" -w 2 -t mangle -D FORWARD "$ln" 2>/dev/null || true
        done
        for wan_pat in 'rmnet+' 'ccmni+'; do
            while "$IP6T_BIN" -w 2 -t mangle -D POSTROUTING -o "$wan_pat" -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null; do :; done
        done
    fi

    # 3. Remove tc clsact egress pedit TTL/HL rewrite filters on rmnet* / v4-rmnet* / ccmni*
    if [ -x "$TC_BIN" ]; then
        for dev_path in /sys/class/net/rmnet* /sys/class/net/v4-rmnet* /sys/class/net/ccmni*; do
            [ -d "$dev_path" ] || continue
            dev=${dev_path##*/}
            for p in 100 101 102 103 104 105 106 107 108 109; do
                "$TC_BIN" filter del dev "$dev" egress pref "$p" protocol ipv6 2>/dev/null || true
            done
            for p in 110 111 112; do
                "$TC_BIN" filter del dev "$dev" egress pref "$p" protocol ip 2>/dev/null || true
            done
        done
    fi

    # 4. Remove ALL blockage / drop chains (LAN leak, ICMP traceroute, IPv6-only, RA, DoT, DoH, QUIC, probes)
    for ch in GNM_LAN_LEAK GNM_ICMP_LEAK GNM_DOT_BLOCK GNM_DOH_BLOCK GNM_QUIC_BLOCK GNM_PROBES; do
        while "$IPT_BIN" -w 2 -D FORWARD -j "$ch" 2>/dev/null; do :; done
        "$IPT_BIN" -w 2 -F "$ch" 2>/dev/null || true
        if [ -x "$IP6T_BIN" ]; then
            while "$IP6T_BIN" -w 2 -D FORWARD -j "$ch" 2>/dev/null; do :; done
            "$IP6T_BIN" -w 2 -F "$ch" 2>/dev/null || true
        fi
    done
    if [ -x "$IP6T_BIN" ]; then
        while "$IP6T_BIN" -w 2 -D FORWARD -j GNM_V4ONLY 2>/dev/null; do :; done
        "$IP6T_BIN" -w 2 -F GNM_V4ONLY 2>/dev/null || true
        while "$IP6T_BIN" -w 2 -D OUTPUT -j GNM_RA_BLOCK 2>/dev/null; do :; done
        "$IP6T_BIN" -w 2 -F GNM_RA_BLOCK 2>/dev/null || true
    fi

    # 5. Disable conflicting stealth.conf flags so nothing re-applies modification/blockage
    if [ -f "$STEALTH_CONF" ]; then
        for kv in "TTL_ENABLED=0" "DNS_REDIRECT=0" "IPV4_ONLY_TETHER=0" "LAN_LEAK_BLOCK=0" "ICMP_TRACEROUTE_BLOCK=0" "BLOCK_HOTSPOT_RA=0" "BLOCK_DOT_853=0" "BLOCK_DOH_443=0" "BLOCK_QUIC_UDP443=0" "OS_PROBE_SHIELD=0" "DSCP_NORMALIZE=0"; do
            update_stealth_key "${kv%%=*}" "${kv#*=}"
        done
    fi
}

cmd_set_raw_mode() {
    val=$(printf '%s' "$1" | tr -d ' \r\n')
    case "$val" in
        1|on|true)
            printf '1\n' > "$RAW_MODE_FILE"
            clear_usb_interference_rules
            [ -w "$MBIM_FUNC/agg_us" ] && echo 0 > "$MBIM_FUNC/agg_us" 2>/dev/null || true
            [ -w "$GADGET/functions/ncm.gs0/agg_us" ] && echo 0 > "$GADGET/functions/ncm.gs0/agg_us" 2>/dev/null || true
            if [ -x "$TC_BIN" ]; then
                [ -d /sys/class/net/mbim0 ] && "$TC_BIN" qdisc replace dev mbim0 root pfifo_fast 2>/dev/null || true
                [ -d /sys/class/net/eth0 ] && "$TC_BIN" qdisc replace dev eth0 root pfifo_fast 2>/dev/null || true
            fi
            if [ "$(get_active_f1)" = "mbim.gs0" ] && [ -d /sys/class/net/mbim0 ]; then
                setup_mbim_net >/dev/null 2>&1 || true
            elif [ -x "$NCM_CTL" ]; then
                sh "$NCM_CTL" reconcile >/dev/null 2>&1 || true
            fi
            log_mbim "Enabled RAW passthrough mode (0 mod, 0 block, ISP DNS only, pfifo_fast, agg_us=0)"
            echo "OK|Raw Passthrough ON: ISP DNS only (IPv4+IPv6), 0 TTL/HL/TCPMSS rewrite, 0 DNAT, 0 drop filters, pfifo_fast, agg_us=0."
            ;;
        0|off|false)
            printf '0\n' > "$RAW_MODE_FILE"
            mbim_agg=$(get_mbim_agg_us)
            ncm_agg=$(cat "$STATE_DIR/ncm_agg_us" 2>/dev/null | tr -dc '0-9')
            [ -z "$ncm_agg" ] && ncm_agg=300
            [ "$ncm_agg" -gt 10000 ] && ncm_agg=300
            [ -w "$MBIM_FUNC/agg_us" ] && echo "$mbim_agg" > "$MBIM_FUNC/agg_us" 2>/dev/null || true
            [ -w "$GADGET/functions/ncm.gs0/agg_us" ] && echo "$ncm_agg" > "$GADGET/functions/ncm.gs0/agg_us" 2>/dev/null || true
            [ -d /sys/class/net/mbim0 ] && tune_mbim_link >/dev/null 2>&1 || true
            if [ -x "$NCM_CTL" ] && [ -d /sys/class/net/eth0 ]; then
                sh "$NCM_CTL" set-qdisc "$(cat "$STATE_DIR/ncm_qdisc" 2>/dev/null || echo fq_codel)" >/dev/null 2>&1 || true
            fi
            log_mbim "Disabled RAW passthrough mode (restored mbim_agg_us=$mbim_agg ncm_agg_us=$ncm_agg)"
            echo "OK|Raw Passthrough OFF: restored USB tuning (mbim agg_us=${mbim_agg}µs, ncm agg_us=${ncm_agg}µs, fq_codel)."
            ;;
        *)
            echo "ERROR|Usage: set-raw-mode <0|1>"
            exit 1
            ;;
    esac
}

get_mbim_agg_us() {
    v=$(cat "$MBIM_AGG_FILE" 2>/dev/null | tr -dc '0-9')
    case "$v" in
        '' ) echo "300" ;;
        * )
            if [ "$v" -le 10000 ]; then
                echo "$v"
            else
                echo "300"
            fi
            ;;
    esac
}

get_mbim_max_ntb() {
    v=$(cat "$MBIM_MAX_NTB_FILE" 2>/dev/null | tr -dc '0-9')
    case "$v" in
        '' ) echo "61440" ;;
        * )
            if [ "$v" -ge 2048 ] && [ "$v" -le 61440 ]; then
                echo "$v"
            else
                echo "61440"
            fi
            ;;
    esac
}

is_media_or_non_tether_f1() {
    case "$1" in
        mtp*|ptp*|ffs.mtp|audio_source*|midi*|mass_storage*|uvc*|ncm*|mbim*) return 0 ;;
        *) return 1 ;;
    esac
}

cmd_set_ext_ver() {
    ver=$(printf '%s' "$1" | tr -d ' \r\n')
    reapply="${2:-1}"
    case "$ver" in
        0x0100|0x0200|0x0300|0x0400) ;;
        1|1.0) ver="0x0100" ;;
        2|2.0) ver="0x0200" ;;
        3|3.0) ver="0x0300" ;;
        4|4.0) ver="0x0400" ;;
        *) echo "ERROR|Invalid MBIMEx version ($1). Choose 0x0100..0x0400."; exit 1 ;;
    esac
    printf '%s\n' "$ver" > "$MBIM_EXT_VER_FILE"
    [ -w "$MBIM_FUNC/ext_version" ] && echo "$ver" > "$MBIM_FUNC/ext_version" 2>/dev/null || true
    log_mbim "Saved mbim_ext_version=$ver (reapply=$reapply)"
    if [ "$reapply" = "1" ] && [ "$(get_active_f1)" = "mbim.gs0" ]; then
        cmd_enable 1 >/dev/null 2>&1 || true
        echo "OK|MBIMEx version set to $ver and re-applied."
        return 0
    fi
    echo "OK|Saved MBIMEx version $ver (applies on next MBIM enable)."
}

cmd_set_agg_us() {
    val=$(printf '%s' "$1" | tr -dc '0-9')
    case "$val" in
        '' ) echo "ERROR|Invalid agg_us ($1)."; exit 1 ;;
    esac
    [ "$val" -gt 10000 ] && val=10000
    printf '%s\n' "$val" > "$MBIM_AGG_FILE"
    [ -w "$MBIM_FUNC/agg_us" ] && echo "$val" > "$MBIM_FUNC/agg_us" 2>/dev/null || true
    log_mbim "Saved mbim_agg_us=$val"
    echo "OK|MBIM aggregation window set to ${val} µs (live)."
}

cmd_set_max_ntb() {
    val=$(printf '%s' "$1" | tr -dc '0-9')
    case "$val" in
        '' ) echo "ERROR|Invalid max_ntb_size ($1)."; exit 1 ;;
    esac
    [ "$val" -lt 2048 ] && val=2048
    [ "$val" -gt 61440 ] && val=61440
    printf '%s\n' "$val" > "$MBIM_MAX_NTB_FILE"
    [ -w "$MBIM_FUNC/max_ntb_size" ] && echo "$val" > "$MBIM_FUNC/max_ntb_size" 2>/dev/null || true
    log_mbim "Saved mbim_max_ntb_size=$val"
    echo "OK|MBIM max NTB size set to ${val} bytes (live)."
}

cmd_set_fastpath() {
    val=$(printf '%s' "$1" | tr -d ' \r\n')
    case "$val" in
        1|on|true) val=1 ;;
        0|off|false) val=0 ;;
        *) echo "ERROR|Usage: set-fastpath <0|1>"; exit 1 ;;
    esac
    if [ ! -w "$MBIM_FUNC/fastpath" ]; then
        echo "ERROR|Kernel does not expose mbim.gs0/fastpath (requires v61+)."
        exit 2
    fi
    echo "$val" > "$MBIM_FUNC/fastpath" 2>/dev/null || { echo "ERROR|Failed writing mbim.gs0/fastpath."; exit 3; }
    printf '%s\n' "$val" > "$STATE_DIR/mbim_fastpath"
    log_mbim "Set mbim.gs0/fastpath=$val"
    echo "OK|MBIM dpmaif/ccmni fast-path set to $val (live)."
}

tune_active_cellular_aqm() {
    # Sync dynamic dual-SIM fast-path ccmni index (0=rmnet0/SIM1, 4=rmnet4/SIM2)
    # CRITICAL: When IPv4 runs over CLAT 464xlat (v4-rmnet*, e.g. Jio IPv6-only), raw-IP fast-path
    # bypasses prog_clatd_schedcls_egress4/ingress6 BPF and breaks forwarded TCP ("No Internet")!
    up_in="$1"
    base="${up_in#v4-}"
    is_clat=0
    case "$up_in" in v4-*) is_clat=1 ;; esac
    case "$base" in
        rmnet[0-9]*)
            idx="${base#rmnet}"
            want_fp_idx="$idx"
            want_mbim_fp=$(get_mbim_fastpath)
            if [ "$is_clat" -eq 1 ]; then
                want_fp_idx="-1"
                want_mbim_fp="0"
            fi
            if [ -w /sys/module/eccmni/parameters/fastpath_ccmni_idx ]; then
                cur_idx=$(cat /sys/module/eccmni/parameters/fastpath_ccmni_idx 2>/dev/null | tr -dc '0-9-')
                [ "$cur_idx" != "$want_fp_idx" ] && echo "$want_fp_idx" > /sys/module/eccmni/parameters/fastpath_ccmni_idx 2>/dev/null || true
            fi
            if [ -w "$MBIM_FUNC/fastpath" ]; then
                cur_mfp=$(cat "$MBIM_FUNC/fastpath" 2>/dev/null | tr -dc '0-9')
                [ "$cur_mfp" != "$want_mbim_fp" ] && echo "$want_mbim_fp" > "$MBIM_FUNC/fastpath" 2>/dev/null || true
            fi
            printf '%s\n' "$want_fp_idx" > "$STATE_DIR/fastpath_ccmni_idx" 2>/dev/null || true
            ;;
    esac
    if [ -n "$base" ] && [ -d "/sys/class/net/$base" ]; then
        "$IP_BIN" link set dev "$base" txqueuelen 2000 2>/dev/null || true
        if [ -x "$TC_BIN" ]; then
            mtu_val=$(cat "/sys/class/net/$base/mtu" 2>/dev/null | tr -dc '0-9')
            [ -z "$mtu_val" ] && mtu_val=1400
            q_bytes="$mtu_val"
            [ "$q_bytes" -gt 1400 ] && q_bytes=1400
            # Slim bloated Jio rmnet4 (10240p/5ms/100ms) -> low-latency streaming mq fq_codel
            cur_q=$("$TC_BIN" qdisc show dev "$base" 2>/dev/null)
            case "$cur_q" in
                *"target 2ms"*"interval 25ms"*) ;;
                *"qdisc mq "*)
                    "$TC_BIN" qdisc replace dev "$base" parent :1 fq_codel limit 1024 flows 1024 target 3ms interval 40ms quantum "$q_bytes" 2>/dev/null || true
                    "$TC_BIN" qdisc replace dev "$base" parent :2 fq_codel limit 1024 flows 1024 target 2ms interval 25ms quantum "$q_bytes" ecn 2>/dev/null || true
                    ;;
                *)
                    "$TC_BIN" qdisc replace dev "$base" root fq_codel limit 1024 flows 1024 target 2ms interval 25ms quantum "$q_bytes" ecn 2>/dev/null || true
                    ;;
            esac
        fi
    fi
}

cmd_switch_sim() {
    req_slot=$(printf '%s' "$1" | tr -dc '0-9')
    case "$req_slot" in
        0|1) ;;
        *) echo "ERROR|Usage: switch-sim <0|1>"; exit 1 ;;
    esac
    req_subid=$(dumpsys isub 2>/dev/null | grep '{id=' | grep "simSlotIndex=$req_slot" | head -n 1 | sed -n 's/.*{id=\([0-9]*\).*/\1/p')
    if [ -z "$req_subid" ]; then
        echo "ERROR|No active subscription found for SIM slot $req_slot."
        exit 2
    fi
    settings put global multi_sim_data_call "$req_subid" 2>/dev/null || true
    settings put global multi_sim_data_call_slot "$req_slot" 2>/dev/null || true
    am broadcast -a android.intent.action.ACTION_DEFAULT_DATA_SUBSCRIPTION_CHANGED --ei subscription "$req_subid" >/dev/null 2>&1 || true
    log_mbim "Switched default data SIM -> slot=$req_slot subId=$req_subid"
    # Wait up to 8s for Android to move connectivity to the target slot, then hot-reload (never kill gnm_mbimd!)
    i=0
    while [ "$i" -lt 8 ]; do
        sleep 1
        cur_sub=$(dumpsys connectivity 2>/dev/null | grep 'NetworkAgentInfo{' | grep 'Transports: CELLULAR' | grep 'INTERNET' | grep 'CONNECTED' | head -n 1 | grep -oE 'mSubId = [0-9]+' | head -n 1 | awk '{print $3}')
        [ "$cur_sub" = "$req_subid" ] && break
        i=$((i + 1))
    done
    if [ "$(get_active_f1)" = "mbim.gs0" ] && [ -d /sys/class/net/mbim0 ]; then
        setup_mbim_net 0 >/dev/null 2>&1 || true
    fi
    echo "OK|Switched data SIM to slot $req_slot (subId=$req_subid)."
}

cmd_reset_sms_sync() {
    rm -f "$MBIM_LAST_SMS_FILE"
    echo "OK|MBIM SMS high-water mark cleared; re-initializes on next SMS check."
}

get_mbim_ext_ver() {
    v=$(cat "$MBIM_EXT_VER_FILE" 2>/dev/null | tr -d ' \r\n')
    case "$v" in
        0x0100|0x0200|0x0300|0x0400) echo "$v" ;;
        *) echo "0x0400" ;;
    esac
}

# Resolve active cellular INTERNET NetworkAgentInfo accurately for Dual-SIM + IPv6/CLAT.
# Outputs: up4|up6|mtu|subid|slot|apn|dns1|dns2|dns6
resolve_active_cellular() {
    conn=$(dumpsys connectivity 2>/dev/null | grep 'NetworkAgentInfo{' | grep 'Transports: CELLULAR' | grep 'INTERNET' | grep 'CONNECTED')
    # Prefer VALIDATED line first, fall back to any CONNECTED INTERNET cellular line
    line=$(printf '%s\n' "$conn" | grep 'VALIDATED' | head -n 1)
    [ -z "$line" ] && line=$(printf '%s\n' "$conn" | head -n 1)

    up_base=""
    up4=""
    up6=""
    mtu=""
    subid=""
    apn=""
    dns1=""
    dns2=""
    dns6=""

    if [ -n "$line" ]; then
        up_base=$(printf '%s' "$line" | grep -oE 'InterfaceName: [^ ]+' | head -n 1 | cut -d' ' -f2)
        mtu=$(printf '%s' "$line" | grep -oE 'MTU: [0-9]+' | head -n 1 | cut -d' ' -f2)
        subid=$(printf '%s' "$line" | grep -oE 'mSubId = [0-9]+' | head -n 1 | awk '{print $3}')
        apn=$(printf '%s' "$line" | sed -n 's/.*extra: \([^}]*\)}.*/\1/p' | sed 's/ *$//')
        dns_blk=$(printf '%s' "$line" | grep -oE 'DnsAddresses: \[[^]]*\]' | tr '\n' ' ')
        v4_dns=$(printf '%s' "$dns_blk" | grep -oE '[0-9]{1,3}(\.[0-9]{1,3}){3}' | awk '!seen[$0]++' | head -n 2)
        dns1=$(printf '%s\n' "$v4_dns" | sed -n '1p')
        dns2=$(printf '%s\n' "$v4_dns" | sed -n '2p')
        dns6=$(printf '%s' "$dns_blk" | grep -oE '[0-9a-fA-F:]+:[0-9a-fA-F:]+' | grep ':' | head -n 1)
    fi

    # Fallback interface detection (IPv4 native, CLAT v4-rmnet*, or IPv6-only rmnet*)
    if [ -n "$up_base" ] && [ -d "/sys/class/net/$up_base" ]; then
        if "$IP_BIN" -4 addr show dev "$up_base" 2>/dev/null | grep -q 'inet '; then
            up4="$up_base"
        elif [ -d "/sys/class/net/v4-$up_base" ] && "$IP_BIN" -4 addr show dev "v4-$up_base" 2>/dev/null | grep -q 'inet '; then
            up4="v4-$up_base"
        fi
        if "$IP_BIN" -6 addr show dev "$up_base" scope global 2>/dev/null | grep -q 'inet6 '; then
            up6="$up_base"
        fi
    fi

    if [ -z "$up4" ]; then
        for d in $(ls /sys/class/net 2>/dev/null | grep -E '^(v4-)?(rmnet|ccmni)[0-9]+$' | sort); do
            if "$IP_BIN" -4 addr show dev "$d" 2>/dev/null | grep -q 'inet '; then
                if "$IP_BIN" route show table "$d" 2>/dev/null | grep -q '^default '; then
                    up4="$d"; break
                fi
                [ -z "$up4" ] && up4="$d"
            fi
        done
    fi
    if [ -z "$up6" ] && [ -z "$up_base" ]; then
        ims_ifs=$(dumpsys connectivity 2>/dev/null | grep 'NetworkAgentInfo{' | grep 'Transports: CELLULAR' | grep 'IMS' | grep -oE 'InterfaceName: [^ ]+' | cut -d' ' -f2 | tr '\n' ' ')
        for d in $(ls /sys/class/net 2>/dev/null | grep -E '^(rmnet|ccmni)[0-9]+$' | sort); do
            case " $ims_ifs rmnet1 rmnet5 " in *" $d "*) continue ;; esac
            if "$IP_BIN" -6 addr show dev "$d" scope global 2>/dev/null | grep -q 'inet6 '; then
                if "$IP_BIN" -6 route show table "$d" 2>/dev/null | grep -q '^default '; then
                    up6="$d"; break
                fi
            fi
        done
    fi

    # Map subId -> simSlotIndex (0 or 1) so operator/PLMN always match the active data SIM
    slot="0"
    if [ -n "$subid" ]; then
        s_idx=$(dumpsys isub 2>/dev/null | grep -m1 "{id=${subid} " | sed -n 's/.*simSlotIndex=\([0-9]*\).*/\1/p')
        [ -n "$s_idx" ] && slot="$s_idx"
    fi

    # Clamp MTU cleanly: respect CLAT v4-rmnet* (1372) when active, else rmnet* (1400..1500)
    case "$mtu" in ''|*[!0-9]*) mtu="" ;; esac
    [ "$mtu" = "0" ] && mtu=""
    if [ -n "$up4" ]; then
        up4_mtu=$(cat "/sys/class/net/$up4/mtu" 2>/dev/null | tr -dc '0-9')
        case "$up4_mtu" in ''|*[!0-9]*) ;; *)
            if [ -z "$mtu" ] || [ "$up4_mtu" -lt "$mtu" ]; then mtu="$up4_mtu"; fi
            ;;
        esac
    fi
    if [ -z "$mtu" ] && [ -n "$up6" ]; then
        mtu=$(cat "/sys/class/net/$up6/mtu" 2>/dev/null | tr -dc '0-9')
    fi
    case "$mtu" in ''|*[!0-9]*) mtu=1500 ;; esac
    [ "$mtu" -lt 1280 ] && mtu=1280
    [ "$mtu" -gt 1500 ] && mtu=1500

    # In Raw Passthrough mode, NEVER invent 1.1.1.1 / 8.8.8.8 fallback DNS — ISP DNS only!
    if [ "$(is_raw_mode)" != "1" ]; then
        [ -z "$dns1" ] && dns1="1.1.1.1"
        [ -z "$dns2" ] && dns2="8.8.8.8"
    fi
    [ -z "$apn" ] && apn="internet"

    printf '%s|%s|%s|%s|%s|%s|%s|%s|%s\n' "$up4" "$up6" "$mtu" "$subid" "$slot" "$apn" "$dns1" "$dns2" "$dns6"
}

get_upstream_iface() {
    info=$(resolve_active_cellular)
    up4=$(printf '%s' "$info" | cut -d'|' -f1)
    up6=$(printf '%s' "$info" | cut -d'|' -f2)
    [ -n "$up4" ] && echo "$up4" || echo "$up6"
}

stop_mbimd() {
    if [ -f "$MBIM_PID" ]; then
        p=$(cat "$MBIM_PID" 2>/dev/null | tr -dc '0-9')
        [ -n "$p" ] && kill "$p" 2>/dev/null || true
        rm -f "$MBIM_PID"
    fi
    pkill -x gnm_mbimd 2>/dev/null || true
}

flush_tag_rules() {
    bin="$1"
    [ -x "$bin" ] || return 0
    for table in filter nat mangle; do
        for chain in INPUT FORWARD POSTROUTING PREROUTING; do
            "$bin" -w 2 -t "$table" -S "$chain" 2>/dev/null | grep "$TAG" | while read -r rule; do
                del_rule=$(printf '%s' "$rule" | sed 's/^-A /-D /')
                eval "$bin -w 2 -t $table $del_rule" 2>/dev/null || true
            done
        done
    done
}

cleanup_mbim_net() {
    flush_tag_rules "$IPT_BIN"
    flush_tag_rules "$IP6T_BIN"
    # Belt-and-suspenders removal of any GNM_MBIM mangle TCPMSS/TTL rules (in case comment syntax differs)
    while "$IPT_BIN" -w 2 -t mangle -D FORWARD -i mbim0 -p tcp --tcp-flags SYN,RST SYN -m comment --comment "$TAG" -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null; do :; done
    while "$IPT_BIN" -w 2 -t mangle -D FORWARD -o mbim0 -p tcp --tcp-flags SYN,RST SYN -m comment --comment "$TAG" -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null; do :; done
    while "$IPT_BIN" -w 2 -t mangle -D PREROUTING -i mbim0 ! -d 224.0.0.0/4 -m comment --comment "$TAG" -j TTL --ttl-set 65 2>/dev/null; do :; done
    for pref in 10980 10981 20980 20981; do
        "$IP_BIN" rule del priority "$pref" 2>/dev/null || true
        "$IP_BIN" -6 rule del priority "$pref" 2>/dev/null || true
    done
    if [ -d /sys/class/net/mbim0 ]; then
        "$IP_BIN" addr flush dev mbim0 2>/dev/null || true
        "$IP_BIN" -6 addr flush dev mbim0 scope global 2>/dev/null || true
        "$IP_BIN" link set dev mbim0 down 2>/dev/null || true
    fi
    rm -f "$MBIM_UP_FILE" "$MBIM_SIG_FILE"
}

ensure_mbim_rules() {
    up4="$1"
    up6="$2"
    v4only=$(is_v4_only_stealth)
    rules4=$("$IP_BIN" rule show 2>/dev/null)
    if ! printf '%s\n' "$rules4" | grep -q '^10980:.*oif mbim0 lookup main'; then
        "$IP_BIN" rule del priority 10980 2>/dev/null || true
        err=$("$IP_BIN" rule add priority 10980 iif lo oif mbim0 lookup main 2>&1) || log_mbim "WARN: ip rule 10980 add failed: $err"
    fi
    if ! printf '%s\n' "$rules4" | grep -q '^10981:.*to 10\.188\.0\.0/24 lookup main'; then
        "$IP_BIN" rule del priority 10981 2>/dev/null || true
        err=$("$IP_BIN" rule add priority 10981 to "$MBIM_SUBNET" lookup main 2>&1) || log_mbim "WARN: ip rule 10981 add failed: $err"
    fi
    if [ -n "$up4" ]; then
        if ! printf '%s\n' "$rules4" | grep -q "^20980:.*iif mbim0 lookup ${up4}"; then
            "$IP_BIN" rule del priority 20980 2>/dev/null || true
            err=$("$IP_BIN" rule add priority 20980 iif mbim0 lookup "$up4" 2>&1) || log_mbim "WARN: ip rule 20980 add failed: $err"
        fi
        if ! printf '%s\n' "$rules4" | grep -q "^20981:.*from 10\.188\.0\.0/24 lookup ${up4}"; then
            "$IP_BIN" rule del priority 20981 2>/dev/null || true
            err=$("$IP_BIN" rule add priority 20981 from "$MBIM_SUBNET" lookup "$up4" 2>&1) || log_mbim "WARN: ip rule 20981 add failed: $err"
        fi
        if ! "$IPT_BIN" -w 2 -t nat -S POSTROUTING 2>/dev/null | grep -Fq -- "-o $up4 "; then
            "$IPT_BIN" -w 2 -t nat -S POSTROUTING 2>/dev/null | grep "$TAG" | while read -r rule; do
                del_rule=$(printf '%s' "$rule" | sed 's/^-A /-D /')
                eval "$IPT_BIN -w 2 -t nat $del_rule" 2>/dev/null || true
            done
            "$IPT_BIN" -w 2 -t nat -I POSTROUTING 1 -s "$MBIM_SUBNET" -o "$up4" -m comment --comment "$TAG" -j MASQUERADE 2>/dev/null || true
        fi
        "$IPT_BIN" -w 2 -S FORWARD 2>/dev/null | grep -Fq "i mbim0 -o $up4" || \
            "$IPT_BIN" -w 2 -I FORWARD 1 -i mbim0 -o "$up4" -m comment --comment "$TAG" -j ACCEPT 2>/dev/null || true
        "$IPT_BIN" -w 2 -S FORWARD 2>/dev/null | grep -Fq "i $up4 -o mbim0" || \
            "$IPT_BIN" -w 2 -I FORWARD 1 -i "$up4" -o mbim0 -m state --state ESTABLISHED,RELATED -m comment --comment "$TAG" -j ACCEPT 2>/dev/null || true
    fi
    "$IPT_BIN" -w 2 -S INPUT 2>/dev/null | grep -Fq "i mbim0" || \
        "$IPT_BIN" -w 2 -I INPUT 1 -i mbim0 -m comment --comment "$TAG" -j ACCEPT 2>/dev/null || true

    # IPv6 routing + NAT66 only when stealth IPV4_ONLY_TETHER != 1 and upstream has IPv6
    if [ "$v4only" != "1" ] && [ -n "$up6" ] && [ -x "$IP6T_BIN" ]; then
        rules6=$("$IP_BIN" -6 rule show 2>/dev/null)
        if ! printf '%s\n' "$rules6" | grep -q "^20980:.*iif mbim0 lookup ${up6}"; then
            "$IP_BIN" -6 rule del priority 20980 2>/dev/null || true
            "$IP_BIN" -6 rule add priority 20980 iif mbim0 lookup "$up6" 2>/dev/null || true
        fi
        if ! printf '%s\n' "$rules6" | grep -q "^10981:.*to fd00:188::/64 lookup main"; then
            "$IP_BIN" -6 rule del priority 10981 2>/dev/null || true
            "$IP_BIN" -6 rule add priority 10981 to "$MBIM_SUBNET6" lookup main 2>/dev/null || true
        fi
        "$IP6T_BIN" -w 2 -t nat -S POSTROUTING 2>/dev/null | grep -Fq "$TAG" || \
            "$IP6T_BIN" -w 2 -t nat -I POSTROUTING 1 -s "$MBIM_SUBNET6" -o "$up6" -m comment --comment "$TAG" -j MASQUERADE 2>/dev/null || true
        "$IP6T_BIN" -w 2 -S FORWARD 2>/dev/null | grep -Fq "i mbim0 -o $up6" || \
            "$IP6T_BIN" -w 2 -I FORWARD 1 -i mbim0 -o "$up6" -m comment --comment "$TAG" -j ACCEPT 2>/dev/null || true
        "$IP6T_BIN" -w 2 -S FORWARD 2>/dev/null | grep -Fq "i $up6 -o mbim0" || \
            "$IP6T_BIN" -w 2 -I FORWARD 1 -i "$up6" -o mbim0 -m state --state ESTABLISHED,RELATED -m comment --comment "$TAG" -j ACCEPT 2>/dev/null || true
        "$IP6T_BIN" -w 2 -S INPUT 2>/dev/null | grep -Fq "i mbim0" || \
            "$IP6T_BIN" -w 2 -I INPUT 1 -i mbim0 -m comment --comment "$TAG" -j ACCEPT 2>/dev/null || true
    fi
}

untether_other_usb() {
    if [ -x "$NCM_CTL" ]; then
        sh "$NCM_CTL" cleanup >/dev/null 2>&1 || true
    fi
    [ -r "$TETHER_HELPER_SRC" ] || return 0
    h_hash=$(sha256sum "$TETHER_HELPER_SRC" 2>/dev/null | awk '{print $1}')
    [ -n "$h_hash" ] || return 0
    helper="/data/local/tmp/gnm_tether_iface_${h_hash}.jar"
    [ -r "$helper" ] || { cp -f "$TETHER_HELPER_SRC" "$helper" 2>/dev/null && chmod 0644 "$helper" 2>/dev/null && chcon u:object_r:shell_data_file:s0 "$helper" 2>/dev/null; }
    for iface in eth0 rndis0 usb0; do
        if dumpsys tethering 2>/dev/null | grep -Fq "$iface - TetheredState"; then
            su 1000 -c "CLASSPATH=$TETHERING_CP:$helper app_process /system/bin TetheringInterfaceControl untether $iface" >/dev/null 2>&1 || true
            uw=0
            while [ "$uw" -lt 6 ]; do
                dumpsys tethering 2>/dev/null | grep -Fq "$iface - TetheredState" || break
                sleep 0.3
                uw=$((uw + 1))
            done
        fi
        if [ -d "/sys/class/net/$iface" ]; then
            "$IP_BIN" addr flush dev "$iface" 2>/dev/null || true
            "$IP_BIN" link set dev "$iface" down 2>/dev/null || true
        fi
    done
    rm -f "$NCM_FLAG" "$STATE_DIR/ncm_iface" "$STATE_DIR/ncm_upstream" "$STATE_DIR/ncm_dns"
}

get_mbim_fastpath() {
    v=$(cat "$MBIM_FASTPATH_FILE" 2>/dev/null | tr -dc '0-9')
    [ "$v" = "1" ] && echo "1" || echo "0"
}

tune_mbim_link() {
    [ -d /sys/class/net/mbim0 ] || return 1
    raw_on=$(is_raw_mode)
    if [ "$raw_on" = "1" ]; then
        agg_us=0
    else
        agg_us=$(get_mbim_agg_us)
    fi
    max_ntb=$(get_mbim_max_ntb)
    want_fp=$(get_mbim_fastpath)
    "$IP_BIN" link set dev mbim0 txqueuelen 3000 2>/dev/null || true
    for q in /sys/class/net/mbim0/queues/rx-*/rps_cpus /sys/class/net/mbim0/queues/tx-*/xps_cpus; do
        [ -w "$q" ] && echo 0 > "$q" 2>/dev/null || true
    done
    [ -w "$MBIM_FUNC/agg_us" ] && echo "$agg_us" > "$MBIM_FUNC/agg_us" 2>/dev/null || true
    [ -w "$MBIM_FUNC/max_ntb_size" ] && echo "$max_ntb" > "$MBIM_FUNC/max_ntb_size" 2>/dev/null || true
    [ -w "$MBIM_FUNC/fastpath" ] && [ "$(cat "$MBIM_FUNC/fastpath" 2>/dev/null | tr -dc '0-9')" != "$want_fp" ] && \
        echo "$want_fp" > "$MBIM_FUNC/fastpath" 2>/dev/null || true
    if [ -x "$TC_BIN" ]; then
        cur_q=$("$TC_BIN" qdisc show dev mbim0 2>/dev/null)
        if [ "$raw_on" = "1" ]; then
            printf '%s\n' "$cur_q" | grep -q 'qdisc pfifo_fast ' || "$TC_BIN" qdisc replace dev mbim0 root pfifo_fast 2>/dev/null || true
        else
            case "$cur_q" in
                *"qdisc fq_codel "*"limit 4096p"*"flows 2048"*"quantum 300"*"target 3ms"*) ;;
                *)
                    if ! "$TC_BIN" qdisc replace dev mbim0 root fq_codel limit 4096 flows 2048 target 3ms interval 40ms quantum 300 ecn 2>/dev/null; then
                        "$TC_BIN" qdisc replace dev mbim0 root pfifo_fast 2>/dev/null || true
                        "$TC_BIN" qdisc replace dev mbim0 root fq_codel limit 4096 flows 2048 target 3ms interval 40ms quantum 300 ecn 2>/dev/null || true
                    fi
                    ;;
            esac
        fi
    fi
}

setup_mbim_net() {
    force_restart="${1:-0}"
    info=$(resolve_active_cellular)
    up4=$(printf '%s' "$info" | cut -d'|' -f1)
    up6=$(printf '%s' "$info" | cut -d'|' -f2)
    up_mtu=$(printf '%s' "$info" | cut -d'|' -f3)
    subid=$(printf '%s' "$info" | cut -d'|' -f4)
    slot=$(printf '%s' "$info" | cut -d'|' -f5)
    apn=$(printf '%s' "$info" | cut -d'|' -f6)
    dns1=$(printf '%s' "$info" | cut -d'|' -f7)
    dns2=$(printf '%s' "$info" | cut -d'|' -f8)
    dns6=$(printf '%s' "$info" | cut -d'|' -f9)
    v4only=$(is_v4_only_stealth)
    field=$((slot + 1))

    op=$(getprop gsm.operator.alpha 2>/dev/null | cut -d, -f"$field" | sed 's/^ *//;s/ *$//')
    [ -z "$op" ] && op=$(getprop gsm.operator.alpha 2>/dev/null | cut -d, -f1 | sed 's/^ *//;s/ *$//')
    [ -z "$op" ] && op="5G NR"
    plmn=$(getprop gsm.operator.numeric 2>/dev/null | cut -d, -f"$field" | tr -dc '0-9')
    [ -z "$plmn" ] && plmn=$(getprop gsm.operator.numeric 2>/dev/null | cut -d, -f1 | tr -dc '0-9')
    [ -z "$plmn" ] && plmn="40496"
    bb=$(getprop gsm.version.baseband 2>/dev/null | cut -d, -f"$field" | sed 's/^ *//;s/ *$//')
    [ -z "$bb" ] && bb=$(getprop gsm.version.baseband 2>/dev/null | cut -d, -f1 | sed 's/^ *//;s/ *$//')
    [ -z "$bb" ] && bb="GNM-MBIM-4.0"

    # Hot-reload if gnm_mbimd is already running & mbim0 is up: NEVER kill open Windows session!
    d_pid=$(cat "$MBIM_PID" 2>/dev/null | tr -dc '0-9')
    cur_ip=$("$IP_BIN" -4 addr show dev mbim0 2>/dev/null | awk '/inet /{print $2}' | head -n 1)
    if [ "$force_restart" != "1" ] && [ -n "$d_pid" ] && kill -0 "$d_pid" 2>/dev/null && [ "$cur_ip" = "$MBIM_GW/24" ]; then
        cur_mtu=$(cat /sys/class/net/mbim0/mtu 2>/dev/null | tr -dc '0-9')
        [ "$cur_mtu" != "$up_mtu" ] && "$IP_BIN" link set dev mbim0 mtu "$up_mtu" 2>/dev/null || true
        if [ "$v4only" != "1" ] && [ -n "$up6" ]; then
            "$IP_BIN" -6 addr show dev mbim0 2>/dev/null | grep -q "$MBIM_GW6" || "$IP_BIN" -6 addr add "$MBIM_GW6/64" dev mbim0 2>/dev/null || true
        fi
        primary_up="${up4:-$up6}"
        [ -n "$primary_up" ] && tune_active_cellular_aqm "$primary_up"
        ensure_mbim_rules "$up4" "$up6"
        printf '%s\n' "$primary_up" > "$MBIM_UP_FILE"
        printf '%s|%s|%s|%s|%s|%s|%s|%s\n' "$up4" "$up6" "$up_mtu" "$slot" "$apn" "$plmn" "$dns1" "$dns2" > "$MBIM_SIG_FILE"
        printf '%s|%s|%s|%s|%s|%s|%s\n' "$dns1" "$dns2" "$up_mtu" "$apn" "$slot" "$up4" "$up6" > /data/local/tmp/galaxy_suite_mbim_live.cfg
        kill -USR1 "$d_pid" 2>/dev/null || true
        log_mbim "MBIM hot-reloaded (USR1 pid=$d_pid): mtu=$up_mtu up4=$up4 up6=$up6 slot=$slot sub=$subid op='$op' plmn=$plmn apn=$apn dns=$dns1,$dns2 dns6=$dns6"
        return 0
    fi

    # Clean old rules/addresses first, then bring mbim0 up ONCE with fq_codel + MTU
    cleanup_mbim_net
    "$IP_BIN" link set dev mbim0 mtu "$up_mtu" txqueuelen 3000 2>/dev/null || true
    tune_mbim_link
    "$IP_BIN" link set dev mbim0 up 2>/dev/null || return 1
    "$IP_BIN" addr add "$MBIM_GW/24" dev mbim0 2>/dev/null || true
    if [ "$v4only" != "1" ] && [ -n "$up6" ]; then
        "$IP_BIN" -6 addr add "$MBIM_GW6/64" dev mbim0 2>/dev/null || true
    fi
    sysctl -w net.ipv4.ip_forward=1 >/dev/null 2>&1 || true
    sysctl -w net.ipv6.conf.all.forwarding=1 >/dev/null 2>&1 || true
    echo 0 > /proc/sys/net/ipv4/conf/mbim0/rp_filter 2>/dev/null || true
    echo 64 > /proc/sys/net/ipv6/conf/mbim0/hop_limit 2>/dev/null || true

    if [ -d /sys/class/net/swlan0 ]; then
        "$IPT_BIN" -w 2 -I FORWARD 1 -i mbim0 -o swlan0 -m comment --comment "$TAG" -j ACCEPT 2>/dev/null || true
        "$IPT_BIN" -w 2 -I FORWARD 1 -i swlan0 -o mbim0 -m comment --comment "$TAG" -j ACCEPT 2>/dev/null || true
    fi
    if [ "$(is_raw_mode)" = "1" ]; then
        clear_usb_interference_rules
    else
        # TTL normalization for mbim0; add TCPMSS clamp only if no global/tetherctrl clamp exists
        "$IPT_BIN" -w 2 -t mangle -I PREROUTING 1 -i mbim0 ! -d 224.0.0.0/4 -m comment --comment "$TAG" -j TTL --ttl-set 65 2>/dev/null || true
        if ! "$IPT_BIN" -w 2 -t mangle -S FORWARD 2>/dev/null | grep -Fq 'TCPMSS'; then
            "$IPT_BIN" -w 2 -t mangle -I FORWARD 1 -i mbim0 -p tcp --tcp-flags SYN,RST SYN -m comment --comment "$TAG" -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true
            "$IPT_BIN" -w 2 -t mangle -I FORWARD 1 -o mbim0 -p tcp --tcp-flags SYN,RST SYN -m comment --comment "$TAG" -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true
        fi
    fi
    ensure_mbim_rules "$up4" "$up6"

    if [ -r "$SMS_JAR_SRC" ]; then
        cp -f "$SMS_JAR_SRC" /data/local/tmp/gnm_sms_send_ctl.jar 2>/dev/null || true
        chmod 0644 /data/local/tmp/gnm_sms_send_ctl.jar 2>/dev/null || true
        chcon u:object_r:shell_data_file:s0 /data/local/tmp/gnm_sms_send_ctl.jar 2>/dev/null || true
    fi

    stop_mbimd
    ext_ver=$(get_mbim_ext_ver)
    "$MBIMD_BIN" "$MBIM_CLIENT" "$MBIM_GW" "$dns1" "$dns2" "$op" "$plmn" "$apn" "$bb" "$ext_ver" >> "$LOG_FILE" 2>&1 </dev/null &
    echo "$!" > "$MBIM_PID"
    primary_up="${up4:-$up6}"
    [ -n "$primary_up" ] && tune_active_cellular_aqm "$primary_up"
    printf '%s\n' "$primary_up" > "$MBIM_UP_FILE"
    printf '%s|%s|%s|%s|%s|%s|%s|%s\n' "$up4" "$up6" "$up_mtu" "$slot" "$apn" "$plmn" "$dns1" "$dns2" > "$MBIM_SIG_FILE"
    printf '%s|%s|%s|%s|%s|%s|%s\n' "$dns1" "$dns2" "$up_mtu" "$apn" "$slot" "$up4" "$up6" > /data/local/tmp/galaxy_suite_mbim_live.cfg
    sleep 0.4
    ensure_mbim_rules "$up4" "$up6"
    agg_us=$(get_mbim_agg_us)
    log_mbim "MBIM ready: mbim0=$MBIM_GW/24 mtu=$up_mtu up4=$up4 up6=$up6 v4only=$v4only slot=$slot sub=$subid op='$op' plmn=$plmn apn=$apn dns=$dns1,$dns2 dns6=$dns6 agg_us=$agg_us"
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

    log_mbim "Enabling USB CDC-MBIM (dual-SIM/dual-stack optimized)"
    # Claim sticky preferred mode AND move sys.usb.config off rndis,adb BEFORE touching UDC/f1 so init (PID 549) never races!
    printf 'MBIM\n' > "$PREF_PROTO_FILE"
    printf '1\n' > "$MBIM_FLAG"
    rm -f "$NCM_FLAG"
    setprop sys.usb.config gnm_mbim 2>/dev/null || true
    sleep 0.2
    untether_other_usb
    stop_mbimd
    mkdir -p "$MBIM_FUNC" 2>/dev/null || { echo "ERROR|Failed to create $MBIM_FUNC."; exit 5; }

    [ -d /sys/class/net/mbim0 ] && "$IP_BIN" link set dev mbim0 down 2>/dev/null || true
    echo "none" > "$GADGET/UDC" 2>/dev/null || echo "" > "$GADGET/UDC" 2>/dev/null || true
    w=0
    while [ "$w" -lt 12 ]; do
        [ -z "$(cat "$GADGET/UDC" 2>/dev/null | tr -d '\r\n ')" ] && break
        echo "" > "$GADGET/UDC" 2>/dev/null || true
        sleep 0.2
        w=$((w + 1))
    done
    # Remove ALL f[0-9]* links so configfs insertion order is ALWAYS deterministic:
    # f1 -> mbim.gs0 (MI_00/MI_01), f2 -> ffs.adb (MI_02). Keeping an old f2 puts
    # ffs.adb ahead of mbim.gs0 in cfg->func_list and swaps Windows MI_00/MI_02!
    for f in "$CFG"/f[0-9]*; do
        [ -L "$f" ] || [ -e "$f" ] || continue
        rm "$f" 2>/dev/null || true
    done

    # Re-assert MBIM descriptors right before linking f1
    setprop sys.usb.config gnm_mbim 2>/dev/null || true
    [ -w "$GADGET/os_desc/use" ] && echo 0 > "$GADGET/os_desc/use" 2>/dev/null || true
    echo "$MBIM_VID" > "$GADGET/idVendor" 2>/dev/null || true
    echo "$MBIM_PID_USB" > "$GADGET/idProduct" 2>/dev/null || true
    echo 0xEF > "$GADGET/bDeviceClass" 2>/dev/null || true
    echo 0x02 > "$GADGET/bDeviceSubClass" 2>/dev/null || true
    echo 0x01 > "$GADGET/bDeviceProtocol" 2>/dev/null || true
    echo "mbim_adb" > "$CFG/strings/0x409/configuration" 2>/dev/null || true

    ext_ver=$(get_mbim_ext_ver)
    agg_us=$(get_mbim_agg_us)
    max_ntb=$(get_mbim_max_ntb)
    want_fp=$(get_mbim_fastpath)
    [ -w "$MBIM_FUNC/ext_version" ] && echo "$ext_ver" > "$MBIM_FUNC/ext_version" 2>/dev/null || true
    [ -w "$MBIM_FUNC/agg_us" ] && echo "$agg_us" > "$MBIM_FUNC/agg_us" 2>/dev/null || true
    [ -w "$MBIM_FUNC/max_ntb_size" ] && echo "$max_ntb" > "$MBIM_FUNC/max_ntb_size" 2>/dev/null || true
    [ -w "$MBIM_FUNC/fastpath" ] && echo "$want_fp" > "$MBIM_FUNC/fastpath" 2>/dev/null || true

    ln_ok=0
    lw=0
    while [ "$lw" -lt 8 ]; do
        if ln -s "$MBIM_FUNC" "$CFG/f1" 2>/dev/null; then
            ln_ok=1; break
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

    # Wait briefly for ffs.adb readiness so adbd never unbinds the composite right after bind
    fw=0
    while [ "$fw" -lt 6 ]; do
        [ "$(getprop sys.usb.ffs.ready 2>/dev/null)" = "1" ] && break
        sleep 0.15
        fw=$((fw + 1))
    done

    # Retry UDC bind to avoid transient musb-hdrc teardown races
    bind_ok=0
    bw=0
    while [ "$bw" -lt 3 ]; do
        if echo "$UDC_NAME" > "$GADGET/UDC" 2>/dev/null; then
            bind_ok=1; break
        fi
        sleep 0.35
        bw=$((bw + 1))
    done
    if [ "$bind_ok" -eq 0 ]; then
        log_mbim "ERROR: failed binding UDC $UDC_NAME"
        [ "$keep_on_fail" = "1" ] || rm -f "$MBIM_FLAG"
        exit 7
    fi
    # Re-assert MBIM VID/PID/config_str after UDC bind in case ffs.adb toggled during setup
    echo "$MBIM_VID" > "$GADGET/idVendor" 2>/dev/null || true
    echo "$MBIM_PID_USB" > "$GADGET/idProduct" 2>/dev/null || true
    echo "mbim_adb" > "$CFG/strings/0x409/configuration" 2>/dev/null || true

    i=0
    while [ "$i" -lt 16 ]; do
        [ -d /sys/class/net/mbim0 ] && [ -c /dev/mbim_ctrl ] && break
        # If adbd's ffs open triggered a composite_unbind right after bind, re-trigger UDC bind once
        if [ "$i" -eq 4 ] || [ "$i" -eq 9 ]; then
            echo "$UDC_NAME" > "$GADGET/UDC" 2>/dev/null || true
        fi
        sleep 0.3
        i=$((i + 1))
    done
    if [ ! -d /sys/class/net/mbim0 ] || [ ! -c /dev/mbim_ctrl ]; then
        log_mbim "ERROR: mbim0 or /dev/mbim_ctrl missing after bind"
        [ "$keep_on_fail" = "1" ] || cmd_disable >/dev/null 2>&1 || true
        exit 8
    fi

    setup_mbim_net 1 || {
        log_mbim "ERROR: setup_mbim_net failed"
        [ "$keep_on_fail" = "1" ] || cmd_disable >/dev/null 2>&1 || true
        exit 9
    }
    echo "OK|CDC-MBIM active on mbim0 ($MBIM_GW/24 → $MBIM_CLIENT) · ext=$ext_ver · agg_us=$agg_us · fq_codel 3ms/40ms/q300/4096 ecn · ADB=$(has_adb_link && echo 1 || echo 0)"
}

cmd_reconcile() {
    pref=$(cat "$PREF_PROTO_FILE" 2>/dev/null | tr -d ' \r\n')
    [ "$pref" = "MBIM" ] || [ "$(cat "$MBIM_FLAG" 2>/dev/null)" = "1" ] || return 0
    [ "$pref" = "NCM" ] && return 0
    [ "$pref" = "RNDIS" ] && return 0
    [ "$(getprop sys.boot_completed 2>/dev/null)" = "1" ] || return 0
    if [ -e /data/local/tmp/galaxy_net_master_usb_boot_media.state ] || [ -e /data/adb/galaxy_net_master_usb_dac.state ]; then
        return 0
    fi
    if [ -f "$LOCK_FILE" ]; then
        lpid=$(cat "$LOCK_FILE" 2>/dev/null | tr -dc '0-9')
        [ -n "$lpid" ] && kill -0 "$lpid" 2>/dev/null && return 0
    fi
    f1=$(get_active_f1)
    cur_udc=$(cat "$GADGET/UDC" 2>/dev/null | tr -d '\r\n ')
    if [ "$f1" != "mbim.gs0" ] || [ -z "$cur_udc" ] || [ ! -c /dev/mbim_ctrl ]; then
        # Sticky redirect when Media->Tethering triggers RNDIS (or empty/unbound UDC with auto_usb_tether=1);
        # never yank user out of intentional MTP/PTP/charging media mode!
        case "$f1" in
            rndis*)
                log_mbim "Redirecting Android RNDIS ($f1) -> sticky CDC-MBIM"
                cmd_enable 1 >/dev/null 2>&1 || true
                ;;
            mbim.gs0|""|"none")
                if [ "$(cat "$STATE_DIR/auto_usb_tether" 2>/dev/null)" = "1" ] || [ "$f1" = "mbim.gs0" ]; then
                    log_mbim "Re-binding MBIM (f1=$f1 udc='$cur_udc' ctrl=$([ -c /dev/mbim_ctrl ] && echo 1 || echo 0))"
                    cmd_enable 1 >/dev/null 2>&1 || true
                fi
                ;;
        esac
        return 0
    fi
    # Fast path (zero dumpsys forks!) when mbim0 IP + gnm_mbimd are healthy & checked within 30s
    cur_ip=$("$IP_BIN" -4 addr show dev mbim0 2>/dev/null | awk '/inet /{print $2}' | head -n 1)
    d_pid=$(cat "$MBIM_PID" 2>/dev/null | tr -dc '0-9')
    d_alive=0; [ -n "$d_pid" ] && kill -0 "$d_pid" 2>/dev/null && d_alive=1
    now_s=$(date +%s 2>/dev/null || echo 0)
    last_s=$(cat "$MBIM_RECON_TS_FILE" 2>/dev/null | tr -dc '0-9')
    [ -z "$last_s" ] && last_s=0
    if [ "$cur_ip" = "$MBIM_GW/24" ] && [ "$d_alive" -eq 1 ] && [ $((now_s - last_s)) -lt 30 ]; then
        return 0
    fi
    printf '%s\n' "$now_s" > "$MBIM_RECON_TS_FILE" 2>/dev/null || true

    info=$(resolve_active_cellular)
    up4=$(printf '%s' "$info" | cut -d'|' -f1)
    up6=$(printf '%s' "$info" | cut -d'|' -f2)
    up_mtu=$(printf '%s' "$info" | cut -d'|' -f3)
    slot=$(printf '%s' "$info" | cut -d'|' -f5)
    apn=$(printf '%s' "$info" | cut -d'|' -f6)
    dns1=$(printf '%s' "$info" | cut -d'|' -f7)
    dns2=$(printf '%s' "$info" | cut -d'|' -f8)
    field=$((slot + 1))
    plmn=$(getprop gsm.operator.numeric 2>/dev/null | cut -d, -f"$field" | tr -dc '0-9')
    [ -z "$plmn" ] && plmn=$(getprop gsm.operator.numeric 2>/dev/null | cut -d, -f1 | tr -dc '0-9')
    new_sig="$up4|$up6|$up_mtu|$slot|$apn|$plmn|$dns1|$dns2"
    old_sig=$(cat "$MBIM_SIG_FILE" 2>/dev/null)
    if [ "$cur_ip" != "$MBIM_GW/24" ] || [ "$new_sig" != "$old_sig" ] || [ "$d_alive" -eq 0 ]; then
        log_mbim "Reconciling MBIM (ip=$cur_ip sig='$old_sig'->'$new_sig' daemon=$d_alive)"
        setup_mbim_net 0 >/dev/null 2>&1 || true
    else
        [ -n "$up4" ] && tune_active_cellular_aqm "$up4" || { [ -n "$up6" ] && tune_active_cellular_aqm "$up6"; }
        ensure_mbim_rules "$up4" "$up6"
    fi
}

cmd_stop_keep_pref() {
    # Toggle tether OFF to MTP while keeping sticky usb_preferred_protocol=MBIM
    stop_mbimd
    cleanup_mbim_net
    svc usb setFunctions mtp 2>/dev/null || setprop sys.usb.config mtp,adb 2>/dev/null || true
    echo "OK|MBIM stopped (MTP active). Next tether toggle will return to CDC-MBIM."
}

cmd_cleanup() {
    stop_mbimd
    cleanup_mbim_net
    rm -f "$MBIM_FLAG"
    sync
}

restore_stock_rndis() {
    echo "none" > "$GADGET/UDC" 2>/dev/null || echo "" > "$GADGET/UDC" 2>/dev/null || true
    sleep 0.4
    rm -f "$CFG"/f[0-9]* 2>/dev/null || true
    echo "$STOCK_VID" > "$GADGET/idVendor" 2>/dev/null || true
    echo "$STOCK_PID" > "$GADGET/idProduct" 2>/dev/null || true
    echo 0x00 > "$GADGET/bDeviceClass" 2>/dev/null || true
    echo 0x00 > "$GADGET/bDeviceSubClass" 2>/dev/null || true
    echo 0x00 > "$GADGET/bDeviceProtocol" 2>/dev/null || true
    [ -w "$GADGET/os_desc/use" ] && echo 1 > "$GADGET/os_desc/use" 2>/dev/null || true
    echo "rndis_adb" > "$CFG/strings/0x409/configuration" 2>/dev/null || true
    svc usb setFunctions rndis 2>/dev/null || true
    sleep 0.8
    setprop sys.usb.config rndis,adb 2>/dev/null || true
    if [ ! -d /sys/class/net/rndis0 ] && [ -d "$RNDIS_FUNC" ] && [ -d "$ADB_FUNC" ]; then
        rm -f "$CFG"/f[0-9]* 2>/dev/null || true
        ln -s "$RNDIS_FUNC" "$CFG/f1" 2>/dev/null || true
        ln -s "$ADB_FUNC" "$CFG/f2" 2>/dev/null || true
        echo "$UDC_NAME" > "$GADGET/UDC" 2>/dev/null || true
    fi
}

cmd_disable() {
    log_mbim "Disabling USB CDC-MBIM"
    cmd_cleanup
    if [ "$(cat "$NCM_FLAG" 2>/dev/null)" = "1" ] && [ -x "$NCM_CTL" ]; then
        sh "$NCM_CTL" enable >/dev/null 2>&1 || true
        echo "OK|MBIM stopped; restored CDC-NCM."
        return 0
    fi
    restore_stock_rndis
    echo "OK|MBIM stopped; restored stock RNDIS+ADB."
}

cmd_status() {
    emit() { printf '%s=%s\n' "$1" "$2"; }
    f1=$(get_active_f1)
    mbim_comp=0
    zcat /proc/config.gz 2>/dev/null | grep -qx 'CONFIG_USB_F_MBIM=y' && mbim_comp=1
    d_pid=$(cat "$MBIM_PID" 2>/dev/null | tr -dc '0-9')
    d_on=0; [ -n "$d_pid" ] && kill -0 "$d_pid" 2>/dev/null && d_on=1
    info=$(resolve_active_cellular)
    emit mbim_compiled "$mbim_comp"
    emit mode "$( [ "$f1" = "mbim.gs0" ] && echo MBIM || echo OTHER )"
    emit f1 "$f1"
    emit vid_pid "$(cat "$GADGET/idVendor" 2>/dev/null):$(cat "$GADGET/idProduct" 2>/dev/null)"
    emit config_str "$(cat "$CFG/strings/0x409/configuration" 2>/dev/null)"
    emit ext_version "$(cat "$MBIM_FUNC/ext_version" 2>/dev/null)"
    emit agg_us "$(cat "$MBIM_FUNC/agg_us" 2>/dev/null)"
    emit max_ntb_size "$(cat "$MBIM_FUNC/max_ntb_size" 2>/dev/null)"
    [ -r "$MBIM_FUNC/stats" ] && sed 's/^/mbim_/' "$MBIM_FUNC/stats" 2>/dev/null || true
    emit dev_ctrl "$( [ -c /dev/mbim_ctrl ] && echo 1 || echo 0 )"
    emit mbim0 "$( [ -d /sys/class/net/mbim0 ] && echo 1 || echo 0 )"
    emit mbim0_ip "$("$IP_BIN" -4 addr show dev mbim0 2>/dev/null | awk '/inet /{print $2}' | head -n 1)"
    emit mbim0_mtu "$(cat /sys/class/net/mbim0/mtu 2>/dev/null)"
    emit daemon_on "$d_on"
    emit upstream "$(printf '%s' "$info" | cut -d'|' -f1)"
    emit upstream6 "$(printf '%s' "$info" | cut -d'|' -f2)"
    emit apn "$(printf '%s' "$info" | cut -d'|' -f6)"
    emit sim_slot "$(printf '%s' "$info" | cut -d'|' -f5)"
    emit adb_on "$(has_adb_link && echo 1 || echo 0)"
    emit persist "$( [ "$(cat "$MBIM_FLAG" 2>/dev/null)" = "1" ] && echo 1 || echo 0 )"
}

case "${1:-status}" in
    enable) shift; cmd_enable "$@" ;;
    disable) printf 'RNDIS\n' > "$PREF_PROTO_FILE"; cmd_disable ;;
    stop) cmd_stop_keep_pref ;;
    cleanup) cmd_cleanup ;;
    reconcile) cmd_reconcile ;;
    set-ext-ver) shift; cmd_set_ext_ver "$@" ;;
    set-agg-us) shift; cmd_set_agg_us "$@" ;;
    set-max-ntb) shift; cmd_set_max_ntb "$@" ;;
    set-raw-mode) shift; cmd_set_raw_mode "$@" ;;
    set-fastpath) shift; cmd_set_fastpath "$@" ;;
    switch-sim) shift; cmd_switch_sim "$@" ;;
    reset-sms-sync) cmd_reset_sms_sync ;;
    status) cmd_status ;;
    *) echo "Usage: $0 {status|enable|disable|stop|cleanup|reconcile|set-ext-ver|set-agg-us|set-max-ntb|set-raw-mode|set-fastpath|switch-sim|reset-sms-sync}"; exit 1 ;;
esac
