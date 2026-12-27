package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class StealthVectorStatus(
    val ttlCloakActive: Boolean = false,
    val targetTtl: Int = 64,
    val mssClampActive: Boolean = false,
    val dunBypassActive: Boolean = false,
    val bpfOffloadDisabled: Boolean = false,
    val dnsCloakActive: Boolean = false,
    val currentDnsServer: String = "1.1.1.1",
    val ipv6ShieldActive: Boolean = false,
    val ipv6Nat66Active: Boolean = false,
    val ipv4OnlyTetherActive: Boolean = false,
    val ncsiShieldActive: Boolean = false,
    val lanLeakBlockActive: Boolean = false,
    val blockDot853Active: Boolean = false,
    val blockDoh443Active: Boolean = false,
    val blockQuicUdp443Active: Boolean = false,
    val blockHotspotRaActive: Boolean = false,
    val icmpTracerouteBlockActive: Boolean = false,
    val dscpNormalizeActive: Boolean = false,
    val tcpFingerprintSanitized: Boolean = false,
    val entitlementFrozen: Boolean = false,
    val masterStealthActive: Boolean = false,
    val detectionRiskPercent: Int = 100,
    // Live multi-device exposure audit metrics
    val connectedClients: Int = 0,
    val exposedIpv6Clients: Int = 0,
    val eui64Leaks: Int = 0,
    val tcPeditCaught: Long = 0L,
    val probeDrops: Long = 0L,
    val dohDrops: Long = 0L,
    val quicDrops: Long = 0L,
    val raDrops: Long = 0L,
    val vpnTunnelActive: Boolean = false,
    val vpnTunnelIfaces: String = "",
    val activeWan: String = "",
    val activeGuardOk: Int = 0,
    val activeGuardTotal: Int = 0
)

object TetherStealthManager {

    private const val CONF_PATH = "/data/adb/galaxy_suite_companion/stealth.conf"

    private fun ipv6ForDns(dnsServer: String): String = when {
        dnsServer.startsWith("8.8.") -> "2001:4860:4860::8888"
        dnsServer.startsWith("94.140.") -> "2a10:50c0::ad1:ff"
        dnsServer.startsWith("9.9.9.") -> "2620:fe::fe"
        else -> "2606:4700:4700::1111"
    }

    private fun setConfKeyShell(key: String, value: String): String = """
        mkdir -p /data/adb/galaxy_suite_companion 2>/dev/null || true
        if [ ! -f $CONF_PATH ]; then
            cat > $CONF_PATH <<'GNMEOF'
TTL_ENABLED=1
TTL_VALUE=64
DUN_BYPASS=1
IPV6_NAT66=0
IPV4_ONLY_TETHER=0
DNS_REDIRECT=0
DNS_SERVER=1.1.1.1
BLOCK_DOT_853=0
OS_PROBE_SHIELD=1
LAN_LEAK_BLOCK=1
TCP_TS_ZERO=0
BLOCK_DOH_443=0
BLOCK_QUIC_UDP443=0
BLOCK_HOTSPOT_RA=0
ICMP_TRACEROUTE_BLOCK=0
DSCP_NORMALIZE=0
GNMEOF
            chmod 600 $CONF_PATH 2>/dev/null || true
        fi
        if grep -q '^$key=' $CONF_PATH 2>/dev/null; then
            sed -i 's|^$key=.*|$key=$value|' $CONF_PATH 2>/dev/null || true
        else
            echo '$key=$value' >> $CONF_PATH 2>/dev/null || true
        fi
    """.trimIndent()

    suspend fun getStatus(): StealthVectorStatus = withContext(Dispatchers.IO) {
        val script = """
            # 1. TTL / HL check (netfilter + wire-speed tc egress pedit guard on active rmnet*/v4-rmnet*)
            ttl_post=${'$'}(iptables -w 2 -t mangle -L POSTROUTING -n 2>/dev/null | grep -c "TTL set to")
            cur_ttl=${'$'}(cat /proc/sys/net/ipv4/ip_default_ttl 2>/dev/null || echo 64)

            guard_ok=0; guard_total=0; active_wan=""; pedit_caught=0
            for d in /sys/class/net/rmnet[0-9]* /sys/class/net/v4-rmnet[0-9]*; do
                [ -d "${'$'}d" ] || continue
                dev="${'$'}{d##*/}"
                ip addr show dev "${'$'}dev" 2>/dev/null | grep -q 'inet' || continue
                guard_total=${'$'}((guard_total + 1))
                v6_ok=${'$'}(tc filter show dev "${'$'}dev" egress 2>/dev/null | grep -c 'pref 109 ')
                v4_ok=${'$'}(tc filter show dev "${'$'}dev" egress 2>/dev/null | grep -c 'pref 112 ')
                if [ "${'$'}v6_ok" -gt 0 ] && [ "${'$'}v4_ok" -gt 0 ]; then
                    guard_ok=${'$'}((guard_ok + 1))
                fi
                case "${'$'}dev" in
                    rmnet*)
                        if ip -6 route show table "${'$'}dev" 2>/dev/null | grep -q '^default '; then
                            [ -z "${'$'}active_wan" ] && active_wan="${'$'}dev"
                            c=${'$'}(tc -s filter show dev "${'$'}dev" egress 2>/dev/null | awk '/pref 109 /{f=1} f && /Sent /{print ${'$'}4; exit}')
                            case "${'$'}c" in ''|*[!0-9]*) ;; *) pedit_caught=${'$'}((pedit_caught + c)) ;; esac
                        fi
                        ;;
                esac
            done

            # 2. MSS check
            mss_clamp=${'$'}(iptables -w 2 -t mangle -S 2>/dev/null | grep -c -- '--clamp-mss-to-pmtu')

            # 3. DUN & Provisioning check
            dun_req=${'$'}(settings get global tether_dun_required 2>/dev/null || echo 1)
            ent_check=${'$'}(settings get global tether_entitlement_check_state 2>/dev/null || echo 1)
            noprov=${'$'}(getprop net.tethering.noprovisioning)

            # 4. BPF Offload check
            offload_dis=${'$'}(settings get global tether_offload_disabled 2>/dev/null || echo 0)

            # 5. DNS Cloak check
            dns_cloak=${'$'}(iptables -w 2 -t nat -L PREROUTING -n 2>/dev/null | grep -c -E "to:[0-9.]+:(53|853)")
            dns_ip=${'$'}(iptables -w 2 -t nat -L PREROUTING -n 2>/dev/null | grep -oE "to:[0-9.]+:(53|853)" | head -1 | cut -d: -f2)

            # 6. IPv6 Hop-Limit Cloak check (GNM_HL + tc egress)
            ipv6_hl=${'$'}(ip6tables -w 2 -t mangle -S GNM_HL 2>/dev/null | grep -c "HL --hl-set")
            if [ "${'$'}ipv6_hl" -eq 0 ]; then
                ipv6_hl=${'$'}(ip6tables -w 2 -t mangle -L POSTROUTING -n 2>/dev/null | grep -c "HL set to")
            fi
            ipv6_total=${'$'}((ipv6_hl + guard_ok))

            # 7. Single-IP IPv6 NAT66 check (full POSTROUTING MASQUERADE without dport restriction)
            nat66=${'$'}(ip6tables -w 2 -t nat -S POSTROUTING 2>/dev/null | grep -E "MASQUERADE$" | grep -vc "dport 53")

            # 8. IPv4-Only Tether check
            v4only=${'$'}(ip6tables -w 2 -S GNM_V4ONLY 2>/dev/null | grep -c "DROP")

            # 9. OS / NCSI Probe Shield check (GNM_PROBES or legacy msftconnecttest rule)
            ncsi_cnt=${'$'}(iptables -w 2 -S GNM_PROBES 2>/dev/null | grep -c "DROP")
            if [ "${'$'}ncsi_cnt" -eq 0 ]; then
                ncsi_cnt=${'$'}(iptables -w 2 -L FORWARD -n 2>/dev/null | grep -c "msftconnecttest")
            fi
            probe_drops=${'$'}(iptables -w 2 -L GNM_PROBES -v -n 2>/dev/null | awk 'NR>2 && /DROP/{s+=${'$'}1} END{print s+0}')
            if [ "${'$'}probe_drops" -eq 0 ]; then
                probe_drops=${'$'}(iptables -w 2 -L FORWARD -v -n 2>/dev/null | awk '/msft/{s+=${'$'}1} END{print s+0}')
            fi

            # 10. LAN / Camera / IoT Discovery Leak Blocker check
            lan_blk=${'$'}(iptables -w 2 -S GNM_LAN_LEAK 2>/dev/null | grep -c "DROP")

            # 11. DoT 853 fallback block check
            dot_blk=${'$'}(iptables -w 2 -S GNM_DOT_BLOCK 2>/dev/null | grep -c -E "REJECT|DROP")

            # 12. TCP Timestamps check
            ts=${'$'}(cat /proc/sys/net/ipv4/tcp_timestamps 2>/dev/null || echo 1)

            # 13. Samsung SmartTethering package check
            st_dis=${'$'}(pm list packages -d 2>/dev/null | grep -c -E "com.sec.mhs.smarttethering|com.samsung.android.smarttethering")

            # 14. New expanded stealth vectors (DoH, QUIC, Hotspot RA, ICMP time-exceeded, DSCP=0, VPN/TUN)
            doh_blk=${'$'}(iptables -w 2 -S GNM_DOH_BLOCK 2>/dev/null | grep -c -E "REJECT|DROP")
            doh_drops=${'$'}(iptables -w 2 -L GNM_DOH_BLOCK -v -n 2>/dev/null | awk 'NR>2 && /(REJECT|DROP)/{s+=${'$'}1} END{print s+0}')
            quic_blk=${'$'}(iptables -w 2 -S GNM_QUIC_BLOCK 2>/dev/null | grep -c -E "REJECT|DROP")
            quic_drops=${'$'}(iptables -w 2 -L GNM_QUIC_BLOCK -v -n 2>/dev/null | awk 'NR>2 && /(REJECT|DROP)/{s+=${'$'}1} END{print s+0}')
            ra_blk=${'$'}(ip6tables -w 2 -S GNM_RA_BLOCK 2>/dev/null | grep -c "DROP")
            ra_drops=${'$'}(ip6tables -w 2 -L GNM_RA_BLOCK -v -n 2>/dev/null | awk 'NR>2 && /DROP/{s+=${'$'}1} END{print s+0}')
            icmp_blk=${'$'}(iptables -w 2 -S GNM_ICMP_LEAK 2>/dev/null | grep -c "DROP")
            dscp_norm=${'$'}(iptables -w 2 -t mangle -S GNM_DSCP_NORM 2>/dev/null | grep -c "DSCP")
            vpn_ifaces=${'$'}(ip -brief link show 2>/dev/null | awk '/^(tun|wg|ppp)[0-9]+.*UP/{print ${'$'}1}' | tr '\n' ',' | sed 's/,$//')

            # 15. Live multi-device exposure audit
            clients=${'$'}(ip -4 neigh show 2>/dev/null | grep -E "dev (swlan|rndis|ap|usb|eth)" | grep -vc FAILED)
            exp_v6=${'$'}(ip -6 neigh show 2>/dev/null | grep -E "dev (swlan|rndis|ap|usb|eth)" | grep -v FAILED | grep -v "^fe80:" | wc -l)
            eui64=${'$'}(ip -6 neigh show 2>/dev/null | grep -E "dev (swlan|rndis|ap|usb|eth)" | grep -v FAILED | grep -v "^fe80:" | grep -c "ff:fe")

            echo "${'$'}ttl_post|${'$'}cur_ttl|${'$'}mss_clamp|${'$'}dun_req|${'$'}ent_check|${'$'}noprov|${'$'}offload_dis|${'$'}dns_cloak|${'$'}ipv6_total|${'$'}ncsi_cnt|${'$'}ts|${'$'}st_dis|${'$'}dns_ip|${'$'}nat66|${'$'}v4only|${'$'}lan_blk|${'$'}dot_blk|${'$'}clients|${'$'}exp_v6|${'$'}eui64|${'$'}pedit_caught|${'$'}probe_drops|${'$'}active_wan|${'$'}guard_ok|${'$'}guard_total|${'$'}doh_blk|${'$'}doh_drops|${'$'}quic_blk|${'$'}quic_drops|${'$'}ra_blk|${'$'}ra_drops|${'$'}icmp_blk|${'$'}dscp_norm|${'$'}vpn_ifaces"
        """.trimIndent()

        val raw = RootShell.run(script).stdout.trim()
        val p = raw.split("|")

        val ttlActive = (p.getOrNull(0)?.trim()?.toIntOrNull() ?: 0) > 0
        val curTtl = p.getOrNull(1)?.trim()?.toIntOrNull() ?: 64
        val mssActive = (p.getOrNull(2)?.trim()?.toIntOrNull() ?: 0) > 0
        val dunBypass = p.getOrNull(3)?.trim() == "0" && p.getOrNull(4)?.trim() == "0"
        val bpfDisabled = p.getOrNull(6)?.trim() == "1"
        val dnsActive = (p.getOrNull(7)?.trim()?.toIntOrNull() ?: 0) > 0
        val ipv6Active = (p.getOrNull(8)?.trim()?.toIntOrNull() ?: 0) > 0
        val ncsiActive = (p.getOrNull(9)?.trim()?.toIntOrNull() ?: 0) > 0
        val tcpSanitized = p.getOrNull(10)?.trim() == "0"
        val entitlementFrozen = (p.getOrNull(11)?.trim()?.toIntOrNull() ?: 0) > 0
        val dnsIp = p.getOrNull(12)?.trim()?.ifBlank { "1.1.1.1" } ?: "1.1.1.1"
        val nat66Active = (p.getOrNull(13)?.trim()?.toIntOrNull() ?: 0) > 0
        val v4OnlyActive = (p.getOrNull(14)?.trim()?.toIntOrNull() ?: 0) > 0
        val lanBlkActive = (p.getOrNull(15)?.trim()?.toIntOrNull() ?: 0) > 0
        val dotBlkActive = (p.getOrNull(16)?.trim()?.toIntOrNull() ?: 0) > 0
        val clients = p.getOrNull(17)?.trim()?.toIntOrNull() ?: 0
        val expV6 = p.getOrNull(18)?.trim()?.toIntOrNull() ?: 0
        val eui64 = p.getOrNull(19)?.trim()?.toIntOrNull() ?: 0
        val peditCaught = p.getOrNull(20)?.trim()?.toLongOrNull() ?: 0L
        val probeDrops = p.getOrNull(21)?.trim()?.toLongOrNull() ?: 0L
        val activeWan = p.getOrNull(22)?.trim().orEmpty()
        val guardOk = p.getOrNull(23)?.trim()?.toIntOrNull() ?: 0
        val guardTotal = p.getOrNull(24)?.trim()?.toIntOrNull() ?: 0
        val dohBlkActive = (p.getOrNull(25)?.trim()?.toIntOrNull() ?: 0) > 0
        val dohDrops = p.getOrNull(26)?.trim()?.toLongOrNull() ?: 0L
        val quicBlkActive = (p.getOrNull(27)?.trim()?.toIntOrNull() ?: 0) > 0
        val quicDrops = p.getOrNull(28)?.trim()?.toLongOrNull() ?: 0L
        val raBlkActive = (p.getOrNull(29)?.trim()?.toIntOrNull() ?: 0) > 0
        val raDrops = p.getOrNull(30)?.trim()?.toLongOrNull() ?: 0L
        val icmpBlkActive = (p.getOrNull(31)?.trim()?.toIntOrNull() ?: 0) > 0
        val dscpNormActive = (p.getOrNull(32)?.trim()?.toIntOrNull() ?: 0) > 0
        val vpnIfaces = p.getOrNull(33)?.trim().orEmpty()
        val vpnActive = vpnIfaces.isNotBlank()

        // Honest weighted hardening score (note: reflects configured local protections, not a carrier guarantee)
        var score = 0
        if (ttlActive && guardOk > 0) score += 22
        else if (ttlActive) score += 12
        if (ipv6Active) score += 10
        if (nat66Active || v4OnlyActive) score += 16
        if (dunBypass) score += 8
        if (mssActive) score += 4
        if (dnsActive) score += 8
        if (ncsiActive) score += 5
        if (lanBlkActive) score += 5
        if (entitlementFrozen) score += 5
        if (tcpSanitized) score += 3
        if (dotBlkActive) score += 2
        if (dohBlkActive) score += 4
        if (quicBlkActive) score += 2
        if (raBlkActive) score += 2
        if (icmpBlkActive) score += 2
        if (dscpNormActive) score += 2
        if (vpnActive) score += 10
        // Bonus cap at 100
        val risk = (100 - score.coerceAtMost(100)).coerceIn(0, 100)
        val masterActive = score >= 70

        StealthVectorStatus(
            ttlCloakActive = ttlActive,
            targetTtl = curTtl,
            mssClampActive = mssActive,
            dunBypassActive = dunBypass,
            bpfOffloadDisabled = bpfDisabled,
            dnsCloakActive = dnsActive,
            currentDnsServer = dnsIp,
            ipv6ShieldActive = ipv6Active,
            ipv6Nat66Active = nat66Active,
            ipv4OnlyTetherActive = v4OnlyActive,
            ncsiShieldActive = ncsiActive,
            lanLeakBlockActive = lanBlkActive,
            blockDot853Active = dotBlkActive,
            blockDoh443Active = dohBlkActive,
            blockQuicUdp443Active = quicBlkActive,
            blockHotspotRaActive = raBlkActive,
            icmpTracerouteBlockActive = icmpBlkActive,
            dscpNormalizeActive = dscpNormActive,
            tcpFingerprintSanitized = tcpSanitized,
            entitlementFrozen = entitlementFrozen,
            masterStealthActive = masterActive,
            detectionRiskPercent = risk,
            connectedClients = clients,
            exposedIpv6Clients = expV6,
            eui64Leaks = eui64,
            tcPeditCaught = peditCaught,
            probeDrops = probeDrops,
            dohDrops = dohDrops,
            quicDrops = quicDrops,
            raDrops = raDrops,
            vpnTunnelActive = vpnActive,
            vpnTunnelIfaces = vpnIfaces,
            activeWan = activeWan,
            activeGuardOk = guardOk,
            activeGuardTotal = guardTotal
        )
    }

    suspend fun setVectorBpfOffloadDisabled(disabled: Boolean): String = withContext(Dispatchers.IO) {
        val requested = if (disabled) 1 else 0
        val result = RootShell.run(
            "settings put global tether_offload_disabled '$requested' 2>/dev/null; " +
                "actual=\$(settings get global tether_offload_disabled 2>/dev/null); " +
                "[ \"\$actual\" = '$requested' ] || { echo 'Android did not confirm the tether-offload preference.'; exit 1; }; " +
                "echo 'Android tether-offload preference set to \$actual (restart tethering/hotspot to apply to live BPF maps).'"
        )
        result.output.ifBlank { "Could not update tether-offload preference (exit ${result.exitCode})." }
    }

    /** Hide all connected phones/PCs/cameras/IoT behind the phone's single IPv6 address (NAT66). */
    suspend fun setVectorIpv6Nat66(enable: Boolean): String = withContext(Dispatchers.IO) {
        val script = if (enable) {
            """
                ${setConfKeyShell("IPV6_NAT66", "1")}
                ${setConfKeyShell("IPV4_ONLY_TETHER", "0")}
                while ip6tables -w 2 -D FORWARD -j GNM_V4ONLY 2>/dev/null; do :; done
                ip6tables -w 2 -F GNM_V4ONLY 2>/dev/null || true
                settings put global tether_offload_disabled 1 2>/dev/null
                for wan_pat in 'rmnet+' 'ccmni+'; do
                    ip6tables -w 2 -t nat -C POSTROUTING -o "${'$'}wan_pat" -j MASQUERADE 2>/dev/null || \
                        ip6tables -w 2 -t nat -A POSTROUTING -o "${'$'}wan_pat" -j MASQUERADE 2>/dev/null || true
                done
                echo "Single-IP IPv6 NAT66 ON (tether_offload_disabled=1). Toggle hotspot/USB off & on once to clear existing BPF IPv6 flows."
            """.trimIndent()
        } else {
            """
                ${setConfKeyShell("IPV6_NAT66", "0")}
                for wan_pat in 'rmnet+' 'ccmni+'; do
                    while ip6tables -w 2 -t nat -D POSTROUTING -o "${'$'}wan_pat" -j MASQUERADE 2>/dev/null; do :; done
                done
                settings put global tether_offload_disabled 0 2>/dev/null
                echo "Single-IP IPv6 NAT66 OFF (native IPv6 prefix restored, BPF offload re-enabled)."
            """.trimIndent()
        }
        RootShell.run(script).output.trim()
    }

    /** Collapse ALL connected devices behind the phone's single IPv4/CLAT address while keeping phone's own IPv6 intact. */
    suspend fun setVectorIpv4OnlyTether(enable: Boolean): String = withContext(Dispatchers.IO) {
        val script = if (enable) {
            """
                ${setConfKeyShell("IPV4_ONLY_TETHER", "1")}
                ${setConfKeyShell("IPV6_NAT66", "0")}
                for wan_pat in 'rmnet+' 'ccmni+'; do
                    while ip6tables -w 2 -t nat -D POSTROUTING -o "${'$'}wan_pat" -j MASQUERADE 2>/dev/null; do :; done
                done
                settings put global tether_offload_disabled 1 2>/dev/null
                ip6tables -w 2 -N GNM_V4ONLY 2>/dev/null || ip6tables -w 2 -F GNM_V4ONLY 2>/dev/null || true
                for cif in 'swlan+' 'rndis+' 'ap+' 'usb+' 'eth+'; do
                    for wif in 'rmnet+' 'ccmni+'; do
                        ip6tables -w 2 -A GNM_V4ONLY -i "${'$'}cif" -o "${'$'}wif" -j DROP 2>/dev/null || true
                    done
                done
                while ip6tables -w 2 -D FORWARD -j GNM_V4ONLY 2>/dev/null; do :; done
                ip6tables -w 2 -I FORWARD 1 -j GNM_V4ONLY 2>/dev/null || true
                echo "IPv4-Only Tether Mode ON (all clients share 1 phone IPv4/CLAT address; phone keeps native IPv6). Toggle hotspot off & on once to flush old BPF flows."
            """.trimIndent()
        } else {
            """
                ${setConfKeyShell("IPV4_ONLY_TETHER", "0")}
                while ip6tables -w 2 -D FORWARD -j GNM_V4ONLY 2>/dev/null; do :; done
                ip6tables -w 2 -F GNM_V4ONLY 2>/dev/null || true
                settings put global tether_offload_disabled 0 2>/dev/null
                echo "IPv4-Only Tether Mode OFF (dual-stack client IPv6 restored, BPF offload re-enabled)."
            """.trimIndent()
        }
        RootShell.run(script).output.trim()
    }

    /** Block plaintext HTTP OS/Windows/Apple/Linux connectivity probes on IPv4 + IPv6. */
    suspend fun setVectorOsProbeShield(enable: Boolean): String = withContext(Dispatchers.IO) {
        val script = if (enable) {
            """
                ${setConfKeyShell("OS_PROBE_SHIELD", "1")}
                while iptables -w 2 -D FORWARD -p tcp --dport 80 -m string --string "msftconnecttest" --algo bm -j DROP 2>/dev/null; do :; done
                while iptables -w 2 -D FORWARD -p tcp --dport 80 -m string --string "msftncsi" --algo bm -j DROP 2>/dev/null; do :; done
                iptables -w 2 -N GNM_PROBES 2>/dev/null || iptables -w 2 -F GNM_PROBES 2>/dev/null || true
                ip6tables -w 2 -N GNM_PROBES 2>/dev/null || ip6tables -w 2 -F GNM_PROBES 2>/dev/null || true
                for sig in msftconnecttest msftncsi captive.apple.com captive.g.aaplimg.com nmcheck.gnome.org connectivity-check.ubuntu.com connectivitycheck.gstatic.com clients3.google.com detectportal.firefox.com network-test.debian.org; do
                    iptables -w 2 -A GNM_PROBES -p tcp --dport 80 -m string --string "${'$'}sig" --algo bm -j DROP 2>/dev/null || true
                    ip6tables -w 2 -A GNM_PROBES -p tcp --dport 80 -m string --string "${'$'}sig" --algo bm -j DROP 2>/dev/null || true
                done
                while iptables -w 2 -D FORWARD -j GNM_PROBES 2>/dev/null; do :; done
                while ip6tables -w 2 -D FORWARD -j GNM_PROBES 2>/dev/null; do :; done
                iptables -w 2 -I FORWARD 1 -j GNM_PROBES 2>/dev/null || true
                ip6tables -w 2 -I FORWARD 1 -j GNM_PROBES 2>/dev/null || true
                echo "OS Probe Shield ON (blocks 10 Windows/Apple/Google/Firefox/Linux HTTP probes on IPv4/IPv6)."
            """.trimIndent()
        } else {
            """
                ${setConfKeyShell("OS_PROBE_SHIELD", "0")}
                while iptables -w 2 -D FORWARD -p tcp --dport 80 -m string --string "msftconnecttest" --algo bm -j DROP 2>/dev/null; do :; done
                while iptables -w 2 -D FORWARD -p tcp --dport 80 -m string --string "msftncsi" --algo bm -j DROP 2>/dev/null; do :; done
                while iptables -w 2 -D FORWARD -j GNM_PROBES 2>/dev/null; do :; done
                while ip6tables -w 2 -D FORWARD -j GNM_PROBES 2>/dev/null; do :; done
                iptables -w 2 -F GNM_PROBES 2>/dev/null || true
                ip6tables -w 2 -F GNM_PROBES 2>/dev/null || true
                echo "OS Probe Shield OFF (standard connectivity checks allowed)."
            """.trimIndent()
        }
        RootShell.run(script).output.trim()
    }

    /** Prevent LAN/camera/IoT discovery ports (NetBIOS/SMB/SSDP/mDNS/LLMNR) from leaking onto cellular WAN. */
    suspend fun setVectorLanLeakBlock(enable: Boolean): String = withContext(Dispatchers.IO) {
        val script = if (enable) {
            """
                ${setConfKeyShell("LAN_LEAK_BLOCK", "1")}
                iptables -w 2 -N GNM_LAN_LEAK 2>/dev/null || iptables -w 2 -F GNM_LAN_LEAK 2>/dev/null || true
                ip6tables -w 2 -N GNM_LAN_LEAK 2>/dev/null || ip6tables -w 2 -F GNM_LAN_LEAK 2>/dev/null || true
                for wp in 'rmnet+' 'v4-rmnet+' 'ccmni+'; do
                    for lport in 137 138 139 445 1900 5353 5355; do
                        iptables -w 2 -A GNM_LAN_LEAK -o "${'$'}wp" -p udp --dport "${'$'}lport" -j DROP 2>/dev/null || true
                        iptables -w 2 -A GNM_LAN_LEAK -o "${'$'}wp" -p tcp --dport "${'$'}lport" -j DROP 2>/dev/null || true
                    done
                done
                for wp in 'rmnet+' 'ccmni+'; do
                    for lport in 137 138 139 445 1900 5353 5355; do
                        ip6tables -w 2 -A GNM_LAN_LEAK -o "${'$'}wp" -p udp --dport "${'$'}lport" -j DROP 2>/dev/null || true
                        ip6tables -w 2 -A GNM_LAN_LEAK -o "${'$'}wp" -p tcp --dport "${'$'}lport" -j DROP 2>/dev/null || true
                    done
                done
                while iptables -w 2 -D FORWARD -j GNM_LAN_LEAK 2>/dev/null; do :; done
                while ip6tables -w 2 -D FORWARD -j GNM_LAN_LEAK 2>/dev/null; do :; done
                iptables -w 2 -I FORWARD 1 -j GNM_LAN_LEAK 2>/dev/null || true
                ip6tables -w 2 -I FORWARD 1 -j GNM_LAN_LEAK 2>/dev/null || true
                echo "LAN/IoT Discovery Leak Blocker ON (local camera/PC access unaffected)."
            """.trimIndent()
        } else {
            """
                ${setConfKeyShell("LAN_LEAK_BLOCK", "0")}
                while iptables -w 2 -D FORWARD -j GNM_LAN_LEAK 2>/dev/null; do :; done
                while ip6tables -w 2 -D FORWARD -j GNM_LAN_LEAK 2>/dev/null; do :; done
                iptables -w 2 -F GNM_LAN_LEAK 2>/dev/null || true
                ip6tables -w 2 -F GNM_LAN_LEAK 2>/dev/null || true
                echo "LAN/IoT Discovery Leak Blocker OFF."
            """.trimIndent()
        }
        RootShell.run(script).output.trim()
    }

    /** Optional: reject client DoT port 853 so hardcoded Private DNS falls back to redirected port 53. */
    suspend fun setVectorBlockDot853(enable: Boolean): String = withContext(Dispatchers.IO) {
        val script = if (enable) {
            """
                ${setConfKeyShell("BLOCK_DOT_853", "1")}
                iptables -w 2 -N GNM_DOT_BLOCK 2>/dev/null || iptables -w 2 -F GNM_DOT_BLOCK 2>/dev/null || true
                ip6tables -w 2 -N GNM_DOT_BLOCK 2>/dev/null || ip6tables -w 2 -F GNM_DOT_BLOCK 2>/dev/null || true
                for cif in 'swlan+' 'rndis+' 'ap+' 'usb+' 'eth+'; do
                    iptables -w 2 -A GNM_DOT_BLOCK -i "${'$'}cif" -p tcp --dport 853 -j REJECT --reject-with tcp-reset 2>/dev/null || true
                    iptables -w 2 -A GNM_DOT_BLOCK -i "${'$'}cif" -p udp --dport 853 -j DROP 2>/dev/null || true
                    ip6tables -w 2 -A GNM_DOT_BLOCK -i "${'$'}cif" -p tcp --dport 853 -j REJECT --reject-with tcp-reset 2>/dev/null || true
                    ip6tables -w 2 -A GNM_DOT_BLOCK -i "${'$'}cif" -p udp --dport 853 -j DROP 2>/dev/null || true
                done
                while iptables -w 2 -D FORWARD -j GNM_DOT_BLOCK 2>/dev/null; do :; done
                while ip6tables -w 2 -D FORWARD -j GNM_DOT_BLOCK 2>/dev/null; do :; done
                iptables -w 2 -I FORWARD 1 -j GNM_DOT_BLOCK 2>/dev/null || true
                ip6tables -w 2 -I FORWARD 1 -j GNM_DOT_BLOCK 2>/dev/null || true
                echo "DoT (port 853) Fallback Blocker ON for tethered clients."
            """.trimIndent()
        } else {
            """
                ${setConfKeyShell("BLOCK_DOT_853", "0")}
                while iptables -w 2 -D FORWARD -j GNM_DOT_BLOCK 2>/dev/null; do :; done
                while ip6tables -w 2 -D FORWARD -j GNM_DOT_BLOCK 2>/dev/null; do :; done
                iptables -w 2 -F GNM_DOT_BLOCK 2>/dev/null || true
                ip6tables -w 2 -F GNM_DOT_BLOCK 2>/dev/null || true
                echo "DoT (port 853) allowed for tethered clients."
            """.trimIndent()
        }
        RootShell.run(script).output.trim()
    }

    /** Block client DoH (TCP/UDP 443 to well-known public DNS IPs) so browsers fall back to redirected DNS (#4). */
    suspend fun setVectorBlockDoh443(enable: Boolean): String = withContext(Dispatchers.IO) {
        val script = if (enable) {
            """
                ${setConfKeyShell("BLOCK_DOH_443", "1")}
                iptables -w 2 -N GNM_DOH_BLOCK 2>/dev/null || iptables -w 2 -F GNM_DOH_BLOCK 2>/dev/null || true
                ip6tables -w 2 -N GNM_DOH_BLOCK 2>/dev/null || ip6tables -w 2 -F GNM_DOH_BLOCK 2>/dev/null || true
                for cif in 'swlan+' 'rndis+' 'ap+' 'usb+' 'eth+'; do
                    for dip4 in 1.1.1.1 1.0.0.1 8.8.8.8 8.8.4.4 9.9.9.9 149.112.112.112 94.140.14.14 94.140.15.15 208.67.222.222 208.67.220.220; do
                        iptables -w 2 -A GNM_DOH_BLOCK -i "${'$'}cif" -d "${'$'}dip4" -p tcp --dport 443 -j REJECT --reject-with tcp-reset 2>/dev/null || true
                        iptables -w 2 -A GNM_DOH_BLOCK -i "${'$'}cif" -d "${'$'}dip4" -p udp --dport 443 -j DROP 2>/dev/null || true
                    done
                    for dip6 in 2606:4700:4700::1111 2606:4700:4700::1001 2001:4860:4860::8888 2001:4860:4860::8844 2620:fe::fe 2620:fe::9 2a10:50c0::ad1:ff 2a10:50c0::ad2:ff; do
                        ip6tables -w 2 -A GNM_DOH_BLOCK -i "${'$'}cif" -d "${'$'}dip6" -p tcp --dport 443 -j REJECT --reject-with tcp-reset 2>/dev/null || true
                        ip6tables -w 2 -A GNM_DOH_BLOCK -i "${'$'}cif" -d "${'$'}dip6" -p udp --dport 443 -j DROP 2>/dev/null || true
                    done
                done
                while iptables -w 2 -D FORWARD -j GNM_DOH_BLOCK 2>/dev/null; do :; done
                while ip6tables -w 2 -D FORWARD -j GNM_DOH_BLOCK 2>/dev/null; do :; done
                iptables -w 2 -I FORWARD 1 -j GNM_DOH_BLOCK 2>/dev/null || true
                ip6tables -w 2 -I FORWARD 1 -j GNM_DOH_BLOCK 2>/dev/null || true
                echo "DoH (known resolver IPs :443) Blocker ON for tethered clients."
            """.trimIndent()
        } else {
            """
                ${setConfKeyShell("BLOCK_DOH_443", "0")}
                while iptables -w 2 -D FORWARD -j GNM_DOH_BLOCK 2>/dev/null; do :; done
                while ip6tables -w 2 -D FORWARD -j GNM_DOH_BLOCK 2>/dev/null; do :; done
                iptables -w 2 -F GNM_DOH_BLOCK 2>/dev/null || true
                ip6tables -w 2 -F GNM_DOH_BLOCK 2>/dev/null || true
                echo "DoH (known resolver IPs :443) allowed for tethered clients."
            """.trimIndent()
        }
        RootShell.run(script).output.trim()
    }

    /** Block client QUIC/HTTP3 (UDP 443) so browsers fall back to TCP TLS 1.3. */
    suspend fun setVectorBlockQuicUdp443(enable: Boolean): String = withContext(Dispatchers.IO) {
        val script = if (enable) {
            """
                ${setConfKeyShell("BLOCK_QUIC_UDP443", "1")}
                iptables -w 2 -N GNM_QUIC_BLOCK 2>/dev/null || iptables -w 2 -F GNM_QUIC_BLOCK 2>/dev/null || true
                ip6tables -w 2 -N GNM_QUIC_BLOCK 2>/dev/null || ip6tables -w 2 -F GNM_QUIC_BLOCK 2>/dev/null || true
                for cif in 'swlan+' 'rndis+' 'ap+' 'usb+' 'eth+'; do
                    iptables -w 2 -A GNM_QUIC_BLOCK -i "${'$'}cif" -p udp --dport 443 -j REJECT --reject-with icmp-port-unreachable 2>/dev/null || true
                    ip6tables -w 2 -A GNM_QUIC_BLOCK -i "${'$'}cif" -p udp --dport 443 -j REJECT --reject-with icmp6-port-unreachable 2>/dev/null || true
                done
                while iptables -w 2 -D FORWARD -j GNM_QUIC_BLOCK 2>/dev/null; do :; done
                while ip6tables -w 2 -D FORWARD -j GNM_QUIC_BLOCK 2>/dev/null; do :; done
                iptables -w 2 -I FORWARD 1 -j GNM_QUIC_BLOCK 2>/dev/null || true
                ip6tables -w 2 -I FORWARD 1 -j GNM_QUIC_BLOCK 2>/dev/null || true
                echo "QUIC / HTTP3 (UDP 443) Blocker ON — clients fall back to TCP TLS 1.3."
            """.trimIndent()
        } else {
            """
                ${setConfKeyShell("BLOCK_QUIC_UDP443", "0")}
                while iptables -w 2 -D FORWARD -j GNM_QUIC_BLOCK 2>/dev/null; do :; done
                while ip6tables -w 2 -D FORWARD -j GNM_QUIC_BLOCK 2>/dev/null; do :; done
                iptables -w 2 -F GNM_QUIC_BLOCK 2>/dev/null || true
                ip6tables -w 2 -F GNM_QUIC_BLOCK 2>/dev/null || true
                echo "QUIC / HTTP3 (UDP 443) allowed for tethered clients."
            """.trimIndent()
        }
        RootShell.run(script).output.trim()
    }

    /** Block outbound ICMPv6 Router Advertisements on hotspot/tether interfaces (fixes dead IPv6 stalls when IPv4-Only is ON). */
    suspend fun setVectorBlockHotspotRa(enable: Boolean): String = withContext(Dispatchers.IO) {
        val script = if (enable) {
            """
                ${setConfKeyShell("BLOCK_HOTSPOT_RA", "1")}
                ip6tables -w 2 -N GNM_RA_BLOCK 2>/dev/null || ip6tables -w 2 -F GNM_RA_BLOCK 2>/dev/null || true
                for cif in 'swlan+' 'rndis+' 'ap+' 'usb+' 'eth+'; do
                    ip6tables -w 2 -A GNM_RA_BLOCK -o "${'$'}cif" -p icmpv6 --icmpv6-type 134 -j DROP 2>/dev/null || true
                done
                while ip6tables -w 2 -D OUTPUT -j GNM_RA_BLOCK 2>/dev/null; do :; done
                ip6tables -w 2 -I OUTPUT 1 -j GNM_RA_BLOCK 2>/dev/null || true
                echo "Hotspot/Tether IPv6 RA Blocker ON (pair with IPv4-Only Tether to prevent client IPv6 timeouts)."
            """.trimIndent()
        } else {
            """
                ${setConfKeyShell("BLOCK_HOTSPOT_RA", "0")}
                while ip6tables -w 2 -D OUTPUT -j GNM_RA_BLOCK 2>/dev/null; do :; done
                ip6tables -w 2 -F GNM_RA_BLOCK 2>/dev/null || true
                echo "Hotspot/Tether IPv6 RA allowed."
            """.trimIndent()
        }
        RootShell.run(script).output.trim()
    }

    /** Suppress outbound forwarded ICMP/ICMPv6 time-exceeded errors (traceroute / hop leak). */
    suspend fun setVectorIcmpTracerouteBlock(enable: Boolean): String = withContext(Dispatchers.IO) {
        val script = if (enable) {
            """
                ${setConfKeyShell("ICMP_TRACEROUTE_BLOCK", "1")}
                iptables -w 2 -N GNM_ICMP_LEAK 2>/dev/null || iptables -w 2 -F GNM_ICMP_LEAK 2>/dev/null || true
                ip6tables -w 2 -N GNM_ICMP_LEAK 2>/dev/null || ip6tables -w 2 -F GNM_ICMP_LEAK 2>/dev/null || true
                for wp in 'rmnet+' 'v4-rmnet+' 'ccmni+'; do
                    iptables -w 2 -A GNM_ICMP_LEAK -o "${'$'}wp" -p icmp --icmp-type time-exceeded -j DROP 2>/dev/null || true
                done
                for wp in 'rmnet+' 'ccmni+'; do
                    ip6tables -w 2 -A GNM_ICMP_LEAK -o "${'$'}wp" -p icmpv6 --icmpv6-type 3 -j DROP 2>/dev/null || true
                done
                while iptables -w 2 -D FORWARD -j GNM_ICMP_LEAK 2>/dev/null; do :; done
                while ip6tables -w 2 -D FORWARD -j GNM_ICMP_LEAK 2>/dev/null; do :; done
                iptables -w 2 -I FORWARD 1 -j GNM_ICMP_LEAK 2>/dev/null || true
                ip6tables -w 2 -I FORWARD 1 -j GNM_ICMP_LEAK 2>/dev/null || true
                echo "ICMP/ICMPv6 time-exceeded leak shield ON."
            """.trimIndent()
        } else {
            """
                ${setConfKeyShell("ICMP_TRACEROUTE_BLOCK", "0")}
                while iptables -w 2 -D FORWARD -j GNM_ICMP_LEAK 2>/dev/null; do :; done
                while ip6tables -w 2 -D FORWARD -j GNM_ICMP_LEAK 2>/dev/null; do :; done
                iptables -w 2 -F GNM_ICMP_LEAK 2>/dev/null || true
                ip6tables -w 2 -F GNM_ICMP_LEAK 2>/dev/null || true
                echo "ICMP/ICMPv6 time-exceeded errors allowed."
            """.trimIndent()
        }
        RootShell.run(script).output.trim()
    }

    /** Normalize DSCP/TOS to CS0 (0) for forwarded WAN egress traffic. */
    suspend fun setVectorDscpNormalize(enable: Boolean): String = withContext(Dispatchers.IO) {
        val script = if (enable) {
            """
                ${setConfKeyShell("DSCP_NORMALIZE", "1")}
                iptables -w 2 -t mangle -N GNM_DSCP_NORM 2>/dev/null || iptables -w 2 -t mangle -F GNM_DSCP_NORM 2>/dev/null || true
                ip6tables -w 2 -t mangle -N GNM_DSCP_NORM 2>/dev/null || ip6tables -w 2 -t mangle -F GNM_DSCP_NORM 2>/dev/null || true
                for wp in 'rmnet+' 'v4-rmnet+' 'ccmni+'; do
                    iptables -w 2 -t mangle -A GNM_DSCP_NORM -o "${'$'}wp" -m dscp ! --dscp 0 -j DSCP --set-dscp 0 2>/dev/null || true
                done
                for wp in 'rmnet+' 'ccmni+'; do
                    ip6tables -w 2 -t mangle -A GNM_DSCP_NORM -o "${'$'}wp" -m dscp ! --dscp 0 -j DSCP --set-dscp 0 2>/dev/null || true
                done
                while iptables -w 2 -t mangle -D POSTROUTING -j GNM_DSCP_NORM 2>/dev/null; do :; done
                while ip6tables -w 2 -t mangle -D POSTROUTING -j GNM_DSCP_NORM 2>/dev/null; do :; done
                iptables -w 2 -t mangle -I POSTROUTING 1 -j GNM_DSCP_NORM 2>/dev/null || true
                ip6tables -w 2 -t mangle -I POSTROUTING 1 -j GNM_DSCP_NORM 2>/dev/null || true
                echo "DSCP/TOS Normalizer ON (forwarded WAN packets reset to CS0)."
            """.trimIndent()
        } else {
            """
                ${setConfKeyShell("DSCP_NORMALIZE", "0")}
                while iptables -w 2 -t mangle -D POSTROUTING -j GNM_DSCP_NORM 2>/dev/null; do :; done
                while ip6tables -w 2 -t mangle -D POSTROUTING -j GNM_DSCP_NORM 2>/dev/null; do :; done
                iptables -w 2 -t mangle -F GNM_DSCP_NORM 2>/dev/null || true
                ip6tables -w 2 -t mangle -F GNM_DSCP_NORM 2>/dev/null || true
                echo "DSCP/TOS Normalizer OFF (original client QoS markings preserved)."
            """.trimIndent()
        }
        RootShell.run(script).output.trim()
    }

    /** Strip TCP timestamps (uptime / clock-skew correlation) when enabled. */
    suspend fun setVectorTcpTimestampsSanitized(sanitize: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (sanitize) "0" else "1"
        val confV = if (sanitize) "1" else "0"
        val script = """
            ${setConfKeyShell("TCP_TS_ZERO", confV)}
            echo "$v" > /data/adb/galaxy_suite_companion/tcp_timestamps_override 2>/dev/null || true
            sysctl -w net.ipv4.tcp_timestamps=$v 2>/dev/null
            echo "TCP timestamps set to $v (${if (sanitize) "sanitized against clock-skew fingerprinting" else "enabled for BBR PAWS/RTT accuracy"})."
        """.trimIndent()
        RootShell.run(script).output.trim()
    }

    /** Repair/re-apply tc clsact egress TTL/HL guards on every active rmnet* / v4-rmnet* (e.g. after bearer switch). */
    suspend fun repairAllGuards(ttl: Int = 64): String = setVectorTtl(true, ttl)

    suspend fun applyMasterStealth(
        targetTtl: Int = 64,
        dnsServer: String = "1.1.1.1",
        maxMultiDevice: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        val r1 = setVectorTtl(true, targetTtl)
        val r2 = setVectorDun(true)
        val r3 = setVectorDns(true, dnsServer)
        val r4 = setVectorOsProbeShield(true)
        val r5 = setVectorLanLeakBlock(true)
        val r6 = if (maxMultiDevice) setVectorIpv4OnlyTether(true) else ""
        val r7 = if (maxMultiDevice) setVectorBlockHotspotRa(true) else ""
        val r8 = if (maxMultiDevice) setVectorIcmpTracerouteBlock(true) else ""
        val r9 = if (maxMultiDevice) setVectorTcpTimestampsSanitized(false) else ""
        buildString {
            appendLine(r1)
            appendLine(r2)
            appendLine(r3)
            appendLine(r4)
            appendLine(r5)
            if (r6.isNotBlank()) appendLine(r6)
            if (r7.isNotBlank()) appendLine(r7)
            if (r8.isNotBlank()) appendLine(r8)
            if (r9.isNotBlank()) appendLine(r9)
            append("Stealth profile persisted to stealth.conf (TCP timestamps kept ON for BBR/5G speed).")
        }.trim()
    }

    suspend fun setVectorTtl(enable: Boolean, ttl: Int = 64): String = withContext(Dispatchers.IO) {
        val safeTtl = ttl.coerceIn(1, 254)
        val preTtl = (safeTtl + 1).coerceAtMost(255)
        val script = if (enable) {
            """
                ${setConfKeyShell("TTL_ENABLED", "1")}
                ${setConfKeyShell("TTL_VALUE", "$safeTtl")}
                sysctl -w net.ipv4.ip_default_ttl=$safeTtl 2>/dev/null
                sysctl -w net.ipv6.conf.all.hop_limit=$safeTtl 2>/dev/null
                sysctl -w net.ipv6.conf.default.hop_limit=$safeTtl 2>/dev/null
                for hl_f in /proc/sys/net/ipv6/conf/*/hop_limit; do
                    case "${'$'}hl_f" in
                        */rmnet*/hop_limit|*/v4-rmnet*/hop_limit|*/swlan*/hop_limit|*/rndis*/hop_limit|*/ccmni*/hop_limit)
                            echo $safeTtl > "${'$'}hl_f" 2>/dev/null || true ;;
                    esac
                done
                for old_ttl in 63 64 65 128 $safeTtl $preTtl; do
                    while iptables -w 2 -t mangle -D POSTROUTING -j TTL --ttl-set "${'$'}old_ttl" 2>/dev/null; do :; done
                    while iptables -w 2 -t mangle -D POSTROUTING ! -d 224.0.0.0/4 -j TTL --ttl-set "${'$'}old_ttl" 2>/dev/null; do :; done
                done
                iptables -w 2 -t mangle -I POSTROUTING 1 ! -d 224.0.0.0/4 -j TTL --ttl-set $safeTtl 2>/dev/null || true
                for iface in swlan0 ap0 wlan1 rndis0 usb0 eth0 eth1; do
                    for old_ttl in 63 64 65 128 $safeTtl $preTtl; do
                        while iptables -w 2 -t mangle -D PREROUTING -i "${'$'}iface" -j TTL --ttl-set "${'$'}old_ttl" 2>/dev/null; do :; done
                        while iptables -w 2 -t mangle -D PREROUTING -i "${'$'}iface" ! -d 224.0.0.0/4 -j TTL --ttl-set "${'$'}old_ttl" 2>/dev/null; do :; done
                    done
                    iptables -w 2 -t mangle -I PREROUTING 1 -i "${'$'}iface" ! -d 224.0.0.0/4 -j TTL --ttl-set $preTtl 2>/dev/null || true
                done
                ip6tables -w 2 -t mangle -N GNM_HL 2>/dev/null || ip6tables -w 2 -t mangle -F GNM_HL 2>/dev/null || true
                ip6tables -w 2 -t mangle -A GNM_HL -d ff00::/8 -j RETURN 2>/dev/null || true
                ip6tables -w 2 -t mangle -A GNM_HL -d fe80::/10 -j RETURN 2>/dev/null || true
                ip6tables -w 2 -t mangle -A GNM_HL -s fe80::/10 -j RETURN 2>/dev/null || true
                for ndp_type in 133 134 135 136 137; do
                    ip6tables -w 2 -t mangle -A GNM_HL -p icmpv6 --icmpv6-type "${'$'}ndp_type" -j RETURN 2>/dev/null || true
                done
                ip6tables -w 2 -t mangle -A GNM_HL -m hl ! --hl-eq $safeTtl -j HL --hl-set $safeTtl 2>/dev/null || true
                while ip6tables -w 2 -t mangle -D POSTROUTING -j GNM_HL 2>/dev/null; do :; done
                ip6tables -w 2 -t mangle -I POSTROUTING 1 -j GNM_HL 2>/dev/null || true
                TC_BIN="/system/bin/tc"; [ -x "${'$'}TC_BIN" ] || TC_BIN="tc"
                hex_ttl=${'$'}(printf "%02x" $safeTtl)
                for dev_path in /sys/class/net/rmnet* /sys/class/net/v4-rmnet* /sys/class/net/ccmni*; do
                    [ -d "${'$'}dev_path" ] || continue
                    dev=${'$'}{dev_path##*/}
                    "${'$'}TC_BIN" qdisc show dev "${'$'}dev" 2>/dev/null | grep -q 'qdisc clsact ' || "${'$'}TC_BIN" qdisc add dev "${'$'}dev" clsact 2>/dev/null || continue
                    for p in 100 101 102 103 104 105 106 107 108 109; do "${'$'}TC_BIN" filter del dev "${'$'}dev" egress pref "${'$'}p" protocol ipv6 2>/dev/null || true; done
                    "${'$'}TC_BIN" filter add dev "${'$'}dev" egress pref 100 protocol ipv6 u32 match ip6 dst ff00::/8 action ok 2>/dev/null || true
                    "${'$'}TC_BIN" filter add dev "${'$'}dev" egress pref 101 protocol ipv6 u32 match ip6 dst fe80::/10 action ok 2>/dev/null || true
                    "${'$'}TC_BIN" filter add dev "${'$'}dev" egress pref 102 protocol ipv6 u32 match ip6 src fe80::/10 action ok 2>/dev/null || true
                    "${'$'}TC_BIN" filter add dev "${'$'}dev" egress pref 103 protocol ipv6 u32 match u8 58 0xff at 6 match u8 133 0xff at 40 action ok 2>/dev/null || true
                    "${'$'}TC_BIN" filter add dev "${'$'}dev" egress pref 104 protocol ipv6 u32 match u8 58 0xff at 6 match u8 134 0xff at 40 action ok 2>/dev/null || true
                    "${'$'}TC_BIN" filter add dev "${'$'}dev" egress pref 105 protocol ipv6 u32 match u8 58 0xff at 6 match u8 135 0xff at 40 action ok 2>/dev/null || true
                    "${'$'}TC_BIN" filter add dev "${'$'}dev" egress pref 106 protocol ipv6 u32 match u8 58 0xff at 6 match u8 136 0xff at 40 action ok 2>/dev/null || true
                    "${'$'}TC_BIN" filter add dev "${'$'}dev" egress pref 107 protocol ipv6 u32 match u8 58 0xff at 6 match u8 137 0xff at 40 action ok 2>/dev/null || true
                    "${'$'}TC_BIN" filter add dev "${'$'}dev" egress pref 108 protocol ipv6 u32 match u8 "0x${'$'}hex_ttl" 0xff at 7 action ok 2>/dev/null || true
                    "${'$'}TC_BIN" filter add dev "${'$'}dev" egress pref 109 protocol ipv6 u32 match u32 0 0 action pedit ex munge ip6 hoplimit set $safeTtl ok 2>/dev/null || true
                    for p in 110 111 112; do "${'$'}TC_BIN" filter del dev "${'$'}dev" egress pref "${'$'}p" protocol ip 2>/dev/null || true; done
                    "${'$'}TC_BIN" filter add dev "${'$'}dev" egress pref 110 protocol ip u32 match ip dst 224.0.0.0/4 action ok 2>/dev/null || true
                    "${'$'}TC_BIN" filter add dev "${'$'}dev" egress pref 111 protocol ip u32 match u8 "0x${'$'}hex_ttl" 0xff at 8 action ok 2>/dev/null || true
                    "${'$'}TC_BIN" filter add dev "${'$'}dev" egress pref 112 protocol ip u32 match u32 0 0 action pedit ex munge ip ttl set $safeTtl pipe action csum ip 2>/dev/null || true
                done
                echo "TTL & IPv6 Hop-Limit Cloak set to $safeTtl on all cellular interfaces (incl. tc egress BPF guard)."
            """.trimIndent()
        } else {
            """
                ${setConfKeyShell("TTL_ENABLED", "0")}
                for old_ttl in 63 64 65 128 $safeTtl $preTtl; do
                    while iptables -w 2 -t mangle -D POSTROUTING -j TTL --ttl-set "${'$'}old_ttl" 2>/dev/null; do :; done
                    while iptables -w 2 -t mangle -D POSTROUTING ! -d 224.0.0.0/4 -j TTL --ttl-set "${'$'}old_ttl" 2>/dev/null; do :; done
                    for iface in swlan0 ap0 wlan1 rndis0 usb0 eth0 eth1; do
                        while iptables -w 2 -t mangle -D PREROUTING -i "${'$'}iface" -j TTL --ttl-set "${'$'}old_ttl" 2>/dev/null; do :; done
                        while iptables -w 2 -t mangle -D PREROUTING -i "${'$'}iface" ! -d 224.0.0.0/4 -j TTL --ttl-set "${'$'}old_ttl" 2>/dev/null; do :; done
                    done
                done
                while ip6tables -w 2 -t mangle -D POSTROUTING -j GNM_HL 2>/dev/null; do :; done
                ip6tables -w 2 -t mangle -F GNM_HL 2>/dev/null || true
                TC_BIN="/system/bin/tc"; [ -x "${'$'}TC_BIN" ] || TC_BIN="tc"
                for dev_path in /sys/class/net/rmnet* /sys/class/net/v4-rmnet* /sys/class/net/ccmni*; do
                    [ -d "${'$'}dev_path" ] || continue
                    dev=${'$'}{dev_path##*/}
                    for p in 100 101 102 103 104 105 106 107 108 109; do "${'$'}TC_BIN" filter del dev "${'$'}dev" egress pref "${'$'}p" protocol ipv6 2>/dev/null || true; done
                    for p in 110 111 112; do "${'$'}TC_BIN" filter del dev "${'$'}dev" egress pref "${'$'}p" protocol ip 2>/dev/null || true; done
                done
                echo "TTL & Hop-Limit Cloak disabled."
            """.trimIndent()
        }
        RootShell.run(script).output.trim()
    }

    suspend fun setVectorDun(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "0" else "1"
        val script = if (enable) {
            """
                ${setConfKeyShell("DUN_BYPASS", "1")}
                settings put global tether_dun_required 0 2>/dev/null
                settings put global tether_dun_apn "" 2>/dev/null
                settings put global tether_entitlement_check_state 0 2>/dev/null
                setprop net.tethering.noprovisioning true 2>/dev/null
                setprop persist.sys.tether.noprovisioning true 2>/dev/null
                setprop persist.sys.tether_provisioning 0 2>/dev/null
                pm disable com.sec.mhs.smarttethering >/dev/null 2>&1 || true
                pm disable com.samsung.android.smarttethering >/dev/null 2>&1 || true
                settings put global persistent_wifi_ap_smart_tethering 0 2>/dev/null
                echo "DUN, Entitlement Bypass & SmartTethering Freeze ACTIVE."
            """.trimIndent()
        } else {
            """
                ${setConfKeyShell("DUN_BYPASS", "0")}
                settings put global tether_dun_required $v 2>/dev/null
                settings put global tether_entitlement_check_state $v 2>/dev/null
                pm enable com.sec.mhs.smarttethering >/dev/null 2>&1 || true
                pm enable com.samsung.android.smarttethering >/dev/null 2>&1 || true
                echo "DUN & Entitlement Bypass INACTIVE."
            """.trimIndent()
        }
        RootShell.run(script).output.trim()
    }

    suspend fun setVectorDns(enable: Boolean, dnsServer: String = "1.1.1.1"): String = withContext(Dispatchers.IO) {
        val dns6 = ipv6ForDns(dnsServer)
        val script = if (enable) {
            """
                ${setConfKeyShell("DNS_REDIRECT", "1")}
                ${setConfKeyShell("DNS_SERVER", dnsServer)}
                for iface in swlan0 ap0 wlan1 rndis0 usb0 eth0 eth1; do
                    iptables -w 2 -t nat -D PREROUTING -i "${'$'}iface" -p udp --dport 53 -j DNAT --to-destination $dnsServer:53 2>/dev/null || true
                    iptables -w 2 -t nat -D PREROUTING -i "${'$'}iface" -p tcp --dport 53 -j DNAT --to-destination $dnsServer:53 2>/dev/null || true
                    for old4 in 1.1.1.1 8.8.8.8 9.9.9.9 94.140.14.14; do
                        while iptables -w 2 -t nat -D PREROUTING -i "${'$'}iface" -p udp --dport 53 -j DNAT --to-destination "${'$'}old4:53" 2>/dev/null; do :; done
                        while iptables -w 2 -t nat -D PREROUTING -i "${'$'}iface" -p tcp --dport 53 -j DNAT --to-destination "${'$'}old4:53" 2>/dev/null; do :; done
                    done
                    iptables -w 2 -t nat -I PREROUTING 1 -i "${'$'}iface" -p udp --dport 53 -j DNAT --to-destination $dnsServer:53 2>/dev/null || true
                    iptables -w 2 -t nat -I PREROUTING 1 -i "${'$'}iface" -p tcp --dport 53 -j DNAT --to-destination $dnsServer:53 2>/dev/null || true
                    for old6 in '2606:4700:4700::1111' '2001:4860:4860::8888' '2a10:50c0::ad1:ff' '2620:fe::fe'; do
                        while ip6tables -w 2 -t nat -D PREROUTING -i "${'$'}iface" -p udp --dport 53 -j DNAT --to-destination "[${'$'}old6]:53" 2>/dev/null; do :; done
                        while ip6tables -w 2 -t nat -D PREROUTING -i "${'$'}iface" -p tcp --dport 53 -j DNAT --to-destination "[${'$'}old6]:53" 2>/dev/null; do :; done
                    done
                    ip6tables -w 2 -t nat -I PREROUTING 1 -i "${'$'}iface" -p udp --dport 53 -j DNAT --to-destination '[$dns6]:53' 2>/dev/null || true
                    ip6tables -w 2 -t nat -I PREROUTING 1 -i "${'$'}iface" -p tcp --dport 53 -j DNAT --to-destination '[$dns6]:53' 2>/dev/null || true
                done
                for wan_pat in 'rmnet+' 'ccmni+'; do
                    ip6tables -w 2 -t nat -C POSTROUTING -o "${'$'}wan_pat" -p udp --dport 53 -j MASQUERADE 2>/dev/null || ip6tables -w 2 -t nat -A POSTROUTING -o "${'$'}wan_pat" -p udp --dport 53 -j MASQUERADE 2>/dev/null || true
                    ip6tables -w 2 -t nat -C POSTROUTING -o "${'$'}wan_pat" -p tcp --dport 53 -j MASQUERADE 2>/dev/null || ip6tables -w 2 -t nat -A POSTROUTING -o "${'$'}wan_pat" -p tcp --dport 53 -j MASQUERADE 2>/dev/null || true
                done
                settings put global private_dns_mode off 2>/dev/null
                echo "DNS Leak Cloak set to $dnsServer:53 / [$dns6]:53."
            """.trimIndent()
        } else {
            """
                ${setConfKeyShell("DNS_REDIRECT", "0")}
                for iface in swlan0 ap0 wlan1 rndis0 usb0 eth0 eth1; do
                    for old4 in 1.1.1.1 8.8.8.8 9.9.9.9 94.140.14.14 $dnsServer; do
                        while iptables -w 2 -t nat -D PREROUTING -i "${'$'}iface" -p udp --dport 53 -j DNAT --to-destination "${'$'}old4:53" 2>/dev/null; do :; done
                        while iptables -w 2 -t nat -D PREROUTING -i "${'$'}iface" -p tcp --dport 53 -j DNAT --to-destination "${'$'}old4:53" 2>/dev/null; do :; done
                    done
                    for d6 in '2606:4700:4700::1111' '2001:4860:4860::8888' '2a10:50c0::ad1:ff' '2620:fe::fe'; do
                        while ip6tables -w 2 -t nat -D PREROUTING -i "${'$'}iface" -p udp --dport 53 -j DNAT --to-destination "[${'$'}d6]:53" 2>/dev/null; do :; done
                        while ip6tables -w 2 -t nat -D PREROUTING -i "${'$'}iface" -p tcp --dport 53 -j DNAT --to-destination "[${'$'}d6]:53" 2>/dev/null; do :; done
                    done
                done
                for wan_pat in 'rmnet+' 'ccmni+'; do
                    while ip6tables -w 2 -t nat -D POSTROUTING -o "${'$'}wan_pat" -p udp --dport 53 -j MASQUERADE 2>/dev/null; do :; done
                    while ip6tables -w 2 -t nat -D POSTROUTING -o "${'$'}wan_pat" -p tcp --dport 53 -j MASQUERADE 2>/dev/null; do :; done
                done
                echo "DNS Leak Cloak disabled (IPv4 & IPv6)."
            """.trimIndent()
        }
        RootShell.run(script).output.trim()
    }

    suspend fun setVectorIpv6(enable: Boolean): String = setVectorTtl(enable, 64)

    suspend fun fixIpv6TetheringHang(): String = setVectorIpv6(true)

    suspend fun disableAllStealth(): String = withContext(Dispatchers.IO) {
        val script = """
            rm -f $CONF_PATH /data/adb/galaxy_suite_companion/tcp_timestamps_override 2>/dev/null || true
            for old_ttl in 63 64 65 128; do
                while iptables -w 2 -t mangle -D POSTROUTING -j TTL --ttl-set "${'$'}old_ttl" 2>/dev/null; do :; done
                while iptables -w 2 -t mangle -D POSTROUTING ! -d 224.0.0.0/4 -j TTL --ttl-set "${'$'}old_ttl" 2>/dev/null; do :; done
            done
            while ip6tables -w 2 -t mangle -D POSTROUTING -j GNM_HL 2>/dev/null; do :; done
            ip6tables -w 2 -t mangle -F GNM_HL 2>/dev/null || true
            for ch in GNM_PROBES GNM_LAN_LEAK GNM_DOT_BLOCK GNM_DOH_BLOCK GNM_QUIC_BLOCK GNM_ICMP_LEAK; do
                while iptables -w 2 -D FORWARD -j "${'$'}ch" 2>/dev/null; do :; done
                while ip6tables -w 2 -D FORWARD -j "${'$'}ch" 2>/dev/null; do :; done
                iptables -w 2 -F "${'$'}ch" 2>/dev/null || true
                ip6tables -w 2 -F "${'$'}ch" 2>/dev/null || true
            done
            while ip6tables -w 2 -D OUTPUT -j GNM_RA_BLOCK 2>/dev/null; do :; done
            ip6tables -w 2 -F GNM_RA_BLOCK 2>/dev/null || true
            while iptables -w 2 -t mangle -D POSTROUTING -j GNM_DSCP_NORM 2>/dev/null; do :; done
            while ip6tables -w 2 -t mangle -D POSTROUTING -j GNM_DSCP_NORM 2>/dev/null; do :; done
            iptables -w 2 -t mangle -F GNM_DSCP_NORM 2>/dev/null || true
            ip6tables -w 2 -t mangle -F GNM_DSCP_NORM 2>/dev/null || true
            while ip6tables -w 2 -D FORWARD -j GNM_V4ONLY 2>/dev/null; do :; done
            ip6tables -w 2 -F GNM_V4ONLY 2>/dev/null || true
            TC_BIN="/system/bin/tc"; [ -x "${'$'}TC_BIN" ] || TC_BIN="tc"
            for dev_path in /sys/class/net/rmnet* /sys/class/net/v4-rmnet* /sys/class/net/ccmni*; do
                [ -d "${'$'}dev_path" ] || continue
                dev=${'$'}{dev_path##*/}
                for p in 100 101 102 103 104 105 106 107 108 109; do "${'$'}TC_BIN" filter del dev "${'$'}dev" egress pref "${'$'}p" protocol ipv6 2>/dev/null || true; done
                for p in 110 111 112; do "${'$'}TC_BIN" filter del dev "${'$'}dev" egress pref "${'$'}p" protocol ip 2>/dev/null || true; done
            done
            for iface in swlan0 ap0 wlan1 rndis0 usb0 eth0 eth1; do
                for old_ttl in 63 64 65 128; do
                    while iptables -w 2 -t mangle -D PREROUTING -i "${'$'}iface" -j TTL --ttl-set "${'$'}old_ttl" 2>/dev/null; do :; done
                    while iptables -w 2 -t mangle -D PREROUTING -i "${'$'}iface" ! -d 224.0.0.0/4 -j TTL --ttl-set "${'$'}old_ttl" 2>/dev/null; do :; done
                done
                for old4 in 1.1.1.1 8.8.8.8 9.9.9.9 94.140.14.14; do
                    while iptables -w 2 -t nat -D PREROUTING -i "${'$'}iface" -p udp --dport 53 -j DNAT --to-destination "${'$'}old4:53" 2>/dev/null; do :; done
                    while iptables -w 2 -t nat -D PREROUTING -i "${'$'}iface" -p tcp --dport 53 -j DNAT --to-destination "${'$'}old4:53" 2>/dev/null; do :; done
                done
                for d6 in '2606:4700:4700::1111' '2001:4860:4860::8888' '2a10:50c0::ad1:ff' '2620:fe::fe'; do
                    while ip6tables -w 2 -t nat -D PREROUTING -i "${'$'}iface" -p udp --dport 53 -j DNAT --to-destination "[${'$'}d6]:53" 2>/dev/null; do :; done
                    while ip6tables -w 2 -t nat -D PREROUTING -i "${'$'}iface" -p tcp --dport 53 -j DNAT --to-destination "[${'$'}d6]:53" 2>/dev/null; do :; done
                done
            done
            for wp in 'rmnet+' 'ccmni+'; do
                while ip6tables -w 2 -t nat -D POSTROUTING -o "${'$'}wp" -j MASQUERADE 2>/dev/null; do :; done
                while ip6tables -w 2 -t nat -D POSTROUTING -o "${'$'}wp" -p udp --dport 53 -j MASQUERADE 2>/dev/null; do :; done
                while ip6tables -w 2 -t nat -D POSTROUTING -o "${'$'}wp" -p tcp --dport 53 -j MASQUERADE 2>/dev/null; do :; done
            done
            iptables -w 2 -D FORWARD -p tcp --dport 80 -m string --string "msftconnecttest" --algo bm -j DROP 2>/dev/null || true
            iptables -w 2 -D FORWARD -p tcp --dport 80 -m string --string "msftncsi" --algo bm -j DROP 2>/dev/null || true
            settings put global tether_dun_required 1 2>/dev/null
            settings put global tether_entitlement_check_state 1 2>/dev/null
            settings put global tether_offload_disabled 0 2>/dev/null
            settings put global private_dns_mode "opportunistic" 2>/dev/null
            setprop net.tethering.noprovisioning false 2>/dev/null
            pm enable com.sec.mhs.smarttethering >/dev/null 2>&1 || true
            pm enable com.samsung.android.smarttethering >/dev/null 2>&1 || true
            sysctl -w net.ipv4.ip_default_ttl=64 2>/dev/null
            sysctl -w net.ipv4.tcp_timestamps=1 2>/dev/null
            echo "✓ All carrier stealth protections restored to Android factory defaults."
        """.trimIndent()
        RootShell.run(script).output.trim()
    }
}
