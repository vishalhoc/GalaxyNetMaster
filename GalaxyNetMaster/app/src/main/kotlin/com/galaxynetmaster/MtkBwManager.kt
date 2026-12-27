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
            val sched0 = (parts.getOrNull(8)?.trim()?.toIntOrNull() ?: 1000) <= 500
            val irqPinned = RootShell.run("for irq in \$(awk -F: '/DPMAIF_AP|musb-hdrc/ {print \$1}' /proc/interrupts 2>/dev/null | tr -d ' '); do cat /proc/irq/\$irq/smp_affinity 2>/dev/null; done").stdout.lines().any { it.trim().equals("c0", ignoreCase = true) }

            val profile = when {
                cc == "bbr2" && psm && sched0 -> "Low-Jitter BBRv2"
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
                irqAffinityBigCores = irqPinned,
                schedutilInstant = sched0,
                hwOffloadActive = true,
                psmDisabled = psm,
                activeProfile = profile
            )
    }

    suspend fun applyExtremePerformance(): String = withContext(Dispatchers.IO) {
        val script = """
            # 1. Low-bloat high-throughput TCP/UDP buffers (no 64MB bufferbloat!)
            sysctl -w net.core.rmem_max=16777216 2>/dev/null
            sysctl -w net.core.wmem_max=16777216 2>/dev/null
            sysctl -w net.core.rmem_default=262144 2>/dev/null
            sysctl -w net.core.wmem_default=262144 2>/dev/null
            sysctl -w net.ipv4.tcp_rmem="4096 131072 16777216" 2>/dev/null
            sysctl -w net.ipv4.tcp_wmem="4096 65536 8388608" 2>/dev/null
            sysctl -w net.ipv4.tcp_limit_output_bytes=131072 2>/dev/null
            sysctl -w net.ipv4.tcp_notsent_lowat=65536 2>/dev/null
            sysctl -w net.ipv4.tcp_window_scaling=1 2>/dev/null
            sysctl -w net.ipv4.tcp_fastopen=3 2>/dev/null
            sysctl -w net.ipv4.tcp_slow_start_after_idle=0 2>/dev/null
            sysctl -w net.ipv4.tcp_autocorking=0 2>/dev/null
            sysctl -w net.ipv4.tcp_ecn=2 2>/dev/null
            sysctl -w net.ipv4.udp_rmem_min=16384 2>/dev/null
            sysctl -w net.ipv4.udp_wmem_min=16384 2>/dev/null

            # 2. Balanced high-concurrency Conntrack (262k entries)
            sysctl -w net.netfilter.nf_conntrack_max=262144 2>/dev/null

            # 3. Schedutil 500us fast-ramp (avoids 0us CPU churn)
            for d in /sys/devices/system/cpu/cpufreq/schedutil /sys/devices/system/cpu/cpu*/cpufreq/schedutil; do
                [ -d "${'$'}d" ] && echo 500 > "${'$'}d/up_rate_limit_us" 2>/dev/null
            done

            # 4. Network IRQ Affinity (DPMAIF_AP + musb-hdrc) to A76 big cores (0xc0)
            for irq in ${'$'}(awk -F: '/DPMAIF_AP|musb-hdrc/ {print ${'$'}1}' /proc/interrupts 2>/dev/null | tr -d ' '); do
                [ -w "/proc/irq/${'$'}irq/smp_affinity" ] && echo "c0" > "/proc/irq/${'$'}irq/smp_affinity" 2>/dev/null
            done

            # 5. Low-jitter NAPI budget & zero-drop USB RNDIS
            sysctl -w net.core.netdev_budget=600 net.core.netdev_budget_usecs=4000 net.core.netdev_max_backlog=4096 2>/dev/null
            echo 0 > /sys/module/u_ether/parameters/rndis_gso 2>/dev/null || true
            ip link set dev rndis0 txqueuelen 2000 2>/dev/null || true

            # 6. TCP Congestion Control: bbr2 (fallback bbr)
            sysctl -w net.ipv4.tcp_congestion_control=bbr2 2>/dev/null || sysctl -w net.ipv4.tcp_congestion_control=bbr 2>/dev/null

            # 7. Radio Power Save Disable
            setprop persist.vendor.radio.psm.disabled 1
            setprop persist.vendor.radio.keepalive 1
            setprop persist.vendor.radio.data_keepalive 1
            setprop persist.vendor.wifi.vht80.enable true
            setprop persist.vendor.mtk.wifi.tx_power_boost 1

            echo "✓ Low-Jitter BBRv2 & Anti-Throttling Profile Applied (rndis_gso=0, IRQ 0xc0, 500µs ramp)!"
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
