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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.galaxynetmaster.BridgeAudit
import com.galaxynetmaster.BridgeManager
import com.galaxynetmaster.BridgePortAudit
import com.galaxynetmaster.UsbEthManager
import com.galaxynetmaster.UsbEthStatus
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.launch

/**
 * EthernetScreen — Dedicated Tab for ALL USB-to-Ethernet Adapter & LAN Options.
 * Provides adapter hardware link state, auto-tether on cable plug, native Android DHCP server,
 * subnet configuration, connected PC client detection, and MTU/buffer optimizations.
 * (Note: ADB over Ethernet has been moved to the dedicated ADB Master Tab).
 */
@Composable
fun EthernetScreen() {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val clipboardManager = LocalClipboardManager.current
    val coroutineScope = rememberCoroutineScope()
    var status by remember { mutableStateOf(UsbEthStatus()) }
    var actionMsg by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var pingingPc by remember { mutableStateOf(false) }
    var startingDhcp by remember { mutableStateOf(false) }
    var stoppingTether by remember { mutableStateOf(false) }
    var discoveryRelayBusy by remember { mutableStateOf(false) }
    var bridgeAudit by remember { mutableStateOf<BridgeAudit?>(null) }
    var bridgeActionMessage by remember { mutableStateOf("") }
    var showBridgeEnableDialog by remember { mutableStateOf(false) }
    var confirmBridgeOutage by remember { mutableStateOf(false) }
    var bridgeBusy by remember { mutableStateOf(false) }

    fun refresh() {
        loading = true
        coroutineScope.launch {
            status = UsbEthManager.getStatus(context)
            bridgeAudit = BridgeManager.inspect()
            loading = false
        }
    }

    suspend fun waitForBridgeTransition() {
        var attempts = 0
        var complete = false
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (attempts < 110 && !complete) {
                kotlinx.coroutines.delay(1_000)
                attempts++
                val latest = BridgeManager.inspect()
                bridgeAudit = latest
                if (!latest.transitionPending) {
                    bridgeActionMessage = latest.runtimeMessage
                    complete = true
                }
            }
        }
        if (!complete && attempts >= 110) {
            bridgeActionMessage = "Bridge service is still working. Refresh status before retrying."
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
            FeedbackCard(message = actionMsg)
        }

        // 1. Master Telemetry & Status Banner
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
                            "🔌 USB Ethernet & Tethering",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            "Adapter status, Android-native tethering, and ADB",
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
                        label = if (status.interfaces.isNotEmpty()) "eth0 Detected" else "No Adapter",
                        active = status.interfaces.isNotEmpty(),
                        modifier = Modifier.weight(1f),
                        activeColor = Success,
                        inactiveColor = Warning
                    )
                    StatusPill(
                        label = if (status.carrierDetected) "Cable Linked ✓" else "Unplugged",
                        active = status.carrierDetected,
                        modifier = Modifier.weight(1f),
                        activeColor = Success,
                        inactiveColor = TextSecondary
                    )
                }
                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    StatusPill(
                        label = if (status.nativeTetherActive) "Native tether active" else "Native tether idle",
                        active = status.nativeTetherActive,
                        modifier = Modifier.weight(1f),
                        activeColor = Success,
                        inactiveColor = TextSecondary
                    )
                    StatusPill(
                        label = if (status.discoveryRelayRunning) "Discovery relay active" else "Discovery relay stopped",
                        active = status.discoveryRelayRunning,
                        modifier = Modifier.weight(1f),
                        activeColor = AccentBlue,
                        inactiveColor = TextSecondary
                    )
                }
            }
        }

        // 2. Automatic Tether on Cable Plug
        SectionCard(
            title = "⚡ Auto-Tether on Plug",
            icon = Icons.Filled.Cable,
            subtitle = "Automatic detection of Ethernet cable connection"
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Auto-Tether on Cable Plug",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        "Automatically enables Android's native Ethernet tethering at boot and when the cable is connected. Android manages DHCP and cellular forwarding.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(
                        "This preference is saved and applied after device boot.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = status.autoTetherEnabled,
                    onCheckedChange = { enabled ->
                        UsbEthManager.setAutoTetherEnabled(context, enabled)
                        refresh()
                        if (enabled && status.carrierDetected && !status.tetherActive) {
                            coroutineScope.launch {
                                actionMsg = UsbEthManager.startEthernetTethering()
                                refresh()
                            }
                        } else if (!enabled && status.tetherActive) {
                            coroutineScope.launch {
                                actionMsg = UsbEthManager.stopEthernetTethering()
                                refresh()
                            }
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Success
                    )
                )
            }
        }

        // 2B. Optional discovery relay; Android remains the only routing owner.
        SectionCard(
            title = "KDE Connect Discovery Relay",
            icon = Icons.Filled.Share,
            subtitle = "Optional discovery packets between active Ethernet and hotspot interfaces"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Relays supported discovery traffic such as KDE Connect, mDNS, SSDP, and WS-Discovery. It does not route client traffic, change subnets, or replace Android tethering.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (discoveryRelayBusy) "Updating relay…" else if (status.discoveryRelayRunning) "Relay is running" else "Relay is stopped",
                        style = MaterialTheme.typography.bodyMedium,
                        color = if (status.discoveryRelayRunning) Success else TextPrimary
                    )
                    Switch(
                        checked = status.discoveryRelayRunning,
                        enabled = !discoveryRelayBusy,
                        onCheckedChange = { enabled ->
                            discoveryRelayBusy = true
                            coroutineScope.launch {
                                try {
                                    actionMsg = com.galaxynetmaster.DiscoveryRelayManager.setDiscoveryRelay(enabled)
                                    status = UsbEthManager.getStatus(context)
                                } finally {
                                    discoveryRelayBusy = false
                                }
                            }
                        }
                    )
                }
            }
        }

        SectionCard(
            title = "One Bridged LAN",
            icon = Icons.Filled.Router,
            subtitle = "Stage 1: Wi-Fi hotspot + USB RNDIS"
        ) {
            Text(
                "A live test showed hotspot clients can fail authentication while swlan0 is attached to the bridge. Bridged LAN is locked until a driver/framework fix passes client-authentication tests. Keep Android-native Wi-Fi and USB tethering active; eth0 remains excluded.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            val audit = bridgeAudit
            if (audit == null) {
                Text("Collecting live bridge status…", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            } else {
                val portSummary: (BridgePortAudit) -> String = { port ->
                    if (!port.present) "Not detected"
                    else buildList {
                        add(if (port.adminUp) "admin UP" else "admin DOWN")
                        add("master ${port.master.ifBlank { "none" }}")
                        if (port.hasGlobalAddress) add("IP ${listOf(port.ipv4Global, port.ipv6Global).filter { it.isNotBlank() }.joinToString()}")
                        else add("no global IP")
                    }.joinToString(" · ")
                }
                InfoRow("State", audit.runtimeState.replaceFirstChar { it.uppercase() })
                InfoRow("Bridge interface", audit.runtimeBridgeName.ifBlank { "Not created" })
                InfoRow("Bridge gateway", audit.bridgePort?.ipv4Global?.ifBlank { "No IPv4 address" } ?: "Not active")
                InfoRow("swlan0", portSummary(audit.swlan0))
                InfoRow("rndis0", portSummary(audit.rndis0))
                InfoRow("eth0", "${portSummary(audit.eth0)} — not included in Stage 1")
                InfoRow("Native tethering", "Wi-Fi ${if (audit.wifiTetherActive) "active" else "inactive"} · USB ${if (audit.rndisTetherActive) "active" else "inactive"}")
                InfoRow("Discovery relay", if (audit.discoveryRelayRunning) "Active (separate feature)" else "Stopped")
                if (audit.runtimeMessage.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        audit.runtimeMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (audit.bridgeActive) Success else TextSecondary
                    )
                }
                if (!audit.bridgeActive && audit.enableBlockers.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("Enable requirements:", style = MaterialTheme.typography.labelMedium, color = Warning, fontWeight = FontWeight.SemiBold)
                    audit.enableBlockers.forEach { blocker ->
                        Text("• $blocker", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }
                if (bridgeActionMessage.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        bridgeActionMessage,
                        style = MaterialTheme.typography.bodySmall,
                        color = if (audit.bridgeActive) Success else Warning
                    )
                }
                Spacer(Modifier.height(8.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Bridged LAN", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text(
                            if (bridgeBusy || audit.transitionPending) "Applying network handoff…" else if (audit.bridgeActive) "Shared LAN active" else if (audit.bridgeOwned) "Recovery needed — switch off to restore" else if (!audit.bridgeAuthCompatible) "Locked — native tethering required" else "Native separate subnets",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (audit.bridgeActive) Success else TextSecondary
                        )
                    }
                    Switch(
                        checked = audit.bridgeOwned,
                        enabled = !bridgeBusy && !audit.transitionPending && (audit.bridgeOwned || audit.canEnable),
                        onCheckedChange = { enabled ->
                            if (enabled) {
                                confirmBridgeOutage = false
                                showBridgeEnableDialog = true
                            } else {
                                bridgeBusy = true
                                coroutineScope.launch {
                                    try {
                                        bridgeActionMessage = BridgeManager.requestMode(false)
                                        if (bridgeActionMessage.contains("queued", ignoreCase = true)) waitForBridgeTransition()
                                        bridgeAudit = BridgeManager.inspect()
                                        status = UsbEthManager.getStatus(context)
                                    } finally {
                                        bridgeBusy = false
                                    }
                                }
                            }
                        }
                    )
                }
                Spacer(Modifier.height(6.dp))
                OutlinedButton(
                    onClick = { refresh() },
                    enabled = !loading && !bridgeBusy,
                    modifier = Modifier.fillMaxWidth(),
                    border = BorderStroke(1.dp, DarkCardBorder)
                ) {
                    Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(5.dp))
                    Text("Refresh bridge status")
                }
            }
        }

        // 3. Connected PC Client Information
        SectionCard(
            title = "💻 Connected PC / LAN Client",
            icon = Icons.Filled.Computer
        ) {
            if (status.connectedPcIp != null) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = DarkPanel
                ) {
                    Column(modifier = Modifier.padding(12.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "PC Online (DHCP Granted)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Success
                            )
                            StatusDot(active = true, color = Success)
                        }

                        Spacer(Modifier.height(8.dp))
                        InfoRow("Assigned PC IP", status.connectedPcIp ?: "None")
                        InfoRow("Subnet Gateway", status.gatewayIp)

                        Spacer(Modifier.height(8.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = {
                                    clipboardManager.setText(AnnotatedString(status.connectedPcIp ?: ""))
                                    Toast.makeText(context, "IP Copied to Clipboard", Toast.LENGTH_SHORT).show()
                                },
                                modifier = Modifier.weight(1f),
                                border = BorderStroke(1.dp, DarkCardBorder)
                            ) {
                                Icon(Icons.Filled.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Copy IP")
                            }

                            LoadingOutlinedButton(
                                text = "Ping PC",
                                onClick = {
                                    val ipToPing = status.connectedPcIp
                                    if (!ipToPing.isNullOrBlank()) {
                                        coroutineScope.launch {
                                            pingingPc = true
                                            actionMsg = com.galaxynetmaster.NetMgr.ping(ipToPing, count = 3)
                                            pingingPc = false
                                        }
                                    } else {
                                        actionMsg = "No PC client IP detected to ping."
                                    }
                                },
                                modifier = Modifier.weight(1f),
                                isLoading = pingingPc,
                                icon = Icons.Filled.NetworkCheck
                            )
                        }
                    }
                }
            } else {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = DarkPanel
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Icon(Icons.Filled.Cable, contentDescription = null, tint = TextSecondary, modifier = Modifier.size(32.dp))
                        Spacer(Modifier.height(8.dp))
                        Text("No PC Client Detected", style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Text(
                            "Connect the Ethernet adapter. Android will provide the address and gateway when native tethering is active.",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                    }
                }
            }
        }

        // 4. Android-native Ethernet tethering status and controls
        SectionCard(
            title = "⚙️ Android Ethernet Tethering",
            icon = Icons.Filled.Router
        ) {
            Text(
                "Android owns Ethernet DHCP, subnet, gateway, firewall and cellular forwarding. Values below come from the live Android interface; this screen does not run a second DHCP server.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            InfoRow("Ethernet interface", status.interfaces.firstOrNull { it.name == "eth0" }?.name ?: "Not detected")
            InfoRow("Android gateway address", status.gatewayIp)
            InfoRow("Connected PC address", status.connectedPcIp ?: "No neighbor learned yet")
            InfoRow("DHCP / native tethering", if (status.nativeTetherActive) "Android native tethering active" else "Native tethering inactive")
            Spacer(Modifier.height(10.dp))
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Start Native Tethering",
                    onClick = {
                        coroutineScope.launch {
                            startingDhcp = true
                            actionMsg = UsbEthManager.startEthernetTethering()
                            refresh()
                            startingDhcp = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = startingDhcp,
                    containerColor = Success,
                    icon = Icons.Filled.PlayArrow
                )

                LoadingOutlinedButton(
                    text = "Stop Tethering",
                    onClick = {
                        coroutineScope.launch {
                            stoppingTether = true
                            actionMsg = UsbEthManager.stopEthernetTethering()
                            refresh()
                            stoppingTether = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = stoppingTether,
                    icon = Icons.Filled.Stop
                )
            }

            Spacer(Modifier.height(10.dp))

            OutlinedButton(
                onClick = {
                    val intent = android.content.Intent("android.settings.TETHER_SETTINGS").apply {
                        flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    try {
                        context.startActivity(intent)
                    } catch (e: Exception) {
                        Toast.makeText(context, "Could not open Tether Settings: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.5f)),
                colors = ButtonDefaults.outlinedButtonColors(containerColor = DarkPanel)
            ) {
                Icon(Icons.Filled.Launch, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("📱 Open Android Native Tethering Settings", color = AccentBlue, fontWeight = FontWeight.SemiBold)
            }

            Spacer(Modifier.height(4.dp))
            Text(
                "Android manages separate subnets and DHCP pools for hotspot and Ethernet tethering. The discovery relay only forwards discovery traffic; it does not merge those LANs or provide general client-to-client routing.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
        }

        // 5. Ethernet Adapter Hardware Telemetry
        SectionCard(
            title = "🔍 Hardware Adapter Telemetry",
            icon = Icons.Filled.Info
        ) {
            if (status.interfaces.isEmpty()) {
                Text(
                    "No Ethernet hardware adapter currently detected on USB bus.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
            } else {
                status.interfaces.forEach { iface ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 4.dp),
                        color = DarkPanel,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, DarkCardBorder)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(iface.name, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = TextPrimary)
                                    Spacer(Modifier.width(8.dp))
                                    Surface(
                                        color = if (iface.state.equals("up", ignoreCase = true)) Success.copy(alpha = 0.2f) else ErrorColor.copy(alpha = 0.2f),
                                        shape = RoundedCornerShape(4.dp)
                                    ) {
                                        Text(
                                            iface.state.uppercase(),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (iface.state.equals("up", ignoreCase = true)) Success else ErrorColor,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                                Text(iface.speed, style = MaterialTheme.typography.labelSmall, color = TextPrimary)
                            }
                            Spacer(Modifier.height(4.dp))
                            InfoRow("IP Address", iface.ip)
                            InfoRow("MAC Address", iface.mac)
                            InfoRow("Kernel Driver", iface.driver)
                            InfoRow("Duplex Mode", iface.duplex)
                            InfoRow("Physical Carrier", if (iface.carrier) "Link Detected (Cable Connected) ✓" else "No Link (Cable Unplugged)")
                        }
                    }
                }
            }
        }
    }

    if (showBridgeEnableDialog) {
        AlertDialog(
            onDismissRequest = { if (!bridgeBusy) showBridgeEnableDialog = false },
            title = { Text("Enable Stage 1 bridged LAN?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Bridge activation is locked until the SoftAP driver passes live hotspot-authentication tests with swlan0 bridged. Keep native Wi-Fi and USB tethering active. No network changes will be made by this screen while the compatibility gate is closed.")
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(checked = confirmBridgeOutage, onCheckedChange = { confirmBridgeOutage = it })
                        Text("I expect a brief outage and want to continue.", style = MaterialTheme.typography.bodySmall)
                    }
                    Text("Bridge mode is not automatically re-enabled after reboot. Use the switch to restore native mode before removing the companion module.", style = MaterialTheme.typography.labelSmall, color = Warning)
                }
            },
            confirmButton = {
                Button(
                    enabled = confirmBridgeOutage && !bridgeBusy,
                    onClick = {
                        showBridgeEnableDialog = false
                        coroutineScope.launch {
                            bridgeBusy = true
                            try {
                                bridgeActionMessage = BridgeManager.requestMode(true)
                                if (bridgeActionMessage.contains("queued", ignoreCase = true)) waitForBridgeTransition()
                                bridgeAudit = BridgeManager.inspect()
                                status = UsbEthManager.getStatus(context)
                            } finally {
                                bridgeBusy = false
                            }
                        }
                    }
                ) { Text("Bridge locked") }
            },
            dismissButton = {
                TextButton(onClick = { showBridgeEnableDialog = false }) { Text("Cancel") }
            }
        )
    }
}
