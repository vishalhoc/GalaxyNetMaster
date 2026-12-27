package com.galaxynetmaster.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.galaxynetmaster.RootShell
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Ensures battery charging registers are NEVER in a cutoff or bypass state
 * when the phone is shutting down or battery is critically low (<15%).
 * Prevents off-mode charging lockups when battery drains to 0%.
 */
class PowerSafetyReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == Intent.ACTION_SHUTDOWN ||
            action == Intent.ACTION_REBOOT ||
            action == Intent.ACTION_BATTERY_LOW ||
            action == "android.intent.action.ACTION_SHUTDOWN"
        ) {
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val safetyCmd = """
                        echo 100 > /sys/class/power_supply/battery/batt_full_capacity 2>/dev/null
                        echo 100 > /sys/class/power_supply/battery/siop_level 2>/dev/null
                        echo 0 > /sys/class/power_supply/battery/normal_mode_bypass 2>/dev/null
                        echo 0 > /sys/class/power_supply/battery/batt_slate_mode 2>/dev/null
                        echo 0 > /sys/class/power_supply/battery/store_mode 2>/dev/null
                        echo "0 0" > /proc/mtk_battery_cmd/current_cmd 2>/dev/null
                        echo 1 > /proc/mtk_battery_cmd/en_power_path 2>/dev/null
                    """.trimIndent()
                    RootShell.run(safetyCmd)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }
}
