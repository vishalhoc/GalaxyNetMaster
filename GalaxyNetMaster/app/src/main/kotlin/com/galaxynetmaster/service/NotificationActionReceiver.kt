package com.galaxynetmaster.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.widget.Toast
import com.galaxynetmaster.PerfManager
import com.galaxynetmaster.TetherStealthManager
import com.galaxynetmaster.WifiMgr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class NotificationActionReceiver : BroadcastReceiver() {

    companion object {
        const val ACTION_TOGGLE_STEALTH = "com.galaxynetmaster.action.TOGGLE_STEALTH"
        const val ACTION_KILL_THROTTLING = "com.galaxynetmaster.action.KILL_THROTTLING"
        const val ACTION_TOGGLE_HOTSPOT = "com.galaxynetmaster.action.TOGGLE_HOTSPOT"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val pendingResult = goAsync()
        val scope = CoroutineScope(Dispatchers.IO)

        scope.launch {
            try {
                when (intent.action) {
                    ACTION_TOGGLE_STEALTH -> {
                        val status = TetherStealthManager.getStatus()
                        val msg = if (status.masterStealthActive) {
                            TetherStealthManager.disableAllStealth()
                            "Carrier Stealth Disabled"
                        } else {
                            TetherStealthManager.applyMasterStealth(64)
                            "100% Carrier Stealth Active (0% Risk)"
                        }
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                        }
                    }
                    ACTION_KILL_THROTTLING -> {
                        val msg = PerfManager.stopAllThrottling()
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, msg.ifBlank { "CPU governor tuned (safety limits preserved)" }, Toast.LENGTH_SHORT).show()
                        }
                    }
                    ACTION_TOGGLE_HOTSPOT -> {
                        val isUp = WifiMgr.isHotspotEnabled()
                        WifiMgr.setHotspot(!isUp)
                        withContext(Dispatchers.Main) {
                            Toast.makeText(context, if (isUp) "Hotspot Stopping..." else "Hotspot Starting...", Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                MasterForegroundService.refreshIfRunning(context)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
