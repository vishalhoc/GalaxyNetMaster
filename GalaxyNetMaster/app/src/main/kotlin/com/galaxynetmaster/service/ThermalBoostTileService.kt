package com.galaxynetmaster.service

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.galaxynetmaster.PerfManager
import com.galaxynetmaster.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class ThermalBoostTileService : TileService() {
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
                PerfManager.stopAllThrottling()
                updateTileState()
            } catch (_: Throwable) {}
        }
    }

    private fun updateTileState() {
        scope.launch {
            try {
                val status = PerfManager.getStatus()
                val tile = qsTile ?: return@launch
                tile.icon = Icon.createWithResource(this@ThermalBoostTileService, R.drawable.ic_bolt_tile)
                tile.label = "Thermal Boost"
                if (status.thermalDisabled) {
                    tile.state = Tile.STATE_ACTIVE
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = "Thermal altered • ${status.cpuTemp}°C"
                } else {
                    tile.state = Tile.STATE_INACTIVE
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = "Governor tuned • ${status.cpuTemp}°C"
                }
                tile.updateTile()
            } catch (_: Throwable) {}
        }
    }
}
