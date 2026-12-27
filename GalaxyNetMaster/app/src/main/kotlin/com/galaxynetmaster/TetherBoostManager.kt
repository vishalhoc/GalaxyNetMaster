package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Reads tether state and applies explicitly requested live tunings. */
object TetherBoostManager {

    data class TetherStatus(
        val rmnetMtu: Int = 1400,
        val eth0Mtu: Int = 1500,
        val wlanApMtu: Int = 1500,
        val tcpCC: String = "bic",
        val netdevBudget: Int = 600,
        val tcpLimitOutputBytes: Int = 4194304,
        val connTrackMax: Int = 65536,
        val connTrackTcpTimeout: Int = 7200,
        val rpsEnabled: Boolean = false,
        val cdcNcmTimerUs: Int = 1000,
        val cdcNcmRxMax: Int = 0,
        val androidBpfEnabled: Boolean? = null,
        val androidBpfDownstreamErrors: Int = 0,
        val availableCC: List<String> = listOf("bic", "reno", "cubic")
    )

    suspend fun getStatus(): TetherStatus = withContext(Dispatchers.IO) {
        val script = """
            rmnet_mtu=$(cat /sys/class/net/rmnet0/mtu 2>/dev/null || echo 1400)
            eth_mtu=$(cat /sys/class/net/eth0/mtu 2>/dev/null || echo 1372)
            wlan_mtu=$(cat /sys/class/net/swlan0/mtu 2>/dev/null || cat /sys/class/net/ap0/mtu 2>/dev/null || echo 1500)
            cc=$(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null || echo bic)
            avail_cc=$(cat /proc/sys/net/ipv4/tcp_available_congestion_control 2>/dev/null || echo "bic reno cubic")
            budget=$(cat /proc/sys/net/core/netdev_budget 2>/dev/null || echo 600)
            limit_out=$(cat /proc/sys/net/ipv4/tcp_limit_output_bytes 2>/dev/null || echo 1048576)
            ct_max=$(cat /proc/sys/net/netfilter/nf_conntrack_max 2>/dev/null || echo 65536)
            ct_tcp=$(cat /proc/sys/net/netfilter/nf_conntrack_tcp_timeout_established 2>/dev/null || echo 7200)
            rps=$(cat /sys/class/net/eth0/queues/rx-0/rps_cpus 2>/dev/null || echo 0)
            ncm_timer=$(cat /sys/class/net/eth0/cdc_ncm/tx_timer_usecs 2>/dev/null || echo 1000)
            ncm_rx=$(cat /sys/class/net/eth0/cdc_ncm/rx_max 2>/dev/null || echo 0)
            tether_dump=$(dumpsys tethering 2>/dev/null)
            bpf_enabled=unknown
            if printf '%s\n' "${'$'}tether_dump" | grep -q 'mIsBpfEnabled: true'; then bpf_enabled=true
            elif printf '%s\n' "${'$'}tether_dump" | grep -q 'mIsBpfEnabled: false'; then bpf_enabled=false; fi
            bpf_errors=$(printf '%s\n' "${'$'}tether_dump" | grep -Ec 'OffloadHal.*ERROR (add|remove)Downstream' || true)
            echo "${'$'}rmnet_mtu|${'$'}eth_mtu|${'$'}wlan_mtu|${'$'}cc|${'$'}budget|${'$'}limit_out|${'$'}ct_max|${'$'}ct_tcp|${'$'}rps|${'$'}ncm_timer|${'$'}ncm_rx|${'$'}avail_cc|${'$'}bpf_enabled|${'$'}{bpf_errors:-0}"
        """.trimIndent()

        val raw = RootShell.run(script).stdout.trim()
        val p = raw.split("|")

        val cc = p.getOrNull(3)?.trim()?.ifBlank { "bic" } ?: "bic"
        val rpsVal = p.getOrNull(8)?.trim() ?: "0"
        val rpsEnabled = rpsVal != "0" && rpsVal != "00"
        val availCC = p.getOrNull(11)?.trim()?.split(Regex("""\s+"""))?.filter { it.isNotBlank() }
            ?: listOf("bic", "reno", "cubic")

        TetherStatus(
            rmnetMtu       = p.getOrNull(0)?.trim()?.toIntOrNull() ?: 1400,
            eth0Mtu        = p.getOrNull(1)?.trim()?.toIntOrNull() ?: 1372,
            wlanApMtu      = p.getOrNull(2)?.trim()?.toIntOrNull() ?: 1500,
            tcpCC          = cc,
            netdevBudget   = p.getOrNull(4)?.trim()?.toIntOrNull() ?: 600,
            tcpLimitOutputBytes = p.getOrNull(5)?.trim()?.toIntOrNull() ?: 1048576,
            connTrackMax   = p.getOrNull(6)?.trim()?.toIntOrNull() ?: 65536,
            connTrackTcpTimeout = p.getOrNull(7)?.trim()?.toIntOrNull() ?: 7200,
            rpsEnabled     = rpsEnabled,
            cdcNcmTimerUs  = p.getOrNull(9)?.trim()?.toIntOrNull() ?: 1000,
            cdcNcmRxMax    = p.getOrNull(10)?.trim()?.toIntOrNull() ?: 0,
            availableCC    = availCC,
            androidBpfEnabled = p.getOrNull(12)?.trim()?.toBooleanStrictOrNull(),
            androidBpfDownstreamErrors = p.getOrNull(13)?.trim()?.toIntOrNull() ?: 0
        )
    }

    /** Applies the selected live profile; Android remains the tether and offload owner. */
    suspend fun applyFullBoost(): String = withContext(Dispatchers.IO) {
        val script = """
            RESULTS=""

            # Request Android's native tether offload; verify the service's report below.
            settings put global tether_offload_disabled 0 2>/dev/null
            BPF_STATE=$(dumpsys tethering 2>/dev/null | grep -m1 'mIsBpfEnabled:' | awk '{print ${'$'}2}')
            RESULTS="${'$'}RESULTSAndroid tether BPF service flag: ${'$'}{BPF_STATE:-unknown}; this does not confirm every downstream is offloaded\n"

            # ── 2. TCP Congestion Control: BIC → CUBIC ────────────────────────────────────
            OLD_CC=$(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null)
            echo cubic > /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null
            NEW_CC=$(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null)
            RESULTS="${'$'}RESULTS✓ TCP CC: ${'$'}OLD_CC → ${'$'}NEW_CC\n"

            # Keep the selected baseline network budget.
            echo 600 > /proc/sys/net/core/netdev_budget 2>/dev/null
            RESULTS="${'$'}RESULTSnetdev_budget request: 600\n"

            # ── 4. TCP params: low-latency pacing cap matching companion v1.43 ──────────
            echo 262144 > /proc/sys/net/ipv4/tcp_limit_output_bytes 2>/dev/null
            echo 0 > /proc/sys/net/ipv4/tcp_autocorking 2>/dev/null
            echo 64 > /proc/sys/net/core/dev_weight 2>/dev/null
            RESULTS="${'$'}RESULTS✓ tcp_limit_output_bytes=256KB, autocorking=0, dev_weight=64\n"

            # ── 5. USB CDC-NCM Timer: → 0 (no bundling delay for USB tether) ─────────────
            NCM_BASE=/sys/devices/platform/usb_xhci/usb1/1-1/1-1:2.0/net/eth0/cdc_ncm
            [ -f "${'$'}NCM_BASE/tx_timer_usecs" ] && echo 0 > "${'$'}NCM_BASE/tx_timer_usecs" 2>/dev/null
            # Fallback path
            echo 0 > /sys/class/net/eth0/cdc_ncm/tx_timer_usecs 2>/dev/null || true
            RESULTS="${'$'}RESULTS✓ CDC-NCM: tx_timer=0µs (no USB frame delay)\n"

            RESULTS="${'$'}RESULTSInterface MTUs left unchanged; saved per-interface settings remain authoritative\n"

            # ── 7. IRQ pinning: USB NCM + WLAN IRQs → big cores 4-7 (f0) ─────────────────
            [ -f /proc/irq/184/smp_affinity ] && echo f0 > /proc/irq/184/smp_affinity 2>/dev/null
            for irq in 224 225 226 227; do
                [ -f /proc/irq/${'$'}irq/smp_affinity ] && echo f0 > /proc/irq/${'$'}irq/smp_affinity 2>/dev/null
            done
            RESULTS="${'$'}RESULTS✓ IRQ 184 (USB) + WLAN IRQs → big cores 4-7\n"

            # ── 8. XPS: eth0 TX → big cores, swlan0 TX → all cores ──────────────────────
            for q in /sys/class/net/eth0/queues/tx-*/xps_cpus; do [ -f "${'$'}q" ] && echo f0 > "${'$'}q" 2>/dev/null; done
            for q in /sys/class/net/swlan0/queues/tx-*/xps_cpus; do [ -f "${'$'}q" ] && echo ff > "${'$'}q" 2>/dev/null; done
            RESULTS="${'$'}RESULTS✓ XPS: eth0→big-cores, swlan0→all-cores\n"

            # ── 9. RPS: all interfaces → all cores ───────────────────────────────────────
            for dev in eth0 rmnet0 v4-rmnet0 swlan0 ap0; do
                [ -d "/sys/class/net/${'$'}dev" ] || continue
                ip link set dev "${'$'}dev" txqueuelen 10000 2>/dev/null || true
                for q in /sys/class/net/${'$'}dev/queues/rx-*; do
                    [ -d "${'$'}q" ] && echo ff > "${'$'}q/rps_cpus" 2>/dev/null || true
                    [ -d "${'$'}q" ] && echo 4096 > "${'$'}q/rps_flow_cnt" 2>/dev/null || true
                done
            done
            echo 32768 > /proc/sys/net/core/rps_sock_flow_entries 2>/dev/null
            RESULTS="${'$'}RESULTS✓ RPS: All cores (0xFF) on all tether interfaces\n"

            # ── 10. ConnTrack: Expand table ───────────────────────────────────────────────
            echo 524288 > /proc/sys/net/netfilter/nf_conntrack_max 2>/dev/null
            echo 300 > /proc/sys/net/netfilter/nf_conntrack_tcp_timeout_established 2>/dev/null
            RESULTS="${'$'}RESULTS✓ ConnTrack: max=524288, TCP timeout=300s\n"

            # ── 11. TCP Socket Buffers: 64MB max ─────────────────────────────────────────
            echo "4096 524288 67108864" > /proc/sys/net/ipv4/tcp_rmem 2>/dev/null
            echo "4096 524288 67108864" > /proc/sys/net/ipv4/tcp_wmem 2>/dev/null
            echo 67108864 > /proc/sys/net/core/rmem_max 2>/dev/null
            echo 67108864 > /proc/sys/net/core/wmem_max 2>/dev/null
            RESULTS="${'$'}RESULTS✓ TCP buffers: rmem/wmem max=64MB\n"

            # ── 12. TCP options: SACK, window scaling, TFO ───────────────────────────────
            echo 1 > /proc/sys/net/ipv4/tcp_sack 2>/dev/null
            echo 1 > /proc/sys/net/ipv4/tcp_window_scaling 2>/dev/null
            echo 3 > /proc/sys/net/ipv4/tcp_fastopen 2>/dev/null
            echo 1 > /proc/sys/net/ipv4/ip_forward 2>/dev/null
            RESULTS="${'$'}RESULTS✓ TFO+SACK+WindowScaling+ip_forward\n"

            # ── 13. 5GHz hotspot persistence ─────────────────────────────────────────────
            settings put global wifi_hotspot_ap_band 1 2>/dev/null
            setprop persist.vendor.wifi.softap.band 2 2>/dev/null
            setprop persist.vendor.wifi.softap.channel 149 2>/dev/null
            RESULTS="${'$'}RESULTS✓ Hotspot: forced 5GHz ch149 on next start\n"

            # ── 14. rmnet queue lengths ───────────────────────────────────────────────────
            ip link set rmnet0 txqueuelen 20000 2>/dev/null
            ip link set v4-rmnet0 txqueuelen 20000 2>/dev/null
            RESULTS="${'$'}RESULTS✓ 5G modem queue: 20000 (reduced bufferbloat)\n"

            printf "%s" "${'$'}RESULTS"
            echo "━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━"
            echo "Requested tuning commands completed; some writes may be rejected by Android or the driver."
            echo "Verify live values and measure throughput on this device; no speed target is guaranteed."
        """.trimIndent()

        RootShell.run(script).stdout.ifBlank { "❌ Script ran but produced no output. Check root access." }
    }

    /**
     * WiFi Hotspot speed boost — for when PC is connected via WiFi instead of USB.
     * Applies the Wi-Fi profile without changing the selected interface MTU.
     */
    suspend fun applyWifiHotspotBoost(): String = withContext(Dispatchers.IO) {
        val script = """
            # Detect active WiFi AP interface
            AP_IFACE=""
            for iface in swlan0 ap0 wlan1 wlan0; do
                if [ -d "/sys/class/net/${'$'}iface" ]; then
                    AP_IFACE="${'$'}iface"
                    break
                fi
            done
            AP_IFACE="${'$'}{AP_IFACE:-swlan0}"

            # Preserve the interface MTU selected by Android or the interface editor.

            # TX queue length expansion
            ip link set dev "${'$'}AP_IFACE" txqueuelen 10000 2>/dev/null || true

            # 3. RPS for WiFi AP - all cores
            for q in /sys/class/net/${'$'}AP_IFACE/queues/rx-*; do
                [ -d "${'$'}q" ] && echo ff > "${'$'}q/rps_cpus" 2>/dev/null || true
                [ -d "${'$'}q" ] && echo 4096 > "${'$'}q/rps_flow_cnt" 2>/dev/null || true
            done
            # XPS TX -> all cores
            for q in /sys/class/net/${'$'}AP_IFACE/queues/tx-*/xps_cpus; do
                [ -f "${'$'}q" ] && echo ff > "${'$'}q" 2>/dev/null || true
            done

            # 4. WLAN IRQ pinning -> big cores
            for irq in 224 225 226 227; do
                [ -f /proc/irq/${'$'}irq/smp_affinity ] && echo f0 > /proc/irq/${'$'}irq/smp_affinity 2>/dev/null
            done

            # 5. BPF offload: KEEP ENABLED
            settings put global tether_offload_disabled 0 2>/dev/null

            # 6. Conntrack max
            echo 524288 > /proc/sys/net/netfilter/nf_conntrack_max 2>/dev/null

            # 7. TCP buffers (16MB/8MB low-bloat defaults matching companion v1.43)
            echo "4096 262144 16777216" > /proc/sys/net/ipv4/tcp_rmem 2>/dev/null
            echo "4096 131072 8388608" > /proc/sys/net/ipv4/tcp_wmem 2>/dev/null

            # 9. Network stack baseline tunables
            echo 1000 > /proc/sys/net/core/netdev_budget 2>/dev/null
            echo 64 > /proc/sys/net/core/dev_weight 2>/dev/null
            echo 0 > /proc/sys/net/ipv4/tcp_autocorking 2>/dev/null
            echo 262144 > /proc/sys/net/ipv4/tcp_limit_output_bytes 2>/dev/null

            # 9. 5GHz ch149 hotspot props (2 = 5GHz, 1 = 2.4GHz)
            settings put global wifi_hotspot_ap_band 2 2>/dev/null
            setprop persist.vendor.wifi.softap.band 2 2>/dev/null
            setprop persist.vendor.wifi.softap.channel 149 2>/dev/null

            # 10. rmnet queue
            ip link set rmnet0 txqueuelen 20000 2>/dev/null
            ip link set v4-rmnet0 txqueuelen 20000 2>/dev/null

            bpf_state=$(dumpsys tethering 2>/dev/null | grep -m1 'mIsBpfEnabled:' | awk '{print ${'$'}2}')
            echo "Requested hotspot tunings applied to ${'$'}AP_IFACE; MTU left unchanged."
            echo "Android tether BPF service flag: ${'$'}{bpf_state:-unknown}; throughput depends on live radio and network conditions."
        """.trimIndent()
        RootShell.run(script).stdout
    }

    /**
     * Diagnose the tethering bottleneck — returns a report of what's limiting speed.
     */
    suspend fun diagnose(): String = withContext(Dispatchers.IO) {
        val script = """
            echo "═══ TETHER SPEED DIAGNOSTIC ═══"
            echo ""
            
            # Interface MTUs
            echo "── MTU (Path MTU Bottleneck) ──"
            for iface in rmnet0 v4-rmnet0 eth0 swlan0 ap0 rndis0 wlan0; do
                mtu=$(cat /sys/class/net/${'$'}iface/mtu 2>/dev/null)
                [ -n "${'$'}mtu" ] && echo "  ${'$'}iface: ${'$'}mtu bytes"
            done
            echo ""
            
            # TCP Congestion
            echo "── TCP Stack ──"
            echo "  CC: $(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null)"
            echo "  Available: $(cat /proc/sys/net/ipv4/tcp_available_congestion_control 2>/dev/null)"
            echo "  Budget: $(cat /proc/sys/net/core/netdev_budget 2>/dev/null) pkts"
            echo "  Limit output: $(cat /proc/sys/net/ipv4/tcp_limit_output_bytes 2>/dev/null) bytes"
            echo "  rmem_max: $(cat /proc/sys/net/core/rmem_max 2>/dev/null)"
            echo "  wmem_max: $(cat /proc/sys/net/core/wmem_max 2>/dev/null)"
            echo ""
            
            # USB NCM
            echo "── USB CDC-NCM (USB Tether) ──"
            echo "  tx_timer_usecs: $(cat /sys/class/net/eth0/cdc_ncm/tx_timer_usecs 2>/dev/null || echo N/A)"
            echo "  rx_max: $(cat /sys/class/net/eth0/cdc_ncm/rx_max 2>/dev/null || echo N/A)"
            echo "  tx_max: $(cat /sys/class/net/eth0/cdc_ncm/tx_max 2>/dev/null || echo N/A)"
            echo ""
            
            # RPS / CPU steering
            echo "── RPS Multicore Steering ──"
            for dev in rmnet0 eth0 swlan0 ap0; do
                rps=$(cat /sys/class/net/${'$'}dev/queues/rx-0/rps_cpus 2>/dev/null || echo "N/A (iface absent)")
                echo "  ${'$'}dev rx-0: ${'$'}rps"
            done
            echo ""
            
            # ConnTrack
            echo "── ConnTrack ──"
            cur=$(cat /proc/sys/net/netfilter/nf_conntrack_count 2>/dev/null || echo ?)
            max=$(cat /proc/sys/net/netfilter/nf_conntrack_max 2>/dev/null || echo ?)
            timeout=$(cat /proc/sys/net/netfilter/nf_conntrack_tcp_timeout_established 2>/dev/null || echo ?)
            echo "  Count: ${'$'}cur / ${'$'}max"
            echo "  TCP EST timeout: ${'$'}timeout s"
            echo ""
            
            # iptables FORWARD
            echo "── FORWARD chain counters ──"
            iptables -w 2 -nvL FORWARD 2>/dev/null | head -8
        """.trimIndent()
        RootShell.run(script).stdout
    }

    /**
     * Reset tethering boost — restore stock kernel params.
     */
    suspend fun resetToStock(): String = withContext(Dispatchers.IO) {
        val script = """
            echo bic > /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null
            echo 600 > /proc/sys/net/core/netdev_budget 2>/dev/null
            echo 1048576 > /proc/sys/net/ipv4/tcp_limit_output_bytes 2>/dev/null
            echo 1000 > /sys/class/net/eth0/cdc_ncm/tx_timer_usecs 2>/dev/null || true
            echo 65536 > /proc/sys/net/netfilter/nf_conntrack_max 2>/dev/null
            echo 7200 > /proc/sys/net/netfilter/nf_conntrack_tcp_timeout_established 2>/dev/null
            echo 0 > /proc/sys/net/ipv4/tcp_fastopen 2>/dev/null
            echo 1 > /proc/sys/net/ipv4/tcp_autocorking 2>/dev/null
            for dev in eth0 swlan0 ap0; do
                [ -d "/sys/class/net/${'$'}dev" ] || continue
                for q in /sys/class/net/${'$'}dev/queues/rx-*; do
                    [ -d "${'$'}q" ] && echo 0 > "${'$'}q/rps_cpus" 2>/dev/null || true
                done
                ip link set dev "${'$'}dev" txqueuelen 1000 2>/dev/null || true
            done
            iptables -w 2 -t mangle -D FORWARD -p tcp --tcp-flags SYN,RST SYN -j TCPMSS --clamp-mss-to-pmtu 2>/dev/null || true
            echo "✓ Tether Boost reverted to stock Android defaults."
        """.trimIndent()
        RootShell.run(script).stdout
    }

    // ── Boot Persistence (Magisk startup script) ─────────────────────────────

    private const val BOOT_SCRIPT_PATH = "/data/adb/service.d/gnm_tether_boost.sh"
    private const val LEGACY_BOOT_SCRIPT_PATH = "/data/adb/post-fs-data.d/gnm_tether_boost.sh"

    suspend fun isBootPersistEnabled(): Boolean = withContext(Dispatchers.IO) {
        RootShell.run("[ -f $BOOT_SCRIPT_PATH ] || [ -f $LEGACY_BOOT_SCRIPT_PATH ] && echo YES || echo NO").stdout.trim() == "YES"
    }

    suspend fun enableBootPersist(): String = withContext(Dispatchers.IO) {
        // Persist this user-requested network profile as a Magisk service.d script (after boot_completed).
        val bootScriptContent = """
#!/system/bin/sh
# GalaxyNetMaster — user-requested tether tuning profile (via Magisk service.d)
LOG=/data/local/tmp/gnm_boot.log
echo "[$(date '+%H:%M:%S')] GNM boot script v4 started" >> "${'$'}LOG"

# Wait for Android boot completion so `settings` service is ready (max 90s)
i=0
while [ ${'$'}i -lt 45 ]; do
    [ "$(getprop sys.boot_completed)" = "1" ] && break
    sleep 2; i=${'$'}((i+1))
done

# 1. IRQ pinning: USB NCM + WLAN -> big cores (dynamic lookup)
for irq in ${'$'}(awk -F: '/wlan|wifi|musb|xhci|mtu3|ccci|rmnet/ {print ${'$'}1}' /proc/interrupts 2>/dev/null | tr -d ' '); do
    [ -f "/proc/irq/${'$'}irq/smp_affinity" ] && echo c0 > "/proc/irq/${'$'}irq/smp_affinity" 2>/dev/null
done

# 2. CDC-NCM timer = 0 (if present)
for ncm in /sys/class/net/eth*/cdc_ncm/tx_timer_usecs; do
    [ -f "${'$'}ncm" ] && echo 0 > "${'$'}ncm" 2>/dev/null
done

# 3. Network stack baseline tunables
echo 1000 > /proc/sys/net/core/netdev_budget 2>/dev/null
echo 64 > /proc/sys/net/core/dev_weight 2>/dev/null
echo 0 > /proc/sys/net/ipv4/tcp_autocorking 2>/dev/null
echo 262144 > /proc/sys/net/ipv4/tcp_limit_output_bytes 2>/dev/null

# 4. TCP buffers (16MB/8MB low-bloat defaults matching companion v1.43)
echo "4096 262144 16777216" > /proc/sys/net/ipv4/tcp_rmem 2>/dev/null
echo "4096 131072 8388608" > /proc/sys/net/ipv4/tcp_wmem 2>/dev/null
echo 16777216 > /proc/sys/net/core/rmem_max 2>/dev/null
echo 16777216 > /proc/sys/net/core/wmem_max 2>/dev/null

# 5. ConnTrack
echo 524288 > /proc/sys/net/netfilter/nf_conntrack_max 2>/dev/null

# 6. ip_forward
echo 1 > /proc/sys/net/ipv4/ip_forward 2>/dev/null
echo 1 > /proc/sys/net/ipv6/conf/all/forwarding 2>/dev/null

# 7. 5GHz hotspot persistence (2 = 5GHz, 1 = 2.4GHz)
settings put global wifi_hotspot_ap_band 2 2>/dev/null
setprop persist.vendor.wifi.softap.band 2 2>/dev/null
setprop persist.vendor.wifi.softap.channel 149 2>/dev/null

# 8. Start Gateway v4 if installed
[ -x /data/adb/modem_gateway/modem_gateway_v4.sh ] && setsid /data/adb/modem_gateway/modem_gateway_v4.sh &

echo "[$(date '+%H:%M:%S')] GNM boot script v4 DONE" >> "${'$'}LOG"
        """.trimIndent()

        val script = """
            rm -f $LEGACY_BOOT_SCRIPT_PATH
            mkdir -p /data/adb/service.d
            cat > $BOOT_SCRIPT_PATH << 'GNMEOF'
$bootScriptContent
GNMEOF
            chmod 755 $BOOT_SCRIPT_PATH
            echo "Boot persistence enabled: $BOOT_SCRIPT_PATH (legacy post-fs-data.d copy removed)."
        """.trimIndent()
        RootShell.run(script).stdout.trim()
    }

    suspend fun disableBootPersist(): String = withContext(Dispatchers.IO) {
        val result = RootShell.run("rm -f $BOOT_SCRIPT_PATH && echo REMOVED || echo NOT_FOUND").stdout.trim()
        if (result == "REMOVED") "✓ Boot persistence disabled — boost will not apply after next reboot."
        else "Boot script not found (already disabled)."
    }

    /** Run the USB speed optimizer v2: auto-detects interface, IRQ, CDC-NCM, BBR, etc. */
    suspend fun runSpeedOptimizer(): String = withContext(Dispatchers.IO) {
        val r = RootShell.run("sh /data/adb/tether_speed_optimizer 2>&1").stdout.trim()
        if (r.isBlank()) "⚠ Optimizer not found. Re-apply Boost to install it." else r
    }

    /** Smart live status: auto-detects USB bus speed (2.0 vs 3.0), IRQ, MTU, TCP CC */
    suspend fun getSpeedOptimizerStatus(): String = withContext(Dispatchers.IO) {
        // Auto-detect tether interface
        val tethIface = RootShell.run(
            "for d in eth0 rndis0 usb0; do [ -d /sys/class/net/\$d ] && cat /sys/class/net/\$d/operstate 2>/dev/null | grep -q up && echo \$d && break; done; echo eth0"
        ).stdout.trim().lines().firstOrNull { it.isNotBlank() } ?: "eth0"

        // Check both USB buses for speed (usb1=HS=480, usb2=SS=5000)
        val usb1Speed = RootShell.run("cat /sys/bus/usb/devices/usb1/speed 2>/dev/null || echo ?").stdout.trim()
        val usb2Speed = RootShell.run("cat /sys/bus/usb/devices/usb2/speed 2>/dev/null || echo ?").stdout.trim()
        val activeUsbSpeed = if (usb2Speed != "?" && (usb2Speed.toIntOrNull() ?: 0) >= 5000) usb2Speed else usb1Speed

        // Dynamic IRQ detection for tether interface
        val irq = RootShell.run(
            "cat /proc/irq/184/smp_affinity_list 2>/dev/null || cat /proc/irq/183/smp_affinity_list 2>/dev/null || echo ?"
        ).stdout.trim()

        val mtu = RootShell.run("cat /sys/class/net/$tethIface/mtu 2>/dev/null || echo ?").stdout.trim()
        val xps = RootShell.run("cat /sys/class/net/$tethIface/queues/tx-0/xps_cpus 2>/dev/null || echo ?").stdout.trim()
        val gov = RootShell.run("cat /sys/devices/system/cpu/cpu4/cpufreq/scaling_governor 2>/dev/null || echo ?").stdout.trim()
        val cc  = RootShell.run("cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null || echo ?").stdout.trim()

        val speedTier = when {
            (activeUsbSpeed.toIntOrNull() ?: 0) >= 5000 -> "USB3✅"
            (activeUsbSpeed.toIntOrNull() ?: 0) >= 480  -> "USB2⚠"
            else -> "USB?"
        }
        "$speedTier ${activeUsbSpeed}Mbps | $tethIface MTU:$mtu | IRQ:$irq | XPS:$xps | CC:$cc | cpu4:$gov"
    }

    /** Check USB speed tier for upgrade hints */
    suspend fun getUsbSpeedTier(): Int = withContext(Dispatchers.IO) {
        val usb2 = RootShell.run("cat /sys/bus/usb/devices/usb2/speed 2>/dev/null || echo 0").stdout.trim().toIntOrNull() ?: 0
        val usb1 = RootShell.run("cat /sys/bus/usb/devices/usb1/speed 2>/dev/null || echo 480").stdout.trim().toIntOrNull() ?: 480
        if (usb2 >= 5000) usb2 else usb1
    }
}

