package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class StartupScriptOption(
    val key: String,
    val title: String,
    val description: String
)

data class StartupScriptStatus(
    val available: Boolean = false,
    val watchdogMigrated: Boolean = false,
    val optimizerMigrated: Boolean = false,
    val enabledGroups: Map<String, Boolean> = emptyMap(),
    val pendingActivation: Boolean = false,
    val message: String = ""
)

object StartupScriptManager {
    private const val ACTIVE_SCRIPT = "/data/adb/modules/galaxy_suite_companion/startup_scripts.sh"
    private const val PENDING_SCRIPT = "/data/adb/modules_update/galaxy_suite_companion/startup_scripts.sh"

    private fun runScript(action: String, timeoutSeconds: Long = 10): RootShell.Result {
        val command = """
            if [ -f '$PENDING_SCRIPT' ]; then script='$PENDING_SCRIPT'
            elif [ -f '$ACTIVE_SCRIPT' ]; then script='$ACTIVE_SCRIPT'
            else exit 4
            fi
            sh "${'$'}script" $action
        """.trimIndent()
        return RootShell.run(command, timeoutSeconds)
    }

    val options = listOf(
        StartupScriptOption("watchdog_shield", "Watchdog shield", "Bind-mounts watchdog nodes to /dev/null. Disabling it only removes matching /dev/null bind mounts owned by this feature."),
        StartupScriptOption("cpu_frequency", "Big-core frequency cap", "Requests a 2 GHz maximum for CPU 6 and 7 when those cpufreq nodes exist. The kernel may reject or override it."),
        StartupScriptOption("ppm_thermal_policy", "MediaTek PPM policies", "Changes PPM power, thermal, DLPT, and system-boost policy flags. This can affect heat and sustained performance."),
        StartupScriptOption("rps_steering", "RPS/RFS and TX queues", "Applies CPU steering, flow counts, and TX queue length to the listed tether/WAN interfaces."),
        StartupScriptOption("irq_affinity", "Modem/USB IRQ affinity", "Requests CPU affinity mask c0 for IRQs 162, 164, and 183. IRQ numbering can vary by kernel."),
        StartupScriptOption("wifi_performance", "Wi-Fi CAM / AutoPerf", "Writes the vendor Wi-Fi CAM and AutoPerf controls when present; driver support is required."),
        StartupScriptOption("memory_zram", "ZRAM and VM tuning", "Runs swapoff on zram and changes VM cache/writeback values. Disabling future application does not re-enable swap immediately."),
        StartupScriptOption("conntrack_buffers", "Conntrack and socket buffers", "Requests larger conntrack and TCP/UDP memory limits; kernel clamps or memory pressure may change the result."),
        StartupScriptOption("tcp_network", "TCP and network sysctls", "Applies TCP, netdev budget, and BPF JIT values from the former startup script."),
        StartupScriptOption("android_idle", "Doze, standby and AP timeout", "Disables device-idle and changes standby/freezer/hotspot-timeout settings. These values can persist after disabling this startup action."),
        StartupScriptOption("samsung_gos", "Samsung GOS / dexopt cutoff", "Disables the GOS package and sets the dexopt thermal-cutoff property; the package may need manual re-enable if already disabled." )
    )

    suspend fun getStatus(): StartupScriptStatus = withContext(Dispatchers.IO) {
        val result = runScript("status")
        val pending = RootShell.run("[ -f '$PENDING_SCRIPT' ] && echo 1 || echo 0", 5).stdout.trim() == "1"
        if (!result.success) {
            val message = if (pending) {
                "Companion module update staged; reboot to activate startup-script controls."
            } else {
                result.output.ifBlank { "Update the Companion module to enable startup-script controls." }
            }
            return@withContext StartupScriptStatus(message = message, pendingActivation = pending)
        }
        var ready = false
        var watchdog = false
        var optimizer = false
        val enabled = mutableMapOf<String, Boolean>()
        result.stdout.lineSequence().forEach { line ->
            val fields = line.split('|')
            when (fields.getOrNull(0)) {
                "ready" -> ready = fields.getOrNull(1) == "1"
                "script" -> when (fields.getOrNull(1)) {
                    "watchdog" -> watchdog = fields.getOrNull(2) == "1"
                    "optimizer" -> optimizer = fields.getOrNull(2) == "1"
                }
                "group" -> fields.getOrNull(1)?.let { key -> enabled[key] = fields.getOrNull(2) == "1" }
            }
        }
        StartupScriptStatus(
            available = ready,
            watchdogMigrated = watchdog,
            optimizerMigrated = optimizer,
            enabledGroups = enabled,
            pendingActivation = pending,
            message = if (ready) "" else "No managed startup scripts were detected."
        )
    }

    suspend fun setEnabled(key: String, enabled: Boolean): String = withContext(Dispatchers.IO) {
        if (options.none { it.key == key }) return@withContext "Unknown startup setting."
        val value = if (enabled) 1 else 0
        val result = runScript("set '$key' '$value'")
        if (result.success) "Saved $key for the next startup." else result.output.ifBlank { "Could not save $key (exit ${result.exitCode})." }
    }

}
