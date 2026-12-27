#!/system/bin/sh

MODE=${1:-start}
ETH_IF=${2:-eth0}
AP_IF=${3:-swlan0}
RELAY_BIN=/data/adb/modules/galaxy_suite_companion/system/bin/lan_discovery_relay
PID_FILE=/data/local/tmp/lan_discovery_relay.pid
LOCK_DIR=/data/local/tmp/gnm_lan_discovery_relay.lock

relay_matches() {
    pid=$1
    [ -r "/proc/$pid/cmdline" ] || return 1
    relay_exe=$(readlink "/proc/$pid/exe" 2>/dev/null)
    case "$relay_exe" in "$RELAY_BIN"|"$RELAY_BIN (deleted)") ;; *) return 1 ;; esac
    relay_args=$(tr '\000' ' ' < "/proc/$pid/cmdline" 2>/dev/null)
    case "$relay_args" in *"lan_discovery_relay $ETH_IF $AP_IF --source-preserving-v2"*) return 0 ;; esac
    return 1
}

stop_relays() {
    for cmdline in /proc/[0-9]*/cmdline; do
        [ -r "$cmdline" ] || continue
        pid=${cmdline#/proc/}
        pid=${pid%/cmdline}
        [ "$pid" = "$$" ] && continue
        relay_exe=$(readlink "/proc/$pid/exe" 2>/dev/null)
        case "$relay_exe" in "$RELAY_BIN"|"$RELAY_BIN (deleted)") ;; *) continue ;; esac
        relay_args=$(tr '\000' ' ' < "$cmdline" 2>/dev/null)
        case "$relay_args" in *"lan_discovery_relay "*"--source-preserving-v2"*) kill "$pid" 2>/dev/null || true ;; esac
    done
    rm -f "$PID_FILE"
}

if [ "$MODE" = stop ]; then
    stop_relays
    exit 0
fi

if [ "$MODE" != start ] || [ ! -x "$RELAY_BIN" ]; then
    echo "Discovery relay binary or mode is invalid." >&2
    exit 2
fi

attempt=0
while ! mkdir "$LOCK_DIR" 2>/dev/null; do
    owner=$(cat "$LOCK_DIR/pid" 2>/dev/null)
    case "$owner" in ''|*[!0-9]*) owner= ;; esac
    if [ -n "$owner" ] && ! kill -0 "$owner" 2>/dev/null; then
        rm -rf "$LOCK_DIR"
    elif [ -z "$owner" ] && [ "$attempt" -ge 20 ]; then
        rmdir "$LOCK_DIR" 2>/dev/null || true
    fi
    attempt=$((attempt + 1))
    if [ "$attempt" -ge 50 ]; then
        echo "Another relay start/stop is still in progress." >&2
        exit 1
    fi
    sleep 0.1
done

echo $$ > "$LOCK_DIR/pid"
trap 'rm -f "$LOCK_DIR/pid"; rmdir "$LOCK_DIR" 2>/dev/null || true' EXIT HUP INT TERM

keep_pid=
recorded_pid=$(cat "$PID_FILE" 2>/dev/null)
case "$recorded_pid" in ''|*[!0-9]*) recorded_pid= ;; esac
if [ -n "$recorded_pid" ] && relay_matches "$recorded_pid"; then
    keep_pid=$recorded_pid
fi

for cmdline in /proc/[0-9]*/cmdline; do
    [ -r "$cmdline" ] || continue
    pid=${cmdline#/proc/}
    pid=${pid%/cmdline}
    [ "$pid" = "$$" ] && continue
    relay_exe=$(readlink "/proc/$pid/exe" 2>/dev/null)
    case "$relay_exe" in "$RELAY_BIN"|"$RELAY_BIN (deleted)") ;; *) continue ;; esac
    relay_args=$(tr '\000' ' ' < "$cmdline" 2>/dev/null)
    case "$relay_args" in *"lan_discovery_relay $ETH_IF $AP_IF --source-preserving-v2"*) ;; *) kill "$pid" 2>/dev/null || true; continue ;; esac
    if [ -z "$keep_pid" ]; then
        keep_pid=$pid
    elif [ "$pid" != "$keep_pid" ]; then
        kill "$pid" 2>/dev/null || true
    fi
done

if [ -z "$keep_pid" ]; then
    nohup "$RELAY_BIN" "$ETH_IF" "$AP_IF" --source-preserving-v2 >/data/local/tmp/lan_discovery_relay.log 2>&1 </dev/null &
    keep_pid=$!
    echo "$keep_pid" > "$PID_FILE"
    sleep 0.2
    if ! relay_matches "$keep_pid"; then
        rm -f "$PID_FILE"
        echo "Discovery relay failed to start; inspect its log." >&2
        exit 1
    fi
else
    echo "$keep_pid" > "$PID_FILE"
fi

echo "Single discovery relay active on $ETH_IF <-> $AP_IF (PID $keep_pid)."
