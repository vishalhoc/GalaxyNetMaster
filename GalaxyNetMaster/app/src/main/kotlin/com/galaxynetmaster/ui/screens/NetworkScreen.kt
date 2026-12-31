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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.galaxynetmaster.InterfaceDetail
import com.galaxynetmaster.InterfaceEditRequest
import com.galaxynetmaster.InterfaceRole
import com.galaxynetmaster.NetMgr
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.LifecycleAwareEffect
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun NetworkScreen() {
    val coroutineScope = rememberCoroutineScope()
    var interfaces by remember { mutableStateOf(emptyList<InterfaceDetail>()) }
    var currentDns by remember { mutableStateOf("") }
    var dns1 by remember { mutableStateOf("1.1.1.1") }
    var dns2 by remember { mutableStateOf("1.0.0.1") }
    var pingHost by remember { mutableStateOf("1.1.1.1") }
    var selectedPingIface by remember { mutableStateOf("Default") }
    var pingOutput by remember { mutableStateOf("") }
    var actionMsg by remember { mutableStateOf("") }
    var volteStatus by remember { mutableStateOf(NetMgr.VolteStatus()) }
    var volteSwitching by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var pinging by remember { mutableStateOf(false) }
    var applyingDns by remember { mutableStateOf(false) }
    var scanError by remember { mutableStateOf<String?>(null) }
    var interfaceSearch by remember { mutableStateOf("") }

    fun refresh() {
        coroutineScope.launch {
            loading = true
            val scan = NetMgr.getDetailedInterfaceScan()
            interfaces = scan.interfaces
            scanError = scan.error
            currentDns = NetMgr.getDns()
            volteStatus = NetMgr.getVolteStatus()
            loading = false
        }
    }

    LifecycleAwareEffect(Unit) {
        currentDns = NetMgr.getDns()
        volteStatus = NetMgr.getVolteStatus()
        while (true) {
            val scan = NetMgr.getDetailedInterfaceScan()
            interfaces = scan.interfaces
            scanError = scan.error
            loading = false
            delay(4000)
        }
    }

    val upstreamIfaces = interfaces.filter { it.role == InterfaceRole.UPSTREAM_WAN }
    val downstreamIfaces = interfaces.filter { it.role == InterfaceRole.DOWNSTREAM_LAN }
    val systemIfaces = interfaces.filter { it.role == InterfaceRole.SYSTEM_VIRTUAL }
    val searchTerm = interfaceSearch.trim().lowercase()
    fun matchesSearch(iface: InterfaceDetail): Boolean = searchTerm.isBlank() || listOf(
        iface.name, iface.roleDescription, iface.state, iface.ipv4, iface.ipv6, iface.mac,
        iface.driver, iface.linkType, iface.qdisc, iface.defaultRoutes, iface.routes, iface.alias
    ).any { it.lowercase().contains(searchTerm) }
    val shownUpstream = upstreamIfaces.filter(::matchesSearch)
    val shownDownstream = downstreamIfaces.filter(::matchesSearch)
    val shownSystem = systemIfaces.filter(::matchesSearch)

    val defaultWan = upstreamIfaces.firstOrNull { it.isDefaultGateway }
    val primaryModem = defaultWan ?: upstreamIfaces.firstOrNull { it.name == "rmnet0" }
    val liveWanRx = primaryModem?.liveRxRate ?: "↓ 0 B/s"
    val liveWanTx = primaryModem?.liveTxRate ?: "↑ 0 B/s"
    val totalWanRx = primaryModem?.rxFormatted ?: "0 B"
    val totalWanTx = primaryModem?.txFormatted ?: "0 B"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Hero Header Overview Card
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
                                DarkCardElevated.copy(alpha = 0.95f),
                                DarkCard
                            )
                        )
                    )
                    .padding(14.dp)
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    // Top Bar: Status + Title + Refresh Button
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            StatusDot(
                                active = defaultWan != null,
                                color = if (defaultWan != null) Success else Warning,
                                size = 8
                            )
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    "NET TOOLS & ROUTING ENGINE",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = TextSecondary,
                                    letterSpacing = 1.sp
                                )
                                Text(
                                    "Real-Time Interface Telemetry & Multi-Core RPS",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextTertiary,
                                    fontSize = 10.sp
                                )
                            }
                        }

                        IconButton(
                            onClick = { refresh() },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(
                                Icons.Filled.Refresh,
                                contentDescription = "Refresh",
                                tint = AccentBlue,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }

                    // Live Speedometer Banner
                    Surface(
                        color = DarkPanel.copy(alpha = 0.8f),
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, DarkCardBorder),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Download
                            Column(horizontalAlignment = Alignment.Start) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(Success.copy(alpha = 0.15f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Filled.ArrowDownward,
                                            contentDescription = null,
                                            tint = Success,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        "WAN DOWNLOAD",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = TextSecondary,
                                        fontSize = 10.sp
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    liveWanRx.removePrefix("↓ ").trim(),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = Success,
                                    fontFamily = FontFamily.Monospace
                                )
                                Text(
                                    "Total: $totalWanRx",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextTertiary,
                                    fontSize = 9.sp
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .width(1.dp)
                                    .height(42.dp)
                                    .background(DarkCardBorder)
                            )

                            // Upload
                            Column(horizontalAlignment = Alignment.End) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(
                                        "WAN UPLOAD",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = TextSecondary,
                                        fontSize = 10.sp
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Box(
                                        modifier = Modifier
                                            .size(22.dp)
                                            .clip(CircleShape)
                                            .background(AccentBlue.copy(alpha = 0.15f)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Icon(
                                            Icons.Filled.ArrowUpward,
                                            contentDescription = null,
                                            tint = AccentBlue,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    liveWanTx.removePrefix("↑ ").trim(),
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = AccentBlue,
                                    fontFamily = FontFamily.Monospace
                                )
                                Text(
                                    "Total: $totalWanTx",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextTertiary,
                                    fontSize = 9.sp
                                )
                            }
                        }
                    }

                    // 2x2 Telemetry Grid (Balanced, Clean, No Squishing!)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Card 1: Active Gateway WAN
                        Surface(
                            modifier = Modifier.weight(1f),
                            color = DarkPanel.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (defaultWan != null) Success.copy(alpha = 0.3f) else DarkCardBorder)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Filled.Language,
                                        contentDescription = null,
                                        tint = if (defaultWan != null) Success else Warning,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        "Internet WAN",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = TextSecondary,
                                        fontSize = 10.sp
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    defaultWan?.name ?: "No WAN",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (defaultWan != null) Success else Warning
                                )
                                Text(
                                    if (defaultWan != null) defaultWan.speed else "Disconnected",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = AccentCyan,
                                    fontSize = 10.sp,
                                    maxLines = 1
                                )
                            }
                        }

                        // Card 2: Downstream LAN Gateways
                        Surface(
                            modifier = Modifier.weight(1f),
                            color = DarkPanel.copy(alpha = 0.6f),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (downstreamIfaces.any { it.isUp }) AccentBlue.copy(alpha = 0.3f) else DarkCardBorder)
                        ) {
                            Column(modifier = Modifier.padding(10.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Filled.Hub,
                                        contentDescription = null,
                                        tint = AccentBlue,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(5.dp))
                                    Text(
                                        "LAN Gateways",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = TextSecondary,
                                        fontSize = 10.sp
                                    )
                                }
                                Spacer(Modifier.height(4.dp))
                                Text(
                                    "${downstreamIfaces.count { it.isUp }} Active",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = AccentBlue
                                )
                                Text(
                                    downstreamIfaces.filter { it.isUp }.joinToString(", ") { it.name }.ifBlank { "Standby" },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    fontSize = 10.sp,
                                    maxLines = 1
                                )
                            }
                        }
                    }

                    // Bottom Quick Pills Row
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        // Interfaces Status Pill
                        Surface(
                            modifier = Modifier.weight(1f),
                            color = DarkCard,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, DarkCardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = Success, modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "${interfaces.count { it.isUp }} / ${interfaces.size} Link Up",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                            }
                        }

                        Surface(
                            modifier = Modifier.weight(1f),
                            color = DarkCard,
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, DarkCardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.AltRoute, contentDescription = null, tint = AccentPurple, modifier = Modifier.size(13.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    "Google BBR + RPS ff",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    color = TextPrimary
                                )
                            }
                        }
                    }
                }
            }
        }

        // Dual-SIM VoLTE / IMS (separate SIM 1 & SIM 2 rmnet) Control Card
        SectionCard(
            title = "Dual-SIM VoLTE / IMS",
            icon = Icons.Filled.PhoneInTalk,
            subtitle = "Toggle SIM 1 and SIM 2 IMS/VoLTE rmnet independently (detected live)",
            badge = {
                val activeCount = volteStatus.slots.count { it.enabled }
                StatusPill(
                    label = if (volteStatus.slots.isNotEmpty()) "$activeCount/${volteStatus.slots.size} ON"
                            else if (volteStatus.enabled) "VOLTE ON" else "VOLTE OFF",
                    active = activeCount > 0 || volteStatus.enabled,
                    activeColor = Success
                )
            }
        ) {
            val slotList = volteStatus.slots.ifEmpty {
                listOf(
                    NetMgr.VolteSlotStatus(
                        slotIndex = 0,
                        carrierName = "SIM 1",
                        dataIface = "rmnet0",
                        imsIface = "rmnet1",
                        imsUp = volteStatus.rmnet1Up,
                        imsIp6 = volteStatus.rmnet1Ip6,
                        enabled = volteStatus.enabled,
                        voicecallType = volteStatus.voicecallType
                    ),
                    NetMgr.VolteSlotStatus(
                        slotIndex = 1,
                        carrierName = "SIM 2",
                        dataIface = "rmnet4",
                        imsIface = "rmnet5",
                        imsUp = false,
                        enabled = true
                    )
                )
            }
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                slotList.forEachIndexed { idx, slot ->
                    if (idx > 0) {
                        HorizontalDivider(color = DarkCardBorder)
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    "SIM ${slot.slotIndex + 1} · ${slot.carrierName}",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = if (slot.enabled) Success else Warning
                                )
                                if (slot.isDefaultData) {
                                    StatusPill(label = "DATA SIM", active = true, activeColor = AccentBlue)
                                }
                            }
                            Text(
                                "IMS ${slot.imsIface}: ${if (slot.imsUp) "UP" else "DOWN"} · Data ${slot.dataIface}" +
                                    if (slot.imsIp6.isNotBlank()) " · ${slot.imsIp6}" else "",
                                style = MaterialTheme.typography.labelSmall,
                                fontFamily = FontFamily.Monospace,
                                color = TextSecondary
                            )
                            Text(
                                "voicecall_type${if (slot.slotIndex == 1) "2" else ""}=${slot.voicecallType} · cmd phone ims ${if (slot.enabled) "enable" else "disable"} -s ${slot.slotIndex}",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextTertiary
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Switch(
                            checked = slot.enabled,
                            enabled = !volteSwitching,
                            onCheckedChange = { enable ->
                                coroutineScope.launch {
                                    volteSwitching = true
                                    actionMsg = NetMgr.setVolteSlotEnabled(slot.slotIndex, enable)
                                    delay(1000)
                                    volteStatus = NetMgr.getVolteStatus()
                                    val scan = NetMgr.getDetailedInterfaceScan()
                                    interfaces = scan.interfaces
                                    volteSwitching = false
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
        }

        if (actionMsg.isNotBlank()) {
            FeedbackCard(message = actionMsg)
        }

        if (loading && interfaces.isEmpty()) {
            LoadingBox()
        }
        scanError?.let { Text("Interface scan failed: $it", color = ErrorColor, style = MaterialTheme.typography.bodySmall) }
        OutlinedTextField(
            value = interfaceSearch,
            onValueChange = { interfaceSearch = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, tint = AccentCyan) },
            trailingIcon = if (interfaceSearch.isNotBlank()) ({ IconButton(onClick = { interfaceSearch = "" }) { Icon(Icons.Filled.Close, contentDescription = "Clear interface search") } }) else null,
            label = { Text("Find an interface") },
            placeholder = { Text("Name, IP, route, MAC, state…") }
        )

        // Section 1: UPSTREAM WAN INTERFACES
        SectionCard(
            title = "🌐 Upstream WAN Interfaces (${shownUpstream.size}${if (searchTerm.isNotBlank()) "/${upstreamIfaces.size}" else ""})",
            icon = Icons.Filled.SignalCellularAlt,
            subtitle = "Interfaces with a route-selected or likely upstream path; route lookup is not an internet reachability test"
        ) {
            if (shownUpstream.isEmpty()) {
                Text(if (searchTerm.isBlank()) "No upstream route or likely upstream interface detected." else "No upstream matches for ‘$interfaceSearch’.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                shownUpstream.forEach { iface ->
                    InterfaceCard(iface) { applyInterfaceEdit(iface, it, coroutineScope, { actionMsg = it }, { refresh() }) }
                }
            }
        }

        // Section 2: DOWNSTREAM LAN INTERFACES
        SectionCard(
            title = "🔌 Downstream LAN Interfaces (${shownDownstream.size}${if (searchTerm.isNotBlank()) "/${downstreamIfaces.size}" else ""})",
            icon = Icons.Filled.SettingsEthernet,
            subtitle = "Likely tether/LAN interfaces; role is inferred from interface names and may need verification"
        ) {
            if (shownDownstream.isEmpty()) {
                Text(if (searchTerm.isBlank()) "No likely downstream LAN or tether interfaces detected." else "No downstream matches for ‘$interfaceSearch’.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                shownDownstream.forEach { iface ->
                    InterfaceCard(iface) { applyInterfaceEdit(iface, it, coroutineScope, { actionMsg = it }, { refresh() }) }
                }
            }
        }

        // Section 3: SYSTEM & VIRTUAL INTERFACES
        SectionCard(
            title = "💻 System & Virtual Interfaces (${shownSystem.size}${if (searchTerm.isNotBlank()) "/${systemIfaces.size}" else ""})",
            icon = Icons.Filled.DeviceHub,
            subtitle = "Kernel loopback and internal network virtual pipes"
        ) {
            shownSystem.forEach { iface ->
                InterfaceCard(iface) { applyInterfaceEdit(iface, it, coroutineScope, { actionMsg = it }, { refresh() }) }
            }
            if (shownSystem.isEmpty()) Text(if (searchTerm.isBlank()) "No system interfaces returned." else "No system-interface matches for ‘$interfaceSearch’." , style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        }

        // Section 4: DNS RESOLVER CONFIGURATION
        SectionCard(
            title = "🛡️ DNS Resolver Configuration",
            icon = Icons.Filled.Dns,
            subtitle = "Active system resolver & 1-click high-speed privacy DNS injection"
        ) {
            Surface(
                color = DarkPanel,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, DarkCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text("Live System Resolver:", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Spacer(Modifier.height(4.dp))
                    Text(currentDns, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = TextPrimary, fontFamily = FontFamily.Monospace)
                }
            }

            Spacer(Modifier.height(8.dp))

            // DNS Presets
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    Triple("1.1.1.1", "1.0.0.1", "Cloudflare"),
                    Triple("8.8.8.8", "8.8.4.4", "Google"),
                    Triple("94.140.14.14", "94.140.15.15", "AdGuard"),
                    Triple("9.9.9.9", "149.112.112.112", "Quad9")
                ).forEach { (p1, p2, label) ->
                    val isSel = dns1 == p1
                    FilterChip(
                        selected = isSel,
                        onClick = {
                            dns1 = p1
                            dns2 = p2
                        },
                        label = { Text(label, style = MaterialTheme.typography.labelSmall) },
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

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = dns1,
                    onValueChange = { dns1 = it },
                    label = { Text("Primary DNS") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentBlue,
                        unfocusedBorderColor = DarkCardBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedContainerColor = DarkInputBg,
                        unfocusedContainerColor = DarkInputBg
                    )
                )

                OutlinedTextField(
                    value = dns2,
                    onValueChange = { dns2 = it },
                    label = { Text("Secondary DNS") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentBlue,
                        unfocusedBorderColor = DarkCardBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedContainerColor = DarkInputBg,
                        unfocusedContainerColor = DarkInputBg
                    )
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Apply DNS",
                    onClick = {
                        coroutineScope.launch {
                            applyingDns = true
                            actionMsg = NetMgr.setDns(dns1, dns2)
                            refresh()
                            applyingDns = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = applyingDns,
                    icon = Icons.Filled.Check,
                    containerColor = AccentBlue
                )

                LoadingOutlinedButton(
                    text = "Reset to Stock",
                    onClick = {
                        coroutineScope.launch {
                            applyingDns = true
                            actionMsg = NetMgr.resetDnsToStock()
                            refresh()
                            applyingDns = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = applyingDns,
                    icon = Icons.Filled.Restore
                )
            }
        }

        // Section 5: ICMP PING & ROUTING DIAGNOSTICS
        SectionCard(
            title = "⚡ ICMP Diagnostics & Route Verification",
            icon = Icons.Filled.NetworkCheck,
            subtitle = "Test end-to-end packet latency across specific upstream/downstream interfaces"
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = pingHost,
                    onValueChange = { pingHost = it },
                    label = { Text("Target Host / IP") },
                    modifier = Modifier.weight(2f),
                    singleLine = true,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentBlue,
                        unfocusedBorderColor = DarkCardBorder,
                        focusedTextColor = TextPrimary,
                        unfocusedTextColor = TextPrimary,
                        focusedContainerColor = DarkInputBg,
                        unfocusedContainerColor = DarkInputBg
                    )
                )

                ActionButton(
                    text = "Ping",
                    onClick = {
                        coroutineScope.launch {
                            pinging = true
                            val ifaceArg = if (selectedPingIface == "Default") null else selectedPingIface
                            pingOutput = NetMgr.ping(pingHost, iface = ifaceArg)
                            pinging = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = pinging,
                    icon = Icons.Filled.PlayArrow,
                    containerColor = AccentCyan
                )
            }

            Spacer(Modifier.height(8.dp))

            // Interface filter chips for ping binding
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                val pingOptions = listOf("Default") + interfaces.filter { it.isUp }.map { it.name }
                pingOptions.forEach { ifName ->
                    val isSel = selectedPingIface == ifName
                    FilterChip(
                        selected = isSel,
                        onClick = { selectedPingIface = ifName },
                        label = { Text(if (ifName == "Default") "Auto Gateway" else ifName, style = MaterialTheme.typography.labelSmall) },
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

            if (pingOutput.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                OutputText(pingOutput)
            }
        }
    }
}

@Composable
private fun InterfaceCard(iface: InterfaceDetail, onApply: (InterfaceEditRequest) -> Unit) {
    var cardExpanded by remember(iface.name) { mutableStateOf(false) }
    var showDetails by remember(iface.name) { mutableStateOf(false) }
    var showEditor by remember(iface.name) { mutableStateOf(false) }
    var helpTopic by remember(iface.name) { mutableStateOf<Pair<String, String>?>(null) }
    val rxQueueSummary = iface.rxQueues.takeIf { it.isNotEmpty() }?.joinToString("; ") { queue ->
        "${queue.name} · RPS ${queue.rpsCpus ?: "not exposed"} · RFS ${queue.rpsFlowCount?.toString() ?: "not exposed"}"
    } ?: "Not exposed by this interface"
    val borderColor = when {
        iface.isDefaultGateway -> Success.copy(alpha = 0.7f)
        iface.isUp -> AccentBlue.copy(alpha = 0.4f)
        else -> DarkCardBorder
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        color = DarkPanel,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, borderColor)
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Top Bar: Interface Name, Role Tag & State
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        iface.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Spacer(Modifier.width(8.dp))
                    Surface(
                        color = if (iface.isUp) Success.copy(alpha = 0.15f) else ErrorColor.copy(alpha = 0.15f),
                        shape = RoundedCornerShape(4.dp),
                        border = BorderStroke(1.dp, if (iface.isUp) Success.copy(alpha = 0.4f) else ErrorColor.copy(alpha = 0.4f))
                    ) {
                        Text(
                            iface.state,
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = if (iface.isUp) Success else ErrorColor,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        )
                    }
                }

                val hasTraffic = !iface.liveRxRate.contains("0 B/s") || !iface.liveTxRate.contains("0 B/s")
                Surface(
                    color = if (hasTraffic) AccentCyan.copy(alpha = 0.15f) else DarkCard,
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(1.dp, if (hasTraffic) AccentCyan.copy(alpha = 0.5f) else DarkCardBorder)
                ) {
                    Text(
                        "RX ${iface.liveRxRate.removePrefix("↓ ")}  TX ${iface.liveTxRate.removePrefix("↑ ")}",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (hasTraffic) AccentCyan else TextSecondary,
                        fontFamily = FontFamily.Monospace,
                        fontSize = 9.sp,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
                IconButton(onClick = { cardExpanded = !cardExpanded }, modifier = Modifier.size(36.dp)) {
                    Icon(
                        if (cardExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = if (cardExpanded) "Collapse ${iface.name} details" else "Expand ${iface.name} details",
                        tint = AccentCyan
                    )
                }
            }

            if (cardExpanded) {
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(iface.roleDescription, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                TinyInfoButton("Interface role", "Role is inferred from the interface name and selected routes. Android does not always expose authoritative upstream/downstream labels.") { helpTopic = it }
                TinyInfoButton("Link state", "${iface.state}; administrative state is ${if (iface.adminUp) "UP" else "DOWN"}, carrier is ${if (iface.carrier) "present" else "not reported"}. Admin UP only means enabled in the kernel; it does not prove internet access.") { helpTopic = it }
            }

            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Link report: ", style = MaterialTheme.typography.labelSmall, color = TextTertiary)
                Text(
                    "${iface.speed} • ${iface.duplex}",
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = AccentBlue
                )
                TinyInfoButton("Reported speed and duplex", "These are only shown when Android or the driver reports them. ‘Not reported’ is unknown, not a zero-speed link.") { helpTopic = it }
            }

            // Prominent Status Tag
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    color = when {
                    iface.isDefaultGateway -> Success.copy(alpha = 0.12f)
                    iface.role == InterfaceRole.DOWNSTREAM_LAN && iface.isUp -> AccentBlue.copy(alpha = 0.12f)
                    else -> DarkCard
                    },
                    shape = RoundedCornerShape(6.dp),
                    border = BorderStroke(
                        1.dp,
                        when {
                            iface.isDefaultGateway -> Success.copy(alpha = 0.4f)
                            iface.role == InterfaceRole.DOWNSTREAM_LAN && iface.isUp -> AccentBlue.copy(alpha = 0.4f)
                            else -> DarkCardBorder
                        }
                    )
                ) {
                    Text(iface.internetStatus, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = if (iface.isDefaultGateway) Success else TextSecondary, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
                Spacer(Modifier.width(4.dp))
                TinyInfoButton("Route status", "A route lookup identifies the path Android would select for the tested destination. It does not test DNS, internet reachability, or every app's policy-routing table.") { helpTopic = it }
            }

            Spacer(Modifier.height(8.dp))

            // IP Addresses
            NetDetailRow("IPv4 addresses", iface.ipv4, "IPv4 addresses and prefixes assigned to this link. ‘No IPv4 assigned’ can be normal for a tunnel or an interface waiting for DHCP.", if (iface.ipv4.contains("/")) Success else TextSecondary) { helpTopic = it }
            if (iface.ipv6 != "No global IPv6") NetDetailRow("Global IPv6", iface.ipv6, "Non-link-local IPv6 addresses currently assigned to this interface. A link-local address is omitted here.", AccentPurple) { helpTopic = it }
            NetDetailRow("Hardware MAC", iface.mac, "Layer-2 address used on Ethernet/Wi-Fi links. Changing it can disconnect clients, invalidate DHCP leases, or trigger Android network reconfiguration.") { helpTopic = it }
            NetDetailRow("MTU / driver", "${iface.mtu} • ${iface.driver}", "MTU is the maximum layer-3 packet size for this interface. The driver name may be unavailable on Android. The kernel enforces device-specific limits.") { helpTopic = it }
            NetDetailRow("Interface indexes", "ifindex ${iface.index} • iflink ${iface.linkIndex.takeIf { it > 0 } ?: "not exposed"}", "Kernel interface indexes identify links for routing and diagnostics. They are not editable and may change after reboot or interface recreation.") { helpTopic = it }
            NetDetailRow("Link / qdisc", "${iface.linkType} • ${iface.qdisc}", "Link type describes the kernel link-layer type. Qdisc is the packet scheduler. These values do not directly measure internet speed.") { helpTopic = it }
            NetDetailRow("TX queue length", "${iface.txQueueLength} packets", "Linux exposes txqueuelen as the software transmit queue limit. It is not a receive queue setting; increasing it can add buffering latency.") { helpTopic = it }
            NetDetailRow("Receive queues", rxQueueSummary, "RX queue count and per-queue RPS/RFS settings reported by sysfs. Linux has no generic RX equivalent to txqueuelen. RX descriptor/ring size is driver-specific and can only be edited when that driver exposes supported ethtool controls.") { helpTopic = it }
            NetDetailRow("Carrier / admin", "${if (iface.carrier) "carrier present" else "no carrier"} • ${if (iface.adminUp) "admin UP" else "admin DOWN"}", "Carrier indicates a lower-layer link signal. Admin UP means the kernel interface is enabled. Neither alone proves routing or internet connectivity.") { helpTopic = it }
            if (iface.broadcast.isNotBlank()) NetDetailRow("Broadcast", iface.broadcast, "Broadcast address reported for the assigned IPv4 network. It is used for local subnet broadcast traffic.") { helpTopic = it }
            if (iface.defaultRoutes.isNotBlank()) NetDetailRow("Default route", iface.defaultRoutes, "A default route is a candidate path for destinations without a more-specific route. Android policy routing can select different paths by UID or network.") { helpTopic = it }

            Spacer(Modifier.height(6.dp))

            // Bandwidth & Traffic Counters
            Surface(
                color = DarkCard,
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, DarkCardBorder.copy(alpha = 0.6f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(8.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("RX (Received)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            TinyInfoButton("Receive counters", "Bytes and packets received by this interface since its counters were last reset. Counters may reset when Android recreates the link.") { helpTopic = it }
                        }
                        Text(iface.rxFormatted, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = Success, fontFamily = FontFamily.Monospace)
                        Text("${iface.rxPackets} pkts", style = MaterialTheme.typography.labelSmall, color = TextTertiary, fontSize = 9.sp)
                    }

                    Box(modifier = Modifier.width(1.dp).height(24.dp).padding(vertical = 2.dp))

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("TX (Sent)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            TinyInfoButton("Transmit counters", "Bytes and packets sent through this interface since its counters were last reset. This is interface traffic, not necessarily internet traffic.") { helpTopic = it }
                        }
                        Text(iface.txFormatted, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = AccentBlue, fontFamily = FontFamily.Monospace)
                        Text("${iface.txPackets} pkts", style = MaterialTheme.typography.labelSmall, color = TextTertiary, fontSize = 9.sp)
                    }

                    Box(modifier = Modifier.width(1.dp).height(24.dp).padding(vertical = 2.dp))

                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Errors / Drops", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                            TinyInfoButton("Errors and drops", "Errors indicate reported packet or link failures; drops indicate packets discarded by the device/kernel. Counters are driver-reported and are not packet-loss percentages.") { helpTopic = it }
                        }
                        val errColor = if (iface.rxErrors + iface.txErrors > 0) ErrorColor else TextSecondary
                        Text("${iface.rxErrors} / ${iface.txErrors}", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = errColor, fontFamily = FontFamily.Monospace)
                        Text("${iface.rxDropped} / ${iface.txDropped} dropped", style = MaterialTheme.typography.labelSmall, color = if (iface.rxDropped + iface.txDropped > 0) Warning else TextTertiary, fontSize = 9.sp)
                    }
                }
            }

            TextButton(onClick = { showDetails = !showDetails }) {
                Text(if (showDetails) "Hide counters, routes & controls" else "More diagnostics & controls", color = AccentCyan)
            }
            if (showDetails) {
                NetDetailRow("MTU input bounds", "${iface.mtuMin}–${iface.mtuMax}", "These are generic app-side numeric bounds, not verified safe limits for this interface. Keep the current value unless the adapter and complete network path are known to support the new MTU.") { helpTopic = it }
                NetDetailRow("RX/TX errors", "${iface.rxErrors} / ${iface.txErrors}", "Lifetime receive/transmit error counters reported by the kernel driver.") { helpTopic = it }
                if (iface.rxErrors > 0) NetDetailRow("RX error breakdown", "length ${iface.rxLengthErrors} · CRC ${iface.rxCrcErrors} · frame ${iface.rxFrameErrors} · FIFO ${iface.rxFifoErrors} · overrun ${iface.rxOverrunErrors}", "Per-category receive errors read from the interface statistics sysfs files. The aggregate RX error count includes bad packets and these categories; /proc/net/dev may fold several categories together. Values are cumulative and may reset when the interface is recreated.") { helpTopic = it }
                NetDetailRow("Multicast / collisions", "${iface.multicastPackets} / ${iface.collisions}", "Multicast packets received and Ethernet collisions reported by the driver. Unsupported counters may remain zero.") { helpTopic = it }
                NetDetailRow("Carrier changes", iface.carrierChanges.toString(), "Number of link carrier transitions, when the kernel exposes this counter. Zero can also mean the counter is unavailable.") { helpTopic = it }
                NetDetailRow("Link flags", "${if (iface.promiscuous) "PROMISC" else "normal"} • ${if (iface.arpEnabled) "ARP" else "NOARP"} • ${if (iface.multicastEnabled) "MULTICAST" else "no multicast"}", "Kernel link flags describing promiscuous receive mode, ARP behavior, and multicast capability.") { helpTopic = it }
                if (iface.alias.isNotBlank()) NetDetailRow("Alias", iface.alias, "Optional local label attached to the interface; it does not change the network address or routing.") { helpTopic = it }
                if (iface.routes.isNotBlank()) NetDetailRow("Routes", iface.routes, "Routes associated with this interface from the routing-table snapshot. Android may also use per-network or per-UID routing rules.") { helpTopic = it }
                if (iface.speed != "Not reported") NetDetailRow("Reported link speed", iface.speed, "Link speed reported by the driver. It may be absent or stale for virtual interfaces.") { helpTopic = it }
                if (iface.duplex != "Not reported") NetDetailRow("Reported duplex", iface.duplex, "Duplex mode reported by the driver; not all Android interfaces expose it.") { helpTopic = it }
                Button(onClick = { showEditor = true }, modifier = Modifier.fillMaxWidth()) { Text("Edit ${iface.name}") }
            } else {
                TextButton(onClick = { showEditor = true }, modifier = Modifier.align(Alignment.End)) { Text("Edit interface", color = AccentCyan) }
            }

            if (iface.hardwareNote.isNotBlank()) {
                Surface(
                    color = DarkCard.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, DarkCardBorder.copy(alpha = 0.5f)),
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                ) {
                    Row(modifier = Modifier.padding(8.dp), verticalAlignment = Alignment.Top) {
                        Icon(
                            Icons.Filled.Info,
                            contentDescription = null,
                            tint = AccentCyan,
                            modifier = Modifier.size(14.dp).padding(top = 1.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            iface.hardwareNote,
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            fontSize = 10.sp,
                            lineHeight = 14.sp
                        )
                    }
                }
            }
            } else {
                Spacer(Modifier.height(6.dp))
                Surface(
                    color = DarkCard,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, DarkCardBorder.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        InterfaceTrafficStat("RX · received", iface.rxFormatted, iface.liveRxRate, iface.rxPackets, Success, Modifier.weight(1f))
                        Box(Modifier.width(1.dp).height(42.dp).background(DarkCardBorder))
                        InterfaceTrafficStat("TX · sent", iface.txFormatted, iface.liveTxRate, iface.txPackets, AccentBlue, Modifier.weight(1f))
                    }
                }
                Text(
                    "${iface.ipv4}  •  MTU ${iface.mtu}",
                    modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (iface.ipv4.contains("/")) TextPrimary else TextSecondary,
                    maxLines = 2
                )
                TextButton(onClick = { showEditor = true }, modifier = Modifier.align(Alignment.End)) {
                    Text("Edit interface", color = AccentCyan)
                }
            }
        }
    }
    if (showEditor) InterfaceEditDialog(iface, onDismiss = { showEditor = false }, onApply = { onApply(it); showEditor = false })
    helpTopic?.let { (title, body) -> InfoDialog(title, body) { helpTopic = null } }
}

@Composable
private fun InterfaceTrafficStat(
    label: String,
    total: String,
    rate: String,
    packets: Long,
    color: Color,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Text(total, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = color, fontFamily = FontFamily.Monospace)
        Text("$rate · $packets pkts", style = MaterialTheme.typography.labelSmall, color = TextTertiary, fontSize = 9.sp, maxLines = 1)
    }
}

@Composable
private fun InterfaceEditDialog(iface: InterfaceDetail, onDismiss: () -> Unit, onApply: (InterfaceEditRequest) -> Unit) {
    val currentRxRpsMasks = iface.rxQueues.mapNotNull { it.rpsCpus }.distinct()
    val currentRxFlowCounts = iface.rxQueues.mapNotNull { it.rpsFlowCount }.distinct()
    val currentRxRpsMask = currentRxRpsMasks.singleOrNull().orEmpty()
    val currentRxFlowCount = currentRxFlowCounts.singleOrNull()
    var mtu by remember(iface.name) { mutableStateOf(iface.mtu) }
    var txQueue by remember(iface.name) { mutableStateOf(iface.txQueueLength.toString()) }
    var rxRpsMask by remember(iface.name) { mutableStateOf(currentRxRpsMask) }
    var rxRpsFlowCount by remember(iface.name) { mutableStateOf(currentRxFlowCount?.toString().orEmpty()) }
    var mac by remember(iface.name) { mutableStateOf(iface.mac) }
    var alias by remember(iface.name) { mutableStateOf(iface.alias) }
    var adminUp by remember(iface.name) { mutableStateOf(iface.adminUp) }
    var promiscuous by remember(iface.name) { mutableStateOf(iface.promiscuous) }
    var arp by remember(iface.name) { mutableStateOf(iface.arpEnabled) }
    var multicast by remember(iface.name) { mutableStateOf(iface.multicastEnabled) }
    var helpTopic by remember(iface.name) { mutableStateOf<Pair<String, String>?>(null) }
    var validationError by remember(iface.name) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit ${iface.name}") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Current interface traffic", style = MaterialTheme.typography.labelLarge, color = TextPrimary)
                Surface(
                    color = DarkCard,
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, DarkCardBorder.copy(alpha = 0.6f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        InterfaceTrafficStat("RX · received", iface.rxFormatted, iface.liveRxRate, iface.rxPackets, Success, Modifier.weight(1f))
                        Box(Modifier.width(1.dp).height(42.dp).background(DarkCardBorder))
                        InterfaceTrafficStat("TX · sent", iface.txFormatted, iface.liveTxRate, iface.txPackets, AccentBlue, Modifier.weight(1f))
                    }
                }
                Text("MTU, TX queue, RX RPS/RFS, and alias are saved for the companion service to reapply. MAC, admin state, and link flags remain session-only because Android or the driver owns them. Every requested change is checked after applying.", color = Warning, style = MaterialTheme.typography.bodySmall)
                EditTextSetting(
                    title = "MTU",
                    value = mtu,
                    onValueChange = { mtu = it.filter(Char::isDigit).take(5); validationError = "" },
                    hint = "Current: ${iface.mtu}. IPv6 floor: 1280 where IPv6 is required. No driver-specific max was exposed; 1500 is only a common Ethernet value, not a universal safe setting.",
                    onHelp = { helpTopic = "MTU — Maximum Transmission Unit" to "Sets the largest layer-3 packet sent or received on this link. Keep ${iface.mtu} unless you have verified the device, peer, and full route support a larger value. For ordinary Ethernet, 1500 is common; tunnel/CLAT and mobile paths often need less. The form's ${iface.mtuMin}–${iface.mtuMax} range is only a generic numeric guard, not a verified driver-safe range. Below 1280 can break IPv6 on links that require the IPv6 minimum MTU. If packets stall, restore ${iface.mtu}." })
                EditTextSetting(
                    title = "TX queue length",
                    value = txQueue,
                    onValueChange = { txQueue = it.filter(Char::isDigit).take(7); validationError = "" },
                    hint = "Current: ${iface.txQueueLength}. Keep this device-tuned value unless diagnosing queue drops or latency.",
                    onHelp = { helpTopic = "TX queue length" to "Maximum packets queued for transmission by the interface. A larger queue can absorb bursts but may add latency; a smaller queue can drop packets under load. Generic accepted input is 0–1,000,000, but that is not a recommended or driver-safe range. The current value ${iface.txQueueLength} is the safest baseline." })
                Text("RX queue length and ring size are driver-managed; this interface does not expose a generic RX queue-length control. The settings below tune software receive processing only.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                if (iface.rxQueues.isNotEmpty() && iface.rxQueues.any { it.rpsCpus != null }) {
                    EditTextSetting(
                        title = "RX RPS CPU mask (all RX queues)",
                        value = rxRpsMask,
                        onValueChange = { rxRpsMask = it.take(66); validationError = "" },
                        hint = if (currentRxRpsMasks.size > 1) "RX queues currently use different masks. Enter one hexadecimal mask to apply to all queues." else "Current: ${currentRxRpsMask.ifBlank { "not reported" }}. Enter 0 to disable RPS.",
                        onHelp = { helpTopic = "RX RPS CPU mask" to "RPS (Receive Packet Steering) selects which CPU processes packets above the receive interrupt. The value is a hexadecimal CPU bitmask, for example c0 selects CPUs 6 and 7 on an 8-CPU device; 0 disables RPS. This does not change RX queue count, hardware ring size, or RNDIS framing. Only select online CPUs supported by the kernel. The value is applied to every RX queue on this interface and remains runtime-only." }
                    )
                    EditTextSetting(
                        title = "RX RFS flow entries (all RX queues)",
                        value = rxRpsFlowCount,
                        onValueChange = { rxRpsFlowCount = it.filter(Char::isDigit).take(6); validationError = "" },
                        hint = if (currentRxFlowCounts.size > 1) "RX queues currently use different counts. Enter one value to apply to all queues; 0 disables RFS." else "Current: ${currentRxFlowCount?.toString() ?: "not reported"}. Keep 0 unless global RFS is configured.",
                        onHelp = { helpTopic = "RX RFS flow entries" to "RFS (Receive Flow Steering) keeps packet processing closer to the CPU running the consuming application. This per-queue flow-table size works with the global net.core.rps_sock_flow_entries setting; a per-queue value larger than the global table is not useful and allocates memory. 0 disables RFS for that queue. This changes software steering only and cannot repair malformed RNDIS frames." }
                    )
                }
                EditTextSetting(
                    title = "MAC address",
                    value = mac,
                    onValueChange = { mac = it.take(17); validationError = "" },
                    hint = "Current: ${iface.mac}. Leave unchanged unless you have a specific reason; use a unique unicast address.",
                    onHelp = { helpTopic = "MAC address" to "Layer-2 hardware address. A changed address can drop the link, invalidate DHCP reservations, or cause duplicate-address conflicts. Use six hexadecimal octets (for example, 02:11:22:33:44:55); choose a unique unicast address. The existing ${iface.mac} is the safe restore value." })
                EditTextSetting(
                    title = "Interface alias",
                    value = alias,
                    onValueChange = { alias = it.take(255) },
                    hint = "Optional local label, up to 255 characters; does not change routing or connectivity.",
                    onHelp = { helpTopic = "Interface alias" to "A local descriptive label for scripts and diagnostics. It does not rename the interface or change its IP, routing, or link behavior. Safe range: empty to 255 characters; line breaks are not allowed." })
                EditSwitch("Administrative link UP", adminUp, "Enables or disables the interface in the kernel. UP does not mean internet is available. Turning a route or tether interface DOWN immediately interrupts traffic.", { helpTopic = "Administrative link UP" to "UP enables the interface so it can send and receive traffic when a carrier is present. DOWN disables it and can cut off this phone, tethered clients, or your ADB session. Current state: ${if (iface.adminUp) "UP" else "DOWN"}. Do not switch off the active route interface." }) { adminUp = it }
                EditSwitch("Promiscuous mode", promiscuous, "Normally OFF. Enable only for a bridge or packet capture; it receives frames not addressed to this interface.", { helpTopic = "Promiscuous mode" to "When enabled, the interface accepts packets regardless of destination MAC. Useful for bridges or packet capture, but increases unnecessary traffic and exposure. Safe default for normal tethering: OFF. Some drivers do not support changing it." }) { promiscuous = it }
                EditSwitch("ARP enabled", arp, "Keep ON for normal IPv4 Ethernet/Wi-Fi operation. Turning it off can prevent IPv4 neighbor discovery and break local access.", { helpTopic = "ARP enabled" to "ARP resolves IPv4 addresses to link-layer MAC addresses on local Ethernet/Wi-Fi networks. Keep ON for ordinary LAN, hotspot, and Ethernet use. Disabling it can prevent local IPv4 communication; only turn it off for a deliberate point-to-point or specialized configuration." }) { arp = it }
                EditSwitch("Multicast enabled", multicast, "Keep enabled on LAN/Wi-Fi when local discovery, IPv6, or multicast apps are needed.", { helpTopic = "Multicast enabled" to "Allows multicast traffic used by IPv6 neighbor discovery and some local discovery/streaming protocols. Keep enabled on normal Wi-Fi/Ethernet LANs. Disabling it may stop device discovery or IPv6 functions; the driver may reject changes." }) { multicast = it }
                if (iface.isDefaultGateway && !adminUp) Text("Warning: this interface is on a default route. Disabling it will interrupt the selected path.", color = ErrorColor, style = MaterialTheme.typography.bodySmall)
                TextButton(onClick = { onApply(InterfaceEditRequest(clearPersistentOverrides = true)) }) {
                    Text("Forget saved overrides for ${iface.name}", color = Warning)
                }
                Text("Forgetting overrides stops future reapplication; it does not change the current live values.", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                if (validationError.isNotBlank()) Text(validationError, color = ErrorColor, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = {
            TextButton(onClick = {
                val mtuValue = mtu.toIntOrNull()
                val queueValue = txQueue.toIntOrNull()
                if (mtuValue == null || mtuValue !in iface.mtuMin..iface.mtuMax) {
                    validationError = "Enter an MTU from ${iface.mtuMin} to ${iface.mtuMax}. These are generic bounds, not guaranteed driver limits."
                    return@TextButton
                }
                if (queueValue == null || queueValue !in 0..1_000_000) {
                    validationError = "Enter a TX queue length from 0 to 1000000. Keeping ${iface.txQueueLength} is recommended unless you know why it should change."
                    return@TextButton
                }
                val rxRpsMaskValue = rxRpsMask.trim().takeIf { it.isNotBlank() }
                if (rxRpsMaskValue != null && !rxRpsMaskValue.matches(Regex("(?i)(?:0x)?[0-9a-f]{1,64}"))) {
                    validationError = "Enter a hexadecimal RX RPS CPU mask, such as c0, or 0 to disable RPS."
                    return@TextButton
                }
                val rxFlowText = rxRpsFlowCount.trim()
                val rxFlowValue = if (rxFlowText.isBlank()) null else rxFlowText.toIntOrNull()
                if (rxFlowText.isNotBlank() && (rxFlowValue == null || rxFlowValue !in 0..65536)) {
                    validationError = "Enter an RX RFS flow count from 0 to 65536, or leave it blank to keep the current value."
                    return@TextButton
                }
                if (mac != iface.mac && !mac.matches(Regex("(?i)(?:(?:[0-9a-f]{2}:){5}[0-9a-f]{2})"))) {
                    validationError = "Enter six hexadecimal MAC octets separated by colons, or restore ${iface.mac}."
                    return@TextButton
                }
                if (iface.ipv6 != "No global IPv6" && mtuValue < 1280) {
                    validationError = "This interface has IPv6 addresses. MTU below 1280 can break IPv6; choose at least 1280 or keep ${iface.mtu}."
                    return@TextButton
                }
                onApply(InterfaceEditRequest(
                    mtu = mtuValue.takeIf { it.toString() != iface.mtu },
                    txQueueLength = queueValue.takeIf { it != iface.txQueueLength },
                    rxRpsCpus = rxRpsMaskValue?.takeIf { it.removePrefix("0x").removePrefix("0X").lowercase() != currentRxRpsMask.removePrefix("0x").removePrefix("0X").lowercase() },
                    rxRpsFlowCount = rxFlowValue?.takeIf { it != currentRxFlowCount },
                    macAddress = mac.takeIf { it != iface.mac },
                    alias = alias.takeIf { it != iface.alias },
                    adminUp = adminUp.takeIf { it != iface.adminUp },
                    promiscuous = promiscuous.takeIf { it != iface.promiscuous },
                    arpEnabled = arp.takeIf { it != iface.arpEnabled },
                    multicastEnabled = multicast.takeIf { it != iface.multicastEnabled }
                ))
            }) { Text("Apply") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } }
    )
    helpTopic?.let { (title, body) -> InfoDialog(title, body) { helpTopic = null } }
}

@Composable
private fun EditTextSetting(title: String, value: String, onValueChange: (String) -> Unit, hint: String, onHelp: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.labelLarge, color = TextPrimary)
            TinyInfoButton(title, "") { onHelp() }
        }
        OutlinedTextField(value = value, onValueChange = onValueChange, modifier = Modifier.fillMaxWidth(), singleLine = true)
        Text(hint, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

@Composable
private fun EditSwitch(label: String, checked: Boolean, hint: String, onHelp: () -> Unit, onCheckedChange: (Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = TextPrimary)
            TinyInfoButton(label, "") { onHelp() }
            Switch(checked = checked, onCheckedChange = onCheckedChange)
        }
        Text(hint, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

@Composable
private fun NetDetailRow(label: String, value: String, help: String, valueColor: Color = TextPrimary, onHelp: (Pair<String, String>) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
        Row(Modifier.weight(0.44f), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextTertiary, modifier = Modifier.weight(1f))
            TinyInfoButton(label, help, onHelp)
        }
        Text(value, modifier = Modifier.weight(0.56f), style = MaterialTheme.typography.labelSmall, color = valueColor, textAlign = androidx.compose.ui.text.style.TextAlign.End)
    }
}

@Composable
private fun TinyInfoButton(title: String, body: String, onClick: (Pair<String, String>) -> Unit) {
    Surface(
        modifier = Modifier.padding(horizontal = 2.dp).size(19.dp).semantics { contentDescription = "More information about $title"; role = Role.Button }.clickable { onClick(title to body) },
        shape = CircleShape,
        color = AccentCyan.copy(alpha = 0.14f),
        border = BorderStroke(0.7.dp, AccentCyan.copy(alpha = 0.45f))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text("i", color = AccentCyan, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, fontSize = 11.sp)
        }
    }
}

@Composable
private fun InfoDialog(title: String, body: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body, modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Got it") } }
    )
}

private fun applyInterfaceEdit(
    iface: InterfaceDetail,
    request: InterfaceEditRequest,
    scope: kotlinx.coroutines.CoroutineScope,
    showMessage: (String) -> Unit,
    refresh: () -> Unit
) {
    if (request.adminUp == false && iface.isDefaultGateway) {
        showMessage("Warning: taking down ${iface.name} will interrupt the current default route.")
    }
    scope.launch {
        val result = NetMgr.applyInterfaceSettings(iface.name, request)
        if (!request.clearPersistentOverrides && result.startsWith("Updated ")) {
            delay(3500)
            val verification = NetMgr.verifyInterfaceSettings(iface.name, request)
            showMessage(if (verification.isBlank()) "$result Live values verified." else "$result Verification failed: $verification. Android or the driver may own and restore this setting.")
        } else {
            showMessage(result)
        }
        refresh()
    }
}
