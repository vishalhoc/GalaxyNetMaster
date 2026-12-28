#!/system/bin/sh

MODDIR=${0%/system/bin/gnm_bridge_ctl.sh}
export PATH="/system/bin:/system/xbin:$PATH"
# Override BusyBox ash standalone ip/iptables applets with full Android binaries
if [ -x /system/bin/ip ]; then ip() { /system/bin/ip "$@"; }; fi
if [ -x /system/bin/iptables ]; then iptables() { /system/bin/iptables "$@"; }; fi
if [ -x /system/bin/ip6tables ]; then ip6tables() { /system/bin/ip6tables "$@"; }; fi
STATE_DIR=/data/adb/galaxy_suite_companion
OWNER_FILE=$STATE_DIR/bridge_owner
ACTIVE_FILE=$STATE_DIR/bridge_active
REQUEST_FILE=$STATE_DIR/bridge_request
STATUS_FILE=$STATE_DIR/bridge_status
LOCK_DIR=$STATE_DIR/bridge_lock
LOG=/data/local/tmp/galaxy_suite_companion.log
HELPER_SOURCE=$MODDIR/system/bin/tethering_iface_ctl.jar
HELPER_HASH=$(sha256sum "$HELPER_SOURCE" 2>/dev/null | awk '{print $1}')
HELPER=/data/local/tmp/gnm_tether_iface_${HELPER_HASH}.jar
TETHERING_CP=/apex/com.android.tethering/javalib/framework-tethering.jar:/apex/com.android.tethering/javalib/framework-connectivity.jar
HOSTAPD_BRIDGE_HASH=d4c142cae6885e654dd4d663aab0e6246a7254928c450a472718d1befbbb5d35

mkdir -p "$STATE_DIR"

write_status() {
    status_state=$1
    status_bridge=$2
    status_message=$3
    printf 'state=%s\nbridge=%s\nmessage=%s\nupdated=%s\n' \
        "$status_state" "$status_bridge" "$status_message" "$(date +%s)" > "$STATUS_FILE.tmp" || return 1
    mv "$STATUS_FILE.tmp" "$STATUS_FILE"
}

log_message() {
    printf '[%s] bridge: %s\n' "$(date)" "$1" >> "$LOG"
}

verify_hostapd_bridge_patch() {
    [ -x /vendor/bin/hw/hostapd ] || return 1
    [ "$(sha256sum /vendor/bin/hw/hostapd 2>/dev/null | awk '{print $1}')" = "$HOSTAPD_BRIDGE_HASH" ] || return 1
    [ -n "$(pidof hostapd 2>/dev/null)" ]
}

is_tethered() {
    dumpsys tethering 2>/dev/null | grep -Fq "$1 - TetheredState"
}

is_available() {
    dumpsys tethering 2>/dev/null | grep -Fq "$1 - AvailableState"
}

wait_tethered() {
    wait_iface=$1
    wait_limit=${2:-25}
    wait_count=0
    while [ "$wait_count" -lt "$wait_limit" ]; do
        is_tethered "$wait_iface" && return 0
        sleep 1
        wait_count=$((wait_count + 1))
    done
    return 1
}

wait_not_tethered() {
    wait_iface=$1
    wait_limit=${2:-25}
    wait_count=0
    while [ "$wait_count" -lt "$wait_limit" ]; do
        is_tethered "$wait_iface" || return 0
        sleep 1
        wait_count=$((wait_count + 1))
    done
    return 1
}

wait_available() {
    wait_iface=$1
    wait_limit=${2:-15}
    wait_count=0
    while [ "$wait_count" -lt "$wait_limit" ]; do
        is_available "$wait_iface" && return 0
        sleep 1
        wait_count=$((wait_count + 1))
    done
    return 1
}

wait_not_available() {
    wait_iface=$1
    wait_limit=${2:-8}
    wait_count=0
    while [ "$wait_count" -lt "$wait_limit" ]; do
        is_available "$wait_iface" || return 0
        sleep 1
        wait_count=$((wait_count + 1))
    done
    return 1
}

tether_action() {
    tether_action_name=$1
    tether_action_iface=$2
    case "$tether_action_name" in
        tether|untether|virtual-start|virtual-stop) ;;
        *) return 1 ;;
    esac
    [ -f "$HELPER_SOURCE" ] && [ -n "$HELPER_HASH" ] || return 1
    helper_runtime_hash=$(sha256sum "$HELPER" 2>/dev/null | awk '{print $1}')
    if [ "$helper_runtime_hash" != "$HELPER_HASH" ]; then
        helper_temp="$HELPER.tmp.$$"
        cp "$HELPER_SOURCE" "$helper_temp" 2>/dev/null || return 1
        chown 0:0 "$helper_temp" 2>/dev/null || true
        chmod 0644 "$helper_temp" 2>/dev/null || return 1
        chcon u:object_r:shell_data_file:s0 "$helper_temp" 2>/dev/null || true
        mv "$helper_temp" "$HELPER" 2>/dev/null || return 1
        touch "$STATE_DIR/owns_tether_helper_$HELPER_HASH"
    fi
    case "$tether_action_iface" in
        swlan[0-9]|rndis[0-9]|eth[0-9]) ;;
        *) return 1 ;;
    esac
    tether_output=$(su 1000 -c "CLASSPATH=$TETHERING_CP:$HELPER app_process /system/bin TetheringInterfaceControl $tether_action_name $tether_action_iface" 2>&1)
    printf '%s\n' "$tether_output" >> "$LOG"
    printf '%s\n' "$tether_output" | grep -Fq "RESULT|$tether_action_name|$tether_action_iface|0"
}

port_master() {
    port_master_path=$(readlink "/sys/class/net/$1/master" 2>/dev/null)
    printf '%s' "${port_master_path##*/}"
}

is_admin_up() {
    ip -o link show dev "$1" 2>/dev/null | grep -qE '<[^>]*UP([,>])'
}

port_has_global_address() {
    ip -4 -o addr show dev "$1" scope global 2>/dev/null | grep -q . && return 0
    ip -6 -o addr show dev "$1" scope global 2>/dev/null | grep -q . && return 0
    return 1
}

wait_no_global_address() {
    address_iface=$1
    address_limit=${2:-8}
    address_count=0
    while [ "$address_count" -lt "$address_limit" ]; do
        port_has_global_address "$address_iface" || return 0
        sleep 1
        address_count=$((address_count + 1))
    done
    return 1
}

read_owner() {
    [ -r "$OWNER_FILE" ] || return 1
    IFS='|' read -r OWNER_BRIDGE OWNER_WIFI_TETHERED OWNER_RNDIS_TETHERED OWNER_RELAY_WAS_ACTIVE OWNER_TETHER_MODE < "$OWNER_FILE"
    [ -n "$OWNER_TETHER_MODE" ] || OWNER_TETHER_MODE=native
    case "$OWNER_BRIDGE" in swlan[2-9]) ;; *) return 1 ;; esac
    case "$OWNER_WIFI_TETHERED:$OWNER_RNDIS_TETHERED:$OWNER_RELAY_WAS_ACTIVE" in
        [01]:[01]:[01]) ;;
        *) return 1 ;;
    esac
    case "$OWNER_TETHER_MODE" in native|virtual) ;; *) return 1 ;; esac
    return 0
}

choose_bridge_name() {
    for candidate in swlan2 swlan3 swlan4 swlan5 swlan6 swlan7 swlan8 swlan9; do
        if [ ! -e "/sys/class/net/$candidate" ]; then
            SELECTED_BRIDGE=$candidate
            return 0
        fi
    done
    return 1
}

probe_virtual_tethering() {
    probe_bridge=$1
    printf '%s|1|1|0|virtual\n' "$probe_bridge" > "$OWNER_FILE.tmp" || return 2
    mv "$OWNER_FILE.tmp" "$OWNER_FILE" || return 2
    write_status preparing "$probe_bridge" "Testing Android global-scope virtual tethering on an empty temporary bridge."
    ip link add name "$probe_bridge" type bridge 2>/dev/null || {
        cleanup_owned_bridge || return 2
        return 1
    }
    ip link set dev "$probe_bridge" up 2>/dev/null || {
        cleanup_owned_bridge || return 2
        return 1
    }
    if ! tether_action virtual-start "$probe_bridge"; then
        cleanup_owned_bridge || return 2
        return 1
    fi
    if ! wait_tethered "$probe_bridge" 20; then
        log_message "global-scope virtual tether request returned success but $probe_bridge never reached TetheredState"
        cleanup_owned_bridge || return 2
        return 1
    fi
    if ! ip -4 -o addr show dev "$probe_bridge" scope global 2>/dev/null | grep -q .; then
        log_message "global-scope virtual tethering did not assign an IPv4 gateway to the empty bridge"
        cleanup_owned_bridge || return 2
        return 1
    fi
    cleanup_owned_bridge || return 2
    log_message "global-scope virtual tethering passed the empty-bridge preflight without touching native clients"
    return 0
}

restore_saved_softap() {
    softap_config=/data/misc/apexdata/com.android.wifi/WifiConfigStoreSoftAp.xml
    [ -r "$softap_config" ] || {
        log_message "saved SoftAP configuration is unavailable; refusing an insecure fallback"
        return 1
    }
    saved_ssid=$(sed -n 's#.*<string name="WifiSsid">\(.*\)</string>.*#\1#p' "$softap_config" 2>/dev/null | head -n 1)
    saved_ssid=$(printf '%s' "$saved_ssid" | sed -e 's/^&quot;//' -e 's/&quot;$//' -e 's/&amp;/\&/g' -e 's/&lt;/</g' -e 's/&gt;/>/g' -e "s/&apos;/'/g")
    saved_ssid_hex=$(printf '%s' "$saved_ssid" | od -An -tx1 2>/dev/null | tr -d ' \n')
    saved_passphrase=$(sed -n 's#.*<string name="Passphrase">\(.*\)</string>.*#\1#p' "$softap_config" 2>/dev/null | head -n 1)
    saved_passphrase=$(printf '%s' "$saved_passphrase" | sed -e 's/&amp;/\&/g' -e 's/&lt;/</g' -e 's/&gt;/>/g' -e "s/&apos;/'/g" -e 's/&quot;/"/g')
    saved_security_value=$(sed -n 's#.*<int name="SecurityType" value="\([0-9][0-9]*\)".*#\1#p' "$softap_config" 2>/dev/null | head -n 1)
    saved_band_value=$(sed -n 's#.*<int name="Band" value="\([0-9][0-9]*\)".*#\1#p' "$softap_config" 2>/dev/null | head -n 1)
    [ -n "$saved_ssid_hex" ] && [ "$(printf '%s' "$saved_ssid" | wc -c | tr -d ' ')" -le 32 ] || {
        log_message "saved SoftAP SSID could not be read safely"
        return 1
    }
    case "$saved_security_value" in
        0) saved_security=open ;;
        2) saved_security=wpa3 ;;
        3) saved_security=wpa3_transition ;;
        *) saved_security=wpa2 ;;
    esac
    case "$saved_band_value" in
        1) saved_band_flag=-b\ 2 ;;
        *) saved_band_flag=-b\ 5 ;;
    esac
    saved_ax_flag=-x
    grep -Fq '<boolean name="80211axEnabled" value="false" />' "$softap_config" && saved_ax_flag=
    if [ "$saved_security" != "open" ]; then
        pass_length=${#saved_passphrase}
        case "$pass_length" in
            8|9|1[0-9]|2[0-9]|3[0-9]|4[0-9]|5[0-9]|6[0-3]) ;;
            64) printf '%s' "$saved_passphrase" | grep -Eq '^[0-9A-Fa-f]{64}$' || return 1 ;;
            *) log_message "saved secure SoftAP password is invalid; refusing to start an insecure fallback"; return 1 ;;
        esac
    fi
    cmd wifi stop-softap >/dev/null 2>&1 || true
    sleep 3
    if [ "$saved_security" = "open" ]; then
        cmd wifi start-softap "$saved_ssid_hex" "$saved_security" "" $saved_band_flag $saved_ax_flag >/dev/null 2>&1 || return 1
    else
        cmd wifi start-softap "$saved_ssid_hex" "$saved_security" "$saved_passphrase" $saved_band_flag $saved_ax_flag >/dev/null 2>&1 || return 1
    fi
    wait_tethered swlan0 35 || {
        log_message "Android did not restore native Wi-Fi tethering from the saved SoftAP profile"
        return 1
    }
    return 0
}

restore_native_tethering() {
    restore_iface=$1
    restore_expected=$2
    [ "$restore_expected" = "1" ] || return 0
    if [ "$restore_iface" = "swlan0" ]; then
        is_tethered swlan0 && return 0
        if [ -d /sys/class/net/swlan0 ] && wait_available swlan0 12 && \
           tether_action tether swlan0 && wait_tethered swlan0 25; then
            return 0
        fi
        log_message "native tether API did not restore swlan0; restarting the saved SoftAP profile"
        restore_saved_softap || return 1
        return 0
    fi
    [ -d "/sys/class/net/$restore_iface" ] || return 0
    is_tethered "$restore_iface" && return 0
    wait_available "$restore_iface" 12 || {
        log_message "$restore_iface did not return to Android AvailableState"
        return 1
    }
    tether_action tether "$restore_iface" || {
        log_message "Android rejected native tether restore for $restore_iface"
        return 1
    }
    wait_tethered "$restore_iface" 25 || {
        log_message "Android did not restore native tethering on $restore_iface"
        return 1
    }
    return 0
}

cleanup_owned_bridge() {
    read_owner || {
        write_status error "" "Bridge ownership record is missing or invalid; refusing to modify interfaces."
        return 1
    }
    cleanup_bridge=$OWNER_BRIDGE
    write_status restoring "$cleanup_bridge" "Stopping the owned bridge tethering session and restoring native downstreams."

    if [ -d "/sys/class/net/$cleanup_bridge" ]; then
        [ -d "/sys/class/net/$cleanup_bridge/bridge" ] || {
            write_status error "$cleanup_bridge" "Owned bridge name exists but is not a Linux bridge; refusing cleanup."
            return 1
        }
        if [ "$OWNER_TETHER_MODE" = "virtual" ]; then
            tether_action virtual-stop "$cleanup_bridge" || {
                write_status error "$cleanup_bridge" "Android could not stop the owned virtual tether session; ports were left attached."
                return 1
            }
            wait_not_tethered "$cleanup_bridge" 25 || {
                write_status error "$cleanup_bridge" "Android still reports the virtual bridge as tethered; ports were left attached."
                return 1
            }
        elif is_tethered "$cleanup_bridge"; then
            tether_action untether "$cleanup_bridge" || {
                write_status error "$cleanup_bridge" "Android could not stop tethering on the bridge; ports were left attached."
                return 1
            }
            wait_not_tethered "$cleanup_bridge" 25 || {
                write_status error "$cleanup_bridge" "Android still reports the bridge as tethered; ports were left attached."
                return 1
            }
        fi

        for member_path in /sys/class/net/*; do
            [ -e "$member_path/master" ] || continue
            member_master=$(readlink "$member_path/master" 2>/dev/null)
            [ "${member_master##*/}" = "$cleanup_bridge" ] || continue
            member_name=${member_path##*/}
            case "$member_name" in
                swlan0|rndis0) ;;
                *)
                    write_status error "$cleanup_bridge" "Unexpected bridge member $member_name detected; refusing to delete the bridge."
                    return 1
                    ;;
            esac
        done

        ip link set dev "$cleanup_bridge" down 2>/dev/null || {
            write_status error "$cleanup_bridge" "Could not bring the owned bridge down; cleanup is pending."
            return 1
        }
        for cleanup_port in swlan0 rndis0; do
            if [ "$(port_master "$cleanup_port")" = "$cleanup_bridge" ]; then
                ip link set dev "$cleanup_port" nomaster 2>/dev/null || {
                    write_status error "$cleanup_bridge" "Could not detach $cleanup_port; cleanup is pending."
                    return 1
                }
            fi
        done
        ip link del dev "$cleanup_bridge" 2>/dev/null || {
            write_status error "$cleanup_bridge" "Could not delete the owned bridge; cleanup is pending."
            return 1
        }
    fi

    for cleanup_port in swlan0 rndis0; do
        [ -d "/sys/class/net/$cleanup_port" ] || continue
        if [ "$cleanup_port" = "rndis0" ]; then
            ip link set dev rndis0 up 2>/dev/null || log_message "Could not set rndis0 administratively up during restore"
        fi
    done

    rm -f "$ACTIVE_FILE"
    restore_failed=0
    restore_native_tethering swlan0 "$OWNER_WIFI_TETHERED" || restore_failed=1
    restore_native_tethering rndis0 "$OWNER_RNDIS_TETHERED" || restore_failed=1
    if [ "$restore_failed" -ne 0 ]; then
        write_status restoring "$cleanup_bridge" "Bridge removed; retrying native tether restoration."
        return 1
    fi

    rm -f "$OWNER_FILE"
    write_status disabled "" "Android native per-interface tethering is restored."
    log_message "owned bridge $cleanup_bridge removed; native tether state restored"
    return 0
}

fail_enable() {
    failure_message=$1
    log_message "$failure_message"
    if [ -f "$OWNER_FILE" ]; then
        cleanup_owned_bridge || return 1
    fi
    write_status error "" "$failure_message"
    return 1
}

enable_bridge() {
    [ "$(getprop ro.product.model 2>/dev/null)" = "SM-M326B" ] || {
        write_status error "" "Bridged LAN is restricted to SM-M326B."
        return 1
    }
    case "$(getprop ro.product.device 2>/dev/null)" in a32x|a32xins) ;; *)
        write_status error "" "Unsupported device codename; no network changes were made."
        return 1
        ;;
    esac
    [ "$(cat "$STATE_DIR/bridge_auth_compatible" 2>/dev/null)" = "1" ] || {
        write_status blocked "" "Bridged LAN is locked: the live SoftAP bridge test caused hotspot authentication failures. Keep native tethering active until a driver/framework fix passes client authentication tests."
        log_message "refused bridge enable because SoftAP authentication compatibility has not been verified"
        return 1
    }
    verify_hostapd_bridge_patch || {
        write_status blocked "" "Bridged LAN requires the verified M326B hostapd bridge-lookup overlay to be active and running."
        log_message "refused bridge enable because the expected patched hostapd hash or running service was not found"
        return 1
    }
    [ -r /data/misc/apexdata/com.android.wifi/WifiConfigStoreSoftAp.xml ] || {
        write_status error "" "The saved Android SoftAP profile is unavailable; bridged mode needs it to safely reinitialize hostapd."
        return 1
    }
    command -v ip >/dev/null 2>&1 || {
        write_status error "" "The Android ip utility is unavailable."
        return 1
    }
    [ -d /sys/class/net/swlan0 ] && [ -d /sys/class/net/rndis0 ] || {
        write_status error "" "Both swlan0 and rndis0 must be present for the Stage 1 bridge."
        return 1
    }
    [ -d /sys/module/bridge ] || grep -q '^bridge ' /proc/modules 2>/dev/null || {
        write_status error "" "The running kernel bridge core is unavailable."
        return 1
    }
    [ ! -f "$OWNER_FILE" ] || {
        write_status error "" "An owned bridge transition is still pending; disable or restore it first."
        return 1
    }
    if is_tethered eth0; then
        write_status error "" "Disable Ethernet tethering before Stage 1; eth0 is intentionally not included yet."
        return 1
    fi
    is_tethered swlan0 && is_tethered rndis0 || {
        write_status error "" "Start both Wi-Fi hotspot tethering and USB RNDIS tethering first."
        return 1
    }
    other_tethered=$(dumpsys tethering 2>/dev/null | sed -n 's/^[[:space:]]*\([^[:space:]]*\) - TetheredState.*/\1/p' | grep -v -E '^(swlan0|rndis0)$' || true)
    [ -z "$other_tethered" ] || {
        write_status error "" "Another tethered downstream is active ($other_tethered); Android has one virtual-tethering slot, so no bridge changes were made."
        return 1
    }
    for check_port in swlan0 rndis0; do
        is_admin_up "$check_port" || {
            write_status error "" "$check_port is not administratively up; refusing to stop or force-start the port."
            return 1
        }
        [ -z "$(port_master "$check_port")" ] || {
            write_status error "" "$check_port already belongs to another bridge."
            return 1
        }
    done
    choose_bridge_name || {
        write_status error "" "No free Android-recognized swlan2 through swlan9 bridge name is available."
        return 1
    }
    bridge_name=$SELECTED_BRIDGE
    probe_virtual_tethering "$bridge_name"
    probe_result=$?
    case "$probe_result" in
        0) ;;
        1)
            write_status error "" "Android global-scope virtual tethering could not provision an empty temporary bridge; Wi-Fi and USB tethering were left untouched."
            log_message "safe preflight rejected bridged LAN because virtual tethering could not provision $bridge_name"
            return 1
            ;;
        *)
            write_status error "$bridge_name" "Virtual-tethering preflight cleanup is pending; native sessions were left untouched. Switch bridged LAN off to retry cleanup."
            log_message "safe virtual-tethering preflight cleanup failed for $bridge_name; refusing to stop native tethering"
            return 1
            ;;
    esac
    choose_bridge_name || {
        write_status error "" "No free Android-recognized bridge name remained after preflight cleanup."
        return 1
    }
    bridge_name=$SELECTED_BRIDGE
    printf '%s|1|1|0|virtual\n' "$bridge_name" > "$OWNER_FILE.tmp" || {
        write_status error "" "Could not save bridge rollback state."
        return 1
    }
    mv "$OWNER_FILE.tmp" "$OWNER_FILE" || {
        write_status error "" "Could not commit bridge rollback state."
        return 1
    }
    write_status preparing "$bridge_name" "Stopping per-interface tethering before joining swlan0 and rndis0."
    log_message "starting Stage 1 on $bridge_name with global-scope Android virtual tethering as owner"

    tether_action untether swlan0 || { fail_enable "Android rejected untether for swlan0."; return 1; }
    tether_action untether rndis0 || { fail_enable "Android rejected untether for rndis0."; return 1; }
    wait_not_tethered swlan0 25 || { fail_enable "swlan0 remained natively tethered; no bridge was activated."; return 1; }
    wait_not_tethered rndis0 25 || { fail_enable "rndis0 remained natively tethered; no bridge was activated."; return 1; }
    for check_port in swlan0 rndis0; do
        if port_has_global_address "$check_port"; then
            fail_enable "$check_port still has a global address after Android untethering; refusing a competing address owner."
            return 1
        fi
        if [ "$check_port" = "rndis0" ] && ! is_admin_up rndis0; then
            ip link set dev rndis0 up 2>/dev/null || {
                fail_enable "Android left rndis0 down after untethering; the USB bridge port could not be restored."
                return 1
            }
        fi
        is_admin_up "$check_port" || {
            fail_enable "$check_port went down during untether; refusing to force-start the Wi-Fi SoftAP."
            return 1
        }
    done

    ip link add name "$bridge_name" type bridge 2>/dev/null || { fail_enable "The kernel rejected creation of $bridge_name."; return 1; }
    ip link set dev "$bridge_name" up 2>/dev/null || { fail_enable "Could not bring $bridge_name up."; return 1; }
    ip link set dev swlan0 master "$bridge_name" 2>/dev/null || { fail_enable "The Wi-Fi driver rejected swlan0 bridge membership."; return 1; }
    ip link set dev rndis0 master "$bridge_name" 2>/dev/null || { fail_enable "The RNDIS driver rejected rndis0 bridge membership."; return 1; }

    sleep 1
    verify_hostapd_bridge_patch || {
        fail_enable "Patched hostapd stopped or changed while swlan0 was attached; restoring native tethering."
        return 1
    }
    [ "$(port_master swlan0)" = "$bridge_name" ] && is_admin_up swlan0 || {
        fail_enable "swlan0 did not remain up on the bridge after the hostapd link event."
        return 1
    }

    tether_action virtual-start "$bridge_name" || {
        fail_enable "Android rejected the global-scope virtual tethering request for $bridge_name."
        return 1
    }
    wait_tethered "$bridge_name" 30 || { fail_enable "Android did not enter TetheredState for $bridge_name."; return 1; }
    [ "$(port_master swlan0)" = "$bridge_name" ] && [ "$(port_master rndis0)" = "$bridge_name" ] || {
        fail_enable "Bridge membership changed during Android tether setup."
        return 1
    }
    port_has_global_address swlan0 && { fail_enable "Android assigned an address to swlan0 instead of the bridge."; return 1; }
    port_has_global_address rndis0 && { fail_enable "Android assigned an address to rndis0 instead of the bridge."; return 1; }
    ip -4 -o addr show dev "$bridge_name" scope global 2>/dev/null | grep -q . || {
        fail_enable "Android reported tethering active but assigned no IPv4 gateway to the bridge."
        return 1
    }

    touch "$ACTIVE_FILE"
    write_status active "$bridge_name" "Android global-scope virtual tethering owns the shared downstream; cross-port client traffic still needs live verification."
    log_message "$bridge_name is tethered; Android owns DHCP, DNS, forwarding, IPv6, and upstream policy"
    return 0
}

reconcile_active_bridge() {
    read_owner || {
        rm -f "$ACTIVE_FILE"
        write_status error "" "Bridge active marker has no valid ownership record; refusing interface changes."
        return 1
    }
    [ -d "/sys/class/net/$OWNER_BRIDGE/bridge" ] || {
        log_message "owned bridge disappeared; restoring native tethering"
        cleanup_owned_bridge
        return $?
    }
    if [ "$(port_master swlan0)" != "$OWNER_BRIDGE" ] || \
       [ "$(port_master rndis0)" != "$OWNER_BRIDGE" ]; then
        if recover_active_bridge_ports; then return 0; fi
        log_message "bridge port recovery failed; restoring native tethering"
        cleanup_owned_bridge
        return $?
    fi
    if ! is_tethered "$OWNER_BRIDGE"; then
        if [ "$OWNER_TETHER_MODE" = "virtual" ]; then
            reconcile_action=virtual-start
        else
            reconcile_action=tether
        fi
        if tether_action "$reconcile_action" "$OWNER_BRIDGE" && wait_tethered "$OWNER_BRIDGE" 12; then
            write_status active "$OWNER_BRIDGE" "Android tethering re-established on the shared downstream."
            return 0
        fi
        log_message "Android bridge downstream did not recover; restoring native tethering"
        cleanup_owned_bridge
        return $?
    fi
    touch "$ACTIVE_FILE"
    write_status active "$OWNER_BRIDGE" "Android global-scope virtual tethering owns the shared downstream; cross-port client traffic still needs live verification."
    return 0
}

recover_active_bridge_ports() {
    recovery_bridge=$OWNER_BRIDGE
    write_status restoring "$recovery_bridge" "Android restarted a bridge port; waiting briefly and rejoining it safely."
    log_message "bridge port topology changed; starting bounded recovery for swlan0 and rndis0"
    recovery_attempt=0
    while [ "$recovery_attempt" -lt 12 ]; do
        recovery_attempt=$((recovery_attempt + 1))
        recovery_ready=1
        for recovery_port in swlan0 rndis0; do
            if [ ! -d "/sys/class/net/$recovery_port" ] || ! is_admin_up "$recovery_port"; then
                recovery_ready=0
                continue
            fi
            recovery_master=$(port_master "$recovery_port")
            if [ "$recovery_master" != "$recovery_bridge" ]; then
                if [ -n "$recovery_master" ]; then
                    log_message "$recovery_port returned under unexpected master $recovery_master"
                    return 1
                fi
                if is_tethered "$recovery_port"; then
                    log_message "removing Android's restarted per-interface tethering from $recovery_port"
                    tether_action untether "$recovery_port" || return 1
                    wait_not_tethered "$recovery_port" 12 || return 1
                fi
                if ! wait_no_global_address "$recovery_port" 8; then
                    log_message "$recovery_port retained a global address after native untether"
                    return 1
                fi
                ip link set dev "$recovery_port" master "$recovery_bridge" 2>/dev/null || {
                    recovery_ready=0
                    continue
                }
            fi
            if port_has_global_address "$recovery_port"; then
                log_message "$recovery_port acquired a global address while joining the owned bridge"
                return 1
            fi
        done
        if [ "$recovery_ready" = "1" ] && \
           [ "$(port_master swlan0)" = "$recovery_bridge" ] && \
           [ "$(port_master rndis0)" = "$recovery_bridge" ]; then
            verify_hostapd_bridge_patch || return 1
            if ! is_tethered "$recovery_bridge"; then
                if [ "$OWNER_TETHER_MODE" = "virtual" ]; then
                    recovery_action=virtual-start
                else
                    recovery_action=tether
                fi
                tether_action "$recovery_action" "$recovery_bridge" || return 1
                wait_tethered "$recovery_bridge" 15 || return 1
            fi
            ip -4 -o addr show dev "$recovery_bridge" scope global 2>/dev/null | grep -q . || return 1
            touch "$ACTIVE_FILE"
            write_status active "$recovery_bridge" "Android recreated a tether interface; both bridge ports and the shared downstream were restored."
            log_message "bridge topology recovered after $recovery_attempt check(s)"
            return 0
        fi
        sleep 1
    done
    log_message "bridge port recovery timed out after $recovery_attempt checks"
    return 1
}

run_virtual_preflight() {
    [ "$(getprop ro.product.model 2>/dev/null)" = "SM-M326B" ] || {
        write_status error "" "Virtual tether preflight is restricted to SM-M326B."
        return 1
    }
    case "$(getprop ro.product.device 2>/dev/null)" in a32x|a32xins) ;; *)
        write_status error "" "Unsupported device codename; virtual tether preflight was not run."
        return 1
        ;;
    esac
    [ ! -f "$OWNER_FILE" ] || {
        write_status error "" "An owned bridge transition is pending; resolve it before preflight."
        return 1
    }
    is_tethered swlan0 && is_tethered rndis0 || {
        write_status error "" "Keep native Wi-Fi and USB RNDIS tethering active for the non-disruptive preflight."
        return 1
    }
    other_tethered=$(dumpsys tethering 2>/dev/null | grep ' - TetheredState' | sed 's/^[[:space:]]*//' | cut -d ' ' -f 1 | grep -v -E '^(swlan0|rndis0)$' || true)
    [ -z "$other_tethered" ] || {
        write_status error "" "Another tethered downstream is active; refusing to use Android's single virtual-tethering slot."
        return 1
    }
    choose_bridge_name || {
        write_status error "" "No unused swlan2 through swlan9 interface name is available for preflight."
        return 1
    }
    probe_virtual_tethering "$SELECTED_BRIDGE"
    preflight_result=$?
    case "$preflight_result" in
        0)
            write_status disabled "" "Global-scope Android virtual tethering passed on an empty bridge; native client sessions were not stopped."
            log_message "standalone virtual tether preflight passed without touching native client sessions"
            return 0
            ;;
        1)
            write_status error "" "Global-scope virtual tethering could not provision an empty bridge; native client sessions were not stopped."
            return 1
            ;;
        *)
            write_status error "$SELECTED_BRIDGE" "Virtual tethering preflight cleanup is pending; native clients were not stopped. Retry disable/restore before proceeding."
            return 1
            ;;
    esac
}

request_mode() {
    [ -r "$REQUEST_FILE" ] || return 1
    REQUEST_MODE=$(cat "$REQUEST_FILE" 2>/dev/null)
    case "$REQUEST_MODE" in
        enable)
            rm -f "$REQUEST_FILE"
            if [ -f "$ACTIVE_FILE" ]; then
                reconcile_active_bridge
            elif [ -f "$OWNER_FILE" ]; then
                cleanup_owned_bridge || return 1
                enable_bridge
            else
                enable_bridge
            fi
            ;;
        disable)
            rm -f "$REQUEST_FILE"
            if [ -f "$OWNER_FILE" ]; then cleanup_owned_bridge
            else
                rm -f "$ACTIVE_FILE"
                write_status disabled "" "Android native tethering is unchanged."
            fi
            ;;
        *)
            rm -f "$REQUEST_FILE"
            write_status error "" "Invalid bridge request was discarded."
            return 1
            ;;
    esac
}

run_locked() {
    case "${1:-reconcile}" in
        virtual-preflight)
            run_virtual_preflight
            ;;
        enable)
            enable_bridge
            ;;
        disable|stop)
            if [ -f "$OWNER_FILE" ]; then cleanup_owned_bridge
            else
                rm -f "$ACTIVE_FILE"
                write_status disabled "" "Android native tethering is unchanged."
            fi
            ;;
        reconcile)
            if [ -r "$REQUEST_FILE" ]; then
                request_mode
            elif [ -f "$ACTIVE_FILE" ] || [ -f "$OWNER_FILE" ]; then
                reconcile_active_bridge
            fi
            ;;
        *)
            write_status error "" "Usage: gnm_bridge_ctl.sh reconcile|enable|disable"
            return 2
            ;;
    esac
}

if ! mkdir "$LOCK_DIR" 2>/dev/null; then
    sleep 1
    lock_pid=$(cat "$LOCK_DIR/pid" 2>/dev/null)
    case "$lock_pid" in
        ''|*[!0-9]*) lock_stale=1 ;;
        *)
            if [ -r "/proc/$lock_pid/cmdline" ] && tr '\000' ' ' < "/proc/$lock_pid/cmdline" 2>/dev/null | grep -Fq 'gnm_bridge_ctl.sh'; then
                exit 0
            fi
            lock_stale=1
            ;;
    esac
    if [ "${lock_stale:-0}" = "1" ]; then
        rm -f "$LOCK_DIR/pid"
        rmdir "$LOCK_DIR" 2>/dev/null || exit 0
        mkdir "$LOCK_DIR" 2>/dev/null || exit 0
    fi
fi
printf '%s\n' "$$" > "$LOCK_DIR/pid"
trap 'rm -f "$LOCK_DIR/pid"; rmdir "$LOCK_DIR" 2>/dev/null' EXIT
trap 'exit 129' HUP
trap 'exit 130' INT
trap 'exit 143' TERM
run_locked "${1:-reconcile}"
