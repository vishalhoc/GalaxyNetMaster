#!/system/bin/sh
# Persistent GalaxyNetMaster Wi-Fi tuning (safe, non-destructive)
# Isolates wlan0 IRQ/threads on CPUs 4-5 (away from DPMAIF=CPU7 and USB=CPU6)
[ -w /proc/irq/224/smp_affinity_list ] && echo 5 > /proc/irq/224/smp_affinity_list 2>/dev/null || true
for nm in main_thread hif_thread rx_thread; do
  p=$(ps -A | awk -v n="[$nm]" '$NF==n {print $2; exit}')
  [ -n "$p" ] && taskset -p 30 "$p" >/dev/null 2>&1 || true
done
# Note: autoPerfCfg ForceEnable:1 caused Wake cmd overflow (112x); leave default dynamic!
[ -w /proc/net/wlan/autoPerfCfg ] && echo "ForceEnable:0" > /proc/net/wlan/autoPerfCfg 2>/dev/null || true
# Silence verbose WLAN INFO/STATE/EVENT dmesg spam (keep ERROR+WARN only = 0x03)
[ -w /proc/net/wlan/dbgLevel ] && echo "0xff:0x03" > /proc/net/wlan/dbgLevel 2>/dev/null || true
for iface in wlan0 swlan0; do
  if [ -d "/sys/class/net/$iface" ]; then
    ip link set dev "$iface" txqueuelen 2500 2>/dev/null || true
    [ -w "/sys/class/net/$iface/queues/rx-0/rps_cpus" ] && echo fc > "/sys/class/net/$iface/queues/rx-0/rps_cpus" 2>/dev/null || true
    [ -w "/sys/class/net/$iface/queues/rx-0/rps_flow_cnt" ] && echo 4096 > "/sys/class/net/$iface/queues/rx-0/rps_flow_cnt" 2>/dev/null || true
    [ -w "/sys/class/net/$iface/queues/tx-0/xps_cpus" ] && echo 3f > "/sys/class/net/$iface/queues/tx-0/xps_cpus" 2>/dev/null || true
  fi
done
command -v iw >/dev/null 2>&1 && {
  iw dev wlan0 set power_save off 2>/dev/null || true
  iw dev swlan0 set power_save off 2>/dev/null || true
}
exit 0
