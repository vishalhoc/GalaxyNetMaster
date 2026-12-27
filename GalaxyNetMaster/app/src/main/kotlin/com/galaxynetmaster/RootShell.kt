package com.galaxynetmaster

import java.io.InputStream
import java.util.concurrent.Callable
import java.util.concurrent.ExecutionException
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

object RootShell {
    private val protectionBypassPatterns = listOf(
        Regex("""echo\s+(?:-n\s+)?['\"]?0['\"]?\s*>\s*/sys/(?:class|devices/virtual)/sensors/grip_sensor/(?:grip_sar_enable|noti_enable)""", RegexOption.IGNORE_CASE),
        Regex("""(?:setprop|resetprop)\s+(?:persist\.vendor\.radio\.sar\.disabled|persist\.vendor\.radio\.dynamic_sar|ril\.sar_control|ril\.backoffstate)\s+(?:0|1)\b""", RegexOption.IGNORE_CASE),
        Regex("""echo\s+1\s*>\s*/data/adb/sar_(?:disabled|boost_active)""", RegexOption.IGNORE_CASE),
        Regex("""echo\s+4\s+0\s*>\s*/proc/ppm/policy_status""", RegexOption.IGNORE_CASE),
        Regex("""echo\s+(?:3|4|5|6)\s+0\s+0\s*>\s*/proc/gpufreq/gpufreq_limit_table""", RegexOption.IGNORE_CASE),
        Regex("""echo\s+(?:'PowerLimit 0'|\"PowerLimit 0\"|PowerLimit\s+0|'PhyTempCompIpaConfig 0'|\"PhyTempCompIpaConfig 0\"|PhyTempCompIpaConfig\s+0)\s*>\s*/proc/net/wlan/cfg""", RegexOption.IGNORE_CASE),
        Regex("""echo\s+SET_PWR_CTRL\s+0\s*>\s*/proc/net/wlan/driver""", RegexOption.IGNORE_CASE),
        Regex("""echo\s+0\s*>\s*/proc/driver/thermal/(?:sspm_thermal_throttle|clmutt_scg_off|thermal_vpu_limit)""", RegexOption.IGNORE_CASE),
        Regex("""echo\s+1\s*>\s*/proc/perfmgr/syslimiter/syslimiter_force_disable""", RegexOption.IGNORE_CASE),
        Regex("""echo\s+0\s*>\s*/sys/class/thermal/cooling_device[^/]+/cur_state""", RegexOption.IGNORE_CASE),
        Regex("""echo\s+disabled\s*>\s*/sys/class/thermal/thermal_zone[^/]+/mode""", RegexOption.IGNORE_CASE),
        Regex("""(?:stop|pkill)[^\n]*(?:sec-thermal-1-0|thermald|thermal_manager)|pm\s+disable[^\n]*com\.sec\.android\.sdhms""", RegexOption.IGNORE_CASE),
        Regex("""echo\s+2000000\s*>\s*/sys/devices/system/cpu/cpufreq/policy[0-9]+/scaling_max_freq""", RegexOption.IGNORE_CASE)
    )

    data class Result(val stdout: String, val stderr: String, val exitCode: Int) {
        val success: Boolean get() = exitCode == 0
        val output: String get() = if (stdout.isNotBlank()) stdout else stderr
    }

    private val streamExecutor = Executors.newCachedThreadPool { task ->
        Thread(task, "root-shell-stream").apply { isDaemon = true }
    }

    fun run(cmd: String, timeoutSecs: Long = 30): Result {
        if (protectionBypassPatterns.any { it.containsMatchIn(cmd) }) {
            return Result("", "Blocked: this command attempts to disable OEM thermal or radio-exposure protections.", 126)
        }
        var process: Process? = null
        return try {
            process = ProcessBuilder("su", "-c", cmd).start()
            val stdout = readAsync(process.inputStream)
            val stderr = readAsync(process.errorStream)
            val completed = process.waitFor(timeoutSecs.coerceAtLeast(1), TimeUnit.SECONDS)
            if (!completed) {
                process.destroyForcibly()
                process.waitFor(2, TimeUnit.SECONDS)
                return Result(stdout.get(2, TimeUnit.SECONDS).trim(), stderr.get(2, TimeUnit.SECONDS).trim(), -1)
            }
            Result(stdout.get(2, TimeUnit.SECONDS).trim(), stderr.get(2, TimeUnit.SECONDS).trim(), process.exitValue())
        } catch (_: TimeoutException) {
            process?.destroyForcibly()
            Result("", "Root command timed out after ${timeoutSecs.coerceAtLeast(1)} seconds", -1)
        } catch (e: ExecutionException) {
            Result("", e.cause?.message ?: e.message ?: "root command output failed", -1)
        } catch (e: Exception) {
            process?.destroyForcibly()
            Result("", e.message ?: "Root command failed", -1)
        }
    }

    private fun readAsync(stream: InputStream) = streamExecutor.submit(Callable {
        stream.bufferedReader().use { it.readText() }
    })

    fun quote(value: String): String = "'${value.replace("'", "'\\''")}'"

    fun getProp(prop: String): String {
        if (!prop.matches(Regex("[A-Za-z0-9_.-]+"))) return ""
        return run("getprop $prop").stdout.trim()
    }

    fun setProp(prop: String, value: String): Boolean =
        prop.matches(Regex("[A-Za-z0-9_.-]+")) &&
            run("resetprop $prop ${quote(value)} 2>/dev/null || setprop $prop ${quote(value)}").success

    fun isRootAvailable(): Boolean = run("id", 5).stdout.contains("uid=0")
}
