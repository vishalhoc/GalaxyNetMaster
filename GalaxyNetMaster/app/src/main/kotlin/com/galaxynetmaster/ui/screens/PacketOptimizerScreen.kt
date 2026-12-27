package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.galaxynetmaster.FqCodelOptions
import com.galaxynetmaster.HotspotClient
import com.galaxynetmaster.HtbShaperSettings
import com.galaxynetmaster.AdvancedQdiscSettings
import com.galaxynetmaster.InterfaceDetail
import com.galaxynetmaster.InterfaceRole
import com.galaxynetmaster.LatencyProbeResult
import com.galaxynetmaster.NetMgr
import com.galaxynetmaster.PacketOptimizerManager
import com.galaxynetmaster.PacketOptimizerStatus
import com.galaxynetmaster.RndisTuningSettings
import com.galaxynetmaster.SocketTuningSettings
import com.galaxynetmaster.TcFilterRuleSettings
import com.galaxynetmaster.TransportTuningSettings
import com.galaxynetmaster.WifiMgr
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.launch

private val mtuHelp = "MTU is the maximum Layer-3 packet size carried by this interface. It is not a universal packet-size control. Larger values can reduce overhead only when every path supports them; oversized packets may fragment or black-hole. Keep the live/vendor value unless path-MTU tests prove a change is needed. Tether links on this device are constrained to 1280–1500 bytes; other links are validated by the app and driver. Android may restore its owned MTU after link recreation."
private val mssHelp = "TCP MSS limits the TCP payload advertised in SYN packets; it is distinct from interface MTU and does not affect UDP. Auto PMTU clamping is the safest choice for routed tethering. A fixed value of 536–1460 bytes can reduce throughput or break paths if it does not match the actual route."
private val dscpHelp = "DSCP uses the six traffic-class bits in the IP header as a QoS hint. The current game/voice preset matches broad UDP port ranges (7000–8000, 50000–65000, 3478, and 6112–6119) on forwarded traffic; it does not identify an app and may mark unrelated traffic. The Wi-Fi driver, carrier, and remote network can ignore or rewrite it. It does not reserve airtime or guarantee priority."
private val ingressHelp = "Ingress means packets arriving at an interface; ordinary qdiscs schedule egress packets leaving it. Linux IFB plus ingress redirect can approximate receive shaping, but the live Android tether/WAN interfaces already have clsact hooks used by Android's networking stack. Adding a competing redirect can break tether offload or packet forwarding, so this app reports ingress support but deliberately does not install an RX redirect."
private val simpleQdiscKinds = setOf("fq", "fq_codel")
private val defaultQdiscKinds = setOf("fq", "fq_codel", "cake", "pie")

@Composable
fun PacketOptimizerScreen() {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(PacketOptimizerStatus()) }
    var interfaces by remember { mutableStateOf<List<InterfaceDetail>>(emptyList()) }
    var clients by remember { mutableStateOf<List<HotspotClient>>(emptyList()) }
    var scanError by remember { mutableStateOf("") }
    var latencyResult by remember { mutableStateOf<LatencyProbeResult?>(null) }
    var loading by remember { mutableStateOf(true) }
    var busyAction by remember { mutableStateOf("") }
    var actionMessage by remember { mutableStateOf("") }
    var selectedTab by remember { mutableIntStateOf(0) }
    var helpTopic by remember { mutableStateOf<Pair<String, String>?>(null) }
    var mtuInterface by remember { mutableStateOf<InterfaceDetail?>(null) }
    var mtuValue by remember { mutableStateOf("") }
    var fqCodelInterface by remember { mutableStateOf<String?>(null) }
    var fqLimit by remember { mutableStateOf("10240") }
    var fqFlows by remember { mutableStateOf("1024") }
    var fqTarget by remember { mutableStateOf("5") }
    var fqInterval by remember { mutableStateOf("100") }
    var fqQuantum by remember { mutableStateOf("1514") }
    var fqEcn by remember { mutableStateOf(true) }
    var htbInterface by remember { mutableStateOf<String?>(null) }
    var htbRate by remember { mutableStateOf("20") }
    var htbBurst by remember { mutableStateOf("64") }
    var socketDialog by remember { mutableStateOf(false) }
    var socketError by remember { mutableStateOf("") }
    var socketFields by remember { mutableStateOf(List(13) { "" }) }
    var advancedQdiscInterface by remember { mutableStateOf<String?>(null) }
    var advancedQdiscKind by remember { mutableStateOf("cake") }
    var advancedQdiscOptions by remember { mutableStateOf("") }
    var tcRuleDialog by remember { mutableStateOf(false) }
    var tcRuleInterface by remember { mutableStateOf("") }
    var tcRuleDirection by remember { mutableStateOf("egress") }
    var tcRuleProtocol by remember { mutableStateOf("ip") }
    var tcRuleClassifier by remember { mutableStateOf("flower") }
    var tcRuleMatches by remember { mutableStateOf("ip_proto udp dst_port 3074") }
    var tcRuleActions by remember { mutableStateOf("skbedit priority 1") }
    var tcRuleAcknowledged by remember { mutableStateOf(false) }
    var rndisDialog by remember { mutableStateOf(false) }
    var rndisDl by remember { mutableStateOf("4") }
    var rndisUl by remember { mutableStateOf("4") }
    var rndisGso by remember { mutableStateOf(true) }
    var rndisWake by remember { mutableStateOf("32") }
    var rndisQmult by remember { mutableStateOf("30") }
    var transportDialog by remember { mutableStateOf(false) }
    var transportTfo by remember { mutableStateOf("3") }
    var transportSsai by remember { mutableStateOf(false) }
    var transportNotsent by remember { mutableStateOf("131072") }
    var transportBudget by remember { mutableStateOf("1200") }
    var transportBudgetUsecs by remember { mutableStateOf("8000") }
    var transportRfe by remember { mutableStateOf("32768") }
    var transportBusyRead by remember { mutableStateOf("0") }
    var transportBusyPoll by remember { mutableStateOf("0") }

    suspend fun loadState() {
        status = PacketOptimizerManager.getStatus()
        val scan = NetMgr.getDetailedInterfaceScan()
        interfaces = scan.interfaces
        scanError = scan.error.orEmpty()
        clients = runCatching { WifiMgr.getHotspotClients() }.getOrDefault(emptyList())
    }

    fun refresh() {
        if (loading || busyAction.isNotBlank()) return
        scope.launch {
            loading = true
            try {
                loadState()
            } catch (error: Exception) {
                actionMessage = "Could not refresh live packet state: ${error.message ?: "unknown error"}"
            } finally {
                loading = false
            }
        }
    }

    fun runAction(label: String, operation: suspend () -> String) {
        if (busyAction.isNotBlank()) return
        scope.launch {
            busyAction = label
            try {
                actionMessage = operation()
                loadState()
            } catch (error: Exception) {
                actionMessage = "${error.message ?: "Operation failed"}"
            } finally {
                busyAction = ""
            }
        }
    }

    LaunchedEffect(Unit) {
        try {
            loadState()
        } catch (error: Exception) {
            actionMessage = "Could not read live packet state: ${error.message ?: "unknown error"}"
        } finally {
            loading = false
        }
    }

    val packetInterfaces = interfaces.filter { iface ->
        iface.name != "lo" && iface.name != "dummy0" && iface.name !in setOf("ifb0", "ifb1") &&
            (iface.isUp || iface.name in setOf("swlan0", "rndis0", "eth0", "usb0", "rmnet0", "v4-rmnet0"))
    }
    val queueByName = status.interfaceQueueDisciplines.associateBy { it.interfaceName }

    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Packet & QoS", style = MaterialTheme.typography.titleLarge, color = TextPrimary, fontWeight = FontWeight.Bold)
                Text("Live kernel state · refresh is manual · no background polling", style = MaterialTheme.typography.labelSmall, color = TextSecondary)
            }
            IconButton(onClick = { refresh() }, enabled = !loading && busyAction.isBlank()) {
                if (loading) CircularProgressIndicator(Modifier.size(18.dp), color = AccentCyan, strokeWidth = 2.dp)
                else Icon(Icons.Filled.Refresh, contentDescription = "Refresh packet and QoS state", tint = AccentCyan)
            }
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PacketMetric("TX scheduler", status.defaultQueueDiscipline, AccentCyan, Modifier.weight(1f))
            PacketMetric("TCP control", status.currentCongestionControl.uppercase(), AccentPurple, Modifier.weight(1f))
            PacketMetric("RX shaping", if (status.androidManagedClsactInterfaces.isEmpty()) "Not applied" else "Android-owned", Warning, Modifier.weight(1f))
        }
        if (!status.companionServiceInstalled) {
            Text("Compatible companion v1.43+ (override-safe AQM + RNDIS/qmult/transport + 16-vector stealth persistence) is not active (installed: ${status.companionVersion}). Update the module and reboot before applying persistent qdisc, RNDIS, or transport profiles. TC filter rules apply live but may not survive reboot.", color = Warning, style = MaterialTheme.typography.labelSmall)
        }

        ScrollableTabRow(selectedTabIndex = selectedTab, edgePadding = 0.dp, containerColor = DarkBg, contentColor = AccentCyan) {
            listOf("Overview", "Queues", "Packet fields", "Transport").forEachIndexed { index, title ->
                Tab(selected = selectedTab == index, onClick = { selectedTab = index }, text = { Text(title, maxLines = 1) })
            }
        }

        when (selectedTab) {
            0 -> {
                PacketSection(
                    title = "Packet direction and ownership",
                    subtitle = "Different controls apply at different points in the path.",
                    help = "RX is traffic received by an interface; TX is traffic sent by it. A normal qdisc is an egress scheduler. Interface RX error/drop counters are driver/kernel statistics and are not the same as a qdisc drop or end-to-end loss. Android's tethering BPF and clsact hooks own parts of the live datapath."
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DirectionCard("INCOMING · RX", "Receive counters are visible. Receive shaping is intentionally disabled while Android owns clsact/BPF hooks.", BlueAccent, Modifier.weight(1f))
                        DirectionCard("OUTGOING · TX", "FQ-CoDel/HTB schedule packets leaving the selected interface; choose the interface matching the direction you want to limit.", Success, Modifier.weight(1f))
                    }
                    Spacer(Modifier.height(8.dp))
                    Text(
                        if (status.ingressRedirectKernelSupported) "Kernel has ingress, IFB, and mirred support. Android currently attaches clsact to: ${status.androidManagedClsactInterfaces.ifEmpty { listOf("none of the inspected links") }.joinToString()} ." else "This running kernel does not report the complete ingress + IFB + mirred feature set.",
                        style = MaterialTheme.typography.bodySmall,
                        color = TextSecondary
                    )
                    Text(ingressHelp, style = MaterialTheme.typography.labelSmall, color = Warning)
                }

                PacketSection(
                    title = "Live interface counters",
                    subtitle = "Counters are cumulative since the interface was created/reset; refresh manually.",
                    help = "RX means receive at the phone, TX means transmit from the phone. Errors and drops are raw kernel/driver counters, not packet-loss percentages. A qdisc's own drops are shown separately in the queue inspector."
                ) {
                    if (packetInterfaces.isEmpty()) {
                        Text(scanError.ifBlank { "No relevant live interfaces were returned." }, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    packetInterfaces.forEach { iface ->
                        InterfaceTrafficRow(iface, queueByName[iface.name]?.summary().orEmpty())
                    }
                }

                PacketSection(
                    title = "Reference reachability probe",
                    subtitle = "Three ICMP pings to 1.1.1.1; this is not a game UDP test.",
                    help = "This is a short ICMP reachability sample. Hosts or networks may rate-limit ICMP. It cannot diagnose game-server UDP loss, Wi-Fi retries, or modem-side loss. Use the game's network telemetry or a controlled UDP endpoint for that."
                ) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Latency: ${latencyResult?.takeIf { it.pingMs >= 0 }?.let { "${it.pingMs} ms" } ?: "—"}", color = TextPrimary)
                            Text("Jitter: ${latencyResult?.takeIf { it.jitterMs >= 0 }?.let { "±${it.jitterMs} ms" } ?: "—"} · Loss: ${latencyResult?.takeIf { it.lossPercent >= 0 }?.let { "${it.lossPercent}%" } ?: "—"}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        }
                        Button(enabled = busyAction.isBlank(), onClick = {
                            runAction("icmp") { latencyResult = PacketOptimizerManager.runLatencyTest(); "ICMP probe complete. This does not measure game UDP loss." }
                        }) { Text(if (busyAction == "icmp") "Probing…" else "Test ping") }
                    }
                    latencyResult?.rawOutput?.takeIf { it.isNotBlank() }?.let { Text(it, color = TextSecondary, style = MaterialTheme.typography.labelSmall) }
                }
            }

            1 -> {
                PacketSection(
                    title = "New-interface default scheduler",
                    subtitle = "Changes the kernel default for newly created queues only.",
                    help = "The default qdisc is applied when a new interface queue is initialized. It does not change existing interfaces. Android services or drivers can replace a qdisc later. Keep the live default unless you have measurements from the exact link/workload."
                ) {
                    Text("Live default: ${status.defaultQueueDiscipline}", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        status.availableQueueDisciplines.filter { it in defaultQdiscKinds }.forEach { kind ->
                            QdiscChoice(kind, status.defaultQueueDiscipline == kind, busyAction.isBlank(), {
                                runAction("default-qdisc") { PacketOptimizerManager.setDefaultQueueDiscipline(kind) }
                            }, { helpTopic = it })
                        }
                    }
                    TextButton(enabled = busyAction.isBlank(), onClick = {
                        runAction("default-qdisc") { PacketOptimizerManager.restorePreviousDefaultQueueDiscipline() }
                    }) { Text("Restore previous default") }
                    if (status.cakeKernelCompiled && "cake" !in status.availableQueueDisciplines) {
                        Text("CAKE is compiled into the running kernel, but the installed tc command does not recognize the CAKE qdisc; it is hidden rather than shown as usable.", color = Warning, style = MaterialTheme.typography.bodySmall)
                    }
                    if (!status.tbfSupported) {
                        Text("TBF is unavailable in the running kernel config. The source defconfig enabling TBF does not prove this booted image includes it.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                }

                PacketSection(
                    title = "Per-interface egress queues",
                    subtitle = "A qdisc schedules TX, not RX.",
                    help = "Changing a qdisc can reset queued packets and Android may later recreate it. On an mq root the app changes each visible TX queue leaf and preserves the mq root. An HTB shaper is available only on non-multiqueue roots in this implementation."
                ) {
                    if (status.interfaceQueueDisciplines.isEmpty()) Text("No inspected interface qdiscs are available.", color = TextSecondary)
                    status.interfaceQueueDisciplines.forEach { queue ->
                        val iface = interfaces.firstOrNull { it.name == queue.interfaceName }
                        Surface(Modifier.fillMaxWidth().padding(vertical = 4.dp), color = DarkPanel, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, DarkCardBorder)) {
                            Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f)) {
                                        Text(queue.interfaceName, color = AccentCyan, fontWeight = FontWeight.Bold)
                                        Text("${iface?.roleDescription ?: "Interface role not reported"} · ${if (iface?.isUp == true) "link active" else "link not active"}", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                                    }
                                    if (queue.hasClsact) StatusPill("Android clsact", Warning)
                                }
                                Text("Active TX scheduler: ${queue.summary()}", color = TextPrimary, style = MaterialTheme.typography.bodySmall)
                                if (queue.fqCodelSpec.isNotBlank()) Text("Saved FQ-CoDel: ${queue.fqCodelSpec.replace(',', ' ')}", color = AccentCyan, style = MaterialTheme.typography.labelSmall)
                                if (queue.htbSpec.isNotBlank()) Text("Saved rate cap: ${queue.htbSpec.replace(',', ' ')} Mbps / KiB burst", color = AccentCyan, style = MaterialTheme.typography.labelSmall)
                                if (queue.customQdiscSpec.isNotBlank()) Text("Saved tc qdisc: ${queue.customQdiscSpec.replace(';', ' ')}", color = AccentCyan, style = MaterialTheme.typography.labelSmall)
                                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                                    status.availableQueueDisciplines.forEach { kind ->
                                        QdiscChoice(kind, queue.isUsing(kind), busyAction.isBlank() && !queue.isUsing(kind), {
                                            if (kind in simpleQdiscKinds) {
                                                runAction("${queue.interfaceName}:$kind") { PacketOptimizerManager.setInterfaceQueueDiscipline(queue.interfaceName, kind) }
                                            } else {
                                                advancedQdiscInterface = queue.interfaceName
                                                advancedQdiscKind = kind
                                                advancedQdiscOptions = advancedQdiscPreset(kind, iface?.mtu?.toIntOrNull() ?: 1500)
                                            }
                                        }, { helpTopic = it })
                                    }
                                    if ("fq_codel" in status.availableQueueDisciplines && queue.rootKind !in setOf("htb", "tbf")) {
                                        OutlinedButton(enabled = busyAction.isBlank(), onClick = {
                                            val saved = FqCodelOptions.decode(queue.fqCodelSpec) ?: FqCodelOptions(quantumBytes = (iface?.mtu?.toIntOrNull() ?: 1500) + 14)
                                            fqLimit = saved.limitPackets.toString()
                                            fqFlows = saved.flows.toString()
                                            fqTarget = saved.targetMs.toString()
                                            fqInterval = saved.intervalMs.toString()
                                            fqQuantum = saved.quantumBytes.toString()
                                            fqEcn = saved.ecn
                                            fqCodelInterface = queue.interfaceName
                                        }) { Text("Tune FQ-CoDel") }
                                    }
                                    if (status.htbSupported) {
                                        OutlinedButton(enabled = busyAction.isBlank() && queue.rootKind != "mq", onClick = {
                                            val saved = HtbShaperSettings.decode(queue.htbSpec) ?: HtbShaperSettings()
                                            htbRate = saved.rateMbps.toString()
                                            htbBurst = saved.burstKiB.toString()
                                            htbInterface = queue.interfaceName
                                        }) { Text(if (queue.rootKind == "htb") "Edit HTB cap" else "Rate cap") }
                                    }
                                    TextButton(enabled = busyAction.isBlank() && queue.rootKind != "mq", onClick = {
                                        runAction("${queue.interfaceName}:default") { PacketOptimizerManager.useSystemQueueDiscipline(queue.interfaceName) }
                                    }) { Text("System default") }
                                }
                                if (queue.rootKind == "mq") Text("HTB and root reset are disabled for mq to avoid replacing the driver's multiqueue root.", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                PacketSection("Incoming / RX shaping", "Kernel support is not the same as a safe Android integration.", ingressHelp) {
                    Text(
                        if (status.ingressRedirectKernelSupported) "Kernel capability: ingress qdisc + IFB + mirred are built. Live Android clsact hooks: ${status.androidManagedClsactInterfaces.ifEmpty { listOf("none on inspected interfaces") }.joinToString()}." else "Kernel capability: the full ingress + IFB + mirred path is not confirmed in the running image.",
                        color = TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text("RX redirect controls remain disabled: current Android tethering owns the datapath hooks. This avoids breaking native hotspot, USB tethering, or BPF offload.", color = Warning, style = MaterialTheme.typography.bodySmall)
                }

                PacketSection(
                    title = "USB RNDIS latency & batching",
                    subtitle = "DL=${status.rndisTuning.dlMaxPktPerXfer} · UL=${status.rndisTuning.ulMaxPktPerXfer} pkts/xfer · GSO=${if (status.rndisTuning.rndisGso) "on" else "off"} · wakeup=${status.rndisTuning.txWakeupThreshold} · qmult=${status.rndisTuning.qmult}",
                    help = "Controls usb_f_rndis packet aggregation and u_ether GSO/wakeup/qmult thresholds on USB tethering. Lowering DL/UL packets per transfer from 16 to 4 (or 1) reduces USB batching jitter for gaming and voice audio at a modest peak-throughput tradeoff. Raising qmult from 30 to 64 adds TX ring headroom against heavy-load bursts. Saved to /data/adb/galaxy_suite_companion/rndis_tuning for companion v1.43+ persistence."
                ) {
                    if (!status.rndisParamsAvailable) {
                        Text("USB RNDIS module parameters were not exposed by this kernel.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    } else {
                        Text(
                            if (status.rndisOverrideSaved) "Saved persistent override active." else "Using companion module default (4/4 low-jitter).",
                            color = if (status.rndisOverrideSaved) AccentCyan else TextSecondary,
                            style = MaterialTheme.typography.labelSmall
                        )
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            listOf(
                                Triple("1/1 Ultra-low", RndisTuningSettings(1, 1, false, 16, 30), "1 packet/xfer, GSO off, wakeup 16, qmult 30 — minimum USB batching jitter, lower max Mbps."),
                                Triple("4/4 Gaming", RndisTuningSettings(4, 4, true, 4, 64), "4 packets/xfer, GSO on, wakeup 4, qmult 64 — low-jitter + burst headroom against heavy-load TX drops."),
                                Triple("16/16 Max Mbps", RndisTuningSettings(16, 16, true, 32, 64), "16 packets/xfer, GSO on, wakeup 32, qmult 64 — highest bulk throughput, slightly higher burst latency.")
                            ).forEach { (label, preset, desc) ->
                                QdiscChoice(label, status.rndisTuning == preset, busyAction.isBlank(), {
                                    runAction("rndis-preset") { PacketOptimizerManager.applyRndisTuning(preset) }
                                }, { helpTopic = label to desc })
                            }
                        }
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(enabled = busyAction.isBlank(), onClick = {
                                rndisDl = status.rndisTuning.dlMaxPktPerXfer.toString()
                                rndisUl = status.rndisTuning.ulMaxPktPerXfer.toString()
                                rndisGso = status.rndisTuning.rndisGso
                                rndisWake = status.rndisTuning.txWakeupThreshold.toString()
                                rndisQmult = status.rndisTuning.qmult.toString()
                                rndisDialog = true
                            }) { Text("Custom RNDIS") }
                            TextButton(enabled = busyAction.isBlank(), onClick = {
                                runAction("rndis-reset") { PacketOptimizerManager.resetRndisTuning() }
                            }) { Text("Reset (4/4)") }
                        }
                    }
                }
            }

            2 -> {
                PacketSection("Interface packet size · MTU", "Edit the actual live interface, not a fixed hotspot preset.", mtuHelp) {
                    packetInterfaces.forEach { iface ->
                        Surface(Modifier.fillMaxWidth().padding(vertical = 3.dp), color = DarkPanel, shape = RoundedCornerShape(9.dp)) {
                            Row(Modifier.fillMaxWidth().padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                                Column(Modifier.weight(1f)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Text(iface.name, color = TextPrimary, fontWeight = FontWeight.SemiBold)
                                        Spacer(Modifier.width(4.dp))
                                        PacketInfoButton("MTU · ${iface.name}", mtuHelp) { helpTopic = it }
                                    }
                                    Text("${iface.role.title} · ${iface.mtu} bytes · ${iface.state}", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                                    Text("RX ${iface.rxPackets} pkts / ${iface.rxErrors} err / ${iface.rxDropped} drop · TX ${iface.txPackets} pkts / ${iface.txErrors} err / ${iface.txDropped} drop", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                                }
                                TextButton(enabled = busyAction.isBlank(), onClick = { mtuInterface = iface; mtuValue = iface.mtu }) { Text("Edit MTU") }
                            }
                        }
                    }
                }

                PacketSection("TCP MSS for forwarded traffic", "Auto path-MTU clamping is preferred over fixed guesses.", mssHelp) {
                    Text("Current: ${if (status.tcpMssAutoClamp) "Auto PMTU" else if (status.tcpMssClamp > 0) "Fixed ${status.tcpMssClamp} bytes" else "No app-owned MSS rule"}", color = TextPrimary)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(0 to "Auto PMTU", 1332 to "1332", 1360 to "1360", 1400 to "1400").forEach { (mss, label) ->
                            QdiscChoice(label, if (mss == 0) status.tcpMssAutoClamp else status.tcpMssClamp == mss, busyAction.isBlank(), {
                                runAction("mss") { PacketOptimizerManager.setMssClamping(mss, mss == 0) }
                            }, { helpTopic = "TCP MSS · $label" to mssHelp })
                        }
                        TextButton(enabled = busyAction.isBlank() && (status.tcpMssClamp > 0 || status.tcpMssAutoClamp), onClick = {
                            runAction("mss") { PacketOptimizerManager.setMssClampingEnabled(false) }
                        }) { Text("Remove app rule") }
                    }
                }

                PacketSection("IP traffic-class bits · DSCP", "Marking is best-effort; it is not a queue or bandwidth reservation.", dscpHelp) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Game / voice UDP preset", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                            Text("Current state: ${if (status.valorantQosActive) "enabled" else "disabled"}", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                        PacketInfoButton("Game/voice DSCP preset", dscpHelp) { helpTopic = it }
                        Switch(checked = status.valorantQosActive, enabled = busyAction.isBlank(), onCheckedChange = { enable ->
                            runAction("dscp") { PacketOptimizerManager.applyValorantOptimization(enable) }
                        })
                    }
                    Text("The preset only marks matching forwarded UDP packets. It does not change socket priority or guarantee that the hotspot/carrier honors DSCP.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                }

                PacketSection("TCP ECN negotiation", "Current mode ${status.tcpEcnMode} · recommended baseline on this device: 2.", "ECN marks congestion without dropping some TCP packets when both endpoints and the network support it. This setting affects TCP only, not game UDP. Mode 0 disables ECN; mode 1 requests ECN on new connections; mode 2 accepts ECN when the peer requests it. Keep 2 unless a specific path has a demonstrated compatibility issue.") {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf(0 to "Off", 1 to "Enable", 2 to "Accept (recommended)").forEach { (mode, label) ->
                            QdiscChoice(label, status.tcpEcnMode == mode, busyAction.isBlank(), {
                                runAction("tcp-ecn") { PacketOptimizerManager.setTcpEcnMode(mode) }
                            }, { helpTopic = "TCP ECN · $label" to "Mode 0 disables TCP ECN. Mode 1 offers ECN in new outgoing TCP handshakes. Mode 2 (the live device default) accepts ECN when requested by the peer. It has no effect on UDP and is not an IP-wide arbitrary header editor. Keep mode 2 as the normal baseline; use Off only to troubleshoot a proven compatibility problem." })
                        }
                    }
                }

                PacketSection("Connected hotspot client marking", "Client list is read only; marking changes only the app-owned mangle chain.", "VIP marking applies DSCP EF to packets matching the selected client's IP and optional MAC. It is still only a QoS hint; it cannot guarantee airtime, avoid carrier congestion, or prioritize the remote server.") {
                    if (clients.isEmpty()) Text("No hotspot clients are currently reported by Android.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    clients.forEach { client ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(client.hostname, color = if (client.isVipGaming) Warning else TextPrimary, fontWeight = FontWeight.SemiBold)
                                Text("${client.ip} · ${client.mac} · ${client.vendor}", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                            }
                            PacketInfoButton("VIP DSCP · ${client.hostname}", "Marks matching forwarded traffic from/to this client with DSCP EF. This is a hint only; upstream devices may ignore it.") { helpTopic = it }
                            Button(enabled = busyAction.isBlank(), onClick = {
                                runAction("vip") { PacketOptimizerManager.setVipDevice(client.ip, client.mac, !client.isVipGaming) }
                            }) { Text(if (client.isVipGaming) "Remove VIP" else "Mark VIP") }
                        }
                    }
                }

                PacketSection("Other packet-header fields", "Protocol-stack fields are not arbitrary per-packet app controls.", "TTL/hop limit, IP fragmentation fields, TCP sequence/acknowledgement numbers and flags, UDP/TCP checksums, and IPv6 flow labels are generated and maintained by Android's protocol stack or explicitly owned by the module. Editing these globally from a QoS screen can break routing, checksums, PMTU, or another module's rules. This tab exposes supported policy-level controls (DSCP, TCP ECN, MTU, MSS, queues) instead of pretending every header field is a safe tuning knob.") {
                    Text("Exposed here: MTU, TCP MSS, DSCP marking, and TCP ECN. Not exposed: arbitrary header rewriting, IP/TCP/UDP checksum edits, fragmentation bits, TCP sequence/flags, or per-packet payload size.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                }

                PacketSection(
                    title = "Live TC classifiers and actions",
                    subtitle = "Kernel and tc must both support each item.",
                    help = "These are the classifiers and actions detected from the booted kernel configuration and the active tc frontend. The rule builder attaches one app-owned filter per interface/direction at a reserved preference; it never flushes clsact or replaces Android's other filters. Incoming rules can still interact with Android tethering/BPF, so use ingress only when you understand the path."
                ) {
                    Text("Classifiers", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        status.availableTcClassifiers.forEach { classifier ->
                            CapabilityChip(classifier, classifierDescription(classifier)) { helpTopic = it }
                        }
                    }
                    Text("Actions", color = TextPrimary, fontWeight = FontWeight.SemiBold)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        status.availableTcActions.forEach { action ->
                            CapabilityChip(action, actionDescription(action)) { helpTopic = it }
                        }
                    }
                    Text("TCP algorithms: ${status.availableCongestionControls.joinToString().uppercase()} · active ${status.currentCongestionControl.uppercase()}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    Button(
                        enabled = busyAction.isBlank() && status.availableTcClassifiers.isNotEmpty() && status.availableTcActions.isNotEmpty() && packetInterfaces.isNotEmpty(),
                        onClick = {
                            if (tcRuleInterface.isBlank()) tcRuleInterface = packetInterfaces.firstOrNull()?.name.orEmpty()
                            if (tcRuleClassifier !in status.availableTcClassifiers) tcRuleClassifier = status.availableTcClassifiers.firstOrNull().orEmpty()
                            tcRuleDialog = true
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) { Text("Build an advanced TC flow rule") }
                    Text("DSCP uses the app-owned firewall chains above. TC rules are for expert classification/actions such as flower matches, skb priority, pedit/checksum, or explicit GACT behavior.", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                }
            }

            else -> {
                PacketSection("TCP congestion control", "Current algorithm: ${status.currentCongestionControl.uppercase()} · affects TCP, not UDP.", "Congestion control changes how TCP adapts its sending rate to loss, delay, and acknowledgements. The selected algorithm generally affects newly created TCP connections; it is not a link scheduler. Keep the current algorithm unless measured tests show a consistent improvement on this carrier/path.") {
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        status.availableCongestionControls.forEach { algorithm ->
                            QdiscChoice(algorithm.uppercase(), status.currentCongestionControl == algorithm, busyAction.isBlank(), {
                                runAction("congestion") { PacketOptimizerManager.setTcpCongestionControl(algorithm) }
                            }, { helpTopic = "TCP congestion control · ${algorithm.uppercase()}" to "${algorithm.uppercase()} is a TCP congestion-control algorithm available in the running kernel. It affects TCP rate adaptation, not UDP games, Wi-Fi airtime, or modem radio scheduling. The current live default is ${status.currentCongestionControl.uppercase()}; compare sustained RTT, throughput, and loss on the same path before switching." })
                        }
                    }
                }

                PacketSection("TCP auto-corking", "Live value: ${if (status.autocorkingDisabled) "off" else "on"}.", "tcp_autocorking can coalesce adjacent small TCP writes before transmission. It can trade latency for efficiency depending on workload. In this active M326B kernel source the built-in default is off; keep the live value unless a controlled TCP workload demonstrates a reason to change it. It does not tune UDP.") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Enable TCP auto-corking", color = TextPrimary)
                            Text("Current sysctl: ${if (status.autocorkingDisabled) 0 else 1}", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                        PacketInfoButton("TCP auto-corking", "When enabled, TCP can combine small writes to reduce packet overhead; this may add delay in some workloads. The live device reports 0, and the checked-out kernel source initializes it to 0. Recommended baseline: leave disabled unless measurements justify a change.") { helpTopic = it }
                        Switch(checked = !status.autocorkingDisabled, enabled = busyAction.isBlank(), onCheckedChange = { enabled ->
                            runAction("autocorking") { PacketOptimizerManager.setTcpAutoCorking(!enabled) }
                        })
                    }
                }

                PacketSection("TCP keepalive", "Currently ${if (status.websocketKeepaliveActive) "using the app profile" else "at the live system value"}.", "The keepalive profile changes the system TCP keepalive time, interval, and probe count. It affects only sockets whose applications enabled SO_KEEPALIVE; it does not create keepalives for every connection and does not affect UDP/WebRTC media. Short intervals can increase wakeups and radio use. Previous values are saved and can be restored.") {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("Short TCP keepalive profile", color = TextPrimary)
                            Text("Live keepalive time: ${status.liveKeepaliveTimeSeconds} s", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                        PacketInfoButton("TCP keepalive profile", "Uses 60 s time, 10 s interval, and 5 probes, but only applications with SO_KEEPALIVE use these defaults. This can wake the modem more often. Disable to restore saved values.") { helpTopic = it }
                        Switch(checked = status.websocketKeepaliveActive, enabled = busyAction.isBlank(), onCheckedChange = { enable ->
                            runAction("keepalive") { PacketOptimizerManager.setWebSocketOptimization(enable) }
                        })
                    }
                }

                PacketSection("Socket memory and receive backlog", "Values are global ceilings/defaults, not per-packet sizes.", "Socket buffers hold data for sockets and may consume substantial RAM. Larger values can prevent some local socket-buffer drops but can also hide congestion and increase memory use/latency. netdev_max_backlog queues packets waiting for protocol processing; raising it can increase delay instead of fixing radio loss. Recommended baseline: keep the current vendor/kernel values and change only with evidence of socket/softnet drops.") {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("Core receive default/max: ${status.rmemDefault} / ${status.rmemMax} bytes", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        Text("Core transmit default/max: ${status.wmemDefault} / ${status.wmemMax} bytes", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        Text("TCP receive min/default/max: ${status.tcpRmem} bytes", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        Text("TCP transmit min/default/max: ${status.tcpWmem} bytes", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        Text("UDP minimum RX/TX: ${status.udpRmemMin} / ${status.udpWmemMin} bytes · netdev_max_backlog: ${status.netdevMaxBacklog} packets", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = busyAction.isBlank(), onClick = {
                            socketFields = listOf(
                                status.rmemDefault, status.rmemMax, status.wmemDefault, status.wmemMax,
                                status.udpRmemMin, status.udpWmemMin,
                                *parseTriplet(status.tcpRmem, listOf(4096, 1048576, 67108864)).toTypedArray(),
                                *parseTriplet(status.tcpWmem, listOf(4096, 1048576, 67108864)).toTypedArray(),
                                status.netdevMaxBacklog
                            ).map { it.toString() }
                            socketError = ""
                            socketDialog = true
                        }) { Text("Edit global values") }
                        if (status.socketTuningSnapshotAvailable) {
                            OutlinedButton(enabled = busyAction.isBlank(), onClick = {
                                runAction("socket-restore") { PacketOptimizerManager.setUdpBufferOptimization(false) }
                            }) { Text("Restore saved values") }
                        }
                    }
                    if (status.tcpLowLatencyActive) {
                        Text("tcp_low_latency currently reads 1, but this kernel source only exposes the sysctl and does not consume it in the TCP packet path; it is not presented as a performance switch.", color = Warning, style = MaterialTheme.typography.labelSmall)
                    }
                }

                PacketSection(
                    title = "TCP Fast Open, softirq budget & busy poll",
                    subtitle = if (status.transportOverrideSaved) "Saved persistent override active" else "Live system values",
                    help = "Controls verified SM-M326B sysctls: tcp_fastopen (0–3), tcp_slow_start_after_idle (0/1), tcp_notsent_lowat (bytes), netdev_budget / netdev_budget_usecs (softirq processing budget), rps_sock_flow_entries (RFS table size), and busy_read / busy_poll (µs; keep 0 unless benchmarking CPU vs latency trade-offs). Companion v1.43+ respects saved transport.override values."
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text("tcp_fastopen: ${status.transportTuning.tcpFastOpen} · slow_start_after_idle: ${if (status.transportTuning.tcpSlowStartAfterIdle) 1 else 0} · notsent_lowat: ${status.transportTuning.tcpNotsentLowat} B", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        Text("netdev_budget: ${status.transportTuning.netdevBudget} pkts / ${status.transportTuning.netdevBudgetUsecs} µs · rps_sock_flow_entries: ${status.transportTuning.rpsSockFlowEntries}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                        Text("busy_read: ${status.transportTuning.busyRead} µs · busy_poll: ${status.transportTuning.busyPoll} µs", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(enabled = busyAction.isBlank(), onClick = {
                            transportTfo = status.transportTuning.tcpFastOpen.toString()
                            transportSsai = status.transportTuning.tcpSlowStartAfterIdle
                            transportNotsent = status.transportTuning.tcpNotsentLowat.toString()
                            transportBudget = status.transportTuning.netdevBudget.toString()
                            transportBudgetUsecs = status.transportTuning.netdevBudgetUsecs.toString()
                            transportRfe = status.transportTuning.rpsSockFlowEntries.toString()
                            transportBusyRead = status.transportTuning.busyRead.toString()
                            transportBusyPoll = status.transportTuning.busyPoll.toString()
                            transportDialog = true
                        }) { Text("Edit transport tuning") }
                        if (status.transportOverrideSaved) {
                            OutlinedButton(enabled = busyAction.isBlank(), onClick = {
                                runAction("transport-reset") { PacketOptimizerManager.resetTransportTuning() }
                            }) { Text("Restore saved") }
                        }
                    }
                }

                PacketSection("Reset app-managed packet changes", "Removes only app-owned QoS/MSS rules and saved queue overrides.", "Reset removes the app's GNM DSCP/MSS chains, saved qdisc overrides, and restores socket/keepalive/default-qdisc values when a snapshot exists. It does not reset Android-owned routes, tethering, modem settings, or unrelated firewall rules.") {
                    OutlinedButton(enabled = busyAction.isBlank(), onClick = {
                        runAction("reset") { PacketOptimizerManager.resetAllToStock() }
                    }, modifier = Modifier.fillMaxWidth()) { Text("Reset app-managed packet changes") }
                }
            }
        }

        if (actionMessage.isNotBlank()) {
            PacketSection("Last action", "Results are refreshed from the live device after each change.", "Action output comes from the root command and a follow-up live-state read. A success message means the requested setting was accepted/read back; Android or the driver can later replace interface-owned settings.") {
                Text(actionMessage, color = if (actionMessage.contains("failed", true) || actionMessage.contains("could not", true) || actionMessage.contains("rejected", true)) Warning else TextSecondary, style = MaterialTheme.typography.bodySmall)
            }
        }
    }

    helpTopic?.let { (title, body) -> PacketInfoDialog(title, body) { helpTopic = null } }

    mtuInterface?.let { iface ->
        val tetherLink = iface.name in setOf("eth0", "eth1", "usb0", "rndis0", "swlan0", "ap0")
        AlertDialog(
            onDismissRequest = { if (busyAction.isBlank()) mtuInterface = null },
            title = { Text("MTU · ${iface.name}") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Live MTU: ${iface.mtu} bytes. ${if (tetherLink) "Safe app range: 1280–1500." else "Requested range: 576–9000; the driver can impose a narrower range."}", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("MTU in bytes", modifier = Modifier.weight(1f), color = TextPrimary)
                        PacketInfoButton("MTU · ${iface.name}", mtuHelp) { helpTopic = it }
                    }
                    OutlinedTextField(mtuValue, { mtuValue = it.filter(Char::isDigit).take(5) }, label = { Text("MTU") }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true)
                    Text("Recommended: keep the current value unless end-to-end path-MTU testing shows a repeatable problem. The app verifies the live readback; Android may restore its owned setting later.", color = Warning, style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = {
                TextButton(enabled = busyAction.isBlank(), onClick = {
                    val value = mtuValue.toIntOrNull()
                    val minimum = if (tetherLink) 1280 else 576
                    val maximum = if (tetherLink) 1500 else 9000
                    if (value == null || value !in minimum..maximum) actionMessage = "MTU must be between $minimum and $maximum bytes for ${iface.name}."
                    else {
                        runAction("mtu:${iface.name}") { PacketOptimizerManager.setInterfaceMtu(iface.name, value) }
                        mtuInterface = null
                    }
                }) { Text("Apply and verify") }
            },
            dismissButton = { TextButton(enabled = busyAction.isBlank(), onClick = { mtuInterface = null }) { Text("Cancel") } }
        )
    }

    fqCodelInterface?.let { iface ->
        AlertDialog(
            onDismissRequest = { if (busyAction.isBlank()) fqCodelInterface = null },
            title = { Text("FQ-CoDel · $iface") },
            text = {
                Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Applies to outgoing packets and selects FQ-CoDel on the target queue. On an mq link, the same settings are applied to each visible TX queue. Values are prefilled from the live qdisc where available.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    OutlinedButton(onClick = {
                        fqLimit = "1024"
                        fqFlows = "1024"
                        fqTarget = "3"
                        fqInterval = "40"
                        fqQuantum = if (iface.startsWith("rmnet")) "1400" else "1514"
                        fqEcn = false
                    }, modifier = Modifier.fillMaxWidth()) { Text("Apply Low-Jitter Gaming preset (3ms / 40ms / noecn)") }
                    PacketNumericField("Queue limit (packets)", fqLimit, { fqLimit = it }, "64–100000 packets. Smaller limits bound queued delay but may drop bursts sooner. Recommended baseline: 1024 for low-jitter gaming, 10240 for bulk.") { helpTopic = it }
                    PacketNumericField("Flow buckets", fqFlows, { fqFlows = it }, "16–65536 flow buckets. More buckets use more memory; the common default is 1024.") { helpTopic = it }
                    PacketNumericField("Target (ms)", fqTarget, { fqTarget = it }, "1–100 ms. CoDel tries to keep persistent queue delay near this target. The common default is 5 ms; too low can cause avoidable drops.") { helpTopic = it }
                    PacketNumericField("Interval (ms)", fqInterval, { fqInterval = it }, "10–10000 ms. CoDel's interval should reflect the path RTT; 100 ms is the usual default. Do not tune it from a single ping sample.") { helpTopic = it }
                    PacketNumericField("Quantum (bytes)", fqQuantum, { fqQuantum = it }, "256–65535 bytes per scheduling round. Typical baseline is near interface MTU + 14 bytes; on a 1500-byte link that is 1514.") { helpTopic = it }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text("ECN marking", color = TextPrimary)
                            Text("Mark capable flows instead of dropping at early congestion", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                        }
                        PacketInfoButton("FQ-CoDel ECN", "With ECN enabled, FQ-CoDel can mark ECN-capable packets at congestion instead of dropping them. Endpoints must negotiate ECN. Keep enabled unless a tested peer/path has an ECN compatibility issue.") { helpTopic = it }
                        Switch(checked = fqEcn, onCheckedChange = { fqEcn = it })
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = busyAction.isBlank(), onClick = {
                    val options = FqCodelOptions(fqLimit.toIntOrNull() ?: -1, fqFlows.toIntOrNull() ?: -1, fqTarget.toIntOrNull() ?: -1, fqInterval.toIntOrNull() ?: -1, fqQuantum.toIntOrNull() ?: -1, fqEcn)
                    val error = options.validationError()
                    if (error != null) actionMessage = error
                    else {
                        runAction("fq-codel:$iface") { PacketOptimizerManager.setFqCodelOptions(iface, options) }
                        fqCodelInterface = null
                    }
                }) { Text("Apply and save") }
            },
            dismissButton = { TextButton(enabled = busyAction.isBlank(), onClick = { fqCodelInterface = null }) { Text("Cancel") } }
        )
    }

    advancedQdiscInterface?.let { iface ->
        val qdiscHelp = advancedQdiscDescription(advancedQdiscKind)
        val isNetem = advancedQdiscKind == "netem"
        AlertDialog(
            onDismissRequest = { if (busyAction.isBlank()) advancedQdiscInterface = null },
            title = { Text("TC qdisc options · $advancedQdiscKind · $iface") },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (isNetem) "NETEM deliberately changes live traffic. Use only for a short test on a non-mq interface with no saved qdisc override; it is not persisted and reset is manual."
                        else "This replaces the selected interface's root qdisc and saves the exact validated tc options for companion reapply. Multiqueue roots are refused to protect driver queues.",
                        color = if (isNetem) Warning else TextSecondary,
                        style = MaterialTheme.typography.bodySmall
                    )
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("tc options for $advancedQdiscKind", color = TextPrimary, modifier = Modifier.weight(1f))
                        PacketInfoButton("$advancedQdiscKind options", qdiscHelp) { helpTopic = it }
                    }
                    OutlinedTextField(
                        value = advancedQdiscOptions,
                        onValueChange = { advancedQdiscOptions = it.take(512) },
                        label = { Text("Options (tc qdisc syntax)") },
                        placeholder = { Text(advancedQdiscPreset(advancedQdiscKind, 1500).ifBlank { "Enter options required by this qdisc" }) },
                        minLines = 2,
                        maxLines = 5,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text("Only option words/values are accepted; shell commands are rejected. The kernel/tc parser performs final validation. For NETEM, values intentionally add delay, jitter, loss, duplication, or reordering.", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = {
                TextButton(enabled = busyAction.isBlank(), onClick = {
                    val settings = AdvancedQdiscSettings(advancedQdiscKind, advancedQdiscOptions)
                    val error = settings.validationError(status.availableQueueDisciplines)
                    if (error != null) actionMessage = error
                    else {
                        runAction("qdisc:$iface:$advancedQdiscKind") { PacketOptimizerManager.applyAdvancedQdisc(iface, settings) }
                        advancedQdiscInterface = null
                    }
                }) { Text(if (isNetem) "Apply test impairment" else "Apply and save") }
            },
            dismissButton = { TextButton(enabled = busyAction.isBlank(), onClick = { advancedQdiscInterface = null }) { Text("Cancel") } }
        )
    }

    htbInterface?.let { iface ->
        AlertDialog(
            onDismissRequest = { if (busyAction.isBlank()) htbInterface = null },
            title = { Text("HTB egress rate cap · $iface") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("HTB replaces this non-mq interface's root qdisc and attaches FQ-CoDel below a single rate class. It shapes TX only; Android may recreate the interface/qdisc.", color = Warning, style = MaterialTheme.typography.bodySmall)
                    PacketNumericField("Rate (Mbps)", htbRate, { htbRate = it }, "1–1000 Mbps. Use only after measuring the actual link; a cap should normally be modestly below the tested bottleneck rate. No universal best rate exists.") { helpTopic = it }
                    PacketNumericField("Burst (KiB)", htbBurst, { htbBurst = it }, "4–4096 KiB. Larger bursts permit short bursts above the average rate but can increase latency. Keep small unless measurements show rate instability.") { helpTopic = it }
                    Text("This feature refuses mq roots to avoid removing the driver's multiqueue scheduler. It cannot shape incoming packets.", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = {
                TextButton(enabled = busyAction.isBlank(), onClick = {
                    val settings = HtbShaperSettings(htbRate.toIntOrNull() ?: -1, htbBurst.toIntOrNull() ?: -1)
                    val error = settings.validationError()
                    if (error != null) actionMessage = error
                    else {
                        runAction("htb:$iface") { PacketOptimizerManager.setHtbShaper(iface, settings) }
                        htbInterface = null
                    }
                }) { Text("Apply and save") }
            },
            dismissButton = { TextButton(enabled = busyAction.isBlank(), onClick = { htbInterface = null }) { Text("Cancel") } }
        )
    }

    if (socketDialog) {
        AlertDialog(
            onDismissRequest = { if (busyAction.isBlank()) socketDialog = false },
            title = { Text("Global socket and backlog tuning") },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("These are global system settings. Current live values were prefilled. Keep them unchanged unless counters show socket-buffer or softnet drops; increasing a queue can increase RAM use and latency.", color = Warning, style = MaterialTheme.typography.bodySmall)
                    val entries = listOf(
                        Triple(0, "Receive default (bytes)", "4096–268435456 bytes. Default receive buffer for sockets; not allocated for every socket at this size."),
                        Triple(1, "Receive maximum (bytes)", "4096–268435456 bytes. Upper bound for socket receive buffers; higher caps can consume substantial RAM."),
                        Triple(2, "Transmit default (bytes)", "4096–268435456 bytes. Default send buffer for sockets; larger values can add queued delay."),
                        Triple(3, "Transmit maximum (bytes)", "4096–268435456 bytes. Upper bound for socket send buffers; it is not the amount allocated to every socket."),
                        Triple(4, "UDP receive minimum (bytes)", "0–1048576 bytes. Minimum UDP receive memory used under system-wide pressure; increasing it can reserve more memory for UDP."),
                        Triple(5, "UDP transmit minimum (bytes)", "0–1048576 bytes. Minimum UDP send memory used under pressure; keep the live value unless UDP memory pressure is measured."),
                        Triple(6, "TCP receive minimum (bytes)", "4096–268435456 bytes. Minimum TCP receive autotuning value; must be no larger than default."),
                        Triple(7, "TCP receive default (bytes)", "4096–268435456 bytes. Starting TCP receive autotuning value; must be between minimum and maximum."),
                        Triple(8, "TCP receive maximum (bytes)", "4096–268435456 bytes. Maximum TCP receive autotuning value; large values can consume RAM on many connections."),
                        Triple(9, "TCP transmit minimum (bytes)", "4096–268435456 bytes. Minimum TCP send autotuning value; must be no larger than default."),
                        Triple(10, "TCP transmit default (bytes)", "4096–268435456 bytes. Starting TCP send autotuning value; must be between minimum and maximum."),
                        Triple(11, "TCP transmit maximum (bytes)", "4096–268435456 bytes. Maximum TCP send autotuning value; high values may create memory pressure."),
                        Triple(12, "Receive backlog (packets)", "1000–1000000 packets. Queue for packets waiting on protocol processing; higher values may add latency instead of fixing upstream loss.")
                    )
                    entries.forEach { (index, label, help) ->
                        PacketNumericField(label, socketFields.getOrElse(index) { "" }, { value ->
                            socketFields = socketFields.toMutableList().also { it[index] = value }
                        }, help) { helpTopic = it }
                    }
                    if (socketError.isNotBlank()) Text(socketError, color = Warning, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(enabled = busyAction.isBlank(), onClick = {
                    val values = socketFields.map { it.toIntOrNull() }
                    if (values.size != 13 || values.any { it == null }) socketError = "Enter a valid integer in every field."
                    else {
                        val n = values.map { it!! }
                        val settings = SocketTuningSettings(n[0], n[1], n[2], n[3], n[4], n[5], n.subList(6, 9), n.subList(9, 12), n[12])
                        socketError = settings.validationError().orEmpty()
                        if (socketError.isBlank()) {
                            runAction("socket-tuning") { PacketOptimizerManager.applySocketTuning(settings) }
                            socketDialog = false
                        }
                    }
                }) { Text("Apply and snapshot") }
            },
            dismissButton = { TextButton(enabled = busyAction.isBlank(), onClick = { socketDialog = false }) { Text("Cancel") } }
        )
    }

    if (tcRuleDialog) {
        val riskyTcAction = requiresAdvancedTcAcknowledgement(tcRuleActions)
        val matchFieldLabel = when (tcRuleClassifier) {
            "fw" -> "Firewall mark (decimal or 0xHEX)"
            "matchall", "cgroup" -> "Match arguments (leave blank)"
            "u32" -> "u32 match expression"
            "basic" -> "Extended-match expression"
            "bpf" -> "BPF object/program arguments"
            else -> "flower match keys"
        }
        val matchFieldPlaceholder = when (tcRuleClassifier) {
            "fw" -> "0x100"
            "matchall", "cgroup" -> "No arguments for this classifier"
            "u32" -> "match ip protocol 17 0xff"
            "basic" -> "Enter tc basic/ematch syntax"
            "bpf" -> "obj /path/program.o sec classifier"
            else -> "ip_proto udp dst_port 3074"
        }
        val matchFieldHelp = when (tcRuleClassifier) {
            "fw" -> "Enter exactly one existing skb firewall mark, decimal or hexadecimal. Android also uses packet marks for policy routing; do not invent a mark without checking mark ownership."
            "matchall" -> "This classifier matches every packet in the selected direction. Leave match arguments blank and use only an action intended for all traffic."
            "cgroup" -> "This classifier uses the socket's cgroup classid; it has no match arguments and is not a direct Android app selector. Configure cgroup classification separately before relying on it."
            "u32" -> "Use tc u32 syntax beginning with match. Example: match ip protocol 17 0xff. Offsets and masks can match unintended headers; prefer flower for ordinary IP/port rules."
            "basic" -> "Enter tc basic extended-match (ematch) syntax. This grammar is advanced; validate the exact expression against this device's tc help before applying."
            "bpf" -> "Enter tc BPF classifier arguments for an already available compatible program/object. The app does not compile, inspect, or approve BPF programs."
            else -> "For flower, enter tc flower keys without the word flower. Example: ip_proto udp dst_port 3074, or src_ip 192.168.1.20 ip_proto tcp dst_port 443."
        }
        val leadingAction = tcRuleActions.trim().split(Regex("\\s+")).firstOrNull().orEmpty()
        AlertDialog(
            onDismissRequest = { if (busyAction.isBlank()) tcRuleDialog = false },
            title = { Text("Advanced TC filter rule") },
            text = {
                Column(Modifier.heightIn(max = 600.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("One app-owned filter is installed per interface/direction at a reserved preference and handle. The builder accepts tc tokens only; it cannot run shell commands.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    Text("Interface", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        packetInterfaces.forEach { iface ->
                            FilterChip(selected = tcRuleInterface == iface.name, onClick = { tcRuleInterface = iface.name }, label = { Text(iface.name) })
                        }
                    }
                    Text("Direction", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf("egress" to "Outgoing", "ingress" to "Incoming").forEach { (value, label) ->
                            FilterChip(selected = tcRuleDirection == value, onClick = { tcRuleDirection = value }, label = { Text(label) })
                        }
                    }
                    if (tcRuleDirection == "ingress" && tcRuleInterface in status.androidManagedClsactInterfaces) {
                        Text("Android has a clsact hook on this interface. The app uses its own filter preference, but incoming actions can still interact with tethering/BPF.", color = Warning, style = MaterialTheme.typography.labelSmall)
                    }
                    Text("Protocol", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                    Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        listOf("ip" to "IPv4", "ip6" to "IPv6", "all" to "All").forEach { (value, label) ->
                            FilterChip(selected = tcRuleProtocol == value, onClick = { tcRuleProtocol = value }, label = { Text(label) })
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Classifier", color = TextPrimary, style = MaterialTheme.typography.labelLarge)
                        PacketInfoButton("$tcRuleClassifier classifier", classifierDescription(tcRuleClassifier)) { helpTopic = it }
                    }
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                        status.availableTcClassifiers.forEach { kind ->
                            FilterChip(selected = tcRuleClassifier == kind, onClick = {
                                tcRuleClassifier = kind
                                tcRuleMatches = when (kind) {
                                    "flower" -> "ip_proto udp dst_port 3074"
                                    "fw" -> "0x100"
                                    "matchall", "cgroup" -> ""
                                    "u32" -> "match ip protocol 17 0xff"
                                    else -> ""
                                }
                            }, label = { Text(kind) })
                        }
                    }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Match arguments", color = TextPrimary, modifier = Modifier.weight(1f))
                        PacketInfoButton(matchFieldLabel, matchFieldHelp) { helpTopic = it }
                    }
                    OutlinedTextField(tcRuleMatches, { tcRuleMatches = it.take(384) }, label = { Text(matchFieldLabel) }, placeholder = { Text(matchFieldPlaceholder) }, minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth())
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("Action expression", color = TextPrimary, modifier = Modifier.weight(1f))
                        PacketInfoButton("$leadingAction action", "${actionDescription(leadingAction)} Examples: skbedit priority 1; gact pass; pedit ex munge ip ttl set 64 pipe action csum ip4h; or gact drop. Chained actions must be supported by the kernel and tc frontend.") { helpTopic = it }
                    }
                    OutlinedTextField(tcRuleActions, { tcRuleActions = it.take(384); tcRuleAcknowledged = false }, label = { Text("Example: skbedit priority 1") }, minLines = 2, maxLines = 4, modifier = Modifier.fillMaxWidth())
                    if (riskyTcAction) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = tcRuleAcknowledged, onCheckedChange = { tcRuleAcknowledged = it })
                            Text("I understand this action can rewrite, redirect, or drop matching packets.", color = Warning, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    Text("Best starting point: egress + flower + a narrow UDP/TCP match + skbedit priority. Priority only has effect when the selected qdisc/class uses it; it does not guarantee airtime or carrier priority.", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                }
            },
            confirmButton = {
                TextButton(enabled = busyAction.isBlank(), onClick = {
                    if (tcRuleInterface.isBlank()) {
                        actionMessage = "Choose an interface first."
                    } else if (riskyTcAction && !tcRuleAcknowledged) {
                        actionMessage = "Confirm the packet rewrite/drop/redirect warning before applying this rule."
                    } else {
                        val rule = TcFilterRuleSettings(tcRuleDirection, tcRuleProtocol, tcRuleClassifier, tcRuleMatches, tcRuleActions)
                        val error = rule.validationError(status.availableTcClassifiers, status.availableTcActions)
                        if (error != null) actionMessage = error
                        else {
                            runAction("tc-rule:${tcRuleInterface}:${tcRuleDirection}") { PacketOptimizerManager.applyTcFilterRule(tcRuleInterface, rule) }
                            tcRuleDialog = false
                        }
                    }
                }) { Text("Apply and save") }
            },
            dismissButton = {
                Row {
                    TextButton(enabled = busyAction.isBlank() && tcRuleInterface.isNotBlank(), onClick = {
                        runAction("tc-rule-remove") { PacketOptimizerManager.removeTcFilterRule(tcRuleInterface, tcRuleDirection) }
                    }) { Text("Remove app rule") }
                    TextButton(enabled = busyAction.isBlank(), onClick = { tcRuleDialog = false }) { Text("Close") }
                }
            }
        )
    }

    if (rndisDialog) {
        AlertDialog(
            onDismissRequest = { if (busyAction.isBlank()) rndisDialog = false },
            title = { Text("USB RNDIS latency & batching") },
            text = {
                Column(Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Tune USB multi-packet batching for rndis0. Lower values reduce USB transfer jitter; higher values maximize bulk throughput. Saved for companion v1.43+ persistence.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    PacketNumericField("DL max packets / xfer (1–32)", rndisDl, { rndisDl = it }, "Recommended: 4 for gaming/voice, 1 for minimum USB batching, 16 for bulk downloads.") { helpTopic = it }
                    PacketNumericField("UL max packets / xfer (1–32)", rndisUl, { rndisUl = it }, "Recommended: 4 for gaming/voice, 1 for minimum USB batching, 16 for bulk uploads.") { helpTopic = it }
                    PacketNumericField("TX wakeup threshold (1–128)", rndisWake, { rndisWake = it }, "u_ether TX ring wakeup threshold. Stock default is 32; lower (4) wakes USB TX faster.") { helpTopic = it }
                    PacketNumericField("u_ether qmult (4–128)", rndisQmult, { rndisQmult = it }, "USB TX queue multiplier. Stock is 30; 64 helps absorb heavy multi-client bursts without driver drops.") { helpTopic = it }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("RNDIS GSO batching", color = TextPrimary)
                        Switch(checked = rndisGso, onCheckedChange = { rndisGso = it })
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = busyAction.isBlank(), onClick = {
                    val settings = RndisTuningSettings(
                        dlMaxPktPerXfer = rndisDl.toIntOrNull() ?: -1,
                        ulMaxPktPerXfer = rndisUl.toIntOrNull() ?: -1,
                        rndisGso = rndisGso,
                        txWakeupThreshold = rndisWake.toIntOrNull() ?: -1,
                        qmult = rndisQmult.toIntOrNull() ?: -1
                    )
                    val err = settings.validationError()
                    if (err != null) actionMessage = err
                    else {
                        runAction("rndis-apply") { PacketOptimizerManager.applyRndisTuning(settings) }
                        rndisDialog = false
                    }
                }) { Text("Apply and save") }
            },
            dismissButton = { TextButton(enabled = busyAction.isBlank(), onClick = { rndisDialog = false }) { Text("Cancel") } }
        )
    }

    if (transportDialog) {
        AlertDialog(
            onDismissRequest = { if (busyAction.isBlank()) transportDialog = false },
            title = { Text("Transport & softirq tuning") },
            text = {
                Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Verified live SM-M326B sysctls. Original values are snapshotted before applying so Restore saved can revert them cleanly.", color = TextSecondary, style = MaterialTheme.typography.bodySmall)
                    PacketNumericField("TCP Fast Open (0–3)", transportTfo, { transportTfo = it }, "0=off, 1=client, 2=server, 3=both (default 3).") { helpTopic = it }
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                        Text("TCP slow_start_after_idle", color = TextPrimary)
                        Switch(checked = transportSsai, onCheckedChange = { transportSsai = it })
                    }
                    PacketNumericField("tcp_notsent_lowat (bytes)", transportNotsent, { transportNotsent = it }, "Limits unsent bytes queued in TCP socket buffer (default 131072; lower like 16384–32768 reduces TCP head-of-line delay).") { helpTopic = it }
                    PacketNumericField("netdev_budget (64–16384)", transportBudget, { transportBudget = it }, "Max packets processed per softirq cycle (default 1200).") { helpTopic = it }
                    PacketNumericField("netdev_budget_usecs (500–100000)", transportBudgetUsecs, { transportBudgetUsecs = it }, "Max µs per softirq poll cycle (default 8000).") { helpTopic = it }
                    PacketNumericField("rps_sock_flow_entries (0–262144)", transportRfe, { transportRfe = it }, "Global RFS flow steering table entries (default 32768).") { helpTopic = it }
                    PacketNumericField("busy_read µs (0–1000)", transportBusyRead, { transportBusyRead = it }, "Keep 0 unless benchmarking CPU vs latency.") { helpTopic = it }
                    PacketNumericField("busy_poll µs (0–1000)", transportBusyPoll, { transportBusyPoll = it }, "Keep 0 unless benchmarking CPU vs latency.") { helpTopic = it }
                }
            },
            confirmButton = {
                TextButton(enabled = busyAction.isBlank(), onClick = {
                    val settings = TransportTuningSettings(
                        tcpFastOpen = transportTfo.toIntOrNull() ?: -1,
                        tcpSlowStartAfterIdle = transportSsai,
                        tcpNotsentLowat = transportNotsent.toIntOrNull() ?: -1,
                        netdevBudget = transportBudget.toIntOrNull() ?: -1,
                        netdevBudgetUsecs = transportBudgetUsecs.toIntOrNull() ?: -1,
                        rpsSockFlowEntries = transportRfe.toIntOrNull() ?: -1,
                        busyRead = transportBusyRead.toIntOrNull() ?: -1,
                        busyPoll = transportBusyPoll.toIntOrNull() ?: -1
                    )
                    val err = settings.validationError()
                    if (err != null) actionMessage = err
                    else {
                        runAction("transport-apply") { PacketOptimizerManager.applyTransportTuning(settings) }
                        transportDialog = false
                    }
                }) { Text("Apply and save") }
            },
            dismissButton = { TextButton(enabled = busyAction.isBlank(), onClick = { transportDialog = false }) { Text("Cancel") } }
        )
    }
}

@Composable
private fun PacketSection(title: String, subtitle: String = "", help: String, content: @Composable ColumnScope.() -> Unit) {
    var showHelp by remember(title) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp), colors = CardDefaults.cardColors(containerColor = DarkCard), border = BorderStroke(1.dp, DarkCardBorder)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(title, color = TextPrimary, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    if (subtitle.isNotBlank()) Text(subtitle, color = TextSecondary, style = MaterialTheme.typography.labelSmall)
                }
                PacketInfoButton(title, help) { showHelp = true }
            }
            content()
        }
    }
    if (showHelp) PacketInfoDialog(title, help) { showHelp = false }
}

@Composable
private fun PacketMetric(label: String, value: String, color: Color, modifier: Modifier = Modifier) {
    Surface(modifier, color = DarkCard, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, DarkCardBorder)) {
        Column(Modifier.padding(horizontal = 8.dp, vertical = 9.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(label, color = TextSecondary, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
            Text(value, color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

@Composable
private fun DirectionCard(title: String, detail: String, color: Color, modifier: Modifier = Modifier) {
    Surface(modifier, color = DarkPanel, shape = RoundedCornerShape(10.dp), border = BorderStroke(1.dp, color.copy(alpha = 0.4f))) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(title, color = color, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text(detail, color = TextSecondary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun InterfaceTrafficRow(iface: InterfaceDetail, qdisc: String) {
    Surface(Modifier.fillMaxWidth().padding(vertical = 3.dp), color = DarkPanel, shape = RoundedCornerShape(9.dp)) {
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(iface.name, color = AccentCyan, fontWeight = FontWeight.SemiBold)
                Text(iface.state, color = if (iface.isUp) Success else TextSecondary, style = MaterialTheme.typography.labelSmall)
            }
            Text("RX ${iface.rxFormatted} · ${iface.rxPackets} packets · ${iface.rxErrors} errors / ${iface.rxDropped} drops", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
            Text("TX ${iface.txFormatted} · ${iface.txPackets} packets · ${iface.txErrors} errors / ${iface.txDropped} drops", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
            Text("TX queue length: ${iface.txQueueLength} · MTU: ${iface.mtu}", color = TextSecondary, style = MaterialTheme.typography.labelSmall)
            if (qdisc.isNotBlank()) Text("TX qdisc: $qdisc", color = TextPrimary, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun QdiscChoice(label: String, selected: Boolean, enabled: Boolean, onClick: () -> Unit, onHelp: (Pair<String, String>) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(1.dp)) {
        FilterChip(selected = selected, enabled = enabled, onClick = onClick, label = { Text(label, style = MaterialTheme.typography.labelSmall) })
        PacketInfoButton(label, qdiscDescription(label)) { onHelp(it) }
    }
}

private fun qdiscDescription(label: String): String = when (label.lowercase()) {
    "fq" -> "FQ provides per-flow pacing/fairness for egress. It is not an AQM latency shaper and does not set a bandwidth cap. Keep it when the device/vendor selected it unless measurements support a change."
    "fq_codel" -> "FQ-CoDel combines per-flow fair queueing with CoDel active queue management to control persistent egress queue delay. Common defaults are 10240 packets, 1024 flows, 5 ms target, 100 ms interval, and ECN enabled. It does not shape the link rate by itself."
    "cake" -> "CAKE combines flow isolation, AQM, DiffServ tiers, optional bandwidth shaping, NAT awareness, ACK filtering, RTT selection, and link-overhead compensation. It shapes egress; set a measured sustainable rate below the bottleneck when bufferbloat control is the goal."
    "pie" -> "PIE (Proportional Integral controller Enhanced) is a lightweight AQM scheduler designed to control queue latency and bufferbloat without heavy per-packet calculations."
    "codel" -> "CoDel is a single-queue active queue manager that controls persistent sojourn delay by dropping or ECN-marking packets. It does not provide per-flow fairness or rate shaping."
    "prio" -> "PRIO maps skb priorities into strict-priority bands. A busy high-priority band can starve lower bands; map only known traffic classes and keep a usable best-effort band."
    "pfifo" -> "PFIFO is a packet-count FIFO with tail drop at its configured limit. It is simple but can build latency under load; prefer CAKE or FQ-CoDel when supported."
    "bfifo" -> "BFIFO is a byte-count FIFO with tail drop at its configured limit. A large limit may create bufferbloat; use a measured, conservative byte limit."
    "pfifo_head_drop" -> "PFIFO head-drop is a packet-count FIFO variant that removes the oldest queued packet on overflow. It can reduce stale backlog but disrupts packet ordering and is not a general gaming optimization."
    "netem" -> "NETEM emulates delay, jitter, loss, duplication, corruption, reordering, and rate limits for testing. It deliberately impairs every packet on the selected egress queue; use only for a controlled test and reset it afterward."
    "tbf" -> "TBF is a token-bucket egress rate limiter. Set rate, burst, and latency; too-small bursts can starve throughput and too-large bursts can add queue delay."
    "htb" -> "HTB is a hierarchical classful shaper. The normal app rate-cap control builds a single HTB class with an FQ-CoDel leaf; advanced tc options alone do not create the class hierarchy."
    "mqprio" -> "MQPRIO maps packet priorities into traffic classes and hardware/software TX queues. Queue ranges must match this driver's actual TX queue count; hardware offload is device-specific."
    "multiq" -> "MULTIQ schedules across multiple device TX queues. It is useful only when the driver exposes multiple TX queues and can conflict with driver-managed mq roots."
    "red" -> "RED drops or ECN-marks packets probabilistically between configured thresholds. Thresholds depend on link rate and average packet size; FQ-CoDel/CAKE are usually safer defaults for a phone router."
    "gred" -> "GRED provides multiple RED virtual queues and needs explicit DP/precedence mapping. A wrong mapping can drop or misclassify traffic; configure only with a deliberate class/DSCP plan."
    "sfq" -> "SFQ hashes flows into fair queues. Perturb controls hash reseeding; limit and quantum change queueing/fairness. It does not shape link rate or provide CoDel AQM."
    "hhf" -> "HHF identifies heavy flows and schedules them separately. Its thresholds are workload-dependent; use only after checking tc -s qdisc counters and comparing latency/loss."
    "hfsc" -> "HFSC (Hierarchical Fair Service Curve) is a classful scheduler that separates latency and bandwidth curves. Requires classes after installing the root."
    "drr" -> "DRR (Deficit Round Robin) is a classful scheduler allocating weighted quantum bytes per class. Requires classes; pair with FQ-CoDel leaves when used."
    "qfq" -> "QFQ (Quick Fair Queueing) is a classful O(1) fair scheduler offering low overhead across classes. Requires classes."
    "choke" -> "CHOKe extends RED by matching incoming packets against queued packets to drop unresponsive heavy flows. Thresholds depend on link speed."
    "sfb" -> "SFB (Stochastic Fair Blue) protects against non-responsive flows using Bloom filters and queue-length probabilities. Needs link-specific tuning."
    "auto pmtu" -> mssHelp
    else -> "This option changes the named packet/qdisc policy. It applies only where the selected kernel and Android networking path accept it; it is not a guarantee of end-to-end priority or lower loss."
}

private fun advancedQdiscPreset(kind: String, mtu: Int): String = when (kind) {
    "cake" -> "bandwidth 15mbit rtt 30ms diffserv4 dual-srchost nonat nowash"
    "pie" -> "limit 1000 target 15ms tupdate 15ms alpha 2 beta 20 ecn"
    "tbf" -> "rate 20mbit burst 64kb latency 50ms"
    "sfq" -> "perturb 10 limit 127 quantum ${mtu + 14}"
    "hfsc" -> "default 10"
    "drr" -> ""
    "qfq" -> ""
    else -> ""
}

private fun advancedQdiscDescription(kind: String): String = when (kind) {
    "cake" -> "IMPORTANT: CAKE without 'bandwidth RATE' does NOT actively shape bufferbloat (it only classifies/isolates). Set bandwidth to ~85–90% of your measured stable bottleneck rate (e.g. bandwidth 15mbit rtt 30ms diffserv4 dual-srchost nonat nowash). Avoid ack-filter unless upload is saturated. If you do not want a fixed rate cap, prefer fq_codel."
    "hfsc" -> "Classful curve-based scheduler. Root options typically specify 'default CLASSID'. Add classes manually if shaping multiple tiers."
    "drr" -> "Classful deficit round-robin scheduler. Requires classes configured for actual shaping/weights."
    "qfq" -> "Classful Quick Fair Queueing scheduler. Requires classes configured for traffic tiers."
    "choke" -> "Options mirror RED (limit, min, max, avpkt, burst, bandwidth). Prefer fq_codel unless testing heavy-flow penalization."
    "sfb" -> "Options include rehash, db, limit, target, increment, decrement, max, penalty_rate, penalty_burst. Workload-dependent; test carefully."
    "codel" -> "Options include limit PACKETS, target TIME, interval TIME, and ecn/noecn. Use conservative queue limits and measure loaded latency; this single queue does not isolate individual flows."
    "prio" -> "Options include bands NUMBER and a 16-value priomap. Confirm the interface priority mapping first; strict priority can starve lower bands. Avoid this on Android-managed multiqueue roots."
    "pfifo", "bfifo", "pfifo_head_drop" -> "These FIFO variants accept a queue limit (packets for PFIFO, bytes for BFIFO). Large limits increase queued delay; a head-drop queue discards oldest packets when full."
    "pie" -> "Options include limit PACKETS, target TIME, tupdate TIME, alpha, beta, ecn/noecn, and bytemode/nobytemode. The preset uses 1000 packets, 15 ms target/update, alpha 2, beta 20 and ECN; tune only from repeated latency/throughput measurements."
    "netem" -> "Test-only options include delay TIME [JITTER], loss PERCENT, duplicate PERCENT, corrupt PERCENT, reorder PERCENT, rate RATE, and limit PACKETS. A low-risk demonstration is delay 10ms; loss and reordering intentionally break real traffic. Keep tests short and use System default to restore."
    "red" -> "Required threshold/queue options vary by tc version; common tokens are limit BYTES min BYTES max BYTES avpkt BYTES burst PACKETS probability FRACTION bandwidth RATE [ecn]. Thresholds must be selected for the real link; do not copy arbitrary thresholds into a live phone uplink."
    "gred" -> "GRED requires a setup stage with DPs, default DP, per-DP limits/thresholds, and optional DSCP precedence mapping. Its tc grammar is multi-stage; use exact syntax supported by the installed tc and confirm the resulting qdisc/classes before relying on it."
    "mqprio" -> "Requires num_tc, a 16-entry priority map, and queues as count@offset ranges. The ranges must be non-overlapping and fit the interface TX queue count. Start with hw 0 unless the exact driver reports hardware-offload support. Do not replace an Android/driver mq root casually."
    "multiq" -> "Normally uses driver-reported TX queue counts with no additional options. The app refuses to replace an existing mq root; use this only on an interface where you have confirmed multiple hardware/software TX queues."
    "sfq" -> "Options include perturb seconds, limit packets, quantum bytes, and divisor. Typical values are perturb 10, limit 127, quantum near MTU + 14. This is fairness, not AQM/rate shaping."
    "hhf" -> "HHF accepts heavy-hitter queue thresholds and timeouts that are workload-dependent. Leave options blank for kernel defaults unless you have a measured flow-size profile."
    "tbf" -> "Set rate (1–1000 Mbps), burst (4–4096 KiB), and latency (10–2000 ms). Keep the burst modest; the separate Rate cap dialog validates these fields and is easier to audit."
    "htb" -> "HTB requires classes after creating the root. Use the dedicated Rate cap button for the supported single-class/FQ-CoDel layout; raw root options alone are incomplete."
    else -> qdiscDescription(kind)
}

private fun classifierDescription(kind: String): String = when (kind) {
    "flower" -> "Flow/tuple classifier for addresses, protocol, ports, VLAN, and traffic-class fields. Narrow matches are safer than matching all traffic."
    "fw" -> "Matches an skb firewall mark. Marks may already be used by Android for routing; inspect existing mark ownership before applying."
    "matchall" -> "Matches every packet in the selected direction. Combine only with an action you intend to apply globally on that interface."
    "cgroup" -> "Classifies by socket cgroup. It generally needs cgroup-aware policies and is not a simple per-application Android selector."
    "bpf" -> "Runs a loaded eBPF classifier program. The app accepts the tc expression but does not compile or validate arbitrary BPF object files."
    "basic" -> "Uses extended-match (ematch) expressions to match packet metadata. Its grammar is advanced and must be supported by the running tc frontend; start with a narrow, verified match."
    "u32" -> "The u32 classifier can match masked header fields and offsets. Incorrect offsets or masks can match unintended packets; prefer flower for ordinary IP/port rules."
    "flow" -> "Hashes or keys packets into flow IDs (e.g. 'hash keys src,dst divisor 1024'). Useful for custom class/queue mapping."
    "route" -> "Matches packets based on routing-table realm tags (from/to realms). Requires realm-tagged routes."
    else -> "Kernel/tc traffic classifier detected."
}

private fun actionDescription(kind: String): String = when (kind) {
    "skbedit" -> "Changes skb mark, priority, queue mapping, or packet type. Marks may affect Android routing; priority only helps when the active qdisc/class uses it."
    "gact" -> "Generic action such as pass, drop, reclassify, or continue. Drop can immediately disconnect matching traffic."
    "pedit" -> "Edits selected packet header fields. Incorrect offsets/masks can corrupt packets; checksum correction may be required after L3/L4 changes."
    "csum" -> "Recomputes selected checksums after a supported packet edit. It does not make arbitrary header edits protocol-safe."
    "nat" -> "Stateless tc address translation. It can conflict with Android tethering NAT; use only with a deliberate address/route design."
    "bpf" -> "Runs a loaded eBPF action program. A compatible trusted program is required; this is not a generic code editor."
    "mirred" -> "Mirrors or redirects packets to another device. Redirecting Android tether traffic can break routing or tether offload."
    "police" -> "Polices traffic by rate and burst, typically dropping or reclassifying excess packets; unlike shaping, it does not queue packets to smooth bursts."
    "connmark" -> "Restores the netfilter conntrack mark onto skb->mark. Be aware Android uses skb marks for policy routing."
    "skbmod" -> "Modifies Ethernet header MAC/type fields or swaps src/dst MACs. L2-only; not applicable to raw IP rmnet interfaces."
    "vlan" -> "Pushes, pops, or modifies 802.1Q VLAN tags on Ethernet-framed links."
    "tunnel_key" -> "Sets or unsets tunnel encapsulation metadata (src/dst IP, key ID) for tunnel interfaces."
    "sample" -> "Randomly samples matching packets into a psample netlink group for diagnostics."
    else -> "Kernel/tc packet action detected."
}

private fun requiresAdvancedTcAcknowledgement(expression: String): Boolean {
    val tokens = expression.lowercase().split(Regex("\\s+"))
    return tokens.any { it in setOf("drop", "nat", "bpf", "pedit", "csum", "mirred", "mark", "police") }
}

@Composable
private fun CapabilityChip(label: String, description: String, onHelp: (Pair<String, String>) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        StatusPill(label, AccentCyan)
        PacketInfoButton(label, description, onHelp)
    }
}

@Composable
private fun StatusPill(label: String, color: Color) {
    Surface(color = color.copy(alpha = 0.16f), shape = RoundedCornerShape(20.dp)) {
        Text(label, Modifier.padding(horizontal = 8.dp, vertical = 4.dp), color = color, style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun PacketInfoButton(title: String, body: String, onClick: (Pair<String, String>) -> Unit) {
    Surface(
        modifier = Modifier.size(22.dp).semantics { contentDescription = "More information about $title" }.clickable { onClick(title to body) },
        shape = CircleShape,
        color = AccentCyan.copy(alpha = 0.12f),
        border = BorderStroke(0.7.dp, AccentCyan.copy(alpha = 0.45f))
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(Icons.Filled.Info, contentDescription = null, tint = AccentCyan, modifier = Modifier.size(14.dp))
        }
    }
}

@Composable
private fun PacketInfoDialog(title: String, body: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = { Text(body, Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), style = MaterialTheme.typography.bodyMedium, color = TextSecondary) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Got it") } }
    )
}

@Composable
private fun PacketNumericField(label: String, value: String, onValue: (String) -> Unit, help: String, onHelp: (Pair<String, String>) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = TextPrimary, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            PacketInfoButton(label, help, onHelp)
        }
        OutlinedTextField(value, { onValue(it.filter(Char::isDigit).take(9)) }, keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), singleLine = true, modifier = Modifier.fillMaxWidth())
    }
}

private fun parseTriplet(value: String, fallback: List<Int>): List<Int> {
    val parsed = value.trim().split(Regex("\\s+")).mapNotNull { it.toIntOrNull() }
    return parsed.takeIf { it.size == 3 } ?: fallback
}
