package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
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
    var actionBusy by remember { mutableStateOf(false) }
    var actionOutput by remember { mutableStateOf("") }

    fun refresh() {
        scope.launch {
            loading = true
            try {
                status = PerfManager.getStatus()
            } catch (e: Exception) {
                actionOutput = "Status refresh failed: ${e.message ?: "unknown error"}"
            } finally {
                loading = false
            }
        }
    }

    fun run(block: suspend () -> String) {
        if (actionBusy) return
        scope.launch {
            actionBusy = true
            try {
                actionOutput = block()
                status = PerfManager.getStatus()
            } catch (e: Exception) {
                actionOutput = "Action failed: ${e.message ?: "unknown error"}"
            } finally {
                actionBusy = false
            }
        }
    }

    LifecycleAwareEffect(Unit) {
        refresh()
        while (true) {
            delay(6000)
            if (!actionBusy && !perfApplying && !stockApplying && !unclampApplying && !lock5gApplying) {
                try { status = PerfManager.getStatus() } catch (_: Exception) {}
            }
        }
    }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (actionOutput.isNotBlank()) FeedbackCard(message = actionOutput)

        SectionCard(
            title = "Network Anti-Throttle & Performance Master",
            icon = Icons.Filled.Bolt,
            subtitle = "MT6853 live thermal, PPM, modem, Wi-Fi, SAR & Android throttling controls",
            badge = {
                StatusPill(
                    label = status.activeProfile.uppercase(),
                    active = status.activeProfile != "Stock Managed",
                    activeColor = Success
                )
            }
        ) {
            Text(
                "Emergency hardware shutdown coolers (mtk-cl-shutdown*, *-sysrst, mtk-cl-mdoff*, mtktsbattery) are ALWAYS kept active to protect your phone from heat damage.",
                style = MaterialTheme.typography.bodySmall,
                color = Warning
            )
            Spacer(Modifier.height(10.dp))

            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = DarkBg,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, DarkCardBorder)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceAround
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("CPU A76 BIG", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        val bigMhz = status.cpuFreqBigKhz / 1000
                        Text("$bigMhz MHz", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = if (bigMhz >= 1950) Success else AccentBlue)
                        Text("PPM on: ${status.ppmEnabledPolicies}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("CPU A55 LITTLE", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Text("${status.cpuFreqLittleKhz / 1000} MHz", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = AccentCyan)
                        Text(if (status.cpuidleDeepDisabled) "WFI 1µs" else "Deep C-state", style = MaterialTheme.typography.labelSmall, color = if (status.cpuidleDeepDisabled) Success else Warning)
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("MALI-G57 GPU", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Text("${status.gpuFreqKhz / 1000} MHz", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = if (status.gpuUnthrottled) Success else Warning)
                        Text("PBM: ${if (status.gpuPbmDisabled) "OFF" else "ON"}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Disable All Throttling",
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Unclamp Coolers (${status.activeCoolingCount}/${status.coolingDeviceCount})",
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

        SectionCard(
            title = "Live Thermal & Daemon Telemetry",
            icon = Icons.Filled.Thermostat,
            subtitle = "Real process & kernel status (no cached assumptions)"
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
                Spacer(Modifier.height(6.dp))
                InfoRow("thermald / sec-thermal / SDHMS", "thermald=${onOff(status.thermaldRunning)} · sec=${onOff(status.secThermalRunning)} · sdhms=${onOff(status.sdhmsRunning)}")
                InfoRow("Modem clmutt / SSPM throttle", "${status.clmuttSummary} · sspm=${if (status.sspmThermalOff) "OFF" else "ON"}")
                InfoRow("syslimiter_force_disable", if (status.syslimiterDisabled) "1 (Disabled)" else "0 (Active)")
                InfoRow("Active cooling clamps", "${status.activeCoolingCount} / ${status.coolingDeviceCount} devices")
                InfoRow("Hotspot / Band", if (status.hotspotActive) "ACTIVE · ${status.hotspotActiveBand} (${status.hotspotChannelWidth})" else "Inactive")
            }
        }

        SectionCard(
            title = "CPU, PPM, GPU & Thermal Shields",
            icon = Icons.Filled.Shield,
            subtitle = "Every toggle maps directly to verified live MT6853 nodes"
        ) {
            ThrottleToggleCard("Cortex-A76 2.00 GHz Cap", if (status.cpuLock2Ghz) "Max cap 2.00 GHz" else "Capped below 2.00 GHz", status.cpuLock2Ghz) {
                run { PerfManager.setCpuBigCoreLock(it) }
            }
            ThrottleToggleCard("PPM System Boost (Policy 9)", if (status.ppmSysBoost) "SYS_BOOST enabled" else "Stock PPM balanced", status.ppmSysBoost) {
                run { PerfManager.setPpmSysBoost(it) }
            }
            ThrottleToggleCard("PPM Thermal / Power / DLPT / Force (2,3,4,5)", if (status.ppmThermalAllDisabled) "All 4 clamp policies disabled" else "Enabled policies: ${status.ppmEnabledPolicies}", status.ppmThermalAllDisabled) {
                run { PerfManager.setPpmAllThermalDisabled(it) }
            }
            ThrottleToggleCard("PPM User & Hard Limits (6,7)", if (status.ppmUserLimitsDisabled) "Policies 6 & 7 disabled" else "User/Hard caps active", status.ppmUserLimitsDisabled) {
                run { PerfManager.setPpmUserLimitsDisabled(it) }
            }
            ThrottleToggleCard("Mali-G57 GPU Limits (incl. PBM 7)", if (status.gpuUnthrottled) "All 8 GPU limiters unclamped" else "Thermal/PBM limits active", status.gpuUnthrottled) {
                run { PerfManager.setGpuThrottlingDisabled(it) }
            }
            ThrottleToggleCard("Schedutil Fast-Ramp (500 µs)", if (status.schedutilBoost) "Instant 500 µs ramp-up" else "Stock 1000 µs ramp-up", status.schedutilBoost) {
                run { PerfManager.setSchedutilBoost(it) }
            }
            ThrottleToggleCard("Disable Deep CPU C-States (Keep WFI 1 µs)", if (status.cpuidleDeepDisabled) "cpuoff/clusteroff/mcusysoff/s2idle OFF (no wakeup jitter)" else "Deep C-states active (150–1900 µs wakeup latency)", status.cpuidleDeepDisabled) {
                run { PerfManager.setDeepCpuidleDisabled(it) }
            }
            ThrottleToggleCard("Samsung/MTK Thermal Daemons (thermald/SDHMS/GOS)", if (status.samsungThermalDisabled) (if (status.sdhmsRunning) "thermald stopped · SDHMS disabled (SIOP=0, sec-HAL kept safe)" else "thermald stopped · SDHMS/GOS disabled · zones off") else "Running: th=${onOff(status.thermaldRunning)} sec=${onOff(status.secThermalRunning)} sdhms=${onOff(status.sdhmsRunning)}", status.samsungThermalDisabled) {
                run { PerfManager.setSamsungThermalDisabled(it) }
            }
            ThrottleToggleCard("Android ThermalHAL Override (status 0)", if (status.thermalServiceOverride) "Overridden to NONE (9 framework listeners unthrottled)" else "Live ThermalHAL active (may throttle under heat)", status.thermalServiceOverride) {
                run { PerfManager.setThermalServiceOverride(it) }
            }
        }

        SectionCard(
            title = "Modem, RF, Wi-Fi & Android Network Shields",
            icon = Icons.Filled.NetworkCheck,
            subtitle = "Eliminates hidden cellular, Wi-Fi, SAR & background network throttling"
        ) {
            ThrottleToggleCard("Modem Thermal Shield (clmutt CA/PA/SCG/TX/NR)", if (status.modemThermalUnclamped) "Unclamped (${status.clmuttSummary})" else "Default modem thermal limits active", status.modemThermalUnclamped) {
                run { PerfManager.setModemThermalUnclamp(it) }
            }
            ThrottleToggleCard("Wi-Fi/WMT PA Thermal Shield (pa1/pa2)", if (status.wmtThermalUnclamped) "WMT PA coolers unclamped" else "Default WMT thermal limits active", status.wmtThermalUnclamped) {
                run { PerfManager.setWmtThermalUnclamp(it) }
            }
            ThrottleToggleCard("Grip / SAR RF Power Backoff Bypass", if (status.gripSarDisabled) "noti_enable=0 · backoff=0 (no proximity TX drop)" else "ACTIVE — sensor reducing RF power when held", status.gripSarDisabled) {
                run { PerfManager.setGripSarDisabled(it) }
            }
            ThrottleToggleCard("5G Power-Saving & Always-On Data", if (status.networkThrottleDisabled) "smart_5g=0 · always_on=${status.mobileDataAlwaysOn}" else "5G power-saving active", status.networkThrottleDisabled) {
                run { PerfManager.setNetworkThrottling(it) }
            }
            ThrottleToggleCard("Pin Network IRQs (Split 80/40/20)", if (status.irqAffinityPinned) "DPMAIF_AP→CPU7 · musb-hdrc→CPU6 · wlan0→CPU5" else "Sprayed across all 8 cores (little+big)", status.irqAffinityPinned) {
                run { PerfManager.setIrqBigCorePin(it) }
            }
            ThrottleToggleCard("Hotspot Power-Save, Coex & Scan Throttle Off", if (status.hotspotThrottleDisabled) "SoftAP PS=0 · coex=0 · scan_throttle=0" else "Stock Hotspot power-save active", status.hotspotThrottleDisabled) {
                run { PerfManager.setHotspotThrottling(it) }
            }
            ThrottleToggleCard("Wi-Fi CAM & Scan Throttle Off", if (status.wifiThrottleDisabled && status.wifiScanThrottleDisabled) "CAM ON · scan_throttle=0" else "Wi-Fi PS or scan throttle active", status.wifiThrottleDisabled && status.wifiScanThrottleDisabled) {
                run { PerfManager.setWifiThrottling(it) }
            }
            ThrottleToggleCard("Doze, App Standby & Adaptive Battery Off", if (status.dozeThrottleDisabled) "Doze OFF · app_standby=0 · phantom killer uncapped" else "Background throttling enabled", status.dozeThrottleDisabled) {
                run { PerfManager.setDozeThrottling(it) }
            }
            ThrottleToggleCard("Android Tether Offload Flag (Optional)", if (status.tetherOffloadEnabled) "tether_offload_disabled=0 (check OffloadHal logs)" else "tether_offload_disabled=1 (software path)", status.tetherOffloadEnabled) {
                run { PerfManager.setTetherOffload(it) }
            }
        }
    }
}

private fun onOff(v: Boolean) = if (v) "ON" else "OFF"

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
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                Spacer(Modifier.height(2.dp))
                Text(description, style = MaterialTheme.typography.bodySmall, color = if (isChecked) Success else TextSecondary)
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
