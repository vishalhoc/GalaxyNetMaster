package com.galaxynetmaster.ui.screens

import android.widget.Toast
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.galaxynetmaster.CarrierNvramManager
import com.galaxynetmaster.CarrierNvramStatus
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun CarrierNvramScreen() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var status by remember { mutableStateOf(CarrierNvramStatus()) }
    var actionMsg by remember { mutableStateOf("") }
    var isError by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var actionRunning by remember { mutableStateOf(false) }

    fun refresh() {
        loading = true
        coroutineScope.launch {
            status = CarrierNvramManager.getStatus(context)
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        refresh()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (actionMsg.isNotBlank()) {
            FeedbackCard(message = actionMsg, isError = isError)
        }

        // 1. Master Telemetry & Status Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = DarkCard),
            border = BorderStroke(1.dp, DarkCardBorder)
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "📡 Carrier, NVRAM & Hardware Optimizer",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            "CSC Bypass, 26dBm NVRAM, Google BBR, CPU 2.0GHz & System UX Unlocks",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    IconButton(onClick = { refresh() }) {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = AccentBlue)
                    }
                }

                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = DarkPanel)
                Spacer(Modifier.height(10.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusPill(
                        label = if (status.preferNrSa && status.nr256Qam) "CSC Bypassed" else "Stock CSC",
                        active = status.preferNrSa && status.nr256Qam,
                        modifier = Modifier.weight(1f),
                        activeColor = Success,
                        inactiveColor = TextSecondary
                    )
                    StatusPill(
                        label = if (status.sp80aZeroed) "26dBm Unlocked" else "Stock SAR",
                        active = status.sp80aZeroed,
                        modifier = Modifier.weight(1f),
                        activeColor = Success,
                        inactiveColor = Warning
                    )
                    StatusPill(
                        label = if (status.bbrActive) "BBR Active" else "BIC (Stock)",
                        active = status.bbrActive,
                        modifier = Modifier.weight(1f),
                        activeColor = Success,
                        inactiveColor = TextSecondary
                    )
                    StatusPill(
                        label = if (status.bootPersistenceEnabled) "Boot Active" else "Boot Off",
                        active = status.bootPersistenceEnabled,
                        modifier = Modifier.weight(1f),
                        activeColor = Success,
                        inactiveColor = TextSecondary
                    )
                }

                Spacer(Modifier.height(8.dp))
                InfoRow(label = "Active Operator / RAT", value = "${status.activeOperator} (${status.radioTech})", isMono = true)
                InfoRow(label = "RIL SAR Backoff Bitmask", value = status.currentRilBackoff, isMono = true, valueColor = if (status.rilBackoffZeroed) Success else Warning)
                InfoRow(label = "TCP Congestion Control", value = status.currentTcpCongestion.uppercase(), isMono = true, valueColor = if (status.bbrActive) Success else TextSecondary)
                InfoRow(label = "Cortex-A76 Big Cores Max Clock", value = status.currentCpuMaxFreq, isMono = true, valueColor = if (status.cpu2GhzActive) Success else Warning)
            }
        }

        // 2. Master One-Click Profile Actions
        SectionCard(
            title = "⚡ Master Profile Controls",
            icon = Icons.Filled.Bolt,
            subtitle = "1-Click optimization for post-reflash or reset"
        ) {
            Text(
                "All options below default to factory stock. Use these master controls to instantly apply all tweaks after reflashing stock ROM, or revert back to genuine stock anytime.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(10.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ActionButton(
                    text = "🚀 Apply All (Max 5G & HW)",
                    onClick = {
                        actionRunning = true
                        coroutineScope.launch {
                            actionMsg = CarrierNvramManager.applyAllPerformanceTweaks(context)
                            isError = false
                            actionRunning = false
                            refresh()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = actionRunning,
                    icon = Icons.Filled.RocketLaunch,
                    containerColor = AccentBlue
                )

                ActionButton(
                    text = "🔄 Revert All (Stock)",
                    onClick = {
                        actionRunning = true
                        coroutineScope.launch {
                            actionMsg = CarrierNvramManager.revertAllToStock(context)
                            isError = false
                            actionRunning = false
                            refresh()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = actionRunning,
                    icon = Icons.Filled.Restore,
                    containerColor = DarkPanel,
                    danger = true
                )
            }

            Spacer(Modifier.height(8.dp))
            LoadingOutlinedButton(
                text = "💾 Backup Genuine Stock NVRAM Tables",
                onClick = {
                    actionRunning = true
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.backupStockNvram()
                        isError = false
                        actionRunning = false
                        refresh()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Filled.Save,
                isLoading = actionRunning
            )
        }

        // 3. Section 1: Carrier Policy (CSC Restrictions)
        SectionCard(
            title = "📶 Carrier Policy (CSC Restrictions)",
            icon = Icons.Filled.SignalCellularAlt,
            subtitle = "Bypass Samsung CSC restrictions and network speed caps"
        ) {
            CarrierToggleRow(
                title = "Enforce 5G Standalone (SA) Priority",
                subtitle = "Prevents modem from prematurely dropping to 4G LTE indoors (prefer_nr_sa = 1).",
                stockDefault = "Disabled (Auto NSA / LTE Handover)",
                checked = status.preferNrSa,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setPreferNrSa(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Force 5G NR Mode",
                subtitle = "Forces cellular radio to exclusively lock onto 5G New Radio (force_nr = true).",
                stockDefault = "false (Multi-RAT auto-selection)",
                checked = status.forceNr,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setForceNr(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Unlock 256-QAM Modulation",
                subtitle = "Forces 256-QAM on both Downlink & Uplink for maximum spectral throughput.",
                stockDefault = "64-QAM on uplink, conditional 256-QAM",
                checked = status.nr256Qam,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.set256Qam(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "2CC 5G Carrier Aggregation",
                subtitle = "Enables 2 Component Carrier (2CC) NR-CA aggregation across Sub-6GHz bands.",
                stockDefault = "Carrier controlled component limit",
                checked = status.nrCaEnabled,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setNrCa(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "NR SA Band Priority (n78 > n77 > n28)",
                subtitle = "Locks primary channel to Band n78 (3.5GHz, 100MHz width) before fallback.",
                stockDefault = "Operator default priority table",
                checked = status.nrSaBandPriority,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setNrBandPriority(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Native VoNR (Voice over 5G NR)",
                subtitle = "Enables native 5G voice calling without dropping to 4G LTE VoLTE.",
                stockDefault = "Disabled in CSC (drops to VoLTE)",
                checked = status.vonrEnabled,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setVoNr(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Carrier Tethering DUN & Entitlement Bypass",
                subtitle = "Bypasses carrier hotspot entitlement checks, captive portals, and DUN APN requirements.",
                stockDefault = "Entitlement checks enabled (tether_dun_required = 1)",
                checked = status.tetherDunBypass,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setTetherDunBypass(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Disable Smart RAT & Power Throttling",
                subtitle = "Prevents modem firmware from entering power saving or reducing link speed during idle.",
                stockDefault = "Smart RAT enabled (smart_rat = 1)",
                checked = status.disableSmartRat,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setDisableSmartRat(enabled)
                        refresh()
                    }
                }
            )
        }

        // 4. Section 2: Modem Calibration Hex Tables (NVRAM SAR / RF Power)
        SectionCard(
            title = "📡 Modem Calibration Hex Tables",
            icon = Icons.Filled.CellTower,
            subtitle = "Zero out SAR power attenuation matrices in MediaTek NVRAM"
        ) {
            Surface(
                color = DarkPanel,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Factory NVRAM tables intentionally attenuate RF transmit power by 3–4 dB during USB tethering, hotspot, or body contact. Zeroing out the attenuation payload unlocks full 23 dBm (and 26 dBm HPUE Class 2 on Band n78).",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                    modifier = Modifier.padding(10.dp)
                )
            }
            Spacer(Modifier.height(10.dp))

            CarrierToggleRow(
                title = "Zero Attenuation: SIM 1 Matrix (SP80A999)",
                subtitle = "Zeroes payload (0x40-0xFF) while keeping 64-byte LDI header. Unlocks full 26 dBm HPUE TX power.",
                stockDefault = "~191 bytes of SAR power attenuation",
                activeText = "26 dBm HPUE (Zero Attenuation)",
                checked = status.sp80aZeroed,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setZeroSarSp80a(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Zero Attenuation: SIM 2 Matrix (SP80B999)",
                subtitle = "Zeroes payload (0x40-0xFF) for SIM slot 2. Unlocks full 26 dBm HPUE TX power.",
                stockDefault = "~191 bytes of SAR power attenuation",
                activeText = "26 dBm HPUE (Zero Attenuation)",
                checked = status.sp80bZeroed,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setZeroSarSp80b(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Zero Co-existence SAR (SP81A + SP81B)",
                subtitle = "Prevents transmit backoff when Wi-Fi and Cellular operate concurrently during Hotspot.",
                stockDefault = "~160 bytes of co-existence backoff",
                activeText = "0dB Backoff (Full Concurrent Hotspot Power)",
                checked = status.sp81aZeroed && status.sp81bZeroed,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setZeroSarCoex(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Disable Hardware Grip Sensor SAR Backoff",
                subtitle = "Forces grip_sar_enable to 0 and clears ril.backoffstate bitmask to 0x00000000.",
                stockDefault = "Grip sensor active (backoff enabled)",
                activeText = "0dB Full RF Power (SAR Bypassed)",
                checked = status.gripSarDisabled,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setGripSarDisabled(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Wi-Fi Transmit Power Boost",
                subtitle = "Overrides MediaTek Wi-Fi HAL power limits for extended hotspot range (+3 dBm).",
                stockDefault = "Disabled (0)",
                checked = status.wifiTxPowerBoost,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setWifiTxPowerBoost(enabled)
                        refresh()
                    }
                }
            )
        }

        // 5. Section 3: Live Cellular Runtime & Buffer Tuning
        SectionCard(
            title = "🚀 Live Cellular Runtime & Buffer Tuning",
            icon = Icons.Filled.Speed,
            subtitle = "Kernel network socket buffers, RPS and bufferbloat mitigation"
        ) {
            CarrierToggleRow(
                title = "100MHz 5G Cellular TCP Windows (16MB BDP)",
                subtitle = "Expands tcp_rmem / tcp_wmem to 16MB and socket limits to 64MB for 1Gbps+ 5G throughput.",
                stockDefault = "4MB TCP buffer limits",
                checked = status.tcp100MhzTuned,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setTcp100MhzTuned(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Multi-Core Receive Packet Steering (RPS)",
                subtitle = "Distributes incoming cellular packets across CPU cores (ff mask). Eliminates core thermal throttling.",
                stockDefault = "Single CPU core affinity (0)",
                checked = status.multiCoreRps,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setMultiCoreRps(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "In-Kernel FQ-CoDel Bufferbloat Mitigation",
                subtitle = "Replaces cellular FIFO queue with FQ-CoDel scheduler. Drops loaded latency to 18–25 ms.",
                stockDefault = "FIFO queue (pfifo_fast)",
                checked = status.fqCodelActive,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setFqCodel(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Cellular TTL / Hop Limit 64 Masking",
                subtitle = "Forces outgoing cellular packet TTL and IPv6 hop limit to 64 to prevent carrier hotspot detection.",
                stockDefault = "Default system TTL (64/65)",
                checked = status.ttl64Active,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setTtl64(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Ethernet MTU 1500 & Network Socket Queues",
                subtitle = "Sets eth0 MTU to standard 1500 bytes (no double fragmentation), expands somaxconn to 4096 and netdev_budget to 1000 for line-rate routing.",
                stockDefault = "MTU 1372 (fragmented), somaxconn=128, budget=600",
                activeText = "MTU 1500B, somaxconn=4096, budget=1000",
                checked = status.socketQueueMtuTuned,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setSocketQueueAndMtuBoost(enabled)
                        refresh()
                    }
                }
            )
        }

        // 6. Section 4: Hardware, Kernel & System UX Optimization
        SectionCard(
            title = "⚙️ Hardware, Kernel & System UX Optimization",
            icon = Icons.Filled.Memory,
            subtitle = "CPU clock lock, Google BBR, RAM tuning and Samsung GOS removal"
        ) {
            CarrierToggleRow(
                title = "Google BBR TCP Congestion Control",
                subtitle = "Switches system-wide TCP congestion control from legacy BIC to Google BBR. Accelerates 5G bursts and cuts loaded latency.",
                stockDefault = "Legacy BIC (loss-based)",
                checked = status.bbrActive,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setBbrCongestionControl(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Cortex-A76 Big Cores Uncapped (2.0 GHz)",
                subtitle = "Removes thermal governor throttling cap (1.65 GHz) and pins policy6 performance cores to full 2.0 GHz hardware capability.",
                stockDefault = "Throttled at 1.65 GHz",
                checked = status.cpu2GhzActive,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setCpuBigCoresUncapped(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Neutralize Samsung GOS (Game Optimizing Service)",
                subtitle = "Permanently freezes com.samsung.android.game.gos and gametools. Eliminates artificial GPU & CPU thermal down-clocking.",
                stockDefault = "Enabled (actively throttling)",
                checked = status.gosDisabled,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setGosDisabled(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Disable Android 13 Phantom Process Killer",
                subtitle = "Uncaps max_phantom_processes to 2,147,483,647 so background terminal sessions, compile jobs, and services never get SIGKILL.",
                stockDefault = "Capped at 32 child processes",
                checked = status.phantomKillerDisabled,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setPhantomProcessKillerDisabled(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "RAM & Virtual Memory / ZRAM Tuning",
                subtitle = "Balances RAM with Zstd ZRAM (swappiness = 60) and buffers flash writes asynchronously (dirty_ratio = 20) to eliminate UI frame stutters.",
                stockDefault = "swappiness = 160, dirty_ratio = 0 (I/O stalls)",
                checked = status.vmTuned,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setVmMemoryTuning(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Battery Screen-ON Fast Charging Unlocked",
                subtitle = "Overrides thermal charging daemon to maintain full 15W high-current USB charging even while the screen is powered on.",
                stockDefault = "Throttles charging to ~5W with screen ON",
                checked = status.fastChargeScreenOn,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setFastChargeScreenOn(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Bluetooth Audio Safe Volume Warning Bypassed",
                subtitle = "Permanently disables 60% Bluetooth volume limiter and mandatory pop-up warning dialog (audio_safe_volume_state = 2).",
                stockDefault = "Enabled (mandatory warning dialog)",
                checked = status.audioSafeVolBypassed,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setAudioSafeVolumeBypass(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Camera Shutter Sound Mute Toggle Unlocked",
                subtitle = "Bypasses regional CSC lock and exposes the shutter sound mute toggle directly inside Samsung Camera settings.",
                stockDefault = "Forced ON by regional CSC",
                checked = status.cameraShutterSoundMuted,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setCameraShutterSoundMute(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Disable Samsung Knox Analytics & Telemetry",
                subtitle = "Freezes Knox analytics uploader and cloudmdm services running continuously in the background to conserve RAM and battery.",
                stockDefault = "Enabled (continuous telemetry)",
                checked = status.knoxDisabled,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setKnoxAnalyticsDisabled(enabled)
                        refresh()
                    }
                }
            )

            HorizontalDivider(color = DarkPanel, modifier = Modifier.padding(vertical = 8.dp))

            CarrierToggleRow(
                title = "Prevent Instant Watchdog Reboots (Panic / Oops)",
                subtitle = "Sets kernel.panic=0 and panic_on_oops=0 to log errors and recover safely instead of hard-rebooting under softdog or driver timeouts.",
                stockDefault = "panic = 1, panic_on_oops = 1 (Instant reboot)",
                activeText = "panic=0, panic_on_oops=0 (Protected)",
                checked = status.watchdogProtected,
                onCheckedChange = { enabled ->
                    coroutineScope.launch {
                        actionMsg = CarrierNvramManager.setWatchdogPanicProtection(enabled)
                        refresh()
                    }
                }
            )
        }

        // 7. Section 5: Boot Persistence
        SectionCard(
            title = "💾 Boot Persistence",
            icon = Icons.Filled.Save,
            subtitle = "Automatically re-apply active optimizations on every system boot"
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Magisk / KernelSU Service.d Boot Persistence",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        "Writes active Carrier Policy properties, NVRAM overrides, TCP buffers, and Hardware optimizations into /data/adb/service.d/01_hardware_and_cellular_optimizer.sh to survive reboots.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Spacer(Modifier.height(4.dp))
                    StockBadge(text = "Disabled (Manual Activation)")
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = status.bootPersistenceEnabled,
                    onCheckedChange = { enabled ->
                        coroutineScope.launch {
                            actionMsg = CarrierNvramManager.setBootPersistence(enabled, context)
                            refresh()
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Success
                    )
                )
            }
        }
    }
}

@Composable
private fun CarrierToggleRow(
    title: String,
    subtitle: String,
    stockDefault: String,
    checked: Boolean,
    activeText: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = TextPrimary
            )
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(4.dp))
            if (checked) {
                Surface(
                    color = Success.copy(alpha = 0.12f),
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, Success.copy(alpha = 0.4f))
                ) {
                    Text(
                        text = "Active: ${activeText ?: "Unclamped / Enabled"}",
                        style = MaterialTheme.typography.labelSmall,
                        color = Success,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            } else {
                StockBadge(text = stockDefault)
            }
        }
        Spacer(Modifier.width(10.dp))
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Success
            )
        )
    }
}
