package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import com.galaxynetmaster.UsbBootMediaManager
import com.galaxynetmaster.UsbBootMediaSnapshot
import com.galaxynetmaster.ui.components.FeedbackCard
import com.galaxynetmaster.ui.theme.AccentCyan
import com.galaxynetmaster.ui.theme.DarkCard
import com.galaxynetmaster.ui.theme.DarkCardBorder
import com.galaxynetmaster.ui.theme.Success
import com.galaxynetmaster.ui.theme.TextPrimary
import com.galaxynetmaster.ui.theme.TextSecondary
import com.galaxynetmaster.ui.theme.Warning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun UsbBootMediaScreen() {
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<UsbBootMediaSnapshot?>(null) }
    var isoPath by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var showStartConfirmation by remember { mutableStateOf(false) }
    var showStopConfirmation by remember { mutableStateOf(false) }

    fun refresh() {
        scope.launch {
            loading = true
            try {
                val latest = withContext(Dispatchers.IO) { UsbBootMediaManager.getSnapshot() }
                snapshot = latest
                if (isoPath.isBlank() && latest.sessionImagePath.isNotBlank()) isoPath = latest.sessionImagePath
            } catch (error: Exception) {
                message = "Could not read USB boot-media status: ${error.message ?: "unknown error"}"
            } finally {
                loading = false
            }
        }
    }

    fun startBootMedia() {
        showStartConfirmation = false
        scope.launch {
            busy = true
            message = withContext(Dispatchers.IO) { UsbBootMediaManager.start(isoPath) }
            delay(3_000)
            try {
                snapshot = withContext(Dispatchers.IO) { UsbBootMediaManager.getSnapshot() }
            } catch (_: Exception) {
                message += " If USB ADB disconnected, reconnect it or refresh after the new USB mode appears."
            }
            busy = false
        }
    }

    fun stopBootMedia() {
        showStopConfirmation = false
        scope.launch {
            busy = true
            message = withContext(Dispatchers.IO) { UsbBootMediaManager.stop() }
            delay(3_000)
            try {
                snapshot = withContext(Dispatchers.IO) { UsbBootMediaManager.getSnapshot() }
            } catch (_: Exception) {
                message += " USB ADB may still be reconnecting; refresh status once it returns."
            }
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
            Column(Modifier.weight(1f)) {
                Text("Boot a PC from phone storage", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text("Present a bootable ISO as a USB CD-ROM", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
            IconButton(onClick = ::refresh, enabled = !loading && !busy) {
                if (loading) CircularProgressIndicator(strokeWidth = 2.dp, color = AccentCyan)
                else Icon(Icons.Filled.Refresh, contentDescription = "Refresh USB boot-media status", tint = AccentCyan)
            }
        }

        if (message.isNotBlank()) FeedbackCard(message = message)

        snapshot?.let { current ->
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = DarkCard,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, DarkCardBorder)
            ) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Live USB and kernel status", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = AccentCyan)
                    StatusLine("Device", "${current.model} · ${current.device}", current.supportedDevice)
                    StatusLine("Mass-storage gadget", if (current.bootMediaCompiled) "Kernel support built" else "Not confirmed", current.bootMediaCompiled)
                    StatusLine("Samsung BICR mode", if (current.vendorBicrAvailable) "Available in vendor init" else "Unavailable", current.vendorBicrAvailable)
                    StatusLine("USB configfs", if (current.configFsEnabled) "Enabled" else "Disabled / unknown", current.configFsEnabled)
                    StatusLine("Current USB mode", "${current.usbConfig} · ${current.usbState}", current.usbState != "Unknown")
                    StatusLine("Free loop device", current.freeLoopDevice.ifBlank { "None reported" }, current.freeLoopDevice.isNotBlank())
                    StatusLine("loop0 backing", current.loop0BackingFile.ifBlank { "Not reported" }, current.loop0BackingFile.isBlank())
                    if (current.sessionImagePath.isNotBlank()) {
                        StatusLine(
                            "Managed boot ISO",
                            if (current.active) current.sessionImagePath else "Session needs restore: ${current.sessionImagePath}",
                            current.active
                        )
                        StatusLine("Session loop", current.sessionLoopDevice, current.active)
                        if (current.sessionPreviousConfig.isNotBlank()) {
                            Text("Restore target: ${current.sessionPreviousConfig}", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        }
                    }
                }
            }

            if (current.loop0BackingFile.isNotBlank()) {
                FeedbackCard(message = "loop0 is already owned by ${current.loop0BackingFile}. The app leaves it untouched and uses a separate loop. Samsung's BICR init briefly binds loop0 before the app unbinds USB and switches the LUN; the PC may see a short extra reconnect before the selected ISO appears.")
            }

            if (!current.supportedDevice || !current.bootMediaCompiled || !current.vendorBicrAvailable || !current.configFsEnabled) {
                FeedbackCard(message = "Boot-media controls stay disabled until this device, kernel, configfs, and Samsung BICR firmware support all verify.")
            }
        } ?: if (loading) {
            CircularProgressIndicator(color = AccentCyan)
        } else {
            Text("USB status is not available yet. Refresh to retry.", color = TextSecondary)
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = DarkCard,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, DarkCardBorder)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Boot ISO", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = AccentCyan)
                Text("Enter an ISO path stored on the phone, for example /storage/emulated/0/Download/Windows.iso. The file is not copied; it is attached read-only.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                OutlinedTextField(
                    value = isoPath,
                    onValueChange = { isoPath = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Absolute ISO path") },
                    placeholder = { Text("/storage/emulated/0/Download/Windows.iso") },
                    singleLine = true,
                    enabled = !busy
                )
                Text("Before switching, the app checks the ISO-9660 descriptor and El Torito boot record. This verifies optical boot structure, not that every PC firmware or secure-boot policy will accept the image.", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Button(
                    onClick = { showStartConfirmation = true },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy && snapshot?.let {
                        it.supportedDevice && it.bootMediaCompiled && it.vendorBicrAvailable &&
                            it.configFsEnabled && !it.active && it.sessionLoopDevice.isBlank() &&
                            it.freeLoopDevice.startsWith("/dev/block/loop") && isoPath.isNotBlank()
                    } == true
                ) {
                    Text(if (busy) "USB transition in progress…" else "Present ISO as USB boot CD-ROM")
                }
                if (snapshot?.sessionLoopDevice?.isNotBlank() == true) {
                    Button(
                        onClick = { showStopConfirmation = true },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !busy,
                        colors = ButtonDefaults.buttonColors(containerColor = Warning)
                    ) {
                        Text(if (snapshot?.active == true) "Stop boot media · restore USB" else "Clean up / restore USB")
                    }
                }
            }
        }

        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = DarkCard,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, DarkCardBorder)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text("What to expect", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = AccentCyan)
                Text("Switching from USB tethering or MTP temporarily disconnects that USB function and may interrupt USB ADB. Keep the cable attached; the PC can enumerate the phone again as a CD-ROM plus ADB.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Text("Stop/Restore returns to the USB mode that was active before the switch. The ISO is exposed read-only; the app does not write to it. This boots the connected PC from the phone—the phone itself is not booting Windows.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Text("A PC must support USB optical boot and have USB boot selected. Secure Boot acceptance depends on the ISO’s signed bootloader and the PC’s policy.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
            }
        }
        Spacer(Modifier.height(4.dp))
    }

    if (showStartConfirmation) {
        AlertDialog(
            onDismissRequest = { showStartConfirmation = false },
            title = { Text("Switch USB to boot media?") },
            text = { Text("This disconnects USB tethering/MTP and can interrupt USB ADB. The ISO will be exported read-only as a CD-ROM. The app records the current USB mode for Stop/Restore. Continue only while the PC is ready for the USB reconnect.") },
            confirmButton = {
                TextButton(onClick = ::startBootMedia) { Text("Switch USB", color = Warning) }
            },
            dismissButton = {
                TextButton(onClick = { showStartConfirmation = false }) { Text("Cancel") }
            }
        )
    }

    if (showStopConfirmation) {
        AlertDialog(
            onDismissRequest = { showStopConfirmation = false },
            title = { Text("Stop USB boot media?") },
            text = { Text("The phone will unbind the virtual CD-ROM, detach only the loop device it created, and restore the previous USB mode.") },
            confirmButton = {
                TextButton(onClick = ::stopBootMedia) { Text("Stop and restore") }
            },
            dismissButton = {
                TextButton(onClick = { showStopConfirmation = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun StatusLine(label: String, value: String, good: Boolean) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = if (good) Success else Warning)
    }
}
