package com.galaxynetmaster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PacketOptimizerSettingsTest {
    @Test
    fun fqCodelDefaultsAreValidAndRoundTrip() {
        val defaults = FqCodelOptions()

        assertNull(defaults.validationError())
        assertEquals(defaults, FqCodelOptions.decode(defaults.encode()))
    }

    @Test
    fun fqCodelRejectsUnsafeOrMalformedValues() {
        assertTrue(FqCodelOptions(limitPackets = 1).validationError()!!.contains("Queue limit"))
        assertTrue(FqCodelOptions(targetMs = 0).validationError()!!.contains("Target"))
        assertFalse(FqCodelOptions.decode("1,2,3") != null)
        assertFalse(FqCodelOptions.decode("10240,1024,5,100,1514,2") != null)
    }

    @Test
    fun htbRateAndBurstAreBounded() {
        assertNull(HtbShaperSettings(20, 64).validationError())
        assertTrue(HtbShaperSettings(0, 64).validationError()!!.contains("Rate"))
        assertTrue(HtbShaperSettings(20, 5000).validationError()!!.contains("Burst"))
        assertEquals(HtbShaperSettings(20, 64), HtbShaperSettings.decode("20,64"))
    }

    @Test
    fun socketSettingsRequireOrderedBuffersAndBoundedBacklog() {
        val defaults = SocketTuningSettings(
            receiveDefault = 4 * 1024 * 1024,
            receiveMaximum = 64 * 1024 * 1024,
            transmitDefault = 4 * 1024 * 1024,
            transmitMaximum = 64 * 1024 * 1024,
            udpReceiveMinimum = 4096,
            udpTransmitMinimum = 4096,
            tcpReceive = listOf(4096, 1024 * 1024, 64 * 1024 * 1024),
            tcpTransmit = listOf(4096, 1024 * 1024, 64 * 1024 * 1024),
            networkBacklog = 32768
        )

        assertNull(defaults.validationError())
        assertTrue(defaults.copy(tcpReceive = listOf(1024 * 1024, 4096, 64 * 1024 * 1024)).validationError()!!.contains("ordered"))
        assertTrue(defaults.copy(networkBacklog = 999).validationError()!!.contains("backlog"))
    }

    @Test
    fun advancedQdiscOptionsRejectShellSyntaxAndRoundTrip() {
        val settings = AdvancedQdiscSettings("cake", "bandwidth 40mbit diffserv4 triple-isolate nat")

        assertNull(settings.validationError(listOf("cake")))
        assertEquals(settings, AdvancedQdiscSettings.decode(settings.encode()))
        assertTrue(AdvancedQdiscSettings("cake", "bandwidth 40mbit; reboot").validationError(listOf("cake"))!!.contains("unsupported characters"))
        assertTrue(AdvancedQdiscSettings("gred", "").validationError(listOf("cake"))!!.contains("not available"))
    }

    @Test
    fun advancedEditorAcceptsAdditionalLiveKernelSchedulers() {
        val settings = AdvancedQdiscSettings("prio", "bands 3")
        val available = listOf("prio", "codel", "pfifo", "bfifo", "pfifo_head_drop")

        assertNull(settings.validationError(available))
        assertEquals(settings, AdvancedQdiscSettings.decode(settings.encode()))
        assertNull(AdvancedQdiscSettings("pfifo_head_drop", "limit 2048").validationError(available))
    }

    @Test
    fun tcFilterRulesValidateDirectionClassifierActionAndTokens() {
        val classifiers = listOf("flower", "fw", "matchall", "basic", "u32")
        val actions = listOf("skbedit", "gact", "pedit", "csum")
        val rule = TcFilterRuleSettings("egress", "ip", "flower", "ip_proto udp dst_port 3074", "skbedit priority 1")

        assertNull(rule.validationError(classifiers, actions))
        assertEquals(rule, TcFilterRuleSettings.decode("egress", rule.encode()))
        assertTrue(rule.copy(direction = "sideways").validationError(classifiers, actions)!!.contains("ingress or egress"))
        assertTrue(rule.copy(matchArguments = "dst_port 3074; reboot").validationError(classifiers, actions)!!.contains("shell operators"))
        assertTrue(rule.copy(actionArguments = "gact drop pipe action bpf obj /tmp/x").validationError(classifiers, actions)!!.contains("chained action"))
        assertNull(rule.copy(classifier = "fw", matchArguments = "0x100").validationError(classifiers, actions))
        assertTrue(rule.copy(classifier = "fw", matchArguments = "mark 0x100").validationError(classifiers, actions)!!.contains("exactly one"))
        assertNull(rule.copy(classifier = "u32", matchArguments = "match ip protocol 17 0xff").validationError(classifiers, actions))
        assertTrue(rule.copy(classifier = "u32", matchArguments = "ip protocol 17").validationError(classifiers, actions)!!.contains("begin with 'match'"))
        assertNull(rule.copy(classifier = "matchall", matchArguments = "").validationError(classifiers, actions))
        assertTrue(rule.copy(classifier = "matchall", matchArguments = "dst_port 3074").validationError(classifiers, actions)!!.contains("matches every packet"))
        assertTrue(rule.copy(classifier = "flower", matchArguments = "").validationError(classifiers, actions)!!.contains("choose matchall"))
    }

    @Test
    fun rndisTuningDefaultsValidateAndRoundTrip() {
        val defaults = RndisTuningSettings()

        assertNull(defaults.validationError())
        assertEquals(defaults, RndisTuningSettings.decode(defaults.encode()))
        assertTrue(defaults.copy(dlMaxPktPerXfer = 0).validationError()!!.contains("DL"))
        assertTrue(defaults.copy(ulMaxPktPerXfer = 64).validationError()!!.contains("UL"))
        assertTrue(defaults.copy(txWakeupThreshold = 200).validationError()!!.contains("wakeup"))
        assertTrue(defaults.copy(qmult = 2).validationError()!!.contains("qmult"))
    }

    @Test
    fun transportTuningDefaultsValidateAndRoundTrip() {
        val defaults = TransportTuningSettings()

        assertNull(defaults.validationError())
        assertEquals(defaults, TransportTuningSettings.decode(defaults.encode()))
        assertTrue(defaults.copy(tcpFastOpen = 4).validationError()!!.contains("Fast Open"))
        assertTrue(defaults.copy(netdevBudget = 16).validationError()!!.contains("netdev_budget"))
        assertTrue(defaults.copy(busyPoll = 2000).validationError()!!.contains("busy_poll"))
    }

    @Test
    fun additionalLiveVerifiedQdiscsClassifiersAndActionsPassValidation() {
        val qdiscs = listOf("hfsc", "drr", "qfq", "choke", "sfb")
        assertNull(AdvancedQdiscSettings("hfsc", "default 10").validationError(qdiscs))
        assertNull(AdvancedQdiscSettings("sfb", "").validationError(qdiscs))
        val classifiers = listOf("flow", "route")
        val actions = listOf("connmark", "skbmod", "vlan", "tunnel_key", "sample")
        val rule = TcFilterRuleSettings("egress", "ip", "flow", "hash keys src,dst divisor 1024", "connmark")
        assertNull(rule.validationError(classifiers, actions))
        assertEquals(rule, TcFilterRuleSettings.decode("egress", rule.encode()))
    }
}
