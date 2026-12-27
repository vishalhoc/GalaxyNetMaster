package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.galaxynetmaster.AudioBridgeManager
import com.galaxynetmaster.AudioBridgeManager.Snapshot
import com.galaxynetmaster.ui.components.FeedbackCard
import com.galaxynetmaster.ui.theme.AccentCyan
import com.galaxynetmaster.ui.theme.DarkCard
import com.galaxynetmaster.ui.theme.DarkCardBorder
import com.galaxynetmaster.ui.theme.Success
import com.galaxynetmaster.ui.theme.TextPrimary
import com.galaxynetmaster.ui.theme.TextSecondary
import com.galaxynetmaster.ui.theme.Warning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun AudioBridgeScreen(onNavigate: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<Snapshot?>(null) }
    var loading by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var showStartConfirmation by remember { mutableStateOf(false) }
    var showStopConfirmation by remember { mutableStateOf(false) }

    fun refresh() {
        scope.launch {
            loading = true
            val latest = withContext(Dispatchers.IO) { AudioBridgeManager.getSnapshot() }
            snapshot = latest
            message = latest.error
            loading = false
        }
    }

    fun startUsbDac() {
        showStartConfirmation = false
        scope.launch {
            busy = true
            message = withContext(Dispatchers.IO) { AudioBridgeManager.startUsbDac() }
            snapshot = withContext(Dispatchers.IO) { AudioBridgeManager.getSnapshot() }
            busy = false
        }
    }

    fun stopUsbDac() {
        showStopConfirmation = false
        scope.launch {
            busy = true
            message = withContext(Dispatchers.IO) { AudioBridgeManager.stopUsbDac() }
            snapshot = withContext(Dispatchers.IO) { AudioBridgeManager.getSnapshot() }
            busy = false
        }
    }

    LaunchedEffect(Unit) { refresh() }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                Icon(Icons.Filled.GraphicEq, contentDescription = null, tint = AccentCyan)
                Column(Modifier.padding(start = 9.dp)) {
                    Text("Audio Bridge", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                    Text("USB, LAN, and Bluetooth receiver capability", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }
            IconButton(onClick = ::refresh, enabled = !loading) {
                if (loading) androidx.compose.material3.CircularProgressIndicator(strokeWidth = 2.dp, color = AccentCyan)
                else Icon(Icons.Filled.Refresh, contentDescription = "Refresh audio capability status", tint = AccentCyan)
            }
        }

        if (message.isNotBlank()) FeedbackCard(message = message)

        snapshot?.let { current ->
            AudioCard("Live device capability", "Read-only status from the running phone") {
                AudioStatusRow("Device", "${current.model} · ${current.device}", current.model.contains("M326B", true) || current.device.contains("a32x", true))
                AudioStatusRow("Running kernel", current.kernelRelease, null)
                AudioStatusRow("USB mode", "${current.usbConfig} · ${current.usbState}", null)
                AudioStatusRow("UAC2 gadget in running kernel", featureLabel(current.uac2), current.uac2 == "yes")
                AudioStatusRow("UAC1 gadget in running kernel", featureLabel(current.uac1), current.uac1 == "yes")
                AudioStatusRow("ALSA loopback", "config ${featureLabel(current.sndAloop).lowercase()} · runtime ${if (current.sndAloopLoaded) "present" else "absent"}", current.sndAloopLoaded)
                AudioStatusRow("USB audio-source function", featureLabel(current.audioSource), current.audioSource == "yes")
                AudioStatusRow("UAC2 currently attached", if (current.uac2Bound) "Yes" else "No", current.uac2Bound)
                AudioStatusRow("Samsung UAC2 USB init rule", if (current.uac2InitRule) "Present" else "Missing", current.uac2InitRule)
                AudioStatusRow("USB DAC scripts", "enable: ${present(current.enableScriptPresent)} · disable: ${present(current.disableScriptPresent)}", null)
                AudioStatusRow("ALSA cards", current.audioCards, null)
                AudioStatusRow("Playback PCM candidates", current.pcmEndpoints, null)
                AudioStatusRow("ALSA loopback tool", current.alsaLoopbackPath, current.alsaLoopbackPath != "missing")
                AudioStatusRow("Mixer tool", current.tinyMixerPath, current.tinyMixerPath != "missing")
                AudioStatusRow("Kernel Fsync", current.dynamicFsyncValue, current.dynamicFsyncValue == "0")
                AudioStatusRow("USB high-current flag", current.highCurrentUsb, null)
                AudioStatusRow("Bluetooth A2DP Sink profile", if (current.a2dpSinkAdvertised) "Advertised" else "Not detected", current.a2dpSinkAdvertised)
            }

            AudioCard("USB-C DAC · PC audio into the phone", "This requires USB Audio Class playback plus a verified route to the headphone output.") {
                val blockers = AudioBridgeManager.usbDacBlockers(current)
                val currentIssue = when {
                    current.uac2 == "no" -> "The running kernel has UAC2 disabled; the latest source-tree setting does not change the already-booted kernel."
                    current.uac2 != "yes" -> "The running kernel’s UAC2 capability could not be verified."
                    current.scriptPlaybackDisabled == "yes" -> "The installed enable script sets p_chmask to 0, disabling host-to-phone playback."
                    current.alsaLoopbackPath == "missing" -> "The USB-to-speaker userspace bridge (alsaloop) is not installed."
                    !current.uac2InitRule -> "Samsung init has no uac2,adb composition rule; the script’s setprop alone will not bind this function."
                    else -> "Kernel support is present, but the USB-to-headphone audio route still needs end-to-end validation."
                }
                Text(currentIssue, style = MaterialTheme.typography.bodySmall, color = Warning)
                Spacer(Modifier.height(5.dp))
                val sampleSize = current.scriptCaptureSampleBytes.toIntOrNull()
                Text(
                    if (sampleSize != null) {
                        "The script configures capture samples as $sampleSize byte(s) (${sampleSize * 8}-bit); that is not evidence of 24-bit USB playback. UAC2 playback uses p_chmask, p_srate, and p_ssize."
                    } else {
                        "A 24-bit / 48–192 kHz capability cannot be inferred from UAC2 alone; playback sample size and rate must be configured and verified with the connected host."
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                Text(
                    "The enable action is gated by all live checks below. A confirmed session records the previous USB mode, and Stop/Restore returns to that exact mode.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary
                )
                if (current.dacSessionActive) {
                    Button(onClick = { showStopConfirmation = true }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(if (busy) "Restoring USB…" else "Stop DAC · restore ${current.previousUsbConfig}")
                    }
                } else {
                    Button(
                        onClick = { showStartConfirmation = true },
                        enabled = !busy && blockers.isEmpty(),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (busy) "Switching USB…" else "Enable USB DAC")
                    }
                    if (blockers.isNotEmpty()) {
                        Text("Blocked until all checks pass: ${blockers.joinToString(" ")}", style = MaterialTheme.typography.labelSmall, color = Warning)
                    }
                }
                if (current.scriptOutputTarget.isNotBlank() &&
                    current.scriptOutputTarget != "Unknown" &&
                    current.scriptOutputTarget != "unknown" &&
                    current.scriptOutputTarget != "hw:1,0"
                ) {
                    Text(
                        "The script sends its loopback output to ${current.scriptOutputTarget}; expected internal codec target is hw:1,0. Verify and correct that target before activation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Warning
                    )
                }
            }

            AudioCard("AirPlay, DLNA, Spotify Connect, and PC audio", "These are software receiver services, not kernel toggles.") {
                Text("Install and configure a compatible receiver app or daemon on Android (for example, an AirPlay receiver, BubbleUPnP / another DLNA renderer, or a Spotify Connect implementation). Galaxy Net Master does not install or run those services.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Text("AudioRelay or Scream also needs its matching Windows-side sender/driver and Android receiver. Latency and format depend on the software, network, and audio route; do not assume zero-lag gaming or bit-perfect 192 kHz playback.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Text("Discovery works only when multicast/broadcast can reach the phone. Separate hotspot and Ethernet subnets may need a working discovery relay or a unified LAN; the receiver app alone does not bridge those networks.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }

            AudioCard("Bluetooth speaker mode", "Bluetooth A2DP Sink is separate from Bluetooth audio output.") {
                Text(
                    if (current.a2dpSinkAdvertised) "The Bluetooth service dump advertises an A2DP Sink profile; pairing and analog output still need an end-to-end test."
                    else "The running Bluetooth stack does not advertise an A2DP Sink profile. Setting persist.bluetooth.sink alone cannot add a missing framework profile or implement the receiver. Use a receiver app that explicitly supports sink mode, or add and validate profile support in the ROM/framework.",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (current.a2dpSinkAdvertised) Success else Warning
                )
                Text("LDAC, aptX, and AAC are negotiated codec capabilities, not guaranteed receiver features or bitrates. The connected devices and Bluetooth profile determine what is actually used.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }

            AudioCard("Managed controls", "Open the existing guarded controls for the other verified features.") {
                Text("Dynamic Fsync is currently ${current.dynamicFsyncValue}. Enabling it changes filesystem sync behavior and can lose or corrupt recent writes after a crash; leave it off unless you explicitly accept that risk.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Button(onClick = { onNavigate("kernel_features") }, modifier = Modifier.fillMaxWidth()) {
                    Text("Open Kernel Features · Dynamic Fsync")
                }
                Text("USB high-current mode is a policy request, not a guaranteed wattage. Charger negotiation, cable, battery temperature, and OEM limits still determine actual current.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Button(onClick = { onNavigate("battery") }, modifier = Modifier.fillMaxWidth()) {
                    Text("Open Battery ACC · Charging Controls")
                }
                Text("Use the app-managed, read-only USB Boot Media flow for ISO/CD-ROM. The standalone unmount script always requests mtp,adb and can disrupt a prior RNDIS mode.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Button(onClick = { onNavigate("usb_boot_media") }, modifier = Modifier.fillMaxWidth()) {
                    Text("Open USB Boot Media · Restore-aware")
                }
            }
        } ?: if (loading) {
            androidx.compose.material3.CircularProgressIndicator(color = AccentCyan)
        } else {
            Text("Audio capability status is not available. Refresh to retry.", color = TextSecondary)
        }
        Spacer(Modifier.height(4.dp))
    }

    if (showStartConfirmation) {
        AlertDialog(
            onDismissRequest = { if (!busy) showStartConfirmation = false },
            title = { Text("Switch USB to DAC mode?") },
            text = { Text("USB tethering/RNDIS will stop and the PC link may re-enumerate. The app saves the exact previous USB mode and only proceeds when UAC2 playback, the Samsung composition rule, and the audio route all verify. Continue?") },
            confirmButton = { TextButton(onClick = ::startUsbDac, enabled = !busy) { Text("Enable DAC") } },
            dismissButton = { TextButton(onClick = { showStartConfirmation = false }, enabled = !busy) { Text("Cancel") } }
        )
    }

    if (showStopConfirmation) {
        AlertDialog(
            onDismissRequest = { if (!busy) showStopConfirmation = false },
            title = { Text("Stop DAC and restore USB?") },
            text = { Text("The app stops its ALSA bridge, detaches UAC2, and restores the USB mode recorded before activation. It will not substitute a hard-coded MTP or mass-storage mode.") },
            confirmButton = { TextButton(onClick = ::stopUsbDac, enabled = !busy) { Text("Stop and restore") } },
            dismissButton = { TextButton(onClick = { showStopConfirmation = false }, enabled = !busy) { Text("Cancel") } }
        )
    }
}

@Composable
private fun AudioCard(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = DarkCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, DarkCardBorder),
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = AccentCyan)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            content()
        }
    }
}

@Composable
private fun AudioStatusRow(label: String, value: String, available: Boolean?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.Top) {
        Text(label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        Text(
            value,
            modifier = Modifier.weight(1.2f),
            style = MaterialTheme.typography.bodySmall,
            color = when (available) {
                true -> Success
                false -> Warning
                null -> TextPrimary
            }
        )
    }
}

private fun featureLabel(value: String): String = when (value) {
    "yes" -> "Built in"
    "no" -> "Not built in"
    else -> "Unknown"
}

private fun present(value: Boolean): String = if (value) "present" else "missing"
