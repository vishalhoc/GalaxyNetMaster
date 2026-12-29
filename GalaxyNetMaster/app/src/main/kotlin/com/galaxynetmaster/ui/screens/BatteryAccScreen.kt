package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.galaxynetmaster.BatteryAccManager
import com.galaxynetmaster.BatteryInfo
import com.galaxynetmaster.ui.LifecycleAwareEffect
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun BatteryAccScreen() {
    val scope = rememberCoroutineScope()
    var info by remember { mutableStateOf(BatteryInfo()) }
    var pauseSlider by remember { mutableStateOf(85f) }
    var resumeSlider by remember { mutableStateOf(60f) }
    var accEnabled by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var limitsApplying by remember { mutableStateOf(false) }
    var logMsg by remember { mutableStateOf("") }
    var initialized by remember { mutableStateOf(false) }
    var showFastChargeConfirmation by remember { mutableStateOf(false) }

    val reload = {
        scope.launch {
            loading = true
            val bInfo = BatteryAccManager.getBatteryInfo()
            info = bInfo
            pauseSlider = bInfo.pauseCapacity.toFloat().coerceIn(50f, 100f)
            resumeSlider = bInfo.resumeCapacity.toFloat().coerceIn(20f, 95f)
            accEnabled = bInfo.accEnabled
            loading = false
            initialized = true
        }
    }

    fun setFastCharge(enabled: Boolean) {
        scope.launch {
            limitsApplying = true
            try {
                logMsg = BatteryAccManager.setScreenOnFastCharge(enabled)
                info = BatteryAccManager.getBatteryInfo()
            } finally {
                limitsApplying = false
            }
        }
    }

    LaunchedEffect(Unit) { reload() }

    LifecycleAwareEffect(Unit) {
        while (true) {
            delay(6000)
            if (!limitsApplying) {
                val updated = BatteryAccManager.getBatteryInfo()
                info = updated
                accEnabled = updated.accEnabled
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Direct Wall Power / Bypass Glowing Callout Banner
        if (info.isBypass && info.plugged) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = AccentBlue.copy(alpha = 0.12f),
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.5.dp, AccentBlue.copy(alpha = 0.8f))
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(AccentBlue.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            Icons.Filled.Bolt,
                            contentDescription = null,
                            tint = AccentBlue,
                            modifier = Modifier.size(24.dp)
                        )
                    }
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            "DIRECT WALL POWER ACTIVE (HARDWARE BYPASS)",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = AccentBlue
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            "Motherboard is powered directly by charger (${info.chargerCurrentMa} mA / ${info.chargerPowerW}W). Battery is isolated at 0 mA with zero chemical wear and zero heat.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                    }
                }
            }
        }

        // Safety Shield Alert
        if (info.safetyShieldActive) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = Warning.copy(alpha = 0.12f),
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, Warning.copy(alpha = 0.5f))
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Shield, contentDescription = null, tint = Warning, modifier = Modifier.size(22.dp))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "Deep Drain Safety Shield Active: Battery at ${info.capacity}% (<= 15%). Cutoff and bypass are locked out to ensure safe recovery and prevent 0% bootloop.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Warning
                    )
                }
            }
        }

        // Feedback Card
        if (logMsg.isNotBlank()) {
            FeedbackCard(message = logMsg)
        }

        // Section 1: Fuel Gauge & Primary Status
        SectionCard(
            title = "Battery Fuel Gauge & Health",
            icon = Icons.Filled.BatteryChargingFull,
            badge = {
                StatusPill(
                    label = if (info.plugged) "CHARGER CONNECTED" else "ON BATTERY",
                    active = info.plugged,
                    activeColor = Success
                )
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "${info.capacity}%",
                        style = MaterialTheme.typography.displayMedium,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    val statusColor = when (info.status) {
                        "Charging" -> Success
                        "Discharging" -> ErrorColor
                        "Not charging", "Full" -> AccentBlue
                        else -> Warning
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(active = info.plugged, color = statusColor, size = 6)
                        Spacer(Modifier.width(6.dp))
                        Text(
                            "${info.status} • ${info.powerSource}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = statusColor,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Column(horizontalAlignment = Alignment.End) {
                    if (info.isDirectWallPower) {
                        StatusPill(label = "WALL BYPASS ✓", active = true, activeColor = AccentBlue)
                    } else if (info.accEnabled) {
                        StatusPill(label = "ACC ACTIVE", active = true, activeColor = AccentPurple)
                    }
                    Spacer(Modifier.height(4.dp))
                    Surface(
                        color = DarkPanel,
                        shape = RoundedCornerShape(8.dp),
                        border = BorderStroke(1.dp, DarkCardBorder)
                    ) {
                        Text(
                            "Health: ${info.health}",
                            style = MaterialTheme.typography.labelSmall,
                            color = Success,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            // Smooth Capacity Progress Bar
            LinearProgressIndicator(
                progress = { (info.capacity / 100f).coerceIn(0f, 1f) },
                color = when {
                    info.capacity > 30 -> Success
                    info.capacity > 15 -> Warning
                    else -> ErrorColor
                },
                trackColor = DarkPanel,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
            )

            Spacer(Modifier.height(12.dp))

            // Thermal & PMIC Info
            Surface(
                color = DarkPanel,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, DarkCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    horizontalArrangement = Arrangement.SpaceAround,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Cell Temp", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Text("${info.tempC} °C", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = TextPrimary)
                    }
                    Box(modifier = Modifier.width(1.dp).height(20.dp).background(DarkCardBorder))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Charger PMIC IC", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Text("${info.chargerTempC} °C", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = TextPrimary)
                    }
                    Box(modifier = Modifier.width(1.dp).height(20.dp).background(DarkCardBorder))
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("Cell Voltage", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Text("${info.batteryVoltageMv} mV", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = TextPrimary, fontFamily = FontFamily.Monospace)
                    }
                }
            }
        }

        // Section 2: Real-Time Power & Current Split Telemetry
        SectionCard(
            title = "Power & Current Split Telemetry",
            icon = Icons.Filled.ElectricMeter,
            subtitle = "Compares charger input, battery cell flow, and phone load in real time"
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Card 1: Wall Charger Input
                Surface(
                    modifier = Modifier.weight(1f),
                    color = DarkPanel,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Power, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("CHARGER", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = AccentBlue)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("${info.chargerCurrentMa} mA", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary, fontFamily = FontFamily.Monospace)
                        Text("${info.chargerVoltageMv} mV", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.height(4.dp))
                        Text("${info.chargerPowerW} Watts", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = AccentBlue)
                    }
                }

                // Card 2: Battery Cell Flow
                val batColor = when {
                    info.batteryCurrentMa > 50 -> Success
                    info.batteryCurrentMa < -50 -> ErrorColor
                    else -> AccentCyan
                }
                Surface(
                    modifier = Modifier.weight(1f),
                    color = DarkPanel,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, batColor.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.BatteryStd, contentDescription = null, tint = batColor, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("BATTERY", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = batColor)
                        }
                        Spacer(Modifier.height(6.dp))
                        val batSign = if (info.batteryCurrentMa > 0) "+" else ""
                        Text("$batSign${info.batteryCurrentMa} mA", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary, fontFamily = FontFamily.Monospace)
                        Text("${info.batteryVoltageMv} mV", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontFamily = FontFamily.Monospace)
                        Spacer(Modifier.height(4.dp))
                        val flowLabel = when {
                            info.batteryCurrentMa > 50 -> "Charging (${info.batteryPowerW}W)"
                            info.batteryCurrentMa < -50 -> "Discharge (${info.batteryPowerW}W)"
                            else -> "0W (Bypass)"
                        }
                        Text(flowLabel, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = batColor)
                    }
                }

                // Card 3: Phone Motherboard System
                Surface(
                    modifier = Modifier.weight(1f),
                    color = DarkPanel,
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(1.dp, AccentPurple.copy(alpha = 0.4f))
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Filled.Settings, contentDescription = null, tint = AccentPurple, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("PHONE", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = AccentPurple)
                        }
                        Spacer(Modifier.height(6.dp))
                        Text("${info.phoneCurrentMa} mA", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary, fontFamily = FontFamily.Monospace)
                        Text("SoC System Rail", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Spacer(Modifier.height(4.dp))
                        Text("${info.phonePowerW} Watts", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = AccentPurple)
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            InfoRow("Charger Input Mode", info.powerSource)
            InfoRow(
                "Power Routing",
                when {
                    info.isDirectWallPower -> "100% Direct Wall Power (Battery 0 mA)"
                    info.plugged && info.batteryCurrentMa > 50 -> "Wall Powers Phone + Charges Battery"
                    info.plugged -> "Wall Powers Phone (Trickle Idle)"
                    else -> "Battery Discharging (Internal Cell)"
                },
                valueColor = if (info.isDirectWallPower) AccentBlue else TextPrimary
            )
        }

        // Section 3: Hardware Battery Bypass Hook (Slate Mode World-Writable)
        SectionCard(
            title = "⚡ Hardware Battery Bypass Hook (Slate Mode)",
            icon = Icons.Filled.Bolt,
            subtitle = "Direct wall power hook built into custom kernel with stock Samsung fallback",
            badge = {
                StatusPill(
                    label = if (info.isBypass) "WALL BYPASS ACTIVE" else "STOCK SAMSUNG MODE",
                    active = info.isBypass,
                    activeColor = AccentBlue
                )
            }
        ) {
            Surface(
                color = DarkPanel,
                shape = RoundedCornerShape(12.dp),
                border = BorderStroke(1.dp, if (info.isBypass) AccentBlue.copy(alpha = 0.6f) else DarkCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Hardware Battery Bypass (Slate Mode)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            if (info.isBypass)
                                "ACTIVE: Phone runs 100% on USB Wall Power (OB Mode). Battery isolated at 0 mA (Zero heat & degradation)."
                            else
                                "OFF: Stock Samsung One UI Charging Management active (Protects 85% limit & 100% full cutoff).",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (info.isBypass) AccentBlue else TextSecondary
                        )
                    }
                    Switch(
                        checked = info.isBypass,
                        onCheckedChange = { enable ->
                            scope.launch {
                                limitsApplying = true
                                logMsg = BatteryAccManager.setPowerBypass(enable)
                                info = BatteryAccManager.getBatteryInfo()
                                limitsApplying = false
                            }
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = AccentBlue,
                            uncheckedTrackColor = DarkCardBorder
                        )
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            ActionButton(
                text = "Stop Bypass & Restore Stock Samsung Management",
                onClick = {
                    scope.launch {
                        limitsApplying = true
                        logMsg = BatteryAccManager.setPowerBypass(false)
                        info = BatteryAccManager.getBatteryInfo()
                        limitsApplying = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                isLoading = limitsApplying,
                icon = Icons.Filled.Restore,
                containerColor = DarkPanel
            )
        }

        // Section 3b: Fast Charging Screen-ON & Hardware Current Controls
        var selectedCurrentCap by remember { mutableStateOf(0) } // 0 = unconstrained
        SectionCard(
            title = "⚡ Screen-ON Fast Charging & Hardware Thermal Controls",
            icon = Icons.Filled.FlashOn,
            subtitle = "Prevent charging slowdown when screen is on & customize current limits"
        ) {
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
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Screen-ON High-Current Charging",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = TextPrimary
                        )
                        Text(
                            if (info.screenOnFastCharge) "Enabled · kernel policy flag is 1" else "Disabled · kernel policy flag is 0",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (info.screenOnFastCharge) Success else TextSecondary
                        )
                    }
                    Switch(
                        checked = info.screenOnFastCharge,
                        enabled = !limitsApplying && !loading,
                        onCheckedChange = { en ->
                            if (en) showFastChargeConfirmation = true else setFastCharge(false)
                        },
                        colors = SwitchDefaults.colors(
                            checkedThumbColor = Color.White,
                            checkedTrackColor = Success,
                            uncheckedTrackColor = DarkCardBorder
                        )
                    )
                }
            }

            Text(
                "This switch requests the kernel/OEM high-current policy; it does not force a fixed 15 W or 5 W rate. The charger, cable, battery temperature, and Samsung limits still decide actual current.",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )

            Spacer(Modifier.height(10.dp))

            Text("Hardware Charging Current Limit:", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            Spacer(Modifier.height(6.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                listOf(
                    0 to "Max (Uncapped)",
                    2000 to "2000 mA",
                    1500 to "1500 mA",
                    1000 to "1000 mA",
                    500 to "500 mA (Cool)"
                ).forEach { (mA, label) ->
                    val isSel = selectedCurrentCap == mA
                    FilterChip(
                        selected = isSel,
                        onClick = {
                            selectedCurrentCap = mA
                            scope.launch {
                                logMsg = BatteryAccManager.setChargingCurrentLimit(mA)
                                info = BatteryAccManager.getBatteryInfo()
                            }
                        },
                        modifier = Modifier.weight(1f),
                        label = {
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 10.sp,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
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

        // Section 4: ACC Smart Charging Controller
        SectionCard(
            title = "ACC Smart Charging Controller",
            icon = Icons.Filled.Tune,
            subtitle = "Set automated charging cut-off and resume limits"
        ) {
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
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Smart Charging Limiter", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text(
                            when {
                                !info.capacityControlAvailable -> "Unavailable: kernel charge controls are not writable"
                                accEnabled && info.capacity <= 15 -> "Safety override active; normal charging is temporarily allowed"
                                accEnabled -> "Active: kernel cutoff ${info.hardwareCapacityLimit}%; resume at ${info.resumeCapacity}%"
                                else -> "Disabled: stock Samsung charge limit"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (accEnabled && info.capacityControlAvailable) Success else if (!info.capacityControlAvailable) Warning else TextSecondary
                        )
                    }
                    Switch(
                        checked = accEnabled,
                        enabled = !limitsApplying && !loading && info.capacityControlAvailable,
                        onCheckedChange = { enable ->
                            limitsApplying = true
                            scope.launch {
                                try {
                                    val targetPause = pauseSlider.toInt()
                                    val targetResume = resumeSlider.toInt()
                                    logMsg = BatteryAccManager.setCapacityLimits(targetPause, targetResume, enable)
                                    val bInfo = BatteryAccManager.getBatteryInfo()
                                    info = bInfo
                                    accEnabled = bInfo.accEnabled
                                    pauseSlider = bInfo.pauseCapacity.toFloat().coerceIn(50f, 100f)
                                    resumeSlider = bInfo.resumeCapacity.toFloat().coerceIn(20f, 95f)
                                } finally {
                                    limitsApplying = false
                                }
                            }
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

            // Cutoff Slider
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Charge Cutoff Limit", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Text("${pauseSlider.toInt()}%", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = AccentBlue)
            }
            Slider(
                value = pauseSlider,
                onValueChange = {
                    pauseSlider = kotlin.math.round(it)
                    if (resumeSlider > pauseSlider - 5f) {
                        resumeSlider = (pauseSlider - 5f).coerceAtLeast(20f)
                    }
                },
                valueRange = 50f..100f,
                steps = 49,
                colors = SliderDefaults.colors(
                    thumbColor = AccentBlue,
                    activeTrackColor = AccentBlue,
                    inactiveTrackColor = DarkPanel
                )
            )

            // Resume Slider
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Auto-Resume Charging Limit", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Text("${resumeSlider.toInt()}%", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = AccentCyan)
            }
            Slider(
                value = resumeSlider,
                onValueChange = {
                    resumeSlider = kotlin.math.round(it)
                    if (pauseSlider < resumeSlider + 5f) {
                        pauseSlider = (resumeSlider + 5f).coerceAtMost(100f)
                    }
                },
                valueRange = 20f..95f,
                steps = 74,
                colors = SliderDefaults.colors(
                    thumbColor = AccentCyan,
                    activeTrackColor = AccentCyan,
                    inactiveTrackColor = DarkPanel
                )
            )

            Spacer(Modifier.height(8.dp))

            // Presets Row
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(
                    (80f to 60f) to "80/60",
                    (85f to 70f) to "85/70",
                    (90f to 75f) to "90/75",
                    (100f to 90f) to "Stock"
                ).forEach { (pair, label) ->
                    val isSel = pauseSlider == pair.first && resumeSlider == pair.second
                    FilterChip(
                        selected = isSel,
                        onClick = {
                            pauseSlider = pair.first
                            resumeSlider = pair.second
                        },
                        label = {
                            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontSize = 11.sp,
                                    fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                    maxLines = 1
                                )
                            }
                        },
                        modifier = Modifier.weight(1f),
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

            Spacer(Modifier.height(12.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Apply Smart Limits",
                    onClick = {
                        scope.launch {
                            limitsApplying = true
                            val targetPause = pauseSlider.toInt()
                            val targetResume = resumeSlider.toInt()
                            try {
                                logMsg = BatteryAccManager.setCapacityLimits(targetPause, targetResume, true)
                                val bInfo = BatteryAccManager.getBatteryInfo()
                                info = bInfo
                                pauseSlider = bInfo.pauseCapacity.toFloat().coerceIn(50f, 100f)
                                resumeSlider = bInfo.resumeCapacity.toFloat().coerceIn(20f, 95f)
                                accEnabled = bInfo.accEnabled
                            } finally {
                                limitsApplying = false
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = limitsApplying,
                    icon = Icons.Filled.Check,
                    containerColor = AccentBlue
                )

                LoadingOutlinedButton(
                    text = "Revert to Stock",
                    onClick = {
                        scope.launch {
                            limitsApplying = true
                            try {
                                logMsg = BatteryAccManager.resetToStock()
                                info = BatteryAccManager.getBatteryInfo()
                                pauseSlider = info.pauseCapacity.toFloat().coerceIn(50f, 100f)
                                resumeSlider = info.resumeCapacity.toFloat().coerceIn(20f, 95f)
                                accEnabled = info.accEnabled
                            } finally {
                                limitsApplying = false
                            }
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = limitsApplying,
                    icon = Icons.Filled.Restore
                )
            }
        }

        // Section 5: Deep Drain 0% Failsafe Shield & Recovery
        SectionCard(
            title = "Deep Drain 0% Failsafe Shield",
            icon = Icons.Filled.Lock,
            subtitle = "Protects off-mode charging & bootloop recovery when drained to 0%"
        ) {
            InfoRow("Early Boot Hook", "Managed by Companion / Re-arm below")
            InfoRow("Post-FS Data Hook", "Managed by Companion / Re-arm below")
            InfoRow("Low Battery Shield (<15%)", if (info.safetyShieldActive) "ENGAGED (Forcing Charge)" else "Armed & Standing By")

            Spacer(Modifier.height(10.dp))

            ActionButton(
                text = "Re-arm Boot Safety Shields",
                onClick = {
                    scope.launch {
                        limitsApplying = true
                        logMsg = BatteryAccManager.rearmBootSafetyShields()
                        info = BatteryAccManager.getBatteryInfo()
                        limitsApplying = false
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                isLoading = limitsApplying,
                icon = Icons.Filled.Shield,
                containerColor = DarkPanel
            )
        }
    }

    if (showFastChargeConfirmation) {
        AlertDialog(
            onDismissRequest = { showFastChargeConfirmation = false },
            title = { Text("Request high-current charging?") },
            text = { Text("This enables the device's high-current USB policy and raises SIOP to its configured maximum. It does not bypass thermal or charger limits, and actual charging power is not guaranteed. Stop if the phone or cable becomes unusually hot.") },
            confirmButton = {
                TextButton(onClick = {
                    showFastChargeConfirmation = false
                    setFastCharge(true)
                }) { Text("Enable") }
            },
            dismissButton = {
                TextButton(onClick = { showFastChargeConfirmation = false }) { Text("Cancel") }
            }
        )
    }
}
