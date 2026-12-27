package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class RfTelemetry(
    val backoffState: String = "Not reported",
    val sarControl: String = "Not reported",
    val gripSarEnabled: String = "Not reported",
    val gripNotificationEnabled: String = "Not reported",
    val gripState: String = "Not reported",
    val sarDisabledProperty: String = "Not reported",
    val dynamicSarProperty: String = "Not reported",
    val nr256QamProperty: String = "Not reported",
    val lte256QamProperty: String = "Not reported",
    val nrCaMaxProperty: String = "Not reported",
    val lteCaMaxProperty: String = "Not reported"
)

object RfAntennaManager {

    suspend fun getTelemetry(): RfTelemetry = withContext(Dispatchers.IO) {
        val script = """
            backoff=${'$'}(getprop ril.backoffstate 2>/dev/null)
            sar_ctrl=${'$'}(getprop ril.sar_control 2>/dev/null)
            grip_sar=${'$'}(cat /sys/class/sensors/grip_sensor/grip_sar_enable 2>/dev/null)
            grip_noti=${'$'}(cat /sys/class/sensors/grip_sensor/noti_enable 2>/dev/null)
            grip_state=${'$'}(cat /sys/class/sensors/grip_sensor/grip 2>/dev/null)
            sar_disabled=${'$'}(getprop persist.vendor.radio.sar.disabled 2>/dev/null)
            dynamic_sar=${'$'}(getprop persist.vendor.radio.dynamic_sar 2>/dev/null)
            nr_qam=${'$'}(getprop persist.vendor.radio.nr_256qam 2>/dev/null)
            lte_qam=${'$'}(getprop persist.vendor.radio.lte_256qam 2>/dev/null)
            nr_ca=${'$'}(getprop persist.vendor.radio.nr_ca_max_component 2>/dev/null)
            lte_ca=${'$'}(getprop persist.vendor.radio.lte_ca_max_component 2>/dev/null)
            printf '%s\n' "${'$'}backoff|${'$'}sar_ctrl|${'$'}grip_sar|${'$'}grip_noti|${'$'}grip_state|${'$'}sar_disabled|${'$'}dynamic_sar|${'$'}nr_qam|${'$'}lte_qam|${'$'}nr_ca|${'$'}lte_ca"
        """.trimIndent()

        val parts = RootShell.run(script).stdout.trim().split("|")
        fun readback(index: Int): String = parts.getOrNull(index)?.trim()?.takeIf { it.isNotBlank() } ?: "Not reported"

        RfTelemetry(
            backoffState = readback(0),
            sarControl = readback(1),
            gripSarEnabled = readback(2),
            gripNotificationEnabled = readback(3),
            gripState = readback(4),
            sarDisabledProperty = readback(5),
            dynamicSarProperty = readback(6),
            nr256QamProperty = readback(7),
            lte256QamProperty = readback(8),
            nrCaMaxProperty = readback(9),
            lteCaMaxProperty = readback(10)
        )
    }
}
