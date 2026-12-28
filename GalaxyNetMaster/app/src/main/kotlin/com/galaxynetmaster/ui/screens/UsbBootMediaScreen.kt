package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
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
import androidx.compose.material.icons.filled.Album
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.galaxynetmaster.UsbBootImageItem
import com.galaxynetmaster.UsbBootMediaManager
import com.galaxynetmaster.UsbBootMediaSnapshot
import com.galaxynetmaster.ui.components.FeedbackCard
import com.galaxynetmaster.ui.components.StatusPill
import com.galaxynetmaster.ui.theme.AccentCyan
import com.galaxynetmaster.ui.theme.DarkCard
import com.galaxynetmaster.ui.theme.DarkCardBorder
import com.galaxynetmaster.ui.theme.DarkPanel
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
    var images by remember { mutableStateOf<List<UsbBootImageItem>>(emptyList()) }
    var isoPath by remember { mutableStateOf("") }
    var mediaMode by remember { mutableStateOf("cdrom") }
    var noAdbBiosMode by remember { mutableStateOf(false) }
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
                val found = withContext(Dispatchers.IO) { UsbBootMediaManager.listImages() }
                snapshot = latest
                images = found
                if (isoPath.isBlank()) {
                    isoPath = latest.sessionImagePath.ifBlank {
                        latest.persistImagePath.ifBlank {
                            found.firstOrNull { it.isBootableIso }?.path
                                ?: found.firstOrNull()?.path
                                ?: ""
                        }
                    }
                }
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
            message = withContext(Dispatchers.IO) {
                UsbBootMediaManager.start(isoPath, mode = mediaMode, noAdb = noAdbBiosMode)
            }
            delay(2_000)
            try {
                snapshot = withContext(Dispatchers.IO) { UsbBootMediaManager.getSnapshot() }
            } catch (_: Exception) {
                message += " If USB ADB disconnected, keep the cable attached and check the PC boot menu."
            }
            busy = false
        }
    }

    fun stopBootMedia() {
        showStopConfirmation = false
        scope.launch {
            busy = true
            message = withContext(Dispatchers.IO) { UsbBootMediaManager.stop() }
            delay(2_500)
            try {
                snapshot = withContext(Dispatchers.IO) { UsbBootMediaManager.getSnapshot() }
            } catch (_: Exception) {
                message += " USB ADB may still be reconnecting; refresh once it returns."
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
                Text("USB Boot Media (CD-ROM / Flash)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text("Direct configfs mass_storage.usb0 · boot Windows 11/10 & Linux ISOs", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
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
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Live USB & kernel status", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = AccentCyan)
                        StatusPill(
                            label = if (current.active) "MOUNTED" else "STANDBY",
                            active = current.active,
                            activeColor = Success
                        )
                    }
                    StatusLine("Device & Kernel", "${current.model} · ${current.device} · ${current.kernelRelease}", current.supportedDevice)
                    StatusLine("Mass-storage gadget", if (current.bootMediaCompiled) "CONFIG_USB_F_MASS_STORAGE=y + CONFIGFS=y" else "Not confirmed", current.bootMediaCompiled)
                    StatusLine("Active USB functions", "${current.f1.ifBlank { "none" }}${if (current.f2.isNotBlank()) " + ${current.f2}" else ""} (${current.usbConfig})", current.configFsEnabled)
                    StatusLine("Free storage / loop", "${current.freeGb.ifBlank { "?" }} GB free · ${current.freeLoopDevice.ifBlank { "none" }} (loop0 untouched)", current.freeLoopDevice.isNotBlank())
                    if (current.sessionImagePath.isNotBlank()) {
                        HorizontalDivider(color = DarkCardBorder)
                        StatusLine(
                            "Mounted image",
                            "${current.sessionImagePath} (${current.sessionMode.uppercase()}${if (current.sessionNoAdb) ", BIOS-only" else ", +ADB"}, RO=${current.lunReadOnly == true})",
                            current.active
                        )
                        StatusLine(
                            "Restore target",
                            if (current.sessionPreviousNcm) "CDC-NCM + ADB" else current.sessionPreviousConfig.ifBlank { "rndis,adb" },
                            true
                        )
                    }
                }
            }
        } ?: if (loading) {
            CircularProgressIndicator(color = AccentCyan)
        } else {
            Text("USB status is not available yet. Refresh to retry.", color = TextSecondary)
        }

        // Detected ISO/IMG selector
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = DarkCard,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, DarkCardBorder)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Images on phone (/storage/emulated/0/ISOs & Download)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = AccentCyan)
                if (images.isEmpty()) {
                    Text(
                        "No .iso or .img files found yet. Copy your official Windows 11 x64 ISO into /storage/emulated/0/ISOs/ and tap Refresh.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                } else {
                    images.forEach { item ->
                        val selected = isoPath == item.path
                        Surface(
                            modifier = Modifier.fillMaxWidth().clickable { isoPath = item.path },
                            color = if (selected) AccentCyan.copy(alpha = 0.14f) else DarkPanel,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, if (selected) AccentCyan else DarkCardBorder)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.Album, contentDescription = null, tint = if (selected) AccentCyan else TextSecondary)
                                Column(Modifier.weight(1f)) {
                                    Text(item.fileName, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = TextPrimary)
                                    Text(
                                        "${item.sizeLabel} · ${when (item.bootType) { "ISO_BOOT" -> "Bootable ISO (El Torito ✓)"; "DISK_BOOT" -> "Bootable Disk Image (MBR/GPT ✓)"; "ISO_DATA" -> "Data ISO (not bootable)"; else -> "Unverified image" }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (item.isBootableIso || item.isBootableDisk) Success else Warning
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Mount options & actions
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = DarkCard,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, DarkCardBorder)
        ) {
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Mount settings", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = AccentCyan)
                OutlinedTextField(
                    value = isoPath,
                    onValueChange = { isoPath = it },
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("Absolute ISO / IMG path") },
                    placeholder = { Text("/storage/emulated/0/ISOs/Windows11_x64.iso") },
                    singleLine = true,
                    enabled = !busy
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("cdrom" to "CD-ROM (UEFI ISO)", "disk" to "USB Disk (IMG)").forEach { (id, label) ->
                        FilterChip(
                            selected = mediaMode == id,
                            onClick = { mediaMode = id },
                            label = { Text(label, style = MaterialTheme.typography.labelSmall) },
                            modifier = Modifier.weight(1f),
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = AccentCyan.copy(alpha = 0.2f),
                                selectedLabelColor = AccentCyan
                            )
                        )
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("BIOS-only mode (no ADB)", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                        Text("Best compatibility for picky UEFI/BIOS boot menus. Wireless ADB (port 5555) stays active.", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                    Switch(
                        checked = noAdbBiosMode,
                        onCheckedChange = { noAdbBiosMode = it },
                        colors = SwitchDefaults.colors(checkedTrackColor = AccentCyan.copy(alpha = 0.4f), checkedThumbColor = AccentCyan)
                    )
                }
                snapshot?.let { current ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Emergency auto-mount on boot", style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                            Text(
                                if (current.persistEnabled) "Active: ${current.persistImagePath}" else "Off — manual mount only",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Switch(
                            checked = current.persistEnabled,
                            enabled = !busy && (current.persistEnabled || isoPath.isNotBlank()),
                            onCheckedChange = { enable ->
                                scope.launch {
                                    busy = true
                                    message = withContext(Dispatchers.IO) {
                                        UsbBootMediaManager.setPersist(enable, isoPath, mediaMode, noAdbBiosMode)
                                    }
                                    refresh()
                                    busy = false
                                }
                            },
                            colors = SwitchDefaults.colors(checkedTrackColor = Success.copy(alpha = 0.4f), checkedThumbColor = Success)
                        )
                    }
                }
                Text("Uses raw /data/media/0/ backing (bypasses Android FUSE for full read speed) and leaves loop0 untouched.", style = MaterialTheme.typography.labelSmall, color = TextSecondary)

                Button(
                    onClick = { showStartConfirmation = true },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy && snapshot?.let {
                        it.supportedDevice && it.bootMediaCompiled && it.configFsEnabled &&
                            !it.active && it.sessionLoopDevice.isBlank() &&
                            it.freeLoopDevice.startsWith("/dev/block/loop") && isoPath.isNotBlank()
                    } == true
                ) {
                    Text(if (busy) "USB transition in progress…" else if (mediaMode == "cdrom") "Mount ISO as Bootable CD-ROM" else "Mount Image as USB Flash Drive")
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
            Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Acer Nitro AN515-56 Emergency Install Guide", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = AccentCyan)
                Text("1. Plug phone into a rear/side USB port (keep screen unlocked or enable auto-mount on boot).", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Text("2. Power on laptop and tap F12 repeatedly for the UEFI Boot Menu (enable F12 Boot Menu in BIOS F2 if hidden).", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Text("3. Select 'UEFI: GNM USB Boot CD-ROM 1.00'.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                Text("4. If Windows Setup says 'No drives found', your laptop uses Intel RST VMD (Controller 9A0B): click 'Load driver' and browse to the backed-up Intel_VMD_Driver folder, OR disable VMD Controller in BIOS (F2 → Main → Ctrl+S).", style = MaterialTheme.typography.bodySmall, color = Warning)
                Text("Official Windows 11 ISO: https://www.microsoft.com/software-download/windows11", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = AccentCyan)
            }
        }
        Spacer(Modifier.height(4.dp))
    }

    if (showStartConfirmation) {
        AlertDialog(
            onDismissRequest = { showStartConfirmation = false },
            title = { Text("Switch USB to boot media?") },
            text = { Text("This temporarily disconnects USB tethering/MTP (and USB ADB if BIOS-only mode is checked). Stop/Restore will return to your previous USB mode (including CDC-NCM).") },
            confirmButton = {
                TextButton(onClick = ::startBootMedia) { Text("Mount now", color = Warning) }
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
            text = { Text("Unmounts the virtual drive, detaches only its loop device, and restores your previous USB mode.") },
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
