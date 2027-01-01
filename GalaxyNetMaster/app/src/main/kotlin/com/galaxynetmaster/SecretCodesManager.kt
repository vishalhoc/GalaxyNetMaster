package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

enum class LaunchType {
    SAMSUNG_SECRET,   // am broadcast -a com.samsung.android.action.SECRET_CODE -d android_secret_code://<host> -p <pkg>
    TELEPHONY_SECRET, // am broadcast -a android.provider.Telephony.SECRET_CODE -d android_secret_code://<host> -p <pkg>
    ACTIVITY          // am start -n <pkg>/<activity>
}

data class SecretCodeItem(
    val id: String,
    val title: String,
    val code: String,
    val category: String,
    val description: String,
    val pkg: String = "",
    val target: String = "",
    val launchType: LaunchType = LaunchType.SAMSUNG_SECRET,
    val caution: Boolean = false
)

/**
 * Complete catalog of manifest-verified secret codes, ServiceMode keystrings,
 * IMS/VoLTE/ePDG tools, and hidden diagnostic activities extracted directly from
 * Samsung Galaxy M32 5G (SM-M326B / M326BXXSCCYD2).
 */
object SecretCodesManager {

    private const val PKG_RIL_SM = "com.sec.android.RilServiceModeApp"
    private const val PKG_SM_FB = "com.sec.android.app.servicemodeapp"
    private const val PKG_IMS = "com.samsung.advp.imssettings"
    private const val PKG_EPDG = "com.sec.epdgtestapp"
    private const val PKG_HW = "com.sec.android.app.hwmoduletest"
    private const val PKG_USB = "com.sec.usbsettings"
    private const val PKG_WLAN = "com.sec.android.app.wlantest"
    private const val PKG_KEYSTR = "com.sec.android.app.factorykeystring"
    private const val PKG_TELUI = "com.samsung.android.app.telephonyui"
    private const val PKG_OMC = "com.samsung.android.app.omcagent"
    private const val PKG_CSC = "com.samsung.sec.android.application.csc"
    private const val PKG_CID = "com.samsung.android.cidmanager"
    private const val PKG_PERSO = "com.sec.android.app.personalization"
    private const val PKG_FOTA = "com.wssyncmldm"
    private const val PKG_CAM = "com.sec.factory.camera"
    private const val PKG_BT = "com.sec.android.app.bluetoothagent"
    private const val PKG_DATA = "com.sec.android.app.DataCreate"
    private const val PKG_AUTO = "com.sec.automation"
    private const val PKG_FAC = "com.sec.facatfunction"
    private const val PKG_SET = "com.android.settings"

    private fun sm(code: String, title: String, desc: String, caution: Boolean = false) =
        SecretCodeItem("sm_$code", title, "*#$code#", "ServiceMode", desc, PKG_RIL_SM, code, LaunchType.SAMSUNG_SECRET, caution)

    private fun sfb(code: String, title: String, desc: String, caution: Boolean = false) =
        SecretCodeItem("sfb_$code", title, "*#$code#", "USB & Logs", desc, PKG_SM_FB, code, LaunchType.SAMSUNG_SECRET, caution)

    private fun ks(code: String, title: String, cat: String, desc: String, caution: Boolean = false) =
        SecretCodeItem("ks_$code", title, "*#$code#", cat, desc, PKG_KEYSTR, code, LaunchType.SAMSUNG_SECRET, caution)

    private fun act(id: String, title: String, code: String, cat: String, desc: String, pkg: String, component: String, caution: Boolean = false) =
        SecretCodeItem(id, title, code, cat, desc, pkg, component, LaunchType.ACTIVITY, caution)

    val categories = listOf(
        "All",
        "ServiceMode",
        "IMS / VoLTE",
        "Network & SIM",
        "USB & Logs",
        "Wi-Fi & BT",
        "Hardware & TSP",
        "Camera & Info",
        "Factory / Caution"
    )

    val allCodes: List<SecretCodeItem> = listOf(
        // ════════════════════════════════════════════════════════════════════
        // 1. ServiceMode (com.sec.android.RilServiceModeApp — ALL 52 hosts!)
        // ════════════════════════════════════════════════════════════════════
        sm("27663368378", "ServiceMode Main Menu", "Full engineering menu: Protocol State, UE Setting & Info, AS Frequency/PCI Lock, NAS, NR, ETC"),
        sm("276633683782", "ServiceMode Main (SIM 2)", "Full engineering main menu for SIM 2 slot"),
        sm("0011", "Live RF Status (SIM 1)", "Real-time Band, ARFCN, PCI, RSRP, RSRQ, SINR, CA, MIMO, RI, CQI, MCS, BWP & neighbors"),
        sm("00112", "Live RF Status (SIM 2)", "Real-time RF signal, CA, MIMO & serving cell info for SIM 2"),
        sm("2263", "Band Selection (SIM 1)", "Hardware NV band lock for NR (12 bands), LTE (16 bands), WCDMA (5) & GSM (4)"),
        sm("22632", "Band Selection (SIM 2)", "Hardware NV band lock for SIM 2 slot"),
        sm("197328640", "Debug Screen Root", "Basic, NAS, AS, SIM, and CDMA debug info screen"),
        sm("2683662", "Advanced ServiceMode", "Legacy RF engineering & protocol configuration menu"),
        sm("2684", "ServiceMode Alt (2684)", "ModemServiceMode receiver keystring 2684"),
        sm("123456", "Debug Screen (Compact)", "Direct debug screen mode (subType=1)"),
        sm("9090", "Diag Config (DM/UART)", "Diagnostic monitor configuration & USB/UART routing"),
        sm("32489", "Ciphering / Integrity Control", "LTE/3G/2G ciphering and integrity protection menu"),
        sm("2580", "Integrity Check / Security", "Integrity protection and NAS security config"),
        sm("4238378", "GCF Mode Configuration", "Global Certification Forum test mode settings"),
        sm("1575", "ServiceMode Menu (1575)", "Carrier / modem sub-menu 21"),
        sm("301279", "HSDPA / HSUPA Control", "HSPA+ release / category control menu"),
        sm("279301", "HSDPA / HSUPA Control (Alt)", "Alternate HSPA release menu (subType=20)"),
        sm("66336", "CP Debug / Modem Test", "ModemServiceMode receiver keystring 66336"),
        sm("745", "RIL Dump Menu", "Modem RIL dump utility (Sec_Ril_Dump)"),
        sm("746", "RIL Debug Log Menu", "View RIL logs and dump options"),
        sm("03", "NAND / Storage Header", "ModemServiceMode keystring 03 (also handled by serviceModeApp_FB)"),
        sm("73", "ServiceMode (73)", "ModemServiceMode receiver keystring 73"),
        sm("22553767", "Call Drop Log View", "Open CALL_DROP / IMS_CALL_DROP log viewer"),
        sm("1111", "FTA SW Version", "Factory test firmware software version"),
        sm("2222", "FTA HW Version", "Factory test hardware revision"),
        sm("8888", "HW Version (Alt)", "Hardware revision info (subType=3)"),
        sm("6984125*", "ServiceMode Admin (6984125*)", "Legacy operator admin engineering menu"),
        sm("2886", "Auto Answer / Test (2886)", "ModemServiceMode keystring 2886"),
        sm("147852", "ServiceMode (147852)", "ModemServiceMode receiver keystring 147852"),
        sm("5337632", "ServiceMode (5337632)", "ModemServiceMode receiver keystring 5337632"),
        sm("369852", "ServiceMode (369852)", "ModemServiceMode receiver keystring 369852"),
        sm("1478963", "ServiceMode (1478963)", "ModemServiceMode receiver keystring 1478963"),
        sm("3214789", "GCF Mode Alt", "ModemServiceMode receiver keystring 3214789"),
        sm("3698741", "ServiceMode (3698741)", "ModemServiceMode receiver keystring 3698741"),
        sm("827828868378", "ServiceMode (827828868378)", "ModemServiceMode receiver keystring 827828868378"),
        sm("58366", "LTE State ON (58366)", "Store LTE state as LTE ON (subType=36)"),
        sm("37375625", "ServiceMode (37375625)", "ModemServiceMode receiver keystring 37375625 (subType=0x25)"),
        sm("758353266223", "ServiceMode (758353266223)", "ModemServiceMode receiver keystring (subType=58)"),
        sm("1234567890", "ServiceMode (1234567890)", "ModemServiceMode receiver keystring (subType=59)"),
        sm("119", "ServiceMode (119)", "ModemServiceMode receiver keystring (subType=60)"),
        sm("33725327", "ServiceMode (33725327)", "ModemServiceMode receiver keystring 33725327"),
        sm("548378", "ServiceMode (548378)", "ModemServiceMode receiver keystring (subType=0x28)"),
        sm("622", "ServiceMode (622)", "ModemServiceMode receiver keystring (subType=0x103f)"),
        sm("827", "ServiceMode (827)", "ModemServiceMode receiver keystring (subType=0x1041)"),
        sm("73876766", "SELLOUT SMS ON", "Enable sellout SMS flag (subType=27)", true),
        sm("738767633", "SELLOUT SMS OFF", "Disable sellout SMS flag (subType=28)", true),
        sm("7387678378", "SELLOUT SMS TEST", "Sellout SMS test mode (subType=29)", true),
        sm("7387677763", "SELLOUT SMS PROD", "Sellout SMS product mode (subType=30)", true),
        sm("4387264636", "ServiceMode (4387264636)", "ModemServiceMode keystring (subType=31)"),
        SecretCodeItem("sm_testmode", "TESTMODE", "TESTMODE", "ServiceMode", "Internal ModemServiceMode TESTMODE secret broadcast", PKG_RIL_SM, "TESTMODE", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("sm_cpramdump", "CP_RAMDUMP", "CP_RAMDUMP", "ServiceMode", "Trigger baseband CP RAM dump / SVCIPC dump menu", PKG_RIL_SM, "CP_RAMDUMP", LaunchType.SAMSUNG_SECRET, true),
        act("act_ril_dump", "Sec RIL Dump Activity", "Activity", "ServiceMode", "Fast Dormancy toggle, Heapdump mode, EFS store & RIL dump", PKG_RIL_SM, "$PKG_RIL_SM/.Sec_Ril_Dump"),
        act("act_ril_log", "View RIL Log", "Activity", "ServiceMode", "Direct viewer for Samsung RIL debug logs", PKG_RIL_SM, "$PKG_RIL_SM/.ViewRilLog"),
        act("act_call_drop", "Call Drop Log View", "Activity", "ServiceMode", "Inspect CallDropInfoLog.txt & CallNosvcInfoLog.txt + popup toggle", PKG_RIL_SM, "$PKG_RIL_SM/.CallDropLogView"),
        act("act_gcf", "GCF Mode Settings", "Activity", "ServiceMode", "Direct GCF test mode toggle activity", PKG_RIL_SM, "$PKG_RIL_SM/.GcfModeSettings"),
        act("act_test_apn", "Test APN Settings", "Activity", "ServiceMode", "Hidden Samsung Test APN editor activity", PKG_RIL_SM, "$PKG_RIL_SM/.TestApnSettings"),
        act("act_log_tools", "LogToolsMain (Modem)", "Activity", "ServiceMode", "Hidden modem log settings activity in ModemServiceMode", PKG_RIL_SM, "$PKG_RIL_SM/com.marvell.logtools.logSettings.LogToolsMain"),

        // ════════════════════════════════════════════════════════════════════
        // 2. IMS / VoLTE / VoWiFi / VoNR (ImsSettings + SmartEpdgTestApp + TelephonyUI)
        // ════════════════════════════════════════════════════════════════════
        SecretCodeItem("ims_467", "IMS Settings Menu", "*#467#", "IMS / VoLTE", "Samsung IMS settings: VoLTE, VoWiFi, VoNR, RCS, SIP profiles & GlobalSettingsEditor", PKG_IMS, "467", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("ims_77467", "IMS / HD Voice Dialer", "*#77467#", "IMS / VoLTE", "SMS-over-IP, HD Voice setting info & IMS GlobalSettingsEditor", PKG_IMS, "77467", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("ims_865838378", "VoLTE Carrier Check (CMCC)", "*#*#865838378#*#*", "IMS / VoLTE", "Android Telephony secret code: triggers CMCC_VOLTE receiver", PKG_IMS, "865838378", LaunchType.TELEPHONY_SECRET),
        act("act_ims_launcher", "IMS Settings Launcher", "Direct", "IMS / VoLTE", "Direct launch com.samsung.advp.imssettings.ImsSettingsLauncherActivity", PKG_IMS, "$PKG_IMS/.ImsSettingsLauncherActivity"),
        act("act_ims_main", "IMS Profile & Switch Main", "Direct", "IMS / VoLTE", "Direct launch IMS MainActivity (Profiles, Global, Switch, DebugConfig)", PKG_IMS, "$PKG_IMS/.MainActivity"),
        act("act_epdg_uc", "ePDG VoWiFi Test (UCSetting)", "Direct", "IMS / VoLTE", "Configure Wi-Fi Calling ePDG IPsec tunnel, FQDN, timers & auth", PKG_EPDG, "$PKG_EPDG/.UCSettingActivity"),
        SecretCodeItem("tel_232580", "TelephonyUI NetSettings (232580)", "*#232580#", "IMS / VoLTE", "Samsung TelephonyUI network settings hidden keystring", PKG_TELUI, "232580", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("tel_47359", "TelephonyUI NetSettings (47359)", "*#47359#", "IMS / VoLTE", "Samsung TelephonyUI hidden keystring 47359", PKG_TELUI, "47359", LaunchType.SAMSUNG_SECRET),

        // ════════════════════════════════════════════════════════════════════
        // 3. Network & SIM (Android Radio Info, Perso, IMEI, RTN, Call Time)
        // ════════════════════════════════════════════════════════════════════
        SecretCodeItem("android_4636", "Android Radio Info", "*#*#4636#*#*", "Network & SIM", "Native Android Testing menu: Phone info, preferred network, ping & Wi-Fi stats", PKG_SET, "4636", LaunchType.TELEPHONY_SECRET),
        act("act_radio_info", "RadioInfo Activity (Direct)", "Direct", "Network & SIM", "Open com.android.phone.settings.RadioInfo directly", "com.android.phone", "com.android.phone/.settings.RadioInfo"),
        SecretCodeItem("sfb_06", "IMEI Info", "*#06#", "Network & SIM", "Display device IMEI / MEID / serial numbers", PKG_SM_FB, "06", LaunchType.SAMSUNG_SECRET),
        act("act_show_imei", "ShowIMEI Activity", "Direct", "Network & SIM", "Direct launch serviceModeApp_FB ShowIMEI", PKG_SM_FB, "$PKG_SM_FB/com.sec.android.app.modemui.activities.ShowIMEI"),
        SecretCodeItem("sfb_22558463", "Total Call Time", "*#22558463#", "Network & SIM", "Display total lifetime incoming/outgoing call timers", PKG_SM_FB, "22558463", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("sfb_rtn", "RTN View", "*#RTN#", "Network & SIM", "View activation date, life timer, data & refurb status", PKG_SM_FB, "RTN", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("sfb_272886", "Auto Answer Mode", "*#272886#", "Network & SIM", "Hidden Auto Answer toggle for testing", PKG_SM_FB, "272886", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("perso_7465625", "SIM/Network Lock Status", "*#7465625#", "Network & SIM", "Check Network / SP / Sub / CP personalization lock status", PKG_PERSO, "7465625", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("perso_nw", "Network Perso Code", "*#7465625*638*#", "Network & SIM", "Network personalization lock/unlock handler", PKG_PERSO, "7465625*638*", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("perso_sub", "Subset Perso Code", "*#7465625*782*#", "Network & SIM", "Subset personalization lock/unlock handler", PKG_PERSO, "7465625*782*", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("perso_sp", "SP Perso Code", "*#7465625*77*#", "Network & SIM", "Service Provider personalization lock/unlock handler", PKG_PERSO, "7465625*77*", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("perso_cp", "CP Perso Code", "*#7465625*27*#", "Network & SIM", "Content/Corporate personalization lock/unlock handler", PKG_PERSO, "7465625*27*", LaunchType.SAMSUNG_SECRET, true),
        ks("2288379", "PhoneUtil (DeviceKeystring)", "Network & SIM", "PhoneUtilReceiver keystring 2288379"),
        act("act_apn", "Access Point Names (APN)", "Settings", "Network & SIM", "Open cellular APN configuration", PKG_SET, "$PKG_SET/.Settings\$ApnSettingsActivity"),
        act("act_mobnet", "Mobile Network Settings", "Settings", "Network & SIM", "Open SIM management & mobile network settings", PKG_SET, "$PKG_SET/.network.telephony.MobileNetworkActivity"),
        act("act_devopt", "Developer Options", "Settings", "Network & SIM", "Open Android Developer Options", PKG_SET, "$PKG_SET/.DevelopmentSettings"),

        // ════════════════════════════════════════════════════════════════════
        // 4. USB & Logs (SysDump, USBSettings, PhoneUtil, CPDebugLevel)
        // ════════════════════════════════════════════════════════════════════
        SecretCodeItem("usb_0808", "USB Settings", "*#0808#", "USB & Logs", "Switch USB modes: MTP, RNDIS+DM+MODEM, DM+MODEM+ADB, etc.", PKG_USB, "0808", LaunchType.SAMSUNG_SECRET),
        act("act_usb_settings", "USBSettings (Direct)", "Direct", "USB & Logs", "Direct launch com.sec.usbsettings.USBSettings", PKG_USB, "$PKG_USB/.USBSettings"),
        sfb("9900", "SysDump", "Dumpstate, logcat, CP/kernel logs, silent log, low battery dump & delete dumpstate"),
        sfb("99007788", "SysDump Extended (99007788)", "Extended SysDump / CP logging receiver"),
        sfb("7284", "PhoneUtil (USB/UART Switch)", "Switch USB/UART path between PDA (AP) and MODEM (CP)"),
        sfb("0514", "CP Debug Level", "Check/toggle baseband CP debug level"),
        sfb("3214789650", "LBS / Test Mode (3214789650)", "serviceModeApp_FB receiver keystring 3214789650"),
        sfb("66336324", "Modem UI (66336324)", "serviceModeApp_FB receiver keystring 66336324"),
        sfb("66336", "Modem UI / CP (66336)", "serviceModeApp_FB receiver keystring 66336"),
        sfb("03", "NAND Flash Header Read", "serviceModeApp_FB keystring 03 (NandFlashHeaderRead)"),
        act("act_sysdump", "SysDump Activity (Direct)", "Direct", "USB & Logs", "Direct launch serviceModeApp_FB SysDump", PKG_SM_FB, "$PKG_SM_FB/.SysDump"),
        act("act_cpdbg", "CPDebugLevel Activity", "Direct", "USB & Logs", "Direct launch CPDebugLevel", PKG_SM_FB, "$PKG_SM_FB/.CPDebugLevel"),
        act("act_phoneutil", "PhoneUtil Activity", "Direct", "USB & Logs", "Direct launch PhoneUtil (USB/UART AP/CP switch)", PKG_SM_FB, "$PKG_SM_FB/com.sec.android.app.modemui.activities.PhoneUtil"),
        act("act_phoneutil_esc", "PhoneUtil_ESC Activity", "Direct", "USB & Logs", "USB/UART switch including ESC mode", PKG_SM_FB, "$PKG_SM_FB/com.sec.android.app.modemui.activities.PhoneUtil_ESC"),
        act("act_usb_logging", "USB Logging Activity", "Direct", "USB & Logs", "DeviceKeystring UsbLogging configuration", PKG_KEYSTR, "$PKG_KEYSTR/com.sec.android.app.phoneutil.UsbLogging"),
        act("act_smfb_usb", "USBSettings (ModemUI)", "Direct", "USB & Logs", "serviceModeApp_FB USBSettings activity", PKG_SM_FB, "$PKG_SM_FB/com.sec.android.app.modemui.activities.USBSettings"),
        act("act_drparser", "DRParser Keystring IME", "Direct", "USB & Logs", "Samsung DRParser SecretCodeIME", "com.sec.android.app.parser", "com.sec.android.app.parser/.SecretCodeIME"),

        // ════════════════════════════════════════════════════════════════════
        // 5. Wi-Fi & BT (WlanTest + BluetoothAgent)
        // ════════════════════════════════════════════════════════════════════
        SecretCodeItem("wlan_232339", "WLAN Test Mode", "*#232339#", "Wi-Fi & BT", "Wi-Fi TX/RX RF test, MAC loader & RF test mode", PKG_WLAN, "232339", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("wlan_526", "WLAN Test Mode (Alt)", "*#526#", "Wi-Fi & BT", "Alternate keystring to launch Samsung WlanTest", PKG_WLAN, "526", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("wlan_232338", "Wi-Fi MAC Address", "*#232338#", "Wi-Fi & BT", "Display device Wi-Fi MAC address (WlanTest & serviceModeApp_FB)", PKG_WLAN, "232338", LaunchType.SAMSUNG_SECRET),
        act("act_wlantest", "WlanTest Activity", "Direct", "Wi-Fi & BT", "Open WlanTest (BIG_DATA, PCAP_LOGGING, RF test)", PKG_WLAN, "$PKG_WLAN/.WlanTest"),
        act("act_wlanmac", "WlanMacAddress Activity", "Direct", "Wi-Fi & BT", "Open WlanMacAddress viewer", PKG_WLAN, "$PKG_WLAN/.WlanMacAddress"),
        act("act_twttest", "Wi-Fi 6 TWT Test", "Direct", "Wi-Fi & BT", "Target Wake Time (TWT) negotiation, interval & renewal test", PKG_WLAN, "$PKG_WLAN/.TwtTest"),
        act("act_wlan_add", "WlanAddNetworkTest", "Direct", "Wi-Fi & BT", "WlanTest credential/network add test activity", PKG_WLAN, "$PKG_WLAN/.WlanAddNetworkTest"),
        act("act_wifi_info", "WifiInfoActivity (FB)", "Direct", "Wi-Fi & BT", "serviceModeApp_FB Wi-Fi info activity", PKG_SM_FB, "$PKG_SM_FB/.WifiInfoActivity"),
        SecretCodeItem("bt_232337", "Bluetooth MAC Address", "*#232337#", "Wi-Fi & BT", "Display Bluetooth BD address (BluetoothAddrViewer)", PKG_BT, "232337", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("bt_232331", "Bluetooth RF Test", "*#232331#", "Wi-Fi & BT", "Bluetooth RF / DUT test mode", PKG_BT, "232331", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("bt_232330", "Bluetooth Debug (232330)", "*#232330#", "Wi-Fi & BT", "BluetoothKeystringBroadcastReceiver 232330", PKG_BT, "232330", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("bt_533881", "Bluetooth LE DUT (533881)", "*#533881#", "Wi-Fi & BT", "Bluetooth LE Test mode control (533881)", PKG_BT, "533881", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("bt_533880", "Bluetooth LE DUT (533880)", "*#533880#", "Wi-Fi & BT", "Bluetooth LE Test mode control (533880)", PKG_BT, "533880", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("bt_533885", "Bluetooth LE Test (533885)", "*#533885#", "Wi-Fi & BT", "Bluetooth LE 2-wire / RSSI test mode (533885)", PKG_BT, "533885", LaunchType.SAMSUNG_SECRET),

        // ════════════════════════════════════════════════════════════════════
        // 6. Hardware & TSP (HwModuleTest + DeviceKeystring)
        // ════════════════════════════════════════════════════════════════════
        SecretCodeItem("hw_0star", "Hardware Test Menu", "*#0*#", "Hardware & TSP", "LCD RGB, touch grid, sensors, camera, speaker, receiver & vibration", PKG_HW, "0*", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("hw_43788731", "HwModuleTest (43788731)", "*#43788731#", "Hardware & TSP", "HwModuleTestBroadcastReceiver keystring 43788731", PKG_HW, "43788731", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("hw_43788732", "HwModuleTest (43788732)", "*#43788732#", "Hardware & TSP", "HwModuleTestBroadcastReceiver keystring 43788732", PKG_HW, "43788732", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("hw_0437", "HwModuleTest (0437)", "*#0437#", "Hardware & TSP", "HwModuleTestBroadcastReceiver keystring 0437", PKG_HW, "0437", LaunchType.SAMSUNG_SECRET),
        ks("0228", "Battery Status (Fuelgauge)", "Hardware & TSP", "Voltage, ADC, fuelgauge SOC, current & thermistor info"),
        ks("02288", "Battery Status (Eng)", "Hardware & TSP", "Extended engineering battery telemetry"),
        ks("0229", "Battery / Charging Test", "Hardware & TSP", "FactoryKeystring keystring 0229"),
        ks("0782", "RTC Time Read", "Hardware & TSP", "Real-Time Clock readout"),
        ks("0842", "Vibration Test", "Hardware & TSP", "Device vibration motor test"),
        ks("0673", "Melody / Audio Test", "Hardware & TSP", "Speaker / melody audio test"),
        ks("0289", "Melody / Audio Test (Alt)", "Hardware & TSP", "Alternate audio melody test"),
        ks("0283", "Audio Loopback Test", "Hardware & TSP", "Mic-to-speaker/earpiece loopback test"),
        ks("2664", "Touch Screen Test", "Hardware & TSP", "Touchscreen coordinate/draw test"),
        ks("0588", "Proximity Sensor Test", "Hardware & TSP", "Proximity sensor raw readout"),
        ks("0589", "Light Sensor Test", "Hardware & TSP", "Ambient light sensor lux readout"),
        ks("3264", "RAM Version", "Hardware & TSP", "Display LPDDR RAM chip vendor & version"),
        ks("7769", "Sensor Read (7769)", "Hardware & TSP", "Hardware sensor diagnostics"),
        ks("77692", "Sensor Read (77692)", "Hardware & TSP", "FactoryKeystring sensor keystring 77692"),
        ks("77694", "Sensor Read (77694)", "Hardware & TSP", "FactoryKeystring sensor keystring 77694"),
        ks("42663", "Brightness Setting", "Hardware & TSP", "BrightnessReceiver test keystring"),
        ks("737425", "Serial Number Label", "Hardware & TSP", "MainLabelBroadcastReceiver serial label indicator"),
        ks("7594", "Shutdown Setting (7594)", "Hardware & TSP", "Power button shutdown behavior setting"),
        ks("7595", "Shutdown Setting (7595)", "Hardware & TSP", "ShutdownSettingBroadcastReceiver alt keystring"),
        ks("2663", "TSP / Touch FW Update", "Hardware & TSP", "Touch panel firmware version & update screen", true),
        ks("877", "TSP Keystring (877)", "Hardware & TSP", "TspKeyStringBroadcastReceiver keystring 877"),
        ks("46837", "TSP Hover Test (46837)", "Hardware & TSP", "TspKeyStringBroadcastReceiver keystring 46837"),
        ks("80", "TSP Keystring (80)", "Hardware & TSP", "TspKeyStringBroadcastReceiver keystring 80"),
        ks("86824", "TSP Touch (86824)", "Hardware & TSP", "TspKeyStringBroadcastReceiver keystring 86824"),
        ks("8778378", "TSP Test (8778378)", "Hardware & TSP", "TspKeyStringBroadcastReceiver keystring 8778378"),
        ks("36723", "TSP Force (36723)", "Hardware & TSP", "TspKeyStringBroadcastReceiver keystring 36723"),
        act("act_batt_eng", "BatteryStatusEng Activity", "Direct", "Hardware & TSP", "Direct launch BatteryStatusEng", PKG_KEYSTR, "$PKG_KEYSTR/com.sec.android.app.status.BatteryStatusEng"),
        act("act_batt_type", "BattType Activity", "Direct", "Hardware & TSP", "View battery cell type", PKG_KEYSTR, "$PKG_KEYSTR/com.sec.android.app.status.BattType"),
        act("act_light_read", "LightsensorRead Activity", "Direct", "Hardware & TSP", "Direct ambient light sensor viewer", PKG_KEYSTR, "$PKG_KEYSTR/com.sec.android.app.status.LightsensorRead"),
        act("act_touch_noise", "TouchNoise Activity", "Direct", "Hardware & TSP", "Touchscreen noise floor viewer", PKG_KEYSTR, "$PKG_KEYSTR/com.sec.android.tspkeystring.keystring.TouchNoise"),
        act("act_lcd_type", "LcdTypeInfo Activity", "Direct", "Hardware & TSP", "Display panel IC / type info", PKG_KEYSTR, "$PKG_KEYSTR/com.sec.android.app.status.LcdTypeInfo"),
        act("act_rtc", "RTCTimeRead Activity", "Direct", "Hardware & TSP", "Direct RTC clock viewer", PKG_KEYSTR, "$PKG_KEYSTR/com.sec.android.app.status.RTCTimeRead"),
        act("act_failhist", "FailHistRead Activity", "Direct", "Hardware & TSP", "Factory fail history viewer", PKG_KEYSTR, "$PKG_KEYSTR/com.sec.android.app.status.FailHistRead"),
        act("act_abc", "AbcDetailInformation", "Direct", "Hardware & TSP", "Battery/ABC detail info", PKG_KEYSTR, "$PKG_KEYSTR/com.sec.android.app.status.AbcDetailInformation"),
        act("act_cert", "ShowCountryCertInfo", "Direct", "Hardware & TSP", "SAR / regulatory country certification info", PKG_KEYSTR, "$PKG_KEYSTR/com.sec.android.app.status.ShowCountryCertInfo"),
        act("act_hdcp", "HdcpCheckDialog", "Direct", "Hardware & TSP", "Check HDCP status dialog", PKG_KEYSTR, "$PKG_KEYSTR/com.sec.android.app.status.HdcpCheckDialog"),

        // ════════════════════════════════════════════════════════════════════
        // 7. Camera & Info (Version, Camera FW, CSC, OMC, CID, FOTA)
        // ════════════════════════════════════════════════════════════════════
        ks("1234", "SW Version (AP/CP/CSC)", "Camera & Info", "Display AP, CP (baseband) and CSC build versions"),
        ks("9999", "SW Version (Alt)", "Camera & Info", "Version_Receiver keystring 9999"),
        ks("12580*369", "Main Version & RF Cal", "Camera & Info", "AP, CP, CSC, HW revision, and RF calibration date"),
        ks("1111", "FTA SW Version (Keystr)", "Camera & Info", "Version_Receiver FTA SW version"),
        ks("2222", "FTA HW Version (Keystr)", "Camera & Info", "Version_Receiver FTA HW version"),
        ks("0000", "Version Info (0000)", "Camera & Info", "Version_Receiver keystring 0000"),
        ks("4943", "Version Info (4943)", "Camera & Info", "Version_Receiver keystring 4943"),
        ks("278837", "Version Info (278837)", "Camera & Info", "Version_Receiver keystring 278837"),
        ks("99732", "Version Info (99732)", "Camera & Info", "Version_Receiver keystring 99732"),
        SecretCodeItem("cam_34971539", "Camera Firmware Info", "*#34971539#", "Camera & Info", "Camera sensor/module firmware version & details", PKG_CAM, "34971539", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("cam_349715390", "Camera Firmware (Alt)", "*#349715390#", "Camera & Info", "Alternate camera FW handler", PKG_CAM, "349715390", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("cam_7412365", "Camera Test (7412365)", "*#7412365#", "Camera & Info", "CameraBroadcastReceiver keystring 7412365", PKG_CAM, "7412365", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("cam_4562580", "Camera Menu (4562580)", "*#4562580#", "Camera & Info", "CameraBroadcastReceiver keystring 4562580", PKG_CAM, "4562580", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("fota_8736364", "FOTA / Update Menu", "*#8736364#", "Camera & Info", "Samsung wssyncmldm FOTA secret code menu", PKG_FOTA, "8736364", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("omc_6628378", "OMC Agent Hidden Menu", "*#6628378#", "Camera & Info", "OMC / carrier config hidden menu", PKG_OMC, "6628378", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("omc_66283782", "OMC Agent Menu (Alt)", "*#66283782#", "Camera & Info", "OMC hidden menu receiver alt", PKG_OMC, "66283782", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("csc_9920", "CSC Receiver (9920)", "*#9920#", "Camera & Info", "Samsung CSC verification / update receiver", PKG_CSC, "9920", LaunchType.SAMSUNG_SECRET),
        SecretCodeItem("cid_27262826", "Preconfig / CSC Selector", "*#27262826#", "Camera & Info", "CID Manager Preconfig (changing CSC can wipe data!)", PKG_CID, "27262826", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("cid_272837883", "CID Preconfig (272837883)", "*#272837883#", "Camera & Info", "CIDManager PreconfigReceiver keystring", PKG_CID, "272837883", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("cid_long1", "CID Preconfig (Long 1)", "*#22623277326634424320#", "Camera & Info", "CIDManager PreconfigReceiver", PKG_CID, "22623277326634424320", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("cid_long2", "CID Preconfig (Long 2)", "*#83052020100812173552301071192687#", "Camera & Info", "CIDManager PreconfigReceiver", PKG_CID, "83052020100812173552301071192687", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("cid_long3", "CID Preconfig (Long 3)", "*#3472867046185743#", "Camera & Info", "CIDManager PreconfigReceiver", PKG_CID, "3472867046185743", LaunchType.SAMSUNG_SECRET, true),

        // ════════════════════════════════════════════════════════════════════
        // 8. Factory / Caution (Reset, DataCreate, Automation, remaining DeviceKeystring)
        // ════════════════════════════════════════════════════════════════════
        sm("2767*2878", "Custom E2P Reset", "CAUTION: Legacy Samsung E2P/NV reset handler in ModemServiceMode", true),
        ks("767*2878", "Factory Reset (767*2878)", "Factory / Caution", "CAUTION: FactoryKeyString reset code", true),
        SecretCodeItem("sfb_773738", "Reset Total Call Time", "*#773738#", "Factory / Caution", "CAUTION: Resets lifetime call timers", PKG_SM_FB, "773738", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("dc_3282", "DataCreate (3282)", "*#3282*727336*#", "Factory / Caution", "Samsung DataCreate state/log tool", PKG_DATA, "3282*727336*", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("dc_3282b", "DataCreate (273283*255*3282*)", "*#273283*255*3282*#", "Factory / Caution", "Samsung DataCreate copy tool", PKG_DATA, "273283*255*3282*", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("dc_663282", "DataCreate (273283*255*663282*)", "*#273283*255*663282*#", "Factory / Caution", "Samsung DataCreate media copy tool", PKG_DATA, "273283*255*663282*", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("auto_638", "Automation Test (638)", "*#638#", "Factory / Caution", "com.sec.automation receiver keystring", PKG_AUTO, "638", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("fac_7547", "Protected Factory (7547)", "*#7547#", "Factory / Caution", "com.sec.facatfunction receiver keystring", PKG_FAC, "7547", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("fac_08", "Protected Factory (08)", "*#08#", "Factory / Caution", "com.sec.facatfunction receiver keystring", PKG_FAC, "08", LaunchType.SAMSUNG_SECRET, true),
        SecretCodeItem("fac_9998", "Factory Test (9998*3288)", "*#9998*3288#", "Factory / Caution", "Factory/facatfunction receiver keystring", PKG_FAC, "9998*3288", LaunchType.SAMSUNG_SECRET, true),
        ks("272447", "FactoryKeystring (272447)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("22888973", "FactoryKeystring (22888973)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("251", "FactoryKeystring / Data (251)", "Factory / Caution", "DeviceKeystring & DataCreate code 251", true),
        ks("250", "FactoryKeystring / Data (250)", "Factory / Caution", "DeviceKeystring & DataCreate code 250", true),
        ks("350", "FactoryKeystring (350)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("5238973", "FactoryKeystring (5238973)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("4327", "FactoryKeystring (4327)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("22235", "FactoryKeystring (22235)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("4378873", "FactoryKeystring (4378873)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("7736", "FactoryKeystring (7736)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("77368378", "FactoryKeystring (77368378)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("3736", "FactoryKeystring (3736)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("77361379", "FactoryKeystring (77361379)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("1004", "FactoryKeystring (1004)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("87976633", "FactoryKeystring (87976633)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("07", "FactoryKeystring (07)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("7328735824", "FactoryKeystring (7328735824)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("22228378", "FactoryKeystring (22228378)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("266536966", "FactoryKeystring (266536966)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("6070", "FactoryKeystring (6070)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("1105", "FactoryKeystring (1105)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("1106", "FactoryKeystring (1106)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("726387", "FactoryKeystring (726387)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("26732875", "FactoryKeystring (26732875)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("435517", "FactoryKeystring (435517)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("001120", "FactoryKeystring (001120)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("6364366633", "FactoryKeystring (6364366633)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("0775", "FactoryKeystring (0775)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("27743", "FactoryKeystring (27743)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("1470", "FactoryKeystring (1470)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("1471", "FactoryKeystring (1471)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("3833", "FactoryKeystring (3833)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("35789", "FactoryKeystring (35789)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("3215987", "FactoryKeystring (3215987)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("297277", "FactoryKeystring (297277)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("3226", "FactoryKeystring (3226)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("2272", "FactoryKeystring (2272)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("4747", "FactoryKeystring (4747)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("022884478", "FactoryKeystring (022884478)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("362", "FactoryKeystring (362)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("7676", "FactoryKeystring (7676)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("15987", "FactoryKeystring (15987)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("159874", "FactoryKeystring (159874)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("4562580", "FactoryKeystring (4562580)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("32266", "FactoryKeystring (32266)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("8213", "FactoryKeystring (8213)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("0212", "FactoryKeystring (0212)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("5442", "FactoryKeystring (5442)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("66867", "FactoryKeystring (66867)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("5395377", "FactoryKeystring (5395377)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("88", "FactoryKeystring (88)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("7785", "FactoryKeystring (7785)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("576", "FactoryKeystring (576)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("31597", "FactoryKeystring (31597)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("19242022", "FactoryKeystring (19242022)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true),
        ks("33586", "FactoryKeystring (33586)", "Factory / Caution", "Manifest-verified DeviceKeystring code", true)
    )

    suspend fun launchCustomCode(rawCode: String): String = withContext(Dispatchers.IO) {
        val cleaned = rawCode.trim()
            .removePrefix("*#*#").removeSuffix("#*#*")
            .removePrefix("*#").removeSuffix("#")
            .trim()
        if (cleaned.isBlank()) return@withContext "Enter a secret code host (e.g. 0011, 2263, 467)."
        val q = RootShell.quote("android_secret_code://$cleaned")
        val cmd = "am broadcast -a com.samsung.android.action.SECRET_CODE -d $q >/dev/null 2>&1; " +
            "am broadcast -a android.provider.Telephony.SECRET_CODE -d $q >/dev/null 2>&1"
        val res = RootShell.run(cmd, 8)
        if (res.success) "✓ Broadcast secret code: $cleaned" else "✗ Broadcast failed: ${res.output}"
    }

    suspend fun launch(id: String): String = withContext(Dispatchers.IO) {
        val item = allCodes.firstOrNull { it.id == id }
            ?: return@withContext launchCustomCode(id)
        launch(item)
    }

    suspend fun launch(item: SecretCodeItem): String = withContext(Dispatchers.IO) {
        val cmd = when (item.launchType) {
            LaunchType.SAMSUNG_SECRET -> {
                val uri = RootShell.quote("android_secret_code://${item.target}")
                val pkgFlag = if (item.pkg.isNotBlank()) "-p ${RootShell.quote(item.pkg)}" else ""
                "am broadcast -a com.samsung.android.action.SECRET_CODE -d $uri $pkgFlag"
            }
            LaunchType.TELEPHONY_SECRET -> {
                val uri = RootShell.quote("android_secret_code://${item.target}")
                val pkgFlag = if (item.pkg.isNotBlank()) "-p ${RootShell.quote(item.pkg)}" else ""
                "am broadcast -a android.provider.Telephony.SECRET_CODE -d $uri $pkgFlag"
            }
            LaunchType.ACTIVITY -> {
                "am start -n ${RootShell.quote(item.target)}"
            }
        }
        val res = RootShell.run(cmd, 10)
        if (res.success && !res.output.contains("Error type 3") && !res.output.contains("does not exist")) {
            "✓ Launched ${item.title} (${item.code})"
        } else {
            "✗ Launch failed for ${item.code}: ${res.output.trim().ifBlank { "no receiver/activity response" }}"
        }
    }
}
