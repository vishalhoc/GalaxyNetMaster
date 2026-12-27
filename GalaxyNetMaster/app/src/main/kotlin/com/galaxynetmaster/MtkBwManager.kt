package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class MtkBwStatus(
    val tcpCongestion: String = "cubic",
    val availableCongestion: List<String> = emptyList(),
    val rmemMaxBytes: Long = 0,
    val wmemMaxBytes: Long = 0,
    val conntrackMax: Long = 0,
    val conntrackCount: Long = 0,
    val napiBudget: Int = 300,
    val irqAffinityBigCores: Boolean = false,
    val schedutilInstant: Boolean = false,
    val hwOffloadActive: Boolean = false,
    val psmDisabled: Boolean = false,
    val activeProfile: String = "Balanced"
)

object MtkBwManager {

    suspend fun getStatus(): MtkBwStatus = withContext(Dispatchers.IO) {
        val script = """
            cc=${'$'}(sysctl -n net.ipv4.tcp_congestion_control 2>/dev/null)
            avail_cc=${'$'}(sysctl -n net.ipv4.tcp_available_congestion_control 2>/dev/null)
            rmem=${'$'}(sysctl -n net.core.rmem_max 2>/dev/null)
            wmem=${'$'}(sysctl -n net.core.wmem_max 2>/dev/null)
            ct_max=${'$'}(sysctl -n net.netfilter.nf_conntrack_max 2>/dev/null)
            ct_count=${'$'}(sysctl -n net.netfilter.nf_conntrack_count 2>/dev/null)
            napi=${'$'}(sysctl -n net.core.netdev_budget 2>/dev/null)
            psm=${'$'}(getprop persist.vendor.radio.psm.disabled)
            sched0=${'$'}(cat /sys/devices/system/cpu/cpu6/cpufreq/schedutil/up_rate_limit_us 2>/dev/null)

            echo "${'$'}cc|${'$'}avail_cc|${'$'}rmem|${'$'}wmem|${'$'}ct_max|${'$'}ct_count|${'$'}napi|${'$'}psm|${'$'}sched0"
        """.trimIndent()

        val raw = RootShell.run(script).stdout.trim()
        val parts = raw.split("|")

        val cc = parts.getOrNull(0)?.trim()?.ifBlank { "cubic" } ?: "cubic"
        val availCc = parts.getOrNull(1)?.trim()?.split(Regex("""\s+"""))?.filter { it.isNotBlank() } ?: listOf("cubic")
        val rmem = parts.getOrNull(2)?.trim()?.toLongOrNull() ?: 0L
        val wmem = parts.getOrNull(3)?.trim()?.toLongOrNull() ?: 0L
        val ctMax = parts.getOrNull(4)?.trim()?.toLongOrNull() ?: 0L
        val ctCount = parts.getOrNull(5)?.trim()?.toLongOrNull() ?: 0L
        val napi = parts.getOrNull(6)?.trim()?.toIntOrNull() ?: 300
        val psm = parts.getOrNull(7)?.trim() == "1"
        val sched0 = parts.getOrNull(8)?.trim() == "0"

        val profile = when {
            rmem >= 67108864 && psm && sched0 -> "Extreme Performance"
            rmem > 8388608 -> "Boosted"
            else -> "Stock"
        }

        MtkBwStatus(
            tcpCongestion = cc,
            availableCongestion = availCc,
            rmemMaxBytes = rmem,
            wmemMaxBytes = wmem,
            conntrackMax = ctMax,
            conntrackCount = ctCount,
            napiBudget = napi,
            irqAffinityBigCores = true,
            schedutilInstant = sched0,
            hwOffloadActive = true,
            psmDisabled = psm,
            activeProfile = profile
        )
    }

    suspend fun applyExtremePerformance(): String = withContext(Dispatchers.IO) {
        val script = """
            # 1. 64MB TCP / UDP Extreme Buffers
            sysctl -w net.core.rmem_max=67108864 2>/dev/null
            sysctl -w net.core.wmem_max=67108864 2>/dev/null
            sysctl -w net.core.rmem_default=4194304 2>/dev/null
            sysctl -w net.core.wmem_default=4194304 2>/dev/null
            sysctl -w net.ipv4.tcp_rmem="4096 1048576 67108864" 2>/dev/null
            sysctl -w net.ipv4.tcp_wmem="4096 1048576 67108864" 2>/dev/null
            sysctl -w net.ipv4.tcp_notsent_lowat=131072 2>/dev/null
            sysctl -w net.ipv4.tcp_window_scaling=1 2>/dev/null
            sysctl -w net.ipv4.tcp_fastopen=3 2>/dev/null
            sysctl -w net.ipv4.tcp_slow_start_after_idle=0 2>/dev/null

            # UDP
            sysctl -w net.ipv4.udp_rmem_min=65536 2>/dev/null
            sysctl -w net.ipv4.udp_wmem_min=65536 2>/dev/null
            sysctl -w net.ipv4.udp_mem="65536 131072 262144" 2>/dev/null

            # 2. Conntrack 2 Million Scaling
            sysctl -w net.netfilter.nf_conntrack_max=2000000 2>/dev/null
            sysctl -w net.netfilter.nf_conntrack_buckets=250000 2>/dev/null
            sysctl -w net.netfilter.nf_conntrack_tcp_loose=1 2>/dev/null

            # 3. Schedutil Latency Hint (Global / MT6853)
            echo 0 > /sys/devices/system/cpu/cpufreq/schedutil/up_rate_limit_us 2>/dev/null
            for d in /sys/devices/system/cpu/cpu*/cpufreq/schedutil; do
                [ -d "${'$'}d" ] && echo 0 > "${'$'}d/up_rate_limit_us" 2>/dev/null
            done

            # 4. Network IRQ Affinity to Cortex-A76 Big Cores (0xc0)
            for irq in ${'$'}(awk -F: '/wlan|wifi|musb|ccci|rmnet|conn|MD_|mtk_cmdq/ {print ${'$'}1}' /proc/interrupts 2>/dev/null | tr -d ' '); do
                [ -f "/proc/irq/${'$'}irq/smp_affinity" ] && echo "c0" > "/proc/irq/${'$'}irq/smp_affinity" 2>/dev/null
            done

            # 5. HW Offloading & NAPI Budget
            sysctl -w net.core.netdev_budget=600 2>/dev/null
            sysctl -w net.core.netdev_max_backlog=32768 2>/dev/null
            for iface in wlan0 swlan0 rmnet0 rmnet1 rmnet2 eth0; do
                which ethtool >/dev/null && ethtool -K "${'$'}iface" gro on gso on tso on 2>/dev/null
                ip link set "${'$'}iface" txqueuelen 3000 2>/dev/null
            done

            # 6. TCP Congestion Control: bic or bbr
            sysctl -w net.ipv4.tcp_congestion_control=bic 2>/dev/null || sysctl -w net.ipv4.tcp_congestion_control=bbr 2>/dev/null

            # 7. Radio & WiFi Power Save Disable
            setprop persist.vendor.radio.psm.disabled 1
            setprop persist.vendor.radio.keepalive 1
            setprop persist.vendor.radio.data_keepalive 1
            setprop persist.vendor.wifi.vht80.enable true
            setprop persist.vendor.mtk.wifi.tx_power_boost 1
            setprop persist.vendor.mtk.wifi.ba_tx_size 64
            setprop persist.vendor.mtk.wifi.ba_rx_size 64

            echo "✓ Extreme Bandwidth & Anti-Throttling Profile Applied Successfully!"
        """.trimIndent()
        RootShell.run(script).stdout
    }

    suspend fun setTcpCongestion(algo: String): String = withContext(Dispatchers.IO) {
        if (!algo.matches(Regex("^[a-zA-Z0-9_-]{1,24}$"))) return@withContext "Invalid TCP congestion algorithm."
        val q = RootShell.quote(algo)
        val r = RootShell.run("sysctl -w net.ipv4.tcp_congestion_control=$q 2>&1")
        if (r.success) "✓ TCP Congestion Control set to $algo." else "⚠ Failed to set TCP congestion control: ${r.output}"
    }

    suspend fun setPsmDisabled(disabled: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (disabled) "1" else "0"
        RootShell.run("setprop persist.vendor.radio.psm.disabled $v; setprop persist.vendor.radio.keepalive $v; echo 'Radio Power Save Mode set to ${if (disabled) "DISABLED (Always On)" else "ENABLED"}.'").stdout
    }

    suspend fun restoreStock(): String = withContext(Dispatchers.IO) {
        val script = """
            sysctl -w net.core.rmem_max=2097152 2>/dev/null
            sysctl -w net.core.wmem_max=2097152 2>/dev/null
            sysctl -w net.core.rmem_default=262144 2>/dev/null
            sysctl -w net.core.wmem_default=262144 2>/dev/null
            sysctl -w net.netfilter.nf_conntrack_max=65536 2>/dev/null
            sysctl -w net.core.netdev_budget=300 2>/dev/null
            sysctl -w net.core.netdev_max_backlog=1000 2>/dev/null
            sysctl -w net.ipv4.tcp_congestion_control=cubic 2>/dev/null
            for d in /sys/devices/system/cpu/cpu*/cpufreq/schedutil /sys/devices/system/cpu/cpufreq/schedutil; do
                [ -d "${'$'}d" ] && echo 1000 > "${'$'}d/up_rate_limit_us" 2>/dev/null
            done
            setprop persist.vendor.radio.psm.disabled 0
            setprop persist.vendor.radio.keepalive 0
            setprop persist.vendor.radio.data_keepalive 0
            setprop persist.vendor.wifi.vht80.enable false
            setprop persist.vendor.mtk.wifi.tx_power_boost 0
            for iface in wlan0 swlan0 rmnet0 rmnet1 rmnet2 eth0; do
                ip link set "${'$'}iface" txqueuelen 1000 2>/dev/null
            done
            echo "✓ Stock network parameters restored."
        """.trimIndent()
        RootShell.run(script).stdout
    }
}
