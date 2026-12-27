package com.galaxynetmaster.ui

import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.galaxynetmaster.RootShell
import com.galaxynetmaster.service.MasterForegroundService
import com.galaxynetmaster.ui.components.StatusDot
import com.galaxynetmaster.ui.screens.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class SuiteCategory(val title: String, val icon: ImageVector) {
    DASHBOARD("Home", Icons.Filled.Dashboard),
    PERFORMANCE("Perf", Icons.Filled.Bolt),
    CELLULAR("Cellular", Icons.Filled.SignalCellularAlt),
    CONNECTIVITY("Network", Icons.Filled.Wifi),
    SYSTEM_TOOLS("Tools", Icons.Filled.Build)
}

data class NavItem(
    val label: String,
    val icon: ImageVector,
    val route: String,
    val category: SuiteCategory
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalaxyNetMasterApp(onBackgroundMonitorToggle: (Boolean) -> Unit) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    val navItems = listOf(
        // Suite 0: Overview / Command Center
        NavItem("Overview", Icons.Filled.Dashboard, "dashboard", SuiteCategory.DASHBOARD),

        // Suite 1: Performance & Kernel
        NavItem("Perf Master", Icons.Filled.Bolt, "perf", SuiteCategory.PERFORMANCE),
        NavItem("Kernel Tuning", Icons.Filled.Memory, "kernel", SuiteCategory.PERFORMANCE),
        NavItem("Kernel Features", Icons.Filled.Info, "kernel_features", SuiteCategory.PERFORMANCE),
        NavItem("IPC Namespace", Icons.Filled.Terminal, "ipc", SuiteCategory.PERFORMANCE),
        NavItem("Wake & Sleep", Icons.Filled.PowerSettingsNew, "wake", SuiteCategory.PERFORMANCE),

        // Suite 2: Cellular & Radio
        NavItem("Modem Status", Icons.Filled.SignalCellularAlt, "modem", SuiteCategory.CELLULAR),
        NavItem("5G Bands", Icons.Filled.NetworkCell, "bands", SuiteCategory.CELLULAR),
        NavItem("Carrier & NVRAM", Icons.Filled.Tune, "carrier_nvram", SuiteCategory.CELLULAR),
        NavItem("IMS / VoLTE", Icons.Filled.Call, "ims", SuiteCategory.CELLULAR),

        // Suite 3: Connectivity & Routing
        NavItem("Wi-Fi Client", Icons.Filled.Wifi, "wifi", SuiteCategory.CONNECTIVITY),
        NavItem("Wireless Hotspot", Icons.Filled.Whatshot, "hotspot", SuiteCategory.CONNECTIVITY),
        NavItem("Wired Tether", Icons.Filled.Cable, "wired_tether", SuiteCategory.CONNECTIVITY),
        NavItem("USB Ethernet", Icons.Filled.SettingsEthernet, "ethernet", SuiteCategory.CONNECTIVITY),
        NavItem("Packet & QoS", Icons.Filled.SportsEsports, "packet_opt", SuiteCategory.CONNECTIVITY),
        NavItem("Net Tools", Icons.Filled.Lan, "net_tools", SuiteCategory.CONNECTIVITY),

        // Suite 4: System Tools
        NavItem("ADB Master", Icons.Filled.Usb, "adb", SuiteCategory.SYSTEM_TOOLS),
        NavItem("USB Boot Media", Icons.Filled.Usb, "usb_boot_media", SuiteCategory.SYSTEM_TOOLS),
        NavItem("Audio Bridge", Icons.Filled.GraphicEq, "audio_bridge", SuiteCategory.SYSTEM_TOOLS),
        NavItem("Battery ACC", Icons.Filled.BatteryChargingFull, "battery", SuiteCategory.SYSTEM_TOOLS),
        NavItem("Secret Codes", Icons.Filled.Dialpad, "secret", SuiteCategory.SYSTEM_TOOLS),
        NavItem("Advanced AT", Icons.Filled.Build, "advanced", SuiteCategory.SYSTEM_TOOLS)
    )

    var currentCategory by remember { mutableStateOf(SuiteCategory.DASHBOARD) }
    var selectedRoute by remember { mutableStateOf("dashboard") }
    var showPowerDialog by remember { mutableStateOf(false) }
    var isServiceActive by remember { mutableStateOf(MasterForegroundService.isMonitorEnabled(context)) }
    var powerActionRunning by remember { mutableStateOf(false) }

    LifecycleAwareEffect(Unit) {
        while (true) {
            isServiceActive = MasterForegroundService.isMonitorEnabled(context)
            delay(2000)
        }
    }

    val currentSubItems = remember(currentCategory) {
        navItems.filter { it.category == currentCategory }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text("Galaxy Net Master", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                                Spacer(Modifier.width(6.dp))
                                Surface(
                                    color = AccentBlue.copy(alpha = 0.15f),
                                    shape = RoundedCornerShape(4.dp),
                                    border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.3f))
                                ) {
                                    Text(
                                        "PRO 5G",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AccentBlue,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 9.sp,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            Text("SM-M326B • MT6853 Dimensity 720", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                    },
                    actions = {
                        var rootOk by remember { mutableStateOf(false) }
                        LaunchedEffect(Unit) {
                            withContext(Dispatchers.IO) {
                                rootOk = RootShell.isRootAvailable()
                            }
                        }

                        // Root Status Pill
                        Surface(
                            shape = RoundedCornerShape(20.dp),
                            color = if (rootOk) Success.copy(alpha = 0.12f) else ErrorColor.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, if (rootOk) Success.copy(alpha = 0.4f) else ErrorColor.copy(alpha = 0.4f)),
                            modifier = Modifier.padding(end = 4.dp)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                StatusDot(active = rootOk, color = if (rootOk) Success else ErrorColor, size = 6)
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    if (rootOk) "ROOT" else "NO ROOT",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (rootOk) Success else ErrorColor
                                )
                            }
                        }

                        // Optional silent background monitor toggle
                        IconButton(
                            onClick = {
                                val enabled = !isServiceActive
                                isServiceActive = enabled
                                onBackgroundMonitorToggle(enabled)
                            }
                        ) {
                            Icon(
                                imageVector = if (isServiceActive) Icons.Filled.NotificationsActive else Icons.Filled.NotificationsNone,
                                contentDescription = if (isServiceActive) "Stop silent background monitor" else "Enable silent background monitor",
                                tint = if (isServiceActive) Success else TextSecondary,
                                modifier = Modifier.size(20.dp)
                            )
                        }

                        // Power & Reboot Menu
                        IconButton(onClick = { showPowerDialog = true }) {
                            Icon(
                                imageVector = Icons.Filled.PowerSettingsNew,
                                contentDescription = "Quick Power Menu",
                                tint = AccentRed,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(containerColor = DarkPanel)
                )

                // Sub-feature Segmented Pill Bar (Rendered if suite contains multiple sub-screens)
                if (currentSubItems.size > 1) {
                    Surface(
                        color = DarkPanel,
                        modifier = Modifier.fillMaxWidth(),
                        border = BorderStroke(1.dp, DarkCardBorder.copy(alpha = 0.5f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            currentSubItems.forEach { item ->
                                val isSelected = selectedRoute == item.route
                                Surface(
                                    onClick = { selectedRoute = item.route },
                                    shape = RoundedCornerShape(20.dp),
                                    color = if (isSelected) AccentBlue.copy(alpha = 0.16f) else DarkCard,
                                    border = BorderStroke(
                                        1.dp,
                                        if (isSelected) AccentBlue.copy(alpha = 0.6f) else DarkCardBorder
                                    ),
                                    modifier = Modifier.height(34.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(
                                            item.icon,
                                            contentDescription = null,
                                            modifier = Modifier.size(15.dp),
                                            tint = if (isSelected) AccentBlue else TextSecondary
                                        )
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            item.label,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                            color = if (isSelected) AccentBlue else TextSecondary
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        bottomBar = {
            NavigationBar(
                containerColor = DarkPanel,
                tonalElevation = 0.dp,
                modifier = Modifier
                    .navigationBarsPadding()
                    .border(BorderStroke(1.dp, DarkCardBorder.copy(alpha = 0.4f)))
            ) {
                SuiteCategory.values().forEach { cat ->
                    val isCatSelected = currentCategory == cat
                    NavigationBarItem(
                        selected = isCatSelected,
                        onClick = {
                            currentCategory = cat
                            val firstItem = navItems.firstOrNull { it.category == cat }
                            if (firstItem != null) {
                                selectedRoute = firstItem.route
                            }
                        },
                        icon = { Icon(cat.icon, contentDescription = cat.title, modifier = Modifier.size(22.dp)) },
                        label = {
                            Text(
                                cat.title,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isCatSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1
                            )
                        },
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = Color.Black,
                            selectedTextColor = AccentBlue,
                            indicatorColor = AccentBlue,
                            unselectedIconColor = TextSecondary,
                            unselectedTextColor = TextSecondary
                        )
                    )
                }
            }
        },
        containerColor = DarkBg
    ) { padding ->
        Box(modifier = Modifier.padding(padding)) {
            when (selectedRoute) {
                "dashboard" -> DashboardScreen(onBackgroundMonitorToggle)
                "perf" -> PerformanceScreen()
                "kernel" -> KernelMasterScreen()
                "kernel_features" -> KernelFeaturesScreen()
                "ipc" -> IpcNamespaceScreen()
                "wake" -> WakeSleepScreen()
                "modem" -> ModemStatusScreen()
                "bands" -> BandControlScreen()
                "carrier_nvram" -> CarrierNvramScreen()
                "ims" -> ImsScreen()
                "wifi" -> WifiScreen()
                "hotspot" -> HotspotScreen()
                "wired_tether" -> WiredTetherScreen()
                "ethernet" -> EthernetScreen()
                "packet_opt" -> PacketOptimizerScreen()
                "net_tools" -> NetworkScreen()
                "battery" -> BatteryAccScreen()
                "adb" -> AdbDaemonScreen()
                "usb_boot_media" -> UsbBootMediaScreen()
                "audio_bridge" -> AudioBridgeScreen { destination ->
                    navItems.firstOrNull { it.route == destination }?.let { target ->
                        currentCategory = target.category
                        selectedRoute = target.route
                    }
                }
                "secret" -> SecretCodesScreen()
                "advanced" -> AdvancedScreen()
            }
        }
    }

    // Quick Root Power Menu Modal Dialog
    if (showPowerDialog) {
        AlertDialog(
            onDismissRequest = { if (!powerActionRunning) showPowerDialog = false },
            title = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.PowerSettingsNew, contentDescription = null, tint = AccentRed)
                    Spacer(Modifier.width(8.dp))
                    Text("⚡ Quick Root Power Controls", style = MaterialTheme.typography.titleMedium, color = TextPrimary)
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Execute instant kernel power actions and subsystem restarts directly via Magisk su:",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )

                    Spacer(Modifier.height(4.dp))

                    // 1. Soft Reboot (Zygote)
                    PowerMenuButton(
                        icon = Icons.Filled.Refresh,
                        title = "Soft Reboot (Restart SystemUI & Apps)",
                        subtitle = "Rapid restart without full kernel reboot (~5s)",
                        color = BlueAccent
                    ) {
                        powerActionRunning = true
                        coroutineScope.launch {
                            withContext(Dispatchers.IO) {
                                RootShell.run("setprop ctl.restart zygote || pkill -9 -f system_server")
                            }
                            showPowerDialog = false
                            powerActionRunning = false
                        }
                    }

                    // 2. Full Reboot
                    PowerMenuButton(
                        icon = Icons.Filled.PowerSettingsNew,
                        title = "Reboot Device",
                        subtitle = "Standard clean kernel shutdown and restart",
                        color = AccentRed
                    ) {
                        powerActionRunning = true
                        coroutineScope.launch {
                            withContext(Dispatchers.IO) {
                                RootShell.run("svc power reboot || reboot")
                            }
                            showPowerDialog = false
                            powerActionRunning = false
                        }
                    }

                    // 3. Reboot Recovery (TWRP)
                    PowerMenuButton(
                        icon = Icons.Filled.Shield,
                        title = "Reboot to Recovery (TWRP)",
                        subtitle = "Boot directly into TWRP custom recovery",
                        color = AccentPurple
                    ) {
                        powerActionRunning = true
                        coroutineScope.launch {
                            withContext(Dispatchers.IO) {
                                RootShell.run("svc power reboot recovery || reboot recovery")
                            }
                            showPowerDialog = false
                            powerActionRunning = false
                        }
                    }

                    // 4. Reboot Bootloader / Download Mode
                    PowerMenuButton(
                        icon = Icons.Filled.Download,
                        title = "Reboot to Download / Odin Mode",
                        subtitle = "Boot into Samsung Odin download mode",
                        color = Warning
                    ) {
                        powerActionRunning = true
                        coroutineScope.launch {
                            withContext(Dispatchers.IO) {
                                RootShell.run("svc power reboot download || reboot bootloader || reboot download")
                            }
                            showPowerDialog = false
                            powerActionRunning = false
                        }
                    }

                    // 5. Restart RIL / Cellular Modem
                    PowerMenuButton(
                        icon = Icons.Filled.SignalCellularAlt,
                        title = "Restart RIL / Modem Subsystem",
                        subtitle = "Flushes cellular stack without rebooting phone",
                        color = Success
                    ) {
                        powerActionRunning = true
                        coroutineScope.launch {
                            withContext(Dispatchers.IO) {
                                RootShell.run("setprop ctl.restart ril-daemon || killall -9 rild; svc data disable; sleep 1; svc data enable")
                            }
                            Toast.makeText(context, "Modem RIL restarted successfully", Toast.LENGTH_SHORT).show()
                            showPowerDialog = false
                            powerActionRunning = false
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = { showPowerDialog = false },
                    enabled = !powerActionRunning
                ) {
                    Text("Dismiss", color = TextSecondary)
                }
            },
            containerColor = DarkCard,
            shape = RoundedCornerShape(16.dp)
        )
    }
}

@Composable
private fun PowerMenuButton(
    icon: ImageVector,
    title: String,
    subtitle: String,
    color: Color,
    onClick: () -> Unit
) {
    Surface(
        onClick = onClick,
        color = DarkPanel,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
        }
    }
}
