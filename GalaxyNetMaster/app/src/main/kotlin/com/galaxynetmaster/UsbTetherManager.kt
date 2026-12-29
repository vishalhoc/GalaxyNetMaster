package com.galaxynetmaster

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

data class UsbNcmStatus(
    val rawPassthrough: Boolean = false,
    val dnsDnatRules: Int = 0,
    val mangleModRules: Int = 0,
    val blockFilterRules: Int = 0,
    val ipv4OnlyBlock: Boolean = false,
    val mbimQdisc: String = "",
    val mbimFpSupported: Boolean = false,
    val mbimFastpath: Boolean = false,
    val mbimFpPkts: Long = 0,
    val mbimFpFallback: Long = 0,
    val ncmFpSupported: Boolean = false,
    val ncmFastpath: Boolean = false,
    val ncmFpPkts: Long = 0,
    val ncmFpFallback: Long = 0,
    val preferredProtocol: String = "RNDIS",
    val mode: String = "RNDIS",
    val f1: String = "",
    val f2: String = "",
    val ncmCompiled: Boolean = false,
    val ncmAdvSupported: Boolean = false,
    val ncmAggUs: Int = 2000,
    val ncmMaxNtbSize: Int = 61440,
    val ncmQdisc: String = "fq_codel",
    val ncmTxNtbs: Long = 0,
    val ncmTxDgrams: Long = 0,
    val ncmRxNtbs: Long = 0,
    val ncmRxDgrams: Long = 0,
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
    val mbimExtVersion: String = "0x0400",
    val mbimAggUs: Int = 2000,
    val mbimMaxNtbSize: Int = 61440,
    val mbimNtbInSize: Int = 61440,
    val mbimMaxDgrams: Int = 48,
    val mbimIsNtb32: Boolean = false,
    val mbimMtu: Int = 1500,
    val mbimApn: String = "",
    val mbimSimSlot: Int = 0,
    val mbimSmsLastId: Int = 0,
    val mbimTxNtbs: Long = 0,
    val mbimTxDgrams: Long = 0,
    val mbimRxNtbs: Long = 0,
    val mbimRxDgrams: Long = 0,
    val rndisDlPkt: Int = 36,
    val rndisUlPkt: Int = 28,
    val rndisGso: Boolean = true,
    val rndisQmult: Int = 8,
    val qmult: Int = 8,
    val vidPid: String = ""
)

object UsbTetherManager {
    private const val PREFS_NAME = "galaxy_suite_prefs"
    private const val PREF_AUTO_USB_TETHER = "pref_auto_usb_tether"
    private const val STATE_DIR = "/data/adb/galaxy_suite_companion"
    private const val PREF_PROTO_FILE = "$STATE_DIR/usb_preferred_protocol"
    private const val AUTO_TETHER_FLAG = "$STATE_DIR/auto_usb_tether"
    private const val RNDIS_CONF = "$STATE_DIR/rndis_tuning"
    private const val HELPER_SOURCE = "/data/adb/modules/galaxy_suite_companion/system/bin/tethering_iface_ctl.jar"
    private const val NCM_CTL = "/data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_ncm_ctl.sh"
    private const val MBIM_CTL = "/data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_mbim_ctl.sh"
    const val USB_STATE_ACTION = "android.hardware.usb.action.USB_STATE"
    private val startInProgress = AtomicBoolean(false)

    suspend fun getPreferredProtocol(): String = withContext(Dispatchers.IO) {
        val raw = RootShell.run(
            "p=\$(cat '$PREF_PROTO_FILE' 2>/dev/null | tr -d ' \\r\\n'); " +
                "if [ -n \"\$p\" ]; then echo \"\$p\"; " +
                "elif [ \"\$(cat '$STATE_DIR/usb_mbim_mode' 2>/dev/null)\" = '1' ]; then echo MBIM; " +
                "elif [ \"\$(cat '$STATE_DIR/usb_ncm_mode' 2>/dev/null)\" = '1' ]; then echo NCM; " +
                "else echo RNDIS; fi"
        ).stdout.trim().uppercase()
        when (raw) {
            "MBIM", "NCM", "RNDIS" -> raw
            else -> "RNDIS"
        }
    }

    suspend fun getNcmStatus(): UsbNcmStatus = withContext(Dispatchers.IO) {
        val raw = RootShell.run("[ -x '$NCM_CTL' ] && sh '$NCM_CTL' status || echo 'mode=RNDIS'").stdout
        val m = raw.lineSequence().mapNotNull { line ->
            val i = line.indexOf('=')
            if (i <= 0) null else line.substring(0, i).trim() to line.substring(i + 1).trim()
        }.toMap()
        UsbNcmStatus(
            rawPassthrough = m["raw_passthrough"] == "1",
            dnsDnatRules = m["dns_dnat_rules"]?.toIntOrNull() ?: 0,
            mangleModRules = m["mangle_mod_rules"]?.toIntOrNull() ?: 0,
            blockFilterRules = m["block_filter_rules"]?.toIntOrNull() ?: 0,
            ipv4OnlyBlock = m["ipv4_only_block"] == "1",
            mbimQdisc = m["mbim_qdisc"].orEmpty(),
            mbimFpSupported = m["mbim_fp_supported"] == "1",
            mbimFastpath = m["mbim_fastpath"] == "1",
            mbimFpPkts = m["mbim_fp_pkts"]?.toLongOrNull() ?: 0L,
            mbimFpFallback = m["mbim_fp_fallback"]?.toLongOrNull() ?: 0L,
            ncmFpSupported = m["ncm_fp_supported"] == "1",
            ncmFastpath = m["ncm_fastpath"] == "1",
            ncmFpPkts = m["ncm_fp_pkts"]?.toLongOrNull() ?: 0L,
            ncmFpFallback = m["ncm_fp_fallback"]?.toLongOrNull() ?: 0L,
            preferredProtocol = m["preferred_protocol"].orEmpty().ifBlank {
                when {
                    m["mbim_persist"] == "1" -> "MBIM"
                    m["persist"] == "1" -> "NCM"
                    else -> "RNDIS"
                }
            },
            mode = m["mode"].orEmpty().ifBlank { "RNDIS" },
            f1 = m["f1"].orEmpty(),
            f2 = m["f2"].orEmpty(),
            ncmCompiled = m["ncm_compiled"] == "1",
            ncmAdvSupported = m["ncm_adv_supported"] == "1",
            ncmAggUs = m["ncm_agg_us"]?.toIntOrNull() ?: 2000,
            ncmMaxNtbSize = m["ncm_max_ntb_size"]?.toIntOrNull() ?: 61440,
            ncmQdisc = m["ncm_qdisc"].orEmpty().ifBlank { "fq_codel" },
            ncmTxNtbs = m["ncm_tx_ntbs"]?.toLongOrNull() ?: 0L,
            ncmTxDgrams = m["ncm_tx_dgrams"]?.toLongOrNull() ?: 0L,
            ncmRxNtbs = m["ncm_rx_ntbs"]?.toLongOrNull() ?: 0L,
            ncmRxDgrams = m["ncm_rx_dgrams"]?.toLongOrNull() ?: 0L,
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
            mbimExtVersion = m["mbim_ext_version"].orEmpty().ifBlank { "0x0400" },
            mbimAggUs = m["mbim_agg_us"]?.toIntOrNull() ?: 2000,
            mbimMaxNtbSize = m["mbim_max_ntb_size"]?.toIntOrNull() ?: 61440,
            mbimNtbInSize = m["mbim_ntb_in_size"]?.toIntOrNull() ?: 61440,
            mbimMaxDgrams = m["mbim_max_dgrams"]?.toIntOrNull() ?: 48,
            mbimIsNtb32 = m["mbim_is_ntb32"] == "1",
            mbimMtu = m["mbim_mtu"]?.toIntOrNull() ?: 1500,
            mbimApn = m["mbim_apn"].orEmpty(),
            mbimSimSlot = m["mbim_sim_slot"]?.toIntOrNull() ?: 0,
            mbimSmsLastId = m["mbim_sms_last_id"]?.toIntOrNull() ?: 0,
            mbimTxNtbs = m["mbim_tx_ntbs"]?.toLongOrNull() ?: 0L,
            mbimTxDgrams = m["mbim_tx_dgrams"]?.toLongOrNull() ?: 0L,
            mbimRxNtbs = m["mbim_rx_ntbs"]?.toLongOrNull() ?: 0L,
            mbimRxDgrams = m["mbim_rx_dgrams"]?.toLongOrNull() ?: 0L,
            rndisDlPkt = m["rndis_dl_pkt"]?.toIntOrNull() ?: 36,
            rndisUlPkt = m["rndis_ul_pkt"]?.toIntOrNull() ?: 28,
            rndisGso = m["rndis_gso"] != "0",
            rndisQmult = m["rndis_qmult"]?.toIntOrNull() ?: 8,
            qmult = m["qmult"]?.toIntOrNull() ?: 8,
            vidPid = m["vid_pid"].orEmpty()
        )
    }

    private fun parseCtlMsg(res: RootShell.Result, fallback: String): String {
        val out = res.output.ifBlank { res.stderr }
        return when {
            out.contains("OK|") -> out.substringAfter("OK|").substringBefore('\n').trim()
            out.contains("ERROR|") -> out.substringAfter("ERROR|").substringBefore('\n').trim()
            else -> out.ifBlank { fallback }
        }
    }

    suspend fun setUsbProtocol(protocol: String): String = withContext(Dispatchers.IO) {
        val cmd = when (protocol.uppercase()) {
            "MBIM" -> "[ -x '$MBIM_CTL' ] || { echo 'ERROR|gnm_usb_mbim_ctl.sh missing.'; exit 2; }; sh '$MBIM_CTL' enable"
            "NCM" -> "[ -x '$NCM_CTL' ] || { echo 'ERROR|gnm_usb_ncm_ctl.sh missing.'; exit 2; }; sh '$NCM_CTL' enable"
            else -> "[ -x '$NCM_CTL' ] || { echo 'ERROR|gnm_usb_ncm_ctl.sh missing.'; exit 2; }; sh '$NCM_CTL' disable"
        }
        val res = RootShell.run(cmd, timeoutSecs = 35)
        parseCtlMsg(res, "USB protocol switch ($protocol) returned exit ${res.exitCode}.")
    }

    suspend fun setUsbTetheringKeepProtocol(enable: Boolean): String = withContext(Dispatchers.IO) {
        val pref = getPreferredProtocol()
        if (enable) {
            setUsbProtocol(pref)
        } else {
            val cmd = when (pref) {
                "MBIM" -> "[ -x '$MBIM_CTL' ] && sh '$MBIM_CTL' stop || svc usb setFunctions mtp 2>/dev/null"
                "NCM" -> "[ -x '$NCM_CTL' ] && sh '$NCM_CTL' stop || svc usb setFunctions mtp 2>/dev/null"
                else -> "svc usb setFunctions mtp 2>/dev/null || setprop sys.usb.config mtp,adb 2>/dev/null; echo 'OK|USB Tethering off (MTP active). Next toggle will use RNDIS.'"
            }
            val res = RootShell.run(cmd, timeoutSecs = 20)
            parseCtlMsg(res, "USB Tethering disabled (kept preferred protocol $pref).")
        }
    }

    suspend fun setNcmMode(enable: Boolean): String = setUsbProtocol(if (enable) "NCM" else "RNDIS")

    suspend fun setNcmQmult(qmult: Int, reapply: Boolean = true): String = withContext(Dispatchers.IO) {
        val safe = qmult.coerceIn(1, 16)
        val re = if (reapply) "1" else "0"
        val res = RootShell.run(
            "[ -x '$NCM_CTL' ] || { echo 'ERROR|gnm_usb_ncm_ctl.sh missing.'; exit 2; }; sh '$NCM_CTL' set-qmult $safe $re",
            timeoutSecs = 25
        )
        parseCtlMsg(res, "NCM qmult update returned exit ${res.exitCode}.")
    }

    suspend fun setNcmAggUs(aggUs: Int): String = withContext(Dispatchers.IO) {
        val safe = aggUs.coerceIn(0, 10000)
        val res = RootShell.run(
            "[ -x '$NCM_CTL' ] || { echo 'ERROR|gnm_usb_ncm_ctl.sh missing.'; exit 2; }; sh '$NCM_CTL' set-agg-us $safe"
        )
        parseCtlMsg(res, "NCM agg_us update returned exit ${res.exitCode}.")
    }

    suspend fun setNcmMaxNtb(bytes: Int): String = withContext(Dispatchers.IO) {
        val safe = bytes.coerceIn(2048, 61440)
        val res = RootShell.run(
            "[ -x '$NCM_CTL' ] || { echo 'ERROR|gnm_usb_ncm_ctl.sh missing.'; exit 2; }; sh '$NCM_CTL' set-max-ntb $safe"
        )
        parseCtlMsg(res, "NCM max_ntb_size update returned exit ${res.exitCode}.")
    }

    suspend fun setNcmQdisc(qdisc: String): String = withContext(Dispatchers.IO) {
        val allowed = setOf("fq_codel", "fq_pie", "cake", "pfifo_fast")
        val safe = if (qdisc in allowed) qdisc else "fq_codel"
        val res = RootShell.run(
            "[ -x '$NCM_CTL' ] || { echo 'ERROR|gnm_usb_ncm_ctl.sh missing.'; exit 2; }; sh '$NCM_CTL' set-qdisc $safe"
        )
        parseCtlMsg(res, "NCM qdisc update returned exit ${res.exitCode}.")
    }

    suspend fun setMbimExtVersion(ver: String, reapply: Boolean = true): String = withContext(Dispatchers.IO) {
        val allowed = setOf("0x0100", "0x0200", "0x0300", "0x0400")
        val safe = if (ver in allowed) ver else "0x0400"
        val re = if (reapply) "1" else "0"
        val res = RootShell.run(
            "[ -x '$MBIM_CTL' ] || { echo 'ERROR|gnm_usb_mbim_ctl.sh missing.'; exit 2; }; sh '$MBIM_CTL' set-ext-ver $safe $re",
            timeoutSecs = 35
        )
        parseCtlMsg(res, "MBIMEx version update returned exit ${res.exitCode}.")
    }

    suspend fun setMbimAggUs(aggUs: Int): String = withContext(Dispatchers.IO) {
        val safe = aggUs.coerceIn(0, 10000)
        val res = RootShell.run(
            "[ -x '$MBIM_CTL' ] || { echo 'ERROR|gnm_usb_mbim_ctl.sh missing.'; exit 2; }; sh '$MBIM_CTL' set-agg-us $safe"
        )
        parseCtlMsg(res, "MBIM agg_us update returned exit ${res.exitCode}.")
    }

    suspend fun setMbimMaxNtb(bytes: Int): String = withContext(Dispatchers.IO) {
        val safe = bytes.coerceIn(2048, 61440)
        val res = RootShell.run(
            "[ -x '$MBIM_CTL' ] || { echo 'ERROR|gnm_usb_mbim_ctl.sh missing.'; exit 2; }; sh '$MBIM_CTL' set-max-ntb $safe"
        )
        parseCtlMsg(res, "MBIM max_ntb_size update returned exit ${res.exitCode}.")
    }

    suspend fun resetMbimSmsSync(): String = withContext(Dispatchers.IO) {
        val res = RootShell.run(
            "[ -x '$MBIM_CTL' ] || { echo 'ERROR|gnm_usb_mbim_ctl.sh missing.'; exit 2; }; sh '$MBIM_CTL' reset-sms-sync"
        )
        parseCtlMsg(res, "MBIM SMS reset returned exit ${res.exitCode}.")
    }

    suspend fun setRawPassthrough(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val res = RootShell.run(
            "[ -x '$MBIM_CTL' ] || { echo 'ERROR|gnm_usb_mbim_ctl.sh missing.'; exit 2; }; sh '$MBIM_CTL' set-raw-mode $v",
            timeoutSecs = 25
        )
        parseCtlMsg(res, "Raw passthrough toggle returned exit ${res.exitCode}.")
    }

    suspend fun setMbimFastpath(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val res = RootShell.run(
            "[ -x '$MBIM_CTL' ] || { echo 'ERROR|gnm_usb_mbim_ctl.sh missing.'; exit 2; }; sh '$MBIM_CTL' set-fastpath $v"
        )
        parseCtlMsg(res, "MBIM fast-path toggle returned exit ${res.exitCode}.")
    }

    suspend fun setNcmFastpath(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val res = RootShell.run(
            "[ -x '$NCM_CTL' ] || { echo 'ERROR|gnm_usb_ncm_ctl.sh missing.'; exit 2; }; sh '$NCM_CTL' set-fastpath $v"
        )
        parseCtlMsg(res, "NCM fast-path toggle returned exit ${res.exitCode}.")
    }

    suspend fun setRndisTuning(dlPkt: Int, ulPkt: Int, gso: Boolean, qmult: Int): String = withContext(Dispatchers.IO) {
        val safeDl = dlPkt.coerceIn(1, 36)
        val safeUl = ulPkt.coerceIn(1, 28) // 28*2048=57344B < MTK mtu3 GPD_BUF_SIZE=65532B
        val safeGso = if (gso) 1 else 0
        val safeQ = qmult.coerceIn(1, 16)
        val cmd = """
            mkdir -p '$STATE_DIR'
            printf 'dl_max_pkt=$safeDl\nul_max_pkt=$safeUl\nrndis_gso=$safeGso\ntx_wakeup_threshold=32\nqmult=$safeQ\n' > '$RNDIS_CONF'
            [ -w /sys/module/usb_f_rndis/parameters/rndis_dl_max_pkt_per_xfer ] && echo $safeDl > /sys/module/usb_f_rndis/parameters/rndis_dl_max_pkt_per_xfer 2>/dev/null || true
            [ -w /sys/module/usb_f_rndis/parameters/rndis_ul_max_pkt_per_xfer ] && echo $safeUl > /sys/module/usb_f_rndis/parameters/rndis_ul_max_pkt_per_xfer 2>/dev/null || true
            [ -w /sys/module/u_ether/parameters/rndis_gso ] && echo $safeGso > /sys/module/u_ether/parameters/rndis_gso 2>/dev/null || true
            [ -w /config/usb_gadget/g1/functions/rndis.gs4/qmult ] && echo $safeQ > /config/usb_gadget/g1/functions/rndis.gs4/qmult 2>/dev/null || true
            echo "OK|Saved RNDIS tuning: DL=$safeDl UL=$safeUl GSO=$safeGso qmult=$safeQ (applies fully on next RNDIS bind)."
        """.trimIndent()
        val res = RootShell.run(cmd)
        parseCtlMsg(res, "RNDIS tuning saved.")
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
        // Respect sticky preferred protocol (MBIM / NCM) before falling back to RNDIS!
        val pref = getPreferredProtocol()
        if (pref == "MBIM" || pref == "NCM") {
            return@withContext setUsbProtocol(pref)
        }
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
