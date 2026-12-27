package com.galaxynetmaster.ui.screens

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.galaxynetmaster.WakeConfig
import com.galaxynetmaster.WakeManager
import com.galaxynetmaster.ui.LifecycleAwareEffect
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun WakeSleepScreen() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cfg by remember { mutableStateOf(WakeConfig()) }
    var loading by remember { mutableStateOf(true) }
    var hwWakeApplying by remember { mutableStateOf(false) }
    var actionMsg by remember { mutableStateOf("") }

    // Live In-App Hardware Proximity Sensor Listener
    var liveProxCm by remember { mutableStateOf(5.0f) }
    var liveProxEventsCount by remember { mutableStateOf(0) }
    var isTestingProx by remember { mutableStateOf(false) }
    var testCountdown by remember { mutableStateOf(10) }
    var testResultMsg by remember { mutableStateOf("") }
    var testInitialEventCount by remember { mutableStateOf(0) }

    val sensorManager = remember {
        context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    }
    val proxSensor = remember {
        sensorManager?.getDefaultSensor(Sensor.TYPE_PROXIMITY)
    }

    DisposableEffect(Unit) {
        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent?) {
                if (event?.sensor?.type == Sensor.TYPE_PROXIMITY) {
                    val dist = event.values[0]
                    liveProxCm = dist
                    liveProxEventsCount++
                }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }

        if (sensorManager != null && proxSensor != null) {
            sensorManager.registerListener(listener, proxSensor, SensorManager.SENSOR_DELAY_UI)
        }

        onDispose {
            sensorManager?.unregisterListener(listener)
        }
    }

    val reload = {
        scope.launch {
            loading = true
            cfg = WakeManager.getConfig()
            loading = false
        }
    }

    LaunchedEffect(Unit) { reload() }

    LifecycleAwareEffect(Unit) {
        while (true) {
            delay(3000)
            cfg = WakeManager.getConfig()
        }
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

        // Section 1: Live Hardware Sensor & Guardian Telemetry Card
        SectionCard(
            title = "Sensor & Guardian Telemetry",
            icon = Icons.Filled.Sensors,
            badge = {
                StatusPill(
                    label = if (cfg.isDaemonRunning) "GUARDIAN ACTIVE" else "DAEMON STOPPED",
                    active = cfg.isDaemonRunning,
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
                        if (cfg.isScreenOn) "SCREEN AWAKE" else "SCREEN ASLEEP",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (cfg.isScreenOn) Success else TextSecondary
                    )
                    Text(
                        "Orientation: ${cfg.deviceOrientation}",
                        style = MaterialTheme.typography.bodySmall,
                        color = AccentBlue,
                        fontWeight = FontWeight.SemiBold
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // Metric 1: Proximity Live HAL
                val isCovered = liveProxCm <= 2.0f
                Surface(
                    modifier = Modifier.weight(1f),
                    color = DarkPanel,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (isCovered) Warning.copy(alpha = 0.5f) else DarkCardBorder)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("PROXIMITY", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = AccentBlue)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            if (isCovered) "NEAR (Covered)" else "FAR (Clear)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isCovered) Warning else Success
                        )
                        Text("$liveProxCm cm • ${liveProxEventsCount} evts", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }

                // Metric 2: Accelerometer
                Surface(
                    modifier = Modifier.weight(1.3f),
                    color = DarkPanel,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, DarkCardBorder)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("ACCELEROMETER", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = AccentCyan)
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "X:${String.format(java.util.Locale.US, "%.1f", cfg.accelX)} Y:${String.format(java.util.Locale.US, "%.1f", cfg.accelY)} Z:${String.format(java.util.Locale.US, "%.1f", cfg.accelZ)}",
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Bold,
                            color = TextPrimary,
                            fontFamily = FontFamily.Monospace
                        )
                        Text("m/s² Gravity Vector", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                "Sensors Active: STMicroelectronics LSM6DSL Accel/Gyro, Samsung ProToS Lite, TSP AOT Wake",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }

        // Section 2: Proximity Sensor Diagnostics & Hardware Test
        SectionCard(
            title = "Proximity Diagnostics & Hardware Test",
            icon = Icons.Filled.Build,
            subtitle = "Test virtual sensor responsiveness; turn off if volume keys fail"
        ) {
            val isNear = liveProxCm <= 2.0f
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = if (isNear) Warning.copy(alpha = 0.12f) else Success.copy(alpha = 0.12f),
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, if (isNear) Warning.copy(alpha = 0.4f) else Success.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column {
                        Text(
                            if (isNear) "SENSOR COVERED / NEAR" else "SENSOR CLEAR / FAR",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isNear) Warning else Success
                        )
                        Text(
                            "Current Distance: $liveProxCm cm • Total Events: $liveProxEventsCount",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                    }
                    StatusPill(
                        label = if (cfg.useProximity) "PROX ACTIVE" else "PROX DISABLED",
                        active = cfg.useProximity,
                        activeColor = if (cfg.useProximity) AccentBlue else TextSecondary
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            InfoRow("Sensor Model", proxSensor?.name ?: "Ear Hover Proximity Lite (ProToS Lite)")
            InfoRow("Sensor Type", "Virtual Software Proximity (Touch Screen Algorithmic)")
            InfoRow("Physical IR Diode", "None (Samsung Virtual ProToS)")

            Spacer(Modifier.height(10.dp))

            // 10s Interactive Test Button
            if (isTestingProx) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = DarkPanel,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, AccentBlue)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(
                            "Testing Proximity Sensor... ($testCountdown s)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = AccentBlue
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "Cover the top front camera / speaker area with your palm or ear now!",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextPrimary
                        )
                    }
                }
            } else {
                ActionButton(
                    text = "Start 10s Proximity Hardware Test",
                    onClick = {
                        scope.launch {
                            isTestingProx = true
                            testCountdown = 10
                            testInitialEventCount = liveProxEventsCount
                            testResultMsg = ""
                            for (i in 10 downTo 1) {
                                testCountdown = i
                                delay(1000)
                            }
                            isTestingProx = false
                            val eventsDuringTest = liveProxEventsCount - testInitialEventCount
                            testResultMsg = if (eventsDuringTest > 0) {
                                "✓ Proximity Sensor Triggered! Recorded $eventsDuringTest events successfully."
                            } else {
                                "⚠️ 0 events recorded. Your proximity sensor is virtual / inactive outside calls. We strongly recommend disabling proximity features below!"
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                    containerColor = DarkPanel,
                    icon = Icons.Filled.Sensors
                )
            }

            if (testResultMsg.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                FeedbackCard(message = testResultMsg)
            }

            Spacer(Modifier.height(10.dp))

            // Master Proximity Toggle Card
            WakeOptionCard(
                title = "Enable Proximity Sensor Reliance",
                subtitle = "When OFF (Recommended), volume keys always wake phone 100% reliably.",
                checked = cfg.useProximity
            ) { enabled ->
                val updated = cfg.copy(useProximity = enabled, guardVolWakeProx = if (!enabled) false else cfg.guardVolWakeProx)
                cfg = updated
                scope.launch {
                    WakeManager.saveConfig(updated)
                    WakeManager.startDaemon()
                    actionMsg = if (enabled) "Proximity features enabled." else "✓ Proximity features disabled! Volume keys will wake phone 100% reliably."
                }
            }

            if (cfg.useProximity) {
                WakeOptionCard(
                    title = "Block Volume Key Wake In Pocket",
                    subtitle = "Only allows volume wake if proximity is clear (Requires working hardware sensor)",
                    checked = cfg.guardVolWakeProx
                ) {
                    val updated = cfg.copy(guardVolWakeProx = it)
                    cfg = updated
                    scope.launch { WakeManager.saveConfig(updated) }
                }
            }

            Spacer(Modifier.height(8.dp))
            LoadingOutlinedButton(
                text = "Turn OFF Proximity Features (Guaranteed Wake)",
                onClick = {
                    scope.launch {
                        actionMsg = WakeManager.disableProximityFeatures()
                        reload()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Filled.SensorsOff
            )
        }

        // Section 3: Hardware Volume Wake Controls
        SectionCard(
            title = "Volume Key Screen Wake Controls",
            icon = Icons.Filled.VolumeUp,
            subtitle = "Intercept volume button events via low-level kernel event interception"
        ) {
            WakeOptionCard("Volume UP Key Screen Wake", "Wakes phone when Vol Up is pressed", cfg.volUpWake) {
                val updated = cfg.copy(volUpWake = it)
                cfg = updated
                scope.launch { WakeManager.saveConfig(updated) }
            }

            WakeOptionCard("Volume DOWN Key Screen Wake", "Wakes phone when Vol Down is pressed", cfg.volDownWake) {
                val updated = cfg.copy(volDownWake = it)
                cfg = updated
                scope.launch { WakeManager.saveConfig(updated) }
            }

            WakeOptionCard("Prevent Volume Jump on Wake", "Suppresses media volume change during screen wakeup", cfg.dropVolOnWake) {
                val updated = cfg.copy(dropVolOnWake = it)
                cfg = updated
                scope.launch { WakeManager.saveConfig(updated) }
            }

            WakeOptionCard("Smart Music Safe Mode", "Allows volume keys to adjust music when playing without waking screen", cfg.ignoreWhileMusic) {
                val updated = cfg.copy(ignoreWhileMusic = it)
                cfg = updated
                scope.launch { WakeManager.saveConfig(updated) }
            }

            Spacer(Modifier.height(10.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Test Vol Wake (Sleep in 3s)",
                    onClick = {
                        scope.launch {
                            actionMsg = WakeManager.scheduleTestSleep(3)
                        }
                    },
                    modifier = Modifier.weight(1f),
                    containerColor = AccentBlue,
                    icon = Icons.Filled.Bedtime
                )

                ActionButton(
                    text = "Arm Hardware Pins",
                    onClick = {
                        scope.launch {
                            hwWakeApplying = true
                            actionMsg = WakeManager.applyHwWake()
                            reload()
                            hwWakeApplying = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    isLoading = hwWakeApplying,
                    containerColor = DarkPanel,
                    icon = Icons.Filled.Shield
                )
            }
        }

        // Section 4: Native Samsung Sensor Gestures
        SectionCard(
            title = "Samsung Sensor Gestures",
            icon = Icons.Filled.TouchApp,
            subtitle = "Native Samsung sensorhub gesture toggles"
        ) {
            WakeOptionCard("Lift to Wake (Pick Up Detection)", "Wakes display when phone is lifted", cfg.liftToWake) {
                val updated = cfg.copy(liftToWake = it)
                cfg = updated
                scope.launch {
                    WakeManager.setLiftToWake(it)
                    WakeManager.saveConfig(updated)
                }
            }

            WakeOptionCard("Double Tap to Wake (TSP AOT)", "Wakes screen when double tapped", cfg.doubleTapWake) {
                val updated = cfg.copy(doubleTapWake = it)
                cfg = updated
                scope.launch {
                    WakeManager.setDoubleTapWake(it)
                    WakeManager.saveConfig(updated)
                }
            }

            WakeOptionCard("Double Tap to Sleep", "Turns screen off when double tapping empty space", cfg.doubleTapSleep) {
                val updated = cfg.copy(doubleTapSleep = it)
                cfg = updated
                scope.launch {
                    WakeManager.setDoubleTapSleep(it)
                    WakeManager.saveConfig(updated)
                }
            }

            WakeOptionCard("Pocket Mode / Accidental Touch Guard", "Native Samsung framework accidental touch protection", cfg.pocketSleep) {
                val updated = cfg.copy(pocketSleep = it)
                cfg = updated
                scope.launch { WakeManager.saveConfig(updated) }
            }
        }

        // Section 5: Motion Sleep Engine
        SectionCard(
            title = "Motion Sleep Engine",
            icon = Icons.Filled.Hotel,
            subtitle = "Puts phone to sleep based on 3-axis Accelerometer gravity vector"
        ) {
            WakeOptionCard("Face-Down Screen Sleep (Inverted)", "Turns screen off when placed face down on desk", cfg.faceDownSleep) {
                val updated = cfg.copy(faceDownSleep = it)
                cfg = updated
                scope.launch { WakeManager.saveConfig(updated) }
            }

            WakeOptionCard("Rest on Flat Table Sleep", "Sleeps phone when left completely flat", cfg.flatTableSleep) {
                val updated = cfg.copy(flatTableSleep = it)
                cfg = updated
                scope.launch { WakeManager.saveConfig(updated) }
            }

            WakeOptionCard("Haptic Feedback on Sleep / Wake", "Vibrates gently when action triggers", cfg.vibrateFeedback) {
                val updated = cfg.copy(vibrateFeedback = it)
                cfg = updated
                scope.launch { WakeManager.saveConfig(updated) }
            }

            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Sleep Trigger Delay", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Text("${cfg.sleepDelay} seconds", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = AccentBlue)
            }
            Slider(
                value = cfg.sleepDelay.toFloat(),
                onValueChange = {
                    cfg = cfg.copy(sleepDelay = it.toInt())
                },
                onValueChangeFinished = {
                    val snapshot = cfg
                    scope.launch { WakeManager.saveConfig(snapshot) }
                },
                valueRange = 1f..6f,
                steps = 4,
                colors = SliderDefaults.colors(thumbColor = AccentBlue, activeTrackColor = AccentBlue, inactiveTrackColor = DarkPanel)
            )
        }

        // Section 6: Virtual Power & Screen Actions
        SectionCard(title = "Virtual Power Actions", icon = Icons.Filled.PowerSettingsNew) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Wake Screen",
                    onClick = { scope.launch { WakeManager.wakeScreen() } },
                    modifier = Modifier.weight(1f),
                    containerColor = Success,
                    icon = Icons.Filled.WbSunny
                )

                ActionButton(
                    text = "Sleep Screen",
                    onClick = { scope.launch { WakeManager.sleepScreen() } },
                    modifier = Modifier.weight(1f),
                    containerColor = ErrorColor,
                    icon = Icons.Filled.Bedtime
                )

                ActionButton(
                    text = "Power Menu",
                    onClick = { scope.launch { WakeManager.showPowerMenu() } },
                    modifier = Modifier.weight(1f),
                    containerColor = DarkPanel,
                    icon = Icons.Filled.PowerSettingsNew
                )
            }

            Spacer(Modifier.height(8.dp))

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LoadingOutlinedButton(
                    text = "Restart",
                    onClick = { scope.launch { WakeManager.reboot("system") } },
                    modifier = Modifier.weight(1f)
                )

                LoadingOutlinedButton(
                    text = "Recovery",
                    onClick = { scope.launch { WakeManager.reboot("recovery") } },
                    modifier = Modifier.weight(1f)
                )

                LoadingOutlinedButton(
                    text = "Bootloader",
                    onClick = { scope.launch { WakeManager.reboot("bootloader") } },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        // Section 7: Background Guardian Daemon Controls
        SectionCard(title = "Background Guardian Service", icon = Icons.Filled.Terminal) {
            InfoRow("Service Status", if (cfg.isDaemonRunning) "ACTIVE (Auto-starts at boot)" else "STOPPED")
            InfoRow("Persistent Hook", "Managed by Galaxy Suite Companion service.sh")

            Spacer(Modifier.height(10.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = if (cfg.isDaemonRunning) "Restart Daemon" else "Start Daemon",
                    onClick = {
                        scope.launch {
                            actionMsg = WakeManager.startDaemon()
                            reload()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    containerColor = Success,
                    icon = Icons.Filled.PlayArrow
                )

                ActionButton(
                    text = "Stop Daemon",
                    onClick = {
                        scope.launch {
                            actionMsg = WakeManager.stopDaemon()
                            reload()
                        }
                    },
                    modifier = Modifier.weight(1f),
                    containerColor = ErrorColor,
                    icon = Icons.Filled.Stop
                )
            }

            Spacer(Modifier.height(8.dp))
            LoadingOutlinedButton(
                text = "Revert All Settings to Factory Stock",
                onClick = {
                    scope.launch {
                        actionMsg = WakeManager.resetToStock()
                        reload()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
                icon = Icons.Filled.Restore
            )
        }
    }
}

@Composable
private fun WakeOptionCard(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Surface(
        color = DarkPanel,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, DarkCardBorder),
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = checked,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(
                    checkedThumbColor = Color.White,
                    checkedTrackColor = AccentBlue,
                    uncheckedTrackColor = DarkCardBorder
                )
            )
        }
    }
}
