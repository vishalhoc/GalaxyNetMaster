package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.galaxynetmaster.HotspotClient
import com.galaxynetmaster.PerfManager
import com.galaxynetmaster.PacketOptimizerManager
import com.galaxynetmaster.StealthVectorStatus
import com.galaxynetmaster.TetherStealthManager
import com.galaxynetmaster.TrafficStatsManager
import com.galaxynetmaster.WifiMgr
import com.galaxynetmaster.WifiTurboManager
import com.galaxynetmaster.WifiTurboStatus
import com.galaxynetmaster.ui.LifecycleAwareEffect
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun HotspotScreen() {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var stateText by remember { mutableStateOf("") }
    var autoHotspotEnabled by remember { mutableStateOf(WifiMgr.isAutoHotspotEnabled(context)) }
    var ssid by remember { mutableStateOf("Galaxy M32 5G") }
    var password by remember { mutableStateOf("") }
    var selectedBand by remember { mutableStateOf(2) } // 1=2.4GHz, 2=5GHz
    var clients by remember { mutableStateOf<List<HotspotClient>>(emptyList()) }
    var stealthStatus by remember { mutableStateOf(StealthVectorStatus()) }
    var turboStatus by remember { mutableStateOf(WifiTurboStatus()) }
    var perfStatus by remember { mutableStateOf(com.galaxynetmaster.PerfStatus()) }
    var selectedTtl by remember { mutableStateOf(64) }
    var selectedDns by remember { mutableStateOf("1.1.1.1") }
    var actionMsg by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }

    val speed by TrafficStatsManager.speedState.collectAsState()

    fun refresh() {
        loading = true
        coroutineScope.launch {
            stateText = WifiMgr.getHotspotState()
            clients = WifiMgr.getHotspotClients()
            stealthStatus = TetherStealthManager.getStatus()
            turboStatus = WifiTurboManager.getStatus()
            perfStatus = PerfManager.getStatus()
            selectedTtl = if (stealthStatus.targetTtl in listOf(64, 65)) stealthStatus.targetTtl else 64
            selectedDns = if (stealthStatus.currentDnsServer.isNotBlank()) stealthStatus.currentDnsServer else "1.1.1.1"
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        val savedConfig = WifiMgr.readSavedHotspotConfig()
        ssid = savedConfig.ssid
        password = savedConfig.passphrase
        refresh()
    }

    LifecycleAwareEffect(Unit) {
        var clientRefreshTicks = 0
        while (true) {
            TrafficStatsManager.updateSpeed()
            delay(2000)
            clientRefreshTicks += 1
            if (clientRefreshTicks >= 5) {
                clients = WifiMgr.getHotspotClients()
                clientRefreshTicks = 0
            }
        }
    }

    val isHotspotActive = stateText.contains("active", ignoreCase = true) ||
            stateText.contains("enabled", ignoreCase = true) ||
            stateText.contains("started", ignoreCase = true)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Feedback Card for recent user actions
        if (actionMsg.isNotBlank()) {
            FeedbackCard(message = actionMsg)
        }

        // 1. Master Hotspot & Real-time Bandwidth Card
        SectionCard(
            title = "Mobile Hotspot Master",
            icon = Icons.Filled.Whatshot,
            badge = {
                StatusPill(
                    label = if (isHotspotActive) "ACTIVE" else "STANDBY",
                    active = isHotspotActive,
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
                        if (isHotspotActive) "SoftAP Online (swlan0)" else "SoftAP Ready to Start",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (isHotspotActive) Success else TextPrimary
                    )
                    Text(
                        "Tether 5G & Wi-Fi at unthrottled hardware speeds",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!isHotspotActive) {
                        ActionButton(
                            text = "Start AP",
                            onClick = {
                                coroutineScope.launch {
                                    val ok = WifiMgr.setHotspot(true)
                                    actionMsg = if (ok) "✓ Hotspot started (read live state below for actual band/channel)." else "Failed to start SoftAP."
                                    refresh()
                                }
                            },
                            containerColor = Success,
                            icon = Icons.Filled.PlayArrow
                        )
                    } else {
                        ActionButton(
                            text = "Stop AP",
                            onClick = {
                                coroutineScope.launch {
                                    WifiMgr.setHotspot(false)
                                    actionMsg = "SoftAP stopped."
                                    refresh()
                                }
                            },
                            containerColor = ErrorColor,
                            icon = Icons.Filled.Stop
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Auto-Enable Hotspot on Boot Toggle Row
            Surface(
                color = DarkPanel,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, DarkCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "🔥 Auto-Enable Hotspot on Boot",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            "Automatically starts high-speed 5GHz Hotspot upon system boot (like Wired Tether / Ethernet).",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                    }
                    Switch(
                        checked = autoHotspotEnabled,
                        onCheckedChange = { en ->
                            autoHotspotEnabled = en
                            WifiMgr.setAutoHotspotEnabled(context, en)
                            actionMsg = if (en) "✓ Auto-Enable Hotspot on Boot ACTIVATED" else "Auto-Enable Hotspot on Boot Disabled"
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = AccentBlue,
                            uncheckedTrackColor = DarkCardBorder
                        )
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            // Real-Time Speed & Interface Pill
            Surface(
                color = DarkPanel,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, DarkCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Download
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(Success.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.ArrowDownward, contentDescription = null, tint = Success, modifier = Modifier.size(12.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Download", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(speed.rxFormatted, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary, fontFamily = FontFamily.Monospace)
                    }

                    // Upload
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(20.dp)
                                    .clip(CircleShape)
                                    .background(AccentBlue.copy(alpha = 0.15f)),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(Icons.Filled.ArrowUpward, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(12.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Upload", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(speed.txFormatted, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary, fontFamily = FontFamily.Monospace)
                    }

                    // Active Interface
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Router, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(15.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Iface", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(speed.activeLanIface.ifEmpty { "swlan0" }, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = AccentCyan)
                    }
                }
            }

            if (stateText.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                OutputText(stateText)
            }
        }

        // 2. Hotspot & Wi-Fi Anti-Throttling Engine (Max Link Speed 433–866 Mbps)
        SectionCard(
            title = "🚀 Hotspot Anti-Throttling & Link Speed Engine",
            icon = Icons.Filled.Speed,
            subtitle = "Bypasses 40 Mbps limit, un-attenuates RF power, enables 2x2 MIMO & CAM zero-jitter",
            badge = {
                StatusPill(
                    label = if (perfStatus.hotspotThrottleDisabled) "UNTHROTTLED (MAX SPEED)" else "THROTTLED (40M CAP)",
                    active = perfStatus.hotspotThrottleDisabled,
                    activeColor = Success
                )
            }
        ) {
            Surface(
                color = DarkPanel,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (perfStatus.hotspotThrottleDisabled) Success.copy(alpha = 0.5f) else DarkCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "Live Hardware PHY Link Configuration",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.Bold,
                                color = TextPrimary
                            )
                            Text(
                                if (perfStatus.hotspotThrottleDisabled)
                                    "✓ All driver caps removed: VHT80 active, 2x2 MIMO unconstrained, RF power limit 0, thermal comp 0."
                                else
                                    "⚠️ Throttling active: MediaTek driver clamped to 20MHz/SISO (40 Mbps PHY ceiling) to conserve power.",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (perfStatus.hotspotThrottleDisabled) Success else Warning
                            )
                        }
                    }

                    Spacer(Modifier.height(10.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoRowMini(title = "Band", value = perfStatus.hotspotActiveBand, modifier = Modifier.weight(1f))
                        InfoRowMini(title = "Width", value = perfStatus.hotspotChannelWidth, modifier = Modifier.weight(1f))
                        InfoRowMini(title = "MIMO", value = if (perfStatus.wifiNss2x2) "2x2 (2 NSS)" else "1x1 (SISO)", modifier = Modifier.weight(1f))
                    }

                    Spacer(Modifier.height(6.dp))

                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        InfoRowMini(title = "Power Limit", value = if (perfStatus.wifiPowerUnlocked) "0 (Unrestricted)" else "3 (Attenuated)", modifier = Modifier.weight(1f))
                        InfoRowMini(title = "Sleep Mode", value = if (perfStatus.wifiCamActive) "CAM (0ms Jitter)" else "Stock Sleep", modifier = Modifier.weight(1f))
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Main 1-Click Anti-Throttling Button
            ActionButton(
                text = "⚡ Disable All Hotspot & Wi-Fi Throttling (Uncap 433–866 Mbps)",
                onClick = {
                    coroutineScope.launch {
                        PerfManager.setHotspotThrottling(true)
                        PerfManager.setWifiThrottling(true)
                        actionMsg = "✓ Wi-Fi & Hotspot Throttling PERMANENTLY DISABLED! RF Power Limit 0, 2x2 MIMO, 80MHz VHT80 & CAM Zero-Jitter active!"
                        refresh()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                containerColor = Success,
                icon = Icons.Filled.RocketLaunch
            )

            Spacer(Modifier.height(8.dp))

            // Fast Band Switching Buttons
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ActionButton(
                    text = "5 GHz (433–866M)",
                    onClick = {
                        coroutineScope.launch {
                            actionMsg = WifiMgr.switchHotspotBandAndRestart(2)
                            refresh()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    containerColor = AccentBlue,
                    icon = Icons.Filled.Wifi
                )

                ActionButton(
                    text = "2.4 GHz (HT40 300M)",
                    onClick = {
                        coroutineScope.launch {
                            actionMsg = WifiMgr.switchHotspotBandAndRestart(1)
                            refresh()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    containerColor = DarkPanel,
                    icon = Icons.Filled.Wifi
                )
            }

            Spacer(Modifier.height(8.dp))

            LoadingOutlinedButton(
                text = "Restore Stock Battery Saving Mode",
                onClick = {
                    coroutineScope.launch {
                        PerfManager.setHotspotThrottling(false)
                        PerfManager.setWifiThrottling(false)
                        actionMsg = "Restored stock Wi-Fi / SoftAP power saving limits."
                        refresh()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Filled.Restore
            )
        }

        // 3. CARRIER HOTSPOT & TETHERING ANTI-DETECTION SHIELD
        SectionCard(
            title = "Carrier Stealth & DPI Shield",
            icon = Icons.Filled.Shield,
            subtitle = "Bypasses carrier detection of Hotspot, USB & Ethernet tethering"
        ) {
            // Risk Meter Banner + Live Multi-Device Exposure Audit
            Surface(
                color = DarkPanel,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, DarkCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.fillMaxWidth().padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Local Hardening Score (Not Carrier Guarantee)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            Text(
                                "${100 - stealthStatus.detectionRiskPercent}% Hardened" + if (stealthStatus.detectionRiskPercent <= 15) " • MAX CLOAK" else " • ${stealthStatus.detectionRiskPercent}% exposure gaps",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (stealthStatus.detectionRiskPercent <= 15) Success else Warning
                            )
                        }
                        StatusPill(
                            label = if (stealthStatus.masterStealthActive) "STEALTH ON" else "PARTIAL",
                            active = stealthStatus.masterStealthActive,
                            activeColor = Success
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        InfoRowMini(
                            title = "Clients",
                            value = "${stealthStatus.connectedClients} (${stealthStatus.activeWan.ifBlank { "wan?" }})",
                            modifier = Modifier.weight(1f)
                        )
                        InfoRowMini(
                            title = "IPv6 IIDs / MAC",
                            value = if (stealthStatus.ipv4OnlyTetherActive) "Hidden (v4)" else if (stealthStatus.ipv6Nat66Active) "NAT66" else "${stealthStatus.exposedIpv6Clients} (${stealthStatus.eui64Leaks} EUI64)",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        InfoRowMini(
                            title = "tc Guards",
                            value = "${stealthStatus.activeGuardOk}/${stealthStatus.activeGuardTotal} • ${stealthStatus.tcPeditCaught} fixed",
                            modifier = Modifier.weight(1f)
                        )
                        InfoRowMini(
                            title = "Blocks (Probe/DoH/QUIC)",
                            value = "${stealthStatus.probeDrops} / ${stealthStatus.dohDrops} / ${stealthStatus.quicDrops}",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (!stealthStatus.ipv4OnlyTetherActive && !stealthStatus.ipv6Nat66Active && stealthStatus.exposedIpv6Clients > 0) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "⚠ ${stealthStatus.exposedIpv6Clients} client IPv6 address(es) (${stealthStatus.eui64Leaks} with EUI-64 MAC) can be seen by the carrier on a single bearer. Enable #5 IPv4-Only Tether (+ #13 RA Block) or #6 Single-IP IPv6 NAT66 below.",
                            style = MaterialTheme.typography.labelSmall,
                            color = Warning
                        )
                    }
                    if (stealthStatus.ipv4OnlyTetherActive && !stealthStatus.blockHotspotRaActive) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "ℹ IPv4-Only Tether is ON while #13 Hotspot IPv6 RA Block is OFF — Wi-Fi clients may get Jio's /64 prefix and stall briefly waiting for dead IPv6. Enable #13 to eliminate those timeouts.",
                            style = MaterialTheme.typography.labelSmall,
                            color = AccentCyan
                        )
                    }
                    if (stealthStatus.tcpFingerprintSanitized) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "⚠ #10 TCP Timestamps Sanitizer is ON (tcp_timestamps=0). On BBR + 5G SA this hurts RTT accuracy & PAWS at high speeds — turn #10 OFF for full burst speed.",
                            style = MaterialTheme.typography.labelSmall,
                            color = Warning
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Target TTL Selector
            Column(modifier = Modifier.fillMaxWidth()) {
                Text("Target Outbound TTL / Hop Limit (Android Stock: 64):", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(64 to "TTL 64 (Android Match)", 65 to "TTL 65 (Extra Hop)").forEach { (ttl, label) ->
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
            }

            Spacer(Modifier.height(8.dp))

            // DNS Redirection Profile Selector
            Column(modifier = Modifier.fillMaxWidth()) {
                Text("Forced DNS Profile (IPv4 + IPv6 Port 53):", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val dnsProfiles = listOf(
                        "1.1.1.1" to "Cloudflare (1.1.1.1)",
                        "94.140.14.14" to "AdGuard (AdBlock)",
                        "8.8.8.8" to "Google (8.8.8.8)",
                        "9.9.9.9" to "Quad9 (Security)"
                    )
                    dnsProfiles.forEach { (ip, title) ->
                        val isSel = selectedDns == ip
                        FilterChip(
                            selected = isSel,
                            onClick = {
                                selectedDns = ip
                                if (stealthStatus.dnsCloakActive) {
                                    coroutineScope.launch {
                                        actionMsg = TetherStealthManager.setVectorDns(true, ip)
                                        refresh()
                                    }
                                }
                            },
                            label = { Text(title, style = MaterialTheme.typography.labelSmall, fontWeight = if (isSel) FontWeight.Bold else FontWeight.Normal) },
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
            }

            Spacer(Modifier.height(10.dp))

            // Master Presets
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ActionButton(
                    text = "Balanced Stealth",
                    onClick = {
                        coroutineScope.launch {
                            actionMsg = TetherStealthManager.applyMasterStealth(selectedTtl, selectedDns, maxMultiDevice = false)
                            refresh()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    containerColor = AccentBlue,
                    icon = Icons.Filled.Shield
                )
                ActionButton(
                    text = "Max Multi-Device",
                    onClick = {
                        coroutineScope.launch {
                            actionMsg = TetherStealthManager.applyMasterStealth(selectedTtl, selectedDns, maxMultiDevice = true)
                            refresh()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    containerColor = Success,
                    icon = Icons.Filled.Security
                )
            }

            Spacer(Modifier.height(10.dp))

            Text("Individual Anti-Detection Switches (Persisted to stealth.conf):", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
            Spacer(Modifier.height(6.dp))

            StealthVectorCard(
                title = "1. TTL & Hop-Limit Cloak ($selectedTtl) + tc BPF Guard",
                desc = "Forces TTL/HL=$selectedTtl in netfilter, GNM_HL (all IPv6 incl. ICMPv6), and tc clsact egress on every rmnet*/v4-rmnet* so even BPF-offloaded clients behind extenders cannot leak hlim 62/127.",
                stockDesc = "Unclamped (Windows=128, Extender=62)",
                active = stealthStatus.ttlCloakActive && stealthStatus.activeGuardOk > 0,
                cons = "Breaks inbound traceroute hop visibility; slight header-rewrite CPU cost on software path.",
                lossImpact = "None (0% — header checksum recalculated cleanly by tc csum ip).",
                jitterImpact = "Negligible (~2–10 µs per packet in tc clsact egress).",
                bwImpact = "None at 5G SA rates (wire-speed pedit).",
                recommendedNote = "Keep ON. Highest-value local normalization vector.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorTtl(enable, selectedTtl)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "2. TCP MSS Clamping to PMTU",
                desc = "Clamps TCP SYN MSS to path MTU (v4-rmnet4 1372 -> MSS 1332, rmnet4 1400 -> MSS 1340) across CLAT/5G to avoid fragmentation fingerprints.",
                stockDesc = "Android tetherctrl_mangle_FORWARD default (IPv4 only)",
                active = stealthStatus.mssClampActive,
                cons = "Very minor TCP overhead (~20–60 bytes smaller max segment on tunnelled paths).",
                lossImpact = "Reduces loss (prevents black-holed PMTUD drops on 464XLAT/IPv6).",
                jitterImpact = "Improves/stabilizes (avoids fragmentation & reassembly retries).",
                bwImpact = "Neutral to +5–15% on paths with broken PMTUD.",
                recommendedNote = "Keep ON (essential for Jio IPv6 + 464XLAT CLAT).",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = PacketOptimizerManager.setMssClampingEnabled(enable)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "3. DUN APN, Entitlement & SmartTethering Freeze",
                desc = "Routes tethering through the default phone APN and disables Samsung's smart-tethering telemetry daemon.",
                stockDesc = "Carrier Managed (tether_dun_required=1)",
                active = stealthStatus.dunBypassActive,
                cons = "Disables Samsung Auto Hotspot / Family Sharing sync; if a carrier requires a separate DUN APN, it won't be used.",
                lossImpact = "None.",
                jitterImpact = "None (stops background SmartTethering checks).",
                bwImpact = "None directly (avoids separate throttled DUN APN if carrier enforces one).",
                recommendedNote = "Keep ON for standard Jio/Airtel SIMs.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorDun(enable)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "4. DNS Leak Cloak — IPv4 & IPv6 ($selectedDns)",
                desc = "Redirects all client UDP/TCP port 53 queries (IPv4 & IPv6) to $selectedDns. Phone's own IMS/carrier lookups stay untouched.",
                stockDesc = "Carrier DNS / Unredirected",
                active = stealthStatus.dnsCloakActive,
                cons = "Breaks local/ISP-only DNS names and forces clients off carrier CDN-local resolver if ISP uses one.",
                lossImpact = "None (slightly reduces NXDOMAIN hijack retries).",
                jitterImpact = "Usually improves (fast anycast DNS lookup) unless remote resolver adds RTT.",
                bwImpact = "Minor — GeoDNS may occasionally pick a slightly farther CDN edge.",
                recommendedNote = "Keep ON. On Jio, test 1.1.1.1 vs 8.8.8.8 vs ISP DNS for fastest CDN.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorDns(enable, selectedDns)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "5. IPv4-Only Tether (Best for Cameras/IoT/Multi-Device)",
                desc = "Blocks client IPv6 forwarding so ALL devices share 1 phone IPv4/CLAT address—hiding extra IPv6 IIDs & EUI-64 MACs. Phone keeps native IPv6. Auto-sets offload=1.",
                stockDesc = "Dual-stack client IPv6 exposed",
                active = stealthStatus.ipv4OnlyTetherActive,
                cons = "Breaks IPv6-only sites/hosts; forces 464XLAT translation & disables BPF offload (higher CPU/heat); pair with #13 RA Block to prevent client IPv6 stalls.",
                lossImpact = "Neutral (minor drop if app hardcodes IPv6-only without fallback).",
                jitterImpact = "Slight increase (+0.2–0.5 ms from CLAT + CPU forwarding vs BPF offload); pair with #13 to remove Happy Eyeballs stalls.",
                bwImpact = "Slightly lower peak at >250 Mbps when cpu6 throttles (1.65 GHz @ 53°C) due to CLAT + CPU path.",
                recommendedNote = "Use when hiding multi-device IPv6 addresses matters more than max raw speed.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorIpv4OnlyTether(enable)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "6. Single-IP IPv6 NAT66 (Hide Client IPv6 & EUI-64)",
                desc = "Keeps client IPv6 working while masquerading ALL devices behind the phone's single IPv6 address (removes ff:fe MAC leaks). Uses CPU instead of BPF offload; mutually exclusive with #5.",
                stockDesc = "Direct /64 prefix sharing (all IIDs visible)",
                active = stealthStatus.ipv6Nat66Active,
                cons = "Breaks inbound IPv6 P2P/direct hosting & UPnP; disables BPF offload (higher CPU/heat); some enterprise/game NAT checks dislike NAT66.",
                lossImpact = "None for outbound traffic.",
                jitterImpact = "Minor (+0.1–0.3 ms conntrack + CPU path vs BPF offload).",
                bwImpact = "Minor CPU ceiling at very high 5G speeds (>250 Mbps) if thermal-throttled.",
                recommendedNote = "Good alternative to #5 if your apps need working IPv6 without exposing client IIDs.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorIpv6Nat66(enable)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "7. OS / Captive-Portal Probe Blocker (10 Signatures)",
                desc = "Drops plaintext HTTP port 80 probes (msftconnecttest, msftncsi, captive.apple.com, captive.g.aaplimg.com, gstatic, clients3.google.com, detectportal.firefox.com, debian, GNOME, Ubuntu) on IPv4 & IPv6.",
                stockDesc = "Probes Allowed",
                active = stealthStatus.ncsiShieldActive,
                cons = "Windows shows 'No Internet' globe icon; some Microsoft Store/Office/Edge checks or guest Wi-Fi portals may falsely show offline.",
                lossImpact = "None on user traffic (only drops OS probe packets).",
                jitterImpact = "Negligible (bm string match only inspects TCP dst port 80).",
                bwImpact = "None (HTTPS port 443 unaffected).",
                recommendedNote = "Keep ON if you don't mind the Windows globe icon; turn OFF if apps refuse to sync.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorOsProbeShield(enable)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "8. Camera / IoT / LAN Discovery Leak Blocker",
                desc = "Drops NetBIOS/SMB/SSDP/mDNS/LLMNR (ports 137–139, 445, 1900, 5353, 5355) heading toward cellular WAN. Local camera/PC LAN discovery keeps working normally.",
                stockDesc = "No outbound LAN-port guard",
                active = stealthStatus.lanLeakBlockActive,
                cons = "Only breaks rare remote SMB-over-internet (port 445) file shares; local LAN untouched.",
                lossImpact = "None (actually stops useless broadcast/discovery leak spam).",
                jitterImpact = "None / slightly cleaner uplink.",
                bwImpact = "None (saves tiny amount of uplink airtime).",
                recommendedNote = "Keep ON. Zero downside for normal internet & gaming.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorLanLeakBlock(enable)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "9. Block Client DoT (Port 853) Fallback",
                desc = "Rejects client DNS-over-TLS port 853 so phones/IoT with hardcoded Private DNS fall back to redirected DNS (#4).",
                stockDesc = "Port 853 Allowed",
                active = stealthStatus.blockDot853Active,
                cons = "Breaks Android clients set to strict Private DNS hostname mode (no internet until changed to Automatic/Off); removes client-to-resolver DNS encryption.",
                lossImpact = "None once client falls back (brief fail during fallback).",
                jitterImpact = "Slightly faster first DNS on fallback vs dead timeout (uses TCP RST).",
                bwImpact = "None.",
                recommendedNote = "Leave OFF unless a client keeps bypassing #4 via DoT.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorBlockDot853(enable)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "10. TCP Timestamps Sanitizer (Anti-Clock-Skew)",
                desc = "Sets net.ipv4.tcp_timestamps=0 to reduce uptime/clock-skew correlation across devices.",
                stockDesc = "Enabled (tcp_timestamps=1)",
                active = stealthStatus.tcpFingerprintSanitized,
                cons = "Disables RFC 1323 PAWS & accurate RTT sampling — HURTS BBR congestion control & recovery on high-speed 5G SA!",
                lossImpact = "Higher risk of spurious retransmits & slow loss recovery on fast links.",
                jitterImpact = "Worse under load (coarser RTT estimation for BBR/CUBIC).",
                bwImpact = "NEGATIVE — can noticeably reduce sustained single-stream 5G SA throughput.",
                recommendedNote = "Leave OFF when using BBR on Jio 5G SA (keep tcp_timestamps=1).",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorTcpTimestampsSanitized(enable)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "11. Native BPF Tether Offload Disabled",
                desc = "Sets tether_offload_disabled=1 so ALL IPv6 packets traverse netfilter (required by #5 and #6). With #5/#6 OFF, offload=0 uses BPF while tc egress #1 still clamps TTL/HL.",
                stockDesc = "Enabled (tether_offload_disabled=0)",
                active = stealthStatus.bpfOffloadDisabled,
                cons = "Forces every forwarded packet through CPU/iptables instead of BPF fast-path; raises SoC temp & battery drain (cpu6 already thermal-capped at 1.65 GHz @ 53°C).",
                lossImpact = "None at moderate rates; can drop under extreme pps if CPU saturates.",
                jitterImpact = "Slightly higher CPU scheduling jitter under heavy load vs BPF fast-path.",
                bwImpact = "Lower ceiling at >250 Mbps when hot; neutral below ~150 Mbps.",
                recommendedNote = "Auto-ON only when #5 or #6 is active. Toggle hotspot/USB once after changing.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorBpfOffloadDisabled(enable)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "12. Block Client DoH (Known Public DNS :443)",
                desc = "Blocks TCP/UDP port 443 to well-known public DoH resolvers (1.1.1.1, 8.8.8.8, 9.9.9.9, AdGuard, OpenDNS) so browsers cannot silently bypass #4 DNS redirect.",
                stockDesc = "Allowed",
                active = stealthStatus.blockDoh443Active,
                cons = "Breaks browsers/apps using hardcoded DoH without fallback; does NOT catch custom/private DoH servers on unknown IPs; reduces DNS privacy from carrier if ISP sees plain :53.",
                lossImpact = "None on normal web/game traffic.",
                jitterImpact = "Tiny one-time fallback delay on blocked browser DoH connections.",
                bwImpact = "None.",
                recommendedNote = "Use only with #4 when forcing all browser DNS through one profile.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorBlockDoh443(enable)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "13. Block Hotspot/Tether IPv6 RA (Type 134)",
                desc = "Blocks outbound ICMPv6 Router Advertisements (type 134) on swlan+/rndis+/ap+/usb+/eth+ so clients stop receiving Jio's global /64 prefix when #5 IPv4-Only Tether is enabled.",
                stockDesc = "RA Advertised (clients get global IPv6 /64)",
                active = stealthStatus.blockHotspotRaActive,
                cons = "Prevents clients from configuring SLAAC IPv6 addresses. ONLY enable when #5 IPv4-Only Tether is ON (otherwise clients lose IPv6 even if forwarding is allowed).",
                lossImpact = "Eliminates dead-IPv6 dropped connection attempts when #5 is ON.",
                jitterImpact = "Improves web/app startup (removes Happy Eyeballs 250–2000 ms IPv6 timeout stalls).",
                bwImpact = "None (prevents slow fallback pauses).",
                recommendedNote = "Recommended pair whenever #5 IPv4-Only Tether is ON. Reconnect Wi-Fi once.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorBlockHotspotRa(enable)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "14. Block Client QUIC / HTTP3 (UDP 443)",
                desc = "Rejects client UDP port 443 with ICMP port-unreachable so browsers/apps fall back cleanly to TCP TLS 1.3 (HTTP/2).",
                stockDesc = "QUIC / HTTP3 Allowed",
                active = stealthStatus.blockQuicUdp443Active,
                cons = "Disables HTTP/3 0-RTT & connection migration; some apps (YouTube/Chrome/Discord voice gateways) may briefly pause on switch; cannot stop non-443 UDP.",
                lossImpact = "Neutral (TCP retransmits reliably on cellular).",
                jitterImpact = "Slightly higher handshake latency (+1 RTT vs 0-RTT); fewer UDP burst drops on flaky 5G.",
                bwImpact = "Often neutral or slightly more stable on high-RTT cellular; occasionally -5–15% on packet-lossy links vs HTTP/3.",
                recommendedNote = "Optional — leave OFF unless testing whether QUIC causes throttling/drops.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorBlockQuicUdp443(enable)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "15. ICMP Traceroute / Time-Exceeded Leak Shield",
                desc = "Drops outbound forwarded ICMP time-exceeded (type 11) and ICMPv6 type 3 packets toward cellular WAN to prevent hop-count error leaks.",
                stockDesc = "Allowed",
                active = stealthStatus.icmpTracerouteBlockActive,
                cons = "Prevents external probes from getting TTL-expired replies through tethered devices (minimal impact for normal users).",
                lossImpact = "None on normal TCP/UDP traffic.",
                jitterImpact = "None.",
                bwImpact = "None.",
                recommendedNote = "Safe to leave ON for extra hygiene.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorIcmpTracerouteBlock(enable)
                        refresh()
                    }
                }
            )

            StealthVectorCard(
                title = "16. DSCP / TOS Normalizer (Reset WAN Egress to CS0)",
                desc = "Resets forwarded DSCP/TOS bits to 0 (Best Effort / CS0) on cellular WAN egress so PCs, consoles, or VoIP/IoT don't emit non-Android QoS markings.",
                stockDesc = "Original client DSCP preserved",
                active = stealthStatus.dscpNormalizeActive,
                cons = "Strips priority markings (EF/AF41/CS6) from games/voice/video calls (local rndis0/swlan0 CAKE diffserv4 is untouched, only WAN egress is cleared).",
                lossImpact = "None.",
                jitterImpact = "Neutral on carriers that ignore DSCP; slightly worse on networks honoring EF for voice/game.",
                bwImpact = "None.",
                recommendedNote = "Optional — most Indian carriers overwrite DSCP anyway; leave OFF if prioritizing game voice.",
                onToggle = { enable ->
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.setVectorDscpNormalize(enable)
                        refresh()
                    }
                }
            )

            Spacer(Modifier.height(6.dp))

            // Honest DPI / TLS SNI / JA3 / HTTP-UA Reality Check Card
            Surface(
                color = DarkCardElevated,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, if (stealthStatus.vpnTunnelActive) Success.copy(alpha = 0.5f) else AccentBlue.copy(alpha = 0.4f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Encrypted DPI / TLS SNI / JA3 / HTTP User-Agent Check",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        StatusPill(
                            label = if (stealthStatus.vpnTunnelActive) "VPN UP (${stealthStatus.vpnTunnelIfaces})" else "NO VPN",
                            active = stealthStatus.vpnTunnelActive,
                            activeColor = Success
                        )
                    }
                    Text(
                        "iptables/tc CANNOT modify encrypted TLS SNI, JA3/JA4 fingerprints, HTTP User-Agent (Windows Update/Steam/browser), or packet-size/timing patterns. Only a VPN/WireGuard tunnel on the phone hides those from the carrier.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                    Text(
                        "VPN Cons & Impact: Adds VPN server RTT (+10–60 ms jitter), MTU overhead (~60–80 bytes), and caps bandwidth to the VPN server/CPU — only use if you suspect true L7 DPI shaping.",
                        style = MaterialTheme.typography.labelSmall,
                        color = Warning
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            LoadingOutlinedButton(
                text = "Repair All Guards (Re-apply tc egress on all rmnet*)",
                onClick = {
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.repairAllGuards(selectedTtl)
                        refresh()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Filled.Bolt
            )

            Spacer(Modifier.height(6.dp))

            LoadingOutlinedButton(
                text = "Revert Carrier Stealth to Default Factory Stock",
                onClick = {
                    coroutineScope.launch {
                        actionMsg = TetherStealthManager.disableAllStealth()
                        refresh()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Filled.Restore
            )
        }

        // 3. Hotspot Configuration Card
        SectionCard(
            title = "SoftAP Configuration",
            icon = Icons.Filled.Settings,
            subtitle = "Network credentials & radio frequency band"
        ) {
            OutlinedTextField(
                value = ssid,
                onValueChange = { ssid = it },
                label = { Text("Hotspot Network Name (SSID)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentBlue,
                    unfocusedBorderColor = DarkCardBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedContainerColor = DarkInputBg,
                    unfocusedContainerColor = DarkInputBg
                )
            )

            Spacer(Modifier.height(8.dp))

            OutlinedTextField(
                value = password,
                onValueChange = { password = it },
                label = { Text("Hotspot Password (min 8 chars)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(10.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentBlue,
                    unfocusedBorderColor = DarkCardBorder,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary,
                    focusedContainerColor = DarkInputBg,
                    unfocusedContainerColor = DarkInputBg
                )
            )

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = selectedBand == 1,
                    onClick = { selectedBand = 1 },
                    label = { Text("2.4 GHz Band") },
                    shape = RoundedCornerShape(20.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AccentBlue.copy(alpha = 0.2f),
                        selectedLabelColor = AccentBlue,
                        containerColor = DarkPanel,
                        labelColor = TextSecondary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selectedBand == 1,
                        borderColor = if (selectedBand == 1) AccentBlue.copy(alpha = 0.6f) else DarkCardBorder
                    )
                )

                FilterChip(
                    selected = selectedBand == 2,
                    onClick = { selectedBand = 2 },
                    label = { Text("5 GHz Band (High Speed)") },
                    shape = RoundedCornerShape(20.dp),
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = AccentBlue.copy(alpha = 0.2f),
                        selectedLabelColor = AccentBlue,
                        containerColor = DarkPanel,
                        labelColor = TextSecondary
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selectedBand == 2,
                        borderColor = if (selectedBand == 2) AccentBlue.copy(alpha = 0.6f) else DarkCardBorder
                    )
                )
            }

            Spacer(Modifier.height(10.dp))

            ActionButton(
                text = "Apply Hotspot Settings",
                onClick = {
                    coroutineScope.launch {
                        WifiMgr.setHotspotSsid(ssid)
                        WifiMgr.setHotspotPassword(password)
                        WifiMgr.setHotspotBand(selectedBand)
                        actionMsg = "Hotspot configuration applied: SSID '$ssid' on band $selectedBand"
                        refresh()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Filled.Check
            )
        }

        // 6. Connected Clients with Vendor Detection, VIP Star & Block Controls
        SectionCard(
            title = "Connected Clients (${clients.size})",
            icon = Icons.Filled.People,
            badge = {
                Surface(
                    color = DarkPanel,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, DarkCardBorder)
                ) {
                    Text(
                        "${clients.size} ONLINE",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (clients.isNotEmpty()) Success else TextSecondary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        ) {
            if (clients.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 12.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No client devices currently connected.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                }
            } else {
                clients.forEach { client ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        color = DarkPanel,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, if (client.isVipGaming) Warning.copy(alpha = 0.4f) else DarkCardBorder)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(client.hostname, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                                    Spacer(Modifier.width(6.dp))
                                    Surface(
                                        color = DarkCardElevated,
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, DarkCardBorder)
                                    ) {
                                        Text(
                                            client.vendor,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = AccentBlue,
                                            fontWeight = FontWeight.Medium,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    if (client.isVipGaming) {
                                        Spacer(Modifier.width(6.dp))
                                        Surface(
                                            color = Warning.copy(alpha = 0.15f),
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(1.dp, Warning.copy(alpha = 0.4f))
                                        ) {
                                            Text(
                                                "⭐ VIP",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Warning,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    if (client.isBlocked) {
                                        Spacer(Modifier.width(6.dp))
                                        Surface(
                                            color = ErrorColor.copy(alpha = 0.15f),
                                            shape = RoundedCornerShape(6.dp),
                                            border = BorderStroke(1.dp, ErrorColor.copy(alpha = 0.4f))
                                        ) {
                                            Text(
                                                "BLOCKED",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = ErrorColor,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    "${client.ip} • ${client.mac} (${client.iface})",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    fontFamily = FontFamily.Monospace
                                )

                                if (client.ipv6Addresses.isNotEmpty()) {
                                    var showIpv6 by remember { mutableStateOf(false) }
                                    Surface(
                                        onClick = { showIpv6 = !showIpv6 },
                                        color = DarkCardElevated,
                                        shape = RoundedCornerShape(6.dp),
                                        border = BorderStroke(1.dp, DarkCardBorder),
                                        modifier = Modifier.padding(top = 4.dp)
                                    ) {
                                        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)) {
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Icon(
                                                    if (showIpv6) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                                                    contentDescription = null,
                                                    tint = AccentCyan,
                                                    modifier = Modifier.size(14.dp)
                                                )
                                                Spacer(Modifier.width(4.dp))
                                                Text(
                                                    "IPv6: ${client.ipv6Addresses.first().take(22)}... (${client.ipv6Addresses.size} Privacy Addrs)",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = AccentCyan
                                                )
                                            }
                                            if (showIpv6) {
                                                Spacer(Modifier.height(4.dp))
                                                client.ipv6Addresses.forEach { v6 ->
                                                    Text(v6, style = MaterialTheme.typography.bodySmall, color = TextSecondary, fontFamily = FontFamily.Monospace)
                                                }
                                                Text(
                                                    "ℹ RFC 4941 Privacy Extensions: Windows periodically generates temporary IPv6 addresses to prevent online tracking. All point to this same physical PC.",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = Warning,
                                                    modifier = Modifier.padding(top = 2.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        coroutineScope.launch {
                                            WifiMgr.toggleVipClient(client.ip, client.mac, !client.isVipGaming)
                                            actionMsg = if (!client.isVipGaming) "Granted VIP Gaming Priority to ${client.hostname} (${client.ip})" else "Removed VIP Priority from ${client.hostname}"
                                            refresh()
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (client.isVipGaming) Icons.Filled.Star else Icons.Filled.StarBorder,
                                        contentDescription = "VIP Gaming Priority",
                                        tint = if (client.isVipGaming) Warning else TextSecondary
                                    )
                                }

                                ActionButton(
                                    text = if (client.isBlocked) "Unblock" else "Block",
                                    onClick = {
                                        coroutineScope.launch {
                                            if (client.isBlocked) {
                                                WifiMgr.unblockClient(client.mac)
                                                actionMsg = "Unblocked client ${client.mac}"
                                            } else {
                                                WifiMgr.blockClient(client.mac)
                                                actionMsg = "Blocked client ${client.mac}"
                                            }
                                            refresh()
                                        }
                                    },
                                    containerColor = if (client.isBlocked) Success else ErrorColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun InfoRowMini(
    title: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        color = DarkCardElevated,
        shape = RoundedCornerShape(8.dp),
        border = BorderStroke(1.dp, DarkCardBorder)
    ) {
        Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
            Text(title, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            Spacer(Modifier.height(2.dp))
            Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = TextPrimary)
        }
    }
}
