package com.galaxynetmaster

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

data class NrCellDetail(
    val isServing: Boolean = false,
    val pci: String = "",
    val tac: String = "",
    val arfcn: Int = 0,
    val frequencyMhz: Double = 0.0,
    val bands: String = "",
    val bandwidthMhz: Int = 0,
    val operator: String = "",
    val ssRsrp: Int = -999,
    val ssSinr: Int = -999,
    val ssRsrq: Int = -999,
    val level: Int = 0
)

data class LteCellDetail(
    val isServing: Boolean = false,
    val pci: String = "",
    val tac: String = "",
    val earfcn: Int = 0,
    val frequencyMhz: Double = 0.0,
    val bands: String = "",
    val bandwidthMhz: Int = 0,
    val operator: String = "",
    val rsrp: Int = -999,
    val rsrq: Int = -999,
    val rssnr: Int = -999,
    val cqi: Int = 0,
    val level: Int = 0
)

data class WcdmaCellDetail(
    val isServing: Boolean = false,
    val psc: String = "",
    val lac: String = "",
    val arfcn: Int = 0,
    val operator: String = "",
    val rscp: Int = 0,
    val ecNo: Int = 0,
    val level: Int = 0
)

data class GsmCellDetail(
    val isServing: Boolean = false,
    val cid: String = "",
    val lac: String = "",
    val arfcn: Int = 0,
    val bsic: String = "",
    val operator: String = "",
    val rssi: Int = 0,
    val bitErrorRate: Int = 0,
    val level: Int = 0
)

/** Per-carrier info parsed from mPhysicalChannelConfigs for a single SIM slot */
data class ComponentCarrierInfo(
    val rat: String = "",               // "NR" or "LTE"
    val bandwidthMhz: Int = 0,
    val channelNumber: Int = 0,
    val pci: Int = -1,
    val band: Int = 0,                  // band number if reported (0 = unknown)
    val isPrimary: Boolean = false,
    val frequencyRange: String = ""     // "LOW", "MID", "HIGH", "MMWAVE", "UNKNOWN"
)

data class AllCellInfo(
    val simSlot: Int = 0,
    val nrCells: List<NrCellDetail> = emptyList(),
    val lteCells: List<LteCellDetail> = emptyList(),
    val wcdmaCells: List<WcdmaCellDetail> = emptyList(),
    val gsmCells: List<GsmCellDetail> = emptyList(),
    val activeRat: String = "",          // raw: "NR_SA", "LTE", etc.
    val activeRatDisplay: String = "",   // friendly: "LTE+ (2CC)", "5G NR SA", "4G LTE"
    val channelNumber: Int = 0,
    val frequencyMhz: Double = 0.0,
    val cellBandwidthMhz: Int = 0,       // primary carrier bandwidth
    val totalBandwidthMhz: Int = 0,      // sum of all component carriers for this slot
    val isCarrierAggregation: Boolean = false,
    val componentCarriers: List<ComponentCarrierInfo> = emptyList(),
    val physicalChannelCount: Int = 1,
    val dataRat: String = "",
    val voiceRat: String = "",
    val hasSyntheticServingCell: Boolean = false,
    val syntheticBand: String = "",
    val syntheticEarfcn: Int = 0,
    val syntheticPci: Int = -1,
    val syntheticRsrp: Int = 0,
    val syntheticBwMhz: Int = 0
)

data class SignalInfo(
    val rsrp: Int = -999, val rsrq: Int = -999, val sinr: Int = -999, val rssi: Int = -999,
    val networkType: String = "", val operator: String = "", val plmn: String = ""
)

data class LiveSignalReport(
    val timestampMs: Long = 0L,
    val simSlot: Int = 0,
    val operator: String = "",
    val plmn: String = "",
    val rat: String = "",
    val isNr: Boolean = false,
    val isNrSa: Boolean = false,
    val band: String = "",
    val arfcn: Int = 0,
    val frequencyMhz: Double = 0.0,
    val bandwidthMhz: Int = 0,
    val pci: String = "",
    val rsrp: Int = -999,
    val rsrq: Int = -999,
    val sinr: Int = -999,
    val rssi: Int = -999,
    val cqi: Int = -1,
    val ta: Int = -1,
    val level: Int = 0,
    val source: String = "",
    val score: Int = 0,
    val scoreExact: Float = 0f,
    val rating: String = "No Signal",
    val dumpLatencyMs: Long = 0L,
    val neighborCount: Int = 0
)

data class ModemStatus(
    val simSlot: Int = 0,
    val volte: Boolean = false, val vowifi: Boolean = false,
    val vilte: Boolean = false, val vonr: Boolean = false,
    val smsip: Boolean = false, val rcs: Boolean = false,
    val endc: Boolean = false, val nrEnabled: Boolean = false,
    val sim1State: String = "", val sim2State: String = "",
    val nrMode: String = "", val preferredRat: String = "",
    val networkMode: Int = -1, val dataRoaming: Boolean = false,
    val airplaneMode: Boolean = false,
    val imsSwitchSource: String = "",
    val vonrSupported: Boolean = false,
    val propertyReadbacks: Map<String, String> = emptyMap()
)

data class DeviceInfo(
    val model: String = "", val android: String = "", val baseband: String = "",
    val ril: String = "", val operator: String = "", val plmn: String = "",
    val networkType: String = "", val nrType: String = ""
)

data class ServiceModeRfSnapshot(
    val success: Boolean = false,
    val simSlot: Int = 0,
    val rawLines: List<String> = emptyList(),
    val band: String = "",
    val arfcn: String = "",
    val pci: String = "",
    val bandwidthMhz: String = "",
    val scsKhz: String = "",
    val rrcState: String = "",
    val rsrp: String = "",
    val rsrq: String = "",
    val sinr: String = "",
    val rssi: String = "",
    val ri: String = "",
    val cqi: String = "",
    val mcsDl: String = "",
    val mcsUl: String = "",
    val layers: String = "",
    val dlBler: String = "",
    val txPower: String = "",
    val tpDl: String = "",
    val bwpId: String = "",
    val ssbId: String = "",
    val carrierInfo: String = "",
    val neighborCells: List<String> = emptyList(),
    val error: String = ""
)

object ModemManager {
    const val MODE_5G_4G_3G_2G = 26
    const val MODE_NR_PREFERRED = 11
    const val MODE_5G_4G = 28
    const val MODE_4G_3G_2G = 9
    const val MODE_4G_ONLY = 38
    const val MODE_3G_ONLY = 2
    const val MODE_2G_ONLY = 1

    private const val INT_MAX_SENTINEL = 2_000_000_000

    /** Splits `dumpsys telephony.registry` into per-Phone-Id sections so SIM 0 & SIM 1 never bleed together. */
    private fun extractPhoneBlock(fullDump: String, simSlot: Int): String {
        val safeSlot = simSlot.coerceIn(0, 1)
        val markers = Regex("""(?m)^\s*Phone Id=(\d+)\s*$""").findAll(fullDump).toList()
        if (markers.isEmpty()) return fullDump
        val targetIdx = markers.indexOfFirst { it.groupValues[1].toIntOrNull() == safeSlot }
        if (targetIdx < 0) return ""
        val start = markers[targetIdx].range.first
        val end = if (targetIdx + 1 < markers.size) markers[targetIdx + 1].range.first else fullDump.length
        return fullDump.substring(start, end)
    }

    private fun fetchRegistryDump(): String =
        RootShell.run("dumpsys telephony.registry 2>/dev/null").stdout

    private fun sanitizePci(raw: String?): String {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isBlank() || cleaned == "2147483647" || cleaned == "-1" || cleaned.contains("2147483647")) return "?"
        return cleaned.replace("*", "•")
    }

    private fun sanitizeTac(raw: String?): String {
        val cleaned = raw?.trim().orEmpty()
        if (cleaned.isBlank() || cleaned == "2147483647" || cleaned == "-1") return "?"
        return cleaned.replace("*", "•")
    }

    private fun normalizeNrBand(rawBand: String, arfcn: Int): String {
        val num = Regex("""\d+""").find(rawBand)?.value?.toIntOrNull()
        // On SM-M326B (INS), Samsung/MTK dumpsys reports mBands=[77] for Jio n78 ARFCN 634080,
        // while *#2263# RF Support only has n78 (no n77) and *#0011# reports "NR Band: 78".
        if (num == 77 && arfcn in 620000..653333) return "n78"
        if (num != null && num > 0) return "n$num"
        return nrArfcnToBand(arfcn)
    }

    fun normalizeBandCode(band: String): String {
        val trimmed = band.trim()
        val nrMatch = Regex("""^[nN](\d+)""").find(trimmed)
        if (nrMatch != null) return "n${nrMatch.groupValues[1]}"
        val lteMatch = Regex("""^[bB](\d+)""").find(trimmed)
        if (lteMatch != null) return "B${lteMatch.groupValues[1]}"
        return trimmed
    }

    /** Exact 3GPP TS 38.104 NR-ARFCN to DL center frequency in MHz */
    fun nrArfcnToFreqMhz(arfcn: Int): Double = when {
        arfcn in 0..599999 -> arfcn * 0.005
        arfcn in 600000..2016666 -> 3000.0 + (arfcn - 600000) * 0.015
        arfcn in 2016667..3279165 -> 24250.08 + (arfcn - 2016667) * 0.060
        else -> 0.0
    }

    /** Maps common NR-ARFCN ranges to the actual 5G band used on SM-M326B */
    fun nrArfcnToBand(arfcn: Int): String = when (arfcn) {
        in 422000..434000 -> "n1"
        in 361000..376000 -> "n3"
        in 173800..178800 -> "n5"
        in 524000..538000 -> "n7"
        in 185000..192000 -> "n8"
        in 158200..164200 -> "n20"
        in 151600..160600 -> "n28"
        in 514000..524000 -> "n38"
        in 460000..480000 -> "n40"
        in 499200..537999 -> "n41"
        in 422000..440000 -> "n66"
        in 620000..653333 -> "n78"
        in 653334..680000 -> "n77"
        in 693334..733333 -> "n79"
        else -> if (arfcn > 0) "n?" else "?"
    }

    /** 3GPP TS 36.101 LTE EARFCN to DL center frequency in MHz */
    fun lteEarfcnToFreqMhz(earfcn: Int): Double = when (earfcn) {
        in 0..599 -> 2110.0 + 0.1 * (earfcn - 0)
        in 600..1199 -> 1930.0 + 0.1 * (earfcn - 600)
        in 1200..1949 -> 1805.0 + 0.1 * (earfcn - 1200)
        in 1950..2399 -> 2110.0 + 0.1 * (earfcn - 1950)
        in 2400..2649 -> 869.0 + 0.1 * (earfcn - 2400)
        in 2750..3449 -> 2620.0 + 0.1 * (earfcn - 2750)
        in 3450..3799 -> 925.0 + 0.1 * (earfcn - 3450)
        in 5010..5179 -> 729.0 + 0.1 * (earfcn - 5010)
        in 5730..5849 -> 734.0 + 0.1 * (earfcn - 5730)
        in 6150..6449 -> 791.0 + 0.1 * (earfcn - 6150)
        in 8690..9039 -> 859.0 + 0.1 * (earfcn - 8690)
        in 9210..9659 -> 758.0 + 0.1 * (earfcn - 9210)
        in 37750..38249 -> 2570.0 + 0.1 * (earfcn - 37750)
        in 38650..39649 -> 2300.0 + 0.1 * (earfcn - 38650)
        in 39650..41589 -> 2496.0 + 0.1 * (earfcn - 39650)
        in 66436..67335 -> 2110.0 + 0.1 * (earfcn - 66436)
        else -> 0.0
    }

    fun formatFreqMhz(freqMhz: Double): String =
        if (freqMhz > 0.0) "${((freqMhz * 10.0).roundToInt() / 10.0)} MHz" else ""

    suspend fun getDeviceInfo(simSlot: Int = 0) = withContext(Dispatchers.IO) {
        val safeSlot = simSlot.coerceIn(0, 1)
        DeviceInfo(
            model = RootShell.getProp("ro.product.model"),
            android = RootShell.getProp("ro.build.version.release"),
            baseband = RootShell.getProp("gsm.version.baseband").split(",").getOrElse(safeSlot) { "" }.trim()
                .ifBlank { RootShell.getProp("gsm.version.baseband").split(",").firstOrNull().orEmpty() },
            ril = RootShell.getProp("gsm.version.ril-impl"),
            operator = RootShell.getProp("gsm.operator.alpha").split(",").getOrElse(safeSlot) { "" }.trim(),
            plmn = RootShell.getProp("gsm.operator.numeric").split(",").getOrElse(safeSlot) { "" }.trim(),
            networkType = RootShell.getProp("gsm.network.type").split(",").getOrElse(safeSlot) { "" }.trim(),
            nrType = RootShell.getProp("ril.nrnetworktype").split(",").getOrElse(safeSlot) { "" }.trim()
        )
    }

    @Volatile private var cachedMetaTsMs: Long = 0L
    @Volatile private var cachedMeta0: CachedCellMeta = CachedCellMeta()
    @Volatile private var cachedMeta1: CachedCellMeta = CachedCellMeta()
    @Volatile private var cachedAlphas: List<String> = emptyList()
    @Volatile private var cachedPlmns: List<String> = emptyList()
    @Volatile private var cachedTypes: List<String> = emptyList()

    private data class CachedCellMeta(
        val band: String = "",
        val arfcn: Int = 0,
        val freqMhz: Double = 0.0,
        val pci: String = "",
        val cqi: Int = -1,
        val ta: Int = -1,
        val neighborCount: Int = 0
    )

    suspend fun getDualLiveSignalReports(forceMeta: Boolean = false): Pair<LiveSignalReport, LiveSignalReport> = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val refreshMeta = forceMeta || cachedMetaTsMs == 0L || (t0 - cachedMetaTsMs) >= 2000L
        val cmd = if (refreshMeta) {
            """
                echo "GNM_A=${'$'}(getprop gsm.operator.alpha 2>/dev/null)"
                echo "GNM_P=${'$'}(getprop gsm.operator.numeric 2>/dev/null)"
                echo "GNM_T=${'$'}(getprop gsm.network.type 2>/dev/null)"
                dumpsys telephony.registry 2>/dev/null | grep -E '^[[:space:]]*(Phone Id=|mServiceState=|mSignalStrength=|mCellInfo=)'
            """.trimIndent()
        } else {
            // Fast 4 Hz (250 ms) path: only live mServiceState + mSignalStrength (skips bulky stale mCellInfo)
            "dumpsys telephony.registry 2>/dev/null | grep -E '^[[:space:]]*(Phone Id=|mServiceState=|mSignalStrength=)'"
        }
        val out = RootShell.run(cmd, timeoutSecs = 3).stdout
        val elapsed = (System.currentTimeMillis() - t0).coerceAtLeast(1L)

        var alphas = cachedAlphas
        var plmns = cachedPlmns
        var types = cachedTypes
        val bodyLines = ArrayList<String>(16)
        for (line in out.lineSequence()) {
            when {
                line.startsWith("GNM_A=") -> alphas = line.removePrefix("GNM_A=").split(",")
                line.startsWith("GNM_P=") -> plmns = line.removePrefix("GNM_P=").split(",")
                line.startsWith("GNM_T=") -> types = line.removePrefix("GNM_T=").split(",")
                else -> bodyLines.add(line)
            }
        }
        if (refreshMeta) {
            cachedAlphas = alphas
            cachedPlmns = plmns
            cachedTypes = types
            cachedMetaTsMs = t0
        }
        val body = bodyLines.joinToString("\n")
        val now = System.currentTimeMillis()
        val r0 = parseLiveSignalFromBlock(
            block = extractPhoneBlock(body, 0),
            simSlot = 0,
            opProp = alphas.getOrElse(0) { "" }.trim(),
            plmnProp = plmns.getOrElse(0) { "" }.trim(),
            netProp = types.getOrElse(0) { "" }.trim(),
            nowMs = now,
            elapsedMs = elapsed,
            metaRefresh = refreshMeta
        )
        val r1 = parseLiveSignalFromBlock(
            block = extractPhoneBlock(body, 1),
            simSlot = 1,
            opProp = alphas.getOrElse(1) { "" }.trim(),
            plmnProp = plmns.getOrElse(1) { "" }.trim(),
            netProp = types.getOrElse(1) { "" }.trim(),
            nowMs = now,
            elapsedMs = elapsed,
            metaRefresh = refreshMeta
        )
        r0 to r1
    }

    suspend fun getLiveSignalReport(simSlot: Int = 0): LiveSignalReport = withContext(Dispatchers.IO) {
        val pair = getDualLiveSignalReports()
        if (simSlot == 1) pair.second else pair.first
    }

    private fun computePlacementScoreExact(rsrp: Int, rsrq: Int, sinr: Int): Triple<Float, Int, String> {
        var totalWeight = 0.0
        var weightedSum = 0.0
        if (sinr in -30..50) {
            val s = ((sinr + 5).toFloat() / 30f).coerceIn(0f, 1f) * 100f
            weightedSum += s * 0.45
            totalWeight += 0.45
        }
        if (rsrp in -156..-31) {
            val s = ((rsrp + 120).toFloat() / 50f).coerceIn(0f, 1f) * 100f
            weightedSum += s * 0.35
            totalWeight += 0.35
        }
        if (rsrq in -43..-1) {
            val s = ((rsrq + 20).toFloat() / 15f).coerceIn(0f, 1f) * 100f
            weightedSum += s * 0.20
            totalWeight += 0.20
        }
        if (totalWeight <= 0.0) return Triple(0f, 0, "No Signal")
        val exact = (weightedSum / totalWeight).toFloat().coerceIn(0f, 100f)
        val score = exact.roundToInt().coerceIn(0, 100)
        val rating = when {
            score >= 80 -> "Excellent"
            score >= 60 -> "Good"
            score >= 40 -> "Fair"
            else -> "Poor"
        }
        return Triple(exact, score, rating)
    }

    private fun parseIntIn(text: String, regex: Regex, range: IntRange): Int? {
        val v = regex.find(text)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: return null
        return if (v in range) v else null
    }

    private fun parseLiveSignalFromBlock(
        block: String,
        simSlot: Int,
        opProp: String,
        plmnProp: String,
        netProp: String,
        nowMs: Long,
        elapsedMs: Long,
        metaRefresh: Boolean = true
    ): LiveSignalReport {
        if (block.isBlank()) {
            return LiveSignalReport(
                timestampMs = nowMs, simSlot = simSlot, operator = opProp, plmn = plmnProp,
                rat = netProp.ifBlank { "No Signal" }, source = "No telephony data", dumpLatencyMs = elapsedMs
            )
        }
        val ssLine = block.lineSequence().firstOrNull { it.contains("mServiceState=") }.orEmpty()
        val sigLine = block.lineSequence().firstOrNull { it.contains("mSignalStrength=") }.orEmpty()

        val rawDataRat = Regex("""MobileDataRat=([^,\s}]+)""").find(ssLine)?.groupValues?.getOrNull(1).orEmpty()
        val bwMhz = Regex("""mCellBandwidths=\[(\d+)""").find(ssLine)?.groupValues?.getOrNull(1)
            ?.toIntOrNull()?.let { if (it >= 1000) it / 1000 else it } ?: 0
        val chan = Regex("""mChannelNumber=(-?\d+)""").find(ssLine)?.groupValues?.getOrNull(1)
            ?.toIntOrNull()?.takeIf { it in 1 until INT_MAX_SENTINEL } ?: 0
        val op = opProp.ifBlank {
            Regex("""mOperatorAlphaLong=([^,\s}]+)""").find(ssLine)?.groupValues?.getOrNull(1).orEmpty()
        }

        val nrCells = parseNrCellsFromBlock(block, bwMhz)
        val lteCells = parseLteCellsFromBlock(block, bwMhz)
        val servingNr = nrCells.firstOrNull { it.isServing }
        val servingLte = lteCells.firstOrNull { it.isServing }

        // Parse LIVE mSignalStrength line first (more frequent than cached mCellInfo!)
        val nrChunk = Regex("""mNr=CellSignalStrengthNr:\{([^}]+)\}""").find(sigLine)?.groupValues?.getOrNull(1).orEmpty()
        val lteChunk = Regex("""mLte=CellSignalStrengthLte:\s*(.*?)(?:,mNr=|,SignalBarInfo|\})""").find(sigLine)?.groupValues?.getOrNull(1).orEmpty()

        val nrRsrp = parseIntIn(nrChunk, Regex("""ssRsrp\s*=\s*(-?\d+)"""), -156..-31)
        val nrRsrq = parseIntIn(nrChunk, Regex("""ssRsrq\s*=\s*(-?\d+)"""), -43..-1)
        val nrSinr = parseIntIn(nrChunk, Regex("""ssSinr\s*=\s*(-?\d+)"""), -30..50)
        val nrLvl = parseIntIn(sigLine, Regex("""nrLevel\s*=\s*(\d+)"""), 0..4)
            ?: parseIntIn(nrChunk, Regex("""level\s*=\s*(\d+)"""), 0..4)

        val lteRsrp = parseIntIn(lteChunk, Regex("""rsrp=(-?\d+)"""), -156..-31)
        val lteRsrq = parseIntIn(lteChunk, Regex("""rsrq=(-?\d+)"""), -43..-1)
        val lteSinr = parseIntIn(lteChunk, Regex("""rssnr=(-?\d+)"""), -30..50)
        val lteRssi = parseIntIn(lteChunk, Regex("""rssi=(-?\d+)"""), -125..-30)
        val lteCqi = parseIntIn(lteChunk, Regex("""\bcqi=(\d+)"""), 0..15)
        val lteTa = parseIntIn(lteChunk, Regex("""\bta=(\d+)"""), 0..1282)
        val lteLvl = parseIntIn(sigLine, Regex("""lteLevel\s*=\s*(\d+)"""), 0..4)
            ?: parseIntIn(lteChunk, Regex("""level=(\d+)"""), 0..4)

        val isNrPrimary = sigLine.contains("primary=CellSignalStrengthNr") ||
            rawDataRat.contains("NR", ignoreCase = true) ||
            netProp.contains("NR", ignoreCase = true) ||
            (nrRsrp != null && lteRsrp == null)
        val isNrSa = rawDataRat.equals("NR_SA", ignoreCase = true) ||
            netProp.equals("NR_SA", ignoreCase = true) ||
            (isNrPrimary && lteRsrp == null)

        val rsrp: Int
        val rsrq: Int
        val sinr: Int
        val rssi: Int
        val cqi: Int
        val ta: Int
        val level: Int
        val source: String

        if (isNrPrimary && (nrRsrp != null || servingNr != null)) {
            rsrp = nrRsrp ?: servingNr?.ssRsrp ?: -999
            rsrq = nrRsrq ?: servingNr?.ssRsrq ?: -999
            sinr = nrSinr ?: servingNr?.ssSinr ?: -999
            // Android reports LTE RSSI only when LTE anchor is active (NSA); never invent RSSI on NR SA
            rssi = if (!isNrSa && lteRssi != null) lteRssi else -999
            cqi = lteCqi ?: -1
            ta = lteTa ?: -1
            level = nrLvl ?: servingNr?.level ?: 0
            source = if (nrRsrp != null) "mSignalStrength (NR)" else "mCellInfo (NR)"
        } else if (lteRsrp != null || servingLte != null) {
            rsrp = lteRsrp ?: servingLte?.rsrp ?: -999
            rsrq = lteRsrq ?: servingLte?.rsrq ?: -999
            sinr = lteSinr ?: servingLte?.rssnr ?: -999
            rssi = lteRssi ?: -999
            cqi = lteCqi ?: (servingLte?.cqi?.takeIf { it in 0..15 } ?: -1)
            val cellTa = parseIntIn(
                block.lineSequence().firstOrNull { it.contains("mCellInfo=") }.orEmpty(),
                Regex("""\bta=(\d+)"""), 0..1282
            )
            ta = lteTa ?: cellTa ?: -1
            level = lteLvl ?: servingLte?.level ?: 0
            source = if (lteRsrp != null) "mSignalStrength (LTE)" else "mCellInfo (LTE)"
        } else {
            rsrp = -999; rsrq = -999; sinr = -999; rssi = lteRssi ?: -999
            cqi = -1; ta = -1; level = 0; source = "Unavailable"
        }

        val prevMeta = if (simSlot == 1) cachedMeta1 else cachedMeta0
        val arfcn = when {
            isNrPrimary -> servingNr?.arfcn?.takeIf { it > 0 } ?: chan.takeIf { it > 0 } ?: prevMeta.arfcn
            else -> servingLte?.earfcn?.takeIf { it > 0 } ?: chan.takeIf { it > 0 } ?: prevMeta.arfcn
        }
        val band = when {
            isNrPrimary -> {
                val rawB = servingNr?.bands.orEmpty()
                if (rawB.isNotBlank()) normalizeNrBand(rawB, arfcn)
                else prevMeta.band.ifBlank { nrArfcnToBand(arfcn) }
            }
            servingLte != null && servingLte.bands.isNotBlank() -> servingLte.bands
            else -> prevMeta.band
        }
        val freqMhz = when {
            isNrPrimary && arfcn > 0 -> nrArfcnToFreqMhz(arfcn)
            !isNrPrimary && arfcn > 0 -> lteEarfcnToFreqMhz(arfcn)
            else -> prevMeta.freqMhz
        }
        val pci = when {
            isNrPrimary -> servingNr?.pci?.takeIf { it != "?" && it.isNotBlank() }.orEmpty()
            else -> servingLte?.pci?.takeIf { it != "?" && it.isNotBlank() }.orEmpty()
        }.ifBlank {
            Regex("""mPci\s*=\s*([0-9*]+)""").find(ssLine)?.groupValues?.getOrNull(1)
                ?.let { sanitizePci(it) }?.takeIf { it != "?" } ?: prevMeta.pci.ifBlank { "?" }
        }
        val ratDisplay = when {
            isNrSa -> "5G NR SA"
            isNrPrimary -> "5G NR NSA"
            rawDataRat.equals("LTE", true) || netProp.equals("LTE", true) -> "4G LTE"
            rawDataRat.isNotBlank() -> rawDataRat
            netProp.isNotBlank() -> netProp
            else -> "Unknown"
        }
        val (scoreExact, score, rating) = computePlacementScoreExact(rsrp, rsrq, sinr)
        val effCqi = if (cqi in 0..15) cqi else prevMeta.cqi
        val effTa = if (ta in 0..1282) ta else prevMeta.ta
        val neighbors = if (metaRefresh) {
            if (isNrPrimary) (nrCells.size - (if (servingNr != null) 1 else 0)).coerceAtLeast(0)
            else (lteCells.size - (if (servingLte != null) 1 else 0)).coerceAtLeast(0)
        } else prevMeta.neighborCount
        if (metaRefresh) {
            val nm = CachedCellMeta(band = band, arfcn = arfcn, freqMhz = freqMhz, pci = pci, cqi = effCqi, ta = effTa, neighborCount = neighbors)
            if (simSlot == 1) cachedMeta1 = nm else cachedMeta0 = nm
        }

        return LiveSignalReport(
            timestampMs = nowMs,
            simSlot = simSlot,
            operator = op,
            plmn = plmnProp,
            rat = ratDisplay,
            isNr = isNrPrimary,
            isNrSa = isNrSa,
            band = band,
            arfcn = arfcn,
            frequencyMhz = freqMhz,
            bandwidthMhz = bwMhz,
            pci = pci,
            rsrp = rsrp,
            rsrq = rsrq,
            sinr = sinr,
            rssi = rssi,
            cqi = effCqi,
            ta = effTa,
            level = level,
            source = source,
            score = score,
            scoreExact = scoreExact,
            rating = rating,
            dumpLatencyMs = elapsedMs,
            neighborCount = neighbors
        )
    }

    suspend fun getSignalInfo(simSlot: Int = 0) = withContext(Dispatchers.IO) {
        val safeSlot = simSlot.coerceIn(0, 1)
        val raw = RootShell.getProp("ril.signal.param")
        val parts = raw.split(";")
        var rsrp = -999
        var sinr = -999
        var rsrq = -999
        if (safeSlot == 0 && parts.size >= 7) {
            rsrp = parts[4].trim().toIntOrNull()?.takeIf { it in -140..-44 } ?: -999
            sinr = parts[5].trim().toIntOrNull()?.takeIf { it in -30..50 } ?: -999
            rsrq = parts[6].trim().toIntOrNull()?.takeIf { it in -43..-3 } ?: -999
        }
        // Fallback to live serving cell from dumpsys telephony.registry for the requested SIM slot
        if (rsrp == -999) {
            val block = extractPhoneBlock(fetchRegistryDump(), safeSlot)
            val nrServing = parseNrCellsFromBlock(block, 0).firstOrNull { it.isServing }
            val lteServing = parseLteCellsFromBlock(block).firstOrNull { it.isServing }
            if (nrServing != null && nrServing.ssRsrp in -140..-44) {
                rsrp = nrServing.ssRsrp
                if (sinr == -999) sinr = nrServing.ssSinr
                if (rsrq == -999) rsrq = nrServing.ssRsrq
            } else if (lteServing != null && lteServing.rsrp in -140..-44) {
                rsrp = lteServing.rsrp
                if (sinr == -999) sinr = lteServing.rssnr
                if (rsrq == -999) rsrq = lteServing.rsrq
            }
        }
        SignalInfo(
            rsrp = rsrp,
            sinr = sinr,
            rsrq = rsrq,
            networkType = RootShell.getProp("gsm.network.type").split(",").getOrElse(safeSlot) { "" }.trim(),
            operator = RootShell.getProp("gsm.operator.alpha").split(",").getOrElse(safeSlot) { "" }.trim(),
            plmn = RootShell.getProp("gsm.sim.operator.numeric").split(",").getOrElse(safeSlot) { "" }.trim()
        )
    }

    private fun querySamsungImsSwitches(simSlot: Int): Map<String, Boolean> {
        val safeSlot = simSlot.coerceIn(0, 1)
        val raw = RootShell.run(
            "su 1000 -c 'content query --uri content://com.sec.ims.settings/imsswitch#simslot$safeSlot' 2>/dev/null",
            5
        ).stdout
        val map = mutableMapOf<String, Boolean>()
        val rowRegex = Regex("""name=([^,\s]+),\s*enabled=(\d+)""")
        for (m in rowRegex.findAll(raw)) {
            map[m.groupValues[1].trim().lowercase()] = m.groupValues[2].trim() == "1"
        }
        return map
    }

    suspend fun getModemStatus(simSlot: Int = 0) = withContext(Dispatchers.IO) {
        val safeSlot = simSlot.coerceIn(0, 1)
        val simStates = RootShell.getProp("gsm.sim.state").split(",")
        val imsSwitches = querySamsungImsSwitches(safeSlot)
        val vowifiKey = if (safeSlot == 0) "wifi_call_enable1" else "wifi_call_enable2"
        val vowifiSetting = RootShell.run("settings get system $vowifiKey 2>/dev/null").stdout.trim()
        val vowifiGlobal = RootShell.run("settings get global wifi_calling_enabled 2>/dev/null").stdout.trim()
        val prefNetRaw = RootShell.run("settings get global preferred_network_mode 2>/dev/null").stdout.trim()
        val prefNetSlot = prefNetRaw.split(",").getOrElse(safeSlot) { "" }.trim().toIntOrNull()
            ?: RootShell.getProp("ro.telephony.default_network").split(",").getOrElse(safeSlot) { "" }.trim().toIntOrNull()
            ?: -1

        val allowedTypes = RootShell.run("cmd phone get-allowed-network-types-for-users -s $safeSlot 2>/dev/null").stdout.trim()
        val properties = mapOf(
            "ims_volte" to (imsSwitches["volte"]?.let { if (it) "1" else "0" } ?: "Not reported"),
            "ims_mmtel" to (imsSwitches["mmtel"]?.let { if (it) "1" else "0" } ?: "Not reported"),
            "ims_vilte" to (imsSwitches["mmtel-video"]?.let { if (it) "1" else "0" } ?: "Not reported"),
            "ims_smsip" to (imsSwitches["smsip"]?.let { if (it) "1" else "0" } ?: "Not reported"),
            "ims_rcs" to (imsSwitches["rcs"]?.let { if (it) "1" else "0" } ?: "Not reported"),
            "vowifi_setting" to vowifiSetting.ifBlank { vowifiGlobal.ifBlank { "Not reported" } },
            "smart_5g" to RootShell.run("settings get global smart_5g 2>/dev/null").stdout.trim(),
            "semi_smart_5g" to RootShell.run("settings get global semi_smart_5g 2>/dev/null").stdout.trim(),
            "preferred_network_mode" to prefNetRaw,
            "allowed_network_types" to allowedTypes,
            "nrSaMode" to RootShell.getProp("persist.vendor.radio.nr_sa_mode"),
            "nrNsaMode" to RootShell.getProp("persist.vendor.radio.nr_nsa_mode"),
            "endc" to RootShell.getProp("persist.vendor.radio.endc_enabled"),
            "nrEnabled" to RootShell.getProp("persist.vendor.radio.nr.enabled"),
            "vonr" to RootShell.getProp("persist.vendor.radio.vonr_enabled")
        )

        val block = extractPhoneBlock(fetchRegistryDump(), safeSlot)
        val isNrSaLive = block.contains("getRilDataRadioTechnology=20(NR_SA)") || block.contains("MobileDataRat=NR_SA")
        val isNrAllowed = allowedTypes.uppercase().contains("NR")
        val nrMode = when {
            isNrSaLive -> "NR_SA (live)"
            properties["nrSaMode"] == "1" && properties["nrNsaMode"] == "1" -> "SA + NSA props set"
            properties["nrSaMode"] == "1" -> "SA prop set"
            properties["nrNsaMode"] == "1" -> "NSA prop set"
            isNrAllowed -> "NR allowed in Telephony"
            else -> "LTE/Legacy only"
        }

        val volteReal = imsSwitches["volte"] ?: imsSwitches["mmtel"] ?: (RootShell.getProp("persist.vendor.mtk.volte.enable") == "1")
        val vilteReal = imsSwitches["mmtel-video"] ?: (RootShell.getProp("persist.vendor.mtk.vilte.enable") == "1")
        val vowifiReal = vowifiSetting == "1" || vowifiGlobal == "1"
        val roamingKey = if (safeSlot == 0) "data_roaming" else "data_roaming2"

        ModemStatus(
            simSlot = safeSlot,
            volte = volteReal,
            vowifi = vowifiReal,
            vilte = vilteReal,
            vonr = properties["vonr"] == "1",
            smsip = imsSwitches["smsip"] == true,
            rcs = imsSwitches["rcs"] == true,
            endc = properties["endc"] == "1",
            nrEnabled = isNrAllowed || properties["nrEnabled"] == "1",
            sim1State = simStates.getOrElse(0) { "Not reported" }.trim().ifBlank { "Not reported" },
            sim2State = simStates.getOrElse(1) { "Not reported" }.trim().ifBlank { "Not reported" },
            nrMode = nrMode,
            preferredRat = RootShell.getProp("persist.vendor.radio.rat_priority"),
            networkMode = prefNetSlot,
            dataRoaming = RootShell.run("settings get global $roamingKey 2>/dev/null").stdout.trim() == "1",
            airplaneMode = RootShell.run("settings get global airplane_mode_on 2>/dev/null").stdout.trim() == "1",
            imsSwitchSource = if (imsSwitches.isNotEmpty()) "Samsung imsswitch#simslot$safeSlot" else "Vendor props fallback",
            // Verified in /vendor/lib64/libsec-ril.so: "OnOemNetworkDone - VONR(GET/SET) is not supported"
            vonrSupported = false,
            propertyReadbacks = properties
        )
    }

    private fun updateSamsungImsSwitch(simSlot: Int, name: String, enable: Boolean): Boolean {
        val safeSlot = simSlot.coerceIn(0, 1)
        val v = if (enable) 1 else 0
        val res = RootShell.run(
            "su 1000 -c \"content update --uri content://com.sec.ims.settings/imsswitch#simslot$safeSlot --bind enabled:i:$v --where \\\"name='$name'\\\"\" 2>&1",
            6
        )
        if (!res.success) return false
        val readback = querySamsungImsSwitches(safeSlot)[name.lowercase()]
        return readback == enable
    }

    suspend fun setVolte(enable: Boolean, simSlot: Int = 0): Boolean = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val swOk = updateSamsungImsSwitch(simSlot, "volte", enable)
        val propOk = RootShell.setProp("persist.vendor.mtk.volte.enable", v)
        RootShell.setProp("persist.vendor.radio.volte_enabled", v)
        val voiceKey = if (simSlot == 0) "voicecall_type" else "voicecall_type2"
        RootShell.run("settings put system $voiceKey ${if (enable) 0 else 1}")
        swOk || propOk
    }

    suspend fun setVoWifi(enable: Boolean, simSlot: Int = 0): Boolean = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val key = if (simSlot == 0) "wifi_call_enable1" else "wifi_call_enable2"
        val r1 = RootShell.run("settings put system $key $v").success
        val r2 = RootShell.run("settings put global wifi_calling_enabled $v").success
        RootShell.setProp("persist.vendor.radio.wfc_enabled", v)
        r1 && r2
    }

    suspend fun setViLte(enable: Boolean, simSlot: Int = 0): Boolean = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val swOk = updateSamsungImsSwitch(simSlot, "mmtel-video", enable)
        val propOk = RootShell.setProp("persist.vendor.mtk.vilte.enable", v)
        RootShell.setProp("persist.vendor.radio.vilte_enabled", v)
        swOk || propOk
    }

    suspend fun setVoNr(enable: Boolean): Boolean = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        val r1 = RootShell.setProp("persist.vendor.radio.vonr_enabled", v)
        val r2 = RootShell.setProp("persist.vendor.radio.vonr_setting_enabled", v)
        r1 && r2
    }

    suspend fun setEndc(enable: Boolean): Boolean = withContext(Dispatchers.IO) {
        val value = if (enable) "1" else "0"
        RootShell.setProp("persist.vendor.radio.endc_enabled", value) && RootShell.getProp("persist.vendor.radio.endc_enabled") == value
    }

    suspend fun setNrEnabled(enable: Boolean): Boolean = withContext(Dispatchers.IO) {
        val value = if (enable) "1" else "0"
        RootShell.setProp("persist.vendor.radio.nr.enabled", value) && RootShell.getProp("persist.vendor.radio.nr.enabled") == value
    }

    suspend fun restoreImsToStock(simSlot: Int = 0): String = withContext(Dispatchers.IO) {
        val results = listOf(
            "VoLTE" to setVolte(true, simSlot),
            "VoWiFi" to setVoWifi(true, simSlot),
            "ViLTE" to setViLte(true, simSlot)
        )
        val failed = results.filterNot { it.second }.map { it.first }
        if (failed.isEmpty()) "✓ IMS switches restored to enabled for SIM ${simSlot + 1} (VoNR GET/SET is unsupported by M326B libsec-ril)."
        else "⚠ Some IMS switches could not be verified: ${failed.joinToString(", ")}"
    }

    suspend fun setNetworkMode(mode: Int, simSlot: Int = 0): Boolean = withContext(Dispatchers.IO) {
        val safeSlot = simSlot.coerceIn(0, 1)
        if (BandLockManager.setNetworkMode(mode, safeSlot)) return@withContext true
        // Preserve the other slot's value in Samsung's comma-separated preferred_network_mode ("26,9")
        val current = RootShell.run("settings get global preferred_network_mode 2>/dev/null").stdout.trim()
        val parts = current.split(",").map { it.trim() }.toMutableList()
        while (parts.size < 2) parts.add("9")
        parts[safeSlot] = mode.toString()
        val merged = parts.take(2).joinToString(",")
        RootShell.run("settings put global preferred_network_mode $merged").success
    }

    suspend fun setNrMode(sa: Boolean, nsa: Boolean): Boolean = withContext(Dispatchers.IO) {
        val saValue = if (sa) "1" else "0"
        val nsaValue = if (nsa) "1" else "0"
        val saApplied = RootShell.setProp("persist.vendor.radio.nr_sa_mode", saValue) && RootShell.getProp("persist.vendor.radio.nr_sa_mode") == saValue
        val nsaApplied = RootShell.setProp("persist.vendor.radio.nr_nsa_mode", nsaValue) && RootShell.getProp("persist.vendor.radio.nr_nsa_mode") == nsaValue
        saApplied && nsaApplied
    }

    suspend fun setDataRoaming(enable: Boolean, simSlot: Int = 0) = withContext(Dispatchers.IO) {
        val key = if (simSlot == 0) "data_roaming" else "data_roaming2"
        RootShell.run("settings put global $key ${if (enable) 1 else 0}")
    }

    suspend fun setAirplaneMode(enable: Boolean) = withContext(Dispatchers.IO) {
        val v = if (enable) "1" else "0"
        RootShell.run("settings put global airplane_mode_on $v")
        RootShell.run("am broadcast -a android.intent.action.AIRPLANE_MODE --ez state $enable")
    }

    /** Real Samsung IMS readout (replaces nonexistent `dumpsys ims`) */
    suspend fun getImsStatus(simSlot: Int = 0): String = withContext(Dispatchers.IO) {
        val safeSlot = simSlot.coerceIn(0, 1)
        val switches = RootShell.run(
            "su 1000 -c 'content query --uri content://com.sec.ims.settings/imsswitch#simslot$safeSlot' 2>&1",
            6
        ).stdout.trim()
        val resolver = RootShell.run(
            "dumpsys phone 2>/dev/null | grep -A 10 'ImsResolver:' | head -n 20",
            5
        ).stdout.trim()
        val secims = RootShell.run(
            "dumpsys secims 2>/dev/null | grep -iE 'slot\\[$safeSlot\\]|mSimState|operator:' | tail -n 12",
            5
        ).stdout.trim()
        val wfc = RootShell.run("settings get system wifi_call_enable${safeSlot + 1} 2>/dev/null").stdout.trim()
        val wfcGlobal = RootShell.run("settings get global wifi_calling_enabled 2>/dev/null").stdout.trim()

        buildString {
            appendLine("=== Samsung IMS Switch (SIM ${safeSlot + 1} / slot $safeSlot) ===")
            appendLine(switches.ifBlank { "Not available (check su 1000 access)" })
            appendLine()
            appendLine("=== Wi-Fi Calling Settings ===")
            appendLine("wifi_call_enable${safeSlot + 1} = ${wfc.ifBlank { "null" }} | global wifi_calling_enabled = ${wfcGlobal.ifBlank { "null" }}")
            appendLine()
            appendLine("=== Android ImsResolver ===")
            appendLine(resolver.ifBlank { "Not reported" })
            appendLine()
            appendLine("=== Samsung secims (recent slot ${safeSlot + 1} events) ===")
            appendLine(secims.ifBlank { "No recent events" })
            appendLine()
            appendLine("=== Firmware Capability Note ===")
            appendLine("libsec-ril.so (M326BXXSCCYD2) logs: VONR(GET/SET) is not supported.")
        }.trim()
    }

    suspend fun getCellInfo(simSlot: Int = 0) = withContext(Dispatchers.IO) {
        val block = extractPhoneBlock(fetchRegistryDump(), simSlot)
        block.lines().filter {
            it.contains("mCellInfo=") || it.contains("mServiceState=") || it.contains("mPhysicalChannelConfigs=")
        }.joinToString("\n").take(4000)
    }

    private fun parseBandwidthFromBlock(block: String): Pair<Int, Int> {
        val bwRaw = Regex("""mCellBandwidths=\[([^\]]*)\]""").find(block)?.groupValues?.getOrNull(1).orEmpty()
        val svcList = bwRaw.split(",").mapNotNull { it.trim().toIntOrNull()?.takeIf { v -> v in 1_000..1_000_000 } }
        if (svcList.isNotEmpty()) {
            return (svcList.first() / 1000) to svcList.sumOf { it / 1000 }
        }
        // Samsung M326B leaves mCellBandwidths=[] empty and reports real BW in mPhysicalChannelConfigs
        val physLine = block.lineSequence().firstOrNull { it.contains("mPhysicalChannelConfigs=") }.orEmpty()
        val ccs = parsePhysicalConfigs(physLine)
        if (ccs.isNotEmpty()) {
            val primary = ccs.firstOrNull { it.isPrimary }?.bandwidthMhz ?: ccs.first().bandwidthMhz
            val total = ccs.sumOf { it.bandwidthMhz }
            return primary to total
        }
        return 0 to 0
    }

    suspend fun getActiveBandwidthMhz(simSlot: Int = 0): Int = withContext(Dispatchers.IO) {
        parseBandwidthFromBlock(extractPhoneBlock(fetchRegistryDump(), simSlot)).first
    }

    private fun parsePhysicalConfigs(physLine: String): List<ComponentCarrierInfo> {
        val content = physLine.substringAfter("mPhysicalChannelConfigs=", "")
        if (content.isBlank() || content.trim() == "[]") return emptyList()
        val list = mutableListOf<ComponentCarrierInfo>()
        for (entry in Regex("""\{([^}]+)\}""").findAll(content)) {
            val block = entry.groupValues[1]
            val status = Regex("""mConnectionStatus\s*=\s*(\w+)""").find(block)?.groupValues?.getOrNull(1).orEmpty()
            if (status.isBlank()) continue
            val dlBwKhz = Regex("""mCellBandwidthDownlinkKhz\s*=\s*(\d+)""").find(block)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val rat = Regex("""mNetworkType\s*=\s*(\w+)""").find(block)?.groupValues?.getOrNull(1).orEmpty()
            val freqRange = Regex("""mFrequencyRange\s*=\s*(\w+)""").find(block)?.groupValues?.getOrNull(1) ?: "UNKNOWN"
            val pci = Regex("""mPhysicalCellId\s*=\s*(\d+)""").find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?.takeIf { it in 0..1007 } ?: -1
            val band = Regex("""mBand\s*=\s*(\d+)""").find(block)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val chNum = Regex("""mDownlinkChannelNumber\s*=\s*(\d+)""").find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?.takeIf { it in 1..3_279_165 }
                ?: Regex("""mChannelNumber\s*=\s*(\d+)""").find(block)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    ?.takeIf { it in 1..3_279_165 } ?: 0
            list.add(
                ComponentCarrierInfo(
                    rat = rat,
                    bandwidthMhz = if (dlBwKhz in 1_000..1_000_000) dlBwKhz / 1000 else 0,
                    channelNumber = chNum,
                    pci = pci,
                    band = band,
                    isPrimary = status.contains("Primary", ignoreCase = true),
                    frequencyRange = freqRange
                )
            )
        }
        return list
    }

    private fun parseNrCellsFromBlock(block: String, servingBwMhz: Int): List<NrCellDetail> {
        val raw = block.lineSequence().firstOrNull { it.contains("mCellInfo=") }.orEmpty()
        val list = mutableListOf<NrCellDetail>()
        val pattern = Regex("""CellInfoNr:\{\s*mRegistered=(\w+).*?CellIdentityNr:\{(.*?)\}.*?CellSignalStrengthNr:\{(.*?)\}""", RegexOption.DOT_MATCHES_ALL)

        for (m in pattern.findAll(raw)) {
            val isServing = m.groupValues[1] == "YES"
            val identity = m.groupValues[2]
            val signal = m.groupValues[3]

            val pci = sanitizePci(Regex("""mPci\s*=\s*([^\s,}]+)""").find(identity)?.groupValues?.getOrNull(1))
            val tac = sanitizeTac(Regex("""mTac\s*=\s*([^\s,}]+)""").find(identity)?.groupValues?.getOrNull(1))
            val arfcn = Regex("""mNrArfcn\s*=\s*([0-9]+)""").find(identity)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?.takeIf { it in 1..3_279_165 } ?: 0
            val rawBands = Regex("""mBands\s*=\s*\[([^\]]*)\]""").find(identity)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val op = Regex("""mAlphaLong\s*=\s*(.*?)\s*m[A-Z]""").find(identity)?.groupValues?.getOrNull(1)?.trim().orEmpty()

            val rsrpRaw = Regex("""ssRsrp\s*=\s*(-?[0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -999
            val sinrRaw = Regex("""ssSinr\s*=\s*(-?[0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -999
            val rsrqRaw = Regex("""ssRsrq\s*=\s*(-?[0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -999
            val level = Regex("""level\s*=\s*([0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

            // Filter Samsung/MTK placeholder garbage neighbors:
            //   1) ssRsrp = -44, ssRsrq = 0, ssSinr = 0 (uninitialized slot)
            //   2) ssRsrp = -140, ssRsrq = -43, ssSinr = -23 (floor sentinel)
            val isPlaceholderNeighbor = !isServing && (
                (rsrpRaw == -44 && rsrqRaw == 0 && sinrRaw == 0) ||
                    (rsrpRaw <= -140 && rsrqRaw <= -43 && sinrRaw <= -23)
                )
            if (isPlaceholderNeighbor) continue

            val validRsrp = rsrpRaw in -140..-44
            val normalizedBand = normalizeNrBand(rawBands, arfcn)
            list.add(
                NrCellDetail(
                    isServing = isServing,
                    pci = pci,
                    tac = tac,
                    arfcn = arfcn,
                    frequencyMhz = nrArfcnToFreqMhz(arfcn),
                    bands = normalizedBand,
                    bandwidthMhz = if (isServing) servingBwMhz else 0,
                    operator = op.ifBlank { if (isServing) "Serving" else "Neighbor" },
                    ssRsrp = if (validRsrp) rsrpRaw else -999,
                    ssSinr = if (sinrRaw in -30..50) sinrRaw else -999,
                    ssRsrq = if (rsrqRaw in -43..-3) rsrqRaw else -999,
                    level = level
                )
            )
        }
        list.sortByDescending { it.isServing }
        return list
    }

    private fun parseLteCellsFromBlock(block: String, servingBwMhz: Int = 0): List<LteCellDetail> {
        val raw = block.lineSequence().firstOrNull { it.contains("mCellInfo=") }.orEmpty()
        val list = mutableListOf<LteCellDetail>()
        val pattern = Regex("""CellInfoLte:\{\s*mRegistered=(\w+).*?CellIdentityLte:\{(.*?)\}.*?CellSignalStrengthLte:\{(.*?)\}""", RegexOption.DOT_MATCHES_ALL)

        for (m in pattern.findAll(raw)) {
            val isServing = m.groupValues[1] == "YES"
            val identity = m.groupValues[2]
            val signal = m.groupValues[3]

            val pci = sanitizePci(Regex("""mPci\s*=\s*([^\s,}]+)""").find(identity)?.groupValues?.getOrNull(1))
            val tac = sanitizeTac(Regex("""mTac\s*=\s*([^\s,}]+)""").find(identity)?.groupValues?.getOrNull(1))
            val earfcn = Regex("""mEarfcn\s*=\s*([0-9]+)""").find(identity)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?.takeIf { it in 0..262143 } ?: 0
            val rawBands = Regex("""mBands\s*=\s*\[([^\]]*)\]""").find(identity)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val rawBw = Regex("""mBandwidth\s*=\s*([0-9]+)""").find(identity)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val bw = if (rawBw in 1_000..INT_MAX_SENTINEL) rawBw / 1000 else if (isServing) servingBwMhz else 0
            val op = Regex("""mAlphaLong\s*=\s*(.*?)\s*m[A-Z]""").find(identity)?.groupValues?.getOrNull(1)?.trim().orEmpty()

            val parsedRsrp = Regex("""\brsrp\s*=\s*(-?[0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: Regex("""mRsrp\s*=\s*(-?[0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -999
            val parsedRsrq = Regex("""\brsrq\s*=\s*(-?[0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: Regex("""mRsrq\s*=\s*(-?[0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -999
            val parsedRssnr = Regex("""\brssnr\s*=\s*(-?[0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?: Regex("""mRssnr\s*=\s*(-?[0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: -999
            val cqi = Regex("""\bcqi\s*=\s*([0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull()
                ?.takeIf { it in 0..15 } ?: 0
            val level = Regex("""level\s*=\s*([0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

            val bandStr = if (rawBands.isNotBlank()) "B${rawBands.split(",").first().trim()}" else normalizeBandCode(earfcnToBand(earfcn))

            list.add(
                LteCellDetail(
                    isServing = isServing,
                    pci = pci,
                    tac = tac,
                    earfcn = earfcn,
                    frequencyMhz = lteEarfcnToFreqMhz(earfcn),
                    bands = bandStr,
                    bandwidthMhz = bw,
                    operator = op.ifBlank { if (isServing) "Serving" else "Neighbor" },
                    rsrp = parsedRsrp.takeIf { it in -140..-44 } ?: -999,
                    rsrq = parsedRsrq.takeIf { it in -20..-3 } ?: -999,
                    rssnr = parsedRssnr.takeIf { it in -30..50 } ?: -999,
                    cqi = cqi,
                    level = level
                )
            )
        }
        list.sortByDescending { it.isServing }
        return list
    }

    suspend fun getNrCellDetails(simSlot: Int = 0): List<NrCellDetail> = withContext(Dispatchers.IO) {
        val block = extractPhoneBlock(fetchRegistryDump(), simSlot)
        val (primaryBw, _) = parseBandwidthFromBlock(block)
        parseNrCellsFromBlock(block, primaryBw)
    }

    suspend fun getLteCellDetails(simSlot: Int = 0): List<LteCellDetail> = withContext(Dispatchers.IO) {
        val block = extractPhoneBlock(fetchRegistryDump(), simSlot)
        val (primaryBw, _) = parseBandwidthFromBlock(block)
        parseLteCellsFromBlock(block, primaryBw)
    }

    suspend fun getWcdmaCellDetails(simSlot: Int = 0): List<WcdmaCellDetail> = withContext(Dispatchers.IO) {
        val raw = extractPhoneBlock(fetchRegistryDump(), simSlot)
            .lineSequence().firstOrNull { it.contains("mCellInfo=") }.orEmpty()
        val list = mutableListOf<WcdmaCellDetail>()
        val pattern = Regex("""CellInfoWcdma:\{\s*mRegistered=(\w+).*?CellIdentityWcdma:\{(.*?)\}.*?CellSignalStrengthWcdma:\{(.*?)\}""", RegexOption.DOT_MATCHES_ALL)
        for (m in pattern.findAll(raw)) {
            val isServing = m.groupValues[1] == "YES"
            val identity = m.groupValues[2]; val signal = m.groupValues[3]
            val psc = sanitizePci(Regex("""mPsc\s*=\s*([^\s,}]+)""").find(identity)?.groupValues?.getOrNull(1))
            val lac = sanitizeTac(Regex("""mLac\s*=\s*([^\s,}]+)""").find(identity)?.groupValues?.getOrNull(1))
            val arfcn = Regex("""mUarfcn\s*=\s*([0-9]+)""").find(identity)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val op = Regex("""mAlphaLong\s*=\s*([^,}]+)""").find(identity)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val rscp = Regex("""mRscp\s*=\s*(-?[0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val ecNo = Regex("""mEcNo\s*=\s*(-?[0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val level = Regex("""level\s*=\s*([0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            list.add(WcdmaCellDetail(isServing, psc, lac, arfcn, op.ifBlank { if (isServing) "Serving" else "Neighbor" }, rscp, ecNo, level))
        }
        list.sortByDescending { it.isServing }
        list
    }

    suspend fun getGsmCellDetails(simSlot: Int = 0): List<GsmCellDetail> = withContext(Dispatchers.IO) {
        val raw = extractPhoneBlock(fetchRegistryDump(), simSlot)
            .lineSequence().firstOrNull { it.contains("mCellInfo=") }.orEmpty()
        val list = mutableListOf<GsmCellDetail>()
        val pattern = Regex("""CellInfoGsm:\{\s*mRegistered=(\w+).*?CellIdentityGsm:\{(.*?)\}.*?CellSignalStrengthGsm:\{(.*?)\}""", RegexOption.DOT_MATCHES_ALL)
        for (m in pattern.findAll(raw)) {
            val isServing = m.groupValues[1] == "YES"
            val identity = m.groupValues[2]; val signal = m.groupValues[3]
            val cid = sanitizePci(Regex("""mCid\s*=\s*([^\s,}]+)""").find(identity)?.groupValues?.getOrNull(1))
            val lac = sanitizeTac(Regex("""mLac\s*=\s*([^\s,}]+)""").find(identity)?.groupValues?.getOrNull(1))
            val arfcn = Regex("""mArfcn\s*=\s*([0-9]+)""").find(identity)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val bsic = Regex("""mBsic\s*=\s*([^\s,}]+)""").find(identity)?.groupValues?.getOrNull(1) ?: "?"
            val op = Regex("""mAlphaLong\s*=\s*([^,}]+)""").find(identity)?.groupValues?.getOrNull(1)?.trim().orEmpty()
            val rssi = Regex("""mRssi\s*=\s*(-?[0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val ber = Regex("""mBitErrorRate\s*=\s*([0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            val level = Regex("""level\s*=\s*([0-9]+)""").find(signal)?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0
            list.add(GsmCellDetail(isServing, cid, lac, arfcn, bsic, op.ifBlank { if (isServing) "Serving" else "Neighbor" }, rssi, ber, level))
        }
        list.sortByDescending { it.isServing }
        list
    }

    suspend fun getAllCellInfo(simSlot: Int = 0): AllCellInfo = withContext(Dispatchers.IO) {
        val safeSlot = simSlot.coerceIn(0, 1)
        val block = extractPhoneBlock(fetchRegistryDump(), safeSlot)
        val svcState = block.lineSequence().firstOrNull { it.contains("mServiceState=") }.orEmpty()
        val physLine = block.lineSequence().firstOrNull { it.contains("mPhysicalChannelConfigs=") }.orEmpty()

        val activeRat = Regex("""getRilDataRadioTechnology=\d+\(([^)]+)\)""").find(svcState)?.groupValues?.getOrNull(1) ?: "Unknown"
        val voiceRat = Regex("""getRilVoiceRadioTechnology=\d+\(([^)]+)\)""").find(svcState)?.groupValues?.getOrNull(1).orEmpty()
        val channelNum = Regex("""mChannelNumber=(\d+)""").find(svcState)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it in 1..3_279_165 } ?: 0

        val componentCarriers = parsePhysicalConfigs(physLine)
        val (primaryBwMhz, totalBwMhz) = parseBandwidthFromBlock(block)
        val isCA = svcState.contains("isUsingCarrierAggregation=true") || componentCarriers.size > 1
        val physChannelCount = when {
            componentCarriers.isNotEmpty() -> componentCarriers.size
            isCA -> 2
            else -> 1
        }

        val activeRatDisplay = when {
            activeRat.equals("NR_SA", ignoreCase = true) -> if (physChannelCount > 1) "5G NR SA (${physChannelCount}CC)" else "5G NR SA"
            activeRat.contains("NR", ignoreCase = true) || activeRat.contains("5G", ignoreCase = true) -> if (physChannelCount > 1) "5G NR (${physChannelCount}CC)" else "5G NR"
            activeRat == "LTE" && isCA -> "LTE+ (${physChannelCount}CC)"
            activeRat == "LTE" -> "4G LTE"
            activeRat.contains("UMTS", ignoreCase = true) || activeRat.contains("WCDMA", ignoreCase = true) || activeRat.contains("HSDPA", ignoreCase = true) || activeRat.contains("HSPA", ignoreCase = true) -> "3G WCDMA"
            activeRat.contains("GPRS", ignoreCase = true) || activeRat.contains("EDGE", ignoreCase = true) || activeRat.contains("GSM", ignoreCase = true) -> "2G GSM"
            else -> activeRat
        }

        val nrCells = parseNrCellsFromBlock(block, primaryBwMhz)
        val lteCells = parseLteCellsFromBlock(block, primaryBwMhz)

        // Parse WCDMA / GSM from the SAME single dump
        val cellLine = block.lineSequence().firstOrNull { it.contains("mCellInfo=") }.orEmpty()
        val wcdmaCells = if (cellLine.contains("CellInfoWcdma")) getWcdmaCellDetails(safeSlot) else emptyList()
        val gsmCells = if (cellLine.contains("CellInfoGsm")) getGsmCellDetails(safeSlot) else emptyList()

        val freqMhz = if (activeRat.contains("NR", ignoreCase = true)) {
            nrArfcnToFreqMhz(channelNum)
        } else {
            lteEarfcnToFreqMhz(channelNum)
        }

        val hasSyntheticLte = lteCells.isEmpty() && (activeRat == "LTE" || (isCA && !activeRat.contains("NR", true)))
        val syntheticBand = if (hasSyntheticLte && channelNum > 0) normalizeBandCode(earfcnToBand(channelNum)) else ""
        val syntheticPci = componentCarriers.firstOrNull { it.isPrimary }?.pci ?: -1

        AllCellInfo(
            simSlot = safeSlot,
            nrCells = nrCells,
            lteCells = lteCells,
            wcdmaCells = wcdmaCells,
            gsmCells = gsmCells,
            activeRat = activeRat,
            activeRatDisplay = activeRatDisplay,
            channelNumber = channelNum,
            frequencyMhz = freqMhz,
            cellBandwidthMhz = primaryBwMhz,
            totalBandwidthMhz = totalBwMhz,
            isCarrierAggregation = isCA,
            componentCarriers = componentCarriers,
            physicalChannelCount = physChannelCount,
            dataRat = activeRat,
            voiceRat = voiceRat,
            hasSyntheticServingCell = hasSyntheticLte,
            syntheticBand = syntheticBand,
            syntheticEarfcn = channelNum,
            syntheticPci = syntheticPci,
            syntheticRsrp = 0,
            syntheticBwMhz = if (hasSyntheticLte) primaryBwMhz else 0
        )
    }

    /** Live *#0011# engineering-mode snapshot via sm_band_ctl (real modem RF, CA, MIMO, QAM, SCS, BWP) */
    suspend fun getServiceModeRfSnapshot(simSlot: Int = 0): ServiceModeRfSnapshot = withContext(Dispatchers.IO) {
        val safeSlot = simSlot.coerceIn(0, 1)
        val cmd = """
            BIN=${'$'}(command -v sm_band_ctl 2>/dev/null)
            [ -x "${'$'}BIN" ] || BIN=/data/adb/modules/galaxy_suite_companion/system/bin/sm_band_ctl
            [ -x "${'$'}BIN" ] || BIN=/debug_ramdisk/sm_band_ctl
            [ -x "${'$'}BIN" ] || { echo "ERROR=sm_band_ctl not installed (install galaxy_suite_companion v1.36)"; exit 127; }
            "${'$'}BIN" read-rf $safeSlot com.galaxynetmaster/.MainActivity
        """.trimIndent()
        val res = RootShell.run(cmd, 25)
        if (!res.success || !res.stdout.contains("OK=1")) {
            val err = res.stdout.lineSequence().firstOrNull { it.startsWith("ERROR=") }?.substringAfter("=")
                ?: res.output.ifBlank { "sm_band_ctl read-rf failed (unlock screen and verify companion v1.36)" }
            return@withContext ServiceModeRfSnapshot(success = false, simSlot = safeSlot, error = err)
        }
        val lines = res.stdout.lines()
            .map { it.trim() }
            .filter { it.isNotBlank() && !it.startsWith("OK=") && !it.startsWith("SIM_SLOT=") && !it.startsWith("SOURCE=") }

        fun find(regex: String): String =
            lines.firstNotNullOfOrNull { Regex(regex, RegexOption.IGNORE_CASE).find(it)?.groupValues?.getOrNull(1)?.trim() }.orEmpty()

        val ncellIdx = lines.indexOfFirst { it.startsWith("NCell") }
        val neighbors = if (ncellIdx >= 0) {
            lines.drop(ncellIdx + 1).takeWhile { it.startsWith("[") }
        } else emptyList()

        ServiceModeRfSnapshot(
            success = true,
            simSlot = safeSlot,
            rawLines = lines,
            band = find("""(?:NR|LTE)\s+Band:\s*([0-9A-Za-z]+)""").ifBlank { find("""BAND:\s*(\d+)""") },
            arfcn = find("""N?ARFCN:\s*(\d+)""").ifBlank { find("""EARFCN:\s*(\d+)""") },
            pci = find("""PCI:\s*(\d+)"""),
            bandwidthMhz = find("""CHBW:\s*(\d+)""").ifBlank { find("""BW:\s*([0-9.]+)\s*MHz""") },
            scsKhz = find("""SCS:\s*(\d+\s*KHz)"""),
            rrcState = find("""RRC:\s*([A-Za-z_]+)"""),
            rsrp = find("""(?:NR\s+)?RSRP:\s*(-?\d+)"""),
            rsrq = find("""RSRQ:\s*(-?\d+)"""),
            sinr = find("""(?:SINR|SNR):\s*(-?\d+)"""),
            rssi = find("""RSSI:\s*(-?\d+)"""),
            ri = find("""RI:\s*(\d+)"""),
            cqi = find("""CQI:\s*(\d+)"""),
            mcsDl = find("""MCS DL Idx 1:\s*(.+)$"""),
            mcsUl = find("""MCS UL Idx:\s*(.+)$"""),
            layers = find("""# of layer:\s*(\d+)"""),
            dlBler = find("""DL BLER:\s*(\d+)"""),
            txPower = find("""TX Pwr:\s*(-?\d+)"""),
            tpDl = find("""TP DL ALL:\s*(.+)$"""),
            bwpId = find("""BWP ID:\s*(\d+)"""),
            ssbId = find("""SSB ID:\s*(\d+)"""),
            carrierInfo = lines.filter { it.contains("CA Supported", ignoreCase = true) || it.contains("SCC", ignoreCase = true) || it.contains("PCC", ignoreCase = true) }.joinToString(" | "),
            neighborCells = neighbors
        )
    }

    /** Convert EARFCN to LTE band string */
    fun earfcnToBand(earfcn: Int): String = when {
        earfcn in 0..599 -> "B1 (2100)"
        earfcn in 600..1199 -> "B2 (1900)"
        earfcn in 1200..1949 -> "B3 (1800)"
        earfcn in 1950..2399 -> "B4 (1700)"
        earfcn in 2400..2649 -> "B5 (850)"
        earfcn in 2650..2749 -> "B6 (800)"
        earfcn in 2750..3449 -> "B7 (2600)"
        earfcn in 3450..3799 -> "B8 (900)"
        earfcn in 3800..4149 -> "B9 (1700)"
        earfcn in 4150..4749 -> "B10 (1700)"
        earfcn in 4750..4999 -> "B11 (1500)"
        earfcn in 5000..5179 -> "B12 (700)"
        earfcn in 5180..5279 -> "B13 (700)"
        earfcn in 5280..5379 -> "B14 (700)"
        earfcn in 5730..5849 -> "B17 (700)"
        earfcn in 5850..5999 -> "B18 (850)"
        earfcn in 6000..6149 -> "B19 (850)"
        earfcn in 6150..6449 -> "B20 (800)"
        earfcn in 6450..6599 -> "B21 (1500)"
        earfcn in 8690..9039 -> "B26 (850)"
        earfcn in 9210..9659 -> "B28 (700)"
        earfcn in 36000..36199 -> "B33 (2100 TDD)"
        earfcn in 36200..36349 -> "B34 (2100 TDD)"
        earfcn in 36350..36949 -> "B35 (1900 TDD)"
        earfcn in 36950..37549 -> "B36 (1900 TDD)"
        earfcn in 37550..37749 -> "B37 (1900 TDD)"
        earfcn in 37750..38249 -> "B38 (2600 TDD)"
        earfcn in 38250..38649 -> "B39 (1900 TDD)"
        earfcn in 38650..39649 -> "B40 (2300 TDD)"
        earfcn in 39650..41589 -> "B41 (2500 TDD)"
        earfcn in 65536..67335 -> "B66 (1700)"
        else -> "B? ($earfcn)"
    }

    suspend fun getCurrentBands(simSlot: Int = 0) = withContext(Dispatchers.IO) {
        val safeSlot = simSlot.coerceIn(0, 1)
        val block = extractPhoneBlock(fetchRegistryDump(), safeSlot)
        val svcState = block.lineSequence().firstOrNull { it.contains("mServiceState=") }.orEmpty()
        val serviceRat = Regex("""getRilDataRadioTechnology=[^,}]*""").find(svcState)?.value?.substringAfter('=', "").orEmpty().ifBlank { "Not reported" }
        val displayRat = Regex("""mTelephonyDisplayInfo=TelephonyDisplayInfo[^}]*""").find(block)?.value?.substringAfter("network=", "").orEmpty().ifBlank { "Not reported" }
        val servingNr = Regex("""mNrArfcn = \d+ mBands = \[[^\]]*\]""").find(block)?.value.orEmpty().ifBlank { "None" }
        val servingLte = Regex("""mEarfcn=\d+ mBands=\[[^\]]*\]""").find(block)?.value.orEmpty().ifBlank { "None" }
        val netType = RootShell.getProp("gsm.network.type").split(",").getOrElse(safeSlot) { "" }.trim().ifBlank { "—" }
        val nrType = RootShell.getProp("ril.nrnetworktype").split(",").getOrElse(safeSlot) { "" }.trim().ifBlank { "—" }
        val lteType = RootShell.getProp("ril.ltenetworktype").split(",").getOrElse(safeSlot) { "" }.trim().ifBlank { "—" }
        val (primaryBw, totalBw) = parseBandwidthFromBlock(block)

        buildString {
            appendLine("━━ Live Serving Readout (SIM ${safeSlot + 1} / slot $safeSlot) ━━")
            appendLine("Network Type : $netType")
            appendLine("NR/LTE Type  : $nrType / $lteType")
            appendLine("Data RAT     : $serviceRat")
            appendLine("Display Info : $displayRat")
            appendLine("Serving NR   : $servingNr")
            appendLine("Serving LTE  : $servingLte")
            appendLine("Bandwidth    : ${if (primaryBw > 0) "${primaryBw} MHz (total ${totalBw} MHz)" else "Not reported"}")
            appendLine("")
            appendLine("━━ Note on Band Locking ━━")
            appendLine("SM-M326B (M326BXXSCCYD2) ignores persist.vendor.radio.* band props.")
            appendLine("Use 'Read *#2263# Locks' to read the real modem-enforced band table.")
        }.trim()
    }

    suspend fun getImei() = withContext(Dispatchers.IO) {
        var imei = RootShell.getProp("persist.vendor.radio.imei")
        if (imei.isBlank()) imei = RootShell.getProp("ro.ril.oem.imei")
        if (imei.isBlank()) {
            val out = RootShell.run("dumpsys iphonesubinfo 2>/dev/null").stdout
            imei = Regex("\\d{15}").find(out)?.value ?: "Permission denied"
        }
        imei
    }

    suspend fun restartRil() = withContext(Dispatchers.IO) {
        RootShell.setProp("ctl.restart", "ril-daemon")
    }

    suspend fun getCarrierConfig() = withContext(Dispatchers.IO) {
        RootShell.run("dumpsys carrier_config 2>/dev/null | head -80").stdout
    }

    /** Deep modem diagnostic dump per SIM slot */
    suspend fun getDeepModemDiagnostics(simSlot: Int = 0): Map<String, String> = withContext(Dispatchers.IO) {
        val safeSlot = simSlot.coerceIn(0, 1)
        val result = mutableMapOf<String, String>()
        val block = extractPhoneBlock(fetchRegistryDump(), safeSlot)
        val svcState = block.lineSequence().firstOrNull { it.contains("mServiceState=") }.orEmpty()
        val physRaw = block.lineSequence().firstOrNull { it.contains("mPhysicalChannelConfigs=") }.orEmpty()

        result["simSlot"]                   = "SIM ${safeSlot + 1} (slot $safeSlot)"
        result["isUsingCarrierAggregation"] = Regex("""isUsingCarrierAggregation=(true|false)""")
            .find(svcState)?.groupValues?.getOrNull(1) ?: "Not reported"
        result["isDcNrRestricted"]          = Regex("""isDcNrRestricted=(\w+)""").find(svcState)?.groupValues?.getOrNull(1) ?: "—"
        result["isNrAvailable"]             = Regex("""isNrAvailable=(\w+)""").find(svcState)?.groupValues?.getOrNull(1) ?: "—"
        result["isEnDcAvailable"]           = Regex("""isEnDcAvailable=(\w+)""").find(svcState)?.groupValues?.getOrNull(1) ?: "—"
        result["mNrFrequencyRange"]         = Regex("""mNrFrequencyRange=(\d+)""").find(svcState)?.groupValues?.getOrNull(1)?.let { if (it == "0") "Unknown (0)" else it } ?: "Not reported"
        result["mArfcnRsrpBoost"]           = Regex("""mArfcnRsrpBoost=(-?\d+)""").find(svcState)?.groupValues?.getOrNull(1) ?: "Not reported"
        result["activeDataRat"]             = Regex("""getRilDataRadioTechnology=\d+\(([^)]+)\)""").find(svcState)?.groupValues?.getOrNull(1) ?: "—"
        result["voiceRat"]                  = Regex("""getRilVoiceRadioTechnology=\d+\(([^)]+)\)""").find(svcState)?.groupValues?.getOrNull(1) ?: "—"
        result["dataRegistration"]          = Regex("""mDataRegState=\d+\(([^)]+)\)""").find(svcState)?.groupValues?.getOrNull(1) ?: "Not reported"
        result["voiceRegistration"]         = Regex("""mVoiceRegState=\d+\(([^)]+)\)""").find(svcState)?.groupValues?.getOrNull(1) ?: "Not reported"
        result["channelNumber"]             = Regex("""mChannelNumber=(\d+)""").find(svcState)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it in 1..3_279_165 }?.toString() ?: "Not reported"

        val ccs = parsePhysicalConfigs(physRaw)
        result["componentBandwidths"]       = if (ccs.isNotEmpty()) {
            val parts = ccs.map { "${it.rat} ${it.bandwidthMhz} MHz${if (it.isPrimary) " (PCC)" else " (SCC)"}" }
            "${parts.joinToString(" + ")} = ${ccs.sumOf { it.bandwidthMhz }} MHz (${ccs.size}CC)"
        } else {
            val (p, t) = parseBandwidthFromBlock(block)
            if (p > 0) "$p MHz (total $t MHz)" else "Not reported"
        }
        result["MobileDataRat"]             = Regex("""MobileDataRat=(\w+)""").find(svcState)?.groupValues?.getOrNull(1) ?: "—"
        result["physicalChannelConfigs"]    = physRaw.substringAfter("mPhysicalChannelConfigs=").trim().ifBlank { "Not available" }

        val interfaceLines = RootShell.run("cat /proc/net/dev 2>/dev/null").stdout.lines()
        val mobileInterfaceStats = interfaceLines.mapNotNull { line ->
            val fields = line.split(":", limit = 2)
            val iface = fields.getOrNull(0)?.trim().orEmpty()
            if (!iface.startsWith("rmnet") && !iface.startsWith("ccmni")) return@mapNotNull null
            val counters = fields.getOrNull(1)?.trim()?.split(Regex("\\s+")) ?: return@mapNotNull null
            val rxBytes = counters.getOrNull(0)?.toLongOrNull() ?: return@mapNotNull null
            val txBytes = counters.getOrNull(8)?.toLongOrNull() ?: return@mapNotNull null
            if (rxBytes == 0L && txBytes == 0L) return@mapNotNull null
            "$iface  RX ${rxBytes / 1024 / 1024} MB  TX ${txBytes / 1024 / 1024} MB"
        }.joinToString("\n")
        result["mobileInterfaceStats"]      = mobileInterfaceStats.ifBlank { "No active rmnet/ccmni counters reported" }

        result["smart5g"]                   = RootShell.run("settings get global smart_5g 2>/dev/null").stdout.trim().takeIf { it in setOf("0", "1") } ?: "Not reported"
        result["nr5gPowerSaving"]           = RootShell.getProp("persist.vendor.radio.nr_power_saving").takeIf { it in setOf("0", "1") } ?: "Not reported"
        result["preferredNetwork"]          = RootShell.run("settings get global preferred_network_mode 2>/dev/null").stdout.trim().takeIf { it.isNotBlank() && it != "null" } ?: "Not reported"
        result["userAllowedNetworkTypes"]   = RootShell.run("cmd phone get-allowed-network-types-for-users -s $safeSlot 2>/dev/null").stdout.trim()
            .takeUnless { it.isBlank() || it.contains("No valid subscription", ignoreCase = true) } ?: "Not reported"
        result["nrSaMode"]                  = RootShell.getProp("persist.vendor.radio.nr_sa_mode").takeIf { it in setOf("0", "1") } ?: "Not reported"
        result["nrNsaMode"]                 = RootShell.getProp("persist.vendor.radio.nr_nsa_mode").takeIf { it in setOf("0", "1") } ?: "Not reported"
        result["endcEnabled"]               = RootShell.getProp("persist.vendor.radio.endc_enabled").takeIf { it in setOf("0", "1") } ?: "Not reported"
        result["vonrEnabled"]               = RootShell.getProp("persist.vendor.radio.vonr_enabled").takeIf { it in setOf("0", "1") } ?: "Not reported"
        result["imeiSv"]                    = RootShell.getProp("ro.ril.oem.imei").ifBlank { "—" }

        result
    }

    /** Set Smart 5G mode (0 = always on, 1 = adaptive) */
    suspend fun setSmart5G(adaptive: Boolean): Boolean = withContext(Dispatchers.IO) {
        val expected = if (adaptive) "1" else "0"
        RootShell.run("settings put global smart_5g $expected").success &&
            RootShell.run("settings get global smart_5g").stdout.trim() == expected
    }

    /** Set NR power saving mode */
    suspend fun setNrPowerSaving(enable: Boolean): Boolean = withContext(Dispatchers.IO) {
        val expected = if (enable) "1" else "0"
        RootShell.setProp("persist.vendor.radio.nr_power_saving", expected) &&
            RootShell.getProp("persist.vendor.radio.nr_power_saving") == expected
    }
}
