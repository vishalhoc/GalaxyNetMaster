package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.galaxynetmaster.WifiInfo
import com.galaxynetmaster.WifiMgr
import com.galaxynetmaster.WifiTurboManager
import com.galaxynetmaster.WifiTurboStatus
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun WifiScreen() {
    val coroutineScope = rememberCoroutineScope()
    var wifiInfo by remember { mutableStateOf(WifiInfo()) }
    var turboStatus by remember { mutableStateOf(WifiTurboStatus()) }
    var scanResults by remember { mutableStateOf("") }
    var isEnabled by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var actionMsg by remember { mutableStateOf("") }
    var stockRestoring by remember { mutableStateOf(false) }
    var scanning by remember { mutableStateOf(false) }

    val refresh = {
        coroutineScope.launch {
            loading = true
            isEnabled = WifiMgr.isWifiEnabled()
            if (isEnabled) {
                wifiInfo = WifiMgr.getWifiInfo()
            }
            turboStatus = WifiTurboManager.getStatus()
            loading = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (actionMsg.isNotBlank()) {
            FeedbackCard(message = actionMsg)
        }

        // Master Factory Reset Action Card
        SectionCard(title = "🔄 Factory Stock Baseline") {
            Text(
                "Restore Wi-Fi drivers, 256-QAM modulation, CAM power mode, Hotspot bandwidth, and USB interface queues back to factory defaults.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            ActionButton(
                text = "Revert All Wi-Fi & USB Settings to Factory Stock",
                onClick = {
                    coroutineScope.launch {
                        stockRestoring = true
                        actionMsg = WifiTurboManager.resetAllToStock()
                        refresh()
                        stockRestoring = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                isLoading = stockRestoring,
                icon = Icons.Filled.Restore,
                containerColor = DarkPanel
            )
        }

        // Main Toggle & Status Card
        SectionCard(title = "📶 Wi-Fi Status & Connection") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        if (isEnabled) (if (wifiInfo.connected) wifiInfo.ssid else "Turned On (Not Connected)") else "Wi-Fi Disabled",
                        style = MaterialTheme.typography.titleMedium,
                        color = TextPrimary
                    )
                    Text(
                        if (wifiInfo.connected) "${wifiInfo.band} • ${wifiInfo.linkSpeed} Mbps Link" else "Wi-Fi radio toggle",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Switch(
                    checked = isEnabled,
                    onCheckedChange = {
                        coroutineScope.launch {
                            WifiMgr.setWifi(it)
                            refresh()
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = AccentRed
                    )
                )
            }

            if (isEnabled && wifiInfo.connected) {
                Spacer(Modifier.height(10.dp))
                InfoRow("Connected SSID", wifiInfo.ssid)
                InfoRow("Access Point BSSID", wifiInfo.bssid)
                InfoRow("Assigned IP", wifiInfo.ip)
                InfoRow("Frequency Band", "${wifiInfo.frequency} MHz (${wifiInfo.band})")
                InfoRow("Physical Link Speed", "${wifiInfo.linkSpeed} Mbps")
                SignalBar("Signal RSSI", wifiInfo.rssi, -100, -30)
            }
        }

        // Hardware Turbo & Low-Latency Gaming Card
        SectionCard(title = "🚀 Wi-Fi Master & Low-Latency Gaming") {
            Text(
                "Direct MediaTek Wi-Fi driver acceleration, 256-QAM TurboQAM, and power-saving sleep elimination.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(10.dp))

            TurboToggleRow("256-QAM TurboQAM (High-Density Modulation)", "Disabled / Auto", turboStatus.qam256Enabled) { enable ->
                coroutineScope.launch {
                    actionMsg = WifiTurboManager.set256Qam(enable)
                    refresh()
                }
            }

            TurboToggleRow("CAM Zero-Jitter Mode (Continuously Active Mode)", "Power Save (CAM 0)", turboStatus.camModeEnabled) { enable ->
                coroutineScope.launch {
                    actionMsg = WifiTurboManager.setCamMode(enable)
                    refresh()
                }
            }

            TurboToggleRow("AutoPerf Hardware Boost", "Disabled (ForceEnable:0)", turboStatus.autoPerfEnabled) { enable ->
                coroutineScope.launch {
                    actionMsg = WifiTurboManager.setAutoPerf(enable)
                    refresh()
                }
            }

            Spacer(Modifier.height(8.dp))
            InfoRow("TCP Congestion Control", "${turboStatus.tcpCongestion.uppercase()} • Stock: CUBIC")
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LoadingOutlinedButton(
                    text = "BBR (Low Latency)",
                    onClick = {
                        coroutineScope.launch {
                            actionMsg = WifiTurboManager.setTcpCongestion("bbr")
                            refresh()
                        }
                    },
                    modifier = Modifier.weight(1f)
                )

                LoadingOutlinedButton(
                    text = "BIC (Max 5G)",
                    onClick = {
                        coroutineScope.launch {
                            actionMsg = WifiTurboManager.setTcpCongestion("bic")
                            refresh()
                        }
                    },
                    modifier = Modifier.weight(1f)
                )

                LoadingOutlinedButton(
                    text = "Cubic (Stock)",
                    onClick = {
                        coroutineScope.launch {
                            actionMsg = WifiTurboManager.setTcpCongestion("cubic")
                            refresh()
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Wi-Fi Scan Card
        SectionCard(title = "🔍 Nearby Wi-Fi Scanner") {
            ActionButton(
                text = if (scanning) "Scanning Nearby Wi-Fi..." else "Scan Nearby Wi-Fi Networks",
                onClick = {
                    coroutineScope.launch {
                        scanning = true
                        scanResults = "Scanning for nearby access points...\n"
                        scanResults = WifiMgr.scanNetworks()
                        scanning = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                isLoading = scanning,
                icon = Icons.Filled.Search,
                containerColor = AccentPurple
            )

            if (scanResults.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                OutputText(scanResults)
            }
        }

        if (actionMsg.isNotBlank()) {
            FeedbackCard(message = actionMsg)
        }
    }
}

@Composable
private fun TurboToggleRow(title: String, stockDesc: String, checked: Boolean, onToggle: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Text("Stock Value: $stockDesc", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
        Switch(
            checked = checked,
            onCheckedChange = onToggle,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = AccentRed,
                uncheckedThumbColor = TextSecondary,
                uncheckedTrackColor = DarkPanel
            )
        )
    }
}
