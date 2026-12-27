package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.galaxynetmaster.*
import com.galaxynetmaster.ui.components.FeedbackCard
import com.galaxynetmaster.ui.components.LoadingBox
import com.galaxynetmaster.ui.components.SectionCard
import com.galaxynetmaster.ui.components.SignalBar
import com.galaxynetmaster.ui.components.StatusPill
import com.galaxynetmaster.ui.LifecycleAwareEffect
import com.galaxynetmaster.ui.theme.*
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private data class ModemScreenSnapshot(
    val device: DeviceInfo,
    val signal: SignalInfo,
    val modem: ModemStatus,
    val cells: AllCellInfo,
    val rf: RfTelemetry,
    val diagnostics: Map<String, String>
)

private data class SignalReading(
    val label: String,
    val value: Int,
    val min: Int,
    val max: Int,
    val unit: String = "dBm"
)

@Composable
fun ModemStatusScreen() {
    var simSlot by remember { mutableIntStateOf(0) }
    var snapshot by remember { mutableStateOf<ModemScreenSnapshot?>(null) }
    var smRfSnapshot by remember { mutableStateOf<ServiceModeRfSnapshot?>(null) }
    var isReadingRf by remember { mutableStateOf(false) }
    var selectedPage by remember { mutableIntStateOf(0) }
    var isRefreshing by remember { mutableStateOf(false) }
    var refreshError by remember { mutableStateOf("") }
    var actionMessage by remember { mutableStateOf("") }
    var helpDialogVisible by remember { mutableStateOf(false) }
    var restartDialogVisible by remember { mutableStateOf(false) }
    var isControlBusy by remember { mutableStateOf(false) }
    var isRestartingRil by remember { mutableStateOf(false) }
    var lastUpdatedMillis by remember { mutableStateOf(0L) }
    val coroutineScope = rememberCoroutineScope()
    val refreshMutex = remember { Mutex() }

    suspend fun refreshTelemetry(slot: Int = simSlot) {
        refreshMutex.withLock {
            isRefreshing = true
            try {
                val updated = ModemScreenSnapshot(
                    device = ModemManager.getDeviceInfo(slot),
                    signal = ModemManager.getSignalInfo(slot),
                    modem = ModemManager.getModemStatus(slot),
                    cells = ModemManager.getAllCellInfo(slot),
                    rf = RfAntennaManager.getTelemetry(),
                    diagnostics = ModemManager.getDeepModemDiagnostics(slot)
                )
                snapshot = updated
                lastUpdatedMillis = System.currentTimeMillis()
                refreshError = ""
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                refreshError = error.message?.takeIf { it.isNotBlank() }
                    ?: "The device did not return a complete telemetry snapshot."
            } finally {
                isRefreshing = false
            }
        }
    }

    LaunchedEffect(simSlot) { refreshTelemetry(simSlot) }

    LifecycleAwareEffect(simSlot) {
        while (true) {
            delay(30_000)
            refreshTelemetry(simSlot)
        }
    }

    if (helpDialogVisible) {
        AlertDialog(
            onDismissRequest = { helpDialogVisible = false },
            title = { Text("About modem status") },
            text = {
                Text(
                    "Cell and registration details come from Android telephony dumps. Some modem indicators are vendor properties or sysfs readbacks, not proof that a feature is active. Values may be unavailable on this firmware, and separate sources can be sampled at slightly different times. RF/SAR entries are read-only and do not measure transmit power or verify compliance."
                )
            },
            confirmButton = {
                TextButton(onClick = { helpDialogVisible = false }) { Text("Got it") }
            }
        )
    }

    if (restartDialogVisible) {
        AlertDialog(
            onDismissRequest = { restartDialogVisible = false },
            title = { Text("Restart radio service?") },
            text = {
                Text(
                    "This sends a restart request to the RIL daemon. Cellular data and calls may be interrupted briefly; the request may be blocked by the device. Continue only if a temporary mobile-network outage is acceptable."
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !isRestartingRil,
                    onClick = {
                        restartDialogVisible = false
                        coroutineScope.launch {
                            isRestartingRil = true
                            try {
                                val accepted = ModemManager.restartRil()
                                actionMessage = if (accepted) {
                                    "RIL restart request accepted; this does not confirm that the radio reattached. Refreshing status shortly."
                                } else {
                                    "The RIL restart request was not accepted. No completion is assumed."
                                }
                                if (accepted) {
                                    delay(2_500)
                                    refreshTelemetry()
                                }
                            } catch (error: Exception) {
                                actionMessage = "RIL restart request failed: ${error.message ?: "unknown error"}"
                            } finally {
                                isRestartingRil = false
                            }
                        }
                    }
                ) { Text("Send request") }
            },
            dismissButton = {
                TextButton(onClick = { restartDialogVisible = false }) { Text("Cancel") }
            }
        )
    }

    val current = snapshot
    val activeRat = current?.let { currentRat(it) } ?: "Not reported"
    val subtitle = current?.let {
        listOfNotNull(
            it.device.operator.takeIf(String::isNotBlank),
            it.device.plmn.takeIf(String::isNotBlank),
            currentRat(it).takeIf { rat -> rat != "Not reported" }
        ).joinToString(" • ").ifBlank { "Waiting for telephony status" }
    } ?: "Reading Android telephony and modem state"

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        SectionCard(
            title = "Modem Status",
            icon = Icons.Filled.CellTower,
            subtitle = subtitle,
            badge = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(onClick = { helpDialogVisible = true }) {
                        Icon(Icons.Filled.Info, contentDescription = "Telemetry information", tint = TextSecondary)
                    }
                    IconButton(
                        enabled = !isRefreshing,
                        onClick = { coroutineScope.launch { refreshTelemetry() } }
                    ) {
                        if (isRefreshing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = AccentBlue
                            )
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh modem status", tint = AccentBlue)
                        }
                    }
                }
            }
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Data network", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Text(
                    activeRat,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = if (activeRat.contains("NR", true)) AccentCyan else TextPrimary,
                    fontFamily = FontFamily.Monospace
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                if (lastUpdatedMillis > 0L) {
                    "Updated ${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(lastUpdatedMillis))}${if (isRefreshing) " • refreshing" else ""}"
                } else if (isRefreshing) {
                    "Reading modem telemetry…"
                } else {
                    "No successful read yet"
                },
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                FilterChip(
                    selected = simSlot == 0,
                    onClick = { simSlot = 0; smRfSnapshot = null },
                    label = { Text("SIM 1 (slot 0)") },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = simSlot == 1,
                    onClick = { simSlot = 1; smRfSnapshot = null },
                    label = { Text("SIM 2 (slot 1)") },
                    modifier = Modifier.weight(1f)
                )
            }
            Spacer(Modifier.height(4.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(
                    enabled = !isReadingRf,
                    onClick = {
                        coroutineScope.launch {
                            isReadingRf = true
                            val snap = ModemManager.getServiceModeRfSnapshot(simSlot)
                            smRfSnapshot = snap
                            actionMessage = if (snap.success) {
                                "✓ Read live *#0011# RF snapshot for SIM ${simSlot + 1}: ${if (snap.band.isNotBlank()) "Band ${snap.band}" else "OK"} ${if (snap.bandwidthMhz.isNotBlank()) "(${snap.bandwidthMhz} MHz)" else ""}"
                            } else {
                                "⚠ ${snap.error}"
                            }
                            isReadingRf = false
                        }
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(if (isReadingRf) "Reading *#0011#..." else "Read *#0011# RF/CA", fontSize = 11.sp)
                }
                OutlinedButton(
                    onClick = { coroutineScope.launch { BandLockManager.openServiceModeRfInfo() } },
                    modifier = Modifier.weight(0.75f),
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text("Open *#0011#", fontSize = 11.sp)
                }
            }
            smRfSnapshot?.takeIf { it.success }?.let { rf ->
                Spacer(Modifier.height(6.dp))
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(8.dp),
                    color = DarkPanel,
                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text("Live *#0011# Modem RF (SIM ${rf.simSlot + 1})", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = AccentCyan)
                        if (rf.band.isNotBlank() || rf.arfcn.isNotBlank()) {
                            val freq = rf.arfcn.toIntOrNull()?.let { a ->
                                val f = if (a >= 100_000) ModemManager.nrArfcnToFreqMhz(a) else ModemManager.lteEarfcnToFreqMhz(a)
                                ModemManager.formatFreqMhz(f)
                            }.orEmpty()
                            Text("Band: ${rf.band.ifBlank { "?" }}  ARFCN: ${rf.arfcn} ${if (freq.isNotBlank()) "($freq)" else ""}  PCI: ${rf.pci}  BW: ${rf.bandwidthMhz} MHz", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = TextPrimary)
                        }
                        if (rf.scsKhz.isNotBlank() || rf.bwpId.isNotBlank() || rf.ssbId.isNotBlank()) {
                            Text("SCS: ${rf.scsKhz}  BWP: ${rf.bwpId}  SSB: ${rf.ssbId}  RRC: ${rf.rrcState}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = TextSecondary)
                        }
                        if (rf.rsrp.isNotBlank() || rf.sinr.isNotBlank()) {
                            Text("RSRP: ${rf.rsrp} dBm  RSRQ: ${rf.rsrq} dB  SINR: ${rf.sinr} dB  RSSI: ${rf.rssi}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = TextPrimary)
                        }
                        if (rf.ri.isNotBlank() || rf.cqi.isNotBlank() || rf.layers.isNotBlank()) {
                            Text("RI: ${rf.ri}  CQI: ${rf.cqi}  Layers: ${rf.layers}  BLER: ${rf.dlBler}%  TX: ${rf.txPower} dBm", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = TextSecondary)
                        }
                        if (rf.mcsDl.isNotBlank() || rf.mcsUl.isNotBlank()) {
                            Text("DL MCS: ${rf.mcsDl} | UL MCS: ${rf.mcsUl}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = TextSecondary)
                        }
                        if (rf.carrierInfo.isNotBlank()) {
                            Text("CA: ${rf.carrierInfo}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = AccentBlue)
                        }
                        if (rf.neighborCells.isNotEmpty()) {
                            Text("Neighbors: ${rf.neighborCells.joinToString("  ")}", style = MaterialTheme.typography.labelSmall, fontFamily = FontFamily.Monospace, color = TextSecondary)
                        }
                    }
                }
            }
            if (actionMessage.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                FeedbackCard(message = actionMessage)
            }
            if (refreshError.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    if (current == null) "Could not read modem status: $refreshError" else "Refresh issue: $refreshError. Showing the last successful reading.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Warning
                )
            }
        }

        val pageNames = listOf("Overview", "Cells", "Diagnostics", "Controls")
        TabRow(
            selectedTabIndex = selectedPage,
            containerColor = DarkCard,
            contentColor = AccentCyan
        ) {
            pageNames.forEachIndexed { index, label ->
                Tab(
                    selected = selectedPage == index,
                    onClick = { selectedPage = index },
                    text = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                )
            }
        }

        Box(modifier = Modifier.fillMaxSize().weight(1f)) {
            if (current == null && isRefreshing) {
                LoadingBox()
            } else if (current == null) {
                Text(
                    "No telemetry is available yet. Use Refresh to try again.",
                    modifier = Modifier.align(Alignment.TopCenter).padding(24.dp),
                    style = MaterialTheme.typography.bodyMedium,
                    color = TextSecondary
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(top = 8.dp, bottom = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    when (selectedPage) {
                        0 -> OverviewPage(current)
                        1 -> CellsPage(current)
                        2 -> DiagnosticsPage(current)
                        else -> ControlsPage(
                            snapshot = current,
                            isBusy = isControlBusy || isRestartingRil,
                            isRestarting = isRestartingRil,
                            onSettingChange = { setting, enabled ->
                                coroutineScope.launch {
                                    isControlBusy = true
                                    try {
                                        val success = when (setting) {
                                            "smart5g" -> ModemManager.setSmart5G(enabled)
                                            else -> ModemManager.setNrPowerSaving(enabled)
                                        }
                                        refreshTelemetry()
                                        actionMessage = if (success) {
                                            "Write and property/settings readback matched. This does not confirm modem behavior."
                                        } else {
                                            "The write or readback check failed. The displayed value is the latest available readback."
                                        }
                                    } catch (error: Exception) {
                                        actionMessage = "Could not update the setting: ${error.message ?: "unknown error"}"
                                    } finally {
                                        isControlBusy = false
                                    }
                                }
                            },
                            onRestartRil = { restartDialogVisible = true }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun OverviewPage(snapshot: ModemScreenSnapshot) {
    val cells = snapshot.cells
    val servingNr = cells.nrCells.firstOrNull { it.isServing }
    val servingLte = cells.lteCells.firstOrNull { it.isServing }
    val dataRat = currentRat(snapshot)
    val dataRegistration = displayReported(snapshot.diagnostics["dataRegistration"])

    SectionCard(
        title = "Network at a glance",
        icon = Icons.Filled.SignalCellularAlt,
        subtitle = "Android telephony service-state summary"
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("DATA RAT", dataRat, "Current data radio technology", AccentCyan, Modifier.weight(1f))
            MetricTile("DATA REGISTRATION", dataRegistration, "Android service-state report", AccentBlue, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        InfoRow("Carrier", snapshot.device.operator.ifBlank { "Not reported" })
        InfoRow("PLMN", snapshot.device.plmn.ifBlank { "Not reported" }, isMono = true)
        InfoRow("Voice RAT", displayReported(snapshot.cells.voiceRat.ifBlank { snapshot.diagnostics["voiceRat"] }), isMono = true)
    }

    if (servingNr != null) {
        SectionCard(
            title = "NR serving-cell report",
            icon = Icons.Filled.CellTower,
            subtitle = "CellInfo reported this as registered",
            badge = { StatusPill("SERVING", true, activeColor = Success) }
        ) {
            InfoRow("Band", displayReported(servingNr.bands), isMono = true)
            InfoRow("NR-ARFCN", servingNr.arfcn.takeIf { it > 0 }?.toString() ?: "Not reported", isMono = true)
            InfoRow("Physical cell ID", displayReported(servingNr.pci), isMono = true)
            InfoRow("Tracking area", displayReported(servingNr.tac), isMono = true)
            InfoRow("Downlink bandwidth", servingNr.bandwidthMhz.takeIf { it > 0 }?.let { "$it MHz" } ?: "Not reported")
            InfoRow("Cell operator", servingNr.operator.ifBlank { snapshot.device.operator.ifBlank { "Not reported" } })
            Spacer(Modifier.height(6.dp))
            SignalBar("SS-RSRP", servingNr.ssRsrp, -140, -44, infoText = modemFieldExplanation("SS-RSRP"))
            SignalBar("SS-SINR", servingNr.ssSinr, -20, 30, "dB", infoText = modemFieldExplanation("SS-SINR"))
            SignalBar("SS-RSRQ", servingNr.ssRsrq, -20, -3, "dB", infoText = modemFieldExplanation("SS-RSRQ"))
        }
    } else {
        SectionCard(title = "NR serving cell", icon = Icons.Filled.CellTower) {
            Text(
                "No registered NR cell was returned in this sample. This alone does not prove that 5G is unavailable.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }

    if (servingLte != null || cells.hasSyntheticServingCell) {
        SectionCard(
            title = if (cells.isCarrierAggregation) "LTE serving-cell report" else "LTE cell report",
            icon = Icons.Filled.SignalCellularAlt,
            subtitle = if (cells.hasSyntheticServingCell && servingLte == null) "Service-state fallback; CellInfo returned no LTE cell" else "CellInfo registered-cell details"
        ) {
            if (servingLte != null) {
                InfoRow("Band", displayReported(servingLte.bands), isMono = true)
                InfoRow("EARFCN", servingLte.earfcn.takeIf { it > 0 }?.toString() ?: "Not reported", isMono = true)
                InfoRow("Physical cell ID", displayReported(servingLte.pci), isMono = true)
                InfoRow("Tracking area", displayReported(servingLte.tac), isMono = true)
                InfoRow("Bandwidth", servingLte.bandwidthMhz.takeIf { it > 0 }?.let { "$it MHz" } ?: "Not reported")
                Spacer(Modifier.height(6.dp))
                SignalBar("RSRP", servingLte.rsrp, -140, -44, infoText = modemFieldExplanation("RSRP"))
                SignalBar("RSRQ", servingLte.rsrq, -20, -3, "dB", infoText = modemFieldExplanation("RSRQ"))
                SignalBar("RSSNR", servingLte.rssnr, -20, 50, "dB", infoText = modemFieldExplanation("RSSNR"))
            } else {
                InfoRow("Band", displayReported(cells.syntheticBand), isMono = true)
                InfoRow("EARFCN", cells.syntheticEarfcn.takeIf { it > 0 }?.toString() ?: "Not reported", isMono = true)
                InfoRow("Physical cell ID", cells.syntheticPci.takeIf { it >= 0 }?.toString() ?: "Not reported", isMono = true)
                InfoRow("Bandwidth", cells.syntheticBwMhz.takeIf { it > 0 }?.let { "$it MHz" } ?: "Not reported")
                Text(
                    "Fallback values are derived from Android service state and are not a complete CellInfo record.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
            if (cells.isCarrierAggregation) {
                InfoRow("Android carrier-aggregation flag", "Reported true")
            }
            if (cells.totalBandwidthMhz > 0) {
                InfoRow("Reported aggregate bandwidth", "${cells.totalBandwidthMhz} MHz")
            }
        }
    }

    SectionCard(
        title = "Vendor RIL signal sample",
        icon = Icons.Filled.SignalCellularAlt,
        subtitle = "Separate vendor property sample; timing and RAT may differ from CellInfo"
    ) {
        SignalBar("RIL RSRP", snapshot.signal.rsrp, -140, -44, infoText = modemFieldExplanation("RSRP"))
        SignalBar("RIL RSRQ", snapshot.signal.rsrq, -20, -3, "dB", infoText = modemFieldExplanation("RSRQ"))
        SignalBar("RIL SINR", snapshot.signal.sinr, -20, 50, "dB", infoText = modemFieldExplanation("SINR"))
        InfoRow("RIL network type", snapshot.signal.networkType.ifBlank { "Not reported" })
    }
}

@Composable
private fun CellsPage(snapshot: ModemScreenSnapshot) {
    val cells = snapshot.cells
    SectionCard(
        title = "Physical channel configuration",
        icon = Icons.Filled.Layers,
        subtitle = "Android mPhysicalChannelConfigs readback",
        badge = {
            StatusPill(
                label = "${cells.componentCarriers.size} reported",
                active = cells.componentCarriers.isNotEmpty(),
                activeColor = AccentBlue
            )
        }
    ) {
        InfoRow("Android carrier-aggregation flag", displayReported(snapshot.diagnostics["isUsingCarrierAggregation"]))
        InfoRow("Component carriers listed", cells.componentCarriers.size.toString())
        if (cells.totalBandwidthMhz > 0) InfoRow("Reported total bandwidth", "${cells.totalBandwidthMhz} MHz")
        if (cells.componentCarriers.isEmpty()) {
            Text(
                "No physical-channel entries were returned. The carrier-aggregation flag and an empty carrier list can disagree on some vendor builds.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        } else {
            cells.componentCarriers.forEachIndexed { index, carrier ->
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(top = 7.dp),
                    color = DarkPanel,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, DarkCardBorder)
                ) {
                    Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${carrier.rat.ifBlank { "Carrier" }} ${if (carrier.isPrimary) "primary" else "secondary"} ${index + 1}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = if (carrier.isPrimary) AccentBlue else TextPrimary
                            )
                            if (carrier.isPrimary) StatusPill("PRIMARY", true, activeColor = AccentBlue)
                        }
                        InfoRow("Band", carrier.band.takeIf { it > 0 }?.let { "${carrier.rat} $it" } ?: "Not reported", isMono = true)
                        InfoRow("Channel", carrier.channelNumber.takeIf { it > 0 }?.toString() ?: "Not reported", isMono = true)
                        InfoRow("Bandwidth", carrier.bandwidthMhz.takeIf { it > 0 }?.let { "$it MHz" } ?: "Not reported")
                        InfoRow("Physical cell ID", carrier.pci.takeIf { it >= 0 }?.toString() ?: "Not reported", isMono = true)
                        InfoRow("Frequency range", displayReported(carrier.frequencyRange))
                    }
                }
            }
        }
    }

    if (cells.nrCells.isNotEmpty()) {
        SectionCard(title = "NR cell observations (${cells.nrCells.size})", icon = Icons.Filled.CellTower) {
            cells.nrCells.forEachIndexed { index, cell ->
                ObservedCellCard(
                    title = "NR ${cell.bands.ifBlank { "band not reported" }}",
                    subtitle = "ARFCN ${cell.arfcn.takeIf { it > 0 }?.toString() ?: "not reported"} • PCI ${displayReported(cell.pci)}",
                    isServing = cell.isServing,
                    details = listOf(
                        "Tracking area" to displayReported(cell.tac),
                        "Bandwidth" to (cell.bandwidthMhz.takeIf { it > 0 }?.let { "$it MHz" } ?: "Not reported"),
                        "Operator" to cell.operator.ifBlank { "Not reported" }
                    ),
                    readings = listOf(
                        SignalReading("SS-RSRP", cell.ssRsrp, -140, -44),
                        SignalReading("SS-SINR", cell.ssSinr, -20, 30, "dB"),
                        SignalReading("SS-RSRQ", cell.ssRsrq, -20, -3, "dB")
                    ),
                    index = index
                )
            }
        }
    }

    if (cells.lteCells.isNotEmpty()) {
        SectionCard(title = "LTE cell observations (${cells.lteCells.size})", icon = Icons.Filled.SignalCellularAlt) {
            cells.lteCells.forEachIndexed { index, cell ->
                ObservedCellCard(
                    title = "LTE ${cell.bands.ifBlank { "band not reported" }}",
                    subtitle = "EARFCN ${cell.earfcn.takeIf { it > 0 }?.toString() ?: "not reported"} • PCI ${displayReported(cell.pci)}",
                    isServing = cell.isServing,
                    details = listOf(
                        "Tracking area" to displayReported(cell.tac),
                        "Bandwidth" to (cell.bandwidthMhz.takeIf { it > 0 }?.let { "$it MHz" } ?: "Not reported"),
                        "Operator" to cell.operator.ifBlank { "Not reported" }
                    ),
                    readings = listOf(
                        SignalReading("RSRP", cell.rsrp, -140, -44),
                        SignalReading("RSRQ", cell.rsrq, -20, -3, "dB"),
                        SignalReading("RSSNR", cell.rssnr, -30, 50, "dB")
                    ),
                    index = index
                )
            }
        }
    }

    if (cells.wcdmaCells.isNotEmpty() || cells.gsmCells.isNotEmpty()) {
        SectionCard(title = "Legacy radio observations", icon = Icons.Filled.Memory) {
            cells.wcdmaCells.forEachIndexed { index, cell ->
                ObservedCellCard(
                    title = "WCDMA${if (cell.isServing) " • serving" else " • neighbor ${index + 1}"}",
                    subtitle = "UARFCN ${cell.arfcn.takeIf { it > 0 }?.toString() ?: "not reported"} • PSC ${displayReported(cell.psc)}",
                    isServing = cell.isServing,
                    details = listOf("LAC" to displayReported(cell.lac), "Operator" to cell.operator.ifBlank { "Not reported" }),
                    readings = listOf(
                        SignalReading("RSCP", cell.rscp.takeIf { it != 0 } ?: -999, -120, -25),
                        SignalReading("Ec/No", cell.ecNo.takeIf { it != 0 } ?: -999, -30, 0, "dB")
                    ),
                    index = index
                )
            }
            cells.gsmCells.forEachIndexed { index, cell ->
                ObservedCellCard(
                    title = "GSM${if (cell.isServing) " • serving" else " • neighbor ${index + 1}"}",
                    subtitle = "ARFCN ${cell.arfcn.takeIf { it > 0 }?.toString() ?: "not reported"} • CID ${displayReported(cell.cid)}",
                    isServing = cell.isServing,
                    details = listOf("LAC" to displayReported(cell.lac), "BSIC" to displayReported(cell.bsic), "Operator" to cell.operator.ifBlank { "Not reported" }),
                    readings = listOf(SignalReading("RSSI", cell.rssi.takeIf { it != 0 } ?: -999, -120, -20)),
                    index = index
                )
            }
        }
    }

    if (cells.nrCells.isEmpty() && cells.lteCells.isEmpty() && cells.wcdmaCells.isEmpty() && cells.gsmCells.isEmpty()) {
        SectionCard(title = "Cell observations", icon = Icons.Filled.CellTower) {
            Text(
                "Android returned no CellInfo records in this sample. The service-state and registration details remain available on Overview and Diagnostics.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        }
    }
}

@Composable
private fun DiagnosticsPage(snapshot: ModemScreenSnapshot) {
    val diagnostics = snapshot.diagnostics
    SectionCard(
        title = "Android service-state diagnostics",
        icon = Icons.Filled.BugReport,
        subtitle = "Availability flags are not the same as an active bearer"
    ) {
        InfoRow("Data RAT", displayReported(diagnostics["activeDataRat"]), isMono = true)
        InfoRow("Voice RAT", displayReported(diagnostics["voiceRat"]), isMono = true)
        InfoRow("Data registration", displayReported(diagnostics["dataRegistration"]))
        InfoRow("Voice registration", displayReported(diagnostics["voiceRegistration"]))
        InfoRow("NR available", displayReported(diagnostics["isNrAvailable"]))
        InfoRow("EN-DC available", displayReported(diagnostics["isEnDcAvailable"]))
        InfoRow("Dual-connectivity restricted", displayReported(diagnostics["isDcNrRestricted"]))
        InfoRow("NR frequency-range code", displayReported(diagnostics["mNrFrequencyRange"]), isMono = true)
        InfoRow("ARFCN RSRP boost field", displayReported(diagnostics["mArfcnRsrpBoost"]), isMono = true)
        InfoRow("Channel number", displayReported(diagnostics["channelNumber"]), isMono = true)
        InfoRow("Reported component bandwidths", displayReported(diagnostics["componentBandwidths"]))
    }

    SectionCard(
        title = "Mobile-data interface counters",
        icon = Icons.Filled.Memory,
        subtitle = "Non-zero rmnet/ccmni interfaces found in /proc/net/dev"
    ) {
        val interfaceStats = diagnostics["mobileInterfaceStats"].orEmpty()
        if (interfaceStats.isBlank() || interfaceStats == "No active rmnet/ccmni counters reported") {
            Text("No non-zero mobile interface counters were reported.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
        } else {
            Text(
                interfaceStats,
                style = MaterialTheme.typography.labelSmall,
                color = TextPrimary,
                fontFamily = FontFamily.Monospace,
                lineHeight = 18.sp
            )
        }
        Spacer(Modifier.height(5.dp))
        Text(
            "Counters are cumulative kernel interface totals, not current throughput. Several rmnet interfaces may be active for different data contexts.",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
    }

    SectionCard(
        title = "IMS and NR vendor-property readbacks",
        icon = Icons.Filled.SignalCellularAlt,
        subtitle = "Stored property values only; not IMS registration or call capability"
    ) {
        val properties = snapshot.modem.propertyReadbacks
        listOf(
            "VoLTE property" to "volte",
            "VoWiFi property" to "vowifi",
            "ViLTE property" to "vilte",
            "VoNR property" to "vonr",
            "EN-DC property" to "endc",
            "NR enabled property" to "nrEnabled",
            "NR SA mode property" to "nrSaMode",
            "NR NSA mode property" to "nrNsaMode"
        ).forEach { (label, key) ->
            InfoRow(label, displayProperty(properties[key]), isMono = true)
        }
        Text(
            "A value of 1 means the property reads 1; it does not prove the service is registered or that the modem honored it.",
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
    }

    SectionCard(
        title = "RF / SAR and capability readbacks",
        icon = Icons.Filled.Settings,
        subtitle = "Read-only property/sysfs values; no RF controls"
    ) {
        InfoRow("RIL backoff state", snapshot.rf.backoffState, isMono = true)
        InfoRow("RIL SAR control", snapshot.rf.sarControl, isMono = true)
        InfoRow("Grip SAR sysfs value", snapshot.rf.gripSarEnabled, isMono = true)
        InfoRow("Grip notification sysfs value", snapshot.rf.gripNotificationEnabled, isMono = true)
        InfoRow("Grip sensor state", snapshot.rf.gripState, isMono = true)
        InfoRow("SAR disabled property", snapshot.rf.sarDisabledProperty, isMono = true)
        InfoRow("Dynamic SAR property", snapshot.rf.dynamicSarProperty, isMono = true)
        InfoRow("NR 256-QAM property", snapshot.rf.nr256QamProperty, isMono = true)
        InfoRow("LTE 256-QAM property", snapshot.rf.lte256QamProperty, isMono = true)
        InfoRow("NR CA maximum property", snapshot.rf.nrCaMaxProperty, isMono = true)
        InfoRow("LTE CA maximum property", snapshot.rf.lteCaMaxProperty, isMono = true)
        Spacer(Modifier.height(4.dp))
        Text(
            "These values do not measure transmit power, confirm SAR enforcement, prove feature activation, or predict throughput.",
            style = MaterialTheme.typography.labelSmall,
            color = Warning
        )
    }

    SectionCard(title = "Device and radio software", icon = Icons.Filled.Memory) {
        InfoRow("Model", snapshot.device.model.ifBlank { "Not reported" })
        InfoRow("Android", snapshot.device.android.ifBlank { "Not reported" })
        InfoRow("Baseband", snapshot.device.baseband.ifBlank { "Not reported" })
        InfoRow("RIL implementation", snapshot.device.ril.ifBlank { "Not reported" })
        InfoRow("SIM 1 state", snapshot.modem.sim1State.ifBlank { "Not reported" })
        InfoRow("SIM 2 state", snapshot.modem.sim2State.ifBlank { "Not reported" })
        InfoRow("Preferred network mode code", snapshot.modem.networkMode.takeIf { it >= 0 }?.toString() ?: "Not reported", isMono = true)
        InfoRow("User-allowed network types", displayReported(diagnostics["userAllowedNetworkTypes"]))
    }
}

@Composable
private fun ControlsPage(
    snapshot: ModemScreenSnapshot,
    isBusy: Boolean,
    isRestarting: Boolean,
    onSettingChange: (String, Boolean) -> Unit,
    onRestartRil: () -> Unit
) {
    SectionCard(
        title = "Experimental configuration readbacks",
        icon = Icons.Filled.Settings,
        subtitle = "Writes are verified only against the setting/property value"
    ) {
        Text(
            "These controls may be unsupported by the vendor firmware. A matching readback does not confirm that Android or the modem applied the requested behavior. Leave unchanged unless you understand the network impact.",
            style = MaterialTheme.typography.bodySmall,
            color = Warning
        )
        Spacer(Modifier.height(8.dp))
        PropertySwitch(
            title = "Smart 5G global setting",
            summary = "Stored setting only; adaptive 5G behavior is not verified here.",
            readback = snapshot.diagnostics["smart5g"],
            enabled = !isBusy,
            onCheckedChange = { onSettingChange("smart5g", it) }
        )
        Spacer(Modifier.height(8.dp))
        PropertySwitch(
            title = "NR power-saving vendor property",
            summary = "Vendor property readback; power use or radio behavior is not confirmed.",
            readback = snapshot.diagnostics["nr5gPowerSaving"],
            enabled = !isBusy,
            onCheckedChange = { onSettingChange("nrPowerSaving", it) }
        )
    }

    SectionCard(
        title = "Radio service action",
        icon = Icons.Filled.Refresh,
        subtitle = "Only send a restart request when a brief cellular outage is acceptable"
    ) {
        OutlinedButton(
            onClick = onRestartRil,
            enabled = !isBusy,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Warning)
        ) {
            if (isRestarting) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Warning)
                Spacer(Modifier.width(8.dp))
            }
            Text(if (isRestarting) "Requesting radio service restart…" else "Restart RIL service")
        }
        Text(
            "The app reports whether the request was accepted; it cannot guarantee that the service restarted or re-registered.",
            modifier = Modifier.padding(top = 6.dp),
            style = MaterialTheme.typography.labelSmall,
            color = TextSecondary
        )
    }
}

@Composable
private fun PropertySwitch(
    title: String,
    summary: String,
    readback: String?,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val value = readback?.trim().orEmpty()
    val isKnown = value == "0" || value == "1"
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = DarkPanel,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, DarkCardBorder)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Text(summary, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Text(
                    "Current readback: ${displayProperty(value)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = if (isKnown) AccentBlue else Warning,
                    fontFamily = FontFamily.Monospace
                )
            }
            Switch(
                checked = value == "1",
                enabled = enabled && isKnown,
                onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(checkedTrackColor = AccentBlue)
            )
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, detail: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        modifier = modifier,
        color = color.copy(alpha = 0.08f),
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.3f))
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 9.sp)
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                color = color,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(detail, style = MaterialTheme.typography.labelSmall, color = TextSecondary, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ObservedCellCard(
    title: String,
    subtitle: String,
    isServing: Boolean,
    details: List<Pair<String, String>>,
    readings: List<SignalReading>,
    index: Int
) {
    Surface(
        modifier = Modifier.fillMaxWidth().padding(top = if (index == 0) 2.dp else 6.dp),
        color = DarkPanel,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (isServing) AccentBlue.copy(alpha = 0.5f) else DarkCardBorder)
    ) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                if (isServing) StatusPill("SERVING", true, activeColor = Success)
            }
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontFamily = FontFamily.Monospace)
            details.forEach { (label, value) -> InfoRow(label, value) }
            readings.forEach { reading ->
                SignalBar(
                    reading.label,
                    reading.value,
                    reading.min,
                    reading.max,
                    reading.unit,
                    infoText = modemFieldExplanation(reading.label)
                )
            }
        }
    }
}

private fun currentRat(snapshot: ModemScreenSnapshot): String {
    val display = snapshot.cells.activeRatDisplay.trim()
    if (display.isNotBlank() && !display.equals("unknown", ignoreCase = true)) return display
    val raw = snapshot.cells.activeRat.takeIf { it.isNotBlank() }
        ?: snapshot.diagnostics["activeDataRat"].orEmpty()
    return when {
        raw.contains("NR", ignoreCase = true) || raw.contains("5G", ignoreCase = true) -> "5G NR"
        raw.equals("LTE", ignoreCase = true) -> "4G LTE"
        raw.isBlank() || raw.equals("unknown", ignoreCase = true) -> "Not reported"
        else -> raw
    }
}

private fun displayReported(value: String?): String {
    val cleaned = value?.trim().orEmpty()
    return if (cleaned.isBlank() || cleaned == "—" || cleaned == "-999" || cleaned == "?" || cleaned.equals("unknown", true)) {
        "Not reported"
    } else {
        cleaned
    }
}

private fun displayProperty(value: String?): String {
    val cleaned = value?.trim().orEmpty()
    return if (cleaned.isBlank() || cleaned == "—" || cleaned.equals("Not reported", true)) "Not reported" else cleaned
}

@Composable
private fun InfoRow(label: String, value: String, isMono: Boolean = false) {
    var showExplanation by remember { mutableStateOf(false) }
    Row(
        modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                modifier = Modifier.weight(1f),
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall
            )
            Box(
                modifier = Modifier
                    .size(24.dp)
                    .clickable(role = Role.Button) { showExplanation = true }
                    .semantics {
                        contentDescription = "Explain $label"
                        role = Role.Button
                    },
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Filled.Info,
                    contentDescription = null,
                    tint = AccentBlue.copy(alpha = 0.8f),
                    modifier = Modifier.size(13.dp)
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Text(
            value,
            modifier = Modifier.weight(1f),
            color = TextPrimary,
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            fontFamily = if (isMono) FontFamily.Monospace else FontFamily.Default,
            textAlign = TextAlign.End
        )
    }
    if (showExplanation) {
        AlertDialog(
            onDismissRequest = { showExplanation = false },
            title = { Text(label) },
            text = { Text(modemFieldExplanation(label)) },
            confirmButton = {
                TextButton(onClick = { showExplanation = false }) { Text("Got it") }
            }
        )
    }
}

private fun modemFieldExplanation(label: String): String {
    val normalized = label.lowercase(Locale.ROOT)
    return when {
        "rsrp" in normalized -> "Reference-signal received power, typically shown in dBm. A more negative reading generally means a weaker received signal. It is not a speed measurement."
        "rsrq" in normalized -> "Reference-signal received quality, shown in dB. It reflects signal quality/interference and should be compared only for the same radio technology and sampling source."
        "sinr" in normalized || "rssnr" in normalized -> "Signal-to-interference-and-noise ratio, shown in dB. Higher values generally indicate a cleaner radio signal; it does not directly report throughput."
        "rssi" in normalized -> "Received Signal Strength Indicator, shown in dBm. It includes total received power in the channel and is not directly comparable to RSRP."
        "rscp" in normalized -> "Received Signal Code Power for WCDMA, shown in dBm. More negative readings generally mean weaker received code power."
        "ec/no" in normalized || "ecno" in normalized -> "WCDMA Ec/No is a pilot-channel energy-to-noise ratio in dB. Higher values generally indicate better quality."
        "arfcn" in normalized || "earfcn" in normalized || "uarfcn" in normalized || "channel" in normalized -> "Radio channel number used to identify a carrier frequency. NR, LTE, and WCDMA use different numbering ranges, so values are not interchangeable."
        "physical cell id" in normalized || normalized == "pci" -> "Physical Cell ID identifies a radio cell within its technology and frequency context. It is not a unique device or tower identifier."
        "tracking area" in normalized || normalized == "tac" || normalized == "lac" -> "Tracking/location-area code used by the cellular network for mobility and registration. It is a network identifier, not a precise geographic location."
        "bandwidth" in normalized -> "Reported channel bandwidth. It describes radio spectrum assigned to this carrier, not guaranteed user speed; aggregation and network load also matter."
        "carrier aggregation" in normalized || "component carrier" in normalized || "aggregate" in normalized -> "Android's carrier-aggregation or component-carrier report. A flag or listed carrier is a framework readback and may not describe every modem-internal state."
        "registration" in normalized -> "Android telephony registration state for voice or data. In-service means registered, but does not guarantee an active call or data session."
        "available" in normalized -> "Android's service-state availability flag. Availability means the network/framework reported support; it is not proof that a bearer is currently active."
        "restricted" in normalized -> "Android's dual-connectivity restriction indicator. It is a service-state flag and does not by itself identify the cause or current user-data path."
        "frequency-range code" in normalized -> "An Android enum-like NR frequency-range report. The raw value is shown; zero/unknown does not identify a specific band."
        "rsrp boost field" in normalized -> "Raw service-state field associated with an ARFCN RSRP adjustment. This is not an observed signal value or a transmit-power measurement."
        "rat" in normalized || "network type" in normalized -> "Radio Access Technology reported for the indicated data or voice context. NR by itself does not distinguish standalone from non-standalone operation."
        "plmn" in normalized -> "Public Land Mobile Network identifier: the operator's mobile country code and mobile network code."
        normalized == "carrier" -> "Carrier name reported by Android telephony properties. This is a display label and may be empty or stale during SIM/network changes."
        "operator" in normalized -> "Carrier/operator label reported by Android or the modem. It may be empty or stale while the SIM or network is changing."
        "interface" in normalized || "counter" in normalized -> "Kernel interface byte counters are cumulative totals since the interface or device counters were initialized; they are not live throughput."
        "sar" in normalized || "backoff" in normalized || "grip" in normalized -> "Raw vendor property or sysfs readback related to radio/SAR state. It is not a transmit-power measurement and does not prove that a protection mechanism is active or inactive."
        "property" in normalized || "readback" in normalized || "mode code" in normalized -> "This is a raw stored setting/property value. It does not by itself confirm that Android or the modem applied the behavior."
        "sim" in normalized -> "SIM state reported by Android's telephony properties. A reported state is not a complete diagnostic of SIM, account, or network provisioning."
        "frequency range" in normalized -> "Frequency-range value reported by the Android physical-channel configuration. Unknown or missing values are shown without guessing a band."
        "model" in normalized || "android" in normalized || "baseband" in normalized || "ril" in normalized -> "Device or radio-software identifier read from Android system properties; it identifies software/firmware and does not describe signal quality."
        else -> "Read-only value collected from Android telephony, a vendor property, or sysfs. Availability and meaning can vary by device firmware; Not reported means no usable value was returned."
    }
}
