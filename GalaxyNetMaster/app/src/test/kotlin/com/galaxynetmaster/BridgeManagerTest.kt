package com.galaxynetmaster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BridgeManagerTest {
    @Test
    fun activeNativeWiFiAndRndisTetheringAllowStageOne() {
        val audit = BridgeManager.parseAudit(readyAudit, relayRunning = false)

        assertTrue(audit.canEnable)
        assertTrue(audit.enableBlockers.isEmpty())
        assertEquals("a32x", audit.codename)
    }

    @Test
    fun failedSoftApAuthenticationCompatibilityBlocksBridgeStart() {
        val incompatible = BridgeManager.parseAudit(
            readyAudit.replace("bridge_auth|1", "bridge_auth|0"),
            relayRunning = false
        )

        assertFalse(incompatible.canEnable)
        assertTrue(incompatible.enableBlockers.any { it.contains("hotspot authentication failures") })
    }

    @Test
    fun missingNativeDownstreamBlocksBridgeStart() {
        val wifiOff = BridgeManager.parseAudit(
            readyAudit.replace("tether|swlan0|1", "tether|swlan0|0"),
            relayRunning = false
        )
        val usbOff = BridgeManager.parseAudit(
            readyAudit.replace("tether|rndis0|1", "tether|rndis0|0"),
            relayRunning = false
        )

        assertFalse(wifiOff.canEnable)
        assertTrue(wifiOff.enableBlockers.any { it.contains("Wi-Fi hotspot") })
        assertFalse(usbOff.canEnable)
        assertTrue(usbOff.enableBlockers.any { it.contains("USB RNDIS") })
    }

    @Test
    fun ethernetTetheringAndForeignBridgeMembershipBlockStageOne() {
        val ethernetActive = BridgeManager.parseAudit(
            readyAudit.replace("tether|eth0|0", "tether|eth0|1"),
            relayRunning = false
        )
        val wifiAlreadyBridged = BridgeManager.parseAudit(
            readyAudit.replace("port|swlan0|1|up|1|1||192.168.121.175/24|", "port|swlan0|1|up|1|1|otherbr|192.168.10.1/24|"),
            relayRunning = false
        )

        assertFalse(ethernetActive.canEnable)
        assertTrue(ethernetActive.enableBlockers.any { it.contains("eth0 is intentionally excluded") })
        assertFalse(wifiAlreadyBridged.canEnable)
        assertTrue(wifiAlreadyBridged.enableBlockers.any { it.contains("swlan0 already belongs") })
    }

    @Test
    fun activeBridgeParsesGatewayAndMembership() {
        val active = BridgeManager.parseAudit(
            readyAudit
                .replace("runtime|disabled||", "runtime|active|swlan2|Android owns DHCP")
                .replace("port|swlan0|1|up|1|1||192.168.121.175/24|", "port|swlan0|1|up|1|1|swlan2||")
                .replace("port|rndis0|1|up|1|1||192.168.177.149/24|", "port|rndis0|1|up|1|1|swlan2||")
                .replace("bridge_port|swlan2|0|unknown|0|unknown|||", "bridge_port|swlan2|1|up|1|unknown|bridge|192.168.121.1/24|"),
            relayRunning = false
        )

        assertTrue(active.bridgeActive)
        assertFalse(active.canEnable)
        assertEquals("swlan2", active.runtimeBridgeName)
        assertEquals("192.168.121.1/24", active.bridgePort?.ipv4Global)
        assertEquals("swlan2", active.swlan0.master)
        assertEquals("swlan2", active.rndis0.master)
    }

    @Test
    fun unsupportedDeviceAndAuditErrorsPreventStart() {
        val wrongDevice = BridgeManager.parseAudit(
            readyAudit.replace("device|SM-M326B|a32x", "device|SM-A000|unknown"),
            relayRunning = false
        )
        val noBridgeCore = BridgeManager.parseAudit(
            readyAudit.replace("bridge_core|1", "bridge_core|0"),
            relayRunning = false
        )

        assertFalse(wrongDevice.canEnable)
        assertTrue(wrongDevice.enableBlockers.any { it.contains("restricted to SM-M326B") })
        assertFalse(noBridgeCore.canEnable)
        assertTrue(noBridgeCore.enableBlockers.any { it.contains("bridge core") })
    }

    @Test
    fun transitionsPreventDuplicateEnableRequests() {
        val preparing = BridgeManager.parseAudit(
            readyAudit.replace("runtime|disabled||", "runtime|preparing|swlan2|Stopping native sessions"),
            relayRunning = false
        )
        val queued = BridgeManager.parseAudit(
            readyAudit.replace("runtime|disabled||", "runtime|queued||Waiting for service"),
            relayRunning = false
        )

        assertTrue(preparing.transitionPending)
        assertTrue(queued.transitionPending)
        assertFalse(preparing.canEnable)
        assertFalse(queued.canEnable)
    }

    @Test
    fun failedCleanupKeepsOwnedBridgeRecoverable() {
        val cleanupPending = BridgeManager.parseAudit(
            readyAudit.replace("runtime|disabled||", "runtime|error|swlan2|Bridge cleanup pending"),
            relayRunning = false
        )

        assertTrue(cleanupPending.bridgeOwned)
        assertFalse(cleanupPending.bridgeActive)
        assertFalse(cleanupPending.canEnable)
        assertTrue(cleanupPending.enableBlockers.any { it.contains("switch bridged LAN off") })
    }

    private val readyAudit = """
        root|0
        device|SM-M326B|a32x
        kernel|4.14.186
        usb|rndis,adb
        bridge_core|1
        bridge_auth|1
        ip_tool|1
        tether|swlan0|1
        tether|rndis0|1
        tether|eth0|0
        runtime|disabled||
        port|swlan0|1|up|1|1||192.168.121.175/24|
        port|eth0|0|unknown|0|unknown|||
        port|rndis0|1|up|1|1||192.168.177.149/24|
        bridge_port|swlan2|0|unknown|0|unknown|||
    """.trimIndent()
}
