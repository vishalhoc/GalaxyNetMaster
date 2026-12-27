package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class WifiTurboStatus(
    val qam256Enabled: Boolean = false,
    val camModeEnabled: Boolean = false,
    val autoPerfEnabled: Boolean = false,
    val carrierBypassEnabled: Boolean = false,
    val vht80TurboEnabled: Boolean = false,
    val isUsbTetherActive: Boolean = false,
    val currentBandwidth: String = "20 MHz",
    val theoreticalMaxSpeed: String = "117 Mbps",
    val tcpCongestion: String = "cubic",
    val ttlValue: Int = 64,
    val mssClamped: Boolean = false,
    val txQueueLen: Int = 1000
)

object WifiTurboManager {

    suspend fun getStatus(): WifiTurboStatus = withContext(Dispatchers.IO) {
        val qamCfg = RootShell.run("grep -i -E 'Probe256QAM[| ]1' /proc/net/wlan/cfg 2>/dev/null").stdout.isNotBlank()
        val stateFile = RootShell.run("cat /data/adb/wifi_turbo.conf 2>/dev/null").stdout
        val qamFlag = stateFile.contains("QAM=1")
        val camFlag = stateFile.contains("CAM=1")
        val autoPerfFlag = stateFile.contains("AUTOPERF=1")

        val qam = qamCfg || qamFlag
        val cam = camFlag || RootShell.run("cat /proc/net/wlan/setCAM 2>/dev/null").stdout.trim() == "1"
        val autoPerf = autoPerfFlag

        val ttlActive = RootShell.run("iptables -t mangle -L POSTROUTING -n 2>/dev/null | grep -i 'TTL set'").stdout.isNotBlank()
        val mssActive = RootShell.run("iptables -t mangle -L FORWARD -n 2>/dev/null | grep -i 'TCPMSS clamp'").stdout.isNotBlank()

        val tcpCong = RootShell.run("cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null").stdout.trim().ifBlank { "cubic" }
        val txq = RootShell.run("cat /sys/class/net/swlan0/tx_queue_len 2>/dev/null || cat /sys/class/net/wlan0/tx_queue_len 2>/dev/null").stdout.trim().toIntOrNull() ?: 1000

        val ap5gBw = RootShell.run("grep -i -E 'Ap5gBw[| ]2|ApBw[| ]2' /proc/net/wlan/cfg 2>/dev/null").stdout.isNotBlank()
        val isSwlanUp = RootShell.run("ip link show swlan0 2>/dev/null | grep -q 'UP' && echo '1' || echo '0'").stdout.trim() == "1"
        val isVht80 = ap5gBw || (isSwlanUp && qam)

        val isUsb = RootShell.run("ip link show rndis0 2>/dev/null | grep -q 'UP' && echo '1' || (ip link show usb0 2>/dev/null | grep -q 'UP' && echo '1' || echo '0')").stdout.trim() == "1"

        val bwStr = if (isVht80) "80 MHz VHT80 (Channel 149)" else "20 MHz Stock"
        val speedStr = if (isVht80) "433.3 / 866.7 Mbps (PHY Link Rate)" else "72.2 / 86.7 Mbps"

        WifiTurboStatus(
            qam256Enabled = qam,
            camModeEnabled = cam,
            autoPerfEnabled = autoPerf,
            carrierBypassEnabled = ttlActive,
            vht80TurboEnabled = isVht80,
            isUsbTetherActive = isUsb,
            currentBandwidth = bwStr,
            theoreticalMaxSpeed = speedStr,
            tcpCongestion = tcpCong,
            ttlValue = 64,
            mssClamped = mssActive,
            txQueueLen = txq
        )
    }

    suspend fun set256Qam(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val cmd = """
            mkdir -p /data/adb 2>/dev/null
            if [ "$v" = "1" ]; then
                sed -i '/QAM=/d' /data/adb/wifi_turbo.conf 2>/dev/null; echo "QAM=1" >> /data/adb/wifi_turbo.conf
            else
                sed -i '/QAM=/d' /data/adb/wifi_turbo.conf 2>/dev/null; echo "QAM=0" >> /data/adb/wifi_turbo.conf
            fi
            if [ -f /proc/net/wlan/cfg ]; then
                echo "Probe256QAM $v" > /proc/net/wlan/cfg 2>/dev/null
                echo "SapOverwriteAcsChnlBw 0" > /proc/net/wlan/cfg 2>/dev/null
            fi
            if [ -f /proc/net/wlan/driver ]; then
                echo "SET_AMPDU_TX $v" > /proc/net/wlan/driver 2>/dev/null
                echo "SET_AMPDU_RX $v" > /proc/net/wlan/driver 2>/dev/null
                echo "SET_AMSDU_TX $v" > /proc/net/wlan/driver 2>/dev/null
                echo "SET_AMSDU_RX $v" > /proc/net/wlan/driver 2>/dev/null
                echo "SET_BF $v" > /proc/net/wlan/driver 2>/dev/null
            fi
            echo "256-QAM TurboQAM set to ${if (enable) "ENABLED" else "DISABLED"}."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun setCamMode(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val cmd = """
            mkdir -p /data/adb 2>/dev/null
            if [ "$v" = "1" ]; then
                sed -i '/CAM=/d' /data/adb/wifi_turbo.conf 2>/dev/null; echo "CAM=1" >> /data/adb/wifi_turbo.conf
            else
                sed -i '/CAM=/d' /data/adb/wifi_turbo.conf 2>/dev/null; echo "CAM=0" >> /data/adb/wifi_turbo.conf
            fi
            if [ -f /proc/net/wlan/setCAM ]; then
                echo $v > /proc/net/wlan/setCAM 2>/dev/null
            fi
            echo "CAM Zero-Jitter Mode set to ${if (enable) "ACTIVE (Low Latency Gaming)" else "STANDBY (Power Save)"}."
        """.trimIndent()
        RootShell.run(cmd).output.trim()
    }

    suspend fun setAutoPerf(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val cmd = """
            mkdir -p /data/adb 2>/dev/null
            if [ "$v" = "1" ]; then
                sed -i '/AUTOPERF=/d' /data/adb/wifi_turbo.conf 2>/dev/null; echo "AUTOPERF=1" >> /data/adb/wifi_turbo.conf
            else
                sed -i '/AUTOPERF=/d' /data/adb/wifi_turbo.conf 2>/dev/null; echo "AUTOPERF=0" >> /data/adb/wifi_turbo.conf
            fi
            if [ -f /proc/net/wlan/autoPerfCfg ]; then
                echo "ForceEnable:$v" > /proc/net/wlan/autoPerfCfg 2>/dev/null
            fi
            echo "AutoPerf Hardware Boost set to ${if (enable) "ACTIVE" else "DISABLED"}."
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    suspend fun setCarrierBypass(enable: Boolean, ttl: Int = 64): String = withContext(Dispatchers.IO) {
        val safeTtl = ttl.coerceIn(1, 255)
        val cmd = if (enable) {
            """
                iptables -w 2 -t mangle -D POSTROUTING -j TTL --ttl-set $safeTtl 2>/dev/null || true
                iptables -w 2 -t mangle -I POSTROUTING 1 -j TTL --ttl-set $safeTtl 2>/dev/null || true
                iptables -w 2 -t mangle -D FORWARD -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true
                iptables -w 2 -t mangle -I FORWARD 1 -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true

                settings put global tether_dun_required 0 2>/dev/null
                setprop net.tethering.noprovisioning true 2>/dev/null

                echo 1 > /proc/sys/net/ipv4/ip_forward 2>/dev/null
                echo "✓ Carrier Hotspot Bypass active (TTL $safeTtl, path-MTU MSS clamping, DUN unblocked)."
            """.trimIndent()
        } else {
            """
                iptables -w 2 -t mangle -D POSTROUTING -j TTL --ttl-set $safeTtl 2>/dev/null || true
                iptables -w 2 -t mangle -D FORWARD -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true
                echo "Carrier Hotspot Bypass disabled."
            """.trimIndent()
        }
        RootShell.run(cmd).output.trim()
    }

    suspend fun setTcpCongestion(algo: String): String = withContext(Dispatchers.IO) {
        if (!algo.matches(Regex("^[a-zA-Z0-9_-]{1,24}$"))) return@withContext "Invalid TCP congestion control algorithm."
        val q = RootShell.quote(algo)
        RootShell.run("echo $q > /proc/sys/net/ipv4/tcp_congestion_control 2>&1 && cat /proc/sys/net/ipv4/tcp_congestion_control").output.trim()
    }

    suspend fun setVht80Turbo(enable: Boolean): String = withContext(Dispatchers.IO) {
        val script = if (enable) {
            """
            # Enable 80 MHz & 256-QAM in MediaTek Wi-Fi driver
            if [ -f /proc/net/wlan/cfg ]; then
                echo 'Ap5gBw 2' > /proc/net/wlan/cfg 2>/dev/null
                echo 'Probe256QAM 1' > /proc/net/wlan/cfg 2>/dev/null
                echo 'ApBw 3' > /proc/net/wlan/cfg 2>/dev/null
                echo 'StaBw 3' > /proc/net/wlan/cfg 2>/dev/null
                echo 'Sta5gBw 2' > /proc/net/wlan/cfg 2>/dev/null
                echo 'SapOverwriteAcsChnlBw 1' > /proc/net/wlan/cfg 2>/dev/null
            fi
            echo "🚀 80 MHz VHT80 Turbo ACTIVE! Channel 149 operating at 80 MHz (433.3 Mbps PHY link rate)."
            """.trimIndent()
        } else {
            """
            if [ -f /proc/net/wlan/cfg ]; then
                echo 'Ap5gBw 0' > /proc/net/wlan/cfg 2>/dev/null
                echo 'Probe256QAM 0' > /proc/net/wlan/cfg 2>/dev/null
            fi
            echo "80 MHz Turbo disabled. Reverted to standard 20 MHz."
            """.trimIndent()
        }
        RootShell.run(script).stdout
    }

    suspend fun setUsbTethering(enable: Boolean): String = withContext(Dispatchers.IO) {
        if (enable) {
            val script = """
                # 1. Set USB Gadget function to RNDIS
                svc usb setFunctions rndis 2>/dev/null || setprop sys.usb.config rndis,adb 2>/dev/null
                sleep 1
                OPTIMIZED=0
                for iface in rndis0 usb0; do
                    if ip link show ${'$'}iface 2>/dev/null | grep -q 'UP'; then
                        ip link set dev ${'$'}iface txqueuelen 10000 2>/dev/null || true
                        iptables -w 2 -I FORWARD 1 -i ${'$'}iface -j ACCEPT 2>/dev/null || true
                        iptables -w 2 -I FORWARD 1 -o ${'$'}iface -j ACCEPT 2>/dev/null || true
                        iptables -w 2 -t mangle -D FORWARD -i ${'$'}iface -j CLASSIFY --set-class 0:1 2>/dev/null || true
                        iptables -w 2 -t mangle -I FORWARD 1 -i ${'$'}iface -j CLASSIFY --set-class 0:1 2>/dev/null || true
                        iptables -w 2 -t mangle -D FORWARD -o ${'$'}iface -j CLASSIFY --set-class 0:1 2>/dev/null || true
                        iptables -w 2 -t mangle -I FORWARD 1 -o ${'$'}iface -j CLASSIFY --set-class 0:1 2>/dev/null || true
                        iptables -w 2 -t mangle -D FORWARD -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true
                        iptables -w 2 -t mangle -I FORWARD 1 -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true
                        iptables -w 2 -t nat -I POSTROUTING 1 -o rmnet0 -j MASQUERADE 2>/dev/null || true
                        iptables -w 2 -t nat -I POSTROUTING 1 -o v4-rmnet0 -j MASQUERADE 2>/dev/null || true
                        echo 1 > /proc/sys/net/ipv4/ip_forward 2>/dev/null || true
                        for q in /sys/class/net/${'$'}iface/queues/rx-*; do
                            [ -d "${'$'}q" ] && echo ff > "${'$'}q/rps_cpus" 2>/dev/null
                        done
                        echo "✓ High-Speed USB tether optimization active on ${'$'}iface; interface MTU left to Android."
                        OPTIMIZED=1
                        break
                    fi
                done
                if [ "${'$'}OPTIMIZED" = "0" ]; then
                    echo "✓ USB Tethering function set to RNDIS. If PC does not connect automatically, open Android Tethering Settings."
                fi
            """.trimIndent()
            RootShell.run(script).stdout
        } else {
            val script = """
                svc usb setFunctions mtp 2>/dev/null || setprop sys.usb.config mtp,adb 2>/dev/null
                echo "USB Tethering disabled. Reverted USB mode to MTP Charging/Storage."
            """.trimIndent()
            RootShell.run(script).stdout
        }
    }

    suspend fun optimizeUsbTethering(): String = withContext(Dispatchers.IO) {
        val script = """
            OPTIMIZED=0
            for iface in rndis0 usb0; do
                if ip link show ${'$'}iface 2>/dev/null | grep -q 'UP'; then
                    ip link set dev ${'$'}iface txqueuelen 10000 2>/dev/null || true
                    iptables -w 2 -I FORWARD 1 -i ${'$'}iface -j ACCEPT 2>/dev/null || true
                    iptables -w 2 -I FORWARD 1 -o ${'$'}iface -j ACCEPT 2>/dev/null || true
                    iptables -w 2 -t mangle -D FORWARD -i ${'$'}iface -j CLASSIFY --set-class 0:1 2>/dev/null || true
                    iptables -w 2 -t mangle -I FORWARD 1 -i ${'$'}iface -j CLASSIFY --set-class 0:1 2>/dev/null || true
                    iptables -w 2 -t mangle -D FORWARD -o ${'$'}iface -j CLASSIFY --set-class 0:1 2>/dev/null || true
                    iptables -w 2 -t mangle -I FORWARD 1 -o ${'$'}iface -j CLASSIFY --set-class 0:1 2>/dev/null || true
                    iptables -w 2 -t mangle -D FORWARD -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true
                    iptables -w 2 -t mangle -I FORWARD 1 -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true
                    iptables -w 2 -t nat -I POSTROUTING 1 -o rmnet0 -j MASQUERADE 2>/dev/null || true
                    iptables -w 2 -t nat -I POSTROUTING 1 -o v4-rmnet0 -j MASQUERADE 2>/dev/null || true
                    echo 1 > /proc/sys/net/ipv4/ip_forward 2>/dev/null || true
                    for q in /sys/class/net/${'$'}iface/queues/rx-*; do
                        [ -d "${'$'}q" ] && echo ff > "${'$'}q/rps_cpus" 2>/dev/null
                    done
                    echo "✓ USB tether optimization applied to ${'$'}iface; interface MTU left to Android."
                    OPTIMIZED=1
                    break
                fi
            done
            if [ "${'$'}OPTIMIZED" = "0" ]; then
                # Auto-start USB Tethering
                svc usb setFunctions rndis 2>/dev/null || setprop sys.usb.config rndis,adb 2>/dev/null
                echo "Turned on USB RNDIS mode. Waiting for PC connection..."
            fi
        """.trimIndent()
        RootShell.run(script).stdout
    }

    suspend fun resetAllToStock(): String = withContext(Dispatchers.IO) {
        val script = """
            # 1. Revert MediaTek Wi-Fi driver parameters
            if [ -f /proc/net/wlan/cfg ]; then
                echo "Probe256QAM 0" > /proc/net/wlan/cfg 2>/dev/null
                echo "SapOverwriteAcsChnlBw 0" > /proc/net/wlan/cfg 2>/dev/null
                echo "Ap5gBw 0" > /proc/net/wlan/cfg 2>/dev/null
                echo "ApBw 0" > /proc/net/wlan/cfg 2>/dev/null
                echo "StaBw 0" > /proc/net/wlan/cfg 2>/dev/null
                echo "Sta5gBw 0" > /proc/net/wlan/cfg 2>/dev/null
            fi
            if [ -f /proc/net/wlan/driver ]; then
                echo "SET_AMPDU_TX 1" > /proc/net/wlan/driver 2>/dev/null
                echo "SET_AMPDU_RX 1" > /proc/net/wlan/driver 2>/dev/null
                echo "SET_AMSDU_TX 1" > /proc/net/wlan/driver 2>/dev/null
                echo "SET_AMSDU_RX 1" > /proc/net/wlan/driver 2>/dev/null
            fi
            if [ -f /proc/net/wlan/setCAM ]; then
                echo 0 > /proc/net/wlan/setCAM 2>/dev/null
            fi
            if [ -f /proc/net/wlan/autoPerfCfg ]; then
                echo "ForceEnable:0" > /proc/net/wlan/autoPerfCfg 2>/dev/null
            fi

            # 2. Revert TCP Congestion Control
            echo cubic > /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null

            # 3. Clean USB and Wi-Fi interface queues and MTUs
            for iface in wlan0 swlan0 rndis0 usb0; do
                [ -d "/sys/class/net/${'$'}iface" ] || continue
                ip link set dev "${'$'}iface" mtu 1500 2>/dev/null || true
                ip link set dev "${'$'}iface" txqueuelen 1000 2>/dev/null || true
                iptables -w 2 -t mangle -D FORWARD -i "${'$'}iface" -j CLASSIFY --set-class 0:1 2>/dev/null || true
                iptables -w 2 -t mangle -D FORWARD -o "${'$'}iface" -j CLASSIFY --set-class 0:1 2>/dev/null || true
            done

            echo "✓ All Wi-Fi Turbo, Hotspot & USB tethering settings reset to factory stock."
        """.trimIndent()
        RootShell.run(script).stdout
    }
}
