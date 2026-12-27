package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class UsbBootMediaSnapshot(
    val model: String = "Unknown",
    val device: String = "Unknown",
    val kernelRelease: String = "Unknown",
    val usbConfig: String = "Unknown",
    val usbState: String = "Unknown",
    val configFsEnabled: Boolean = false,
    val massStorageCompiled: Boolean = false,
    val configFsMassStorageCompiled: Boolean = false,
    val vendorBicrAvailable: Boolean = false,
    val freeLoopDevice: String = "",
    val loop0BackingFile: String = "",
    val lunBackingFile: String = "",
    val lunCdrom: Boolean? = null,
    val sessionLoopDevice: String = "",
    val sessionImagePath: String = "",
    val sessionPreviousConfig: String = "",
    val acmEnabled: String = "Unknown"
) {
    val supportedDevice: Boolean
        get() = model == "SM-M326B" && (device == "a32x" || device == "a32xins")

    val bootMediaCompiled: Boolean
        get() = massStorageCompiled && configFsMassStorageCompiled

    val active: Boolean
        get() = usbConfig == "bicr,adb" && usbState == "bicr,adb" &&
            sessionLoopDevice.isNotBlank() && lunBackingFile == sessionLoopDevice
}

object UsbBootMediaManager {
    private const val STATE_PATH = "/data/local/tmp/galaxy_net_master_usb_boot_media.state"
    private const val LOG_PATH = "/data/local/tmp/galaxy_net_master_usb_boot_media.log"
    private const val LUN_PATH = "/config/usb_gadget/g1/functions/mass_storage.usb0/lun.0"
    private const val UDC_PATH = "/config/usb_gadget/g1/UDC"

    suspend fun getSnapshot(): UsbBootMediaSnapshot = withContext(Dispatchers.IO) {
        val script = """
            emit() { printf '%s|%s\n' "${'$'}1" "${'$'}2"; }
            cfg_file=/data/local/tmp/gnm_kcfg_${'$'}${'$'}
            trap 'rm -f "${'$'}cfg_file"' EXIT
            zcat /proc/config.gz 2>/dev/null > "${'$'}cfg_file"
            has_config() { grep -qx "CONFIG_${'$'}1=y" "${'$'}cfg_file" && echo 1 || echo 0; }
            emit model "${'$'}(getprop ro.product.model)"
            emit device "${'$'}(getprop ro.product.device)"
            emit kernel "${'$'}(uname -r 2>/dev/null)"
            emit usb_config "${'$'}(getprop sys.usb.config)"
            emit usb_state "${'$'}(getprop sys.usb.state)"
            emit configfs "${'$'}(getprop sys.usb.configfs)"
            emit mass_storage "${'$'}(has_config USB_F_MASS_STORAGE)"
            emit configfs_mass_storage "${'$'}(has_config USB_CONFIGFS_MASS_STORAGE)"
            if grep -Fq 'on property:sys.usb.config=bicr,adb' /vendor/etc/init/hw/init.mt6853.usb.rc 2>/dev/null; then
                emit vendor_bicr 1
            else
                emit vendor_bicr 0
            fi
            emit free_loop "${'$'}(losetup -f 2>/dev/null)"
            emit loop0_backing "${'$'}(cat /sys/block/loop0/loop/backing_file 2>/dev/null)"
            emit lun_file "${'$'}(cat $LUN_PATH/file 2>/dev/null | tr -d '\n')"
            emit lun_cdrom "${'$'}(cat $LUN_PATH/cdrom 2>/dev/null | tr -d '\n')"
            emit acm "${'$'}(getprop vendor.usb.acm_enable)"
            if [ -r '$STATE_PATH' ]; then
                emit session_loop "${'$'}(sed -n '1p' '$STATE_PATH' 2>/dev/null)"
                emit session_image "${'$'}(sed -n '2p' '$STATE_PATH' 2>/dev/null)"
                emit session_config "${'$'}(sed -n '3p' '$STATE_PATH' 2>/dev/null)"
            fi
        """.trimIndent()
        val result = RootShell.run(script, timeoutSecs = 20)
        val values = result.stdout.lineSequence().mapNotNull { line ->
            val separator = line.indexOf('|')
            if (separator <= 0) null else line.substring(0, separator) to line.substring(separator + 1).trim()
        }.toMap()
        UsbBootMediaSnapshot(
            model = values["model"].orEmpty().ifBlank { "Unknown" },
            device = values["device"].orEmpty().ifBlank { "Unknown" },
            kernelRelease = values["kernel"].orEmpty().ifBlank { "Unknown" },
            usbConfig = values["usb_config"].orEmpty().ifBlank { "Unknown" },
            usbState = values["usb_state"].orEmpty().ifBlank { "Unknown" },
            configFsEnabled = values["configfs"] == "1",
            massStorageCompiled = values["mass_storage"] == "1",
            configFsMassStorageCompiled = values["configfs_mass_storage"] == "1",
            vendorBicrAvailable = values["vendor_bicr"] == "1",
            freeLoopDevice = values["free_loop"].orEmpty(),
            loop0BackingFile = values["loop0_backing"].orEmpty(),
            lunBackingFile = values["lun_file"].orEmpty(),
            lunCdrom = values["lun_cdrom"]?.toIntOrNull()?.let { it == 1 },
            sessionLoopDevice = values["session_loop"].orEmpty(),
            sessionImagePath = values["session_image"].orEmpty(),
            sessionPreviousConfig = values["session_config"].orEmpty(),
            acmEnabled = values["acm"].orEmpty().ifBlank { "Unknown" }
        )
    }

    suspend fun start(imagePath: String): String = withContext(Dispatchers.IO) {
        val normalizedPath = imagePath.trim()
        if (!normalizedPath.startsWith("/") || normalizedPath.any { it == '\n' || it == '\r' || it == '|' }) {
            return@withContext "Enter an absolute Android file path without newlines or the | character."
        }
        val quotedPath = RootShell.quote(normalizedPath)
        val prepareAndLaunch = """
            fail() { echo "ERROR|${'$'}1"; exit 1; }
            model=${'$'}(getprop ro.product.model)
            device=${'$'}(getprop ro.product.device)
            [ "${'$'}model" = SM-M326B ] && { [ "${'$'}device" = a32x ] || [ "${'$'}device" = a32xins ]; } || fail 'This USB boot-media control is restricted to SM-M326B.'
            [ "${'$'}(getprop sys.usb.configfs)" = 1 ] || fail 'Android USB configfs is not active.'
            [ "${'$'}(zcat /proc/config.gz 2>/dev/null | grep -xc CONFIG_USB_F_MASS_STORAGE=y)" = 1 ] || fail 'The running kernel does not confirm USB mass-storage support.'
            [ "${'$'}(zcat /proc/config.gz 2>/dev/null | grep -xc CONFIG_USB_CONFIGFS_MASS_STORAGE=y)" = 1 ] || fail 'The running kernel does not confirm configfs mass-storage support.'
            grep -Fq 'on property:sys.usb.config=bicr,adb' /vendor/etc/init/hw/init.mt6853.usb.rc 2>/dev/null || fail 'Samsung BICR USB init support is missing.'
            [ -e '$LUN_PATH/file' ] && [ -e '$LUN_PATH/cdrom' ] || fail 'The Samsung USB CD-ROM LUN is unavailable.'
            [ -f $quotedPath ] && [ -r $quotedPath ] && [ -s $quotedPath ] || fail 'The ISO path is missing, unreadable, or empty.'
            dd if=$quotedPath bs=1 skip=32769 count=5 2>/dev/null | grep -Fq CD001 || fail 'This file has no ISO-9660 volume descriptor.'
            dd if=$quotedPath bs=2048 skip=17 count=1 2>/dev/null | grep -Fq 'EL TORITO SPECIFICATION' || fail 'No El Torito boot catalog descriptor was found; choose a bootable optical ISO.'
            current_config=${'$'}(getprop sys.usb.config)
            case "${'$'}current_config" in
                ''|none|bicr|bicr,adb) fail 'USB is not in a restorable non-BICR mode.' ;;
                *[!a-zA-Z0-9,_-]*) fail 'Current USB mode contains unsupported characters; no change was made.' ;;
            esac
            [ ! -e '$STATE_PATH' ] || fail 'A previous boot-media session needs cleanup; use Stop/Restore first.'
            loop_device=${'$'}(losetup -f 2>/dev/null)
            case "${'$'}loop_device" in /dev/block/loop[0-9]*) ;; *) fail 'No free Android loop device is available.' ;; esac
            loop_name=${'$'}{loop_device##*/}
            backing_file=/sys/block/${'$'}loop_name/loop/backing_file
            [ -r "${'$'}backing_file" ] && [ -z "${'$'}(cat "${'$'}backing_file" 2>/dev/null)" ] || fail 'The selected loop device is already in use.'
            original_acm=${'$'}(getprop vendor.usb.acm_enable)
            case "${'$'}original_acm" in 0|1) ;; *) original_acm=0 ;; esac
            umask 077
            mkdir -p /data/local/tmp || fail 'Could not create private session state.'
            printf '%s\n%s\n%s\n%s\n' "${'$'}loop_device" $quotedPath "${'$'}current_config" "${'$'}original_acm" > '$STATE_PATH.tmp' || fail 'Could not write session state.'
            chmod 600 '$STATE_PATH.tmp' || fail 'Could not protect session state.'
            mv '$STATE_PATH.tmp' '$STATE_PATH' || fail 'Could not commit session state.'
            losetup -r "${'$'}loop_device" $quotedPath || { rm -f '$STATE_PATH'; fail 'Could not attach the ISO read-only to a loop device.'; }
            [ "${'$'}(cat "${'$'}backing_file" 2>/dev/null)" = $quotedPath ] || { losetup -d "${'$'}loop_device" 2>/dev/null; rm -f '$STATE_PATH'; fail 'Loop attachment verification failed.'; }
            setprop vendor.usb.acm_enable 0
            [ "${'$'}(getprop vendor.usb.acm_enable)" = 0 ] || { losetup -d "${'$'}loop_device" 2>/dev/null; rm -f '$STATE_PATH'; fail 'Could not select Samsung USB mass-storage-only composition.'; }
            sh -c ${RootShell.quote(startTransitionScript())} > '$LOG_PATH' 2>&1 < /dev/null &
            echo "USB boot-media transition scheduled on ${'$'}loop_device. The PC link may disconnect while USB functions switch."
        """.trimIndent()
        val result = RootShell.run(prepareAndLaunch, timeoutSecs = 30)
        result.output.ifBlank { if (result.success) "USB transition scheduled." else "Could not prepare boot media (exit ${result.exitCode})." }
    }

    suspend fun stop(): String = withContext(Dispatchers.IO) {
        val result = RootShell.run("sh -c ${RootShell.quote(stopTransitionScript())} > '$LOG_PATH' 2>&1 < /dev/null & echo 'USB restore scheduled.'", timeoutSecs = 10)
        result.output.ifBlank { if (result.success) "USB restore scheduled." else "Could not schedule USB restore (exit ${result.exitCode})." }
    }

    private fun startTransitionScript(): String = """
        STATE='$STATE_PATH'
        LUN='$LUN_PATH'
        UDC='$UDC_PATH'
        LOG='$LOG_PATH'
        exec >> "${'$'}LOG" 2>&1
        loop_device=${'$'}(sed -n '1p' "${'$'}STATE")
        image=${'$'}(sed -n '2p' "${'$'}STATE")
        old_config=${'$'}(sed -n '3p' "${'$'}STATE")
        old_acm=${'$'}(sed -n '4p' "${'$'}STATE")
        restore_previous() {
            setprop sys.usb.config none
            sleep 1
            printf '%s' off > "${'$'}LUN/file" 2>/dev/null || true
            [ "${'$'}(cat "/sys/block/${'$'}{loop_device##*/}/loop/backing_file" 2>/dev/null)" = "${'$'}image" ] && losetup -d "${'$'}loop_device" 2>/dev/null
            setprop vendor.usb.acm_enable "${'$'}old_acm"
            setprop sys.usb.config "${'$'}old_config"
            rm -f "${'$'}STATE"
        }
        echo 'Unbinding current USB composition.'
        setprop sys.usb.config none
        i=0
        while [ "${'$'}i" -lt 40 ] && [ "${'$'}(getprop sys.usb.state)" != none ]; do sleep 0.25; i=${'$'}((i + 1)); done
        setprop sys.usb.config bicr,adb
        i=0
        while [ "${'$'}i" -lt 80 ]; do
            [ "${'$'}(getprop sys.usb.state)" = bicr,adb ] && [ "${'$'}(getprop sys.usb.ffs.ready)" = 1 ] && break
            sleep 0.25
            i=${'$'}((i + 1))
        done
        if [ "${'$'}(getprop sys.usb.state)" != bicr,adb ] || [ "${'$'}(getprop sys.usb.ffs.ready)" != 1 ]; then
            echo 'Samsung BICR composition did not become ready; restoring the previous USB mode.'
            restore_previous
            exit 1
        fi
        printf '%s\n' none > "${'$'}UDC" || { echo 'Could not temporarily unbind the USB controller; restoring.'; restore_previous; exit 2; }
        printf '%s' "${'$'}loop_device" > "${'$'}LUN/file" || { echo 'Could not assign the ISO loop device; restoring.'; restore_previous; exit 3; }
        printf '%s\n' 1 > "${'$'}LUN/cdrom" || { echo 'Could not set the LUN read-only CD-ROM flag; restoring.'; restore_previous; exit 4; }
        controller=${'$'}(getprop sys.usb.controller)
        [ -n "${'$'}controller" ] || controller=musb-hdrc
        printf '%s\n' "${'$'}controller" > "${'$'}UDC" || { echo 'Could not reconnect the USB controller; restoring.'; restore_previous; exit 5; }
        [ "${'$'}(cat "${'$'}LUN/file" 2>/dev/null | tr -d '\n')" = "${'$'}loop_device" ] || { echo 'The CD-ROM LUN did not retain the ISO loop device; restoring.'; restore_previous; exit 6; }
        echo "Boot ISO ready, read-only: ${'$'}image on ${'$'}loop_device. Host may enumerate twice during safe rebind."
    """.trimIndent()

    private fun stopTransitionScript(): String = """
        STATE='$STATE_PATH'
        LOG='$LOG_PATH'
        exec >> "${'$'}LOG" 2>&1
        if [ ! -r "${'$'}STATE" ]; then echo 'No managed USB boot-media session was found.'; exit 1; fi
        loop_device=${'$'}(sed -n '1p' "${'$'}STATE")
        image=${'$'}(sed -n '2p' "${'$'}STATE")
        old_config=${'$'}(sed -n '3p' "${'$'}STATE")
        old_acm=${'$'}(sed -n '4p' "${'$'}STATE")
        case "${'$'}loop_device" in /dev/block/loop[0-9]*) ;; *) echo 'Invalid saved loop device; state was preserved.'; exit 2 ;; esac
        if [ "${'$'}(getprop sys.usb.config)" = bicr,adb ] || [ "${'$'}(getprop sys.usb.state)" = bicr,adb ]; then
            setprop sys.usb.config none
            i=0
            while [ "${'$'}i" -lt 40 ] && [ "${'$'}(getprop sys.usb.state)" != none ]; do sleep 0.25; i=${'$'}((i + 1)); done
        fi
        printf '%s' off > /config/usb_gadget/g1/functions/mass_storage.usb0/lun.0/file 2>/dev/null || true
        backing_file=/sys/block/${'$'}{loop_device##*/}/loop/backing_file
        if [ -r "${'$'}backing_file" ] && [ "${'$'}(cat "${'$'}backing_file" 2>/dev/null)" = "${'$'}image" ]; then
            losetup -d "${'$'}loop_device" || { echo 'Could not detach the managed loop device; state was preserved.'; exit 3; }
        fi
        case "${'$'}old_acm" in 0|1) setprop vendor.usb.acm_enable "${'$'}old_acm" ;; esac
        case "${'$'}old_config" in ''|none|bicr|bicr,adb|*[!a-zA-Z0-9,_-]*) old_config=mtp,adb ;; esac
        if [ "${'$'}(getprop sys.usb.config)" = none ] || [ "${'$'}(getprop sys.usb.config)" = bicr,adb ]; then
            setprop sys.usb.config "${'$'}old_config"
        fi
        rm -f "${'$'}STATE"
        echo "Detached managed boot ISO and requested restoration to ${'$'}old_config. Refresh to verify USB state."
    """.trimIndent()
}
