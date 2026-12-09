package com.customadas.assist

import kotlin.math.atan2

/** Gerbang tol OSM (`barrier=toll_booth`, node). [name] kosong bila tanpa tag name. */
class TollGate(val lat: Double, val lon: Double, val name: String)

/**
 * Gerbang tol di sekitar ego dalam meter lokal (x = timur, y = utara) terhadap origin (v1.10); dibangun di thread
 * MapRoads. [roadDeg] = arah ruas jalan terdekat (derajat dari utara, 0..180; NaN bila tidak ada jalan ≤ 40 m) —
 * kanopi digambar tegak lurus terhadapnya.
 */
class TollPoints(
    val originLat: Double,
    val originLon: Double,
    val x: FloatArray,
    val y: FloatArray,
    val roadDeg: FloatArray,
    val lat: DoubleArray,
    val lon: DoubleArray,
    val name: Array<String>,
    val count: Int
) {
    companion object {
        const val ROAD_SNAP_M = 40.0

        /**
         * Arah ruas terdekat (0..180°) dari titik (px, py) di antara polyline [lines] (tiap array = x,y,x,y… meter
         * lokal), atau NaN bila semuanya > [ROAD_SNAP_M].
         */
        fun roadBearing(px: Double, py: Double, lines: List<DoubleArray>): Float {
            var best = ROAD_SNAP_M * ROAD_SNAP_M
            var deg = Float.NaN
            for (c in lines) {
                var k = 0
                while (k + 3 < c.size) {
                    val ax = c[k]; val ay = c[k + 1]; val bx = c[k + 2]; val by = c[k + 3]
                    k += 2
                    val dx = bx - ax; val dy = by - ay
                    val l2 = dx * dx + dy * dy
                    if (l2 < 1e-6) continue
                    val t = (((px - ax) * dx + (py - ay) * dy) / l2).coerceIn(0.0, 1.0)
                    val ex = ax + t * dx - px; val ey = ay + t * dy - py
                    val d2 = ex * ex + ey * ey
                    if (d2 < best) {
                        best = d2
                        var b = Math.toDegrees(atan2(dx, dy))
                        while (b < 0) b += 180.0
                        while (b >= 180.0) b -= 180.0
                        deg = b.toFloat()
                    }
                }
            }
            return deg
        }
    }
}

/**
 * Kapan mengumumkan gerbang tol (v1.10): gerbang di depan pada ≤ [ALERT_M] sambil melaju ≥ [MIN_KMH] → sekali per
 * gerbang. Beberapa node `toll_booth` berdekatan (satu per loket) dianggap satu gerbang: node dalam [MERGE_M] dari
 * gerbang yang sudah diumumkan (< [FORGET_MS]) tidak diumumkan lagi.
 */
class TollGateAlerter {
    private val firedLat = DoubleArray(SLOTS)
    private val firedLon = DoubleArray(SLOTS)
    private val firedAt = LongArray(SLOTS) { Long.MIN_VALUE }
    private var next = 0

    fun reset() { firedAt.fill(Long.MIN_VALUE); next = 0 }

    /** @return true bila gerbang ini harus diumumkan sekarang. */
    fun update(lat: Double, lon: Double, distM: Float, egoKmh: Float, nowMs: Long): Boolean {
        if (distM.isNaN() || distM > ALERT_M || egoKmh < MIN_KMH) return false
        val cosLat = Math.cos(Math.toRadians(lat))
        for (i in 0 until SLOTS) {
            if (firedAt[i] == Long.MIN_VALUE || nowMs - firedAt[i] >= FORGET_MS) continue
            val dN = (lat - firedLat[i]) * 111_320.0
            val dE = (lon - firedLon[i]) * 111_320.0 * cosLat
            if (dN * dN + dE * dE <= MERGE_M * MERGE_M) return false
        }
        firedLat[next] = lat; firedLon[next] = lon; firedAt[next] = nowMs
        next = (next + 1) % SLOTS
        return true
    }

    companion object {
        const val ALERT_M = 500f
        const val MIN_KMH = 20f
        const val MERGE_M = 150.0
        const val FORGET_MS = 10 * 60_000L
        private const val SLOTS = 16
    }
}
