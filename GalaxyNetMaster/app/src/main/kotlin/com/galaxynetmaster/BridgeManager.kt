package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class BridgePortAudit(
    val name: String,
    val present: Boolean = false,
    val adminUp: Boolean = false,
    val carrier: String = "unknown",
    val master: String = "",
    val ipv4Global: String = "",
    val ipv6Global: String = ""
) {
    val hasGlobalAddress: Boolean
        get() = ipv4Global.isNotBlank() || ipv6Global.isNotBlank()
}

data class BridgeAudit(
    val rootAvailable: Boolean = false,
    val model: String = "",
    val codename: String = "",
    val kernel: String = "",
    val usbFunctions: String = "",
    val bridgeCoreAvailable: Boolean = false,
    val bridgeAuthCompatible: Boolean = false,
    val ipToolAvailable: Boolean = false,
    val eth0: BridgePortAudit = BridgePortAudit("eth0"),
    val swlan0: BridgePortAudit = BridgePortAudit("swlan0"),
    val rndis0: BridgePortAudit = BridgePortAudit("rndis0"),
    val bridgePort: BridgePortAudit? = null,
    val wifiTetherActive: Boolean = false,
    val rndisTetherActive: Boolean = false,
    val ethTetherActive: Boolean = false,
    val runtimeState: String = "disabled",
    val runtimeBridgeName: String = "",
    val runtimeMessage: String = "",
    val discoveryRelayRunning: Boolean = false,
    val commandError: String? = null
) {
    val supportedDevice: Boolean
        get() = model == "SM-M326B" && codename in setOf("a32x", "a32xins")

    val bridgeActive: Boolean
        get() = runtimeState == "active"

    val bridgeOwned: Boolean
        get() = runtimeBridgeName.matches(Regex("swlan[2-9]")) &&
            runtimeState in setOf("active", "restoring", "stopping", "error")

    val transitionPending: Boolean
        get() = runtimeState in setOf("queued", "preparing", "restoring", "stopping")

    val enableBlockers: List<String>
        get() = buildList {
            if (!rootAvailable) add("Root access is unavailable.")
            if (!supportedDevice) add("Bridged LAN is restricted to SM-M326B (a32x/a32xins).")
            if (!bridgeCoreAvailable) add("The running kernel bridge core is unavailable.")
            if (!bridgeAuthCompatible) add("Bridged LAN is locked because the live test caused hotspot authentication failures. Keep native tethering active until a driver/framework fix passes client-authentication tests.")
            if (!ipToolAvailable) add("The Android ip utility is unavailable.")
            if (!swlan0.present) add("The Wi-Fi hotspot interface swlan0 is not present.")
            if (!rndis0.present) add("The USB RNDIS interface rndis0 is not present.")
            if (!wifiTetherActive) add("Start Android-native Wi-Fi hotspot tethering first.")
            if (!rndisTetherActive) add("Start Android-native USB RNDIS tethering first.")
            if (ethTetherActive) add("Stop Ethernet tethering; eth0 is intentionally excluded from Stage 1.")
            if (!bridgeActive && swlan0.master.isNotBlank()) add("swlan0 already belongs to ${swlan0.master}.")
            if (!bridgeActive && rndis0.master.isNotBlank()) add("rndis0 already belongs to ${rndis0.master}.")
            if (bridgeOwned && !bridgeActive) add("Bridge cleanup is pending; switch bridged LAN off to restore native tethering.")
            if (transitionPending) add("Wait for the current bridge transition to finish.")
            commandError?.takeIf { it.isNotBlank() }?.let { add("Live audit failed: $it") }
        }

    val canEnable: Boolean
        get() = enableBlockers.isEmpty() && !bridgeActive
}

object BridgeManager {
    private const val STATE_DIR = "/data/adb/galaxy_suite_companion"
    private const val MODULE_CONTROL = "/data/adb/modules/galaxy_suite_companion/system/bin/gnm_bridge_ctl.sh"

    private val inspectScript = """
        echo "root|${'$'}(id -u 2>/dev/null)"
        echo "device|${'$'}(getprop ro.product.model 2>/dev/null)|${'$'}(getprop ro.product.device 2>/dev/null)"
        echo "kernel|${'$'}(uname -r 2>/dev/null)"
        echo "usb|${'$'}(getprop sys.usb.state 2>/dev/null)"
        bridge_available=0
        if [ -d /sys/module/bridge ] || grep -q '^bridge ' /proc/modules 2>/dev/null; then
            bridge_available=1
        elif [ -r /proc/config.gz ]; then
            if (command -v zcat >/dev/null 2>&1 && zcat /proc/config.gz 2>/dev/null || gzip -dc /proc/config.gz 2>/dev/null) | grep -q '^CONFIG_BRIDGE=y'; then
                bridge_available=1
            fi
        fi
        echo "bridge_core|${'$'}bridge_available"
        bridge_auth_compatible=0
        if [ "${'$'}(cat ${STATE_DIR}/bridge_auth_compatible 2>/dev/null)" = "1" ]; then bridge_auth_compatible=1; fi
        echo "bridge_auth|${'$'}bridge_auth_compatible"
        if command -v ip >/dev/null 2>&1; then echo "ip_tool|1"; else echo "ip_tool|0"; fi
        tether_dump=${'$'}(dumpsys tethering 2>/dev/null)
        for iface in swlan0 rndis0 eth0; do
            if printf '%s\n' "${'$'}tether_dump" | grep -Fq "${'$'}iface - TetheredState"; then tethered=1; else tethered=0; fi
            echo "tether|${'$'}iface|${'$'}tethered"
        done
        runtime_state=${'$'}(sed -n 's/^state=//p' ${STATE_DIR}/bridge_status 2>/dev/null | head -1)
        bridge_name=${'$'}(sed -n 's/^bridge=//p' ${STATE_DIR}/bridge_status 2>/dev/null | head -1)
        runtime_message=${'$'}(sed -n 's/^message=//p' ${STATE_DIR}/bridge_status 2>/dev/null | head -1 | tr '\n|' '  ')
        request_mode=${'$'}(cat ${STATE_DIR}/bridge_request 2>/dev/null)
        if [ "${'$'}request_mode" = enable ] && { [ -z "${'$'}runtime_state" ] || [ "${'$'}runtime_state" = disabled ]; }; then runtime_state=queued; fi
        if [ "${'$'}request_mode" = disable ] && [ "${'$'}runtime_state" = active ]; then runtime_state=stopping; fi
        [ -n "${'$'}runtime_state" ] || runtime_state=disabled
        echo "runtime|${'$'}runtime_state|${'$'}bridge_name|${'$'}runtime_message"
        for iface in swlan0 eth0 rndis0; do
            if [ ! -d "/sys/class/net/${'$'}iface" ]; then
                echo "port|${'$'}iface|0|unknown|0|unknown|||"
                continue
            fi
            link_flags=${'$'}(ip -o link show dev "${'$'}iface" 2>/dev/null | sed -n '1s/.*<\([^>]*\)>.*/\1/p')
            case ",${'$'}link_flags," in *,UP,*) admin_up=1 ;; *) admin_up=0 ;; esac
            carrier=${'$'}(cat "/sys/class/net/${'$'}iface/carrier" 2>/dev/null)
            case "${'$'}carrier" in 0|1) ;; *) carrier=unknown ;; esac
            master=${'$'}(readlink "/sys/class/net/${'$'}iface/master" 2>/dev/null)
            master=${'$'}{master##*/}
            ipv4=${'$'}(ip -4 -o addr show dev "${'$'}iface" scope global 2>/dev/null | awk '{print ${'$'}4}' | tr '\n' ',')
            ipv6=${'$'}(ip -6 -o addr show dev "${'$'}iface" scope global 2>/dev/null | awk '{print ${'$'}4}' | tr '\n' ',')
            ipv4=${'$'}{ipv4%,}
            ipv6=${'$'}{ipv6%,}
            echo "port|${'$'}iface|1|${'$'}(cat "/sys/class/net/${'$'}iface/operstate" 2>/dev/null)|${'$'}admin_up|${'$'}carrier|${'$'}master|${'$'}ipv4|${'$'}ipv6"
        done
        case "${'$'}bridge_name" in swlan[2-9])
            if [ -d "/sys/class/net/${'$'}bridge_name" ]; then
                master=bridge
                ipv4=${'$'}(ip -4 -o addr show dev "${'$'}bridge_name" scope global 2>/dev/null | awk '{print ${'$'}4}' | tr '\n' ',')
                ipv6=${'$'}(ip -6 -o addr show dev "${'$'}bridge_name" scope global 2>/dev/null | awk '{print ${'$'}4}' | tr '\n' ',')
                ipv4=${'$'}{ipv4%,}
                ipv6=${'$'}{ipv6%,}
                echo "bridge_port|${'$'}bridge_name|1|${'$'}(cat "/sys/class/net/${'$'}bridge_name/operstate" 2>/dev/null)|1|unknown|${'$'}master|${'$'}ipv4|${'$'}ipv6"
            fi
        ;; esac
    """.trimIndent()

    suspend fun inspect(): BridgeAudit = withContext(Dispatchers.IO) {
        val result = RootShell.run(inspectScript)
        val relayRunning = DiscoveryRelayManager.isDiscoveryRelayActive()
        parseAudit(result.stdout, relayRunning).copy(
            commandError = if (result.success) null else result.output.ifBlank { "root diagnostic exited ${result.exitCode}" }
        )
    }

    suspend fun requestMode(enabled: Boolean): String = withContext(Dispatchers.IO) {
        val mode = if (enabled) "enable" else "disable"
        val script = """
            set -eu
            STATE=${RootShell.quote(STATE_DIR)}
            CONTROL=${RootShell.quote(MODULE_CONTROL)}
            [ -x "${'$'}CONTROL" ] || { echo "Update/install the Galaxy Suite companion module before using bridged LAN."; exit 1; }
            mkdir -p "${'$'}STATE"
            REQUEST="${'$'}STATE/bridge_request"
            TMP="${'$'}REQUEST.tmp.${'$'}${'$'}"
            printf '%s\n' ${RootShell.quote(mode)} > "${'$'}TMP"
            mv "${'$'}TMP" "${'$'}REQUEST"
            echo "${if (enabled) "Bridge start" else "Native tether restore"} request queued for the Magisk service."
        """.trimIndent()
        val result = RootShell.run(script)
        if (result.success) result.stdout.ifBlank { "Bridge request queued." }
        else result.output.ifBlank { "Could not queue bridge request (exit ${result.exitCode})." }
    }

    internal fun parseAudit(raw: String, relayRunning: Boolean): BridgeAudit {
        var rootAvailable = false
        var model = ""
        var codename = ""
        var kernel = ""
        var usbFunctions = ""
        var bridgeCoreAvailable = false
        var bridgeAuthCompatible = false
        var ipToolAvailable = false
        var wifiTetherActive = false
        var rndisTetherActive = false
        var ethTetherActive = false
        var runtimeState = "disabled"
        var runtimeBridgeName = ""
        var runtimeMessage = ""
        var bridgePort: BridgePortAudit? = null
        val ports = mutableMapOf<String, BridgePortAudit>()

        raw.lineSequence().forEach { line ->
            val parts = line.split('|', limit = 9)
            when (parts.firstOrNull()) {
                "root" -> rootAvailable = parts.getOrNull(1) == "0"
                "device" -> {
                    model = parts.getOrNull(1).orEmpty()
                    codename = parts.getOrNull(2).orEmpty()
                }
                "kernel" -> kernel = parts.getOrNull(1).orEmpty()
                "usb" -> usbFunctions = parts.getOrNull(1).orEmpty()
                "bridge_core" -> bridgeCoreAvailable = parts.getOrNull(1) == "1"
                "bridge_auth" -> bridgeAuthCompatible = parts.getOrNull(1) == "1"
                "ip_tool" -> ipToolAvailable = parts.getOrNull(1) == "1"
                "tether" -> when (parts.getOrNull(1)) {
                    "swlan0" -> wifiTetherActive = parts.getOrNull(2) == "1"
                    "rndis0" -> rndisTetherActive = parts.getOrNull(2) == "1"
                    "eth0" -> ethTetherActive = parts.getOrNull(2) == "1"
                }
                "runtime" -> {
                    runtimeState = parts.getOrNull(1).orEmpty().ifBlank { "disabled" }
                    runtimeBridgeName = parts.getOrNull(2).orEmpty()
                    runtimeMessage = parts.getOrNull(3).orEmpty()
                }
                "port", "bridge_port" -> {
                    val name = parts.getOrNull(1) ?: return@forEach
                    val port = BridgePortAudit(
                        name = name,
                        present = parts.getOrNull(2) == "1",
                        adminUp = parts.getOrNull(4) == "1",
                        carrier = parts.getOrNull(5).orEmpty().ifBlank { "unknown" },
                        master = parts.getOrNull(6).orEmpty(),
                        ipv4Global = parts.getOrNull(7).orEmpty(),
                        ipv6Global = parts.getOrNull(8).orEmpty()
                    )
                    if (parts.first() == "bridge_port") bridgePort = port else ports[name] = port
                }
            }
        }

        return BridgeAudit(
            rootAvailable = rootAvailable,
            model = model,
            codename = codename,
            kernel = kernel,
            usbFunctions = usbFunctions,
            bridgeCoreAvailable = bridgeCoreAvailable,
            bridgeAuthCompatible = bridgeAuthCompatible,
            ipToolAvailable = ipToolAvailable,
            eth0 = ports["eth0"] ?: BridgePortAudit("eth0"),
            swlan0 = ports["swlan0"] ?: BridgePortAudit("swlan0"),
            rndis0 = ports["rndis0"] ?: BridgePortAudit("rndis0"),
            bridgePort = bridgePort,
            wifiTetherActive = wifiTetherActive,
            rndisTetherActive = rndisTetherActive,
            ethTetherActive = ethTetherActive,
            runtimeState = runtimeState,
            runtimeBridgeName = runtimeBridgeName,
            runtimeMessage = runtimeMessage,
            discoveryRelayRunning = relayRunning
        )
    }
}
