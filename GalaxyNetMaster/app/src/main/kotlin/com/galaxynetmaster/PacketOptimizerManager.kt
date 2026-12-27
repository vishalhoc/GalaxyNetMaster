package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val advancedQdiscKinds = setOf("fq", "fq_codel", "cake", "htb", "tbf", "pie", "mqprio", "multiq", "netem", "red", "gred", "sfq", "hhf", "hfsc", "drr", "qfq", "choke", "sfb", "dsmark", "teql", "prio", "codel", "pfifo", "bfifo", "pfifo_head_drop")
private val knownTcClassifierKinds = setOf("flower", "fw", "matchall", "cgroup", "bpf", "basic", "u32", "flow", "route", "tcindex")
private val knownTcActionKinds = setOf("skbedit", "gact", "pedit", "csum", "nat", "bpf", "mirred", "police", "connmark", "skbmod", "vlan", "tunnel_key", "sample", "ipt", "simp")
private val tcTokenPattern = Regex("[A-Za-z0-9_.:/,@%+=-]{1,96}")

data class InterfaceQueueDiscipline(
    val interfaceName: String,
    val rootKind: String,
    val childKinds: List<String> = emptyList(),
    val childQueueCount: Int = 0,
    val tbfSpec: String = "",
    val fqCodelSpec: String = "",
    val htbSpec: String = "",
    val customQdiscSpec: String = "",
    val hasClsact: Boolean = false
) {
    fun isUsing(kind: String): Boolean = if (rootKind == "mq") {
        childKinds.isNotEmpty() && childKinds.all { it == kind }
    } else {
        rootKind == kind
    }

    fun summary(): String = if (rootKind == "mq") {
        val children = childKinds.joinToString(", ").ifBlank { "unknown" }
        "mq root · $children on $childQueueCount TX queues"
    } else {
        rootKind
    }
}

data class AdvancedQdiscSettings(val kind: String, val options: String) {
    fun validationError(availableKinds: List<String>): String? {
        if (kind !in availableKinds) return "This qdisc is not available in both the running kernel and tc frontend."
        if (options.length > 512) return "Qdisc options must be no longer than 512 characters."
        val tokens = options.trim().takeIf { it.isNotEmpty() }?.split(Regex("\\s+")) ?: emptyList()
        if (tokens.size > 64) return "Use no more than 64 qdisc option tokens."
        if (tokens.any { !tcTokenPattern.matches(it) }) return "Qdisc options contain unsupported characters; use tc option words and values only."
        return null
    }

    fun encode(): String = "$kind|${options.trim()}"

    companion object {
        fun decode(value: String): AdvancedQdiscSettings? {
            val fields = value.split('|', limit = 2)
            if (fields.size != 2 || fields[0] !in advancedQdiscKinds) return null
            val result = AdvancedQdiscSettings(fields[0], fields[1])
            return result.takeIf { it.validationError(advancedQdiscKinds.toList()) == null }
        }
    }
}

data class TcFilterRuleSettings(
    val direction: String,
    val protocol: String,
    val classifier: String,
    val matchArguments: String,
    val actionArguments: String
) {
    fun validationError(classifiers: List<String>, actions: List<String>): String? {
        if (direction !in setOf("ingress", "egress")) return "Choose ingress or egress."
        if (protocol !in setOf("ip", "ip6", "all")) return "Choose IPv4, IPv6, or all protocols."
        if (classifier !in classifiers) return "The classifier is not supported by the running kernel and tc frontend."
        if (matchArguments.length > 384 || actionArguments.length > 384) return "Match and action expressions are limited to 384 characters each."
        val matchTokens = tokens(matchArguments)
        val actionTokens = tokens(actionArguments)
        if (matchTokens == null || actionTokens == null) return "Use space-separated tc tokens; quotes, shell operators, and control characters are not allowed."
        if (classifier == "matchall" && matchTokens.isNotEmpty()) return "matchall takes no match arguments; it matches every packet in the selected direction."
        if (classifier == "cgroup" && matchTokens.isNotEmpty()) return "The cgroup classifier takes no match arguments; it uses the packet's socket cgroup classid."
        if (classifier == "flower" && matchTokens.isEmpty()) return "Add at least one flower key, or deliberately choose matchall to match every packet."
        if (classifier in setOf("basic", "u32", "bpf") && matchTokens.isEmpty()) return "$classifier requires classifier-specific match/program arguments."
        if (classifier == "u32" && matchTokens.firstOrNull() != "match") return "u32 match expressions must begin with 'match'."
        if (actionTokens.isEmpty() || actionTokens.first() !in actions) return "Start the action with a supported action name: ${actions.joinToString()}."
        val chainedActions = actionTokens.indices.filter { actionTokens[it] == "action" }.mapNotNull { actionTokens.getOrNull(it + 1) }
        if (chainedActions.any { it !in actions }) return "Every chained action must also be supported by the running kernel and tc frontend."
        if (classifier == "fw") {
            val mark = matchTokens.singleOrNull() ?: return "FW classifier expects exactly one firewall mark value."
            val validMark = mark.toLongOrNull()?.let { it in 0..0xffffffffL } == true || mark.matches(Regex("0x[0-9A-Fa-f]{1,8}"))
            if (!validMark) return "Enter a decimal or hexadecimal 32-bit firewall mark."
        } else if (matchTokens.any { token ->
                token in setOf("dev", "parent", "ingress", "egress", "pref", "handle", "action") ||
                    (token == "protocol" && classifier != "u32")
            }) {
            return "The match expression cannot override the app-managed interface, direction, preference, protocol, or action."
        }
        return null
    }

    fun encode(): String = listOf(protocol, classifier, matchArguments.trim(), actionArguments.trim()).joinToString("|")

    companion object {
        fun tokens(value: String): List<String>? {
            val trimmed = value.trim()
            if (trimmed.isEmpty()) return emptyList()
            val parsed = trimmed.split(Regex("\\s+"))
            if (parsed.size > 64 || parsed.any { !tcTokenPattern.matches(it) }) return null
            return parsed
        }

        fun decode(direction: String, value: String): TcFilterRuleSettings? {
            val fields = value.split('|', limit = 4)
            if (fields.size != 4) return null
            val rule = TcFilterRuleSettings(direction, fields[0], fields[1], fields[2], fields[3])
            return rule.takeIf { it.validationError(knownTcClassifierKinds.toList(), knownTcActionKinds.toList()) == null }
        }
    }
}

data class FqCodelOptions(
    val limitPackets: Int = 10240,
    val flows: Int = 1024,
    val targetMs: Int = 5,
    val intervalMs: Int = 100,
    val quantumBytes: Int = 1514,
    val ecn: Boolean = true
) {
    fun validationError(): String? = when {
        limitPackets !in 64..100000 -> "Queue limit must be 64–100000 packets."
        flows !in 16..65536 -> "Flow count must be 16–65536."
        targetMs !in 1..100 -> "Target must be 1–100 ms."
        intervalMs !in 10..10000 -> "Interval must be 10–10000 ms."
        quantumBytes !in 256..65535 -> "Quantum must be 256–65535 bytes."
        else -> null
    }

    fun encode(): String = listOf(limitPackets, flows, targetMs, intervalMs, quantumBytes, if (ecn) 1 else 0).joinToString(",")

    companion object {
        fun decode(value: String): FqCodelOptions? {
            val fields = value.split(',')
            if (fields.size != 6) return null
            val parsed = fields.map { it.toIntOrNull() ?: return null }
            val options = FqCodelOptions(parsed[0], parsed[1], parsed[2], parsed[3], parsed[4], parsed[5] == 1)
            return options.takeIf { parsed[5] in 0..1 && it.validationError() == null }
        }
    }
}

data class HtbShaperSettings(
    val rateMbps: Int = 20,
    val burstKiB: Int = 64
) {
    fun validationError(): String? = when {
        rateMbps !in 1..1000 -> "Rate must be 1–1000 Mbps."
        burstKiB !in 4..4096 -> "Burst must be 4–4096 KiB."
        else -> null
    }

    fun encode(): String = "$rateMbps,$burstKiB"

    companion object {
        fun decode(value: String): HtbShaperSettings? {
            val fields = value.split(',')
            if (fields.size != 2) return null
            val settings = HtbShaperSettings(fields[0].toIntOrNull() ?: return null, fields[1].toIntOrNull() ?: return null)
            return settings.takeIf { it.validationError() == null }
        }
    }
}

data class SocketTuningSettings(
    val receiveDefault: Int,
    val receiveMaximum: Int,
    val transmitDefault: Int,
    val transmitMaximum: Int,
    val udpReceiveMinimum: Int,
    val udpTransmitMinimum: Int,
    val tcpReceive: List<Int>,
    val tcpTransmit: List<Int>,
    val networkBacklog: Int
) {
    fun validationError(): String? {
        val byteRange = 4096..268435456
        if (receiveDefault !in byteRange || receiveMaximum !in byteRange || transmitDefault !in byteRange || transmitMaximum !in byteRange) {
            return "Socket buffer defaults and maxima must be 4096–268435456 bytes."
        }
        if (receiveDefault > receiveMaximum || transmitDefault > transmitMaximum) return "Each default socket buffer must not exceed its maximum."
        if (udpReceiveMinimum !in 0..1048576 || udpTransmitMinimum !in 0..1048576) return "UDP minimum buffers must be 0–1048576 bytes."
        if (tcpReceive.size != 3 || tcpTransmit.size != 3) return "TCP receive and transmit buffers each require minimum, default, and maximum values."
        if ((tcpReceive + tcpTransmit).any { it !in 4096..268435456 }) return "TCP buffer values must be 4096–268435456 bytes."
        if (tcpReceive[0] > tcpReceive[1] || tcpReceive[1] > tcpReceive[2] || tcpTransmit[0] > tcpTransmit[1] || tcpTransmit[1] > tcpTransmit[2]) {
            return "TCP buffer values must be ordered minimum ≤ default ≤ maximum."
        }
        if (networkBacklog !in 1000..1000000) return "Network receive backlog must be 1000–1000000 packets."
        return null
    }
}

data class RndisTuningSettings(
    val dlMaxPktPerXfer: Int = 4,
    val ulMaxPktPerXfer: Int = 4,
    val rndisGso: Boolean = true,
    val txWakeupThreshold: Int = 32,
    val qmult: Int = 30
) {
    fun validationError(): String? = when {
        dlMaxPktPerXfer !in 1..32 -> "RNDIS DL max packets per transfer must be 1–32."
        ulMaxPktPerXfer !in 1..32 -> "RNDIS UL max packets per transfer must be 1–32."
        txWakeupThreshold !in 1..128 -> "RNDIS TX wakeup threshold must be 1–128."
        qmult !in 4..128 -> "u_ether qmult must be 4–128."
        else -> null
    }

    fun encode(): String = buildString {
        appendLine("dl_max_pkt=$dlMaxPktPerXfer")
        appendLine("ul_max_pkt=$ulMaxPktPerXfer")
        appendLine("rndis_gso=${if (rndisGso) 1 else 0}")
        appendLine("tx_wakeup_threshold=$txWakeupThreshold")
        append("qmult=$qmult")
    }

    companion object {
        fun decode(content: String): RndisTuningSettings {
            val map = content.lineSequence()
                .map { it.trim() }
                .filter { it.contains('=') }
                .associate { it.substringBefore('=') to it.substringAfter('=') }
            return RndisTuningSettings(
                dlMaxPktPerXfer = map["dl_max_pkt"]?.toIntOrNull()?.takeIf { it in 1..32 } ?: 4,
                ulMaxPktPerXfer = map["ul_max_pkt"]?.toIntOrNull()?.takeIf { it in 1..32 } ?: 4,
                rndisGso = (map["rndis_gso"]?.toIntOrNull() ?: 1) == 1,
                txWakeupThreshold = map["tx_wakeup_threshold"]?.toIntOrNull()?.takeIf { it in 1..128 } ?: 32,
                qmult = map["qmult"]?.toIntOrNull()?.takeIf { it in 4..128 } ?: 30
            )
        }
    }
}

data class TransportTuningSettings(
    val tcpFastOpen: Int = 3,
    val tcpSlowStartAfterIdle: Boolean = false,
    val tcpNotsentLowat: Int = 131072,
    val netdevBudget: Int = 1200,
    val netdevBudgetUsecs: Int = 8000,
    val rpsSockFlowEntries: Int = 32768,
    val busyRead: Int = 0,
    val busyPoll: Int = 0
) {
    fun validationError(): String? = when {
        tcpFastOpen !in 0..3 -> "TCP Fast Open must be 0–3."
        tcpNotsentLowat !in 0..16777216 -> "tcp_notsent_lowat must be 0–16777216 bytes."
        netdevBudget !in 64..16384 -> "netdev_budget must be 64–16384 packets."
        netdevBudgetUsecs !in 500..100000 -> "netdev_budget_usecs must be 500–100000 µs."
        rpsSockFlowEntries !in 0..262144 -> "rps_sock_flow_entries must be 0–262144."
        busyRead !in 0..1000 -> "busy_read must be 0–1000 µs."
        busyPoll !in 0..1000 -> "busy_poll must be 0–1000 µs."
        else -> null
    }

    fun encode(): String = buildString {
        appendLine("tcp_fastopen=$tcpFastOpen")
        appendLine("tcp_slow_start_after_idle=${if (tcpSlowStartAfterIdle) 1 else 0}")
        appendLine("tcp_notsent_lowat=$tcpNotsentLowat")
        appendLine("netdev_budget=$netdevBudget")
        appendLine("netdev_budget_usecs=$netdevBudgetUsecs")
        appendLine("rps_sock_flow_entries=$rpsSockFlowEntries")
        appendLine("busy_read=$busyRead")
        append("busy_poll=$busyPoll")
    }

    companion object {
        fun decode(content: String): TransportTuningSettings {
            val map = content.lineSequence()
                .map { it.trim() }
                .filter { it.contains('=') }
                .associate { it.substringBefore('=') to it.substringAfter('=') }
            return TransportTuningSettings(
                tcpFastOpen = map["tcp_fastopen"]?.toIntOrNull()?.takeIf { it in 0..3 } ?: 3,
                tcpSlowStartAfterIdle = (map["tcp_slow_start_after_idle"]?.toIntOrNull() ?: 0) == 1,
                tcpNotsentLowat = map["tcp_notsent_lowat"]?.toIntOrNull()?.takeIf { it in 0..16777216 } ?: 131072,
                netdevBudget = map["netdev_budget"]?.toIntOrNull()?.takeIf { it in 64..16384 } ?: 1200,
                netdevBudgetUsecs = map["netdev_budget_usecs"]?.toIntOrNull()?.takeIf { it in 500..100000 } ?: 8000,
                rpsSockFlowEntries = map["rps_sock_flow_entries"]?.toIntOrNull()?.takeIf { it in 0..262144 } ?: 32768,
                busyRead = map["busy_read"]?.toIntOrNull()?.takeIf { it in 0..1000 } ?: 0,
                busyPoll = map["busy_poll"]?.toIntOrNull()?.takeIf { it in 0..1000 } ?: 0
            )
        }
    }
}

data class PacketOptimizerStatus(
    val valorantQosActive: Boolean = false,
    val tcpLowLatencyActive: Boolean = false,
    val autocorkingDisabled: Boolean = false,
    val websocketKeepaliveActive: Boolean = false,
    val liveKeepaliveTimeSeconds: Int = 7200,
    val udpBufferBoostActive: Boolean = false,
    val bufferbloatQueueActive: Boolean = false,
    val dscpPrioritizationActive: Boolean = false,
    val swlanMtu: Int = 1500,
    val rmnetMtu: Int = 1400,
    val rndisMtu: Int = 1400,
    val tcpMssClamp: Int = 0,
    val tcpMssAutoClamp: Boolean = false,
    val currentCongestionControl: String = "cubic",
    val availableCongestionControls: List<String> = listOf("cubic", "bic", "reno"),
    val vipGamingIp: String = "",
    val tcpSocketsInUse: Int = 0,
    val udpSocketsInUse: Int = 0,
    val tcpRmem: String = "4096 87380 16777216",
    val tcpWmem: String = "4096 65536 16777216",
    val udpRmemMin: Int = 4096,
    val udpWmemMin: Int = 4096,
    val tcpEcnMode: Int = 2,
    val rmemDefault: Int = 0,
    val rmemMax: Int = 0,
    val wmemDefault: Int = 0,
    val wmemMax: Int = 0,
    val netdevMaxBacklog: Int = 0,
    val socketTuningSnapshotAvailable: Boolean = false,
    val defaultQueueDiscipline: String = "unknown",
    val interfaceQueueDisciplines: List<InterfaceQueueDiscipline> = emptyList(),
    val availableQueueDisciplines: List<String> = emptyList(),
    val availableTcClassifiers: List<String> = emptyList(),
    val availableTcActions: List<String> = emptyList(),
    val tbfSupported: Boolean = false,
    val htbSupported: Boolean = false,
    val cakeKernelCompiled: Boolean = false,
    val ingressRedirectKernelSupported: Boolean = false,
    val androidManagedClsactInterfaces: List<String> = emptyList(),
    val companionServiceInstalled: Boolean = false,
    val companionVersion: String = "unknown",
    val companionVersionCode: Int = 0,
    val rndisTuning: RndisTuningSettings = RndisTuningSettings(),
    val rndisParamsAvailable: Boolean = false,
    val rndisOverrideSaved: Boolean = false,
    val transportTuning: TransportTuningSettings = TransportTuningSettings(),
    val transportOverrideSaved: Boolean = false,
    val livePingMs: Int = 0,
    val liveJitterMs: Int = 0,
    val livePacketLossPercent: Int = 0
)

data class LatencyProbeResult(
    val pingMs: Int = -1,
    val jitterMs: Int = -1,
    val lossPercent: Int = -1,
    val rawOutput: String = ""
)

object PacketOptimizerManager {

    private val qdiscConfigSymbols = linkedMapOf(
        "fq" to "NET_SCH_FQ",
        "fq_codel" to "NET_SCH_FQ_CODEL",
        "cake" to "NET_SCH_CAKE",
        "htb" to "NET_SCH_HTB",
        "tbf" to "NET_SCH_TBF",
        "pie" to "NET_SCH_PIE",
        "mqprio" to "NET_SCH_MQPRIO",
        "multiq" to "NET_SCH_MULTIQ",
        "netem" to "NET_SCH_NETEM",
        "red" to "NET_SCH_RED",
        "gred" to "NET_SCH_GRED",
        "sfq" to "NET_SCH_SFQ",
        "hhf" to "NET_SCH_HHF",
        "hfsc" to "NET_SCH_HFSC",
        "drr" to "NET_SCH_DRR",
        "qfq" to "NET_SCH_QFQ",
        "choke" to "NET_SCH_CHOKE",
        "sfb" to "NET_SCH_SFB",
        "dsmark" to "NET_SCH_DSMARK",
        "teql" to "NET_SCH_TEQL",
        "prio" to "NET_SCH_PRIO",
        "codel" to "NET_SCH_CODEL",
        "pfifo" to "NET_SCH_FIFO",
        "bfifo" to "NET_SCH_FIFO",
        "pfifo_head_drop" to "NET_SCH_FIFO"
    )
    private val qdiscKinds = qdiscConfigSymbols.keys
    private val simpleQdiscKinds = setOf("fq", "fq_codel")
    private val defaultQdiscKinds = setOf("fq", "fq_codel", "cake", "pie")
    private val tcClassifierKinds = linkedMapOf(
        "flower" to "NET_CLS_FLOWER",
        "fw" to "NET_CLS_FW",
        "matchall" to "NET_CLS_MATCHALL",
        "cgroup" to "NET_CLS_CGROUP",
        "bpf" to "NET_CLS_BPF",
        "basic" to "NET_CLS_BASIC",
        "u32" to "NET_CLS_U32",
        "flow" to "NET_CLS_FLOW",
        "route" to "NET_CLS_ROUTE4",
        "tcindex" to "NET_CLS_TCINDEX"
    )
    private val tcActionKinds = linkedMapOf(
        "skbedit" to "NET_ACT_SKBEDIT",
        "gact" to "NET_ACT_GACT",
        "pedit" to "NET_ACT_PEDIT",
        "csum" to "NET_ACT_CSUM",
        "nat" to "NET_ACT_NAT",
        "bpf" to "NET_ACT_BPF",
        "mirred" to "NET_ACT_MIRRED",
        "police" to "NET_ACT_POLICE",
        "connmark" to "NET_ACT_CONNMARK",
        "skbmod" to "NET_ACT_SKBMOD",
        "vlan" to "NET_ACT_VLAN",
        "tunnel_key" to "NET_ACT_TUNNEL_KEY",
        "sample" to "NET_ACT_SAMPLE",
        "ipt" to "NET_ACT_IPT",
        "simp" to "NET_ACT_SIMP"
    )
    private val tcClassifierNames = tcClassifierKinds.keys
    private val tcActionNames = tcActionKinds.keys
    private val filterHandle = "0x474e4d"
    private val ingressFilterPref = 65000
    private val egressFilterPref = 65001
    private val interfaceNamePattern = Regex("[A-Za-z0-9_.:-]{1,15}")

    private fun isTcQdiscAvailable(kind: String): Boolean {
        if (kind !in qdiscKinds) return false
        return RootShell.run("if tc qdisc add $kind help 2>&1 | grep -q 'Unknown qdisc'; then exit 1; else exit 0; fi").success
    }

    private fun readTcFilterCapabilities(): Pair<List<String>, List<String>> {
        val script = buildString {
            appendLine("cfg_file=/data/local/tmp/gnm_kcfg_\$\$")
            appendLine("trap 'rm -f \"\$cfg_file\"' EXIT")
            appendLine("zcat /proc/config.gz 2>/dev/null > \"\$cfg_file\"")
            appendLine("filter_probe() { out=\$(tc filter add \"\$1\" help 2>&1); case \"\$out\" in *'Unknown filter'*|*'Unknown classifier'*) return 1 ;; *) return 0 ;; esac; }")
            appendLine("action_probe() { if [ \"\$1\" = 'gact' ]; then out=\$(tc actions add action gact pass help 2>&1); else out=\$(tc actions add action \"\$1\" help 2>&1); fi; case \"\$out\" in *'Unknown action'*|*'Bad action type'*) return 1 ;; *) return 0 ;; esac; }")
            tcClassifierNames.forEach { kind ->
                appendLine("grep -qx 'CONFIG_${tcClassifierKinds.getValue(kind)}=y' \"\$cfg_file\" && filter_probe '$kind' && echo 'classifier|$kind'")
            }
            tcActionNames.forEach { kind ->
                appendLine("grep -qx 'CONFIG_${tcActionKinds.getValue(kind)}=y' \"\$cfg_file\" && action_probe '$kind' && echo 'action|$kind'")
            }
        }
        val output = RootShell.run(script).stdout
        val classifiers = output.lineSequence().filter { it.startsWith("classifier|") }.map { it.substringAfter('|') }.filter { it in tcClassifierNames }.toList()
        val actions = output.lineSequence().filter { it.startsWith("action|") }.map { it.substringAfter('|') }.filter { it in tcActionNames }.toList()
        return classifiers to actions
    }

    private fun installedCompanionVersion(): Pair<String, Int?> {
        val out = RootShell.run(
            "module=/data/adb/modules/galaxy_suite_companion; [ -r \"\$module/module.prop\" ] && [ ! -e \"\$module/disable\" ] || exit 0; ver=\$(sed -n 's/^version=//p' \"\$module/module.prop\" | head -n 1); code=\$(sed -n 's/^versionCode=//p' \"\$module/module.prop\" | head -n 1); echo \"\$ver|\$code\""
        ).stdout.trim()
        val parts = out.split('|')
        return (parts.getOrNull(0)?.ifBlank { "unknown" } ?: "unknown") to parts.getOrNull(1)?.toIntOrNull()
    }

    private fun installedCompanionVersionCode(): Int? = installedCompanionVersion().second

    private fun isCompanionModuleActive(): Boolean = RootShell.run(
        "test -d /data/adb/modules/galaxy_suite_companion && test ! -e /data/adb/modules/galaxy_suite_companion/disable"
    ).success

    private fun isCompanionServiceInstalled(): Boolean = installedCompanionVersionCode()?.let { it >= 44 } == true && RootShell.run(
        "module=/data/adb/modules/galaxy_suite_companion; test -x \"\$module/service.sh\" && test ! -e \"\$module/update\" && test ! -d /data/adb/modules_update/galaxy_suite_companion && grep -q 'qdisc_state_snapshot' \"\$module/service.sh\" && grep -q 'has_qdisc_override' \"\$module/service.sh\""
    ).success

    private fun outdatedCompanionQdiscBlock(): String? = if (isCompanionModuleActive() && !isCompanionServiceInstalled()) {
        val version = installedCompanionVersionCode()?.toString() ?: "unknown"
        "Persistent qdisc changes are disabled because companion versionCode $version is not active yet. Update & reboot to activate v1.43; older companion reconcile loops can overwrite FQ-CoDel/CAKE/HTB overrides every 30 seconds."
    } else null

    private fun companionReapplyWarning(): String = when {
        isCompanionModuleActive() -> " Companion versionCode ${installedCompanionVersionCode() ?: "unknown"} is staged or outdated; update & reboot to activate v1.43 before relying on saved settings."
        else -> " No compatible companion v1.43+ is active, so this change may not be restored after reboot or interface recreation."
    }

    private fun saveQdiscStateCommands(): String = """
        snapshot=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null | awk '
            ${'$'}1 == "qdisc" && (${'$'}4 == "root" || ${'$'}4 == "parent") {
                ${'$'}2 = ""
                line = ""
                for (i = 1; i <= NF; i++) {
                    if (${'$'}i == "refcnt") { i++; continue }
                    if (${'$'}i != "") line = line (line == "" ? "" : " ") ${'$'}i
                }
                if (line != "") print line
            }
        ' | sort)
        [ -n "${'$'}snapshot" ] || { echo 'Could not snapshot the active qdisc state.'; exit 13; }
        printf '%s\n' "${'$'}snapshot" > "${'$'}override_dir/qdisc_state.tmp" \
            && chmod 600 "${'$'}override_dir/qdisc_state.tmp" \
            && mv "${'$'}override_dir/qdisc_state.tmp" "${'$'}override_dir/qdisc_state" \
            || { echo 'Could not save qdisc persistence state.'; exit 13; }
    """.trimIndent()

    private fun isIpv4Address(value: String): Boolean {
        val octets = value.split('.')
        return octets.size == 4 && octets.all { octet ->
            octet.isNotEmpty() && octet.all(Char::isDigit) && octet.toIntOrNull()?.let { it in 0..255 } == true
        }
    }

    private fun isMacAddress(value: String): Boolean = value.matches(Regex("(?i)(?:(?:[0-9a-f]{2}:){5}[0-9a-f]{2})"))

    private fun readQueueDisciplineState(): Triple<String, List<InterfaceQueueDiscipline>, List<String>> {
        val qdiscProbeScript = qdiscConfigSymbols.entries.joinToString("\n") { (kind, symbol) ->
            "grep -qx 'CONFIG_$symbol=y' \"\$cfg_file\" && can_configure_qdisc '$kind' && supported=\"\$supported,$kind\""
        }
        val script = """
            printf 'default|%s\n' "${'$'}(cat /proc/sys/net/core/default_qdisc 2>/dev/null)"
            devs="rndis0 swlan0 eth0 usb0 rmnet0 v4-rmnet0"
            for p in /sys/class/net/rmnet[0-9]* /sys/class/net/v4-rmnet[0-9]*; do
                [ -d "${'$'}p" ] || continue
                d=${'$'}{p##*/}
                case " ${'$'}devs " in *" ${'$'}d "*) continue ;; esac
                if [ "${'$'}(cat "${'$'}p/operstate" 2>/dev/null)" = "up" ] || ip addr show dev "${'$'}d" 2>/dev/null | grep -q 'inet'; then
                    devs="${'$'}devs ${'$'}d"
                fi
            done
            for dev in ${'$'}devs; do
                [ -d "/sys/class/net/${'$'}dev" ] || continue
                output=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null)
                root=${'$'}(printf '%s\n' "${'$'}output" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "root" { print ${'$'}2; exit }')
                [ -n "${'$'}root" ] || root=unknown
                children=${'$'}(printf '%s\n' "${'$'}output" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "parent" { print ${'$'}2 }' | sort -u | tr '\n' ',')
                [ -n "${'$'}children" ] || children=-
                child_count=${'$'}(printf '%s\n' "${'$'}output" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "parent" { count++ } END { print count+0 }')
                tbf_spec=${'$'}(cat "/data/adb/galaxy_suite_companion/interface_overrides/${'$'}dev/qdisc_tbf" 2>/dev/null)
                fq_spec=${'$'}(cat "/data/adb/galaxy_suite_companion/interface_overrides/${'$'}dev/qdisc_fq_codel" 2>/dev/null)
                custom_spec=${'$'}(cat "/data/adb/galaxy_suite_companion/interface_overrides/${'$'}dev/qdisc_custom" 2>/dev/null | tr '|' ';')
                if [ -z "${'$'}fq_spec" ]; then
                    fq_spec=${'$'}(printf '%s\n' "${'$'}output" | awk '${'$'}1 == "qdisc" && ${'$'}2 == "fq_codel" { limit=""; flows=""; target=""; interval=""; quantum=""; ecn=0; for (i=1; i<=NF; i++) { if (${'$'}i == "limit") { limit=${'$'}(i+1); sub(/[^0-9].*$/, "", limit) } if (${'$'}i == "flows") flows=${'$'}(i+1); if (${'$'}i == "target") { target=${'$'}(i+1); sub(/[^0-9].*$/, "", target) } if (${'$'}i == "interval") { interval=${'$'}(i+1); sub(/[^0-9].*$/, "", interval) } if (${'$'}i == "quantum") quantum=${'$'}(i+1); if (${'$'}i == "ecn") ecn=1 } if (limit != "" && flows != "" && target != "" && interval != "" && quantum != "") { printf "%s,%s,%s,%s,%s,%s\n", limit, flows, target, interval, quantum, ecn; exit } }')
                fi
                htb_spec=${'$'}(cat "/data/adb/galaxy_suite_companion/interface_overrides/${'$'}dev/qdisc_htb" 2>/dev/null)
                clsact=0
                printf '%s\n' "${'$'}output" | grep -q 'qdisc clsact ' && clsact=1
                printf 'interface|%s|%s|%s|%s|%s|%s|%s|%s|%s\n' "${'$'}dev" "${'$'}root" "${'$'}children" "${'$'}child_count" "${'$'}tbf_spec" "${'$'}fq_spec" "${'$'}htb_spec" "${'$'}custom_spec" "${'$'}clsact"
            done
            cfg_file=/data/local/tmp/gnm_kcfg_${'$'}${'$'}
            trap 'rm -f "${'$'}cfg_file"' EXIT
            zcat /proc/config.gz 2>/dev/null > "${'$'}cfg_file"
            supported=
            can_configure_qdisc() { ! tc qdisc add "${'$'}1" help 2>&1 | grep -q 'Unknown qdisc'; }
            $qdiscProbeScript
            if [ ! -s "${'$'}cfg_file" ]; then
                for kind in fq fq_codel cake htb tbf pie mqprio multiq netem red gred sfq hhf hfsc drr qfq choke sfb dsmark teql; do
                    if tc qdisc show 2>/dev/null | grep -q "qdisc ${'$'}kind "; then
                        can_configure_qdisc "${'$'}kind" && supported="${'$'}supported,${'$'}kind"
                    fi
                done
            fi
            printf 'supported|%s\n' "${'$'}{supported#,}"
        """.trimIndent()
        val output = RootShell.run(script).stdout
        var default = "unknown"
        var supported = emptyList<String>()
        val interfaces = mutableListOf<InterfaceQueueDiscipline>()
        output.lineSequence().forEach { line ->
            val fields = line.split('|')
            when (fields.firstOrNull()) {
                "default" -> default = fields.getOrNull(1)?.trim().orEmpty().ifBlank { "unknown" }
                "supported" -> supported = fields.getOrNull(1)?.split(',')?.filter { it in qdiscKinds }.orEmpty()
                "interface" -> if (fields.size >= 10) {
                    interfaces += InterfaceQueueDiscipline(
                        interfaceName = fields[1],
                        rootKind = fields[2],
                        childKinds = fields[3].takeIf { it != "-" }?.split(',')?.filter { it in qdiscKinds }.orEmpty(),
                        childQueueCount = fields[4].toIntOrNull() ?: 0,
                        tbfSpec = fields.getOrNull(5).orEmpty(),
                        fqCodelSpec = fields.getOrNull(6).orEmpty(),
                        htbSpec = fields.getOrNull(7).orEmpty(),
                        customQdiscSpec = fields.getOrNull(8).orEmpty(),
                        hasClsact = fields.getOrNull(9) == "1"
                    )
                }
            }
        }
        return Triple(default, interfaces, supported.distinct())
    }

    suspend fun getStatus(): PacketOptimizerStatus = withContext(Dispatchers.IO) {
        val script = """
            # 1. App-owned traffic marks
            val_rules=${'$'}(iptables -w 2 -t mangle -L GNM_GAME_QOS -n 2>/dev/null | grep -c 'DSCP set')
            dscp_rules=${'$'}( { iptables -w 2 -t mangle -L GNM_GAME_QOS -n 2>/dev/null; iptables -w 2 -t mangle -L GNM_VIP_QOS -n 2>/dev/null; } | grep -c 'DSCP set')

            # 2. Kernel TCP & UDP flags
            low_lat=${'$'}(cat /proc/sys/net/ipv4/tcp_low_latency 2>/dev/null || echo 0)
            cork=${'$'}(cat /proc/sys/net/ipv4/tcp_autocorking 2>/dev/null || echo 1)
            keep=${'$'}(cat /proc/sys/net/ipv4/tcp_keepalive_time 2>/dev/null || echo 7200)
            udp_min=${'$'}(cat /proc/sys/net/ipv4/udp_rmem_min 2>/dev/null || echo 4096)
            tcp_ecn=${'$'}(cat /proc/sys/net/ipv4/tcp_ecn 2>/dev/null || echo 2)
            cc=${'$'}(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null || echo cubic)
            avail_cc=${'$'}(cat /proc/sys/net/ipv4/tcp_available_congestion_control 2>/dev/null || echo "cubic reno bic")

            # 3. Interface MTUs and queues
            swlan_mtu=${'$'}(cat /sys/class/net/swlan0/mtu 2>/dev/null || echo 1500)
            rmnet_mtu=${'$'}(cat /sys/class/net/v4-rmnet0/mtu 2>/dev/null || cat /sys/class/net/rmnet0/mtu 2>/dev/null || echo 1372)
            rndis_mtu=${'$'}(cat /sys/class/net/rndis0/mtu 2>/dev/null || echo 1400)
            swlan_qlen=${'$'}(cat /sys/class/net/swlan0/tx_queue_len 2>/dev/null || echo 1000)

            # 4. VIP Device
            vip_ip=${'$'}(iptables -w 2 -t mangle -S GNM_VIP_QOS 2>/dev/null | grep -oE -- '-s [0-9]{1,3}(\.[0-9]{1,3}){3}' | head -1 | awk '{print ${'$'}2}')

            # 5. MSS Clamping
            mss_val=${'$'}(iptables -w 2 -t mangle -S GNM_MSS 2>/dev/null | grep -oE -- '--set-mss [0-9]+' | head -1 | awk '{print ${'$'}2}')
            mss_auto=${'$'}(iptables -w 2 -t mangle -S GNM_MSS 2>/dev/null | grep -c -- '--clamp-mss-to-pmtu')

            # 6. Socket Stats
            tcp_inuse=${'$'}(cat /proc/net/sockstat 2>/dev/null | grep 'TCP:' | awk '{print ${'$'}3}')
            udp_inuse=${'$'}(cat /proc/net/sockstat 2>/dev/null | grep 'UDP:' | awk '{print ${'$'}3}')
            tcp_rmem_val=${'$'}(cat /proc/sys/net/ipv4/tcp_rmem 2>/dev/null || echo "4096 87380 16777216")
            tcp_wmem_val=${'$'}(cat /proc/sys/net/ipv4/tcp_wmem 2>/dev/null || echo "4096 65536 16777216")
            rmem_default=${'$'}(cat /proc/sys/net/core/rmem_default 2>/dev/null || echo 0)
            rmem_max=${'$'}(cat /proc/sys/net/core/rmem_max 2>/dev/null || echo 0)
            wmem_default=${'$'}(cat /proc/sys/net/core/wmem_default 2>/dev/null || echo 0)
            wmem_max=${'$'}(cat /proc/sys/net/core/wmem_max 2>/dev/null || echo 0)
            netdev_backlog=${'$'}(cat /proc/sys/net/core/netdev_max_backlog 2>/dev/null || echo 0)
            udp_wmem_min=${'$'}(cat /proc/sys/net/ipv4/udp_wmem_min 2>/dev/null || echo 0)

            echo "${'$'}val_rules|${'$'}low_lat|${'$'}cork|${'$'}keep|${'$'}udp_min|${'$'}cc|${'$'}swlan_mtu|${'$'}rmnet_mtu|${'$'}rndis_mtu|${'$'}swlan_qlen|${'$'}vip_ip|${'$'}mss_val|${'$'}avail_cc|${'$'}dscp_rules|${'$'}tcp_inuse|${'$'}udp_inuse|${'$'}tcp_rmem_val|${'$'}tcp_wmem_val|${'$'}mss_auto|${'$'}tcp_ecn|${'$'}rmem_default|${'$'}rmem_max|${'$'}wmem_default|${'$'}wmem_max|${'$'}netdev_backlog|${'$'}udp_wmem_min"
        """.trimIndent()

        val raw = RootShell.run(script).stdout.trim()
        val parts = raw.split("|")

        val valRules = (parts.getOrNull(0)?.trim()?.toIntOrNull() ?: 0) > 0
        val lowLat = parts.getOrNull(1)?.trim() == "1"
        val corkDis = parts.getOrNull(2)?.trim() == "0"
        val keepActive = (parts.getOrNull(3)?.trim()?.toIntOrNull() ?: 7200) < 1000 && RootShell.run("test -f /data/adb/galaxy_suite_companion/packet_optimizer/keepalive.before").success
        val udpMin = parts.getOrNull(4)?.trim()?.toIntOrNull() ?: 4096
        val udpBoost = udpMin >= 16384 && RootShell.run("test -f /data/adb/galaxy_suite_companion/packet_optimizer/udp_buffers.before").success
        val cc = parts.getOrNull(5)?.trim()?.ifBlank { "cubic" } ?: "cubic"
        val swlanMtu = parts.getOrNull(6)?.trim()?.toIntOrNull() ?: 1500
        val rmnetMtu = parts.getOrNull(7)?.trim()?.toIntOrNull() ?: 1400
        val rndisMtu = parts.getOrNull(8)?.trim()?.toIntOrNull() ?: 1400
        val vipIp = parts.getOrNull(10)?.trim() ?: ""
        val mssVal = parts.getOrNull(11)?.trim()?.toIntOrNull() ?: 0
        val availCc = parts.getOrNull(12)?.trim()?.split(Regex("""\s+"""))?.filter { it.isNotBlank() } ?: listOf("cubic", "bic", "reno")
        val dscpActive = (parts.getOrNull(13)?.trim()?.toIntOrNull() ?: 0) > 0
        val tcpInUse = parts.getOrNull(14)?.trim()?.toIntOrNull() ?: 0
        val udpInUse = parts.getOrNull(15)?.trim()?.toIntOrNull() ?: 0
        val tcpRmem = parts.getOrNull(16)?.trim() ?: "4096 87380 16777216"
        val tcpWmem = parts.getOrNull(17)?.trim() ?: "4096 65536 16777216"
        val mssAuto = (parts.getOrNull(18)?.trim()?.toIntOrNull() ?: 0) > 0
        val tcpEcn = parts.getOrNull(19)?.trim()?.toIntOrNull()?.takeIf { it in 0..2 } ?: 2
        val rmemDefault = parts.getOrNull(20)?.trim()?.toIntOrNull() ?: 0
        val rmemMax = parts.getOrNull(21)?.trim()?.toIntOrNull() ?: 0
        val wmemDefault = parts.getOrNull(22)?.trim()?.toIntOrNull() ?: 0
        val wmemMax = parts.getOrNull(23)?.trim()?.toIntOrNull() ?: 0
        val netdevBacklog = parts.getOrNull(24)?.trim()?.toIntOrNull() ?: 0
        val udpWmemMin = parts.getOrNull(25)?.trim()?.toIntOrNull() ?: 0
        val (defaultQdisc, qdiscStates, availableQdiscs) = readQueueDisciplineState()
        val (availableClassifiers, availableActions) = readTcFilterCapabilities()
        val tbfSupported = RootShell.run("zcat /proc/config.gz 2>/dev/null | grep -qx 'CONFIG_NET_SCH_TBF=y' && echo 1 || echo 0").stdout.trim() == "1" && isTcQdiscAvailable("tbf")
        val htbSupported = RootShell.run("zcat /proc/config.gz 2>/dev/null | grep -qx 'CONFIG_NET_SCH_HTB=y' && echo 1 || echo 0").stdout.trim() == "1" && isTcQdiscAvailable("htb")
        val cakeBuilt = RootShell.run("zcat /proc/config.gz 2>/dev/null | grep -qx 'CONFIG_NET_SCH_CAKE=y' && echo 1 || echo 0").stdout.trim() == "1"
        val ingressRedirectSupported = RootShell.run(
            "cfg_file=/data/local/tmp/gnm_kcfg_\$\$; trap 'rm -f \"\$cfg_file\"' EXIT; zcat /proc/config.gz 2>/dev/null > \"\$cfg_file\" && grep -qx 'CONFIG_NET_SCH_INGRESS=y' \"\$cfg_file\" && grep -qx 'CONFIG_IFB=y' \"\$cfg_file\" && grep -qx 'CONFIG_NET_ACT_MIRRED=y' \"\$cfg_file\" && echo 1 || echo 0"
        ).stdout.trim() == "1"

        val (companionVer, companionCode) = installedCompanionVersion()
        val rndisOut = RootShell.run(
            "avail=0; [ -e /sys/module/usb_f_rndis/parameters/rndis_dl_max_pkt_per_xfer ] && avail=1; " +
                "ovr=0; [ -r /data/adb/galaxy_suite_companion/rndis_tuning ] && ovr=1; " +
                "dl=\$(cat /sys/module/usb_f_rndis/parameters/rndis_dl_max_pkt_per_xfer 2>/dev/null || echo 4); " +
                "ul=\$(cat /sys/module/usb_f_rndis/parameters/rndis_ul_max_pkt_per_xfer 2>/dev/null || echo 4); " +
                "gso=\$(cat /sys/module/u_ether/parameters/rndis_gso 2>/dev/null || echo 1); " +
                "wake=\$(cat /sys/module/u_ether/parameters/tx_wakeup_threshold 2>/dev/null || echo 32); " +
                "qm=\$(cat /sys/module/u_ether/parameters/qmult 2>/dev/null || echo 30); " +
                "echo \"\$avail|\$ovr|\$dl|\$ul|\$gso|\$wake|\$qm\""
        ).stdout.trim().split('|')
        val rndisAvail = rndisOut.getOrNull(0) == "1"
        val rndisOvr = rndisOut.getOrNull(1) == "1"
        val rndisState = RndisTuningSettings(
            dlMaxPktPerXfer = rndisOut.getOrNull(2)?.toIntOrNull()?.takeIf { it in 1..32 } ?: 4,
            ulMaxPktPerXfer = rndisOut.getOrNull(3)?.toIntOrNull()?.takeIf { it in 1..32 } ?: 4,
            rndisGso = (rndisOut.getOrNull(4)?.toIntOrNull() ?: 1) == 1,
            txWakeupThreshold = rndisOut.getOrNull(5)?.toIntOrNull()?.takeIf { it in 1..128 } ?: 32,
            qmult = rndisOut.getOrNull(6)?.toIntOrNull()?.takeIf { it in 4..128 } ?: 30
        )
        val trOut = RootShell.run(
            "ovr=0; [ -r /data/adb/galaxy_suite_companion/packet_optimizer/transport.override ] && ovr=1; " +
                "tfo=\$(sysctl -n net.ipv4.tcp_fastopen 2>/dev/null || echo 3); " +
                "ssai=\$(sysctl -n net.ipv4.tcp_slow_start_after_idle 2>/dev/null || echo 0); " +
                "notsent=\$(sysctl -n net.ipv4.tcp_notsent_lowat 2>/dev/null || echo 131072); " +
                "budget=\$(sysctl -n net.core.netdev_budget 2>/dev/null || echo 1200); " +
                "busecs=\$(sysctl -n net.core.netdev_budget_usecs 2>/dev/null || echo 8000); " +
                "rfe=\$(sysctl -n net.core.rps_sock_flow_entries 2>/dev/null || echo 32768); " +
                "bread=\$(sysctl -n net.core.busy_read 2>/dev/null || echo 0); " +
                "bpoll=\$(sysctl -n net.core.busy_poll 2>/dev/null || echo 0); " +
                "echo \"\$ovr|\$tfo|\$ssai|\$notsent|\$budget|\$busecs|\$rfe|\$bread|\$bpoll\""
        ).stdout.trim().split('|')
        val trOvr = trOut.getOrNull(0) == "1"
        val trState = TransportTuningSettings(
            tcpFastOpen = trOut.getOrNull(1)?.toIntOrNull()?.takeIf { it in 0..3 } ?: 3,
            tcpSlowStartAfterIdle = (trOut.getOrNull(2)?.toIntOrNull() ?: 0) == 1,
            tcpNotsentLowat = trOut.getOrNull(3)?.toIntOrNull()?.takeIf { it in 0..16777216 } ?: 131072,
            netdevBudget = trOut.getOrNull(4)?.toIntOrNull()?.takeIf { it in 64..16384 } ?: 1200,
            netdevBudgetUsecs = trOut.getOrNull(5)?.toIntOrNull()?.takeIf { it in 500..100000 } ?: 8000,
            rpsSockFlowEntries = trOut.getOrNull(6)?.toIntOrNull()?.takeIf { it in 0..262144 } ?: 32768,
            busyRead = trOut.getOrNull(7)?.toIntOrNull()?.takeIf { it in 0..1000 } ?: 0,
            busyPoll = trOut.getOrNull(8)?.toIntOrNull()?.takeIf { it in 0..1000 } ?: 0
        )

        PacketOptimizerStatus(
            valorantQosActive = valRules,
            tcpLowLatencyActive = lowLat,
            autocorkingDisabled = corkDis,
            websocketKeepaliveActive = keepActive,
            liveKeepaliveTimeSeconds = parts.getOrNull(3)?.trim()?.toIntOrNull() ?: 7200,
            udpBufferBoostActive = udpBoost,
            bufferbloatQueueActive = qdiscStates.any { it.rootKind in setOf("fq_codel", "cake") || it.childKinds.any { child -> child in setOf("fq_codel", "cake") } },
            dscpPrioritizationActive = dscpActive,
            swlanMtu = swlanMtu,
            rmnetMtu = rmnetMtu,
            rndisMtu = rndisMtu,
            tcpMssClamp = mssVal,
            tcpMssAutoClamp = mssAuto,
            currentCongestionControl = cc,
            availableCongestionControls = availCc,
            vipGamingIp = vipIp,
            tcpSocketsInUse = tcpInUse,
            udpSocketsInUse = udpInUse,
            tcpRmem = tcpRmem,
            tcpWmem = tcpWmem,
            udpRmemMin = udpMin,
            udpWmemMin = udpWmemMin,
            tcpEcnMode = tcpEcn,
            rmemDefault = rmemDefault,
            rmemMax = rmemMax,
            wmemDefault = wmemDefault,
            wmemMax = wmemMax,
            netdevMaxBacklog = netdevBacklog,
            socketTuningSnapshotAvailable = RootShell.run("test -r /data/adb/galaxy_suite_companion/packet_optimizer/udp_buffers.before").success,
            defaultQueueDiscipline = defaultQdisc,
            interfaceQueueDisciplines = qdiscStates,
            availableQueueDisciplines = availableQdiscs,
            availableTcClassifiers = availableClassifiers,
            availableTcActions = availableActions,
            tbfSupported = tbfSupported,
            htbSupported = htbSupported,
            cakeKernelCompiled = cakeBuilt,
            ingressRedirectKernelSupported = ingressRedirectSupported,
            androidManagedClsactInterfaces = qdiscStates.filter { it.hasClsact }.map { it.interfaceName },
            companionServiceInstalled = isCompanionServiceInstalled(),
            companionVersion = companionVer,
            companionVersionCode = companionCode ?: 0,
            rndisTuning = rndisState,
            rndisParamsAvailable = rndisAvail,
            rndisOverrideSaved = rndisOvr,
            transportTuning = trState,
            transportOverrideSaved = trOvr
        )
    }

    suspend fun applyValorantOptimization(enable: Boolean): String = withContext(Dispatchers.IO) {
        val cmd = """
            if [ "$enable" = "true" ]; then
                iptables -w 2 -t mangle -N GNM_GAME_QOS 2>/dev/null || iptables -w 2 -t mangle -L GNM_GAME_QOS -n >/dev/null 2>&1 || exit 1
                iptables -w 2 -t mangle -C FORWARD -j GNM_GAME_QOS 2>/dev/null || iptables -w 2 -t mangle -I FORWARD 1 -j GNM_GAME_QOS || exit 1
                iptables -w 2 -t mangle -F GNM_GAME_QOS || exit 1
                iptables -w 2 -t mangle -A GNM_GAME_QOS -p udp -m multiport --dports 7000:8000,50000:65000 -j DSCP --set-dscp-class EF || exit 1
                iptables -w 2 -t mangle -A GNM_GAME_QOS -p udp -m multiport --sports 7000:8000,50000:65000 -j DSCP --set-dscp-class EF || exit 1
                iptables -w 2 -t mangle -A GNM_GAME_QOS -p udp -m multiport --dports 3478,6112:6119 -j DSCP --set-dscp-class CS5 || exit 1
                iptables -w 2 -t mangle -A GNM_GAME_QOS -p udp -m multiport --sports 3478,6112:6119 -j DSCP --set-dscp-class CS5 || exit 1
                echo 'Game/voice DSCP rules installed in the app-owned chain. This does not guarantee network priority.'
            else
                while iptables -w 2 -t mangle -C FORWARD -j GNM_GAME_QOS 2>/dev/null; do
                    iptables -w 2 -t mangle -D FORWARD -j GNM_GAME_QOS || exit 1
                done
                iptables -w 2 -t mangle -F GNM_GAME_QOS 2>/dev/null
                iptables -w 2 -t mangle -X GNM_GAME_QOS 2>/dev/null
                echo 'App-owned game/voice DSCP rules removed; unrelated mangle rules were left unchanged.'
            fi
        """.trimIndent()
        val result = RootShell.run(cmd)
        result.output.ifBlank { if (result.success) "DSCP update completed." else "DSCP update failed (exit ${result.exitCode})." }
    }

    suspend fun setTcpLowLatency(enable: Boolean): String = withContext(Dispatchers.IO) {
        val value = if (enable) 1 else 0
        val result = RootShell.run("[ -e /proc/sys/net/ipv4/tcp_low_latency ] || exit 4; echo $value > /proc/sys/net/ipv4/tcp_low_latency 2>/dev/null || exit 1; actual=\$(cat /proc/sys/net/ipv4/tcp_low_latency 2>/dev/null); [ \"\$actual\" = '$value' ] || exit 2; echo 'tcp_low_latency=$value'")
        result.output.ifBlank { if (result.success) "TCP low-latency flag updated." else "Kernel did not accept the TCP low-latency flag (exit ${result.exitCode})." }
    }

    suspend fun setWebSocketOptimization(enable: Boolean): String = withContext(Dispatchers.IO) {
        val cmd = if (enable) {
            """
                state_dir=/data/adb/galaxy_suite_companion/packet_optimizer
                state_file=${'$'}state_dir/keepalive.before
                mkdir -p "${'$'}state_dir" || exit 1
                if [ ! -f "${'$'}state_file" ]; then
                    {
                        printf 'time=%s\n' "${'$'}(cat /proc/sys/net/ipv4/tcp_keepalive_time 2>/dev/null)"
                        printf 'interval=%s\n' "${'$'}(cat /proc/sys/net/ipv4/tcp_keepalive_intvl 2>/dev/null)"
                        printf 'probes=%s\n' "${'$'}(cat /proc/sys/net/ipv4/tcp_keepalive_probes 2>/dev/null)"
                    } > "${'$'}state_file.tmp" && chmod 600 "${'$'}state_file.tmp" && mv "${'$'}state_file.tmp" "${'$'}state_file" || exit 1
                fi
                echo 60 > /proc/sys/net/ipv4/tcp_keepalive_time 2>/dev/null
                echo 10 > /proc/sys/net/ipv4/tcp_keepalive_intvl 2>/dev/null
                echo 5 > /proc/sys/net/ipv4/tcp_keepalive_probes 2>/dev/null
                actual=${'$'}(cat /proc/sys/net/ipv4/tcp_keepalive_time 2>/dev/null)
                [ "${'$'}actual" = 60 ] || exit 2
                echo 'TCP socket keepalive set to 60 seconds; UDP WebRTC media is unaffected.'
            """.trimIndent()
        } else {
            """
                state_file=/data/adb/galaxy_suite_companion/packet_optimizer/keepalive.before
                [ -r "${'$'}state_file" ] || { echo 'No saved pre-change TCP keepalive values; left current settings unchanged.'; exit 0; }
                while IFS='=' read -r key value; do
                    case "${'$'}key" in
                        time) path=/proc/sys/net/ipv4/tcp_keepalive_time ;;
                        interval) path=/proc/sys/net/ipv4/tcp_keepalive_intvl ;;
                        probes) path=/proc/sys/net/ipv4/tcp_keepalive_probes ;;
                        *) continue ;;
                    esac
                    case "${'$'}value" in ''|*[!0-9]*) continue ;; esac
                    echo "${'$'}value" > "${'$'}path" 2>/dev/null
                done < "${'$'}state_file"
                rm -f "${'$'}state_file"
                echo 'Restored TCP keepalive values saved before this optimizer changed them.'
            """.trimIndent()
        }
        val result = RootShell.run(cmd)
        result.output.ifBlank { if (result.success) "TCP keepalive update completed." else "TCP keepalive update failed (exit ${result.exitCode})." }
    }

    suspend fun setTcpAutoCorking(disable: Boolean): String = withContext(Dispatchers.IO) {
        val value = if (disable) 0 else 1
        val result = RootShell.run("[ -e /proc/sys/net/ipv4/tcp_autocorking ] || exit 4; echo $value > /proc/sys/net/ipv4/tcp_autocorking 2>/dev/null || exit 1; actual=\$(cat /proc/sys/net/ipv4/tcp_autocorking 2>/dev/null); [ \"\$actual\" = '$value' ] || exit 2; echo 'tcp_autocorking=$value'")
        result.output.ifBlank { if (result.success) "TCP autocorking updated." else "Kernel did not accept the TCP autocorking value (exit ${result.exitCode})." }
    }

    suspend fun setTcpEcnMode(mode: Int): String = withContext(Dispatchers.IO) {
        if (mode !in 0..2) return@withContext "TCP ECN mode must be 0, 1, or 2."
        val result = RootShell.run("[ -e /proc/sys/net/ipv4/tcp_ecn ] || exit 4; echo $mode > /proc/sys/net/ipv4/tcp_ecn 2>/dev/null || exit 1; actual=\$(cat /proc/sys/net/ipv4/tcp_ecn 2>/dev/null); [ \"\$actual\" = '$mode' ] || exit 2; echo 'tcp_ecn=$mode'")
        result.output.ifBlank { if (result.success) "TCP ECN mode updated." else "Kernel did not accept TCP ECN mode (exit ${result.exitCode})." }
    }

    suspend fun applySocketTuning(settings: SocketTuningSettings): String = withContext(Dispatchers.IO) {
        settings.validationError()?.let { return@withContext it }
        val tcpReceive = settings.tcpReceive.joinToString(" ")
        val tcpTransmit = settings.tcpTransmit.joinToString(" ")
        val script = """
            state_dir=/data/adb/galaxy_suite_companion/packet_optimizer
            state_file="${'$'}state_dir/udp_buffers.before"
            mkdir -p "${'$'}state_dir" || exit 1
            if [ ! -f "${'$'}state_file" ]; then
                {
                    printf 'udp_rmem_min=%s\n' "${'$'}(cat /proc/sys/net/ipv4/udp_rmem_min 2>/dev/null)"
                    printf 'udp_wmem_min=%s\n' "${'$'}(cat /proc/sys/net/ipv4/udp_wmem_min 2>/dev/null)"
                    printf 'rmem_default=%s\n' "${'$'}(cat /proc/sys/net/core/rmem_default 2>/dev/null)"
                    printf 'rmem_max=%s\n' "${'$'}(cat /proc/sys/net/core/rmem_max 2>/dev/null)"
                    printf 'wmem_default=%s\n' "${'$'}(cat /proc/sys/net/core/wmem_default 2>/dev/null)"
                    printf 'wmem_max=%s\n' "${'$'}(cat /proc/sys/net/core/wmem_max 2>/dev/null)"
                    printf 'netdev_max_backlog=%s\n' "${'$'}(cat /proc/sys/net/core/netdev_max_backlog 2>/dev/null)"
                    printf 'somaxconn=%s\n' "${'$'}(cat /proc/sys/net/core/somaxconn 2>/dev/null)"
                    printf 'tcp_rmem=%s\n' "${'$'}(cat /proc/sys/net/ipv4/tcp_rmem 2>/dev/null)"
                    printf 'tcp_wmem=%s\n' "${'$'}(cat /proc/sys/net/ipv4/tcp_wmem 2>/dev/null)"
                } > "${'$'}state_file.tmp" && chmod 600 "${'$'}state_file.tmp" && mv "${'$'}state_file.tmp" "${'$'}state_file" || exit 2
            fi
            restore_saved() {
                while IFS='=' read -r key value; do
                    case "${'$'}key" in
                        udp_rmem_min) path=/proc/sys/net/ipv4/udp_rmem_min ;;
                        udp_wmem_min) path=/proc/sys/net/ipv4/udp_wmem_min ;;
                        rmem_default) path=/proc/sys/net/core/rmem_default ;;
                        rmem_max) path=/proc/sys/net/core/rmem_max ;;
                        wmem_default) path=/proc/sys/net/core/wmem_default ;;
                        wmem_max) path=/proc/sys/net/core/wmem_max ;;
                        netdev_max_backlog) path=/proc/sys/net/core/netdev_max_backlog ;;
                        tcp_rmem) path=/proc/sys/net/ipv4/tcp_rmem ;;
                        tcp_wmem) path=/proc/sys/net/ipv4/tcp_wmem ;;
                        *) continue ;;
                    esac
                    echo "${'$'}value" > "${'$'}path" 2>/dev/null
                done < "${'$'}state_file"
            }
            write_value() {
                printf '%s\n' "${'$'}2" > "${'$'}1" 2>/dev/null || { restore_saved; return 1; }
                actual=${'$'}(cat "${'$'}1" 2>/dev/null | tr -s ' \t' ' ')
                expected=${'$'}(printf '%s' "${'$'}2" | tr -s ' \t' ' ')
                [ "${'$'}actual" = "${'$'}expected" ] || { restore_saved; return 1; }
            }
            write_value /proc/sys/net/core/rmem_default '${settings.receiveDefault}' || { echo 'Receive default buffer was rejected; prior values restored.'; exit 3; }
            write_value /proc/sys/net/core/rmem_max '${settings.receiveMaximum}' || { echo 'Receive maximum was rejected; prior values restored.'; exit 4; }
            write_value /proc/sys/net/core/wmem_default '${settings.transmitDefault}' || { echo 'Transmit default buffer was rejected; prior values restored.'; exit 5; }
            write_value /proc/sys/net/core/wmem_max '${settings.transmitMaximum}' || { echo 'Transmit maximum was rejected; prior values restored.'; exit 6; }
            write_value /proc/sys/net/ipv4/udp_rmem_min '${settings.udpReceiveMinimum}' || { echo 'UDP receive minimum was rejected; prior values restored.'; exit 7; }
            write_value /proc/sys/net/ipv4/udp_wmem_min '${settings.udpTransmitMinimum}' || { echo 'UDP transmit minimum was rejected; prior values restored.'; exit 8; }
            write_value /proc/sys/net/ipv4/tcp_rmem '${tcpReceive}' || { echo 'TCP receive triplet was rejected; prior values restored.'; exit 9; }
            write_value /proc/sys/net/ipv4/tcp_wmem '${tcpTransmit}' || { echo 'TCP transmit triplet was rejected; prior values restored.'; exit 10; }
            write_value /proc/sys/net/core/netdev_max_backlog '${settings.networkBacklog}' || { echo 'Network receive backlog was rejected; prior values restored.'; exit 11; }
            touch "${'$'}state_dir/socket_custom" 2>/dev/null || true
            echo 'Socket buffer and receive-backlog settings applied and verified. Companion will respect them; previous values are saved for Reset.'
        """.trimIndent()
        val result = RootShell.run(script)
        result.output.ifBlank { "Could not apply socket tuning (exit ${result.exitCode})." }
    }

    suspend fun setUdpBufferOptimization(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) return@withContext "The fixed global buffer profile is disabled: it can lower the live limits on this kernel and raises memory use. Existing saved values can still be restored with Reset."
        val cmd = if (enable) {
            """
                state_dir=/data/adb/galaxy_suite_companion/packet_optimizer
                state_file=${'$'}state_dir/udp_buffers.before
                mkdir -p "${'$'}state_dir" || exit 1
                if [ ! -f "${'$'}state_file" ]; then
                    {
                        printf 'udp_rmem_min=%s\n' "${'$'}(cat /proc/sys/net/ipv4/udp_rmem_min 2>/dev/null)"
                        printf 'udp_wmem_min=%s\n' "${'$'}(cat /proc/sys/net/ipv4/udp_wmem_min 2>/dev/null)"
                        printf 'rmem_default=%s\n' "${'$'}(cat /proc/sys/net/core/rmem_default 2>/dev/null)"
                        printf 'rmem_max=%s\n' "${'$'}(cat /proc/sys/net/core/rmem_max 2>/dev/null)"
                        printf 'wmem_default=%s\n' "${'$'}(cat /proc/sys/net/core/wmem_default 2>/dev/null)"
                        printf 'wmem_max=%s\n' "${'$'}(cat /proc/sys/net/core/wmem_max 2>/dev/null)"
                        printf 'netdev_max_backlog=%s\n' "${'$'}(cat /proc/sys/net/core/netdev_max_backlog 2>/dev/null)"
                        printf 'somaxconn=%s\n' "${'$'}(cat /proc/sys/net/core/somaxconn 2>/dev/null)"
                        printf 'tcp_rmem=%s\n' "${'$'}(cat /proc/sys/net/ipv4/tcp_rmem 2>/dev/null)"
                        printf 'tcp_wmem=%s\n' "${'$'}(cat /proc/sys/net/ipv4/tcp_wmem 2>/dev/null)"
                    } > "${'$'}state_file.tmp" && chmod 600 "${'$'}state_file.tmp" && mv "${'$'}state_file.tmp" "${'$'}state_file" || exit 1
                fi
                echo 16384 > /proc/sys/net/ipv4/udp_rmem_min 2>/dev/null
                echo 16384 > /proc/sys/net/ipv4/udp_wmem_min 2>/dev/null
                echo 262144 > /proc/sys/net/core/rmem_default 2>/dev/null
                echo 16777216 > /proc/sys/net/core/rmem_max 2>/dev/null
                echo 262144 > /proc/sys/net/core/wmem_default 2>/dev/null
                echo 16777216 > /proc/sys/net/core/wmem_max 2>/dev/null
                echo "4096 87380 16777216" > /proc/sys/net/ipv4/tcp_rmem 2>/dev/null
                echo "4096 65536 16777216" > /proc/sys/net/ipv4/tcp_wmem 2>/dev/null
                echo 10000 > /proc/sys/net/core/netdev_max_backlog 2>/dev/null
                echo 4096 > /proc/sys/net/core/somaxconn 2>/dev/null
                actual=${'$'}(cat /proc/sys/net/ipv4/udp_rmem_min 2>/dev/null)
                [ "${'$'}actual" = 16384 ] || exit 2
                echo 'UDP/socket buffer profile applied and read back. Higher memory caps can increase memory use and do not guarantee lower packet loss.'
            """.trimIndent()
        } else {
            """
                state_file=/data/adb/galaxy_suite_companion/packet_optimizer/udp_buffers.before
                [ -r "${'$'}state_file" ] || { echo 'No saved pre-change socket values; left current settings unchanged.'; exit 0; }
                while IFS='=' read -r key value; do
                    case "${'$'}key" in
                        udp_rmem_min) path=/proc/sys/net/ipv4/udp_rmem_min ;;
                        udp_wmem_min) path=/proc/sys/net/ipv4/udp_wmem_min ;;
                        rmem_default) path=/proc/sys/net/core/rmem_default ;;
                        rmem_max) path=/proc/sys/net/core/rmem_max ;;
                        wmem_default) path=/proc/sys/net/core/wmem_default ;;
                        wmem_max) path=/proc/sys/net/core/wmem_max ;;
                        netdev_max_backlog) path=/proc/sys/net/core/netdev_max_backlog ;;
                        somaxconn) path=/proc/sys/net/core/somaxconn ;;
                        tcp_rmem) path=/proc/sys/net/ipv4/tcp_rmem ;;
                        tcp_wmem) path=/proc/sys/net/ipv4/tcp_wmem ;;
                        *) continue ;;
                    esac
                    case "${'$'}value" in ''|*[!0-9\ ]*) continue ;; esac
                    echo "${'$'}value" > "${'$'}path" 2>/dev/null
                done < "${'$'}state_file"
                rm -f "${'$'}state_file" /data/adb/galaxy_suite_companion/packet_optimizer/socket_custom
                echo 'Restored socket and backlog settings saved before this optimizer changed them.'
            """.trimIndent()
        }
        val result = RootShell.run(cmd)
        result.output.ifBlank { if (result.success) "UDP buffer update completed." else "UDP buffer update failed (exit ${result.exitCode})." }
    }

    suspend fun setInterfaceMtu(iface: String, mtu: Int): String = withContext(Dispatchers.IO) {
        if (!iface.matches(Regex("[A-Za-z0-9_.-]{1,15}")) || mtu !in 576..9000) {
            return@withContext "Invalid interface or MTU value."
        }
        val request = InterfaceEditRequest(mtu = mtu)
        val result = NetMgr.applyInterfaceSettings(iface, request)
        if (!result.startsWith("Updated ")) return@withContext result
        kotlinx.coroutines.delay(3500)
        val verification = NetMgr.verifyInterfaceSettings(iface, request)
        if (verification.isBlank()) "$result Live MTU verified."
        else "$result Verification failed: $verification. Android or the driver may own and restore this MTU."
    }

    suspend fun setMssClamping(targetMss: Int, clampToPmtu: Boolean): String = withContext(Dispatchers.IO) {
        if (!clampToPmtu && targetMss !in 536..1460) return@withContext "Fixed TCP MSS must be from 536 to 1460 bytes."
        val cmd = """
            iptables -w 2 -t mangle -N GNM_MSS 2>/dev/null || iptables -w 2 -t mangle -L GNM_MSS -n >/dev/null 2>&1 || exit 1
            iptables -w 2 -t mangle -C FORWARD -j GNM_MSS 2>/dev/null || iptables -w 2 -t mangle -I FORWARD 1 -j GNM_MSS || exit 1
            iptables -w 2 -t mangle -F GNM_MSS || exit 1
            if [ "$clampToPmtu" = "true" ]; then
                iptables -w 2 -t mangle -A GNM_MSS -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu || exit 1
                echo 'TCP SYN MSS now follows path-MTU clamping in the app-owned chain.'
            else
                iptables -w 2 -t mangle -A GNM_MSS -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --set-mss '$targetMss' || exit 1
                echo 'TCP SYN MSS set to $targetMss in the app-owned chain; path MTU may make this value unsuitable.'
            fi
        """.trimIndent()
        val result = RootShell.run(cmd)
        result.output.ifBlank { "Could not update TCP MSS rules (exit ${result.exitCode})." }
    }

    suspend fun setMssClampingEnabled(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) return@withContext setMssClamping(0, true)
        val result = RootShell.run(
            "iptables -w 2 -t mangle -D FORWARD -j GNM_MSS 2>/dev/null || true; " +
                "iptables -w 2 -t mangle -F GNM_MSS 2>/dev/null || true; " +
                "iptables -w 2 -t mangle -X GNM_MSS 2>/dev/null || true; " +
                "if iptables -w 2 -t mangle -S GNM_MSS >/dev/null 2>&1; then echo 'Could not remove the app-owned MSS rule.'; exit 1; fi; " +
                "echo 'Removed the app-owned MSS rule; Android and the network stack resume their normal path-MTU handling.'"
        )
        result.output.ifBlank { "Could not update TCP MSS rules (exit ${result.exitCode})." }
    }

    suspend fun setTcpCongestionControl(cc: String): String = withContext(Dispatchers.IO) {
        if (!cc.matches(Regex("[A-Za-z0-9_-]{1,32}"))) return@withContext "Invalid congestion-control name."
        val cmd = """
            available=${'$'}(cat /proc/sys/net/ipv4/tcp_available_congestion_control 2>/dev/null)
            case " ${'$'}available " in *" $cc "*) ;; *) echo 'That congestion-control algorithm is unavailable.'; exit 2 ;; esac
            echo '$cc' > /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null || exit 1
            cur=${'$'}(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null)
            [ "${'$'}cur" = '$cc' ] || exit 3
            echo "TCP congestion control set to '${'$'}cur'."
        """.trimIndent()
        val result = RootShell.run(cmd)
        result.output.ifBlank { "Could not set congestion control (exit ${result.exitCode})." }
    }

    suspend fun setInterfaceQueueDiscipline(iface: String, kind: String): String = withContext(Dispatchers.IO) {
        if (!interfaceNamePattern.matches(iface) || kind !in simpleQdiscKinds) return@withContext "Use the advanced qdisc editor for this scheduler."
        outdatedCompanionQdiscBlock()?.let { return@withContext it }
        if (kind !in readQueueDisciplineState().third) return@withContext "$kind is not reported as built into the running kernel."
        val script = """
            dev='${iface}'
            desired='${kind}'
            [ -d "/sys/class/net/${'$'}dev" ] || { echo "${'$'}dev is not present."; exit 4; }
            output=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null) || { echo 'tc could not read the active qdisc.'; exit 5; }
            root=${'$'}(printf '%s\n' "${'$'}output" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "root" { print ${'$'}2; exit }')
            if [ "${'$'}root" = mq ]; then
                parents=${'$'}(printf '%s\n' "${'$'}output" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "parent" { print ${'$'}5 }')
                [ -n "${'$'}parents" ] || { echo 'Multiqueue device has no visible transmit-queue children.'; exit 6; }
                for parent in ${'$'}parents; do
                    current=${'$'}(printf '%s\n' "${'$'}output" | awk -v p="${'$'}parent" '${'$'}1 == "qdisc" && ${'$'}4 == "parent" && ${'$'}5 == p { print ${'$'}2; exit }')
                    [ "${'$'}current" = "${'$'}desired" ] || tc qdisc replace dev "${'$'}dev" parent "${'$'}parent" "${'$'}desired" || exit 7
                done
                after=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null)
                count=${'$'}(printf '%s\n' "${'$'}after" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "parent" { count++; if (${ '$' }2 != "${'$'}desired") bad=1 } END { if (count > 0 && !bad) print count; else exit 1 }') || { echo 'Could not verify all multiqueue child schedulers.'; exit 8; }
                child_count=${'$'}count
            else
                tc qdisc replace dev "${'$'}dev" root "${'$'}desired" || { echo "tc rejected ${'$'}desired on ${'$'}dev."; exit 9; }
                current=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null | awk '${'$'}1 == "qdisc" && ${'$'}4 == "root" { print ${'$'}2; exit }')
                [ "${'$'}current" = "${'$'}desired" ] || { echo 'Kernel did not retain the requested root qdisc.'; exit 10; }
                child_count=1
            fi
            override_dir=/data/adb/galaxy_suite_companion/interface_overrides/${iface}
            mkdir -p "${'$'}override_dir" || exit 11
            rm -f "${'$'}override_dir/qdisc_tbf" "${'$'}override_dir/qdisc_htb" "${'$'}override_dir/qdisc_fq_codel" "${'$'}override_dir/qdisc_custom" "${'$'}override_dir/qdisc_test"
            printf '%s\n' "${'$'}desired" > "${'$'}override_dir/qdisc.tmp" && chmod 600 "${'$'}override_dir/qdisc.tmp" && mv "${'$'}override_dir/qdisc.tmp" "${'$'}override_dir/qdisc" || exit 12
            ${saveQdiscStateCommands()}
            echo "Applied and verified ${'$'}desired on ${'$'}dev (${ '$' }child_count transmit queue(s)); parameters stored for companion reapply."
        """.trimIndent()
        val result = RootShell.run(script)
        if (result.success && !isCompanionServiceInstalled()) {
            "${result.output.trim()}${companionReapplyWarning()}"
        } else result.output.ifBlank { "Could not set $kind on $iface (exit ${result.exitCode})." }
    }

    suspend fun applyAdvancedQdisc(iface: String, settings: AdvancedQdiscSettings): String = withContext(Dispatchers.IO) {
        if (!interfaceNamePattern.matches(iface)) return@withContext "Invalid interface name."
        outdatedCompanionQdiscBlock()?.let { return@withContext it }
        val available = readQueueDisciplineState().third
        settings.validationError(available)?.let { return@withContext it }
        val args = settings.options.trim().split(Regex("\\s+")).filter(String::isNotBlank).joinToString(" ")
        val script = """
            dev='$iface'
            desired='${settings.kind}'
            args='${args}'
            [ -d "/sys/class/net/${'$'}dev" ] || { echo "${'$'}dev is not present."; exit 2; }
            output=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null) || { echo 'Could not read the active qdisc.'; exit 3; }
            root=${'$'}(printf '%s\n' "${'$'}output" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "root" { print ${'$'}2; exit }')
            [ -n "${'$'}root" ] || { echo 'No root qdisc was found; interface left unchanged.'; exit 4; }
            [ "${'$'}root" != mq ] || { echo 'Advanced root qdisc editing is disabled for mq interfaces to preserve driver TX queues.'; exit 5; }
            override_dir=/data/adb/galaxy_suite_companion/interface_overrides/${iface}
            if [ "${settings.kind}" = netem ]; then
                [ ! -e "${'$'}override_dir/qdisc" ] && [ ! -e "${'$'}override_dir/qdisc_custom" ] && [ ! -e "${'$'}override_dir/qdisc_tbf" ] && [ ! -e "${'$'}override_dir/qdisc_htb" ] && [ ! -e "${'$'}override_dir/qdisc_fq_codel" ] || { echo 'Clear the saved qdisc override before applying a NETEM test profile.'; exit 6; }
            fi
            set -- ${'$'}args
            tc qdisc replace dev "${'$'}dev" root "${'$'}desired" "${'$'}@" || { echo 'tc rejected these options; the qdisc was not saved.'; exit 7; }
            actual=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null | awk '${'$'}1 == "qdisc" && ${'$'}4 == "root" { print ${'$'}2; exit }')
            [ "${'$'}actual" = "${'$'}desired" ] || { echo "Expected ${'$'}desired but read back ${'$'}actual."; exit 8; }
            mkdir -p "${'$'}override_dir" || exit 9
            if [ "${settings.kind}" = netem ]; then
                rm -f "${'$'}override_dir/qdisc_state"
                printf '%s|%s\n' '${settings.kind}' '${args}' > "${'$'}override_dir/qdisc_test.tmp" && chmod 600 "${'$'}override_dir/qdisc_test.tmp" && mv "${'$'}override_dir/qdisc_test.tmp" "${'$'}override_dir/qdisc_test" || exit 10
                echo 'NETEM is active for testing only and is not saved for boot. Use System default to remove the impairment profile.'
            else
                rm -f "${'$'}override_dir/qdisc_test"
                printf '%s|%s\n' '${settings.kind}' '${args}' > "${'$'}override_dir/qdisc_custom.tmp" && chmod 600 "${'$'}override_dir/qdisc_custom.tmp" && mv "${'$'}override_dir/qdisc_custom.tmp" "${'$'}override_dir/qdisc_custom" || exit 10
                printf '%s\n' '${settings.kind}' > "${'$'}override_dir/qdisc.tmp" && chmod 600 "${'$'}override_dir/qdisc.tmp" && mv "${'$'}override_dir/qdisc.tmp" "${'$'}override_dir/qdisc" || exit 11
                rm -f "${'$'}override_dir/qdisc_tbf" "${'$'}override_dir/qdisc_htb" "${'$'}override_dir/qdisc_fq_codel"
                echo "Applied and verified ${settings.kind}; exact tc arguments saved for companion reapply."
                ${saveQdiscStateCommands()}
            fi
        """.trimIndent()
        val result = RootShell.run(script)
        if (result.success && settings.kind != "netem" && !isCompanionServiceInstalled()) {
            "${result.output.trim()}${companionReapplyWarning()}"
        } else result.output.ifBlank { "Could not configure ${settings.kind} on $iface (exit ${result.exitCode})." }
    }

    suspend fun applyTcFilterRule(iface: String, settings: TcFilterRuleSettings): String = withContext(Dispatchers.IO) {
        if (!interfaceNamePattern.matches(iface)) return@withContext "Invalid interface name."
        val (classifiers, actions) = readTcFilterCapabilities()
        settings.validationError(classifiers, actions)?.let { return@withContext it }
        val matchArgs = TcFilterRuleSettings.tokens(settings.matchArguments).orEmpty().joinToString(" ")
        val actionArgs = TcFilterRuleSettings.tokens(settings.actionArguments).orEmpty().joinToString(" ")
        val preference = if (settings.direction == "ingress") ingressFilterPref else egressFilterPref
        val handle = if (settings.classifier == "fw") matchArgs else filterHandle
        val classifierArgs = if (settings.classifier == "fw") "" else matchArgs
        val filterFile = "/data/adb/galaxy_suite_companion/interface_overrides/${iface}/tc_filter_${settings.direction}"
        val script = """
            dev='$iface'
            direction='${settings.direction}'
            preference='$preference'
            handle='$handle'
            filter_file='$filterFile'
            [ -d "/sys/class/net/${'$'}dev" ] || { echo "${'$'}dev is not present."; exit 2; }
            qdiscs=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null)
            if ! printf '%s\n' "${'$'}qdiscs" | grep -q 'qdisc clsact '; then
                tc qdisc add dev "${'$'}dev" clsact || { echo 'Could not add clsact without replacing the existing root qdisc.'; exit 3; }
            fi
            current=${'$'}(tc filter show dev "${'$'}dev" "${'$'}direction" 2>/dev/null)
            if printf '%s\n' "${'$'}current" | grep -q "pref ${'$'}preference" && ! printf '%s\n' "${'$'}current" | grep -qi "handle ${'$'}handle"; then
                owned_handle=
                if [ -r "${'$'}filter_file" ]; then
                    IFS='|' read -r old_protocol old_classifier old_matches old_actions < "${'$'}filter_file"
                    owned_handle=0x474e4d
                    [ "${'$'}old_classifier" != fw ] || owned_handle=${'$'}old_matches
                fi
                if [ -z "${'$'}owned_handle" ] || ! printf '%s\n' "${'$'}current" | grep -qi "handle ${'$'}owned_handle"; then
                    echo "Preference ${'$'}preference is already used by another filter; app left it untouched."
                    exit 4
                fi
                if [ "${'$'}owned_handle" != "${'$'}handle" ]; then
                    echo 'The saved app filter uses a different handle; remove it before replacing this rule.'
                    exit 4
                fi
            fi
            tc filter replace dev "${'$'}dev" "${'$'}direction" protocol '${settings.protocol}' pref "${'$'}preference" handle "${'$'}handle" '${settings.classifier}' ${classifierArgs} action ${actionArgs} || { echo 'tc rejected this filter or action expression.'; exit 5; }
            after=${'$'}(tc filter show dev "${'$'}dev" "${'$'}direction" 2>/dev/null)
            printf '%s\n' "${'$'}after" | grep -q "pref ${'$'}preference" && printf '%s\n' "${'$'}after" | grep -qi "handle ${'$'}handle" || { echo 'Filter verification failed.'; exit 6; }
            mkdir -p "/data/adb/galaxy_suite_companion/interface_overrides/${iface}" || exit 7
            printf '%s\n' '${settings.encode()}' > "${'$'}filter_file.tmp" && chmod 600 "${'$'}filter_file.tmp" && mv "${'$'}filter_file.tmp" "${'$'}filter_file" || exit 8
            echo 'TC filter applied and verified at the app-owned priority/handle; Android and unrelated filters were left in place.'
        """.trimIndent()
        val result = RootShell.run(script)
        if (result.success && !isCompanionServiceInstalled()) {
            "${result.output.trim()}${companionReapplyWarning()}"
        } else result.output.ifBlank { "Could not apply the TC rule on $iface (exit ${result.exitCode})." }
    }

    suspend fun removeTcFilterRule(iface: String, direction: String): String = withContext(Dispatchers.IO) {
        if (!interfaceNamePattern.matches(iface) || direction !in setOf("ingress", "egress")) return@withContext "Invalid interface or filter direction."
        val preference = if (direction == "ingress") ingressFilterPref else egressFilterPref
        val filterFile = "/data/adb/galaxy_suite_companion/interface_overrides/${iface}/tc_filter_${direction}"
        val script = """
            filter_file='$filterFile'
            [ -r "${'$'}filter_file" ] || { echo 'No saved app-owned rule exists for this interface and direction.'; exit 2; }
            IFS='|' read -r protocol classifier matches actions < "${'$'}filter_file"
            handle='$filterHandle'
            [ "${'$'}classifier" != fw ] || handle=${'$'}matches
            if [ -d "/sys/class/net/${iface}" ]; then
                tc filter del dev '${iface}' '${direction}' pref '$preference' handle "${'$'}handle" 2>/dev/null || {
                    current=${'$'}(tc filter show dev '${iface}' '${direction}' 2>/dev/null)
                    printf '%s\n' "${'$'}current" | grep -qi "handle ${'$'}handle" && { echo 'Could not remove the app-owned filter; saved state was retained.'; exit 3; }
                }
            fi
            rm -f "${'$'}filter_file" "${'$'}filter_file.tmp"
            echo 'Removed only the app-owned TC filter; unrelated classifier/action rules were preserved.'
        """.trimIndent()
        val result = RootShell.run(script)
        result.output.ifBlank { "Could not remove the TC rule on $iface (exit ${result.exitCode})." }
    }

    suspend fun setFqCodelOptions(iface: String, options: FqCodelOptions): String = withContext(Dispatchers.IO) {
        if (!interfaceNamePattern.matches(iface)) return@withContext "Invalid interface name."
        outdatedCompanionQdiscBlock()?.let { return@withContext it }
        options.validationError()?.let { return@withContext it }
        if ("fq_codel" !in readQueueDisciplineState().third) return@withContext "FQ-CoDel is not available in both the active kernel and tc frontend."
        val ecn = if (options.ecn) "ecn" else "noecn"
        val commandOptions = "limit ${options.limitPackets} flows ${options.flows} target ${options.targetMs}ms interval ${options.intervalMs}ms quantum ${options.quantumBytes} $ecn"
        val script = """
            dev='${iface}'
            [ -d "/sys/class/net/${'$'}dev" ] || { echo "${'$'}dev is not present."; exit 2; }
            output=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null) || { echo 'Could not read the active qdisc.'; exit 3; }
            root=${'$'}(printf '%s\n' "${'$'}output" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "root" { print ${'$'}2; exit }')
            [ -n "${'$'}root" ] || { echo 'No root qdisc was found; interface left unchanged.'; exit 4; }
            if [ "${'$'}root" = mq ]; then
                parents=${'$'}(printf '%s\n' "${'$'}output" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "parent" { print ${'$'}5 }')
                [ -n "${'$'}parents" ] || { echo 'Multiqueue interface has no visible transmit-queue children.'; exit 5; }
                printf '%s\n' "${'$'}output" | grep -q 'qdisc htb ' && { echo 'FQ-CoDel editor will not replace an HTB hierarchy.'; exit 6; }
                for parent in ${'$'}parents; do
                    tc qdisc replace dev "${'$'}dev" parent "${'$'}parent" fq_codel ${commandOptions} || { echo "FQ-CoDel update failed on TX queue ${'$'}parent."; exit 6; }
                done
            else
                case "${'$'}root" in fq|fq_codel) ;; *) echo "FQ-CoDel editor will not replace the active ${'$'}root root qdisc."; exit 6 ;; esac
                tc qdisc replace dev "${'$'}dev" root fq_codel ${commandOptions} || { echo 'tc or the kernel rejected the FQ-CoDel parameters.'; exit 7; }
            fi
            after=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null)
            printf '%s\n' "${'$'}after" | grep -q 'qdisc fq_codel ' || { echo 'FQ-CoDel was not present after the change.'; exit 8; }
            override_dir=/data/adb/galaxy_suite_companion/interface_overrides/${iface}
            mkdir -p "${'$'}override_dir" || exit 9
            rm -f "${'$'}override_dir/qdisc_htb" "${'$'}override_dir/qdisc_tbf" "${'$'}override_dir/qdisc_custom" "${'$'}override_dir/qdisc_test"
            printf '%s\n' 'fq_codel' > "${'$'}override_dir/qdisc.tmp" && chmod 600 "${'$'}override_dir/qdisc.tmp" && mv "${'$'}override_dir/qdisc.tmp" "${'$'}override_dir/qdisc" || exit 10
            printf '%s\n' '${options.encode()}' > "${'$'}override_dir/qdisc_fq_codel.tmp" && chmod 600 "${'$'}override_dir/qdisc_fq_codel.tmp" && mv "${'$'}override_dir/qdisc_fq_codel.tmp" "${'$'}override_dir/qdisc_fq_codel" || exit 11
            ${saveQdiscStateCommands()}
            echo 'FQ-CoDel parameters applied and verified; saved for companion reapply.'
        """.trimIndent()
        val result = RootShell.run(script)
        if (result.success && !isCompanionServiceInstalled()) {
            "${result.output.trim()}${companionReapplyWarning()}"
        } else result.output.ifBlank { "Could not update FQ-CoDel on $iface (exit ${result.exitCode})." }
    }

    suspend fun setHtbShaper(iface: String, settings: HtbShaperSettings): String = withContext(Dispatchers.IO) {
        if (!interfaceNamePattern.matches(iface)) return@withContext "Invalid interface name."
        outdatedCompanionQdiscBlock()?.let { return@withContext it }
        settings.validationError()?.let { return@withContext it }
        val kernelHasHtb = RootShell.run("zcat /proc/config.gz 2>/dev/null | grep -qx 'CONFIG_NET_SCH_HTB=y'").success
        if (!kernelHasHtb || !isTcQdiscAvailable("htb")) return@withContext "HTB shaping is unavailable in the running kernel or tc frontend."
        val script = """
            dev='${iface}'
            [ -d "/sys/class/net/${'$'}dev" ] || { echo "${'$'}dev is not present."; exit 2; }
            output=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null) || { echo 'Could not read the active qdisc.'; exit 3; }
            root=${'$'}(printf '%s\n' "${'$'}output" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "root" { print ${'$'}2; exit }')
            [ -n "${'$'}root" ] || { echo 'No root qdisc was found; interface left unchanged.'; exit 4; }
            [ "${'$'}root" != mq ] || { echo 'HTB shaping is not applied to this multiqueue root; interface left unchanged.'; exit 5; }
            case "${'$'}root" in fq|fq_codel) ;; *) echo "HTB rollback is only supported for fq/fq_codel roots; found ${'$'}root."; exit 6 ;; esac
            restore_root() { tc qdisc replace dev "${'$'}dev" root "${'$'}root" 2>/dev/null; }
            tc qdisc replace dev "${'$'}dev" root handle 1: htb default 10 || { restore_root; echo 'Could not install the HTB root; restored the prior scheduler.'; exit 7; }
            tc class replace dev "${'$'}dev" parent 1: classid 1:10 htb rate '${settings.rateMbps}mbit' ceil '${settings.rateMbps}mbit' burst '${settings.burstKiB}kb' || { restore_root; echo 'Could not install the HTB rate class; restored the prior scheduler.'; exit 8; }
            tc qdisc replace dev "${'$'}dev" parent 1:10 handle 10: fq_codel || { restore_root; echo 'Could not attach FQ-CoDel; restored the prior scheduler.'; exit 9; }
            after=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null)
            printf '%s\n' "${'$'}after" | grep -q 'qdisc htb .*root' && printf '%s\n' "${'$'}after" | grep -q 'qdisc fq_codel ' || { restore_root; echo 'HTB verification failed; restored the prior scheduler.'; exit 10; }
            tc class show dev "${'$'}dev" 2>/dev/null | grep -q 'class htb 1:10' || { restore_root; echo 'HTB class verification failed; restored the prior scheduler.'; exit 11; }
            override_dir=/data/adb/galaxy_suite_companion/interface_overrides/${iface}
            mkdir -p "${'$'}override_dir" || { restore_root; exit 12; }
            printf '%s\n' '${settings.encode()}' > "${'$'}override_dir/qdisc_htb.tmp" && chmod 600 "${'$'}override_dir/qdisc_htb.tmp" && mv "${'$'}override_dir/qdisc_htb.tmp" "${'$'}override_dir/qdisc_htb" || { restore_root; exit 13; }
            rm -f "${'$'}override_dir/qdisc" "${'$'}override_dir/qdisc_fq_codel" "${'$'}override_dir/qdisc_tbf" "${'$'}override_dir/qdisc_custom" "${'$'}override_dir/qdisc_test"
            ${saveQdiscStateCommands()}
            echo 'HTB egress rate cap and FQ-CoDel child applied, verified, and saved for companion reapply.'
        """.trimIndent()
        val result = RootShell.run(script)
        if (result.success && !isCompanionServiceInstalled()) {
            "${result.output.trim()}${companionReapplyWarning()}"
        } else result.output.ifBlank { "Could not apply HTB to $iface (exit ${result.exitCode})." }
    }

    suspend fun setTbfShaper(iface: String, rateMbps: Int, burstKiB: Int, latencyMs: Int): String = withContext(Dispatchers.IO) {
        if (!iface.matches(Regex("[A-Za-z0-9_.:-]{1,15}"))) return@withContext "Invalid interface name."
        outdatedCompanionQdiscBlock()?.let { return@withContext it }
        if (rateMbps !in 1..1000 || burstKiB !in 4..4096 || latencyMs !in 10..2000) {
            return@withContext "Use rate 1–1000 Mbps, burst 4–4096 KiB, and latency 10–2000 ms."
        }
        val supported = RootShell.run("zcat /proc/config.gz 2>/dev/null | grep -qx 'CONFIG_NET_SCH_TBF=y' && echo 1 || echo 0").stdout.trim() == "1" && isTcQdiscAvailable("tbf")
        if (!supported) return@withContext "The running kernel config does not confirm TBF support."
        val script = """
            dev='$iface'
            [ -d "/sys/class/net/${'$'}dev" ] || { echo "${'$'}dev is not present."; exit 2; }
            output=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null) || { echo 'Could not read the active qdisc.'; exit 3; }
            root=${'$'}(printf '%s\n' "${'$'}output" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "root" { print ${'$'}2; exit }')
            [ "${'$'}root" != mq ] || { echo 'TBF root shaping is not applied to an mq device; this interface was left unchanged.'; exit 4; }
            tc qdisc replace dev "${'$'}dev" root tbf rate '${rateMbps}mbit' burst '${burstKiB}kb' latency '${latencyMs}ms' || { echo 'The tc binary or kernel rejected these TBF parameters.'; exit 5; }
            actual=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null | awk '${'$'}1 == "qdisc" && ${'$'}4 == "root" { print ${'$'}2; exit }')
            [ "${'$'}actual" = tbf ] || { echo 'TBF did not verify as the active root qdisc.'; exit 6; }
            override_dir=/data/adb/galaxy_suite_companion/interface_overrides/${iface}
            mkdir -p "${'$'}override_dir" || exit 7
            rm -f "${'$'}override_dir/qdisc" "${'$'}override_dir/qdisc_htb" "${'$'}override_dir/qdisc_fq_codel" "${'$'}override_dir/qdisc_custom" "${'$'}override_dir/qdisc_test"
            printf '%s,%s,%s\n' '$rateMbps' '$burstKiB' '$latencyMs' > "${'$'}override_dir/qdisc_tbf.tmp" && chmod 600 "${'$'}override_dir/qdisc_tbf.tmp" && mv "${'$'}override_dir/qdisc_tbf.tmp" "${'$'}override_dir/qdisc_tbf" || exit 8
            ${saveQdiscStateCommands()}
            echo "Applied and verified TBF egress shaping on ${'$'}dev: ${rateMbps} Mbps, ${burstKiB} KiB burst, ${latencyMs} ms latency. Parameters stored for companion reapply."
        """.trimIndent()
        val result = RootShell.run(script)
        if (result.success && !isCompanionServiceInstalled()) {
            "${result.output.trim()}${companionReapplyWarning()}"
        } else result.output.ifBlank { "Could not apply TBF to $iface (exit ${result.exitCode})." }
    }

    suspend fun useSystemQueueDiscipline(iface: String): String = withContext(Dispatchers.IO) {
        if (!interfaceNamePattern.matches(iface)) return@withContext "Invalid interface name."
        val script = """
            dev='${iface}'
            [ -d "/sys/class/net/${'$'}dev" ] || { echo "${'$'}dev is not present."; exit 4; }
            output=${'$'}(tc qdisc show dev "${'$'}dev" 2>/dev/null) || { echo 'Could not read the active qdisc; override was kept.'; exit 5; }
            root=${'$'}(printf '%s\n' "${'$'}output" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "root" { print ${'$'}2; exit }')
            if [ "${'$'}root" = mq ]; then
                desired=${'$'}(cat /proc/sys/net/core/default_qdisc 2>/dev/null)
                case "${'$'}desired" in fq|fq_codel) ;; *) echo 'System default qdisc is not safely configurable here; override was kept.'; exit 6 ;; esac
                parents=${'$'}(printf '%s\n' "${'$'}output" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "parent" { print ${'$'}5 }')
                [ -n "${'$'}parents" ] || { echo 'Multiqueue children were not reported; override was kept.'; exit 7; }
                for parent in ${'$'}parents; do tc qdisc replace dev "${'$'}dev" parent "${'$'}parent" "${'$'}desired" || { echo 'Could not restore the default on every TX queue.'; exit 8; }; done
            else
                tc qdisc del dev "${'$'}dev" root 2>/dev/null || { echo 'Could not detach the active root scheduler; override was kept.'; exit 5; }
            fi
            rm -f "/data/adb/galaxy_suite_companion/interface_overrides/${iface}/qdisc" "/data/adb/galaxy_suite_companion/interface_overrides/${iface}/qdisc_tbf" "/data/adb/galaxy_suite_companion/interface_overrides/${iface}/qdisc_htb" "/data/adb/galaxy_suite_companion/interface_overrides/${iface}/qdisc_fq_codel" "/data/adb/galaxy_suite_companion/interface_overrides/${iface}/qdisc_custom" "/data/adb/galaxy_suite_companion/interface_overrides/${iface}/qdisc_test" "/data/adb/galaxy_suite_companion/interface_overrides/${iface}/qdisc_state" "/data/adb/galaxy_suite_companion/interface_overrides/${iface}/qdisc_state.tmp"
            rmdir "/data/adb/galaxy_suite_companion/interface_overrides/${iface}" 2>/dev/null || true
            echo "Removed the saved qdisc override for ${'$'}dev and returned it to the kernel default scheduler."
        """.trimIndent()
        val result = RootShell.run(script)
        result.output.ifBlank { "Could not restore the system qdisc (exit ${result.exitCode})." }
    }

    suspend fun setDefaultQueueDiscipline(kind: String): String = withContext(Dispatchers.IO) {
        if (kind !in defaultQdiscKinds || kind !in readQueueDisciplineState().third) return@withContext "That default qdisc is unavailable or is not in the safe default list."
        val script = """
            state=/data/adb/galaxy_suite_companion
            mkdir -p "${'$'}state" || exit 1
            if [ ! -f "${'$'}state/default_qdisc_original" ]; then
                cat /proc/sys/net/core/default_qdisc > "${'$'}state/default_qdisc_original" 2>/dev/null || exit 2
                chmod 600 "${'$'}state/default_qdisc_original" 2>/dev/null
            fi
            printf '%s\n' '${kind}' > "${'$'}state/default_qdisc_override.tmp" && chmod 600 "${'$'}state/default_qdisc_override.tmp" && mv "${'$'}state/default_qdisc_override.tmp" "${'$'}state/default_qdisc_override" || exit 3
            echo '${kind}' > /proc/sys/net/core/default_qdisc 2>/dev/null || exit 4
            actual=${'$'}(cat /proc/sys/net/core/default_qdisc 2>/dev/null)
            [ "${'$'}actual" = '${kind}' ] || exit 5
            echo "New-interface default qdisc set to ${'$'}actual; existing interfaces are unchanged."
        """.trimIndent()
        val result = RootShell.run(script)
        result.output.ifBlank { "Could not set the new-interface default (exit ${result.exitCode})." }
    }

    suspend fun restorePreviousDefaultQueueDiscipline(): String = withContext(Dispatchers.IO) {
        val script = """
            state=/data/adb/galaxy_suite_companion
            if [ -r "${'$'}state/default_qdisc_original" ]; then
                original=${'$'}(cat "${'$'}state/default_qdisc_original" 2>/dev/null)
                case "${'$'}original" in fq|fq_codel|cake|pie) echo "${'$'}original" > /proc/sys/net/core/default_qdisc 2>/dev/null || exit 1 ;; *) echo 'Saved default was invalid; left current value unchanged.'; exit 2 ;; esac
                rm -f "${'$'}state/default_qdisc_original"
            fi
            rm -f "${'$'}state/default_qdisc_override" "${'$'}state/default_qdisc_override.tmp"
            echo "Persistent default override removed; current new-interface default is ${'$'}(cat /proc/sys/net/core/default_qdisc 2>/dev/null)."
        """.trimIndent()
        val result = RootShell.run(script)
        result.output.ifBlank { "Could not restore the previous new-interface default (exit ${result.exitCode})." }
    }

    suspend fun setVipDevice(ip: String, mac: String = "", enable: Boolean): String = withContext(Dispatchers.IO) {
        if (!isIpv4Address(ip) || (mac.isNotBlank() && !isMacAddress(mac))) return@withContext "Enter a valid client IPv4 address and optional MAC address."
        val cmd = """
            if [ "$enable" = "true" ]; then
                iptables -w 2 -t mangle -N GNM_VIP_QOS 2>/dev/null || iptables -w 2 -t mangle -L GNM_VIP_QOS -n >/dev/null 2>&1 || exit 1
                iptables -w 2 -t mangle -C FORWARD -j GNM_VIP_QOS 2>/dev/null || iptables -w 2 -t mangle -I FORWARD 1 -j GNM_VIP_QOS || exit 1
                iptables -w 2 -t mangle -F GNM_VIP_QOS || exit 1
                iptables -w 2 -t mangle -A GNM_VIP_QOS -s '$ip' -j DSCP --set-dscp-class EF || exit 1
                iptables -w 2 -t mangle -A GNM_VIP_QOS -d '$ip' -j DSCP --set-dscp-class EF || exit 1
                if [ -n "$mac" ]; then
                    iptables -w 2 -t mangle -A GNM_VIP_QOS -m mac --mac-source '$mac' -j DSCP --set-dscp-class EF || exit 1
                fi
                echo 'VIP client marked DSCP EF in the app-owned chain. This does not create hardware priority.'
            else
                while iptables -w 2 -t mangle -C FORWARD -j GNM_VIP_QOS 2>/dev/null; do
                    iptables -w 2 -t mangle -D FORWARD -j GNM_VIP_QOS || exit 1
                done
                iptables -w 2 -t mangle -F GNM_VIP_QOS 2>/dev/null
                iptables -w 2 -t mangle -X GNM_VIP_QOS 2>/dev/null
                echo 'App-owned VIP DSCP rules removed; unrelated mangle rules were left unchanged.'
            fi
        """.trimIndent()
        val result = RootShell.run(cmd)
        result.output.ifBlank { "Could not update VIP DSCP rules (exit ${result.exitCode})." }
    }

    suspend fun runLatencyTest(targetHost: String = "1.1.1.1"): LatencyProbeResult = withContext(Dispatchers.IO) {
        if (!isIpv4Address(targetHost)) {
            return@withContext LatencyProbeResult(rawOutput = "Enter a numeric IPv4 address for the reference probe.")
        }
        val out = RootShell.run("ping -c 3 -W 1 $targetHost 2>/dev/null").stdout
        var avgPing = -1
        var jitter = -1
        var loss = -1

        val statsLine = out.lines().find { it.contains("rtt min/avg/max") }
        if (statsLine != null) {
            val numbers = statsLine.substringAfter("=").trim().split(" ").firstOrNull()?.split("/")
            if (numbers != null && numbers.size >= 4) {
                val avg = numbers[1].toDoubleOrNull() ?: 0.0
                val mdev = numbers[3].toDoubleOrNull() ?: 0.0
                avgPing = avg.toInt()
                jitter = mdev.toInt()
            }
        }

        val lossLine = out.lines().find { it.contains("packet loss") }
        if (lossLine != null) {
            val lossStr = Regex("""(\d+)% packet loss""").find(lossLine)?.groupValues?.getOrNull(1)
            loss = lossStr?.toIntOrNull() ?: 0
        }

        LatencyProbeResult(
            pingMs = avgPing,
            jitterMs = jitter,
            lossPercent = loss,
            rawOutput = out.trim()
        )
    }

    suspend fun inspectSafeQueueState(): String = withContext(Dispatchers.IO) {
        val script = """
            echo "Read-only queue snapshot. Android retains ownership of MTUs, qdisc, forwarding, and offload."
            for dev in eth0 swlan0 rndis0 usb0 rmnet0 v4-rmnet0 wlan0; do
                [ -d "/sys/class/net/${'$'}dev" ] || continue
                echo "--- ${'$'}dev ---"
                ip -o link show dev "${'$'}dev" 2>/dev/null
                tc -s qdisc show dev "${'$'}dev" 2>/dev/null | head -n 8
            done
        """.trimIndent()
        RootShell.run(script).stdout
    }

    suspend fun applyRndisTuning(settings: RndisTuningSettings): String = withContext(Dispatchers.IO) {
        settings.validationError()?.let { return@withContext it }
        val gso = if (settings.rndisGso) 1 else 0
        val script = """
            state_dir=/data/adb/galaxy_suite_companion
            mkdir -p "${'$'}state_dir" || exit 1
            dl_p=/sys/module/usb_f_rndis/parameters/rndis_dl_max_pkt_per_xfer
            ul_p=/sys/module/usb_f_rndis/parameters/rndis_ul_max_pkt_per_xfer
            gso_p=/sys/module/u_ether/parameters/rndis_gso
            wake_p=/sys/module/u_ether/parameters/tx_wakeup_threshold
            qm_p=/sys/module/u_ether/parameters/qmult
            [ -w "${'$'}dl_p" ] && [ -w "${'$'}ul_p" ] || { echo 'USB RNDIS aggregation parameters are not writable on this kernel.'; exit 2; }
            echo '${settings.dlMaxPktPerXfer}' > "${'$'}dl_p" || exit 3
            echo '${settings.ulMaxPktPerXfer}' > "${'$'}ul_p" || exit 4
            [ -w "${'$'}gso_p" ] && echo '$gso' > "${'$'}gso_p" 2>/dev/null || true
            [ -w "${'$'}wake_p" ] && echo '${settings.txWakeupThreshold}' > "${'$'}wake_p" 2>/dev/null || true
            [ -w "${'$'}qm_p" ] && echo '${settings.qmult}' > "${'$'}qm_p" 2>/dev/null || true
            [ "${'$'}(cat "${'$'}dl_p")" = '${settings.dlMaxPktPerXfer}' ] && [ "${'$'}(cat "${'$'}ul_p")" = '${settings.ulMaxPktPerXfer}' ] || { echo 'Kernel did not retain requested RNDIS batching values.'; exit 5; }
            cat > "${'$'}state_dir/rndis_tuning.tmp" <<'EOF'
${settings.encode()}
EOF
            chmod 600 "${'$'}state_dir/rndis_tuning.tmp" && mv "${'$'}state_dir/rndis_tuning.tmp" "${'$'}state_dir/rndis_tuning" || exit 6
            echo 'USB RNDIS batching applied and saved (DL=${settings.dlMaxPktPerXfer}, UL=${settings.ulMaxPktPerXfer}, GSO=$gso, wakeup=${settings.txWakeupThreshold}, qmult=${settings.qmult}).'
        """.trimIndent()
        val result = RootShell.run(script)
        if (result.success && !isCompanionServiceInstalled()) {
            "${result.output.trim()}${companionReapplyWarning()}"
        } else result.output.ifBlank { "Could not apply USB RNDIS tuning (exit ${result.exitCode})." }
    }

    suspend fun resetRndisTuning(): String = withContext(Dispatchers.IO) {
        val script = """
            rm -f /data/adb/galaxy_suite_companion/rndis_tuning /data/adb/galaxy_suite_companion/rndis_tuning.tmp
            [ -w /sys/module/usb_f_rndis/parameters/rndis_dl_max_pkt_per_xfer ] && echo 4 > /sys/module/usb_f_rndis/parameters/rndis_dl_max_pkt_per_xfer 2>/dev/null || true
            [ -w /sys/module/usb_f_rndis/parameters/rndis_ul_max_pkt_per_xfer ] && echo 4 > /sys/module/usb_f_rndis/parameters/rndis_ul_max_pkt_per_xfer 2>/dev/null || true
            [ -w /sys/module/u_ether/parameters/rndis_gso ] && echo 1 > /sys/module/u_ether/parameters/rndis_gso 2>/dev/null || true
            [ -w /sys/module/u_ether/parameters/tx_wakeup_threshold ] && echo 32 > /sys/module/u_ether/parameters/tx_wakeup_threshold 2>/dev/null || true
            [ -w /sys/module/u_ether/parameters/qmult ] && echo 30 > /sys/module/u_ether/parameters/qmult 2>/dev/null || true
            echo 'USB RNDIS tuning reset to module default (DL=4, UL=4, GSO=1, wakeup=32, qmult=30).'
        """.trimIndent()
        RootShell.run(script).output.ifBlank { "Could not reset USB RNDIS tuning." }
    }

    suspend fun applyTransportTuning(settings: TransportTuningSettings): String = withContext(Dispatchers.IO) {
        settings.validationError()?.let { return@withContext it }
        val ssai = if (settings.tcpSlowStartAfterIdle) 1 else 0
        val script = """
            state_dir=/data/adb/galaxy_suite_companion/packet_optimizer
            before_file="${'$'}state_dir/transport.before"
            ovr_file="${'$'}state_dir/transport.override"
            mkdir -p "${'$'}state_dir" || exit 1
            if [ ! -f "${'$'}before_file" ]; then
                {
                    printf 'tcp_fastopen=%s\n' "${'$'}(sysctl -n net.ipv4.tcp_fastopen 2>/dev/null)"
                    printf 'tcp_slow_start_after_idle=%s\n' "${'$'}(sysctl -n net.ipv4.tcp_slow_start_after_idle 2>/dev/null)"
                    printf 'tcp_notsent_lowat=%s\n' "${'$'}(sysctl -n net.ipv4.tcp_notsent_lowat 2>/dev/null)"
                    printf 'netdev_budget=%s\n' "${'$'}(sysctl -n net.core.netdev_budget 2>/dev/null)"
                    printf 'netdev_budget_usecs=%s\n' "${'$'}(sysctl -n net.core.netdev_budget_usecs 2>/dev/null)"
                    printf 'rps_sock_flow_entries=%s\n' "${'$'}(sysctl -n net.core.rps_sock_flow_entries 2>/dev/null)"
                    printf 'busy_read=%s\n' "${'$'}(sysctl -n net.core.busy_read 2>/dev/null)"
                    printf 'busy_poll=%s\n' "${'$'}(sysctl -n net.core.busy_poll 2>/dev/null)"
                } > "${'$'}before_file.tmp" && chmod 600 "${'$'}before_file.tmp" && mv "${'$'}before_file.tmp" "${'$'}before_file" || exit 2
            fi
            set_sys() { [ -w "${'$'}1" ] && printf '%s\n' "${'$'}2" > "${'$'}1" 2>/dev/null && [ "${'$'}(cat "${'$'}1" 2>/dev/null)" = "${'$'}2" ]; }
            set_sys /proc/sys/net/ipv4/tcp_fastopen '${settings.tcpFastOpen}' || { echo 'tcp_fastopen rejected.'; exit 3; }
            set_sys /proc/sys/net/ipv4/tcp_slow_start_after_idle '$ssai' || { echo 'tcp_slow_start_after_idle rejected.'; exit 4; }
            set_sys /proc/sys/net/ipv4/tcp_notsent_lowat '${settings.tcpNotsentLowat}' || { echo 'tcp_notsent_lowat rejected.'; exit 5; }
            set_sys /proc/sys/net/core/netdev_budget '${settings.netdevBudget}' || { echo 'netdev_budget rejected.'; exit 6; }
            set_sys /proc/sys/net/core/netdev_budget_usecs '${settings.netdevBudgetUsecs}' || { echo 'netdev_budget_usecs rejected.'; exit 7; }
            set_sys /proc/sys/net/core/rps_sock_flow_entries '${settings.rpsSockFlowEntries}' || { echo 'rps_sock_flow_entries rejected.'; exit 8; }
            set_sys /proc/sys/net/core/busy_read '${settings.busyRead}' || { echo 'busy_read rejected.'; exit 9; }
            set_sys /proc/sys/net/core/busy_poll '${settings.busyPoll}' || { echo 'busy_poll rejected.'; exit 10; }
            cat > "${'$'}ovr_file.tmp" <<'EOF'
${settings.encode()}
EOF
            chmod 600 "${'$'}ovr_file.tmp" && mv "${'$'}ovr_file.tmp" "${'$'}ovr_file" || exit 11
            echo 'Transport & softirq tuning applied, verified, and saved for companion persistence.'
        """.trimIndent()
        val result = RootShell.run(script)
        if (result.success && !isCompanionServiceInstalled()) {
            "${result.output.trim()}${companionReapplyWarning()}"
        } else result.output.ifBlank { "Could not apply transport tuning (exit ${result.exitCode})." }
    }

    suspend fun resetTransportTuning(): String = withContext(Dispatchers.IO) {
        val script = """
            state_dir=/data/adb/galaxy_suite_companion/packet_optimizer
            before_file="${'$'}state_dir/transport.before"
            rm -f "${'$'}state_dir/transport.override" "${'$'}state_dir/transport.override.tmp"
            [ -r "${'$'}before_file" ] || { echo 'Removed transport override; no prior snapshot found.'; exit 0; }
            while IFS='=' read -r key value; do
                case "${'$'}key" in
                    tcp_fastopen) path=/proc/sys/net/ipv4/tcp_fastopen ;;
                    tcp_slow_start_after_idle) path=/proc/sys/net/ipv4/tcp_slow_start_after_idle ;;
                    tcp_notsent_lowat) path=/proc/sys/net/ipv4/tcp_notsent_lowat ;;
                    netdev_budget) path=/proc/sys/net/core/netdev_budget ;;
                    netdev_budget_usecs) path=/proc/sys/net/core/netdev_budget_usecs ;;
                    rps_sock_flow_entries) path=/proc/sys/net/core/rps_sock_flow_entries ;;
                    busy_read) path=/proc/sys/net/core/busy_read ;;
                    busy_poll) path=/proc/sys/net/core/busy_poll ;;
                    *) continue ;;
                esac
                case "${'$'}value" in ''|*[!0-9]*) continue ;; esac
                [ -w "${'$'}path" ] && echo "${'$'}value" > "${'$'}path" 2>/dev/null || true
            done < "${'$'}before_file"
            rm -f "${'$'}before_file"
            echo 'Restored saved transport & softirq tuning values.'
        """.trimIndent()
        RootShell.run(script).output.ifBlank { "Could not restore transport tuning." }
    }

    suspend fun resetAllToStock(): String = withContext(Dispatchers.IO) {
        val cmd = """
            for chain in GNM_GAME_QOS GNM_VIP_QOS GNM_MSS; do
                while iptables -w 2 -t mangle -C FORWARD -j "${'$'}chain" 2>/dev/null; do
                    iptables -w 2 -t mangle -D FORWARD -j "${'$'}chain" || break
                done
                iptables -w 2 -t mangle -F "${'$'}chain" 2>/dev/null
                iptables -w 2 -t mangle -X "${'$'}chain" 2>/dev/null
            done
            for override_dir in /data/adb/galaxy_suite_companion/interface_overrides/*; do
                [ -d "${'$'}override_dir" ] || continue
                iface=${'$'}{override_dir##*/}
                case "${'$'}iface" in ''|*[!A-Za-z0-9_.:-]*) continue ;; esac
                for direction in ingress egress; do
                    case "${'$'}direction" in ingress) pref=65000 ;; egress) pref=65001 ;; esac
                    if [ -f "${'$'}override_dir/tc_filter_${'$'}direction" ] && [ -d "/sys/class/net/${'$'}iface" ]; then
                        IFS='|' read -r protocol classifier matches actions < "${'$'}override_dir/tc_filter_${'$'}direction"
                        handle=0x474e4d
                        [ "${'$'}classifier" != fw ] || handle=${'$'}matches
                        tc filter del dev "${'$'}iface" "${'$'}direction" pref "${'$'}pref" handle "${'$'}handle" 2>/dev/null || true
                    fi
                    rm -f "${'$'}override_dir/tc_filter_${'$'}direction"
                done
                if [ -f "${'$'}override_dir/qdisc" ] || [ -f "${'$'}override_dir/qdisc_tbf" ] || [ -f "${'$'}override_dir/qdisc_htb" ] || [ -f "${'$'}override_dir/qdisc_fq_codel" ] || [ -f "${'$'}override_dir/qdisc_custom" ] || [ -f "${'$'}override_dir/qdisc_test" ] || [ -f "${'$'}override_dir/qdisc_state" ]; then
                    if [ -d "/sys/class/net/${'$'}iface" ]; then
                        qdisc_output=${'$'}(tc qdisc show dev "${'$'}iface" 2>/dev/null)
                        root_kind=${'$'}(printf '%s\n' "${'$'}qdisc_output" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "root" { print ${'$'}2; exit }')
                        if [ "${'$'}root_kind" = mq ]; then
                            default_qdisc=${'$'}(cat /proc/sys/net/core/default_qdisc 2>/dev/null)
                            case "${'$'}default_qdisc" in fq|fq_codel) ;; *) default_qdisc=fq_codel ;; esac
                            for parent in ${'$'}(printf '%s\n' "${'$'}qdisc_output" | awk '${'$'}1 == "qdisc" && ${'$'}4 == "parent" { print ${'$'}5 }'); do
                                tc qdisc replace dev "${'$'}iface" parent "${'$'}parent" "${'$'}default_qdisc" 2>/dev/null
                            done
                        else
                            tc qdisc del dev "${'$'}iface" root 2>/dev/null
                        fi
                    fi
                    rm -f "${'$'}override_dir/qdisc" "${'$'}override_dir/qdisc_tbf" "${'$'}override_dir/qdisc_htb" "${'$'}override_dir/qdisc_fq_codel" "${'$'}override_dir/qdisc_custom" "${'$'}override_dir/qdisc_test" "${'$'}override_dir/qdisc_state" "${'$'}override_dir/qdisc_state.tmp"
                fi
            done
            echo 'Removed only app-owned DSCP/MSS chains and qdisc overrides.'
        """.trimIndent()
        val rules = RootShell.run(cmd)
        val keepalive = setWebSocketOptimization(false)
        val buffers = setUdpBufferOptimization(false)
        val rndis = resetRndisTuning()
        val transport = resetTransportTuning()
        val default = restorePreviousDefaultQueueDiscipline()
        listOf(rules.output, keepalive, buffers, rndis, transport, default).filter { it.isNotBlank() }.joinToString("\n")
    }
}
