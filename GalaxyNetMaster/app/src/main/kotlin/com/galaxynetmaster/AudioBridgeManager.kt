package com.galaxynetmaster

object AudioBridgeManager {
    data class Snapshot(
        val model: String = "Unknown",
        val device: String = "Unknown",
        val kernelRelease: String = "Unknown",
        val usbConfig: String = "Unknown",
        val usbState: String = "Unknown",
        val configReadable: Boolean = false,
        val uac1: String = "unknown",
        val uac2: String = "unknown",
        val audioSource: String = "unknown",
        val sndAloop: String = "unknown",
        val sndAloopLoaded: Boolean = false,
        val audioCards: String = "Unknown",
        val pcmEndpoints: String = "Unknown",
        val uac2InitRule: Boolean = false,
        val uac2Bound: Boolean = false,
        val enableScriptPresent: Boolean = false,
        val disableScriptPresent: Boolean = false,
        val scriptPlaybackDisabled: String = "unknown",
        val scriptPlaybackChannels: String = "unknown",
        val scriptPlaybackRate: String = "unknown",
        val scriptPlaybackSampleBytes: String = "unknown",
        val scriptCaptureSampleBytes: String = "unknown",
        val scriptOutputTarget: String = "Unknown",
        val alsaLoopbackPath: String = "missing",
        val tinyMixerPath: String = "missing",
        val dynamicFsyncValue: String = "Unknown",
        val highCurrentUsb: String = "Unknown",
        val mountIsoScriptPresent: Boolean = false,
        val unmountIsoScriptPresent: Boolean = false,
        val dacSessionActive: Boolean = false,
        val previousUsbConfig: String = "",
        val a2dpSinkAdvertised: Boolean = false,
        val error: String = ""
    )

    fun getSnapshot(): Snapshot {
        val result = RootShell.run(snapshotCommand, 30)
        if (!result.success) {
            return Snapshot(error = result.output.ifBlank { "Root status read failed (exit ${result.exitCode})." })
        }
        return parseSnapshot(result.stdout)
    }

    internal fun parseSnapshot(output: String): Snapshot {
        val values = output.lineSequence()
            .mapNotNull { line ->
                val separator = line.indexOf('=')
                if (separator <= 0) null else line.substring(0, separator) to line.substring(separator + 1)
            }
            .toMap()

        fun value(key: String, default: String = "Unknown") = values[key]?.takeIf(String::isNotBlank) ?: default
        fun yes(key: String) = value(key, "no").equals("yes", ignoreCase = true)

        return Snapshot(
            model = value("MODEL"),
            device = value("DEVICE"),
            kernelRelease = value("KERNEL"),
            usbConfig = value("USB_CONFIG"),
            usbState = value("USB_STATE"),
            configReadable = yes("CONFIG_READABLE"),
            uac1 = value("UAC1", "unknown").lowercase(),
            uac2 = value("UAC2", "unknown").lowercase(),
            audioSource = value("AUDIO_SOURCE", "unknown").lowercase(),
            sndAloop = value("SND_ALOOP", "unknown").lowercase(),
            sndAloopLoaded = yes("SND_ALOOP_LOADED"),
            audioCards = value("AUDIO_CARDS"),
            pcmEndpoints = value("PCM_ENDPOINTS"),
            uac2InitRule = yes("UAC2_INIT_RULE"),
            uac2Bound = yes("UAC2_BOUND"),
            enableScriptPresent = yes("ENABLE_SCRIPT"),
            disableScriptPresent = yes("DISABLE_SCRIPT"),
            scriptPlaybackDisabled = value("SCRIPT_PLAYBACK_DISABLED", "unknown").lowercase(),
            scriptPlaybackChannels = value("SCRIPT_PLAYBACK_CHANNELS", "unknown"),
            scriptPlaybackRate = value("SCRIPT_PLAYBACK_RATE", "unknown"),
            scriptPlaybackSampleBytes = value("SCRIPT_PLAYBACK_SAMPLE_BYTES", "unknown"),
            scriptCaptureSampleBytes = value("SCRIPT_CAPTURE_SAMPLE_BYTES", "unknown"),
            scriptOutputTarget = value("SCRIPT_OUTPUT_TARGET"),
            alsaLoopbackPath = value("ALSALOOP_PATH", "missing"),
            tinyMixerPath = value("TINYMIX_PATH", "missing"),
            dynamicFsyncValue = value("DYNAMIC_FSYNC"),
            highCurrentUsb = value("HIGH_CURRENT_USB"),
            mountIsoScriptPresent = yes("MOUNT_ISO_SCRIPT"),
            unmountIsoScriptPresent = yes("UNMOUNT_ISO_SCRIPT"),
            dacSessionActive = yes("DAC_SESSION_ACTIVE"),
            previousUsbConfig = value("DAC_PREVIOUS_USB_CONFIG", ""),
            a2dpSinkAdvertised = yes("A2DP_SINK")
        )
    }

    fun usbDacBlockers(snapshot: Snapshot): List<String> = buildList {
        if (!isSupportedDevice(snapshot)) add("Device is not verified as SM-M326B/a32x.")
        if (snapshot.uac2 != "yes") add("The running kernel does not expose UAC2; reboot the verified boot image and refresh.")
        if (!snapshot.sndAloopLoaded) add("The ALSA loopback kernel component is not loaded.")
        if (snapshot.alsaLoopbackPath == "missing") add("alsaloop is missing; USB playback cannot be copied to the codec.")
        if (snapshot.tinyMixerPath == "missing") add("tinymix is missing; the script cannot configure the headphone route.")
        if (!snapshot.uac2InitRule) add("Samsung init has no uac2,adb USB composition rule.")
        if (!snapshot.enableScriptPresent || !snapshot.disableScriptPresent) add("The paired DAC scripts are incomplete.")
        if (snapshot.scriptPlaybackDisabled != "no") add("The enable script does not enable UAC2 playback (p_chmask must be nonzero).")
        if (snapshot.scriptPlaybackSampleBytes != "3") add("The enable script must configure p_ssize=3 for packed 24-bit playback.")
        if (snapshot.scriptPlaybackRate != "48000") add("Start with an explicit, verified p_srate=48000 setting.")
        if (snapshot.scriptOutputTarget != "hw:1,0") add("The loopback target must be verified as the internal codec PCM, not the virtual Loopback card.")
        if (snapshot.dacSessionActive) add("A managed DAC session is already active; stop/restore it first.")
    }

    fun isSupportedDevice(snapshot: Snapshot): Boolean =
        snapshot.model.contains("SM-M326B", ignoreCase = true) ||
            snapshot.device.equals("a32x", ignoreCase = true) ||
            snapshot.device.equals("a32xins", ignoreCase = true)

    suspend fun startUsbDac(): String {
        val current = getSnapshot()
        val blockers = usbDacBlockers(current)
        if (blockers.isNotEmpty()) return "USB DAC remains disabled:\n- ${blockers.joinToString("\n- ")}"

        val result = RootShell.run(
            """
                set -e
                state='/data/adb/galaxy_net_master_usb_dac.state'
                [ ! -e "${'$'}state" ] || { echo 'A prior DAC session needs Stop/Restore.'; exit 2; }
                old_config=${'$'}(getprop sys.usb.config)
                case "${'$'}old_config" in ''|none|uac2,adb) echo 'Current USB mode is not a restorable normal mode.'; exit 3 ;; *[!a-zA-Z0-9,_-]*) echo 'Current USB mode has unsupported characters.'; exit 4 ;; esac
                printf '%s\n' "${'$'}old_config" > "${'$'}state.tmp"
                chmod 600 "${'$'}state.tmp"
                mv "${'$'}state.tmp" "${'$'}state"
                if ! sh /data/adb/enable_usb_dac.sh; then
                    setprop sys.usb.config none
                    sleep 1
                    setprop sys.usb.config "${'$'}old_config"
                    rm -f "${'$'}state"
                    echo 'DAC setup failed; the previous USB mode was requested again.'
                    exit 5
                fi
                i=0
                while [ "${'$'}i" -lt 40 ]; do
                    [ "${'$'}(getprop sys.usb.state)" = uac2,adb ] && [ -L /config/usb_gadget/g1/configs/b.1/uac2.usb0 ] && break
                    sleep 0.25
                    i=${'$'}((i + 1))
                done
                if [ "${'$'}(getprop sys.usb.state)" != uac2,adb ] || [ ! -L /config/usb_gadget/g1/configs/b.1/uac2.usb0 ]; then
                    setprop sys.usb.config none
                    sleep 1
                    setprop sys.usb.config "${'$'}old_config"
                    rm -f "${'$'}state"
                    echo 'UAC2 did not bind; previous USB mode was restored.'
                    exit 6
                fi
                echo "USB DAC enabled. Stop/Restore will return to ${'$'}old_config."
            """.trimIndent(),
            timeoutSecs = 35
        )
        return result.output.ifBlank { if (result.success) "USB DAC setup requested." else "USB DAC setup failed (exit ${result.exitCode})." }
    }

    suspend fun stopUsbDac(): String {
        val result = RootShell.run(
            """
                state='/data/adb/galaxy_net_master_usb_dac.state'
                [ -r "${'$'}state" ] || { echo 'No managed USB DAC session is recorded; refusing to guess a restore mode.'; exit 2; }
                old_config=${'$'}(sed -n '1p' "${'$'}state")
                case "${'$'}old_config" in ''|none|uac2,adb|*[!a-zA-Z0-9,_-]*) echo 'Saved USB restore mode is invalid; session state was kept.'; exit 3 ;; esac
                killall alsaloop 2>/dev/null || true
                setprop sys.usb.config none
                sleep 1
                rm -f /config/usb_gadget/g1/configs/b.1/uac2.usb0
                rmdir /config/usb_gadget/g1/functions/uac2.usb0 2>/dev/null || true
                setprop sys.usb.config "${'$'}old_config"
                i=0
                while [ "${'$'}i" -lt 40 ] && [ "${'$'}(getprop sys.usb.state)" != "${'$'}old_config" ]; do sleep 0.25; i=${'$'}((i + 1)); done
                if [ "${'$'}(getprop sys.usb.state)" != "${'$'}old_config" ]; then echo "Restore requested for ${'$'}old_config but USB state is ${'$'}(getprop sys.usb.state); session state kept for retry."; exit 4; fi
                rm -f "${'$'}state"
                echo "USB DAC stopped; restored ${'$'}old_config."
            """.trimIndent(),
            timeoutSecs = 25
        )
        return result.output.ifBlank { if (result.success) "USB restore completed." else "USB restore failed (exit ${result.exitCode})." }
    }

    private val snapshotCommand = """
        MODEL=§(getprop ro.product.model)
        DEVICE=§(getprop ro.product.device)
        KERNEL=§(uname -r)
        USB_CONFIG=§(getprop sys.usb.config)
        USB_STATE=§(getprop sys.usb.state)
        CFG_FILE=/data/local/tmp/gnm_kcfg_§§
        trap 'rm -f "§CFG_FILE"' EXIT
        zcat /proc/config.gz 2>/dev/null > "§CFG_FILE"
        if [ -s "§CFG_FILE" ]; then CONFIG_READABLE=yes; else CONFIG_READABLE=no; fi
        config_flag() {
            if [ ! -s "§CFG_FILE" ]; then echo unknown
            elif grep -qx "§1=y" "§CFG_FILE"; then echo yes
            elif grep -qx "# §1 is not set" "§CFG_FILE"; then echo no
            else echo unknown; fi
        }
        echo "MODEL=§MODEL"
        echo "DEVICE=§DEVICE"
        echo "KERNEL=§KERNEL"
        echo "USB_CONFIG=§USB_CONFIG"
        echo "USB_STATE=§USB_STATE"
        echo "CONFIG_READABLE=§CONFIG_READABLE"
        echo "UAC1=§(config_flag CONFIG_USB_CONFIGFS_F_UAC1)"
        echo "UAC2=§(config_flag CONFIG_USB_CONFIGFS_F_UAC2)"
        echo "AUDIO_SOURCE=§(config_flag CONFIG_USB_CONFIGFS_F_AUDIO_SRC)"
        echo "SND_ALOOP=§(config_flag CONFIG_SND_ALOOP)"
        if [ -d /sys/module/snd_aloop ]; then echo SND_ALOOP_LOADED=yes; else echo SND_ALOOP_LOADED=no; fi
        echo "AUDIO_CARDS=§(grep -E '^[[:space:]]*[0-9]+ \[' /proc/asound/cards 2>/dev/null | sed -E 's/^[[:space:]]*([0-9]+) \[([^]]+).*/\1: \2/' | tr '\n' ';')"
        echo "PCM_ENDPOINTS=§(grep -E 'Playback_[12]' /proc/asound/pcm 2>/dev/null | head -4 | tr '\n' ';')"
        if grep -Fq 'on property:sys.usb.config=uac2,adb' /vendor/etc/init/hw/init.mt6853.usb.rc 2>/dev/null; then echo UAC2_INIT_RULE=yes; else echo UAC2_INIT_RULE=no; fi
        if [ -L /config/usb_gadget/g1/configs/b.1/uac2.usb0 ]; then echo UAC2_BOUND=yes; else echo UAC2_BOUND=no; fi
        if [ -f /data/adb/enable_usb_dac.sh ]; then echo ENABLE_SCRIPT=yes; else echo ENABLE_SCRIPT=no; fi
        if [ -f /data/adb/disable_usb_dac.sh ]; then echo DISABLE_SCRIPT=yes; else echo DISABLE_SCRIPT=no; fi
        if [ -f /data/adb/mount_iso.sh ]; then echo MOUNT_ISO_SCRIPT=yes; else echo MOUNT_ISO_SCRIPT=no; fi
        if [ -f /data/adb/unmount_iso.sh ]; then echo UNMOUNT_ISO_SCRIPT=yes; else echo UNMOUNT_ISO_SCRIPT=no; fi
        if [ -f /data/adb/enable_usb_dac.sh ]; then
            PLAYBACK_DISABLED=§(awk '/p_chmask/ && /echo/ { if (§2 == "0") print "yes"; else print "no"; found=1; exit } END { if (!found) print "unknown" }' /data/adb/enable_usb_dac.sh)
            PLAYBACK_CHANNELS=§(awk '/p_chmask/ && /echo/ { print §2; exit }' /data/adb/enable_usb_dac.sh)
            PLAYBACK_RATE=§(awk '/p_srate/ && /echo/ { print §2; exit }' /data/adb/enable_usb_dac.sh)
            PLAYBACK_BYTES=§(awk '/p_ssize/ && /echo/ { print §2; exit }' /data/adb/enable_usb_dac.sh)
            CAPTURE_BYTES=§(awk '/c_ssize/ && /echo/ { print §2; exit }' /data/adb/enable_usb_dac.sh)
            OUTPUT_TARGET=§(awk '/alsaloop/ && /-P/ { for (i=1; i<=NF; i++) if (§i == "-P") { gsub(/"/, "", §(i+1)); print §(i+1); exit } }' /data/adb/enable_usb_dac.sh)
            echo "SCRIPT_PLAYBACK_DISABLED=§PLAYBACK_DISABLED"
            echo "SCRIPT_PLAYBACK_CHANNELS=§{PLAYBACK_CHANNELS:-unknown}"
            echo "SCRIPT_PLAYBACK_RATE=§{PLAYBACK_RATE:-unknown}"
            echo "SCRIPT_PLAYBACK_SAMPLE_BYTES=§{PLAYBACK_BYTES:-unknown}"
            echo "SCRIPT_CAPTURE_SAMPLE_BYTES=§{CAPTURE_BYTES:-unknown}"
            echo "SCRIPT_OUTPUT_TARGET=§{OUTPUT_TARGET:-unknown}"
        else
            echo SCRIPT_PLAYBACK_DISABLED=unknown
            echo SCRIPT_PLAYBACK_CHANNELS=unknown
            echo SCRIPT_PLAYBACK_RATE=unknown
            echo SCRIPT_PLAYBACK_SAMPLE_BYTES=unknown
            echo SCRIPT_CAPTURE_SAMPLE_BYTES=unknown
            echo SCRIPT_OUTPUT_TARGET=unknown
        fi
        ALSALOOP_PATH=missing
        for candidate in /system/bin/alsaloop /vendor/bin/alsaloop /data/adb/alsaloop; do
            if [ -x "§candidate" ]; then ALSALOOP_PATH="§candidate"; break; fi
        done
        TINYMIX_PATH=missing
        for candidate in /system/bin/tinymix /vendor/bin/tinymix /data/adb/tinymix; do
            if [ -x "§candidate" ]; then TINYMIX_PATH="§candidate"; break; fi
        done
        echo "ALSALOOP_PATH=§ALSALOOP_PATH"
        echo "TINYMIX_PATH=§TINYMIX_PATH"
        echo "DYNAMIC_FSYNC=§(cat /sys/kernel/dyn_fsync/Dyn_fsync_active 2>/dev/null)"
        echo "HIGH_CURRENT_USB=§(cat /sys/class/power_supply/battery/batt_high_current_usb 2>/dev/null)"
        if [ -r /data/adb/galaxy_net_master_usb_dac.state ]; then
            echo DAC_SESSION_ACTIVE=yes
            echo "DAC_PREVIOUS_USB_CONFIG=§(sed -n '1p' /data/adb/galaxy_net_master_usb_dac.state)"
        else
            echo DAC_SESSION_ACTIVE=no
            echo DAC_PREVIOUS_USB_CONFIG=
        fi
        BT_DUMP=§(dumpsys bluetooth_manager 2>/dev/null)
        if printf '%s' "§BT_DUMP" | grep -Eiq 'A2DP[ _]Sink|A2dpSink'; then echo A2DP_SINK=yes; else echo A2DP_SINK=no; fi
    """.trimIndent().replace("§", "\u0024")
}
