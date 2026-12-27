package com.galaxynetmaster

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class UsbEthInterface(
    val name: String,
    val state: String,
    val ip: String,
    val mac: String,
    val speed: String,
    val duplex: String,
    val driver: String,
    val carrier: Boolean,
    val isUsbNamed: Boolean
)

data class UsbEthStatus(
    val interfaces: List<UsbEthInterface> = emptyList(),
    val hasUsb0: Boolean = false,
    val hasEth0: Boolean = false,
    val tetherActive: Boolean = false,
    val nativeTetherActive: Boolean = false,
    val carrierDetected: Boolean = false,
    val gatewayIp: String = "Not assigned by Android",
    val connectedPcIp: String? = null,
    val connectedPcMac: String? = null,
    val autoTetherEnabled: Boolean = true,
    val adbEthernetEnabled: Boolean = true,
    val adbPort: Int = 5555,
    val isAdbRunning: Boolean = false,
    val hotplugMonitorRunning: Boolean = false,
    val discoveryRelayRunning: Boolean = false
)

object UsbEthManager {

    private const val PREFS_NAME = "galaxy_suite_prefs"
    private const val PREF_AUTO_ETH_TETHER = "pref_auto_eth_tether"
    private const val PREF_ADB_ETHERNET = "pref_adb_ethernet"
    const val NATIVE_TETHER_PROPERTY = "persist.gnm.ethernet_tether"
    private const val ETHERNET_ENABLED_FLAG = "/data/adb/galaxy_suite_companion/ethernet_tether.enabled"
    private const val ETHERNET_DISABLED_FLAG = "/data/adb/galaxy_suite_companion/ethernet_tether.disabled"

    private const val HELPER_PATH = "/data/adb/modules/galaxy_suite_companion/system/bin/tether_bridge.jar"

    fun isAutoTetherEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(PREF_AUTO_ETH_TETHER, true)
    }

    fun setAutoTetherEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(PREF_AUTO_ETH_TETHER, enabled).apply()
        Thread { RootShell.setProp(NATIVE_TETHER_PROPERTY, if (enabled) "1" else "0") }.apply {
            name = "gnm-tether-preference"
            isDaemon = true
            start()
        }
    }

    fun isAdbEthernetEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(PREF_ADB_ETHERNET, true)
    }

    fun setAdbEthernetEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(PREF_ADB_ETHERNET, enabled).apply()
        Thread {
            val command = if (enabled) {
                "mkdir -p /data/adb/galaxy_suite_companion; rm -f /data/adb/galaxy_suite_companion/adb_ethernet.disabled; ${AdbManager.firewallAllowScript()}"
            } else {
                "mkdir -p /data/adb/galaxy_suite_companion; touch /data/adb/galaxy_suite_companion/adb_ethernet.disabled; iptables -w 2 -D INPUT -i eth0 -j GNM_ADB_5555 2>/dev/null || true"
            }
            RootShell.run(command)
        }.apply {
            name = "gnm-ethernet-adb-preference"
            isDaemon = true
            start()
        }
    }

    suspend fun ensureHelper(): Boolean = withContext(Dispatchers.IO) {
        RootShell.run("[ -r $HELPER_PATH ] && [ \$(stat -c %s $HELPER_PATH 2>/dev/null || echo 0) -gt 0 ] && echo OK")
            .stdout.trim() == "OK"
    }

    suspend fun syncNativeTether(start: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!ensureHelper()) return@withContext false
        val action = if (start) "start" else "stop"
        val cmd = "CLASSPATH=/apex/com.android.tethering/javalib/framework-tethering.jar:/apex/com.android.tethering/javalib/framework-connectivity.jar:$HELPER_PATH app_process /system/bin TetherBridge $action"
        val result = RootShell.run(cmd)
        result.success && result.output.contains("OK")
    }

    suspend fun getStatus(context: Context? = null): UsbEthStatus = withContext(Dispatchers.IO) {
        val script = """
            for iface in ${'$'}(ls /sys/class/net/ 2>/dev/null | grep -E '^usb|^eth'); do
                state=${'$'}(cat /sys/class/net/${'$'}iface/operstate 2>/dev/null)
                carrier=${'$'}(cat /sys/class/net/${'$'}iface/carrier 2>/dev/null)
                mac=${'$'}(cat /sys/class/net/${'$'}iface/address 2>/dev/null)
                speed=${'$'}(cat /sys/class/net/${'$'}iface/speed 2>/dev/null)
                duplex=${'$'}(cat /sys/class/net/${'$'}iface/duplex 2>/dev/null)
                driver=${'$'}(basename ${'$'}(readlink /sys/class/net/${'$'}iface/device/driver 2>/dev/null) 2>/dev/null)
                ip=${'$'}(ip -4 addr show ${'$'}iface 2>/dev/null | awk '/inet /{print ${'$'}2}')
                echo "${'$'}iface|${'$'}state|${'$'}mac|${'$'}speed|${'$'}duplex|${'$'}driver|${'$'}ip|${'$'}carrier"
            done
            echo "===EXTRA==="
            echo "adb_port|${'$'}(getprop service.adb.tcp.port 2>/dev/null)"
            # Connected PC IP (filter out APIPA 169.254 and FAILED/INCOMPLETE entries)
            pc_entry=${'$'}(ip neigh show dev eth0 2>/dev/null | awk '${'$'}1 !~ /^169\.254\./ && !/FAILED|INCOMPLETE/ { for (i=1; i<NF; i++) if (${'$'}i=="lladdr" && ${'$'}(i+1)!="00:00:00:00:00:00") { print ${'$'}1 "|" ${'$'}(i+1); exit } }')
            echo "pc_entry|${'$'}pc_entry"
            echo "eth_carrier|${'$'}(cat /sys/class/net/eth0/carrier 2>/dev/null)"
            if dumpsys ethernet 2>/dev/null | grep -q "Tethering interface mode: 2" || dumpsys tethering 2>/dev/null | grep -q "eth0 - TetheredState"; then
                echo "native_tether|1"
            else
                echo "native_tether|0"
            fi
        """.trimIndent()

        val raw = RootShell.run(script).stdout.trim()
        val sections = raw.split("===EXTRA===")
        val ifaceLines = sections.firstOrNull()?.lines()?.filter { it.contains("|") } ?: emptyList()
        val extras = sections.getOrNull(1).orEmpty().lineSequence().mapNotNull { line ->
            val parts = line.split("|", limit = 2)
            if (parts.size == 2) parts[0].trim() to parts[1].trim() else null
        }.toMap()

        val list = ifaceLines.mapNotNull { line ->
            val p = line.split("|")
            if (p.size >= 8) {
                val name = p[0].trim()
                val spd = p[3].trim()
                UsbEthInterface(
                    name = name,
                    state = p[1].trim().ifBlank { "unknown" },
                    mac = p[2].trim(),
                    speed = if (spd.toIntOrNull() != null && spd != "-1") "$spd Mbps" else "Unknown",
                    duplex = p[4].trim().ifBlank { "unknown" },
                    driver = p[5].trim().ifBlank { "unknown" },
                    ip = p[6].trim().ifBlank { "No IP" },
                    carrier = p[7].trim() == "1",
                    isUsbNamed = name.startsWith("usb")
                )
            } else null
        }

        val nativeTether = extras["native_tether"] == "1"
        val adbPort = extras["adb_port"]?.toIntOrNull() ?: 0
        val isAdbRunning = adbPort == 5555

        val arpEntry = extras["pc_entry"].orEmpty()
        var pcIp: String? = null
        var pcMac: String? = null
        if (arpEntry.contains("|")) {
            val parts = arpEntry.split("|")
            if (parts.size >= 2) {
                pcIp = parts[0].trim().ifBlank { null }
                pcMac = parts[1].trim().ifBlank { null }
            }
        }

        val eth0Carrier = extras["eth_carrier"] == "1"
        val tetherActive = nativeTether
        val eth0Iface = list.firstOrNull { it.name == "eth0" }
        val gateway = if (eth0Iface?.ip != null && eth0Iface.ip.contains("/")) {
            eth0Iface.ip.substringBefore("/")
        } else "Not assigned by Android"

        val relayRunning = DiscoveryRelayManager.isDiscoveryRelayActive()
        val autoTether = if (context != null) isAutoTetherEnabled(context) else true
        val adbEthernet = if (context != null) isAdbEthernetEnabled(context) else true

        UsbEthStatus(
            interfaces = list,
            hasUsb0 = list.any { it.name.startsWith("usb") },
            hasEth0 = list.any { it.name == "eth0" },
            tetherActive = tetherActive,
            nativeTetherActive = nativeTether,
            carrierDetected = eth0Carrier || list.any { it.carrier },
            gatewayIp = gateway,
            connectedPcIp = pcIp,
            connectedPcMac = pcMac,
            autoTetherEnabled = autoTether,
            adbEthernetEnabled = adbEthernet,
            adbPort = if (adbPort > 0) adbPort else 5555,
            isAdbRunning = isAdbRunning,
            hotplugMonitorRunning = true,
            discoveryRelayRunning = relayRunning
        )
    }

    suspend fun fixUsbToEth(): String = withContext(Dispatchers.IO) {
        val script = """
            fixed=0
            for iface in ${'$'}(ls /sys/class/net/ 2>/dev/null | grep -E '^usb[0-9]+'); do
                target="eth0"
                if [ -d "/sys/class/net/eth0" ]; then
                    target="eth1"
                fi
                ip link set "${'$'}iface" down 2>/dev/null
                ip link set "${'$'}iface" name "${'$'}target" 2>/dev/null
                ip link set "${'$'}target" up 2>/dev/null
                if [ -d "/sys/class/net/${'$'}target" ]; then
                    fixed=${'$'}((fixed + 1))
                    echo "✓ Renamed ${'$'}iface -> ${'$'}target"
                fi
            done
            if [ "${'$'}fixed" -eq 0 ]; then
                echo "No usb* interfaces found to rename."
            fi
        """.trimIndent()
        RootShell.run(script).stdout
    }

    suspend fun isTetherRunning(): Boolean = withContext(Dispatchers.IO) {
        RootShell.run("dumpsys ethernet 2>/dev/null | grep -q 'Tethering interface mode: 2'").success
    }

    suspend fun startEthernetTethering(): String = withContext(Dispatchers.IO) {
        RootShell.setProp(NATIVE_TETHER_PROPERTY, "1")
        fixUsbToEth()
        val started = syncNativeTether(true)
        val mode = RootShell.run("dumpsys ethernet 2>/dev/null | grep 'Tethering interface mode:'").stdout.trim()
        if (started && mode.endsWith("2")) {
            "Android native Ethernet tethering is active. Android owns the gateway, DHCP and cellular forwarding."
        } else {
            "Native Ethernet tethering did not activate (status: ${mode.ifBlank { "unavailable" }}). Check the USB-Ethernet link and Android Ethernet service."
        }
    }

    suspend fun stopEthernetTethering(): String = withContext(Dispatchers.IO) {
        RootShell.setProp(NATIVE_TETHER_PROPERTY, "0")
        val stopped = syncNativeTether(false)
        if (stopped) "Android native Ethernet tethering stopped. Ethernet ADB remains independently controlled."
        else "Stop request sent; Android Ethernet service did not confirm the mode change."
    }

    suspend fun ensureAdbOverEthernet(): String = withContext(Dispatchers.IO) {
        val script = """
            mkdir -p /data/adb/galaxy_suite_companion
            rm -f /data/adb/galaxy_suite_companion/adb_ethernet.disabled
            setprop service.adb.tcp.port 5555
            setprop persist.adb.tcp.port 5555
            ${AdbManager.firewallAllowScript()}
            if ! ss -tln 2>/dev/null | grep -Eq '(^|[[:space:]])(\*|0\.0\.0\.0|\[::\]|::):5555([[:space:]]|${'$'})' && \
               ! netstat -tuln 2>/dev/null | grep -Eq '(^|[[:space:]])(0\.0\.0\.0|:::):5555([[:space:]]|${'$'})'; then
                stop adbd 2>/dev/null
                sleep 1
                start adbd 2>/dev/null
                sleep 1
            fi
            if [ -n "${'$'}(ip -4 -o addr show dev eth0 2>/dev/null)" ] && \
               iptables -w 2 -C INPUT -i eth0 -j GNM_ADB_5555 2>/dev/null; then
                echo "Ethernet ADB firewall path configured on ${'$'}(ip -4 -o addr show dev eth0 | awk '{print ${'$'}4; exit}'):5555. Verify with adb connect from the PC."
            else
                echo "Ethernet interface or firewall path is not ready yet; retry after the Ethernet link is up."
            fi
        """.trimIndent()
        RootShell.run(script).output
    }

    suspend fun refreshAndReassignEthernet(): String = withContext(Dispatchers.IO) {
        startEthernetTethering()
    }

    // Auto-Healing & Resilient WAN Watchdog
    suspend fun checkAndHealWanTether(): String = withContext(Dispatchers.IO) {
        val mode = RootShell.run("dumpsys ethernet 2>/dev/null | grep 'Tethering interface mode:'").stdout.trim()
        if (mode.endsWith("2")) "Android native Ethernet tethering is active; Android manages addressing and DHCP."
        else "Android native Ethernet tethering is inactive; waiting for the Ethernet link or Android service."
    }

    suspend fun autoHotplugTick(context: Context) = withContext(Dispatchers.IO) {
        val autoTether = isAutoTetherEnabled(context)
        val autoAdb = isAdbEthernetEnabled(context)
        if (!autoTether && !autoAdb) return@withContext

        // 1. Rename any usb* interfaces to eth0
        val hasUsb = RootShell.run("ls /sys/class/net/ 2>/dev/null | grep -E '^usb[0-9]+'").stdout.trim().isNotBlank()
        if (hasUsb) {
            fixUsbToEth()
        }

        // 2. Check eth0 existence & carrier
        if (autoTether) {
            val hasEth0 = RootShell.run("[ -d /sys/class/net/eth0 ] && echo 1").stdout.trim() == "1"
            if (hasEth0) {
                // Ensure eth0 link is up so carrier status is active
                RootShell.run("ip link set dev eth0 up 2>/dev/null; echo c0 > /sys/class/net/eth0/queues/rx-0/rps_cpus 2>/dev/null")
                val carrier = RootShell.run("cat /sys/class/net/eth0/carrier 2>/dev/null").stdout.trim() == "1"
                if (carrier) {
                    val tetherRunning = isTetherRunning()
                    if (!tetherRunning) {
                        startEthernetTethering()
                    } else {
                        // Watchdog: If mobile data/airplane mode toggled, auto-heal routing and notify PC
                        checkAndHealWanTether()
                    }
                }
            }
        }

        // 3. Keep ADB listening on port 5555 only if enabled and not intentionally disabled
        if (autoAdb) {
            val disabledFlag = RootShell.run("[ -f /data/adb/galaxy_adb_disabled.flag ] && echo 1").stdout.trim() == "1"
            val port = RootShell.run("getprop service.adb.tcp.port").stdout.trim()
            if (!disabledFlag && port != "-1" && port != "5555") {
                ensureAdbOverEthernet()
            }
        }
    }
}
