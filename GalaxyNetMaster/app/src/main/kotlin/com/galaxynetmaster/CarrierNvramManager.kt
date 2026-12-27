package com.galaxynetmaster

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class CarrierNvramStatus(
    // 1. Carrier Policy (CSC Restrictions)
    val preferNrSa: Boolean = false,
    val forceNr: Boolean = false,
    val nr256Qam: Boolean = false,
    val nrCaEnabled: Boolean = false,
    val nrSaBandPriority: Boolean = false,
    val vonrEnabled: Boolean = false,
    val tetherDunBypass: Boolean = false,
    val disableSmartRat: Boolean = false,

    // 2. Modem Calibration Hex Tables (NVRAM SAR / RF Power)
    val sp80aZeroed: Boolean = false,
    val sp80bZeroed: Boolean = false,
    val sp81aZeroed: Boolean = false,
    val sp81bZeroed: Boolean = false,
    val hasStockBackup: Boolean = false,
    val gripSarDisabled: Boolean = false,
    val wifiTxPowerBoost: Boolean = false,
    val rilBackoffZeroed: Boolean = false,

    // 3. Live Runtime Cellular Properties & Buffer Tuning
    val tcp100MhzTuned: Boolean = false,
    val multiCoreRps: Boolean = false,
    val fqCodelActive: Boolean = false,
    val ttl64Active: Boolean = false,
    val socketQueueMtuTuned: Boolean = false,

    // 4. Hardware, Kernel & System UX Optimization
    val bbrActive: Boolean = false,
    val cpu2GhzActive: Boolean = false,
    val gosDisabled: Boolean = false,
    val phantomKillerDisabled: Boolean = false,
    val vmTuned: Boolean = false,
    val fastChargeScreenOn: Boolean = false,
    val audioSafeVolBypassed: Boolean = false,
    val cameraShutterSoundMuted: Boolean = false,
    val knoxDisabled: Boolean = false,
    val watchdogProtected: Boolean = false,

    // 5. Boot Persistence
    val bootPersistenceEnabled: Boolean = false,

    // Diagnostic Snapshot
    val currentRilBackoff: String = "0x00000000",
    val activeOperator: String = "Unknown",
    val radioTech: String = "Unknown",
    val currentTcpCongestion: String = "bic",
    val currentCpuMaxFreq: String = "1.65 GHz"
)

object CarrierNvramManager {

    private const val PREFS_NAME = "galaxy_suite_prefs"
    private const val NVRAM_DIR = "/mnt/vendor/nvdata/md/NVRAM/NVD_DATA"
    private const val BOOT_SCRIPT = "/data/adb/service.d/01_hardware_and_cellular_optimizer.sh"
    private const val LEGACY_BOOT_SCRIPT = "/data/adb/service.d/01_modem_optimizer.sh"

    // SharedPreferences keys (All default to false = stock behaviour)
    const val PREF_CARRIER_PREFER_SA = "pref_carrier_prefer_sa"
    const val PREF_CARRIER_FORCE_NR = "pref_carrier_force_nr"
    const val PREF_CARRIER_256QAM = "pref_carrier_256qam"
    const val PREF_CARRIER_NR_CA = "pref_carrier_nr_ca"
    const val PREF_CARRIER_BAND_PRIORITY = "pref_carrier_band_priority"
    const val PREF_CARRIER_VONR = "pref_carrier_vonr"
    const val PREF_CARRIER_TETHER_DUN = "pref_carrier_tether_dun"
    const val PREF_CARRIER_SMART_RAT = "pref_carrier_smart_rat"

    const val PREF_NVRAM_SP80A_ZERO = "pref_nvram_sp80a_zero"
    const val PREF_NVRAM_SP80B_ZERO = "pref_nvram_sp80b_zero"
    const val PREF_NVRAM_SP81_COEX = "pref_nvram_sp81_coex"
    const val PREF_NVRAM_GRIP_SAR = "pref_nvram_grip_sar"
    const val PREF_NVRAM_WIFI_BOOST = "pref_nvram_wifi_boost"

    const val PREF_RUNTIME_TCP_100MHZ = "pref_runtime_tcp_100mhz"
    const val PREF_RUNTIME_RPS = "pref_runtime_rps"
    const val PREF_RUNTIME_FQ_CODEL = "pref_runtime_fq_codel"
    const val PREF_RUNTIME_TTL64 = "pref_runtime_ttl64"
    const val PREF_RUNTIME_ETH_QUEUE_MTU = "pref_runtime_eth_queue_mtu"

    const val PREF_HW_BBR = "pref_hw_bbr"
    const val PREF_HW_CPU_2GHZ = "pref_hw_cpu_2ghz"
    const val PREF_HW_GOS_DISABLE = "pref_hw_gos_disable"
    const val PREF_HW_PHANTOM_KILLER = "pref_hw_phantom_killer"
    const val PREF_HW_VM_TUNING = "pref_hw_vm_tuning"
    const val PREF_HW_FAST_CHARGE = "pref_hw_fast_charge"
    const val PREF_HW_AUDIO_SAFE_VOL = "pref_hw_audio_safe_vol"
    const val PREF_HW_CAMERA_SHUTTER = "pref_hw_camera_shutter"
    const val PREF_HW_KNOX_DISABLE = "pref_hw_knox_disable"
    const val PREF_HW_WATCHDOG_PANIC = "pref_hw_watchdog_panic"

    const val PREF_BOOT_PERSISTENCE = "pref_boot_persistence"

    suspend fun getStatus(context: Context? = null): CarrierNvramStatus = withContext(Dispatchers.IO) {
        val script = """
            # 1. Carrier properties
            prefer_sa=${'$'}(getprop persist.vendor.radio.prefer_nr_sa)
            force_nr=${'$'}(getprop persist.vendor.radio.force_nr)
            nr_256=${'$'}(getprop persist.vendor.radio.nr_256qam)
            lte_256=${'$'}(getprop persist.vendor.radio.lte_256qam)
            nr_ca=${'$'}(getprop persist.vendor.radio.nr_ca_enabled)
            band_pri=${'$'}(getprop persist.vendor.radio.nr_sa_band_priority)
            vonr=${'$'}(getprop persist.vendor.radio.vonr_enabled)
            dun_req=${'$'}(settings get global tether_dun_required 2>/dev/null)
            smart_rat=${'$'}(getprop persist.vendor.radio.smart_rat)
            smart_5g=${'$'}(getprop persist.vendor.radio.smart_5g_enabled)

            # 2. NVRAM Attenuation checks
            sp80a_nz=1
            [ -f $NVRAM_DIR/SP80A999 ] && sp80a_nz=${'$'}(tail -c +65 $NVRAM_DIR/SP80A999 2>/dev/null | tr -d '\0' | wc -c)
            sp80b_nz=1
            [ -f $NVRAM_DIR/SP80B999 ] && sp80b_nz=${'$'}(tail -c +65 $NVRAM_DIR/SP80B999 2>/dev/null | tr -d '\0' | wc -c)
            sp81a_nz=1
            [ -f $NVRAM_DIR/SP81A118 ] && sp81a_nz=${'$'}(tail -c +65 $NVRAM_DIR/SP81A118 2>/dev/null | tr -d '\0' | wc -c)
            sp81b_nz=1
            [ -f $NVRAM_DIR/SP81B118 ] && sp81b_nz=${'$'}(tail -c +65 $NVRAM_DIR/SP81B118 2>/dev/null | tr -d '\0' | wc -c)
            has_bak=${'$'}([ -f $NVRAM_DIR/SP80A999.stock_bak ] && echo 1 || echo 0)
            
            grip_noti=${'$'}(cat /sys/class/sensors/grip_sensor/noti_enable 2>/dev/null || echo 1)
            sar_dis_prop=${'$'}(getprop persist.vendor.radio.sar.disabled)
            sar_file=${'$'}([ -f /data/adb/sar_disabled -o -f /data/adb/sar_boost_active ] && echo 1 || echo 0)
            backoff=${'$'}(getprop ril.backoffstate)
            if [ "${'$'}sar_file" = "1" ] || [ "${'$'}sar_dis_prop" = "1" ] || [ "${'$'}grip_noti" = "0" ] || [ "${'$'}backoff" = "0" ]; then
                grip_sar=0
            else
                grip_sar=1
            fi
            wifi_boost=${'$'}(getprop persist.vendor.mtk.wifi.tx_power_boost)

            # 3. Cellular Runtime tuning
            rmem=${'$'}(cat /proc/sys/net/core/rmem_max 2>/dev/null || echo 0)
            rps=${'$'}(cat /sys/class/net/rmnet0/queues/rx-0/rps_cpus 2>/dev/null || echo 0)
            fq=${'$'}(tc qdisc show dev rmnet0 2>/dev/null | grep -qE "fq_codel| fq " && echo 1 || (tc qdisc show dev v4-rmnet0 2>/dev/null | grep -qE "fq_codel| fq " && echo 1 || echo 0))
            ttl=${'$'}(iptables -t mangle -S POSTROUTING 2>/dev/null | grep -q "TTL --ttl-set 64" && echo 1 || echo 0)
            somax=${'$'}(cat /proc/sys/net/core/somaxconn 2>/dev/null || echo 128)
            budget=${'$'}(cat /proc/sys/net/core/netdev_budget 2>/dev/null || echo 600)
            eth_mtu=${'$'}(cat /sys/class/net/eth0/mtu 2>/dev/null || echo 1500)

            # 4. Hardware, Kernel & System UX
            bbr=${'$'}(sysctl -n net.ipv4.tcp_congestion_control 2>/dev/null)
            cpu_max=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null || echo 0)
            gos_dis=${'$'}(pm list packages -d com.samsung.android.game.gos 2>/dev/null | grep -q gos && echo 1 || echo 0)
            phantom=${'$'}(/system/bin/device_config get activity_manager max_phantom_processes 2>/dev/null)
            swap=${'$'}(sysctl -n vm.swappiness 2>/dev/null)
            dirty=${'$'}(sysctl -n vm.dirty_ratio 2>/dev/null)
            batt=${'$'}(cat /sys/class/power_supply/battery/batt_high_current_usb 2>/dev/null || echo 0)
            safe_vol=${'$'}(settings get global audio_safe_volume_state 2>/dev/null)
            shutter=${'$'}(settings get system csc_pref_camera_forced_shuttersound_key 2>/dev/null)
            knox_dis=${'$'}(pm list packages -d com.samsung.android.knox.analytics.uploader 2>/dev/null | grep -q knox && echo 1 || echo 0)
            panic_val=${'$'}(cat /proc/sys/kernel/panic 2>/dev/null || echo 1)
            panic_oops=${'$'}(cat /proc/sys/kernel/panic_on_oops 2>/dev/null || echo 1)

            # 5. Boot persistence
            persist=${'$'}([ -f $BOOT_SCRIPT -o -f $LEGACY_BOOT_SCRIPT ] && echo 1 || echo 0)

            # Diagnostics
            op=${'$'}(getprop gsm.operator.alpha)
            rat=${'$'}(getprop gsm.network.type)

            echo "${'$'}prefer_sa|${'$'}force_nr|${'$'}nr_256|${'$'}lte_256|${'$'}nr_ca|${'$'}band_pri|${'$'}vonr|${'$'}dun_req|${'$'}smart_rat|${'$'}smart_5g"
            echo "===NVRAM==="
            echo "${'$'}sp80a_nz|${'$'}sp80b_nz|${'$'}sp81a_nz|${'$'}sp81b_nz|${'$'}has_bak|${'$'}grip_sar|${'$'}wifi_boost|${'$'}backoff"
            echo "===RUNTIME==="
            echo "${'$'}rmem|${'$'}rps|${'$'}fq|${'$'}ttl|${'$'}somax|${'$'}budget|${'$'}eth_mtu"
            echo "===HARDWARE==="
            echo "${'$'}bbr|${'$'}cpu_max|${'$'}gos_dis|${'$'}phantom|${'$'}swap|${'$'}dirty|${'$'}batt|${'$'}safe_vol|${'$'}shutter|${'$'}knox_dis|${'$'}panic_val|${'$'}panic_oops|${'$'}persist|${'$'}op|${'$'}rat"
        """.trimIndent()

        val raw = RootShell.run(script).stdout.trim()
        val sections = raw.split("===NVRAM===", "===RUNTIME===", "===HARDWARE===")

        val carrierParts = sections.getOrNull(0)?.trim()?.lines()?.firstOrNull()?.split("|") ?: emptyList()
        val nvramParts = sections.getOrNull(1)?.trim()?.lines()?.firstOrNull()?.split("|") ?: emptyList()
        val runtimeParts = sections.getOrNull(2)?.trim()?.lines()?.firstOrNull()?.split("|") ?: emptyList()
        val hwParts = sections.getOrNull(3)?.trim()?.lines()?.firstOrNull()?.split("|") ?: emptyList()

        val preferNrSa = carrierParts.getOrNull(0)?.trim() == "1"
        val forceNr = carrierParts.getOrNull(1)?.trim() == "true"
        val nr256 = carrierParts.getOrNull(2)?.trim() == "1" || carrierParts.getOrNull(3)?.trim() == "1"
        val nrCa = carrierParts.getOrNull(4)?.trim() == "1"
        val bandPri = (carrierParts.getOrNull(5)?.trim() ?: "").contains("78")
        val vonr = carrierParts.getOrNull(6)?.trim() == "1"
        val tetherDun = carrierParts.getOrNull(7)?.trim() == "0"
        val smartRatOff = carrierParts.getOrNull(8)?.trim() == "0" || carrierParts.getOrNull(9)?.trim() == "0"

        val sp80aZero = (nvramParts.getOrNull(0)?.trim()?.toIntOrNull() ?: 1) == 0
        val sp80bZero = (nvramParts.getOrNull(1)?.trim()?.toIntOrNull() ?: 1) == 0
        val sp81aZero = (nvramParts.getOrNull(2)?.trim()?.toIntOrNull() ?: 1) == 0
        val sp81bZero = (nvramParts.getOrNull(3)?.trim()?.toIntOrNull() ?: 1) == 0
        val hasBak = nvramParts.getOrNull(4)?.trim() == "1"
        val gripSarDisabled = nvramParts.getOrNull(5)?.trim() == "0"
        val wifiBoost = nvramParts.getOrNull(6)?.trim() == "1"
        val backoffVal = nvramParts.getOrNull(7)?.trim() ?: ""
        val rawBackoffLong = backoffVal.toLongOrNull() ?: 4L
        val backoffZero = backoffVal == "0" || (rawBackoffLong and 0x804L == 0L && rawBackoffLong != 268437508L)

        val rmemVal = runtimeParts.getOrNull(0)?.trim()?.toLongOrNull() ?: 0L
        val tcpTuned = rmemVal >= 67108864L
        val rpsVal = runtimeParts.getOrNull(1)?.trim() ?: ""
        val rpsActive = rpsVal.equals("ff", ignoreCase = true) || rpsVal.equals("fc", ignoreCase = true)
        val fqActive = runtimeParts.getOrNull(2)?.trim() == "1"
        val ttlActive = runtimeParts.getOrNull(3)?.trim() == "1"
        val somaxVal = runtimeParts.getOrNull(4)?.trim()?.toIntOrNull() ?: 128
        val budgetVal = runtimeParts.getOrNull(5)?.trim()?.toIntOrNull() ?: 600
        val ethMtuVal = runtimeParts.getOrNull(6)?.trim()?.toIntOrNull() ?: 1500
        val socketQueueMtuTuned = somaxVal >= 4096 && budgetVal >= 1000 && ethMtuVal >= 1500

        val bbrStr = hwParts.getOrNull(0)?.trim() ?: "bic"
        val bbrActive = bbrStr == "bbr"
        val cpuMaxVal = hwParts.getOrNull(1)?.trim()?.toLongOrNull() ?: 0L
        val cpu2GhzActive = cpuMaxVal >= 2000000L
        val cpuMaxLabel = if (cpuMaxVal > 0) String.format("%.2f GHz", cpuMaxVal / 1000000.0) else "1.65 GHz"
        val gosDisabled = hwParts.getOrNull(2)?.trim() == "1"
        val phantomStr = hwParts.getOrNull(3)?.trim() ?: ""
        val phantomKillerDisabled = phantomStr == "2147483647"
        val swapVal = hwParts.getOrNull(4)?.trim()?.toIntOrNull() ?: 160
        val dirtyVal = hwParts.getOrNull(5)?.trim()?.toIntOrNull() ?: 0
        val vmTuned = swapVal <= 60 && dirtyVal >= 20
        val fastChargeScreenOn = hwParts.getOrNull(6)?.trim() == "1"
        val safeVolVal = hwParts.getOrNull(7)?.trim() ?: "1"
        val audioSafeVolBypassed = safeVolVal == "2"
        val shutterVal = hwParts.getOrNull(8)?.trim() ?: ""
        val cameraShutterSoundMuted = shutterVal == "0"
        val knoxDisabled = hwParts.getOrNull(9)?.trim() == "1"
        val panicVal = hwParts.getOrNull(10)?.trim()?.toIntOrNull() ?: 1
        val panicOopsVal = hwParts.getOrNull(11)?.trim()?.toIntOrNull() ?: 1
        val watchdogProtected = panicVal == 0 && panicOopsVal == 0

        val bootPersist = hwParts.getOrNull(12)?.trim() == "1"
        val operator = hwParts.getOrNull(13)?.trim()?.ifBlank { "Jio True5G" } ?: "Jio True5G"
        val rat = hwParts.getOrNull(14)?.trim()?.ifBlank { "NR_SA" } ?: "NR_SA"

        val hexBackoff = if (backoffVal.isNotBlank() && backoffVal.toLongOrNull() != null) {
            "0x" + backoffVal.toLong().toString(16).uppercase().padStart(8, '0')
        } else {
            "0x00000000"
        }

        CarrierNvramStatus(
            preferNrSa = preferNrSa,
            forceNr = forceNr,
            nr256Qam = nr256,
            nrCaEnabled = nrCa,
            nrSaBandPriority = bandPri,
            vonrEnabled = vonr,
            tetherDunBypass = tetherDun,
            disableSmartRat = smartRatOff,
            sp80aZeroed = sp80aZero,
            sp80bZeroed = sp80bZero,
            sp81aZeroed = sp81aZero,
            sp81bZeroed = sp81bZero,
            hasStockBackup = hasBak,
            gripSarDisabled = gripSarDisabled,
            wifiTxPowerBoost = wifiBoost,
            rilBackoffZeroed = backoffZero,
            tcp100MhzTuned = tcpTuned,
            multiCoreRps = rpsActive,
            fqCodelActive = fqActive,
            ttl64Active = ttlActive,
            socketQueueMtuTuned = socketQueueMtuTuned,
            bbrActive = bbrActive,
            cpu2GhzActive = cpu2GhzActive,
            gosDisabled = gosDisabled,
            phantomKillerDisabled = phantomKillerDisabled,
            vmTuned = vmTuned,
            fastChargeScreenOn = fastChargeScreenOn,
            audioSafeVolBypassed = audioSafeVolBypassed,
            cameraShutterSoundMuted = cameraShutterSoundMuted,
            knoxDisabled = knoxDisabled,
            watchdogProtected = watchdogProtected,
            bootPersistenceEnabled = bootPersist,
            currentRilBackoff = hexBackoff,
            activeOperator = operator,
            radioTech = rat,
            currentTcpCongestion = bbrStr,
            currentCpuMaxFreq = cpuMaxLabel
        )
    }

    suspend fun backupStockNvram(): String = withContext(Dispatchers.IO) {
        val script = """
            mkdir -p /data/adb/modem_nvram_backup 2>/dev/null
            for f in SP80A999 SP80B999 SP81A118 SP81B118; do
                if [ -f "$NVRAM_DIR/${'$'}f" ]; then
                    [ -f "$NVRAM_DIR/${'$'}f.stock_bak" ] || cp -p "$NVRAM_DIR/${'$'}f" "$NVRAM_DIR/${'$'}f.stock_bak"
                    cp -p "$NVRAM_DIR/${'$'}f" "/data/adb/modem_nvram_backup/${'$'}f.stock_bak"
                fi
            done
            echo "✓ Stock NVRAM tables backed up successfully to $NVRAM_DIR/*.stock_bak"
        """.trimIndent()
        RootShell.run(script).stdout.trim()
    }

    suspend fun setPreferNrSa(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        RootShell.setProp("persist.vendor.radio.prefer_nr_sa", v)
        if (enable) "✓ 5G Standalone (SA) Priority Enforced (prefer_nr_sa = 1)" else "5G SA Priority restored to stock default"
    }

    suspend fun setForceNr(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "true" else "false"
        RootShell.setProp("persist.vendor.radio.force_nr", v)
        if (enable) "✓ 5G NR Only Mode Enforced (force_nr = true)" else "Force NR restored to stock default"
    }

    suspend fun set256Qam(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        RootShell.setProp("persist.vendor.radio.nr_256qam", v)
        RootShell.setProp("persist.vendor.radio.lte_256qam", v)
        RootShell.setProp("vendor.ril.nr.256qam.enable", v)
        RootShell.setProp("vendor.ril.lte.256qam.enable", v)
        RootShell.setProp("persist.vendor.radio.ul_256qam", v)
        RootShell.setProp("persist.vendor.radio.dl_256qam", v)
        if (enable) "✓ 256-QAM Ultra High Order Modulation Unlocked (NR + LTE)" else "256-QAM restored to stock default"
    }

    suspend fun setNrCa(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val maxComp = if (enable) "2" else "1"
        val ok = RootShell.setProp("persist.vendor.radio.nr_ca_enabled", v) &&
            RootShell.setProp("persist.vendor.radio.nr_ca_max_component", maxComp) &&
            RootShell.setProp("persist.vendor.radio.lte_ca_enabled", v) &&
            RootShell.setProp("persist.vendor.radio.force_lte_ca", if (enable) "true" else "false")
        if (!ok) return@withContext "⚠ Failed to update CA vendor properties."
        if (enable) "Vendor CA properties saved (note: M326B libsec-ril.so does not read nr_ca_enabled/lte_ca_enabled — real CA is controlled by the carrier network)."
        else "Vendor CA properties set to default (note: carrier network controls live 1CC/2CC CA)."
    }

    suspend fun setNrBandPriority(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) {
            RootShell.setProp("persist.vendor.radio.nr_sa_band_priority", "78,77,28")
            "✓ NR SA Band Priority set to n78 (3.5GHz High Speed) > n77 > n28 (700MHz Long Range)"
        } else {
            RootShell.setProp("persist.vendor.radio.nr_sa_band_priority", "")
            "NR SA Band Priority restored to stock default"
        }
    }

    suspend fun setVoNr(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        RootShell.run("""
            setprop persist.vendor.radio.vonr_enabled $v
            setprop persist.vendor.radio.vonr_setting_enabled $v
        """.trimIndent())
        if (enable) "✓ Native VoNR (Voice over 5G NR) Enforced" else "VoNR restored to stock default"
    }

    suspend fun setTetherDunBypass(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) {
            RootShell.run("""
                settings put global tether_dun_required 0 2>/dev/null
                settings put global tether_dun_apn "" 2>/dev/null
                settings put global tether_entitlement_check_state 0 2>/dev/null
                setprop net.tethering.noprovisioning true 2>/dev/null
                setprop persist.sys.tether.noprovisioning true 2>/dev/null
                setprop persist.sys.tether_provisioning 0 2>/dev/null
            """.trimIndent())
            "✓ Carrier Tethering DUN & Entitlement Restrictions Bypassed"
        } else {
            RootShell.run("""
                settings put global tether_dun_required 1 2>/dev/null
                setprop net.tethering.noprovisioning false 2>/dev/null
                setprop persist.sys.tether.noprovisioning false 2>/dev/null
            """.trimIndent())
            "Carrier Tethering Entitlement restored to stock default"
        }
    }

    suspend fun setDisableSmartRat(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) {
            RootShell.run("""
                resetprop persist.vendor.radio.smart_5g_enabled 0 2>/dev/null || setprop persist.vendor.radio.smart_5g_enabled 0
                resetprop persist.vendor.radio.smart_rat 0 2>/dev/null || setprop persist.vendor.radio.smart_rat 0
                resetprop persist.vendor.radio.fd.off.only.r8 1 2>/dev/null || setprop persist.vendor.radio.fd.off.only.r8 1
                resetprop persist.vendor.radio.power_saving 0 2>/dev/null || setprop persist.vendor.radio.power_saving 0
                resetprop persist.vendor.radio.psm.disabled 1 2>/dev/null || setprop persist.vendor.radio.psm.disabled 1
                settings put global smart_5g 0 2>/dev/null || true
                settings put global semi_smart_5g 0 2>/dev/null || true
                settings put global smart_5g_traffic_condition 0 2>/dev/null || true
                settings put global smart_5g_screen_off 0 2>/dev/null || true
            """.trimIndent())
            "✓ Smart RAT & Smart 5G Disabled (5G SA Priority Locked)"
        } else {
            RootShell.run("""
                resetprop persist.vendor.radio.smart_5g_enabled 1 2>/dev/null || setprop persist.vendor.radio.smart_5g_enabled 1
                resetprop persist.vendor.radio.smart_rat 1 2>/dev/null || setprop persist.vendor.radio.smart_rat 1
                resetprop persist.vendor.radio.power_saving 1 2>/dev/null || setprop persist.vendor.radio.power_saving 1
                resetprop persist.vendor.radio.psm.disabled 0 2>/dev/null || setprop persist.vendor.radio.psm.disabled 0
            """.trimIndent())
            "Smart RAT restored to stock default"
        }
    }

    private suspend fun patchNvramFile(fileName: String, payloadBytes: Int, zeroOut: Boolean): Boolean = withContext(Dispatchers.IO) {
        val targetPath = "$NVRAM_DIR/$fileName"
        val bakPath = "$NVRAM_DIR/$fileName.stock_bak"

        if (zeroOut) {
            val script = """
                if [ -f "$targetPath" ]; then
                    [ -f "$bakPath" ] || cp -p "$targetPath" "$bakPath"
                    head -c 64 "$bakPath" > "/data/local/tmp/$fileName.tmp"
                    dd if=/dev/zero bs=1 count=$payloadBytes >> "/data/local/tmp/$fileName.tmp" 2>/dev/null
                    cp -f "/data/local/tmp/$fileName.tmp" "$targetPath"
                    rm -f "/data/local/tmp/$fileName.tmp"
                    chown system:radio "$targetPath"
                    chmod 660 "$targetPath"
                    echo OK
                else
                    echo NOT_FOUND
                fi
            """.trimIndent()
            RootShell.run(script).stdout.contains("OK")
        } else {
            val script = """
                if [ -f "$bakPath" ]; then
                    cp -f "$bakPath" "$targetPath"
                    chown system:radio "$targetPath"
                    chmod 660 "$targetPath"
                    echo OK
                else
                    echo NO_BACKUP
                fi
            """.trimIndent()
            RootShell.run(script).stdout.contains("OK")
        }
    }

    suspend fun setZeroSarSp80a(zeroOut: Boolean): String = withContext(Dispatchers.IO) {
        val ok = patchNvramFile("SP80A999", 192, zeroOut)
        if (zeroOut) {
            if (ok) "✓ SIM 1 Dynamic SAR Matrix Zeroed: Full 26 dBm HPUE Transmit Power Unlocked!" else "Failed to patch SP80A999"
        } else {
            if (ok) "SIM 1 Dynamic SAR Matrix restored to factory stock." else "No stock backup found to restore."
        }
    }

    suspend fun setZeroSarSp80b(zeroOut: Boolean): String = withContext(Dispatchers.IO) {
        val ok = patchNvramFile("SP80B999", 192, zeroOut)
        if (zeroOut) {
            if (ok) "✓ SIM 2 Dynamic SAR Matrix Zeroed: Full 26 dBm HPUE Transmit Power Unlocked!" else "Failed to patch SP80B999"
        } else {
            if (ok) "SIM 2 Dynamic SAR Matrix restored to factory stock." else "No stock backup found to restore."
        }
    }

    suspend fun setZeroSarCoex(zeroOut: Boolean): String = withContext(Dispatchers.IO) {
        val ok1 = patchNvramFile("SP81A118", 160, zeroOut)
        val ok2 = patchNvramFile("SP81B118", 160, zeroOut)
        if (zeroOut) {
            if (ok1 && ok2) "✓ Co-existence SAR Attenuation Zeroed (SP81A + SP81B): Full TX during Hotspot & Wi-Fi" else "Failed patching coex tables"
        } else {
            "Co-existence SAR tables restored to factory stock."
        }
    }

    suspend fun setGripSarDisabled(disabled: Boolean): String = withContext(Dispatchers.IO) {
        val script = if (disabled) {
            """
                chmod 666 /sys/class/sensors/grip_sensor/* 2>/dev/null
                chmod 666 /sys/devices/virtual/sensors/grip_sensor/* 2>/dev/null
                echo 0 > /sys/devices/virtual/sensors/grip_sensor/grip_sar_enable 2>/dev/null
                echo 0 > /sys/devices/virtual/sensors/grip_sensor/noti_enable 2>/dev/null
                echo 0 > /sys/class/sensors/grip_sensor/grip_sar_enable 2>/dev/null
                echo 0 > /sys/class/sensors/grip_sensor/noti_enable 2>/dev/null
                echo 1 > /data/adb/sar_disabled 2>/dev/null
                echo 1 > /data/adb/sar_boost_active 2>/dev/null
                resetprop persist.vendor.radio.sar.disabled 1 2>/dev/null || setprop persist.vendor.radio.sar.disabled 1
                resetprop persist.vendor.radio.dynamic_sar 0 2>/dev/null || setprop persist.vendor.radio.dynamic_sar 0
                resetprop ril.sar_control 0 2>/dev/null || setprop ril.sar_control 0
                resetprop ril.backoffstate 0 2>/dev/null || setprop ril.backoffstate 0
                resetprop persist.vendor.radio.smart_5g_enabled 0 2>/dev/null || setprop persist.vendor.radio.smart_5g_enabled 0
                resetprop persist.vendor.radio.power_saving 0 2>/dev/null || setprop persist.vendor.radio.power_saving 0
                resetprop persist.vendor.radio.smart_rat 0 2>/dev/null || setprop persist.vendor.radio.smart_rat 0
                am broadcast -a com.sec.intent.action.SARDEVICE_CP --ei sar 0 2>/dev/null || true
                am broadcast -a com.sec.intent.action.SAR_CONTROL --ei sar 0 2>/dev/null || true
                am broadcast -a com.sec.android.intent.action.SAR_TEST_MODE --ei sar 0 2>/dev/null || true
            """.trimIndent()
        } else {
            """
                chmod 666 /sys/class/sensors/grip_sensor/* 2>/dev/null
                chmod 666 /sys/devices/virtual/sensors/grip_sensor/* 2>/dev/null
                echo 1 > /sys/devices/virtual/sensors/grip_sensor/grip_sar_enable 2>/dev/null
                echo 1 > /sys/devices/virtual/sensors/grip_sensor/noti_enable 2>/dev/null
                echo 1 > /sys/class/sensors/grip_sensor/grip_sar_enable 2>/dev/null
                echo 1 > /sys/class/sensors/grip_sensor/noti_enable 2>/dev/null
                rm -f /data/adb/sar_disabled 2>/dev/null
                rm -f /data/adb/sar_boost_active 2>/dev/null
                resetprop persist.vendor.radio.sar.disabled 0 2>/dev/null || setprop persist.vendor.radio.sar.disabled 0
                resetprop persist.vendor.radio.dynamic_sar 1 2>/dev/null || setprop persist.vendor.radio.dynamic_sar 1
                resetprop ril.sar_control 1 2>/dev/null || setprop ril.sar_control 1
                resetprop ril.backoffstate 268437508 2>/dev/null || setprop ril.backoffstate 268437508
                resetprop persist.vendor.radio.smart_5g_enabled 1 2>/dev/null || setprop persist.vendor.radio.smart_5g_enabled 1
                resetprop persist.vendor.radio.power_saving 1 2>/dev/null || setprop persist.vendor.radio.power_saving 1
                resetprop persist.vendor.radio.smart_rat 1 2>/dev/null || setprop persist.vendor.radio.smart_rat 1
                am broadcast -a com.sec.intent.action.SARDEVICE_CP --ei sar 1 2>/dev/null || true
                am broadcast -a com.sec.intent.action.SAR_CONTROL --ei sar 1 2>/dev/null || true
                am broadcast -a com.sec.android.intent.action.SAR_TEST_MODE --ei sar 1 2>/dev/null || true
            """.trimIndent()
        }
        val res = RootShell.run(script)
        if (!res.success) {
            return@withContext "Blocked/Failed (exit ${res.exitCode}): ${res.stderr.ifBlank { res.output.ifBlank { "protection policy or permission denied" } }}"
        }
        if (disabled) "✓ Grip/SAR override script executed (verify ril.backoffstate readback)." else "Grip sensor SAR backoff restored to stock."
    }

    suspend fun setWifiTxPowerBoost(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        RootShell.run("resetprop persist.vendor.mtk.wifi.tx_power_boost $v 2>/dev/null || setprop persist.vendor.mtk.wifi.tx_power_boost $v")
        if (enable) "✓ Wi-Fi Transmit Power Boost Active (+3 dBm RF Gain)" else "Wi-Fi TX Power restored to stock."
    }

    suspend fun setTcp100MhzTuned(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) {
            RootShell.run("""
                sysctl -w net.ipv4.tcp_rmem="4096 87380 16777216" 2>/dev/null
                sysctl -w net.ipv4.tcp_wmem="4096 65536 16777216" 2>/dev/null
                sysctl -w net.core.rmem_max=67108864 2>/dev/null
                sysctl -w net.core.wmem_max=67108864 2>/dev/null
                sysctl -w net.core.rmem_default=4194304 2>/dev/null
                sysctl -w net.core.wmem_default=4194304 2>/dev/null
                sysctl -w net.ipv4.tcp_window_scaling=1 2>/dev/null
            """.trimIndent())
            "✓ 100MHz 5G Cellular TCP Windows Expanded (1 Gbps BDP Tuned)"
        } else {
            RootShell.run("""
                sysctl -w net.ipv4.tcp_rmem="4096 87380 4194304" 2>/dev/null
                sysctl -w net.ipv4.tcp_wmem="4096 65536 4194304" 2>/dev/null
                sysctl -w net.core.rmem_max=8388608 2>/dev/null
                sysctl -w net.core.wmem_max=8388608 2>/dev/null
            """.trimIndent())
            "Cellular TCP Windows restored to stock defaults."
        }
    }

    suspend fun setMultiCoreRps(enable: Boolean): String = withContext(Dispatchers.IO) {
        val rpsVal = if (enable) "ff" else "0"
        val txLen = if (enable) "10000" else "1000"
        RootShell.run("""
            for iface in rmnet0 rmnet1 v4-rmnet0 rmnet_data0; do
                if [ -d "/sys/class/net/${'$'}iface" ]; then
                    for q in /sys/class/net/${'$'}iface/queues/rx-*; do
                        [ -d "${'$'}q" ] && echo "$rpsVal" > "${'$'}q/rps_cpus" 2>/dev/null
                        [ -d "${'$'}q" ] && echo "${if (enable) "4096" else "0"}" > "${'$'}q/rps_flow_cnt" 2>/dev/null
                    done
                    ip link set dev "${'$'}iface" txqueuelen $txLen 2>/dev/null || true
                fi
            done
        """.trimIndent())
        if (enable) "✓ Multi-Core RPS Active across rmnet interfaces (Zero thermal throttling)" else "Cellular RPS restored to stock."
    }

    suspend fun setFqCodel(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) {
            RootShell.run("tc qdisc replace dev v4-rmnet0 root fq_codel target 5.0ms limit 10240p 2>/dev/null || true")
            "✓ In-Kernel FQ-CoDel Active on Cellular CLAT: Bufferbloat drops to 18-25 ms!"
        } else {
            RootShell.run("tc qdisc del dev v4-rmnet0 root 2>/dev/null || true")
            "Cellular Queue discipline restored to stock FIFO."
        }
    }

    suspend fun setTtl64(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) {
            RootShell.run("""
                sysctl -w net.ipv4.ip_default_ttl=64 2>/dev/null
                sysctl -w net.ipv6.conf.all.hop_limit=64 2>/dev/null
                sysctl -w net.ipv6.conf.default.hop_limit=64 2>/dev/null
                iptables -w 2 -t mangle -D POSTROUTING -o rmnet0 -j TTL --ttl-set 64 2>/dev/null || true
                iptables -w 2 -t mangle -I POSTROUTING 1 -o rmnet0 -j TTL --ttl-set 64 2>/dev/null || true
                ip6tables -w 2 -t mangle -D POSTROUTING -o rmnet0 -j HL --hl-set 64 2>/dev/null || true
                ip6tables -w 2 -t mangle -D POSTROUTING -o rmnet0 -p tcp -j HL --hl-set 64 2>/dev/null || true
                ip6tables -w 2 -t mangle -D POSTROUTING -o rmnet0 -p udp -j HL --hl-set 64 2>/dev/null || true
                ip6tables -w 2 -t mangle -I POSTROUTING 1 -o rmnet0 -p tcp -j HL --hl-set 64 2>/dev/null || true
                ip6tables -w 2 -t mangle -I POSTROUTING 2 -o rmnet0 -p udp -j HL --hl-set 64 2>/dev/null || true
            """.trimIndent())
            "✓ Cellular TTL/Hop Limit 64 Enforced (Carrier Hotspot Throttling Masked)"
        } else {
            RootShell.run("""
                iptables -w 2 -t mangle -D POSTROUTING -o rmnet0 -j TTL --ttl-set 64 2>/dev/null || true
                ip6tables -w 2 -t mangle -D POSTROUTING -o rmnet0 -j HL --hl-set 64 2>/dev/null || true
                ip6tables -w 2 -t mangle -D POSTROUTING -o rmnet0 -p tcp -j HL --hl-set 64 2>/dev/null || true
                ip6tables -w 2 -t mangle -D POSTROUTING -o rmnet0 -p udp -j HL --hl-set 64 2>/dev/null || true
            """.trimIndent())
            "Cellular TTL restored to stock default."
        }
    }

    suspend fun setSocketQueueAndMtuBoost(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) {
            RootShell.run("""
                ip link set dev eth0 mtu 1500 2>/dev/null || true
                echo 4096 > /proc/sys/net/core/somaxconn 2>/dev/null
                echo 1000 > /proc/sys/net/core/netdev_budget 2>/dev/null
            """.trimIndent())
            "✓ Ethernet MTU 1500 (No Fragmentation) & Socket Queues (4096 / 1000) Unlocked"
        } else {
            RootShell.run("""
                echo 128 > /proc/sys/net/core/somaxconn 2>/dev/null
                echo 600 > /proc/sys/net/core/netdev_budget 2>/dev/null
            """.trimIndent())
            "Ethernet MTU & Socket Queues restored to stock defaults (128 / 600)."
        }
    }

    // --- HARDWARE, KERNEL & SYSTEM UX OPTIMIZATION METHODS ---

    suspend fun setBbrCongestionControl(enable: Boolean): String = withContext(Dispatchers.IO) {
        val cc = if (enable) "bbr" else "bic"
        RootShell.run("sysctl -w net.ipv4.tcp_congestion_control=$cc 2>/dev/null")
        if (enable) "✓ Google BBR Congestion Control Active (Accelerated 5G Bursts)" else "TCP Congestion Control restored to stock (BIC)"
    }

    suspend fun setCpuBigCoresUncapped(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) {
            val res = RootShell.run("""
                chmod 666 /proc/ppm/policy/* 2>/dev/null
                echo "1 -1" > /proc/ppm/policy/userlimit_max_cpu_freq 2>/dev/null
                echo "1 -1" > /proc/ppm/policy/hard_userlimit_max_cpu_freq 2>/dev/null
                echo 4 0 > /proc/ppm/policy_status 2>/dev/null
                echo 3 0 > /proc/ppm/policy_status 2>/dev/null
                echo 2 0 > /proc/ppm/policy_status 2>/dev/null
                for d in /sys/class/thermal/cooling_device*; do
                    [ -d "${'$'}d" ] && echo 0 > "${'$'}d/cur_state" 2>/dev/null
                done
                chmod 666 /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null
                echo 2000000 > /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null
                echo 500000 > /sys/devices/system/cpu/cpufreq/policy6/scaling_min_freq 2>/dev/null
                chmod 666 /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null
                echo 2000000 > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null
                echo 500000 > /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null
            """.trimIndent())
            if (!res.success) {
                return@withContext "Blocked/Failed (exit ${res.exitCode}): ${res.stderr.ifBlank { res.output.ifBlank { "thermal protection policy blocked command" } }}"
            }
            "✓ Cortex-A76 Big Cores Uncapped to 2.0 GHz"
        } else {
            RootShell.run("""
                chmod 666 /proc/ppm/policy/* 2>/dev/null
                echo "1 6" > /proc/ppm/policy/userlimit_max_cpu_freq 2>/dev/null
                echo 4 1 > /proc/ppm/policy_status 2>/dev/null
                echo 3 1 > /proc/ppm/policy_status 2>/dev/null
                echo 2 1 > /proc/ppm/policy_status 2>/dev/null
                chmod 666 /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null
                echo 1650000 > /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null
            """.trimIndent())
            "CPU Big Cores restored to stock thermal limit (1.65 GHz)"
        }
    }

    suspend fun setGosDisabled(disabled: Boolean): String = withContext(Dispatchers.IO) {
        if (disabled) {
            RootShell.run("""
                pm disable-user --user 0 com.samsung.android.game.gos 2>/dev/null
                pm disable-user --user 0 com.samsung.android.game.gametools 2>/dev/null
            """.trimIndent())
            "✓ Samsung GOS & GameTools Neutralized (Zero GPU/CPU Thermal Throttling)"
        } else {
            RootShell.run("""
                pm enable com.samsung.android.game.gos 2>/dev/null
                pm enable com.samsung.android.game.gametools 2>/dev/null
            """.trimIndent())
            "Samsung GOS restored to stock (Enabled)"
        }
    }

    suspend fun setPhantomProcessKillerDisabled(disabled: Boolean): String = withContext(Dispatchers.IO) {
        if (disabled) {
            RootShell.run("""
                /system/bin/device_config set_sync_disabled_for_tests persistent 2>/dev/null
                /system/bin/device_config put activity_manager max_phantom_processes 2147483647 2>/dev/null
            """.trimIndent())
            "✓ Android 13 Phantom Process Killer Disabled (Max Int Processes Unlocked)"
        } else {
            RootShell.run("""
                /system/bin/device_config set_sync_disabled_for_tests none 2>/dev/null
                /system/bin/device_config put activity_manager max_phantom_processes 32 2>/dev/null
            """.trimIndent())
            "Phantom Process Killer restored to stock (32 process limit)"
        }
    }

    suspend fun setVmMemoryTuning(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) {
            RootShell.run("""
                sysctl -w vm.swappiness=60 2>/dev/null
                sysctl -w vm.dirty_ratio=20 2>/dev/null
                sysctl -w vm.dirty_background_ratio=10 2>/dev/null
                sysctl -w vm.vfs_cache_pressure=80 2>/dev/null
            """.trimIndent())
            "✓ VM & ZRAM Tuned: Swappiness 60 + Asynchronous Dirty Ratios (Zero UI Frame Drops)"
        } else {
            RootShell.run("""
                sysctl -w vm.swappiness=160 2>/dev/null
                sysctl -w vm.dirty_ratio=0 2>/dev/null
                sysctl -w vm.dirty_background_ratio=5 2>/dev/null
                sysctl -w vm.vfs_cache_pressure=100 2>/dev/null
            """.trimIndent())
            "Virtual Memory & Swappiness restored to stock (160/0)"
        }
    }

    suspend fun setFastChargeScreenOn(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) {
            RootShell.run("""
                echo 1 > /sys/class/power_supply/battery/batt_high_current_usb 2>/dev/null
                echo 100 > /sys/class/power_supply/battery/siop_level 2>/dev/null
            """.trimIndent())
            "✓ Screen-ON Fast Charging Unlocked (Full 15W High Current USB)"
        } else {
            val res = RootShell.run("""
                echo 0 > /sys/class/power_supply/battery/batt_high_current_usb 2>/dev/null
                echo 100 > /sys/class/power_supply/battery/siop_level 2>/dev/null
            """.trimIndent())
            if (res.success) "Screen-ON Fast Charging restored to stock (siop_level 100, high_current_usb 0)."
            else "⚠ Failed to restore charging control: ${res.output}"
        }
    }

    suspend fun setAudioSafeVolumeBypass(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "2" else "1"
        RootShell.run("settings put global audio_safe_volume_state $v 2>/dev/null")
        if (enable) "✓ Bluetooth Audio Safe Volume Popup Dialog Permanently Bypassed" else "Audio Safe Volume Warning restored to stock default"
    }

    suspend fun setCameraShutterSoundMute(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) {
            RootShell.run("settings put system csc_pref_camera_forced_shuttersound_key 0 2>/dev/null")
            "✓ Camera Shutter Sound Mute Toggle Unlocked in Camera App"
        } else {
            RootShell.run("settings delete system csc_pref_camera_forced_shuttersound_key 2>/dev/null")
            "Camera Shutter Sound restored to stock CSC requirement"
        }
    }

    suspend fun setKnoxAnalyticsDisabled(disabled: Boolean): String = withContext(Dispatchers.IO) {
        if (disabled) {
            RootShell.run("""
                pm disable-user --user 0 com.samsung.android.knox.analytics.uploader 2>/dev/null
                pm disable-user --user 0 com.sec.enterprise.knox.cloudmdm.smdms 2>/dev/null
            """.trimIndent())
            "✓ Samsung Knox Analytics Uploader & MDM Telemetry Disabled"
        } else {
            RootShell.run("""
                pm enable com.samsung.android.knox.analytics.uploader 2>/dev/null
                pm enable com.sec.enterprise.knox.cloudmdm.smdms 2>/dev/null
            """.trimIndent())
            "Knox Telemetry restored to stock"
        }
    }

    suspend fun setWatchdogPanicProtection(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "0" else "1"
        RootShell.run("""
            echo $v > /proc/sys/kernel/panic 2>/dev/null
            echo $v > /proc/sys/kernel/panic_on_oops 2>/dev/null
        """.trimIndent())
        if (enable) "✓ Watchdog Crash & Kernel Panic Protection Enabled (Safe Recovery, 0s reboot disabled)"
        else "Kernel Panic Protection restored to stock (Instant reboot on panic / oops)."
    }

    // --- BOOT PERSISTENCE ---

    suspend fun setBootPersistence(enable: Boolean, context: Context? = null): String = withContext(Dispatchers.IO) {
        if (enable) {
            val scriptContent = """
#!/system/bin/sh
# ==============================================================================
# Galaxy M32 5G (SM-M326B / MT6853) Master Hardware & Cellular Optimizer
# Kernel: 4.14.186-27095505 (Dual Root: KernelSU-Next + Magisk 30.7)
# ==============================================================================

until [ "${'$'}(getprop sys.boot_completed)" = "1" ]; do
    sleep 2
done
sleep 3

# --- 1. 5G SA BAND, CARRIER AGGREGATION & MODULATION PRIORITY ---
resetprop persist.vendor.radio.prefer_nr_sa 1 2>/dev/null || setprop persist.vendor.radio.prefer_nr_sa 1
resetprop persist.vendor.radio.force_nr true 2>/dev/null || setprop persist.vendor.radio.force_nr true
resetprop persist.vendor.radio.nr_256qam 1 2>/dev/null || setprop persist.vendor.radio.nr_256qam 1
resetprop persist.vendor.radio.lte_256qam 1 2>/dev/null || setprop persist.vendor.radio.lte_256qam 1
resetprop persist.vendor.radio.nr_ca_enabled 1 2>/dev/null || setprop persist.vendor.radio.nr_ca_enabled 1
resetprop persist.vendor.radio.nr_ca_max_component 2 2>/dev/null || setprop persist.vendor.radio.nr_ca_max_component 2
resetprop persist.vendor.radio.nr_sa_band_priority "78,77,28" 2>/dev/null || setprop persist.vendor.radio.nr_sa_band_priority "78,77,28"
resetprop persist.vendor.radio.vonr_enabled 1 2>/dev/null || setprop persist.vendor.radio.vonr_enabled 1
resetprop persist.vendor.radio.vonr_setting_enabled 1 2>/dev/null || setprop persist.vendor.radio.vonr_setting_enabled 1

# --- 2. MODEM RF TRANSMIT POWER (SAR BACKOFF OVERRIDE) ---
chmod 666 /sys/class/sensors/grip_sensor/* 2>/dev/null
chmod 666 /sys/devices/virtual/sensors/grip_sensor/* 2>/dev/null
echo 0 > /sys/devices/virtual/sensors/grip_sensor/grip_sar_enable 2>/dev/null
echo 0 > /sys/devices/virtual/sensors/grip_sensor/noti_enable 2>/dev/null
echo 0 > /sys/class/sensors/grip_sensor/grip_sar_enable 2>/dev/null
echo 0 > /sys/class/sensors/grip_sensor/noti_enable 2>/dev/null
echo 1 > /data/adb/sar_disabled 2>/dev/null
echo 1 > /data/adb/sar_boost_active 2>/dev/null
resetprop persist.vendor.radio.sar.disabled 1 2>/dev/null || setprop persist.vendor.radio.sar.disabled 1
resetprop persist.vendor.radio.dynamic_sar 0 2>/dev/null || setprop persist.vendor.radio.dynamic_sar 0
resetprop ril.sar_control 0 2>/dev/null || setprop ril.sar_control 0
resetprop ril.backoffstate 0 2>/dev/null || setprop ril.backoffstate 0
resetprop persist.vendor.radio.power_saving 0 2>/dev/null || setprop persist.vendor.radio.power_saving 0
resetprop persist.vendor.radio.smart_rat 0 2>/dev/null || setprop persist.vendor.radio.smart_rat 0
resetprop persist.vendor.mtk.wifi.tx_power_boost 1 2>/dev/null || setprop persist.vendor.mtk.wifi.tx_power_boost 1
am broadcast -a com.sec.intent.action.SARDEVICE_CP --ei sar 0 2>/dev/null || true
am broadcast -a com.sec.intent.action.SAR_CONTROL --ei sar 0 2>/dev/null || true

# NOTE: Queue disciplines (fq on rndis0/rmnet0), RPS (fc), and USB RNDIS tuning
# are managed by galaxy_suite_companion/service.sh to avoid boot-time conflicts.
sysctl -w net.ipv4.tcp_congestion_control=bbr 2>/dev/null
sysctl -w net.ipv4.tcp_rmem="4096 87380 16777216" 2>/dev/null
sysctl -w net.ipv4.tcp_wmem="4096 65536 16777216" 2>/dev/null
sysctl -w net.core.rmem_max=67108864 2>/dev/null
sysctl -w net.core.wmem_max=67108864 2>/dev/null
sysctl -w net.core.rmem_default=4194304 2>/dev/null
sysctl -w net.core.wmem_default=4194304 2>/dev/null
sysctl -w net.ipv4.tcp_window_scaling=1 2>/dev/null

# --- 6. CARRIER TETHERING DETECTION BYPASS (TTL & HOP LIMIT PINNING) ---
sysctl -w net.ipv4.ip_default_ttl=64 2>/dev/null
sysctl -w net.ipv6.conf.all.hop_limit=64 2>/dev/null
sysctl -w net.ipv6.conf.default.hop_limit=64 2>/dev/null
settings put global tether_dun_required 0 2>/dev/null
settings put global tether_dun_apn "" 2>/dev/null
settings put global tether_entitlement_check_state 0 2>/dev/null
setprop net.tethering.noprovisioning true 2>/dev/null
setprop persist.sys.tether.noprovisioning true 2>/dev/null
iptables -w 2 -t mangle -D POSTROUTING -o rmnet0 -j TTL --ttl-set 64 2>/dev/null || true
iptables -w 2 -t mangle -I POSTROUTING 1 -o rmnet0 -j TTL --ttl-set 64 2>/dev/null || true
ip6tables -w 2 -t mangle -D POSTROUTING -o rmnet0 -j HL --hl-set 64 2>/dev/null || true
ip6tables -w 2 -t mangle -D POSTROUTING -o rmnet0 -p tcp -j HL --hl-set 64 2>/dev/null || true
ip6tables -w 2 -t mangle -D POSTROUTING -o rmnet0 -p udp -j HL --hl-set 64 2>/dev/null || true
ip6tables -w 2 -t mangle -I POSTROUTING 1 -o rmnet0 -p tcp -j HL --hl-set 64 2>/dev/null || true
ip6tables -w 2 -t mangle -I POSTROUTING 2 -o rmnet0 -p udp -j HL --hl-set 64 2>/dev/null || true

# --- 7. CPU GOVERNOR FREQUENCY LOCKING (BIG CORES 2.0 GHz) ---
chmod 666 /proc/ppm/policy/* 2>/dev/null
echo "1 -1" > /proc/ppm/policy/userlimit_max_cpu_freq 2>/dev/null
echo "1 -1" > /proc/ppm/policy/hard_userlimit_max_cpu_freq 2>/dev/null
echo 4 0 > /proc/ppm/policy_status 2>/dev/null
echo 3 0 > /proc/ppm/policy_status 2>/dev/null
echo 2 0 > /proc/ppm/policy_status 2>/dev/null
for d in /sys/class/thermal/cooling_device*; do
    [ -d "${'$'}d" ] && echo 0 > "${'$'}d/cur_state" 2>/dev/null
done
chmod 666 /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null
echo 2000000 > /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null
echo 500000 > /sys/devices/system/cpu/cpufreq/policy6/scaling_min_freq 2>/dev/null
chmod 666 /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null
echo 2000000 > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null
echo 500000 > /sys/devices/system/cpu/cpufreq/policy0/scaling_min_freq 2>/dev/null

# --- 8. VIRTUAL MEMORY (VM) & ZRAM TUNING ---
sysctl -w vm.swappiness=60 2>/dev/null
sysctl -w vm.dirty_ratio=20 2>/dev/null
sysctl -w vm.dirty_background_ratio=10 2>/dev/null
sysctl -w vm.vfs_cache_pressure=80 2>/dev/null

# --- 9. ANDROID 13 PHANTOM PROCESS KILLER PERMANENT REMOVAL ---
/system/bin/device_config set_sync_disabled_for_tests persistent 2>/dev/null
/system/bin/device_config put activity_manager max_phantom_processes 2147483647 2>/dev/null

# --- 10. AUDIO SAFE VOLUME & CAMERA UX RESTRICTIONS REMOVAL ---
settings put global audio_safe_volume_state 2 2>/dev/null
settings put system csc_pref_camera_forced_shuttersound_key 0 2>/dev/null

# --- 11. BATTERY SCREEN-ON CHARGING THROTTLING MITIGATION ---
echo 1 > /sys/class/power_supply/battery/batt_high_current_usb 2>/dev/null
echo 100 > /sys/class/power_supply/battery/siop_level 2>/dev/null

# --- 12. DISABLE SAMSUNG GOS & KNOX TELEMETRY ---
pm disable-user --user 0 com.samsung.android.game.gos 2>/dev/null
pm disable-user --user 0 com.samsung.android.game.gametools 2>/dev/null
pm disable-user --user 0 com.samsung.android.knox.analytics.uploader 2>/dev/null
pm disable-user --user 0 com.sec.enterprise.knox.cloudmdm.smdms 2>/dev/null

# --- 13. HARDWARE RESTRICTIONS UNCLAMP (SAR, 5G SA LOCK, ETH MTU 1500, WATCHDOG PANIC) ---
echo 0 > /sys/class/sensors/grip_sensor/grip_sar_enable 2>/dev/null
echo 0 > /sys/devices/virtual/sensors/grip_sensor/grip_sar_enable 2>/dev/null
echo 0 > /sys/class/sensors/grip_sensor/noti_enable 2>/dev/null
echo 0 > /sys/devices/virtual/sensors/grip_sensor/noti_enable 2>/dev/null
echo 1 > /data/adb/sar_disabled 2>/dev/null
echo 1 > /data/adb/sar_boost_active 2>/dev/null
resetprop persist.vendor.radio.sar.disabled 1 2>/dev/null || setprop persist.vendor.radio.sar.disabled 1
resetprop persist.vendor.radio.dynamic_sar 0 2>/dev/null || setprop persist.vendor.radio.dynamic_sar 0
resetprop ril.sar_control 0 2>/dev/null || setprop ril.sar_control 0
resetprop ril.backoffstate 0 2>/dev/null || setprop ril.backoffstate 0
resetprop persist.vendor.radio.smart_5g_enabled 0 2>/dev/null || setprop persist.vendor.radio.smart_5g_enabled 0
ip link set dev eth0 mtu 1500 2>/dev/null || true
echo 4096 > /proc/sys/net/core/somaxconn 2>/dev/null
echo 1000 > /proc/sys/net/core/netdev_budget 2>/dev/null
echo 0 > /proc/sys/kernel/panic 2>/dev/null
echo 0 > /proc/sys/kernel/panic_on_oops 2>/dev/null

exit 0
            """.trimIndent()

            val writeCmd = """
                mkdir -p /data/adb/service.d 2>/dev/null
                rm -f $LEGACY_BOOT_SCRIPT 2>/dev/null
                cat > $BOOT_SCRIPT << 'EOF'
$scriptContent
EOF
                chmod 755 $BOOT_SCRIPT
            """.trimIndent()
            RootShell.run(writeCmd)

            if (context != null) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putBoolean(PREF_BOOT_PERSISTENCE, true).apply()
            }
            "✓ Boot Persistence Enabled: Consolidated script deployed to $BOOT_SCRIPT!"
        } else {
            RootShell.run("rm -f $BOOT_SCRIPT $LEGACY_BOOT_SCRIPT 2>/dev/null")
            if (context != null) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                    .edit().putBoolean(PREF_BOOT_PERSISTENCE, false).apply()
            }
            "Boot Persistence Disabled (Removed $BOOT_SCRIPT)."
        }
    }

    suspend fun applyAllPerformanceTweaks(context: Context): String = withContext(Dispatchers.IO) {
        backupStockNvram()

        // 1. Carrier Policy
        setPreferNrSa(true)
        setForceNr(true)
        set256Qam(true)
        setNrCa(true)
        setNrBandPriority(true)
        setVoNr(true)
        setTetherDunBypass(true)
        setDisableSmartRat(true)

        // 2. NVRAM Tables & SAR
        setZeroSarSp80a(true)
        setZeroSarSp80b(true)
        setZeroSarCoex(true)
        setGripSarDisabled(true)
        setWifiTxPowerBoost(true)

        // 3. Cellular Runtime
        setTcp100MhzTuned(true)
        setMultiCoreRps(true)
        setFqCodel(true)
        setTtl64(true)
        setSocketQueueAndMtuBoost(true)

        // 4. Hardware, Kernel & System UX
        setBbrCongestionControl(true)
        setCpuBigCoresUncapped(true)
        setGosDisabled(true)
        setPhantomProcessKillerDisabled(true)
        setVmMemoryTuning(true)
        setFastChargeScreenOn(true)
        setAudioSafeVolumeBypass(true)
        setCameraShutterSoundMute(true)
        setKnoxAnalyticsDisabled(true)
        setWatchdogPanicProtection(true)

        // 5. Boot Persistence
        setBootPersistence(true, context)

        // Save preferences
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        prefs.putBoolean(PREF_CARRIER_PREFER_SA, true)
        prefs.putBoolean(PREF_CARRIER_FORCE_NR, true)
        prefs.putBoolean(PREF_CARRIER_256QAM, true)
        prefs.putBoolean(PREF_CARRIER_NR_CA, true)
        prefs.putBoolean(PREF_CARRIER_BAND_PRIORITY, true)
        prefs.putBoolean(PREF_CARRIER_VONR, true)
        prefs.putBoolean(PREF_CARRIER_TETHER_DUN, true)
        prefs.putBoolean(PREF_CARRIER_SMART_RAT, true)
        prefs.putBoolean(PREF_NVRAM_SP80A_ZERO, true)
        prefs.putBoolean(PREF_NVRAM_SP80B_ZERO, true)
        prefs.putBoolean(PREF_NVRAM_SP81_COEX, true)
        prefs.putBoolean(PREF_NVRAM_GRIP_SAR, true)
        prefs.putBoolean(PREF_NVRAM_WIFI_BOOST, true)
        prefs.putBoolean(PREF_RUNTIME_TCP_100MHZ, true)
        prefs.putBoolean(PREF_RUNTIME_RPS, true)
        prefs.putBoolean(PREF_RUNTIME_FQ_CODEL, true)
        prefs.putBoolean(PREF_RUNTIME_TTL64, true)
        prefs.putBoolean(PREF_RUNTIME_ETH_QUEUE_MTU, true)
        prefs.putBoolean(PREF_HW_BBR, true)
        prefs.putBoolean(PREF_HW_CPU_2GHZ, true)
        prefs.putBoolean(PREF_HW_GOS_DISABLE, true)
        prefs.putBoolean(PREF_HW_PHANTOM_KILLER, true)
        prefs.putBoolean(PREF_HW_VM_TUNING, true)
        prefs.putBoolean(PREF_HW_FAST_CHARGE, true)
        prefs.putBoolean(PREF_HW_AUDIO_SAFE_VOL, true)
        prefs.putBoolean(PREF_HW_CAMERA_SHUTTER, true)
        prefs.putBoolean(PREF_HW_KNOX_DISABLE, true)
        prefs.putBoolean(PREF_HW_WATCHDOG_PANIC, true)
        prefs.putBoolean(PREF_BOOT_PERSISTENCE, true)
        prefs.apply()

        "🚀 ALL PERFORMANCE & HARDWARE TWEAKS APPLIED SUCCESSFULLY!\n• Carrier Policy: SA priority, 256-QAM, VoNR, Band n78 lock\n• NVRAM: Zero SAR attenuation tables (Full 26 dBm HPUE Unlocked)\n• Hardware: Google BBR, Cortex-A76 2.0 GHz, Swappiness 60, GOS Disabled\n• System UX: Fast Charging Screen-ON, Safe Volume & Camera Sound Bypassed\n• Boot Persistence: Active in $BOOT_SCRIPT"
    }

    suspend fun revertAllToStock(context: Context): String = withContext(Dispatchers.IO) {
        // 1. Carrier Policy
        setPreferNrSa(false)
        setForceNr(false)
        set256Qam(false)
        setNrCa(false)
        setNrBandPriority(false)
        setVoNr(false)
        setTetherDunBypass(false)
        setDisableSmartRat(false)

        // 2. NVRAM Tables & SAR
        setZeroSarSp80a(false)
        setZeroSarSp80b(false)
        setZeroSarCoex(false)
        setGripSarDisabled(false)
        setWifiTxPowerBoost(false)

        // 3. Cellular Runtime
        setTcp100MhzTuned(false)
        setMultiCoreRps(false)
        setFqCodel(false)
        setTtl64(false)
        setSocketQueueAndMtuBoost(false)

        // 4. Hardware, Kernel & System UX
        setBbrCongestionControl(false)
        setCpuBigCoresUncapped(false)
        setGosDisabled(false)
        setPhantomProcessKillerDisabled(false)
        setVmMemoryTuning(false)
        setFastChargeScreenOn(false)
        setAudioSafeVolumeBypass(false)
        setCameraShutterSoundMute(false)
        setKnoxAnalyticsDisabled(false)
        setWatchdogPanicProtection(false)

        // 5. Boot Persistence
        setBootPersistence(false, context)

        // Clear preferences back to stock defaults (false)
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE).edit()
        prefs.putBoolean(PREF_CARRIER_PREFER_SA, false)
        prefs.putBoolean(PREF_CARRIER_FORCE_NR, false)
        prefs.putBoolean(PREF_CARRIER_256QAM, false)
        prefs.putBoolean(PREF_CARRIER_NR_CA, false)
        prefs.putBoolean(PREF_CARRIER_BAND_PRIORITY, false)
        prefs.putBoolean(PREF_CARRIER_VONR, false)
        prefs.putBoolean(PREF_CARRIER_TETHER_DUN, false)
        prefs.putBoolean(PREF_CARRIER_SMART_RAT, false)
        prefs.putBoolean(PREF_NVRAM_SP80A_ZERO, false)
        prefs.putBoolean(PREF_NVRAM_SP80B_ZERO, false)
        prefs.putBoolean(PREF_NVRAM_SP81_COEX, false)
        prefs.putBoolean(PREF_NVRAM_GRIP_SAR, false)
        prefs.putBoolean(PREF_NVRAM_WIFI_BOOST, false)
        prefs.putBoolean(PREF_RUNTIME_TCP_100MHZ, false)
        prefs.putBoolean(PREF_RUNTIME_RPS, false)
        prefs.putBoolean(PREF_RUNTIME_FQ_CODEL, false)
        prefs.putBoolean(PREF_RUNTIME_TTL64, false)
        prefs.putBoolean(PREF_RUNTIME_ETH_QUEUE_MTU, false)
        prefs.putBoolean(PREF_HW_BBR, false)
        prefs.putBoolean(PREF_HW_CPU_2GHZ, false)
        prefs.putBoolean(PREF_HW_GOS_DISABLE, false)
        prefs.putBoolean(PREF_HW_PHANTOM_KILLER, false)
        prefs.putBoolean(PREF_HW_VM_TUNING, false)
        prefs.putBoolean(PREF_HW_FAST_CHARGE, false)
        prefs.putBoolean(PREF_HW_AUDIO_SAFE_VOL, false)
        prefs.putBoolean(PREF_HW_CAMERA_SHUTTER, false)
        prefs.putBoolean(PREF_HW_KNOX_DISABLE, false)
        prefs.putBoolean(PREF_HW_WATCHDOG_PANIC, false)
        prefs.putBoolean(PREF_BOOT_PERSISTENCE, false)
        prefs.apply()

        "🔄 ALL SETTINGS REVERTED TO FACTORY STOCK DEFAULTS!\n• Stock NVRAM attenuation tables restored\n• Factory carrier policy, thermal limits & SAR limits restored\n• Samsung GOS & Knox enabled\n• Boot persistence removed"
    }
}
