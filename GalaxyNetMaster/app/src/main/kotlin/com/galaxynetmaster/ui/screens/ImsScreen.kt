package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.NetworkCell
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.VideoCall
import androidx.compose.material.icons.filled.WifiCalling3
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.galaxynetmaster.ModemManager
import com.galaxynetmaster.ModemStatus
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun ImsScreen() {
    val coroutineScope = rememberCoroutineScope()
    var simSlot by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf(ModemStatus()) }
    var imsText by remember { mutableStateOf("") }
    var actionMsg by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }

    fun refresh(slot: Int = simSlot) {
        coroutineScope.launch {
            loading = true
            status = ModemManager.getModemStatus(slot)
            imsText = ModemManager.getImsStatus(slot)
            loading = false
        }
    }

    LaunchedEffect(simSlot) {
        refresh(simSlot)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        SectionCard(
            title = "IMS & Voice Subsystem",
            icon = Icons.Filled.Call,
            subtitle = "VoLTE • VoWiFi • ViLTE • ${status.imsSwitchSource.ifBlank { "Samsung IMS" }}",
            badge = {
                IconButton(enabled = !loading && !busy, onClick = { refresh(simSlot) }) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh", tint = AccentBlue)
                }
            }
        ) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = simSlot == 0,
                    onClick = { simSlot = 0 },
                    label = { Text("SIM 1 (${status.sim1State.ifBlank { "slot 0" }})") },
                    modifier = Modifier.weight(1f)
                )
                FilterChip(
                    selected = simSlot == 1,
                    onClick = { simSlot = 1 },
                    label = { Text("SIM 2 (${status.sim2State.ifBlank { "slot 1" }})") },
                    modifier = Modifier.weight(1f)
                )
            }
        }

        if (actionMsg.isNotBlank()) {
            FeedbackCard(message = actionMsg)
        }

        if (loading) LoadingBox()

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ImsToggleCard("VoLTE Voice", Icons.Filled.Call, status.volte, enabledControl = !busy, modifier = Modifier.weight(1f)) { target ->
                coroutineScope.launch {
                    busy = true
                    val ok = ModemManager.setVolte(target, simSlot)
                    actionMsg = if (ok) {
                        "✓ SIM ${simSlot + 1} VoLTE ${if (target) "enabled" else "disabled"} in Samsung IMS switch."
                    } else {
                        "⚠ Could not verify SIM ${simSlot + 1} VoLTE change (carrier/IMS provider may reject direct update)."
                    }
                    busy = false
                    refresh(simSlot)
                }
            }
            ImsToggleCard("VoWiFi Calling", Icons.Filled.WifiCalling3, status.vowifi, enabledControl = !busy, modifier = Modifier.weight(1f)) { target ->
                coroutineScope.launch {
                    busy = true
                    val ok = ModemManager.setVoWifi(target, simSlot)
                    actionMsg = if (ok) {
                        "✓ SIM ${simSlot + 1} VoWiFi ${if (target) "enabled" else "disabled"}."
                    } else {
                        "⚠ Failed to update SIM ${simSlot + 1} VoWiFi settings."
                    }
                    busy = false
                    refresh(simSlot)
                }
            }
        }

        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ImsToggleCard("ViLTE Video", Icons.Filled.VideoCall, status.vilte, enabledControl = !busy, modifier = Modifier.weight(1f)) { target ->
                coroutineScope.launch {
                    busy = true
                    val ok = ModemManager.setViLte(target, simSlot)
                    actionMsg = if (ok) {
                        "✓ SIM ${simSlot + 1} ViLTE ${if (target) "enabled" else "disabled"}."
                    } else {
                        "⚠ Could not verify SIM ${simSlot + 1} ViLTE change."
                    }
                    busy = false
                    refresh(simSlot)
                }
            }
            ImsToggleCard(
                "VoNR (5G Voice)",
                Icons.Filled.NetworkCell,
                status.vonr,
                enabledControl = !busy,
                badgeText = if (status.vonrSupported) "Stock: Carrier" else "Modem: Unsupported",
                modifier = Modifier.weight(1f)
            ) { target ->
                coroutineScope.launch {
                    busy = true
                    val ok = ModemManager.setVoNr(target)
                    actionMsg = if (ok) {
                        "Vendor prop vonr_enabled=${if (target) 1 else 0} updated. Note: M326B libsec-ril.so explicitly logs 'VONR(GET/SET) is not supported'."
                    } else {
                        "⚠ Failed to write VoNR vendor property."
                    }
                    busy = false
                    refresh(simSlot)
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(10.dp),
            color = AccentBlue.copy(alpha = 0.08f),
            border = BorderStroke(1.dp, AccentBlue.copy(alpha = 0.3f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier.padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(Icons.Filled.Info, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(16.dp))
                Text(
                    "Live IMS switches read from content://com.sec.ims.settings/imsswitch#simslot$simSlot. SMS over IP: ${if (status.smsip) "ON" else "OFF"} • RCS: ${if (status.rcs) "ON" else "OFF"}. Samsung M326BXXSCCYD2 libsec-ril reports VoNR GET/SET unsupported.",
                    style = MaterialTheme.typography.labelSmall,
                    color = TextSecondary
                )
            }
        }

        ActionButton(
            text = "Revert SIM ${simSlot + 1} IMS to Enabled",
            onClick = {
                coroutineScope.launch {
                    busy = true
                    actionMsg = ModemManager.restoreImsToStock(simSlot)
                    busy = false
                    refresh(simSlot)
                }
            },
            modifier = Modifier.fillMaxWidth(),
            isLoading = busy,
            icon = Icons.Filled.Refresh,
            containerColor = DarkPanel
        )

        SectionCard("📋 IMS Detailed Stack Registration (SIM ${simSlot + 1})") {
            OutputText(imsText.ifBlank { "No detailed IMS registration output available" })
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ImsToggleCard(
    title: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    enabledControl: Boolean = true,
    badgeText: String = "Enabled",
    onClick: (Boolean) -> Unit
) {
    Card(
        modifier = modifier.height(115.dp),
        onClick = { if (enabledControl) onClick(!enabled) },
        enabled = enabledControl,
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, if (enabled) Success else DarkCardBorder),
        colors = CardDefaults.cardColors(
            containerColor = if (enabled) Success.copy(alpha = 0.12f) else DarkCard
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(10.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                icon,
                contentDescription = title,
                tint = if (enabled) Success else TextSecondary,
                modifier = Modifier.size(24.dp)
            )
            Spacer(Modifier.height(4.dp))
            Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Text(if (enabled) "ENABLED ✓" else "DISABLED", color = if (enabled) Success else TextSecondary, style = MaterialTheme.typography.labelSmall)
            Spacer(Modifier.height(2.dp))
            StockBadge(badgeText)
        }
    }
}
