package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object DiscoveryRelayManager {
    private const val RELAY_CTL = "/data/adb/modules/galaxy_suite_companion/system/bin/lan_relay_ctl.sh"

    private val startScript = """
        set -eu
        ETH_IF=""
        for eth_cand in eth0 eth1; do
            if [ -d "/sys/class/net/${'$'}eth_cand" ] && ip -4 addr show dev "${'$'}eth_cand" 2>/dev/null | grep -q 'inet '; then
                ETH_IF="${'$'}eth_cand"
                break
            fi
        done
        AP_IF=""
        for candidate in swlan0 ap0 wlan1; do
            if [ -d "/sys/class/net/${'$'}candidate" ] && ip -4 addr show dev "${'$'}candidate" 2>/dev/null | grep -q 'inet '; then
                AP_IF="${'$'}candidate"
                break
            fi
        done
        if [ ! -x "$RELAY_CTL" ]; then
            echo "Discovery relay controller is missing. Update the companion module first."
            exit 1
        fi
        if [ -z "${'$'}ETH_IF" ]; then
            echo "Start Android native Ethernet tethering and connect the Ethernet adapter first."
            exit 1
        fi
        if [ -z "${'$'}AP_IF" ]; then
            echo "Start the Wi-Fi hotspot first."
            exit 1
        fi
        sh "$RELAY_CTL" start "${'$'}ETH_IF" "${'$'}AP_IF"
    """.trimIndent()

    private val stopScript = """
        if [ -x "$RELAY_CTL" ]; then
            sh "$RELAY_CTL" stop
        else
            echo "Discovery relay controller is missing."
            exit 1
        fi
    """.trimIndent()

    private val statusScript = """
        PID=${'$'}(cat /data/local/tmp/lan_discovery_relay.pid 2>/dev/null || true)
        case "${'$'}PID" in ''|*[!0-9]*) echo 0; exit 0 ;; esac
        [ -r "/proc/${'$'}PID/cmdline" ] || { echo 0; exit 0; }
        CMDLINE=${'$'}(tr '\000' ' ' < "/proc/${'$'}PID/cmdline" 2>/dev/null || true)
        case "${'$'}CMDLINE" in *"lan_discovery_relay "*"--source-preserving-v2"*) echo 1 ;; *) echo 0 ;; esac
    """.trimIndent()

    suspend fun setDiscoveryRelay(enabled: Boolean): String = withContext(Dispatchers.IO) {
        val script = if (enabled) startScript else stopScript
        val result = RootShell.run(script, 30)
        if (!result.success) {
            return@withContext result.output.ifBlank { "Discovery relay ${if (enabled) "start" else "stop"} failed (exit ${result.exitCode})." }
        }

        val active = isDiscoveryRelayActive()
        if (enabled && active) "Discovery relay started for Ethernet and hotspot discovery only. It does not bridge or route client traffic."
        else if (!enabled && !active) "Discovery relay stopped. Android-native tethering was left unchanged."
        else "Discovery relay state could not be verified; refresh the Ethernet status before retrying."
    }

    suspend fun isDiscoveryRelayActive(): Boolean = withContext(Dispatchers.IO) {
        RootShell.run(statusScript).stdout.trim() == "1"
    }
}
