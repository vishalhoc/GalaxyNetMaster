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
    val activeQdiscRndis: String = "Unknown",
    val activeQdiscRmnet: String = "Unknown",
    val rndisUp: Boolean = false,
    val rmnetUp: Boolean = false,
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
    val usbConfigfsNcmCompiled: Boolean = false,
    val usbFNcmCompiled: Boolean = false,
    val usbNcmFunctionPresent: Boolean = false,
    val usbRndisHostCompiled: Boolean = false,
    val usbMassStorageCompiled: Boolean = false,
    val usbConfigfsMassStorageCompiled: Boolean = false,
    val usbBicrVendorAvailable: Boolean = false,
    val usbCurrentConfig: String = "Unknown",
    val usbFreeLoopDevice: String = "",
    val usbLoop0BackingFile: String = "",
    val zramCompressor: String = "Unavailable",
    val zramDisksizeBytes: Long? = null,
    val vmSwappiness: Int? = null,
    val vmPageCluster: Int? = null,
    val vmVfsCachePressure: Int? = null,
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
    // Advanced Network Stack & Telemetry (Points 1, 2, 3)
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
    val tcAvailable: Boolean = false,
    val nftToolAvailable: Boolean = false,
    val dropwatchToolAvailable: Boolean = false,
    val bpftoolAvailable: Boolean = false,
    val ss7ToolAvailable: Boolean = false,
    val bridgeToolAvailable: Boolean = false,
    val ipsetToolAvailable: Boolean = false,
    val tcpNotsentLowat: Long? = null,
    val busyPollUs: Int? = null,
    val busyReadUs: Int? = null,
    // v45 / v46 Feature Flags
    val qdiscFqPieCompiled: Boolean = false,
    val qdiscPlugCompiled: Boolean = false,
    val actCtinfoCompiled: Boolean = false,
    val actConnmarkCompiled: Boolean = false,
    val actSkbmodCompiled: Boolean = false,
    val actVlanCompiled: Boolean = false,
    val clsFlowCompiled: Boolean = false,
    val clsRoute4Compiled: Boolean = false,
    val ematchMetaCompiled: Boolean = false,
    val ematchIpsetCompiled: Boolean = false,
    val xtConnbytesCompiled: Boolean = false,
    val xtRecentCompiled: Boolean = false,
    val xtCgroupCompiled: Boolean = false,
    val cgroupNetPrioCompiled: Boolean = false,
    val netL3MasterCompiled: Boolean = false,
    val netVrfCompiled: Boolean = false,
    val nfTablesCompiled: Boolean = false,
    val nftCtCompiled: Boolean = false,
    val nftCompatCompiled: Boolean = false,
    val bbr2Compiled: Boolean = false,
    // Live runtime toggle states
    val tcpEcn: Int? = null,
    val tcpSlowStartAfterIdle: Int? = null,
    val tcpTwReuse: Int? = null,
    val tcpFastOpen: Int? = null,
    val tcpMtuProbing: Int? = null,
    val tcpSynCookies: Int? = null,
    val ctinfoActiveRndis: Boolean = false,
    val ctinfoActiveRmnet: Boolean = false,
    val connbytesRuleActive: Boolean = false,
    val recentRuleActive: Boolean = false,
    // v47 BBRv1 & BBRv2 live runtime parameters
    val bbr1ParamsWritable: Boolean = false,
    val bbr1MinRttWinSec: Int? = null,
    val bbr1ProbeRttMs: Int? = null,
    val bbr1CwndMinTarget: Int? = null,
    val bbr1CwndGain: Int? = null,
    val bbr2ParamsWritable: Boolean = false,
    val bbr2EcnEnable: Boolean = false,
    val bbr2DrainToTarget: Boolean = false,
    val bbr2LossThresh: Int? = null,
    val bbr2Beta: Int? = null,
    val bbr2ProbeRttMs: Int? = null,
    val bbr2MinRttWinSec: Int? = null,
    // Ultra-Stable Multi-Client Gaming Profile
    val ultraStableProfileEnabled: Boolean = false,
    val rndisGso: Int? = null,
    val rndisTxDrops: Long? = null,
    val cdrxKeepAwakeMs: Int = 0,
    val cdrxGateway: String = ""
)

object KernelFeatureManager {
    private const val FSYNC_PATH = "/sys/kernel/dyn_fsync/Dyn_fsync_active"
    private const val PERSIST_DIR = "/data/adb/galaxy_suite_companion"
    private val SAFE_IFACE_REGEX = Regex("^[a-zA-Z0-9._-]+$")
    private val SAFE_CC_REGEX = Regex("^[a-z0-9_]+$")
    private val SUPPORTED_QDISCS = setOf(
        "fq_codel", "fq_pie", "cake", "fq", "pie", "codel", "sfq", "hfsc", "drr", "qfq", "pfifo_fast"
    )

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
            tc_bin=${'$'}(command -v tc 2>/dev/null || ([ -x /system/bin/tc ] && echo /system/bin/tc) || echo "")
            qdisc_of() {
                if [ -n "${'$'}tc_bin" ]; then
                    "${'$'}tc_bin" qdisc show dev "${'$'}1" 2>/dev/null | awk '/root/{print ${'$'}2; exit}'
                fi
            }
            ctinfo_on() {
                if [ -n "${'$'}tc_bin" ]; then
                    "${'$'}tc_bin" filter show dev "${'$'}1" ingress 2>/dev/null | grep -q 'ctinfo' && echo 1 || echo 0
                else
                    echo 0
                fi
            }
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
            emit tc_tool "${'$'}([ -n "${'$'}tc_bin" ] && echo 1 || echo 0)"
            emit nft_tool "${'$'}(command -v nft >/dev/null 2>&1 && echo 1 || echo 0)"
            emit dropwatch_tool "${'$'}(command -v dropwatch >/dev/null 2>&1 && echo 1 || echo 0)"
            emit bpftool_tool "${'$'}(command -v bpftool >/dev/null 2>&1 && echo 1 || echo 0)"
            emit ss7_tool "${'$'}(command -v ss7 >/dev/null 2>&1 && echo 1 || echo 0)"
            emit bridge_tool "${'$'}(command -v bridge >/dev/null 2>&1 && echo 1 || echo 0)"
            emit ipset_tool "${'$'}(command -v ipset >/dev/null 2>&1 && echo 1 || echo 0)"
            emit rndis_up "${'$'}(ip link show rndis0 2>/dev/null | grep -q 'state UP' && echo 1 || echo 0)"
            emit rmnet_up "${'$'}(ip link show rmnet0 2>/dev/null | grep -qE 'UP|UNKNOWN' && echo 1 || echo 0)"
            emit qdisc_rndis_cur "${'$'}(qdisc_of rndis0)"
            emit qdisc_rmnet_cur "${'$'}(qdisc_of rmnet0)"
            emit ctinfo_rndis "${'$'}(ctinfo_on rndis0)"
            emit ctinfo_rmnet "${'$'}(ctinfo_on rmnet0)"
            emit qdisc_fq "${'$'}(has_config NET_SCH_FQ)"
            emit qdisc_fq_codel "${'$'}(has_config NET_SCH_FQ_CODEL)"
            emit qdisc_fq_pie "${'$'}(has_config NET_SCH_FQ_PIE)"
            emit qdisc_cake "${'$'}(has_config NET_SCH_CAKE)"
            emit qdisc_pie "${'$'}(has_config NET_SCH_PIE)"
            emit qdisc_codel "${'$'}(has_config NET_SCH_CODEL)"
            emit qdisc_sfq "${'$'}(has_config NET_SCH_SFQ)"
            emit qdisc_tbf "${'$'}(has_config NET_SCH_TBF)"
            emit qdisc_hfsc "${'$'}(has_config NET_SCH_HFSC)"
            emit qdisc_drr "${'$'}(has_config NET_SCH_DRR)"
            emit qdisc_qfq "${'$'}(has_config NET_SCH_QFQ)"
            emit qdisc_plug "${'$'}(has_config NET_SCH_PLUG)"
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
            emit usb_cfgfs_ncm "${'$'}(has_config USB_CONFIGFS_NCM)"
            emit usb_f_ncm "${'$'}(has_config USB_F_NCM)"
            emit usb_ncm_fn "${'$'}(ls /config/usb_gadget/g1/functions/ 2>/dev/null | grep -q '^ncm\.' && echo 1 || echo 0)"
            emit usb_rndis_host "${'$'}(has_config USB_NET_RNDIS_HOST)"
            emit usb_mass_storage "${'$'}(has_config USB_F_MASS_STORAGE)"
            emit usb_configfs_mass_storage "${'$'}(has_config USB_CONFIGFS_MASS_STORAGE)"
            if grep -Fq 'on property:sys.usb.config=bicr,adb' /vendor/etc/init/hw/init.mt6853.usb.rc 2>/dev/null; then emit usb_bicr 1; else emit usb_bicr 0; fi
            emit usb_config "${'$'}(getprop sys.usb.config)"
            emit usb_free_loop "${'$'}(losetup -f 2>/dev/null)"
            emit usb_loop0_backing "${'$'}(cat /sys/block/loop0/loop/backing_file 2>/dev/null)"
            emit zram_compressor "${'$'}(cat /sys/block/zram0/comp_algorithm 2>/dev/null)"
            emit zram_disksize "${'$'}(cat /sys/block/zram0/disksize 2>/dev/null)"
            emit vm_swappiness "${'$'}(cat /proc/sys/vm/swappiness 2>/dev/null)"
            emit vm_page_cluster "${'$'}(cat /proc/sys/vm/page-cluster 2>/dev/null)"
            emit vm_vfs_cache "${'$'}(cat /proc/sys/vm/vfs_cache_pressure 2>/dev/null)"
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
            emit act_ctinfo "${'$'}(has_config NET_ACT_CTINFO)"
            emit act_connmark "${'$'}(has_config NET_ACT_CONNMARK)"
            emit act_skbmod "${'$'}(has_config NET_ACT_SKBMOD)"
            emit act_vlan "${'$'}(has_config NET_ACT_VLAN)"
            emit cls_flow "${'$'}(has_config NET_CLS_FLOW)"
            emit cls_route4 "${'$'}(has_config NET_CLS_ROUTE4)"
            emit ematch_meta "${'$'}(has_config NET_EMATCH_META)"
            emit ematch_ipset "${'$'}(has_config NET_EMATCH_IPSET)"
            emit xt_connbytes "${'$'}(has_config NETFILTER_XT_MATCH_CONNBYTES)"
            emit xt_recent "${'$'}(has_config NETFILTER_XT_MATCH_RECENT)"
            emit xt_cgroup "${'$'}(has_config NETFILTER_XT_MATCH_CGROUP)"
            emit cgroup_net_prio "${'$'}(has_config CGROUP_NET_PRIO)"
            emit l3_master "${'$'}(has_config NET_L3_MASTER_DEV)"
            emit net_vrf "${'$'}(has_config NET_VRF)"
            emit nf_tables "${'$'}(has_config NF_TABLES)"
            emit nft_ct "${'$'}(has_config NFT_CT)"
            emit nft_compat "${'$'}(has_config NFT_COMPAT)"
            emit bbr2 "${'$'}(has_config TCP_CONG_BBR2)"
            emit tcp_ecn "${'$'}(cat /proc/sys/net/ipv4/tcp_ecn 2>/dev/null)"
            emit tcp_ssai "${'$'}(cat /proc/sys/net/ipv4/tcp_slow_start_after_idle 2>/dev/null)"
            emit tcp_tw_reuse "${'$'}(cat /proc/sys/net/ipv4/tcp_tw_reuse 2>/dev/null)"
            emit tcp_fastopen "${'$'}(cat /proc/sys/net/ipv4/tcp_fastopen 2>/dev/null)"
            emit tcp_mtu_probing "${'$'}(cat /proc/sys/net/ipv4/tcp_mtu_probing 2>/dev/null)"
            emit tcp_syncookies "${'$'}(cat /proc/sys/net/ipv4/tcp_syncookies 2>/dev/null)"
            emit connbytes_on "${'$'}(iptables -t mangle -S POSTROUTING 2>/dev/null | grep -q 'GNM_BULK_CS1' && echo 1 || echo 0)"
            emit recent_on "${'$'}(iptables -S INPUT 2>/dev/null | grep -q 'GNM_FLOOD_GUARD' && echo 1 || echo 0)"
            emit bbr1_w "${'$'}([ -w /sys/module/tcp_bbr/parameters/min_rtt_win_sec ] && echo 1 || echo 0)"
            emit bbr1_min_rtt "${'$'}(cat /sys/module/tcp_bbr/parameters/min_rtt_win_sec 2>/dev/null)"
            emit bbr1_probe_rtt "${'$'}(cat /sys/module/tcp_bbr/parameters/probe_rtt_mode_ms 2>/dev/null)"
            emit bbr1_cwnd_min "${'$'}(cat /sys/module/tcp_bbr/parameters/cwnd_min_target 2>/dev/null)"
            emit bbr1_cwnd_gain "${'$'}(cat /sys/module/tcp_bbr/parameters/cwnd_gain 2>/dev/null)"
            emit bbr2_w "${'$'}([ -w /sys/module/tcp_bbr2/parameters/loss_thresh ] && echo 1 || echo 0)"
            emit bbr2_ecn "${'$'}(cat /sys/module/tcp_bbr2/parameters/ecn_enable 2>/dev/null)"
            emit bbr2_drain "${'$'}(cat /sys/module/tcp_bbr2/parameters/drain_to_target 2>/dev/null)"
            emit bbr2_loss "${'$'}(cat /sys/module/tcp_bbr2/parameters/loss_thresh 2>/dev/null)"
            emit bbr2_beta "${'$'}(cat /sys/module/tcp_bbr2/parameters/beta 2>/dev/null)"
            emit bbr2_probe_rtt "${'$'}(cat /sys/module/tcp_bbr2/parameters/probe_rtt_mode_ms 2>/dev/null)"
            emit bbr2_min_rtt "${'$'}(cat /sys/module/tcp_bbr2/parameters/min_rtt_win_sec 2>/dev/null)"
            emit ultra_profile "${'$'}([ -f $PERSIST_DIR/ultra_stable_profile ] && [ \"${'$'}(cat $PERSIST_DIR/ultra_stable_profile 2>/dev/null)\" = '1' ] && echo 1 || echo 0)"
            emit rndis_gso "${'$'}(cat /sys/module/u_ether/parameters/rndis_gso 2>/dev/null)"
            emit rndis_tx_drop "${'$'}(cat /sys/class/net/rndis0/statistics/tx_dropped 2>/dev/null)"
            emit cdrx_ms "${'$'}(cat $PERSIST_DIR/cdrx_keepawake_ms 2>/dev/null || echo 0)"
            emit cdrx_gw "${'$'}(ip route show dev rmnet0 2>/dev/null | awk '/proto kernel.*src/{print ${'$'}1}' | head -n 1 | sed 's|\.[0-9]*/.*|.1|')"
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
            activeQdiscRndis = values["qdisc_rndis_cur"].orEmpty().ifBlank { "n/a" },
            activeQdiscRmnet = values["qdisc_rmnet_cur"].orEmpty().ifBlank { "n/a" },
            rndisUp = flag("rndis_up"),
            rmnetUp = flag("rmnet_up"),
            qdiscs = buildSet {
                if (flag("qdisc_fq")) add("fq")
                if (flag("qdisc_fq_codel")) add("fq_codel")
                if (flag("qdisc_fq_pie")) add("fq_pie")
                if (flag("qdisc_cake")) add("cake")
                if (flag("qdisc_pie")) add("pie")
                if (flag("qdisc_codel")) add("codel")
                if (flag("qdisc_sfq")) add("sfq")
                if (flag("qdisc_tbf")) add("tbf")
                if (flag("qdisc_hfsc")) add("hfsc")
                if (flag("qdisc_drr")) add("drr")
                if (flag("qdisc_qfq")) add("qfq")
                if (flag("qdisc_plug")) add("plug")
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
            usbConfigfsNcmCompiled = flag("usb_cfgfs_ncm"),
            usbFNcmCompiled = flag("usb_f_ncm"),
            usbNcmFunctionPresent = flag("usb_ncm_fn"),
            usbRndisHostCompiled = flag("usb_rndis_host"),
            usbMassStorageCompiled = flag("usb_mass_storage"),
            usbConfigfsMassStorageCompiled = flag("usb_configfs_mass_storage"),
            usbBicrVendorAvailable = flag("usb_bicr"),
            usbCurrentConfig = values["usb_config"].orEmpty().ifBlank { "Unknown" },
            usbFreeLoopDevice = values["usb_free_loop"].orEmpty(),
            usbLoop0BackingFile = values["usb_loop0_backing"].orEmpty(),
            zramCompressor = values["zram_compressor"].orEmpty().ifBlank { "Unavailable" },
            zramDisksizeBytes = values["zram_disksize"]?.toLongOrNull(),
            vmSwappiness = values["vm_swappiness"]?.toIntOrNull(),
            vmPageCluster = values["vm_page_cluster"]?.toIntOrNull(),
            vmVfsCachePressure = values["vm_vfs_cache"]?.toIntOrNull(),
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
            tcAvailable = flag("tc_tool"),
            nftToolAvailable = flag("nft_tool"),
            dropwatchToolAvailable = flag("dropwatch_tool"),
            bpftoolAvailable = flag("bpftool_tool"),
            ss7ToolAvailable = flag("ss7_tool"),
            bridgeToolAvailable = flag("bridge_tool"),
            ipsetToolAvailable = flag("ipset_tool"),
            tcpNotsentLowat = values["tcp_notsent_lowat"]?.toLongOrNull(),
            busyPollUs = values["busy_poll"]?.toIntOrNull(),
            busyReadUs = values["busy_read"]?.toIntOrNull(),
            qdiscFqPieCompiled = flag("qdisc_fq_pie"),
            qdiscPlugCompiled = flag("qdisc_plug"),
            actCtinfoCompiled = flag("act_ctinfo"),
            actConnmarkCompiled = flag("act_connmark"),
            actSkbmodCompiled = flag("act_skbmod"),
            actVlanCompiled = flag("act_vlan"),
            clsFlowCompiled = flag("cls_flow"),
            clsRoute4Compiled = flag("cls_route4"),
            ematchMetaCompiled = flag("ematch_meta"),
            ematchIpsetCompiled = flag("ematch_ipset"),
            xtConnbytesCompiled = flag("xt_connbytes"),
            xtRecentCompiled = flag("xt_recent"),
            xtCgroupCompiled = flag("xt_cgroup"),
            cgroupNetPrioCompiled = flag("cgroup_net_prio"),
            netL3MasterCompiled = flag("l3_master"),
            netVrfCompiled = flag("net_vrf"),
            nfTablesCompiled = flag("nf_tables"),
            nftCtCompiled = flag("nft_ct"),
            nftCompatCompiled = flag("nft_compat"),
            bbr2Compiled = flag("bbr2"),
            tcpEcn = values["tcp_ecn"]?.toIntOrNull(),
            tcpSlowStartAfterIdle = values["tcp_ssai"]?.toIntOrNull(),
            tcpTwReuse = values["tcp_tw_reuse"]?.toIntOrNull(),
            tcpFastOpen = values["tcp_fastopen"]?.toIntOrNull(),
            tcpMtuProbing = values["tcp_mtu_probing"]?.toIntOrNull(),
            tcpSynCookies = values["tcp_syncookies"]?.toIntOrNull(),
            ctinfoActiveRndis = flag("ctinfo_rndis"),
            ctinfoActiveRmnet = flag("ctinfo_rmnet"),
            connbytesRuleActive = flag("connbytes_on"),
            recentRuleActive = flag("recent_on"),
            bbr1ParamsWritable = flag("bbr1_w"),
            bbr1MinRttWinSec = values["bbr1_min_rtt"]?.toIntOrNull(),
            bbr1ProbeRttMs = values["bbr1_probe_rtt"]?.toIntOrNull(),
            bbr1CwndMinTarget = values["bbr1_cwnd_min"]?.toIntOrNull(),
            bbr1CwndGain = values["bbr1_cwnd_gain"]?.toIntOrNull(),
            bbr2ParamsWritable = flag("bbr2_w"),
            bbr2EcnEnable = values["bbr2_ecn"].equals("Y", true) || values["bbr2_ecn"] == "1",
            bbr2DrainToTarget = values["bbr2_drain"].equals("Y", true) || values["bbr2_drain"] == "1",
            bbr2LossThresh = values["bbr2_loss"]?.toIntOrNull(),
            bbr2Beta = values["bbr2_beta"]?.toIntOrNull(),
            bbr2ProbeRttMs = values["bbr2_probe_rtt"]?.toIntOrNull(),
            bbr2MinRttWinSec = values["bbr2_min_rtt"]?.toIntOrNull(),
            ultraStableProfileEnabled = flag("ultra_profile"),
            rndisGso = values["rndis_gso"]?.toIntOrNull(),
            rndisTxDrops = values["rndis_tx_drop"]?.toLongOrNull(),
            cdrxKeepAwakeMs = values["cdrx_ms"]?.toIntOrNull() ?: 0,
            cdrxGateway = values["cdrx_gw"].orEmpty()
        )
    }

    suspend fun setCongestionControl(cc: String): String = withContext(Dispatchers.IO) {
        val clean = cc.trim().lowercase()
        if (!SAFE_CC_REGEX.matches(clean)) return@withContext "Invalid congestion control name: $cc"
        val res = RootShell.run(
            "grep -qw '$clean' /proc/sys/net/ipv4/tcp_available_congestion_control || { echo '$clean is not available on this kernel.'; exit 2; }; " +
                "mkdir -p '$PERSIST_DIR' && sysctl -w net.ipv4.tcp_congestion_control='$clean' && " +
                "printf '%s\\n' '$clean' > '$PERSIST_DIR/tcp_cc_override'"
        )
        if (res.success) "TCP congestion control switched to $clean (persisted)." else res.output.ifBlank { "Failed to switch TCP CC to $clean." }
    }

    suspend fun setBbrParam(module: String, param: String, value: String): String = withContext(Dispatchers.IO) {
        val allowedBbr1 = setOf("min_rtt_win_sec", "probe_rtt_mode_ms", "cwnd_min_target", "cwnd_gain", "high_gain", "drain_gain")
        val allowedBbr2 = setOf("ecn_enable", "drain_to_target", "loss_thresh", "beta", "probe_rtt_mode_ms", "min_rtt_win_sec")
        val ok = (module == "tcp_bbr" && param in allowedBbr1) || (module == "tcp_bbr2" && param in allowedBbr2)
        if (!ok) return@withContext "Blocked BBR param: $module/$param"
        val path = "/sys/module/$module/parameters/$param"
        val res = RootShell.run("[ -w '$path' ] || { echo '$path not writable (requires kernel v47 for BBRv1)'; exit 2; }; printf '%s\\n' '$value' > '$path' && echo \"$param=$(cat '$path')\"")
        if (res.success) "$module: ${res.output}" else res.output.ifBlank { "Failed writing $param" }
    }

    suspend fun applyBbrPreset(preset: String): String = withContext(Dispatchers.IO) {
        val cmd = when (preset) {
            "gaming" -> "for kv in tcp_bbr/min_rtt_win_sec=10 tcp_bbr/probe_rtt_mode_ms=25 tcp_bbr/cwnd_min_target=8 tcp_bbr2/min_rtt_win_sec=10 tcp_bbr2/probe_rtt_mode_ms=100 tcp_bbr2/loss_thresh=10 tcp_bbr2/ecn_enable=Y tcp_bbr2/drain_to_target=Y; do f=/sys/module/\${kv%=*}; f=\${f%/*}/parameters/\${f##*/}; [ -w \"\$f\" ] && printf '%s\\n' \"\${kv#*=}\" > \"\$f\"; done; echo 'Applied Low-Latency Cellular BBR preset.'"
            "throughput" -> "for kv in tcp_bbr/min_rtt_win_sec=25 tcp_bbr/probe_rtt_mode_ms=30 tcp_bbr/cwnd_min_target=16 tcp_bbr2/min_rtt_win_sec=20 tcp_bbr2/probe_rtt_mode_ms=200 tcp_bbr2/loss_thresh=5 tcp_bbr2/ecn_enable=N tcp_bbr2/drain_to_target=Y; do f=/sys/module/\${kv%=*}; f=\${f%/*}/parameters/\${f##*/}; [ -w \"\$f\" ] && printf '%s\\n' \"\${kv#*=}\" > \"\$f\"; done; echo 'Applied Max Throughput BBR preset.'"
            else -> return@withContext "Unknown BBR preset: $preset"
        }
        RootShell.run(cmd).output.ifBlank { "Preset $preset applied." }
    }

    suspend fun setGamingQosPipeline(enabled: Boolean): String = withContext(Dispatchers.IO) {
        val cmd = if (enabled) {
            """
            tc_bin=$(command -v tc 2>/dev/null || echo /system/bin/tc)
            iptables -t mangle -D POSTROUTING -m connbytes --connbytes 5242880 --connbytes-dir both --connbytes-mode bytes -j DSCP --set-dscp-class CS1 -m comment --comment GNM_BULK_CS1 2>/dev/null || true
            iptables -t mangle -A POSTROUTING -m connbytes --connbytes 5242880 --connbytes-dir both --connbytes-mode bytes -j DSCP --set-dscp-class CS1 -m comment --comment GNM_BULK_CS1
            if ip link show rndis0 2>/dev/null | grep -q 'state UP'; then
              "${'$'}tc_bin" qdisc replace dev rndis0 root cake diffserv4 rtt 30ms nat 2>/dev/null || "${'$'}tc_bin" qdisc replace dev rndis0 root fq_codel target 3ms interval 40ms quantum 1514 ecn
              "${'$'}tc_bin" qdisc replace dev rndis0 clsact 2>/dev/null || true
              "${'$'}tc_bin" filter del dev rndis0 ingress prio 10 2>/dev/null || true
              "${'$'}tc_bin" filter add dev rndis0 ingress prio 10 protocol ip matchall action ctinfo dscp 0xfc000000 0x02000000 2>/dev/null || true
            fi
            echo "Gaming QoS pipeline ENABLED (connbytes >5MB→CS1 + ctinfo + CAKE diffserv4)."
            """.trimIndent()
        } else {
            """
            tc_bin=$(command -v tc 2>/dev/null || echo /system/bin/tc)
            iptables -t mangle -D POSTROUTING -m connbytes --connbytes 5242880 --connbytes-dir both --connbytes-mode bytes -j DSCP --set-dscp-class CS1 -m comment --comment GNM_BULK_CS1 2>/dev/null || true
            "${'$'}tc_bin" filter del dev rndis0 ingress prio 10 2>/dev/null || true
            if ip link show rndis0 2>/dev/null | grep -q 'state UP'; then
              "${'$'}tc_bin" qdisc replace dev rndis0 root fq_codel target 3ms interval 40ms quantum 1514 ecn 2>/dev/null || true
            fi
            echo "Gaming QoS pipeline DISABLED (restored clean fq_codel)."
            """.trimIndent()
        }
        val res = RootShell.run(cmd)
        res.output.ifBlank { if (res.success) "Gaming QoS updated." else "Gaming QoS failed (exit ${res.exitCode})." }
    }

    suspend fun setVmProfile(gaming: Boolean): String = withContext(Dispatchers.IO) {
        val cmd = if (gaming) {
            "sysctl -w vm.swappiness=10 vm.page-cluster=0 vm.vfs_cache_pressure=20"
        } else {
            "sysctl -w vm.swappiness=60 vm.page-cluster=0 vm.vfs_cache_pressure=100"
        }
        val res = RootShell.run(cmd)
        if (res.success) "VM profile set to ${if (gaming) "Low-Jitter Gaming (10/0/20)" else "Android Balanced (60/0/100)"}." else res.output
    }

    suspend fun prepareUsbNcmFunction(): String = withContext(Dispatchers.IO) {
        val res = RootShell.run(
            "if [ -d /config/usb_gadget/g1/functions/ncm.gs0 ]; then echo 'ncm.gs0 already exists in configfs.'; " +
                "elif mkdir /config/usb_gadget/g1/functions/ncm.gs0 2>/dev/null; then echo 'Created /config/usb_gadget/g1/functions/ncm.gs0 (ADB/RNDIS untouched). Windows 11 UsbNcm switch requires init.usb.rc binding or manual symlink.'; " +
                "else echo 'Could not create ncm.gs0 in configfs (permission or vendor lock).'; fi"
        )
        res.output.ifBlank { "USB NCM probe completed." }
    }

    suspend fun runDiagnosticsReport(): String = withContext(Dispatchers.IO) {
        val res = RootShell.run(
            """
            tc_bin=$(command -v tc 2>/dev/null || echo /system/bin/tc)
            echo "Kernel: $(uname -r)"
            echo "BUG/Oops/Panic in live dmesg: $(dmesg | grep -cE 'BUG:|Oops:|Kernel panic' || true)"
            echo "eth_start_xmit spam: $(dmesg | grep -c 'eth_start_xmit' || true)"
            echo "pstore console-ramoops: $([ -r /sys/fs/pstore/console-ramoops ] && wc -c < /sys/fs/pstore/console-ramoops || echo 0) bytes"
            for i in rmnet0 rndis0 swlan0; do
              if ip link show "${'$'}i" >/dev/null 2>&1; then
                st=$("${'$'}tc_bin" -s qdisc show dev "${'$'}i" 2>/dev/null | head -n 2 | tr '\n' ' ')
                echo "${'$'}i: ${'$'}st"
              fi
            done
            """.trimIndent(),
            timeoutSecs = 15
        )
        res.output.ifBlank { "Diagnostics returned no output." }
    }

    suspend fun setDefaultQdisc(qdisc: String): String = withContext(Dispatchers.IO) {
        val clean = qdisc.trim().lowercase()
        if (clean !in SUPPORTED_QDISCS) return@withContext "Unsupported default qdisc: $qdisc"
        val res = RootShell.run(
            "mkdir -p '$PERSIST_DIR' && sysctl -w net.core.default_qdisc='$clean' && " +
                "printf '%s\\n' '$clean' > '$PERSIST_DIR/default_qdisc_override'"
        )
        if (res.success) "Default qdisc for new interfaces set to $clean." else res.output.ifBlank { "Failed to set default_qdisc=$clean." }
    }

    suspend fun setInterfaceQdisc(iface: String, qdisc: String): String = withContext(Dispatchers.IO) {
        if (!SAFE_IFACE_REGEX.matches(iface)) return@withContext "Invalid interface: $iface"
        val clean = qdisc.trim().lowercase()
        if (clean !in SUPPORTED_QDISCS) return@withContext "Unsupported qdisc: $qdisc"
        val args = when (clean) {
            "fq_codel" -> "fq_codel target 3ms interval 40ms quantum 1514 ecn"
            "fq_pie" -> "fq_pie target 15ms ecn"
            "cake" -> "cake diffserv4 rtt 30ms nat"
            else -> clean
        }
        val res = RootShell.run(
            "tc_bin=\$(command -v tc 2>/dev/null || echo /system/bin/tc); " +
                "[ -x \"\$tc_bin\" ] || { echo 'tc binary missing'; exit 2; }; " +
                "ip link show '$iface' >/dev/null 2>&1 || { echo 'Interface $iface not found'; exit 3; }; " +
                "\"\$tc_bin\" qdisc replace dev '$iface' root $args && " +
                "\"\$tc_bin\" qdisc show dev '$iface' | head -n 1"
        )
        if (res.success) "$iface qdisc → ${res.output.ifBlank { clean }}" else "Failed on $iface ($clean): ${res.output}"
    }

    suspend fun setCtinfoRestore(iface: String, enabled: Boolean): String = withContext(Dispatchers.IO) {
        if (!SAFE_IFACE_REGEX.matches(iface)) return@withContext "Invalid interface: $iface"
        val cmd = if (enabled) {
            "tc_bin=\$(command -v tc 2>/dev/null || echo /system/bin/tc); " +
                "\"\$tc_bin\" qdisc replace dev '$iface' clsact 2>/dev/null || true; " +
                "\"\$tc_bin\" filter del dev '$iface' ingress prio 10 2>/dev/null || true; " +
                "\"\$tc_bin\" filter add dev '$iface' ingress prio 10 protocol ip matchall action ctinfo dscp 0xfc000000 0x02000000"
        } else {
            "tc_bin=\$(command -v tc 2>/dev/null || echo /system/bin/tc); " +
                "\"\$tc_bin\" filter del dev '$iface' ingress prio 10 2>/dev/null || true"
        }
        val res = RootShell.run(cmd)
        if (res.success) "act_ctinfo DSCP restore ${if (enabled) "enabled" else "disabled"} on $iface."
        else "act_ctinfo failed on $iface: ${res.output}"
    }

    suspend fun setConnbytesBulkDeprioritize(enabled: Boolean): String = withContext(Dispatchers.IO) {
        val cmd = if (enabled) {
            "iptables -t mangle -D POSTROUTING -m connbytes --connbytes 5242880 --connbytes-dir both --connbytes-mode bytes -j DSCP --set-dscp-class CS1 -m comment --comment GNM_BULK_CS1 2>/dev/null || true; " +
                "iptables -t mangle -A POSTROUTING -m connbytes --connbytes 5242880 --connbytes-dir both --connbytes-mode bytes -j DSCP --set-dscp-class CS1 -m comment --comment GNM_BULK_CS1"
        } else {
            "iptables -t mangle -D POSTROUTING -m connbytes --connbytes 5242880 --connbytes-dir both --connbytes-mode bytes -j DSCP --set-dscp-class CS1 -m comment --comment GNM_BULK_CS1 2>/dev/null || true"
        }
        val res = RootShell.run(cmd)
        if (res.success) "connbytes bulk (>5 MB) DSCP CS1 deprioritization ${if (enabled) "enabled" else "disabled"}."
        else "Requires CONFIG_NETFILTER_XT_MATCH_CONNBYTES=y: ${res.output}"
    }

    suspend fun setRecentFloodGuard(enabled: Boolean): String = withContext(Dispatchers.IO) {
        val cmd = if (enabled) {
            "iptables -D INPUT -p tcp --syn -m recent --name GNM_FLOOD_GUARD --set 2>/dev/null || true; " +
                "iptables -D INPUT -p tcp --syn -m recent --name GNM_FLOOD_GUARD --update --seconds 10 --hitcount 60 -j DROP 2>/dev/null || true; " +
                "iptables -I INPUT 1 -p tcp --syn -m recent --name GNM_FLOOD_GUARD --update --seconds 10 --hitcount 60 -j DROP && " +
                "iptables -I INPUT 2 -p tcp --syn -m recent --name GNM_FLOOD_GUARD --set"
        } else {
            "iptables -D INPUT -p tcp --syn -m recent --name GNM_FLOOD_GUARD --update --seconds 10 --hitcount 60 -j DROP 2>/dev/null || true; " +
                "iptables -D INPUT -p tcp --syn -m recent --name GNM_FLOOD_GUARD --set 2>/dev/null || true"
        }
        val res = RootShell.run(cmd)
        if (res.success) "xt_recent SYN flood guard (60/10s) ${if (enabled) "enabled" else "disabled"}."
        else "Requires CONFIG_NETFILTER_XT_MATCH_RECENT=y: ${res.output}"
    }

    suspend fun setSysctlInt(key: String, value: Int, label: String): String = withContext(Dispatchers.IO) {
        val allowed = setOf(
            "net.ipv4.tcp_ecn",
            "net.ipv4.tcp_slow_start_after_idle",
            "net.ipv4.tcp_tw_reuse",
            "net.ipv4.tcp_fastopen",
            "net.ipv4.tcp_mtu_probing",
            "net.ipv4.tcp_syncookies"
        )
        if (key !in allowed) return@withContext "Blocked sysctl key: $key"
        val res = RootShell.run("sysctl -w $key=$value")
        if (res.success) "$label set to $value." else "Failed to set $key: ${res.output}"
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
            "mkdir -p $PERSIST_DIR && sysctl -w net.ipv4.tcp_notsent_lowat=$clamped && printf '%s\\n' '$clamped' > $PERSIST_DIR/tcp_notsent_lowat_override"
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

    suspend fun setUltraStableProfile(enabled: Boolean): String = withContext(Dispatchers.IO) {
        val cmd = if (enabled) {
            """
            mkdir -p $PERSIST_DIR
            tc_bin=$(command -v tc 2>/dev/null || echo /system/bin/tc)
            sysctl -w \
              net.ipv4.tcp_congestion_control=bbr2 \
              net.core.rmem_default=262144 \
              net.core.wmem_default=262144 \
              net.core.rmem_max=16777216 \
              net.core.wmem_max=16777216 \
              net.ipv4.tcp_rmem="4096 131072 16777216" \
              net.ipv4.tcp_wmem="4096 65536 8388608" \
              net.ipv4.tcp_limit_output_bytes=131072 \
              net.ipv4.tcp_notsent_lowat=65536 \
              net.ipv4.tcp_autocorking=0 \
              net.ipv4.tcp_slow_start_after_idle=0 \
              net.ipv4.tcp_ecn=2 \
              net.ipv4.tcp_fastopen=3 \
              net.ipv4.tcp_mtu_probing=1 \
              net.ipv4.tcp_tw_reuse=1 \
              net.core.netdev_max_backlog=4096 \
              net.core.netdev_budget=600 \
              net.core.netdev_budget_usecs=4000 \
              net.core.busy_poll=0 \
              net.core.busy_read=0 \
              net.netfilter.nf_conntrack_max=262144 \
              net.core.default_qdisc=fq_codel \
              vm.swappiness=10 \
              vm.page-cluster=0 \
              vm.vfs_cache_pressure=20 >/dev/null
            # Split IRQs to eliminate cross-IRQ contention (DPMAIF_AP->CPU7, musb-hdrc->CPU6, wlan0->CPU5)
            for irq in ${'$'}(awk -F: '/DPMAIF_AP/ {print ${'$'}1}' /proc/interrupts 2>/dev/null | tr -d ' '); do [ -w "/proc/irq/${'$'}irq/smp_affinity" ] && echo 80 > "/proc/irq/${'$'}irq/smp_affinity" 2>/dev/null || true; done
            for irq in ${'$'}(awk -F: '/musb-hdrc/ {print ${'$'}1}' /proc/interrupts 2>/dev/null | tr -d ' '); do [ -w "/proc/irq/${'$'}irq/smp_affinity" ] && echo 40 > "/proc/irq/${'$'}irq/smp_affinity" 2>/dev/null || true; done
            for irq in ${'$'}(awk -F: '/wlan0/ {print ${'$'}1}' /proc/interrupts 2>/dev/null | tr -d ' '); do [ -w "/proc/irq/${'$'}irq/smp_affinity" ] && echo 20 > "/proc/irq/${'$'}irq/smp_affinity" 2>/dev/null || true; done
            # Disable RPS cross-CPU spraying on single-queue rndis0 & rmnet0 (prevents TCP OFO reordering)
            for dev in rndis0 rmnet0; do for q in /sys/class/net/${'$'}dev/queues/rx-*/rps_cpus; do [ -w "${'$'}q" ] && echo 0 > "${'$'}q" 2>/dev/null || true; done; done
            for d in /sys/devices/system/cpu/cpufreq/schedutil /sys/devices/system/cpu/cpu*/cpufreq/schedutil; do [ -d "${'$'}d" ] && echo 500 > "${'$'}d/up_rate_limit_us" 2>/dev/null || true; done
            echo 10 > /sys/module/tcp_bbr2/parameters/min_rtt_win_sec 2>/dev/null || true
            echo 100 > /sys/module/tcp_bbr2/parameters/probe_rtt_mode_ms 2>/dev/null || true
            echo 10 > /sys/module/tcp_bbr2/parameters/loss_thresh 2>/dev/null || true
            echo Y > /sys/module/tcp_bbr2/parameters/ecn_enable 2>/dev/null || true
            echo Y > /sys/module/tcp_bbr2/parameters/drain_to_target 2>/dev/null || true
            echo 0 > /sys/module/u_ether/parameters/rndis_gso 2>/dev/null || true
            echo 8 > /sys/module/usb_f_rndis/parameters/rndis_dl_max_pkt_per_xfer 2>/dev/null || true
            echo 4 > /sys/module/usb_f_rndis/parameters/rndis_ul_max_pkt_per_xfer 2>/dev/null || true
            ip link set dev rndis0 txqueuelen 2000 2>/dev/null || true
            ip link set dev rmnet0 txqueuelen 2000 2>/dev/null || true
            ip link set dev swlan0 txqueuelen 2000 2>/dev/null || true
            iptables -t mangle -D POSTROUTING -m connbytes --connbytes 2097152 --connbytes-dir both --connbytes-mode bytes -j DSCP --set-dscp-class CS1 -m comment --comment GNM_ULTRA_CS1 2>/dev/null || true
            iptables -t mangle -A POSTROUTING -m connbytes --connbytes 2097152 --connbytes-dir both --connbytes-mode bytes -j DSCP --set-dscp-class CS1 -m comment --comment GNM_ULTRA_CS1
            if ip link show rmnet0 2>/dev/null | grep -q 'state UP'; then
              "${'$'}tc_bin" qdisc replace dev rmnet0 parent 1:1 fq_codel limit 1024 target 2ms interval 25ms ecn 2>/dev/null || true
              "${'$'}tc_bin" qdisc replace dev rmnet0 parent 1:2 fq_codel limit 1024 target 2ms interval 25ms ecn 2>/dev/null || true
            fi
            if ip link show rndis0 2>/dev/null | grep -q 'state UP'; then
              "${'$'}tc_bin" qdisc replace dev rndis0 clsact 2>/dev/null || true
              "${'$'}tc_bin" filter del dev rndis0 ingress prio 10 2>/dev/null || true
              "${'$'}tc_bin" filter add dev rndis0 ingress prio 10 protocol ip matchall action ctinfo dscp 0xfc000000 0x02000000 2>/dev/null || true
              "${'$'}tc_bin" qdisc replace dev rndis0 root fq_codel limit 1024 target 3ms interval 30ms quantum 1514 ecn 2>/dev/null || true
            fi
            printf '1\n' > $PERSIST_DIR/ultra_stable_profile
            printf 'bbr2\n' > $PERSIST_DIR/tcp_cc_override
            printf 'fq_codel\n' > $PERSIST_DIR/default_qdisc_override
            printf '65536\n' > $PERSIST_DIR/tcp_notsent_lowat_override
            printf 'dl_max_pkt=8\nul_max_pkt=4\nrndis_gso=0\ntx_wakeup_threshold=4\nqmult=64\n' > $PERSIST_DIR/rndis_tuning
            echo "Ultra-Stable Multi-Client Profile ENABLED (bbr2, 16M/8M, bp=0, split IRQ 80/40/20, rps=0, rmnet0 2ms/25ms ECN, rndis_gso=0)."
            """.trimIndent()
        } else {
            """
            tc_bin=$(command -v tc 2>/dev/null || echo /system/bin/tc)
            sysctl -w \
              net.ipv4.tcp_congestion_control=bbr \
              net.ipv4.tcp_rmem="2097152 6291456 16777216" \
              net.ipv4.tcp_wmem="512000 2097152 8388608" \
              net.ipv4.tcp_limit_output_bytes=262144 \
              net.ipv4.tcp_notsent_lowat=131072 \
              net.core.netdev_max_backlog=8192 \
              net.core.netdev_budget=1200 \
              net.core.netdev_budget_usecs=8000 \
              net.core.busy_poll=0 \
              net.core.busy_read=0 >/dev/null
            echo 1 > /sys/module/u_ether/parameters/rndis_gso 2>/dev/null || true
            echo 4 > /sys/module/usb_f_rndis/parameters/rndis_dl_max_pkt_per_xfer 2>/dev/null || true
            ip link set dev rndis0 txqueuelen 1000 2>/dev/null || true
            iptables -t mangle -D POSTROUTING -m connbytes --connbytes 2097152 --connbytes-dir both --connbytes-mode bytes -j DSCP --set-dscp-class CS1 -m comment --comment GNM_ULTRA_CS1 2>/dev/null || true
            "${'$'}tc_bin" filter del dev rndis0 ingress prio 10 2>/dev/null || true
            if ip link show rndis0 2>/dev/null | grep -q 'state UP'; then
              "${'$'}tc_bin" qdisc replace dev rndis0 root fq_codel target 3ms interval 40ms quantum 1514 ecn 2>/dev/null || true
            fi
            rm -f $PERSIST_DIR/ultra_stable_profile
            printf 'bbr\n' > $PERSIST_DIR/tcp_cc_override
            printf '131072\n' > $PERSIST_DIR/tcp_notsent_lowat_override
            printf 'dl_max_pkt=4\nul_max_pkt=4\nrndis_gso=1\ntx_wakeup_threshold=4\nqmult=64\n' > $PERSIST_DIR/rndis_tuning
            echo "Ultra-Stable Multi-Client Profile DISABLED (restored standard bbr + defaults)."
            """.trimIndent()
        }
        val res = RootShell.run(cmd, timeoutSecs = 20)
        res.output.ifBlank { if (res.success) "Profile updated." else "Profile update failed (exit ${res.exitCode})." }
    }

    suspend fun setCdrxKeepAwake(intervalMs: Int): String = withContext(Dispatchers.IO) {
        val ms = when (intervalMs) {
            in 20..100 -> intervalMs
            else -> 0
        }
        val script = """
            mkdir -p $PERSIST_DIR
            pid_file=$PERSIST_DIR/cdrx_keepawake.pid
            gw_file=$PERSIST_DIR/cdrx_keepawake.gw
            if [ -f "${'$'}pid_file" ]; then
                old_pid=${'$'}(cat "${'$'}pid_file" 2>/dev/null)
                [ -n "${'$'}old_pid" ] && kill "${'$'}old_pid" 2>/dev/null || true
                rm -f "${'$'}pid_file"
            fi
            if [ -f "${'$'}gw_file" ]; then
                old_gw=${'$'}(cat "${'$'}gw_file" 2>/dev/null)
                [ -n "${'$'}old_gw" ] && iptables -w 2 -t mangle -D OUTPUT -d "${'$'}old_gw" -p icmp -j ACCEPT 2>/dev/null || true
                rm -f "${'$'}gw_file"
            fi
            pkill -f 'ping -i 0\..* -s 0 -t 1 -q ' 2>/dev/null || true
            printf '%s\n' '$ms' > $PERSIST_DIR/cdrx_keepawake_ms
            if [ '$ms' -eq 0 ]; then
                echo "5G/LTE CDRX Anti-Sleep Pulse DISABLED."
            else
                gw=${'$'}(ip route show dev rmnet0 2>/dev/null | awk '/proto kernel.*src/{print ${'$'}1}' | head -n 1 | sed 's|\.[0-9]*/.*|.1|')
                if [ -z "${'$'}gw" ]; then
                    echo "Saved ${ms}ms CDRX pulse (waiting for rmnet0 carrier gateway)."
                else
                    iptables -w 2 -t mangle -C OUTPUT -d "${'$'}gw" -p icmp -j ACCEPT 2>/dev/null || iptables -w 2 -t mangle -I OUTPUT 1 -d "${'$'}gw" -p icmp -j ACCEPT 2>/dev/null || true
                    printf '%s\n' "${'$'}gw" > "${'$'}gw_file"
                    iv="0.0${ms}"
                    [ '$ms' -eq 100 ] && iv="0.10"
                    nohup ping -i "${'$'}iv" -s 0 -t 1 -q "${'$'}gw" >/dev/null 2>&1 </dev/null &
                    echo ${'$'}! > "${'$'}pid_file"
                    echo "✓ 5G/LTE CDRX Anti-Sleep Pulse ACTIVE (${ms}ms UL-only → ${'$'}gw, ~0 replies, zero external load)."
                fi
            fi
        """.trimIndent()
        val res = RootShell.run(script, timeoutSecs = 10)
        res.output.ifBlank { if (res.success) "CDRX pulse set to ${ms}ms." else "Failed (exit ${res.exitCode})." }
    }

    suspend fun setConntrackTimestamp(enabled: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enabled) 1 else 0
        val result = RootShell.run(
            "[ -w /proc/sys/net/netfilter/nf_conntrack_timestamp ] || { echo 'Conntrack timestamp control unavailable on this kernel.'; exit 2; }; sysctl -w net.netfilter.nf_conntrack_timestamp=$v"
        )
        if (result.success) "nf_conntrack_timestamp set to $v." else result.output.ifBlank { "Failed to update nf_conntrack_timestamp." }
    }
}
