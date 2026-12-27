package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class IpcStatus(
    val configIpcNs: Boolean = false,
    val devShmMounted: Boolean = false,
    val devMqueueMounted: Boolean = false,
    val cgroupsDevicesMounted: Boolean = false,
    val cgroupsFreezerMounted: Boolean = false,
    val maxUserWatches: Int = 0,
    val maxUserInstances: Int = 0,
    val ipForward: Boolean = false,
    val droidspacesAvailable: Boolean = false
)

object IpcNamespaceManager {

    suspend fun getStatus(): IpcStatus = withContext(Dispatchers.IO) {
        val cfgIpc = RootShell.run("zcat /proc/config.gz 2>/dev/null | grep 'CONFIG_IPC_NS=y'").stdout.isNotBlank() ||
                     RootShell.run("gunzip -c /proc/config.gz 2>/dev/null | grep 'CONFIG_IPC_NS=y'").stdout.isNotBlank()

        val shmMount = RootShell.run("mount | grep ' /dev/shm '").stdout.isNotBlank()
        val mqueueMount = RootShell.run("mount | grep ' /dev/mqueue '").stdout.isNotBlank()

        val devCg = RootShell.run("mount | grep '/sys/fs/cgroup/devices'").stdout.isNotBlank()
        val frzCg = RootShell.run("mount | grep '/sys/fs/cgroup/freezer'").stdout.isNotBlank()

        val watches = RootShell.run("cat /proc/sys/fs/inotify/max_user_watches 2>/dev/null").stdout.trim().toIntOrNull() ?: 0
        val instances = RootShell.run("cat /proc/sys/fs/inotify/max_user_instances 2>/dev/null").stdout.trim().toIntOrNull() ?: 0

        val ipFwd = RootShell.run("cat /proc/sys/net/ipv4/ip_forward 2>/dev/null").stdout.trim() == "1"
        val droidspaces = RootShell.run("which droidspaces || [ -x /data/local/Droidspaces/bin/droidspaces ] || [ -x /data/adb/modules/galaxy_suite_companion/system/bin/droidspaces ] || [ -x /data/adb/modules/galaxy-ipc-namespace/system/bin/droidspaces ] || [ -x /system/bin/droidspaces ]").success

        IpcStatus(
            configIpcNs = cfgIpc,
            devShmMounted = shmMount,
            devMqueueMounted = mqueueMount,
            cgroupsDevicesMounted = devCg,
            cgroupsFreezerMounted = frzCg,
            maxUserWatches = watches,
            maxUserInstances = instances,
            ipForward = ipFwd,
            droidspacesAvailable = droidspaces
        )
    }

    suspend fun runSelfTest(): String = withContext(Dispatchers.IO) {
        val cmd = """
            echo "=== Kernel IPC & Container Subsystem Diagnostic ==="
            if zcat /proc/config.gz 2>/dev/null | grep -q 'CONFIG_IPC_NS=y'; then
                echo "✓ Kernel IPC Namespaces (CONFIG_IPC_NS): BUILT-IN ACTIVE"
            else
                echo "✗ Kernel IPC Namespaces (CONFIG_IPC_NS): NOT DETECTED in /proc/config.gz"
            fi

            if mount | grep -q " /dev/shm "; then
                echo "✓ POSIX Shared Memory (/dev/shm): MOUNTED"
            else
                echo "✗ /dev/shm: NOT MOUNTED"
            fi

            if mount | grep -q " /dev/mqueue "; then
                echo "✓ POSIX Message Queue (/dev/mqueue): MOUNTED"
            else
                echo "✗ /dev/mqueue: NOT MOUNTED"
            fi

            if mount | grep -q "/sys/fs/cgroup/devices"; then
                echo "✓ Container CGroups (devices): MOUNTED"
            else
                echo "✗ cgroup/devices: NOT MOUNTED"
            fi

            if mount | grep -q "/sys/fs/cgroup/freezer"; then
                echo "✓ Container CGroups (freezer): MOUNTED"
            else
                echo "✗ cgroup/freezer: NOT MOUNTED"
            fi

            watches=${'$'}(cat /proc/sys/fs/inotify/max_user_watches 2>/dev/null)
            echo "• Inotify Max User Watches: ${'$'}{watches:-unknown} (Target: 1048576)"

            fwd=${'$'}(cat /proc/sys/net/ipv4/ip_forward 2>/dev/null)
            [ "${'$'}fwd" = "1" ] && echo "✓ IP Forwarding: ACTIVE" || echo "✗ IP Forwarding: DISABLED"

            if [ -x /data/local/Droidspaces/bin/droidspaces ]; then
                echo "✓ Droidspaces Engine: READY (/data/local/Droidspaces/bin/droidspaces)"
                /data/local/Droidspaces/bin/droidspaces check 2>&1 | grep -E 'MUST HAVE|RECOMMENDED|requirements_met' || true
            elif which droidspaces >/dev/null 2>&1; then
                echo "✓ Droidspaces Engine: READY (${'$'}(which droidspaces))"
            else
                echo "✗ Droidspaces Engine: NOT FOUND"
            fi
            echo "=== Subsystem Diagnostic Finished ==="
        """.trimIndent()
        RootShell.run(cmd).stdout
    }

    // Retained for backward compatibility
    suspend fun mountIpcFilesystems(): String = runSelfTest()
    suspend fun mountCgroups(): String = runSelfTest()
    suspend fun unmountIpcFilesystems(): String = "Kernel-integrated IPC filesystem mounts are managed automatically by boot init."
}
