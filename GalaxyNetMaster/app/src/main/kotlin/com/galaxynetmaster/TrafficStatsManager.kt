package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

data class NetworkSpeed(
    val rxSpeedBps: Long = 0,
    val txSpeedBps: Long = 0,
    val rxFormatted: String = "0.0 KB/s",
    val txFormatted: String = "0.0 KB/s",
    val totalRxFormatted: String = "0 MB",
    val totalTxFormatted: String = "0 MB",
    val activeWanIface: String = "None",
    val activeLanIface: String = "None"
)

object TrafficStatsManager {

    private var lastRxBytes: Long = 0
    private var lastTxBytes: Long = 0
    private var lastTimestamp: Long = 0

    private val _speedState = MutableStateFlow(NetworkSpeed())
    val speedState: StateFlow<NetworkSpeed> = _speedState.asStateFlow()

    suspend fun updateSpeed(): NetworkSpeed = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        val procNetDev = RootShell.run("cat /proc/net/dev 2>/dev/null").stdout

        var currentRx: Long = 0
        var currentTx: Long = 0
        var detectedWan = "None"
        var detectedLan = "None"

        for (line in procNetDev.lines()) {
            val trimmed = line.trim()
            if (!trimmed.contains(":")) continue
            val parts = trimmed.split(":")
            if (parts.size != 2) continue

            val iface = parts[0].trim()
            val stats = parts[1].trim().split(Regex("""\s+"""))
            if (stats.size < 16) continue

            val rx = stats[0].toLongOrNull() ?: 0L
            val tx = stats[8].toLongOrNull() ?: 0L

            // Track WAN (Cellular/Wi-Fi client) - avoid double-counting v4-rmnet tunnel on top of base rmnet0
            if (iface.startsWith("rmnet") || iface == "wlan0") {
                if (rx > 0 || tx > 0) {
                    currentRx += rx
                    currentTx += tx
                    if (detectedWan == "None" || iface == "rmnet0") {
                        detectedWan = iface
                    }
                }
            } else if (iface.startsWith("v4-rmnet")) {
                if (detectedWan == "None") {
                    detectedWan = iface
                }
            }

            // Track LAN (Hotspot/USB/Ethernet tether)
            if (iface.startsWith("swlan") || iface.startsWith("ap") || iface.startsWith("rndis") ||
                iface.startsWith("usb") || iface.startsWith("eth")) {
                if (rx > 0 || tx > 0) {
                    detectedLan = iface
                }
            }
        }

        var rxSpeed: Long = 0
        var txSpeed: Long = 0

        if (lastTimestamp > 0 && now > lastTimestamp && currentRx >= lastRxBytes && currentTx >= lastTxBytes) {
            val deltaSeconds = (now - lastTimestamp) / 1000.0
            if (deltaSeconds > 0.3) {
                rxSpeed = ((currentRx - lastRxBytes) / deltaSeconds).toLong()
                txSpeed = ((currentTx - lastTxBytes) / deltaSeconds).toLong()
            }
        }

        lastRxBytes = currentRx
        lastTxBytes = currentTx
        lastTimestamp = now

        val speed = NetworkSpeed(
            rxSpeedBps = rxSpeed,
            txSpeedBps = txSpeed,
            rxFormatted = formatSpeed(rxSpeed),
            txFormatted = formatSpeed(txSpeed),
            totalRxFormatted = formatBytes(currentRx),
            totalTxFormatted = formatBytes(currentTx),
            activeWanIface = detectedWan,
            activeLanIface = detectedLan
        )

        _speedState.value = speed
        speed
    }

    fun formatSpeed(bytesPerSec: Long): String {
        return when {
            bytesPerSec >= 1024 * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f GB/s", bytesPerSec / (1024.0 * 1024.0 * 1024.0))
            bytesPerSec >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB/s", bytesPerSec / (1024.0 * 1024.0))
            bytesPerSec >= 1024 -> String.format(java.util.Locale.US, "%.1f KB/s", bytesPerSec / 1024.0)
            else -> "$bytesPerSec B/s"
        }
    }

    fun formatBytes(bytes: Long): String {
        return when {
            bytes >= 1024 * 1024 * 1024 -> String.format(java.util.Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
            bytes >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
            bytes >= 1024 -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }
}
