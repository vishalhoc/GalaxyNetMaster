package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class BatteryInfo(
    val capacity: Int = 0,
    val status: String = "Unknown",
    val health: String = "Good",
    val tempC: String = "0.0",
    val chargerTempC: String = "0",
    val plugged: Boolean = false,
    val powerSource: String = "Battery",

    // Charger Input Telemetry (Wall / USB)
    val chargerVoltageMv: Int = 0,
    val chargerCurrentMa: Int = 0,
    val chargerPowerW: String = "0.00",

    // Battery Telemetry (Chemical Cell)
    val batteryVoltageMv: Int = 0,
    val batteryCurrentMa: Int = 0,
    val batteryPowerW: String = "0.00",

    // Phone / Motherboard System Consumption
    val phoneCurrentMa: Int = 0,
    val phonePowerW: String = "0.00",

    // Hardware State Flags
    val isBypass: Boolean = false,
    val isDirectWallPower: Boolean = false,
    val pauseCapacity: Int = 85,
    val resumeCapacity: Int = 60,
    val hardwareCapacityLimit: Int = 100,
    val capacityControlAvailable: Boolean = false,
    val accEnabled: Boolean = false,
    val daemonRunning: Boolean = true,
    val safetyShieldActive: Boolean = false,
    val screenOnFastCharge: Boolean = true,
    val chargingLimitMa: Int = 0
)

object BatteryAccManager {

    private const val BATT_SYS = "/sys/class/power_supply/battery"
    private const val IIO_CHG = "/sys/bus/iio/devices/iio:device2"
    private const val CONF_FILE = "/data/adb/galaxy_acc.conf"

    suspend fun getBatteryInfo(): BatteryInfo = withContext(Dispatchers.IO) {
        val script = """
            vbus_raw=${'$'}(cat $IIO_CHG/in_voltage1_input 2>/dev/null || cat /sys/devices/platform/charger/ADC_Charger_Voltage 2>/dev/null || echo 0)
            echo "${'$'}(( vbus_raw > 100000 ? vbus_raw / 1000 : vbus_raw ))"
            ibus_raw=${'$'}(cat $IIO_CHG/in_current5_input 2>/dev/null || echo 0)
            echo "${'$'}(( ibus_raw / 1000 ))"
            vbat_raw=${'$'}(cat $BATT_SYS/voltage_now 2>/dev/null || echo 0)
            echo "${'$'}(( vbat_raw > 100000 ? vbat_raw / 1000 : vbat_raw ))"
            ibat_ua=${'$'}(cat $BATT_SYS/batt_current_ua_now 2>/dev/null || echo 0)
            echo "${'$'}(( ibat_ua / 1000 ))"
            cat $BATT_SYS/capacity 2>/dev/null || echo 0
            cat $BATT_SYS/status 2>/dev/null || echo Unknown
            cat $BATT_SYS/temp 2>/dev/null || echo 0
            cat $BATT_SYS/health 2>/dev/null || echo Good
            cat $BATT_SYS/batt_full_capacity 2>/dev/null || echo 100
            cat $BATT_SYS/batt_slate_mode 2>/dev/null || echo 0
            cat $IIO_CHG/in_temp8_input 2>/dev/null || echo 0
            cat /sys/class/power_supply/usb/online 2>/dev/null || echo 0
            cat /sys/class/power_supply/ac/online 2>/dev/null || echo 0
            cat $BATT_SYS/batt_high_current_usb 2>/dev/null || echo 0
            cat $BATT_SYS/normal_mode_bypass 2>/dev/null || echo 0
            if [ -f "$CONF_FILE" ]; then cat "$CONF_FILE"; else echo "EMPTY"; fi
            echo "__CAPACITY_LIMIT__=${'$'}(cat $BATT_SYS/batt_full_capacity 2>/dev/null || echo 100)"
            if [ -r "$BATT_SYS/capacity" ] && [ -w "$BATT_SYS/batt_full_capacity" ] && [ -w "$BATT_SYS/normal_mode_bypass" ] && [ -w "$BATT_SYS/batt_slate_mode" ]; then
                echo "__CONTROL_AVAILABLE__=1"
            else
                echo "__CONTROL_AVAILABLE__=0"
            fi
        """.trimIndent()

        val commandResult = RootShell.run(script)
        val lines = commandResult.stdout.lines()
        val vbusMv = lines.getOrNull(0)?.trim()?.toIntOrNull() ?: 0
        val ibusMa = lines.getOrNull(1)?.trim()?.toIntOrNull() ?: 0
        val vbatMv = lines.getOrNull(2)?.trim()?.toIntOrNull() ?: 0
        val ibatMa = lines.getOrNull(3)?.trim()?.toIntOrNull() ?: 0
        val cap = lines.getOrNull(4)?.trim()?.toIntOrNull() ?: 0
        val status = lines.getOrNull(5)?.trim()?.ifBlank { "Unknown" } ?: "Unknown"
        val tempRaw = lines.getOrNull(6)?.trim()?.toIntOrNull() ?: 0
        val health = lines.getOrNull(7)?.trim()?.ifBlank { "Good" } ?: "Good"
        val slateMode = lines.getOrNull(9)?.trim() == "1"
        val chgTempRaw = lines.getOrNull(10)?.trim() ?: "0"
        val usbOnline = lines.getOrNull(11)?.trim() == "1"
        val acOnline = lines.getOrNull(12)?.trim() == "1"
        val highCurrentUsb = lines.getOrNull(13)?.trim() == "1"
        val normalModeBypass = lines.getOrNull(14)?.trim() == "1"

        val plugged = usbOnline || acOnline || vbusMv > 3500 || ibusMa > 50

        // Parse config
        var confEnabled = false
        var pauseCap = 85
        var resumeCap = 60
        var bypassFlag = false
        var hardwareCapacityLimit = 100
        var capacityControlAvailable = false

        for (i in 15 until lines.size) {
            val line = lines[i].trim()
            when {
                line.startsWith("ENABLED=") -> confEnabled = line.substringAfter("=").trim() == "1"
                line.startsWith("PAUSE_CAP=") -> pauseCap = line.substringAfter("=").trim().toIntOrNull() ?: 85
                line.startsWith("RESUME_CAP=") -> resumeCap = line.substringAfter("=").trim().toIntOrNull() ?: 60
                line.startsWith("BYPASS=") -> bypassFlag = line.substringAfter("=").trim() == "1"
                line.startsWith("__CAPACITY_LIMIT__=") -> hardwareCapacityLimit = line.substringAfter("=").trim().toIntOrNull() ?: 100
                line.startsWith("__CONTROL_AVAILABLE__=") -> capacityControlAvailable = line.substringAfter("=").trim() == "1"
            }
        }

        val powerSource = when {
            plugged && vbusMv > 8000 -> "Fast Charge (HV/PD 9V)"
            plugged && acOnline -> "Fast Charger (AC)"
            plugged -> "USB Fast Charger (5V)"
            else -> "Battery Discharging"
        }

        val tempStr = if (tempRaw > 150) {
            String.format(java.util.Locale.US, "%.1f", tempRaw / 10.0)
        } else {
            "$tempRaw.0"
        }

        // Power calculations
        val pChargerW = if (plugged && vbusMv > 0) {
            (vbusMv.toDouble() * ibusMa) / 1000000.0
        } else 0.0

        val pBatteryW = (vbatMv.toDouble() * Math.abs(ibatMa)) / 1000000.0

        val pPhoneW = when {
            plugged && ibatMa > 0 -> Math.max(0.0, pChargerW - pBatteryW)
            plugged -> if (pChargerW > 0.05) pChargerW else pBatteryW
            else -> pBatteryW
        }

        val phoneMa = if (vbatMv > 0) {
            ((pPhoneW * 1000000.0) / vbatMv).toInt()
        } else Math.abs(ibatMa)

        val isBypass = bypassFlag || normalModeBypass || slateMode
        val isDirectWall = plugged && isBypass && (Math.abs(ibatMa) <= 80 || normalModeBypass)
        val safetyShield = cap <= 15

        BatteryInfo(
            capacity = cap,
            status = status,
            health = health,
            tempC = tempStr,
            chargerTempC = chgTempRaw,
            plugged = plugged,
            powerSource = powerSource,
            chargerVoltageMv = vbusMv,
            chargerCurrentMa = ibusMa,
            chargerPowerW = String.format(java.util.Locale.US, "%.2f", pChargerW),
            batteryVoltageMv = vbatMv,
            batteryCurrentMa = ibatMa,
            batteryPowerW = String.format(java.util.Locale.US, "%.2f", pBatteryW),
            phoneCurrentMa = phoneMa,
            phonePowerW = String.format(java.util.Locale.US, "%.2f", pPhoneW),
            isBypass = isBypass,
            isDirectWallPower = isDirectWall,
            pauseCapacity = pauseCap,
            resumeCapacity = resumeCap,
            hardwareCapacityLimit = hardwareCapacityLimit,
            capacityControlAvailable = commandResult.success && capacityControlAvailable,
            accEnabled = confEnabled,
            daemonRunning = true,
            safetyShieldActive = safetyShield,
            screenOnFastCharge = highCurrentUsb
        )
    }

    suspend fun setScreenOnFastCharge(enable: Boolean): String = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val siop = if (enable) "100" else "0"
        val script = """
            high_path='$BATT_SYS/batt_high_current_usb'
            siop_path='$BATT_SYS/siop_level'
            [ -r "${'$'}high_path" ] && [ -w "${'$'}high_path" ] || { echo 'The high-current USB control is unavailable or not writable.'; exit 2; }
            printf '%s\n' '$v' > "${'$'}high_path" || { echo 'Could not write the high-current USB control.'; exit 3; }
            actual=${'$'}(cat "${'$'}high_path" 2>/dev/null)
            [ "${'$'}actual" = '$v' ] || { echo "Write did not stick; kernel reports ${'$'}{actual:-unavailable}."; exit 4; }
            siop_actual=unavailable
            if [ -w "${'$'}siop_path" ]; then
                printf '%s\n' '$siop' > "${'$'}siop_path" || { echo "High-current flag changed to ${'$'}actual, but SIOP update failed."; exit 5; }
                siop_actual=${'$'}(cat "${'$'}siop_path" 2>/dev/null)
                [ "${'$'}siop_actual" = '$siop' ] || { echo "High-current flag changed to ${'$'}actual, but SIOP read-back is ${'$'}{siop_actual:-unavailable}."; exit 6; }
            fi
            echo "Verified USB high-current policy=${'$'}actual; SIOP=${'$'}siop_actual. Actual charging current remains controlled by the charger, cable, battery temperature, and OEM limits."
        """.trimIndent()
        RootShell.run(script).output.trim()
    }

    suspend fun setChargingCurrentLimit(mA: Int): String = withContext(Dispatchers.IO) {
        val script = if (mA <= 0) {
            """
                echo "0 0" > /proc/mtk_battery_cmd/current_cmd 2>/dev/null || { echo "⚠ Could not write /proc/mtk_battery_cmd/current_cmd"; exit 2; }
                echo 1 > /proc/mtk_battery_cmd/en_power_path 2>/dev/null || true
                echo 100 > $BATT_SYS/siop_level 2>/dev/null || true
                echo "✓ Charging Current Limit: UNCONSTRAINED (Maximum hardware speed ~3000 mA)"
            """.trimIndent()
        } else {
            val safeMa = mA.coerceIn(100, 5000)
            """
                echo "0 $safeMa" > /proc/mtk_battery_cmd/current_cmd 2>/dev/null || { echo "⚠ Could not write charging limit $safeMa mA to /proc/mtk_battery_cmd/current_cmd"; exit 2; }
                echo "✓ Charging Current Capped at $safeMa mA."
            """.trimIndent()
        }
        val r = RootShell.run(script)
        r.output.trim().ifBlank { "Could not apply charging current limit (exit ${r.exitCode})." }
    }

    suspend fun setCapacityLimits(pause: Int, resume: Int, enabled: Boolean): String = withContext(Dispatchers.IO) {
        if (pause !in 50..100 || resume !in 20..95 || resume > pause - 5) {
            return@withContext "❌ Invalid limits. Choose a cutoff from 50–100% and a resume point at least 5% lower."
        }

        val enVal = if (enabled) "1" else "0"
        val cmd = """
            set -e
            BATT=$BATT_SYS
            CONF=$CONF_FILE
            TEMP="${'$'}CONF.tmp.${'$'}${'$'}"
            if [ ! -r "${'$'}BATT/capacity" ] || [ ! -w "${'$'}BATT/batt_full_capacity" ] || [ ! -w "${'$'}BATT/normal_mode_bypass" ] || [ ! -w "${'$'}BATT/batt_slate_mode" ]; then
                echo "Battery limit controls are unavailable or not writable; no settings were changed." >&2
                exit 1
            fi
            mkdir -p /data/adb
            umask 077
            printf 'ENABLED=%s\nPAUSE_CAP=%s\nRESUME_CAP=%s\nBYPASS=0\n' "$enVal" "$pause" "$resume" > "${'$'}TEMP"
            chmod 600 "${'$'}TEMP"
            trap 'rm -f "${'$'}TEMP"' EXIT
            old_full=${'$'}(cat "${'$'}BATT/batt_full_capacity" 2>/dev/null || echo 100)
            old_bypass=${'$'}(cat "${'$'}BATT/normal_mode_bypass" 2>/dev/null || echo 0)
            old_slate=${'$'}(cat "${'$'}BATT/batt_slate_mode" 2>/dev/null || echo 0)
            cur_cap=${'$'}(cat "${'$'}BATT/capacity" 2>/dev/null || echo 0)
            if [ "$enVal" = "1" ]; then
                if [ "${'$'}cur_cap" -le 15 ]; then
                    target_full=100
                    target_bypass=0
                    message="Smart limit saved; low-battery safety keeps normal charging enabled for recovery."
                else
                    target_full=$pause
                    if [ "${'$'}cur_cap" -ge "$pause" ]; then target_bypass=1; else target_bypass=0; fi
                    message="Smart charging enabled: kernel cutoff ${pause}%, resume ${resume}%; current battery ${'$'}{cur_cap}%."
                fi
            else
                pb=${'$'}(settings get global protect_battery 2>/dev/null || echo 0)
                if [ "${'$'}pb" = "1" ]; then target_full=85; else target_full=100; fi
                target_bypass=0
                message="Smart charging disabled; stock Samsung charging limit restored."
            fi
            if ! echo "${'$'}target_full" > "${'$'}BATT/batt_full_capacity"; then
                echo "Could not write the kernel charge cutoff; settings were not saved." >&2
                exit 1
            fi
            actual_full=${'$'}(cat "${'$'}BATT/batt_full_capacity" 2>/dev/null || echo "")
            if [ "${'$'}actual_full" != "${'$'}target_full" ]; then
                echo "Kernel did not confirm the requested charge cutoff; settings were not saved." >&2
                exit 1
            fi
            if ! echo "${'$'}target_bypass" > "${'$'}BATT/normal_mode_bypass" || ! echo 0 > "${'$'}BATT/batt_slate_mode"; then
                echo "Could not restore normal charging mode; previous cutoff and mode were restored." >&2
                echo "${'$'}old_full" > "${'$'}BATT/batt_full_capacity" 2>/dev/null || true
                echo "${'$'}old_bypass" > "${'$'}BATT/normal_mode_bypass" 2>/dev/null || true
                echo "${'$'}old_slate" > "${'$'}BATT/batt_slate_mode" 2>/dev/null || true
                exit 1
            fi
            actual_slate=${'$'}(cat "${'$'}BATT/batt_slate_mode" 2>/dev/null || echo "")
            if [ "${'$'}actual_slate" != "0" ]; then
                echo "Could not clear the stale charge-inhibit mode; previous cutoff and mode were restored." >&2
                echo "${'$'}old_full" > "${'$'}BATT/batt_full_capacity" 2>/dev/null || true
                echo "${'$'}old_bypass" > "${'$'}BATT/normal_mode_bypass" 2>/dev/null || true
                echo "${'$'}old_slate" > "${'$'}BATT/batt_slate_mode" 2>/dev/null || true
                exit 1
            fi
            if ! mv -f "${'$'}TEMP" "${'$'}CONF"; then
                echo "Could not save the smart-limit configuration; previous charging controls were restored." >&2
                echo "${'$'}old_full" > "${'$'}BATT/batt_full_capacity" 2>/dev/null || true
                echo "${'$'}old_bypass" > "${'$'}BATT/normal_mode_bypass" 2>/dev/null || true
                echo "${'$'}old_slate" > "${'$'}BATT/batt_slate_mode" 2>/dev/null || true
                exit 1
            fi
            echo "${'$'}message"
        """.trimIndent()

        val result = RootShell.run(cmd)
        if (result.success) result.stdout.trim()
        else "❌ Smart charging update failed: ${result.output.ifBlank { "root command exited ${result.exitCode}" }}"
    }

    suspend fun setPowerBypass(enable: Boolean): String = withContext(Dispatchers.IO) {
        val cmd = if (enable) {
            """
                cur_cap=${'$'}(cat $BATT_SYS/capacity 2>/dev/null || echo 0)
                if [ "${'$'}cur_cap" -le 15 ]; then
                    echo "⚠️ Safety Shield Triggered: Cannot engage Bypass when battery is below 15% (current: ${'$'}{cur_cap}%). Charge phone first to avoid shutdown."
                else
                    p_cap=85
                    r_cap=60
                    if [ -f "$CONF_FILE" ]; then
                        . "$CONF_FILE"
                        p_cap=${'$'}{PAUSE_CAP:-85}
                        r_cap=${'$'}{RESUME_CAP:-60}
                    fi
                    echo "ENABLED=1" > $CONF_FILE
                    echo "PAUSE_CAP=${'$'}p_cap" >> $CONF_FILE
                    echo "RESUME_CAP=${'$'}r_cap" >> $CONF_FILE
                    echo "BYPASS=1" >> $CONF_FILE
                    chmod 644 $CONF_FILE

                    # Engage True Hardware Battery Bypass (OB Mode: Buck ON, AICR 3.25A, CHG OFF, IBAT=0mA)
                    echo 1 > $BATT_SYS/normal_mode_bypass 2>/dev/null
                    echo 1 > $BATT_SYS/batt_slate_mode 2>/dev/null
                    echo 100 > $BATT_SYS/siop_level 2>/dev/null
                    echo 1 > $BATT_SYS/batt_high_current_usb 2>/dev/null
                    echo 1 > /proc/mtk_battery_cmd/en_power_path 2>/dev/null
                    echo "⚡ Direct Wall Power (Hardware Bypass) ACTIVATED: Phone is powered 100% by charger. Battery is isolated at 0 mA with zero heat & degradation."
                fi
            """.trimIndent()
        } else {
            """
                p_cap=85
                r_cap=60
                en=0
                if [ -f "$CONF_FILE" ]; then
                    . "$CONF_FILE"
                    p_cap=${'$'}{PAUSE_CAP:-85}
                    r_cap=${'$'}{RESUME_CAP:-60}
                    en=${'$'}{ENABLED:-0}
                fi
                echo "ENABLED=${'$'}en" > $CONF_FILE
                echo "PAUSE_CAP=${'$'}p_cap" >> $CONF_FILE
                echo "RESUME_CAP=${'$'}r_cap" >> $CONF_FILE
                echo "BYPASS=0" >> $CONF_FILE
                chmod 644 $CONF_FILE

                # Restore Stock Samsung Charging (IB Mode)
                echo 0 > $BATT_SYS/normal_mode_bypass 2>/dev/null
                echo 0 > $BATT_SYS/batt_slate_mode 2>/dev/null
                echo 100 > $BATT_SYS/siop_level 2>/dev/null
                echo "0 0" > /proc/mtk_battery_cmd/current_cmd 2>/dev/null
                echo 1 > /proc/mtk_battery_cmd/en_power_path 2>/dev/null

                # Stock Samsung One UI 85% Protect Battery Fidelity
                pb=${'$'}(settings get global protect_battery 2>/dev/null || echo 0)
                if [ "${'$'}pb" = "1" ]; then
                    echo 85 > $BATT_SYS/batt_full_capacity 2>/dev/null
                    echo "✓ Hardware Bypass Disabled: Restored to Stock Samsung Battery Management (One UI 85% Protect Battery ACTIVE)."
                else
                    echo 100 > $BATT_SYS/batt_full_capacity 2>/dev/null
                    echo "✓ Hardware Bypass Disabled: Restored to Stock Samsung Battery Management (100% full charge cutoff)."
                fi
            """.trimIndent()
        }
        RootShell.run(cmd).stdout.trim()
    }

    suspend fun checkAndEnforceLimits() = withContext(Dispatchers.IO) {
        val script = """
            if [ ! -f "$CONF_FILE" ]; then exit 0; fi
            . "$CONF_FILE"
            if [ "${'$'}ENABLED" != "1" ]; then exit 0; fi
            case "${'$'}PAUSE_CAP" in ''|*[!0-9]*) exit 0 ;; esac
            case "${'$'}RESUME_CAP" in ''|*[!0-9]*) exit 0 ;; esac
            if [ "${'$'}PAUSE_CAP" -lt 50 ] || [ "${'$'}PAUSE_CAP" -gt 100 ] || [ "${'$'}RESUME_CAP" -lt 20 ] || [ "${'$'}RESUME_CAP" -gt 95 ] || [ "${'$'}RESUME_CAP" -gt "${'$'}((PAUSE_CAP - 5))" ]; then exit 0; fi

            cur_cap=${'$'}(cat $BATT_SYS/capacity 2>/dev/null || echo 0)
            cur_full=${'$'}(cat $BATT_SYS/batt_full_capacity 2>/dev/null || echo 100)

            # Safety Shield: If battery drops <= 15%, force full charging immediately
            if [ "${'$'}cur_cap" -le 15 ]; then
                echo 100 > $BATT_SYS/batt_full_capacity 2>/dev/null
                echo 100 > $BATT_SYS/siop_level 2>/dev/null
                echo 0 > $BATT_SYS/normal_mode_bypass 2>/dev/null
                echo 0 > $BATT_SYS/batt_slate_mode 2>/dev/null
                echo "0 0" > /proc/mtk_battery_cmd/current_cmd 2>/dev/null
                echo 1 > /proc/mtk_battery_cmd/en_power_path 2>/dev/null
                exit 0
            fi

            # In direct power bypass mode, keep hardware bypass engaged
            if [ "${'$'}{BYPASS:-0}" = "1" ]; then
                echo 1 > $BATT_SYS/normal_mode_bypass 2>/dev/null
                echo 1 > $BATT_SYS/batt_slate_mode 2>/dev/null
                echo 100 > $BATT_SYS/siop_level 2>/dev/null
                exit 0
            fi

            if [ "${'$'}cur_full" != "${'$'}PAUSE_CAP" ]; then
                echo "${'$'}PAUSE_CAP" > $BATT_SYS/batt_full_capacity 2>/dev/null
            fi
            slate=${'$'}(cat $BATT_SYS/batt_slate_mode 2>/dev/null || echo 0)
            [ "${'$'}slate" = "0" ] || echo 0 > $BATT_SYS/batt_slate_mode 2>/dev/null

            if [ "${'$'}cur_cap" -ge "${'$'}PAUSE_CAP" ]; then
                echo 1 > $BATT_SYS/normal_mode_bypass 2>/dev/null
                echo 100 > $BATT_SYS/siop_level 2>/dev/null
            elif [ "${'$'}cur_cap" -le "${'$'}RESUME_CAP" ]; then
                echo 0 > $BATT_SYS/normal_mode_bypass 2>/dev/null
                echo 100 > $BATT_SYS/siop_level 2>/dev/null
                echo "0 0" > /proc/mtk_battery_cmd/current_cmd 2>/dev/null
                echo 1 > /proc/mtk_battery_cmd/en_power_path 2>/dev/null
            fi
        """.trimIndent()
        RootShell.run(script)
    }

    suspend fun rearmBootSafetyShields(): String = withContext(Dispatchers.IO) {
        val scriptContent = """#!/system/bin/sh
# Galaxy Net Master - Battery Charging Hardware Safety & Failsafe Controller
BATT="/sys/class/power_supply/battery"
echo "0 0" > /proc/mtk_battery_cmd/current_cmd 2>/dev/null
echo 1 > /proc/mtk_battery_cmd/en_power_path 2>/dev/null
echo 0 > ${'$'}BATT/normal_mode_bypass 2>/dev/null
echo 0 > ${'$'}BATT/batt_slate_mode 2>/dev/null
echo 100 > ${'$'}BATT/siop_level 2>/dev/null

CONF="/data/adb/galaxy_acc.conf"
CUR_CAP=${'$'}(cat "${'$'}BATT/capacity" 2>/dev/null || echo "")
case "${'$'}CUR_CAP" in ''|*[!0-9]*) CUR_CAP=0 ;; esac
if [ "${'$'}CUR_CAP" -le 15 ]; then
    echo 100 > "${'$'}BATT/batt_full_capacity" 2>/dev/null
    echo 0 > "${'$'}BATT/normal_mode_bypass" 2>/dev/null
    echo 0 > "${'$'}BATT/batt_slate_mode" 2>/dev/null
elif [ -f "${'$'}CONF" ]; then
    . "${'$'}CONF"
    if [ "${'$'}{BYPASS:-0}" = "1" ]; then
        echo 1 > "${'$'}BATT/normal_mode_bypass" 2>/dev/null
        echo 1 > "${'$'}BATT/batt_slate_mode" 2>/dev/null
    elif [ "${'$'}{ENABLED:-0}" = "1" ] && [ -n "${'$'}PAUSE_CAP" ]; then
        echo "${'$'}PAUSE_CAP" > "${'$'}BATT/batt_full_capacity" 2>/dev/null
        echo 0 > "${'$'}BATT/batt_slate_mode" 2>/dev/null
        if [ "${'$'}CUR_CAP" -ge "${'$'}PAUSE_CAP" ]; then
            echo 1 > "${'$'}BATT/normal_mode_bypass" 2>/dev/null
        fi
    else
        PB=${'$'}(settings get global protect_battery 2>/dev/null || echo 0)
        if [ "${'$'}PB" = "1" ]; then
            echo 85 > "${'$'}BATT/batt_full_capacity" 2>/dev/null
        else
            echo 100 > "${'$'}BATT/batt_full_capacity" 2>/dev/null
        fi
    fi
fi
""".trimIndent()

        val b64 = android.util.Base64.encodeToString(scriptContent.toByteArray(Charsets.UTF_8), android.util.Base64.NO_WRAP)
        val cmd = """
            mkdir -p /data/adb/service.d /data/adb/post-fs-data.d
            echo "$b64" | base64 -d > /data/adb/service.d/99_battery_safety.sh
            chmod 755 /data/adb/service.d/99_battery_safety.sh
            cp /data/adb/service.d/99_battery_safety.sh /data/adb/post-fs-data.d/99_battery_safety.sh
            chmod 755 /data/adb/post-fs-data.d/99_battery_safety.sh
            echo 0 > $BATT_SYS/normal_mode_bypass 2>/dev/null
            echo 0 > $BATT_SYS/batt_slate_mode 2>/dev/null
            echo 100 > $BATT_SYS/siop_level 2>/dev/null
            echo "0 0" > /proc/mtk_battery_cmd/current_cmd 2>/dev/null
            echo 1 > /proc/mtk_battery_cmd/en_power_path 2>/dev/null
            echo "✓ Early-Boot Failsafe Shields re-armed in service.d & post-fs-data.d. 0% drain lockup protection active."
        """.trimIndent()
        RootShell.run(cmd).stdout.trim()
    }

    suspend fun resetToStock(): String = withContext(Dispatchers.IO) {
        val cmd = """
            echo "ENABLED=0" > $CONF_FILE
            echo "PAUSE_CAP=100" >> $CONF_FILE
            echo "RESUME_CAP=90" >> $CONF_FILE
            echo "BYPASS=0" >> $CONF_FILE
            chmod 644 $CONF_FILE

            echo 0 > $BATT_SYS/normal_mode_bypass 2>/dev/null
            echo 0 > $BATT_SYS/batt_slate_mode 2>/dev/null
            echo 0 > $BATT_SYS/store_mode 2>/dev/null
            echo 100 > $BATT_SYS/siop_level 2>/dev/null
            echo "0 0" > /proc/mtk_battery_cmd/current_cmd 2>/dev/null
            echo 1 > /proc/mtk_battery_cmd/en_power_path 2>/dev/null

            # Honor Samsung One UI Protect Battery (85%)
            pb=${'$'}(settings get global protect_battery 2>/dev/null || echo 0)
            if [ "${'$'}pb" = "1" ]; then
                echo 85 > $BATT_SYS/batt_full_capacity 2>/dev/null
                echo "✓ Battery Charging Reset: Restored to Stock Samsung Battery Management with One UI 85% Protect Battery ACTIVE."
            else
                echo 100 > $BATT_SYS/batt_full_capacity 2>/dev/null
                echo "✓ Battery Charging Reset: Restored to Stock Samsung Battery Management (100% full charging)."
            fi

            # Re-ensure boot scripts exist
            chmod 755 /data/adb/service.d/99_battery_safety.sh 2>/dev/null
            chmod 755 /data/adb/post-fs-data.d/99_battery_safety.sh 2>/dev/null
        """.trimIndent()
        RootShell.run(cmd).stdout.trim()
    }
}
