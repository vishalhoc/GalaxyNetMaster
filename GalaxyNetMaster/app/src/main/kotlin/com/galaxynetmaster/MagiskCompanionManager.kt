package com.galaxynetmaster

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream

data class CompanionModuleStatus(
    val isInstalled: Boolean = false,
    val isEnabled: Boolean = false,
    val installedVersion: String = "Not Installed",
    val bundledVersion: String = MagiskCompanionManager.BUNDLED_VERSION,
    val isBusyBoxAvailable: Boolean = false,
    val isWakeMasterAvailable: Boolean = false,
    val isServiceRunning: Boolean = false
)

object MagiskCompanionManager {

    const val MODULE_ID = "galaxy_suite_companion"
    const val BUNDLED_VERSION = "v1.43"
    const val MODULE_DIR = "/data/adb/modules/$MODULE_ID"
    const val BUNDLED_ASSET_NAME = "galaxy_suite_companion.zip"
    private const val TAG = "MagiskCompanionManager"

    suspend fun getStatus(): CompanionModuleStatus = withContext(Dispatchers.IO) {
        val checkScript = """
            installed=0
            enabled=0
            ver="Not Installed"
            if [ -d "$MODULE_DIR" ]; then
                installed=1
                [ ! -f "$MODULE_DIR/disable" ] && enabled=1
                ver=${'$'}(grep -E '^version=' "$MODULE_DIR/module.prop" 2>/dev/null | cut -d= -f2 | tr -d '\r\n')
                [ -z "${'$'}ver" ] && ver="Installed"
                pending_ver=${'$'}(grep -E '^version=' /data/adb/modules_update/$MODULE_ID/module.prop 2>/dev/null | cut -d= -f2 | tr -d '\r\n')
                [ -n "${'$'}pending_ver" ] && ver="${'$'}ver -> ${'$'}pending_ver pending reboot"
            fi
            bb=0
            ([ -x /data/local/tmp/busybox ] || which busybox >/dev/null 2>&1 || [ -x "$MODULE_DIR/system/bin/busybox" ]) && bb=1
            wm=0
            ([ -x /data/adb/wake_master ] || [ -x "$MODULE_DIR/system/bin/wake_master" ] || which wake_master >/dev/null 2>&1) && wm=1
            svc=0
            gpid=$(cat /data/adb/galaxy_suite_companion/guardian.pid 2>/dev/null)
            case "${'$'}gpid" in ''|*[!0-9]*) gpid="" ;; esac
            if [ -n "${'$'}gpid" ] && kill -0 "${'$'}gpid" 2>/dev/null; then
                svc=1
            elif pgrep -f "[g]alaxy_suite_companion/service.sh" >/dev/null 2>&1; then
                svc=1
            fi
            echo "${'$'}installed|${'$'}enabled|${'$'}ver|${'$'}bb|${'$'}wm|${'$'}svc"
        """.trimIndent()

        val raw = RootShell.run(checkScript).stdout.trim()
        val parts = raw.split("|")

        val installed = parts.getOrNull(0)?.trim() == "1"
        val enabled = parts.getOrNull(1)?.trim() == "1"
        val ver = parts.getOrNull(2)?.trim()?.ifBlank { "Not Installed" } ?: "Not Installed"
        val bb = parts.getOrNull(3)?.trim() == "1"
        val wm = parts.getOrNull(4)?.trim() == "1"
        val svc = parts.getOrNull(5)?.trim() == "1"

        CompanionModuleStatus(
            isInstalled = installed,
            isEnabled = enabled,
            installedVersion = ver,
            bundledVersion = BUNDLED_VERSION,
            isBusyBoxAvailable = bb,
            isWakeMasterAvailable = wm,
            isServiceRunning = svc
        )
    }

    suspend fun extractAssetToFile(context: Context, targetFile: File): Boolean = withContext(Dispatchers.IO) {
        try {
            context.assets.open(BUNDLED_ASSET_NAME).use { input ->
                FileOutputStream(targetFile).use { output ->
                    input.copyTo(output)
                }
            }
            true
        } catch (error: Exception) {
            Log.e(TAG, "Failed to extract bundled companion module asset", error)
            false
        }
    }

    suspend fun installBundledModule(context: Context): String = withContext(Dispatchers.IO) {
        val tmpZip = File(context.cacheDir, BUNDLED_ASSET_NAME)
        val extracted = extractAssetToFile(context, tmpZip)
        if (!extracted || !tmpZip.exists()) {
            return@withContext "❌ Failed to extract bundled companion module from APK assets."
        }

        val destPath = "/data/local/tmp/$BUNDLED_ASSET_NAME"
        val copyAndInstallCmd = """
            cp -f ${RootShell.quote(tmpZip.absolutePath)} ${RootShell.quote(destPath)} || exit 1
            chmod 644 ${RootShell.quote(destPath)} || exit 1
            magisk --install-module ${RootShell.quote(destPath)} 2>&1
            ret=$?
            rm -f ${RootShell.quote(destPath)}
            exit ${'$'}ret
        """.trimIndent()

        val result = RootShell.run(copyAndInstallCmd)
        tmpZip.delete()

        if (!result.success || !result.stdout.contains("- Done")) {
            "❌ Magisk installation output:\n${result.stdout.ifBlank { result.stderr }}"
        } else {
            val pending = RootShell.run("[ -d /data/adb/modules_update/$MODULE_ID ] && grep -q '^version=$BUNDLED_VERSION\$' /data/adb/modules_update/$MODULE_ID/module.prop 2>/dev/null && echo pending || echo absent").stdout.trim()
            val installed = RootShell.run("[ -d $MODULE_DIR ] && grep -q '^id=$MODULE_ID\$' $MODULE_DIR/module.prop 2>/dev/null && grep -q '^version=$BUNDLED_VERSION\$' $MODULE_DIR/module.prop 2>/dev/null && echo verified || echo unknown").stdout.trim()
            if (pending == "pending") {
                "✓ Companion module $BUNDLED_VERSION verified in Magisk's pending-update area; reboot to activate it."
            } else if (installed == "verified") {
                "✓ Companion module $BUNDLED_VERSION is installed; reboot if Magisk reports an update pending."
            } else {
                "⚠ Magisk returned success, but the installed module ID/state could not be verified. Output:\n${result.stdout}"
            }
        }
    }

    suspend fun exportZipToDownloads(context: Context): String = withContext(Dispatchers.IO) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            try {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, BUNDLED_ASSET_NAME)
                    put(MediaStore.Downloads.MIME_TYPE, "application/zip")
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val resolver = context.contentResolver
                val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: return@withContext "❌ Failed to create Downloads entry."
                resolver.openOutputStream(uri)?.use { out ->
                    context.assets.open(BUNDLED_ASSET_NAME).use { input ->
                        input.copyTo(out)
                    }
                } ?: return@withContext "❌ Failed to open Downloads output stream."
                values.clear()
                values.put(MediaStore.Downloads.IS_PENDING, 0)
                resolver.update(uri, values, null, null)
                "✓ Exported companion module ($BUNDLED_VERSION) to:\nDownloads/$BUNDLED_ASSET_NAME\nYou can flash this ZIP anytime in Magisk app or TWRP."
            } catch (error: Exception) {
                Log.e(TAG, "Failed to export ZIP via MediaStore", error)
                "❌ Failed to export module ZIP to Downloads: ${error.message}"
            }
        } else {
            @Suppress("DEPRECATION")
            val downloadDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
            if (!downloadDir.exists()) downloadDir.mkdirs()
            val targetFile = File(downloadDir, BUNDLED_ASSET_NAME)
            val extracted = extractAssetToFile(context, targetFile)
            if (extracted && targetFile.exists()) {
                "✓ Exported companion module ($BUNDLED_VERSION) to:\n${targetFile.absolutePath}\nYou can flash this ZIP anytime in Magisk app or TWRP."
            } else {
                "❌ Failed to export module ZIP to Downloads."
            }
        }
    }
}
