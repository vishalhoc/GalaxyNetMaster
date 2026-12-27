package com.galaxynetmaster.service

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.galaxynetmaster.R
import com.galaxynetmaster.TetherStealthManager
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class StealthTileService : TileService() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            try {
                val status = TetherStealthManager.getStatus()
                if (status.masterStealthActive) {
                    TetherStealthManager.disableAllStealth()
                } else {
                    TetherStealthManager.applyMasterStealth(64)
                }
                updateTileState()
            } catch (_: Throwable) {}
        }
    }

    private fun updateTileState() {
        scope.launch {
            try {
                val status = TetherStealthManager.getStatus()
                val tile = qsTile ?: return@launch
                tile.icon = Icon.createWithResource(this@StealthTileService, R.drawable.ic_shield_tile)
                tile.label = "Carrier Stealth"
                if (status.masterStealthActive) {
                    tile.state = Tile.STATE_ACTIVE
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = "Active (${status.detectionRiskPercent}% score)"
                } else {
                    tile.state = Tile.STATE_INACTIVE
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = "Inactive (${status.detectionRiskPercent}% score)"
                }
                tile.updateTile()
            } catch (_: Throwable) {}
        }
    }
}
