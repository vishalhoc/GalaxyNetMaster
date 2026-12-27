package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class KernelFeatureSnapshot(
    val kernelRelease: String = "Unknown",
    val rootContext: String = "Unknown",
    val configAvailable: Boolean = false,
    val dynamicFsyncValue: Int? = null,
    val dynamicFsyncWritable: Boolean = false,
    val currentCongestionControl: String = "Unknown",
    val availableCongestionControls: List<String> = emptyList(),
    val schedutilUpRateLimitUs: Int? = null,
    val schedutilDownRateLimitUs: Int? = null,
    val syslimiterForceDisable: Int? = null,
    val defaultQueueDiscipline: String = "Unknown",
    val qdiscs: Set<String> = emptySet(),
    val tetherBpfOffloadEnabled: Boolean? = null,
    val tetherOffloadErrorCount: Int = 0,
    val ipv4TtlTargetCompiled: Boolean = false,
    val ipv6HopLimitTargetCompiled: Boolean = false,
    val ipv4DefaultTtl: Int? = null,
    val ipv6HopLimit: Int? = null,
    val bridgeFilterIptables: Int? = null,
    val bridgeFilterIpv6tables: Int? = null,
    val bridgeFilterArptables: Int? = null,
    val usbRtl8152Compiled: Boolean = false,
    val usbAx88179Compiled: Boolean = false,
    val usbCdcNcmCompiled: Boolean = false,
    val usbRndisHostCompiled: Boolean = false,
    val usbMassStorageCompiled: Boolean = false,
    val usbConfigfsMassStorageCompiled: Boolean = false,
    val usbBicrVendorAvailable: Boolean = false,
    val usbCurrentConfig: String = "Unknown",
    val usbFreeLoopDevice: String = "",
    val usbLoop0BackingFile: String = "",
    val zramCompressor: String = "Unavailable",
    val zramDisksizeBytes: Long? = null,
    val wireguardCompiled: Boolean = false,
    val wireguardToolAvailable: Boolean = false,
    val ipvsCompiled: Boolean = false,
    val ipvsToolAvailable: Boolean = false,
    val tbfCompiled: Boolean = false,
    val canCompiled: Boolean = false,
    val vcanCompiled: Boolean = false,
    val canInterfaceCount: Int = 0,
    val canToolsAvailable: Boolean = false,
    val hidDriversCompiled: Boolean = false,
    val controllersDetected: Int = 0,
    val uvcCompiled: Boolean = false,
    val videoNodeCount: Int = 0,
    val dvbCompiled: Boolean = false,
    val dvbAdapterCount: Int = 0,
    val dvbToolsAvailable: Boolean = false,
    val usbSerialCompiled: Boolean = false,
    val usbSerialDeviceCount: Int = 0,
    val cifsCompiled: Boolean = false,
    val nfsCompiled: Boolean = false,
    val userNamespacesCompiled: Boolean = false,
    val ipcNamespacesCompiled: Boolean = false,
    val cgroupPidsCompiled: Boolean = false,
    val cgroupBandwidthCompiled: Boolean = false,
    val cgroupDeviceCompiled: Boolean = false,
    val cgroupFreezerCompiled: Boolean = false,
    val sysvipcCompiled: Boolean = false,
    val posixMqueueCompiled: Boolean = false,
    val bfqCompiled: Boolean = false,
    val armCryptoCompiled: Boolean = false,
    val kernelSuCompiled: Boolean = false,
    val kernelSuUserspaceAvailable: Boolean = false,
    // Kernel #7 Advanced Network Stack & Runtime Tuning
    val ipvsTcpCompiled: Boolean = false,
    val ipvsUdpCompiled: Boolean = false,
    val ipvsIpv6Compiled: Boolean = false,
    val bondingCompiled: Boolean = false,
    val fouCompiled: Boolean = false,
    val l2tpV3Compiled: Boolean = false,
    val ipv6SubtreesCompiled: Boolean = false,
    val srv6Compiled: Boolean = false,
    val tlsCompiled: Boolean = false,
    val nlmonCompiled: Boolean = false,
    val dropMonitorCompiled: Boolean = false,
    val rawDiagCompiled: Boolean = false,
    val conntrackTimestampCompiled: Boolean = false,
    val conntrackTimestampEnabled: Boolean? = null,
    val ethtoolAvailable: Boolean = false,
    val tcpNotsentLowat: Long? = null,
    val busyPollUs: Int? = null,
    val busyReadUs: Int? = null
)

object KernelFeatureManager {
    private const val FSYNC_PATH = "/sys/kernel/dyn_fsync/Dyn_fsync_active"

    suspend fun getSnapshot(): KernelFeatureSnapshot = withContext(Dispatchers.IO) {
        val script = """
            cfg_file=/data/local/tmp/gnm_kcfg_${'$'}${'$'}
            tether_file=/data/local/tmp/gnm_tether_${'$'}${'$'}
            trap 'rm -f "${'$'}cfg_file" "${'$'}tether_file"' EXIT
            zcat /proc/config.gz 2>/dev/null > "${'$'}cfg_file"
            has_config() {
                grep -q "^CONFIG_${'$'}1=y${'$'}" "${'$'}cfg_file" && echo 1 || echo 0
            }
            emit() { printf '%s|%s\n' "${'$'}1" "${'$'}2"; }
            count_video=0
            for node in /dev/video[0-9]*; do [ -e "${'$'}node" ] && count_video=${'$'}((count_video + 1)); done
            count_dvb=0
            for node in /dev/dvb/adapter*; do [ -e "${'$'}node" ] && count_dvb=${'$'}((count_dvb + 1)); done
            count_serial=0
            for node in /dev/ttyUSB[0-9]* /dev/ttyACM[0-9]*; do [ -e "${'$'}node" ] && count_serial=${'$'}((count_serial + 1)); done
            can_count=${'$'}(ip -o link show 2>/dev/null | grep -Ec '^[0-9]+: (v?can)[0-9]+([:@]|:)')
            controller_count=${'$'}(grep -iEc 'Name=.*(xbox|xpad|playstation|dualshock|nintendo)' /proc/bus/input/devices 2>/dev/null)
            dumpsys tethering 2>/dev/null > "${'$'}tether_file"
            tether_errors=${'$'}(grep -Ec 'OffloadHal.*ERROR (add|remove)Downstream' "${'$'}tether_file" || true)
            bpf_offload=unknown
            if grep -q 'mIsBpfEnabled: true' "${'$'}tether_file"; then bpf_offload=1
            elif grep -q 'mIsBpfEnabled: false' "${'$'}tether_file"; then bpf_offload=0
            fi
            root_context=${'$'}(id -Z 2>/dev/null || id)
            emit kernel "${'$'}(uname -r 2>/dev/null)"
            emit root_context "${'$'}root_context"
            emit config_available "${'$'}([ -s "${'$'}cfg_file" ] && echo 1 || echo 0)"
            emit fsync_value "${'$'}(cat $FSYNC_PATH 2>/dev/null)"
            emit fsync_writable "${'$'}([ -w $FSYNC_PATH ] && echo 1 || echo 0)"
            emit current_cc "${'$'}(cat /proc/sys/net/ipv4/tcp_congestion_control 2>/dev/null)"
            emit available_cc "${'$'}(cat /proc/sys/net/ipv4/tcp_available_congestion_control 2>/dev/null)"
            emit schedutil_up "${'$'}(cat /sys/devices/system/cpu/cpufreq/schedutil/up_rate_limit_us 2>/dev/null)"
            emit schedutil_down "${'$'}(cat /sys/devices/system/cpu/cpufreq/schedutil/down_rate_limit_us 2>/dev/null)"
            emit syslimiter "${'$'}(cat /proc/perfmgr/syslimiter/syslimiter_force_disable 2>/dev/null)"
            emit default_qdisc "${'$'}(cat /proc/sys/net/core/default_qdisc 2>/dev/null)"
            emit qdisc_fq "${'$'}(has_config NET_SCH_FQ)"
            emit qdisc_fq_codel "${'$'}(has_config NET_SCH_FQ_CODEL)"
            emit qdisc_cake "${'$'}(has_config NET_SCH_CAKE)"
            emit qdisc_pie "${'$'}(has_config NET_SCH_PIE)"
            emit qdisc_tbf "${'$'}(has_config NET_SCH_TBF)"
            emit qdisc_hfsc "${'$'}(has_config NET_SCH_HFSC)"
            emit qdisc_drr "${'$'}(has_config NET_SCH_DRR)"
            emit qdisc_qfq "${'$'}(has_config NET_SCH_QFQ)"
            emit qdisc_choke "${'$'}(has_config NET_SCH_CHOKE)"
            emit qdisc_sfb "${'$'}(has_config NET_SCH_SFB)"
            emit qdisc_dsmark "${'$'}(has_config NET_SCH_DSMARK)"
            emit qdisc_teql "${'$'}(has_config NET_SCH_TEQL)"
            emit tether_bpf "${'$'}bpf_offload"
            emit tether_errors "${'$'}{tether_errors:-0}"
            emit ttl_target "${'$'}(has_config IP_NF_TARGET_TTL)"
            emit hl_target "${'$'}(has_config IP6_NF_TARGET_HL)"
            emit ipv4_ttl "${'$'}(cat /proc/sys/net/ipv4/ip_default_ttl 2>/dev/null)"
            emit ipv6_hop "${'$'}(cat /proc/sys/net/ipv6/conf/all/hop_limit 2>/dev/null)"
            emit bridge_iptables "${'$'}(cat /proc/sys/net/bridge/bridge-nf-call-iptables 2>/dev/null)"
            emit bridge_ip6tables "${'$'}(cat /proc/sys/net/bridge/bridge-nf-call-ip6tables 2>/dev/null)"
            emit bridge_arptables "${'$'}(cat /proc/sys/net/bridge/bridge-nf-call-arptables 2>/dev/null)"
            emit usb_rtl8152 "${'$'}(has_config USB_RTL8152)"
            emit usb_ax88179 "${'$'}(has_config USB_NET_AX88179_178A)"
            emit usb_cdc_ncm "${'$'}(has_config USB_NET_CDC_NCM)"
            emit usb_rndis_host "${'$'}(has_config USB_NET_RNDIS_HOST)"
            emit usb_mass_storage "${'$'}(has_config USB_F_MASS_STORAGE)"
            emit usb_configfs_mass_storage "${'$'}(has_config USB_CONFIGFS_MASS_STORAGE)"
            if grep -Fq 'on property:sys.usb.config=bicr,adb' /vendor/etc/init/hw/init.mt6853.usb.rc 2>/dev/null; then emit usb_bicr 1; else emit usb_bicr 0; fi
            emit usb_config "${'$'}(getprop sys.usb.config)"
            emit usb_free_loop "${'$'}(losetup -f 2>/dev/null)"
            emit usb_loop0_backing "${'$'}(cat /sys/block/loop0/loop/backing_file 2>/dev/null)"
            emit zram_compressor "${'$'}(cat /sys/block/zram0/comp_algorithm 2>/dev/null)"
            emit zram_disksize "${'$'}(cat /sys/block/zram0/disksize 2>/dev/null)"
            emit wireguard "${'$'}(has_config WIREGUARD)"
            emit wg_tool "${'$'}(command -v wg >/dev/null 2>&1 && echo 1 || echo 0)"
            emit ipvs "${'$'}(has_config IP_VS)"
            emit ipvs_tool "${'$'}(command -v ipvsadm >/dev/null 2>&1 && echo 1 || echo 0)"
            emit tbf "${'$'}(has_config NET_SCH_TBF)"
            emit can "${'$'}(has_config CAN)"
            emit vcan "${'$'}(has_config CAN_VCAN)"
            emit can_interfaces "${'$'}{can_count:-0}"
            emit can_tools "${'$'}(command -v cansend >/dev/null 2>&1 && command -v candump >/dev/null 2>&1 && echo 1 || echo 0)"
            hid=0
            [ "${'$'}(has_config HID_SONY)" = 1 ] && hid=1
            [ "${'$'}(has_config HID_NINTENDO)" = 1 ] && hid=1
            [ "${'$'}(has_config JOYSTICK_XPAD)" = 1 ] && hid=1
            emit hid "${'$'}hid"
            emit controllers "${'$'}{controller_count:-0}"
            emit uvc "${'$'}(has_config USB_VIDEO_CLASS)"
            emit video_nodes "${'$'}count_video"
            dvb=0
            [ "${'$'}(has_config DVB_USB_V2)" = 1 ] && dvb=1
            [ "${'$'}(has_config DVB_USB)" = 1 ] && dvb=1
            emit dvb "${'$'}dvb"
            emit dvb_adapters "${'$'}count_dvb"
            if command -v rtl_test >/dev/null 2>&1 || command -v dvb-fe-tool >/dev/null 2>&1; then dvb_tools=1; else dvb_tools=0; fi
            emit dvb_tools "${'$'}dvb_tools"
            emit usb_serial "${'$'}(has_config USB_SERIAL)"
            emit serial_devices "${'$'}count_serial"
            emit cifs "${'$'}(has_config CIFS)"
            emit nfs "${'$'}(has_config NFS_FS)"
            emit user_ns "${'$'}(has_config USER_NS)"
            emit ipc_ns "${'$'}(has_config IPC_NS)"
            emit cgroup_pids "${'$'}(has_config CGROUP_PIDS)"
            emit cgroup_bandwidth "${'$'}(has_config CFS_BANDWIDTH)"
            emit cgroup_device "${'$'}(has_config CGROUP_DEVICE)"
            emit cgroup_freezer "${'$'}(has_config CGROUP_FREEZER)"
            emit sysvipc "${'$'}(has_config SYSVIPC)"
            emit posix_mqueue "${'$'}(has_config POSIX_MQUEUE)"
            emit bfq "${'$'}(has_config IOSCHED_BFQ)"
            emit crypto "${'$'}(has_config CRYPTO_AES_ARM64_CE)"
            emit ksu "${'$'}(has_config KSU)"
            if [ -x /data/adb/ksud ] || command -v ksud >/dev/null 2>&1; then ksu_userspace=1; else ksu_userspace=0; fi
            emit ksu_userspace "${'$'}ksu_userspace"
            emit ipvs_tcp "${'$'}(has_config IP_VS_PROTO_TCP)"
            emit ipvs_udp "${'$'}(has_config IP_VS_PROTO_UDP)"
            emit ipvs_ipv6 "${'$'}(has_config IP_VS_IPV6)"
            emit bonding "${'$'}(has_config BONDING)"
            emit fou "${'$'}(has_config NET_FOU)"
            emit l2tp_v3 "${'$'}(has_config L2TP_V3)"
            emit ipv6_subtrees "${'$'}(has_config IPV6_SUBTREES)"
            emit srv6 "${'$'}(has_config IPV6_SEG6_LWTUNNEL)"
            emit tls "${'$'}(has_config TLS)"
            emit nlmon "${'$'}(has_config NLMON)"
            emit drop_monitor "${'$'}(has_config NET_DROP_MONITOR)"
            emit raw_diag "${'$'}(has_config INET_RAW_DIAG)"
            emit ct_ts_cfg "${'$'}(has_config NF_CONNTRACK_TIMESTAMP)"
            emit ct_ts_val "${'$'}(cat /proc/sys/net/netfilter/nf_conntrack_timestamp 2>/dev/null)"
            if command -v ethtool >/dev/null 2>&1 || [ -x /debug_ramdisk/ethtool ]; then emit ethtool_tool 1; else emit ethtool_tool 0; fi
            emit tcp_notsent_lowat "${'$'}(cat /proc/sys/net/ipv4/tcp_notsent_lowat 2>/dev/null)"
            emit busy_poll "${'$'}(cat /proc/sys/net/core/busy_poll 2>/dev/null)"
            emit busy_read "${'$'}(cat /proc/sys/net/core/busy_read 2>/dev/null)"
        """.trimIndent()

        val result = RootShell.run(script, timeoutSecs = 25)
        val values = result.stdout.lineSequence().mapNotNull { line ->
            val separator = line.indexOf('|')
            if (separator <= 0) null else line.substring(0, separator) to line.substring(separator + 1).trim()
        }.toMap()
        fun flag(key: String) = values[key] == "1"
        fun count(key: String) = values[key]?.toIntOrNull() ?: 0
        KernelFeatureSnapshot(
            kernelRelease = values["kernel"].orEmpty().ifBlank { "Unavailable" },
            rootContext = values["root_context"].orEmpty().ifBlank { "Unavailable" },
            configAvailable = flag("config_available"),
            dynamicFsyncValue = values["fsync_value"]?.toIntOrNull(),
            dynamicFsyncWritable = flag("fsync_writable"),
            currentCongestionControl = values["current_cc"].orEmpty().ifBlank { "Unknown" },
            availableCongestionControls = values["available_cc"]?.split(Regex("\\s+"))?.filter { it.isNotBlank() }.orEmpty(),
            schedutilUpRateLimitUs = values["schedutil_up"]?.toIntOrNull(),
            schedutilDownRateLimitUs = values["schedutil_down"]?.toIntOrNull(),
            syslimiterForceDisable = values["syslimiter"]?.toIntOrNull(),
            defaultQueueDiscipline = values["default_qdisc"].orEmpty().ifBlank { "Unknown" },
            qdiscs = buildSet {
                if (flag("qdisc_fq")) add("fq")
                if (flag("qdisc_fq_codel")) add("fq_codel")
                if (flag("qdisc_cake")) add("cake")
                if (flag("qdisc_pie")) add("pie")
                if (flag("qdisc_tbf")) add("tbf")
                if (flag("qdisc_hfsc")) add("hfsc")
                if (flag("qdisc_drr")) add("drr")
                if (flag("qdisc_qfq")) add("qfq")
                if (flag("qdisc_choke")) add("choke")
                if (flag("qdisc_sfb")) add("sfb")
                if (flag("qdisc_dsmark")) add("dsmark")
                if (flag("qdisc_teql")) add("teql")
            },
            tetherBpfOffloadEnabled = when (values["tether_bpf"]) {
                "1" -> true
                "0" -> false
                else -> null
            },
            tetherOffloadErrorCount = count("tether_errors"),
            ipv4TtlTargetCompiled = flag("ttl_target"),
            ipv6HopLimitTargetCompiled = flag("hl_target"),
            ipv4DefaultTtl = values["ipv4_ttl"]?.toIntOrNull(),
            ipv6HopLimit = values["ipv6_hop"]?.toIntOrNull(),
            bridgeFilterIptables = values["bridge_iptables"]?.toIntOrNull(),
            bridgeFilterIpv6tables = values["bridge_ip6tables"]?.toIntOrNull(),
            bridgeFilterArptables = values["bridge_arptables"]?.toIntOrNull(),
            usbRtl8152Compiled = flag("usb_rtl8152"),
            usbAx88179Compiled = flag("usb_ax88179"),
            usbCdcNcmCompiled = flag("usb_cdc_ncm"),
            usbRndisHostCompiled = flag("usb_rndis_host"),
            usbMassStorageCompiled = flag("usb_mass_storage"),
            usbConfigfsMassStorageCompiled = flag("usb_configfs_mass_storage"),
            usbBicrVendorAvailable = flag("usb_bicr"),
            usbCurrentConfig = values["usb_config"].orEmpty().ifBlank { "Unknown" },
            usbFreeLoopDevice = values["usb_free_loop"].orEmpty(),
            usbLoop0BackingFile = values["usb_loop0_backing"].orEmpty(),
            zramCompressor = values["zram_compressor"].orEmpty().ifBlank { "Unavailable" },
            zramDisksizeBytes = values["zram_disksize"]?.toLongOrNull(),
            wireguardCompiled = flag("wireguard"),
            wireguardToolAvailable = flag("wg_tool"),
            ipvsCompiled = flag("ipvs"),
            ipvsToolAvailable = flag("ipvs_tool"),
            tbfCompiled = flag("tbf"),
            canCompiled = flag("can"),
            vcanCompiled = flag("vcan"),
            canInterfaceCount = count("can_interfaces"),
            canToolsAvailable = flag("can_tools"),
            hidDriversCompiled = flag("hid"),
            controllersDetected = count("controllers"),
            uvcCompiled = flag("uvc"),
            videoNodeCount = count("video_nodes"),
            dvbCompiled = flag("dvb"),
            dvbAdapterCount = count("dvb_adapters"),
            dvbToolsAvailable = flag("dvb_tools"),
            usbSerialCompiled = flag("usb_serial"),
            usbSerialDeviceCount = count("serial_devices"),
            cifsCompiled = flag("cifs"),
            nfsCompiled = flag("nfs"),
            userNamespacesCompiled = flag("user_ns"),
            ipcNamespacesCompiled = flag("ipc_ns"),
            cgroupPidsCompiled = flag("cgroup_pids"),
            cgroupBandwidthCompiled = flag("cgroup_bandwidth"),
            cgroupDeviceCompiled = flag("cgroup_device"),
            cgroupFreezerCompiled = flag("cgroup_freezer"),
            sysvipcCompiled = flag("sysvipc"),
            posixMqueueCompiled = flag("posix_mqueue"),
            bfqCompiled = flag("bfq"),
            armCryptoCompiled = flag("crypto"),
            kernelSuCompiled = flag("ksu"),
            kernelSuUserspaceAvailable = flag("ksu_userspace"),
            ipvsTcpCompiled = flag("ipvs_tcp"),
            ipvsUdpCompiled = flag("ipvs_udp"),
            ipvsIpv6Compiled = flag("ipvs_ipv6"),
            bondingCompiled = flag("bonding"),
            fouCompiled = flag("fou"),
            l2tpV3Compiled = flag("l2tp_v3"),
            ipv6SubtreesCompiled = flag("ipv6_subtrees"),
            srv6Compiled = flag("srv6"),
            tlsCompiled = flag("tls"),
            nlmonCompiled = flag("nlmon"),
            dropMonitorCompiled = flag("drop_monitor"),
            rawDiagCompiled = flag("raw_diag"),
            conntrackTimestampCompiled = flag("ct_ts_cfg"),
            conntrackTimestampEnabled = when (values["ct_ts_val"]) {
                "1" -> true
                "0" -> false
                else -> null
            },
            ethtoolAvailable = flag("ethtool_tool"),
            tcpNotsentLowat = values["tcp_notsent_lowat"]?.toLongOrNull(),
            busyPollUs = values["busy_poll"]?.toIntOrNull(),
            busyReadUs = values["busy_read"]?.toIntOrNull()
        )
    }

    suspend fun setDynamicFsync(enabled: Boolean): String = withContext(Dispatchers.IO) {
        val value = if (enabled) 1 else 0
        val result = RootShell.run(
            "[ -w '$FSYNC_PATH' ] || { echo 'Dynamic fsync control is not writable on this kernel.'; exit 2; }; printf '%s\\n' '$value' > '$FSYNC_PATH' || exit 3; actual=\$(cat '$FSYNC_PATH' 2>/dev/null); [ \"\$actual\" = '$value' ] || { echo 'Kernel did not retain the requested value.'; exit 4; }; echo \"Dynamic fsync is now \$actual.\""
        )
        result.output.ifBlank { if (result.success) "Dynamic fsync updated." else "Could not update dynamic fsync (exit ${result.exitCode})." }
    }

    suspend fun setTcpNotsentLowat(bytes: Long): String = withContext(Dispatchers.IO) {
        val clamped = bytes.coerceIn(16384L, 4294967295L)
        val result = RootShell.run(
            "mkdir -p /data/adb/galaxy_suite_companion && sysctl -w net.ipv4.tcp_notsent_lowat=$clamped && printf '%s\\n' '$clamped' > /data/adb/galaxy_suite_companion/tcp_notsent_lowat_override"
        )
        if (result.success) "tcp_notsent_lowat set to $clamped bytes (persisted)." else "Failed to set tcp_notsent_lowat: ${result.output}"
    }

    suspend fun setBusyPoll(usecs: Int): String = withContext(Dispatchers.IO) {
        val clamped = usecs.coerceIn(0, 500)
        val result = RootShell.run(
            "sysctl -w net.core.busy_poll=$clamped net.core.busy_read=$clamped"
        )
        if (result.success) "Busy poll/read set to $clamped µs." else "Failed to set busy_poll: ${result.output}"
    }

    suspend fun setConntrackTimestamp(enabled: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enabled) 1 else 0
        val result = RootShell.run(
            "[ -w /proc/sys/net/netfilter/nf_conntrack_timestamp ] || { echo 'Conntrack timestamp control unavailable on this kernel.'; exit 2; }; sysctl -w net.netfilter.nf_conntrack_timestamp=$v"
        )
        if (result.success) "nf_conntrack_timestamp set to $v." else result.output.ifBlank { "Failed to update nf_conntrack_timestamp." }
    }
}
