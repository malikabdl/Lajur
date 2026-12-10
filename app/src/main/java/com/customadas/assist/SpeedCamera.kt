package com.customadas.assist

import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** Kamera kecepatan OSM (`highway=speed_camera`, node). [maxKmh] 0 = tanpa tag maxspeed. */
class SpeedCam(val lat: Double, val lon: Double, val maxKmh: Int)

/** Kamera di sekitar ego dalam meter lokal (x = timur, y = utara) terhadap origin; dibangun di thread MapRoads. */
class CameraPoints(
    val originLat: Double,
    val originLon: Double,
    val x: FloatArray,
    val y: FloatArray,
    val maxKmh: IntArray,
    /** Posisi asli (untuk mengenali kamera yang sama setelah origin berganti). */
    val lat: DoubleArray,
    val lon: DoubleArray,
    val count: Int
)

/**
 * Pencocokan & peringatan kamera kecepatan (v1.9, murni & diuji JVM).
 *
 * Kamera dianggap "di depan" bila jaraknya ≤ [AHEAD_M], arah ke kamera berbeda < [MAX_ANGLE_DEG] dari arah mobil,
 * dan jarak menyamping dari garis arah mobil ≤ [MAX_LATERAL_M] (kamera di jalan lain yang sejajar diabaikan).
 */
object SpeedCameraMatcher {
    const val AHEAD_M = 600f
    const val MAX_ANGLE_DEG = 25f
    const val MAX_LATERAL_M = 30f

    /** @return indeks kamera terdekat di depan, atau −1. Jaraknya ditulis ke [outDist] [0]. */
    fun ahead(cams: CameraPoints, x: Float, y: Float, headingDeg: Float, outDist: FloatArray): Int =
        ahead(cams.x, cams.y, cams.count, x, y, headingDeg, outDist)

    /** Sama, untuk titik apa pun (v1.10: gerbang tol). */
    fun ahead(px: FloatArray, py: FloatArray, count: Int, x: Float, y: Float, headingDeg: Float, outDist: FloatArray,
              maxM: Float = AHEAD_M, lateralM: Float = MAX_LATERAL_M): Int {
        val h = Math.toRadians(headingDeg.toDouble())
        val fx = sin(h).toFloat(); val fy = cos(h).toFloat()     // arah maju (timur, utara)
        var best = -1
        var bestD = Float.MAX_VALUE
        for (i in 0 until count) {
            val dx = px[i] - x; val dy = py[i] - y
            val d = sqrt(dx * dx + dy * dy)
            if (d > maxM || d < 1f) continue
            val along = dx * fx + dy * fy
            if (along <= 0f) continue
            val lateral = abs(dx * fy - dy * fx)
            if (lateral > lateralM) continue
            // titik jauh di samping (rest area) diperiksa lewat batas samping saja
            if (lateralM <= MAX_LATERAL_M && SpeedLimit.angleDiff(SpeedLimit.bearingOf(dx, dy), headingDeg) > MAX_ANGLE_DEG && d > 60f) continue
            if (d < bestD) { bestD = d; best = i }
        }
        outDist[0] = if (best >= 0) bestD else Float.NaN
        return best
    }
}

/**
 * Kapan mengumumkan: kamera di depan pada ≤ [ALERT_M] sambil melaju ≥ [MIN_KMH] → sekali per kamera
 * (dikenali dari posisinya dibulatkan 1 m). Kamera yang sudah diumumkan dilupakan setelah [FORGET_MS].
 */
class SpeedCameraAlerter {
    private val fired = HashMap<Long, Long>()

    fun reset() = fired.clear()

    /** @return true bila kamera ini harus diumumkan sekarang. */
    fun update(camLat: Double, camLon: Double, distM: Float, egoKmh: Float, nowMs: Long): Boolean {
        if (fired.size > 64) fired.entries.removeAll { nowMs - it.value > FORGET_MS }
        if (distM.isNaN() || distM > ALERT_M || egoKmh < MIN_KMH) return false
        val key = (Math.round(camLat * 1e5) shl 32) xor (Math.round(camLon * 1e5) and 0xFFFFFFFFL)
        val last = fired[key]
        if (last != null && nowMs - last < FORGET_MS) return false
        fired[key] = nowMs
        return true
    }

    companion object {
        const val ALERT_M = 400f
        const val MIN_KMH = 20f
        const val FORGET_MS = 10 * 60_000L
    }
}
