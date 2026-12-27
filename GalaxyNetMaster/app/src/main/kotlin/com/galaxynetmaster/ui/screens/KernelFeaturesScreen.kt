package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.graphics.Color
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
                message = ""
            } catch (error: Exception) {
                message = "Could not read live kernel status: ${error.message ?: "unknown error"}"
            } finally {
                loading = false
            }
        }
    }

    fun updateFsync(enabled: Boolean) {
        scope.launch {
            loading = true
            message = KernelFeatureManager.setDynamicFsync(enabled)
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
                Text("Live kernel capability audit", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = TextPrimary)
                Text("Read-only by default · refresh on demand", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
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
                StatusRow("Root context", current.rootContext, "Root shell security context; not a KernelSU status")
                StatusRow("Kernel config", if (current.configAvailable) "Readable" else "Unavailable", "/proc/config.gz; unavailable does not mean a feature is absent")
                StatusRow("TCP congestion control", current.currentCongestionControl, "Available: ${current.availableCongestionControls.joinToString().ifBlank { "not reported" }}")
                if (current.currentCongestionControl.equals("bbr", ignoreCase = true)) {
                    StatusRow("BBR source profile", "BBR active", "This kernel source uses a 25 s min-RTT window, 30 ms ProbeRTT, and a 16-packet cwnd floor. These are build-time constants, not app-adjustable runtime knobs.")
                }
                val schedRates = if (current.schedutilUpRateLimitUs != null && current.schedutilDownRateLimitUs != null) {
                    "up ${current.schedutilUpRateLimitUs} µs · down ${current.schedutilDownRateLimitUs} µs"
                } else "Unavailable"
                StatusRow("Schedutil rate limits", schedRates, "Live kernel values; editable in Kernel Tuning. This does not override PPM, vendor thermal, or hardware limits.")
                val limiterState = when (current.syslimiterForceDisable) {
                    1 -> "Force-disable requested"
                    0 -> "Not force-disabled"
                    else -> "Unavailable"
                }
                StatusRow("MediaTek syslimiter", limiterState, "Vendor control state only; other thermal and power limits can still apply. See Kernel Tuning.")
                StatusRow("New-interface qdisc", current.defaultQueueDiscipline, "Compiled schedulers: ${current.qdiscs.sorted().joinToString().ifBlank { "not verified" }}${if (current.tbfCompiled) ", tbf" else ""}")
                val bpfText = when (current.tetherBpfOffloadEnabled) {
                    true -> "Android tether service reports enabled"
                    false -> "Android tether service reports disabled"
                    null -> "Not reported by dumpsys tethering"
                }
                StatusRow("Tether BPF", bpfText, if (current.tetherOffloadErrorCount > 0) "${current.tetherOffloadErrorCount} downstream add/remove error line(s) in the service dump; enabled does not mean every flow is offloaded." else "Service flag only; not hardware acceleration or proof every downstream is offloaded.")
                if (current.tetherOffloadErrorCount > 0) {
                    Text("Android logged downstream offload errors. Check the native tethering path before treating BPF offload as healthy.", color = Warning, style = MaterialTheme.typography.bodySmall)
                }
            }

            FeaturePanel("Network and routing", "Build support, active state, and user-space tools are reported separately") {
                KernelFeatureRow("WireGuard", compiled(current, current.wireguardCompiled), "Kernel support; wg command ${present(current.wireguardToolAvailable)}")
                KernelFeatureRow("IP Virtual Server", compiled(current, current.ipvsCompiled), "TCP ${yesNo(current.ipvsTcpCompiled)} · UDP ${yesNo(current.ipvsUdpCompiled)} · IPv6 ${yesNo(current.ipvsIpv6Compiled)} · ipvsadm ${present(current.ipvsToolAvailable)}")
                KernelFeatureRow("Advanced routing & tunnels", compiled(current, current.bondingCompiled || current.fouCompiled || current.l2tpV3Compiled || current.srv6Compiled), "Bonding ${yesNo(current.bondingCompiled)} · FOU ${yesNo(current.fouCompiled)} · L2TPv3 ${yesNo(current.l2tpV3Compiled)} · IPv6 subtrees ${yesNo(current.ipv6SubtreesCompiled)} · SRv6 ${yesNo(current.srv6Compiled)} · kTLS ${yesNo(current.tlsCompiled)}")
                KernelFeatureRow("Telemetry & userspace tools", compiled(current, current.dropMonitorCompiled || current.rawDiagCompiled || current.conntrackTimestampCompiled), "Drop monitor ${yesNo(current.dropMonitorCompiled)} · raw diag ${yesNo(current.rawDiagCompiled)} · CT timestamps ${yesNo(current.conntrackTimestampCompiled)} · NLMON ${yesNo(current.nlmonCompiled)} · ethtool ${present(current.ethtoolAvailable)}")
                KernelFeatureRow("TBF traffic shaper", compiled(current, current.tbfCompiled), "Kernel egress token-bucket qdisc support; shaping requires tc parameters")
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val lowLat = current.tcpNotsentLowat == 131072L
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                loading = true
                                message = KernelFeatureManager.setTcpNotsentLowat(if (lowLat) 4294967295L else 131072L)
                                try { snapshot = KernelFeatureManager.getSnapshot() } finally { loading = false }
                            }
                        },
                        enabled = !loading,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (lowLat) "BBR Lowat: 128 KB" else "Set Lowat 128 KB", style = MaterialTheme.typography.labelSmall)
                    }
                    val bpOn = (current.busyPollUs ?: 0) > 0
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                loading = true
                                message = KernelFeatureManager.setBusyPoll(if (bpOn) 0 else 50)
                                try { snapshot = KernelFeatureManager.getSnapshot() } finally { loading = false }
                            }
                        },
                        enabled = !loading,
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (bpOn) "Busy Poll: ${current.busyPollUs}µs" else "Enable Busy Poll", style = MaterialTheme.typography.labelSmall)
                    }
                }
                if (current.conntrackTimestampCompiled) {
                    val ctOn = current.conntrackTimestampEnabled == true
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                loading = true
                                message = KernelFeatureManager.setConntrackTimestamp(!ctOn)
                                try { snapshot = KernelFeatureManager.getSnapshot() } finally { loading = false }
                            }
                        },
                        enabled = !loading,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(if (ctOn) "Conntrack Flow Timestamps: ON (Tap to Disable)" else "Enable Conntrack Flow Timestamps", style = MaterialTheme.typography.labelSmall)
                    }
                }
                KernelFeatureRow("CAN / vCAN", compiled(current, current.canCompiled), "vCAN ${compiled(current, current.vcanCompiled)} · interfaces ${current.canInterfaceCount} · can-utils ${present(current.canToolsAvailable)}")
                KernelFeatureRow("IPv4 TTL / IPv6 hop-limit targets", if (current.configAvailable) if (current.ipv4TtlTargetCompiled && current.ipv6HopLimitTargetCompiled) "Built" else "Partially built / absent" else "Unknown", "Live defaults: IPv4 ${current.ipv4DefaultTtl ?: "n/a"}, IPv6 ${current.ipv6HopLimit ?: "n/a"}; target support does not prove firewall rules are active")
                KernelFeatureRow("Bridge netfilter", liveValue(current.bridgeFilterIptables), "iptables ${current.bridgeFilterIptables ?: "n/a"} · ip6tables ${current.bridgeFilterIpv6tables ?: "n/a"} · arptables ${current.bridgeFilterArptables ?: "n/a"} (0 bypasses those bridge hooks)")
            }

            FeaturePanel("USB and peripherals", "Compiled drivers do not imply an adapter or accessory is attached") {
                KernelFeatureRow("USB Ethernet", compiled(current, current.usbRtl8152Compiled || current.usbAx88179Compiled || current.usbCdcNcmCompiled || current.usbRndisHostCompiled), "RTL8152 ${yesNo(current.usbRtl8152Compiled)} · AX88179 ${yesNo(current.usbAx88179Compiled)} · CDC-NCM ${yesNo(current.usbCdcNcmCompiled)} · RNDIS host ${yesNo(current.usbRndisHostCompiled)}")
                val bootMediaBuilt = current.usbMassStorageCompiled && current.usbConfigfsMassStorageCompiled
                val bootMediaState = when {
                    !current.configAvailable -> "Unknown"
                    bootMediaBuilt && current.usbBicrVendorAvailable -> "Built"
                    else -> "Incomplete"
                }
                KernelFeatureRow("USB boot CD-ROM (BICR)", bootMediaState, "Mass storage ${yesNo(current.usbMassStorageCompiled)} · configfs ${yesNo(current.usbConfigfsMassStorageCompiled)} · Samsung BICR init ${yesNo(current.usbBicrVendorAvailable)} · current USB ${current.usbCurrentConfig} · loop0 backs ${current.usbLoop0BackingFile.ifBlank { "nothing reported" }} · free loop ${current.usbFreeLoopDevice.ifBlank { "none reported" }}. Configure in USB Boot Media.")
                KernelFeatureRow("HID game controllers", compiled(current, current.hidDriversCompiled), "Matching controllers detected: ${current.controllersDetected}")
                KernelFeatureRow("USB video / UVC", compiled(current, current.uvcCompiled), "Video nodes: ${current.videoNodeCount}; internal camera nodes do not prove an external UVC camera is connected")
                KernelFeatureRow("DVB USB", compiled(current, current.dvbCompiled), "Adapters: ${current.dvbAdapterCount} · supported userspace tools ${present(current.dvbToolsAvailable)}")
                KernelFeatureRow("USB serial", compiled(current, current.usbSerialCompiled), "TTY USB/ACM nodes: ${current.usbSerialDeviceCount}")
            }

            FeaturePanel("Storage, containers, and crypto", "Kernel support can still require Android permissions, tools, mounts, or device drivers") {
                KernelFeatureRow("CIFS / SMB client", compiled(current, current.cifsCompiled), "Kernel filesystem support only; no mount is performed")
                KernelFeatureRow("NFS client", compiled(current, current.nfsCompiled), "Kernel filesystem support only; no mount is performed")
                KernelFeatureRow("Namespaces and cgroups", compiled(current, current.userNamespacesCompiled || current.ipcNamespacesCompiled || current.cgroupPidsCompiled), "User namespaces ${yesNo(current.userNamespacesCompiled)} · IPC namespaces ${yesNo(current.ipcNamespacesCompiled)} · cgroup PIDs ${yesNo(current.cgroupPidsCompiled)}")
                KernelFeatureRow("Container scheduling / controllers", compiled(current, current.cgroupBandwidthCompiled || current.cgroupDeviceCompiled || current.cgroupFreezerCompiled), "CFS bandwidth ${yesNo(current.cgroupBandwidthCompiled)} · device controller ${yesNo(current.cgroupDeviceCompiled)} · freezer ${yesNo(current.cgroupFreezerCompiled)}. Mounting/using a controller is separate and managed in IPC Namespace.")
                KernelFeatureRow("System IPC", compiled(current, current.sysvipcCompiled || current.posixMqueueCompiled), "System V IPC ${yesNo(current.sysvipcCompiled)} · POSIX message queues ${yesNo(current.posixMqueueCompiled)}")
                KernelFeatureRow("BFQ block scheduler", compiled(current, current.bfqCompiled), "I/O scheduler is selectable in Kernel Tuning when the target block device exposes BFQ; kernel support alone does not mean BFQ is active.")
                KernelFeatureRow("ARM crypto acceleration", compiled(current, current.armCryptoCompiled), "AES ARM64 CE configuration; actual use depends on the crypto API consumer")
                KernelFeatureRow("ZRAM", if (current.zramDisksizeBytes != null) "Active" else "Not active / unavailable", "Compressor: ${current.zramCompressor} · device size: ${current.zramDisksizeBytes?.let(::formatBytes) ?: "n/a"}")
                KernelFeatureRow("KernelSU", compiled(current, current.kernelSuCompiled), "KernelSU userspace daemon ${present(current.kernelSuUserspaceAvailable)}; current root context is shown above")
            }

            val fsyncValue = current.dynamicFsyncValue
            FeaturePanel("Dynamic fsync", "Important storage durability behavior") {
                val isEnabled = fsyncValue == 1
                Text(
                    when (fsyncValue) {
                        1 -> "Currently enabled. In this kernel, the enabled path returns success from vfs_fsync_range without performing the requested sync. A crash or power loss can therefore lose recent writes or damage data."
                        0 -> "Currently disabled. This preserves normal fsync behavior."
                        else -> "The sysfs control could not be read. No change has been made."
                    },
                    color = if (isEnabled) Warning else TextSecondary,
                    style = MaterialTheme.typography.bodySmall
                )
                Text("Live sysfs control only; reboot behavior depends on any other boot script/module.", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                if (fsyncValue != null) {
                    Button(
                        onClick = { if (isEnabled) updateFsync(false) else confirmEnableFsync = true },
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
            text = { Text("This kernel skips vfs_fsync_range while Dynamic fsync is enabled. Recent file and database writes may be lost or corrupted after a crash or power failure. Enable only if you accept that risk.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmEnableFsync = false
                    updateFsync(true)
                }) { Text("Enable anyway", color = Warning) }
            },
            dismissButton = { TextButton(onClick = { confirmEnableFsync = false }) { Text("Cancel") } }
        )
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
