package com.galaxynetmaster.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import com.galaxynetmaster.RootShell
import com.galaxynetmaster.UsbTetherManager
import com.galaxynetmaster.UsbEthManager
import com.galaxynetmaster.WifiMgr
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action ?: return
        if (action == UsbTetherManager.USB_STATE_ACTION) {
            val connected = intent.getBooleanExtra("connected", false)
            val configured = intent.getBooleanExtra("configured", false)
            if (!connected || !configured) return
            val rndisActive = intent.getBooleanExtra("rndis", false)
            val mediaActive = intent.getBooleanExtra("mtp", false) || intent.getBooleanExtra("ptp", false)
            val nowMs = System.currentTimeMillis()
            if (nowMs - lastUsbDispatchMs < 2500L) return
            lastUsbDispatchMs = nowMs
            val pendingResult = goAsync()
            CoroutineScope(Dispatchers.IO).launch {
                try {
                    val pref = UsbTetherManager.getPreferredProtocol()
                    when {
                        // User switched Media/MTP -> USB Tethering (Android enabled RNDIS):
                        // ALWAYS honor sticky MBIM/NCM protocol even if auto_usb_tether is off!
                        rndisActive && (pref == "MBIM" || pref == "NCM") -> {
                            Log.i(TAG, "USB_STATE rndis=true -> redirecting to sticky $pref")
                            val result = UsbTetherManager.setUsbProtocol(pref)
                            Log.i(TAG, "Sticky redirect result: $result")
                        }
                        // User intentionally chose MTP/PTP media mode: leave it alone!
                        mediaActive && !rndisActive -> {
                            Log.i(TAG, "USB_STATE media mode active; preserving user choice")
                        }
                        UsbTetherManager.isAutoStartEnabled(context) -> {
                            val result = UsbTetherManager.startNativeTetheringAfterBoot()
                            Log.i(TAG, "USB connection auto-tether ($pref) result: $result")
                        }
                    }
                } catch (error: Exception) {
                    Log.e(TAG, "USB connection sticky-tether failed", error)
                } finally {
                    pendingResult.finish()
                }
            }
            return
        }

        if (action == Intent.ACTION_BOOT_COMPLETED) {
            val pendingResult = goAsync()
            val scope = CoroutineScope(Dispatchers.IO)

            scope.launch {
                try {
                    Log.i(TAG, "Boot setup started")
                    // 1. Ensure core companion binaries exist in /data/local/tmp and /data/adb
                    val ensureBinariesCmd = """
                        STATE_DIR=/data/adb/galaxy_suite_companion
                        mkdir -p "${'$'}STATE_DIR" 2>/dev/null
                        if [ -f /data/adb/modules/galaxy_suite_companion/system/bin/busybox ] && [ ! -e /data/local/tmp/busybox ] && cp /data/adb/modules/galaxy_suite_companion/system/bin/busybox /data/local/tmp/busybox 2>/dev/null; then
                            chmod 755 /data/local/tmp/busybox 2>/dev/null
                            touch "${'$'}STATE_DIR/owns_busybox"
                            chcon u:object_r:shell_data_file:s0 /data/local/tmp/busybox 2>/dev/null || true
                        fi
                        if [ -f /data/adb/modules/galaxy_suite_companion/system/bin/wake_master ] && [ ! -e /data/adb/wake_master ] && cp /data/adb/modules/galaxy_suite_companion/system/bin/wake_master /data/adb/wake_master 2>/dev/null; then
                            chmod 755 /data/adb/wake_master 2>/dev/null
                            touch "${'$'}STATE_DIR/owns_wake_master"
                        fi
                        if [ -f /data/adb/modules/galaxy_suite_companion/wake_sensor.dex ] && [ ! -e /data/adb/wake_sensor.dex ] && cp /data/adb/modules/galaxy_suite_companion/wake_sensor.dex /data/adb/wake_sensor.dex 2>/dev/null; then
                            chmod 644 /data/adb/wake_sensor.dex 2>/dev/null
                            touch "${'$'}STATE_DIR/owns_wake_sensor_dex"
                        fi
                    """.trimIndent()
                    val binariesResult = RootShell.run(ensureBinariesCmd)
                    if (!binariesResult.success) {
                        Log.e(TAG, "Boot binary preparation failed: ${binariesResult.stderr}")
                    }

                    // 2. Start the monitor only after the user explicitly enabled it.
                    val prefs = context.getSharedPreferences("galaxy_suite_prefs", Context.MODE_PRIVATE)
                    val autostart = prefs.getBoolean("autostart_monitor", false)
                    if (autostart) {
                        if (MasterForegroundService.hasNotificationPermission(context)) {
                            if (!MasterForegroundService.start(context)) {
                                Log.w(TAG, "Background monitor could not start; continuing boot setup")
                            }
                        } else {
                            MasterForegroundService.stop(context)
                            Log.i(TAG, "Background monitor skipped because notification permission is unavailable")
                        }
                    }

                    delay(1500)
                    val autoUsbEnabled = UsbTetherManager.isAutoStartEnabled(context)
                    RootShell.run("mkdir -p /data/adb/galaxy_suite_companion && printf '%s\\n' '${if (autoUsbEnabled) 1 else 0}' > /data/adb/galaxy_suite_companion/auto_usb_tether")
                    if (autoUsbEnabled) {
                        val usbTetherResult = UsbTetherManager.startNativeTetheringAfterBoot()
                        Log.i(TAG, "Native USB tether boot result: $usbTetherResult")
                    } else {
                        Log.i(TAG, "Native USB tether auto-start is disabled")
                    }

                    // 3. Ethernet auto-tether and ADB check
                    delay(1500)
                    if (UsbEthManager.isAutoTetherEnabled(context)) {
                        val tetherResult = UsbEthManager.startEthernetTethering()
                        Log.i(TAG, "Auto-tether boot result: $tetherResult")
                    } else {
                        RootShell.setProp(UsbEthManager.NATIVE_TETHER_PROPERTY, "0")
                        val tetherResult = UsbEthManager.syncNativeTether(false)
                        Log.i(TAG, "Auto-tether is off; native stop result: $tetherResult")
                    }

                    if (UsbEthManager.isAdbEthernetEnabled(context)) {
                        val adbResult = UsbEthManager.ensureAdbOverEthernet()
                        Log.i(TAG, "Ethernet ADB boot check: $adbResult")
                    }

                    // 4. Auto-enable Hotspot if configured
                    if (WifiMgr.isAutoHotspotEnabled(context)) {
                        delay(3000)
                        val hotspotResult = WifiMgr.setHotspot(true)
                        Log.i(TAG, "Configured auto-hotspot boot result: $hotspotResult")
                    }
                } catch (error: Exception) {
                    Log.e(TAG, "Boot initialization failed", error)
                } finally {
                    pendingResult.finish()
                }
            }
        }
    }

    private companion object {
        const val TAG = "GalaxyNetMasterBoot"
        @Volatile
        var lastUsbDispatchMs = 0L
    }
}
