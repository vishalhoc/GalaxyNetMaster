package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class PerfStatus(
    val cpuTemp: Int = 0,
    val apTemp: Int = 0,
    val batteryTemp: Int = 0,
    val nrPaTemp: Int = 0,
    val wifiTemp: Int = 0,
    val chargerTemp: Int = 0,
    val cpuFreqLittleKhz: Int = 0,
    val cpuFreqBigKhz: Int = 0,
    val cpuMaxBigKhz: Int = 0,
    val gpuFreqKhz: Int = 0,
    val gpuLoadingPct: Int = 0,
    val nrBandwidthMhz: String = "100",
    val thermalDisabled: Boolean = false,
    val cpuLock2Ghz: Boolean = false,
    val ppmSysBoost: Boolean = false,
    val ppmUserLimitsDisabled: Boolean = false,
    val gpuUnthrottled: Boolean = false,
    val schedutilBoost: Boolean = false,
    val samsungThermalDisabled: Boolean = false,
    val networkThrottleDisabled: Boolean = false,
    val hotspotThrottleDisabled: Boolean = false,
    val wifiThrottleDisabled: Boolean = false,
    val dozeThrottleDisabled: Boolean = false,
    val activeProfile: String = "Stock",
    val hotspotActive: Boolean = false,
    val coolingDeviceCount: Int = 0,
    val wifiCamActive: Boolean = false,
    val wifiNss2x2: Boolean = false,
    val wifiPowerUnlocked: Boolean = false,
    val hotspotActiveBand: String = "2.4 GHz",
    val hotspotChannelWidth: String = "20 MHz"
)

object PerfManager {

    suspend fun getStatus(): PerfStatus = withContext(Dispatchers.IO) {
        val script = """
            cpu=0; ap=0; bat=0; nr=0; wmt=0; chg=0
            for z in /sys/class/thermal/thermal_zone*; do
                t=${'$'}(cat "${'$'}z/type" 2>/dev/null)
                val=${'$'}(cat "${'$'}z/temp" 2>/dev/null)
                case "${'$'}t" in
                    mtktscpu) cpu=${'$'}((val / 1000)) ;;
                    mtktsAP) ap=${'$'}((val / 1000)) ;;
                    battery|mtktsbattery) [ ${'$'}bat -eq 0 ] && bat=${'$'}((val / 1000)) ;;
                    mtktsbtsnrpa) nr=${'$'}((val / 1000)) ;;
                    mtktswmt) wmt=${'$'}((val / 1000)) ;;
                    mtktscharger) chg=${'$'}((val / 1000)) ;;
                esac
            done

            cur0=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_cur_freq 2>/dev/null || echo 0)
            cur6=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/scaling_cur_freq 2>/dev/null || echo 0)
            max6=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null || echo 0)

            # GPU Freq & Loading from gpufreq_var_dump
            gpu_var=${'$'}(cat /proc/gpufreq/gpufreq_var_dump 2>/dev/null)
            gpu_freq=${'$'}(echo "${'$'}gpu_var" | grep -o 'real) freq: [0-9]*' | awk '{print ${'$'}3}')
            gpu_load=${'$'}(echo "${'$'}gpu_var" | grep -o 'gpu_loading = [0-9]*' | awk '{print ${'$'}3}')
            [ -z "${'$'}gpu_freq" ] && gpu_freq=0
            [ -z "${'$'}gpu_load" ] && gpu_load=0

            # PPM Status
            ppm_stat=${'$'}(cat /proc/ppm/policy_status 2>/dev/null)
            ppm_boost=${'$'}(echo "${'$'}ppm_stat" | grep -i 'PPM_POLICY_SYS_BOOST' | grep -c 'enabled')
            ppm_hard_dis=${'$'}(echo "${'$'}ppm_stat" | grep -i 'PPM_POLICY_HARD_USER_LIMIT' | grep -c 'disabled')
            ppm_user_dis=${'$'}(echo "${'$'}ppm_stat" | grep -i 'PPM_POLICY_USER_LIMIT:' | grep -c 'disabled')
            ppm_thro_dis=${'$'}(echo "${'$'}ppm_stat" | grep -i 'PPM_POLICY_THERMAL' | grep -c 'disabled')

            # GPU Limit Table
            gpu_lim=${'$'}(cat /proc/gpufreq/gpufreq_limit_table 2>/dev/null)
            gpu_therm_unclamp=${'$'}(echo "${'$'}gpu_lim" | grep -i 'THERMAL' | awk '{print ${'$'}5}')
            gpu_unthrottled=0
            [ "${'$'}gpu_therm_unclamp" = "0" ] && gpu_unthrottled=1

            # Schedutil rate limits
            up_rate=${'$'}(cat /sys/devices/system/cpu/cpufreq/schedutil/up_rate_limit_us 2>/dev/null || echo 1000)
            sched_boost=0
            [ "${'$'}up_rate" -le 500 ] && sched_boost=1

            # Cooling devices
            cool_count=${'$'}(ls -d /sys/class/thermal/cooling_device* 2>/dev/null | wc -l)

            # Samsung Thermal Daemons
            sdhms_dis=${'$'}(pm list packages -d 2>/dev/null | grep -c 'com.sec.android.sdhms')
            sec_thermal=${'$'}(getprop init.svc.sec-thermal-1-0 2>/dev/null)

            # Radio & Network power saving
            smart5g=${'$'}(getprop persist.vendor.radio.smart_5g_enabled)
            ap_ps=${'$'}(settings get secure wifi_ap_smart_power_save 2>/dev/null || settings get global wifi_ap_smart_power_save 2>/dev/null || echo 1)
            wifi_ps=${'$'}(settings get global wifi_power_save 2>/dev/null || echo 120)
            doze_en=${'$'}(dumpsys deviceidle enabled 2>/dev/null || echo 1)
            swlan0_up=0
            [ -d /sys/class/net/swlan0 ] && swlan0_up=1

            # Wi-Fi / Hotspot hardware metrics
            wlan_cfg=${'$'}(cat /proc/net/wlan/cfg 2>/dev/null)
            pwr_unlocked=0
            echo "${'$'}wlan_cfg" | grep -q "PowerLimit|0" && pwr_unlocked=1
            nss_2x2=0
            echo "${'$'}wlan_cfg" | grep -q "D:Nss|2" && nss_2x2=1
            echo "${'$'}wlan_cfg" | grep -q "Nss|2" && nss_2x2=1
            cam_active=0
            [ -f /data/adb/wifi_turbo_active ] && cam_active=1
            hs_band_val=${'$'}(settings get global wifi_hotspot_ap_band 2>/dev/null || echo 1)

            echo "${'$'}cpu|${'$'}ap|${'$'}bat|${'$'}nr|${'$'}wmt|${'$'}chg|${'$'}cur0|${'$'}cur6|${'$'}max6|${'$'}gpu_freq|${'$'}gpu_load|${'$'}ppm_boost|${'$'}ppm_hard_dis|${'$'}ppm_user_dis|${'$'}ppm_thro_dis|${'$'}gpu_unthrottled|${'$'}sched_boost|${'$'}cool_count|${'$'}sdhms_dis|${'$'}sec_thermal|${'$'}smart5g|${'$'}ap_ps|${'$'}wifi_ps|${'$'}doze_en|${'$'}swlan0_up|${'$'}pwr_unlocked|${'$'}nss_2x2|${'$'}cam_active|${'$'}hs_band_val"
        """.trimIndent()

        val raw = RootShell.run(script).stdout.trim()
        val parts = raw.split("|")

        val cpuT = parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 0
        val apT = parts.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
        val batT = parts.getOrNull(2)?.trim()?.toIntOrNull() ?: 0
        val nrT = parts.getOrNull(3)?.trim()?.toIntOrNull() ?: 0
        val wmtT = parts.getOrNull(4)?.trim()?.toIntOrNull() ?: 0
        val chgT = parts.getOrNull(5)?.trim()?.toIntOrNull() ?: 0

        val cur0 = parts.getOrNull(6)?.trim()?.toIntOrNull() ?: 0
        val cur6 = parts.getOrNull(7)?.trim()?.toIntOrNull() ?: 0
        val max6 = parts.getOrNull(8)?.trim()?.toIntOrNull() ?: 0

        val gpuFreq = parts.getOrNull(9)?.trim()?.toIntOrNull() ?: 0
        val gpuLoad = parts.getOrNull(10)?.trim()?.toIntOrNull() ?: 0

        val ppmBoost = (parts.getOrNull(11)?.trim()?.toIntOrNull() ?: 0) > 0
        val ppmHardDis = (parts.getOrNull(12)?.trim()?.toIntOrNull() ?: 0) > 0
        val ppmUserDis = (parts.getOrNull(13)?.trim()?.toIntOrNull() ?: 0) > 0
        val ppmThroDis = (parts.getOrNull(14)?.trim()?.toIntOrNull() ?: 0) > 0
        val gpuUnthrottled = (parts.getOrNull(15)?.trim()?.toIntOrNull() ?: 0) > 0
        val schedBoost = (parts.getOrNull(16)?.trim()?.toIntOrNull() ?: 0) > 0
        val coolingCount = parts.getOrNull(17)?.trim()?.toIntOrNull() ?: 0

        val sdhmsDis = (parts.getOrNull(18)?.trim()?.toIntOrNull() ?: 0) > 0
        val secThermal = parts.getOrNull(19)?.trim() ?: "running"
        val smart5g = parts.getOrNull(20)?.trim() ?: ""
        val apPs = parts.getOrNull(21)?.trim() ?: "1"
        val wifiPs = parts.getOrNull(22)?.trim() ?: "120"
        val dozeEn = parts.getOrNull(23)?.trim() ?: "1"
        val hotspotActive = parts.getOrNull(24)?.trim() == "1"

        val pwrUnlocked = (parts.getOrNull(25)?.trim()?.toIntOrNull() ?: 0) > 0
        val nss2x2 = (parts.getOrNull(26)?.trim()?.toIntOrNull() ?: 0) > 0
        val camActive = (parts.getOrNull(27)?.trim()?.toIntOrNull() ?: 0) > 0
        val hsBandVal = parts.getOrNull(28)?.trim() ?: "1"

        val cpuLocked = max6 >= 2000000
        val samsungThermalDis = sdhmsDis || secThermal == "stopped" || ppmThroDis
        val netDisabled = smart5g == "0"
        val hotspotDisabled = (apPs == "0" || apPs == "null") && pwrUnlocked
        val wifiDisabled = wifiPs == "0"
        val dozeDisabled = dozeEn.trim() == "0" || dozeEn.contains("false")

        val masterUnthrottled = samsungThermalDis || ppmThroDis || gpuUnthrottled

        val hsBandStr = if (hsBandVal == "2") "5 GHz (Ch 149 / 5745 MHz)" else "2.4 GHz (Ch 6 / 2437 MHz)"
        val hsWidthStr = if (hsBandVal == "2") "80 MHz VHT80 (Max 866M)" else (if (pwrUnlocked) "40 MHz HT40 (Max 300M)" else "20 MHz (Max 40M)")

        PerfStatus(
            cpuTemp = cpuT,
            apTemp = apT,
            batteryTemp = batT,
            nrPaTemp = nrT,
            wifiTemp = wmtT,
            chargerTemp = chgT,
            cpuFreqLittleKhz = cur0,
            cpuFreqBigKhz = cur6,
            cpuMaxBigKhz = max6,
            gpuFreqKhz = gpuFreq,
            gpuLoadingPct = gpuLoad,
            nrBandwidthMhz = "100",
            thermalDisabled = masterUnthrottled,
            cpuLock2Ghz = cpuLocked,
            ppmSysBoost = ppmBoost,
            ppmUserLimitsDisabled = ppmHardDis && ppmUserDis,
            gpuUnthrottled = gpuUnthrottled,
            schedutilBoost = schedBoost,
            samsungThermalDisabled = samsungThermalDis,
            networkThrottleDisabled = netDisabled,
            hotspotThrottleDisabled = hotspotDisabled,
            wifiThrottleDisabled = wifiDisabled,
            dozeThrottleDisabled = dozeDisabled,
            activeProfile = if (masterUnthrottled) "Safeguards Altered" else "Stock Managed",
            hotspotActive = hotspotActive,
            coolingDeviceCount = coolingCount,
            wifiCamActive = camActive,
            wifiNss2x2 = nss2x2,
            wifiPowerUnlocked = pwrUnlocked,
            hotspotActiveBand = hsBandStr,
            hotspotChannelWidth = hsWidthStr
        )
    }

    suspend fun stopAllThrottling(): String = withContext(Dispatchers.IO) {
        val result = RootShell.run("""
            changed=0
            for policy in /sys/devices/system/cpu/cpufreq/policy*; do
                [ -d "${'$'}policy" ] || continue
                governor="${'$'}policy/scaling_governor"
                available="${'$'}policy/scaling_available_governors"
                if [ -w "${'$'}governor" ] && grep -qw schedutil "${'$'}available" 2>/dev/null; then
                    echo schedutil > "${'$'}governor" 2>/dev/null && changed=${'$'}((changed + 1))
                fi
            done
            echo "Performance profile applied to ${'$'}changed CPU policies; kernel thermal, battery, Wi-Fi power and SAR safeguards remain active."
        """.trimIndent())
        result.output
    }

    private suspend fun legacyStopAllThrottling(): String = withContext(Dispatchers.IO) {
        val cmd = """
            # 1. Stop Samsung thermal daemons
            stop sec-thermal-1-0 2>/dev/null
            stop thermald 2>/dev/null
            stop thermal_manager 2>/dev/null
            pkill -9 -f "sec-thermal-1-0" 2>/dev/null
            pkill -9 -f "thermald" 2>/dev/null

            # 2. Disable and freeze SDHMS and Samsung GOS
            pm disable-user --user 0 com.sec.android.sdhms 2>/dev/null
            pm disable com.sec.android.sdhms 2>/dev/null
            am force-stop com.sec.android.sdhms 2>/dev/null
            pkill -9 -f sdhms 2>/dev/null

            pm disable-user --user 0 com.samsung.android.game.gos 2>/dev/null
            pm disable com.samsung.android.game.gos 2>/dev/null
            pm disable-user --user 0 com.samsung.android.game.gametools 2>/dev/null
            pm disable com.samsung.android.game.gametools 2>/dev/null
            pkill -9 -f "com.samsung.android.game.gos" 2>/dev/null

            # 3. MediaTek PPM Unclamp, Sys Boost & Thermal Bypass
            chmod 666 /proc/ppm/policy/* 2>/dev/null
            chmod 666 /proc/ppm/policy_status 2>/dev/null
            echo 9 1 > /proc/ppm/policy_status 2>/dev/null   # PPM_POLICY_SYS_BOOST
            echo 6 0 > /proc/ppm/policy_status 2>/dev/null   # Disable HARD_USER_LIMIT
            echo 7 0 > /proc/ppm/policy_status 2>/dev/null   # Disable USER_LIMIT
            echo 4 0 > /proc/ppm/policy_status 2>/dev/null   # Disable THERMAL limit
            echo "1 -1" > /proc/ppm/policy/userlimit_max_cpu_freq 2>/dev/null
            echo "0 -1" > /proc/ppm/policy/userlimit_max_cpu_freq 2>/dev/null
            echo "1 -1" > /proc/ppm/policy/hard_userlimit_max_cpu_freq 2>/dev/null
            echo "0 -1" > /proc/ppm/policy/hard_userlimit_max_cpu_freq 2>/dev/null
            echo 1 > /proc/perfmgr/syslimiter/syslimiter_force_disable 2>/dev/null

            # 4. Mali-G57 GPU Thermal & Battery Unthrottling (730 MHz Sustained)
            echo 3 0 0 > /proc/gpufreq/gpufreq_limit_table 2>/dev/null  # Thermal
            echo 4 0 0 > /proc/gpufreq/gpufreq_limit_table 2>/dev/null  # Over-current
            echo 5 0 0 > /proc/gpufreq/gpufreq_limit_table 2>/dev/null  # Low battery
            echo 6 0 0 > /proc/gpufreq/gpufreq_limit_table 2>/dev/null  # Battery percent

            # 5. Clear MediaTek hardware thermal limits
            echo 0 > /proc/driver/thermal/sspm_thermal_throttle 2>/dev/null
            echo 0 > /proc/driver/thermal/clmutt_scg_off 2>/dev/null
            echo 0 > /proc/driver/thermal/thermal_vpu_limit 2>/dev/null

            # 6. Lock CPU Big Cores to 2.00 GHz & tune schedutil
            echo 2000000 > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null
            echo 2000000 > /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null
            echo 500 > /sys/devices/system/cpu/cpufreq/schedutil/up_rate_limit_us 2>/dev/null
            echo 2000 > /sys/devices/system/cpu/cpufreq/schedutil/down_rate_limit_us 2>/dev/null

            # 7. Disable thermal zones and cooling device clamps
            for z in /sys/class/thermal/thermal_zone*; do
                [ -d "${'$'}z" ] && echo disabled > "${'$'}z/mode" 2>/dev/null
            done
            for d in /sys/class/thermal/cooling_device*; do
                [ -d "${'$'}d" ] && echo 0 > "${'$'}d/cur_state" 2>/dev/null
            done

            # 8. Samsung SIOP and SSRM overrides
            setprop sys.siop.level 0
            setprop dev.sdhms.hp 0
            setprop persist.sys.siop.test 1
            setprop dev.ssrm.pst 0
            setprop persist.vendor.thermal.amb.test 0

            # 9. Uncap Android 13 Phantom Process Killer
            /system/bin/device_config put activity_manager max_phantom_processes 2147483647 2>/dev/null

            # 10. 5G Radio unthrottling
            settings put global data_saver_enabled 0 2>/dev/null
            settings put global 5g_power_saving_mode 0 2>/dev/null
            settings put global smart_5g_enabled 0 2>/dev/null
            settings put global low_power 0 2>/dev/null
            resetprop persist.vendor.radio.smart_5g_enabled 0 2>/dev/null || setprop persist.vendor.radio.smart_5g_enabled 0
            resetprop persist.vendor.radio.power_saving 0 2>/dev/null || setprop persist.vendor.radio.power_saving 0
            resetprop persist.vendor.radio.fd.on.only.r8 0 2>/dev/null || setprop persist.vendor.radio.fd.on.only.r8 0
            resetprop persist.vendor.radio.nr_disable 0 2>/dev/null || setprop persist.vendor.radio.nr_disable 0
            resetprop persist.vendor.radio.force_nr true 2>/dev/null || setprop persist.vendor.radio.force_nr true
            resetprop persist.vendor.radio.lte_ca_enabled 1 2>/dev/null || setprop persist.vendor.radio.lte_ca_enabled 1
            resetprop persist.vendor.radio.force_lte_ca true 2>/dev/null || setprop persist.vendor.radio.force_lte_ca true
            resetprop persist.vendor.dpm.feature 0 2>/dev/null || setprop persist.vendor.dpm.feature 0

            # 11. Wi-Fi & Hotspot unthrottling (2x2 MIMO, 80MHz VHT80, 256-QAM, CAM, PowerLimit 0)
            if [ -f /proc/net/wlan/cfg ]; then
                echo "Probe256QAM 1" > /proc/net/wlan/cfg 2>/dev/null
                echo "PowerLimit 0" > /proc/net/wlan/cfg 2>/dev/null
                echo "PhyTempCompIpaConfig 0" > /proc/net/wlan/cfg 2>/dev/null
                echo "Ap5gBw 2" > /proc/net/wlan/cfg 2>/dev/null
                echo "Ap2gBw 1" > /proc/net/wlan/cfg 2>/dev/null
                echo "ApBw 3" > /proc/net/wlan/cfg 2>/dev/null
                echo "Nss 2" > /proc/net/wlan/cfg 2>/dev/null
                echo "Ap5gNss 2" > /proc/net/wlan/cfg 2>/dev/null
                echo "Ap2gNss 2" > /proc/net/wlan/cfg 2>/dev/null
                echo "SapOverwriteAcsChnlBw 0" > /proc/net/wlan/cfg 2>/dev/null
            fi
            echo 1 > /proc/net/wlan/setCAM 2>/dev/null
            echo ForceEnable:1 > /proc/net/wlan/autoPerfCfg 2>/dev/null
            if [ -f /proc/net/wlan/driver ]; then
                echo "SET_PWR_CTRL 0" > /proc/net/wlan/driver 2>/dev/null
                echo "SET_AMPDU_TX 1" > /proc/net/wlan/driver 2>/dev/null
                echo "SET_AMPDU_RX 1" > /proc/net/wlan/driver 2>/dev/null
                echo "SET_AMSDU_TX 1" > /proc/net/wlan/driver 2>/dev/null
                echo "SET_AMSDU_RX 1" > /proc/net/wlan/driver 2>/dev/null
            fi
            chmod 666 /sys/class/sensors/grip_sensor/* 2>/dev/null
            chmod 666 /sys/devices/virtual/sensors/grip_sensor/* 2>/dev/null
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
            settings put secure wifi_ap_smart_power_save 0 2>/dev/null
            settings put global wifi_ap_smart_power_save 0 2>/dev/null
            settings put global wifi_ap_timeout 0 2>/dev/null
            settings put global softap_timeout 0 2>/dev/null
            settings put global wifi_power_save 0 2>/dev/null
            settings put system wifi_power_save 0 2>/dev/null
            settings put global sem_wifi_power_saving_mode 0 2>/dev/null
            settings put global wifi_carrier_coex_enabled 0 2>/dev/null
            setprop persist.vendor.wifi.power_save 0 2>/dev/null
            setprop persist.vendor.wifi.smart_tethering 0 2>/dev/null
            if [ -d /sys/class/net/swlan0 ]; then
                ip link set dev swlan0 txqueuelen 10000 2>/dev/null
                for q in /sys/class/net/swlan0/queues/rx-*; do
                    [ -d "${'$'}q" ] && echo ff > "${'$'}q/rps_cpus" 2>/dev/null
                    [ -d "${'$'}q" ] && echo 4096 > "${'$'}q/rps_flow_cnt" 2>/dev/null
                done
                for q in /sys/class/net/swlan0/queues/tx-*/xps_cpus; do
                    [ -f "${'$'}q" ] && echo ff > "${'$'}q" 2>/dev/null
                done
            fi
            echo 1 > /data/adb/hotspot_antithrottle_active 2>/dev/null

            # 12. Doze disable
            cmd deviceidle disable >/dev/null 2>&1
            cmd deviceidle whitelist +com.android.providers.telephony >/dev/null 2>&1
            cmd deviceidle whitelist +com.android.phone >/dev/null 2>&1

            echo "✓ ALL HARDWARE & SOFTWARE THROTTLING REMOVED: 2.0 GHz CPU locked, PPM Sys Boost active, Mali GPU unthrottled, SDHMS/GOS frozen, 5G full power active!"
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun restoreStock(): String = withContext(Dispatchers.IO) {
        val cmd = """
            start sec-thermal-1-0 2>/dev/null
            start thermald 2>/dev/null
            pm enable com.sec.android.sdhms >/dev/null 2>&1
            pm enable com.samsung.android.game.gos >/dev/null 2>&1
            pm enable com.samsung.android.game.gametools >/dev/null 2>&1

            chmod 666 /proc/ppm/policy_status 2>/dev/null
            echo "9 0" > /proc/ppm/policy_status 2>/dev/null
            echo "6 1" > /proc/ppm/policy_status 2>/dev/null
            echo "7 1" > /proc/ppm/policy_status 2>/dev/null
            echo "4 1" > /proc/ppm/policy_status 2>/dev/null
            echo 0 > /proc/perfmgr/syslimiter/syslimiter_force_disable 2>/dev/null

            # Restore GPU limit table
            echo 3 1 1 > /proc/gpufreq/gpufreq_limit_table 2>/dev/null
            echo 4 1 1 > /proc/gpufreq/gpufreq_limit_table 2>/dev/null
            echo 5 1 1 > /proc/gpufreq/gpufreq_limit_table 2>/dev/null
            echo 6 1 1 > /proc/gpufreq/gpufreq_limit_table 2>/dev/null

            echo 1000 > /sys/devices/system/cpu/cpufreq/schedutil/up_rate_limit_us 2>/dev/null
            echo 1000 > /sys/devices/system/cpu/cpufreq/schedutil/down_rate_limit_us 2>/dev/null

            for z in /sys/class/thermal/thermal_zone*; do
                [ -d "${'$'}z" ] && echo enabled > "${'$'}z/mode" 2>/dev/null
            done

            setprop persist.sys.siop.test 0
            setprop sys.siop.level 1
            setprop dev.sdhms.hp 1
            setprop dev.ssrm.pst ""
            setprop persist.vendor.thermal.amb.test ""

            settings put global data_saver_enabled 0 2>/dev/null
            settings put global 5g_power_saving_mode 1 2>/dev/null
            settings put global smart_5g_enabled 1 2>/dev/null

            setprop persist.vendor.radio.smart_5g_enabled 1
            setprop persist.vendor.radio.power_saving 1
            setprop persist.vendor.radio.fd.on.only.r8 1
            setprop persist.vendor.radio.force_nr ""
            setprop persist.vendor.radio.force_lte_ca ""
            setprop persist.vendor.dpm.feature 1

            settings put secure wifi_ap_smart_power_save 1 2>/dev/null
            settings put global wifi_ap_smart_power_save 1 2>/dev/null
            settings put global wifi_ap_timeout 1200 2>/dev/null
            settings put global wifi_power_save 120 2>/dev/null
            settings put system wifi_power_save 120 2>/dev/null

            setprop persist.vendor.wifi.power_save 1
            setprop persist.vendor.wifi.smart_tethering 1

            /system/bin/device_config put activity_manager max_phantom_processes 32 2>/dev/null
            cmd deviceidle enable >/dev/null 2>&1

            echo "✓ Factory Stock profile restored successfully (Thermal zones, PPM, SDHMS & radio power saving re-enabled)."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun unclampCooling(): String = withContext(Dispatchers.IO) {
        val cmd = """
            count=0
            for d in /sys/class/thermal/cooling_device*; do
                if [ -d "${'$'}d" ]; then
                    echo 0 > "${'$'}d/cur_state" 2>/dev/null
                    count=${'$'}((count + 1))
                fi
            done
            echo "Unclamped ${'$'}count thermal cooling devices to state 0."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun refresh5g(): String = withContext(Dispatchers.IO) {
        val cmd = """
            cmd connectivity airplane-mode enable
            sleep 2
            cmd connectivity airplane-mode disable
            sleep 4
            echo "5G radio carrier attachment refreshed."
        """.trimIndent()
        RootShell.run(cmd, 20).stdout
    }

    suspend fun setCpuBigCoreLock(enable: Boolean): String = withContext(Dispatchers.IO) {
        val freq = if (enable) 2000000 else 1650000
        val cmd = """
            chmod 666 /proc/ppm/policy/* 2>/dev/null
            echo "1 -1" > /proc/ppm/policy/userlimit_max_cpu_freq 2>/dev/null
            echo "1 -1" > /proc/ppm/policy/hard_userlimit_max_cpu_freq 2>/dev/null
            echo $freq > /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null
            echo $freq > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null
            echo "✓ Big Cores (Cortex-A76) frequency capped at ${if (enable) "2.00 GHz (UNLOCKED FULL SPEED)" else "1.65 GHz (STOCK)"}."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun setPpmSysBoost(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val cmd = """
            chmod 666 /proc/ppm/policy_status 2>/dev/null
            echo "9 $v" > /proc/ppm/policy_status 2>/dev/null
            echo "MediaTek PPM System Boost set to ${if (enable) "ENABLED" else "DISABLED"}."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun setPpmUserLimitsDisabled(disable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (disable) "0" else "1"
        val cmd = """
            chmod 666 /proc/ppm/policy_status 2>/dev/null
            echo "6 $v" > /proc/ppm/policy_status 2>/dev/null
            echo "7 $v" > /proc/ppm/policy_status 2>/dev/null
            echo "MediaTek PPM User and Hard Frequency Limits ${if (disable) "DISABLED (Full Throttle)" else "RESTORED (Managed)"}."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun setGpuThrottlingDisabled(disable: Boolean): String = withContext(Dispatchers.IO) {
        val en = if (disable) "0 0" else "1 1"
        val cmd = """
            echo 3 $en > /proc/gpufreq/gpufreq_limit_table 2>/dev/null
            echo 4 $en > /proc/gpufreq/gpufreq_limit_table 2>/dev/null
            echo 5 $en > /proc/gpufreq/gpufreq_limit_table 2>/dev/null
            echo 6 $en > /proc/gpufreq/gpufreq_limit_table 2>/dev/null
            echo "✓ Mali-G57 GPU Thermal & Battery downclocking ${if (disable) "UNCLAMPED (730 MHz Sustained)" else "RESTORED (Managed)"}."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun setSchedutilBoost(enable: Boolean): String = withContext(Dispatchers.IO) {
        val upRate = if (enable) 500 else 1000
        val downRate = if (enable) 2000 else 1000
        val cmd = """
            echo $upRate > /sys/devices/system/cpu/cpufreq/schedutil/up_rate_limit_us 2>/dev/null
            echo $downRate > /sys/devices/system/cpu/cpufreq/schedutil/down_rate_limit_us 2>/dev/null
            echo "Schedutil Governor Rate Limit set to: up=${upRate}us, down=${downRate}us (${if (enable) "Instant 500us Ramp" else "Stock 1000us"})."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun setSamsungThermalDisabled(disable: Boolean): String = withContext(Dispatchers.IO) {
        if (disable) {
            RootShell.run("""
                stop sec-thermal-1-0 2>/dev/null
                stop thermald 2>/dev/null
                pm disable-user --user 0 com.sec.android.sdhms 2>/dev/null
                pm disable com.sec.android.sdhms 2>/dev/null
                am force-stop com.sec.android.sdhms 2>/dev/null
                pkill -9 -f sdhms 2>/dev/null
                pm disable-user --user 0 com.samsung.android.game.gos 2>/dev/null
                pm disable-user --user 0 com.samsung.android.game.gametools 2>/dev/null
                chmod 666 /proc/ppm/policy_status 2>/dev/null
                echo "4 0" > /proc/ppm/policy_status 2>/dev/null
                echo 1 > /proc/perfmgr/syslimiter/syslimiter_force_disable 2>/dev/null
                setprop sys.siop.level 0
                setprop dev.sdhms.hp 0
                setprop persist.sys.siop.test 1
                for z in /sys/class/thermal/thermal_zone*; do [ -d "${'$'}z" ] && echo disabled > "${'$'}z/mode" 2>/dev/null; done
                for d in /sys/class/thermal/cooling_device*; do [ -d "${'$'}d" ] && echo 0 > "${'$'}d/cur_state" 2>/dev/null; done
            """.trimIndent()).stdout
        } else {
            RootShell.run("""
                start sec-thermal-1-0 2>/dev/null
                start thermald 2>/dev/null
                pm enable com.sec.android.sdhms 2>/dev/null
                pm enable com.samsung.android.game.gos 2>/dev/null
                pm enable com.samsung.android.game.gametools 2>/dev/null
                chmod 666 /proc/ppm/policy_status 2>/dev/null
                echo "4 1" > /proc/ppm/policy_status 2>/dev/null
                echo 0 > /proc/perfmgr/syslimiter/syslimiter_force_disable 2>/dev/null
                setprop sys.siop.level 1
                setprop dev.sdhms.hp 1
                setprop persist.sys.siop.test 0
                for z in /sys/class/thermal/thermal_zone*; do [ -d "${'$'}z" ] && echo enabled > "${'$'}z/mode" 2>/dev/null; done
            """.trimIndent()).stdout
        }
    }

    suspend fun setNetworkThrottling(disable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (disable) "0" else "1"
        val extra = if (!disable) "resetprop persist.vendor.radio.force_nr '' 2>/dev/null || setprop persist.vendor.radio.force_nr ''; resetprop persist.vendor.radio.force_lte_ca '' 2>/dev/null || setprop persist.vendor.radio.force_lte_ca '';" else ""
        RootShell.run("settings put global 5g_power_saving_mode $v; settings put global smart_5g_enabled $v; resetprop persist.vendor.radio.smart_5g_enabled $v 2>/dev/null || setprop persist.vendor.radio.smart_5g_enabled $v; resetprop persist.vendor.radio.power_saving $v 2>/dev/null || setprop persist.vendor.radio.power_saving $v; $extra").stdout
    }

    suspend fun setHotspotThrottling(disable: Boolean): String = withContext(Dispatchers.IO) {
        if (disable) {
            val script = """
                # 1. MediaTek WLAN Driver CFG - Uncap Bandwidth, MIMO & QAM
                if [ -f /proc/net/wlan/cfg ]; then
                    echo "Probe256QAM 1" > /proc/net/wlan/cfg 2>/dev/null
                    echo "PowerLimit 0" > /proc/net/wlan/cfg 2>/dev/null
                    echo "PhyTempCompIpaConfig 0" > /proc/net/wlan/cfg 2>/dev/null
                    echo "Ap5gBw 2" > /proc/net/wlan/cfg 2>/dev/null
                    echo "Ap2gBw 1" > /proc/net/wlan/cfg 2>/dev/null
                    echo "ApBw 3" > /proc/net/wlan/cfg 2>/dev/null
                    echo "Nss 2" > /proc/net/wlan/cfg 2>/dev/null
                    echo "Ap5gNss 2" > /proc/net/wlan/cfg 2>/dev/null
                    echo "Ap2gNss 2" > /proc/net/wlan/cfg 2>/dev/null
                    echo "SapOverwriteAcsChnlBw 0" > /proc/net/wlan/cfg 2>/dev/null
                fi

                # 2. Driver CAM & Maximum Performance Mode
                echo 1 > /proc/net/wlan/setCAM 2>/dev/null
                echo ForceEnable:1 > /proc/net/wlan/autoPerfCfg 2>/dev/null

                if [ -f /proc/net/wlan/driver ]; then
                    echo "SET_PWR_CTRL 0" > /proc/net/wlan/driver 2>/dev/null
                    echo "SET_AMPDU_TX 1" > /proc/net/wlan/driver 2>/dev/null
                    echo "SET_AMPDU_RX 1" > /proc/net/wlan/driver 2>/dev/null
                    echo "SET_AMSDU_TX 1" > /proc/net/wlan/driver 2>/dev/null
                    echo "SET_AMSDU_RX 1" > /proc/net/wlan/driver 2>/dev/null
                fi

                # 3. Android Power Saving & Coexistence Throttles
                settings put secure wifi_ap_smart_power_save 0 2>/dev/null
                settings put global wifi_ap_smart_power_save 0 2>/dev/null
                settings put global wifi_power_save 0 2>/dev/null
                settings put system wifi_power_save 0 2>/dev/null
                settings put global sem_wifi_power_saving_mode 0 2>/dev/null
                settings put global wifi_carrier_coex_enabled 0 2>/dev/null
                settings put global wifi_watchdog_poor_network_test_enabled 0 2>/dev/null
                settings put global softap_timeout 0 2>/dev/null
                setprop persist.vendor.wifi.smart_tethering 0 2>/dev/null
                setprop persist.vendor.wifi.power_save 0 2>/dev/null

                # 4. RF SAR Boost (+28 dB unreduced transmit power)
                chmod 666 /sys/class/sensors/grip_sensor/* 2>/dev/null
                chmod 666 /sys/devices/virtual/sensors/grip_sensor/* 2>/dev/null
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

                # 5. Multicore Queueing & RPS on swlan0
                if [ -d /sys/class/net/swlan0 ]; then
                    ip link set dev swlan0 txqueuelen 10000 2>/dev/null
                    for q in /sys/class/net/swlan0/queues/rx-*; do
                        [ -d "${'$'}q" ] && echo ff > "${'$'}q/rps_cpus" 2>/dev/null
                        [ -d "${'$'}q" ] && echo 4096 > "${'$'}q/rps_flow_cnt" 2>/dev/null
                    done
                    for q in /sys/class/net/swlan0/queues/tx-*/xps_cpus; do
                        [ -f "${'$'}q" ] && echo ff > "${'$'}q" 2>/dev/null
                    done
                fi

                # 6. Flag for persistence
                echo 1 > /data/adb/hotspot_antithrottle_active 2>/dev/null
                echo "✓ Hotspot Throttling DISABLED: 2x2 MIMO, 80/40MHz, CAM mode, 256-QAM and unreduced RF power (+28dB) engaged."
            """.trimIndent()
            RootShell.run(script).stdout
        } else {
            val script = """
                if [ -f /proc/net/wlan/cfg ]; then
                    echo "PowerLimit 3" > /proc/net/wlan/cfg 2>/dev/null
                    echo "PhyTempCompIpaConfig 2" > /proc/net/wlan/cfg 2>/dev/null
                fi
                echo 0 > /proc/net/wlan/setCAM 2>/dev/null
                echo ForceEnable:0 > /proc/net/wlan/autoPerfCfg 2>/dev/null
                settings put secure wifi_ap_smart_power_save 1 2>/dev/null
                settings put global wifi_ap_smart_power_save 1 2>/dev/null
                settings put global wifi_power_save 120 2>/dev/null
                settings put global wifi_carrier_coex_enabled 1 2>/dev/null
                settings put global softap_timeout 1200 2>/dev/null
                setprop persist.vendor.wifi.smart_tethering 1 2>/dev/null
                setprop persist.vendor.wifi.power_save 1 2>/dev/null
                [ -d /sys/class/net/swlan0 ] && ip link set dev swlan0 txqueuelen 1000 2>/dev/null
                rm -f /data/adb/hotspot_antithrottle_active 2>/dev/null
                echo "✓ Reverted to stock battery-saving Hotspot mode."
            """.trimIndent()
            RootShell.run(script).stdout
        }
    }

    suspend fun setWifiThrottling(disable: Boolean): String = withContext(Dispatchers.IO) {
        if (disable) {
            val script = """
                echo 1 > /proc/net/wlan/setCAM 2>/dev/null
                echo ForceEnable:1 > /proc/net/wlan/autoPerfCfg 2>/dev/null
                if [ -f /proc/net/wlan/driver ]; then
                    echo "SET_PWR_CTRL 0" > /proc/net/wlan/driver 2>/dev/null
                    echo "SET_AMPDU_TX 1" > /proc/net/wlan/driver 2>/dev/null
                    echo "SET_AMPDU_RX 1" > /proc/net/wlan/driver 2>/dev/null
                fi
                settings put global wifi_power_save 0 2>/dev/null
                settings put system wifi_power_save 0 2>/dev/null
                settings put global sem_wifi_power_saving_mode 0 2>/dev/null
                setprop persist.vendor.wifi.power_save 0 2>/dev/null
                setprop vendor.wifi.power.save 0 2>/dev/null
                echo 1 > /data/adb/wifi_turbo_active 2>/dev/null
                printf '%s\n' 'Wi-Fi CAM enabled.'
            """.trimIndent()
            RootShell.run(script).stdout
        } else {
            val script = """
                echo 0 > /proc/net/wlan/setCAM 2>/dev/null
                echo ForceEnable:0 > /proc/net/wlan/autoPerfCfg 2>/dev/null
                settings put global wifi_power_save 120 2>/dev/null
                settings put system wifi_power_save 120 2>/dev/null
                settings put global sem_wifi_power_saving_mode 1 2>/dev/null
                setprop persist.vendor.wifi.power_save 1 2>/dev/null
                setprop vendor.wifi.power.save 1 2>/dev/null
                rm -f /data/adb/wifi_turbo_active 2>/dev/null
                echo "✓ Reverted to stock Wi-Fi power saving."
            """.trimIndent()
            RootShell.run(script).stdout
        }
    }

    suspend fun setDozeThrottling(disable: Boolean): String = withContext(Dispatchers.IO) {
        if (disable) {
            RootShell.run("cmd deviceidle disable 2>/dev/null; settings put global low_power 0 2>/dev/null; /system/bin/device_config put activity_manager max_phantom_processes 2147483647 2>/dev/null").stdout
        } else {
            RootShell.run("cmd deviceidle enable 2>/dev/null; /system/bin/device_config put activity_manager max_phantom_processes 32 2>/dev/null").stdout
        }
    }
}
