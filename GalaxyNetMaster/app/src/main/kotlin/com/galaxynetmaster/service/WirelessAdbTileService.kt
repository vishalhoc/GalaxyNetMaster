package com.galaxynetmaster.service

import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.galaxynetmaster.AdbManager
import com.galaxynetmaster.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class WirelessAdbTileService : TileService() {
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
                val status = AdbManager.getStatus()
                val port = status.port.takeIf { it in 1024..65535 } ?: 5555
                if (status.listenerOnAllInterfaces) {
                    AdbManager.setWirelessAdb(false, port)
                } else {
                    AdbManager.setWirelessAdb(true, port)
                }
                updateTileState()
            } catch (_: Throwable) {}
        }
    }

    private fun updateTileState() {
        scope.launch {
            try {
                val status = AdbManager.getStatus()
                val tile = qsTile ?: return@launch
                tile.icon = Icon.createWithResource(this@WirelessAdbTileService, R.drawable.ic_usb_tile)
                tile.label = "Wireless ADB"
                if (status.listenerOnAllInterfaces) {
                    tile.state = Tile.STATE_ACTIVE
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = "Port ${status.port} (Active)"
                } else {
                    tile.state = Tile.STATE_INACTIVE
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) tile.subtitle = "Disabled"
                }
                tile.updateTile()
            } catch (_: Throwable) {}
        }
    }
}
