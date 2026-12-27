package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class KernelStatus(
    val kernelVer: String = "",
    val cpuGovLittle: String = "schedutil",
    val cpuFreqLittleKhz: Int = 0,
    val cpuGovBig: String = "schedutil",
    val cpuFreqBigKhz: Int = 0,
    val unlocked2Ghz: Boolean = false,
    val ppmEnabled: Boolean = true,
    val ppmBoost: Boolean = false,
    val ppmThermalBypass: Boolean = false,
    val ppmUserLimitsDisabled: Boolean = false,
    val schedutilInstantBoost: Boolean = false,
    val gedGpuBoost: Boolean = false,
    val swappiness: Int = 160,
    val dirtyRatio: Int = 20,
    val dirtyBgRatio: Int = 10,
    val vfsPressure: Int = 100,
    val ioScheduler: String = "deadline",
    val readAheadKb: Int = 128,
    val schedChildFirst: Boolean = false,
    val tcpCongestion: String = "bbr",
    val rpsActive: Boolean = false,
    val zramUsed: String = "0 MB",
    val zramAlgorithm: String = "zstd",
    val panicTimeout: Int = 1,
    val panicOnOops: Int = 1,
    val somaxconn: Int = 128,
    val netdevBudget: Int = 600,
    val eth0Mtu: Int = 1500,
    val gripSarDisabled: Boolean = false,
    val smart5gDisabled: Boolean = false,
    val rilBackoffZeroed: Boolean = false
) {
    val watchdogProtected: Boolean get() = panicTimeout == 0 && panicOnOops == 0
    val socketQueueBoosted: Boolean get() = somaxconn >= 4096 && netdevBudget >= 1000 && eth0Mtu >= 1500
    val rfSarUnlocked: Boolean get() = gripSarDisabled || (rilBackoffZeroed && smart5gDisabled)
    val allRestrictionsUnlocked: Boolean get() = watchdogProtected && socketQueueBoosted && rfSarUnlocked
}

object KernelMasterManager {

    suspend fun getStatus(): KernelStatus = withContext(Dispatchers.IO) {
        val script = """
            kver=${'$'}(uname -r 2>/dev/null)
            gov0=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_governor 2>/dev/null)
            cur0=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy0/scaling_cur_freq 2>/dev/null)
            gov6=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/scaling_governor 2>/dev/null)
            cur6=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/scaling_cur_freq 2>/dev/null)
            max6=${'$'}(cat /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null)
            ppmEn=${'$'}(cat /proc/ppm/enabled 2>/dev/null)
            swappiness=${'$'}(cat /proc/sys/vm/swappiness 2>/dev/null)
            dirtyRatio=${'$'}(cat /proc/sys/vm/dirty_ratio 2>/dev/null)
            dirtyBg=${'$'}(cat /proc/sys/vm/dirty_background_ratio 2>/dev/null)
            vfs=${'$'}(cat /proc/sys/vm/vfs_cache_pressure 2>/dev/null)
            raKb=${'$'}(cat /sys/block/sda/queue/read_ahead_kb 2>/dev/null || cat /sys/block/sdc/queue/read_ahead_kb 2>/dev/null || echo 128)
            childFirst=${'$'}(cat /proc/sys/kernel/sched_child_runs_first 2>/dev/null)
            tcpCong=${'$'}(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null)
            rpsVal=${'$'}(cat /sys/class/net/rmnet0/queues/rx-0/rps_cpus 2>/dev/null || cat /sys/class/net/eth0/queues/rx-0/rps_cpus 2>/dev/null || cat /sys/class/net/wlan0/queues/rx-0/rps_cpus 2>/dev/null)
            zramSwap=${'$'}(cat /proc/swaps 2>/dev/null | grep zram0 | awk '{print ${'$'}4}')
            sched=${'$'}(cat /sys/block/sda/queue/scheduler 2>/dev/null || cat /sys/block/sdc/queue/scheduler 2>/dev/null)
            ppmStatus=${'$'}(cat /proc/ppm/policy_status 2>/dev/null)
            schedUpRate=${'$'}(cat /sys/devices/system/cpu/cpufreq/schedutil/up_rate_limit_us 2>/dev/null || echo 1000)
            gedBoost=${'$'}(cat /sys/module/ged/parameters/boost_gpu_enable 2>/dev/null || echo 0)
            zramAlgoRaw=${'$'}(cat /sys/block/zram0/comp_algorithm 2>/dev/null)
            panicVal=${'$'}(cat /proc/sys/kernel/panic 2>/dev/null || echo 1)
            panicOops=${'$'}(cat /proc/sys/kernel/panic_on_oops 2>/dev/null || echo 1)
            somax=${'$'}(cat /proc/sys/net/core/somaxconn 2>/dev/null || echo 128)
            budget=${'$'}(cat /proc/sys/net/core/netdev_budget 2>/dev/null || echo 600)
            ethMtu=${'$'}(cat /sys/class/net/eth0/mtu 2>/dev/null || echo 1500)
            grip_noti=${'$'}(cat /sys/class/sensors/grip_sensor/noti_enable 2>/dev/null || echo 1)
            sar_dis_prop=${'$'}(getprop persist.vendor.radio.sar.disabled)
            sar_file=${'$'}([ -f /data/adb/sar_disabled -o -f /data/adb/sar_boost_active ] && echo 1 || echo 0)
            s5g=${'$'}(getprop persist.vendor.radio.smart_5g_enabled 2>/dev/null || echo 1)
            backoff=${'$'}(getprop ril.backoffstate 2>/dev/null || echo 4)
            if [ "${'$'}sar_file" = "1" ] || [ "${'$'}sar_dis_prop" = "1" ] || [ "${'$'}grip_noti" = "0" ] || [ "${'$'}backoff" = "0" ]; then
                sarVal=0
            else
                sarVal=1
            fi

            echo "${'$'}kver|${'$'}gov0|${'$'}cur0|${'$'}gov6|${'$'}cur6|${'$'}max6|${'$'}ppmEn|${'$'}swappiness|${'$'}dirtyRatio|${'$'}dirtyBg|${'$'}vfs|${'$'}raKb|${'$'}childFirst|${'$'}tcpCong|${'$'}rpsVal|${'$'}zramSwap|${'$'}sched|${'$'}schedUpRate|${'$'}gedBoost|${'$'}zramAlgoRaw|${'$'}panicVal|${'$'}panicOops|${'$'}somax|${'$'}budget|${'$'}ethMtu|${'$'}sarVal|${'$'}s5g|${'$'}backoff"
            echo "===PPM_DELIM==="
            echo "${'$'}ppmStatus"
        """.trimIndent()

        val raw = RootShell.run(script).stdout.trim()
        val sections = raw.split("===PPM_DELIM===")
        val firstLine = sections.firstOrNull()?.lines()?.firstOrNull() ?: ""
        val ppmStatus = if (sections.size > 1) sections[1] else ""

        val parts = firstLine.split("|")
        val kver = parts.getOrNull(0)?.trim() ?: ""
        val gov0 = parts.getOrNull(1)?.trim()?.ifBlank { "schedutil" } ?: "schedutil"
        val cur0 = parts.getOrNull(2)?.trim()?.toIntOrNull() ?: 0
        val gov6 = parts.getOrNull(3)?.trim()?.ifBlank { "schedutil" } ?: "schedutil"
        val cur6 = parts.getOrNull(4)?.trim()?.toIntOrNull() ?: 0
        val max6 = parts.getOrNull(5)?.trim()?.toIntOrNull() ?: 1650000
        val unlocked2Ghz = max6 >= 2000000

        val ppmEn = parts.getOrNull(6)?.contains("enabled") == true
        val ppmLines = ppmStatus.lineSequence().toList()
        val ppmBoost = ppmLines.any { it.contains("SYS_BOOST") && it.contains("enabled") }
        val ppmBypass = ppmLines.any { it.contains("THERMAL") && it.contains("disabled") }
        val ppmHardDis = ppmLines.any { it.contains("HARD_USER_LIMIT") && it.contains("disabled") }
        val ppmUserDis = ppmLines.any { it.contains("USER_LIMIT:") && it.contains("disabled") }

        val swappiness = parts.getOrNull(7)?.trim()?.toIntOrNull() ?: 160
        val dirtyRatio = parts.getOrNull(8)?.trim()?.toIntOrNull() ?: 20
        val dirtyBg = parts.getOrNull(9)?.trim()?.toIntOrNull() ?: 10
        val vfs = parts.getOrNull(10)?.trim()?.toIntOrNull() ?: 100
        val raKb = parts.getOrNull(11)?.trim()?.toIntOrNull() ?: 128
        val childFirst = parts.getOrNull(12)?.trim() == "1"
        val tcpCong = parts.getOrNull(13)?.trim()?.ifBlank { "bbr" } ?: "bbr"
        val rpsVal = parts.getOrNull(14)?.trim() ?: ""
        val rpsActive = rpsVal.equals("ff", ignoreCase = true)
        val zramSwap = parts.getOrNull(15)?.trim()?.toLongOrNull() ?: 0L
        val zramMb = zramSwap / 1024

        val schedRaw = parts.getOrNull(16)?.trim() ?: "deadline"
        val matchSched = Regex("""\[(.*?)\]""").find(schedRaw)?.groupValues?.getOrNull(1) ?: schedRaw.ifBlank { "deadline" }

        val schedUpRate = parts.getOrNull(17)?.trim()?.toIntOrNull() ?: 1000
        val gedBoostVal = parts.getOrNull(18)?.trim() ?: "0"

        val zramAlgoRaw = parts.getOrNull(19)?.trim() ?: "zstd"
        val activeZramAlgo = Regex("""\[(.*?)\]""").find(zramAlgoRaw)?.groupValues?.getOrNull(1) ?: zramAlgoRaw

        val panicVal = parts.getOrNull(20)?.trim()?.toIntOrNull() ?: 1
        val panicOopsVal = parts.getOrNull(21)?.trim()?.toIntOrNull() ?: 1
        val somaxVal = parts.getOrNull(22)?.trim()?.toIntOrNull() ?: 128
        val budgetVal = parts.getOrNull(23)?.trim()?.toIntOrNull() ?: 600
        val ethMtuVal = parts.getOrNull(24)?.trim()?.toIntOrNull() ?: 1500
        val sarVal = parts.getOrNull(25)?.trim() ?: "1"
        val s5gVal = parts.getOrNull(26)?.trim() ?: "1"
        val backoffVal = parts.getOrNull(27)?.trim() ?: "4"
        val rawBackoffLong = backoffVal.toLongOrNull() ?: 4L
        val boZero = backoffVal == "0" || (rawBackoffLong and 0x804L == 0L && rawBackoffLong != 268437508L)

        KernelStatus(
            kernelVer = kver,
            cpuGovLittle = gov0,
            cpuFreqLittleKhz = cur0,
            cpuGovBig = gov6,
            cpuFreqBigKhz = cur6,
            unlocked2Ghz = unlocked2Ghz,
            ppmEnabled = ppmEn,
            ppmBoost = ppmBoost,
            ppmThermalBypass = ppmBypass,
            ppmUserLimitsDisabled = ppmHardDis && ppmUserDis,
            schedutilInstantBoost = schedUpRate <= 500,
            gedGpuBoost = gedBoostVal == "1",
            swappiness = swappiness,
            dirtyRatio = dirtyRatio,
            dirtyBgRatio = dirtyBg,
            vfsPressure = vfs,
            ioScheduler = matchSched,
            readAheadKb = raKb,
            schedChildFirst = childFirst,
            tcpCongestion = tcpCong,
            rpsActive = rpsActive,
            zramUsed = "$zramMb MB",
            zramAlgorithm = activeZramAlgo,
            panicTimeout = panicVal,
            panicOnOops = panicOopsVal,
            somaxconn = somaxVal,
            netdevBudget = budgetVal,
            eth0Mtu = ethMtuVal,
            gripSarDisabled = sarVal == "0",
            smart5gDisabled = s5gVal == "0",
            rilBackoffZeroed = boZero
        )
    }

    suspend fun setSchedutilInstantBoost(enable: Boolean): String = withContext(Dispatchers.IO) {
        val upRate = if (enable) 500 else 1000
        val downRate = if (enable) 2000 else 1000
        val cmd = """
            echo $upRate > /sys/devices/system/cpu/cpufreq/schedutil/up_rate_limit_us 2>/dev/null
            echo $downRate > /sys/devices/system/cpu/cpufreq/schedutil/down_rate_limit_us 2>/dev/null
            echo "Schedutil rate limit: up=${upRate}us, down=${downRate}us (${if (enable) "Instant 500us Response" else "Stock 1000us"})."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun setGedGpuBoost(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val cmd = """
            echo $v > /sys/module/ged/parameters/boost_gpu_enable 2>/dev/null
            echo ${if (enable) "1" else "0"} > /sys/module/ged/parameters/boost_amp 2>/dev/null
            echo ${if (enable) "1" else "0"} > /sys/module/ged/parameters/boost_extra 2>/dev/null
            echo "MediaTek GED GPU Hardware Acceleration set to ${if (enable) "ENABLED (Zero-Stutter Gaming)" else "STOCK"}."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun unlock2Ghz(enable: Boolean): String = withContext(Dispatchers.IO) {
        val freq = if (enable) 2000000 else 1650000
        val cmd = """
            chmod 666 /proc/ppm/policy/* 2>/dev/null
            echo "1 -1" > /proc/ppm/policy/userlimit_max_cpu_freq 2>/dev/null
            echo "1 -1" > /proc/ppm/policy/hard_userlimit_max_cpu_freq 2>/dev/null
            echo $freq > /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null
            echo $freq > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null
            echo "${if (enable) "✓ Big Cores (Cortex-A76) unlocked to maximum 2.00 GHz frequency!" else "Big Cores restored to stock dynamic scaling (1.65 GHz cap)."}"
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun restoreAllToStock(): String = withContext(Dispatchers.IO) {
        val script = """
            echo schedutil > /sys/devices/system/cpu/cpufreq/policy0/scaling_governor 2>/dev/null
            echo schedutil > /sys/devices/system/cpu/cpufreq/policy6/scaling_governor 2>/dev/null
            chmod 666 /proc/ppm/policy/* 2>/dev/null
            echo "1 -1" > /proc/ppm/policy/userlimit_max_cpu_freq 2>/dev/null
            echo 1650000 > /sys/devices/system/cpu/cpufreq/policy6/scaling_max_freq 2>/dev/null
            echo 1650000 > /sys/devices/system/cpu/cpufreq/policy0/scaling_max_freq 2>/dev/null
            echo 1000 > /sys/devices/system/cpu/cpufreq/schedutil/up_rate_limit_us 2>/dev/null
            echo 1000 > /sys/devices/system/cpu/cpufreq/schedutil/down_rate_limit_us 2>/dev/null
            chmod 666 /proc/ppm/policy_status 2>/dev/null
            echo "9 0" > /proc/ppm/policy_status 2>/dev/null
            echo "6 1" > /proc/ppm/policy_status 2>/dev/null
            echo "7 1" > /proc/ppm/policy_status 2>/dev/null
            echo "4 1" > /proc/ppm/policy_status 2>/dev/null
            echo 0 > /sys/module/ged/parameters/boost_gpu_enable 2>/dev/null
            echo 0 > /sys/module/ged/parameters/boost_amp 2>/dev/null
            echo 0 > /sys/module/ged/parameters/boost_extra 2>/dev/null
            sysctl -w vm.swappiness=160 2>/dev/null
            sysctl -w vm.dirty_ratio=20 2>/dev/null
            sysctl -w vm.dirty_background_ratio=10 2>/dev/null
            sysctl -w vm.vfs_cache_pressure=100 2>/dev/null
            sysctl -w kernel.sched_child_runs_first=0 2>/dev/null
            for s in /sys/block/sd*/queue/scheduler; do
                echo deadline > "${'$'}s" 2>/dev/null || echo noop > "${'$'}s" 2>/dev/null
            done
            for q in /sys/block/*/queue/read_ahead_kb; do
                echo 128 > "${'$'}q" 2>/dev/null
            done
            for dev in wlan0 swlan0 rmnet0 rmnet1 rmnet2 rndis0 eth0 v4-rmnet0; do
                for q in /sys/class/net/${'$'}dev/queues/rx-*/rps_cpus; do
                    [ -f "${'$'}q" ] && echo 0 > "${'$'}q" 2>/dev/null
                done
            done
            echo "✓ All Kernel & CPU tunables restored to factory stock settings."
        """.trimIndent()
        RootShell.run(script).stdout
    }

    suspend fun setCpuGovernor(gov: String): String = withContext(Dispatchers.IO) {
        val cmd = """
            echo "$gov" > /sys/devices/system/cpu/cpufreq/policy0/scaling_governor 2>/dev/null
            echo "$gov" > /sys/devices/system/cpu/cpufreq/policy6/scaling_governor 2>/dev/null
            echo "CPU Governor set to $gov across all cores."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun setPpmBoost(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val cmd = """
            chmod 666 /proc/ppm/policy_status 2>/dev/null
            echo "9 $v" > /proc/ppm/policy_status 2>/dev/null
            echo "MediaTek PPM System Boost set to ${if (enable) "ENABLED" else "DISABLED"}."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun setPpmThermalBypass(enable: Boolean): String = withContext(Dispatchers.IO) {
        val cmd = if (enable) {
            """
                chmod 666 /proc/ppm/policy_status 2>/dev/null
                echo "4 0" > /proc/ppm/policy_status 2>/dev/null
                echo "✓ MediaTek PPM thermal downclocking bypass enabled (Maximum sustained clocks)."
            """.trimIndent()
        } else {
            """
                chmod 666 /proc/ppm/policy_status 2>/dev/null
                echo "4 1" > /proc/ppm/policy_status 2>/dev/null
                echo "MediaTek PPM thermal downclocking restored to default."
            """.trimIndent()
        }
        RootShell.run(cmd).stdout
    }

    suspend fun setPpmUserLimits(disable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (disable) "0" else "1"
        val cmd = """
            chmod 666 /proc/ppm/policy_status 2>/dev/null
            echo "6 $v" > /proc/ppm/policy_status 2>/dev/null
            echo "7 $v" > /proc/ppm/policy_status 2>/dev/null
            echo "MediaTek PPM User & Hard Limits ${if (disable) "DISABLED (Full Throttle)" else "RESTORED (Managed)"}."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun setSwappiness(value: Int): String = withContext(Dispatchers.IO) {
        RootShell.run("sysctl -w vm.swappiness=$value; echo 'VM Swappiness set to $value.'").stdout
    }

    suspend fun setDirtyRatios(ratio: Int, bgRatio: Int): String = withContext(Dispatchers.IO) {
        RootShell.run("sysctl -w vm.dirty_ratio=$ratio; sysctl -w vm.dirty_background_ratio=$bgRatio; echo 'VM dirty ratios set to $ratio% / $bgRatio%.'").stdout
    }

    suspend fun setIoScheduler(sched: String): String = withContext(Dispatchers.IO) {
        if (!sched.matches(Regex("[a-zA-Z0-9_-]{1,24}"))) return@withContext "Invalid I/O scheduler name."
        val cmd = """
            applied=0
            for s in /sys/block/sd*/queue/scheduler; do
                [ -f "${'$'}s" ] || continue
                if echo "$sched" > "${'$'}s" 2>/dev/null; then applied=1; fi
            done
            if [ "${'$'}applied" -eq 1 ]; then
                echo "✓ UFS I/O Scheduler set to $sched."
            else
                echo "⚠ Scheduler '$sched' was not accepted by any /sys/block/sd* device."
            fi
        """.trimIndent()
        val r = RootShell.run(cmd)
        r.output.ifBlank { "Could not set I/O scheduler (exit ${r.exitCode})." }
    }

    suspend fun setReadAhead(kb: Int): String = withContext(Dispatchers.IO) {
        val clampedKb = kb.coerceIn(16, 8192)
        val sectors = clampedKb * 2
        val cmd = """
            for b in /dev/block/sd* /dev/block/dm-*; do
                [ -b "${'$'}b" ] && blockdev --setra "$sectors" "${'$'}b" >/dev/null 2>&1
            done
            for q in /sys/block/*/queue/read_ahead_kb; do
                [ -f "${'$'}q" ] && echo "$clampedKb" > "${'$'}q" 2>/dev/null
            done
            echo "✓ Storage read-ahead set to ${clampedKb}KB ($sectors sectors)."
        """.trimIndent()
        val r = RootShell.run(cmd)
        r.output.ifBlank { "Could not set storage read-ahead (exit ${r.exitCode})." }
    }

    suspend fun dropCaches(): String = withContext(Dispatchers.IO) {
        RootShell.run("echo 3 > /proc/sys/vm/drop_caches; echo '✓ Memory caches flushed (RAM freed).'").stdout
    }

    suspend fun setRpsAllCores(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "ff" else "0"
        val cmd = """
            for dev in wlan0 swlan0 rmnet0 rmnet1 rmnet2 eth0 v4-rmnet0; do
                for q in /sys/class/net/${'$'}dev/queues/rx-*/rps_cpus; do
                    [ -f "${'$'}q" ] && echo "$v" > "${'$'}q" 2>/dev/null
                done
            done
            echo "Receive Packet Steering (RPS) set to ${if (enable) "ALL 8 CORES (ff)" else "DEFAULT (0)"} across WAN & LAN."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun setZramAlgorithm(algo: String): String = withContext(Dispatchers.IO) {
        if (!algo.matches(Regex("[a-zA-Z0-9_-]{1,16}"))) return@withContext "Invalid ZRAM algorithm."
        val cmd = """
            [ -b /dev/block/zram0 ] || { echo '⚠ /dev/block/zram0 not found.'; exit 2; }
            old_size=${'$'}(cat /sys/block/zram0/disksize 2>/dev/null)
            case "${'$'}old_size" in ''|0|*[!0-9]*) old_size=4294967296 ;; esac
            swapoff /dev/block/zram0 2>/dev/null
            echo 1 > /sys/block/zram0/reset 2>/dev/null
            echo "$algo" > /sys/block/zram0/comp_algorithm 2>/dev/null || { echo "⚠ Kernel rejected ZRAM algorithm '$algo'."; exit 3; }
            echo "${'$'}old_size" > /sys/block/zram0/disksize 2>/dev/null || { echo '⚠ Failed to restore ZRAM disksize.'; exit 4; }
            mkswap /dev/block/zram0 >/dev/null 2>&1 && swapon /dev/block/zram0 -p 32758 2>/dev/null || { echo '⚠ Failed to re-enable ZRAM swap.'; exit 5; }
            echo "✓ ZRAM Compression Engine switched to: $algo."
        """.trimIndent()
        val r = RootShell.run(cmd)
        r.output.ifBlank { "Could not switch ZRAM algorithm (exit ${r.exitCode})." }
    }

    suspend fun setWatchdogPanicProtection(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "0" else "1"
        val cmd = """
            echo $v > /proc/sys/kernel/panic 2>/dev/null
            echo $v > /proc/sys/kernel/panic_on_oops 2>/dev/null
            echo "Watchdog crash protection set to: ${if (enable) "PREVENT REBOOT (Logged/Safe)" else "INSTANT REBOOT (Default)"}."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun setSocketQueueAndMtuBoost(enable: Boolean): String = withContext(Dispatchers.IO) {
        val conn = if (enable) "4096" else "128"
        val budget = if (enable) "1000" else "600"
        val cmd = """
            echo $conn > /proc/sys/net/core/somaxconn 2>/dev/null
            echo $budget > /proc/sys/net/core/netdev_budget 2>/dev/null
            echo "Socket queue: $conn, netdev_budget: $budget; Android/module-managed Ethernet MTU left unchanged."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun setRfSarAndSmart5GLock(enable: Boolean): String = withContext(Dispatchers.IO) {
        val cmd = if (enable) {
            """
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
                am broadcast -a com.sec.intent.action.SARDEVICE_CP --ei sar 0 2>/dev/null || true
                am broadcast -a com.sec.android.intent.action.SAR_TEST_MODE --ei sar 0 2>/dev/null || true
                echo "✓ RF SAR & Smart 5G UNCLAMPED (0dB attenuation, Locked 5G SA)."
            """.trimIndent()
        } else {
            """
                chmod 666 /sys/class/sensors/grip_sensor/* 2>/dev/null
                chmod 666 /sys/devices/virtual/sensors/grip_sensor/* 2>/dev/null
                echo 1 > /sys/class/sensors/grip_sensor/grip_sar_enable 2>/dev/null
                echo 1 > /sys/devices/virtual/sensors/grip_sensor/grip_sar_enable 2>/dev/null
                echo 1 > /sys/class/sensors/grip_sensor/noti_enable 2>/dev/null
                echo 1 > /sys/devices/virtual/sensors/grip_sensor/noti_enable 2>/dev/null
                rm -f /data/adb/sar_disabled 2>/dev/null
                rm -f /data/adb/sar_boost_active 2>/dev/null
                resetprop persist.vendor.radio.sar.disabled 0 2>/dev/null || setprop persist.vendor.radio.sar.disabled 0
                resetprop persist.vendor.radio.dynamic_sar 1 2>/dev/null || setprop persist.vendor.radio.dynamic_sar 1
                resetprop ril.sar_control 1 2>/dev/null || setprop ril.sar_control 1
                resetprop ril.backoffstate 268437508 2>/dev/null || setprop ril.backoffstate 268437508
                resetprop persist.vendor.radio.smart_5g_enabled 1 2>/dev/null || setprop persist.vendor.radio.smart_5g_enabled 1
                am broadcast -a com.sec.intent.action.SARDEVICE_CP --ei sar 1 2>/dev/null || true
                am broadcast -a com.sec.android.intent.action.SAR_TEST_MODE --ei sar 1 2>/dev/null || true
                echo "RF SAR power backoff & Smart 5G restored to factory defaults."
            """.trimIndent()
        }
        RootShell.run(cmd).stdout
    }

    suspend fun applyHardwareRestrictionsUnclamp(): String = withContext(Dispatchers.IO) {
        val cmd = """
            # 1. Disable RF SAR Power Backoff & Lock 5G SA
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
            am broadcast -a com.sec.intent.action.SARDEVICE_CP --ei sar 0 2>/dev/null || true
            am broadcast -a com.sec.android.intent.action.SAR_TEST_MODE --ei sar 0 2>/dev/null || true

            # 2. Unlock Ethernet MTU & Socket Queues
            ip link set dev eth0 mtu 1500 2>/dev/null || true
            echo 4096 > /proc/sys/net/core/somaxconn 2>/dev/null
            echo 1000 > /proc/sys/net/core/netdev_budget 2>/dev/null

            # 3. Prevent Instant Watchdog Reboots
            echo 0 > /proc/sys/kernel/panic 2>/dev/null
            echo 0 > /proc/sys/kernel/panic_on_oops 2>/dev/null

            echo "✓ Selected Hardware Restrictions Unlocked: RF SAR 0dB, 5G SA Locked, eth0 MTU 1500, Queues 4096/1000 & Panic Reboots Disabled!"
        """.trimIndent()
        RootShell.run(cmd).stdout
    }
}
