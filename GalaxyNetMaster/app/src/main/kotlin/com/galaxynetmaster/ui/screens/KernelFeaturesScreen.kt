package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.galaxynetmaster.KernelFeatureManager
import com.galaxynetmaster.KernelFeatureSnapshot
import com.galaxynetmaster.ui.components.FeedbackCard
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun KernelFeaturesScreen() {
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<KernelFeatureSnapshot?>(null) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var confirmEnableFsync by remember { mutableStateOf(false) }

    fun refresh() {
        scope.launch {
            loading = true
            try {
                snapshot = KernelFeatureManager.getSnapshot()
            } catch (error: Exception) {
                message = "Could not read live kernel status: ${error.message ?: "unknown error"}"
            } finally {
                loading = false
            }
        }
    }

    fun runAction(block: suspend () -> String) {
        scope.launch {
            loading = true
            message = try {
                block()
            } catch (error: Exception) {
                "Action failed: ${error.message ?: "unknown error"}"
            }
            try {
                snapshot = KernelFeatureManager.getSnapshot()
            } finally {
                loading = false
            }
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
                Text("Kernel Features & Live Controls", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text("Live switches for Points 1–3 · /proc/config.gz verified", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
            IconButton(onClick = ::refresh, enabled = !loading) {
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = AccentCyan)
                else Icon(Icons.Filled.Refresh, contentDescription = "Refresh kernel feature status", tint = AccentCyan)
            }
        }

        if (message.isNotBlank()) FeedbackCard(message = message)

        val current = snapshot
        if (current == null) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = AccentCyan)
            else Text("Kernel status is not available yet. Tap refresh to retry.", color = TextSecondary)
        } else {
            FeaturePanel("Running system", "Live values from the booted device") {
                StatusRow("Kernel", current.kernelRelease, "uname -r")
                StatusRow("Root context", current.rootContext, "Root shell security context")
                StatusRow("Kernel config", if (current.configAvailable) "Readable" else "Unavailable", "/proc/config.gz")
                StatusRow("TCP congestion control", current.currentCongestionControl, "Available: ${current.availableCongestionControls.joinToString().ifBlank { "not reported" }}")
                val schedRates = if (current.schedutilUpRateLimitUs != null && current.schedutilDownRateLimitUs != null) {
                    "up ${current.schedutilUpRateLimitUs} µs · down ${current.schedutilDownRateLimitUs} µs"
                } else "Unavailable"
                StatusRow("Schedutil rate limits", schedRates, "Editable in Kernel Tuning")
                val limiterState = when (current.syslimiterForceDisable) {
                    1 -> "Force-disable requested"
                    0 -> "Not force-disabled"
                    else -> "Unavailable"
                }
                StatusRow("MediaTek syslimiter", limiterState, "Vendor control state only")
                val bpfText = when (current.tetherBpfOffloadEnabled) {
                    true -> "Enabled"
                    false -> "Disabled"
                    null -> "Not reported"
                }
                StatusRow("Tether BPF offload", bpfText, if (current.tetherOffloadErrorCount > 0) "${current.tetherOffloadErrorCount} error line(s) logged" else "Android service flag")
            }

            // === LIVE TCP CONGESTION CONTROL SWITCHER (Point 2 + BBRv2) ===
            FeaturePanel("TCP Congestion Control (Live Switch)", "Tap any compiled algorithm to switch immediately & persist") {
                if (current.availableCongestionControls.isEmpty()) {
                    Text("No algorithms reported by kernel.", style = MaterialTheme.typography.bodySmall, color = TextSecondary)
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        current.availableCongestionControls.sorted().forEach { cc ->
                            val selected = cc.equals(current.currentCongestionControl, ignoreCase = true)
                            FilterChip(
                                selected = selected,
                                onClick = { if (!selected) runAction { KernelFeatureManager.setCongestionControl(cc) } },
                                enabled = !loading,
                                label = { Text(cc, style = MaterialTheme.typography.labelSmall, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal) }
                            )
                        }
                    }
                    Text(
                        "Tip: bbr (v1) is best all-round default · bbr2 adds loss/ECN backoff · veno/cdg/vegas/lp unlock in kernel v46.",
                        style = MaterialTheme.typography.labelSmall,
                        color = TextSecondary
                    )
                }
            }

            // === LIVE QDISC / SCHEDULER SWITCHER (Point 1 + FQ-PIE + CAKE) ===
            FeaturePanel("Packet Schedulers / Qdisc (Live Switch)", "Default: ${current.defaultQueueDiscipline} · rndis0: ${current.activeQdiscRndis} · rmnet0: ${current.activeQdiscRmnet}") {
                val quickQdiscs = listOf("fq_codel", "fq_pie", "cake", "fq", "pie", "hfsc", "drr", "qfq").filter {
                    it == "fq_codel" || it in current.qdiscs
                }
                Text("New interfaces (default_qdisc)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    quickQdiscs.forEach { q ->
                        val active = current.defaultQueueDiscipline == q
                        FilterChip(
                            selected = active,
                            onClick = { if (!active) runAction { KernelFeatureManager.setDefaultQdisc(q) } },
                            enabled = !loading && current.tcAvailable,
                            label = { Text(q, style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }
                if (current.rndisUp) {
                    Text("USB tether (rndis0)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickQdiscs.forEach { q ->
                            val active = current.activeQdiscRndis == q
                            FilterChip(
                                selected = active,
                                onClick = { runAction { KernelFeatureManager.setInterfaceQdisc("rndis0", q) } },
                                enabled = !loading && current.tcAvailable,
                                label = { Text(q, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
                if (current.rmnetUp) {
                    Text("Cellular (rmnet0)", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        quickQdiscs.forEach { q ->
                            val active = current.activeQdiscRmnet == q
                            FilterChip(
                                selected = active,
                                onClick = { runAction { KernelFeatureManager.setInterfaceQdisc("rmnet0", q) } },
                                enabled = !loading && current.tcAvailable,
                                label = { Text(q, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }

            // === LIVE RUNTIME FEATURE SWITCHES (Points 1, 2, 3) ===
            FeaturePanel("Runtime Feature Switches", "Real root toggles — unavailable options show exact kernel requirement") {
                ToggleRow(
                    title = "act_ctinfo DSCP restore (rndis0 ingress)",
                    subtitle = "Restores conntrack DSCP bits for CAKE diffserv4 ingress shaping",
                    checked = current.ctinfoActiveRndis,
                    enabled = !loading && current.actCtinfoCompiled && current.rndisUp && current.tcAvailable,
                    badge = if (!current.actCtinfoCompiled) "Not built" else if (!current.rndisUp) "rndis0 down" else null,
                    onCheckedChange = { on -> runAction { KernelFeatureManager.setCtinfoRestore("rndis0", on) } }
                )
                ToggleRow(
                    title = "connbytes bulk deprioritize (>5 MB → CS1)",
                    subtitle = "Marks heavy flows >5 MB as CS1 so game/voice UDP stays in priority tins",
                    checked = current.connbytesRuleActive,
                    enabled = !loading && current.xtConnbytesCompiled,
                    badge = if (!current.xtConnbytesCompiled) "Kernel v46" else null,
                    onCheckedChange = { on -> runAction { KernelFeatureManager.setConnbytesBulkDeprioritize(on) } }
                )
                ToggleRow(
                    title = "xt_recent SYN flood guard (60 / 10 s)",
                    subtitle = "Dynamically drops bursty SYN scans/floods on hotspot/tether input",
                    checked = current.recentRuleActive,
                    enabled = !loading && current.xtRecentCompiled,
                    badge = if (!current.xtRecentCompiled) "Kernel v46" else null,
                    onCheckedChange = { on -> runAction { KernelFeatureManager.setRecentFloodGuard(on) } }
                )
                ToggleRow(
                    title = "Conntrack flow timestamps",
                    subtitle = "Tracks start/end times per connection for telemetry & churn checks",
                    checked = current.conntrackTimestampEnabled == true,
                    enabled = !loading && current.conntrackTimestampCompiled,
                    badge = if (!current.conntrackTimestampCompiled) "Kernel v46" else null,
                    onCheckedChange = { on -> runAction { KernelFeatureManager.setConntrackTimestamp(on) } }
                )
                ToggleRow(
                    title = "TCP ECN (pairs with BBRv2 & FQ-PIE)",
                    subtitle = "0 = off · 2 = accept incoming ECN (recommended for cellular/BBRv2)",
                    checked = (current.tcpEcn ?: 0) > 0,
                    enabled = !loading && current.tcpEcn != null,
                    badge = current.tcpEcn?.let { "mode $it" },
                    onCheckedChange = { on -> runAction { KernelFeatureManager.setSysctlInt("net.ipv4.tcp_ecn", if (on) 2 else 0, "tcp_ecn") } }
                )
                ToggleRow(
                    title = "Disable slow-start after idle",
                    subtitle = "Keeps TCP window warm across brief pauses during gaming/browsing",
                    checked = current.tcpSlowStartAfterIdle == 0,
                    enabled = !loading && current.tcpSlowStartAfterIdle != null,
                    onCheckedChange = { disable -> runAction { KernelFeatureManager.setSysctlInt("net.ipv4.tcp_slow_start_after_idle", if (disable) 0 else 1, "tcp_slow_start_after_idle") } }
                )
                ToggleRow(
                    title = "TCP Fast Open (client + server)",
                    subtitle = "Saves 1 RTT on repeat HTTPS/game connections (value 3 vs 0)",
                    checked = (current.tcpFastOpen ?: 0) == 3,
                    enabled = !loading && current.tcpFastOpen != null,
                    onCheckedChange = { on -> runAction { KernelFeatureManager.setSysctlInt("net.ipv4.tcp_fastopen", if (on) 3 else 0, "tcp_fastopen") } }
                )
                ToggleRow(
                    title = "TCP MTU probing",
                    subtitle = "Auto-recovers from PMTU blackholes on cellular/VPN links",
                    checked = (current.tcpMtuProbing ?: 0) > 0,
                    enabled = !loading && current.tcpMtuProbing != null,
                    onCheckedChange = { on -> runAction { KernelFeatureManager.setSysctlInt("net.ipv4.tcp_mtu_probing", if (on) 1 else 0, "tcp_mtu_probing") } }
                )
                ToggleRow(
                    title = "TCP TIME_WAIT reuse",
                    subtitle = "Faster socket reuse under heavy multi-client hotspot load",
                    checked = (current.tcpTwReuse ?: 0) > 0,
                    enabled = !loading && current.tcpTwReuse != null,
                    onCheckedChange = { on -> runAction { KernelFeatureManager.setSysctlInt("net.ipv4.tcp_tw_reuse", if (on) 1 else 0, "tcp_tw_reuse") } }
                )
                ToggleRow(
                    title = "TCP SYN cookies",
                    subtitle = "Protects against SYN backlog exhaustion during bursts",
                    checked = (current.tcpSynCookies ?: 0) > 0,
                    enabled = !loading && current.tcpSynCookies != null,
                    onCheckedChange = { on -> runAction { KernelFeatureManager.setSysctlInt("net.ipv4.tcp_syncookies", if (on) 1 else 0, "tcp_syncookies") } }
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val lowLat = current.tcpNotsentLowat == 131072L
                    OutlinedButton(
                        onClick = { runAction { KernelFeatureManager.setTcpNotsentLowat(if (lowLat) 4294967295L else 131072L) } },
                        enabled = !loading,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (lowLat) "Lowat: 128 KB" else "Set Lowat 128 KB", style = MaterialTheme.typography.labelSmall)
                    }
                    val bpOn = (current.busyPollUs ?: 0) > 0
                    OutlinedButton(
                        onClick = { runAction { KernelFeatureManager.setBusyPoll(if (bpOn) 0 else 50) } },
                        enabled = !loading,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (bpOn) "Busy Poll: ${current.busyPollUs}µs" else "Enable Busy Poll", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // === POINT 1/2/3 CAPABILITY MATRIX ===
            FeaturePanel("Network Control & Telemetry Matrix (Points 1–3)", "Build status straight from /proc/config.gz") {
                KernelFeatureRow("BBRv2 & FQ-PIE & act_ctinfo", compiled(current, current.bbr2Compiled && current.qdiscFqPieCompiled && current.actCtinfoCompiled), "BBR2 ${yesNo(current.bbr2Compiled)} · FQ-PIE ${yesNo(current.qdiscFqPieCompiled)} · act_ctinfo ${yesNo(current.actCtinfoCompiled)}")
                KernelFeatureRow("TC actions & classifiers", compiled(current, current.actConnmarkCompiled || current.actSkbmodCompiled || current.actVlanCompiled), "connmark ${yesNo(current.actConnmarkCompiled)} · skbmod ${yesNo(current.actSkbmodCompiled)} · vlan ${yesNo(current.actVlanCompiled)} · flow ${yesNo(current.clsFlowCompiled)} · route4 ${yesNo(current.clsRoute4Compiled)}")
                KernelFeatureRow("Advanced qdiscs & ematch", compiled(current, "hfsc" in current.qdiscs || "drr" in current.qdiscs || current.ematchMetaCompiled), "HFSC ${yesNo("hfsc" in current.qdiscs)} · DRR ${yesNo("drr" in current.qdiscs)} · QFQ ${yesNo("qfq" in current.qdiscs)} · plug ${yesNo(current.qdiscPlugCompiled)} · em_meta ${yesNo(current.ematchMetaCompiled)} · em_ipset ${yesNo(current.ematchIpsetCompiled)}")
                KernelFeatureRow("Netfilter matches & cgroup prio", compiled(current, current.xtConnbytesCompiled || current.xtRecentCompiled || current.xtCgroupCompiled || current.cgroupNetPrioCompiled), "connbytes ${yesNo(current.xtConnbytesCompiled)} · recent ${yesNo(current.xtRecentCompiled)} · cgroup ${yesNo(current.xtCgroupCompiled)} · net_prio ${yesNo(current.cgroupNetPrioCompiled)}")
                KernelFeatureRow("nftables engine", compiled(current, current.nfTablesCompiled), "nf_tables ${yesNo(current.nfTablesCompiled)} · nft_ct ${yesNo(current.nftCtCompiled)} · nft_compat ${yesNo(current.nftCompatCompiled)}")
                KernelFeatureRow("VRF & IPv6 policy routing", compiled(current, current.netVrfCompiled || current.netL3MasterCompiled || current.ipv6SubtreesCompiled), "L3 master ${yesNo(current.netL3MasterCompiled)} · VRF ${yesNo(current.netVrfCompiled)} · IPv6 subtrees ${yesNo(current.ipv6SubtreesCompiled)}")
                KernelFeatureRow("Telemetry & userspace tools", compiled(current, current.dropMonitorCompiled || current.rawDiagCompiled || current.conntrackTimestampCompiled), "Drop monitor ${yesNo(current.dropMonitorCompiled)} · raw diag ${yesNo(current.rawDiagCompiled)} · CT ts ${yesNo(current.conntrackTimestampCompiled)} · ethtool ${present(current.ethtoolAvailable)} · tc ${present(current.tcAvailable)}")
                KernelFeatureRow("WireGuard & IPVS & Tunnels", compiled(current, current.wireguardCompiled || current.ipvsCompiled), "WG ${yesNo(current.wireguardCompiled)} (wg ${present(current.wireguardToolAvailable)}) · IPVS ${yesNo(current.ipvsCompiled)} · Bonding ${yesNo(current.bondingCompiled)} · FOU ${yesNo(current.fouCompiled)} · L2TPv3 ${yesNo(current.l2tpV3Compiled)} · SRv6 ${yesNo(current.srv6Compiled)} · kTLS ${yesNo(current.tlsCompiled)}")
                KernelFeatureRow("USB NCM gadget (Point 3)", compiled(current, current.usbConfigfsNcmCompiled && current.usbFNcmCompiled), "configfs_ncm ${yesNo(current.usbConfigfsNcmCompiled)} · usb_f_ncm ${yesNo(current.usbFNcmCompiled)} · init function ${if (current.usbNcmFunctionPresent) "created" else "not created in Samsung init.usb.rc"} · active USB: ${current.usbCurrentConfig}")
                KernelFeatureRow("IPv4 TTL / IPv6 HL targets", if (current.configAvailable) if (current.ipv4TtlTargetCompiled && current.ipv6HopLimitTargetCompiled) "Built" else "Partial" else "Unknown", "Live defaults: IPv4 ${current.ipv4DefaultTtl ?: "n/a"}, IPv6 ${current.ipv6HopLimit ?: "n/a"}")
                KernelFeatureRow("Bridge netfilter", liveValue(current.bridgeFilterIptables), "iptables ${current.bridgeFilterIptables ?: "n/a"} · ip6tables ${current.bridgeFilterIpv6tables ?: "n/a"} · arptables ${current.bridgeFilterArptables ?: "n/a"}")
            }

            FeaturePanel("USB and peripherals", "Compiled drivers do not imply an accessory is attached") {
                KernelFeatureRow("USB Ethernet", compiled(current, current.usbRtl8152Compiled || current.usbAx88179Compiled || current.usbCdcNcmCompiled || current.usbRndisHostCompiled), "RTL8152 ${yesNo(current.usbRtl8152Compiled)} · AX88179 ${yesNo(current.usbAx88179Compiled)} · CDC-NCM ${yesNo(current.usbCdcNcmCompiled)} · RNDIS host ${yesNo(current.usbRndisHostCompiled)}")
                val bootMediaBuilt = current.usbMassStorageCompiled && current.usbConfigfsMassStorageCompiled
                val bootMediaState = when {
                    !current.configAvailable -> "Unknown"
                    bootMediaBuilt && current.usbBicrVendorAvailable -> "Built"
                    else -> "Incomplete"
                }
                KernelFeatureRow("USB boot CD-ROM (BICR)", bootMediaState, "Mass storage ${yesNo(current.usbMassStorageCompiled)} · configfs ${yesNo(current.usbConfigfsMassStorageCompiled)} · BICR init ${yesNo(current.usbBicrVendorAvailable)} · free loop ${current.usbFreeLoopDevice.ifBlank { "none" }}")
                KernelFeatureRow("CAN / vCAN · HID · UVC · DVB · Serial", compiled(current, current.canCompiled || current.hidDriversCompiled || current.uvcCompiled || current.dvbCompiled || current.usbSerialCompiled), "CAN ${yesNo(current.canCompiled)} · controllers ${current.controllersDetected} · video ${current.videoNodeCount} · DVB ${current.dvbAdapterCount} · serial ${current.usbSerialDeviceCount}")
            }

            FeaturePanel("Storage, containers, and crypto", "Kernel capabilities summary") {
                KernelFeatureRow("CIFS / NFS / Namespaces", compiled(current, current.cifsCompiled || current.nfsCompiled || current.userNamespacesCompiled || current.ipcNamespacesCompiled), "CIFS ${yesNo(current.cifsCompiled)} · NFS ${yesNo(current.nfsCompiled)} · user_ns ${yesNo(current.userNamespacesCompiled)} · ipc_ns ${yesNo(current.ipcNamespacesCompiled)} · SYSVIPC ${yesNo(current.sysvipcCompiled)} · MQUEUE ${yesNo(current.posixMqueueCompiled)}")
                KernelFeatureRow("Cgroups & BFQ & Crypto & ZRAM", compiled(current, current.bfqCompiled || current.armCryptoCompiled), "PIDs ${yesNo(current.cgroupPidsCompiled)} · CFS_BW ${yesNo(current.cgroupBandwidthCompiled)} · dev ${yesNo(current.cgroupDeviceCompiled)} · freezer ${yesNo(current.cgroupFreezerCompiled)} · BFQ ${yesNo(current.bfqCompiled)} · AES-CE ${yesNo(current.armCryptoCompiled)} · ZRAM ${current.zramDisksizeBytes?.let(::formatBytes) ?: "n/a"}")
                KernelFeatureRow("KernelSU", compiled(current, current.kernelSuCompiled), "ksud ${present(current.kernelSuUserspaceAvailable)}")
            }

            val fsyncValue = current.dynamicFsyncValue
            FeaturePanel("Dynamic fsync", "Important storage durability behavior") {
                val isEnabled = fsyncValue == 1
                Text(
                    when (fsyncValue) {
                        1 -> "Currently enabled. Crash/power loss may lose recent writes."
                        0 -> "Currently disabled. Preserves normal fsync behavior."
                        else -> "The sysfs control could not be read."
                    },
                    color = if (isEnabled) Warning else TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
                if (fsyncValue != null) {
                    Button(
                        onClick = { if (isEnabled) runAction { KernelFeatureManager.setDynamicFsync(false) } else confirmEnableFsync = true },
                        enabled = !loading && current.dynamicFsyncWritable,
                        colors = ButtonDefaults.buttonColors(containerColor = if (isEnabled) Warning else DarkPanel)
                    ) {
                        Text(if (isEnabled) "Disable dynamic fsync" else "Enable dynamic fsync (risky)")
                    }
                }
            }
        }
    }

    if (confirmEnableFsync) {
        AlertDialog(
            onDismissRequest = { confirmEnableFsync = false },
            title = { Text("Enable data-loss-prone behavior?") },
            text = { Text("Skipping vfs_fsync_range can lose or corrupt recent writes on crash or power failure. Enable only if you accept that risk.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmEnableFsync = false
                    runAction { KernelFeatureManager.setDynamicFsync(true) }
                }) { Text("Enable anyway", color = Warning) }
            },
            dismissButton = { TextButton(onClick = { confirmEnableFsync = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun ToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    enabled: Boolean,
    badge: String? = null,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(1.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = if (enabled) TextPrimary else TextSecondary)
                if (!badge.isNullOrBlank()) {
                    Text(badge, style = MaterialTheme.typography.labelSmall, color = Warning)
                }
            }
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange, enabled = enabled)
    }
}

@Composable
private fun FeaturePanel(title: String, subtitle: String, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        color = DarkCard,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, DarkCardBorder)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold, color = AccentCyan)
            Text(subtitle, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            content()
        }
    }
}

@Composable
private fun StatusRow(title: String, value: String, detail: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(title, style = MaterialTheme.typography.bodySmall, color = TextPrimary)
            Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = AccentCyan)
        }
        Text(detail, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

@Composable
private fun KernelFeatureRow(title: String, support: String, detail: String) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = TextPrimary)
            Text(support, style = MaterialTheme.typography.labelSmall, color = if (support == "Built" || support == "Active" || support == "Present") Success else Warning)
        }
        Text(detail, style = MaterialTheme.typography.labelSmall, color = TextSecondary)
    }
}

private fun compiled(snapshot: KernelFeatureSnapshot, enabled: Boolean): String = when {
    !snapshot.configAvailable -> "Unknown"
    enabled -> "Built"
    else -> "Not built"
}

private fun present(value: Boolean): String = if (value) "present" else "missing"
private fun yesNo(value: Boolean): String = if (value) "yes" else "no"
private fun liveValue(value: Int?): String = value?.let { "Live: $it" } ?: "Unavailable"
private fun formatBytes(value: Long): String = if (value >= 1024L * 1024L) "${value / (1024L * 1024L)} MiB" else "${value / 1024L} KiB"
