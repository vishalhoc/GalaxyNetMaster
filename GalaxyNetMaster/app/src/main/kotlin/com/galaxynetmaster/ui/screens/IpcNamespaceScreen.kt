package com.galaxynetmaster.ui.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.galaxynetmaster.IpcNamespaceManager
import com.galaxynetmaster.IpcStatus
import com.galaxynetmaster.ui.components.*
import com.galaxynetmaster.ui.theme.*
import kotlinx.coroutines.launch

@Composable
fun IpcNamespaceScreen() {
    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf(IpcStatus()) }
    var loading by remember { mutableStateOf(true) }
    var testRunning by remember { mutableStateOf(false) }
    var actionMsg by remember { mutableStateOf("") }

    val reload = {
        scope.launch {
            loading = true
            status = IpcNamespaceManager.getStatus()
            loading = false
        }
    }

    LaunchedEffect(Unit) {
        reload()
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        val allReady = status.configIpcNs && status.devShmMounted && status.devMqueueMounted &&
            status.cgroupsDevicesMounted && status.cgroupsFreezerMounted
        // Status Card
        SectionCard(
            title = "🐧 Kernel IPC & Linux Container Subsystem",
            badge = {
                StatusPill(
                    label = when {
                        loading -> "CHECKING"
                        allReady -> "ALL ACTIVE"
                        else -> "PARTIAL"
                    },
                    active = allReady,
                    activeColor = Success
                )
            }
        ) {
            Text(
                "Live status of Linux IPC namespace isolation (CONFIG_IPC_NS), POSIX shared memory (/dev/shm), message queues (/dev/mqueue), and container cgroups detected on this device.",
                style = MaterialTheme.typography.bodySmall,
                color = TextSecondary
            )
            Spacer(Modifier.height(10.dp))

            InfoRow("CONFIG_IPC_NS Support", if (status.configIpcNs) "BUILT-IN (Active)" else "NOT DETECTED", valueColor = if (status.configIpcNs) Success else Warning)
            InfoRow("/dev/shm (POSIX Shared Memory)", if (status.devShmMounted) "MOUNTED" else "NOT MOUNTED", valueColor = if (status.devShmMounted) Success else Warning)
            InfoRow("/dev/mqueue (Message Queues)", if (status.devMqueueMounted) "MOUNTED" else "NOT MOUNTED", valueColor = if (status.devMqueueMounted) Success else Warning)
            InfoRow("cgroup/devices Controller", if (status.cgroupsDevicesMounted) "MOUNTED" else "NOT MOUNTED", valueColor = if (status.cgroupsDevicesMounted) Success else Warning)
            InfoRow("cgroup/freezer Controller", if (status.cgroupsFreezerMounted) "MOUNTED" else "NOT MOUNTED", valueColor = if (status.cgroupsFreezerMounted) Success else Warning)
            InfoRow("Inotify Max User Watches", "${status.maxUserWatches} (Target: 1048576)", valueColor = if (status.maxUserWatches >= 65536) Success else Warning)
            InfoRow("Inotify Max User Instances", "${status.maxUserInstances} (Target: 1024)", valueColor = if (status.maxUserInstances >= 512) Success else Warning)
            InfoRow("IP Packet Forwarding", if (status.ipForward) "ENABLED" else "DISABLED", valueColor = if (status.ipForward) Success else Warning)
            InfoRow("Droidspaces Container Engine", if (status.droidspacesAvailable) "FOUND" else "NOT FOUND", valueColor = if (status.droidspacesAvailable) Success else Warning)
        }

        // Subsystem Verification Actions
        SectionCard(title = "🔍 Diagnostic & Self-Test Verification") {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ActionButton(
                    text = "Refresh Status",
                    onClick = { reload() },
                    modifier = Modifier.weight(1f),
                    isLoading = loading,
                    icon = Icons.Filled.Refresh,
                    containerColor = DarkPanel
                )

                ActionButton(
                    text = "Run Subsystem Diagnostics",
                    onClick = {
                        scope.launch {
                            testRunning = true
                            actionMsg = IpcNamespaceManager.runSelfTest()
                            reload()
                            testRunning = false
                        }
                    },
                    modifier = Modifier.weight(1.5f),
                    isLoading = testRunning,
                    icon = Icons.Filled.Check,
                    containerColor = AccentPurple
                )
            }
        }

        if (actionMsg.isNotBlank()) {
            FeedbackCard(message = actionMsg)
        }
    }
}
