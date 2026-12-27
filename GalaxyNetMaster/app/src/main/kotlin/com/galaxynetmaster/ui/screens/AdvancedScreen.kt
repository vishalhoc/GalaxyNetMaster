package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.*
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.platform.LocalContext
import com.galaxynetmaster.BandLockManager
import com.galaxynetmaster.MagiskCompanionManager
import com.galaxynetmaster.RootShell
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun AdvancedScreen() {
    val coroutineScope = rememberCoroutineScope()
    var tabIndex by remember { mutableStateOf(0) }
    val tabs = listOf("Magisk Companion", "System Dumps", "Radio Props", "AT Modem Shell")

    Column(modifier = Modifier.fillMaxSize()) {
        TabRow(
            selectedTabIndex = tabIndex,
            containerColor = DarkPanel,
            indicator = { tabPositions ->
                if (tabIndex < tabPositions.size) {
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[tabIndex]),
                        color = AccentRed
                    )
                }
            }
        ) {
            tabs.forEachIndexed { index, title ->
                Tab(
                    selected = tabIndex == index,
                    onClick = { tabIndex = index },
                    text = { Text(title, style = MaterialTheme.typography.labelMedium) },
                    selectedContentColor = AccentRed,
                    unselectedContentColor = TextSecondary
                )
            }
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(12.dp)
        ) {
            when (tabIndex) {
                0 -> MagiskCompanionTab(coroutineScope)
                1 -> SystemTab(coroutineScope)
                2 -> PropsTab(coroutineScope)
                3 -> AtShellTab(coroutineScope)
            }
        }
    }
}

@Composable
fun SystemTab(coroutineScope: kotlinx.coroutines.CoroutineScope) {
    var cmd by remember { mutableStateOf("") }
    var out by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionCard("⚡ Quick Diagnostics Dumps") {
            Text(
                "Tap a diagnostic dump below to execute root-level Android subsystem query:",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    "dumpsys phone", "dumpsys ims", "dumpsys carrier_config",
                    "dumpsys wifi", "dumpsys tethering", "cat /proc/cpuinfo"
                ).forEach { c ->
                    AssistChip(
                        onClick = {
                            running = true
                            coroutineScope.launch {
                                out = RootShell.run(c).output
                                running = false
                            }
                        },
                        label = { Text(c, style = MaterialTheme.typography.labelSmall) },
                        colors = AssistChipDefaults.assistChipColors(
                            containerColor = DarkPanel,
                            labelColor = TextPrimary
                        )
                    )
                }
            }
        }

        SectionCard("💻 Custom Root Shell Command") {
            OutlinedTextField(
                value = cmd,
                onValueChange = { cmd = it },
                label = { Text("Command (e.g. ifconfig, getprop, ip route)") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentRed,
                    unfocusedBorderColor = DarkPanel,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                )
            )
            Spacer(Modifier.height(8.dp))
            ActionButton(
                text = "Run Root Command",
                onClick = {
                    if (cmd.isNotBlank()) {
                        running = true
                        coroutineScope.launch {
                            out = RootShell.run(cmd).output
                            running = false
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                enabled = cmd.isNotBlank(),
                isLoading = running,
                icon = Icons.Filled.PlayArrow,
                containerColor = AccentRed
            )
        }

        if (out.isNotBlank()) {
            SectionCard("📋 Shell Output") {
                OutputText(out)
            }
        }
    }
}

@Composable
fun PropsTab(coroutineScope: kotlinx.coroutines.CoroutineScope) {
    val propsList = listOf(
        "persist.vendor.radio.volte_enabled",
        "persist.vendor.radio.wfc_enabled",
        "persist.vendor.radio.vonr_enabled",
        "persist.vendor.radio.endc_enabled",
        "persist.vendor.radio.nr_sa_mode",
        "persist.vendor.radio.nr_nsa_mode",
        "ro.boot.hardware",
        "ro.build.version.release",
        "gsm.version.baseband"
    )

    var propValues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
    var reading by remember { mutableStateOf(false) }

    fun readAllProps() {
        reading = true
        coroutineScope.launch {
            val map = mutableMapOf<String, String>()
            propsList.forEach { p ->
                map[p] = RootShell.getProp(p).ifBlank { "(empty / not set)" }
            }
            propValues = map
            reading = false
        }
    }

    LaunchedEffect(Unit) {
        readAllProps()
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionCard("🔧 Radio & Kernel System Properties") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Hardware & RIL Configuration Props", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                IconButton(onClick = { readAllProps() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = AccentRed)
                }
            }
            Spacer(Modifier.height(8.dp))

            if (reading) {
                LoadingBox()
            } else {
                propsList.forEach { p ->
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 3.dp),
                        color = DarkPanel,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Column(modifier = Modifier.padding(10.dp)) {
                            Text(p, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = BlueAccent)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                propValues[p] ?: "Loading...",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                                color = TextPrimary
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AtShellTab(coroutineScope: kotlinx.coroutines.CoroutineScope) {
    var cmd by remember { mutableStateOf("AT") }
    var out by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionCard("📟 Direct AT Modem Interface") {
            Text(
                "Uses single-fd static at_cmd helper on /dev/ttyC_AT (zero double-open hangs). Note: stock SM-M326B MD1 firmware does not serve CCCI_AT channel 258/259, so use *#2263# / *#0011# in Cellular → 5G Bands for real modem control.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))

            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf("AT", "AT+CGMI", "AT+CGMM", "AT+CGMR", "AT+CSQ", "AT+COPS?").forEach { preset ->
                    AssistChip(
                        onClick = { cmd = preset },
                        label = { Text(preset, style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace) },
                        colors = AssistChipDefaults.assistChipColors(containerColor = DarkPanel, labelColor = TextPrimary)
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            OutlinedTextField(
                value = cmd,
                onValueChange = { cmd = it },
                label = { Text("AT Command") },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                textStyle = MaterialTheme.typography.bodyMedium.copy(fontFamily = FontFamily.Monospace),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = AccentRed,
                    unfocusedBorderColor = DarkPanel,
                    focusedTextColor = TextPrimary,
                    unfocusedTextColor = TextPrimary
                )
            )

            Spacer(Modifier.height(8.dp))

            ActionButton(
                text = "Send AT Command",
                onClick = {
                    running = true
                    coroutineScope.launch {
                        val atRes = BandLockManager.sendAtCommand(cmd)
                        out = if (atRes.response.isNotBlank()) atRes.response else "Modem returned empty response (Status: ${atRes.summary()})"
                        running = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                isLoading = running,
                icon = Icons.Filled.Terminal,
                containerColor = AccentRed
            )
        }

        if (out.isNotBlank()) {
            SectionCard("📋 Modem Response") {
                OutputText(out)
            }
        }
    }
}

@Composable
fun MagiskCompanionTab(coroutineScope: kotlinx.coroutines.CoroutineScope) {
    val context = LocalContext.current
    var status by remember { mutableStateOf<com.galaxynetmaster.CompanionModuleStatus?>(null) }
    var startupScriptStatus by remember { mutableStateOf<com.galaxynetmaster.StartupScriptStatus?>(null) }
    var startupScriptsBusy by remember { mutableStateOf(false) }
    var startupScriptsMessage by remember { mutableStateOf("") }
    var actionLog by remember { mutableStateOf("") }
    var running by remember { mutableStateOf(false) }

    fun refresh() {
        coroutineScope.launch {
            status = MagiskCompanionManager.getStatus()
            startupScriptStatus = com.galaxynetmaster.StartupScriptManager.getStatus()
        }
    }

    LaunchedEffect(Unit) {
        refresh()
    }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        SectionCard("🛡️ Magisk Companion Module Ecosystem") {
            Text(
                "Unified hardware root module (SM-M326B) containing all boot services, busybox, keylayouts, and network policies.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(10.dp))

            val currentStatus = status
            if (currentStatus == null) {
                LoadingBox()
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Column {
                        Text("Module Status:", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Text(
                            if (currentStatus.isInstalled) "INSTALLED (${currentStatus.installedVersion})" else "NOT INSTALLED",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (currentStatus.isInstalled) Success else ErrorColor
                        )
                    }
                    Column(horizontalAlignment = Alignment.End) {
                        Text("Active State:", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Text(
                            if (currentStatus.isEnabled) "ACTIVE ✓" else "DISABLED",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (currentStatus.isEnabled) Success else ErrorColor
                        )
                    }
                }

                Spacer(Modifier.height(8.dp))
                HorizontalDivider(color = DarkCardBorder)
                Spacer(Modifier.height(8.dp))

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Embedded Core BusyBox:", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                    Text(
                        if (currentStatus.isBusyBoxAvailable) "Ready (arm64)" else "Missing",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = if (currentStatus.isBusyBoxAvailable) Success else ErrorColor
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Wake Master Guardian Daemon:", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                    Text(
                        if (currentStatus.isWakeMasterAvailable) "Armed ✓" else "Standby",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = if (currentStatus.isWakeMasterAvailable) Success else BlueAccent
                    )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text("Android Ethernet tether service:", style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                    Text(
                        if (currentStatus.isServiceRunning) "Native tethering active" else "Waiting for a tethered link",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = if (currentStatus.isServiceRunning) Success else BlueAccent
                    )
                }
            }
        }

        StartupScriptControlsCard(
            status = startupScriptStatus,
            busy = startupScriptsBusy,
            message = startupScriptsMessage,
            onToggle = { key, enabled ->
                startupScriptsBusy = true
                coroutineScope.launch {
                    startupScriptsMessage = com.galaxynetmaster.StartupScriptManager.setEnabled(key, enabled)
                    startupScriptStatus = com.galaxynetmaster.StartupScriptManager.getStatus()
                    startupScriptsBusy = false
                }
            }
        )

        SectionCard("⚡ Fresh Flash & ROM Reset Recovery Actions") {
            Text(
                "If you factory reset, re-flash your ROM, or update Magisk, use these 1-tap actions to restore full companion functionality without using a PC:",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(10.dp))

            ActionButton(
                text = "1-Tap Install / Update Magisk Module (Direct Root)",
                onClick = {
                    running = true
                    coroutineScope.launch {
                        actionLog = "Installing bundled galaxy_suite_companion.zip via magisk CLI...\n"
                        val result = MagiskCompanionManager.installBundledModule(context)
                        actionLog += result
                        refresh()
                        running = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                isLoading = running,
                icon = Icons.Filled.PlayArrow,
                containerColor = AccentRed
            )

            Spacer(Modifier.height(8.dp))

            ActionButton(
                text = "Export Magisk Module ZIP to /sdcard/Download",
                onClick = {
                    coroutineScope.launch {
                        val exportRes = MagiskCompanionManager.exportZipToDownloads(context)
                        actionLog = exportRes
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                isLoading = false,
                icon = Icons.Filled.Refresh,
                containerColor = DarkCard
            )

            Spacer(Modifier.height(8.dp))

            ActionButton(
                text = "Re-arm Boot Scripts & Verify Hardware Permissions",
                onClick = {
                    coroutineScope.launch {
                        val out = RootShell.run("""
                            sh /data/adb/modules/galaxy_suite_companion/service.sh --rearm 2>&1
                            echo "✓ Master service sequence re-armed."
                        """.trimIndent()).output
                        actionLog = out
                        refresh()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                isLoading = false,
                icon = Icons.Filled.Refresh,
                containerColor = BlueAccent
            )
        }

        if (actionLog.isNotBlank()) {
            SectionCard("📋 Operation Log") {
                OutputText(actionLog)
            }
        }
    }
}

@Composable
private fun StartupScriptControlsCard(
    status: com.galaxynetmaster.StartupScriptStatus?,
    busy: Boolean,
    message: String,
    onToggle: (String, Boolean) -> Unit
) {
    SectionCard("🛠 Managed Startup Script Settings") {
        Text(
            "Exact-hash-matched scripts formerly outside Magisk are backed up and managed by the Companion module. Other service.d scripts are left untouched.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary
        )
        Spacer(Modifier.height(8.dp))
        if (status == null) {
            LoadingBox()
        } else if (!status.available) {
            Text(
                status.message.ifBlank { "Update the Companion module and reboot to enable these controls." },
                style = MaterialTheme.typography.bodySmall,
                color = Warning
            )
        } else {
            Text(
                "Watchdog shield: ${if (status.watchdogMigrated) "managed" else "not found"}  •  Router optimizer: ${if (status.optimizerMigrated) "managed" else "not found"}",
                style = MaterialTheme.typography.labelSmall,
                color = if (status.watchdogMigrated || status.optimizerMigrated) Success else TextSecondary
            )
            if (status.pendingActivation) {
                Text("Module update is staged. These profile values are saved now and activate after reboot.", style = MaterialTheme.typography.labelSmall, color = Warning)
            }
            Spacer(Modifier.height(6.dp))
            Text(
                "Changes save immediately and are used at the next boot. Turning a group off does not roll back values already written; some Android settings persist. Battery ACC and Wi-Fi Turbo remain managed by their own app controls.",
                style = MaterialTheme.typography.bodySmall,
                color = Warning
            )
            Spacer(Modifier.height(8.dp))
            com.galaxynetmaster.StartupScriptManager.options.forEach { option ->
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(option.title, style = MaterialTheme.typography.bodyMedium, color = TextPrimary)
                        Text(option.description, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                    Switch(
                        checked = status.enabledGroups[option.key] == true,
                        enabled = !busy,
                        onCheckedChange = { onToggle(option.key, it) }
                    )
                }
                HorizontalDivider(color = DarkCardBorder)
            }
        }
        if (message.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(message, style = MaterialTheme.typography.bodySmall, color = AccentCyan)
        }
    }
}
