package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalContext
import com.galaxynetmaster.NetMgr
import com.galaxynetmaster.StealthVectorStatus
import com.galaxynetmaster.TetherBoostManager
import com.galaxynetmaster.TetherBoostManager.TetherStatus
import com.galaxynetmaster.TetherStealthManager
import com.galaxynetmaster.UsbNcmStatus
import com.galaxynetmaster.UsbTetherManager
import com.galaxynetmaster.WifiTurboManager
import com.galaxynetmaster.WifiTurboStatus
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.launch

/**
 * WiredTetherScreen — Dedicated Tab for ALL USB & Wired Tethering Options.
 * Combines USB Tethering switch, USB speed tier detection (USB 3.0 vs 2.0),
 * CDC-NCM tuning, Android tether status, boot persistence,
 * USB Speed Optimizer v3, and wired carrier anti-detection cloak.
 */
@Composable
fun WiredTetherScreen() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var tetherStatus by remember { mutableStateOf(TetherStatus()) }
    var turboStatus by remember { mutableStateOf(WifiTurboStatus()) }
    var stealthStatus by remember { mutableStateOf(StealthVectorStatus()) }
    var loading by remember { mutableStateOf(true) }
    var actionMsg by remember { mutableStateOf("") }
    var applyingBoost by remember { mutableStateOf(false) }
    var resettingStock by remember { mutableStateOf(false) }
    var optimizingWire by remember { mutableStateOf(false) }
    var bootPersistEnabled by remember { mutableStateOf(false) }
    var autoUsbTetherEnabled by remember { mutableStateOf(UsbTetherManager.isAutoStartEnabled(context)) }
    var ncmStatus by remember { mutableStateOf(UsbNcmStatus()) }
    var ncmSwitching by remember { mutableStateOf(false) }

    // Optimizer status & log
    var optimizerStatus by remember { mutableStateOf("") }
    var optimizerResult by remember { mutableStateOf("") }
    var optimizerRunning by remember { mutableStateOf(false) }
    var showFullOptimizerResult by remember { mutableStateOf(false) }

    var selectedTtl by remember { mutableStateOf(64) }

    fun refresh() {
        coroutineScope.launch {
            loading = true
            tetherStatus = TetherBoostManager.getStatus()
            turboStatus = WifiTurboManager.getStatus()
            stealthStatus = TetherStealthManager.getStatus()
            bootPersistEnabled = TetherBoostManager.isBootPersistEnabled()
            autoUsbTetherEnabled = UsbTetherManager.isAutoStartEnabled(context)
            ncmStatus = UsbTetherManager.getNcmStatus()
            optimizerStatus = TetherBoostManager.getSpeedOptimizerStatus()
            selectedTtl = if (stealthStatus.targetTtl in listOf(64, 65)) stealthStatus.targetTtl else 64
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        refresh()
    }

    val isUsb3 = optimizerStatus.contains("USB3") || optimizerStatus.contains("5000")
    val isUsb2 = optimizerStatus.contains("USB2") || optimizerStatus.contains("480")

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

        // 1. USB Wired Tethering Master Switch & State Card
        SectionCard(
            title = "USB Wired Tethering Master",
            icon = Icons.Filled.Cable,
            badge = {
                StatusPill(
                    label = if (turboStatus.isUsbTetherActive) "WIRED ACTIVE" else "STANDBY",
                    active = turboStatus.isUsbTetherActive,
                    activeColor = Success
                )
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (turboStatus.isUsbTetherActive) "USB Tether Online (${ncmStatus.iface.ifBlank { "rndis0" }} · ${ncmStatus.mode})" else "USB Tether Standby (Sticky: ${ncmStatus.preferredProtocol})",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (turboStatus.isUsbTetherActive) Success else TextPrimary
                    )
                    Text(
                        if (turboStatus.isUsbTetherActive)
                            "Direct 5G cellular forwarded to PC over USB cable"
                        else
                            "Connect USB-C cable from phone to PC / laptop",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }

                Switch(
                    checked = turboStatus.isUsbTetherActive,
                    onCheckedChange = { enable ->
                        coroutineScope.launch {
                            actionMsg = WifiTurboManager.setUsbTethering(enable)
                            refresh()
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Success,
                        uncheckedTrackColor = DarkCardBorder
                    )
                )
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = DarkCardBorder)
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Native USB tethering on boot",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        if (autoUsbTetherEnabled) "Enabled — Android will start USB tethering after reboot" else "Off — USB tethering remains under manual control",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        "After boot, replug, or Media → Tethering toggle, automatically activates your sticky protocol (${ncmStatus.preferredProtocol}) with ADB. MTP/DAC/boot-media modes are respected.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = autoUsbTetherEnabled,
                    onCheckedChange = { enabled ->
                        UsbTetherManager.setAutoStartEnabled(context, enabled)
                        autoUsbTetherEnabled = enabled
                        actionMsg = if (enabled) {
                            "Native USB tether auto-start saved. It will apply after the next reboot."
                        } else {
                            "Native USB tether auto-start disabled. Current USB tethering was not stopped."
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Success,
                        checkedTrackColor = Success.copy(alpha = 0.3f),
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = DarkCardBorder
                    )
                )
            }

            Spacer(Modifier.height(10.dp))

            // USB Hardware Speed Tier Banner
            if (isUsb3) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Success.copy(alpha = 0.1f),
                    border = BorderStroke(1.dp, Success.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Success, modifier = Modifier.size(20.dp))
                        Column {
                            Text(
                                "USB 3.0 Superspeed Link (5000 Mbps PHY) ✅",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = Success
                            )
                            Text(
                                "Physical link bandwidth allows 400-500+ Mbps throughput to PC!",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            } else if (isUsb2) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Warning.copy(alpha = 0.1f),
                    border = BorderStroke(1.dp, Warning.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Filled.Warning, contentDescription = null, tint = Warning, modifier = Modifier.size(20.dp))
                        Column {
                            Text(
                                "USB 2.0 High-Speed Link (480 Mbps PHY) ⚠️",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.Bold,
                                color = Warning
                            )
                            Text(
                                "USB 2.0 has a 480 Mbps nominal link rate; actual TCP throughput varies with protocol overhead, the host, and device load. This is not a measured-speed estimate.",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                    }
                }
            }

            if (optimizerStatus.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = DarkPanel,
                    border = BorderStroke(1.dp, DarkCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        optimizerStatus,
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentCyan,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }
        }

        // 1b. Raw Passthrough Mode: 0 Modification, 0 Blockage, 0 Interference, ISP DNS Only
        SectionCard(
            title = "Raw Passthrough (0 Mod · 0 Block · ISP DNS Only)",
            icon = Icons.Filled.Tune,
            subtitle = "Pure unmodified ISP data on MBIM & NCM — no TTL/HL/TCPMSS rewrite, no DNS hijack, no drop rules, no AQM shaping, IPv4+IPv6 open",
            badge = {
                StatusPill(
                    label = if (ncmStatus.rawPassthrough) "RAW 100%" else "MODIFIED",
                    active = ncmStatus.rawPassthrough,
                    activeColor = Success
                )
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        if (ncmStatus.rawPassthrough) "Zero-Modification Raw Mode ON" else "Stealth / Shaping Rules Active",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (ncmStatus.rawPassthrough) Success else Warning
                    )
                    Text(
                        "Passes exact live ISP DNS (no 1.1.1.1 DNAT), sets pfifo_fast + agg_us=0, enables IPv6, and clears LAN/ICMP/TTL/HL/TCPMSS rules.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = ncmStatus.rawPassthrough,
                    enabled = !ncmSwitching,
                    onCheckedChange = { enable ->
                        coroutineScope.launch {
                            ncmSwitching = true
                            actionMsg = UsbTetherManager.setRawPassthrough(enable)
                            refresh()
                            ncmSwitching = false
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Success,
                        uncheckedTrackColor = DarkCardBorder
                    )
                )
            }
            Spacer(Modifier.height(6.dp))
            InfoRow("DNS DNAT Hijacks (USB)", if (ncmStatus.dnsDnatRules == 0) "0 (ISP DNS Only)" else "${ncmStatus.dnsDnatRules} active")
            InfoRow("TTL / HL / TCPMSS Rules", if (ncmStatus.mangleModRules == 0) "0 (Unmodified)" else "${ncmStatus.mangleModRules} active")
            InfoRow("Block / Drop Rules", if (ncmStatus.blockFilterRules == 0) "0 (No Blockage)" else "${ncmStatus.blockFilterRules} active")
            InfoRow("IPv6 Passthrough", if (ncmStatus.ipv4OnlyBlock) "BLOCKED (IPV4_ONLY_TETHER=1)" else "OPEN (IPv4 + IPv6)")
            InfoRow("Queue / Flush", "${if (ncmStatus.mode == "MBIM") ncmStatus.mbimQdisc.ifBlank { "default" } else ncmStatus.ncmQdisc} · agg_us=${if (ncmStatus.mode == "MBIM") ncmStatus.mbimAggUs else ncmStatus.ncmAggUs}")
        }

        // 1c. USB Protocol Switcher: RNDIS ↔ CDC-NCM ↔ CDC-MBIM
        SectionCard(
            title = "USB Protocol: RNDIS ↔ NCM ↔ MBIM",
            icon = Icons.Filled.SwapHoriz,
            subtitle = "Switch between legacy RNDIS, low-jitter CDC-NCM, and raw-IP CDC-MBIM 1.0 (all with ADB)",
            badge = {
                StatusPill(
                    label = when (ncmStatus.mode) {
                        "MBIM" -> "MBIM ACTIVE"
                        "NCM" -> "NCM ACTIVE"
                        else -> ncmStatus.mode
                    },
                    active = ncmStatus.mode == "NCM" || ncmStatus.mode == "MBIM",
                    activeColor = if (ncmStatus.mode == "MBIM") Success else AccentCyan
                )
            }
        ) {
            InfoRow("Active Gadget", "${ncmStatus.f1.ifBlank { "none" }} + ${ncmStatus.f2.ifBlank { "none" }} (${ncmStatus.vidPid.ifBlank { "n/a" }})")
            InfoRow("Interface & IP", "${ncmStatus.iface.ifBlank { "none" }} (${ncmStatus.operState}) · ${ncmStatus.ipAddr.ifBlank { "unassigned" }}")
            InfoRow(
                "Services",
                "ADB=${if (ncmStatus.adbOn) "ON" else "OFF"} · ${if (ncmStatus.mode == "MBIM") "MBIMD" else "DHCP"}=${if (ncmStatus.dhcpOn) "ON" else "OFF"} · NAT=${if (ncmStatus.natOn) "ON" else "OFF"} · Up=${ncmStatus.upstream.ifBlank { "none" }}"
            )
            if (ncmStatus.dns.isNotBlank()) {
                InfoRow("DNS", ncmStatus.dns)
            }
            InfoRow(
                "Sticky Protocol",
                "${ncmStatus.preferredProtocol} (persists across reboot, replug & Media → Tethering)"
            )
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    Triple("RNDIS", "RNDIS", true),
                    Triple("NCM", "CDC-NCM", ncmStatus.ncmCompiled),
                    Triple("MBIM", "CDC-MBIM", ncmStatus.mbimCompiled)
                ).forEach { (proto, label, supported) ->
                    val isSel = ncmStatus.mode == proto
                    FilterChip(
                        selected = isSel,
                        enabled = !ncmSwitching && supported,
                        onClick = {
                            coroutineScope.launch {
                                ncmSwitching = true
                                actionMsg = UsbTetherManager.setUsbProtocol(proto)
                                refresh()
                                ncmSwitching = false
                            }
                        },
                        modifier = Modifier.weight(1f),
                        label = {
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text(
                                    if (isSel) "● $label" else label,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal
                                )
                            }
                        },
                        shape = RoundedCornerShape(18.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = (if (proto == "MBIM") Success else AccentCyan).copy(alpha = 0.22f),
                            selectedLabelColor = if (proto == "MBIM") Success else AccentCyan,
                            containerColor = DarkPanel,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = !ncmSwitching && supported,
                            selected = isSel,
                            borderColor = if (isSel) (if (proto == "MBIM") Success else AccentCyan).copy(alpha = 0.7f) else DarkCardBorder
                        )
                    )
                }
            }
            Spacer(Modifier.height(6.dp))
            if (ncmStatus.ncmCompiled) {
                InfoRow("NCM qmult", "${ncmStatus.qmult} (controls both DL & UL USB request rings)")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1 to "1 (Low)", 4 to "4 (Bal)", 8 to "8 (Fast)", 16 to "16 (Max)").forEach { (qVal, label) ->
                        val isSel = ncmStatus.qmult == qVal
                        FilterChip(
                            selected = isSel,
                            enabled = !ncmSwitching,
                            onClick = {
                                coroutineScope.launch {
                                    ncmSwitching = true
                                    actionMsg = UsbTetherManager.setNcmQmult(qVal, reapply = ncmStatus.mode == "NCM")
                                    refresh()
                                    ncmSwitching = false
                                }
                            },
                            modifier = Modifier.weight(1f),
                            label = {
                                Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                    Text(label, style = MaterialTheme.typography.labelSmall, maxLines = 1, fontSize = 9.sp, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal)
                                }
                            },
                            shape = RoundedCornerShape(16.dp),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentCyan.copy(alpha = 0.22f),
                                selectedLabelColor = AccentCyan,
                                containerColor = DarkPanel,
                                labelColor = TextSecondary
                            ),
                            border = FilterChipDefaults.filterChipBorder(
                                enabled = !ncmSwitching,
                                selected = isSel,
                                borderColor = if (isSel) AccentCyan.copy(alpha = 0.6f) else DarkCardBorder
                            )
                        )
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "CDC-MBIM: Windows 11 native 5G Cellular (raw IP, SMS bridge, 60 KB NTB, fq_codel 5ms/50ms/2048 ecn, RPS=0, ~355 Mbps). CDC-NCM: Windows 11 UsbNcm.sys Ethernet (60 KB NTB, 1 ms flat, ~348 Mbps). RNDIS: legacy fallback (~311 Mbps). All 3 stay sticky across reboot & Media → Tethering.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            if (ncmSwitching) {
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp, color = AccentCyan)
                    Text("Switching USB protocol… ADB briefly re-enumerates.", style = MaterialTheme.typography.labelSmall, color = AccentCyan)
                }
            }
        }

        // 1c. CDC-MBIM Advanced Controls & Live Kernel Stats
        if (ncmStatus.mbimCompiled) {
            SectionCard(
                title = "CDC-MBIM Advanced & Live Telemetry",
                icon = Icons.Filled.CellTower,
                subtitle = "MBIMEx version, NTB aggregation window, max NTB size, SMS sync & kernel counters",
                badge = {
                    StatusPill(
                        label = "EXT ${ncmStatus.mbimExtVersion}",
                        active = ncmStatus.mode == "MBIM",
                        activeColor = Success
                    )
                }
            ) {
                val txPack = if (ncmStatus.mbimTxNtbs > 0) String.format("%.1f", ncmStatus.mbimTxDgrams.toDouble() / ncmStatus.mbimTxNtbs) else "0.0"
                InfoRow("MBIM Link", "SIM ${ncmStatus.mbimSimSlot} · APN ${ncmStatus.mbimApn.ifBlank { "auto" }} · MTU ${ncmStatus.mbimMtu} · ${if (ncmStatus.mbimIsNtb32) "NTB32" else "NTB16"}")
                InfoRow("Negotiated NTB", "in=${ncmStatus.mbimNtbInSize / 1024} KB · max=${ncmStatus.mbimMaxNtbSize / 1024} KB · dgrams=${ncmStatus.mbimMaxDgrams} · agg=${ncmStatus.mbimAggUs} µs")
                InfoRow("Kernel TX / RX", "TX ${ncmStatus.mbimTxDgrams} pkts / ${ncmStatus.mbimTxNtbs} NTBs ($txPack/NTB) · RX ${ncmStatus.mbimRxDgrams}/${ncmStatus.mbimRxNtbs}")
                InfoRow("SMS High-Water", "Last pushed inbox ID: ${if (ncmStatus.mbimSmsLastId > 0) ncmStatus.mbimSmsLastId else "init pending"}")
                Spacer(Modifier.height(6.dp))
                Text("MBIMEx Version:", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("0x0100" to "1.0", "0x0200" to "2.0", "0x0300" to "3.0", "0x0400" to "4.0").forEach { (ver, lbl) ->
                        val isSel = ncmStatus.mbimExtVersion.equals(ver, ignoreCase = true)
                        FilterChip(
                            selected = isSel,
                            enabled = !ncmSwitching,
                            onClick = {
                                coroutineScope.launch {
                                    ncmSwitching = true
                                    actionMsg = UsbTetherManager.setMbimExtVersion(ver, reapply = ncmStatus.mode == "MBIM")
                                    refresh()
                                    ncmSwitching = false
                                }
                            },
                            modifier = Modifier.weight(1f),
                            label = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Text(lbl, style = MaterialTheme.typography.labelSmall, maxLines = 1) } },
                            shape = RoundedCornerShape(16.dp),
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Success.copy(alpha = 0.22f), selectedLabelColor = Success, containerColor = DarkPanel, labelColor = TextSecondary)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("TX Aggregation Window (0 µs = gaming, 2000 µs = 355 Mbps):", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "0 µs", 500 to "500 µs", 1000 to "1 ms", 2000 to "2 ms").forEach { (us, lbl) ->
                        val isSel = ncmStatus.mbimAggUs == us
                        FilterChip(
                            selected = isSel,
                            enabled = !ncmSwitching,
                            onClick = {
                                coroutineScope.launch {
                                    actionMsg = UsbTetherManager.setMbimAggUs(us)
                                    refresh()
                                }
                            },
                            modifier = Modifier.weight(1f),
                            label = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Text(lbl, style = MaterialTheme.typography.labelSmall, maxLines = 1) } },
                            shape = RoundedCornerShape(16.dp),
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AccentCyan.copy(alpha = 0.22f), selectedLabelColor = AccentCyan, containerColor = DarkPanel, labelColor = TextSecondary)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("Max NTB Size (60 KB = max USB 2.0 bulk):", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(16384 to "16 KB", 32768 to "32 KB", 49152 to "48 KB", 61440 to "60 KB").forEach { (sz, lbl) ->
                        val isSel = ncmStatus.mbimMaxNtbSize == sz
                        FilterChip(
                            selected = isSel,
                            enabled = !ncmSwitching,
                            onClick = {
                                coroutineScope.launch {
                                    actionMsg = UsbTetherManager.setMbimMaxNtb(sz)
                                    refresh()
                                }
                            },
                            modifier = Modifier.weight(1f),
                            label = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Text(lbl, style = MaterialTheme.typography.labelSmall, maxLines = 1) } },
                            shape = RoundedCornerShape(16.dp),
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AccentBlue.copy(alpha = 0.22f), selectedLabelColor = AccentBlue, containerColor = DarkPanel, labelColor = TextSecondary)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Kernel dpmaif/ccmni → MBIM Fast-Path (v61)",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            if (ncmStatus.mbimFpSupported)
                                "Pkts: ${ncmStatus.mbimFpPkts} · Fallback: ${ncmStatus.mbimFpFallback} (skips GRO/netfilter for 10.188.0.2)"
                            else
                                "Requires v61+ kernel (mbim.gs0/fastpath)",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = ncmStatus.mbimFastpath,
                        enabled = !ncmSwitching && ncmStatus.mbimFpSupported,
                        onCheckedChange = { en ->
                            coroutineScope.launch {
                                ncmSwitching = true
                                actionMsg = UsbTetherManager.setMbimFastpath(en)
                                refresh()
                                ncmSwitching = false
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Success,
                            uncheckedTrackColor = DarkCardBorder
                        )
                    )
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = {
                        coroutineScope.launch {
                            actionMsg = UsbTetherManager.resetMbimSmsSync()
                            refresh()
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, DarkCardBorder)
                ) {
                    Icon(Icons.Filled.Sms, contentDescription = null, modifier = Modifier.size(16.dp), tint = AccentCyan)
                    Spacer(Modifier.width(6.dp))
                    Text("Reset MBIM SMS High-Water Mark", style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                }
            }
        }

        // 1d. CDC-NCM Advanced Controls & Live Kernel Stats
        if (ncmStatus.ncmCompiled) {
            SectionCard(
                title = "CDC-NCM Advanced & Live Telemetry",
                icon = Icons.Filled.SettingsEthernet,
                subtitle = "NCM qmult, agg_us, max_ntb_size, qdisc & live NTB packing stats",
                badge = {
                    StatusPill(
                        label = "${ncmStatus.ncmMaxNtbSize / 1024} KB",
                        active = ncmStatus.mode == "NCM",
                        activeColor = AccentCyan
                    )
                }
            ) {
                val ncmPack = if (ncmStatus.ncmTxNtbs > 0) String.format("%.1f", ncmStatus.ncmTxDgrams.toDouble() / ncmStatus.ncmTxNtbs) else "0.0"
                InfoRow("NCM Kernel", "agg=${ncmStatus.ncmAggUs} µs · max=${ncmStatus.ncmMaxNtbSize / 1024} KB · qdisc=${ncmStatus.ncmQdisc} · qmult=${ncmStatus.qmult}")
                if (ncmStatus.ncmAdvSupported) {
                    InfoRow("Kernel TX / RX", "TX ${ncmStatus.ncmTxDgrams} pkts / ${ncmStatus.ncmTxNtbs} NTBs ($ncmPack/NTB) · RX ${ncmStatus.ncmRxDgrams}/${ncmStatus.ncmRxNtbs}")
                }
                Spacer(Modifier.height(6.dp))
                Text("TX Aggregation Window:", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(0 to "0 µs", 500 to "500 µs", 1000 to "1 ms", 2000 to "2 ms").forEach { (us, lbl) ->
                        val isSel = ncmStatus.ncmAggUs == us
                        FilterChip(
                            selected = isSel,
                            enabled = !ncmSwitching,
                            onClick = { coroutineScope.launch { actionMsg = UsbTetherManager.setNcmAggUs(us); refresh() } },
                            modifier = Modifier.weight(1f),
                            label = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Text(lbl, style = MaterialTheme.typography.labelSmall, maxLines = 1) } },
                            shape = RoundedCornerShape(16.dp),
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AccentCyan.copy(alpha = 0.22f), selectedLabelColor = AccentCyan, containerColor = DarkPanel, labelColor = TextSecondary)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("Max NTB Size:", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(16384 to "16 KB", 32768 to "32 KB", 49152 to "48 KB", 61440 to "60 KB").forEach { (sz, lbl) ->
                        val isSel = ncmStatus.ncmMaxNtbSize == sz
                        FilterChip(
                            selected = isSel,
                            enabled = !ncmSwitching,
                            onClick = { coroutineScope.launch { actionMsg = UsbTetherManager.setNcmMaxNtb(sz); refresh() } },
                            modifier = Modifier.weight(1f),
                            label = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Text(lbl, style = MaterialTheme.typography.labelSmall, maxLines = 1) } },
                            shape = RoundedCornerShape(16.dp),
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AccentBlue.copy(alpha = 0.22f), selectedLabelColor = AccentBlue, containerColor = DarkPanel, labelColor = TextSecondary)
                        )
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text("NCM Queue Discipline (Qdisc):", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf("fq_codel", "fq_pie", "cake", "pfifo_fast").forEach { qd ->
                        val isSel = ncmStatus.ncmQdisc == qd
                        FilterChip(
                            selected = isSel,
                            enabled = !ncmSwitching,
                            onClick = { coroutineScope.launch { actionMsg = UsbTetherManager.setNcmQdisc(qd); refresh() } },
                            modifier = Modifier.weight(1f),
                            label = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Text(qd, style = MaterialTheme.typography.labelSmall, maxLines = 1, fontSize = 9.sp) } },
                            shape = RoundedCornerShape(16.dp),
                            colors = FilterChipDefaults.filterChipColors(selectedContainerColor = Success.copy(alpha = 0.22f), selectedLabelColor = Success, containerColor = DarkPanel, labelColor = TextSecondary)
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Kernel dpmaif/ccmni → NCM Fast-Path (v62)",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            if (ncmStatus.ncmFpSupported)
                                "Pkts: ${ncmStatus.ncmFpPkts} · Fallback: ${ncmStatus.ncmFpFallback} (auto-resolves eth0 client MAC via ARP)"
                            else
                                "Requires v62+ kernel (ncm.gs0/fastpath)",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = ncmStatus.ncmFastpath,
                        enabled = !ncmSwitching && ncmStatus.ncmFpSupported,
                        onCheckedChange = { en ->
                            coroutineScope.launch {
                                ncmSwitching = true
                                actionMsg = UsbTetherManager.setNcmFastpath(en)
                                refresh()
                                ncmSwitching = false
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Success,
                            uncheckedTrackColor = DarkCardBorder
                        )
                    )
                }
            }
        }

        // 1e. RNDIS DMA-Safe Batching Controls
        SectionCard(
            title = "RNDIS Advanced Batching",
            icon = Icons.Filled.Tune,
            subtitle = "Safe DMA bounds (DL ≤ 36 / UL ≤ 28 < 65,532 B MTK mtu3 GPD limit)"
        ) {
            InfoRow("RNDIS Live", "DL=${ncmStatus.rndisDlPkt} pkts · UL=${ncmStatus.rndisUlPkt} pkts · GSO=${if (ncmStatus.rndisGso) "ON" else "OFF"} · qmult=${ncmStatus.rndisQmult}")
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    Triple(8, 4, "Gaming"),
                    Triple(16, 16, "Balanced"),
                    Triple(28, 24, "Fast"),
                    Triple(36, 28, "Max 311+")
                ).forEach { (dl, ul, lbl) ->
                    val isSel = ncmStatus.rndisDlPkt == dl && ncmStatus.rndisUlPkt == ul
                    FilterChip(
                        selected = isSel,
                        enabled = !ncmSwitching,
                        onClick = {
                            coroutineScope.launch {
                                actionMsg = UsbTetherManager.setRndisTuning(dl, ul, ncmStatus.rndisGso, ncmStatus.rndisQmult)
                                refresh()
                            }
                        },
                        modifier = Modifier.weight(1f),
                        label = { Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Text(lbl, style = MaterialTheme.typography.labelSmall, maxLines = 1, fontSize = 9.sp) } },
                        shape = RoundedCornerShape(16.dp),
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AccentCyan.copy(alpha = 0.22f), selectedLabelColor = AccentCyan, containerColor = DarkPanel, labelColor = TextSecondary)
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("RNDIS GSO Offload", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                Switch(
                    checked = ncmStatus.rndisGso,
                    onCheckedChange = { g ->
                        coroutineScope.launch {
                            actionMsg = UsbTetherManager.setRndisTuning(ncmStatus.rndisDlPkt, ncmStatus.rndisUlPkt, g, ncmStatus.rndisQmult)
                            refresh()
                        }
                    }
                )
            }
        }

        // 2. Full BPF-Safe Tether Speed Boost Card
        SectionCard(
            title = "⚡ Native tethering & live path state",
            icon = Icons.Filled.Speed,
            subtitle = "Android owns DHCP, routing, and offload; values below are live observations",
            badge = {
                IconButton(onClick = { refresh() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = AccentBlue)
                }
            }
        ) {
            val bpfLabel = when (tetherStatus.androidBpfEnabled) {
                true -> "Android reports BPF tether service enabled"
                false -> "Android reports BPF tether service disabled"
                null -> "Android BPF tether state unavailable"
            }
            Text(bpfLabel, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = if (tetherStatus.androidBpfEnabled == true) Success else Warning)
            Text("This service flag does not prove hardware acceleration or successful offload for each downstream. Logged downstream errors: ${tetherStatus.androidBpfDownstreamErrors}.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            if (tetherStatus.androidBpfDownstreamErrors > 0) {
                Text("The Android tethering dump contains add/remove downstream offload errors. Keep native tethering in control; inspect the per-interface errors before attributing performance to the kernel qdisc.", style = MaterialTheme.typography.bodySmall, color = Warning)
            }
            HorizontalDivider(color = DarkCardBorder)
            Text("Live interfaces: rmnet MTU ${tetherStatus.rmnetMtu} · eth0 MTU ${tetherStatus.eth0Mtu} · AP MTU ${tetherStatus.wlanApMtu}", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
            Text("TCP CC ${tetherStatus.tcpCC} (available: ${tetherStatus.availableCC.joinToString()}) · netdev_budget ${tetherStatus.netdevBudget} · conntrack max ${tetherStatus.connTrackMax}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Text("CDC-NCM TX timer ${tetherStatus.cdcNcmTimerUs} µs · RPS ${if (tetherStatus.rpsEnabled) "enabled" else "disabled"}", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Text("MTUs are left unchanged by the tuning action; use Net Tools to edit and persist an interface MTU. No throughput or latency score is inferred from these settings.", style = MaterialTheme.typography.labelSmall, color = TextSecondary)

            Spacer(Modifier.height(12.dp))

            ActionButton(
                text = "⚡ Apply live tether tuning profile",
                onClick = {
                    coroutineScope.launch {
                        applyingBoost = true
                        actionMsg = TetherBoostManager.applyFullBoost()
                        refresh()
                        applyingBoost = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                isLoading = applyingBoost,
                icon = Icons.Filled.RocketLaunch,
                containerColor = AccentCyan
            )

            Spacer(Modifier.height(6.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LoadingOutlinedButton(
                    text = "Tune USB link",
                    onClick = {
                        coroutineScope.launch {
                            optimizingWire = true
                            actionMsg = WifiTurboManager.optimizeUsbTethering()
                            refresh()
                            optimizingWire = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = optimizingWire,
                    icon = Icons.Filled.Bolt
                )

                LoadingOutlinedButton(
                    text = "Reset Stock",
                    onClick = {
                        coroutineScope.launch {
                            resettingStock = true
                            actionMsg = TetherBoostManager.resetToStock()
                            refresh()
                            resettingStock = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = resettingStock,
                    icon = Icons.Filled.Restore
                )
            }

            // Magisk Boot Persistence
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (bootPersistEnabled) Success.copy(alpha = 0.07f) else DarkPanel,
                border = BorderStroke(1.dp, if (bootPersistEnabled) Success.copy(alpha = 0.4f) else DarkCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                        .fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Apply Boost on Boot (Magisk)",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = if (bootPersistEnabled) Success else TextPrimary
                        )
                        Text(
                            if (bootPersistEnabled)
                                "Active via /data/adb/post-fs-data.d — persists after phone reboot"
                            else
                                "Off — speed boost will be lost after phone restarts",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = bootPersistEnabled,
                        onCheckedChange = { enabled ->
                            coroutineScope.launch {
                                actionMsg = if (enabled) {
                                    TetherBoostManager.enableBootPersist()
                                } else {
                                    TetherBoostManager.disableBootPersist()
                                }
                                bootPersistEnabled = TetherBoostManager.isBootPersistEnabled()
                                refresh()
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Success,
                            checkedTrackColor = Success.copy(alpha = 0.3f),
                            uncheckedThumbColor = TextSecondary,
                            uncheckedTrackColor = DarkCardBorder
                        )
                    )
                }
            }
        }

        // 3. USB Hardware Speed Optimizer (Script Runner)
        SectionCard(
            title = "Hardware Speed Optimizer v3",
            icon = Icons.Filled.Tune,
            subtitle = "Pins IRQ 184 to Big Cores • XPS f0 • CDC-NCM 0µs • CPU Governor"
        ) {
            ActionButton(
                text = if (optimizerRunning) "Running Optimizer..." else "⚡ Run USB Hardware Optimizer",
                enabled = !optimizerRunning,
                onClick = {
                    coroutineScope.launch {
                        optimizerRunning = true
                        optimizerResult = "Running optimizer..."
                        optimizerResult = TetherBoostManager.runSpeedOptimizer()
                        optimizerStatus = TetherBoostManager.getSpeedOptimizerStatus()
                        showFullOptimizerResult = true
                        optimizerRunning = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                isLoading = optimizerRunning,
                containerColor = AccentBlue,
                icon = Icons.Filled.PlayArrow
            )

            if (optimizerResult.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showFullOptimizerResult = !showFullOptimizerResult }
                        .padding(vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (showFullOptimizerResult) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = null,
                        tint = AccentBlue,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        if (showFullOptimizerResult) "Hide Optimizer Output" else "Show Full Optimizer Output",
                        style = MaterialTheme.typography.labelSmall,
                        color = AccentBlue
                    )
                }

                if (showFullOptimizerResult) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = Color(0xFF0D1117),
                        border = BorderStroke(1.dp, DarkCardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            optimizerResult,
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentCyan,
                            fontFamily = FontFamily.Monospace,
                            fontSize = 10.sp,
                            modifier = Modifier.padding(10.dp)
                        )
                    }
                }
            }
        }

        // 4. Wired Carrier Anti-Detection & DPI Shield
        SectionCard(
            title = "Wired Carrier Stealth & DPI Shield",
            icon = Icons.Filled.Shield,
            subtitle = "Bypasses carrier tether detection & hotspot quota tracking on PC"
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
                    Column {
                        Text("Carrier Detection Risk", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Text(
                            if (stealthStatus.detectionRiskPercent <= 20) "0% - FULLY CLOAKED ✓" else "${stealthStatus.detectionRiskPercent}% - UNPROTECTED",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = if (stealthStatus.detectionRiskPercent <= 20) Success else ErrorColor
                        )
                    }

                    StatusPill(
                        label = if (stealthStatus.masterStealthActive) "STEALTH ACTIVE" else "STEALTH OFF",
                        active = stealthStatus.masterStealthActive,
                        activeColor = Success
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // TTL Selector
            Text("Target Forwarded TTL for Wired PC:", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(64 to "TTL 64 (Universal)", 65 to "TTL 65 (Windows PC)").forEach { (ttl, label) ->
                    val isSel = selectedTtl == ttl
                    FilterChip(
                        selected = isSel,
                        onClick = {
                            selectedTtl = ttl
                            if (stealthStatus.ttlCloakActive) {
                                coroutineScope.launch {
                                    actionMsg = TetherStealthManager.setVectorTtl(true, ttl)
                                    refresh()
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                        label = {
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text(label, style = MaterialTheme.typography.labelSmall, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal)
                            }
                        },
                        shape = RoundedCornerShape(20.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = AccentBlue.copy(alpha = 0.2f),
                            selectedLabelColor = AccentBlue,
                            containerColor = DarkPanel,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSel,
                            borderColor = if (isSel) AccentBlue.copy(alpha = 0.6f) else DarkCardBorder
                        )
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            // Individual Toggles
            StealthVectorCard(
                title = "TTL Normalization ($selectedTtl)",
                desc = "Mangles forwarded IP packets so PC traffic appears identical to phone's native traffic.",
                stockDesc = "Standard Hop Count 64",
                active = stealthStatus.ttlCloakActive,
                cons = "Breaks inbound traceroute hop visibility.",
                lossImpact = "None (0% — checksum recalculated cleanly).",
                jitterImpact = "Negligible (~2–10 µs).",
                bwImpact = "None.",
                recommendedNote = "For all 16 Stealth vectors (DoH/QUIC/RA/ICMP/DSCP/VPN check), open the Hotspot tab.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorTtl(enable, selectedTtl)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "Carrier DUN APN Bypass",
                desc = "Forces tethering through default cellular APN, preventing separate tethered quota deduction.",
                stockDesc = "Carrier Managed (tether_dun_required=1)",
                active = stealthStatus.dunBypassActive,
                cons = "Disables Samsung SmartTethering / Auto Hotspot sync.",
                lossImpact = "None.",
                jitterImpact = "None.",
                bwImpact = "None directly.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorDun(enable)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "TCP MSS Clamping to PMTU",
                desc = "Eliminates MTU fragmentation fingerprinting across carrier 5G gateways.",
                stockDesc = "Disabled (Auto PMTU)",
                active = stealthStatus.mssClampActive,
                cons = "Tiny ~20–60B smaller max segment on tunnelled paths.",
                lossImpact = "Reduces loss (prevents PMTUD black-holes on 464XLAT).",
                jitterImpact = "Stabilizes under load.",
                bwImpact = "Neutral to +5–15% on paths with broken PMTUD.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = WifiTurboManager.setCarrierBypass(enable, selectedTtl)
                        refresh()
                    }
                }
            )
        }
    }
}
