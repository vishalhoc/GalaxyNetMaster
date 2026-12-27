package com.galaxynetmaster

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class WifiInfo(
    val ssid: String = "", val bssid: String = "", val rssi: Int = 0,
    val frequency: Int = 0, val linkSpeed: Int = 0, val band: String = "",
    val ip: String = "", val connected: Boolean = false
)

data class HotspotClient(
    val ip: String,
    val mac: String,
    val hostname: String = "",
    val iface: String = "swlan0",
    val isBlocked: Boolean = false,
    val isVipGaming: Boolean = false,
    val vendor: String = "",
    val ipv6Addresses: List<String> = emptyList()
)

data class HotspotConfig(
    val ssid: String = "Vishal's M32",
    val passphrase: String = "",
    val band: String = "5GHz", // "5GHz", "2.4GHz", "any"
    val security: String = "wpa2", // "wpa2", "wpa3", "wpa3_transition", "open"
    val channel: Int = 149,
    val isAxEnabled: Boolean = true,
    val hiddenSsid: Boolean = false
)

object WifiMgr {
    private const val PREFS_NAME = "galaxy_suite_prefs"
    private const val PREF_AUTO_HOTSPOT = "pref_auto_hotspot"

    fun isAutoHotspotEnabled(context: Context): Boolean {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        return prefs.getBoolean(PREF_AUTO_HOTSPOT, false)
    }

    fun setAutoHotspotEnabled(context: Context, enabled: Boolean) {
        val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        prefs.edit().putBoolean(PREF_AUTO_HOTSPOT, enabled).apply()
        RootShell.run(if (enabled) "touch /data/adb/galaxy_auto_hotspot.flag" else "rm -f /data/adb/galaxy_auto_hotspot.flag")
    }

    suspend fun isWifiEnabled() = withContext(Dispatchers.IO) {
        RootShell.run("settings get global wifi_on").stdout.trim() == "1"
    }

    suspend fun setWifi(enable: Boolean) = withContext(Dispatchers.IO) {
        RootShell.run("svc wifi ${if (enable) "enable" else "disable"}").success
    }

    suspend fun readSavedHotspotConfig(): HotspotConfig = withContext(Dispatchers.IO) {
        val softApXml = "/data/misc/apexdata/com.android.wifi/WifiConfigStoreSoftAp.xml"
        val xmlContent = RootShell.run("cat $softApXml 2>/dev/null").stdout

        val ssid = Regex("""WifiSsid.*?>\s*(?:&quot;)?(.*?)(?:&quot;)?\s*<""").find(xmlContent)?.groupValues?.getOrNull(1)?.ifBlank { null }
            ?: RootShell.run("settings get global wifi_ap_ssid 2>/dev/null").stdout.trim().ifBlank { "Vishal's M32" }

        val pass = Regex("""Passphrase.*?>\s*(.*?)\s*<""").find(xmlContent)?.groupValues?.getOrNull(1)?.ifBlank { null }
            ?: RootShell.run("settings get global wifi_ap_passwd 2>/dev/null").stdout.trim()

        val secTypeVal = Regex("""SecurityType.*?>\s*(\d+)\s*<""").find(xmlContent)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 1
        val security = when (secTypeVal) {
            0 -> "open"
            2 -> "wpa3"
            3 -> "wpa3_transition"
            else -> "wpa2"
        }

        val bandVal = Regex("""<int name="Band" value="(\d+)" />""").find(xmlContent)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 2
        val band = when (bandVal) {
            1 -> "2.4GHz"
            2 -> "5GHz"
            else -> "5GHz"
        }

        val channel = Regex("""<int name="Channel" value="(\d+)" />""").find(xmlContent)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 149
        val isAx = !xmlContent.contains("""<boolean name="80211axEnabled" value="false" />""")
        val isHidden = xmlContent.contains("""<boolean name="HiddenSSID" value="true" />""")

        HotspotConfig(
            ssid = ssid,
            passphrase = pass,
            band = band,
            security = security,
            channel = channel,
            isAxEnabled = isAx,
            hiddenSsid = isHidden
        )
    }

    suspend fun getWifiInfo() = withContext(Dispatchers.IO) {
        val out = RootShell.run("dumpsys wifi 2>/dev/null | grep -E 'SSID:|BSSID:|rssi:|freq:|linkSpeed:' | head -10").stdout
        var ssid = ""; var bssid = ""; var rssi = 0; var freq = 0; var speed = 0
        for (line in out.lines()) {
            when {
                line.contains("SSID:") && !line.contains("BSSID:") ->
                    ssid = line.substringAfter("SSID:").trim().trim('"').trim()
                line.contains("BSSID:") ->
                    bssid = Regex("[0-9a-f:]{17}", RegexOption.IGNORE_CASE).find(line)?.value ?: ""
                line.contains("rssi:") ->
                    rssi = line.substringAfter("rssi:").trim().split(" ").firstOrNull()?.toIntOrNull() ?: 0
                line.contains("freq:") ->
                    freq = line.substringAfter("freq:").trim().split(" ").firstOrNull()?.toIntOrNull() ?: 0
                line.contains("linkSpeed:") ->
                    speed = line.substringAfter("linkSpeed:").trim().split(" ").firstOrNull()?.toIntOrNull() ?: 0
            }
        }
        val ipOut = RootShell.run("ip addr show wlan0 2>/dev/null | grep 'inet ' | head -1").stdout
        val ip = Regex("inet ([\\d.]+)/").find(ipOut)?.groupValues?.getOrNull(1) ?: ""
        WifiInfo(ssid, bssid, rssi, freq, speed,
            band = if (freq > 4000) "5GHz" else if (freq > 0) "2.4GHz" else "",
            ip = ip,
            connected = ssid.isNotBlank() && ssid != "<unknown ssid>")
    }

    suspend fun scanNetworks() = withContext(Dispatchers.IO) {
        RootShell.run("cmd wifi start-scan")
        kotlinx.coroutines.delay(3000)
        RootShell.run("cmd wifi list-scan-results 2>/dev/null").stdout
    }

    suspend fun isHotspotEnabled(): Boolean = withContext(Dispatchers.IO) {
        val check = RootShell.run("""
            if ip link show swlan0 2>/dev/null | grep -q 'UP'; then
                echo '1'
            elif dumpsys wifi 2>/dev/null | grep -qE 'mSoftApState=13|curState=StartedState'; then
                echo '1'
            elif dumpsys sem_wifi 2>/dev/null | grep -q 'mWifiApState:13'; then
                echo '1'
            else
                echo '0'
            fi
        """.trimIndent()).stdout.trim()
        check == "1"
    }

    suspend fun setHotspot(enable: Boolean, customConfig: HotspotConfig? = null): Boolean = withContext(Dispatchers.IO) {
        if (enable) {
            val cfg = customConfig ?: readSavedHotspotConfig()
            if (cfg.ssid.isBlank() || cfg.ssid.toByteArray(Charsets.UTF_8).size > 32) return@withContext false
            if (cfg.security !in setOf("open", "wpa2", "wpa3", "wpa3_transition")) return@withContext false
            if (cfg.security != "open" && cfg.passphrase.length !in 8..63 &&
                !(cfg.passphrase.length == 64 && cfg.passphrase.matches(Regex("[0-9a-fA-F]{64}")))) {
                return@withContext false
            }

            // 1. Prevent Samsung wifi-sharing auto-shutdown when Wi-Fi client is off
            RootShell.run("settings put secure wifi_ap_wifi_sharing 0 2>/dev/null")

            // 2. Set persist band & channel properties
            val is5G = cfg.band == "5GHz"
            val bandProp = if (is5G) 2 else 1
            val chProp = if (is5G) cfg.channel else 6
            RootShell.run("""
                settings put global wifi_hotspot_ap_band ${if (is5G) 2 else 1} 2>/dev/null || true
                settings put global wifi_ap_band ${if (is5G) 1 else 0} 2>/dev/null || true
                setprop persist.vendor.wifi.softap.band $bandProp 2>/dev/null || true
                setprop persist.vendor.wifi.softap.channel $chProp 2>/dev/null || true
            """.trimIndent())

            // 3. Pre-configure MediaTek kernel driver for 80 MHz VHT80, 2x2 MIMO, Uncapped RF Power, CAM mode, 256-QAM TurboQAM
            val driverScript = """
                if [ -f /proc/net/wlan/cfg ]; then
                    echo 'SapOverwriteAcsChnlBw 0' > /proc/net/wlan/cfg 2>/dev/null || true
                    echo 'Ap5gBw 2' > /proc/net/wlan/cfg 2>/dev/null || true
                    echo 'Ap2gBw 1' > /proc/net/wlan/cfg 2>/dev/null || true
                    echo 'ApBw 3' > /proc/net/wlan/cfg 2>/dev/null || true
                    echo 'Probe256QAM 1' > /proc/net/wlan/cfg 2>/dev/null || true
                    echo 'Nss 2' > /proc/net/wlan/cfg 2>/dev/null || true
                    echo 'Ap5gNss 2' > /proc/net/wlan/cfg 2>/dev/null || true
                    echo 'Ap2gNss 2' > /proc/net/wlan/cfg 2>/dev/null || true
                fi
                echo ForceEnable:1 > /proc/net/wlan/autoPerfCfg 2>/dev/null || true
                echo 1 > /proc/net/wlan/setCAM 2>/dev/null || true
                mkdir -p /data/adb 2>/dev/null
                touch /data/adb/wifi_turbo_active 2>/dev/null || true
                if [ -f /proc/net/wlan/driver ]; then
                    echo 'SET_AMPDU_TX 1' > /proc/net/wlan/driver 2>/dev/null || true
                    echo 'SET_AMPDU_RX 1' > /proc/net/wlan/driver 2>/dev/null || true
                    echo 'SET_AMSDU_TX 1' > /proc/net/wlan/driver 2>/dev/null || true
                    echo 'SET_AMSDU_RX 1' > /proc/net/wlan/driver 2>/dev/null || true
                    echo 'SET_BF 1' > /proc/net/wlan/driver 2>/dev/null || true
                fi
                # Disable Samsung Wi-Fi power saving and co-existence throttle
                settings put global wifi_ap_smart_power_save 0 2>/dev/null || true
                settings put secure wifi_ap_smart_power_save 0 2>/dev/null || true
                settings put global wifi_carrier_coex_enabled 0 2>/dev/null || true
                settings put global sem_wifi_power_saving_mode 0 2>/dev/null || true
                settings put global wifi_power_save 0 2>/dev/null || true
            """.trimIndent()
            RootShell.run(driverScript)

            // 4. Hex-encode SSID for Android 13 cmd wifi start-softap (-x ALWAYS indicates hex-encoded SSID)
            val hexSsid = cfg.ssid.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }
            val bandFlag = if (is5G) "-b 5" else if (cfg.band == "2.4GHz") "-b 2" else "-b any"
            val sec = cfg.security
            val pass = if (sec == "open") "" else cfg.passphrase

            // Stop existing instance first to cleanly apply new params
            RootShell.run("cmd wifi stop-softap 2>/dev/null")
            kotlinx.coroutines.delay(400)

            // Start SoftAP — -x tells Android's WifiShellCommand that SSID is hex-encoded
            val startCmd = "cmd wifi start-softap $hexSsid $sec ${RootShell.quote(pass)} $bandFlag -x 2>/dev/null"
            RootShell.run(startCmd)
            kotlinx.coroutines.delay(1000)

        } else {
            RootShell.run("cmd wifi stop-softap 2>/dev/null")
            kotlinx.coroutines.delay(500)
        }
        isHotspotEnabled()
    }

    suspend fun setHotspotSsid(ssid: String) = withContext(Dispatchers.IO) {
        if (ssid.isBlank() || ssid.toByteArray(Charsets.UTF_8).size > 32 || ssid.any { it.isISOControl() }) {
            return@withContext false
        }
        RootShell.run("settings put global wifi_ap_ssid ${RootShell.quote(ssid)}").success
    }

    suspend fun setHotspotPassword(pass: String) = withContext(Dispatchers.IO) {
        if (pass.length !in 8..63 && !(pass.length == 64 && pass.matches(Regex("[0-9a-fA-F]{64}")))) {
            return@withContext false
        }
        RootShell.run("settings put global wifi_ap_passwd ${RootShell.quote(pass)}").success
    }

    suspend fun setHotspotBand(band: Int) = withContext(Dispatchers.IO) {
        val is5G = (band == 2)
        val script = """
            settings put global wifi_hotspot_ap_band ${if (is5G) 2 else 1} 2>/dev/null || true
            settings put global wifi_ap_band ${if (is5G) 1 else 0} 2>/dev/null || true
            setprop persist.vendor.wifi.softap.band ${if (is5G) 2 else 1} 2>/dev/null || true
            setprop persist.vendor.wifi.softap.channel ${if (is5G) 149 else 6} 2>/dev/null || true
            
            # Sync to WifiConfigStoreSoftAp.xml if present
            XML=/data/misc/apexdata/com.android.wifi/WifiConfigStoreSoftAp.xml
            if [ -f "${'$'}XML" ]; then
                sed -i 's/<int name="Band" value="[0-9]*" \/>/<int name="Band" value="${if (is5G) 2 else 1}" \/>/g' "${'$'}XML" 2>/dev/null || true
                sed -i 's/<int name="Channel" value="[0-9]*" \/>/<int name="Channel" value="${if (is5G) 149 else 6}" \/>/g' "${'$'}XML" 2>/dev/null || true
            fi
        """.trimIndent()
        RootShell.run(script).success
    }

    suspend fun switchHotspotBandAndRestart(band: Int): String = withContext(Dispatchers.IO) {
        val is5G = (band == 2)
        val bandName = if (is5G) "5 GHz (VHT80 433–866 Mbps)" else "2.4 GHz (HT40 300 Mbps)"

        // 1. Update settings & persistent props
        setHotspotBand(band)

        // 2. Stop softap
        RootShell.run("cmd wifi stop-softap 2>/dev/null")
        kotlinx.coroutines.delay(500)

        // 3. Configure hardware anti-throttling
        val cfgScript = """
            if [ -f /proc/net/wlan/cfg ]; then
                echo 'SapOverwriteAcsChnlBw 0' > /proc/net/wlan/cfg 2>/dev/null || true
                echo 'Ap5gBw 2' > /proc/net/wlan/cfg 2>/dev/null || true
                echo 'Ap2gBw 1' > /proc/net/wlan/cfg 2>/dev/null || true
                echo 'ApBw 3' > /proc/net/wlan/cfg 2>/dev/null || true
                echo 'Probe256QAM 1' > /proc/net/wlan/cfg 2>/dev/null || true
                echo 'Nss 2' > /proc/net/wlan/cfg 2>/dev/null || true
                echo 'Ap5gNss 2' > /proc/net/wlan/cfg 2>/dev/null || true
                echo 'Ap2gNss 2' > /proc/net/wlan/cfg 2>/dev/null || true
            fi
            echo ForceEnable:1 > /proc/net/wlan/autoPerfCfg 2>/dev/null || true
            echo 1 > /proc/net/wlan/setCAM 2>/dev/null || true
            mkdir -p /data/adb 2>/dev/null
            touch /data/adb/wifi_turbo_active 2>/dev/null || true
        """.trimIndent()
        RootShell.run(cfgScript)

        // 4. Start softap with proper band
        val currentCfg = readSavedHotspotConfig()
        val hexSsid = currentCfg.ssid.toByteArray(Charsets.UTF_8).joinToString("") { "%02x".format(it) }
        val sec = currentCfg.security
        val pass = if (sec == "open") "" else currentCfg.passphrase
        val bandFlag = if (is5G) "-b 5" else "-b 2"
        val startCmd = "cmd wifi start-softap $hexSsid $sec ${RootShell.quote(pass)} $bandFlag -x 2>/dev/null"
        RootShell.run(startCmd)
        kotlinx.coroutines.delay(1000)

        "✓ Switched Hotspot band to $bandName and restarted SoftAP at uncapped hardware speed!"
    }

    suspend fun getHotspotClients(): List<HotspotClient> = withContext(Dispatchers.IO) {
        val script = """
            # 1. Fetch ip neigh
            ip neigh show 2>/dev/null | grep -E 'swlan0|ap0|rndis0|usb0|eth0'
            echo '---TETHER---'
            dumpsys tethering 2>/dev/null | sed -n '/Client Information:/,/IPv4 Upstream Indices:/p'
            echo '---NAMES---'
            dumpsys sem_wifi 2>/dev/null | grep -E 'MAC:[0-9a-fA-F:]+,.*?mHostname:[^,]+' | tail -40
            dumpsys sem_wifi 2>/dev/null | grep -E 'MAC:[0-9a-fA-F:]+,.*?device:[^,]+' | tail -40
            dumpsys sem_wifi 2>/dev/null | grep -E 'dnsmasq dhcpack mac:' | tail -40
            echo '---BLOCKED---'
            iptables -w 2 -L FORWARD -n 2>/dev/null | grep -i 'DROP' | grep -iE '([0-9a-f]{2}:){5}[0-9a-f]{2}'
            echo '---VIP---'
            iptables -w 2 -t mangle -L FORWARD -n 2>/dev/null | grep 'DSCP set'
        """.trimIndent()

        val raw = RootShell.run(script).stdout
        val sections = raw.split(Regex("---[A-Z_]+---"))
        val neighLines = sections.getOrNull(0)?.lines() ?: emptyList()
        val tetherLines = sections.getOrNull(1).orEmpty()
        val nameLines = sections.getOrNull(2)?.lines() ?: emptyList()
        val blockLines = sections.getOrNull(3)?.lines() ?: emptyList()
        val vipLines = sections.getOrNull(4)?.lines() ?: emptyList()

        // 1. Parse name mappings from Samsung sem_wifi
        // Formats:
        // "MAC:14:d6:47,IP:10.235.202.147,mHostname:hocpc"
        // "MAC:14:d6:47,IP:10.235.202.147,device:hocpc"
        // "dnsmasq dhcpack mac:14:d6:47 ip:10.235.202.147 name:hocpc"
        val ipToName = mutableMapOf<String, String>()
        val shortMacToName = mutableMapOf<String, String>()

        for (line in nameLines) {
            val trimmed = line.trim()
            // IP extraction
            val ipMatch = Regex("""\b(?:IP:|ip:)([0-9.]+)\b""").find(trimmed)
            val ip = ipMatch?.groupValues?.getOrNull(1)

            // Name extraction
            val nameMatch = Regex("""(?:mHostname:|device:|name:)([^\s,\]]+)""").find(trimmed)
            val name = nameMatch?.groupValues?.getOrNull(1)?.trim()

            // Short MAC extraction (e.g. 14:d6:47 or full MAC)
            val macMatch = Regex("""(?:MAC:|mac:)([0-9a-fA-F:]{8,17})""").find(trimmed)
            val mac = macMatch?.groupValues?.getOrNull(1)?.lowercase()

            if (!name.isNullOrBlank() && name != "*") {
                if (!ip.isNullOrBlank()) {
                    ipToName[ip] = name
                }
                if (!mac.isNullOrBlank()) {
                    shortMacToName[mac] = name
                }
            }
        }

        val macRegex = Regex("""([0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}""")

        // 2. Parse Blocked MACs
        val blockedMacs = mutableSetOf<String>()
        for (line in blockLines) {
            macRegex.find(line)?.value?.lowercase()?.let { blockedMacs.add(it) }
        }

        // 3. Parse VIP Gaming IPs & MACs
        val vipIps = mutableSetOf<String>()
        val ipRegex = Regex("""\b\d{1,3}\.\d{1,3}\.\d{1,3}\.\d{1,3}\b""")
        for (line in vipLines) {
            ipRegex.findAll(line).forEach { match ->
                if (match.value != "0.0.0.0") vipIps.add(match.value)
            }
            macRegex.findAll(line).forEach { match ->
                vipIps.add(match.value.lowercase())
            }
        }

        // 4. Parse neighbors and GROUP BY PHYSICAL DEVICE (MAC Address)
        // A single physical device (Windows PC) gets 1 IPv4 and multiple IPv6 addresses (RFC 4941 Privacy Extensions).
        data class RawEntry(val ip: String, val mac: String, val iface: String)
        val rawEntries = mutableListOf<RawEntry>()
        val tetherBlockRegex = Regex(
            """name=([A-Za-z0-9_.-]+)\s+state=TetheredState=\{(.*?)(?=\},\s*name=|\}\})""",
            setOf(RegexOption.DOT_MATCHES_ALL)
        )
        val tetherClientRegex = Regex(
            """client:\s*/?(\d{1,3}(?:\.\d{1,3}){3})\s+\(([0-9a-fA-F]{2}(?::[0-9a-fA-F]{2}){5})\)"""
        )

        for (block in tetherBlockRegex.findAll(tetherLines)) {
            val iface = block.groupValues[1]
            for (client in tetherClientRegex.findAll(block.groupValues[2])) {
                rawEntries.add(
                    RawEntry(
                        ip = client.groupValues[1],
                        mac = client.groupValues[2].lowercase(),
                        iface = iface
                    )
                )
            }
        }

        for (line in neighLines) {
            val trimmed = line.trim()
            if (trimmed.isBlank() || trimmed.contains("FAILED", ignoreCase = true)) continue
            val parts = trimmed.split(Regex("""\s+"""))
            if (parts.size >= 4) {
                val ip = parts[0]
                val devIndex = parts.indexOf("dev")
                val iface = if (devIndex != -1 && devIndex + 1 < parts.size) parts[devIndex + 1] else "swlan0"
                val llIndex = parts.indexOf("lladdr")
                val mac = if (llIndex != -1 && llIndex + 1 < parts.size) parts[llIndex + 1].lowercase() else parts.find { macRegex.matches(it) }?.lowercase() ?: ""

                if (mac.isNotBlank() && macRegex.matches(mac)) {
                    rawEntries.add(RawEntry(ip, mac, iface))
                }
            }
        }

        // Group by MAC address
        val groupedByMac = rawEntries.groupBy { it.mac }
        val clients = mutableListOf<HotspotClient>()

        for ((normMac, entries) in groupedByMac) {
            // Find primary IPv4 address, and list IPv6 addresses
            val ipv4Entry = entries.find { !it.ip.contains(":") }
            val ipv6List = entries.filter { it.ip.contains(":") }.map { it.ip }.distinct()
            val primaryIp = ipv4Entry?.ip ?: entries.first().ip
            val iface = entries.first().iface

            // Resolve Hostname:
            // 1. By exact IP in ipToName
            var host = ipToName[primaryIp]

            // 2. By Samsung Short MAC matching (e.g. "14:d6:47" matches "14:18:c3:87:d6:47")
            if (host.isNullOrBlank()) {
                for ((shortMac, name) in shortMacToName) {
                    if (matchesSamsungMac(normMac, shortMac)) {
                        host = name
                        break
                    }
                }
            }

            // 3. Fallback for USB Tethering or common interfaces
            if (host.isNullOrBlank()) {
                if (iface.startsWith("rndis") || iface.startsWith("usb")) {
                    host = "hocpc (USB Wired)"
                }
            }

            // 4. Default vendor / hardware device fallback
            val vendor = getVendor(normMac)
            if (host.isNullOrBlank()) {
                val last4 = normMac.takeLast(5).replace(":", "").uppercase()
                host = if (vendor != "LAN Device") "$vendor ($last4)" else "Device-$last4"
            }

            val isBlocked = blockedMacs.contains(normMac)
            val isVip = vipIps.contains(primaryIp) || vipIps.contains(normMac) || ipv6List.any { vipIps.contains(it) }

            clients.add(
                HotspotClient(
                    ip = primaryIp,
                    mac = normMac.uppercase(),
                    hostname = host,
                    iface = iface,
                    isBlocked = isBlocked,
                    isVipGaming = isVip,
                    vendor = vendor,
                    ipv6Addresses = ipv6List
                )
            )
        }

        clients.sortedWith(
            compareByDescending<HotspotClient> { it.isVipGaming }
                .thenByDescending { it.hostname.contains("hocpc", ignoreCase = true) }
                .thenBy { it.hostname }
        )
    }

    private fun matchesSamsungMac(fullMac: String, samsungShortMac: String): Boolean {
        val normFull = fullMac.lowercase().replace("-", ":")
        val normShort = samsungShortMac.lowercase().trim()
        if (normFull == normShort || normFull.contains(normShort)) return true
        val parts = normShort.split(":")
        if (parts.size == 3) {
            val firstOctet = parts[0]
            val lastTwo = "${parts[1]}:${parts[2]}"
            return normFull.startsWith(firstOctet) && normFull.endsWith(lastTwo)
        }
        return false
    }

    private fun getVendor(mac: String): String {
        val clean = mac.replace(":", "").take(6).uppercase()
        return when {
            clean.startsWith("1418C3") || clean.startsWith("001A7D") || clean.startsWith("84A93E") || clean.startsWith("A0C589") -> "Intel / PC"
            clean.startsWith("1E4629") || clean.startsWith("0050F2") || clean.startsWith("581122") || clean.startsWith("00155D") || clean.startsWith("DC41A9") -> "Microsoft / Windows PC"
            clean.startsWith("F4F5DB") || clean.startsWith("A4C361") || clean.startsWith("BC7289") || clean.startsWith("3C0630") -> "Apple"
            clean.startsWith("B42E99") || clean.startsWith("D4F547") || clean.startsWith("34E12D") || clean.startsWith("58C935") -> "Samsung"
            clean.startsWith("42E15D") || clean.startsWith("40ED98") || clean.startsWith("B04E26") || clean.startsWith("50D4F7") || clean.startsWith("14EBB6") -> "TP-Link"
            clean.startsWith("0E1733") || clean.startsWith("7811DC") || clean.startsWith("640980") || clean.startsWith("34CE00") || clean.startsWith("36CA39") -> "Xiaomi / POCO"
            clean.startsWith("38B1DB") || clean.startsWith("DC7196") || clean.startsWith("B827EB") || clean.startsWith("E45F01") -> "Raspberry Pi"
            clean.startsWith("3C6AA7") || clean.startsWith("54B80A") || clean.startsWith("E0D55E") -> "Google Pixel"
            clean.startsWith("00E04C") || clean.startsWith("001E10") -> "Realtek"
            clean.startsWith("000822") || clean.startsWith("704D7B") -> "MediaTek"
            clean.startsWith("7085C2") || clean.startsWith("00248C") -> "ASUS"
            clean.startsWith("988389") || clean.startsWith("2C600C") -> "Dell"
            clean.startsWith("3CD92B") || clean.startsWith("10604B") -> "HP"
            clean.startsWith("ACD1B8") || clean.startsWith("80C5F2") -> "Lenovo"
            clean.startsWith("000420") || clean.startsWith("F84E73") -> "Sony PlayStation"
            clean.startsWith("9C6B00") || clean.startsWith("7CBB8A") -> "Nintendo Switch"
            else -> "LAN Device"
        }
    }

    private val macPattern = Regex("^([0-9a-fA-F]{2}:){5}[0-9a-fA-F]{2}$")
    private val ipv4Pattern = Regex("^((25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)\\.){3}(25[0-5]|2[0-4][0-9]|[01]?[0-9][0-9]?)$")

    suspend fun blockClient(mac: String) = withContext(Dispatchers.IO) {
        if (!macPattern.matches(mac)) return@withContext false
        RootShell.run("iptables -w 2 -C FORWARD -m mac --mac-source ${RootShell.quote(mac)} -j DROP 2>/dev/null || iptables -w 2 -I FORWARD 1 -m mac --mac-source ${RootShell.quote(mac)} -j DROP").success
    }

    suspend fun unblockClient(mac: String) = withContext(Dispatchers.IO) {
        if (!macPattern.matches(mac)) return@withContext false
        RootShell.run("iptables -w 2 -D FORWARD -m mac --mac-source ${RootShell.quote(mac)} -j DROP 2>/dev/null").success
    }

    suspend fun toggleVipClient(ip: String, enable: Boolean): Boolean = toggleVipClient(ip, "", enable)

    suspend fun toggleVipClient(ip: String, mac: String, enable: Boolean): Boolean = withContext(Dispatchers.IO) {
        if (!ipv4Pattern.matches(ip)) return@withContext false
        if (mac.isNotEmpty() && !macPattern.matches(mac)) return@withContext false
        val safeIp = RootShell.quote(ip)
        val safeMac = RootShell.quote(mac)
        val cmd = """
            remove_rule() {
                while iptables -w 2 -t mangle -C FORWARD "${'$'}@" 2>/dev/null; do
                    iptables -w 2 -t mangle -D FORWARD "${'$'}@" 2>/dev/null || break
                done
            }
            add_rule() {
                iptables -w 2 -t mangle -C FORWARD "${'$'}@" 2>/dev/null || iptables -w 2 -t mangle -I FORWARD 1 "${'$'}@" 2>/dev/null || true
            }
            remove_rule -s $safeIp -j CLASSIFY --set-class 0:1
            remove_rule -d $safeIp -j CLASSIFY --set-class 0:1
            remove_rule -s $safeIp -j DSCP --set-dscp-class EF
            remove_rule -d $safeIp -j DSCP --set-dscp-class EF
            if [ -n $safeMac ]; then
                remove_rule -m mac --mac-source $safeMac -j CLASSIFY --set-class 0:1
                remove_rule -m mac --mac-source $safeMac -j DSCP --set-dscp-class EF
            fi
            if [ "$enable" = "true" ]; then
                add_rule -s $safeIp -j DSCP --set-dscp-class EF
                add_rule -d $safeIp -j DSCP --set-dscp-class EF
                if [ -n $safeMac ]; then
                    add_rule -m mac --mac-source $safeMac -j DSCP --set-dscp-class EF
                fi
            fi
        """.trimIndent()
        RootShell.run(cmd).success
    }

    suspend fun getHotspotState(): String = withContext(Dispatchers.IO) {
        val isUp = isHotspotEnabled()
        if (!isUp) return@withContext "SoftAP: STANDBY (Ready to start on 5GHz ch149)"
        val ipOut = RootShell.run("ip addr show swlan0 2>/dev/null | grep 'inet ' | head -1").stdout
        val ip = Regex("inet ([\\d.]+)/").find(ipOut)?.groupValues?.getOrNull(1) ?: "10.235.202.x"
        // Read actual channel/freq from hostapd status via hostapd_cli
        val hapdStatus = RootShell.run("""
            hostapd_cli -i swlan0 -p /data/misc/wifi/hostapd/ctrl status 2>/dev/null ||
            hostapd_cli -i swlan0 status 2>/dev/null ||
            echo ""
        """.trimIndent()).stdout
        val freq = Regex("freq=(\\d+)").find(hapdStatus)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?: RootShell.run("cat /proc/net/wlan/ap_ch 2>/dev/null || cat /proc/net/wlan/apch 2>/dev/null").stdout.trim().toIntOrNull()
        val ch = Regex("channel=(\\d+)").find(hapdStatus)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val bw = Regex("secondary_channel=(-?\\d+)").find(hapdStatus)?.groupValues?.getOrNull(1)?.toIntOrNull()
        val mtu = RootShell.run("ip link show swlan0 2>/dev/null | grep -o 'mtu [0-9]*' | head -1").stdout.trim()
        val bandStr = when {
            freq != null && freq >= 5000 -> "5GHz"
            freq != null && freq in 2400..2500 -> "2.4GHz"
            ch != null && ch >= 36 -> "5GHz"
            ch != null && ch in 1..14 -> "2.4GHz"
            else -> "Unknown Band"
        }
        val freqStr = when {
            freq != null && ch != null -> "${freq}MHz ch$ch"
            freq != null -> "${freq}MHz"
            ch != null -> "ch$ch"
            else -> "channel unknown"
        }
        val bwStr = when {
            freq != null && freq >= 5000 && bw != null && bw != 0 -> "VHT80/40"
            freq != null && freq in 2400..2500 && bw != null && bw != 0 -> "HT40"
            else -> "20MHz"
        }
        "SoftAP: ACTIVE • $bandStr $bwStr ($freqStr) • IP: $ip • ${mtu.ifBlank { "mtu 1500" }}"
    }

    suspend fun setCountryCode(cc: String) = withContext(Dispatchers.IO) {
        val norm = cc.trim().uppercase()
        if (!norm.matches(Regex("^[A-Z]{2}$"))) return@withContext false
        RootShell.run("cmd wifi set-country-code ${RootShell.quote(norm)}").success
    }

    suspend fun getStats() = withContext(Dispatchers.IO) {
        RootShell.run("dumpsys wifi 2>/dev/null | grep -E 'Tx|Rx|bytes|packets' | head -20").stdout
    }
}
