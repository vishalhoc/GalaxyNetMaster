#!/system/bin/sh
export PATH="/system/bin:/system/xbin:$PATH"
IPT_BIN="/system/bin/iptables"
[ -x "$IPT_BIN" ] || IPT_BIN="$(command -v iptables 2>/dev/null)"

PORT=${1:-$(getprop service.adb.tcp.port 2>/dev/null)}
case "$PORT" in ''|*[!0-9]*) PORT=5555 ;; esac
if [ "$PORT" -lt 1024 ] || [ "$PORT" -gt 65535 ]; then
    echo "Invalid ADB TCP port: $PORT" >&2
    exit 2
fi

CHAIN=GNM_ADB_$PORT
"$IPT_BIN" -w 2 -N "$CHAIN" 2>/dev/null || true
"$IPT_BIN" -w 2 -C "$CHAIN" -p tcp --dport "$PORT" -j ACCEPT 2>/dev/null || "$IPT_BIN" -w 2 -A "$CHAIN" -p tcp --dport "$PORT" -j ACCEPT
"$IPT_BIN" -w 2 -C "$CHAIN" -j RETURN 2>/dev/null || "$IPT_BIN" -w 2 -A "$CHAIN" -j RETURN
while "$IPT_BIN" -w 2 -D INPUT -p tcp --dport "$PORT" -j ACCEPT 2>/dev/null; do :; done

for net_path in /sys/class/net/*; do
    [ -e "$net_path" ] || continue
    iface=${net_path##*/}
    case "$iface" in eth*|swlan*|ap*|wlan*|rndis[0-9]*|usb[0-9]*) ;; *) continue ;; esac
    while "$IPT_BIN" -w 2 -D INPUT -i "$iface" -p tcp --dport "$PORT" -j ACCEPT 2>/dev/null; do :; done
    if [ "$iface" = eth0 ] && [ -f /data/adb/galaxy_suite_companion/adb_ethernet.disabled ]; then
        while "$IPT_BIN" -w 2 -D INPUT -i eth0 -j "$CHAIN" 2>/dev/null; do :; done
        continue
    fi
    "$IPT_BIN" -w 2 -C INPUT -i "$iface" -j "$CHAIN" 2>/dev/null || "$IPT_BIN" -w 2 -I INPUT 1 -i "$iface" -j "$CHAIN"
done

echo "Configured ADB port $PORT on active Wi-Fi, hotspot, Ethernet, and USB/RNDIS interfaces without flushing unrelated firewall rules."
