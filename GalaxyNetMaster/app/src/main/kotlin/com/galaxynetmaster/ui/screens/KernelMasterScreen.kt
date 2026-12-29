package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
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
import com.galaxynetmaster.KernelMasterManager
import com.galaxynetmaster.KernelStatus
import com.galaxynetmaster.ui.LifecycleAwareEffect
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun KernelMasterScreen() {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(KernelStatus()) }
    var swappinessSlider by remember { mutableStateOf(60f) }
    var loading by remember { mutableStateOf(true) }
    var cacheFlushing by remember { mutableStateOf(false) }
    var stockRestoring by remember { mutableStateOf(false) }
    var actionMsg by remember { mutableStateOf("") }

    val reload = {
        scope.launch {
            loading = true
            status = KernelMasterManager.getStatus()
            swappinessSlider = status.swappiness.toFloat()
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    LifecycleAwareEffect(Unit) {
        while (true) {
            delay(8000)
            status = KernelMasterManager.getStatus()
        }
    }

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
                "Restore all CPU frequencies, PPM thermal policies, VM swappiness, I/O schedulers, and RPS packet steering back to factory defaults.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            ActionButton(
                text = "Revert All Kernel Tunables to Factory Stock",
                onClick = {
                    scope.launch {
                        stockRestoring = true
                        actionMsg = KernelMasterManager.restoreAllToStock()
                        reload()
                        stockRestoring = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                isLoading = stockRestoring,
                icon = Icons.Filled.Restore,
                containerColor = DarkPanel
            )
        }

        // Hardware Stability & Restriction Unclamp Card
        SectionCard(title = "🛡️ Hardware Stability & Restriction Unclamp") {
            Text(
                "Removes targeted hardware restrictions: disables RF SAR power backoff & locks 5G SA, standardizes Ethernet MTU to 1500 & expands socket queues (4096 / 1000 budget), and prevents instant watchdog kernel panic reboots.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            ActionButton(
                text = "⚡ Apply Selected Hardware Unclamps",
                onClick = {
                    scope.launch {
                        actionMsg = KernelMasterManager.applyHardwareRestrictionsUnclamp()
                        reload()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                containerColor = AccentPurple,
                icon = Icons.Filled.Bolt
            )
            Spacer(Modifier.height(10.dp))

            // Switch 1: Watchdog & Panic Protection
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Watchdog Crash & Kernel Panic Protection", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text(
                        "Sets kernel.panic=0 and panic_on_oops=0 to log errors and recover instead of instant rebooting under softdog/driver faults • Current: panic=${status.panicTimeout}, oops=${status.panicOnOops}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status.watchdogProtected) Success else Warning
                    )
                }
                Switch(
                    checked = status.watchdogProtected,
                    onCheckedChange = { chk ->
                        scope.launch {
                            actionMsg = KernelMasterManager.setWatchdogPanicProtection(chk)
                            reload()
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Success)
                )
            }

            HorizontalDivider(color = DarkCardBorder, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 4.dp))

            // Switch 2: Ethernet MTU 1500 & Socket Queues
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Ethernet MTU 1500 & Network Socket Queues", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text(
                        "Standardizes eth0 MTU to 1500 bytes (no fragmentation), expands somaxconn to 4096 and netdev_budget to 1000 • Current: MTU=${status.eth0Mtu}B, somaxconn=${status.somaxconn}, budget=${status.netdevBudget}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status.socketQueueBoosted) Success else Warning
                    )
                }
                Switch(
                    checked = status.socketQueueBoosted,
                    onCheckedChange = { chk ->
                        scope.launch {
                            actionMsg = KernelMasterManager.setSocketQueueAndMtuBoost(chk)
                            reload()
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AccentBlue)
                )
            }

            HorizontalDivider(color = DarkCardBorder, thickness = 0.5.dp, modifier = Modifier.padding(vertical = 4.dp))

            // Switch 3: RF SAR Power Backoff & Smart 5G
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Disable RF SAR Backoff & Lock 5G SA", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text(
                        "Disables grip SAR power backoff (0dB loss), clears ril.backoffstate, and prevents 5G downshift to 4G (smart_5g_enabled=0) • Status: ${if (status.rfSarUnlocked) "0dB Full Power (SAR Bypassed)" else "Stock Attenuated (Throttling Active)"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status.rfSarUnlocked) Success else Warning
                    )
                }
                Switch(
                    checked = status.rfSarUnlocked,
                    onCheckedChange = { chk ->
                        scope.launch {
                            actionMsg = KernelMasterManager.setRfSarAndSmart5GLock(chk)
                            reload()
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AccentRed)
                )
            }
        }

        // CPU DVFS & 2.0 GHz Unlock Card
        SectionCard(title = "⚙️ CPU DVFS & 2.0 GHz Big Core Unlock") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Unlock 2.0 GHz Big Cores", style = MaterialTheme.typography.titleSmall, color = TextPrimary)
                    Text(
                        if (status.unlocked2Ghz) "UNLOCKED (2.00 GHz Max) • Full Capability" else "Stock Managed (1.65 GHz Max)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status.unlocked2Ghz) Success else TextSecondary
                    )
                }

                Switch(
                    checked = status.unlocked2Ghz,
                    onCheckedChange = { unlock ->
                        scope.launch {
                            actionMsg = KernelMasterManager.unlock2Ghz(unlock)
                            reload()
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = AccentRed
                    )
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Schedutil Fast 500µs Boost", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text("Ramps CPU frequency rapidly during packet bursts • Stock: 1000 µs", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Switch(
                    checked = status.schedutilInstantBoost,
                    onCheckedChange = { enable ->
                        scope.launch {
                            actionMsg = KernelMasterManager.setSchedutilInstantBoost(enable)
                            reload()
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AccentRed)
                )
            }

            Spacer(Modifier.height(8.dp))
            InfoRow("Cluster 0 (Little Cores)", "${status.cpuFreqLittleKhz / 1000} MHz • ${status.cpuGovLittle}")
            InfoRow("Cluster 6 (Big A76 Cores)", "${status.cpuFreqBigKhz / 1000} MHz • ${status.cpuGovBig}")

            Spacer(Modifier.height(8.dp))
            Text("CPU Governors (Active: ${status.cpuGovBig}):", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("schedutil", "performance", "powersave").forEach { gov ->
                    val isCurrent = status.cpuGovBig.equals(gov, ignoreCase = true)
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                actionMsg = KernelMasterManager.setCpuGovernor(gov)
                                reload()
                            }
                        },
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, if (isCurrent) AccentRed else DarkPanel)
                    ) {
                        Text(gov, style = MaterialTheme.typography.labelSmall, color = if (isCurrent) AccentRed else TextPrimary)
                    }
                }
            }
        }

        // MediaTek GED GPU & PPM Card
        SectionCard(title = "🎮 MediaTek GED GPU & PPM Management") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("MediaTek GED GPU Hardware Boost", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text("Boosts GPU rendering pipeline • Stock: Dynamic driver", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Switch(
                    checked = status.gedGpuBoost,
                    onCheckedChange = { enable ->
                        scope.launch {
                            actionMsg = KernelMasterManager.setGedGpuBoost(enable)
                            reload()
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = Success)
                )
            }

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("PPM System Boost (SYS_BOOST)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text("Policy 9: High-Throughput Kernel Scheduling Mode", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Switch(
                    checked = status.ppmBoost,
                    onCheckedChange = { enable ->
                        scope.launch {
                            actionMsg = KernelMasterManager.setPpmBoost(enable)
                            reload()
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AccentPurple)
                )
            }

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("PPM User & Hard Limits Bypass", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text("Disables Policies 6 & 7 to prevent frequency clamping", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Switch(
                    checked = status.ppmUserLimitsDisabled,
                    onCheckedChange = { disable ->
                        scope.launch {
                            actionMsg = KernelMasterManager.setPpmUserLimits(disable)
                            reload()
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AccentBlue)
                )
            }

            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("PPM Thermal Downclock Bypass", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text("Policy 4: Bypasses hardware thermal downclocking", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Switch(
                    checked = status.ppmThermalBypass,
                    onCheckedChange = { enable ->
                        scope.launch {
                            actionMsg = KernelMasterManager.setPpmThermalBypass(enable)
                            reload()
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AccentRed)
                )
            }
        }

        // Memory & Virtual Memory Card
        SectionCard(title = "🧠 Virtual Memory, Swappiness & ZRAM") {
            Text("Swappiness: ${swappinessSlider.toInt()} (Stock: 160, Optimized: 60)", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
            Slider(
                value = swappinessSlider,
                onValueChange = { swappinessSlider = it },
                onValueChangeFinished = {
                    scope.launch {
                        actionMsg = KernelMasterManager.setSwappiness(swappinessSlider.toInt())
                        reload()
                    }
                },
                valueRange = 0f..200f,
                steps = 19,
                colors = SliderDefaults.colors(thumbColor = AccentRed, activeTrackColor = AccentRed)
            )

            Spacer(Modifier.height(4.dp))
            InfoRow("ZRAM Swap Active", status.zramUsed)
            InfoRow("ZRAM Compression Engine", status.zramAlgorithm.uppercase())
            InfoRow("Dirty Ratio / Background", "${status.dirtyRatio}% / ${status.dirtyBgRatio}% • Async RAM I/O")
            InfoRow("VFS Cache Pressure", "${status.vfsPressure} • Directory Caching")

            Spacer(Modifier.height(8.dp))
            Text("Select ZRAM Compression Engine:", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("zstd", "lz4", "lzo-rle").forEach { algo ->
                    val isCurrent = status.zramAlgorithm.contains(algo, ignoreCase = true)
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                actionMsg = KernelMasterManager.setZramAlgorithm(algo)
                                reload()
                            }
                        },
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, if (isCurrent) Success else DarkPanel)
                    ) {
                        Text(algo.uppercase(), style = MaterialTheme.typography.labelSmall, color = if (isCurrent) Success else TextPrimary)
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            ActionButton(
                text = "Drop Caches & Flush Memory (Free RAM)",
                onClick = {
                    scope.launch {
                        cacheFlushing = true
                        actionMsg = KernelMasterManager.dropCaches()
                        reload()
                        cacheFlushing = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                isLoading = cacheFlushing,
                icon = Icons.Filled.CleaningServices,
                containerColor = Success
            )
        }

        // UFS 2.1 Storage & I/O Scheduler Card
        SectionCard(title = "💾 UFS 2.1 Storage & Read-Ahead") {
            InfoRow("Active I/O Scheduler", "${status.ioScheduler} (All UFS partitions)")
            InfoRow("Read-Ahead Cache", "${status.readAheadKb} KB • Stock: 128 KB")

            Spacer(Modifier.height(8.dp))
            Text("Select I/O Scheduler:", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("deadline", "noop", "cfq").forEach { sched ->
                    val isCurrent = status.ioScheduler.contains(sched, ignoreCase = true)
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                actionMsg = KernelMasterManager.setIoScheduler(sched)
                                reload()
                            }
                        },
                        modifier = Modifier.weight(1f),
                        border = BorderStroke(1.dp, if (isCurrent) AccentBlue else DarkPanel)
                    ) {
                        Text(sched, style = MaterialTheme.typography.labelSmall, color = if (isCurrent) AccentBlue else TextPrimary)
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text("Set Read-Ahead Size (Stock: 128K):", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(128, 512, 1024, 2048).forEach { kb ->
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                actionMsg = KernelMasterManager.setReadAhead(kb)
                                reload()
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("${kb}K", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }

        // Receive Packet Steering (RPS) Card
        SectionCard(title = "⚡ Receive Packet Steering (RPS 8-Core)") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Distribute Network Packets Across All 8 Cores", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                    Text("rmnet0, v4-rmnet0, eth0, swlan0 • Turbo: 8 Cores (ff)", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
                Switch(
                    checked = status.rpsActive,
                    onCheckedChange = { enable ->
                        scope.launch {
                            actionMsg = KernelMasterManager.setRpsAllCores(enable)
                            reload()
                        }
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AccentRed)
                )
            }
        }

        if (actionMsg.isNotBlank()) {
            SectionCard(title = "📝 Action Console") {
                OutputText(actionMsg)
            }
        }
    }
}
