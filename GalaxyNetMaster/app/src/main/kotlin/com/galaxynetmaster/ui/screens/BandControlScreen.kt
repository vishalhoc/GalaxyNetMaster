package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.galaxynetmaster.AllCellInfo
import com.galaxynetmaster.BandLockManager
import com.galaxynetmaster.ModemManager
import com.galaxynetmaster.NrCellDetail
import com.galaxynetmaster.LteCellDetail
import com.galaxynetmaster.WcdmaCellDetail
import com.galaxynetmaster.GsmCellDetail
import com.galaxynetmaster.RootShell
import com.galaxynetmaster.ui.LifecycleAwareEffect
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

// ── Data model for ARFCN lock entries — one entry per ARFCN, with multi-PCI list ──
data class ArfcnLockEntry(
    val arfcn: String,
    val pciList: List<String> = emptyList(), // multiple PCIs per ARFCN (same frequency, diff sectors)
    val label: String,
    val rat: String = "NR"                   // "NR" or "LTE"
) {
    /** Legacy compat: first PCI or empty */
    val pci: String get() = pciList.firstOrNull() ?: ""
    val pciDisplay: String get() = when {
        pciList.isEmpty() -> "Any PCI"
        pciList.size == 1 -> "PCI ${pciList[0]}"
        else -> "PCI [${pciList.joinToString(", ")}]"
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun BandControlScreen() {
    val coroutineScope = rememberCoroutineScope()

    // ── Live Telemetry & States ──────────────────────────────────────────────
    var allCellInfo by remember { mutableStateOf(AllCellInfo()) }
    var currentBandsText by remember { mutableStateOf("") }
    var networkMode by remember { mutableIntStateOf(BandLockManager.NETWORK_MODE_UNAVAILABLE) }
    var observedNetworkMode by remember { mutableIntStateOf(BandLockManager.NETWORK_MODE_UNAVAILABLE) }
    var simSlot by remember { mutableStateOf(0) }
    var sim2Ready by remember { mutableStateOf(false) }
    var loading by remember { mutableStateOf(true) }
    var actionMsg by remember { mutableStateOf("") }
    var selectedPage by remember { mutableIntStateOf(0) }
    var bandInfo by remember { mutableStateOf<Pair<String, String>?>(null) }

    // Band Lock State
    var bandLockState by remember { mutableStateOf(BandLockManager.BandLockState()) }
    var targetCellState by remember { mutableStateOf(BandLockManager.TargetCellState()) }

    // Multi-Band Selection (NR 5G + LTE 4G + 3G WCDMA + 2G GSM)
    var selectedNrBands by remember { mutableStateOf(BandLockManager.NR_BAND_CANDIDATES.toSet()) }
    var selectedLteBands by remember { mutableStateOf(BandLockManager.LTE_BAND_CANDIDATES.toSet()) }
    var selectedWcdmaBands by remember { mutableStateOf(BandLockManager.WCDMA_BAND_CANDIDATES.toSet()) }
    var selectedGsmBands by remember { mutableStateOf(setOf("GSM 850", "GSM 900", "GSM 1800", "GSM 1900")) }
    var readingSmBands by remember { mutableStateOf(false) }

    // Button Loading States
    var applyingBands by remember { mutableStateOf(false) }
    var applyingNr by remember { mutableStateOf(false) }
    var applyingLte by remember { mutableStateOf(false) }
    var applyingWcdma by remember { mutableStateOf(false) }
    var applyingGsm by remember { mutableStateOf(false) }
    var applyingTargetCell by remember { mutableStateOf(false) }
    var modeApplying by remember { mutableStateOf(false) }

    // 5G Carrier Toggles
    var nr5g by remember { mutableStateOf(true) }
    var endc by remember { mutableStateOf(true) }
    var saMode by remember { mutableStateOf(true) }
    var nsaMode by remember { mutableStateOf(true) }

    // Neighbor cell section expanded state
    var neighborExpanded by remember { mutableStateOf(true) }

    // ARFCN / PCI Cell Lock state
    val arfcnLockList = remember { mutableStateListOf<ArfcnLockEntry>() }
    var newArfcnInput by remember { mutableStateOf("") }
    var newPciInput by remember { mutableStateOf("") }    // comma-separated PCIs: "155,156"
    var newLabelInput by remember { mutableStateOf("") }
    var showAddArfcn by remember { mutableStateOf(false) }
    // Prevents re-auto-fill after user explicitly unlocks
    var userExplicitlyUnlocked by remember { mutableStateOf(false) }

    suspend fun refreshTelemetry(syncSelections: Boolean = false) {
        loading = true
        try {
            currentBandsText = ModemManager.getCurrentBands(simSlot)
            val status = ModemManager.getModemStatus(simSlot)
            nr5g = status.nrEnabled
            endc = status.endc
            saMode = status.propertyReadbacks["nrSaMode"] == "1" || status.nrMode.contains("NR_SA")
            nsaMode = status.propertyReadbacks["nrNsaMode"] == "1"
            observedNetworkMode = BandLockManager.getCurrentNetworkMode(simSlot)
            networkMode = observedNetworkMode
            sim2Ready = status.sim2State.equals("READY", ignoreCase = true) || status.sim2State.equals("LOADED", ignoreCase = true)
            if (!sim2Ready && simSlot == 1) simSlot = 0

            // Band Lock & Cell Lock States (per SIM slot)
            bandLockState = BandLockManager.getCurrentBandLockState(simSlot)
            targetCellState = BandLockManager.getCurrentTargetCell()

            // Fetch ALL cell info strictly for the selected SIM slot
            allCellInfo = ModemManager.getAllCellInfo(simSlot)

            // Sync selections if band lock is active or on explicit sync
            if (syncSelections) {
                if (bandLockState.isLocked || bandLockState.nrBands.isNotEmpty() || bandLockState.lteBands.isNotEmpty()) {
                    selectedNrBands = bandLockState.nrBands.toSet()
                    selectedLteBands = bandLockState.lteBands.toSet()
                    if (bandLockState.wcdmaBands.isNotEmpty()) selectedWcdmaBands = bandLockState.wcdmaBands.toSet()
                    if (bandLockState.gsmBands.isNotEmpty()) selectedGsmBands = bandLockState.gsmBands.map { "GSM $it" }.toSet()
                } else {
                    selectedNrBands = BandLockManager.NR_BAND_CANDIDATES.toSet()
                    selectedLteBands = BandLockManager.LTE_BAND_CANDIDATES.toSet()
                }
            }

            loading = false
        } catch (cancelled: CancellationException) {
            loading = false
            throw cancelled
        } catch (_: Exception) {
            loading = false
        }
    }

    fun refresh(syncSelections: Boolean = false) {
        coroutineScope.launch { refreshTelemetry(syncSelections) }
    }

    var hasLoadedBandTelemetry by remember { mutableStateOf(false) }

    LifecycleAwareEffect(Unit) {
        refreshTelemetry(syncSelections = !hasLoadedBandTelemetry)
        hasLoadedBandTelemetry = true
        while (true) {
            delay(30_000)
            refreshTelemetry(syncSelections = false)
        }
    }

    LaunchedEffect(simSlot) {
        refreshTelemetry(syncSelections = true)
    }

    val servingNr = allCellInfo.nrCells.firstOrNull { it.isServing }
    val neighborNr = allCellInfo.nrCells.filter { !it.isServing }
    val servingLte = allCellInfo.lteCells.firstOrNull { it.isServing }
    val neighborLte = allCellInfo.lteCells.filter { !it.isServing }
    val servingWcdma = allCellInfo.wcdmaCells.firstOrNull { it.isServing }
    val servingGsm = allCellInfo.gsmCells.firstOrNull { it.isServing }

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

        val pageNames = listOf("Overview", "Bands", "Cells", "Advanced")
        TabRow(selectedTabIndex = selectedPage, containerColor = DarkCard, contentColor = AccentCyan) {
            pageNames.forEachIndexed { index, label ->
                Tab(selected = selectedPage == index, onClick = { selectedPage = index }, text = { Text(label, maxLines = 1) })
            }
        }

        bandInfo?.let { (title, description) ->
            AlertDialog(
                onDismissRequest = { bandInfo = null },
                title = { Text(title) },
                text = { Text(description) },
                confirmButton = { TextButton(onClick = { bandInfo = null }) { Text("Got it") } },
                containerColor = DarkCard
            )
        }

        if (selectedPage == 1) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = AccentCyan.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.35f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Filled.Verified, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(16.dp))
                    Text("SM-M326B Real Hardware Band Engine: Apply writes directly to Samsung ServiceMode (*#2263#) modem NV (SIM 1 & SIM 2). Exact RF Support verified: NR (12 bands: n1–n78), LTE (16 bands: B1–B66), WCDMA (B1/B2/B4/B5/B8), GSM (850/900/1800/1900). Unlock screen before applying.", style = MaterialTheme.typography.labelSmall, color = TextSecondary, lineHeight = 16.sp)
                }
            }
        }

        // ── SIM Slot Selector (drives telemetry, Network Mode, and *#2263# lock) ──
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = simSlot == 0,
                onClick = { simSlot = 0 },
                label = { Text("SIM 1 (slot 0)") },
                modifier = Modifier.weight(1f)
            )
            FilterChip(
                selected = simSlot == 1,
                onClick = { if (sim2Ready) simSlot = 1 else actionMsg = "SIM 2 is not ready." },
                enabled = sim2Ready,
                label = { Text(if (sim2Ready) "SIM 2 (slot 1)" else "SIM 2 (absent)") },
                modifier = Modifier.weight(1f)
            )
        }

        // ── 0. Real Modem Band Engine Quick Bar ───────────────────────────────
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(12.dp),
            colors = CardDefaults.cardColors(containerColor = DarkCard),
            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.5f))
        ) {
            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "Real *#2263# Modem Band Lock (SIM ${simSlot + 1})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = AccentCyan
                        )
                        Text(
                            "${bandLockState.source}: ${bandLockState.displayBands}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        enabled = !readingSmBands && !applyingBands,
                        onClick = {
                            coroutineScope.launch {
                                readingSmBands = true
                                val (st, msg) = BandLockManager.readRealModemBands(simSlot)
                                actionMsg = msg
                                if (st != null) {
                                    bandLockState = st
                                    selectedNrBands = st.nrBands.toSet()
                                    selectedLteBands = st.lteBands.toSet()
                                    selectedWcdmaBands = st.wcdmaBands.toSet()
                                    selectedGsmBands = st.gsmBands.map { "GSM $it" }.toSet()
                                }
                                readingSmBands = false
                            }
                        },
                        modifier = Modifier.weight(1.1f),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentCyan),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) {
                        Text(if (readingSmBands) "Reading..." else "Read *#2263#", color = Color.Black, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    }
                    OutlinedButton(
                        onClick = { coroutineScope.launch { BandLockManager.openServiceModeBandSelection() } },
                        modifier = Modifier.weight(0.95f),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) { Text("Open *#2263#", fontSize = 11.sp) }
                    OutlinedButton(
                        onClick = { coroutineScope.launch { BandLockManager.openServiceModeRfInfo() } },
                        modifier = Modifier.weight(0.95f),
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)
                    ) { Text("Open *#0011#", fontSize = 11.sp) }
                }
            }
        }

        if (selectedPage == 0) {
        // ── 1. Active Radio Dashboard ─────────────────────────────────────────
        SectionCard(
            title = "Active Radio Dashboard",
            icon = Icons.Filled.Analytics,
            subtitle = "Android-reported serving bands and signal quality",
            badge = {
                IconButton(onClick = { refresh() }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = AccentBlue)
                }
            }
        ) {
            if (loading && allCellInfo.nrCells.isEmpty() && allCellInfo.lteCells.isEmpty()) {
                LoadingBox()
            } else {
                // Active RAT badge row
                val activeRat = allCellInfo.activeRatDisplay.ifBlank { allCellInfo.activeRat }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Active:", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    RatBadge(activeRat, when {
                        activeRat.contains("NR") || activeRat.contains("5G") -> AccentCyan
                        activeRat.contains("LTE+") || activeRat.contains("CA") -> Color(0xFF60A5FA)
                        activeRat.contains("LTE") -> AccentBlue
                        activeRat.contains("WCDMA") || activeRat.contains("3G") -> Warning
                        activeRat.contains("GSM") || activeRat.contains("2G") -> TextSecondary
                        else -> TextSecondary
                    })
                    if (allCellInfo.channelNumber > 0) {
                        val freqLabel = ModemManager.formatFreqMhz(allCellInfo.frequencyMhz)
                        Text(
                            if (freqLabel.isNotBlank()) "Ch: ${allCellInfo.channelNumber} • $freqLabel" else "Ch: ${allCellInfo.channelNumber}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    // Show total aggregated bandwidth if CA, else primary BW
                    val displayBw = if (allCellInfo.isCarrierAggregation && allCellInfo.totalBandwidthMhz > 0)
                        allCellInfo.totalBandwidthMhz else allCellInfo.cellBandwidthMhz
                    if (displayBw > 0) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = AccentCyan.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.4f))
                        ) {
                            Text(
                                "${displayBw} MHz${if (allCellInfo.isCarrierAggregation) " total" else ""}",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = AccentCyan,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    if (allCellInfo.isCarrierAggregation) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = Color(0xFF60A5FA).copy(alpha = 0.15f),
                            border = BorderStroke(1.dp, Color(0xFF60A5FA).copy(alpha = 0.5f))
                        ) {
                            Text(
                                "LTE+ ${allCellInfo.physicalChannelCount}CC",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFF60A5FA),
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))

                // ── Component Carrier Grid (LTE-CA / NR-CA) ────────────────────
                if (allCellInfo.componentCarriers.isNotEmpty()) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0xFF1E3A5F).copy(alpha = 0.5f),
                        border = BorderStroke(1.dp, Color(0xFF60A5FA).copy(alpha = 0.3f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(Icons.Filled.Layers, null, tint = Color(0xFF60A5FA), modifier = Modifier.size(13.dp))
                                Text(
                                    "Component Carriers (${allCellInfo.componentCarriers.size}CC) — Total ${allCellInfo.totalBandwidthMhz} MHz",
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = Color(0xFF60A5FA)
                                )
                            }
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                allCellInfo.componentCarriers.forEachIndexed { idx, cc ->
                                    val ccColor = if (cc.isPrimary) AccentBlue else Color(0xFF7CB9E8)
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = ccColor.copy(alpha = 0.08f),
                                        border = BorderStroke(1.dp, ccColor.copy(alpha = 0.4f))
                                    ) {
                                        Column(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                            horizontalAlignment = Alignment.CenterHorizontally,
                                            verticalArrangement = Arrangement.spacedBy(2.dp)
                                        ) {
                                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                                                Text(
                                                    if (cc.isPrimary) "PCC" else "SCC${idx}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = ccColor,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                                if (cc.isPrimary) Icon(Icons.Filled.Star, null, tint = AccentCyan, modifier = Modifier.size(9.dp))
                                            }
                                            Text(
                                                cc.rat + if (cc.band > 0) " B${cc.band}" else "",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary,
                                                fontFamily = FontFamily.Monospace,
                                                fontSize = 10.sp
                                            )
                                            if (cc.bandwidthMhz > 0) {
                                                Text(
                                                    "${cc.bandwidthMhz} MHz",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    fontWeight = FontWeight.Bold,
                                                    color = ccColor,
                                                    fontSize = 11.sp,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                            }
                                            if (cc.pci >= 0) {
                                                Text(
                                                    "PCI ${cc.pci}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = TextSecondary,
                                                    fontSize = 9.sp,
                                                    fontFamily = FontFamily.Monospace
                                                )
                                            }
                                            if (cc.frequencyRange.isNotBlank() && cc.frequencyRange != "UNKNOWN") {
                                                Text(
                                                    cc.frequencyRange,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = TextSecondary.copy(alpha = 0.7f),
                                                    fontSize = 9.sp
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                // ── Quick clear controls for saved requests ────────────────────
                if (bandLockState.isLocked || targetCellState.isLocked) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Warning.copy(alpha = 0.07f),
                        border = BorderStroke(1.dp, Warning.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.Lock, null, tint = Warning, modifier = Modifier.size(13.dp))
                                    Text(
                                        buildString {
                                            if (bandLockState.isLocked) append("Bands: ${bandLockState.displayBands}")
                                            if (bandLockState.isLocked && targetCellState.isLocked) append("  •  ")
                                            if (targetCellState.isLocked) append("Cell: ${targetCellState.label}")
                                        },
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Warning,
                                        fontFamily = FontFamily.Monospace,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    "Saved request; modem enforcement is not verified",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    fontSize = 10.sp
                                )
                            }
                            Surface(
                                onClick = {
                                    coroutineScope.launch {
                                        applyingBands = true
                                        val msgs = mutableListOf<String>()
                                        if (bandLockState.isLocked) {
                                            msgs += BandLockManager.clearBandLock(simSlot)
                                            selectedNrBands = BandLockManager.NR_BAND_CANDIDATES.toSet()
                                            selectedLteBands = BandLockManager.LTE_BAND_CANDIDATES.toSet()
                                        }
                                        if (targetCellState.isLocked) {
                                            arfcnLockList.clear()
                                            msgs += BandLockManager.clearTargetCell(forceClearSavedState = true)
                                        }
                                        actionMsg = msgs.joinToString("\n").ifBlank { "No active locks to clear." }
                                        refresh(syncSelections = true)
                                        applyingBands = false
                                    }
                                },
                                shape = RoundedCornerShape(8.dp),
                                color = Warning.copy(alpha = 0.15f),
                                border = BorderStroke(1.dp, Warning.copy(alpha = 0.5f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.LockOpen, null, tint = Warning, modifier = Modifier.size(14.dp))
                                    Text(
                                        "Unlock All",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = Warning
                                    )
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                // Compare requested bands with Android's serving-cell reports.
                if (bandLockState.isLocked) {
                    fun nrBandMatches(locked: String, serving: String): Boolean =
                        BandLockManager.isBandMatch(serving, locked)
                    val nrBandSignal: Map<String, NrCellDetail?> = bandLockState.nrBands.associateWith { lockedBand ->
                        allCellInfo.nrCells.firstOrNull { nrBandMatches(lockedBand, it.bands) }
                    }
                    val lteBandSignal: Map<String, LteCellDetail?> = bandLockState.lteBands.associateWith { lockedBand ->
                        allCellInfo.lteCells.firstOrNull { BandLockManager.isBandMatch(it.bands, lockedBand) }
                    }
                    val hasAnyBand = nrBandSignal.isNotEmpty() || lteBandSignal.isNotEmpty()
                    if (hasAnyBand) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = DarkPanel,
                            border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.25f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                        Icon(Icons.Filled.Lock, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(12.dp))
                                        Text("Requested bands vs serving cells", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = AccentBlue)
                                    }
                                    val servingBandMatches = listOfNotNull(
                                        servingNr?.takeIf { bandLockState.nrBands.isNotEmpty() }?.let { cell ->
                                            bandLockState.nrBands.any { nrBandMatches(it, cell.bands) }
                                        },
                                        servingLte?.takeIf { bandLockState.lteBands.isNotEmpty() }?.let { cell ->
                                            bandLockState.lteBands.any { it.equals(cell.bands, ignoreCase = true) }
                                        }
                                    )
                                    val matchLabel = when {
                                        servingBandMatches.isEmpty() -> "REQUESTED RAT NOT REPORTED"
                                        servingBandMatches.all { it } -> "SERVING BAND INCLUDED"
                                        servingBandMatches.any { it } -> "PARTIAL RAT REPORT"
                                        else -> "SERVING OUTSIDE REQUEST"
                                    }
                                    val matchColor = when {
                                        servingBandMatches.isEmpty() -> TextSecondary
                                        servingBandMatches.any { it } -> Success
                                        else -> Warning
                                    }
                                    Text(
                                        matchLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = matchColor,
                                        fontSize = 9.sp
                                    )
                                }
                                // NR bands grid
                                if (nrBandSignal.isNotEmpty()) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        nrBandSignal.forEach { (band, cell) ->
                                            val isServing = cell?.isServing == true
                                            val rsrp = cell?.ssRsrp ?: 0
                                            val sinr = cell?.ssSinr ?: 0
                                            val hasSignal = cell != null && rsrp in -140..-44
                                            val bandColor = when {
                                                isServing -> AccentCyan
                                                hasSignal -> AccentBlue
                                                else -> TextSecondary
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = bandColor.copy(alpha = 0.08f),
                                                border = BorderStroke(1.dp, bandColor.copy(alpha = 0.4f))
                                            ) {
                                                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                                        Text(band, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = bandColor, fontFamily = FontFamily.Monospace)
                                                        if (isServing) Icon(Icons.Filled.Star, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(10.dp))
                                                    }
                                                    if (hasSignal) {
                                                        Text("${rsrp} dBm", style = MaterialTheme.typography.labelSmall, color = when { rsrp >= -80 -> Success; rsrp >= -100 -> Warning; else -> Color(0xFFEF4444) }, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                                        if (sinr != 0) Text("${sinr} dB", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                                    } else {
                                                        Text(if (cell == null) "No Data" else "No Sig", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 9.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                                // LTE bands grid
                                if (lteBandSignal.isNotEmpty()) {
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        lteBandSignal.forEach { (band, cell) ->
                                            val isServing = cell?.isServing == true
                                            val rsrp = cell?.rsrp ?: 0
                                            val rsrq = cell?.rsrq ?: 0
                                            val hasSignal = cell != null && rsrp in -140..-44
                                            val bandColor = when {
                                                isServing -> AccentBlue
                                                hasSignal -> Color(0xFF7CB9E8)
                                                else -> TextSecondary
                                            }
                                            Surface(
                                                shape = RoundedCornerShape(8.dp),
                                                color = bandColor.copy(alpha = 0.08f),
                                                border = BorderStroke(1.dp, bandColor.copy(alpha = 0.4f))
                                            ) {
                                                Column(modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                                                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                                        Text(band, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = bandColor, fontFamily = FontFamily.Monospace)
                                                        if (isServing) Icon(Icons.Filled.Star, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(10.dp))
                                                    }
                                                    if (hasSignal) {
                                                        Text("${rsrp} dBm", style = MaterialTheme.typography.labelSmall, color = when { rsrp >= -80 -> Success; rsrp >= -100 -> Warning; else -> Color(0xFFEF4444) }, fontSize = 10.sp, fontFamily = FontFamily.Monospace)
                                                        if (rsrq != 0) Text("${rsrq} dB", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 9.sp, fontFamily = FontFamily.Monospace)
                                                    } else {
                                                        Text(if (cell == null) "Standby" else "No Sig", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 9.sp)
                                                    }
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }

                // 5G NR serving cell card
                servingNr?.let { cell ->
                    val isThisBandLocked = bandLockState.nrBands.any { locked ->
                        BandLockManager.isBandMatch(cell.bands, locked)
                    }
                    ActiveCellCard(
                        rat = "5G NR",
                        ratColor = AccentCyan,
                        band = cell.bands,
                        arfcn = cell.arfcn.toString(),
                        bwMhz = cell.bandwidthMhz,
                        pci = cell.pci,
                        rsrp = cell.ssRsrp,
                        rsrq = cell.ssRsrq,
                        sinr = cell.ssSinr,
                        level = cell.level,
                        operator = cell.operator,
                        locked = isThisBandLocked,
                        onLock = {
                            coroutineScope.launch {
                                if (applyingNr || applyingBands) return@launch
                                if (isThisBandLocked) {
                                    applyingNr = true
                                    actionMsg = BandLockManager.clearBandLock(simSlot)
                                    selectedNrBands = BandLockManager.NR_BAND_CANDIDATES.toSet()
                                    selectedLteBands = BandLockManager.LTE_BAND_CANDIDATES.toSet()
                                    refresh(syncSelections = true)
                                    applyingNr = false
                                } else {
                                    applyingNr = true
                                    val targetBand = if (cell.bands.equals("n77", true)) "n78" else cell.bands
                                    selectedNrBands = setOf(targetBand)
                                    selectedLteBands = emptySet()
                                    actionMsg = BandLockManager.lockCombinedBands(selectedNrBands, selectedLteBands, simSlot)
                                    refresh(syncSelections = true)
                                    applyingNr = false
                                }
                            }
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                }

                // 4G LTE serving cell card
                servingLte?.let { cell ->
                    val isLteBandLocked = bandLockState.lteBands.any { BandLockManager.isBandMatch(cell.bands, it) }
                    ActiveCellCard(
                        rat = "4G LTE",
                        ratColor = AccentBlue,
                        band = cell.bands,
                        arfcn = cell.earfcn.toString(),
                        bwMhz = cell.bandwidthMhz,
                        pci = cell.pci,
                        rsrp = cell.rsrp,
                        rsrq = cell.rsrq,
                        sinr = cell.rssnr,
                        level = cell.level,
                        operator = cell.operator,
                        locked = isLteBandLocked,
                        onLock = {
                            coroutineScope.launch {
                                if (applyingLte || applyingBands) return@launch
                                applyingLte = true
                                if (isLteBandLocked) {
                                    actionMsg = BandLockManager.clearBandLock(simSlot)
                                    selectedNrBands = BandLockManager.NR_BAND_CANDIDATES.toSet()
                                    selectedLteBands = BandLockManager.LTE_BAND_CANDIDATES.toSet()
                                } else {
                                    val norm = com.galaxynetmaster.ModemManager.normalizeBandCode(cell.bands)
                                    selectedNrBands = emptySet()
                                    selectedLteBands = setOf(norm)
                                    actionMsg = BandLockManager.lockCombinedBands(selectedNrBands, selectedLteBands, simSlot)
                                }
                                refresh(syncSelections = true)
                                applyingLte = false
                            }
                        }
                    )
                    Spacer(Modifier.height(6.dp))
                }

                // 3G WCDMA serving cell card
                servingWcdma?.let { cell ->
                    ActiveCellCardSimple(
                        rat = "3G WCDMA",
                        ratColor = Warning,
                        band = "UARFCN ${cell.arfcn}",
                        psc = cell.psc,
                        rscp = cell.rscp,
                        ecNo = cell.ecNo,
                        level = cell.level,
                        operator = cell.operator
                    )
                    Spacer(Modifier.height(6.dp))
                }

                // 2G GSM serving cell card
                servingGsm?.let { cell ->
                    ActiveCellCardSimple(
                        rat = "2G GSM",
                        ratColor = TextSecondary,
                        band = "ARFCN ${cell.arfcn}",
                        psc = cell.cid,
                        rscp = cell.rssi,
                        ecNo = cell.bitErrorRate,
                        level = cell.level,
                        operator = cell.operator
                    )
                }

                if (servingNr == null && servingLte == null && servingWcdma == null && servingGsm == null && !loading) {
                    // ── Fallback: synthetic serving cell from serviceState ───────
                    if (allCellInfo.hasSyntheticServingCell && allCellInfo.syntheticEarfcn > 0) {
                        // Build a minimal synthetic card from mPhysicalChannelConfigs data
                        val ccCount = allCellInfo.componentCarriers.size
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = AccentBlue.copy(alpha = 0.06f),
                            border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.3f)),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(4.dp),
                                        color = AccentBlue.copy(alpha = 0.2f)
                                    ) {
                                        Text(
                                            if (allCellInfo.isCarrierAggregation) "LTE+ (${ccCount}CC)" else "4G LTE",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = AccentBlue,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                    Text("Serving Cell (serviceState)", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 10.sp)
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                                    Column {
                                        Text("Band", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 9.sp)
                                        Text(
                                            allCellInfo.syntheticBand.ifBlank { "B? (EARFCN ${allCellInfo.syntheticEarfcn})" },
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimary,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                    Column {
                                        Text("EARFCN", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 9.sp)
                                        Text(
                                            "${allCellInfo.syntheticEarfcn}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            color = TextPrimary,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                    if (allCellInfo.syntheticPci >= 0) {
                                        Column {
                                            Text("PCI", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 9.sp)
                                            Text(
                                                "${allCellInfo.syntheticPci}",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = TextPrimary,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        }
                                    }
                                    if (allCellInfo.cellBandwidthMhz > 0) {
                                        Column {
                                            Text("BW", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 9.sp)
                                            Text(
                                                "${allCellInfo.cellBandwidthMhz} MHz",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = AccentCyan,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        }
                                    }
                                }
                                Text(
                                    "ℹ CellInfo API returned no cells (Samsung MTK limitation on LTE-CA). Data shown from serviceState + physical channel config.",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary.copy(alpha = 0.6f),
                                    fontSize = 9.sp,
                                    lineHeight = 13.sp
                                )
                            }
                        }
                    } else {
                        Text(
                            "No active cells found. Tap Refresh to re-scan.",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                            modifier = Modifier.padding(8.dp)
                        )
                    }
                }
            }
        }

        if (actionMsg.isNotBlank()) {
            FeedbackCard(message = actionMsg)
        }

        // ── Requested profile and serving-cell comparison ─────────────────────
        if (bandLockState.isLocked && !loading) {
            val requestedNrMismatch = bandLockState.nrBands.isNotEmpty() && servingNr != null &&
                bandLockState.nrBands.none { BandLockManager.isBandMatch(servingNr.bands, it) }
            val requestedNrNotReported = bandLockState.nrBands.isNotEmpty() && servingNr == null
            val requestedLteMismatch = bandLockState.lteBands.isNotEmpty() && servingLte != null &&
                bandLockState.lteBands.none { BandLockManager.isBandMatch(servingLte.bands, it) }

            if (requestedNrMismatch || requestedNrNotReported || requestedLteMismatch) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Warning.copy(alpha = 0.07f),
                    border = BorderStroke(1.dp, Warning.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Info, null, tint = Warning, modifier = Modifier.size(14.dp))
                            Text(
                                "Requested filter differs from live report",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = Warning
                            )
                        }
                        val explanation = when {
                            requestedNrNotReported -> "Android did not report a serving NR cell. This does not prove there is no coverage or that the vendor filter is enforced."
                            requestedNrMismatch -> "Requested NR bands: ${bandLockState.nrBands.joinToString()}. Android currently reports ${servingNr?.bands} on ARFCN ${servingNr?.arfcn}. Vendor properties may be ignored or overridden by the network."
                            requestedLteMismatch -> "Requested LTE bands: ${bandLockState.lteBands.joinToString()}. Android currently reports ${servingLte?.bands}. This app cannot confirm the modem applied the filter."
                            else -> ""
                        }
                        if (explanation.isNotBlank()) {
                            Text(
                                explanation,
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                lineHeight = 16.sp
                            )
                        }
                        LoadingOutlinedButton(
                            text = "Clear saved request",
                            onClick = {
                                coroutineScope.launch {
                                    applyingBands = true
                                    actionMsg = BandLockManager.clearBandLock()
                                    selectedNrBands = BandLockManager.NR_BAND_CANDIDATES.toSet()
                                    selectedLteBands = BandLockManager.LTE_BAND_CANDIDATES.toSet()
                                    refresh()
                                    applyingBands = false
                                }
                            },
                            modifier = Modifier.fillMaxWidth(),
                            isLoading = applyingBands,
                            icon = Icons.Filled.LockOpen
                        )
                    }
                }
            }
        }

        // ── 2. NR-CA Analysis Card ────────────────────────────────────────────
        val isNrActive = allCellInfo.activeRat.contains("NR")
        val nrArfcn = servingNr?.arfcn ?: 0
        val nrBwMhz = servingNr?.bandwidthMhz ?: 0
        val nrBand = servingNr?.bands ?: "—"
        val nrRsrp = servingNr?.ssRsrp ?: 0
        val nrSinr = servingNr?.ssSinr ?: 0
        val nrCarrierCount = allCellInfo.componentCarriers.count { it.rat.equals("NR", ignoreCase = true) }
        val nrCaReported = nrCarrierCount > 1
        val totalBwActive = if (nrBwMhz > 0) "${nrBwMhz} MHz" else "Bandwidth not reported"

        SectionCard(
            title = "Live 5G NR Status",
            icon = Icons.Filled.StackedLineChart,
            subtitle = "Serving NR cell and carrier aggregation as reported by Android",
            badge = {
                StatusPill(
                    label = if (nrCarrierCount == 0) "NOT REPORTED" else if (nrCaReported) "NR-CA REPORTED" else "1 NR CARRIER",
                    active = nrCaReported,
                    activeColor = if (nrCaReported) Success else Warning
                )
            }
        ) {
            // Primary Status Banner
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (nrCaReported) Success.copy(alpha = 0.07f) else DarkPanel,
                border = BorderStroke(1.dp, if (nrCaReported) Success.copy(alpha = 0.4f) else DarkCardBorder),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                if (nrCaReported) "NR carrier aggregation reported" else if (nrCarrierCount == 1) "One NR carrier reported" else "NR carrier details unavailable",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = if (nrCaReported) Success else TextPrimary
                            )
                            Text(
                                if (nrCaReported) "$nrCarrierCount NR component carriers reported"
                                else if (isNrActive) "Serving $nrBand • $totalBwActive"
                                else "No serving NR cell reported by Android",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text(
                                if (nrCarrierCount > 0) "${nrCarrierCount}CC" else "—",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Bold,
                                color = if (nrCaReported) Success else AccentCyan,
                                fontFamily = FontFamily.Monospace
                            )
                            Text("Component Carriers", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 9.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Deep Analysis Rows
            InfoRow("NR aggregation", when { nrCaReported -> "Multiple NR carriers reported"; nrCarrierCount == 1 -> "One NR carrier reported; not proof of device maximum"; else -> "Android did not expose NR carrier count" })
            InfoRow("Serving NR cell", if (isNrActive && nrBand != "—") "$nrBand • ARFCN $nrArfcn" else "Not currently reported")
            InfoRow("Serving channel bandwidth", if (nrBwMhz > 0) "$nrBwMhz MHz (reported)" else "Not reported")
            InfoRow("Signal quality", if (nrRsrp in -140..-44) "ssRSRP ${nrRsrp} dBm • ssSINR ${nrSinr} dB" else "NR signal values unavailable")
            InfoRow("Radio technology", allCellInfo.activeRat.ifBlank { "Unknown" })

            Spacer(Modifier.height(8.dp))

            // Why CA is not active — explanation
            if (!nrCaReported) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Warning.copy(alpha = 0.06f),
                    border = BorderStroke(1.dp, Warning.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Filled.Info, contentDescription = null, tint = Warning, modifier = Modifier.size(14.dp))
                            Text("Why is CA not active?", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Warning)
                        }
                        Spacer(Modifier.height(2.dp))
                        Text("Only Android-reported physical channel entries are counted here. A missing secondary carrier may reflect RIL reporting limits, not proof that the network or handset lacks aggregation support.", style = MaterialTheme.typography.labelSmall, color = TextSecondary, lineHeight = 18.sp)
                    }
                }

                Spacer(Modifier.height(8.dp))
            }

            Surface(
                shape = RoundedCornerShape(10.dp),
                color = AccentBlue.copy(alpha = 0.06f),
                border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.AutoMirrored.Filled.CompareArrows, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(14.dp))
                        Text("Carrier aggregation availability", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = AccentBlue)
                    }
                    Text(
                        "Band filters do not create carrier aggregation or advertise handset capability. The carrier schedules aggregation based on modem capability, signal and network configuration.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        lineHeight = 16.sp
                    )
                    InfoRow("Android-reported physical channels", allCellInfo.componentCarriers.size.toString())
                    InfoRow("Android CA flag (any RAT)", if (allCellInfo.isCarrierAggregation) "Active" else "Not reported as active")
                }
            }
        }

        }

        if (selectedPage == 1) {
        // ── 3. Band Selection Summary + Master Real *#2263# Lock ──────────────
        SectionCard(
            title = "Real Modem Band Lock (SIM ${simSlot + 1})",
            icon = Icons.Filled.ElectricMeter,
            subtitle = "Applies 5G NR + 4G LTE + 3G + 2G directly into M326B modem NV via *#2263#",
            badge = {
                Surface(
                    color = AccentCyan.copy(alpha = 0.15f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.4f))
                ) {
                    Text(
                        "${selectedNrBands.size + selectedLteBands.size} bands",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = AccentCyan,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        ) {
            val nrCount = selectedNrBands.size
            val lteCount = selectedLteBands.size

            // Master Lock Button
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Apply Combined (${nrCount} NR + ${lteCount} LTE)",
                    onClick = {
                        coroutineScope.launch {
                            if (applyingBands) return@launch
                            if (selectedNrBands.isEmpty() && selectedLteBands.isEmpty() && selectedWcdmaBands.isEmpty() && selectedGsmBands.isEmpty()) {
                                actionMsg = "⚠️ Please select at least one NR, LTE, WCDMA, or GSM band"
                                return@launch
                            }
                            applyingBands = true
                            val gsmNums = selectedGsmBands.map { it.filter { c -> c.isDigit() } }.filter { it.isNotBlank() }.toSet()
                            actionMsg = BandLockManager.lockCombinedBands(
                                nrBands = selectedNrBands,
                                lteBands = selectedLteBands,
                                simSlot = simSlot,
                                wcdmaBands = selectedWcdmaBands,
                                gsmBands = gsmNums
                            )
                            refresh(syncSelections = true)
                            applyingBands = false
                        }
                    },
                    modifier = Modifier.weight(1.3f),
                    isLoading = applyingBands,
                    icon = Icons.Filled.Lock,
                    containerColor = AccentBlue
                )
                LoadingOutlinedButton(
                    text = "Unlock All",
                    onClick = {
                        coroutineScope.launch {
                            if (applyingBands) return@launch
                            applyingBands = true
                            actionMsg = BandLockManager.clearBandLock(simSlot)
                            selectedNrBands = BandLockManager.NR_BAND_CANDIDATES.toSet()
                            selectedLteBands = BandLockManager.LTE_BAND_CANDIDATES.toSet()
                            selectedWcdmaBands = BandLockManager.WCDMA_BAND_CANDIDATES.toSet()
                            selectedGsmBands = setOf("GSM 850", "GSM 900", "GSM 1800", "GSM 1900")
                            refresh(syncSelections = true)
                            applyingBands = false
                        }
                    },
                    modifier = Modifier.weight(0.9f),
                    isLoading = applyingBands,
                    icon = Icons.Filled.Restore
                )
            }

            Spacer(Modifier.height(10.dp))

            InfoRow("5G NR request", if (selectedNrBands.isNotEmpty()) selectedNrBands.joinToString(", ") else "Unrestricted / no NR filter")
            InfoRow("4G LTE request", if (selectedLteBands.isNotEmpty()) selectedLteBands.joinToString(", ") else "Unrestricted / no LTE filter")
            InfoRow("3G WCDMA Bands", if (selectedWcdmaBands.isNotEmpty()) selectedWcdmaBands.joinToString(", ") else "None")
            InfoRow("2G GSM Bands", if (selectedGsmBands.isNotEmpty()) selectedGsmBands.joinToString(", ") else "None")

            InfoRow("Current user-mode readback", BandLockManager.NETWORK_MODES.entries.firstOrNull { it.value == observedNetworkMode }?.key ?: "Not reported")
            InfoRow("Serving NR band", servingNr?.bands ?: "Not reported")
            InfoRow("Band enforcement", "Not confirmed by Android; check serving-cell telemetry")
        }

        // ── 4. 5G NR Band Selection ───────────────────────────────────────────
        SectionCard(
            title = "5G NR Bands (Sub-6 GHz)",
            icon = Icons.Filled.SignalCellularAlt,
            subtitle = "Choose bands to request; carrier, firmware and location determine what connects",
            badge = {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = AccentCyan.copy(alpha = 0.15f),
                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.4f))
                ) {
                    Text(
                        "${selectedNrBands.size} selected",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = AccentCyan,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { selectedNrBands = BandLockManager.NR_BAND_CANDIDATES.toSet() },
                        modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = DarkPanel)
                    ) { Text("Select all candidates", style = MaterialTheme.typography.labelSmall, color = TextPrimary) }
                    Button(
                        onClick = { selectedNrBands = emptySet() },
                        modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = DarkPanel)
                    ) { Text("Clear selection", style = MaterialTheme.typography.labelSmall, color = TextSecondary) }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { selectedNrBands = setOf("n78", "n28") },
                        modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue.copy(alpha = 0.2f)),
                        border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.4f))
                    ) { Text("Jio (n78+n28)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = AccentBlue) }
                    Button(
                        onClick = { selectedNrBands = setOf("n78", "n3") },
                        modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Warning.copy(alpha = 0.2f)),
                        border = BorderStroke(1.dp, Warning.copy(alpha = 0.4f))
                    ) { Text("Airtel (n78+n3)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Warning) }
                }
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BandLockManager.NR_BAND_CANDIDATES.forEach { band ->
                    val isSelected = selectedNrBands.contains(band)
                    val isServing = (servingNr?.bands == band)
                    val chipAccent = when (band) {
                        "n78", "n77" -> AccentCyan
                        "n28", "n20" -> AccentBlue
                        else -> Color(0xFF60A5FA)
                    }
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedNrBands = if (isSelected) selectedNrBands - band else selectedNrBands + band },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                if (isServing) {
                                    Icon(Icons.Filled.Star, contentDescription = "Serving", tint = if (isSelected) chipAccent else AccentCyan, modifier = Modifier.size(11.dp))
                                }
                                Text(band, style = MaterialTheme.typography.labelSmall, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
                            }
                        },
                        shape = RoundedCornerShape(20.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = chipAccent.copy(alpha = 0.2f),
                            selectedLabelColor = chipAccent,
                            containerColor = DarkPanel,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = if (isSelected) chipAccent.copy(alpha = 0.6f) else DarkCardBorder
                        )
                    )
                    IconButton(
                        onClick = { bandInfo = band to BandLockManager.bandDescription(band) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Filled.Info, contentDescription = "About $band", tint = AccentCyan, modifier = Modifier.size(15.dp))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "${selectedNrBands.size} selected • ${if (servingNr?.bands?.let { it in selectedNrBands } == true) "serving band included" else "serving band not selected or unavailable"}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Apply 5G-only (SIM ${simSlot + 1})",
                    onClick = {
                        coroutineScope.launch {
                            if (applyingNr || applyingBands) return@launch
                            if (selectedNrBands.isEmpty()) {
                                actionMsg = "⚠️ Please select at least one 5G NR band"
                                return@launch
                            }
                            applyingNr = true
                            actionMsg = BandLockManager.lockCombinedBands(selectedNrBands, emptySet(), simSlot)
                            refresh(syncSelections = true)
                            applyingNr = false
                        }
                    },
                    modifier = Modifier.weight(1.3f),
                    isLoading = applyingNr,
                    icon = Icons.Filled.Lock,
                    containerColor = AccentBlue
                )
                LoadingOutlinedButton(
                    text = "Reset to All",
                    onClick = { selectedNrBands = BandLockManager.NR_BAND_CANDIDATES.toSet() },
                    modifier = Modifier.weight(0.9f),
                    icon = Icons.Filled.Restore
                )
            }
        }

        // ── 5. 4G LTE Band Selection ──────────────────────────────────────────
        SectionCard(
            title = "4G LTE Bands (Carrier Aggregation)",
            icon = Icons.Filled.NetworkCell,
            subtitle = "Select LTE bands for a vendor request; Android does not report modem enforcement",
            badge = {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = AccentCyan.copy(alpha = 0.15f),
                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.4f))
                ) {
                    Text(
                        "${selectedLteBands.size} selected",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = AccentCyan,
                        fontFamily = FontFamily.Monospace,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                    )
                }
            }
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { selectedLteBands = BandLockManager.LTE_BAND_CANDIDATES.toSet() },
                        modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = DarkPanel)
                    ) { Text("Select all candidates", style = MaterialTheme.typography.labelSmall, color = TextPrimary) }
                    Button(
                        onClick = { selectedLteBands = emptySet() },
                        modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = DarkPanel)
                    ) { Text("Clear selection", style = MaterialTheme.typography.labelSmall, color = TextSecondary) }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { selectedLteBands = setOf("B3", "B5", "B40") },
                        modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue.copy(alpha = 0.2f)),
                        border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.4f))
                    ) { Text("Jio LTE (B3+B5+B40)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = AccentBlue) }
                    Button(
                        onClick = { selectedLteBands = setOf("B1", "B3", "B8", "B40") },
                        modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Warning.copy(alpha = 0.2f)),
                        border = BorderStroke(1.dp, Warning.copy(alpha = 0.4f))
                    ) { Text("Airtel LTE (B1+B3+B8)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Warning) }
                }
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                BandLockManager.LTE_BAND_CANDIDATES.forEach { band ->
                    val isSelected = selectedLteBands.contains(band)
                    val isServing = servingLte?.let { BandLockManager.isBandMatch(it.bands, band) } == true
                    val chipAccent = when (band) {
                        "B40", "B38", "B41" -> AccentCyan
                        "B3", "B7" -> AccentBlue
                        "B1", "B28" -> Warning
                        else -> Color(0xFF94A3B8)
                    }
                    FilterChip(
                        selected = isSelected,
                        onClick = { selectedLteBands = if (isSelected) selectedLteBands - band else selectedLteBands + band },
                        label = {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                                if (isServing) {
                                    Icon(Icons.Filled.Star, contentDescription = "Serving", tint = if (isSelected) chipAccent else AccentBlue, modifier = Modifier.size(11.dp))
                                }
                                Text(band, style = MaterialTheme.typography.labelSmall, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal)
                            }
                        },
                        shape = RoundedCornerShape(20.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = chipAccent.copy(alpha = 0.2f),
                            selectedLabelColor = chipAccent,
                            containerColor = DarkPanel,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = if (isSelected) chipAccent.copy(alpha = 0.6f) else DarkCardBorder
                        )
                    )
                    IconButton(
                        onClick = { bandInfo = band to BandLockManager.bandDescription(band) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(Icons.Filled.Info, contentDescription = "About $band", tint = AccentCyan, modifier = Modifier.size(15.dp))
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "${selectedLteBands.size} selected • ${if (servingLte?.let { s -> selectedLteBands.any { BandLockManager.isBandMatch(s.bands, it) } } == true) "serving band included" else "serving band not selected or unavailable"}",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Apply 4G-only (SIM ${simSlot + 1})",
                    onClick = {
                        coroutineScope.launch {
                            if (applyingLte || applyingBands) return@launch
                            if (selectedLteBands.isEmpty()) {
                                actionMsg = "⚠️ Please select at least one 4G LTE band"
                                return@launch
                            }
                            applyingLte = true
                            actionMsg = BandLockManager.lockCombinedBands(emptySet(), selectedLteBands, simSlot)
                            refresh(syncSelections = true)
                            applyingLte = false
                        }
                    },
                    modifier = Modifier.weight(1.3f),
                    isLoading = applyingLte,
                    icon = Icons.Filled.Lock,
                    containerColor = AccentBlue
                )
                LoadingOutlinedButton(
                    text = "Reset to All",
                    onClick = { selectedLteBands = BandLockManager.LTE_BAND_CANDIDATES.toSet() },
                    modifier = Modifier.weight(0.9f),
                    icon = Icons.Filled.Restore
                )
            }
        }

        // ── 6. 3G WCDMA Band Selection ────────────────────────────────────────
        val wcdmaBandOptions = listOf("B1 (2100)", "B2 (1900)", "B4 (1700)", "B5 (850)", "B8 (900)")
        SectionCard(
            title = "3G WCDMA Band Selection",
            icon = Icons.Filled.NetworkCell,
            subtitle = "Lock 3G UMTS/WCDMA carrier frequencies"
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { selectedWcdmaBands = setOf("B1", "B5", "B8", "B2") },
                        modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = DarkPanel)
                    ) { Text("All 3G On", style = MaterialTheme.typography.labelSmall, color = TextPrimary) }
                    Button(
                        onClick = { selectedWcdmaBands = emptySet() },
                        modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = DarkPanel)
                    ) { Text("All 3G Off", style = MaterialTheme.typography.labelSmall, color = TextSecondary) }
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Button(
                        onClick = { selectedWcdmaBands = setOf("B5", "B8") },
                        modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Warning.copy(alpha = 0.2f)),
                        border = BorderStroke(1.dp, Warning.copy(alpha = 0.4f))
                    ) { Text("Jio/Vi (B5+B8)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Warning) }
                    Button(
                        onClick = { selectedWcdmaBands = setOf("B1", "B8") },
                        modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                        shape = RoundedCornerShape(8.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Warning.copy(alpha = 0.2f)),
                        border = BorderStroke(1.dp, Warning.copy(alpha = 0.4f))
                    ) { Text("Airtel (B1+B8)", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = Warning) }
                }
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                wcdmaBandOptions.forEach { opt ->
                    val bandCode = opt.substringBefore(" ")
                    val isSelected = selectedWcdmaBands.contains(bandCode)
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedWcdmaBands = if (isSelected) selectedWcdmaBands - bandCode else selectedWcdmaBands + bandCode
                        },
                        label = { Text(opt, style = MaterialTheme.typography.labelSmall, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal) },
                        shape = RoundedCornerShape(20.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = Warning.copy(alpha = 0.2f),
                            selectedLabelColor = Warning,
                            containerColor = DarkPanel,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = if (isSelected) Warning.copy(alpha = 0.6f) else DarkCardBorder
                        )
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Selected: ${selectedWcdmaBands.size} bands (${if (selectedWcdmaBands.isNotEmpty()) selectedWcdmaBands.joinToString(", ") else "None"})",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Apply 3G Bands (*#2263#)",
                    onClick = {
                        coroutineScope.launch {
                            if (applyingWcdma || applyingBands) return@launch
                            if (selectedWcdmaBands.isEmpty()) {
                                actionMsg = "⚠️ Select at least one WCDMA band first."
                                return@launch
                            }
                            applyingWcdma = true
                            actionMsg = BandLockManager.applyRealModemBands(
                                simSlot = simSlot,
                                nrBands = emptySet(),
                                lteBands = emptySet(),
                                wcdmaBands = selectedWcdmaBands
                            ).second
                            refresh(syncSelections = true)
                            applyingWcdma = false
                        }
                    },
                    modifier = Modifier.weight(1.3f),
                    isLoading = applyingWcdma,
                    icon = Icons.Filled.Lock,
                    containerColor = Warning
                )
                LoadingOutlinedButton(
                    text = "Reset to All",
                    onClick = { selectedWcdmaBands = setOf("B1", "B5", "B8", "B2") },
                    modifier = Modifier.weight(0.9f),
                    icon = Icons.Filled.Restore
                )
            }
        }

        // ── 7. 2G GSM Band Selection ──────────────────────────────────────────
        val gsmBandOptions = listOf("GSM 850", "GSM 900", "GSM 1800", "GSM 1900")
        SectionCard(
            title = "2G GSM Band Selection",
            icon = Icons.Filled.CellTower,
            subtitle = "Lock 2G GSM carrier frequencies"
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Button(
                    onClick = { selectedGsmBands = setOf("GSM 850", "GSM 900", "GSM 1800", "GSM 1900") },
                    modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = DarkPanel)
                ) { Text("All 2G On", style = MaterialTheme.typography.labelSmall, color = TextPrimary) }
                Button(
                    onClick = { selectedGsmBands = emptySet() },
                    modifier = Modifier.weight(1f).heightIn(min = 34.dp),
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 4.dp),
                    shape = RoundedCornerShape(8.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = DarkPanel)
                ) { Text("All 2G Off", style = MaterialTheme.typography.labelSmall, color = TextSecondary) }
            }
            Spacer(Modifier.height(10.dp))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                gsmBandOptions.forEach { band ->
                    val isSelected = selectedGsmBands.contains(band)
                    FilterChip(
                        selected = isSelected,
                        onClick = {
                            selectedGsmBands = if (isSelected) selectedGsmBands - band else selectedGsmBands + band
                        },
                        label = { Text(band, style = MaterialTheme.typography.labelSmall, fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal) },
                        shape = RoundedCornerShape(20.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = TextSecondary.copy(alpha = 0.25f),
                            selectedLabelColor = TextPrimary,
                            containerColor = DarkPanel,
                            labelColor = TextSecondary
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true,
                            selected = isSelected,
                            borderColor = if (isSelected) TextSecondary.copy(alpha = 0.6f) else DarkCardBorder
                        )
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "Selected: ${selectedGsmBands.size} bands (${if (selectedGsmBands.isNotEmpty()) selectedGsmBands.joinToString(", ") else "None"})",
                style = MaterialTheme.typography.labelSmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Apply 2G Bands (*#2263#)",
                    onClick = {
                        coroutineScope.launch {
                            if (applyingGsm || applyingBands) return@launch
                            if (selectedGsmBands.isEmpty()) {
                                actionMsg = "⚠️ Select at least one GSM band first."
                                return@launch
                            }
                            applyingGsm = true
                            val gsmNums = selectedGsmBands.map { it.filter { c -> c.isDigit() } }.filter { it.isNotBlank() }.toSet()
                            actionMsg = BandLockManager.applyRealModemBands(
                                simSlot = simSlot,
                                nrBands = emptySet(),
                                lteBands = emptySet(),
                                gsmBands = gsmNums
                            ).second
                            refresh(syncSelections = true)
                            applyingGsm = false
                        }
                    },
                    modifier = Modifier.weight(1.3f),
                    isLoading = applyingGsm,
                    icon = Icons.Filled.Lock,
                    containerColor = Color(0xFF475569)
                )
                LoadingOutlinedButton(
                    text = "Reset to All",
                    onClick = { selectedGsmBands = setOf("GSM 850", "GSM 900", "GSM 1800", "GSM 1900") },
                    modifier = Modifier.weight(0.9f),
                    icon = Icons.Filled.Restore
                )
            }
        }

        // ── 8. Carrier Aggregation Presets ────────────────────────────────────
        SectionCard(
            title = "Carrier band templates",
            icon = Icons.Filled.Bolt,
            subtitle = "Convenience starting points only; they do not guarantee carrier support, aggregation or throughput"
        ) {
            PresetCarrierCard(
                title = "Jio 5G + 4G (n78 + B3/B40)",
                badgeText = "*#2263# Real",
                subtitle = "SIM ${simSlot + 1}: n78 + LTE B3/B40 via modem NV",
                accentColor = AccentCyan,
                onClick = {
                    if (applyingBands) return@PresetCarrierCard
                    selectedNrBands = setOf("n78"); selectedLteBands = setOf("B3", "B40")
                    coroutineScope.launch { applyingBands = true; actionMsg = BandLockManager.lockCombinedBands(selectedNrBands, selectedLteBands, simSlot); refresh(syncSelections = true); applyingBands = false }
                }
            )
            Spacer(Modifier.height(6.dp))
            PresetCarrierCard(
                title = "Jio n78 + B40",
                badgeText = "*#2263# Real",
                subtitle = "SIM ${simSlot + 1}: n78 + LTE B40 via modem NV",
                accentColor = AccentBlue,
                onClick = {
                    if (applyingBands) return@PresetCarrierCard
                    selectedNrBands = setOf("n78"); selectedLteBands = setOf("B40")
                    coroutineScope.launch { applyingBands = true; actionMsg = BandLockManager.lockCombinedBands(selectedNrBands, selectedLteBands, simSlot); refresh(syncSelections = true); applyingBands = false }
                }
            )
            Spacer(Modifier.height(6.dp))
            PresetCarrierCard(
                title = "Jio 5G SA (n78 + n28)",
                badgeText = "*#2263# Real",
                subtitle = "SIM ${simSlot + 1}: n78 + n28 5G SA only",
                accentColor = Success,
                onClick = {
                    if (applyingBands) return@PresetCarrierCard
                    selectedNrBands = setOf("n78", "n28"); selectedLteBands = emptySet()
                    coroutineScope.launch { applyingBands = true; actionMsg = BandLockManager.lockCombinedBands(selectedNrBands, selectedLteBands, simSlot); refresh(syncSelections = true); applyingBands = false }
                }
            )
            Spacer(Modifier.height(6.dp))
            PresetCarrierCard(
                title = "Airtel n78 + LTE B1/B3/B40",
                badgeText = "*#2263# Real",
                subtitle = "SIM ${simSlot + 1}: n78 + LTE B1/B3/B40 via modem NV",
                accentColor = Warning,
                onClick = {
                    if (applyingBands) return@PresetCarrierCard
                    selectedNrBands = setOf("n78"); selectedLteBands = setOf("B1", "B3", "B40")
                    coroutineScope.launch { applyingBands = true; actionMsg = BandLockManager.lockCombinedBands(selectedNrBands, selectedLteBands, simSlot); refresh(syncSelections = true); applyingBands = false }
                }
            )
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = {
                        if (applyingBands) return@Surface
                        selectedNrBands = setOf("n78", "n28"); selectedLteBands = emptySet()
                        coroutineScope.launch { applyingBands = true; actionMsg = BandLockManager.lockCombinedBands(selectedNrBands, selectedLteBands, simSlot); refresh(syncSelections = true); applyingBands = false }
                    },
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp), color = DarkPanel, border = BorderStroke(1.dp, DarkCardBorder)
                ) {
                    Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("💎 Jio 5G SA Dual", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall, color = AccentBlue)
                        Text("n78 + n28 (*#2263#)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }
                Surface(
                    onClick = {
                        if (applyingBands) return@Surface
                        selectedNrBands = setOf("n78"); selectedLteBands = emptySet()
                        coroutineScope.launch { applyingBands = true; actionMsg = BandLockManager.lockCombinedBands(selectedNrBands, selectedLteBands, simSlot); refresh(syncSelections = true); applyingBands = false }
                    },
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp), color = DarkPanel, border = BorderStroke(1.dp, DarkCardBorder)
                ) {
                    Column(modifier = Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("💎 n78 C-Band Only", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall, color = AccentCyan)
                        Text("NR n78 (*#2263#)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    onClick = {
                        if (applyingBands) return@Surface
                        selectedNrBands = emptySet(); selectedLteBands = setOf("B3", "B40")
                        coroutineScope.launch { applyingBands = true; actionMsg = BandLockManager.lockCombinedBands(selectedNrBands, selectedLteBands, simSlot); refresh(syncSelections = true); applyingBands = false }
                    },
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp), color = DarkPanel, border = BorderStroke(1.dp, DarkCardBorder)
                ) {
                    Column(modifier = Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("LTE 2CA: B3+B40", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text("4G only (*#2263#)", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 10.sp)
                    }
                }
                Surface(
                    onClick = {
                        if (applyingBands) return@Surface
                        selectedNrBands = emptySet(); selectedLteBands = setOf("B1", "B3", "B40")
                        coroutineScope.launch { applyingBands = true; actionMsg = BandLockManager.lockCombinedBands(selectedNrBands, selectedLteBands, simSlot); refresh(syncSelections = true); applyingBands = false }
                    },
                    modifier = Modifier.weight(1f), shape = RoundedCornerShape(10.dp), color = DarkPanel, border = BorderStroke(1.dp, DarkCardBorder)
                ) {
                    Column(modifier = Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("LTE 3CA: B1+B3+B40", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = TextPrimary)
                        Text("4G only (*#2263#)", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 10.sp)
                    }
                }
            }
        }

        }

        if (selectedPage == 2) {
        // ── 9. Neighbor Cell Radar ────────────────────────────────────────────
        val totalNeighbors = neighborNr.size + neighborLte.size + allCellInfo.wcdmaCells.filter { !it.isServing }.size + allCellInfo.gsmCells.filter { !it.isServing }.size
        SectionCard(
            title = "Neighbor Cell Radar",
            icon = Icons.Filled.Radar,
            subtitle = "$totalNeighbors neighboring cells visible",
            badge = {
                IconButton(onClick = { neighborExpanded = !neighborExpanded }) {
                    Icon(
                        if (neighborExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                        contentDescription = "Toggle neighbors",
                        tint = AccentBlue
                    )
                }
            }
        ) {
            if (neighborExpanded) {
                if (loading) {
                    LoadingBox()
                } else if (totalNeighbors == 0) {
                    Text(
                        "No neighbor cells visible. Pull refresh to rescan.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(8.dp)
                    )
                } else {
                    // 5G NR neighbors
                    if (neighborNr.isNotEmpty()) {
                        Text(
                            "5G NR Neighbors",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = AccentCyan,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        neighborNr.forEach { cell ->
                            NeighborCellCard(
                                rat = "5G NR",
                                ratColor = AccentCyan,
                                band = cell.bands,
                                arfcn = cell.arfcn,
                                pci = cell.pci,
                                rsrp = cell.ssRsrp,
                                rsrq = cell.ssRsrq,
                                sinr = cell.ssSinr,
                                level = cell.level,
                                onLockCell = {
                                    coroutineScope.launch {
                                        applyingTargetCell = true
                                        val cleanPci = cell.pci.replace("•", "").trim()
                                        val pciList = if (cleanPci.isNotBlank() && cleanPci != "?") listOf(cleanPci) else emptyList()
                                        val entry = ArfcnLockEntry(
                                            arfcn = cell.arfcn.toString(),
                                            pciList = pciList,
                                            label = "NR ${cell.bands} PCI $cleanPci",
                                            rat = "NR"
                                        )
                                        arfcnLockList.clear()
                                        arfcnLockList.add(entry)
                                        actionMsg = BandLockManager.lockTargetCell(cell.arfcn.toString(), pciList)
                                        refresh()
                                        applyingTargetCell = false
                                    }
                                },
                                onAddToList = {
                                    val cleanPci = cell.pci.replace("•", "").trim()
                                    val pciList = if (cleanPci.isNotBlank() && cleanPci != "?") listOf(cleanPci) else emptyList()
                                    val entry = ArfcnLockEntry(
                                        arfcn = cell.arfcn.toString(),
                                        pciList = pciList,
                                        label = "NR ${cell.bands} PCI $cleanPci",
                                        rat = "NR"
                                    )
                                    if (arfcnLockList.none { it.arfcn == entry.arfcn && it.pci == entry.pci }) {
                                        arfcnLockList.add(entry)
                                    }
                                    actionMsg = "➕ Added NR ${cell.bands} ARFCN ${cell.arfcn} to lock cluster"
                                }
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                    }

                    // 4G LTE neighbors
                    if (neighborLte.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "4G LTE Neighbors",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = AccentBlue,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        neighborLte.forEach { cell ->
                            NeighborCellCard(
                                rat = "4G LTE",
                                ratColor = AccentBlue,
                                band = cell.bands,
                                arfcn = cell.earfcn,
                                pci = cell.pci,
                                rsrp = cell.rsrp,
                                rsrq = cell.rsrq,
                                sinr = cell.rssnr,
                                level = cell.level,
                                onLockCell = {
                                    coroutineScope.launch {
                                        applyingTargetCell = true
                                        val cleanPci = cell.pci.replace("•", "").trim()
                                        val pciList = if (cleanPci.isNotBlank() && cleanPci != "?") listOf(cleanPci) else emptyList()
                                        val entry = ArfcnLockEntry(
                                            arfcn = cell.earfcn.toString(),
                                            pciList = pciList,
                                            label = "LTE ${cell.bands} PCI $cleanPci",
                                            rat = "LTE"
                                        )
                                        arfcnLockList.clear()
                                        arfcnLockList.add(entry)
                                        actionMsg = BandLockManager.lockTargetCell(cell.earfcn.toString(), pciList)
                                        refresh()
                                        applyingTargetCell = false
                                    }
                                },
                                onAddToList = {
                                    val cleanPci = cell.pci.replace("•", "").trim()
                                    val pciList = if (cleanPci.isNotBlank() && cleanPci != "?") listOf(cleanPci) else emptyList()
                                    val entry = ArfcnLockEntry(
                                        arfcn = cell.earfcn.toString(),
                                        pciList = pciList,
                                        label = "LTE ${cell.bands} PCI $cleanPci",
                                        rat = "LTE"
                                    )
                                    if (arfcnLockList.none { it.arfcn == entry.arfcn && it.pci == entry.pci }) {
                                        arfcnLockList.add(entry)
                                    }
                                    actionMsg = "➕ Added LTE ${cell.bands} EARFCN ${cell.earfcn} to lock cluster"
                                }
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                    }

                    // 3G WCDMA neighbors
                    val wcdmaNeighbors = allCellInfo.wcdmaCells.filter { !it.isServing }
                    if (wcdmaNeighbors.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "3G WCDMA Neighbors",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Warning,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        wcdmaNeighbors.forEach { cell ->
                            SimpleNeighborCard(
                                rat = "3G",
                                ratColor = Warning,
                                info = "PSC ${cell.psc} • UARFCN ${cell.arfcn} • RSCP ${cell.rscp} dBm • Ec/No ${cell.ecNo} dB"
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                    }

                    // 2G GSM neighbors
                    val gsmNeighbors = allCellInfo.gsmCells.filter { !it.isServing }
                    if (gsmNeighbors.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "2G GSM Neighbors",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = TextSecondary,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        gsmNeighbors.forEach { cell ->
                            SimpleNeighborCard(
                                rat = "2G",
                                ratColor = TextSecondary,
                                info = "ARFCN ${cell.arfcn} • BSIC ${cell.bsic} • RSSI ${cell.rssi} dBm"
                            )
                            Spacer(Modifier.height(4.dp))
                        }
                    }
                }
            }
        }

        // ── 10. ARFCN / PCI Cell Lock ────────────────────────────────────────
        // Auto-fill from serving cell on first load ONLY if a cell lock is already active in state
        // (prevents re-adding after user explicitly unlocks)
        LaunchedEffect(servingNr, servingLte, targetCellState) {
            if (arfcnLockList.isEmpty() && !userExplicitlyUnlocked) {
                // Only auto-populate from state file (persisted lock), not from live serving cell
                if (targetCellState.isLocked && targetCellState.arfcn.isNotBlank()) {
                    val pciList = targetCellState.pciList
                    arfcnLockList.add(ArfcnLockEntry(
                        arfcn = targetCellState.arfcn,
                        pciList = pciList,
                        label = targetCellState.label,
                        rat = if (targetCellState.arfcn.toIntOrNull() ?: 0 > 100000) "NR" else "LTE"
                    ))
                }
            }
        }

        SectionCard(
            title = "ARFCN / PCI Cell Lock",
            icon = Icons.Filled.GpsFixed,
            subtitle = "Real SM-M326B LTE EARFCN + PCI modem NV control (NR uses Band Lock)",
            badge = {
                StatusPill(
                    label = if (targetCellState.isLocked) "MODEM NV" else "FULL",
                    active = targetCellState.isLocked,
                    activeColor = if (targetCellState.isLocked) Warning else Success
                )
            }
        ) {
            // ── Live serving cell info ──
            val hasServingNr = servingNr != null && (servingNr.arfcn) > 0
            val hasServingLte = servingLte != null && (servingLte.earfcn) > 0
            if (hasServingNr || hasServingLte) {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = AccentCyan.copy(alpha = 0.05f),
                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.25f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "📡 Current Serving Cells",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = AccentCyan
                        )
                        servingNr?.let { cell ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RatBadge("5G NR", AccentCyan)
                                        Text(
                                            "ARFCN: ${cell.arfcn}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = AccentCyan,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        if (cell.pci.isNotBlank() && cell.pci != "?") {
                                            Text(
                                                "PCI: ${cell.pci.replace("•", "")}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        }
                                        if (cell.bands.isNotBlank()) {
                                            Text(
                                                "${cell.bands}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary
                                            )
                                        }
                                    }
                                    if (cell.ssRsrp in -140..-44) {
                                        Text(
                                            "ssRSRP ${cell.ssRsrp} dBm • ssSINR ${cell.ssSinr} dB",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                }
                                Surface(
                                    onClick = {
                                        val cleanPci = cell.pci.replace("•", "").trim()
                                        val entry = ArfcnLockEntry(
                                            arfcn = cell.arfcn.toString(),
                                            pciList = if (cleanPci.isNotBlank() && cleanPci != "?") listOf(cleanPci) else emptyList(),
                                            label = "Serving NR ${cell.bands}",
                                            rat = "NR"
                                        )
                                        if (arfcnLockList.none { it.arfcn == entry.arfcn }) {
                                            arfcnLockList.add(entry)
                                        } else {
                                            // Merge PCI into existing entry for this ARFCN
                                            val idx = arfcnLockList.indexOfFirst { it.arfcn == entry.arfcn }
                                            if (idx >= 0 && cleanPci.isNotBlank()) {
                                                val existing = arfcnLockList[idx]
                                                if (!existing.pciList.contains(cleanPci)) {
                                                    arfcnLockList[idx] = existing.copy(pciList = existing.pciList + cleanPci)
                                                }
                                            }
                                        }
                                        actionMsg = "➕ Added serving NR ARFCN ${cell.arfcn} to lock cluster"
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    color = AccentCyan.copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.4f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.Add, null, tint = AccentCyan, modifier = Modifier.size(12.dp))
                                        Text("Add", style = MaterialTheme.typography.labelSmall, color = AccentCyan, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                        servingLte?.let { cell ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        RatBadge("4G LTE", AccentBlue)
                                        Text(
                                            "EARFCN: ${cell.earfcn}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Bold,
                                            color = AccentBlue,
                                            fontFamily = FontFamily.Monospace
                                        )
                                        if (cell.pci.isNotBlank() && cell.pci != "?") {
                                            Text(
                                                "PCI: ${cell.pci.replace("•", "")}",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = TextSecondary,
                                                fontFamily = FontFamily.Monospace
                                            )
                                        }
                                        if (cell.bands.isNotBlank()) {
                                            Text(cell.bands, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                                        }
                                    }
                                    if (cell.rsrp in -140..-44) {
                                        Text(
                                            "RSRP ${cell.rsrp} dBm • RSRQ ${cell.rsrq} dB",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = TextSecondary,
                                            fontFamily = FontFamily.Monospace
                                        )
                                    }
                                }
                                Surface(
                                    onClick = {
                                        val cleanPci = cell.pci.replace("•", "").trim()
                                        val entry = ArfcnLockEntry(
                                            arfcn = cell.earfcn.toString(),
                                            pciList = if (cleanPci.isNotBlank() && cleanPci != "?") listOf(cleanPci) else emptyList(),
                                            label = "Serving LTE ${cell.bands}",
                                            rat = "LTE"
                                        )
                                        if (arfcnLockList.none { it.arfcn == entry.arfcn }) {
                                            arfcnLockList.add(entry)
                                        } else {
                                            val idx = arfcnLockList.indexOfFirst { it.arfcn == entry.arfcn }
                                            if (idx >= 0 && cleanPci.isNotBlank()) {
                                                val existing = arfcnLockList[idx]
                                                if (!existing.pciList.contains(cleanPci)) {
                                                    arfcnLockList[idx] = existing.copy(pciList = existing.pciList + cleanPci)
                                                }
                                            }
                                        }
                                        actionMsg = "➕ Added serving LTE EARFCN ${cell.earfcn} to lock cluster"
                                    },
                                    shape = RoundedCornerShape(8.dp),
                                    color = AccentBlue.copy(alpha = 0.12f),
                                    border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.4f))
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Filled.Add, null, tint = AccentBlue, modifier = Modifier.size(12.dp))
                                        Text("Add", style = MaterialTheme.typography.labelSmall, color = AccentBlue, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }

            // ── Quick Presets ──
            Text("⚡ Quick Presets", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = TextSecondary)
            Spacer(Modifier.height(6.dp))
            TargetPresetRow(
                title = "Jio n78 — ARFCN 634080 (Sector 1)",
                detail = "PCI 155",
                onClick = {
                    val e = ArfcnLockEntry("634080", listOf("155"), "Jio n78 S1", "NR")
                    if (arfcnLockList.none { it.arfcn == e.arfcn }) arfcnLockList.add(e)
                    else {
                        val idx = arfcnLockList.indexOfFirst { it.arfcn == e.arfcn }
                        if (idx >= 0 && !arfcnLockList[idx].pciList.contains("155"))
                            arfcnLockList[idx] = arfcnLockList[idx].copy(pciList = arfcnLockList[idx].pciList + "155")
                    }
                }
            )
            Spacer(Modifier.height(4.dp))
            TargetPresetRow(
                title = "Jio n78 — ARFCN 634080 (Sector 2)",
                detail = "PCI 156",
                onClick = {
                    val e = ArfcnLockEntry("634080", listOf("156"), "Jio n78 S2", "NR")
                    if (arfcnLockList.none { it.arfcn == e.arfcn }) arfcnLockList.add(e)
                    else {
                        val idx = arfcnLockList.indexOfFirst { it.arfcn == e.arfcn }
                        if (idx >= 0 && !arfcnLockList[idx].pciList.contains("156"))
                            arfcnLockList[idx] = arfcnLockList[idx].copy(pciList = arfcnLockList[idx].pciList + "156")
                    }
                }
            )
            Spacer(Modifier.height(4.dp))
            TargetPresetRow(
                title = "Jio n78 — ARFCN 634080 (S1+S2 merged)",
                detail = "PCI 155, 156",
                onClick = {
                    val e = ArfcnLockEntry("634080", listOf("155", "156"), "Jio n78 Both Sectors", "NR")
                    val idx = arfcnLockList.indexOfFirst { it.arfcn == e.arfcn }
                    if (idx >= 0) arfcnLockList[idx] = e else arfcnLockList.add(e)
                }
            )
            Spacer(Modifier.height(4.dp))
            TargetPresetRow(
                title = "Jio n28 — ARFCN 156510 (Indoor)",
                detail = "Any PCI",
                onClick = {
                    val e = ArfcnLockEntry("156510", emptyList(), "Jio n28 Indoor", "NR")
                    if (arfcnLockList.none { it.arfcn == e.arfcn }) arfcnLockList.add(e)
                }
            )
            Spacer(Modifier.height(4.dp))
            TargetPresetRow(
                title = "Airtel n78 — ARFCN 627264",
                detail = "Any PCI",
                onClick = {
                    val e = ArfcnLockEntry("627264", emptyList(), "Airtel n78", "NR")
                    if (arfcnLockList.none { it.arfcn == e.arfcn }) arfcnLockList.add(e)
                }
            )

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = DarkCardBorder, thickness = 1.dp)
            Spacer(Modifier.height(10.dp))

            // ── Lock Cluster List ──
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        "Lock Cluster (${arfcnLockList.size} cell${if (arfcnLockList.size != 1) "s" else ""})",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = TextPrimary
                    )
                    Text(
                        "First entry = primary target cell",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        fontSize = 10.sp
                    )
                }
                TextButton(
                    onClick = { showAddArfcn = !showAddArfcn },
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(
                        if (showAddArfcn) Icons.Filled.Close else Icons.Filled.Add,
                        contentDescription = null, tint = AccentBlue,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(if (showAddArfcn) "Cancel" else "Manual Add", style = MaterialTheme.typography.labelSmall, color = AccentBlue)
                }
            }

            // ── Manual Add Form ──
            if (showAddArfcn) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = DarkPanel,
                    border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.35f))
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "Enter ARFCN / EARFCN + PCI(s) — comma separate multiple PCIs",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary
                        )
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = newArfcnInput,
                                onValueChange = { newArfcnInput = it },
                                label = { Text("ARFCN") },
                                placeholder = { Text("634080") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                modifier = Modifier.weight(1.2f),
                                shape = RoundedCornerShape(8.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AccentBlue, unfocusedBorderColor = DarkCardBorder,
                                    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
                                    focusedContainerColor = DarkInputBg, unfocusedContainerColor = DarkInputBg
                                )
                            )
                            OutlinedTextField(
                                value = newPciInput,
                                onValueChange = { newPciInput = it },
                                label = { Text("PCI(s)") },
                                placeholder = { Text("155,156") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                                modifier = Modifier.weight(0.9f),
                                shape = RoundedCornerShape(8.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = AccentBlue, unfocusedBorderColor = DarkCardBorder,
                                    focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
                                    focusedContainerColor = DarkInputBg, unfocusedContainerColor = DarkInputBg
                                )
                            )
                        }
                        OutlinedTextField(
                            value = newLabelInput,
                            onValueChange = { newLabelInput = it },
                            label = { Text("Label (optional)") },
                            placeholder = { Text("e.g. Jio Tower Rooftop") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = AccentBlue, unfocusedBorderColor = DarkCardBorder,
                                focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
                                focusedContainerColor = DarkInputBg, unfocusedContainerColor = DarkInputBg
                            )
                        )
                        // PCI info
                        if (newPciInput.contains(",")) {
                            val pciCount = newPciInput.split(",").count { it.isNotBlank() }
                            Surface(
                                shape = RoundedCornerShape(6.dp),
                                color = AccentBlue.copy(alpha = 0.08f),
                                border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.3f))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Filled.Info, null, tint = AccentBlue, modifier = Modifier.size(12.dp))
                                    Text(
                                        "$pciCount PCIs — modem locks to ARFCN, prefers cells with listed PCIs",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = AccentBlue,
                                        fontSize = 10.sp
                                    )
                                }
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ActionButton(
                                text = "Add to Cluster",
                                icon = Icons.Filled.Add,
                                containerColor = AccentBlue,
                                modifier = Modifier.weight(1f),
                                onClick = {
                                    if (newArfcnInput.isNotBlank()) {
                                        val pciList = newPciInput.split(",")
                                            .map { it.trim() }
                                            .filter { it.isNotBlank() }
                                        val label = newLabelInput.ifBlank {
                                            "ARFCN ${newArfcnInput}" +
                                                if (pciList.isNotEmpty()) " PCI ${pciList.joinToString(",")}" else ""
                                        }
                                        val detectedRat = if ((newArfcnInput.trim().toIntOrNull() ?: 0) > 100000) "NR" else "LTE"
                                        val entry = ArfcnLockEntry(newArfcnInput.trim(), pciList, label, detectedRat)
                                        // If same ARFCN exists, merge PCIs
                                        val existing = arfcnLockList.indexOfFirst { it.arfcn == entry.arfcn }
                                        if (existing >= 0) {
                                            val merged = (arfcnLockList[existing].pciList + pciList).distinct()
                                            arfcnLockList[existing] = arfcnLockList[existing].copy(pciList = merged)
                                        } else {
                                            arfcnLockList.add(entry)
                                        }
                                        newArfcnInput = ""; newPciInput = ""; newLabelInput = ""
                                        showAddArfcn = false
                                    }
                                }
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // ── Cluster List ──
            if (arfcnLockList.isEmpty()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = DarkPanel,
                    border = BorderStroke(1.dp, DarkCardBorder),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(16.dp).fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(Icons.Filled.GpsOff, null, tint = TextSecondary, modifier = Modifier.size(24.dp))
                        Text(
                            "No cells in cluster",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        Text(
                            "Tap serving cell + Add, use a preset, or enter manually",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            fontSize = 10.sp
                        )
                    }
                }
            } else {
                arfcnLockList.forEachIndexed { index, entry ->
                    ArfcnClusterRow(
                        index = index + 1,
                        entry = entry,
                        isPrimary = index == 0,
                        onRemove = { arfcnLockList.removeAt(index) },
                        onMoveUp = {
                            if (index > 0) {
                                val tmp = arfcnLockList[index]
                                arfcnLockList[index] = arfcnLockList[index - 1]
                                arfcnLockList[index - 1] = tmp
                            }
                        },
                        onAddPci = { newPci ->
                            if (!entry.pciList.contains(newPci)) {
                                arfcnLockList[index] = entry.copy(pciList = entry.pciList + newPci)
                            }
                        },
                        onRemovePci = { pciToRemove ->
                            arfcnLockList[index] = entry.copy(pciList = entry.pciList.filter { it != pciToRemove })
                        }
                    )
                    Spacer(Modifier.height(4.dp))
                }
            }

            Spacer(Modifier.height(10.dp))

            // ── Lock / Unlock Action Buttons ──
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Lock to Cell${if (arfcnLockList.size > 1) " Cluster" else ""}",
                    onClick = {
                        coroutineScope.launch {
                            applyingTargetCell = true
                            if (arfcnLockList.isEmpty()) {
                                actionMsg = "⚠ Add at least one cell to the cluster first"
                            } else {
                                // Build cluster: one preset per ARFCN with merged PCIs
                                val cluster = arfcnLockList.map { entry ->
                                    BandLockManager.TargetCellPreset(
                                        entry.arfcn,
                                        entry.pciList.joinToString(","),
                                        entry.label
                                    )
                                }
                                actionMsg = BandLockManager.lockTargetCellsPreset(cluster)
                            }
                            userExplicitlyUnlocked = false
                            refresh()
                            applyingTargetCell = false
                        }
                    },
                    modifier = Modifier.weight(1.3f),
                    isLoading = applyingTargetCell,
                    icon = Icons.Filled.GpsFixed,
                    containerColor = Warning
                )
                LoadingOutlinedButton(
                    text = "Unlock",
                    onClick = {
                        coroutineScope.launch {
                            applyingTargetCell = true
                            userExplicitlyUnlocked = true  // prevent auto-refill after unlock
                            arfcnLockList.clear()
                            actionMsg = BandLockManager.clearTargetCell()
                            refresh()
                            applyingTargetCell = false
                        }
                    },
                    modifier = Modifier.weight(0.8f),
                    isLoading = applyingTargetCell,
                    icon = Icons.Filled.GpsOff
                )
            }

            // ── Real Modem Readback & Quick Actions ──
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                LoadingOutlinedButton(
                    text = "Read Modem Lock",
                    onClick = {
                        coroutineScope.launch {
                            applyingTargetCell = true
                            val (st, msg) = BandLockManager.readRealLteFreqLock()
                            if (st != null) targetCellState = st
                            actionMsg = msg
                            applyingTargetCell = false
                        }
                    },
                    modifier = Modifier.weight(1.2f),
                    isLoading = applyingTargetCell,
                    icon = Icons.Filled.Refresh
                )
                LoadingOutlinedButton(
                    text = "Open Freq Menu",
                    onClick = {
                        coroutineScope.launch {
                            val ok = BandLockManager.openServiceModeFreqLock()
                            actionMsg = if (ok) "Opened LTE FREQ LOCK menu." else "Could not open LTE FREQ LOCK menu (unlock screen)."
                        }
                    },
                    modifier = Modifier.weight(1f),
                    icon = Icons.Filled.OpenInNew
                )
            }

            // ── Active Lock Status Banner ──
            if (targetCellState.isLocked) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = Warning.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, Warning.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Filled.Lock, null, tint = Warning, modifier = Modifier.size(16.dp))
                            Text(
                                "Cell Lock Active",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = Warning
                            )
                        }
                        Text(
                            "ARFCN: ${targetCellState.arfcn}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextPrimary,
                            fontFamily = FontFamily.Monospace
                        )
                        if (targetCellState.pciList.isNotEmpty()) {
                            Text(
                                "PCI whitelist: [${targetCellState.pciList.joinToString(", ")}]",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary,
                                fontFamily = FontFamily.Monospace
                            )
                        } else {
                            Text(
                                "PCI: any (modem picks strongest on this ARFCN)",
                                style = MaterialTheme.typography.labelSmall,
                                color = TextSecondary
                            )
                        }
                        Text(
                            "ℹ Real LTE EARFCN + PCI lock written to SM-M326B modem NV (read back live). Unlock (FULL) requests a reboot from the baseband to restore full-band scan.",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary.copy(alpha = 0.7f),
                            fontSize = 9.sp,
                            lineHeight = 13.sp
                        )
                    }
                }
            }
        }

        }

        if (selectedPage == 3) {
        // ── 11. Modem Lock & Roaming Status ───────────────────────────────────
        SectionCard(
            title = "Modem Lock & Roaming Status",
            icon = Icons.Filled.Shield,
            badge = {
                StatusPill(
                    label = if (bandLockState.isLocked || targetCellState.isLocked) "REQUESTED" else "NO APP FILTER",
                    active = bandLockState.isLocked || targetCellState.isLocked,
                    activeColor = if (bandLockState.isLocked || targetCellState.isLocked) Warning else Success
                )
            }
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    color = DarkPanel,
                    border = BorderStroke(1.dp, if (bandLockState.isLocked) AccentBlue.copy(alpha = 0.6f) else DarkCardBorder)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("Saved band-filter request", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            if (bandLockState.isLocked) bandLockState.displayBands else "No app request saved",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (bandLockState.isLocked) AccentBlue else TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Surface(
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(10.dp),
                    color = DarkPanel,
                    border = BorderStroke(1.dp, if (targetCellState.isLocked) Warning.copy(alpha = 0.6f) else DarkCardBorder)
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        Text("Saved target-cell request", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                        Spacer(Modifier.height(2.dp))
                        Text(
                            if (targetCellState.isLocked) targetCellState.label else "No saved target request",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (targetCellState.isLocked) Warning else TextPrimary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
            if (bandLockState.isLocked || targetCellState.isLocked) {
                Spacer(Modifier.height(8.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (bandLockState.isLocked) {
                        LoadingOutlinedButton(
                            text = "Unlock Bands",
                            onClick = {
                                coroutineScope.launch {
                                    applyingBands = true
                                    actionMsg = BandLockManager.clearBandLock()
                                    selectedNrBands = BandLockManager.NR_BAND_CANDIDATES.toSet()
                                    selectedLteBands = BandLockManager.LTE_BAND_CANDIDATES.toSet()
                                    refresh()
                                    applyingBands = false
                                }
                            },
                            modifier = Modifier.weight(1f),
                            isLoading = applyingBands,
                            icon = Icons.Filled.LockOpen
                        )
                    }
                    if (targetCellState.isLocked) {
                        LoadingOutlinedButton(
                            text = "Unlock Cell",
                            onClick = {
                                coroutineScope.launch {
                                    applyingTargetCell = true
                                    arfcnLockList.clear()
                                    actionMsg = BandLockManager.clearTargetCell()
                                    refresh()
                                    applyingTargetCell = false
                                }
                            },
                            modifier = Modifier.weight(1f),
                            isLoading = applyingTargetCell,
                            icon = Icons.Filled.GpsOff
                        )
                    }
                }
            }
        }

        // ── 11. Network Access Mode (RAT) Selection ───────────────────────────
        SectionCard(
            title = "Network Access Mode (RAT)",
            icon = Icons.Filled.SettingsInputAntenna,
            subtitle = "Changes Android’s user allowed-network mask for one SIM; carrier policy may further restrict service and radio may briefly re-register"
        ) {
            var expanded by remember { mutableStateOf(false) }
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                OutlinedTextField(
                    value = BandLockManager.NETWORK_MODES.entries.firstOrNull { it.value == networkMode }?.key ?: "Not reported; choose a mode",
                    onValueChange = {}, readOnly = true, label = { Text("Network Mode") },
                    modifier = Modifier.menuAnchor().fillMaxWidth(),
                    shape = RoundedCornerShape(10.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = AccentBlue, unfocusedBorderColor = DarkCardBorder,
                        focusedTextColor = TextPrimary, unfocusedTextColor = TextPrimary,
                        focusedContainerColor = DarkInputBg, unfocusedContainerColor = DarkInputBg
                    )
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }, modifier = Modifier.background(DarkPanel)) {
                    BandLockManager.NETWORK_MODES.forEach { (label, key) ->
                        DropdownMenuItem(
                            text = { Text(label, style = MaterialTheme.typography.bodySmall, color = TextPrimary) },
                            onClick = { networkMode = key; expanded = false }
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = simSlot == 0, onClick = { simSlot = 0 },
                    label = { Text("SIM 1 (Primary)") }, shape = RoundedCornerShape(20.dp),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AccentBlue.copy(alpha = 0.2f), selectedLabelColor = AccentBlue, containerColor = DarkPanel, labelColor = TextSecondary),
                    border = FilterChipDefaults.filterChipBorder(enabled = true, selected = simSlot == 0, borderColor = if (simSlot == 0) AccentBlue.copy(alpha = 0.6f) else DarkCardBorder)
                )
                FilterChip(
                    selected = simSlot == 1, onClick = { simSlot = 1 },
                    enabled = sim2Ready,
                    label = { Text("SIM 2") }, shape = RoundedCornerShape(20.dp),
                    colors = FilterChipDefaults.filterChipColors(selectedContainerColor = AccentBlue.copy(alpha = 0.2f), selectedLabelColor = AccentBlue, containerColor = DarkPanel, labelColor = TextSecondary),
                    border = FilterChipDefaults.filterChipBorder(enabled = true, selected = simSlot == 1, borderColor = if (simSlot == 1) AccentBlue.copy(alpha = 0.6f) else DarkCardBorder)
                )
            }
            if (!sim2Ready) Text("SIM 2 is not detected as ready; network-mode changes are disabled for it.", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            TextButton(onClick = { bandInfo = "Allowed network types" to "This changes the selected SIM's Android allowed-network-type mask, not its frequency-band lock. Carrier policy and modem capabilities can further restrict the result. The app verifies the command readback; keep automatic mode if unsure." }) {
                Icon(Icons.Filled.Info, contentDescription = null, modifier = Modifier.size(14.dp))
                Spacer(Modifier.width(4.dp))
                Text("About network modes", style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.height(10.dp))
            ActionButton(
                text = "Apply Network Mode",
                onClick = {
                    coroutineScope.launch {
                        modeApplying = true
                        val applied = BandLockManager.setNetworkMode(networkMode, simSlot)
                        delay(800)
                        actionMsg = if (applied) "Verified Android network-type mask for SIM ${simSlot + 1}. Registration may take a moment." else "Android did not confirm the network-type change. The modem/carrier may reject this mode; no success is assumed."
                        refresh(); modeApplying = false
                    }
                },
                modifier = Modifier.fillMaxWidth(), isLoading = modeApplying,
                icon = Icons.Filled.Check, containerColor = AccentBlue
            )
        }

        // ── 12. NR 5G Carrier Architecture Controls ───────────────────────────
        SectionCard(
            title = "Vendor NR preference flags",
            icon = Icons.Filled.Settings,
            subtitle = "Experimental vendor properties; changing a value does not confirm modem behavior"
        ) {
            Text("Keep the network-mode selector in charge when possible. These flags are firmware hints and may be ignored; verify changes using the live serving-cell telemetry. They do not alter RF exposure or thermal safety controls.", style = MaterialTheme.typography.labelSmall, color = TextSecondary, lineHeight = 16.sp)
            CarrierToggleCard("NR enabled property", "Writes persist.vendor.radio.nr.enabled; not a direct hardware switch", nr5g) {
                nr5g = it; coroutineScope.launch {
                    val applied = ModemManager.setNrEnabled(it)
                    actionMsg = if (applied) "Vendor NR property read back as requested; live modem effect is unconfirmed." else "Vendor NR property update failed or did not read back."
                    refresh()
                }
            }
            CarrierToggleCard("ENDC property", "Writes persist.vendor.radio.endc_enabled; actual carrier aggregation is network-controlled", endc) {
                endc = it; coroutineScope.launch {
                    val applied = ModemManager.setEndc(it)
                    actionMsg = if (applied) "ENDC vendor property read back as requested; modem behavior is unconfirmed." else "ENDC vendor property update failed or did not read back."
                    refresh()
                }
            }
            CarrierToggleCard("SA preference property", "Writes persist.vendor.radio.nr_sa_mode; carrier, SIM and modem decide registration", saMode) {
                saMode = it; coroutineScope.launch {
                    val applied = ModemManager.setNrMode(saMode, nsaMode)
                    actionMsg = if (applied) "SA/NSA vendor properties read back; actual registered mode remains unconfirmed." else "SA/NSA vendor properties did not both read back."
                    refresh()
                }
            }
            CarrierToggleCard("NSA preference property", "Writes persist.vendor.radio.nr_nsa_mode; requires carrier and LTE anchor support", nsaMode) {
                nsaMode = it; coroutineScope.launch {
                    val applied = ModemManager.setNrMode(saMode, nsaMode)
                    actionMsg = if (applied) "SA/NSA vendor properties read back; actual registered mode remains unconfirmed." else "SA/NSA vendor properties did not both read back."
                    refresh()
                }
            }
        }

        // ── 13. Active Radio Telemetry ────────────────────────────────────────
        SectionCard("Active Radio Telemetry", icon = Icons.Filled.Terminal) {
            OutputText(currentBandsText.ifBlank { "No band telemetry available" })
        }
        }
    }
}

// ── Active Cell Dashboard Card ────────────────────────────────────────────────
@Composable
private fun ActiveCellCard(
    rat: String,
    ratColor: Color,
    band: String,
    arfcn: String,
    bwMhz: Int,
    pci: String,
    rsrp: Int,
    rsrq: Int,
    sinr: Int,
    level: Int,
    operator: String,
    locked: Boolean,
    onLock: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = DarkPanel,
        border = BorderStroke(1.dp, ratColor.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            // Header row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RatBadge(rat, ratColor)
                    Text(
                        band,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Bold,
                        color = ratColor
                    )
                    if (bwMhz > 0) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = ratColor.copy(alpha = 0.12f),
                            border = BorderStroke(1.dp, ratColor.copy(alpha = 0.35f))
                        ) {
                            Text(
                                "${bwMhz} MHz",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = ratColor,
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                if (!locked) {
                    Surface(
                        onClick = onLock,
                        shape = RoundedCornerShape(8.dp),
                        color = ratColor.copy(alpha = 0.1f),
                        border = BorderStroke(1.dp, ratColor.copy(alpha = 0.3f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Filled.Lock, contentDescription = null, tint = ratColor, modifier = Modifier.size(12.dp))
                            Text("Request filter", style = MaterialTheme.typography.labelSmall, color = ratColor, fontWeight = FontWeight.Bold)
                        }
                    }
                } else {
                    Surface(
                        onClick = onLock,
                        shape = RoundedCornerShape(8.dp),
                        color = Warning.copy(alpha = 0.12f),
                        border = BorderStroke(1.dp, Warning.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(Icons.Filled.LockOpen, contentDescription = null, tint = Warning, modifier = Modifier.size(12.dp))
                            Text("Clear request", style = MaterialTheme.typography.labelSmall, color = Warning, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Operator + ARFCN + PCI
            if (operator.isNotBlank() && operator != "Serving" && operator != "Neighbor") {
                val cleanOp = operator.substringBefore(" m").trim()
                Text(cleanOp, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Spacer(Modifier.height(2.dp))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (arfcn.isNotBlank() && arfcn != "0") {
                    SignalMetricChip("ARFCN", arfcn, Color.White.copy(alpha = 0.8f))
                }
                if (pci.isNotBlank() && pci != "?") {
                    SignalMetricChip("PCI", pci, Color.White.copy(alpha = 0.8f))
                }
            }

            Spacer(Modifier.height(8.dp))

            // Signal metrics row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (rsrp in -140..-44) {
                    SignalMetricCard(
                        label = "RSRP",
                        value = "${rsrp} dBm",
                        color = when {
                            rsrp >= -80 -> Success
                            rsrp >= -100 -> Warning
                            else -> Color(0xFFEF4444)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (rsrq != 0) {
                    SignalMetricCard(
                        label = "RSRQ",
                        value = "${rsrq} dB",
                        color = when {
                            rsrq >= -10 -> Success
                            rsrq >= -15 -> Warning
                            else -> Color(0xFFEF4444)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (sinr != 0) {
                    SignalMetricCard(
                        label = "SINR",
                        value = "${sinr} dB",
                        color = when {
                            sinr >= 20 -> Success
                            sinr >= 10 -> Warning
                            else -> Color(0xFFEF4444)
                        },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (level > 0) {
                    SignalMetricCard(
                        label = "Level",
                        value = "${level}/4",
                        color = when (level) { 4 -> Success; 3 -> AccentCyan; 2 -> Warning; else -> Color(0xFFEF4444) },
                        modifier = Modifier.weight(0.8f)
                    )
                }
            }
        }
    }
}

// ── Simplified cell card for 3G/2G ───────────────────────────────────────────
@Composable
private fun ActiveCellCardSimple(
    rat: String,
    ratColor: Color,
    band: String,
    psc: String,
    rscp: Int,
    ecNo: Int,
    level: Int,
    operator: String
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = DarkPanel,
        border = BorderStroke(1.dp, ratColor.copy(alpha = 0.35f))
    ) {
        Row(
            modifier = Modifier.padding(12.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                RatBadge(rat, ratColor)
                Column {
                    Text(band, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = ratColor)
                    if (operator.isNotBlank()) Text(operator, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                }
            }
            Column(horizontalAlignment = Alignment.End) {
                if (psc.isNotBlank() && psc != "?") Text("PSC: $psc", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontFamily = FontFamily.Monospace)
                if (rscp != 0) Text("${rscp} dBm", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold,
                    color = if (rscp >= -85) Success else Warning, fontFamily = FontFamily.Monospace)
                if (ecNo != 0) Text("Ec/No: ${ecNo} dB", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontFamily = FontFamily.Monospace)
                if (level > 0) Text("L$level/4", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
        }
    }
}

// ── Neighbor cell card ────────────────────────────────────────────────────────
@Composable
private fun NeighborCellCard(
    rat: String,
    ratColor: Color,
    band: String,
    arfcn: Int,
    pci: String,
    rsrp: Int,
    rsrq: Int,
    sinr: Int,
    level: Int,
    onLockCell: () -> Unit,
    onAddToList: () -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = DarkPanel,
        border = BorderStroke(1.dp, DarkCardBorder)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    RatBadge(rat, ratColor, compact = true)
                    Text(band, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Bold, color = ratColor)
                    if (arfcn > 0) Text("• $arfcn", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontFamily = FontFamily.Monospace)
                    if (pci.isNotBlank() && pci != "?") Text("• PCI $pci", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontFamily = FontFamily.Monospace)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    // Add to cluster button
                    Surface(
                        onClick = onAddToList,
                        shape = RoundedCornerShape(6.dp),
                        color = AccentBlue.copy(alpha = 0.1f),
                        border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.3f))
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "Add to lock list", tint = AccentBlue, modifier = Modifier.size(30.dp).padding(7.dp))
                    }
                    // Instant lock button
                    Surface(
                        onClick = onLockCell,
                        shape = RoundedCornerShape(6.dp),
                        color = Warning.copy(alpha = 0.1f),
                        border = BorderStroke(1.dp, Warning.copy(alpha = 0.3f))
                    ) {
                        Icon(Icons.Filled.GpsFixed, contentDescription = "Lock to this cell", tint = Warning, modifier = Modifier.size(30.dp).padding(7.dp))
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            // Signal bar row
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (rsrp in -140..-44) {
                    SignalMetricCard(
                        label = "RSRP", value = "${rsrp} dBm",
                        color = when { rsrp >= -80 -> Success; rsrp >= -100 -> Warning; else -> Color(0xFFEF4444) },
                        modifier = Modifier.weight(1f)
                    )
                } else if (rsrp <= -999) {
                    SignalMetricCard(label = "RSRP", value = "No Sig", color = TextSecondary, modifier = Modifier.weight(1f))
                }
                if (rsrq != 0) {
                    SignalMetricCard(
                        label = "RSRQ", value = "${rsrq} dB",
                        color = when { rsrq >= -10 -> Success; rsrq >= -15 -> Warning; else -> Color(0xFFEF4444) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (sinr != 0) {
                    SignalMetricCard(
                        label = "SINR", value = "${sinr} dB",
                        color = when { sinr >= 20 -> Success; sinr >= 10 -> Warning; else -> Color(0xFFEF4444) },
                        modifier = Modifier.weight(1f)
                    )
                }
                if (level >= 0) {
                    SignalMetricCard(
                        label = "Level", value = "$level/4",
                        color = when (level) { 4 -> Success; 3 -> AccentCyan; 2 -> Warning; else -> Color(0xFFEF4444) },
                        modifier = Modifier.weight(0.8f)
                    )
                }
            }
        }
    }
}

// ── Simple neighbor text card for 3G/2G ──────────────────────────────────────
@Composable
private fun SimpleNeighborCard(rat: String, ratColor: Color, info: String) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(8.dp),
        color = DarkPanel,
        border = BorderStroke(1.dp, DarkCardBorder)
    ) {
        Row(
            modifier = Modifier.padding(10.dp).fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RatBadge(rat, ratColor, compact = true)
            Text(info, style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontFamily = FontFamily.Monospace)
        }
    }
}

// ── Multi-ARFCN cluster row ───────────────────────────────────────────────────
@Composable
private fun ArfcnClusterRow(
    index: Int,
    entry: ArfcnLockEntry,
    isPrimary: Boolean,
    onRemove: () -> Unit,
    onMoveUp: () -> Unit,
    onAddPci: ((String) -> Unit)? = null,
    onRemovePci: ((String) -> Unit)? = null
) {
    val ratColor = if (entry.rat == "NR") AccentCyan else AccentBlue
    var showPciInput by remember { mutableStateOf(false) }
    var addPciText by remember { mutableStateOf("") }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = if (isPrimary) ratColor.copy(alpha = 0.08f) else DarkPanel,
        border = BorderStroke(1.dp, if (isPrimary) ratColor.copy(alpha = 0.5f) else DarkCardBorder)
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)) {
            // ── Header row ──────────────────────────────────────────────────
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Left: priority badge + RAT badge + ARFCN
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    if (isPrimary) {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = ratColor.copy(alpha = 0.2f),
                            border = BorderStroke(1.dp, ratColor.copy(alpha = 0.5f))
                        ) {
                            Text(
                                "PRIMARY",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = ratColor,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp),
                                fontSize = 9.sp
                            )
                        }
                    } else {
                        Text(
                            "#$index",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextSecondary,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                    // RAT badge
                    RatBadge(entry.rat, ratColor, compact = true)
                    // ARFCN
                    Text(
                        entry.arfcn,
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Bold,
                        color = if (isPrimary) ratColor else TextPrimary,
                        fontFamily = FontFamily.Monospace
                    )
                }
                // Right: action buttons
                Row(horizontalArrangement = Arrangement.spacedBy(0.dp)) {
                    // Add PCI button
                    if (onAddPci != null) {
                        IconButton(
                            onClick = { showPciInput = !showPciInput; addPciText = "" },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(
                                Icons.Filled.Add,
                                contentDescription = "Add PCI",
                                tint = ratColor,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    if (!isPrimary) {
                        IconButton(onClick = onMoveUp, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Filled.ArrowUpward,
                                contentDescription = "Move up",
                                tint = TextSecondary,
                                modifier = Modifier.size(14.dp)
                            )
                        }
                    }
                    IconButton(onClick = onRemove, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.Filled.Close,
                            contentDescription = "Remove",
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(14.dp)
                        )
                    }
                }
            }

            // ── PCI chips row ───────────────────────────────────────────────
            if (entry.pciList.isNotEmpty()) {
                Spacer(Modifier.height(4.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "PCI:",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary,
                        fontSize = 10.sp
                    )
                    entry.pciList.forEach { pci ->
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = ratColor.copy(alpha = 0.15f),
                            border = BorderStroke(0.5.dp, ratColor.copy(alpha = 0.4f)),
                            onClick = { onRemovePci?.invoke(pci) }
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    pci,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = ratColor,
                                    fontFamily = FontFamily.Monospace,
                                    fontSize = 10.sp
                                )
                                if (onRemovePci != null) {
                                    Icon(
                                        Icons.Filled.Close,
                                        contentDescription = "Remove PCI $pci",
                                        tint = ratColor.copy(alpha = 0.7f),
                                        modifier = Modifier.size(8.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                Spacer(Modifier.height(2.dp))
                Text(
                    "Any PCI  (modem picks strongest on this ARFCN)",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    fontSize = 10.sp
                )
            }

            // ── Label ────────────────────────────────────────────────────────
            if (entry.label.isNotBlank()) {
                Text(
                    entry.label,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 2.dp)
                )
            }

            // ── Inline Add-PCI form ──────────────────────────────────────────
            if (showPciInput && onAddPci != null) {
                Spacer(Modifier.height(6.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    OutlinedTextField(
                        value = addPciText,
                        onValueChange = { addPciText = it },
                        label = { Text("PCI to add", fontSize = 10.sp) },
                        placeholder = { Text("e.g. 156", fontSize = 10.sp) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                        textStyle = MaterialTheme.typography.bodySmall.copy(fontFamily = FontFamily.Monospace),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = ratColor,
                            focusedLabelColor = ratColor
                        )
                    )
                    IconButton(
                        onClick = {
                            val pci = addPciText.trim()
                            if (pci.isNotBlank()) {
                                onAddPci(pci)
                                addPciText = ""
                                showPciInput = false
                            }
                        },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = "Confirm Add PCI", tint = ratColor)
                    }
                    IconButton(
                        onClick = { showPciInput = false; addPciText = "" },
                        modifier = Modifier.size(36.dp)
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = "Cancel", tint = TextSecondary)
                    }
                }
            }
        }
    }
}

// ── RAT Badge chip ────────────────────────────────────────────────────────────
@Composable
fun RatBadge(rat: String, color: Color, compact: Boolean = false) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = color.copy(alpha = 0.15f),
        border = BorderStroke(1.dp, color.copy(alpha = 0.45f))
    ) {
        Text(
            rat,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = color,
            fontSize = if (compact) 9.sp else 10.sp,
            modifier = Modifier.padding(horizontal = if (compact) 4.dp else 6.dp, vertical = if (compact) 1.dp else 2.dp)
        )
    }
}

// ── Signal metric mini-card ───────────────────────────────────────────────────
@Composable
private fun SignalMetricCard(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = DarkCardBg,
        border = BorderStroke(1.dp, color.copy(alpha = 0.3f)),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 9.sp)
            Text(value, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = color, fontFamily = FontFamily.Monospace, maxLines = 1)
        }
    }
}

// ── Signal metric chip (inline, for ARFCN/PCI) ───────────────────────────────
@Composable
private fun SignalMetricChip(label: String, value: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("$label:", style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 10.sp)
        Text(value, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = color, fontFamily = FontFamily.Monospace)
    }
}

// ── Preset carrier card ───────────────────────────────────────────────────────
@Composable
private fun PresetCarrierCard(title: String, badgeText: String, subtitle: String, accentColor: Color, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        color = DarkPanel,
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f))
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(text = title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold, color = TextPrimary, modifier = Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Surface(color = accentColor.copy(alpha = 0.15f), shape = RoundedCornerShape(6.dp), border = BorderStroke(1.dp, accentColor.copy(alpha = 0.4f))) {
                    Text(text = badgeText, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Bold, color = accentColor, maxLines = 1, modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp))
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(text = subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
    }
}

// ── Target preset row ─────────────────────────────────────────────────────────
@Composable
private fun TargetPresetRow(title: String, detail: String, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(10.dp),
        color = DarkPanel,
        border = BorderStroke(1.dp, DarkCardBorder)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = TextPrimary, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(8.dp))
            Text(detail, style = MaterialTheme.typography.labelSmall, color = AccentCyan, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Medium)
        }
    }
}

// ── Carrier toggle card ───────────────────────────────────────────────────────
@Composable
private fun CarrierToggleCard(title: String, subtitle: String, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Surface(
        color = DarkPanel, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, DarkCardBorder),
        modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
            Spacer(Modifier.width(8.dp))
            Switch(
                checked = checked, onCheckedChange = onCheckedChange,
                colors = SwitchDefaults.colors(checkedThumbColor = Color.White, checkedTrackColor = AccentBlue, uncheckedTrackColor = DarkCardBorder)
            )
        }
    }
}
