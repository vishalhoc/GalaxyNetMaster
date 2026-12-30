#!/system/bin/sh
# Persistent GalaxyNetMaster Kernel/CPU/VM/UFS tuning
# 1. Unlock MTK PPM userlimit_min_cpu_freq (fixes 2.0 GHz idle lock & 47C heat)
[ -w /proc/ppm/policy/userlimit_min_cpu_freq ] && echo "0 -1" > /proc/ppm/policy/userlimit_min_cpu_freq 2>/dev/null || true
[ -w /proc/ppm/policy/userlimit_min_cpu_freq ] && echo "1 -1" > /proc/ppm/policy/userlimit_min_cpu_freq 2>/dev/null || true
# 2. Smooth 8 GB RAM VM/dirty-page thresholds (prevents direct-reclaim & writeback stalls)
[ -w /proc/sys/vm/min_free_kbytes ] && echo 32768 > /proc/sys/vm/min_free_kbytes 2>/dev/null || true
[ -w /proc/sys/vm/dirty_ratio ] && echo 12 > /proc/sys/vm/dirty_ratio 2>/dev/null || true
[ -w /proc/sys/vm/dirty_background_ratio ] && echo 4 > /proc/sys/vm/dirty_background_ratio 2>/dev/null || true
# 3. Disable per-bio iostats accounting overhead on UFS block devices
for b in sda sdb sdc; do
  [ -w /sys/block/$b/queue/iostats ] && echo 0 > /sys/block/$b/queue/iostats 2>/dev/null || true
done
# 4. Realtime/music/streaming UDP & netdev buffering (prevents socket/ring drops under bursts)
sysctl -w net.core.netdev_max_backlog=8192 >/dev/null 2>&1 || true
sysctl -w net.core.netdev_budget=300 >/dev/null 2>&1 || true
sysctl -w net.core.netdev_budget_usecs=2000 >/dev/null 2>&1 || true
sysctl -w net.core.rmem_default=524288 >/dev/null 2>&1 || true
sysctl -w net.core.wmem_default=524288 >/dev/null 2>&1 || true
sysctl -w net.ipv4.udp_rmem_min=65536 >/dev/null 2>&1 || true
sysctl -w net.ipv4.udp_wmem_min=65536 >/dev/null 2>&1 || true
sysctl -w net.ipv4.tcp_notsent_lowat=32768 >/dev/null 2>&1 || true
sysctl -w net.ipv4.tcp_autocorking=0 >/dev/null 2>&1 || true
sysctl -w net.ipv4.tcp_slow_start_after_idle=0 >/dev/null 2>&1 || true
# 5. Keep WebSockets, persistent TCP APIs, and UDP/QUIC/VoIP streams alive (never killed prematurely)
sysctl -w net.netfilter.nf_conntrack_tcp_timeout_established=86400 >/dev/null 2>&1 || true
sysctl -w net.netfilter.nf_conntrack_tcp_be_liberal=1 >/dev/null 2>&1 || true
sysctl -w net.netfilter.nf_conntrack_udp_timeout=60 >/dev/null 2>&1 || true
sysctl -w net.netfilter.nf_conntrack_udp_timeout_stream=600 >/dev/null 2>&1 || true
sysctl -w net.netfilter.nf_conntrack_generic_timeout=600 >/dev/null 2>&1 || true
sysctl -w net.ipv4.tcp_keepalive_time=45 >/dev/null 2>&1 || true
sysctl -w net.ipv4.tcp_keepalive_intvl=15 >/dev/null 2>&1 || true
sysctl -w net.ipv4.tcp_keepalive_probes=6 >/dev/null 2>&1 || true
sysctl -w net.ipv4.ip_local_port_range="10240 65535" >/dev/null 2>&1 || true
# 6. Keep timers off busy USB (cpu6) and modem DPMAIF (cpu7) IRQ cores
sysctl -w kernel.timer_migration=0 >/dev/null 2>&1 || true
exit 0
