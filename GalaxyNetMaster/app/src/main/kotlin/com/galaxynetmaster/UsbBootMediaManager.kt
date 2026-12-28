package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class UsbBootImageItem(
    val path: String,
    val sizeBytes: Long,
    val bootType: String
) {
    val fileName: String get() = path.substringAfterLast('/')
    val isBootableIso: Boolean get() = bootType == "ISO_BOOT"
    val isBootableDisk: Boolean get() = bootType == "DISK_BOOT"
    val sizeLabel: String
        get() = when {
            sizeBytes >= 1024L * 1024L * 1024L -> String.format("%.2f GB", sizeBytes / (1024.0 * 1024.0 * 1024.0))
            sizeBytes >= 1024L * 1024L -> String.format("%.1f MB", sizeBytes / (1024.0 * 1024.0))
            else -> "$sizeBytes B"
        }
}

data class UsbBootMediaSnapshot(
    val model: String = "Unknown",
    val device: String = "Unknown",
    val kernelRelease: String = "Unknown",
    val usbConfig: String = "Unknown",
    val usbState: String = "Unknown",
    val configFsEnabled: Boolean = false,
    val massStorageCompiled: Boolean = false,
    val configFsMassStorageCompiled: Boolean = false,
    val vendorBicrAvailable: Boolean = false,
    val f1: String = "",
    val f2: String = "",
    val freeLoopDevice: String = "",
    val loop0BackingFile: String = "",
    val lunBackingFile: String = "",
    val lunCdrom: Boolean? = null,
    val lunReadOnly: Boolean? = null,
    val lunRemovable: Boolean? = null,
    val freeGb: String = "",
    val isoDir: String = "/storage/emulated/0/ISOs",
    val sessionLoopDevice: String = "",
    val sessionImagePath: String = "",
    val sessionPreviousConfig: String = "",
    val sessionPreviousNcm: Boolean = false,
    val sessionMode: String = "cdrom",
    val sessionNoAdb: Boolean = false,
    val persistEnabled: Boolean = false,
    val persistImagePath: String = "",
    val persistMode: String = "cdrom",
    val persistNoAdb: Boolean = false,
    val acmEnabled: String = "Unknown"
) {
    val supportedDevice: Boolean
        get() = model == "SM-M326B" && (device == "a32x" || device == "a32xins")

    val bootMediaCompiled: Boolean
        get() = massStorageCompiled && configFsMassStorageCompiled

    val active: Boolean
        get() = f1 == "mass_storage.usb0" && sessionLoopDevice.isNotBlank() &&
            lunBackingFile == sessionLoopDevice
}

object UsbBootMediaManager {
    private const val CDROM_CTL = "/data/adb/modules/galaxy_suite_companion/system/bin/gnm_usb_cdrom_ctl.sh"

    suspend fun getSnapshot(): UsbBootMediaSnapshot = withContext(Dispatchers.IO) {
        val result = RootShell.run("[ -x '$CDROM_CTL' ] && sh '$CDROM_CTL' status || echo 'model=missing'", timeoutSecs = 20)
        val values = result.stdout.lineSequence().mapNotNull { line ->
            val sep = line.indexOf('|')
            if (sep <= 0) null else line.substring(0, sep).trim() to line.substring(sep + 1).trim()
        }.toMap()
        UsbBootMediaSnapshot(
            model = values["model"].orEmpty().ifBlank { "Unknown" },
            device = values["device"].orEmpty().ifBlank { "Unknown" },
            kernelRelease = values["kernel"].orEmpty().ifBlank { "Unknown" },
            usbConfig = values["usb_config"].orEmpty().ifBlank { "Unknown" },
            usbState = values["usb_state"].orEmpty().ifBlank { "Unknown" },
            configFsEnabled = values["configfs"] == "1",
            massStorageCompiled = values["mass_storage"] == "1",
            configFsMassStorageCompiled = values["configfs_mass_storage"] == "1",
            vendorBicrAvailable = values["vendor_bicr"] == "1",
            f1 = values["f1"].orEmpty(),
            f2 = values["f2"].orEmpty(),
            freeLoopDevice = values["free_loop"].orEmpty(),
            loop0BackingFile = values["loop0_backing"].orEmpty(),
            lunBackingFile = values["lun_file"].orEmpty(),
            lunCdrom = values["lun_cdrom"]?.toIntOrNull()?.let { it == 1 },
            lunReadOnly = values["lun_ro"]?.toIntOrNull()?.let { it == 1 },
            lunRemovable = values["lun_removable"]?.toIntOrNull()?.let { it == 1 },
            freeGb = values["free_gb"].orEmpty(),
            isoDir = values["iso_dir"].orEmpty().ifBlank { "/storage/emulated/0/ISOs" },
            sessionLoopDevice = values["session_loop"].orEmpty(),
            sessionImagePath = values["session_image"].orEmpty(),
            sessionPreviousConfig = values["session_config"].orEmpty(),
            sessionPreviousNcm = values["session_ncm"] == "1",
            sessionMode = values["session_mode"].orEmpty().ifBlank { "cdrom" },
            sessionNoAdb = values["session_no_adb"] == "1",
            persistEnabled = values["persist_enabled"] == "1",
            persistImagePath = values["persist_image"].orEmpty(),
            persistMode = values["persist_mode"].orEmpty().ifBlank { "cdrom" },
            persistNoAdb = values["persist_no_adb"] == "1",
            acmEnabled = values["acm"].orEmpty().ifBlank { "Unknown" }
        )
    }

    suspend fun listImages(): List<UsbBootImageItem> = withContext(Dispatchers.IO) {
        val result = RootShell.run("[ -x '$CDROM_CTL' ] && sh '$CDROM_CTL' list", timeoutSecs = 15)
        result.stdout.lineSequence().mapNotNull { line ->
            val parts = line.split('|')
            if (parts.size < 3) null else {
                val sz = parts[1].trim().toLongOrNull() ?: 0L
                UsbBootImageItem(parts[0].trim(), sz, parts[2].trim())
            }
        }.toList()
    }

    suspend fun start(
        imagePath: String,
        mode: String = "cdrom",
        noAdb: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        val normalizedPath = imagePath.trim()
        if (!normalizedPath.startsWith("/") || normalizedPath.any { it == '\n' || it == '\r' || it == '|' }) {
            return@withContext "Enter an absolute Android file path without newlines or the | character."
        }
        val modeArg = if (mode == "disk") "disk" else "cdrom"
        val noAdbArg = if (noAdb) "1" else "0"
        val qPath = RootShell.quote(normalizedPath)
        val res = RootShell.run(
            "[ -x '$CDROM_CTL' ] || { echo 'ERROR|gnm_usb_cdrom_ctl.sh missing. Update Galaxy Suite Companion.'; exit 2; }; sh '$CDROM_CTL' start $qPath $modeArg $noAdbArg",
            timeoutSecs = 35
        )
        val out = res.output.ifBlank { res.stderr }
        when {
            out.contains("OK|") -> out.substringAfter("OK|").substringBefore('\n').trim()
            out.contains("ERROR|") -> out.substringAfter("ERROR|").substringBefore('\n').trim()
            else -> out.ifBlank { "USB boot-media switch returned exit ${res.exitCode}." }
        }
    }

    suspend fun stop(): String = withContext(Dispatchers.IO) {
        val res = RootShell.run(
            "[ -x '$CDROM_CTL' ] || { echo 'ERROR|gnm_usb_cdrom_ctl.sh missing.'; exit 2; }; sh '$CDROM_CTL' stop",
            timeoutSecs = 35
        )
        val out = res.output.ifBlank { res.stderr }
        when {
            out.contains("OK|") -> out.substringAfter("OK|").substringBefore('\n').trim()
            out.contains("ERROR|") -> out.substringAfter("ERROR|").substringBefore('\n').trim()
            else -> out.ifBlank { "USB restore returned exit ${res.exitCode}." }
        }
    }

    suspend fun setPersist(
        enabled: Boolean,
        imagePath: String,
        mode: String = "cdrom",
        noAdb: Boolean = false
    ): String = withContext(Dispatchers.IO) {
        val en = if (enabled) "1" else "0"
        val modeArg = if (mode == "disk") "disk" else "cdrom"
        val noAdbArg = if (noAdb) "1" else "0"
        val qPath = RootShell.quote(imagePath.trim())
        val res = RootShell.run(
            "[ -x '$CDROM_CTL' ] || { echo 'ERROR|gnm_usb_cdrom_ctl.sh missing.'; exit 2; }; sh '$CDROM_CTL' set-persist $en $qPath $modeArg $noAdbArg",
            timeoutSecs = 15
        )
        val out = res.output.ifBlank { res.stderr }
        when {
            out.contains("OK|") -> out.substringAfter("OK|").substringBefore('\n').trim()
            out.contains("ERROR|") -> out.substringAfter("ERROR|").substringBefore('\n').trim()
            else -> out.ifBlank { "Persist update returned exit ${res.exitCode}." }
        }
    }
}
