package com.customadas.assist

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Batas kecepatan dari tag OSM (v1.2, murni & diuji). Hanya ruas yang ber-tag `maxspeed` yang memberi batas;
 * ruas tanpa tag tetap ikut dicocokkan (agar batas jalan sebelah tidak "bocor") tetapi hasilnya 0 = tidak diketahui.
 */
object SpeedLimit {
    /** "60", "60 km/h", "40 mph" → km/h; "none"/"walk"/"ID:urban"/rusak → null. */
    fun parseMaxspeed(v: String?): Int? {
        if (v.isNullOrBlank()) return null
        val s = v.trim().lowercase()
        val m = Regex("""^(\d{1,3})(?:\s*(km/h|kmh|kph|mph))?$""").matchEntire(s) ?: return null
        val n = m.groupValues[1].toInt()
        val kmh = if (m.groupValues[2] == "mph") (n * 1.609344).roundToInt() else n
        return kmh.takeIf { it in 5..150 }
    }

    /** Arah 0..360 (0 = utara, searah jarum jam) dari vektor (timur, utara). */
    fun bearingOf(dE: Float, dN: Float): Float {
        val b = Math.toDegrees(atan2(dE.toDouble(), dN.toDouble())).toFloat()
        return if (b < 0f) b + 360f else b
    }

    fun angleDiff(a: Float, b: Float): Float {
        val d = abs(a - b) % 360f
        return if (d > 180f) 360f - d else d
    }
}

/**
 * Segmen jalan dalam meter lokal relatif ([originLat], [originLon]) untuk pencocokan batas kecepatan.
 * fwd/bwd = batas saat melaju dari titik a→b / b→a: > 0 km/h, 0 = tidak diketahui, −1 = arah terlarang (oneway).
 */
class LimitSegments(
    val originLat: Double,
    val originLon: Double,
    val ax: FloatArray, val ay: FloatArray, val bx: FloatArray, val by: FloatArray,
    val fwd: IntArray, val bwd: IntArray,
    val count: Int
)

/** Ruas terdekat ≤ [MAX_DIST_M] dengan selisih arah < [MAX_ANGLE_DEG]. Brute force (± 20 rb segmen < 1 ms). */
object SpeedLimitMatcher {
    const val MAX_DIST_M = 20f
    const val MAX_ANGLE_DEG = 35f
    /** Tidak ada ruas cocok. */
    const val NO_MATCH = -1

    /** @return batas km/h (> 0), 0 = ruas cocok tanpa tag, [NO_MATCH] = tidak ada ruas. */
    fun match(seg: LimitSegments, x: Float, y: Float, headingDeg: Float): Int {
        var best = Float.MAX_VALUE
        var result = NO_MATCH
        for (i in 0 until seg.count) {
            val dx = seg.bx[i] - seg.ax[i]; val dy = seg.by[i] - seg.ay[i]
            val l2 = dx * dx + dy * dy
            if (l2 < 1e-4f) continue
            var t = ((x - seg.ax[i]) * dx + (y - seg.ay[i]) * dy) / l2
            t = t.coerceIn(0f, 1f)
            val px = seg.ax[i] + t * dx - x; val py = seg.ay[i] + t * dy - y
            val d = sqrt(px * px + py * py)
            if (d > MAX_DIST_M) continue
            val b = SpeedLimit.bearingOf(dx, dy)
            val dF = SpeedLimit.angleDiff(headingDeg, b)
            val dB = SpeedLimit.angleDiff(headingDeg, b + 180f)
            val (diff, lim) = if (dF <= dB) dF to seg.fwd[i] else dB to seg.bwd[i]
            if (diff >= MAX_ANGLE_DEG || lim < 0) continue
            val score = d + diff * 0.2f            // 5° ≈ 1 m
            if (score < best) { best = score; result = lim }
        }
        return result
    }
}

/** Hysteresis tampilan: batas baru dipakai setelah stabil [ADOPT_MS]; hilang setelah [CLEAR_MS] tanpa batas. */
class SpeedLimitTracker {
    var current = 0
        private set
    private var candidate = 0
    private var candidateSince = 0L
    private var noneSince = Long.MIN_VALUE

    fun reset() { current = 0; candidate = 0; noneSince = Long.MIN_VALUE }

    /** @param matched hasil [SpeedLimitMatcher.match]. @return batas yang ditampilkan (0 = tidak ada). */
    fun update(matched: Int, nowMs: Long): Int {
        if (matched <= 0) {
            if (noneSince == Long.MIN_VALUE) noneSince = nowMs
            candidate = 0
            if (nowMs - noneSince >= CLEAR_MS) current = 0
            return current
        }
        noneSince = Long.MIN_VALUE
        if (matched == current) { candidate = 0; return current }
        if (matched != candidate) { candidate = matched; candidateSince = nowMs }
        if (current == 0 || nowMs - candidateSince >= ADOPT_MS) { current = matched; candidate = 0 }
        return current
    }

    companion object {
        const val ADOPT_MS = 2000L
        const val CLEAR_MS = 5000L
    }
}

/** Overspeed: kecepatan > batas + toleransi terus ≥ [HOLD_MS] → peringatan; ulang paling cepat tiap [REPEAT_MS]. */
class OverspeedPolicy {
    var over = false
        private set
    private var overSince = Long.MIN_VALUE
    private var lastAlertMs = Long.MIN_VALUE / 2

    /** @return true = bunyikan peringatan sekarang. */
    fun update(speedKmh: Float, limitKmh: Int, toleranceKmh: Int, nowMs: Long): Boolean {
        over = limitKmh > 0 && speedKmh > limitKmh + toleranceKmh
        if (!over) { overSince = Long.MIN_VALUE; return false }
        if (overSince == Long.MIN_VALUE) overSince = nowMs
        if (nowMs - overSince >= HOLD_MS && nowMs - lastAlertMs >= REPEAT_MS) { lastAlertMs = nowMs; return true }
        return false
    }

    companion object {
        const val HOLD_MS = 3000L
        const val REPEAT_MS = 60_000L
    }
}
