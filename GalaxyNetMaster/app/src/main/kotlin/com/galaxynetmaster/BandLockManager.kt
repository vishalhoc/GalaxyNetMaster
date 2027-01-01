package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Real Band Locking & Diagnostics for Samsung Galaxy M32 5G (SM-M326B / M326BXXSCCYD2).
 *
 * Verified live on device:
 * - Samsung's `libsec-ril.so` IGNORES `persist.vendor.radio.nr_band`, `search_band_filter`,
 *   `wcdma_band`, `gsm_band`, `nr_ca_enabled`, `nr_ca_max_component`, `lte_ca_enabled`.
 * - Real hardware band locking is performed by Samsung ServiceMode (`*#2263#`,
 *   `com.sec.android.RilServiceModeApp`) via `sm_band_ctl`.
 * - Stock MD1 firmware does NOT expose raw AT commands on `/dev/ttyC_AT` (CCCI 258/259).
 *   `sendAtCommand()` uses the single-fd static `at_cmd` helper to avoid `EBUSY`/hangs
 *   and reports honest ENODEV/TIMEOUT errors.
 */
object BandLockManager {

    const val STATE_DIR = "/data/adb/modem_master_state"
    const val NETWORK_MODE_UNAVAILABLE = -1
    private val atMutex = Mutex()
    private val smMutex = Mutex()

    // ── Exact RF Support BANDs reported live by SM-M326B *#2263# ────────────
    val NR_BAND_CANDIDATES = listOf(
        "n1", "n3", "n5", "n7", "n8", "n20", "n28", "n38", "n40", "n41", "n66", "n78"
    )

    val LTE_BAND_CANDIDATES = listOf(
        "B1", "B2", "B3", "B4", "B5", "B7", "B8", "B12", "B17", "B20", "B26", "B28", "B38", "B40", "B41", "B66"
    )

    val WCDMA_BAND_CANDIDATES = listOf("B1", "B2", "B4", "B5", "B8")

    val GSM_BAND_CANDIDATES = listOf("850", "900", "1800", "1900")

    // ── Network Mode Constants ───────────────────────────────────────────────
    val NETWORK_MODES = linkedMapOf(
        "Automatic (5G/4G/3G/2G)" to 26,
        "5G + 4G only" to 28,
        "5G only (may lose calls)" to 33,
        "4G only" to 38,
        "4G + 3G + 2G (no 5G)" to 9,
        "3G only (WCDMA)" to 2,
        "2G only (GSM)" to 1
    )

    private val nrBandCandidates = NR_BAND_CANDIDATES.toSet()
    private val lteBandCandidates = LTE_BAND_CANDIDATES.toSet()

    /** Matches observed serving band against a locked band token across n77/n78 and "B40 (2300 TDD)" formats. */
    fun isBandMatch(observed: String, locked: String): Boolean {
        val obs = ModemManager.normalizeBandCode(observed).lowercase()
        val lck = ModemManager.normalizeBandCode(locked).lowercase()
        if (obs == lck) return true
        if ((obs == "n77" && lck == "n78") || (obs == "n78" && lck == "n77")) return true
        return false
    }

    fun bandDescription(band: String): String = when (band.trim().lowercase()) {
        "n1" -> "FDD • 2100 MHz (RF supported on M326B)."
        "n3" -> "FDD • 1800 MHz (RF supported on M326B)."
        "n5" -> "FDD • 850 MHz coverage band (RF supported on M326B)."
        "n7" -> "FDD • 2600 MHz capacity band (RF supported on M326B)."
        "n8" -> "FDD • 900 MHz coverage band (RF supported on M326B)."
        "n20" -> "FDD • 800 MHz coverage band (RF supported on M326B)."
        "n28" -> "FDD • 700 MHz Jio long-range 5G SA band (RF supported on M326B)."
        "n38" -> "TDD • 2600 MHz (RF supported on M326B)."
        "n40" -> "TDD • 2300 MHz (RF supported on M326B)."
        "n41" -> "TDD • 2500 MHz (RF supported on M326B)."
        "n66" -> "FDD • AWS-3 1700/2100 MHz (RF supported on M326B)."
        "n77" -> "TDD • 3300–4200 MHz (note: dumpsys labels n78 ARFCN 634080 as [77]; *#2263# uses n78)."
        "n78" -> "TDD • 3500 MHz Jio/Airtel primary 5G band (RF supported on M326B)."
        "b1" -> "FDD • 2100 MHz LTE (RF supported on M326B)."
        "b2" -> "FDD • 1900 MHz LTE (RF supported on M326B)."
        "b3" -> "FDD • 1800 MHz LTE (Jio/Airtel/Vi primary FDD)."
        "b4" -> "FDD • 1700/2100 MHz AWS LTE (RF supported on M326B)."
        "b5" -> "FDD • 850 MHz LTE (Jio coverage band)."
        "b7" -> "FDD • 2600 MHz LTE (RF supported on M326B)."
        "b8" -> "FDD • 900 MHz LTE (Airtel/Vi coverage band)."
        "b12" -> "FDD • 700 MHz LTE (RF supported on M326B)."
        "b17" -> "FDD • 700 MHz LTE (RF supported on M326B)."
        "b20" -> "FDD • 800 MHz LTE (RF supported on M326B)."
        "b26" -> "FDD • 850 MHz extended LTE (RF supported on M326B)."
        "b28" -> "FDD • 700 MHz APT LTE (RF supported on M326B)."
        "b38" -> "TDD • 2600 MHz LTE (RF supported on M326B)."
        "b40" -> "TDD • 2300 MHz LTE (Jio/Airtel high-capacity TDD)."
        "b41" -> "TDD • 2500 MHz LTE (Vi/Airtel TDD)."
        "b66" -> "FDD • Extended AWS LTE (RF supported on M326B)."
        else -> "Band metadata is not verified for this device."
    }

    // ── Legacy Bitmasks (kept for backwards compatibility) ──────────────────
    val LTE_BANDS = linkedMapOf(
        "B1  (2100 MHz)" to 0x0001L,
        "B3  (1800 MHz)" to 0x0004L,
        "B5  (850 MHz)"  to 0x0010L,
        "B8  (900 MHz)"  to 0x0080L,
        "B28 (700 MHz)"  to 0x8000000L,
        "B40 (2300 MHz)" to 0x8000000000L,
        "B41 (2500 MHz)" to 0x10000000000L
    )

    val NR_BANDS = linkedMapOf(
        "N41 (2500 MHz TDD)" to 41,
        "N78 (3500 MHz TDD)" to 78
    )

    val JIO_LTE_MASK = 0x0001L or 0x0004L or 0x0010L or 0x8000000000L or 0x10000000000L

    // ── State Models ─────────────────────────────────────────────────────────
    data class BandLockState(
        val isLocked: Boolean = false,
        val simSlot: Int = 0,
        val displayBands: String = "Auto (All RF bands)",
        val nrBands: List<String> = emptyList(),
        val lteBands: List<String> = emptyList(),
        val wcdmaBands: List<String> = emptyList(),
        val gsmBands: List<String> = emptyList(),
        val dataServiceNw: String = "",
        val source: String = "Saved state",
        val modeDesc: String = "Auto Roaming"
    )

    data class TargetCellState(
        val isLocked: Boolean = false,
        val arfcn: String = "",
        val pciList: List<String> = emptyList(),
        val label: String = "Auto Roaming"
    ) {
        val pci: String get() = pciList.firstOrNull() ?: ""
    }

    data class TargetCellPreset(
        val arfcn: String,
        val pci: String = "",
        val label: String
    )

    private fun parseCsvBands(csv: String, prefix: String): List<String> =
        csv.split(",").map { it.trim() }.filter { it.isNotBlank() }.map { "$prefix$it" }

    private fun parseSmBandOutput(stdout: String, simSlot: Int): BandLockState? {
        if (!stdout.contains("OK=1")) return null
        val kv = stdout.lineSequence()
            .filter { it.contains("=") }
            .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }
        val nr = parseCsvBands(kv["NR"].orEmpty(), "n")
        val lte = parseCsvBands(kv["LTE"].orEmpty(), "B")
        val wcdma = parseCsvBands(kv["WCDMA"].orEmpty(), "B")
        val gsm = parseCsvBands(kv["GSM"].orEmpty(), "")
        val allSup = nr.size >= NR_BAND_CANDIDATES.size && lte.size >= LTE_BAND_CANDIDATES.size
        val dispParts = nr + lte + wcdma.map { "WCDMA $it" } + gsm.map { "GSM $it" }
        val display = if (dispParts.isEmpty()) "None selected" else if (allSup) "All RF bands (Unlocked)" else dispParts.joinToString(", ")
        return BandLockState(
            isLocked = !allSup && dispParts.isNotEmpty(),
            simSlot = simSlot,
            displayBands = display,
            nrBands = nr,
            lteBands = lte,
            wcdmaBands = wcdma,
            gsmBands = gsm,
            dataServiceNw = kv["DATA_NW"].orEmpty(),
            source = "Live *#2263# Modem",
            modeDesc = if (allSup) "All RF bands active in modem NV" else "Modem NV band lock (*#2263# verified)"
        )
    }

    private suspend fun saveBandLockConf(state: BandLockState) {
        val nrCsv = state.nrBands.joinToString(",") { it.removePrefix("n") }
        val lteCsv = state.lteBands.joinToString(",") { it.removePrefix("B") }
        val wcdmaCsv = state.wcdmaBands.joinToString(",") { it.removePrefix("B") }
        val gsmCsv = state.gsmBands.joinToString(",")
        val conf = buildString {
            appendLine("LOCKED_BANDS=${state.displayBands}")
            appendLine("SIM_SLOT=${state.simSlot}")
            appendLine("LTE_BANDS=$lteCsv")
            appendLine("NR_BANDS=$nrCsv")
            appendLine("WCDMA_BANDS=$wcdmaCsv")
            appendLine("GSM_BANDS=$gsmCsv")
            appendLine("SOURCE=${state.source}")
            appendLine("MODE_DESC=${state.modeDesc}")
        }
        RootShell.run("mkdir -p $STATE_DIR && chmod 700 $STATE_DIR && printf %s ${RootShell.quote(conf)} > $STATE_DIR/band_lock.conf.tmp && chmod 600 $STATE_DIR/band_lock.conf.tmp && mv -f $STATE_DIR/band_lock.conf.tmp $STATE_DIR/band_lock.conf")
    }

    // ── Direct Samsung ServiceMode Launchers ─────────────────────────────────
    suspend fun openServiceModeBandSelection(): Boolean = withContext(Dispatchers.IO) {
        RootShell.run("sm_band_ctl open-band 2>/dev/null || am broadcast -a com.samsung.android.action.SECRET_CODE -d android_secret_code://2263 -p com.sec.android.RilServiceModeApp").success
    }

    suspend fun openServiceModeRfInfo(): Boolean = withContext(Dispatchers.IO) {
        RootShell.run("sm_band_ctl open-rf 2>/dev/null || am broadcast -a com.samsung.android.action.SECRET_CODE -d android_secret_code://0011 -p com.sec.android.RilServiceModeApp").success
    }

    suspend fun openServiceModeMain(): Boolean = withContext(Dispatchers.IO) {
        RootShell.run("sm_band_ctl open-main 2>/dev/null || am broadcast -a com.samsung.android.action.SECRET_CODE -d android_secret_code://27663368378 -p com.sec.android.RilServiceModeApp").success
    }

    suspend fun openServiceModeFreqLock(): Boolean = withContext(Dispatchers.IO) {
        RootShell.run(smBinCmd("open-freq-lock"), 35).success
    }

    /** Reads live modem-enforced LTE FREQ LOCK state (Current FREQ: FULL or locked EARFCN). */
    suspend fun readRealLteFreqLock(): Pair<TargetCellState?, String> = withContext(Dispatchers.IO) {
        smMutex.withLock {
            val res = RootShell.run(smBinCmd("read-lte-lock com.galaxynetmaster/.MainActivity"), 45)
            val kv = res.stdout.lineSequence()
                .filter { it.contains("=") }
                .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }
            if (kv["OK"] != "1") {
                val err = kv["ERROR"] ?: res.output.ifBlank { "Could not read modem LTE FREQ LOCK" }
                return@withLock null to "✗ $err"
            }
            val cur = kv["CURRENT_FREQ"].orEmpty().ifBlank { "UNKNOWN" }
            val isLocked = kv["IS_LOCKED"] == "1"
            val state = if (isLocked) {
                val saved = getCurrentTargetCell()
                val pciList = if (saved.arfcn == cur) saved.pciList else emptyList()
                val label = "LTE EARFCN $cur" + if (pciList.isNotEmpty()) " PCI ${pciList.joinToString(",")}" else ""
                val st = TargetCellState(isLocked = true, arfcn = cur, pciList = pciList, label = label)
                val conf = buildString {
                    appendLine("ARFCN=$cur")
                    if (pciList.isNotEmpty()) appendLine("PCI=${pciList.joinToString(",")}")
                    appendLine("LOCKED=true")
                    appendLine("SOURCE=Modem LTE FREQ LOCK")
                }
                RootShell.run("mkdir -p $STATE_DIR && printf %s ${RootShell.quote(conf)} > $STATE_DIR/target_cell.conf && chmod 600 $STATE_DIR/target_cell.conf")
                st
            } else {
                RootShell.run("rm -f $STATE_DIR/target_cell.conf $STATE_DIR/target_cells.conf")
                TargetCellState(isLocked = false, label = "FULL (Unlocked)")
            }
            state to if (isLocked) "✓ Live modem LTE FREQ LOCK: EARFCN $cur" else "✓ Live modem LTE FREQ LOCK: FULL (Unlocked)"
        }
    }

    private fun smBinCmd(args: String): String = """
        BIN=${'$'}(command -v sm_band_ctl 2>/dev/null)
        [ -x "${'$'}BIN" ] || BIN=/data/adb/modules/galaxy_suite_companion/system/bin/sm_band_ctl
        [ -x "${'$'}BIN" ] || BIN=/debug_ramdisk/sm_band_ctl
        [ -x "${'$'}BIN" ] || { echo "ERROR=sm_band_ctl not installed"; exit 127; }
        "${'$'}BIN" $args
    """.trimIndent()

    // ── Read Real Modem Band Lock (*#2263#) ──────────────────────────────────
    suspend fun readRealModemBands(simSlot: Int = 0): Pair<BandLockState?, String> = withContext(Dispatchers.IO) {
        val safeSlot = simSlot.coerceIn(0, 1)
        smMutex.withLock {
            val res = RootShell.run(smBinCmd("read-bands $safeSlot com.galaxynetmaster/.MainActivity"), 28)
            val parsed = parseSmBandOutput(res.stdout, safeSlot)
            if (parsed != null) {
                saveBandLockConf(parsed)
                parsed to "✓ Read real modem band lock for SIM ${safeSlot + 1} from *#2263#: ${parsed.displayBands}"
            } else {
                val err = res.stdout.lineSequence().firstOrNull { it.startsWith("ERROR=") }?.substringAfter("=")
                    ?: res.output.ifBlank { "Failed to read *#2263# (unlock screen & confirm companion v1.36 installed)" }
                null to "✗ $err"
            }
        }
    }

    // ── Apply Real Hardware Band Lock (*#2263#) ──────────────────────────────
    suspend fun applyRealModemBands(
        simSlot: Int = 0,
        nrBands: Set<String>,
        lteBands: Set<String>,
        wcdmaBands: Set<String> = emptySet(),
        gsmBands: Set<String> = emptySet()
    ): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val safeSlot = simSlot.coerceIn(0, 1)
        val nrClean = nrBands.map { it.trim().lowercase().removePrefix("n") }.filter { "n$it" in nrBandCandidates }.sortedBy { it.toInt() }
        val lteClean = lteBands.map { it.trim().uppercase().removePrefix("B") }.filter { "B$it" in lteBandCandidates }.sortedBy { it.toInt() }
        val wcdmaClean = wcdmaBands.map { it.trim().uppercase().removePrefix("B") }.filter { "B$it" in WCDMA_BAND_CANDIDATES }.sortedBy { it.toInt() }
        val gsmClean = gsmBands.map { it.trim() }.filter { it in GSM_BAND_CANDIDATES }.sortedBy { it.toInt() }

        if (nrClean.isEmpty() && lteClean.isEmpty() && wcdmaClean.isEmpty() && gsmClean.isEmpty()) {
            return@withContext false to "Rejected: select at least one NR, LTE, WCDMA, or GSM band (applying empty locks would drop all signal)."
        }

        smMutex.withLock {
            val res = RootShell.run(
                smBinCmd("apply-bands $safeSlot ${RootShell.quote(nrClean.joinToString(","))} ${RootShell.quote(lteClean.joinToString(","))} ${RootShell.quote(wcdmaClean.joinToString(","))} ${RootShell.quote(gsmClean.joinToString(","))} com.galaxynetmaster/.MainActivity"),
                60
            )
            val parsed = parseSmBandOutput(res.stdout, safeSlot)
            if (parsed != null) {
                saveBandLockConf(parsed)
                true to "✓ Real modem band lock APPLIED on SIM ${safeSlot + 1} via *#2263#!\nSelected in modem NV: ${parsed.displayBands}"
            } else {
                val err = res.stdout.lineSequence().firstOrNull { it.startsWith("ERROR=") }?.substringAfter("=")
                    ?: res.output.ifBlank { "sm_band_ctl apply-bands failed" }
                false to "✗ Real *#2263# apply failed: $err"
            }
        }
    }

    suspend fun unlockAllRealModemBands(simSlot: Int = 0): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        val safeSlot = simSlot.coerceIn(0, 1)
        smMutex.withLock {
            val res = RootShell.run(
                smBinCmd("apply-bands $safeSlot ALL ALL ALL ALL com.galaxynetmaster/.MainActivity"),
                30
            )
            val parsed = parseSmBandOutput(res.stdout, safeSlot)
            if (parsed != null) {
                RootShell.run("rm -f $STATE_DIR/band_lock.conf")
                true to "✓ Unlocked ALL supported RF bands on SIM ${safeSlot + 1} via *#2263#!"
            } else {
                val err = res.stdout.lineSequence().firstOrNull { it.startsWith("ERROR=") }?.substringAfter("=")
                    ?: res.output.ifBlank { "sm_band_ctl unlock failed" }
                false to "✗ Could not unlock via *#2263#: $err"
            }
        }
    }

    // ── Reading Saved State (per SIM slot) ───────────────────────────────────
    suspend fun getCurrentBandLockState(simSlot: Int = 0): BandLockState = withContext(Dispatchers.IO) {
        val conf = RootShell.run("cat $STATE_DIR/band_lock.conf 2>/dev/null").stdout
        if (conf.isNotBlank() && conf.contains("LOCKED_BANDS=")) {
            val kv = conf.lineSequence()
                .filter { it.contains("=") }
                .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }
            val savedSlot = kv["SIM_SLOT"]?.toIntOrNull() ?: 0
            val display = kv["LOCKED_BANDS"].orEmpty()
            if (savedSlot == simSlot && display.isNotBlank() && display != "None") {
                val nr = parseCsvBands(kv["NR_BANDS"].orEmpty(), "n")
                val lte = parseCsvBands(kv["LTE_BANDS"].orEmpty(), "B")
                val wcdma = parseCsvBands(kv["WCDMA_BANDS"].orEmpty(), "B")
                val gsm = parseCsvBands(kv["GSM_BANDS"].orEmpty(), "")
                return@withContext BandLockState(
                    isLocked = !display.contains("Unlocked", ignoreCase = true) && (nr.isNotEmpty() || lte.isNotEmpty() || wcdma.isNotEmpty() || gsm.isNotEmpty()),
                    simSlot = savedSlot,
                    displayBands = display,
                    nrBands = nr,
                    lteBands = lte,
                    wcdmaBands = wcdma,
                    gsmBands = gsm,
                    source = kv["SOURCE"].orEmpty().ifBlank { "Saved state" },
                    modeDesc = kv["MODE_DESC"].orEmpty().ifBlank { "Tap 'Read *#2263#' to verify live modem NV" }
                )
            }
        }
        BandLockState(
            isLocked = false,
            simSlot = simSlot,
            displayBands = "Tap 'Read *#2263#' for live SIM ${simSlot + 1} NV",
            source = "Not yet queried",
            modeDesc = "Live modem NV read via *#2263#"
        )
    }

    suspend fun getCurrentNetworkMode(simSlot: Int = 0): Int = withContext(Dispatchers.IO) {
        if (simSlot !in 0..1) return@withContext NETWORK_MODE_UNAVAILABLE
        val result = RootShell.run("cmd phone get-allowed-network-types-for-users -s $simSlot")
        if (!result.success || result.stdout.isBlank() || result.stdout.contains("No valid subscription", ignoreCase = true)) {
            return@withContext NETWORK_MODE_UNAVAILABLE
        }
        val types = result.stdout.uppercase().split(Regex("[^A-Z0-9_]+")).filter { it.isNotBlank() }.toSet()
        val nr = "NR" in types
        val lte = "LTE" in types
        val umts = types.any { it in setOf("UMTS", "WCDMA", "HSDPA", "HSUPA", "HSPA", "HSPAP") }
        val gsm = types.any { it in setOf("GSM", "GPRS", "EDGE") }
        when {
            nr && lte && (umts || gsm) -> 26
            nr && lte && !umts && !gsm -> 28
            nr && !lte && !umts && !gsm -> 33
            lte && !nr && (umts || gsm) -> 9
            lte && !nr && !umts && !gsm -> 38
            umts && !nr && !lte -> 2
            gsm && !nr && !lte && !umts -> 1
            else -> NETWORK_MODE_UNAVAILABLE
        }
    }

    suspend fun getCurrentTargetCell(): TargetCellState = withContext(Dispatchers.IO) {
        val conf = RootShell.run("cat $STATE_DIR/target_cell.conf 2>/dev/null").stdout
        if (conf.isBlank()) return@withContext TargetCellState()

        var arfcn = ""
        var pciRaw = ""
        var locked = false
        for (line in conf.lines()) {
            val t = line.trim()
            when {
                t.startsWith("ARFCN=") -> arfcn = t.substringAfter("=").trim()
                t.startsWith("PCI=") -> pciRaw = t.substringAfter("=").trim()
                t.startsWith("LOCKED=") -> locked = t.substringAfter("=").trim() == "true"
            }
        }
        if (arfcn.isBlank() || arfcn == "None" || arfcn == "0") return@withContext TargetCellState()

        val pciList = pciRaw.split(",").map { it.trim() }.filter { it.isNotBlank() && it != "None" }
        val pciLabel = when {
            pciList.size > 1 -> " PCI [${pciList.joinToString(", ")}]"
            pciList.size == 1 -> " PCI ${pciList[0]}"
            else -> ""
        }
        TargetCellState(
            isLocked = locked,
            arfcn = arfcn,
            pciList = pciList,
            label = "ARFCN $arfcn$pciLabel"
        )
    }

    // ── Legacy entry point now backed by REAL *#2263# hardware lock! ─────────
    suspend fun lockCombinedBands(
        nrBands: Set<String>,
        lteBands: Set<String>,
        simSlot: Int = 0,
        wcdmaBands: Set<String> = emptySet(),
        gsmBands: Set<String> = emptySet()
    ): String = withContext(Dispatchers.IO) {
        val nr = nrBands.map { it.trim().lowercase() }.toSet()
        val lte = lteBands.map { it.trim().uppercase() }.toSet()
        if (nr.any { it !in nrBandCandidates } || lte.any { it !in lteBandCandidates }) {
            return@withContext "Rejected: selected bands are outside SM-M326B's real *#2263# RF Support list; nothing was changed."
        }
        if (nr.isEmpty() && lte.isEmpty() && wcdmaBands.isEmpty() && gsmBands.isEmpty()) {
            return@withContext clearBandLock(simSlot)
        }
        applyRealModemBands(simSlot, nr, lte, wcdmaBands, gsmBands).second
    }

    suspend fun clearBandLock(simSlot: Int = 0): String = withContext(Dispatchers.IO) {
        unlockAllRealModemBands(simSlot).second
    }

    // ── Frequency / ARFCN + PCI Lock (Real SM-M326B LTE FREQ LOCK Engine) ────
    suspend fun lockTargetCell(arfcn: String, pciList: List<String> = emptyList()): String =
        withContext(Dispatchers.IO) {
            val cleanArfcn = arfcn.trim()
            val cleanPcis = pciList.map { it.trim() }.filter { it.isNotBlank() }

            if (cleanArfcn.isBlank() || cleanArfcn == "0") {
                return@withContext clearTargetCell()
            }
            val arfcnInt = cleanArfcn.toIntOrNull()
                ?: return@withContext "ARFCN must be a positive integer; no radio setting was changed."
            val isNr = arfcnInt >= 100_000
            if (isNr) {
                return@withContext "✗ SM-M326B (M326BXXSCCYD2) baseband only exposes hardware EARFCN + PCI locking for LTE (not NR-ARFCN).\nRaw AT /dev/ttyC_AT (AT+ENRCFREQLOCK) is disabled in signed md1img.\nUse the Bands tab (*#2263#) to lock 5G NR bands (n28 / n78 / etc.) instead."
            }
            val primaryPci = cleanPcis.firstOrNull().orEmpty()
            if (primaryPci.isNotBlank()) {
                val pciInt = primaryPci.toIntOrNull()
                if (pciInt == null || pciInt !in 0..503) {
                    return@withContext "LTE PCI must be between 0 and 503 (got '$primaryPci'); no radio setting was changed."
                }
            }

            smMutex.withLock {
                val res = RootShell.run(
                    smBinCmd("lock-lte-cell $arfcnInt ${RootShell.quote(primaryPci)} com.galaxynetmaster/.MainActivity"),
                    90
                )
                val kv = res.stdout.lineSequence()
                    .filter { it.contains("=") }
                    .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }
                if (kv["OK"] != "1") {
                    val err = kv["ERROR"] ?: res.output.ifBlank { "sm_band_ctl lock-lte-cell failed" }
                    return@withLock "✗ LTE EARFCN/PCI lock failed: $err"
                }

                val curFreq = kv["CURRENT_FREQ"].orEmpty()
                val band = kv["BAND"].orEmpty()
                val pciStatus = kv["PCI_STATUS"].orEmpty()
                val pciMsg = kv["PCI_MSG"].orEmpty()
                val confLines = buildString {
                    appendLine("ARFCN=$arfcnInt")
                    appendLine("BAND=$band")
                    if (primaryPci.isNotBlank()) appendLine("PCI=$primaryPci")
                    appendLine("PCI_STATUS=$pciStatus")
                    appendLine("CURRENT_FREQ=$curFreq")
                    appendLine("LOCKED=true")
                    appendLine("SOURCE=Modem LTE FREQ LOCK")
                }
                RootShell.run("mkdir -p $STATE_DIR && chmod 700 $STATE_DIR && printf %s ${RootShell.quote(confLines)} > $STATE_DIR/target_cell.conf && chmod 600 $STATE_DIR/target_cell.conf")

                val freqLine = if (curFreq == arfcnInt.toString()) {
                    "✓ Modem NV VERIFIED: Current FREQ = $curFreq ($band)"
                } else {
                    "✓ Submitted LTE $band EARFCN $arfcnInt (modem readback: '${curFreq.ifBlank { "pending" }}')"
                }
                val pciLine = when {
                    primaryPci.isBlank() -> "\nPCI: Any (no PCI lock requested)"
                    pciStatus == "APPLIED" -> "\n✓ PCI Lock submitted: PCI $primaryPci ($pciMsg)"
                    else -> "\n⚠ PCI Lock status ($pciStatus): $pciMsg"
                }
                val extraPciNote = if (cleanPcis.size > 1) "\nNote: modem accepts 1 PCI at a time; used primary PCI $primaryPci." else ""
                "$freqLine$pciLine$extraPciNote"
            }
        }

    suspend fun lockTargetCell(arfcn: String, pci: String = ""): String =
        lockTargetCell(arfcn, if (pci.isNotBlank()) listOf(pci) else emptyList())

    suspend fun clearTargetCell(forceClearSavedState: Boolean = false): String = withContext(Dispatchers.IO) {
        if (forceClearSavedState) {
            RootShell.run("rm -f $STATE_DIR/target_cell.conf $STATE_DIR/target_cells.conf")
            return@withContext "Cleared saved cell-lock state. Tap 'Unlock (FULL)' to also reset modem NV."
        }
        smMutex.withLock {
            val res = RootShell.run(smBinCmd("unlock-lte-cell com.galaxynetmaster/.MainActivity"), 55)
            val kv = res.stdout.lineSequence()
                .filter { it.contains("=") }
                .associate { it.substringBefore("=").trim() to it.substringAfter("=").trim() }
            if (kv["OK"] != "1") {
                val err = kv["ERROR"] ?: res.output.ifBlank { "sm_band_ctl unlock-lte-cell failed" }
                return@withLock "✗ Could not reset modem LTE FREQ LOCK: $err"
            }
            RootShell.run("rm -f $STATE_DIR/target_cell.conf $STATE_DIR/target_cells.conf")
            val before = kv["BEFORE"].orEmpty().ifBlank { "unknown" }
            val reply = kv["REPLY"].orEmpty()
            val rebootReq = kv["REBOOT_REQUIRED"] == "1"
            buildString {
                append("✓ Modem LTE FREQ LOCK reset to FULL (was: $before).")
                if (reply.isNotBlank()) append("\nModem reply: $reply")
                if (rebootReq) append("\n⚠ Reboot the phone to apply FULL frequency scan on the baseband.")
            }
        }
    }

    suspend fun lockTargetCellsPreset(list: List<TargetCellPreset>): String =
        withContext(Dispatchers.IO) {
            if (list.isEmpty()) return@withContext clearTargetCell()
            val primaryArfcn = list.first().arfcn
            val extraArfcns = list.map { it.arfcn }.distinct().filter { it != primaryArfcn }
            val allPcisForPrimary = list.filter { it.arfcn == primaryArfcn }
                .flatMap { it.pci.split(",").map { p -> p.trim() } }
                .filter { it.isNotBlank() }
                .distinct()
            val res = lockTargetCell(primaryArfcn, allPcisForPrimary)
            if (extraArfcns.isNotEmpty()) {
                "$res\nNote: only primary ARFCN $primaryArfcn was sent (AT frequency lock cannot lock multiple ARFCNs simultaneously: ${extraArfcns.joinToString(", ")})."
            } else res
        }

    private suspend fun cycleRadio() {
        RootShell.run("svc data disable 2>/dev/null; sleep 1; svc data enable 2>/dev/null")
    }

    suspend fun instantRadioReset(simSlot: Int = 0): String = clearBandLock(simSlot)

    // ── Layer 1: Network mode via Android Telephony (verified REAL on M326B!) ─
    suspend fun setNetworkMode(mode: Int, simSlot: Int = 0): Boolean = withContext(Dispatchers.IO) {
        if (simSlot !in 0..1) return@withContext false
        val mask = when (mode) {
            26 -> "11001111101111111111"
            28, 25 -> "11000001000000000000"
            33 -> "10000000000000000000"
            38 -> "01000001000000000000"
            9 -> "01001111101111111111"
            2 -> "00000011101110000000" // WCDMA/UMTS/HSPA
            1 -> "00000000000000000011" // GSM/GPRS/EDGE
            else -> return@withContext false
        }
        val apply = RootShell.run("cmd phone set-allowed-network-types-for-users -s $simSlot $mask")
        if (!apply.success) return@withContext false
        val readback = RootShell.run("cmd phone get-allowed-network-types-for-users -s $simSlot")
        if (!readback.success || readback.stdout.isBlank() || readback.stdout.contains("No valid subscription", ignoreCase = true)) return@withContext false
        val types = readback.stdout.uppercase().split(Regex("[^A-Z0-9_]+")).filter { it.isNotBlank() }.toSet()
        val allowsNr = "NR" in types
        val allowsLte = "LTE" in types
        val allowsUmts = types.any { it in setOf("UMTS", "WCDMA", "HSDPA", "HSUPA", "HSPA", "HSPAP") }
        val allowsGsm = types.any { it in setOf("GSM", "GPRS", "EDGE") }
        when (mode) {
            26 -> allowsNr && allowsLte && (allowsUmts || allowsGsm)
            28 -> allowsNr && allowsLte && !allowsUmts && !allowsGsm
            33 -> allowsNr && !allowsLte && !allowsUmts && !allowsGsm
            38 -> allowsLte && !allowsNr && !allowsUmts && !allowsGsm
            9 -> allowsLte && !allowsNr && (allowsUmts || allowsGsm)
            2 -> allowsUmts && !allowsNr && !allowsLte
            1 -> allowsGsm && !allowsNr && !allowsLte && !allowsUmts
            else -> false
        }
    }

    // ── Layer 2: NR / ENDC / SA / NSA vendor props ───────────────────────────
    suspend fun setNrEnabled(enable: Boolean) = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        RootShell.setProp("persist.vendor.radio.nr.enabled", v)
        RootShell.setProp("persist.vendor.radio.nr_sa_mode", v)
        RootShell.setProp("persist.vendor.radio.nr_nsa_mode", v)
    }

    suspend fun setEndc(enable: Boolean) = withContext(Dispatchers.IO) {
        RootShell.setProp("persist.vendor.radio.endc_enabled", if (enable) "1" else "0")
    }

    suspend fun setSaMode(enable: Boolean) = withContext(Dispatchers.IO) {
        RootShell.setProp("persist.vendor.radio.nr_sa_mode", if (enable) "1" else "0")
    }

    suspend fun setNsaMode(enable: Boolean) = withContext(Dispatchers.IO) {
        RootShell.setProp("persist.vendor.radio.nr_nsa_mode", if (enable) "1" else "0")
    }

    // ── Layer 3: Single-fd AT helper (`at_cmd`) — ZERO double-open / ZERO hang
    suspend fun sendAtCommand(cmd: String, timeoutSec: Int = 3): AtResult =
        withContext(Dispatchers.IO) {
            atMutex.withLock {
                val safeTimeoutMs = (timeoutSec.coerceIn(1, 15)) * 1000
                val quotedCmd = RootShell.quote(cmd)
                val script = """
                    DEV=/dev/ttyC_AT
                    [ -c "${'$'}DEV" ] || { echo "NO_DEVICE: ${'$'}DEV not found"; exit 2; }
                    BIN=${'$'}(command -v at_cmd 2>/dev/null)
                    [ -x "${'$'}BIN" ] || BIN=/data/adb/modules/galaxy_suite_companion/system/bin/at_cmd
                    [ -x "${'$'}BIN" ] || BIN=/debug_ramdisk/at_cmd
                    [ -x "${'$'}BIN" ] || { echo "ERROR: at_cmd helper not installed"; exit 127; }
                    "${'$'}BIN" "${'$'}DEV" $quotedCmd $safeTimeoutMs
                """.trimIndent()
                val result = RootShell.run(script, timeoutSec.coerceIn(1, 15).toLong() + 3)
                val out = result.output.trim()
                val hasOk = Regex("""(^|\s)OK(\s|$)""").containsMatchIn(out)
                val hasErr = out.contains("ERROR") || out.contains("WRITE_ERR") || out.contains("OPEN_ERR") || out.contains("TIMEOUT")
                AtResult(cmd, out, result.success && hasOk && !hasErr)
            }
        }

    suspend fun sendAtCommandWithRilPause(cmd: String, timeoutSec: Int = 3): AtResult =
        sendAtCommand(cmd, timeoutSec)

    suspend fun queryCurrentBands(): AtResult = sendAtCommand("AT+EBAND?")
    suspend fun querySupportedBands(): AtResult = sendAtCommand("AT+EBAND=?")
    suspend fun lockLteBands(bandMask: Long): AtResult =
        sendAtCommandWithRilPause("AT+EBAND=1,${bandMask.toString(16).uppercase()}", 4)
    suspend fun lockJioBands(): AtResult = lockLteBands(JIO_LTE_MASK)
    suspend fun unlockAllBands(): AtResult = sendAtCommandWithRilPause("AT+EBAND=0,0", 4)
    suspend fun lockEarfcn(earfcn: Int): AtResult = sendAtCommandWithRilPause("AT+EERFFCN=1,$earfcn", 4)
    suspend fun unlockEarfcn(): AtResult = sendAtCommandWithRilPause("AT+EERFFCN=0,0", 4)
    suspend fun lockNrArfcn(arfcn: Int): AtResult = sendAtCommandWithRilPause("AT+ENRCFREQLOCK=1,$arfcn", 4)
    suspend fun unlockNrArfcn(): AtResult = sendAtCommandWithRilPause("AT+ENRCFREQLOCK=0", 4)
    suspend fun queryNrFreqLock(): AtResult = sendAtCommand("AT+ENRCFREQLOCK?")
    suspend fun queryCurrentPci(): AtResult = sendAtCommand("AT+ENIINFO?")
    suspend fun queryEarfcn(): AtResult = sendAtCommand("AT+EERFFCN?")
    suspend fun queryCops(): AtResult = sendAtCommand("AT+COPS?")
    suspend fun queryCsq(): AtResult = sendAtCommand("AT+CSQ")
    suspend fun queryAti(): AtResult = sendAtCommand("ATI")
    suspend fun queryCreg(): AtResult = sendAtCommand("AT+CREG?")
    suspend fun queryEcsq(): AtResult = sendAtCommand("AT+ECSQ")
    suspend fun queryClac(): AtResult = sendAtCommand("AT+CLAC", 5)

    suspend fun sendOemHook(hexPayload: String): String = withContext(Dispatchers.IO) {
        RootShell.run("service call oemhook 1 s16 $hexPayload 2>/dev/null").stdout
    }

    data class AtResult(
        val command: String,
        val response: String,
        val success: Boolean
    ) {
        val isOk: Boolean get() = success && Regex("""(^|\s)OK(\s|$)""").containsMatchIn(response)
        val isError: Boolean get() = response.contains("ERROR") || response.contains("ERR") || response.contains("TIMEOUT")
        fun summary(): String = if (isOk) "✓ OK" else if (isError) "✗ ${response.lineSequence().firstOrNull().orEmpty().take(48)}" else "? No response"
    }

    suspend fun getFullModemDiagnostic(): String = withContext(Dispatchers.IO) {
        buildString {
            appendLine("=== MODEM DIAGNOSTIC (SM-M326B / M326BXXSCCYD2) ===")
            appendLine()
            appendLine("[Telephony Allowed Network Types]")
            appendLine("SIM 1 (slot 0): ${RootShell.run("cmd phone get-allowed-network-types-for-users -s 0 2>/dev/null").stdout.trim()}")
            appendLine("SIM 2 (slot 1): ${RootShell.run("cmd phone get-allowed-network-types-for-users -s 1 2>/dev/null").stdout.trim()}")
            appendLine("preferred_network_mode = ${RootShell.run("settings get global preferred_network_mode").stdout.trim()}")
            appendLine()
            appendLine("[Signal & Operator]")
            appendLine("gsm.operator.alpha = ${RootShell.getProp("gsm.operator.alpha")}")
            appendLine("gsm.network.type = ${RootShell.getProp("gsm.network.type")}")
            appendLine("ril.nrnetworktype = ${RootShell.getProp("ril.nrnetworktype")}")
            appendLine("ril.ltenetworktype = ${RootShell.getProp("ril.ltenetworktype")}")
            appendLine("ril.signal.param = ${RootShell.getProp("ril.signal.param")}")
            appendLine()
            appendLine("[Real Hardware Band Engine]")
            appendLine("ServiceMode *#2263# (*#0011# RF) = ${RootShell.run("pm path com.sec.android.RilServiceModeApp 2>/dev/null").stdout.trim()}")
            appendLine("sm_band_ctl = ${RootShell.run("which sm_band_ctl 2>/dev/null").stdout.trim().ifBlank { "not installed" }}")
            appendLine("at_cmd = ${RootShell.run("which at_cmd 2>/dev/null").stdout.trim().ifBlank { "not installed" }}")
            appendLine("keystr = ${RootShell.run("cat /efs/FactoryApp/keystr 2>/dev/null").stdout.trim()}")
            appendLine()
            appendLine("[AT Device Status]")
            appendLine("ttyC_AT = ${RootShell.run("ls -la /dev/ttyC_AT 2>/dev/null").stdout.trim()}")
            appendLine("Note: CCCI_AT channel 258/259 is not exposed by stock MD1 firmware (returns TIMEOUT/ENODEV).")
        }
    }
}
