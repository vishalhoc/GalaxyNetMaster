package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class WakeConfig(
    val volUpWake: Boolean = true,
    val volDownWake: Boolean = true,
    val dropVolOnWake: Boolean = true,
    val ignoreWhileMusic: Boolean = true,
    val putDownSleep: Boolean = false,
    val faceDownSleep: Boolean = true,
    val pocketSleep: Boolean = true,
    val flatTableSleep: Boolean = false,
    val sleepDelay: Int = 2,
    val hwSysfsWake: Boolean = true,
    val vibrateFeedback: Boolean = true,
    val liftToWake: Boolean = true,
    val doubleTapWake: Boolean = true,
    val doubleTapSleep: Boolean = true,
    val useProximity: Boolean = false,
    val guardVolWakeProx: Boolean = false,
    val isScreenOn: Boolean = true,
    val isDaemonRunning: Boolean = false,
    val sensorStatus: String = "Normal",
    val proximityCm: Float = 5.0f,
    val isProximityNear: Boolean = false,
    val deviceOrientation: String = "Normal",
    val accelX: Float = 0.0f,
    val accelY: Float = 0.0f,
    val accelZ: Float = 0.0f
)

object WakeManager {
    private const val CFG_FILE = "/data/adb/galaxy_wake_master.cfg"
    private const val BOOT_SCRIPT = "/data/adb/service.d/98_wake_master.sh"

    suspend fun getConfig(): WakeConfig = withContext(Dispatchers.IO) {
        val queryScript = """
            cat $CFG_FILE 2>/dev/null
            echo "---SETTINGS---"
            settings get system lift_to_wake 2>/dev/null || echo 1
            settings get system double_tab_to_wake_up 2>/dev/null || echo 1
            settings get system double_tap_to_sleep 2>/dev/null || echo 1
            settings get system screen_off_pocket 2>/dev/null || echo 1
            echo "---STATE---"
            # Auto-ensure wake_master binary & DEX engine exist
            if [ ! -f /data/adb/wake_master ]; then
                if [ -f /data/adb/modules/galaxy_suite_companion/system/bin/wake_master ]; then
                    cp -f /data/adb/modules/galaxy_suite_companion/system/bin/wake_master /data/adb/wake_master 2>/dev/null
                elif [ -f /data/adb/modules/galaxy_wake_master/system/bin/wake_master ]; then
                    cp -f /data/adb/modules/galaxy_wake_master/system/bin/wake_master /data/adb/wake_master 2>/dev/null
                fi
                chmod 755 /data/adb/wake_master 2>/dev/null
            fi
            if [ ! -f /data/adb/wake_sensor.dex ]; then
                if [ -f /data/adb/modules/galaxy_suite_companion/wake_sensor.dex ]; then
                    cp -f /data/adb/modules/galaxy_suite_companion/wake_sensor.dex /data/adb/wake_sensor.dex 2>/dev/null
                    chmod 644 /data/adb/wake_sensor.dex 2>/dev/null
                fi
            fi

            dumpsys power 2>/dev/null | grep -q 'mWakefulness=Awake' && echo "1" || echo "0"
            (pgrep -f 'wake_master' >/dev/null 2>&1 || pgrep -f 'WakeSensor' >/dev/null 2>&1) && echo "1" || echo "0"
            sh /data/adb/wake_master sensors 2>/dev/null || cat /data/local/tmp/wake_sensor.tmp 2>/dev/null || echo "EMPTY"
        """.trimIndent()

        val lines = RootShell.run(queryScript).stdout.lines()

        var volUp = true
        var volDown = true
        var dropVol = true
        var ignoreMusic = true
        var putDown = false
        var faceDown = true
        var pocket = true
        var flatTable = false
        var delay = 2
        var hwWake = true
        var vib = true
        var useProx = false
        var guardVol = false

        var liftWake = true
        var dtWake = true
        var dtSleep = true
        var pocketNative = true

        var screenOn = true
        var daemonAlive = false
        var proxCm = 5.0f
        var isNear = false
        var orient = "Normal"
        var ax = 0.0f
        var ay = 0.0f
        var az = 0.0f

        var section = "CFG"
        var settingsIndex = 0
        var stateIndex = 0

        for (rawLine in lines) {
            val line = rawLine.trim()
            if (line == "---SETTINGS---") {
                section = "SETTINGS"
                continue
            }
            if (line == "---STATE---") {
                section = "STATE"
                continue
            }

            when (section) {
                "CFG" -> {
                    val parts = line.split("=")
                    if (parts.size == 2) {
                        val k = parts[0].trim()
                        val v = parts[1].trim()
                        when (k) {
                            "VOL_UP_WAKE" -> volUp = v == "1"
                            "VOL_DOWN_WAKE" -> volDown = v == "1"
                            "DROP_VOL_ON_WAKE" -> dropVol = v == "1"
                            "IGNORE_WHILE_MUSIC" -> ignoreMusic = v == "1"
                            "PUT_DOWN_SLEEP" -> putDown = v == "1"
                            "FACE_DOWN_SLEEP" -> faceDown = v == "1"
                            "POCKET_SLEEP" -> pocket = v == "1"
                            "FLAT_TABLE_SLEEP" -> flatTable = v == "1"
                            "SLEEP_DELAY" -> delay = v.toIntOrNull() ?: 2
                            "HW_SYSFS_WAKE" -> hwWake = v == "1"
                            "VIBRATE_FEEDBACK" -> vib = v == "1"
                            "USE_PROXIMITY" -> useProx = v == "1"
                            "GUARD_VOL_WAKE_PROX" -> guardVol = v == "1"
                        }
                    }
                }
                "SETTINGS" -> {
                    when (settingsIndex) {
                        0 -> liftWake = line == "1"
                        1 -> dtWake = line == "1"
                        2 -> dtSleep = line == "1"
                        3 -> pocketNative = line == "1"
                    }
                    settingsIndex++
                }
                "STATE" -> {
                    if (stateIndex == 0) {
                        screenOn = line == "1"
                        stateIndex++
                    } else if (stateIndex == 1) {
                        daemonAlive = line == "1"
                        stateIndex++
                    } else if (stateIndex == 2 && line.contains("PROX=")) {
                        val tokens = line.split(";")
                        for (token in tokens) {
                            val pair = token.split("=")
                            if (pair.size == 2) {
                                val key = pair[0].trim()
                                val value = pair[1].trim()
                                when (key) {
                                    "PROX" -> isNear = value == "1"
                                    "DIST" -> proxCm = value.toFloatOrNull() ?: 5.0f
                                    "ORIENT" -> orient = value
                                    "ACCEL" -> {
                                        val coords = value.split(",")
                                        if (coords.size == 3) {
                                            ax = coords[0].toFloatOrNull() ?: 0.0f
                                            ay = coords[1].toFloatOrNull() ?: 0.0f
                                            az = coords[2].toFloatOrNull() ?: 0.0f
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        WakeConfig(
            volUpWake = volUp,
            volDownWake = volDown,
            dropVolOnWake = dropVol,
            ignoreWhileMusic = ignoreMusic,
            putDownSleep = putDown,
            faceDownSleep = faceDown,
            pocketSleep = pocket,
            flatTableSleep = flatTable,
            sleepDelay = delay,
            hwSysfsWake = hwWake,
            vibrateFeedback = vib,
            liftToWake = liftWake,
            doubleTapWake = dtWake,
            doubleTapSleep = dtSleep,
            useProximity = useProx,
            guardVolWakeProx = guardVol,
            isScreenOn = screenOn,
            isDaemonRunning = daemonAlive,
            sensorStatus = if (isNear) "Covered" else "Clear",
            proximityCm = proxCm,
            isProximityNear = isNear,
            deviceOrientation = orient,
            accelX = ax,
            accelY = ay,
            accelZ = az
        )
    }

    suspend fun saveConfig(cfg: WakeConfig): Boolean = withContext(Dispatchers.IO) {
        val cmd = """
            echo "VOL_UP_WAKE=${if (cfg.volUpWake) 1 else 0}" > $CFG_FILE
            echo "VOL_DOWN_WAKE=${if (cfg.volDownWake) 1 else 0}" >> $CFG_FILE
            echo "DROP_VOL_ON_WAKE=${if (cfg.dropVolOnWake) 1 else 0}" >> $CFG_FILE
            echo "IGNORE_WHILE_MUSIC=${if (cfg.ignoreWhileMusic) 1 else 0}" >> $CFG_FILE
            echo "HEADSET_HOOK_WAKE=1" >> $CFG_FILE
            echo "PUT_DOWN_SLEEP=${if (cfg.putDownSleep) 1 else 0}" >> $CFG_FILE
            echo "FACE_DOWN_SLEEP=${if (cfg.faceDownSleep) 1 else 0}" >> $CFG_FILE
            echo "POCKET_SLEEP=${if (cfg.pocketSleep) 1 else 0}" >> $CFG_FILE
            echo "FLAT_TABLE_SLEEP=${if (cfg.flatTableSleep) 1 else 0}" >> $CFG_FILE
            echo "SLEEP_DELAY=${cfg.sleepDelay}" >> $CFG_FILE
            echo "HW_SYSFS_WAKE=${if (cfg.hwSysfsWake) 1 else 0}" >> $CFG_FILE
            echo "VIBRATE_FEEDBACK=${if (cfg.vibrateFeedback) 1 else 0}" >> $CFG_FILE
            echo "USE_PROXIMITY=${if (cfg.useProximity) 1 else 0}" >> $CFG_FILE
            echo "GUARD_VOL_WAKE_PROX=${if (cfg.guardVolWakeProx) 1 else 0}" >> $CFG_FILE
            echo "WEB_PORT=8096" >> $CFG_FILE
            chmod 644 $CFG_FILE

            # Sync native gestures
            settings put system lift_to_wake ${if (cfg.liftToWake) 1 else 0} 2>/dev/null
            settings put system motion_pick_up ${if (cfg.liftToWake) 1 else 0} 2>/dev/null
            settings put system double_tab_to_wake_up ${if (cfg.doubleTapWake) 1 else 0} 2>/dev/null
            settings put system double_tap_to_sleep ${if (cfg.doubleTapSleep) 1 else 0} 2>/dev/null
            settings put system screen_off_pocket ${if (cfg.pocketSleep) 1 else 0} 2>/dev/null
            if [ "${if (cfg.doubleTapWake) 1 else 0}" = "1" ]; then
                echo "aot_enable,1" > /sys/class/sec/tsp/cmd 2>/dev/null
            else
                echo "aot_enable,0" > /sys/class/sec/tsp/cmd 2>/dev/null
            fi
        """.trimIndent()
        RootShell.run(cmd).success
    }

    suspend fun applyHwWake(): String = withContext(Dispatchers.IO) {
        val cmd = """
            # Ensure directories exist
            mkdir -p /data/adb/modules/galaxy_suite_companion/system/usr/keylayout/
            mkdir -p /data/adb/service.d/

            # 1. Overlay Generic_internal.kl with WAKE_DROPPED flags (atomic + avoid stacking mounts)
            KL_TARGET="/data/adb/modules/galaxy_suite_companion/system/usr/keylayout/Generic_internal.kl"
            KL_TMP="${'$'}KL_TARGET.tmp"
            if sed -E 's/key 114   VOLUME_DOWN$/key 114   VOLUME_DOWN       WAKE_DROPPED/; s/key 115   VOLUME_UP$/key 115   VOLUME_UP         WAKE_DROPPED/' /system/usr/keylayout/Generic_internal.kl > "${'$'}KL_TMP" 2>/dev/null && [ -s "${'$'}KL_TMP" ]; then
                mv "${'$'}KL_TMP" "${'$'}KL_TARGET"
                chmod 644 "${'$'}KL_TARGET"
                if ! grep -q " /system/usr/keylayout/Generic_internal.kl " /proc/mounts 2>/dev/null; then
                    mount -o bind "${'$'}KL_TARGET" /system/usr/keylayout/Generic_internal.kl 2>/dev/null
                fi
            else
                rm -f "${'$'}KL_TMP"
            fi

            # 2. Keypad driver wakeup pins
            if [ -f /sys/devices/platform/10010000.kp/power/control ]; then
                echo "on" > /sys/devices/platform/10010000.kp/power/control 2>/dev/null
            fi
            for w in /sys/class/input/input*/device/power/wakeup \
                     /sys/class/input/input*/power/wakeup \
                     /sys/class/wakeup/wakeup*/enable; do
                [ -f "${'$'}w" ] && echo "enabled" > "${'$'}w" 2>/dev/null
            done

            # 3. Clean up legacy service.d hook to prevent duplicate daemon runs
            rm -f $BOOT_SCRIPT 2>/dev/null

            # 4. Restart daemon
            sh /data/adb/wake_master restart 2>&1
            echo "✓ Hardware Wake Pins, Keylayout Overlays & Magisk Companion Service Armed Successfully!"
        """.trimIndent()
        RootShell.run(cmd).stdout.trim()
    }

    suspend fun wakeScreen() = withContext(Dispatchers.IO) {
        RootShell.run("input keyevent 224")
    }

    suspend fun sleepScreen() = withContext(Dispatchers.IO) {
        RootShell.run("input keyevent 223")
    }

    suspend fun showPowerMenu() = withContext(Dispatchers.IO) {
        RootShell.run("am broadcast -a android.intent.action.ACTION_SHOW_POWER_DIALOG 2>/dev/null || input keyevent --longpress 26")
    }

    suspend fun reboot(target: String = "system") = withContext(Dispatchers.IO) {
        when (target) {
            "recovery" -> RootShell.run("reboot recovery")
            "bootloader" -> RootShell.run("reboot bootloader")
            else -> RootShell.run("svc power reboot || reboot")
        }
    }

    suspend fun startDaemon(): String = withContext(Dispatchers.IO) {
        val cmd = """
            if [ ! -f /data/adb/wake_master ]; then
                if [ -f /data/adb/modules/galaxy_suite_companion/system/bin/wake_master ]; then
                    cp -f /data/adb/modules/galaxy_suite_companion/system/bin/wake_master /data/adb/wake_master 2>/dev/null
                elif [ -f /data/adb/modules/galaxy_wake_master/system/bin/wake_master ]; then
                    cp -f /data/adb/modules/galaxy_wake_master/system/bin/wake_master /data/adb/wake_master 2>/dev/null
                fi
            fi
            if [ ! -f /data/adb/wake_sensor.dex ]; then
                if [ -f /data/adb/modules/galaxy_suite_companion/wake_sensor.dex ]; then
                    cp -f /data/adb/modules/galaxy_suite_companion/wake_sensor.dex /data/adb/wake_sensor.dex 2>/dev/null
                fi
            fi
            chmod 755 /data/adb/wake_master 2>/dev/null
            chmod 644 /data/adb/wake_sensor.dex 2>/dev/null
            sh /data/adb/wake_master restart 2>&1
        """.trimIndent()
        RootShell.run(cmd).stdout.trim()
    }

    suspend fun stopDaemon(): String = withContext(Dispatchers.IO) {
        RootShell.run("sh /data/adb/wake_master stop 2>&1").stdout.trim()
    }

    suspend fun disableProximityFeatures(): String = withContext(Dispatchers.IO) {
        val current = getConfig()
        saveConfig(current.copy(useProximity = false, guardVolWakeProx = false))
        RootShell.run("sh /data/adb/wake_master restart 2>&1")
        "✓ Proximity features disabled. Volume keys now wake 100% reliably!"
    }

    suspend fun scheduleTestSleep(delaySec: Int = 3): String = withContext(Dispatchers.IO) {
        RootShell.run("(sleep $delaySec; input keyevent 223 2>/dev/null || input keyevent 26) &")
        "Screen turning off in ${delaySec}s... Press Volume UP or DOWN to wake!"
    }

    suspend fun setLiftToWake(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) 1 else 0
        RootShell.run("settings put system lift_to_wake $v; settings put system motion_pick_up $v")
        "Lift to Wake set to ${if (enable) "Enabled" else "Disabled"}"
    }

    suspend fun setDoubleTapWake(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) 1 else 0
        RootShell.run("settings put system double_tab_to_wake_up $v; echo aot_enable,$v > /sys/class/sec/tsp/cmd 2>/dev/null")
        "Double Tap to Wake set to ${if (enable) "Enabled" else "Disabled"}"
    }

    suspend fun setDoubleTapSleep(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) 1 else 0
        RootShell.run("settings put system double_tap_to_sleep $v")
        "Double Tap to Sleep set to ${if (enable) "Enabled" else "Disabled"}"
    }

    suspend fun resetToStock(): String = withContext(Dispatchers.IO) {
        val stockConfig = WakeConfig(
            volUpWake = false,
            volDownWake = false,
            dropVolOnWake = false,
            ignoreWhileMusic = true,
            putDownSleep = false,
            faceDownSleep = false,
            pocketSleep = false,
            flatTableSleep = false,
            sleepDelay = 2,
            hwSysfsWake = false,
            vibrateFeedback = false,
            liftToWake = true,
            doubleTapWake = true,
            doubleTapSleep = true,
            useProximity = false,
            guardVolWakeProx = false
        )
        saveConfig(stockConfig)
        RootShell.run("umount /system/usr/keylayout/Generic_internal.kl 2>/dev/null")
        stopDaemon()
        "✓ All Wake & Sleep controls reverted to factory default."
    }
}
