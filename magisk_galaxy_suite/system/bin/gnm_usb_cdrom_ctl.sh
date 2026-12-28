#!/system/bin/sh
# GalaxyNetMaster USB CD-ROM / Boot Media Controller
# Directly binds configfs mass_storage.usb0 (read-only) with optional ffs.adb
# for reliable UEFI/BIOS booting of Windows 11/10 & Linux ISOs without touching loop0.

STATE_DIR="/data/adb/galaxy_suite_companion"
STATE_FILE="/data/local/tmp/galaxy_net_master_usb_boot_media.state"
PERSIST_FILE="$STATE_DIR/usb_cdrom_boot_persist"
LOG_FILE="/data/local/tmp/galaxy_net_master_usb_boot_media.log"
NCM_FLAG="$STATE_DIR/usb_ncm_mode"
NCM_CTL="/data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_ncm_ctl.sh"
TETHER_HELPER_SRC="/data/adb/modules/galaxy_suite_companion/system/bin/tethering_iface_ctl.jar"
TETHERING_CP="/apex/com.android.tethering/javalib/framework-tethering.jar:/apex/com.android.tethering/javalib/framework-connectivity.jar"

GADGET="/config/usb_gadget/g1"
MS_FUNC="$GADGET/functions/mass_storage.usb0"
LUN="$MS_FUNC/lun.0"
ADB_FUNC="$GADGET/functions/ffs.adb"
CFG="$GADGET/configs/b.1"
UDC_PATH="$GADGET/UDC"
UDC_NAME=$(getprop sys.usb.controller 2>/dev/null)
[ -z "$UDC_NAME" ] && UDC_NAME="musb-hdrc"

# Composite Google IDs for mass_storage (+ optional ADB)
CDROM_VID="0x18d1"
CDROM_PID_ADB="0x4eed"
CDROM_PID_ONLY="0x4eee"
STOCK_VID="0x04e8"
STOCK_PID="0x6864"

mkdir -p "$STATE_DIR" /data/media/0/ISOs 2>/dev/null || true

log_cd() {
    printf '[%s] %s\n' "$(date '+%F %T' 2>/dev/null)" "$*" >> "$LOG_FILE"
}

resolve_backing_path() {
    in_path="$1"
    case "$in_path" in
        /storage/emulated/0/*)
            raw="/data/media/0/${in_path#/storage/emulated/0/}"
            [ -f "$raw" ] && { echo "$raw"; return 0; }
            ;;
        /sdcard/*)
            raw="/data/media/0/${in_path#/sdcard/}"
            [ -f "$raw" ] && { echo "$raw"; return 0; }
            ;;
    esac
    echo "$in_path"
}

display_path() {
    in_path="$1"
    case "$in_path" in
        /data/media/0/*) echo "/storage/emulated/0/${in_path#/data/media/0/}" ;;
        *) echo "$in_path" ;;
    esac
}

is_iso9660() {
    sig=$(dd if="$1" bs=1 skip=32769 count=5 2>/dev/null)
    [ "$sig" = "CD001" ]
}

is_el_torito() {
    # Exact El Torito spec offset: sector 17 (34816) + 7 = 34823, 23 ASCII bytes (avoids NUL byte 0)
    sig=$(dd if="$1" bs=1 skip=34823 count=23 2>/dev/null)
    [ "$sig" = "EL TORITO SPECIFICATION" ]
}

is_mbr_boot() {
    hex=$(dd if="$1" bs=1 skip=510 count=2 2>/dev/null | od -An -tx1 2>/dev/null | tr -d ' \n')
    [ "$hex" = "55aa" ]
}

get_active_f1() {
    readlink "$CFG/f1" 2>/dev/null | sed 's|.*/||'
}

get_active_f2() {
    readlink "$CFG/f2" 2>/dev/null | sed 's|.*/||'
}

has_mass_storage_cfg() {
    zcat /proc/config.gz 2>/dev/null | grep -qx 'CONFIG_USB_F_MASS_STORAGE=y' && \
    zcat /proc/config.gz 2>/dev/null | grep -qx 'CONFIG_USB_CONFIGFS_MASS_STORAGE=y'
}

unbind_udc() {
    echo "none" > "$UDC_PATH" 2>/dev/null || echo "" > "$UDC_PATH" 2>/dev/null || true
    w=0
    while [ "$w" -lt 12 ]; do
        cur=$(cat "$UDC_PATH" 2>/dev/null | tr -d '\r\n ')
        [ -z "$cur" ] && return 0
        echo "" > "$UDC_PATH" 2>/dev/null || true
        sleep 0.2
        w=$((w + 1))
    done
    return 0
}

untether_usb_if_active() {
    [ -r "$TETHER_HELPER_SRC" ] || return 0
    h_hash=$(sha256sum "$TETHER_HELPER_SRC" 2>/dev/null | awk '{print $1}')
    [ -n "$h_hash" ] || return 0
    helper="/data/local/tmp/gnm_tether_iface_${h_hash}.jar"
    if [ ! -r "$helper" ]; then
        cp -f "$TETHER_HELPER_SRC" "$helper" 2>/dev/null || return 0
        chmod 0644 "$helper" 2>/dev/null || true
        chcon u:object_r:shell_data_file:s0 "$helper" 2>/dev/null || true
    fi
    for iface in eth0 rndis0 usb0; do
        if dumpsys tethering 2>/dev/null | grep -Fq "$iface - TetheredState"; then
            su 1000 -c "CLASSPATH=$TETHERING_CP:$helper app_process /system/bin TetheringInterfaceControl untether $iface" >/dev/null 2>&1 || true
        fi
    done
}

restore_from_state() {
    [ -r "$STATE_FILE" ] || { echo "No active USB boot-media session."; return 1; }
    loop_dev=$(sed -n '1p' "$STATE_FILE")
    raw_img=$(sed -n '2p' "$STATE_FILE")
    old_cfg=$(sed -n '3p' "$STATE_FILE")
    old_acm=$(sed -n '4p' "$STATE_FILE")
    old_ncm=$(sed -n '5p' "$STATE_FILE")

    log_cd "Stopping USB boot-media session: loop=$loop_dev img=$raw_img old_cfg=$old_cfg old_ncm=$old_ncm"
    unbind_udc
    sleep 0.3
    echo -n off > "$LUN/file" 2>/dev/null || true
    # Fallback if cdrom=0 (disk mode) ignores 'off'
    if [ -n "$(cat "$LUN/file" 2>/dev/null | tr -d '\r\n')" ]; then
        echo "" > "$LUN/file" 2>/dev/null || true
    fi
    rm -f "$CFG"/f[0-9]* 2>/dev/null || true

    case "$loop_dev" in
        /dev/block/loop[0-9]*)
            backing="/sys/block/${loop_dev##*/}/loop/backing_file"
            if [ -r "$backing" ] && [ "$(cat "$backing" 2>/dev/null)" = "$raw_img" ]; then
                losetup -d "$loop_dev" 2>/dev/null || log_cd "WARN: failed to detach $loop_dev"
            fi
            ;;
    esac

    # Reset gadget defaults before handing back to Android or NCM controller
    echo "$STOCK_VID" > "$GADGET/idVendor" 2>/dev/null || true
    echo "$STOCK_PID" > "$GADGET/idProduct" 2>/dev/null || true
    echo 0x00 > "$GADGET/bDeviceClass" 2>/dev/null || true
    echo 0x00 > "$GADGET/bDeviceSubClass" 2>/dev/null || true
    echo 0x00 > "$GADGET/bDeviceProtocol" 2>/dev/null || true
    [ -w "$GADGET/os_desc/use" ] && echo 1 > "$GADGET/os_desc/use" 2>/dev/null || true
    case "$old_acm" in 0|1) setprop vendor.usb.acm_enable "$old_acm" 2>/dev/null || true ;; esac

    # Remove state file BEFORE restoring NCM so gnm_usb_ncm_ctl.sh allows binding
    rm -f "$STATE_FILE"

    if [ "$old_ncm" = "1" ] && [ -x "$NCM_CTL" ]; then
        sh "$NCM_CTL" enable >/dev/null 2>&1 || setprop sys.usb.config rndis,adb 2>/dev/null || true
        log_cd "Restored USB CDC-NCM mode"
        echo "OK|Stopped boot media and restored USB CDC-NCM+ADB mode."
        return 0
    fi

    case "$old_cfg" in
        ''|none|bicr|bicr,adb|*[!a-zA-Z0-9,_-]*) old_cfg="rndis,adb" ;;
    esac
    setprop sys.usb.config none 2>/dev/null || true
    sleep 0.5
    setprop sys.usb.config "$old_cfg" 2>/dev/null || true
    log_cd "Restored USB mode to $old_cfg"
    echo "OK|Stopped boot media and restored $old_cfg."
    return 0
}

cmd_start() {
    in_path="$1"
    media_mode="${2:-cdrom}"
    no_adb="${3:-0}"

    [ -n "$in_path" ] || { echo "ERROR|No ISO/image path provided."; exit 1; }
    case "$media_mode" in cdrom|disk) ;; *) echo "ERROR|Invalid mode: $media_mode"; exit 1 ;; esac
    case "$no_adb" in 0|1) ;; *) no_adb=0 ;; esac

    if ! has_mass_storage_cfg; then
        echo "ERROR|Kernel missing CONFIG_USB_F_MASS_STORAGE / CONFIG_USB_CONFIGFS_MASS_STORAGE."
        exit 2
    fi
    if [ ! -e "$LUN/file" ] || [ ! -e "$LUN/cdrom" ]; then
        echo "ERROR|Configfs mass_storage.usb0/lun.0 is unavailable."
        exit 3
    fi
    if [ -e "$STATE_FILE" ]; then
        echo "ERROR|A boot-media session is already active. Stop/Restore first."
        exit 4
    fi
    if [ -e /data/adb/galaxy_net_master_usb_dac.state ]; then
        echo "ERROR|USB DAC session owns the USB gadget."
        exit 5
    fi

    raw_path=$(resolve_backing_path "$in_path")
    if [ ! -f "$raw_path" ] || [ ! -r "$raw_path" ] || [ ! -s "$raw_path" ]; then
        echo "ERROR|Image path missing, unreadable, or empty: $in_path"
        exit 6
    fi

    # Verify boot structure before disconnecting USB
    if [ "$media_mode" = "cdrom" ]; then
        if ! is_iso9660 "$raw_path"; then
            echo "ERROR|Not a valid ISO-9660 image (missing CD001 descriptor)."
            exit 7
        fi
        if ! is_el_torito "$raw_path"; then
            echo "ERROR|No El Torito boot catalog found; select a bootable ISO."
            exit 8
        fi
    else
        if ! is_mbr_boot "$raw_path" && ! is_iso9660 "$raw_path"; then
            echo "ERROR|Image has neither an MBR/GPT boot signature (55AA) nor ISO-9660 descriptor."
            exit 8
        fi
    fi

    # Pick a guaranteed free loop device (never touch loop0!)
    loop_dev=""
    for i in $(seq 30 99); do
        cand="/dev/block/loop$i"
        if [ -e "$cand" ] && [ -z "$(cat "/sys/block/loop$i/loop/backing_file" 2>/dev/null)" ]; then
            loop_dev="$cand"
            break
        fi
    done
    [ -z "$loop_dev" ] && loop_dev=$(losetup -f 2>/dev/null)
    case "$loop_dev" in
        /dev/block/loop0)
            # Avoid Android/vendor loop0 if possible
            loop_dev=""
            ;;
        /dev/block/loop[0-9]*) ;;
        *) loop_dev="" ;;
    esac
    [ -n "$loop_dev" ] || { echo "ERROR|No free loop device available."; exit 9; }

    old_cfg=$(getprop sys.usb.config 2>/dev/null)
    [ -z "$old_cfg" ] && old_cfg="rndis,adb"
    old_acm=$(getprop vendor.usb.acm_enable 2>/dev/null)
    case "$old_acm" in 0|1) ;; *) old_acm=0 ;; esac
    old_ncm=0
    [ "$(cat "$NCM_FLAG" 2>/dev/null)" = "1" ] && old_ncm=1

    # Ensure wireless ADB stays reachable when USB switches to CD-ROM-only
    [ -z "$(getprop service.adb.tcp.port 2>/dev/null)" ] && setprop service.adb.tcp.port 5555 2>/dev/null || true

    # Attach ISO read-only to loop device using direct raw backing path (bypasses FUSE!)
    losetup -r "$loop_dev" "$raw_path" 2>/dev/null || {
        echo "ERROR|losetup -r failed for $raw_path on $loop_dev."
        exit 10
    }
    if [ "$(cat "/sys/block/${loop_dev##*/}/loop/backing_file" 2>/dev/null)" != "$raw_path" ]; then
        losetup -d "$loop_dev" 2>/dev/null || true
        echo "ERROR|Loop backing verification failed on $loop_dev."
        exit 11
    fi

    # Write session state FIRST so service.sh / gnm_usb_ncm_ctl.sh never hijack USB!
    umask 077
    printf '%s\n%s\n%s\n%s\n%s\n%s\n%s\n%s\n' \
        "$loop_dev" "$raw_path" "$old_cfg" "$old_acm" "$old_ncm" "$media_mode" "$no_adb" "$(display_path "$raw_path")" \
        > "$STATE_FILE.tmp" && chmod 600 "$STATE_FILE.tmp" && mv "$STATE_FILE.tmp" "$STATE_FILE"

    # Gracefully stop Android USB tethering before rebinding gadget
    untether_usb_if_active

    log_cd "Mounting $raw_path via $loop_dev (mode=$media_mode no_adb=$no_adb old_ncm=$old_ncm)"

    # Bind configfs mass_storage.usb0 directly (never touches loop0!)
    unbind_udc
    rm -f "$CFG"/f[0-9]* 2>/dev/null || true
    [ -w "$GADGET/os_desc/use" ] && echo 0 > "$GADGET/os_desc/use" 2>/dev/null || true
    echo "$CDROM_VID" > "$GADGET/idVendor" 2>/dev/null || true
    if [ "$no_adb" = "1" ]; then
        echo "$CDROM_PID_ONLY" > "$GADGET/idProduct" 2>/dev/null || true
        echo "ums_cdrom" > "$CFG/strings/0x409/configuration" 2>/dev/null || true
    else
        echo "$CDROM_PID_ADB" > "$GADGET/idProduct" 2>/dev/null || true
        echo "ums_cdrom_adb" > "$CFG/strings/0x409/configuration" 2>/dev/null || true
    fi
    echo 0x00 > "$GADGET/bDeviceClass" 2>/dev/null || true
    echo 0x00 > "$GADGET/bDeviceSubClass" 2>/dev/null || true
    echo 0x00 > "$GADGET/bDeviceProtocol" 2>/dev/null || true

    # Clear LUN cleanly using MediaTek's exact 3-byte 'off' keyword (no newline!) before changing flags
    echo -n off > "$LUN/file" 2>/dev/null || true
    if [ -n "$(cat "$LUN/file" 2>/dev/null | tr -d '\r\n')" ]; then
        echo "" > "$LUN/file" 2>/dev/null || true
    fi
    [ -w "$MS_FUNC/stall" ] && echo 0 > "$MS_FUNC/stall" 2>/dev/null || true
    [ -w "$LUN/removable" ] && echo 1 > "$LUN/removable" 2>/dev/null || true
    [ -w "$LUN/ro" ] && echo 1 > "$LUN/ro" 2>/dev/null || true
    [ -w "$LUN/nofua" ] && echo 1 > "$LUN/nofua" 2>/dev/null || true
    if [ "$media_mode" = "cdrom" ]; then
        echo 1 > "$LUN/cdrom" 2>/dev/null || { restore_from_state >/dev/null 2>&1; echo "ERROR|Could not enable CD-ROM mode."; exit 12; }
        [ -w "$LUN/inquiry_string" ] && echo "GNM     USB Boot CD-ROM 1.00" > "$LUN/inquiry_string" 2>/dev/null || true
    else
        echo 0 > "$LUN/cdrom" 2>/dev/null || { restore_from_state >/dev/null 2>&1; echo "ERROR|Could not enable USB Disk mode."; exit 12; }
        [ -w "$LUN/inquiry_string" ] && echo "GNM     USB Boot Drive  1.00" > "$LUN/inquiry_string" 2>/dev/null || true
    fi
    echo "$loop_dev" > "$LUN/file" 2>/dev/null || { restore_from_state >/dev/null 2>&1; echo "ERROR|Could not assign $loop_dev to LUN (check size >= 2 MB)."; exit 13; }

    ln -s "$MS_FUNC" "$CFG/f1" 2>/dev/null || { restore_from_state >/dev/null 2>&1; echo "ERROR|Could not link mass_storage.usb0."; exit 14; }
    if [ "$no_adb" != "1" ] && [ -d "$ADB_FUNC" ]; then
        ln -s "$ADB_FUNC" "$CFG/f2" 2>/dev/null || log_cd "WARN: failed linking ffs.adb"
    fi

    echo "$UDC_NAME" > "$UDC_PATH" 2>/dev/null || { restore_from_state >/dev/null 2>&1; echo "ERROR|Could not bind UDC $UDC_NAME."; exit 15; }

    actual_lun=$(cat "$LUN/file" 2>/dev/null | tr -d '\r\n')
    if [ "$actual_lun" != "$loop_dev" ]; then
        restore_from_state >/dev/null 2>&1
        echo "ERROR|LUN verification failed ($actual_lun != $loop_dev); restored previous USB mode."
        exit 16
    fi

    label="CD-ROM (UEFI ISO)"
    [ "$media_mode" = "disk" ] && label="USB Flash Drive"
    adb_label="with ADB"
    [ "$no_adb" = "1" ] && adb_label="CD-ROM only (BIOS mode)"
    log_cd "SUCCESS: $label active ($adb_label) image=$raw_path loop=$loop_dev"
    echo "OK|Mounted $(display_path "$raw_path") as read-only $label ($adb_label) on $loop_dev."
}

cmd_list() {
    # Output: path|size_bytes|boot_type
    seen=""
    for dir in /data/media/0/ISOs /data/media/0/Download /data/media/0; do
        [ -d "$dir" ] || continue
        for f in "$dir"/*.iso "$dir"/*.ISO "$dir"/*.img "$dir"/*.IMG; do
            [ -f "$f" ] || continue
            case " $seen " in *" $f "*) continue ;; esac
            seen="$seen $f"
            sz=$(stat -c '%s' "$f" 2>/dev/null || wc -c < "$f" 2>/dev/null || echo 0)
            btype="UNKNOWN"
            if is_iso9660 "$f"; then
                if is_el_torito "$f"; then
                    btype="ISO_BOOT"
                else
                    btype="ISO_DATA"
                fi
            elif is_mbr_boot "$f"; then
                btype="DISK_BOOT"
            fi
            printf '%s|%s|%s\n' "$(display_path "$f")" "$sz" "$btype"
        done
    done
}

cmd_set_persist() {
    enabled="$1"
    in_path="$2"
    media_mode="${3:-cdrom}"
    no_adb="${4:-0}"
    if [ "$enabled" = "1" ] && [ -n "$in_path" ]; then
        raw=$(resolve_backing_path "$in_path")
        printf '%s\n%s\n%s\n' "$raw" "$media_mode" "$no_adb" > "$PERSIST_FILE"
        chmod 600 "$PERSIST_FILE" 2>/dev/null || true
        echo "OK|Emergency boot auto-mount enabled for $(display_path "$raw")."
    else
        rm -f "$PERSIST_FILE"
        echo "OK|Emergency boot auto-mount disabled."
    fi
}

cmd_boot() {
    [ -r "$PERSIST_FILE" ] || return 0
    [ -e "$STATE_FILE" ] && return 0
    raw=$(sed -n '1p' "$PERSIST_FILE")
    mm=$(sed -n '2p' "$PERSIST_FILE")
    na=$(sed -n '3p' "$PERSIST_FILE")
    [ -f "$raw" ] || { log_cd "WARN: persist image missing: $raw"; return 0; }
    log_cd "Auto-mounting persisted boot ISO: $raw ($mm no_adb=$na)"
    cmd_start "$raw" "${mm:-cdrom}" "${na:-0}" >> "$LOG_FILE" 2>&1 || true
}

cmd_status() {
    emit() { printf '%s|%s\n' "$1" "$2"; }
    ms_f=0; cfg_ms=0
    zcat /proc/config.gz 2>/dev/null | grep -qx 'CONFIG_USB_F_MASS_STORAGE=y' && ms_f=1
    zcat /proc/config.gz 2>/dev/null | grep -qx 'CONFIG_USB_CONFIGFS_MASS_STORAGE=y' && cfg_ms=1
    f1=$(get_active_f1)
    f2=$(get_active_f2)
    lun_file=$(cat "$LUN/file" 2>/dev/null | tr -d '\r\n')
    lun_cdrom=$(cat "$LUN/cdrom" 2>/dev/null | tr -d '\r\n')
    lun_ro=$(cat "$LUN/ro" 2>/dev/null | tr -d '\r\n')
    lun_rem=$(cat "$LUN/removable" 2>/dev/null | tr -d '\r\n')
    free_loop=""
    for i in $(seq 30 99); do
        if [ -e "/dev/block/loop$i" ] && [ -z "$(cat "/sys/block/loop$i/loop/backing_file" 2>/dev/null)" ]; then
            free_loop="/dev/block/loop$i"
            break
        fi
    done
    free_gb=$(df -k /data 2>/dev/null | awk 'NR==2{printf "%.1f", $4/1048576}')
    emit model "$(getprop ro.product.model)"
    emit device "$(getprop ro.product.device)"
    emit kernel "$(uname -r 2>/dev/null)"
    emit usb_config "$(getprop sys.usb.config)"
    emit usb_state "$(getprop sys.usb.state)"
    emit configfs "$(getprop sys.usb.configfs)"
    emit mass_storage "$ms_f"
    emit configfs_mass_storage "$cfg_ms"
    emit vendor_bicr "$(grep -Fq 'on property:sys.usb.config=bicr,adb' /vendor/etc/init/hw/init.mt6853.usb.rc 2>/dev/null && echo 1 || echo 0)"
    emit f1 "$f1"
    emit f2 "$f2"
    emit lun_file "$lun_file"
    emit lun_cdrom "$lun_cdrom"
    emit lun_ro "$lun_ro"
    emit lun_removable "$lun_rem"
    emit free_loop "$free_loop"
    emit loop0_backing "$(cat /sys/block/loop0/loop/backing_file 2>/dev/null)"
    emit acm "$(getprop vendor.usb.acm_enable)"
    emit free_gb "$free_gb"
    emit iso_dir "/storage/emulated/0/ISOs"
    if [ -r "$STATE_FILE" ]; then
        emit session_loop "$(sed -n '1p' "$STATE_FILE")"
        emit session_image "$(sed -n '8p' "$STATE_FILE")"
        emit session_raw "$(sed -n '2p' "$STATE_FILE")"
        emit session_config "$(sed -n '3p' "$STATE_FILE")"
        emit session_ncm "$(sed -n '5p' "$STATE_FILE")"
        emit session_mode "$(sed -n '6p' "$STATE_FILE")"
        emit session_no_adb "$(sed -n '7p' "$STATE_FILE")"
    fi
    if [ -r "$PERSIST_FILE" ]; then
        emit persist_enabled "1"
        emit persist_image "$(display_path "$(sed -n '1p' "$PERSIST_FILE")")"
        emit persist_mode "$(sed -n '2p' "$PERSIST_FILE")"
        emit persist_no_adb "$(sed -n '3p' "$PERSIST_FILE")"
    else
        emit persist_enabled "0"
    fi
}

case "${1:-status}" in
    status) cmd_status ;;
    start) shift; cmd_start "$@" ;;
    stop) restore_from_state ;;
    list) cmd_list ;;
    set-persist) shift; cmd_set_persist "$@" ;;
    boot) cmd_boot ;;
    *) echo "Usage: $0 {status|start <path> [cdrom|disk] [0|1]|stop|list|set-persist <0|1> [path] [cdrom|disk] [0|1]|boot}"; exit 1 ;;
esac
