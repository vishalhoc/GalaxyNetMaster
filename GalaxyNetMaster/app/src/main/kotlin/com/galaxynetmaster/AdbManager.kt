package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class AdbStatus(
    val isListening: Boolean = false,
    val listenerOnAllInterfaces: Boolean = false,
    val port: Int = 5555,
    val usbAdbEnabled: Boolean = true,
    val wifiAdbReady: Boolean = false,
    val hotspotAdbReady: Boolean = false,
    val ethernetAdbReady: Boolean = false,
    val usbTetherAdbReady: Boolean = false,
    val shizukuRunning: Boolean = false,
    val wlanIp: String = "Not connected",
    val hotspotIp: String = "Not active",
    val hotspotInterface: String = "",
    val usbIp: String = "Not connected",
    val usbInterface: String = "",
    val ethIp: String = "Not connected",
    val ethInterface: String = "",
    val activeConnections: Int = 0
)

object AdbManager {

    internal fun firewallAllowScript(port: Int = 5555): String {
        require(port in 1024..65535)
        val chain = "GNM_ADB_$port"
        return """
            chain=$chain
            iptables -w 2 -N "${'$'}chain" 2>/dev/null || true
            iptables -w 2 -C "${'$'}chain" -p tcp --dport $port -j ACCEPT 2>/dev/null || iptables -w 2 -A "${'$'}chain" -p tcp --dport $port -j ACCEPT
            iptables -w 2 -C "${'$'}chain" -j RETURN 2>/dev/null || iptables -w 2 -A "${'$'}chain" -j RETURN
            while iptables -w 2 -D INPUT -p tcp --dport $port -j ACCEPT 2>/dev/null; do :; done
            for net_path in /sys/class/net/*; do
                [ -e "${'$'}net_path" ] || continue
                ap_if=${'$'}{net_path##*/}
                case "${'$'}ap_if" in eth*|swlan*|ap*|wlan*|rndis[0-9]*|usb[0-9]*) ;; *) continue ;; esac
                while iptables -w 2 -D INPUT -i "${'$'}ap_if" -p tcp --dport $port -j ACCEPT 2>/dev/null; do :; done
                if [ "${'$'}ap_if" = eth0 ] && [ -f /data/adb/galaxy_suite_companion/adb_ethernet.disabled ]; then
                    while iptables -w 2 -D INPUT -i eth0 -j "${'$'}chain" 2>/dev/null; do :; done
                    continue
                fi
                iptables -w 2 -C INPUT -i "${'$'}ap_if" -j "${'$'}chain" 2>/dev/null || iptables -w 2 -I INPUT 1 -i "${'$'}ap_if" -j "${'$'}chain"
            done
        """.trimIndent()
    }

    suspend fun getStatus(): AdbStatus = withContext(Dispatchers.IO) {
        val portStr = RootShell.getProp("service.adb.tcp.port").trim()
        val persistPort = RootShell.getProp("persist.adb.tcp.port").trim()
        val rawPort = (if (portStr.isNotBlank()) portStr else persistPort).toIntOrNull() ?: -1

        val listenerOutput = if (rawPort > 0) {
            val netstatOut = RootShell.run("netstat -tuln 2>/dev/null | grep -E ':$rawPort([[:space:]]|$)'").stdout
            val ssOut = RootShell.run("ss -tln 2>/dev/null | grep -E ':$rawPort([[:space:]]|$)'").stdout
            "$ssOut\n$netstatOut"
        } else {
            ""
        }
        val isTcpListening = listenerOutput.isNotBlank()
        val listenerOnAllInterfaces = hasWildcardListener(listenerOutput, rawPort)

        val port = if (rawPort > 0) rawPort else 5555
        val ifaceStates = RootShell.run("""
            port=$port
            chain=GNM_ADB_${'$'}port
            for iface in /sys/class/net/wlan0 /sys/class/net/swlan* /sys/class/net/ap* /sys/class/net/wlan1 /sys/class/net/eth* /sys/class/net/rndis[0-9]* /sys/class/net/usb[0-9]*; do
                case "${'$'}iface" in /*) [ -e "${'$'}iface" ] || continue; iface=${'$'}{iface##*/} ;; esac
                [ -d "/sys/class/net/${'$'}iface" ] || continue
                address=${'$'}(ip -4 -o addr show dev "${'$'}iface" 2>/dev/null | awk '{print ${'$'}4; exit}')
                firewall=0
                iptables -w 2 -C INPUT -i "${'$'}iface" -j "${'$'}chain" 2>/dev/null && \
                    iptables -w 2 -C "${'$'}chain" -p tcp --dport "${'$'}port" -j ACCEPT 2>/dev/null && firewall=1
                echo "${'$'}iface|${'$'}address|${'$'}firewall"
            done
        """.trimIndent()).stdout.lines().mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size == 3) parts[0] to (parts[1] to (parts[2] == "1")) else null
        }.toMap()

        val usbConfig = RootShell.getProp("sys.usb.config")
        val usbAdb = usbConfig.contains("adb")

        val shizukuAlive = RootShell.run("pgrep -f 'shizuku' 2>/dev/null").stdout.isNotBlank()

        val wlanIp = ifaceStates["wlan0"]?.first?.substringBefore('/') ?: ""
        val hotspotEntry = ifaceStates.entries.firstOrNull {
            (it.key.startsWith("swlan") || it.key.startsWith("ap") || it.key == "wlan1") && it.value.first.isNotBlank()
        }
        val swlanIp = hotspotEntry?.value?.first?.substringBefore('/') ?: ""
        val ethEntry = ifaceStates.entries.firstOrNull { it.key.startsWith("eth") && it.value.first.isNotBlank() }
        val ethInterface = ethEntry?.key.orEmpty()
        val ethIp = ethEntry?.value?.first?.substringBefore('/') ?: ""
        val usbInterfaces = ifaceStates.filterKeys { it.startsWith("rndis") || it.startsWith("usb") }
        val usbInterface = usbInterfaces.entries.firstOrNull { it.value.first.isNotBlank() }?.key.orEmpty()
        val usbIp = usbInterfaces[usbInterface]?.first?.substringBefore('/') ?: ""

        val connCount = if (isTcpListening && rawPort > 0) {
            val ssCount = RootShell.run("ss -tn 2>/dev/null | grep -E 'ESTAB.*:$rawPort([[:space:]]|$)' | wc -l").stdout.trim().toIntOrNull() ?: 0
            if (ssCount > 0) ssCount else RootShell.run("netstat -tn 2>/dev/null | grep -E ':$rawPort([[:space:]]|$)' | grep -i 'ESTABLISHED' | wc -l").stdout.trim().toIntOrNull() ?: 0
        } else {
            0
        }

        AdbStatus(
            isListening = isTcpListening,
            listenerOnAllInterfaces = listenerOnAllInterfaces,
            port = port,
            usbAdbEnabled = usbAdb,
            wifiAdbReady = listenerOnAllInterfaces && ifaceStates["wlan0"]?.let { it.first.isNotBlank() && it.second } == true,
            hotspotAdbReady = listenerOnAllInterfaces && hotspotEntry?.let { it.value.second } == true,
            ethernetAdbReady = listenerOnAllInterfaces && ethIp.isNotBlank() && ethEntry?.value?.second == true,
            usbTetherAdbReady = listenerOnAllInterfaces && usbIp.isNotBlank() && usbInterfaces[usbInterface]?.second == true,
            shizukuRunning = shizukuAlive,
            wlanIp = wlanIp.ifBlank { "Not connected" },
            hotspotIp = swlanIp.ifBlank { "Not active" },
            hotspotInterface = hotspotEntry?.key.orEmpty(),
            usbIp = usbIp.ifBlank { "Not connected" },
            usbInterface = usbInterface,
            ethIp = ethIp.ifBlank { "Not connected" },
            ethInterface = ethInterface,
            activeConnections = connCount
        )
    }

    internal fun hasWildcardListener(output: String, port: Int): Boolean {
        if (port !in 1..65535) return false
        val escapedPort = Regex.escape(port.toString())
        return Regex("""(?:^|\s)(?:\*|0\.0\.0\.0|\[::\]|::):$escapedPort(?:\s|$)""").containsMatchIn(output)
    }

    private fun getIfaceIp(iface: String): String {
        val out = RootShell.run("ip -4 -o addr show dev $iface 2>/dev/null").stdout
        val regex = Regex("""inet\s+([0-9.]+)/""")
        return regex.find(out)?.groupValues?.getOrNull(1) ?: ""
    }

    suspend fun setWirelessAdb(enable: Boolean, port: Int = 5555): String = withContext(Dispatchers.IO) {
        if (port !in 1024..65535) return@withContext "Invalid ADB TCP port."
        val cmd = if (enable) {
            """
                rm -f /data/adb/galaxy_adb_disabled.flag 2>/dev/null
                setprop service.adb.tcp.port $port
                setprop persist.adb.tcp.port $port
                setprop persist.sys.adb.support 1
                setprop persist.service.adb.enable 1

                cur_usb=${'$'}(getprop persist.sys.usb.config)
                case "${'$'}cur_usb" in
                    *adb*) ;;
                    "") setprop persist.sys.usb.config "mtp,adb" ;;
                    *) setprop persist.sys.usb.config "${'$'}{cur_usb},adb" ;;
                esac

                ${firewallAllowScript(port)}
                if ! ss -tln 2>/dev/null | grep -Eq '(^|[[:space:]])(\*|0\.0\.0\.0|\[::\]|::):$port([[:space:]]|$)' && \
                   ! netstat -tuln 2>/dev/null | grep -Eq '(^|[[:space:]])(0\.0\.0\.0|:::):$port([[:space:]]|$)'; then
                    stop adbd 2>/dev/null
                    sleep 1
                    start adbd 2>/dev/null
                    setprop ctl.restart adbd 2>/dev/null
                    sleep 1
                fi
                echo "✓ Wireless & Ethernet ADB enabled on port $port with Hotspot & USB bypass."
            """.trimIndent()
        } else {
            """
                touch /data/adb/galaxy_adb_disabled.flag 2>/dev/null
                pkill -f "adb_master run" 2>/dev/null || true
                pkill -f "adb_helper.sh" 2>/dev/null || true
                chain=GNM_ADB_$port
                for net_path in /sys/class/net/*; do
                    [ -e "${'$'}net_path" ] || continue
                    ap_if=${'$'}{net_path##*/}
                    case "${'$'}ap_if" in eth*|swlan*|ap*|wlan*|rndis[0-9]*|usb[0-9]*) ;; *) continue ;; esac
                    while iptables -w 2 -D INPUT -i "${'$'}ap_if" -j "${'$'}chain" 2>/dev/null; do :; done
                done
                iptables -w 2 -F "${'$'}chain" 2>/dev/null || true
                iptables -w 2 -X "${'$'}chain" 2>/dev/null || true
                setprop service.adb.tcp.port -1
                setprop persist.adb.tcp.port -1

                for p in 5555 $port; do
                    chain=GNM_ADB_${'$'}p
                    for net_path in /sys/class/net/*; do
                        [ -e "${'$'}net_path" ] || continue
                        ap_if=${'$'}{net_path##*/}
                        case "${'$'}ap_if" in eth*|swlan*|ap*|wlan*|rndis[0-9]*|usb[0-9]*) ;; *) continue ;; esac
                        while iptables -w 2 -D INPUT -i "${'$'}ap_if" -j "${'$'}chain" 2>/dev/null; do :; done
                    done
                    iptables -w 2 -F "${'$'}chain" 2>/dev/null || true
                    iptables -w 2 -X "${'$'}chain" 2>/dev/null || true
                done

                stop adbd 2>/dev/null
                sleep 1
                start adbd 2>/dev/null
                setprop ctl.restart adbd 2>/dev/null
                echo "✓ Wireless ADB disabled. adbd reverted to USB-only mode (Stock Port -1)."
            """.trimIndent()
        }
        RootShell.run(cmd).stdout
    }

    suspend fun startShizuku(): String = withContext(Dispatchers.IO) {
        val cmd = """
            if [ -f /sdcard/Android/data/moe.shizuku.privileged.api/start.sh ]; then
                sh /sdcard/Android/data/moe.shizuku.privileged.api/start.sh 2>&1
            elif [ -f /data/local/tmp/shizuku_starter ]; then
                /data/local/tmp/shizuku_starter 2>&1
            else
                am start-foreground-service -n moe.shizuku.privileged.api/.service.ShizukuService 2>&1
            fi
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun restartAdbDaemon(): String = withContext(Dispatchers.IO) {
        RootShell.run("stop adbd; sleep 1; start adbd; echo 'adbd daemon restarted.'").stdout
    }
}
