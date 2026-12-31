package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap

enum class InterfaceRole(val title: String) {
    UPSTREAM_WAN("Upstream WAN / Internet"),
    DOWNSTREAM_LAN("Downstream LAN / Tether"),
    SYSTEM_VIRTUAL("System & Virtual Loopback")
}

data class ReceiveQueueDetail(
    val name: String,
    val rpsCpus: String? = null,
    val rpsFlowCount: Int? = null
)

data class InterfaceDetail(
    val name: String,
    val role: InterfaceRole,
    val roleDescription: String,
    val state: String,
    val isUp: Boolean,
    val carrier: Boolean,
    val ipv4: String,
    val ipv6: String,
    val mac: String,
    val mtu: String,
    val speed: String,
    val duplex: String,
    val driver: String,
    val rxFormatted: String,
    val txFormatted: String,
    val liveRxRate: String,
    val liveTxRate: String,
    val rxPackets: Long,
    val txPackets: Long,
    val rxErrors: Long,
    val txErrors: Long,
    val isDefaultGateway: Boolean,
    val internetStatus: String,
    val hardwareNote: String = "",
    val latencyMs: String = "",
    val adminUp: Boolean = false,
    val index: Int = 0,
    val linkIndex: Int = 0,
    val linkType: String = "unknown",
    val qdisc: String = "unknown",
    val txQueueLength: Int = 0,
    val rxQueues: List<ReceiveQueueDetail> = emptyList(),
    val mtuMin: Int = 68,
    val mtuMax: Int = 65535,
    val broadcast: String = "",
    val defaultRoutes: String = "",
    val routes: String = "",
    val rxDropped: Long = 0,
    val txDropped: Long = 0,
    val rxLengthErrors: Long = 0,
    val rxCrcErrors: Long = 0,
    val rxFrameErrors: Long = 0,
    val rxFifoErrors: Long = 0,
    val rxOverrunErrors: Long = 0,
    val multicastPackets: Long = 0,
    val collisions: Long = 0,
    val carrierChanges: Long = 0,
    val promiscuous: Boolean = false,
    val arpEnabled: Boolean = true,
    val multicastEnabled: Boolean = false,
    val alias: String = ""
)

data class InterfaceScanResult(
    val interfaces: List<InterfaceDetail>,
    val error: String? = null
)

data class InterfaceEditRequest(
    val mtu: Int? = null,
    val txQueueLength: Int? = null,
    val rxRpsCpus: String? = null,
    val rxRpsFlowCount: Int? = null,
    val macAddress: String? = null,
    val alias: String? = null,
    val adminUp: Boolean? = null,
    val promiscuous: Boolean? = null,
    val arpEnabled: Boolean? = null,
    val multicastEnabled: Boolean? = null,
    val clearPersistentOverrides: Boolean = false
)

// Legacy InterfaceInfo for backward compatibility
data class InterfaceInfo(val name: String, val state: String, val ip: String, val mac: String, val mtu: String = "1500")

private data class TrafficHistory(
    val rxBytes: Long,
    val txBytes: Long,
    val timestampMs: Long
)

object NetMgr {

    private val lastIfaceStats = ConcurrentHashMap<String, TrafficHistory>()

    private fun normalizeCpuMask(mask: String): String? = runCatching {
        val compact = mask.trim().removePrefix("0x").removePrefix("0X").replace(",", "")
        require(compact.isNotEmpty() && compact.matches(Regex("(?i)[0-9a-f]+")))
        java.math.BigInteger(compact, 16).toString(16)
    }.getOrNull()

    fun formatSpeed(bytesPerSec: Long): String {
        return when {
            bytesPerSec >= 1024 * 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f GB/s", bytesPerSec / (1024.0 * 1024.0 * 1024.0))
            bytesPerSec >= 1024 * 1024 -> String.format(java.util.Locale.US, "%.1f MB/s", bytesPerSec / (1024.0 * 1024.0))
            bytesPerSec >= 1024 -> String.format(java.util.Locale.US, "%.1f KB/s", bytesPerSec / 1024.0)
            else -> "$bytesPerSec B/s"
        }
    }

    private fun formatBytes(bytes: Long): String {
        return when {
            bytes >= 1_073_741_824L -> String.format(java.util.Locale.US, "%.2f GB", bytes / 1_073_741_824.0)
            bytes >= 1_048_576L -> String.format(java.util.Locale.US, "%.2f MB", bytes / 1_048_576.0)
            bytes >= 1024L -> String.format(java.util.Locale.US, "%.1f KB", bytes / 1024.0)
            else -> "$bytes B"
        }
    }

    suspend fun getDetailedInterfaceScan(): InterfaceScanResult = withContext(Dispatchers.IO) {
        val linksResult = RootShell.run("ip -j link show 2>/dev/null")
        if (!linksResult.success || linksResult.stdout.isBlank()) return@withContext InterfaceScanResult(emptyList(), linksResult.output.ifBlank { "Could not read interface link data from iproute2." })
        val addressesResult = RootShell.run("ip -j addr show 2>/dev/null")
        val routesResult = RootShell.run("ip -j route show table all 2>/dev/null")
        val routeLookup = RootShell.run("ip route get 1.1.1.1 2>/dev/null").stdout.lineSequence().firstOrNull().orEmpty()
        val statsText = RootShell.run("cat /proc/net/dev 2>/dev/null").stdout
        val rxQueueText = RootShell.run(
            """for queue in /sys/class/net/*/queues/rx-*; do
                [ -d "${'$'}queue" ] || continue
                interface=${'$'}{queue#/sys/class/net/}
                interface=${'$'}{interface%%/queues/*}
                queue_name=${'$'}{queue##*/}
                rps=$(cat "${'$'}queue/rps_cpus" 2>/dev/null)
                [ -n "${'$'}rps" ] || rps='?'
                flow_count=$(cat "${'$'}queue/rps_flow_cnt" 2>/dev/null)
                [ -n "${'$'}flow_count" ] || flow_count='?'
                printf '%s|%s|%s|%s\n' "${'$'}interface" "${'$'}queue_name" "${'$'}rps" "${'$'}flow_count"
            done""".trimIndent()
        ).stdout
        val rxErrorText = RootShell.run(
            """for interface in /sys/class/net/*; do
                [ -d "${'$'}interface/statistics" ] || continue
                name=${'$'}{interface##*/}
                printf '%s' "${'$'}name"
                for stat in rx_length_errors rx_crc_errors rx_frame_errors rx_fifo_errors rx_over_errors; do
                    value=$(cat "${'$'}interface/statistics/${'$'}stat" 2>/dev/null)
                    [ -n "${'$'}value" ] || value=0
                    printf '|%s' "${'$'}value"
                done
                printf '\n'
            done""".trimIndent()
        ).stdout
        val addressByInterface = mutableMapOf<String, MutableList<JSONObject>>()
        runCatching {
            val array = JSONArray(addressesResult.stdout)
            for (i in 0 until array.length()) {
                val entry = array.getJSONObject(i)
                val name = entry.optString("ifname")
                val infos = entry.optJSONArray("addr_info") ?: JSONArray()
                for (j in 0 until infos.length()) addressByInterface.getOrPut(name) { mutableListOf() }.add(infos.getJSONObject(j))
            }
        }
        val routesByInterface = mutableMapOf<String, MutableList<JSONObject>>()
        runCatching {
            val array = JSONArray(routesResult.stdout)
            for (i in 0 until array.length()) {
                val route = array.getJSONObject(i)
                val name = route.optString("dev")
                if (name.isNotBlank()) routesByInterface.getOrPut(name) { mutableListOf() }.add(route)
            }
        }
        val counters = mutableMapOf<String, LongArray>()
        statsText.lineSequence().drop(2).forEach { row ->
            val colon = row.indexOf(':')
            if (colon <= 0) return@forEach
            val name = row.substring(0, colon).trim()
            val values = row.substring(colon + 1).trim().split(Regex("\\s+")).mapNotNull { it.toLongOrNull() }
            if (values.size >= 16) counters[name] = longArrayOf(values[0], values[8], values[1], values[9], values[2], values[10], values[3], values[11])
        }
        val rxQueuesByInterface = mutableMapOf<String, MutableList<ReceiveQueueDetail>>()
        rxQueueText.lineSequence().forEach { row ->
            val fields = row.split('|', limit = 4)
            if (fields.size == 4) {
                rxQueuesByInterface.getOrPut(fields[0]) { mutableListOf() } += ReceiveQueueDetail(
                    name = fields[1],
                    rpsCpus = fields[2].takeIf { it != "?" },
                    rpsFlowCount = fields[3].toIntOrNull()
                )
            }
        }
        val rxErrorsByInterface = mutableMapOf<String, LongArray>()
        rxErrorText.lineSequence().forEach { row ->
            val fields = row.split('|')
            if (fields.size >= 6) rxErrorsByInterface[fields[0]] = LongArray(5) { index -> fields[index + 1].toLongOrNull() ?: 0L }
        }
        val now = System.currentTimeMillis()
        val interfaces = runCatching { JSONArray(linksResult.stdout) }.getOrElse {
            return@withContext InterfaceScanResult(emptyList(), "Could not parse iproute2 interface data: ${it.message ?: "invalid JSON"}")
        }.let { links -> (0 until links.length()).mapNotNull { links.optJSONObject(it) } }.mapNotNull { link ->
            val name = link.optString("ifname")
            if (!name.matches(Regex("[A-Za-z0-9_.:-]{1,15}"))) return@mapNotNull null
            val flags = link.optJSONArray("flags") ?: JSONArray()
            val flagNames = (0 until flags.length()).map { flags.optString(it) }.toSet()
            val state = link.optString("operstate", "UNKNOWN").uppercase()
            val carrier = "LOWER_UP" in flagNames
            val adminUp = "UP" in flagNames
            val isUp = adminUp && (carrier || state == "UP" || state == "UNKNOWN")
            val stat = counters[name] ?: LongArray(8)
            val rxErrorStats = rxErrorsByInterface[name] ?: LongArray(5)
            val rx = stat[0]; val tx = stat[1]
            val previous = lastIfaceStats[name]
            val elapsed = previous?.let { (now - it.timestampMs) / 1000.0 } ?: 0.0
            val rxRate = if (previous != null && elapsed > 0) formatSpeed(((rx - previous.rxBytes).coerceAtLeast(0) / elapsed).toLong()) else "0 B/s"
            val txRate = if (previous != null && elapsed > 0) formatSpeed(((tx - previous.txBytes).coerceAtLeast(0) / elapsed).toLong()) else "0 B/s"
            lastIfaceStats[name] = TrafficHistory(rx, tx, now)
            val ifaceRoutes = routesByInterface[name].orEmpty()
            val routeText = ifaceRoutes.joinToString("; ") { route ->
                buildList {
                    add(route.optString("dst", "default"))
                    route.optString("gateway").takeIf { it.isNotBlank() }?.let { add("via $it") }
                    route.optString("table").takeIf { it.isNotBlank() }?.let { add("table $it") }
                    route.optString("protocol").takeIf { it.isNotBlank() }?.let { add("proto $it") }
                    route.optString("scope").takeIf { it.isNotBlank() }?.let { add("scope $it") }
                    if (route.has("metric")) add("metric ${route.optInt("metric")}")
                }.joinToString(" ")
            }
            val defaultRoutes = ifaceRoutes.filter { it.optString("dst") == "default" }.joinToString("; ") { route ->
                buildList {
                    add("default")
                    route.optString("gateway").takeIf { it.isNotBlank() }?.let { add("via $it") }
                    route.optString("table").takeIf { it.isNotBlank() }?.let { add("table $it") }
                    if (route.has("metric")) add("metric ${route.optInt("metric")}")
                }.joinToString(" ")
            }
            val activeRoute = routeLookup.contains(Regex("\\bdev\\s+${Regex.escape(name)}(?:\\s|$)"))
            val defaultRouteInfo = if (activeRoute) listOf(defaultRoutes, "selected by route lookup to 1.1.1.1").filter { it.isNotBlank() }.joinToString(" • ") else defaultRoutes
            val addresses = addressByInterface[name].orEmpty()
            val ipv4 = addresses.filter { it.optString("family") == "inet" }.map { "${it.optString("local")}/${it.optInt("prefixlen")}" }.joinToString(", ")
            val ipv6 = addresses.filter { it.optString("family") == "inet6" && it.optString("scope") != "link" }.map { "${it.optString("local")}/${it.optInt("prefixlen")}" }.joinToString(", ")
            val broadcast = addresses.map { it.optString("broadcast") }.filter { it.isNotBlank() }.distinct().joinToString(", ")
            val role = when {
                activeRoute -> InterfaceRole.UPSTREAM_WAN
                name.startsWith("ccmni-lan") || name.startsWith("eth") || name.startsWith("usb") || name.startsWith("rndis") || name.startsWith("swlan") || name.startsWith("ap") -> InterfaceRole.DOWNSTREAM_LAN
                name.startsWith("rmnet") || name.startsWith("v4-rmnet") || name.startsWith("ccmni") || (name.startsWith("wlan") && defaultRoutes.isNotBlank()) -> InterfaceRole.UPSTREAM_WAN
                else -> InterfaceRole.SYSTEM_VIRTUAL
            }
            val speed = link.optInt("speed", -1).takeIf { it > 0 }?.let { "$it Mbps" } ?: "Not reported"
            InterfaceDetail(name = name, role = role, roleDescription = when(role) {
                InterfaceRole.UPSTREAM_WAN -> if (activeRoute) "Selected by route lookup to 1.1.1.1" else "Potential upstream; inferred from interface name/routes"
                InterfaceRole.DOWNSTREAM_LAN -> "Potential tether/LAN; inferred from interface name"
                else -> "System or virtual network interface"
            }, state = state, isUp = isUp, carrier = carrier, ipv4 = ipv4.ifBlank { "No IPv4 assigned" }, ipv6 = ipv6.ifBlank { "No global IPv6" }, mac = link.optString("address", "N/A"), mtu = link.optInt("mtu", 1500).toString(), speed = speed, duplex = "Not reported", driver = "Not reported by Android", rxFormatted = formatBytes(rx), txFormatted = formatBytes(tx), liveRxRate = "↓ $rxRate", liveTxRate = "↑ $txRate", rxPackets = stat[2], txPackets = stat[3], rxErrors = stat[4], txErrors = stat[5], isDefaultGateway = activeRoute || defaultRoutes.isNotBlank(), internetStatus = if (activeRoute) "Selected route to 1.1.1.1; reachability not tested" else if (defaultRoutes.isNotBlank()) "Default route configured" else if (isUp) "Link available; internet not verified" else "Disconnected / standby", adminUp = adminUp, index = link.optInt("ifindex"), linkIndex = link.optInt("link_index"), linkType = link.optString("link_type", "unknown"), qdisc = link.optString("qdisc", "unknown"), txQueueLength = link.optInt("txqlen"), rxQueues = rxQueuesByInterface[name].orEmpty(), mtuMin = 68, mtuMax = 65535, broadcast = broadcast.ifBlank { link.optString("broadcast") }, defaultRoutes = defaultRouteInfo, routes = routeText, rxDropped = stat[6], txDropped = stat[7], rxLengthErrors = rxErrorStats[0], rxCrcErrors = rxErrorStats[1], rxFrameErrors = rxErrorStats[2], rxFifoErrors = rxErrorStats[3], rxOverrunErrors = rxErrorStats[4], promiscuous = "PROMISC" in flagNames, arpEnabled = "NOARP" !in flagNames, multicastEnabled = "MULTICAST" in flagNames, alias = link.optString("ifalias"))
        }.sortedBy { it.role.ordinal }
        if (interfaces.isEmpty()) return@withContext InterfaceScanResult(emptyList(), "No interfaces returned by iproute2.")
        InterfaceScanResult(interfaces)
    }

    suspend fun getDetailedInterfaces(): List<InterfaceDetail> = getDetailedInterfaceScan().interfaces

    suspend fun applyInterfaceSettings(name: String, request: InterfaceEditRequest): String = withContext(Dispatchers.IO) {
        if (!name.matches(Regex("[A-Za-z0-9_.:-]{1,15}"))) return@withContext "Invalid interface name."
        if (request.clearPersistentOverrides) {
            val overrideDir = "/data/adb/galaxy_suite_companion/interface_overrides/$name"
            val clearResult = RootShell.run("rm -f '$overrideDir/mtu' '$overrideDir/txqueuelen' '$overrideDir/rps_cpus' '$overrideDir/rps_flow_cnt' '$overrideDir/alias' '$overrideDir/qdisc' '$overrideDir/qdisc_tbf' '$overrideDir/qdisc_fq_codel' '$overrideDir/qdisc_htb' '$overrideDir/qdisc_custom' '$overrideDir/qdisc_test' '$overrideDir/qdisc_state' '$overrideDir/qdisc_state.tmp' '$overrideDir/tc_filter_ingress' '$overrideDir/tc_filter_egress' || exit 1; rmdir '$overrideDir' 2>/dev/null || true; if [ '$name' = 'eth0' ]; then rm -f /data/adb/galaxy_suite_companion/eth0_mtu_override || exit 1; fi; echo 'Cleared saved overrides for $name; current interface values were left unchanged.'")
            return@withContext if (clearResult.success) clearResult.output.ifBlank { "Cleared saved overrides for $name; current interface values were left unchanged." } else clearResult.output.ifBlank { "Could not clear saved overrides for $name." }
        }
        val before = getDetailedInterfaceScan().interfaces.firstOrNull { it.name == name } ?: return@withContext "Interface $name is unavailable."
        if (request.mtu != null && request.mtu !in before.mtuMin..before.mtuMax) return@withContext "MTU must be between ${before.mtuMin} and ${before.mtuMax}."
        if (name in setOf("eth0", "eth1", "usb0", "rndis0", "swlan0", "ap0") && request.mtu != null && request.mtu !in 1280..1500) return@withContext "For tether interfaces, choose an MTU from 1280 to 1500; values outside this range are not safely supported by the companion service."
        if (request.txQueueLength != null && request.txQueueLength !in 0..1_000_000) return@withContext "Transmit queue length must be between 0 and 1000000."
        val rxRpsMask = request.rxRpsCpus?.trim()?.removePrefix("0x")?.removePrefix("0X")
        if (rxRpsMask != null && (!rxRpsMask.matches(Regex("(?i)[0-9a-f]{1,64}")) || before.rxQueues.none { it.rpsCpus != null })) return@withContext "Enter a hexadecimal CPU mask and ensure this interface exposes writable RPS controls. Use 0 to disable RPS."
        if (request.rxRpsFlowCount != null && (request.rxRpsFlowCount !in 0..65536 || before.rxQueues.none { it.rpsFlowCount != null })) return@withContext "RX RFS flow count must be 0–65536 and the interface must expose rps_flow_cnt."
        if (request.macAddress != null && !request.macAddress.matches(Regex("(?i)(?:(?:[0-9a-f]{2}:){5}[0-9a-f]{2})"))) return@withContext "MAC address must contain six hexadecimal octets."
        if (request.alias != null && (request.alias.length > 255 || request.alias.any { it == '\n' || it == '\r' || it == '\u0000' })) return@withContext "Alias must be at most 255 characters and contain no line breaks."
        val commands = mutableListOf<String>()
        request.mtu?.let { commands += "ip link set dev '$name' mtu $it" }
        request.txQueueLength?.let { commands += "ip link set dev '$name' txqueuelen $it" }
        rxRpsMask?.let { mask ->
            commands += "found=0; for q in /sys/class/net/$name/queues/rx-*; do [ -d \"\$q\" ] || continue; [ -w \"\$q/rps_cpus\" ] || exit 1; printf '%s\\n' '$mask' > \"\$q/rps_cpus\" || exit \$?; found=1; done; [ \"\$found\" = 1 ]"
        }
        request.rxRpsFlowCount?.let { flowCount ->
            commands += "found=0; for q in /sys/class/net/$name/queues/rx-*; do [ -d \"\$q\" ] || continue; [ -w \"\$q/rps_flow_cnt\" ] || exit 1; printf '%s\\n' '$flowCount' > \"\$q/rps_flow_cnt\" || exit \$?; [ \"$(cat \"\$q/rps_flow_cnt\" 2>/dev/null)\" = '$flowCount' ] || exit 1; found=1; done; [ \"\$found\" = 1 ]"
        }
        request.macAddress?.let { commands += "ip link set dev '$name' address '$it'" }
        request.alias?.let { commands += "ip link set dev '$name' alias ${RootShell.quote(it)}" }
        request.promiscuous?.let { commands += "ip link set dev '$name' promisc ${if (it) "on" else "off"}" }
        request.arpEnabled?.let { commands += "ip link set dev '$name' ${if (it) "arp on" else "arp off"}" }
        request.multicastEnabled?.let { commands += "ip link set dev '$name' multicast ${if (it) "on" else "off"}" }
        request.adminUp?.let { commands += "ip link set dev '$name' ${if (it) "up" else "down"}" }
        if (commands.isEmpty()) return@withContext "No interface settings changed."
        val persistentValues = mutableListOf<Pair<String, String>>()
        request.mtu?.let { value ->
            commands += "[ \"$(cat /sys/class/net/$name/mtu 2>/dev/null)\" = '$value' ] || exit 1"
            persistentValues += "mtu" to value.toString()
        }
        request.txQueueLength?.let { value ->
            commands += "[ \"$(cat /sys/class/net/$name/tx_queue_len 2>/dev/null)\" = '$value' ] || exit 1"
            persistentValues += "txqueuelen" to value.toString()
        }
        rxRpsMask?.let { value -> persistentValues += "rps_cpus" to value.lowercase(java.util.Locale.US) }
        request.rxRpsFlowCount?.let { value -> persistentValues += "rps_flow_cnt" to value.toString() }
        request.alias?.let { value ->
            commands += "[ \"$(cat /sys/class/net/$name/ifalias 2>/dev/null)\" = ${RootShell.quote(value)} ] || exit 1"
            persistentValues += "alias" to value
        }
        val overrideDir = "/data/adb/galaxy_suite_companion/interface_overrides/$name"
        persistentValues.forEach { (key, value) ->
            val target = "$overrideDir/$key"
            commands += "mkdir -p '$overrideDir' && printf '%s\\n' ${RootShell.quote(value)} > '$target.tmp' && chmod 600 '$target.tmp' && mv '$target.tmp' '$target'"
        }
        if (name == "eth0" && request.mtu != null) {
            commands += "printf '%s\\n' '${request.mtu}' > /data/adb/galaxy_suite_companion/eth0_mtu_override && chmod 600 /data/adb/galaxy_suite_companion/eth0_mtu_override"
        }
        val result = RootShell.run(commands.joinToString("\n") { "$it || exit $?" })
        if (!result.success) {
            "Could not update $name: ${result.output.ifBlank { "operation rejected (exit ${result.exitCode})" }}"
        } else if (persistentValues.isNotEmpty()) {
            val serviceReady = RootShell.run("grep -q 'apply_saved_network_overrides' /data/adb/modules/galaxy_suite_companion/service.sh 2>/dev/null && [ ! -d /data/adb/modules_update/galaxy_suite_companion ] && echo ready || echo pending", 5).stdout.trim() == "ready"
            if (serviceReady) {
                "Updated $name and saved ${persistentValues.joinToString { it.first }}. Companion service persistence is active."
            } else {
                "Updated $name and saved ${persistentValues.joinToString { it.first }}. Persistent reapplication requires companion module ${MagiskCompanionManager.BUNDLED_VERSION}; install the bundled update and reboot to activate it."
            }
        } else {
            "Updated $name for this session. Android or the driver may restore its owned MAC/link flags after a tethering or link event."
        }
    }

    suspend fun verifyInterfaceSettings(name: String, request: InterfaceEditRequest): String = withContext(Dispatchers.IO) {
        if (request.clearPersistentOverrides) return@withContext ""
        val actual = getDetailedInterfaceScan().interfaces.firstOrNull { it.name == name }
            ?: return@withContext "Interface $name disappeared before verification."
        val mismatches = mutableListOf<String>()
        request.mtu?.let { if (actual.mtu.toIntOrNull() != it) mismatches += "MTU requested $it, now ${actual.mtu}" }
        request.txQueueLength?.let { if (actual.txQueueLength != it) mismatches += "TX queue requested $it, now ${actual.txQueueLength}" }
        request.rxRpsCpus?.let { desired ->
            val normalized = normalizeCpuMask(desired)
            if (normalized == null || actual.rxQueues.any { normalizeCpuMask(it.rpsCpus.orEmpty()) != normalized }) mismatches += "RX RPS mask was not retained on every receive queue"
        }
        request.rxRpsFlowCount?.let { desired ->
            if (actual.rxQueues.any { it.rpsFlowCount != desired }) mismatches += "RX RFS flow count was not retained on every receive queue"
        }
        request.macAddress?.let { if (!actual.mac.equals(it, true)) mismatches += "MAC requested $it, now ${actual.mac}" }
        request.alias?.let { if (actual.alias != it) mismatches += "alias was restored to '${actual.alias}'" }
        request.adminUp?.let { if (actual.adminUp != it) mismatches += "administrative state was restored by Android/driver" }
        request.promiscuous?.let { if (actual.promiscuous != it) mismatches += "promiscuous-mode change was rejected or restored" }
        request.arpEnabled?.let { if (actual.arpEnabled != it) mismatches += "ARP setting was rejected or restored" }
        request.multicastEnabled?.let { if (actual.multicastEnabled != it) mismatches += "multicast setting was rejected or restored" }
        mismatches.joinToString("; ")
    }

    // Legacy method for backward compatibility
    suspend fun getInterfaces(): List<InterfaceInfo> = withContext(Dispatchers.IO) {
        val details = getDetailedInterfaces()
        details.map {
            InterfaceInfo(
                name = it.name,
                state = it.state,
                ip = if (it.ipv4 != "No IPv4 assigned") it.ipv4.substringBefore("/") else "",
                mac = it.mac,
                mtu = it.mtu
            )
        }
    }

    suspend fun isIpForwardingEnabled(): Boolean = withContext(Dispatchers.IO) {
        RootShell.run("cat /proc/sys/net/ipv4/ip_forward 2>/dev/null").stdout.trim() == "1"
    }

    suspend fun setIpForwarding(enabled: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enabled) "1" else "0"
        val r = RootShell.run("""
            echo $v > /proc/sys/net/ipv4/ip_forward &&
            echo $v > /proc/sys/net/ipv6/conf/all/forwarding &&
            echo $v > /proc/sys/net/ipv6/conf/default/forwarding
        """.trimIndent())
        if (r.success) {
            if (enabled) "✓ IPv4/IPv6 packet forwarding enabled." else "✓ IPv4/IPv6 packet forwarding disabled."
        } else {
            "⚠ Failed to update IP forwarding (exit ${r.exitCode}): ${r.stderr.ifBlank { r.stdout }}"
        }
    }

    suspend fun getIptables(table: String = "filter"): String = withContext(Dispatchers.IO) {
        val tbl = if (table in listOf("filter", "nat", "mangle", "raw")) table else "filter"
        RootShell.run("iptables -t $tbl -L -n -v 2>/dev/null").stdout.ifBlank { "No rules found for table $tbl." }
    }

    suspend fun getRoutingTable(): String = withContext(Dispatchers.IO) {
        RootShell.run("ip route show table all 2>/dev/null | grep -v 'table local' | grep -v 'table 255' | head -40").stdout
    }

    suspend fun getDns(): String = withContext(Dispatchers.IO) {
        val liveDns = RootShell.run("dumpsys connectivity 2>/dev/null | grep -m1 'DnsAddresses:' | sed 's/.*DnsAddresses: *\\(\\[[^]]*\\]\\).*/\\1/'").stdout.trim()
        val privMode = RootShell.run("settings get global private_dns_mode 2>/dev/null").stdout.trim().ifBlank { "default" }
        val privSpec = RootShell.run("settings get global private_dns_specifier 2>/dev/null").stdout.trim()
        val legacy1 = RootShell.getProp("net.dns1")
        val legacy2 = RootShell.getProp("net.dns2")
        buildString {
            append("Active Network DNS: ${liveDns.ifBlank { "Not reported" }}")
            append("\nPrivate DNS Mode: $privMode")
            if (privSpec.isNotBlank() && privSpec != "null") append(" ($privSpec)")
            if (legacy1.isNotBlank() || legacy2.isNotBlank()) {
                append("\nLegacy net.dns: ${listOf(legacy1, legacy2).filter { it.isNotBlank() }.joinToString(", ")}")
            }
        }
    }

    suspend fun setDns(dns1: String, dns2: String): String = withContext(Dispatchers.IO) {
        if (!isSafeNetworkTarget(dns1)) return@withContext "Invalid primary DNS address."
        if (dns2.isNotBlank() && !isSafeNetworkTarget(dns2)) return@withContext "Invalid secondary DNS address."
        val r1 = RootShell.setProp("net.dns1", dns1)
        if (dns2.isNotBlank()) RootShell.setProp("net.dns2", dns2)
        val r2 = RootShell.run("settings put global private_dns_mode off")
        if (r1 && r2.success) {
            "✓ Legacy DNS properties set to $dns1${if (dns2.isNotBlank()) " / $dns2" else ""} and Private DNS turned off (note: Android 13 uses active network DNS / Private DNS)."
        } else {
            "⚠ Could not fully update DNS settings."
        }
    }

    suspend fun resetDnsToStock(): String = withContext(Dispatchers.IO) {
        RootShell.setProp("net.dns1", "")
        RootShell.setProp("net.dns2", "")
        RootShell.run("settings put global private_dns_mode opportunistic")
        "✓ DNS reset to factory stock (Carrier / ISP automatic DNS)."
    }

    suspend fun ping(host: String, count: Int = 4, iface: String? = null): String = withContext(Dispatchers.IO) {
        if (!isSafeNetworkTarget(host)) return@withContext "Invalid host name or IP address."
        if (!iface.isNullOrBlank() && !iface.matches(Regex("[A-Za-z0-9_.:-]{1,15}"))) {
            return@withContext "Invalid network interface."
        }
        val ifaceFlag = if (!iface.isNullOrBlank()) "-I ${RootShell.quote(iface)} " else ""
        RootShell.run("ping -c ${count.coerceIn(1, 10)} -W 2 $ifaceFlag${RootShell.quote(host)}", 25).output
    }

    suspend fun traceroute(host: String): String = withContext(Dispatchers.IO) {
        if (!isSafeNetworkTarget(host)) return@withContext "Invalid host name or IP address."
        RootShell.run("traceroute -n -m 15 -w 2 ${RootShell.quote(host)}", 35).output
    }

    private fun isSafeNetworkTarget(host: String): Boolean =
        host.length in 1..253 &&
            host.matches(Regex("[A-Za-z0-9._:-]+")) &&
            !host.startsWith("-") &&
            !host.contains("..")

    suspend fun getBandwidth(): String = withContext(Dispatchers.IO) {
        RootShell.run("cat /proc/net/dev 2>/dev/null | grep -E 'rmnet|eth|swlan|wlan|rndis'").stdout
    }

    data class VolteSlotStatus(
        val slotIndex: Int,
        val subId: Int = -1,
        val carrierName: String = "",
        val dataIface: String = "",
        val imsIface: String = "",
        val imsUp: Boolean = false,
        val imsIp6: String = "",
        val enabled: Boolean = true,
        val voicecallType: Int = 0,
        val isDefaultData: Boolean = false
    )

    data class VolteStatus(
        val enabled: Boolean = true,
        val rmnet1Up: Boolean = false,
        val rmnet1Ip6: String = "",
        val voicecallType: Int = 0,
        val slots: List<VolteSlotStatus> = emptyList()
    )

    suspend fun getVolteStatus(): VolteStatus = withContext(Dispatchers.IO) {
        val raw = RootShell.run(
            """
            vt1=${'$'}(settings get system voicecall_type 2>/dev/null | tr -dc '0-9')
            vt2=${'$'}(settings get system voicecall_type2 2>/dev/null | tr -dc '0-9')
            ddsub=${'$'}(dumpsys isub 2>/dev/null | sed -n 's/.*defaultDataSubId=\([0-9-]*\).*/\1/p' | head -n 1)
            [ -z "${'$'}ddsub" ] && ddsub=${'$'}(settings get global multi_sim_data_call 2>/dev/null | tr -dc '0-9')
            cnames=${'$'}(getprop gsm.sim.operator.alpha 2>/dev/null)
            # Parse subId -> slotIndex map from isub
            sub0=${'$'}(dumpsys isub 2>/dev/null | grep '{id=' | grep 'simSlotIndex=0' | head -n 1 | sed -n 's/.*{id=\([0-9]*\).*/\1/p')
            sub1=${'$'}(dumpsys isub 2>/dev/null | grep '{id=' | grep 'simSlotIndex=1' | head -n 1 | sed -n 's/.*{id=\([0-9]*\).*/\1/p')
            # Dynamically find IMS and INTERNET rmnet* interface for each subId from connectivity dump
            conn=${'$'}(dumpsys connectivity 2>/dev/null | grep 'NetworkAgentInfo{' | grep 'Transports: CELLULAR' | grep 'CONNECTED')
            ims_for() {
              sid="${'$'}1"; def="${'$'}2"
              if [ -n "${'$'}sid" ]; then
                hit=${'$'}(printf '%s\n' "${'$'}conn" | grep "mSubId = ${'$'}sid]" | grep 'IMS' | sed -n 's/.*InterfaceName: \([^ ]*\).*/\1/p' | head -n 1)
                [ -n "${'$'}hit" ] && { echo "${'$'}hit"; return; }
              fi
              echo "${'$'}def"
            }
            data_for() {
              sid="${'$'}1"; def="${'$'}2"
              if [ -n "${'$'}sid" ]; then
                hit=${'$'}(printf '%s\n' "${'$'}conn" | grep "mSubId = ${'$'}sid]" | grep 'INTERNET' | sed -n 's/.*InterfaceName: \([^ ]*\).*/\1/p' | head -n 1)
                [ -n "${'$'}hit" ] && { echo "${'$'}hit"; return; }
              fi
              echo "${'$'}def"
            }
            ims0=${'$'}(ims_for "${'$'}sub0" "rmnet1")
            ims1=${'$'}(ims_for "${'$'}sub1" "rmnet5")
            dat0=${'$'}(data_for "${'$'}sub0" "rmnet0")
            dat1=${'$'}(data_for "${'$'}sub1" "rmnet4")
            for pair in "0:${'$'}sub0:${'$'}vt1:${'$'}dat0:${'$'}ims0" "1:${'$'}sub1:${'$'}vt2:${'$'}dat1:${'$'}ims1"; do
              idx=${'$'}{pair%%:*}; rest=${'$'}{pair#*:}
              sid=${'$'}{rest%%:*}; rest=${'$'}{rest#*:}
              vt=${'$'}{rest%%:*}; rest=${'$'}{rest#*:}
              dif=${'$'}{rest%%:*}; iif=${'$'}{rest#*:}
              f=${'$'}((idx + 1))
              cn=${'$'}(printf '%s' "${'$'}cnames" | cut -d, -f"${'$'}f" | sed 's/^ *//;s/ *$//')
              [ -z "${'$'}cn" ] && cn="SIM ${'$'}f"
              up=0
              [ -d "/sys/class/net/${'$'}iif" ] && /system/bin/ip link show dev "${'$'}iif" 2>/dev/null | grep -q '<[^>]*UP' && up=1
              ip6=""
              [ -d "/sys/class/net/${'$'}iif" ] && ip6=${'$'}(/system/bin/ip -6 addr show dev "${'$'}iif" scope global 2>/dev/null | awk '/inet6 /{print ${'$'}2}' | head -n 1)
              isdd=0
              [ -n "${'$'}sid" ] && [ "${'$'}sid" = "${'$'}ddsub" ] && isdd=1
              forced_off=0
              grep -qx "${'$'}idx" /data/adb/galaxy_suite_companion/volte_off_slots 2>/dev/null && forced_off=1
              grep -q 'name="enableIms" value="false"' "/data/user_de/0/com.sec.imsservice/shared_prefs/imsswitch_${'$'}idx.xml" 2>/dev/null && forced_off=1
              echo "SLOT|${'$'}idx|${'$'}{sid:--1}|${'$'}cn|${'$'}dif|${'$'}iif|${'$'}up|${'$'}ip6|${'$'}{vt:-0}|${'$'}isdd|${'$'}forced_off"
            done
            """.trimIndent()
        ).stdout.trim()

        val slots = raw.lines().filter { it.startsWith("SLOT|") }.mapNotNull { line ->
            val p = line.split('|')
            if (p.size < 10) null else {
                val idx = p[1].toIntOrNull() ?: return@mapNotNull null
                val vt = p[8].toIntOrNull() ?: 0
                val forcedOff = p.getOrNull(10) == "1"
                val up = p[6] == "1"
                VolteSlotStatus(
                    slotIndex = idx,
                    subId = p[2].toIntOrNull() ?: -1,
                    carrierName = p[3].ifBlank { "SIM ${idx + 1}" },
                    dataIface = p[4],
                    imsIface = p[5],
                    imsUp = up,
                    imsIp6 = p[7],
                    enabled = !forcedOff && vt == 0,
                    voicecallType = vt,
                    isDefaultData = p[9] == "1"
                )
            }
        }
        val s0 = slots.firstOrNull { it.slotIndex == 0 }
        VolteStatus(
            enabled = s0?.enabled ?: false,
            rmnet1Up = s0?.imsUp ?: false,
            rmnet1Ip6 = s0?.imsIp6.orEmpty(),
            voicecallType = s0?.voicecallType ?: 1,
            slots = slots
        )
    }

    suspend fun setVolteSlotEnabled(slotIndex: Int, enable: Boolean): String = withContext(Dispatchers.IO) {
        val vt = if (enable) "0" else "1" // Samsung One UI: 0 = VoLTE ON, 1 = CS voice (VoLTE OFF)
        val flag = if (enable) "1" else "0"
        val imsCmd = if (enable) "enable" else "disable"
        val settingKey = if (slotIndex == 1) "voicecall_type2" else "voicecall_type"
        val videoKey = if (slotIndex == 1) "videocall_type2" else "videocall_type"
        val otherKey = if (slotIndex == 1) "voicecall_type" else "voicecall_type2"
        val mmtelProp = if (slotIndex == 1) "persist.sys.ims.supportmmtel2" else "persist.sys.ims.supportmmtel1"
        val fallbackIms = if (slotIndex == 1) "rmnet5" else "rmnet1"
        val res = RootShell.run(
            """
            STATE_DIR=/data/adb/galaxy_suite_companion
            OFF_FILE="${'$'}STATE_DIR/volte_off_slots"
            CACHE_IF="${'$'}STATE_DIR/ims_iface_slot$slotIndex"
            mkdir -p "${'$'}STATE_DIR" 2>/dev/null || true
            # Dynamically resolve this slot's live IMS interface (fallback cached or rmnet1/rmnet5)
            sid=${'$'}(dumpsys isub 2>/dev/null | grep '{id=' | grep 'simSlotIndex=$slotIndex' | head -n 1 | sed -n 's/.*{id=\([0-9]*\).*/\1/p')
            iif=""
            if [ -n "${'$'}sid" ]; then
              iif=${'$'}(dumpsys connectivity 2>/dev/null | grep 'NetworkAgentInfo{' | grep 'Transports: CELLULAR' | grep 'IMS' | grep "mSubId = ${'$'}sid]" | sed -n 's/.*InterfaceName: \([^ ]*\).*/\1/p' | head -n 1)
            fi
            [ -z "${'$'}iif" ] && [ -r "${'$'}CACHE_IF" ] && iif=${'$'}(cat "${'$'}CACHE_IF" 2>/dev/null | tr -d ' \r\n')
            [ -z "${'$'}iif" ] && iif="$fallbackIms"
            printf '%s\n' "${'$'}iif" > "${'$'}CACHE_IF" 2>/dev/null || true

            # Patch Samsung per-slot imsswitch_N.xml (stops RegiGvnRjil from re-bringing Jio rmnet5 UP!)
            XML="/data/user_de/0/com.sec.imsservice/shared_prefs/imsswitch_$slotIndex.xml"
            BAK="${'$'}STATE_DIR/imsswitch_$slotIndex.xml.bak"
            XML_BOOL="true"
            [ "$vt" = "1" ] && XML_BOOL="false"
            OLD_BOOL="false"
            [ "$vt" = "1" ] && OLD_BOOL="true"
            if [ -f "${'$'}XML" ]; then
              [ -f "${'$'}BAK" ] || cp -p "${'$'}XML" "${'$'}BAK" 2>/dev/null || true
              sed -i \
                -e "s/\(<boolean name=\"enableIms\" value=\"\)${'$'}OLD_BOOL\(\"\)/\1${'$'}XML_BOOL\2/" \
                -e "s/\(<boolean name=\"enableServiceVolte\" value=\"\)${'$'}OLD_BOOL\(\"\)/\1${'$'}XML_BOOL\2/" \
                -e "s/\(<boolean name=\"enableServiceVowifi\" value=\"\)${'$'}OLD_BOOL\(\"\)/\1${'$'}XML_BOOL\2/" \
                -e "s/\(<boolean name=\"mmtel\" value=\"\)${'$'}OLD_BOOL\(\"\)/\1${'$'}XML_BOOL\2/" \
                -e "s/\(<boolean name=\"mmtel-video\" value=\"\)${'$'}OLD_BOOL\(\"\)/\1${'$'}XML_BOOL\2/" \
                "${'$'}XML" 2>/dev/null || true
              if [ "$slotIndex" -eq 1 ]; then
                sed -i "s/\(<int name=\"voicecall_type_RJIL_IN\" value=\"\)[01]\(\"\)/\1$vt\2/" "${'$'}XML" 2>/dev/null || true
              fi
              chown system:system "${'$'}XML" 2>/dev/null || true
              chmod 660 "${'$'}XML" 2>/dev/null || true
            fi

            settings put system $settingKey $vt 2>/dev/null || true
            settings put system $videoKey $vt 2>/dev/null || true
            resetprop $mmtelProp "$flag" 2>/dev/null || setprop $mmtelProp "$flag" 2>/dev/null || true
            cmd phone ims $imsCmd -s $slotIndex </dev/null 2>/dev/null || true

            # Persist disabled slots so service.sh guardian keeps SIM 2 (e.g. Jio IMS rmnet5) permanently off
            tmp_off="${'$'}OFF_FILE.tmp"
            : > "${'$'}tmp_off"
            if [ -f "${'$'}OFF_FILE" ]; then
              grep -vx '$slotIndex' "${'$'}OFF_FILE" >> "${'$'}tmp_off" 2>/dev/null || true
            fi
            if [ "$vt" = "1" ]; then
              echo "$slotIndex" >> "${'$'}tmp_off"
            fi
            sort -u "${'$'}tmp_off" > "${'$'}OFF_FILE" 2>/dev/null || true
            rm -f "${'$'}tmp_off" 2>/dev/null || true

            other_vt=${'$'}(settings get system $otherKey 2>/dev/null | tr -dc '0-9')
            any_on=0
            [ "$vt" = "0" ] && any_on=1
            [ "${'$'}{other_vt:-0}" = "0" ] && any_on=1
            resetprop persist.dbg.ims_volte_enable "${'$'}any_on" 2>/dev/null || setprop persist.dbg.ims_volte_enable "${'$'}any_on" 2>/dev/null || true
            resetprop persist.dbg.volte_avail_ovr "${'$'}any_on" 2>/dev/null || setprop persist.dbg.volte_avail_ovr "${'$'}any_on" 2>/dev/null || true
            resetprop persist.vendor.mtk.volte.enable "${'$'}any_on" 2>/dev/null || setprop persist.vendor.mtk.volte.enable "${'$'}any_on" 2>/dev/null || true
            if [ "$slotIndex" -eq 0 ]; then
              settings put system prefered_ims_call $flag 2>/dev/null || true
            fi
            # Restart persistent com.sec.imsservice so it reloads imsswitch_N.xml cleanly (am force-stop ignores persistent apps)
            IMS_PID=${'$'}(pidof com.sec.imsservice 2>/dev/null)
            if [ -n "${'$'}IMS_PID" ]; then
              kill -9 ${'$'}IMS_PID 2>/dev/null || true
            fi
            if [ -d "/sys/class/net/${'$'}iif" ]; then
              if [ "$vt" = "1" ]; then
                /system/bin/ip -6 addr flush dev "${'$'}iif" scope global 2>/dev/null || true
                /system/bin/ip link set dev "${'$'}iif" down 2>/dev/null || true
              else
                /system/bin/ip link set dev "${'$'}iif" up 2>/dev/null || true
              fi
            fi
            echo "OK|${'$'}iif"
            """.trimIndent(),
            timeoutSecs = 20
        )
        val okLine = res.output.lines().firstOrNull { it.startsWith("OK|") }
        if (okLine != null) {
            val iface = okLine.removePrefix("OK|").ifBlank { fallbackIms }
            val simLabel = "SIM ${slotIndex + 1}"
            if (enable) "$simLabel VoLTE / IMS ($iface) enabled. Toggle Airplane Mode once if IMS takes a few seconds to register."
            else "$simLabel VoLTE / IMS ($iface) disabled persistently (mmtel=0 + guardian keeps $iface down; other SIM untouched)."
        } else {
            "Failed to update SIM ${slotIndex + 1} VoLTE: ${res.stderr.ifBlank { res.output }}"
        }
    }

    suspend fun setVolteEnabled(enable: Boolean): String = setVolteSlotEnabled(0, enable)
}
