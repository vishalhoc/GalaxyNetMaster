package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class SecretCodeItem(
    val id: String,
    val title: String,
    val code: String,
    val category: String,
    val description: String
)

object SecretCodesManager {

    val allCodes = listOf(
        // Radio & Network
        SecretCodeItem("sm_2263", "Band Selection (SIM 1)", "*#2263#", "Radio & Network", "Lock LTE & 5G NR bands, RAT priorities, and CA carriers"),
        SecretCodeItem("sm_2263_sim2", "Band Selection (SIM 2)", "*#22632#", "Radio & Network", "Lock bands and carriers for secondary SIM slot"),
        SecretCodeItem("sm_0011", "ServiceMode Telemetry (SIM 1)", "*#0011#", "Radio & Network", "Real-time RSRP, SINR, CQI, Carrier Aggregation & NR status"),
        SecretCodeItem("sm_0011_sim2", "ServiceMode Telemetry (SIM 2)", "*#00112#", "Radio & Network", "SIM 2 real-time RF signal metrics & serving cell info"),
        SecretCodeItem("sm_radioinfo", "Android Radio Info", "*#*#4636#*#*", "Radio & Network", "Native Android Testing menu, Preferred Network Mode, Ping test"),
        SecretCodeItem("sm_adv", "Advanced ServiceMode", "*#2683662#", "Radio & Network", "Deep RF engineering, modem NVRAM parameters and protocol logs"),
        SecretCodeItem("sm_diag", "Diag Config", "*#9090#", "Radio & Network", "Modem diagnostics mode and UART/USB output routing"),
        SecretCodeItem("sm_usb", "USB Settings", "*#0808#", "Radio & Network", "Switch USB modes: MTP, RNDIS+DM+MODEM, ADB"),
        SecretCodeItem("mtk_engineer", "MediaTek EngineerMode", "*#*#3646633#*#*", "Radio & Network", "MediaTek hardware & modem diagnostic engineering suite"),

        // IMS & Calling
        SecretCodeItem("ims_467", "Samsung IMS Settings", "*#467*#", "IMS & Calling", "Samsung native IMS VoLTE/VoWiFi/VoNR SIP profiles and registration"),
        SecretCodeItem("ims_switch", "IMS Switch Controller", "IMS Switch", "IMS & Calling", "Direct toggle for VoLTE, ViLTE, VoWiFi, and RCS"),
        SecretCodeItem("ims_epdg", "ePDG VoWiFi Test", "ePDG", "IMS & Calling", "Configure WiFi Calling IPsec tunnel, FQDN and certificate auth"),

        // Diagnostics & Tests
        SecretCodeItem("diag_9900", "SysDump Tool", "*#9900#", "Diagnostics", "Dumpstate logcat, kernel log collector, silent log toggle"),
        SecretCodeItem("diag_hwtest", "Hardware Diagnostics", "*#0*#", "Diagnostics", "LCD test, touch screen grid, vibrator, RGB subpixels, sensors"),
        SecretCodeItem("diag_quicktest", "Quick Test Menu", "*#7353#", "Diagnostics", "Quick acoustic, sensor, camera and speaker hardware check"),
        SecretCodeItem("diag_0228", "Battery Fuelgauge Status", "*#0228#", "Diagnostics", "Raw ADC battery voltage, fuel gauge percentage and thermistor temp"),
        SecretCodeItem("diag_wlantest", "WLAN Wi-Fi Test", "WLAN Test", "Diagnostics", "Wi-Fi chip packet transmission, RSSI calibration and sensitivity"),

        // Android System Settings
        SecretCodeItem("set_dev", "Developer Options", "Settings", "Android Settings", "USB Debugging, OEM Unlock, animation scales, GPU rendering"),
        SecretCodeItem("set_apn", "Access Point Names (APN)", "APN", "Android Settings", "Cellular data APN configuration and protocol settings"),
        SecretCodeItem("set_mobnet", "Mobile Network Settings", "Network", "Android Settings", "SIM management, data roaming, and carrier selection")
    )

    suspend fun launch(id: String): String = withContext(Dispatchers.IO) {
        val cmd = when (id) {
            "sm_2263" -> "am start -n com.sec.android.RilServiceModeApp/.ServiceModeApp --es keyString 2263"
            "sm_2263_sim2" -> "am start -n com.sec.android.RilServiceModeApp/.ServiceModeApp --es keyString 22632"
            "sm_0011" -> "am start -n com.sec.android.RilServiceModeApp/.ServiceModeApp --es keyString 0011"
            "sm_0011_sim2" -> "am start -n com.sec.android.RilServiceModeApp/.ServiceModeApp --es keyString 00112"
            "sm_radioinfo" -> "am start -n com.android.phone/.settings.RadioInfo || am start -a android.intent.action.MAIN -n com.android.settings/.RadioInfo"
            "sm_adv" -> "am start -n com.sec.android.RilServiceModeApp/.ServiceModeApp --es keyString 2683662"
            "sm_diag" -> "am start -n com.sec.android.RilServiceModeApp/.ServiceModeApp --es keyString 9090"
            "sm_usb" -> "am start -n com.sec.usbsettings/.USBSettings"
            "mtk_engineer" -> "am start -n com.mediatek.engineermode/.EngineerMode"
            "ims_467" -> "am start -n com.samsung.advp.imssettings/.ImsSettingsLauncherActivity"
            "ims_switch" -> "am start -n com.samsung.advp.imssettings/.MainActivity"
            "ims_epdg" -> "am start -n com.sec.epdgtestapp/.UCSettingActivity"
            "diag_9900" -> "am start -n com.sec.android.app.servicemodeapp/.SysDump"
            "diag_hwtest" -> "am start -n com.sec.android.app.hwmoduletest/.HwModuleTest"
            "diag_quicktest" -> "am broadcast -a com.samsung.android.action.SECRET_CODE -d android_secret_code://7353"
            "diag_0228" -> "am start -n com.sec.android.RilServiceModeApp/.ServiceModeApp --es keyString 0228"
            "diag_wlantest" -> "am start -n com.sec.android.app.wlantest/.WlanTest"
            "set_dev" -> "am start -n com.android.settings/.DevelopmentSettings"
            "set_apn" -> "am start -n com.android.settings/.Settings\\\$ApnSettingsActivity"
            "set_mobnet" -> "am start -n com.android.settings/.network.telephony.MobileNetworkActivity"
            else -> "am broadcast -a com.samsung.android.action.SECRET_CODE -d android_secret_code://$id"
        }
        val res = RootShell.run(cmd)
        if (res.success) "Launched successfully" else "Launch failed: ${res.output}"
    }
}
