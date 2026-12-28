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
    val ppmThermalAllDisabled: Boolean = false,
    val ppmEnabledPolicies: String = "",
    val gpuUnthrottled: Boolean = false,
    val gpuPbmDisabled: Boolean = false,
    val schedutilBoost: Boolean = false,
    val cpuidleDeepDisabled: Boolean = false,
    val modemThermalUnclamped: Boolean = false,
    val wmtThermalUnclamped: Boolean = false,
    val thermalServiceOverride: Boolean = false,
    val gripSarDisabled: Boolean = false,
    val samsungThermalDisabled: Boolean = false,
    val sdhmsRunning: Boolean = false,
    val thermaldRunning: Boolean = false,
    val secThermalRunning: Boolean = false,
    val networkThrottleDisabled: Boolean = false,
    val hotspotThrottleDisabled: Boolean = false,
    val wifiThrottleDisabled: Boolean = false,
    val wifiScanThrottleDisabled: Boolean = false,
    val mobileDataAlwaysOn: Boolean = false,
    val tetherOffloadEnabled: Boolean = false,
    val dozeThrottleDisabled: Boolean = false,
    val activeProfile: String = "Stock",
    val hotspotActive: Boolean = false,
    val coolingDeviceCount: Int = 0,
    val activeCoolingCount: Int = 0,
    val wifiCamActive: Boolean = false,
    val wifiNss2x2: Boolean = false,
    val wifiPowerUnlocked: Boolean = false,
    val hotspotActiveBand: String = "2.4 GHz",
    val hotspotChannelWidth: String = "20 MHz",
    val syslimiterDisabled: Boolean = false,
    val sspmThermalOff: Boolean = false,
    val clmuttSummary: String = "",
    val irqAffinityPinned: Boolean = false
)

object PerfManager {

    suspend fun getStatus(): PerfStatus = withContext(Dispatchers.IO) {
        val script = """
            emit() { printf '%s=%s\n' "${'$'}1" "${'$'}(printf '%s' "${'$'}2" | tr '\r\n' '  ' | sed 's/  */ /g;s/^ //;s/ ${'$'}//')"; }
            cpu=0; ap=0; bat=0; nr=0; wmt=0; chg=0
            for z in /sys/class/thermal/thermal_zone*; do
                t=${'$'}(cat "${'$'}z/type" 2>/dev/null)
                val=${'$'}(cat "${'$'}z/temp" 2>/dev/null)
                case "${'$'}val" in ''|*[!0-9-]*) continue ;; esac
                case "${'$'}t" in
                    mtktscpu) cpu=${'$'}((val / 1000)) ;;
                    mtktsAP) ap=${'$'}((val / 1000)) ;;
                    battery|mtktsbattery) [ ${'$'}bat -eq 0 ] && bat=${'$'}((val / 1000)) ;;
                    mtktsbtsnrpa) nr=${'$'}((val / 1000)) ;;
                    mtktswmt) [ ${'$'}val -gt 0 ] && wmt=${'$'}((val / 1000)) ;;
                    mtktscharger) chg=${'$'}((val / 1000)) ;;
                esac
            done

            cur0=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_cur_freq 2>/dev/null || echo 0)
            cur6=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/scaling_cur_freq 2>/dev/null || echo 0)
            max6=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null || echo 0)

            gpu_var=${'$'}(cat /proc/gpufreq/gpufreq_var_dump 2>/dev/null)
            gpu_freq=${'$'}(echo "${'$'}gpu_var" | grep -o 'real) freq: [0-9]*' | head -n 1 | awk '{print ${'$'}3}')
            gpu_load=${'$'}(echo "${'$'}gpu_var" | grep -o 'gpu_loading = [0-9]*' | head -n 1 | awk '{print ${'$'}3}')
            [ -z "${'$'}gpu_freq" ] && gpu_freq=0
            [ -z "${'$'}gpu_load" ] && gpu_load=0

            ppm_stat=${'$'}(cat /proc/ppm/policy_status 2>/dev/null)
            ppm_boost=${'$'}(echo "${'$'}ppm_stat" | grep -i 'PPM_POLICY_SYS_BOOST' | grep -c 'enabled')
            ppm_hard_dis=${'$'}(echo "${'$'}ppm_stat" | grep -i 'PPM_POLICY_HARD_USER_LIMIT' | grep -c 'disabled')
            ppm_user_dis=${'$'}(echo "${'$'}ppm_stat" | grep -i 'PPM_POLICY_USER_LIMIT:' | grep -c 'disabled')
            ppm_thro_dis=${'$'}(echo "${'$'}ppm_stat" | grep -i 'PPM_POLICY_THERMAL' | grep -c 'disabled')
            ppm_pwr_dis=${'$'}(echo "${'$'}ppm_stat" | grep -i 'PPM_POLICY_PWR_THRO' | grep -c 'disabled')
            ppm_dlpt_dis=${'$'}(echo "${'$'}ppm_stat" | grep -i 'PPM_POLICY_DLPT' | grep -c 'disabled')
            ppm_force_dis=${'$'}(echo "${'$'}ppm_stat" | grep -i 'PPM_POLICY_FORCE_LIMIT' | grep -c 'disabled')
            ppm_on_list=${'$'}(echo "${'$'}ppm_stat" | grep 'enabled' | sed -n 's/.*\[\([0-9]*\)\].*/\1/p' | tr '\n' ',')

            # Match exact table row column $1 (avoid header line "means disable THERMAL ... & ...")
            gpu_lim=${'$'}(cat /proc/gpufreq/gpufreq_limit_table 2>/dev/null)
            gpu_therm_en=${'$'}(echo "${'$'}gpu_lim" | awk '${'$'}1=="THERMAL"{print ${'$'}5; exit}')
            gpu_pbm_en=${'$'}(echo "${'$'}gpu_lim" | awk '${'$'}1=="PBM"{print ${'$'}5; exit}')
            gpu_unthrottled=0; [ "${'$'}gpu_therm_en" = "0" ] && gpu_unthrottled=1
            gpu_pbm_dis=0; [ "${'$'}gpu_pbm_en" = "0" ] && gpu_pbm_dis=1

            up_rate=${'$'}(cat /sys/devices/system/cpu/cpufreq/schedutil/up_rate_limit_us 2>/dev/null || echo 1000)
            sched_boost=0; [ "${'$'}up_rate" -le 500 ] 2>/dev/null && sched_boost=1

            idle_found=0; idle_dis=1
            for s in /sys/devices/system/cpu/cpu0/cpuidle/state[1-9]; do
                [ -f "${'$'}s/disable" ] || continue
                idle_found=1
                [ "${'$'}(cat "${'$'}s/disable" 2>/dev/null)" != "1" ] && idle_dis=0
            done
            [ "${'$'}idle_found" = "0" ] && idle_dis=0

            cool_count=0; active_cool=0; mutt_active=0; wmt_active=0
            for d in /sys/class/thermal/cooling_device*; do
                [ -d "${'$'}d" ] || continue
                cool_count=${'$'}((cool_count + 1))
                ct=${'$'}(cat "${'$'}d/type" 2>/dev/null)
                cs=${'$'}(cat "${'$'}d/cur_state" 2>/dev/null || echo 0)
                if [ "${'$'}cs" != "0" ] && [ -n "${'$'}cs" ]; then
                    active_cool=${'$'}((active_cool + 1))
                    case "${'$'}ct" in
                        *mutt*|*tx-pwr*|*scg-off*|*noIMS*) mutt_active=1 ;;
                        *wmt-pa*) wmt_active=1 ;;
                    esac
                fi
            done
            ca_ctrl=${'$'}(cat /proc/driver/thermal/clmutt_ca_ctrl 2>/dev/null | grep -o '[0-9]*' | head -n 1)
            pa_ctrl=${'$'}(cat /proc/driver/thermal/clmutt_pa_ctrl 2>/dev/null | grep -o '[0-9]*' | head -n 1)
            scg_off=${'$'}(cat /proc/driver/thermal/clmutt_scg_off 2>/dev/null | grep -o '[0-9]*' | head -n 1)
            mutt_unclamped=0
            [ "${'$'}mutt_active" = "0" ] && [ "${'$'}{ca_ctrl:-0}" = "0" ] && [ "${'$'}{pa_ctrl:-0}" = "0" ] && [ "${'$'}{scg_off:-0}" = "0" ] && [ -f /data/adb/galaxy_suite_companion/modem_thermal_off ] && mutt_unclamped=1
            wmt_unclamped=0
            [ "${'$'}wmt_active" = "0" ] && [ -f /data/adb/galaxy_suite_companion/wmt_thermal_off ] && wmt_unclamped=1
            clmutt_sum="CA=${'$'}{ca_ctrl:-0} PA=${'$'}{pa_ctrl:-0} SCG_OFF=${'$'}{scg_off:-0}"

            sdhms_dis=${'$'}(pm list packages -d 2>/dev/null | grep -c 'com.sec.android.sdhms')
            sdhms_run=0; pidof com.sec.android.sdhms >/dev/null 2>&1 && sdhms_run=1
            thermald_run=0; [ "${'$'}(getprop init.svc.thermald 2>/dev/null)" = "running" ] && thermald_run=1
            sec_therm_run=0; [ "${'$'}(getprop init.svc.sec-thermal-1-0 2>/dev/null)" = "running" ] && sec_therm_run=1

            therm_ovr=0
            if [ "${'$'}sec_therm_run" = "1" ]; then
                timeout 1 dumpsys thermalservice 2>/dev/null | grep -q 'IsStatusOverride: true' && therm_ovr=1
            fi
            if [ "${'$'}therm_ovr" = "0" ] && [ -f /data/adb/galaxy_suite_companion/thermalservice_override ]; then
                therm_ovr=1
            fi

            # A96T3X6 grip_sar_enable always reads back 1 on SM-M326B; check noti_enable + RIL prop
            noti_en=${'$'}(cat /sys/class/sensors/grip_sensor/noti_enable 2>/dev/null || cat /sys/devices/virtual/sensors/grip_sensor/noti_enable 2>/dev/null || echo 1)
            backoff_val=${'$'}(getprop ril.backoffstate 2>/dev/null || echo 4)
            sar_dis_prop=${'$'}(getprop persist.vendor.radio.sar.disabled 2>/dev/null || echo 0)
            sar_off=0
            if [ "${'$'}noti_en" = "0" ] && { [ "${'$'}backoff_val" = "0" ] || [ "${'$'}sar_dis_prop" = "1" ]; }; then
                sar_off=1
            fi

            syslim=${'$'}(cat /proc/perfmgr/syslimiter/syslimiter_force_disable 2>/dev/null || echo 0)
            sspm_th=${'$'}(cat /proc/driver/thermal/sspm_thermal_throttle 2>/dev/null | grep -o '[0-9]*' | tail -n 1)

            smart5g=${'$'}(getprop persist.vendor.radio.smart_5g_enabled)
            ap_ps=${'$'}(settings get secure wifi_ap_smart_power_save 2>/dev/null || settings get global wifi_ap_smart_power_save 2>/dev/null || echo 1)
            wifi_ps=${'$'}(settings get global wifi_power_save 2>/dev/null || echo 120)
            scan_th=${'$'}(settings get global wifi_scan_throttle_enabled 2>/dev/null || echo 1)
            mdata_on=${'$'}(settings get global mobile_data_always_on 2>/dev/null || echo 0)
            toff_dis=${'$'}(settings get global tether_offload_disabled 2>/dev/null || echo 1)
            doze_st=${'$'}(dumpsys deviceidle get deep 2>/dev/null || echo UNKNOWN)
            app_sb=${'$'}(settings get global app_standby_enabled 2>/dev/null || echo 1)
            swlan0_up=0; [ -d /sys/class/net/swlan0 ] && swlan0_up=1
            cam_active=0; [ -f /data/adb/wifi_turbo_active ] && cam_active=1
            hs_band_val=${'$'}(settings get global wifi_hotspot_ap_band 2>/dev/null || echo 1)
            hs_flag=0; [ -f /data/adb/hotspot_antithrottle_active ] && hs_flag=1

            # Accept split IRQ layout (80/40/20) OR combined big-core mask (c0)
            irq_pin=0
            for irq in ${'$'}(awk -F: '/DPMAIF_AP|musb-hdrc/ {print ${'$'}1}' /proc/interrupts 2>/dev/null | tr -d ' '); do
                aff=${'$'}(cat "/proc/irq/${'$'}irq/smp_affinity" 2>/dev/null | tr 'A-F' 'a-f' | tr -d ' \n')
                case "${'$'}aff" in 80|40|c0) irq_pin=1 ;; esac
            done

            emit cpu "${'$'}cpu"
            emit ap "${'$'}ap"
            emit bat "${'$'}bat"
            emit nr "${'$'}nr"
            emit wmt "${'$'}wmt"
            emit chg "${'$'}chg"
            emit cur0 "${'$'}cur0"
            emit cur6 "${'$'}cur6"
            emit max6 "${'$'}max6"
            emit gpu_freq "${'$'}gpu_freq"
            emit gpu_load "${'$'}gpu_load"
            emit ppm_boost "${'$'}ppm_boost"
            emit ppm_hard_dis "${'$'}ppm_hard_dis"
            emit ppm_user_dis "${'$'}ppm_user_dis"
            emit ppm_thro_dis "${'$'}ppm_thro_dis"
            emit ppm_pwr_dis "${'$'}ppm_pwr_dis"
            emit ppm_dlpt_dis "${'$'}ppm_dlpt_dis"
            emit ppm_force_dis "${'$'}ppm_force_dis"
            emit ppm_on_list "${'$'}ppm_on_list"
            emit gpu_unthrottled "${'$'}gpu_unthrottled"
            emit gpu_pbm_dis "${'$'}gpu_pbm_dis"
            emit sched_boost "${'$'}sched_boost"
            emit idle_dis "${'$'}idle_dis"
            emit cool_count "${'$'}cool_count"
            emit active_cool "${'$'}active_cool"
            emit mutt_unclamped "${'$'}mutt_unclamped"
            emit wmt_unclamped "${'$'}wmt_unclamped"
            emit clmutt_sum "${'$'}clmutt_sum"
            emit sdhms_dis "${'$'}sdhms_dis"
            emit sdhms_run "${'$'}sdhms_run"
            emit thermald_run "${'$'}thermald_run"
            emit sec_therm_run "${'$'}sec_therm_run"
            emit therm_ovr "${'$'}therm_ovr"
            emit sar_off "${'$'}sar_off"
            emit syslim "${'$'}syslim"
            emit sspm_th "${'$'}{sspm_th:-0}"
            emit smart5g "${'$'}smart5g"
            emit ap_ps "${'$'}ap_ps"
            emit wifi_ps "${'$'}wifi_ps"
            emit scan_th "${'$'}scan_th"
            emit mdata_on "${'$'}mdata_on"
            emit toff_dis "${'$'}toff_dis"
            emit doze_st "${'$'}doze_st"
            emit app_sb "${'$'}app_sb"
            emit swlan0_up "${'$'}swlan0_up"
            emit cam_active "${'$'}cam_active"
            emit hs_band_val "${'$'}hs_band_val"
            emit hs_flag "${'$'}hs_flag"
            emit irq_pin "${'$'}irq_pin"
        """.trimIndent()

        val map = RootShell.run(script, timeoutSecs = 15).stdout.lineSequence().mapNotNull { line ->
            val idx = line.indexOf('=')
            if (idx <= 0) null else line.substring(0, idx).trim() to line.substring(idx + 1).trim()
        }.toMap()
        fun i(key: String, def: Int = 0) = map[key]?.toIntOrNull() ?: def
        fun s(key: String, def: String = "") = map[key]?.ifBlank { def } ?: def

        val ppmBoost = i("ppm_boost") > 0
        val ppmHardDis = i("ppm_hard_dis") > 0
        val ppmUserDis = i("ppm_user_dis") > 0
        val ppmThroDis = i("ppm_thro_dis") > 0
        val ppmPwrDis = i("ppm_pwr_dis") > 0
        val ppmDlptDis = i("ppm_dlpt_dis") > 0
        val ppmForceDis = i("ppm_force_dis") > 0
        val ppmAllThermalDis = ppmThroDis && ppmPwrDis && ppmDlptDis && ppmForceDis
        val gpuUnthrottled = i("gpu_unthrottled") > 0
        val gpuPbmDis = i("gpu_pbm_dis") > 0
        val schedBoost = i("sched_boost") > 0
        val idleDeepDis = i("idle_dis") > 0
        val muttUnclamped = i("mutt_unclamped") > 0
        val wmtUnclamped = i("wmt_unclamped") > 0
        val sdhmsDis = i("sdhms_dis") > 0
        val sdhmsRun = i("sdhms_run") > 0
        val thermaldRun = i("thermald_run") > 0
        val secThermRun = i("sec_therm_run") > 0
        val thermOvr = i("therm_ovr") > 0
        val sarOff = i("sar_off") > 0
        val syslimOff = i("syslim") == 1
        val sspmOff = i("sspm_th") == 0
        val smart5g = s("smart5g")
        val apPs = s("ap_ps", "1")
        val wifiPs = s("wifi_ps", "120")
        val scanTh = s("scan_th", "1")
        val mdataOn = s("mdata_on", "0") == "1"
        val tetherOffloadEn = s("toff_dis", "1") == "0"
        val dozeSt = s("doze_st", "UNKNOWN")
        val appSb = s("app_sb", "1")
        val hotspotActive = i("swlan0_up") == 1
        val camActive = i("cam_active") == 1
        val hsBandVal = s("hs_band_val", "1")
        val hsFlag = i("hs_flag") == 1
        val irqPinned = i("irq_pin") == 1

        val cpuLocked = i("max6") >= 2000000
        val samsungDis = sdhmsDis && !thermaldRun
        val netDisabled = smart5g == "0"
        val hotspotDisabled = (apPs == "0" || apPs == "null") && hsFlag
        val wifiDisabled = wifiPs == "0" && camActive
        val scanThOff = scanTh == "0"
        val dozeDisabled = (dozeSt.contains("ACTIVE", true) || dozeSt == "0") && appSb == "0"
        val masterUnthrottled = ppmAllThermalDis && sarOff && thermOvr && netDisabled && wifiDisabled && dozeDisabled

        PerfStatus(
            cpuTemp = i("cpu"),
            apTemp = i("ap"),
            batteryTemp = i("bat"),
            nrPaTemp = i("nr"),
            wifiTemp = i("wmt"),
            chargerTemp = i("chg"),
            cpuFreqLittleKhz = i("cur0"),
            cpuFreqBigKhz = i("cur6"),
            cpuMaxBigKhz = i("max6"),
            gpuFreqKhz = i("gpu_freq"),
            gpuLoadingPct = i("gpu_load"),
            nrBandwidthMhz = "100",
            thermalDisabled = masterUnthrottled,
            cpuLock2Ghz = cpuLocked,
            ppmSysBoost = ppmBoost,
            ppmUserLimitsDisabled = ppmHardDis && ppmUserDis,
            ppmThermalAllDisabled = ppmAllThermalDis,
            ppmEnabledPolicies = s("ppm_on_list").trimEnd(',').ifBlank { "none" },
            gpuUnthrottled = gpuUnthrottled && gpuPbmDis,
            gpuPbmDisabled = gpuPbmDis,
            schedutilBoost = schedBoost,
            cpuidleDeepDisabled = idleDeepDis,
            modemThermalUnclamped = muttUnclamped,
            wmtThermalUnclamped = wmtUnclamped,
            thermalServiceOverride = thermOvr,
            gripSarDisabled = sarOff,
            samsungThermalDisabled = samsungDis,
            sdhmsRunning = sdhmsRun,
            thermaldRunning = thermaldRun,
            secThermalRunning = secThermRun,
            networkThrottleDisabled = netDisabled,
            hotspotThrottleDisabled = hotspotDisabled,
            wifiThrottleDisabled = wifiDisabled,
            wifiScanThrottleDisabled = scanThOff,
            mobileDataAlwaysOn = mdataOn,
            tetherOffloadEnabled = tetherOffloadEn,
            dozeThrottleDisabled = dozeDisabled,
            activeProfile = when {
                masterUnthrottled -> "Network Unthrottled"
                ppmAllThermalDis || !thermaldRun || thermOvr || sarOff -> "Partially Unthrottled"
                else -> "Stock Managed"
            },
            hotspotActive = hotspotActive,
            coolingDeviceCount = i("cool_count"),
            activeCoolingCount = i("active_cool"),
            wifiCamActive = camActive,
            wifiNss2x2 = hsFlag,
            wifiPowerUnlocked = hsFlag,
            hotspotActiveBand = if (hsBandVal == "2") "5 GHz (Ch 149)" else "2.4 GHz (Ch 6)",
            hotspotChannelWidth = if (hsBandVal == "2") "80 MHz VHT80" else if (hsFlag) "40 MHz HT40" else "20 MHz",
            syslimiterDisabled = syslimOff,
            sspmThermalOff = sspmOff,
            clmuttSummary = s("clmutt_sum"),
            irqAffinityPinned = irqPinned
        )
    }

    /**
     * Master safe Network-First Anti-Throttle preset:
     * Removes software/vendor CPU, GPU, modem, Wi-Fi, SAR, Doze & scan throttling
     * while keeping hardware emergency thermal shutdowns (mtk-cl-shutdown*, *-sysrst, mtktsbattery) 100% intact.
     */
    suspend fun stopAllThrottling(): String = withContext(Dispatchers.IO) {
        val script = """
            mkdir -p /data/adb/galaxy_suite_companion
            # 1. Stop thermald/thermal_manager & disable SDHMS/GOS.
            # NOTE: Keep sec-thermal-1-0 running! Stopping it wedges system_server's
            # ThermalManagerService binder (breaking cmd thermalservice & pm install).
            # Use ThermalHAL override-status 0 instead to neutralize Android throttling.
            if timeout 3 cmd thermalservice override-status 0 >/dev/null 2>&1; then
                touch /data/adb/galaxy_suite_companion/thermalservice_override
            fi
            stop thermald 2>/dev/null
            stop thermal_manager 2>/dev/null
            pm disable-user --user 0 com.sec.android.sdhms 2>/dev/null
            pm disable-user --user 0 com.samsung.android.game.gos 2>/dev/null
            am force-stop com.sec.android.sdhms 2>/dev/null
            killall com.sec.android.sdhms 2>/dev/null || true
            setprop sys.siop.level 0 2>/dev/null || true
            setprop dev.sdhms.hp 0 2>/dev/null || true
            setprop dev.ssrm.pst 0 2>/dev/null || true

            # 2. MediaTek PPM: enable SYS_BOOST (9), disable FORCE(2)/PWR_THRO(3)/THERMAL(4)/DLPT(5)/HARD(6)/USER(7)
            chmod 666 /proc/ppm/policy_status /proc/ppm/policy/* 2>/dev/null || true
            for idx in 2 3 4 5 6 7; do echo "${'$'}idx 0" > /proc/ppm/policy_status 2>/dev/null || true; done
            echo "9 1" > /proc/ppm/policy_status 2>/dev/null || true
            for f in userlimit_max_cpu_freq hard_userlimit_max_cpu_freq; do
                echo "0 -1" > /proc/ppm/policy/${'$'}f 2>/dev/null || true
                echo "1 -1" > /proc/ppm/policy/${'$'}f 2>/dev/null || true
            done
            echo 1 > /proc/perfmgr/syslimiter/syslimiter_force_disable 2>/dev/null || true
            echo 0 > /proc/driver/thermal/sspm_thermal_throttle 2>/dev/null || true

            # 3. CPU governor & schedutil fast ramp (500us) + disable deep C-states (keep WFI 1us)
            for pol in /sys/devices/system/cpu/cpufreq/policy*; do
                [ -w "${'$'}pol/scaling_governor" ] && echo schedutil > "${'$'}pol/scaling_governor" 2>/dev/null || true
                [ -w "${'$'}pol/scaling_max_freq" ] && echo 2000000 > "${'$'}pol/scaling_max_freq" 2>/dev/null || true
            done
            echo 500 > /sys/devices/system/cpu/cpufreq/schedutil/up_rate_limit_us 2>/dev/null || true
            echo 2000 > /sys/devices/system/cpu/cpufreq/schedutil/down_rate_limit_us 2>/dev/null || true
            for s in /sys/devices/system/cpu/cpu*/cpuidle/state[1-9]/disable; do
                [ -w "${'$'}s" ] && echo 1 > "${'$'}s" 2>/dev/null || true
            done

            # 4. Mali GPU limits including PBM(7)
            for id in 0 1 3 4 5 6 7 8; do echo "${'$'}id 0 0" > /proc/gpufreq/gpufreq_limit_table 2>/dev/null || true; done

            # 5. Modem & Wi-Fi thermal limiters (SAFE ONLY: skip *-sysrst, *shutdown*, *mdoff*)
            echo 0 > /proc/driver/thermal/clmutt_ca_ctrl 2>/dev/null || true
            echo 0 > /proc/driver/thermal/clmutt_pa_ctrl 2>/dev/null || true
            echo 0 > /proc/driver/thermal/clmutt_scg_off 2>/dev/null || true
            for d in /sys/class/thermal/cooling_device*; do
                [ -d "${'$'}d" ] || continue
                ct=${'$'}(cat "${'$'}d/type" 2>/dev/null)
                case "${'$'}ct" in
                    *shutdown*|*sysrst*|*mdoff*|*battery*) continue ;;
                    *mutt*|*tx-pwr*|*scg-off*|*noIMS*|*wmt-pa*) echo 0 > "${'$'}d/cur_state" 2>/dev/null || true ;;
                esac
            done
            touch /data/adb/galaxy_suite_companion/modem_thermal_off /data/adb/galaxy_suite_companion/wmt_thermal_off

            # 6. Grip/SAR RF power backoff bypass + 5G power-saving off
            chmod 666 /sys/class/sensors/grip_sensor/* /sys/devices/virtual/sensors/grip_sensor/* 2>/dev/null || true
            echo 0 > /sys/class/sensors/grip_sensor/grip_sar_enable 2>/dev/null || true
            echo 0 > /sys/devices/virtual/sensors/grip_sensor/grip_sar_enable 2>/dev/null || true
            echo 0 > /sys/class/sensors/grip_sensor/noti_enable 2>/dev/null || true
            echo 0 > /sys/devices/virtual/sensors/grip_sensor/noti_enable 2>/dev/null || true
            echo 1 > /data/adb/sar_disabled 2>/dev/null || true
            resetprop persist.vendor.radio.sar.disabled 1 2>/dev/null || setprop persist.vendor.radio.sar.disabled 1
            resetprop persist.vendor.radio.dynamic_sar 0 2>/dev/null || setprop persist.vendor.radio.dynamic_sar 0
            resetprop ril.sar_control 0 2>/dev/null || setprop ril.sar_control 0
            resetprop ril.backoffstate 0 2>/dev/null || setprop ril.backoffstate 0
            settings put global 5g_power_saving_mode 0 2>/dev/null || true
            settings put global smart_5g_enabled 0 2>/dev/null || true
            settings put global mobile_data_always_on 1 2>/dev/null || true
            resetprop persist.vendor.radio.smart_5g_enabled 0 2>/dev/null || setprop persist.vendor.radio.smart_5g_enabled 0
            resetprop persist.vendor.radio.power_saving 0 2>/dev/null || setprop persist.vendor.radio.power_saving 0
            resetprop persist.vendor.radio.psm.disabled 1 2>/dev/null || setprop persist.vendor.radio.psm.disabled 1

            # 7. Wi-Fi & Hotspot power-save / scan throttling off
            echo 1 > /proc/net/wlan/setCAM 2>/dev/null || true
            echo ForceEnable:1 > /proc/net/wlan/autoPerfCfg 2>/dev/null || true
            settings put secure wifi_ap_smart_power_save 0 2>/dev/null || true
            settings put global wifi_ap_smart_power_save 0 2>/dev/null || true
            settings put global wifi_power_save 0 2>/dev/null || true
            settings put system wifi_power_save 0 2>/dev/null || true
            settings put global sem_wifi_power_saving_mode 0 2>/dev/null || true
            settings put global wifi_carrier_coex_enabled 0 2>/dev/null || true
            settings put global wifi_scan_throttle_enabled 0 2>/dev/null || true
            settings put global softap_timeout 0 2>/dev/null || true
            setprop persist.vendor.wifi.power_save 0 2>/dev/null || true
            setprop persist.vendor.wifi.smart_tethering 0 2>/dev/null || true
            echo 1 > /data/adb/wifi_turbo_active 2>/dev/null || true
            echo 1 > /data/adb/hotspot_antithrottle_active 2>/dev/null || true

            # 8. Android Doze, App Standby, Adaptive Battery & Phantom Process killer off
            cmd deviceidle disable >/dev/null 2>&1 || true
            settings put global low_power 0 2>/dev/null || true
            settings put global app_standby_enabled 0 2>/dev/null || true
            settings put global forced_app_standby_enabled 0 2>/dev/null || true
            settings put global adaptive_battery_management_enabled 0 2>/dev/null || true
            settings put global restricted_networking_mode 0 2>/dev/null || true
            /system/bin/device_config put activity_manager max_phantom_processes 2147483647 2>/dev/null || true

            echo "✓ ALL network-affecting software/vendor throttling DISABLED! (Hardware emergency shutdowns: mtk-cl-shutdown*, *-sysrst, mtktsbattery left 100% ACTIVE for safety.)"
        """.trimIndent()
        val res = RootShell.run(script, timeoutSecs = 25)
        res.output.ifBlank { "Anti-throttling profile applied." }
    }

    suspend fun restoreStock(): String = withContext(Dispatchers.IO) {
        val cmd = """
            start thermald 2>/dev/null
            timeout 3 cmd thermalservice reset 2>/dev/null || true
            rm -f /data/adb/galaxy_suite_companion/thermalservice_override
            pm enable com.sec.android.sdhms >/dev/null 2>&1
            pm enable com.samsung.android.game.gos >/dev/null 2>&1

            chmod 666 /proc/ppm/policy_status 2>/dev/null
            echo "9 0" > /proc/ppm/policy_status 2>/dev/null
            for idx in 2 3 4 5 6 7; do echo "${'$'}idx 1" > /proc/ppm/policy_status 2>/dev/null; done
            echo 0 > /proc/perfmgr/syslimiter/syslimiter_force_disable 2>/dev/null

            for id in 0 1 3 4 5 6 7 8; do echo "${'$'}id 1 1" > /proc/gpufreq/gpufreq_limit_table 2>/dev/null; done
            echo 1000 > /sys/devices/system/cpu/cpufreq/schedutil/up_rate_limit_us 2>/dev/null
            echo 1000 > /sys/devices/system/cpu/cpufreq/schedutil/down_rate_limit_us 2>/dev/null
            for s in /sys/devices/system/cpu/cpu*/cpuidle/state[1-9]/disable; do [ -w "${'$'}s" ] && echo 0 > "${'$'}s" 2>/dev/null; done

            for z in /sys/class/thermal/thermal_zone*; do [ -d "${'$'}z" ] && echo enabled > "${'$'}z/mode" 2>/dev/null; done
            rm -f /data/adb/galaxy_suite_companion/modem_thermal_off /data/adb/galaxy_suite_companion/wmt_thermal_off /data/adb/sar_disabled /data/adb/wifi_turbo_active /data/adb/hotspot_antithrottle_active

            echo 1 > /sys/class/sensors/grip_sensor/grip_sar_enable 2>/dev/null
            echo 1 > /sys/class/sensors/grip_sensor/noti_enable 2>/dev/null
            resetprop persist.vendor.radio.sar.disabled 0 2>/dev/null || setprop persist.vendor.radio.sar.disabled 0
            resetprop persist.vendor.radio.dynamic_sar 1 2>/dev/null || setprop persist.vendor.radio.dynamic_sar 1
            resetprop ril.sar_control 1 2>/dev/null || setprop ril.sar_control 1
            resetprop ril.backoffstate 268437508 2>/dev/null || setprop ril.backoffstate 268437508

            setprop sys.siop.level 1
            setprop dev.sdhms.hp 1
            settings put global 5g_power_saving_mode 1 2>/dev/null
            settings put global smart_5g_enabled 1 2>/dev/null
            settings put global mobile_data_always_on 0 2>/dev/null
            settings put global wifi_scan_throttle_enabled 1 2>/dev/null
            settings put secure wifi_ap_smart_power_save 1 2>/dev/null
            settings put global wifi_ap_smart_power_save 1 2>/dev/null
            settings put global wifi_power_save 120 2>/dev/null
            settings put global app_standby_enabled 1 2>/dev/null
            settings put global adaptive_battery_management_enabled 1 2>/dev/null
            /system/bin/device_config put activity_manager max_phantom_processes 32 2>/dev/null
            cmd deviceidle enable >/dev/null 2>&1

            echo "✓ Factory stock thermal, power-saving, and radio protections restored."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun unclampCooling(): String = withContext(Dispatchers.IO) {
        val cmd = """
            count=0
            for d in /sys/class/thermal/cooling_device*; do
                [ -d "${'$'}d" ] || continue
                ct=${'$'}(cat "${'$'}d/type" 2>/dev/null)
                case "${'$'}ct" in
                    *shutdown*|*sysrst*|*mdoff*|*battery*) continue ;;
                    *) echo 0 > "${'$'}d/cur_state" 2>/dev/null && count=${'$'}((count + 1)) ;;
                esac
            done
            echo "Unclamped ${'$'}count non-emergency cooling devices to state 0 (emergency shutdown coolers untouched)."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun refresh5g(): String = withContext(Dispatchers.IO) {
        RootShell.run("cmd connectivity airplane-mode enable; sleep 2; cmd connectivity airplane-mode disable; sleep 4; echo '5G radio carrier attachment refreshed.'", 20).stdout
    }

    suspend fun setCpuBigCoreLock(enable: Boolean): String = withContext(Dispatchers.IO) {
        val freq = if (enable) 2000000 else 1650000
        RootShell.run("chmod 666 /proc/ppm/policy/* 2>/dev/null; echo '1 -1' > /proc/ppm/policy/userlimit_max_cpu_freq 2>/dev/null; echo '1 -1' > /proc/ppm/policy/hard_userlimit_max_cpu_freq 2>/dev/null; echo $freq > /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null; echo $freq > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null; echo 'CPU cap set to ${if (enable) "2.00 GHz" else "1.65 GHz"}.'").stdout
    }

    suspend fun setPpmSysBoost(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        RootShell.run("chmod 666 /proc/ppm/policy_status 2>/dev/null; echo '9 $v' > /proc/ppm/policy_status 2>/dev/null; echo 'PPM SYS_BOOST: ${if (enable) "ENABLED" else "DISABLED"}.'").stdout
    }

    suspend fun setPpmUserLimitsDisabled(disable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (disable) "0" else "1"
        RootShell.run("chmod 666 /proc/ppm/policy_status 2>/dev/null; echo '6 $v' > /proc/ppm/policy_status 2>/dev/null; echo '7 $v' > /proc/ppm/policy_status 2>/dev/null; echo 'PPM User/Hard Limits (6,7): ${if (disable) "DISABLED" else "ENABLED"}.'").stdout
    }

    suspend fun setPpmAllThermalDisabled(disable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (disable) "0" else "1"
        RootShell.run("chmod 666 /proc/ppm/policy_status 2>/dev/null; for idx in 2 3 4 5; do echo \"${'$'}idx $v\" > /proc/ppm/policy_status 2>/dev/null; done; echo 'PPM Policies 2(FORCE)/3(PWR_THRO)/4(THERMAL)/5(DLPT): ${if (disable) "DISABLED" else "RESTORED"}.'").stdout
    }

    suspend fun setGpuThrottlingDisabled(disable: Boolean): String = withContext(Dispatchers.IO) {
        val en = if (disable) "0 0" else "1 1"
        RootShell.run("for id in 0 1 3 4 5 6 7 8; do echo \"${'$'}id $en\" > /proc/gpufreq/gpufreq_limit_table 2>/dev/null; done; echo 'Mali-G57 GPU limits (incl. PBM 7): ${if (disable) "UNCLAMPED" else "RESTORED"}.'").stdout
    }

    suspend fun setSchedutilBoost(enable: Boolean): String = withContext(Dispatchers.IO) {
        val upRate = if (enable) 500 else 1000
        val downRate = if (enable) 2000 else 1000
        RootShell.run("echo $upRate > /sys/devices/system/cpu/cpufreq/schedutil/up_rate_limit_us 2>/dev/null; echo $downRate > /sys/devices/system/cpu/cpufreq/schedutil/down_rate_limit_us 2>/dev/null; echo 'Schedutil rate limits: up=${upRate}us, down=${downRate}us.'").stdout
    }

    suspend fun setDeepCpuidleDisabled(disable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (disable) "1" else "0"
        RootShell.run("for s in /sys/devices/system/cpu/cpu*/cpuidle/state[1-9]/disable; do [ -w \"${'$'}s\" ] && echo $v > \"${'$'}s\" 2>/dev/null; done; echo 'Deep CPU C-states (150-1900us): ${if (disable) "DISABLED (WFI 1us only)" else "ENABLED"}.'").stdout
    }

    suspend fun setModemThermalUnclamp(disable: Boolean): String = withContext(Dispatchers.IO) {
        if (disable) {
            RootShell.run("""
                mkdir -p /data/adb/galaxy_suite_companion
                echo 0 > /proc/driver/thermal/clmutt_ca_ctrl 2>/dev/null || true
                echo 0 > /proc/driver/thermal/clmutt_pa_ctrl 2>/dev/null || true
                echo 0 > /proc/driver/thermal/clmutt_scg_off 2>/dev/null || true
                echo 0 > /proc/driver/thermal/sspm_thermal_throttle 2>/dev/null || true
                for d in /sys/class/thermal/cooling_device*; do
                    ct=${'$'}(cat "${'$'}d/type" 2>/dev/null)
                    case "${'$'}ct" in
                        *mdoff*|*sysrst*|*shutdown*) continue ;;
                        *mutt*|*tx-pwr*|*scg-off*|*noIMS*) echo 0 > "${'$'}d/cur_state" 2>/dev/null || true ;;
                    esac
                done
                touch /data/adb/galaxy_suite_companion/modem_thermal_off
                echo "✓ Modem thermal limiters (CA/PA/SCG/TX-pwr/NR) unclamped (mdoff/shutdown kept safe)."
            """.trimIndent()).stdout
        } else {
            RootShell.run("rm -f /data/adb/galaxy_suite_companion/modem_thermal_off; echo 'Modem thermal policy restored (managed by thermald).'").stdout
        }
    }

    suspend fun setWmtThermalUnclamp(disable: Boolean): String = withContext(Dispatchers.IO) {
        if (disable) {
            RootShell.run("""
                mkdir -p /data/adb/galaxy_suite_companion
                for d in /sys/class/thermal/cooling_device*; do
                    ct=${'$'}(cat "${'$'}d/type" 2>/dev/null)
                    case "${'$'}ct" in *wmt-pa*) echo 0 > "${'$'}d/cur_state" 2>/dev/null || true ;; esac
                done
                touch /data/adb/galaxy_suite_companion/wmt_thermal_off
                echo "✓ Wi-Fi/WMT PA thermal coolers (pa1/pa2) unclamped (wmt-sysrst kept safe)."
            """.trimIndent()).stdout
        } else {
            RootShell.run("rm -f /data/adb/galaxy_suite_companion/wmt_thermal_off; echo 'Wi-Fi/WMT thermal policy restored.'").stdout
        }
    }

    suspend fun setThermalServiceOverride(enable: Boolean): String = withContext(Dispatchers.IO) {
        val script = if (enable) {
            """
                mkdir -p /data/adb/galaxy_suite_companion
                timeout 3 cmd thermalservice override-status 0 2>&1
                rc=${'$'}?
                if [ "${'$'}rc" -eq 0 ]; then
                    touch /data/adb/galaxy_suite_companion/thermalservice_override
                    echo "✓ Android ThermalHAL status overridden to 0 (NONE)."
                else
                    echo "⚠ ThermalHAL override timed out or failed (rc=${'$'}rc). If sec-thermal-1-0 was stopped earlier, reboot once."
                fi
            """.trimIndent()
        } else {
            """
                timeout 3 cmd thermalservice reset 2>&1
                rc=${'$'}?
                rm -f /data/adb/galaxy_suite_companion/thermalservice_override
                echo "Android ThermalHAL status override reset (rc=${'$'}rc)."
            """.trimIndent()
        }
        RootShell.run(script, timeoutSecs = 8).output
    }

    suspend fun setGripSarDisabled(disable: Boolean): String = withContext(Dispatchers.IO) {
        if (disable) {
            RootShell.run("""
                chmod 666 /sys/class/sensors/grip_sensor/* /sys/devices/virtual/sensors/grip_sensor/* 2>/dev/null || true
                echo 0 > /sys/class/sensors/grip_sensor/grip_sar_enable 2>/dev/null || true
                echo 0 > /sys/devices/virtual/sensors/grip_sensor/grip_sar_enable 2>/dev/null || true
                echo 0 > /sys/class/sensors/grip_sensor/noti_enable 2>/dev/null || true
                echo 0 > /sys/devices/virtual/sensors/grip_sensor/noti_enable 2>/dev/null || true
                echo 1 > /data/adb/sar_disabled 2>/dev/null || true
                resetprop persist.vendor.radio.sar.disabled 1 2>/dev/null || setprop persist.vendor.radio.sar.disabled 1
                resetprop persist.vendor.radio.dynamic_sar 0 2>/dev/null || setprop persist.vendor.radio.dynamic_sar 0
                resetprop ril.sar_control 0 2>/dev/null || setprop ril.sar_control 0
                resetprop ril.backoffstate 0 2>/dev/null || setprop ril.backoffstate 0
                echo "✓ Grip/SAR RF power backoff disabled."
            """.trimIndent()).stdout
        } else {
            RootShell.run("""
                echo 1 > /sys/class/sensors/grip_sensor/grip_sar_enable 2>/dev/null || true
                echo 1 > /sys/devices/virtual/sensors/grip_sensor/grip_sar_enable 2>/dev/null || true
                echo 1 > /sys/class/sensors/grip_sensor/noti_enable 2>/dev/null || true
                echo 1 > /sys/devices/virtual/sensors/grip_sensor/noti_enable 2>/dev/null || true
                rm -f /data/adb/sar_disabled 2>/dev/null || true
                resetprop persist.vendor.radio.sar.disabled 0 2>/dev/null || setprop persist.vendor.radio.sar.disabled 0
                resetprop persist.vendor.radio.dynamic_sar 1 2>/dev/null || setprop persist.vendor.radio.dynamic_sar 1
                resetprop ril.sar_control 1 2>/dev/null || setprop ril.sar_control 1
                resetprop ril.backoffstate 268437508 2>/dev/null || setprop ril.backoffstate 268437508
                echo "Grip/SAR RF power backoff restored."
            """.trimIndent()).stdout
        }
    }

    suspend fun setSamsungThermalDisabled(disable: Boolean): String = withContext(Dispatchers.IO) {
        if (disable) {
            RootShell.run("""
                stop thermald 2>/dev/null
                stop thermal_manager 2>/dev/null
                pm disable-user --user 0 com.sec.android.sdhms 2>/dev/null
                am force-stop com.sec.android.sdhms 2>/dev/null
                killall com.sec.android.sdhms 2>/dev/null || true
                pm disable-user --user 0 com.samsung.android.game.gos 2>/dev/null
                echo 1 > /proc/perfmgr/syslimiter/syslimiter_force_disable 2>/dev/null
                setprop sys.siop.level 0 2>/dev/null
                setprop dev.sdhms.hp 0 2>/dev/null
                setprop persist.sys.siop.test 1 2>/dev/null
                for z in /sys/class/thermal/thermal_zone*; do [ -d "${'$'}z" ] && echo disabled > "${'$'}z/mode" 2>/dev/null; done
                echo "✓ Stopped thermald/thermal_manager, disabled SDHMS/GOS & set syslimiter_force_disable=1 (sec-thermal-1-0 kept alive for binder stability)."
            """.trimIndent()).stdout
        } else {
            RootShell.run("""
                start thermald 2>/dev/null
                pm enable com.sec.android.sdhms 2>/dev/null
                pm enable com.samsung.android.game.gos 2>/dev/null
                echo 0 > /proc/perfmgr/syslimiter/syslimiter_force_disable 2>/dev/null
                setprop sys.siop.level 1 2>/dev/null
                setprop dev.sdhms.hp 1 2>/dev/null
                setprop persist.sys.siop.test 0 2>/dev/null
                for z in /sys/class/thermal/thermal_zone*; do [ -d "${'$'}z" ] && echo enabled > "${'$'}z/mode" 2>/dev/null; done
                echo "Samsung/MTK thermal daemons & zones restored."
            """.trimIndent()).stdout
        }
    }

    suspend fun setNetworkThrottling(disable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (disable) "0" else "1"
        val mdata = if (disable) "1" else "0"
        RootShell.run("settings put global 5g_power_saving_mode $v; settings put global smart_5g_enabled $v; settings put global mobile_data_always_on $mdata; resetprop persist.vendor.radio.smart_5g_enabled $v 2>/dev/null || setprop persist.vendor.radio.smart_5g_enabled $v; resetprop persist.vendor.radio.power_saving $v 2>/dev/null || setprop persist.vendor.radio.power_saving $v; resetprop persist.vendor.radio.psm.disabled ${if (disable) "1" else "0"} 2>/dev/null || setprop persist.vendor.radio.psm.disabled ${if (disable) "1" else "0"}; echo '5G power saving ${if (disable) "DISABLED (mobile_data_always_on=1)" else "RESTORED"}.'").stdout
    }

    suspend fun setTetherOffload(enable: Boolean): String = withContext(Dispatchers.IO) {
        val dis = if (enable) "0" else "1"
        RootShell.run("settings put global tether_offload_disabled $dis; echo 'tether_offload_disabled=$dis (${if (enable) "enabled — check dumpsys tethering for OffloadHal errors" else "disabled / software path"}).'") .stdout
    }

    suspend fun setIrqBigCorePin(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) {
            RootShell.run("""
                n=0
                for irq in ${'$'}(awk -F: '/DPMAIF_AP/ {print ${'$'}1}' /proc/interrupts 2>/dev/null | tr -d ' '); do
                    [ -w "/proc/irq/${'$'}irq/smp_affinity" ] && echo "80" > "/proc/irq/${'$'}irq/smp_affinity" 2>/dev/null && n=${'$'}((n + 1))
                done
                for irq in ${'$'}(awk -F: '/musb-hdrc/ {print ${'$'}1}' /proc/interrupts 2>/dev/null | tr -d ' '); do
                    [ -w "/proc/irq/${'$'}irq/smp_affinity" ] && echo "40" > "/proc/irq/${'$'}irq/smp_affinity" 2>/dev/null && n=${'$'}((n + 1))
                done
                for irq in ${'$'}(awk -F: '/wlan0/ {print ${'$'}1}' /proc/interrupts 2>/dev/null | tr -d ' '); do
                    [ -w "/proc/irq/${'$'}irq/smp_affinity" ] && echo "20" > "/proc/irq/${'$'}irq/smp_affinity" 2>/dev/null && n=${'$'}((n + 1))
                done
                echo "✓ Split ${'$'}n network IRQs across dedicated cores (DPMAIF_AP→CPU7/0x80, musb-hdrc→CPU6/0x40, wlan0→CPU5/0x20)."
            """.trimIndent()).stdout
        } else {
            RootShell.run("""
                n=0
                for irq in ${'$'}(awk -F: '/DPMAIF_AP|musb-hdrc|wlan0/ {print ${'$'}1}' /proc/interrupts 2>/dev/null | tr -d ' '); do
                    [ -w "/proc/irq/${'$'}irq/smp_affinity" ] && echo "ff" > "/proc/irq/${'$'}irq/smp_affinity" 2>/dev/null && n=${'$'}((n + 1))
                done
                echo "Reset ${'$'}n network IRQs to default mask 0xff."
            """.trimIndent()).stdout
        }
    }

    suspend fun setHotspotThrottling(disable: Boolean): String = withContext(Dispatchers.IO) {
        if (disable) {
            RootShell.run("""
                echo 1 > /proc/net/wlan/setCAM 2>/dev/null
                echo ForceEnable:1 > /proc/net/wlan/autoPerfCfg 2>/dev/null
                settings put secure wifi_ap_smart_power_save 0 2>/dev/null
                settings put global wifi_ap_smart_power_save 0 2>/dev/null
                settings put global wifi_power_save 0 2>/dev/null
                settings put system wifi_power_save 0 2>/dev/null
                settings put global sem_wifi_power_saving_mode 0 2>/dev/null
                settings put global wifi_carrier_coex_enabled 0 2>/dev/null
                settings put global wifi_scan_throttle_enabled 0 2>/dev/null
                settings put global softap_timeout 0 2>/dev/null
                setprop persist.vendor.wifi.smart_tethering 0 2>/dev/null
                setprop persist.vendor.wifi.power_save 0 2>/dev/null
                echo 1 > /data/adb/hotspot_antithrottle_active 2>/dev/null
                echo "✓ Hotspot power-save, coex & scan throttling DISABLED."
            """.trimIndent()).stdout
        } else {
            RootShell.run("""
                echo 0 > /proc/net/wlan/setCAM 2>/dev/null
                echo ForceEnable:0 > /proc/net/wlan/autoPerfCfg 2>/dev/null
                settings put secure wifi_ap_smart_power_save 1 2>/dev/null
                settings put global wifi_ap_smart_power_save 1 2>/dev/null
                settings put global wifi_power_save 120 2>/dev/null
                settings put global wifi_carrier_coex_enabled 1 2>/dev/null
                settings put global wifi_scan_throttle_enabled 1 2>/dev/null
                settings put global softap_timeout 1200 2>/dev/null
                setprop persist.vendor.wifi.smart_tethering 1 2>/dev/null
                setprop persist.vendor.wifi.power_save 1 2>/dev/null
                rm -f /data/adb/hotspot_antithrottle_active 2>/dev/null
                echo "✓ Reverted Hotspot power-saving to stock."
            """.trimIndent()).stdout
        }
    }

    suspend fun setWifiThrottling(disable: Boolean): String = withContext(Dispatchers.IO) {
        if (disable) {
            RootShell.run("""
                echo 1 > /proc/net/wlan/setCAM 2>/dev/null
                echo ForceEnable:1 > /proc/net/wlan/autoPerfCfg 2>/dev/null
                settings put global wifi_power_save 0 2>/dev/null
                settings put system wifi_power_save 0 2>/dev/null
                settings put global sem_wifi_power_saving_mode 0 2>/dev/null
                settings put global wifi_scan_throttle_enabled 0 2>/dev/null
                setprop persist.vendor.wifi.power_save 0 2>/dev/null
                echo 1 > /data/adb/wifi_turbo_active 2>/dev/null
                echo "✓ Wi-Fi CAM + scan throttle OFF enabled."
            """.trimIndent()).stdout
        } else {
            RootShell.run("""
                echo 0 > /proc/net/wlan/setCAM 2>/dev/null
                echo ForceEnable:0 > /proc/net/wlan/autoPerfCfg 2>/dev/null
                settings put global wifi_power_save 120 2>/dev/null
                settings put system wifi_power_save 120 2>/dev/null
                settings put global sem_wifi_power_saving_mode 1 2>/dev/null
                settings put global wifi_scan_throttle_enabled 1 2>/dev/null
                setprop persist.vendor.wifi.power_save 1 2>/dev/null
                rm -f /data/adb/wifi_turbo_active 2>/dev/null
                echo "✓ Reverted Wi-Fi power saving to stock."
            """.trimIndent()).stdout
        }
    }

    suspend fun setDozeThrottling(disable: Boolean): String = withContext(Dispatchers.IO) {
        if (disable) {
            RootShell.run("cmd deviceidle disable 2>/dev/null; settings put global low_power 0 2>/dev/null; settings put global app_standby_enabled 0 2>/dev/null; settings put global forced_app_standby_enabled 0 2>/dev/null; settings put global adaptive_battery_management_enabled 0 2>/dev/null; settings put global restricted_networking_mode 0 2>/dev/null; /system/bin/device_config put activity_manager max_phantom_processes 2147483647 2>/dev/null; echo '✓ Doze, App Standby, Adaptive Battery & Phantom Killer DISABLED.'").stdout
        } else {
            RootShell.run("cmd deviceidle enable 2>/dev/null; settings put global app_standby_enabled 1 2>/dev/null; settings put global adaptive_battery_management_enabled 1 2>/dev/null; /system/bin/device_config put activity_manager max_phantom_processes 32 2>/dev/null; echo 'Doze & App Standby restored.'").stdout
        }
    }
}
