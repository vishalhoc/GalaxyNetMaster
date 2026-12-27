package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.galaxynetmaster.PerfManager
import com.galaxynetmaster.PerfStatus
import com.galaxynetmaster.ui.LifecycleAwareEffect
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun PerformanceScreen() {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(PerfStatus()) }
    var loading by remember { mutableStateOf(true) }
    var perfApplying by remember { mutableStateOf(false) }
    var stockApplying by remember { mutableStateOf(false) }
    var unclampApplying by remember { mutableStateOf(false) }
    var lock5gApplying by remember { mutableStateOf(false) }
    var actionOutput by remember { mutableStateOf("") }

    val refreshStatus = {
        scope.launch {
            loading = true
            status = PerfManager.getStatus()
            loading = false
        }
    }

    LifecycleAwareEffect(Unit) {
        refreshStatus()
        while (true) {
            delay(3000)
            status = PerfManager.getStatus()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (actionOutput.isNotBlank()) {
            FeedbackCard(message = actionOutput)
        }

        // Master Control Card
        SectionCard(
            title = "Hardware Performance Master",
            icon = Icons.Filled.Bolt,
            subtitle = "MediaTek Dimensity 720 (MT6853) live performance and protection status",
            badge = {
                StatusPill(
                    label = if (status.activeProfile == "Stock Managed") "STOCK MANAGED" else status.activeProfile.uppercase(),
                    active = status.activeProfile != "Stock Managed",
                    activeColor = Success
                )
            }
        ) {
            Text(
                "Shows live CPU, GPU and thermal-policy status. Performance mode uses the supported scheduler while preserving Samsung and MediaTek protection limits.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(12.dp))

            // Real-Time Hardware Speedometers Banner
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = DarkBg,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, DarkCardBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("CPU A76 BIG", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        val bigMhz = if (status.cpuFreqBigKhz > 0) status.cpuFreqBigKhz / 1000 else 0
                        Text(
                            "${bigMhz} MHz",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (bigMhz >= 1950) Success else AccentBlue
                        )
                        Text(
                            "Cap: ${if (status.cpuLock2Ghz) "2.0 GHz" else "1.65 GHz"}",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (status.cpuLock2Ghz) Success else Warning
                        )
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("CPU A55 LITTLE", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        val litMhz = if (status.cpuFreqLittleKhz > 0) status.cpuFreqLittleKhz / 1000 else 0
                        Text(
                            "${litMhz} MHz",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = AccentCyan
                        )
                        Text("Policy0 Active", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("MALI-G57 GPU", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        val gpuMhz = if (status.gpuFreqKhz > 0) status.gpuFreqKhz / 1000 else 0
                        Text(
                            "${gpuMhz} MHz",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (status.gpuUnthrottled) Success else AccentRed
                        )
                        Text(
                            "Load: ${status.gpuLoadingPct}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.height(12.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Tune CPU Governor",
                    onClick = {
                        scope.launch {
                            perfApplying = true
                            actionOutput = PerfManager.stopAllThrottling()
                            status = PerfManager.getStatus()
                            perfApplying = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = perfApplying,
                    icon = Icons.Filled.FlashOn,
                    containerColor = AccentBlue
                )

                LoadingOutlinedButton(
                    text = "Restore Stock",
                    onClick = {
                        scope.launch {
                            stockApplying = true
                            actionOutput = PerfManager.restoreStock()
                            status = PerfManager.getStatus()
                            stockApplying = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = stockApplying,
                    icon = Icons.Filled.Restore
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Unclamp Cooling (${status.coolingDeviceCount})",
                    onClick = {
                        scope.launch {
                            unclampApplying = true
                            actionOutput = PerfManager.unclampCooling()
                            status = PerfManager.getStatus()
                            unclampApplying = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = unclampApplying,
                    icon = Icons.Filled.AcUnit,
                    containerColor = AccentCyan
                )

                ActionButton(
                    text = "Refresh 5G Latch",
                    onClick = {
                        scope.launch {
                            lock5gApplying = true
                            actionOutput = PerfManager.refresh5g()
                            status = PerfManager.getStatus()
                            lock5gApplying = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = lock5gApplying,
                    icon = Icons.Filled.CellTower,
                    containerColor = DarkPanel
                )
            }
        }

        // Live Thermal & Hardware Gauges
        SectionCard(
            title = "Hardware & Thermal Telemetry",
            icon = Icons.Filled.Thermostat,
            subtitle = "Active kernel thermal zone sensors & hardware states"
        ) {
            if (loading && status.cpuTemp == 0) {
                LoadingBox()
            } else {
                SignalBar("CPU Core Temp (mtktscpu)", status.cpuTemp, 25, 95, "°C", inverted = true)
                SignalBar("SoC AP Temp (mtktsAP)", status.apTemp, 25, 95, "°C", inverted = true)
                SignalBar("5G NR PA Temp (btsnrpa)", status.nrPaTemp, 25, 95, "°C", inverted = true)
                SignalBar("Wi-Fi / BT Temp (wmt)", status.wifiTemp, 25, 95, "°C", inverted = true)
                SignalBar("Fast Charger Temp (charger)", status.chargerTemp, 25, 75, "°C", inverted = true)
                SignalBar("Battery Cell Temp (battery)", status.batteryTemp, 20, 60, "°C", inverted = true)

                Spacer(Modifier.height(8.dp))
                InfoRow("5G Downlink Bandwidth", "${status.nrBandwidthMhz} MHz (Channel Lock Active)")
                InfoRow("Cooling Devices Unclamped", "${status.coolingDeviceCount} devices state 0")
                InfoRow("Hotspot Interface", if (status.hotspotActive) "ACTIVE (swlan0 3000 txq)" else "Inactive")
                InfoRow("Active Hardware Profile", status.activeProfile)
            }
        }

        // Granular Hardware Shields
        SectionCard(
            title = "Hardware & Kernel Throttling Shields",
            icon = Icons.Filled.Shield,
            subtitle = "Individual controls for MediaTek PPM, GPU, CPU, and Samsung services"
        ) {
            // 1. CPU Big Cores 2.00 GHz Lock
            ThrottleToggleCard(
                title = "Cortex-A76 2.00 GHz Frequency Lock",
                description = if (status.cpuLock2Ghz) "Locked to full 2.00 GHz capability" else "Stock throttled at 1.65–1.72 GHz",
                isChecked = status.cpuLock2Ghz
            ) { enable ->
                scope.launch {
                    actionOutput = PerfManager.setCpuBigCoreLock(enable)
                    status = PerfManager.getStatus()
                }
            }

            // 2. MediaTek PPM System Boost
            ThrottleToggleCard(
                title = "MediaTek PPM System Boost (SYS_BOOST)",
                description = if (status.ppmSysBoost) "PPM System Boost active for high throughput" else "Stock MediaTek PPM balanced mode",
                isChecked = status.ppmSysBoost
            ) { enable ->
                scope.launch {
                    actionOutput = PerfManager.setPpmSysBoost(enable)
                    status = PerfManager.getStatus()
                }
            }

            // 3. MediaTek PPM User Limits Bypass
            ThrottleToggleCard(
                title = "MediaTek PPM User & Hard Limits Bypass",
                description = if (status.ppmUserLimitsDisabled) "Hardware frequency caps eliminated" else "Hard and User limits actively capping clocks",
                isChecked = status.ppmUserLimitsDisabled
            ) { disable ->
                scope.launch {
                    actionOutput = PerfManager.setPpmUserLimitsDisabled(disable)
                    status = PerfManager.getStatus()
                }
            }

            // 4. Mali-G57 GPU Thermal & Battery Unclamp
            ThrottleToggleCard(
                title = "Mali-G57 GPU Thermal & Battery Unclamp",
                description = if (status.gpuUnthrottled) "Zeroed thermal, overcurrent & battery limits (730 MHz Peak)" else "GPU downclocked by thermal and battery rules",
                isChecked = status.gpuUnthrottled
            ) { disable ->
                scope.launch {
                    actionOutput = PerfManager.setGpuThrottlingDisabled(disable)
                    status = PerfManager.getStatus()
                }
            }

            // 5. Schedutil 500us Fast Ramp
            ThrottleToggleCard(
                title = "Schedutil Fast-Ramp Responsiveness (500µs)",
                description = if (status.schedutilBoost) "Instant 500µs ramp-up to peak frequencies" else "Stock 1000µs delayed frequency scaling",
                isChecked = status.schedutilBoost
            ) { enable ->
                scope.launch {
                    actionOutput = PerfManager.setSchedutilBoost(enable)
                    status = PerfManager.getStatus()
                }
            }

            // 6. Samsung Thermal Daemons & GOS Freezing
            ThrottleToggleCard(
                title = "Samsung Thermal (sec-thermal / SDHMS / GOS)",
                description = if (status.samsungThermalDisabled) "sec-thermal-1-0, SDHMS and GOS frozen" else "Samsung thermal daemons actively monitoring",
                isChecked = status.samsungThermalDisabled
            ) { disable ->
                scope.launch {
                    actionOutput = PerfManager.setSamsungThermalDisabled(disable)
                    status = PerfManager.getStatus()
                }
            }

            // 7. 5G Cellular Power-Saving Bypass
            ThrottleToggleCard(
                title = "5G Cellular Power-Saving Bypass",
                description = if (status.networkThrottleDisabled) "Carrier power saving & R8 fallback disabled" else "5G radio sleep & power saving active",
                isChecked = status.networkThrottleDisabled
            ) { disable ->
                scope.launch {
                    actionOutput = PerfManager.setNetworkThrottling(disable)
                    status = PerfManager.getStatus()
                }
            }

            // 8. Hotspot 433Mbps VHT80 Unconstraint
            ThrottleToggleCard(
                title = "Hotspot 433Mbps VHT80 Unconstraint",
                description = if (status.hotspotThrottleDisabled) "SoftAP sleep disabled, swlan0 queue 3000 txq" else "Stock Hotspot power save & timeout active",
                isChecked = status.hotspotThrottleDisabled
            ) { disable ->
                scope.launch {
                    actionOutput = PerfManager.setHotspotThrottling(disable)
                    status = PerfManager.getStatus()
                }
            }

            // 9. Wi-Fi CAM Zero-Jitter Continuous Mode
            ThrottleToggleCard(
                title = "Wi-Fi CAM Zero-Jitter Continuous Mode",
                description = if (status.wifiThrottleDisabled) "Continuous Active Mode active (0ms sleep jitter)" else "Wi-Fi 120ms power save polling active",
                isChecked = status.wifiThrottleDisabled
            ) { disable ->
                scope.launch {
                    actionOutput = PerfManager.setWifiThrottling(disable)
                    status = PerfManager.getStatus()
                }
            }

            // 10. Android Doze & Phantom Process Uncap
            ThrottleToggleCard(
                title = "Android Doze & Phantom Process Uncap",
                description = if (status.dozeThrottleDisabled) "Doze disabled, phantom process cap uncapped (2147483647)" else "Stock Doze and 32 child process limit active",
                isChecked = status.dozeThrottleDisabled
            ) { disable ->
                scope.launch {
                    actionOutput = PerfManager.setDozeThrottling(disable)
                    status = PerfManager.getStatus()
                }
            }
        }

        // Action Output Console
        if (actionOutput.isNotBlank()) {
            SectionCard(title = "Action Console", icon = Icons.Filled.Terminal) {
                OutputText(actionOutput)
            }
        }
    }
}

@Composable
private fun ThrottleToggleCard(
    title: String,
    description: String,
    isChecked: Boolean,
    onToggle: (Boolean) -> Unit
) {
    Surface(
        color = DarkPanel,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, DarkCardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Spacer(Modifier.height(2.dp))
                Text(
                    description,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isChecked) Success else TextSecondary
                )
            }
            Switch(
                checked = isChecked,
                onCheckedChange = onToggle,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = AccentBlue,
                    uncheckedThumbColor = Color.Gray,
                    uncheckedTrackColor = DarkBg
                )
            )
        }
    }
}
