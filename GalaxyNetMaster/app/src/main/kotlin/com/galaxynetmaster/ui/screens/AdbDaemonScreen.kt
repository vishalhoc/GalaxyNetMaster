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
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.galaxynetmaster.AdbManager
import com.galaxynetmaster.AdbStatus
import com.galaxynetmaster.RootShell
import com.galaxynetmaster.UsbEthManager
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * AdbDaemonScreen — Consolidated ADB Master Suite Tab.
 * Gathers ALL ADB options across the entire app into this single tab:
 *  - Wireless ADB server (TCP port 5555, restart adbd, port customization)
 *  - ADB over Ethernet (USB-Ethernet cable debugging)
 *  - Active connection endpoints & 1-click clipboard commands
 *  - Shizuku privileged service manager
 *  - Quick shell diagnostics (logcat, netstat, routing, ping)
 *  - Custom root terminal runner
 */
@Composable
fun AdbDaemonScreen() {
    val context = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    var status by remember { mutableStateOf(AdbStatus()) }
    var portText by remember { mutableStateOf("5555") }
    var isEthAdbEnabled by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var portApplying by remember { mutableStateOf(false) }
    var adbRestarting by remember { mutableStateOf(false) }
    var stopApplying by remember { mutableStateOf(false) }
    var logMsg by remember { mutableStateOf("") }

    // Quick command console state
    var customCommand by remember { mutableStateOf("") }
    var cmdRunning by remember { mutableStateOf(false) }
    var cmdOutput by remember { mutableStateOf("") }

    fun reload() {
        scope.launch {
            loading = true
            status = AdbManager.getStatus()
            portText = status.port.toString()
            isEthAdbEnabled = UsbEthManager.isAdbEthernetEnabled(context)
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        reload()
    }

    fun copyToClipboard(text: String, label: String = "Command") {
        clipboardManager.setText(AnnotatedString(text))
        Toast.makeText(context, "$label copied to clipboard", Toast.LENGTH_SHORT).show()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        if (logMsg.isNotBlank()) {
            FeedbackCard(message = logMsg)
        }

        // 1. Master Wireless & Network ADB Server Card
        SectionCard(
            title = "🌐 Wireless ADB Server",
            icon = Icons.Filled.Wifi,
            badge = {
                StatusPill(
                    label = if (status.isListening) "PORT ${status.port} ACTIVE" else "STOPPED",
                    active = status.isListening,
                    activeColor = Success,
                    inactiveColor = Warning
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
                        if (status.listenerOnAllInterfaces) "Network ADB Listening on Port ${status.port}"
                        else if (status.isListening) "ADB socket is listening locally only"
                        else "Wireless ADB Stopped",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (status.listenerOnAllInterfaces) Success else TextPrimary
                    )
                    Text(
                        if (status.listenerOnAllInterfaces)
                            "Listener accepts network connections; each active interface is checked below."
                        else
                            "Stock Mode: USB debugging only (Port -1)",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }

                Switch(
                    checked = status.isListening,
                    onCheckedChange = { enable ->
                        val p = portText.toIntOrNull() ?: 5555
                        scope.launch {
                            logMsg = AdbManager.setWirelessAdb(enable, p)
                            reload()
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = Success,
                        uncheckedTrackColor = DarkCardBorder
                    )
                )
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = portText,
                onValueChange = { portText = it },
                label = { Text("Custom ADB Port (Default: 5555)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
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

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Apply Port & Restart",
                    onClick = {
                        val p = portText.toIntOrNull() ?: 5555
                        scope.launch {
                            portApplying = true
                            logMsg = AdbManager.setWirelessAdb(true, p)
                            reload()
                            portApplying = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = portApplying,
                    icon = Icons.Filled.Check,
                    containerColor = AccentBlue
                )

                LoadingOutlinedButton(
                    text = "Restart adbd",
                    onClick = {
                        scope.launch {
                            adbRestarting = true
                            logMsg = AdbManager.restartAdbDaemon()
                            reload()
                            adbRestarting = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = adbRestarting,
                    icon = Icons.Filled.Refresh
                )
            }

            Spacer(Modifier.height(8.dp))

            OutlinedButton(
                onClick = {
                    scope.launch {
                        stopApplying = true
                        logMsg = AdbManager.setWirelessAdb(false, status.port)
                        reload()
                        stopApplying = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                border = BorderStroke(1.dp, if (!status.isListening) Success else DarkCardBorder)
            ) {
                Icon(
                    Icons.Filled.PowerOff,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                    tint = if (!status.isListening) Success else Warning
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    if (!status.isListening) "✓ Stock USB-Only Mode Active" else "Revert to Stock USB-Only Mode",
                    color = if (!status.isListening) Success else Warning
                )
            }
        }

        SectionCard(
            title = "🔌 ADB over Ethernet Cable",
            icon = Icons.Filled.SettingsEthernet,
            subtitle = "Direct ultra-low latency debugging over USB-to-Ethernet adapter",
            badge = {
                StatusPill(
                    label = if (status.ethernetAdbReady) "ETH ADB READY" else if (isEthAdbEnabled) "ETH NOT READY" else "ETH ADB OFF",
                    active = status.ethernetAdbReady,
                    activeColor = AccentCyan,
                    inactiveColor = TextSecondary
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
                        "Ethernet Port 5555 Firewall Unblock",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        "Enables the Ethernet firewall path and verifies eth0 has an address. The ADB listener and firewall status are shown below.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                }
                Spacer(Modifier.width(10.dp))
                Switch(
                    checked = isEthAdbEnabled,
                    onCheckedChange = { enabled ->
                        UsbEthManager.setAdbEthernetEnabled(context, enabled)
                        isEthAdbEnabled = enabled
                        scope.launch {
                            if (enabled) {
                                logMsg = UsbEthManager.ensureAdbOverEthernet()
                            } else {
                                logMsg = "Ethernet ADB disabled."
                            }
                            reload()
                        }
                    },
                    colors = SwitchDefaults.colors(
                        checkedThumbColor = Color.White,
                        checkedTrackColor = AccentCyan
                    )
                )
            }
        }

        // 3. 1-Click Connection Endpoints & PC Helper
        SectionCard(
            title = "🔗 PC Connect Commands (1-Click Copy)",
            icon = Icons.Filled.ContentCopy,
            subtitle = "Tap any command to copy directly to clipboard for your PC terminal"
        ) {
            // Wi-Fi Connection Snippet
            if (status.wlanIp != "Not connected") {
                val cmd = "adb connect ${status.wlanIp}:${status.port}"
                AdbCommandCopyTile(
                    title = "Wi-Fi ADB Connection",
                    command = cmd,
                    ip = status.wlanIp,
                    onCopy = { copyToClipboard(cmd, "Wi-Fi ADB connect command") }
                )
                Spacer(Modifier.height(6.dp))
            }

            // Ethernet Connection Snippet
            if (status.ethIp != "Not connected") {
                val cmd = "adb connect ${status.ethIp}:${status.port}"
                AdbCommandCopyTile(
                    title = "Ethernet ADB Connection · ${status.ethInterface}",
                    command = cmd,
                    ip = status.ethIp,
                    onCopy = { copyToClipboard(cmd, "Ethernet ADB connect command") }
                )
                Spacer(Modifier.height(6.dp))
            }

            // Hotspot Connection Snippet
            if (status.hotspotIp != "Not active") {
                val cmd = "adb connect ${status.hotspotIp}:${status.port}"
                AdbCommandCopyTile(
                    title = "Hotspot ADB Connection · ${status.hotspotInterface}",
                    command = cmd,
                    ip = status.hotspotIp,
                    onCopy = { copyToClipboard(cmd, "Hotspot ADB connect command") }
                )
                Spacer(Modifier.height(6.dp))
            }

            if (status.usbIp != "Not connected") {
                val cmd = "adb connect ${status.usbIp}:${status.port}"
                AdbCommandCopyTile(
                    title = "USB/RNDIS Network ADB",
                    command = cmd,
                    ip = "${status.usbInterface}: ${status.usbIp}",
                    onCopy = { copyToClipboard(cmd, "USB/RNDIS ADB connect command") }
                )
                Spacer(Modifier.height(6.dp))
            }

            // Standard adb devices
            AdbCommandCopyTile(
                title = "Check Connected ADB Devices",
                command = "adb devices -l",
                ip = "${status.activeConnections} active clients",
                onCopy = { copyToClipboard("adb devices -l", "adb devices command") }
            )

            Spacer(Modifier.height(6.dp))

            InfoRow("ADB listener", if (status.listenerOnAllInterfaces) "Network-wide on port ${status.port}" else if (status.isListening) "Local-only on port ${status.port}" else "Not listening")
            InfoRow("Wi-Fi interface", if (status.wifiAdbReady) "Ready · ${status.wlanIp}" else "Not ready")
            InfoRow("Hotspot interface", if (status.hotspotAdbReady) "Ready · ${status.hotspotInterface} ${status.hotspotIp}" else "Not ready")
            InfoRow("Ethernet interface", if (status.ethernetAdbReady) "Ready · ${status.ethInterface} ${status.ethIp}" else "Not ready")
            InfoRow("USB cable debugging", if (status.usbAdbEnabled) "Enabled" else "Disabled")
            InfoRow("USB/RNDIS network", if (status.usbTetherAdbReady) "Ready · ${status.usbInterface} ${status.usbIp}" else "No active USB/RNDIS network")
            InfoRow("Active Established Connections", "${status.activeConnections} active clients")
        }

        // 4. Shizuku Privileged Service Integration
        SectionCard(
            title = "🚀 Shizuku Privilege Service",
            icon = Icons.Filled.Security
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Shizuku Privilege Manager",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = TextPrimary
                    )
                    Text(
                        if (status.shizukuRunning) "Active (moe.shizuku.privileged.api running)" else "Inactive (tap to start via adb)",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (status.shizukuRunning) Success else TextSecondary
                    )
                }
                ActionButton(
                    text = "Start Shizuku",
                    onClick = {
                        scope.launch {
                            logMsg = AdbManager.startShizuku()
                            reload()
                        }
                    },
                    containerColor = AccentPurple,
                    icon = Icons.Filled.Bolt
                )
            }
        }

        SectionCard(
            title = "⚡ ADB & Shell Command Runner",
            icon = Icons.Filled.Terminal,
            subtitle = "Execute instant diagnostic commands directly with root privilege"
        ) {
            Text(
                "Quick Diagnostic Shell Commands:",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(6.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LoadingOutlinedButton(
                    text = "Top CPU",
                    onClick = {
                        scope.launch {
                            cmdRunning = true
                            cmdOutput = withContext(Dispatchers.IO) {
                                RootShell.run("top -b -n 1 -m 8").stdout
                            }
                            cmdRunning = false
                        }
                    },
                    modifier = Modifier.weight(1f)
                )

                LoadingOutlinedButton(
                    text = "IP Ifaces",
                    onClick = {
                        scope.launch {
                            cmdRunning = true
                            cmdOutput = withContext(Dispatchers.IO) {
                                RootShell.run("ip -br addr show").stdout
                            }
                            cmdRunning = false
                        }
                    },
                    modifier = Modifier.weight(1f)
                )

                LoadingOutlinedButton(
                    text = "Routes",
                    onClick = {
                        scope.launch {
                            cmdRunning = true
                            cmdOutput = withContext(Dispatchers.IO) {
                                RootShell.run("ip route show").stdout
                            }
                            cmdRunning = false
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(6.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LoadingOutlinedButton(
                    text = "Netstat 5555",
                    onClick = {
                        scope.launch {
                            cmdRunning = true
                            cmdOutput = withContext(Dispatchers.IO) {
                                RootShell.run("netstat -tuln | grep 5555 || echo 'No listeners on 5555'").stdout
                            }
                            cmdRunning = false
                        }
                    },
                    modifier = Modifier.weight(1f)
                )

                LoadingOutlinedButton(
                    text = "Ping 8.8.8.8",
                    onClick = {
                        scope.launch {
                            cmdRunning = true
                            cmdOutput = withContext(Dispatchers.IO) {
                                RootShell.run("ping -c 3 8.8.8.8").stdout
                            }
                            cmdRunning = false
                        }
                    },
                    modifier = Modifier.weight(1f)
                )

                LoadingOutlinedButton(
                    text = "Dmesg Net",
                    onClick = {
                        scope.launch {
                            cmdRunning = true
                            cmdOutput = withContext(Dispatchers.IO) {
                                RootShell.run("dmesg | grep -iE 'eth0|swlan|rmnet' | tail -15").stdout
                            }
                            cmdRunning = false
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(10.dp))

            // Custom Shell Command Input
            OutlinedTextField(
                value = customCommand,
                onValueChange = { customCommand = it },
                label = { Text("Run Custom Command (Root)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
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

            ActionButton(
                text = if (cmdRunning) "Executing..." else "Run Command as Root",
                onClick = {
                    if (customCommand.isNotBlank()) {
                        scope.launch {
                            cmdRunning = true
                            cmdOutput = withContext(Dispatchers.IO) {
                                RootShell.run(customCommand).stdout
                            }
                            cmdRunning = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                isLoading = cmdRunning,
                containerColor = AccentBlue,
                icon = Icons.Filled.PlayArrow
            )

            if (cmdOutput.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Color(0xFF0D1117),
                    border = BorderStroke(1.dp, DarkCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        cmdOutput,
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
}

@Composable
private fun AdbCommandCopyTile(
    title: String,
    command: String,
    ip: String = "",
    onCopy: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = DarkPanel,
        border = BorderStroke(1.dp, DarkCardBorder),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                    if (ip.isNotBlank()) {
                        Spacer(Modifier.width(6.dp))
                        Text("($ip)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }
                Spacer(Modifier.height(2.dp))
                Text(command, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = AccentCyan)
            }
            IconButton(onClick = onCopy) {
                Icon(Icons.Filled.ContentCopy, contentDescription = "Copy command", tint = AccentBlue, modifier = Modifier.size(18.dp))
            }
        }
    }
}
