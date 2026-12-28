package com.galaxynetmaster

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

data class UsbNcmStatus(
    val mode: String = "RNDIS",
    val f1: String = "",
    val f2: String = "",
    val ncmCompiled: Boolean = false,
    val iface: String = "",
    val ipAddr: String = "",
    val operState: String = "down",
    val adbOn: Boolean = false,
    val dhcpOn: Boolean = false,
    val natOn: Boolean = false,
    val upstream: String = "",
    val dns: String = "",
    val persistEnabled: Boolean = false,
    val mbimCompiled: Boolean = false,
    val mbimPersistEnabled: Boolean = false,
    val qmult: Int = 4,
    val vidPid: String = ""
)

object UsbTetherManager {
    private const val PREFS_NAME = "galaxy_suite_prefs"
    private const val PREF_AUTO_USB_TETHER = "pref_auto_usb_tether"
    private const val AUTO_TETHER_FLAG = "/data/adb/galaxy_suite_companion/auto_usb_tether"
    private const val HELPER_SOURCE = "/data/adb/modules/galaxy_suite_companion/system/bin/tethering_iface_ctl.jar"
    private const val NCM_CTL = "/data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_ncm_ctl.sh"
    private const val MBIM_CTL = "/data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_mbim_ctl.sh"
    const val USB_STATE_ACTION = "android.hardware.usb.action.USB_STATE"
    private val startInProgress = AtomicBoolean(false)

    suspend fun getNcmStatus(): UsbNcmStatus = withContext(Dispatchers.IO) {
        val raw = RootShell.run("[ -x '$NCM_CTL' ] && sh '$NCM_CTL' status || echo 'mode=RNDIS'").stdout
        val m = raw.lineSequence().mapNotNull { line ->
            val i = line.indexOf('=')
            if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
        }.toMap()
        UsbNcmStatus(
            mode = m["mode"].orEmpty().ifBlank { "RNDIS" },
            f1 = m["f1"].orEmpty(),
            f2 = m["f2"].orEmpty(),
            ncmCompiled = m["ncm_compiled"] == "1",
            iface = m["iface"].orEmpty(),
            ipAddr = m["ip_addr"].orEmpty(),
            operState = m["oper"].orEmpty().ifBlank { "down" },
            adbOn = m["adb_on"] == "1",
            dhcpOn = m["dhcp_on"] == "1",
            natOn = m["nat_on"] == "1",
            upstream = m["upstream"].orEmpty(),
            dns = m["dns"].orEmpty(),
            persistEnabled = m["persist"] == "1",
            mbimCompiled = m["mbim_compiled"] == "1",
            mbimPersistEnabled = m["mbim_persist"] == "1",
            qmult = m["qmult"]?.toIntOrNull() ?: 4,
            vidPid = m["vid_pid"].orEmpty()
        )
    }

    suspend fun setUsbProtocol(protocol: String): String = withContext(Dispatchers.IO) {
        val cmd = when (protocol.uppercase()) {
            "MBIM" -> "[ -x '$MBIM_CTL' ] || { echo 'ERROR|gnm_usb_mbim_ctl.sh missing.'; exit 2; }; sh '$MBIM_CTL' enable"
            "NCM" -> "[ -x '$NCM_CTL' ] || { echo 'ERROR|gnm_usb_ncm_ctl.sh missing.'; exit 2; }; sh '$NCM_CTL' enable"
            else -> "[ -x '$NCM_CTL' ] || { echo 'ERROR|gnm_usb_ncm_ctl.sh missing.'; exit 2; }; sh '$NCM_CTL' disable"
        }
        val res = RootShell.run(cmd, timeoutSecs = 35)
        val out = res.output.ifBlank { res.stderr }
        when {
            out.contains("OK|") -> out.substringAfter("OK|").substringBefore('\n').trim()
            out.contains("ERROR|") -> out.substringAfter("ERROR|").substringBefore('\n').trim()
            else -> out.ifBlank { "USB protocol switch ($protocol) returned exit ${res.exitCode}." }
        }
    }

    suspend fun setNcmMode(enable: Boolean): String = setUsbProtocol(if (enable) "NCM" else "RNDIS")

    suspend fun setNcmQmult(qmult: Int, reapply: Boolean = true): String = withContext(Dispatchers.IO) {
        val safe = qmult.coerceIn(1, 32)
        val re = if (reapply) "1" else "0"
        val res = RootShell.run(
            "[ -x '$NCM_CTL' ] || { echo 'ERROR|gnm_usb_ncm_ctl.sh missing.'; exit 2; }; sh '$NCM_CTL' set-qmult $safe $re",
            timeoutSecs = 25
        )
        val out = res.output.ifBlank { res.stderr }
        when {
            out.contains("OK|") -> out.substringAfter("OK|").substringBefore('\n').trim()
            out.contains("ERROR|") -> out.substringAfter("ERROR|").substringBefore('\n').trim()
            else -> out.ifBlank { "NCM qmult update returned exit ${res.exitCode}." }
        }
    }

    fun isAutoStartEnabled(context: Context): Boolean =
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_AUTO_USB_TETHER, false)

    fun setAutoStartEnabled(context: Context, enabled: Boolean) {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(PREF_AUTO_USB_TETHER, enabled)
            .apply()
        val flagVal = if (enabled) "1" else "0"
        Thread {
            RootShell.run("mkdir -p /data/adb/galaxy_suite_companion && printf '%s\\n' '$flagVal' > '$AUTO_TETHER_FLAG'")
        }.start()
    }

    suspend fun startNativeTetheringAfterBoot(): String {
        if (!startInProgress.compareAndSet(false, true)) {
            return "Native USB tether startup is already running."
        }
        return try {
            withContext(Dispatchers.IO) {
        val script = """
            LOG_FILE=/data/local/tmp/galaxy_suite_usb_tether_boot.log
            log_usb() { printf '[%s] %s\n' "${'$'}(date '+%F %T' 2>/dev/null)" "${'$'}*" >> "${'$'}LOG_FILE"; }
            log_usb "USB tether startup requested; config=${'$'}(getprop sys.usb.config) state=${'$'}(getprop sys.usb.state)"

            HELPER_SOURCE=$HELPER_SOURCE
            if [ ! -r "${'$'}HELPER_SOURCE" ]; then
                log_usb "ERROR: companion tethering helper is missing"
                echo "ERROR|The companion's native tethering helper is missing. Install/update Galaxy Suite Companion."
                exit 1
            fi

            if [ -e /data/adb/galaxy_net_master_usb_dac.state ] || [ -e /data/local/tmp/galaxy_net_master_usb_boot_media.state ]; then
                log_usb "SKIP: USB DAC or boot-media session owns the USB gadget"
                echo "SKIP|An active USB DAC or boot-media session owns the USB gadget; leaving its functions unchanged."
                exit 0
            fi

            if [ ! -d /sys/class/net/rndis0 ] && [ ! -d /sys/class/net/usb0 ] && \
               [ -d /sys/class/net/eth0 ] && [ "${'$'}(cat /sys/class/net/eth0/carrier 2>/dev/null)" = "1" ]; then
                log_usb "SKIP: active USB-Ethernet host link detected"
                echo "SKIP|An active USB-Ethernet link is present; leaving USB host mode unchanged."
                exit 0
            fi

            USB_STATE=${'$'}(getprop sys.usb.state 2>/dev/null)
            find_rndis_iface() {
                for candidate in rndis0 usb0; do
                    if [ -d "/sys/class/net/${'$'}candidate" ]; then
                        echo "${'$'}candidate"
                        return 0
                    fi
                done
                return 1
            }
            request_rndis_gadget() {
                if command -v svc >/dev/null 2>&1; then
                    log_usb "Requesting RNDIS via svc usb setFunctions rndis"
                    svc usb setFunctions rndis 2>/dev/null || true
                fi
                sleep 1
                CUR_ST=${'$'}(getprop sys.usb.state 2>/dev/null)
                case "${'$'}CUR_ST" in
                    *rndis*) ;;
                    *)
                        log_usb "Fallback: setting sys.usb.config=rndis,adb"
                        setprop sys.usb.config rndis,adb 2>/dev/null || true
                        ;;
                esac
            }

            TETHER_IFACE=${'$'}(find_rndis_iface || true)
            if [ -z "${'$'}TETHER_IFACE" ]; then
                request_rndis_gadget
            fi

            attempt=0
            reset_done=0
            while [ "${'$'}attempt" -lt 20 ]; do
                TETHER_IFACE=${'$'}(find_rndis_iface || true)
                [ -n "${'$'}TETHER_IFACE" ] && break
                if [ "${'$'}attempt" -eq 5 ] && [ "${'$'}reset_done" -eq 0 ]; then
                    # Samsung MT6853 quirk: sys.usb.state can report rndis,adb before rndis.gs4 is bound to UDC.
                    reset_done=1
                    log_usb "RNDIS interface still missing (config=${'$'}(getprop sys.usb.config) state=${'$'}(getprop sys.usb.state)); cycling USB gadget"
                    svc usb setFunctions 2>/dev/null || setprop sys.usb.config none 2>/dev/null || true
                    sleep 1
                    svc usb setFunctions rndis 2>/dev/null || true
                    sleep 1
                    setprop sys.usb.config rndis,adb 2>/dev/null || true
                fi
                sleep 1
                attempt=${'$'}((attempt + 1))
            done

            if [ -z "${'$'}TETHER_IFACE" ]; then
                log_usb "ERROR: RNDIS interface missing; config=${'$'}(getprop sys.usb.config) state=${'$'}(getprop sys.usb.state)"
                echo "ERROR|RNDIS did not become ready (config=${'$'}(getprop sys.usb.config), state=${'$'}(getprop sys.usb.state))."
                exit 1
            fi

            if dumpsys tethering 2>/dev/null | grep -Fq "${'$'}TETHER_IFACE - TetheredState"; then
                log_usb "Android already reports ${'$'}TETHER_IFACE tethered"
                echo "NATIVE_USB_TETHER_ACTIVE|${'$'}TETHER_IFACE"
                exit 0
            fi

            HELPER_HASH=${'$'}(sha256sum "${'$'}HELPER_SOURCE" 2>/dev/null | awk '{print ${'$'}1}')
            if [ -z "${'$'}HELPER_HASH" ]; then
                echo "ERROR|Could not verify the native tethering helper."
                exit 1
            fi
            HELPER=/data/local/tmp/gnm_tether_iface_${'$'}{HELPER_HASH}.jar
            RUNTIME_HASH=${'$'}(sha256sum "${'$'}HELPER" 2>/dev/null | awk '{print ${'$'}1}')
            if [ "${'$'}RUNTIME_HASH" != "${'$'}HELPER_HASH" ]; then
                cp "${'$'}HELPER_SOURCE" "${'$'}HELPER" 2>/dev/null || {
                    echo "ERROR|Could not stage the native tethering helper."
                    exit 1
                }
                chown 0:0 "${'$'}HELPER" 2>/dev/null || true
                chmod 0644 "${'$'}HELPER" 2>/dev/null || exit 1
                chcon u:object_r:shell_data_file:s0 "${'$'}HELPER" 2>/dev/null || true
            fi

            TETHERING_CP=/apex/com.android.tethering/javalib/framework-tethering.jar:/apex/com.android.tethering/javalib/framework-connectivity.jar
            TETHER_OK=0
            TETHER_OUTPUT=""
            try_idx=0
            while [ "${'$'}try_idx" -lt 4 ]; do
                TETHER_OUTPUT=${'$'}(su 1000 -c "CLASSPATH=${'$'}TETHERING_CP:${'$'}HELPER app_process /system/bin TetheringInterfaceControl tether ${'$'}TETHER_IFACE" 2>&1)
                TETHER_RC=${'$'}?
                if [ "${'$'}TETHER_RC" -eq 0 ] && printf '%s\n' "${'$'}TETHER_OUTPUT" | grep -Fq "RESULT|tether|${'$'}TETHER_IFACE|0"; then
                    TETHER_OK=1
                    break
                fi
                if dumpsys tethering 2>/dev/null | grep -Fq "${'$'}TETHER_IFACE - TetheredState"; then
                    TETHER_OK=1
                    break
                fi
                log_usb "WARN: tether attempt ${'$'}((try_idx + 1)) failed rc=${'$'}TETHER_RC; retrying"
                try_idx=${'$'}((try_idx + 1))
                sleep 2
            done
            printf '%s\n' "${'$'}TETHER_OUTPUT"
            if [ "${'$'}TETHER_OK" -ne 1 ]; then
                log_usb "ERROR: native Tethering rejected ${'$'}TETHER_IFACE rc=${'$'}TETHER_RC"
                echo "ERROR|Android's native Tethering service rejected ${'$'}TETHER_IFACE."
                exit 1
            fi

            attempt=0
            while [ "${'$'}attempt" -lt 12 ]; do
                if dumpsys tethering 2>/dev/null | grep -Fq "${'$'}TETHER_IFACE - TetheredState"; then
                    log_usb "SUCCESS: native USB tethering active on ${'$'}TETHER_IFACE"
                    echo "NATIVE_USB_TETHER_ACTIVE|${'$'}TETHER_IFACE"
                    exit 0
                fi
                sleep 1
                attempt=${'$'}((attempt + 1))
            done

            log_usb "ERROR: Android accepted request but did not confirm ${'$'}TETHER_IFACE tethered"
            echo "ERROR|Android accepted the request but did not report ${'$'}TETHER_IFACE as tethered."
            exit 1
        """.trimIndent()

        val result = RootShell.run(script, timeoutSecs = 30)
        val output = result.output.ifBlank { result.stderr }
        when {
            output.contains("NATIVE_USB_TETHER_ACTIVE|") ->
                "Android native USB tethering is active: ${output.substringAfter("NATIVE_USB_TETHER_ACTIVE|").substringBefore('\n').trim()}."
            output.startsWith("SKIP|") -> output.substringAfter("SKIP|").trim()
            output.startsWith("ERROR|") -> output.substringAfter("ERROR|").trim()
            else -> output.ifBlank { "Native USB tethering did not report a result (exit ${result.exitCode})." }
        }
            }
        } finally {
            startInProgress.set(false)
        }
    }
}
