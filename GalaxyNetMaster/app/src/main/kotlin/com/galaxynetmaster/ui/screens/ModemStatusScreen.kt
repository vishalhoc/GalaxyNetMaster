package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CellTower
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.galaxynetmaster.*
import com.galaxynetmaster.ui.LifecycleAwareEffect
import com.galaxynetmaster.ui.components.FeedbackCard
import com.galaxynetmaster.ui.components.LoadingBox
import com.galaxynetmaster.ui.components.SectionCard
import com.galaxynetmaster.ui.components.SignalBar
import com.galaxynetmaster.ui.components.StatusPill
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

private data class MetricStats(
    val min: Int = Int.MAX_VALUE,
    val max: Int = Int.MIN_VALUE,
    val sum: Long = 0L,
    val count: Int = 0
) {
    fun record(v: Int, validRange: IntRange): MetricStats =
        if (v in validRange) copy(
            min = minOf(min, v),
            max = maxOf(max, v),
            sum = sum + v,
            count = count + 1
        ) else this

    val avg: Int? get() = if (count > 0) (sum / count).toInt() else null
    val hasData: Boolean get() = count > 0
}

private fun updateEma(prev: Float?, raw: Int, validRange: IntRange, alpha: Float = 0.25f): Float? {
    if (raw !in validRange) return prev
    return if (prev == null) raw.toFloat() else prev * (1f - alpha) + raw * alpha
}

private data class SlotHistory(
    val samples: List<LiveSignalReport> = emptyList(),
    val best: LiveSignalReport? = null,
    val rsrpStats: MetricStats = MetricStats(),
    val rsrqStats: MetricStats = MetricStats(),
    val sinrStats: MetricStats = MetricStats(),
    val rssiStats: MetricStats = MetricStats(),
    val rsrpEma: Float? = null,
    val rsrqEma: Float? = null,
    val sinrEma: Float? = null,
    val rssiEma: Float? = null,
    val scoreEma: Float? = null,
    val prevDistinct: LiveSignalReport? = null,
    val sampleCount: Long = 0L,
    val freshCount: Long = 0L,
    val lastFreshMs: Long = 0L
) {
    fun push(r: LiveSignalReport): SlotHistory {
        val nextSamples = (samples + r).takeLast(120) // 30s at 4 Hz
        val last = samples.lastOrNull()
        val changed = last == null ||
            r.rsrp != last.rsrp || r.rsrq != last.rsrq ||
            r.sinr != last.sinr || r.rssi != last.rssi || r.pci != last.pci
        val nextBest = if (best == null || r.scoreExact > best.scoreExact + 0.05f ||
            (kotlin.math.abs(r.scoreExact - best.scoreExact) <= 0.05f && r.sinr > best.sinr)
        ) r else best
        val nextScoreEma = if (r.scoreExact > 0f) {
            if (scoreEma == null) r.scoreExact else scoreEma * 0.72f + r.scoreExact * 0.28f
        } else scoreEma
        return copy(
            samples = nextSamples,
            best = nextBest,
            rsrpStats = rsrpStats.record(r.rsrp, -156..-31),
            rsrqStats = rsrqStats.record(r.rsrq, -43..-1),
            sinrStats = sinrStats.record(r.sinr, -30..50),
            rssiStats = rssiStats.record(r.rssi, -125..-30),
            rsrpEma = updateEma(rsrpEma, r.rsrp, -156..-31),
            rsrqEma = updateEma(rsrqEma, r.rsrq, -43..-1),
            sinrEma = updateEma(sinrEma, r.sinr, -30..50),
            rssiEma = updateEma(rssiEma, r.rssi, -125..-30),
            scoreEma = nextScoreEma,
            prevDistinct = if (changed && last != null) last else prevDistinct,
            sampleCount = sampleCount + 1L,
            freshCount = freshCount + if (changed) 1L else 0L,
            lastFreshMs = if (changed) r.timestampMs else lastFreshMs
        )
    }
}

private data class SignalReading(
    val label: String,
    val value: Int,
    val min: Int,
    val max: Int,
    val unit: String = "dBm"
)

@OptIn(ExperimentalFoundationApi::class)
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
    var liveEnabled by remember { mutableStateOf(true) }
    var dualLive by remember { mutableStateOf<Pair<LiveSignalReport, LiveSignalReport>?>(null) }
    var history0 by remember { mutableStateOf(SlotHistory()) }
    var history1 by remember { mutableStateOf(SlotHistory()) }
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

    // 4 Hz (250 ms) live dual-SIM signal finder for 1 mm positioning; auto-stops when backgrounded or screen off
    LifecycleAwareEffect(liveEnabled, selectedPage) {
        if (!liveEnabled || selectedPage != 0) return@LifecycleAwareEffect
        while (true) {
            val tickStart = System.currentTimeMillis()
            try {
                val pair = ModemManager.getDualLiveSignalReports()
                dualLive = pair
                history0 = history0.push(pair.first)
                history1 = history1.push(pair.second)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // Keep last valid sample on transient shell timeout
            }
            val spent = System.currentTimeMillis() - tickStart
            val waitMs = (250L - spent).coerceAtLeast(50L)
            delay(waitMs)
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
            },
            containerColor = DarkCard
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
            },
            containerColor = DarkCard
        )
    }

    val current = snapshot
    val activeRat = current?.let { currentRat(it) } ?: "Not reported"
    val ratColor = when {
        activeRat.contains("NR", true) || activeRat.contains("5G", true) -> AccentCyan
        activeRat.contains("LTE", true) -> AccentBlue
        activeRat.contains("WCDMA", true) || activeRat.contains("3G", true) -> Warning
        else -> TextSecondary
    }
    val operatorLine = current?.let {
        listOfNotNull(
            it.device.operator.takeIf(String::isNotBlank),
            it.device.plmn.takeIf(String::isNotBlank)
        ).joinToString(" • ").ifBlank { "Waiting for carrier" }
    } ?: "Reading telephony state…"
    val updatedText = if (lastUpdatedMillis > 0L) {
        "Updated ${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(lastUpdatedMillis))}${if (isRefreshing) " · syncing" else ""}"
    } else if (isRefreshing) {
        "Syncing modem telemetry…"
    } else {
        "No successful read yet"
    }
    val pageNames = listOf("Live", "Overview", "Cells", "Diag", "Controls")

    // Single full-screen scrollable container: hero card scrolls away cleanly for maximum reading room,
    // while only the compact tab strip sticks to the top for instant tab switching.
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 28.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // ── 1. Compact, Spacious Modem Status Hero Card (scrolls away cleanly!) ──
        item(key = "hero_card") {
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                colors = CardDefaults.cardColors(containerColor = DarkCard),
                border = BorderStroke(1.dp, ratColor.copy(alpha = 0.35f))
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    // Header row: icon + carrier/RAT + compact actions
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            modifier = Modifier.weight(1f),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = ratColor.copy(alpha = 0.14f),
                                border = BorderStroke(1.dp, ratColor.copy(alpha = 0.35f)),
                                modifier = Modifier.size(38.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        Icons.Filled.CellTower,
                                        contentDescription = null,
                                        tint = ratColor,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        "Modem Status",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold,
                                        color = TextPrimary,
                                        maxLines = 1
                                    )
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = ratColor.copy(alpha = 0.16f),
                                        border = BorderStroke(1.dp, ratColor.copy(alpha = 0.45f))
                                    ) {
                                        Text(
                                            activeRat,
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.Bold,
                                            fontFamily = FontFamily.Monospace,
                                            fontSize = 10.sp,
                                            color = ratColor,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            maxLines = 1
                                        )
                                    }
                                }
                                Text(
                                    "$operatorLine  ·  $updatedText",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = { helpDialogVisible = true },
                                modifier = Modifier.size(34.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Info,
                                    contentDescription = "Telemetry information",
                                    tint = TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                enabled = !isRefreshing,
                                onClick = { coroutineScope.launch { refreshTelemetry() } },
                                modifier = Modifier.size(34.dp)
                            ) {
                                if (isRefreshing) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = AccentBlue
                                    )
                                } else {
                                    Icon(
                                        Icons.Filled.Refresh,
                                        contentDescription = "Refresh modem status",
                                        tint = AccentBlue,
                                        modifier = Modifier.size(19.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Compact SIM 1 / SIM 2 segmented switcher
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(DarkPanel)
                            .padding(3.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        listOf(0 to "SIM 1 (slot 0)", 1 to "SIM 2 (slot 1)").forEach { (slot, label) ->
                            val active = simSlot == slot
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(34.dp)
                                    .clickable { simSlot = slot; smRfSnapshot = null },
                                shape = RoundedCornerShape(8.dp),
                                color = if (active) AccentCyan.copy(alpha = 0.18f) else Color.Transparent,
                                border = if (active) BorderStroke(1.dp, AccentCyan.copy(alpha = 0.55f)) else null
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        label,
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                                        color = if (active) AccentCyan else TextSecondary,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }

                    // Action strip: Read & Open *#0011#
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Button(
                            enabled = !isReadingRf,
                            onClick = {
                                coroutineScope.launch {
                                    isReadingRf = true
                                    val snap = ModemManager.getServiceModeRfSnapshot(simSlot)
                                    smRfSnapshot = snap
                                    actionMessage = if (snap.success) {
                                        "Read live *#0011# RF snapshot for SIM ${simSlot + 1}: ${if (snap.band.isNotBlank()) "Band ${snap.band}" else "OK"} ${if (snap.bandwidthMhz.isNotBlank()) "(${snap.bandwidthMhz} MHz)" else ""}"
                                    } else {
                                        snap.error
                                    }
                                    isReadingRf = false
                                }
                            },
                            modifier = Modifier.weight(1.25f).height(38.dp),
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AccentCyan.copy(alpha = 0.18f),
                                contentColor = AccentCyan
                            ),
                            border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.45f)),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            if (isReadingRf) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = AccentCyan
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Reading *#0011#…", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            } else {
                                Icon(Icons.Filled.SignalCellularAlt, contentDescription = null, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Read *#0011# RF/CA", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                        OutlinedButton(
                            onClick = { coroutineScope.launch { BandLockManager.openServiceModeRfInfo() } },
                            modifier = Modifier.weight(0.85f).height(38.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, DarkCardBorder),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 0.dp)
                        ) {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp), tint = TextSecondary)
                            Spacer(Modifier.width(5.dp))
                            Text("Open *#0011#", fontSize = 11.5.sp, color = TextPrimary, maxLines = 1)
                        }
                    }

                    // Action feedback & refresh warnings (dismissible!)
                    if (actionMessage.isNotBlank()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(modifier = Modifier.weight(1f)) {
                                FeedbackCard(message = actionMessage)
                            }
                            IconButton(onClick = { actionMessage = "" }, modifier = Modifier.size(28.dp)) {
                                Icon(Icons.Filled.Close, contentDescription = "Dismiss", tint = TextSecondary, modifier = Modifier.size(15.dp))
                            }
                        }
                    }
                    if (refreshError.isNotBlank()) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(8.dp),
                            color = Warning.copy(alpha = 0.1f),
                            border = BorderStroke(1.dp, Warning.copy(alpha = 0.4f))
                        ) {
                            Text(
                                if (current == null) "Could not read modem status: $refreshError"
                                else "Refresh issue: $refreshError (showing last reading).",
                                style = MaterialTheme.typography.labelSmall,
                                color = Warning,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                            )
                        }
                    }
                }
            }
        }

        // ── 2. Separate, Spacious, Dismissible *#0011# RF Snapshot Card ────────
        smRfSnapshot?.takeIf { it.success }?.let { rf ->
            item(key = "sm_rf_snapshot") {
                ServiceModeSnapshotCard(
                    rf = rf,
                    onDismiss = { smRfSnapshot = null }
                )
            }
        }

        // ── 3. Sticky Compact Scrollable Tab Strip ─────────────────────────────
        stickyHeader(key = "tab_strip") {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = DarkBg,
                shadowElevation = 2.dp
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = DarkCard,
                    border = BorderStroke(1.dp, DarkCardBorder)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(42.dp)
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        pageNames.forEachIndexed { index, label ->
                            val selected = selectedPage == index
                            Box(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight()
                                    .clickable { selectedPage = index },
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    label,
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    color = if (selected) AccentCyan else TextSecondary,
                                    maxLines = 1,
                                    softWrap = false
                                )
                                if (selected) {
                                    Box(
                                        modifier = Modifier
                                            .align(Alignment.BottomCenter)
                                            .fillMaxWidth(0.75f)
                                            .height(2.5.dp)
                                            .clip(RoundedCornerShape(topStart = 2.dp, topEnd = 2.dp))
                                            .background(AccentCyan)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // ── 4. Full-Width Spacious Tab Content ─────────────────────────────────
        if (selectedPage == 0) {
            item(key = "live_signal_page") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    LiveSignalFinderPage(
                        simSlot = simSlot,
                        onSelectSlot = { simSlot = it },
                        dualLive = dualLive,
                        history = if (simSlot == 1) history1 else history0,
                        liveEnabled = liveEnabled,
                        onToggleLive = { liveEnabled = !liveEnabled },
                        onResetPeak = {
                            if (simSlot == 1) history1 = SlotHistory() else history0 = SlotHistory()
                        }
                    )
                }
            }
        } else if (current == null && isRefreshing) {
            item(key = "loading") {
                Box(modifier = Modifier.fillMaxWidth().padding(vertical = 40.dp)) {
                    LoadingBox()
                }
            }
        } else if (current == null) {
            item(key = "empty") {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                    colors = CardDefaults.cardColors(containerColor = DarkCard),
                    border = BorderStroke(1.dp, DarkCardBorder)
                ) {
                    Text(
                        "No telemetry is available yet. Tap Refresh at the top to try again.",
                        modifier = Modifier.padding(20.dp),
                        style = MaterialTheme.typography.bodyMedium,
                        color = TextSecondary
                    )
                }
            }
        } else {
            item(key = "tab_content_$selectedPage") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    when (selectedPage) {
                        1 -> OverviewPage(current)
                        2 -> CellsPage(current)
                        3 -> DiagnosticsPage(current)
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
private fun ServiceModeSnapshotCard(
    rf: ServiceModeRfSnapshot,
    onDismiss: () -> Unit
) {
    val freq = rf.arfcn.toIntOrNull()?.let { a ->
        val f = if (a >= 100_000) ModemManager.nrArfcnToFreqMhz(a) else ModemManager.lteEarfcnToFreqMhz(a)
        ModemManager.formatFreqMhz(f)
    }.orEmpty()

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = DarkCard),
        border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.45f))
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Icon(Icons.Filled.SignalCellularAlt, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(16.dp))
                    Text(
                        "Live *#0011# Modem RF (SIM ${rf.simSlot + 1})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = AccentCyan
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(28.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Close snapshot", tint = TextSecondary, modifier = Modifier.size(16.dp))
                }
            }

            // Primary carrier chips
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniStatChip("BAND", rf.band.ifBlank { "—" }, AccentCyan, Modifier.weight(1f))
                MiniStatChip("ARFCN", rf.arfcn.ifBlank { "—" }, TextPrimary, Modifier.weight(1.2f))
                MiniStatChip("PCI", rf.pci.ifBlank { "—" }, TextPrimary, Modifier.weight(0.9f))
                MiniStatChip("BW", if (rf.bandwidthMhz.isNotBlank()) "${rf.bandwidthMhz}M" else "—", AccentBlue, Modifier.weight(0.9f))
            }
            if (freq.isNotBlank() || rf.rrcState.isNotBlank() || rf.scsKhz.isNotBlank()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (freq.isNotBlank()) MiniStatChip("FREQ", freq, TextSecondary, Modifier.weight(1.2f))
                    if (rf.scsKhz.isNotBlank()) MiniStatChip("SCS", rf.scsKhz, TextSecondary, Modifier.weight(1f))
                    if (rf.rrcState.isNotBlank()) MiniStatChip("RRC", rf.rrcState, Success, Modifier.weight(1f))
                }
            }
            if (rf.rsrp.isNotBlank() || rf.rsrq.isNotBlank() || rf.sinr.isNotBlank() || rf.rssi.isNotBlank()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MiniStatChip("RSRP", if (rf.rsrp.isNotBlank()) "${rf.rsrp}" else "—", AccentCyan, Modifier.weight(1f))
                    MiniStatChip("RSRQ", if (rf.rsrq.isNotBlank()) "${rf.rsrq}" else "—", TextPrimary, Modifier.weight(1f))
                    MiniStatChip("SINR", if (rf.sinr.isNotBlank()) "${rf.sinr}" else "—", Success, Modifier.weight(1f))
                    MiniStatChip("RSSI", if (rf.rssi.isNotBlank()) "${rf.rssi}" else "—", TextSecondary, Modifier.weight(1f))
                }
            }
            if (rf.ri.isNotBlank() || rf.cqi.isNotBlank() || rf.layers.isNotBlank() || rf.dlBler.isNotBlank() || rf.txPower.isNotBlank()) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (rf.ri.isNotBlank()) MiniStatChip("RI", rf.ri, TextSecondary, Modifier.weight(1f))
                    if (rf.cqi.isNotBlank()) MiniStatChip("CQI", rf.cqi, AccentBlue, Modifier.weight(1f))
                    if (rf.layers.isNotBlank()) MiniStatChip("LAYERS", rf.layers, TextSecondary, Modifier.weight(1f))
                    if (rf.dlBler.isNotBlank()) MiniStatChip("BLER", "${rf.dlBler}%", Warning, Modifier.weight(1f))
                    if (rf.txPower.isNotBlank()) MiniStatChip("TX", "${rf.txPower}", TextPrimary, Modifier.weight(1f))
                }
            }
            if (rf.bwpId.isNotBlank() || rf.ssbId.isNotBlank()) {
                InfoRow("BWP / SSB", "BWP ${rf.bwpId.ifBlank { "—" }}  ·  SSB ${rf.ssbId.ifBlank { "—" }}", isMono = true)
            }
            if (rf.mcsDl.isNotBlank() || rf.mcsUl.isNotBlank()) {
                InfoRow("MCS (DL / UL)", "${rf.mcsDl.ifBlank { "—" }}  /  ${rf.mcsUl.ifBlank { "—" }}", isMono = true)
            }
            if (rf.carrierInfo.isNotBlank()) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = AccentBlue.copy(alpha = 0.08f),
                    border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.3f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        "CA: ${rf.carrierInfo}",
                        style = MaterialTheme.typography.labelSmall,
                        fontFamily = FontFamily.Monospace,
                        color = AccentBlue,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                    )
                }
            }
            if (rf.neighborCells.isNotEmpty()) {
                Text(
                    "Neighbors: ${rf.neighborCells.joinToString("  ·  ")}",
                    style = MaterialTheme.typography.labelSmall,
                    fontFamily = FontFamily.Monospace,
                    color = TextSecondary,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

@Composable
private fun MiniStatChip(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = DarkPanel,
        border = BorderStroke(1.dp, DarkCardBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(
                label,
                style = MaterialTheme.typography.labelSmall,
                fontSize = 8.5.sp,
                color = TextTertiary,
                maxLines = 1
            )
            Text(
                value,
                style = MaterialTheme.typography.labelMedium,
                fontFamily = FontFamily.Monospace,
                fontWeight = FontWeight.Bold,
                color = valueColor,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun LiveSignalFinderPage(
    simSlot: Int,
    onSelectSlot: (Int) -> Unit,
    dualLive: Pair<LiveSignalReport, LiveSignalReport>?,
    history: SlotHistory,
    liveEnabled: Boolean,
    onToggleLive: () -> Unit,
    onResetPeak: () -> Unit
) {
    val active = if (simSlot == 1) dualLive?.second else dualLive?.first
    val s0 = dualLive?.first
    val s1 = dualLive?.second

    // Live 4 Hz control bar
    val freshAgeMs = if (active != null && history.lastFreshMs > 0L) {
        (active.timestampMs - history.lastFreshMs).coerceAtLeast(0L)
    } else -1L
    val isJustUpdated = freshAgeMs in 0L..600L
    SectionCard(
        title = "Live Finder (4 Hz)",
        icon = Icons.Filled.SignalCellularAlt,
        subtitle = if (active != null) {
            val ageTxt = if (freshAgeMs >= 0L) String.format(Locale.ROOT, "%.1fs ago", freshAgeMs / 1000f) else "waiting"
            "Poll #${history.sampleCount} · ${active.dumpLatencyMs} ms · ${history.freshCount} RF updates ($ageTxt)"
        } else {
            "Starting 250 ms telephony monitor…"
        },
        badge = {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    "NEW",
                    style = MaterialTheme.typography.labelSmall,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.ExtraBold,
                    color = AccentCyan,
                    maxLines = 1,
                    softWrap = false,
                    modifier = Modifier.alpha(if (liveEnabled && isJustUpdated) 1f else 0f)
                )
                Box(
                    modifier = Modifier
                        .size(9.dp)
                        .clip(CircleShape)
                        .background(if (!liveEnabled) Warning else if (isJustUpdated) AccentCyan else Success)
                )
                Text(
                    if (liveEnabled) "LIVE 4 Hz" else "PAUSED",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (liveEnabled) Success else Warning,
                    maxLines = 1,
                    softWrap = false
                )
            }
        }
    ) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = onToggleLive,
                modifier = Modifier.weight(1f).height(40.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (liveEnabled) Warning.copy(alpha = 0.2f) else Success.copy(alpha = 0.2f),
                    contentColor = if (liveEnabled) Warning else Success
                ),
                border = BorderStroke(1.dp, if (liveEnabled) Warning.copy(alpha = 0.5f) else Success.copy(alpha = 0.5f)),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(vertical = 0.dp)
            ) {
                Icon(if (liveEnabled) Icons.Filled.Pause else Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (liveEnabled) "Pause Live" else "Resume 4 Hz", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onResetPeak,
                modifier = Modifier.weight(1f).height(40.dp),
                shape = RoundedCornerShape(10.dp),
                contentPadding = PaddingValues(vertical = 0.dp)
            ) {
                Icon(Icons.Filled.RestartAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Reset Peak", fontSize = 12.sp)
            }
        }

        // Dual-SIM side-by-side comparison
        Spacer(Modifier.height(10.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            DualSimMiniCard(
                label = "SIM 1",
                report = s0,
                selected = simSlot == 0,
                onClick = { onSelectSlot(0) },
                modifier = Modifier.weight(1f)
            )
            DualSimMiniCard(
                label = "SIM 2",
                report = s1,
                selected = simSlot == 1,
                onClick = { onSelectSlot(1) },
                modifier = Modifier.weight(1f)
            )
        }
    }

    if (active == null) {
        LoadingBox()
        return
    }

    // Placement Score + Peak Hold Card
    val scoreColor = scoreToColor(active.score)
    val best = history.best
    val deltaBestExact = best?.let { active.scoreExact - it.scoreExact } ?: 0f
    val deltaBest = kotlin.math.round(deltaBestExact).toInt()
    val dispScore = history.scoreEma ?: active.scoreExact
    val freqStr = ModemManager.formatFreqMhz(active.frequencyMhz)
    val taDist = if (active.ta in 0..1282) "~${active.ta * 78} m" else "N/A"

    SectionCard(
        title = "Placement Score",
        icon = Icons.Filled.CellTower,
        subtitle = "SIM ${simSlot + 1} · ${active.operator.ifBlank { "Carrier" }} · ${active.rat}${if (active.band.isNotBlank()) " · ${active.band}" else ""}${if (active.bandwidthMhz > 0) " · ${active.bandwidthMhz} MHz" else ""}",
        badge = { StatusPill(active.rating.uppercase(Locale.ROOT), active.score > 0, activeColor = scoreColor) }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(
                        String.format(Locale.ROOT, "%.1f", dispScore),
                        fontSize = 40.sp,
                        fontWeight = FontWeight.ExtraBold,
                        fontFamily = FontFamily.Monospace,
                        color = scoreColor
                    )
                    Text(
                        "/ 100",
                        style = MaterialTheme.typography.titleSmall,
                        color = TextSecondary,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                Text(
                    "Raw ${String.format(Locale.ROOT, "%.1f", active.scoreExact)}  ·  45% SINR · 35% RSRP · 20% RSRQ",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary
                )
            }
            if (best != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = DarkPanel,
                    border = BorderStroke(1.dp, if (deltaBest >= -2) Success.copy(alpha = 0.6f) else DarkCardBorder)
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.End,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text("BEST SPOT", style = MaterialTheme.typography.labelSmall, fontSize = 9.sp, color = AccentCyan, fontWeight = FontWeight.Bold)
                        Text(
                            "${best.score}/100",
                            style = MaterialTheme.typography.titleLarge,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = scoreToColor(best.score)
                        )
                        Text(
                            when {
                                deltaBest >= 0 -> "AT BEST"
                                deltaBest >= -3 -> "$deltaBest pts (near)"
                                else -> "$deltaBest pts vs best"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            fontSize = 10.sp,
                            color = if (deltaBest >= -3) Success else Warning
                        )
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        LinearProgressIndicator(
            progress = { (active.score / 100f).coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)),
            color = scoreColor,
            trackColor = DarkInputBg
        )
        Spacer(Modifier.height(12.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MiniStatChip("PCI", active.pci.ifBlank { "?" }, TextPrimary, Modifier.weight(0.9f))
            MiniStatChip("ARFCN", if (active.arfcn > 0) "${active.arfcn}" else "?", AccentCyan, Modifier.weight(1.2f))
            MiniStatChip("FREQ", freqStr.ifBlank { "—" }, TextSecondary, Modifier.weight(1.2f))
        }
        Spacer(Modifier.height(6.dp))
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            MiniStatChip("EST DIST", taDist, TextSecondary, Modifier.weight(1f))
            MiniStatChip("CQI", if (active.cqi in 0..15) "${active.cqi}" else "N/A", AccentBlue, Modifier.weight(1f))
            MiniStatChip("NEIGHBORS", "${active.neighborCount}", TextPrimary, Modifier.weight(1f))
        }
        if (best != null) {
            Spacer(Modifier.height(10.dp))
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = AccentCyan.copy(alpha = 0.08f),
                border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.25f)),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "Best at ${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(best.timestampMs))}: " +
                        "RSRP ${fmtMetric(best.rsrp, "dBm")} · SINR ${fmtMetric(best.sinr, "dB")} · RSRQ ${fmtMetric(best.rsrq, "dB")}" +
                        (if (best.band.isNotBlank()) " · ${best.band}" else ""),
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentCyan,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    lineHeight = 16.sp
                )
            }
        }
    }

    // 30-second live trend graph
    SectionCard(
        title = "Live 30s Signal Trend (120 samples @ 4 Hz)",
        icon = Icons.Filled.Layers,
        subtitle = "Watch curves stabilize for 5–10 s when positioning"
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(bottom = 8.dp)) {
            LegendDot("RSRP (-120..-65 dBm)", AccentCyan)
            LegendDot("SINR (-5..30 dB)", Success)
            LegendDot("Best", Warning)
        }
        SignalSparkline(samples = history.samples, bestScore = best?.score ?: 0)
    }

    // 4 Detailed Metric Cards with always-visible explanations, EMA smoothing & 1 mm delta
    val prev = history.prevDistinct
    DetailedSignalMetricCard(
        title = if (active.isNr) "SS-RSRP (Signal Strength)" else "RSRP (Signal Strength)",
        value = active.rsrp,
        emaValue = history.rsrpEma,
        prevValue = prev?.rsrp,
        unit = "dBm",
        minVal = -130,
        maxVal = -65,
        stats = history.rsrpStats,
        quality = classifyRsrp(active.rsrp),
        whatFor = "Measures raw power received from the cell tower's reference signal. Best metric for checking wall, glass, roof, or window blockage when choosing where to place the phone.",
        ranges = "Excellent > -80  ·  Good -80..-90  ·  Fair -90..-100  ·  Poor < -100"
    )

    DetailedSignalMetricCard(
        title = if (active.isNr) "SS-SINR (Clarity & Speed)" else "SINR / RSSNR (Clarity & Speed)",
        value = active.sinr,
        emaValue = history.sinrEma,
        prevValue = prev?.sinr,
        unit = "dB",
        minVal = -10,
        maxVal = 30,
        stats = history.sinrStats,
        quality = classifySinr(active.sinr),
        whatFor = "Signal-to-Interference-and-Noise Ratio. This is the #1 driver of download/upload speed, lowest ping, and zero packet loss. Optimize SINR first when fixing the phone's permanent spot.",
        ranges = "Excellent > 20 dB  ·  Good 13..20  ·  Fair 0..13  ·  Poor < 0"
    )

    DetailedSignalMetricCard(
        title = if (active.isNr) "SS-RSRQ (Quality & Load)" else "RSRQ (Quality & Load)",
        value = active.rsrq,
        emaValue = history.rsrqEma,
        prevValue = prev?.rsrq,
        unit = "dB",
        minVal = -22,
        maxVal = -3,
        stats = history.rsrqStats,
        quality = classifyRsrq(active.rsrq),
        whatFor = "Reference-Signal Received Quality reflects both tower congestion and nearby interference. Rotating the phone slightly often improves RSRQ even when RSRP stays identical.",
        ranges = "Excellent > -10 dB  ·  Good -10..-15  ·  Fair -15..-20  ·  Poor < -20"
    )

    DetailedSignalMetricCard(
        title = "RSSI (Total Channel Power)",
        value = active.rssi,
        emaValue = history.rssiEma,
        prevValue = prev?.rssi,
        unit = "dBm",
        minVal = -115,
        maxVal = -50,
        stats = history.rssiStats,
        quality = classifyRssi(active.rssi, active.isNrSa),
        whatFor = if (active.isNrSa) {
            "Total wideband radio power (desired signal + noise + interference). Android does not report RSSI separately on standalone 5G NR SA — use SS-RSRP & SS-SINR above to find the best spot."
        } else {
            "Total wideband power received across the entire channel (tower signal + noise + interference). If RSSI looks strong but RSRP/RSRQ are weak, interference or congestion is nearby."
        },
        ranges = "LTE Excellent > -65  ·  Good -65..-75  ·  Fair -75..-85  ·  Poor < -85"
    )

    // Quick placement guide
    SectionCard(
        title = "Best Location Placement Guide",
        icon = Icons.Filled.Info,
        subtitle = "Step-by-step for finding the permanent spot"
    ) {
        Text(
            "1. Watch Placement Score & SINR first — a spot with RSRP -88 / SINR +22 dB will be much faster than RSRP -78 / SINR +6 dB.\n\n" +
                "2. Hold the phone still for 5–10 seconds at each spot (window sill, upper shelf, near balcony) so the 30 s graph settles.\n\n" +
                "3. Rotate the phone 45°–90°: internal antennas are directional and small angle changes often jump SINR by +4 to +8 dB.\n\n" +
                "4. Keep away from metal grills, monitors, thick concrete pillars, and Wi-Fi routers (which raise noise and hurt SINR).\n\n" +
                "5. Check both SIM 1 & SIM 2 cards at the top if you want one spot that works well on both carriers.",
            style = MaterialTheme.typography.bodySmall,
            color = TextSecondary,
            lineHeight = 18.sp
        )
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Box(modifier = Modifier.size(7.dp).clip(CircleShape).background(color))
        Text(label, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp, color = TextSecondary)
    }
}

@Composable
private fun DualSimMiniCard(
    label: String,
    report: LiveSignalReport?,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val sc = report?.score ?: 0
    val accent = if (report != null) scoreToColor(sc) else TextTertiary
    Surface(
        modifier = modifier.clickable(onClick = onClick),
        shape = RoundedCornerShape(10.dp),
        color = if (selected) accent.copy(alpha = 0.12f) else DarkPanel,
        border = BorderStroke(if (selected) 1.5.dp else 1.dp, if (selected) accent else DarkCardBorder)
    ) {
        Column(modifier = Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "$label · ${report?.operator?.take(10)?.ifBlank { "—" } ?: "…"}",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = if (selected) TextPrimary else TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    if (report != null) "$sc" else "—",
                    style = MaterialTheme.typography.titleSmall,
                    fontFamily = FontFamily.Monospace,
                    fontWeight = FontWeight.ExtraBold,
                    color = accent
                )
            }
            Text(
                report?.let { "${it.rat}${if (it.band.isNotBlank()) " ${it.band}" else ""}" } ?: "Reading…",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.5.sp,
                color = if (report?.isNr == true) AccentCyan else TextTertiary,
                maxLines = 1
            )
            Text(
                report?.let { "RSRP ${fmtMetric(it.rsrp, "")}  ·  SINR ${fmtMetric(it.sinr, "")}" } ?: "—",
                style = MaterialTheme.typography.labelSmall,
                fontSize = 10.sp,
                fontFamily = FontFamily.Monospace,
                color = TextSecondary,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun DetailedSignalMetricCard(
    title: String,
    value: Int,
    emaValue: Float? = null,
    prevValue: Int? = null,
    unit: String,
    minVal: Int,
    maxVal: Int,
    stats: MetricStats,
    quality: Pair<String, Color>,
    whatFor: String,
    ranges: String
) {
    val valid = value in minVal..maxVal || (unit == "dBm" && value in -156..-30) || (unit == "dB" && value in -43..50)
    val progress = if (valid) ((value - minVal).toFloat() / (maxVal - minVal).toFloat()).coerceIn(0f, 1f) else 0f
    val (qLabel, qColor) = quality
    val delta = if (valid && prevValue != null && prevValue > -500) value - prevValue else null

    SectionCard(
        title = title,
        icon = Icons.Filled.SignalCellularAlt,
        badge = { StatusPill(qLabel.uppercase(Locale.ROOT), valid, activeColor = qColor) }
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Bottom
        ) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    if (valid) "$value $unit" else "Not reported",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = if (valid) qColor else TextTertiary
                )
                if (valid && delta != null && delta != 0) {
                    Text(
                        if (delta > 0) "▲ +$delta" else "▼ $delta",
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                        fontFamily = FontFamily.Monospace,
                        color = if (delta > 0) Success else Warning,
                        modifier = Modifier.padding(bottom = 5.dp)
                    )
                }
            }
            if (valid && emaValue != null) {
                Surface(
                    shape = RoundedCornerShape(6.dp),
                    color = AccentCyan.copy(alpha = 0.1f),
                    border = BorderStroke(1.dp, AccentCyan.copy(alpha = 0.3f))
                ) {
                    Text(
                        String.format(Locale.ROOT, "EMA %.1f %s", emaValue, unit),
                        style = MaterialTheme.typography.labelSmall,
                        fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace,
                        color = AccentCyan,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp)
                    )
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxWidth().height(7.dp).clip(RoundedCornerShape(4.dp)),
            color = if (valid) qColor else DarkCardBorder,
            trackColor = DarkInputBg
        )
        if (stats.hasData) {
            Spacer(Modifier.height(8.dp))
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniStatChip("MIN", "${stats.min} $unit", TextSecondary, Modifier.weight(1f))
                MiniStatChip("AVG", "${stats.avg} $unit", TextPrimary, Modifier.weight(1f))
                MiniStatChip("BEST", "${stats.max} $unit", qColor, Modifier.weight(1f))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(whatFor, style = MaterialTheme.typography.bodySmall, color = TextSecondary, lineHeight = 18.sp)
        Spacer(Modifier.height(6.dp))
        Text(ranges, style = MaterialTheme.typography.labelSmall, fontSize = 10.sp, color = TextTertiary, fontFamily = FontFamily.Monospace)
    }
}

@Composable
private fun SignalSparkline(samples: List<LiveSignalReport>, bestScore: Int) {
    Canvas(
        modifier = Modifier
            .fillMaxWidth()
            .height(140.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(DarkInputBg)
            .padding(vertical = 10.dp, horizontal = 6.dp)
    ) {
        val w = size.width
        val h = size.height
        // Subtle horizontal grid lines
        for (i in 1..3) {
            val y = h * i / 4f
            drawLine(DarkCardBorder.copy(alpha = 0.45f), Offset(0f, y), Offset(w, y), strokeWidth = 1f)
        }
        // Dashed best-score line
        if (bestScore > 0) {
            val by = h - (bestScore.coerceIn(0, 100) / 100f) * h
            drawLine(
                color = Warning.copy(alpha = 0.7f),
                start = Offset(0f, by),
                end = Offset(w, by),
                strokeWidth = 1.8f,
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 7f))
            )
        }
        if (samples.size < 2) return@Canvas
        val step = w / (120 - 1).toFloat()
        val startIdx = (120 - samples.size).coerceAtLeast(0)

        fun drawSeries(values: List<Int>, minV: Float, maxV: Float, color: Color) {
            val path = Path()
            var started = false
            values.forEachIndexed { idx, v ->
                if (v < -500) {
                    started = false
                    return@forEachIndexed
                }
                val x = (startIdx + idx) * step
                val norm = ((v - minV) / (maxV - minV)).coerceIn(0f, 1f)
                val y = h - norm * h
                if (!started) {
                    path.moveTo(x, y); started = true
                } else {
                    path.lineTo(x, y)
                }
            }
            drawPath(path, color = color, style = Stroke(width = 3.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }

        drawSeries(samples.map { it.rsrp }, -120f, -65f, AccentCyan)
        drawSeries(samples.map { it.sinr }, -5f, 30f, Success)
    }
}

private fun fmtMetric(v: Int, unit: String): String =
    if (v <= -500) "N/A" else if (unit.isBlank()) "$v" else "$v $unit"

private fun scoreToColor(score: Int): Color = when {
    score >= 80 -> Success
    score >= 60 -> AccentCyan
    score >= 40 -> Warning
    score > 0 -> ErrorColor
    else -> TextTertiary
}

private fun classifyRsrp(v: Int): Pair<String, Color> = when {
    v !in -156..-31 -> "N/A" to TextTertiary
    v >= -80 -> "Excellent" to Success
    v >= -90 -> "Good" to AccentCyan
    v >= -100 -> "Fair" to Warning
    else -> "Poor" to ErrorColor
}

private fun classifySinr(v: Int): Pair<String, Color> = when {
    v !in -30..50 -> "N/A" to TextTertiary
    v >= 20 -> "Excellent" to Success
    v >= 13 -> "Good" to AccentCyan
    v >= 0 -> "Fair" to Warning
    else -> "Poor" to ErrorColor
}

private fun classifyRsrq(v: Int): Pair<String, Color> = when {
    v !in -43..-1 -> "N/A" to TextTertiary
    v >= -10 -> "Excellent" to Success
    v >= -15 -> "Good" to AccentCyan
    v >= -20 -> "Fair" to Warning
    else -> "Poor" to ErrorColor
}

private fun classifyRssi(v: Int, isNrSa: Boolean): Pair<String, Color> = when {
    v !in -125..-30 -> (if (isNrSa) "NR SA N/A" else "N/A") to TextTertiary
    v >= -65 -> "Excellent" to Success
    v >= -75 -> "Good" to AccentCyan
    v >= -85 -> "Fair" to Warning
    else -> "Poor" to ErrorColor
}

@Composable
private fun OverviewPage(snapshot: ModemScreenSnapshot) {
    val cells = snapshot.cells
    val servingNr = cells.nrCells.firstOrNull { it.isServing }
    val servingLte = cells.lteCells.firstOrNull { it.isServing }
    val dataRat = currentRat(snapshot)
    val dataRegistration = displayReported(snapshot.diagnostics["dataRegistration"])
    val voiceRat = displayReported(snapshot.cells.voiceRat.ifBlank { snapshot.diagnostics["voiceRat"] })
    val primaryBw = when {
        servingNr != null && servingNr.bandwidthMhz > 0 -> "${servingNr.bandwidthMhz} MHz"
        servingLte != null && servingLte.bandwidthMhz > 0 -> "${servingLte.bandwidthMhz} MHz"
        cells.totalBandwidthMhz > 0 -> "${cells.totalBandwidthMhz} MHz"
        else -> "Not reported"
    }

    SectionCard(
        title = "Network at a glance",
        icon = Icons.Filled.SignalCellularAlt,
        subtitle = "Android telephony service-state summary"
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("DATA RAT", dataRat, "Active data radio", AccentCyan, Modifier.weight(1f))
            MetricTile("REGISTRATION", dataRegistration, "Data service state", AccentBlue, Modifier.weight(1f))
        }
        Spacer(Modifier.height(8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            MetricTile("VOICE RAT", voiceRat, "Voice / CS domain", Success, Modifier.weight(1f))
            MetricTile("BANDWIDTH", primaryBw, "Serving channel width", Warning, Modifier.weight(1f))
        }
        Spacer(Modifier.height(10.dp))
        InfoRow("Carrier", snapshot.device.operator.ifBlank { "Not reported" })
        InfoRow("PLMN", snapshot.device.plmn.ifBlank { "Not reported" }, isMono = true)
    }

    if (servingNr != null) {
        SectionCard(
            title = "NR serving-cell report",
            icon = Icons.Filled.CellTower,
            subtitle = "CellInfo reported this as registered",
            badge = { StatusPill("SERVING", true, activeColor = Success) }
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                MiniStatChip("BAND", displayReported(servingNr.bands), AccentCyan, Modifier.weight(1f))
                MiniStatChip("NR-ARFCN", servingNr.arfcn.takeIf { it > 0 }?.toString() ?: "—", TextPrimary, Modifier.weight(1.2f))
                MiniStatChip("PCI", displayReported(servingNr.pci), TextPrimary, Modifier.weight(0.9f))
                MiniStatChip("BW", servingNr.bandwidthMhz.takeIf { it > 0 }?.let { "${it}M" } ?: "—", AccentBlue, Modifier.weight(0.9f))
            }
            Spacer(Modifier.height(8.dp))
            InfoRow("Tracking area", displayReported(servingNr.tac), isMono = true)
            InfoRow("Cell operator", servingNr.operator.ifBlank { snapshot.device.operator.ifBlank { "Not reported" } })
            Spacer(Modifier.height(8.dp))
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
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MiniStatChip("BAND", displayReported(servingLte.bands), AccentBlue, Modifier.weight(1f))
                    MiniStatChip("EARFCN", servingLte.earfcn.takeIf { it > 0 }?.toString() ?: "—", TextPrimary, Modifier.weight(1.2f))
                    MiniStatChip("PCI", displayReported(servingLte.pci), TextPrimary, Modifier.weight(0.9f))
                    MiniStatChip("BW", servingLte.bandwidthMhz.takeIf { it > 0 }?.let { "${it}M" } ?: "—", AccentCyan, Modifier.weight(0.9f))
                }
                Spacer(Modifier.height(8.dp))
                InfoRow("Tracking area", displayReported(servingLte.tac), isMono = true)
                Spacer(Modifier.height(8.dp))
                SignalBar("RSRP", servingLte.rsrp, -140, -44, infoText = modemFieldExplanation("RSRP"))
                SignalBar("RSRQ", servingLte.rsrq, -20, -3, "dB", infoText = modemFieldExplanation("RSRQ"))
                SignalBar("RSSNR", servingLte.rssnr, -20, 50, "dB", infoText = modemFieldExplanation("RSSNR"))
            } else {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    MiniStatChip("BAND", displayReported(cells.syntheticBand), AccentBlue, Modifier.weight(1f))
                    MiniStatChip("EARFCN", cells.syntheticEarfcn.takeIf { it > 0 }?.toString() ?: "—", TextPrimary, Modifier.weight(1.2f))
                    MiniStatChip("PCI", cells.syntheticPci.takeIf { it >= 0 }?.toString() ?: "—", TextPrimary, Modifier.weight(0.9f))
                    MiniStatChip("BW", cells.syntheticBwMhz.takeIf { it > 0 }?.let { "${it}M" } ?: "—", AccentCyan, Modifier.weight(0.9f))
                }
                Spacer(Modifier.height(6.dp))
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
        Spacer(Modifier.height(4.dp))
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
            Spacer(Modifier.height(4.dp))
            Text(
                "No physical-channel entries were returned. The carrier-aggregation flag and an empty carrier list can disagree on some vendor builds.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
        } else {
            cells.componentCarriers.forEachIndexed { index, carrier ->
                Surface(
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    color = DarkPanel,
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(1.dp, if (carrier.isPrimary) AccentBlue.copy(alpha = 0.45f) else DarkCardBorder)
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "${carrier.rat.ifBlank { "Carrier" }} ${if (carrier.isPrimary) "Primary (PCC)" else "Secondary (SCC${index})"}",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.Bold,
                                color = if (carrier.isPrimary) AccentBlue else TextPrimary
                            )
                            if (carrier.isPrimary) StatusPill("PRIMARY", true, activeColor = AccentBlue)
                        }
                        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            MiniStatChip("BAND", carrier.band.takeIf { it > 0 }?.let { "${carrier.rat} $it" } ?: "—", TextPrimary, Modifier.weight(1f))
                            MiniStatChip("CHANNEL", carrier.channelNumber.takeIf { it > 0 }?.toString() ?: "—", AccentCyan, Modifier.weight(1.1f))
                            MiniStatChip("BW", carrier.bandwidthMhz.takeIf { it > 0 }?.let { "${it}M" } ?: "—", AccentBlue, Modifier.weight(0.9f))
                            MiniStatChip("PCI", carrier.pci.takeIf { it >= 0 }?.toString() ?: "—", TextPrimary, Modifier.weight(0.9f))
                        }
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
                    subtitle = "ARFCN ${cell.arfcn.takeIf { it > 0 }?.toString() ?: "—"}  ·  PCI ${displayReported(cell.pci)}",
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
                    subtitle = "EARFCN ${cell.earfcn.takeIf { it > 0 }?.toString() ?: "—"}  ·  PCI ${displayReported(cell.pci)}",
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
                    subtitle = "UARFCN ${cell.arfcn.takeIf { it > 0 }?.toString() ?: "—"}  ·  PSC ${displayReported(cell.psc)}",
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
                    subtitle = "ARFCN ${cell.arfcn.takeIf { it > 0 }?.toString() ?: "—"}  ·  CID ${displayReported(cell.cid)}",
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
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                color = DarkPanel,
                border = BorderStroke(1.dp, DarkCardBorder)
            ) {
                Text(
                    interfaceStats,
                    style = MaterialTheme.typography.labelSmall,
                    color = AccentCyan,
                    fontFamily = FontFamily.Monospace,
                    lineHeight = 19.sp,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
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
        Spacer(Modifier.height(4.dp))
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
        Spacer(Modifier.height(6.dp))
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
            color = Warning,
            lineHeight = 18.sp
        )
        Spacer(Modifier.height(10.dp))
        PropertySwitch(
            title = "Smart 5G global setting",
            summary = "Stored setting only; adaptive 5G behavior is not verified here.",
            readback = snapshot.diagnostics["smart5g"],
            enabled = !isBusy,
            onCheckedChange = { onSettingChange("smart5g", it) }
        )
        Spacer(Modifier.height(10.dp))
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
            modifier = Modifier.fillMaxWidth().height(42.dp),
            shape = RoundedCornerShape(10.dp),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = Warning),
            border = BorderStroke(1.dp, Warning.copy(alpha = 0.55f))
        ) {
            if (isRestarting) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Warning)
                Spacer(Modifier.width(8.dp))
            }
            Text(if (isRestarting) "Requesting radio service restart…" else "Restart RIL service", fontWeight = FontWeight.SemiBold)
        }
        Text(
            "The app reports whether the request was accepted; it cannot guarantee that the service restarted or re-registered.",
            modifier = Modifier.padding(top = 8.dp),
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
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                Text(summary, style = MaterialTheme.typography.labelSmall, color = TextSecondary, lineHeight = 16.sp)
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
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontSize = 9.5.sp, maxLines = 1)
            Text(
                value,
                style = MaterialTheme.typography.titleSmall,
                color = color,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(detail, style = MaterialTheme.typography.labelSmall, color = TextTertiary, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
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
        modifier = Modifier.fillMaxWidth().padding(top = if (index == 0) 2.dp else 8.dp),
        color = DarkPanel,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (isServing) AccentBlue.copy(alpha = 0.55f) else DarkCardBorder)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold, color = TextPrimary)
                if (isServing) StatusPill("SERVING", true, activeColor = Success)
            }
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary, fontFamily = FontFamily.Monospace)
            Spacer(Modifier.height(2.dp))
            details.forEach { (label, value) -> InfoRow(label, value) }
            Spacer(Modifier.height(4.dp))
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
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Row(
            modifier = Modifier.weight(1.1f),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                label,
                modifier = Modifier.weight(1f, fill = false),
                color = TextSecondary,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Box(
                modifier = Modifier
                    .size(22.dp)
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
                    tint = AccentBlue.copy(alpha = 0.75f),
                    modifier = Modifier.size(13.dp)
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Text(
            value,
            modifier = Modifier.weight(0.95f),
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
            },
            containerColor = DarkCard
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
