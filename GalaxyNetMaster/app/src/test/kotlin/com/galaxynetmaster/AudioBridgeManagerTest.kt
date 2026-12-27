package com.galaxynetmaster

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AudioBridgeManagerTest {
    @Test
    fun parsesLiveAudioAndUsbCapabilities() {
        val snapshot = AudioBridgeManager.parseSnapshot(
            """
                MODEL=SM-M326B
                DEVICE=a32x
                KERNEL=4.14.186-27095505
                USB_CONFIG=rndis,adb
                USB_STATE=rndis,adb
                CONFIG_READABLE=yes
                UAC1=no
                UAC2=no
                AUDIO_SOURCE=yes
                SND_ALOOP=no
                SND_ALOOP_LOADED=yes
                AUDIO_CARDS=0: Loopback;1: mt6853mt6359
                PCM_ENDPOINTS=01-00: Playback_1
                UAC2_INIT_RULE=no
                UAC2_BOUND=no
                ENABLE_SCRIPT=yes
                DISABLE_SCRIPT=yes
                SCRIPT_PLAYBACK_DISABLED=yes
                SCRIPT_PLAYBACK_CHANNELS=0
                SCRIPT_PLAYBACK_RATE=unknown
                SCRIPT_PLAYBACK_SAMPLE_BYTES=unknown
                SCRIPT_CAPTURE_SAMPLE_BYTES=2
                SCRIPT_OUTPUT_TARGET=hw:0,0
                ALSALOOP_PATH=missing
                TINYMIX_PATH=missing
                DYNAMIC_FSYNC=0
                HIGH_CURRENT_USB=1
                MOUNT_ISO_SCRIPT=yes
                UNMOUNT_ISO_SCRIPT=yes
                DAC_SESSION_ACTIVE=no
                DAC_PREVIOUS_USB_CONFIG=
                ALSALOOP=no
                A2DP_SINK=no
            """.trimIndent()
        )

        assertEquals("SM-M326B", snapshot.model)
        assertEquals("a32x", snapshot.device)
        assertEquals("rndis,adb", snapshot.usbConfig)
        assertEquals("no", snapshot.uac2)
        assertEquals("yes", snapshot.audioSource)
        assertFalse(snapshot.uac2InitRule)
        assertTrue(snapshot.sndAloopLoaded)
        assertTrue(snapshot.enableScriptPresent)
        assertEquals("yes", snapshot.scriptPlaybackDisabled)
        assertEquals("hw:0,0", snapshot.scriptOutputTarget)
        assertEquals("2", snapshot.scriptCaptureSampleBytes)
        assertEquals("0", snapshot.dynamicFsyncValue)
        assertEquals("1", snapshot.highCurrentUsb)
        val blockers = AudioBridgeManager.usbDacBlockers(snapshot)
        assertTrue(blockers.any { it.contains("running kernel") })
        assertTrue(blockers.any { it.contains("p_chmask") })
        assertTrue(blockers.any { it.contains("alsaloop") })
        assertTrue(blockers.any { it.contains("virtual Loopback") })
        assertFalse(snapshot.uac2Bound)
        assertFalse(snapshot.a2dpSinkAdvertised)
    }

    @Test
    fun leavesUnavailableKernelConfigUnknown() {
        val snapshot = AudioBridgeManager.parseSnapshot("MODEL=SM-M326B\nCONFIG_READABLE=no")

        assertFalse(snapshot.configReadable)
        assertEquals("unknown", snapshot.uac2)
        assertEquals("Unknown", snapshot.usbConfig)
    }
}
