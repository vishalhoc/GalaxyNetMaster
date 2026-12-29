package com.galaxynetmaster.ui.screens

import android.content.Context
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.galaxynetmaster.*
import com.galaxynetmaster.service.MasterForegroundService
import com.galaxynetmaster.ui.LifecycleAwareEffect
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun DashboardScreen(onBackgroundMonitorToggle: (Boolean) -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    var perf by remember { mutableStateOf(PerfStatus()) }
    var stealth by remember { mutableStateOf(StealthVectorStatus()) }
    var battery by remember { mutableStateOf(BatteryInfo()) }
    var speed by remember { mutableStateOf(NetworkSpeed()) }
    var clients by remember { mutableStateOf<List<HotspotClient>>(emptyList()) }
    var isServiceActive by remember { mutableStateOf(MasterForegroundService.isMonitorEnabled(context)) }
    var actionMsg by remember { mutableStateOf("") }
    var isRefreshing by remember { mutableStateOf(false) }

    suspend fun refreshAll() {
        isRefreshing = true
        perf = PerfManager.getStatus()
        stealth = TetherStealthManager.getStatus()
        battery = BatteryAccManager.getBatteryInfo()
        speed = TrafficStatsManager.updateSpeed()
        clients = WifiMgr.getHotspotClients()
        isServiceActive = MasterForegroundService.isMonitorEnabled(context)
        isRefreshing = false
    }

    LifecycleAwareEffect(Unit) {
        while (true) {
            refreshAll()
            delay(4000)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 1. Live Speedometer Hero Card
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(18.dp),
            colors = CardDefaults.cardColors(containerColor = DarkCard),
            border = BorderStroke(1.dp, DarkCardBorder)
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(
                        Brush.linearGradient(
                            listOf(
                                DarkCard,
                                DarkCardElevated.copy(alpha = 0.9f),
                                DarkCard
                            )
                        )
                    )
                    .padding(16.dp)
            ) {
                Column {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusDot(
                                active = speed.rxSpeedBps > 0 || speed.txSpeedBps > 0,
                                color = if (speed.rxSpeedBps > 0 || speed.txSpeedBps > 0) Success else AccentBlue,
                                size = 8
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                "LIVE 5G WIRE-SPEED TELEMETRY",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = TextSecondary,
                                letterSpacing = 1.sp
                            )
                        }

                        IconButton(
                            onClick = { coroutineScope.launch { refreshAll() } },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = "Refresh",
                                tint = AccentBlue,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Speed Readouts
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceAround
                    ) {
                        // Download
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(Success.copy(alpha = 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Filled.ArrowDownward,
                                        contentDescription = null,
                                        tint = Success,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "DOWNLOAD",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TextSecondary
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                speed.rxFormatted,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = Success,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1
                            )
                            Text(
                                "Total: ${speed.totalRxFormatted}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextTertiary
                            )
                        }

                        // Upload
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Box(
                                    modifier = Modifier
                                        .size(24.dp)
                                        .clip(CircleShape)
                                        .background(AccentBlue.copy(alpha = 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        Icons.Filled.ArrowUpward,
                                        contentDescription = null,
                                        tint = AccentBlue,
                                        modifier = Modifier.size(15.dp)
                                    )
                                }
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "UPLOAD",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TextSecondary
                                )
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                speed.txFormatted,
                                style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.ExtraBold,
                                color = AccentBlue,
                                fontFamily = FontFamily.Monospace,
                                maxLines = 1
                            )
                            Text(
                                "Total: ${speed.totalTxFormatted}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextTertiary
                            )
                        }
                    }

                    Spacer(Modifier.height(14.dp))
                    HorizontalDivider(color = DarkCardBorder.copy(alpha = 0.6f))
                    Spacer(Modifier.height(10.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            color = DarkPanel,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, DarkCardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Language, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    "WAN: ${speed.activeWanIface.ifBlank { "rmnet0" }} (Jio True5G)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                            }
                        }

                        Surface(
                            color = DarkPanel,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, DarkCardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Hub, contentDescription = null, tint = AccentPurple, modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    "LAN: ${speed.activeLanIface.ifBlank { "swlan0" }} (${clients.size} Devices)",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }

        // 2. Master Quick Action Cards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "⚡ MASTER INSTANT CONTROLS",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = TextSecondary,
                letterSpacing = 1.sp
            )
            Text(
                "1-Tap Root Execution",
                style = MaterialTheme.typography.labelSmall,
                color = TextTertiary
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Pill 1: Stealth
            QuickPillCard(
                title = "Carrier Stealth",
                subtitle = if (stealth.masterStealthActive) "0% Detection Risk" else "Off (${stealth.detectionRiskPercent}% Risk)",
                active = stealth.masterStealthActive,
                icon = Icons.Filled.Shield,
                activeColor = Success,
                modifier = Modifier.weight(1f),
                onClick = {
                    coroutineScope.launch {
                        actionMsg = if (stealth.masterStealthActive) {
                            TetherStealthManager.disableAllStealth()
                        } else {
                            TetherStealthManager.applyMasterStealth(64)
                        }
                        refreshAll()
                    }
                }
            )

            // Pill 2: Thermal Boost
            QuickPillCard(
                title = "Performance Mode",
                subtitle = if (perf.thermalDisabled) "Protection policy needs review" else "Kernel-managed thermal limits",
                active = perf.thermalDisabled,
                icon = Icons.Filled.Bolt,
                activeColor = AccentRed,
                modifier = Modifier.weight(1f),
                onClick = {
                    coroutineScope.launch {
                        actionMsg = PerfManager.stopAllThrottling()
                        refreshAll()
                    }
                }
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // Pill 3: Hotspot
            val isApRunning = perf.hotspotActive || clients.isNotEmpty()
            QuickPillCard(
                title = "Mobile Hotspot",
                subtitle = if (isApRunning) "${clients.size} Connected (VHT80)" else "Standby (5 GHz)",
                active = isApRunning,
                icon = Icons.Filled.Whatshot,
                activeColor = Warning,
                modifier = Modifier.weight(1f),
                onClick = {
                    coroutineScope.launch {
                        WifiMgr.setHotspot(!isApRunning)
                        actionMsg = if (isApRunning) "Hotspot Stopping..." else "Hotspot Starting..."
                        delay(1000)
                        refreshAll()
                    }
                }
            )

            // Pill 4: Hardware Charge Bypass
            QuickPillCard(
                title = "Power Bypass",
                subtitle = if (battery.isBypass) "Direct Wall Power ✓" else "${battery.capacity}% (${battery.status})",
                active = battery.isBypass,
                icon = Icons.Filled.Power,
                activeColor = BlueAccent,
                modifier = Modifier.weight(1f),
                onClick = {
                    coroutineScope.launch {
                        actionMsg = BatteryAccManager.setPowerBypass(!battery.isBypass)
                        refreshAll()
                    }
                }
            )
        }

        // 3. Hardware & Thermal Engine Telemetry
        SectionCard(
            title = "MediaTek MT6853 Telemetry",
            icon = Icons.Filled.Thermostat,
            subtitle = "Live SoC thermals, frequencies & cooling unclamp",
            badge = {
                Surface(
                    color = AccentBlue.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.35f))
                ) {
                    Text(
                        "2.0 GHz Big Cores",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = AccentBlue,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        ) {
            ThermalProgressRow("CPU Core Temperature", perf.cpuTemp, 85, "${perf.cpuTemp} °C")
            ThermalProgressRow("SoC AP Temperature", perf.apTemp, 80, "${perf.apTemp} °C")
            ThermalProgressRow("5G PA Radio Temperature", perf.nrPaTemp, 75, "${perf.nrPaTemp} °C")
            ThermalProgressRow("Wi-Fi Chip Temperature", perf.wifiTemp, 75, "${perf.wifiTemp} °C")
            ThermalProgressRow(
                "Battery Pack Temperature",
                battery.tempC.toFloatOrNull()?.toInt() ?: 28,
                55,
                "${battery.tempC} °C (${battery.capacity}%)"
            )

            Spacer(Modifier.height(8.dp))
            HorizontalDivider(color = DarkCardBorder.copy(alpha = 0.5f))
            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("5G Bandwidth", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Text("${perf.nrBandwidthMhz} MHz", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = Success)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("Cooling Devices", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Text("${perf.coolingDeviceCount} Unclamped", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = AccentRed)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("Active Profile", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Text(perf.activeProfile, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                }
            }
        }

        // 4. Background Notification Monitor & QS Tiles Card
        SectionCard(
            title = "Optional Background Monitor",
            icon = Icons.Filled.NotificationsActive,
            subtitle = "Off by default • silent status notification • refreshes every 15 seconds",
            badge = {
                Switch(
                    checked = isServiceActive,
                    onCheckedChange = { enable ->
                        isServiceActive = enable
                        onBackgroundMonitorToggle(enable)
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Success,
                        uncheckedThumbColor = TextSecondary,
                        uncheckedTrackColor = DarkPanel
                    )
                )
            }
        ) {
            Text(
                "Enable only if you want persistent background status. Android requires an ongoing notification while this monitor runs.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    color = DarkPanel,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, DarkCardBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Filled.Shield, contentDescription = null, tint = Success, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Stealth", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                }
                Surface(
                    color = DarkPanel,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, DarkCardBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Filled.Bolt, contentDescription = null, tint = AccentRed, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Boost", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                }
                Surface(
                    color = DarkPanel,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, DarkCardBorder),
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(Icons.Filled.Usb, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("ADB :5555", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    }
                }
            }
        }

        // 5. Connected Devices Quick Table
        SectionCard(
            title = "Connected Downstream Clients",
            icon = Icons.Filled.Devices,
            subtitle = "${clients.size} Active Client${if (clients.size != 1) "s" else ""}",
            badge = {
                if (clients.isNotEmpty()) {
                    StatusPill("Online", active = true, activeColor = Success)
                }
            }
        ) {
            if (clients.isEmpty()) {
                Text(
                    "No tethered clients connected right now. Wi-Fi Hotspot & USB Ethernet ready.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            } else {
                clients.forEach { client ->
                    Surface(
                        color = DarkPanel,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DarkCardBorder),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp)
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
                                    Text(
                                        client.hostname.ifBlank { "Client" },
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary,
                                        maxLines = 1
                                    )
                                    if (client.vendor.isNotBlank()) {
                                        Spacer(Modifier.width(6.dp))
                                        Surface(
                                            color = AccentBlue.copy(alpha = 0.15f),
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                client.vendor,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = AccentBlue,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                    if (client.isVipGaming) {
                                        Spacer(Modifier.width(6.dp))
                                        Surface(
                                            color = Warning.copy(alpha = 0.2f),
                                            shape = RoundedCornerShape(4.dp)
                                        ) {
                                            Text(
                                                "⭐ VIP",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = Warning,
                                                fontWeight = FontWeight.Bold,
                                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    "${client.ip} • ${client.mac} • ${client.iface}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    fontFamily = FontFamily.Monospace,
                                    maxLines = 1
                                )
                            }

                            Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                IconButton(
                                    onClick = {
                                        coroutineScope.launch {
                                            WifiMgr.toggleVipClient(client.ip, client.mac, !client.isVipGaming)
                                            refreshAll()
                                        }
                                    }
                                ) {
                                    Icon(
                                        imageVector = if (client.isVipGaming) Icons.Filled.Star else Icons.Filled.StarBorder,
                                        contentDescription = "VIP Gaming",
                                        tint = if (client.isVipGaming) Warning else TextSecondary
                                    )
                                }

                                if (client.isBlocked) {
                                    OutlinedButton(
                                        onClick = {
                                            coroutineScope.launch {
                                                WifiMgr.unblockClient(client.mac)
                                                refreshAll()
                                            }
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Success)
                                    ) {
                                        Text("Unblock", style = MaterialTheme.typography.labelSmall)
                                    }
                                } else {
                                    OutlinedButton(
                                        onClick = {
                                            coroutineScope.launch {
                                                WifiMgr.blockClient(client.mac)
                                                refreshAll()
                                            }
                                        },
                                        shape = RoundedCornerShape(8.dp),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                                        colors = ButtonDefaults.outlinedButtonColors(contentColor = ErrorColor)
                                    ) {
                                        Text("Block", style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Action Output
        if (actionMsg.isNotBlank()) {
            FeedbackCard(actionMsg)
        }
    }
}

@Composable
fun QuickPillCard(
    title: String,
    subtitle: String,
    active: Boolean,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    activeColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Card(
        modifier = modifier
            .clickable(onClick = onClick)
            .heightIn(min = 96.dp),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (active) activeColor.copy(alpha = 0.12f) else DarkCard
        ),
        border = BorderStroke(
            1.dp,
            if (active) activeColor.copy(alpha = 0.45f) else DarkCardBorder
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(if (active) activeColor.copy(alpha = 0.2f) else DarkPanel),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        icon,
                        contentDescription = null,
                        tint = if (active) activeColor else TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
                StatusDot(active = active, color = if (active) activeColor else TextTertiary, size = 6)
            }

            Spacer(Modifier.height(10.dp))

            Column {
                Text(
                    title,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Bold,
                    color = TextPrimary,
                    maxLines = 1
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = if (active) activeColor else TextSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

@Composable
fun ThermalProgressRow(label: String, value: Int, maxVal: Int, displayStr: String) {
    val progress = (value.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
    val color = when {
        progress > 0.8f -> ErrorColor
        progress > 0.65f -> Warning
        else -> Success
    }

    Column(modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Surface(
                color = color.copy(alpha = 0.12f),
                shape = RoundedCornerShape(4.dp)
            ) {
                Text(
                    displayStr,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = color,
                    fontFamily = FontFamily.Monospace,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
        }
        Spacer(Modifier.height(5.dp))
        LinearProgressIndicator(
            progress = { progress },
            color = color,
            trackColor = DarkPanel,
            modifier = Modifier
                .fillMaxWidth()
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
        )
    }
}
