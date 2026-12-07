package com.customadas.nav

import com.customadas.map.RoadGeometry
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.sqrt

/**
 * Pencocokan posisi GPS ke rute (v1.0, murni & diuji unit).
 *
 * - Proyeksi ke segmen terdekat dalam jendela [WINDOW_BACK] segmen ke belakang .. [WINDOW_AHEAD] ke depan dari
 *   segmen terakhir → rute yang melewati jalan sama dua arah tidak "melompat" ke bagian lain.
 *   Bila jendela tidak cocok (> [OFF_ROUTE_M]), cari ke seluruh rute (mis. setelah GPS hilang lama).
 * - Bila arah GPS diketahui, segmen yang berlawanan arah (> 100°) diberi penalti [WRONG_DIR_PENALTY_M], dan
 *   selisih jarak-sepanjang-rute dari posisi sebelumnya diberi penalti kecil → jalan bolak-balik tetap benar.
 * - Keluar rute: menyimpang > [OFF_ROUTE_M] terus-menerus ≥ [OFF_ROUTE_MS] pada ≥ [OFF_ROUTE_MIN_KMH].
 * - Tiba: jarak ke tujuan < [ARRIVE_M].
 */
class RouteTracker(val route: Route) {

    /** Hasil update terakhir (objek dipakai ulang — baca di thread yang sama dengan [update]). */
    class Progress {
        var segIndex = 0
        var alongM = 0.0
        var lateralM = 0.0
        /** Vektor ego − titik proyeksi di rute (m, timur/utara). Renderer menggeser garis rute sebesar ini agar
         *  garis lewat di bawah mobil (GPS ±5 m, dan geometri OSM = sumbu jalan, bukan lajur). */
        var offE = 0.0
        var offN = 0.0
        /** Indeks langkah berikutnya di route.steps, -1 = tidak ada. */
        var nextStep = -1
        var distToStepM = Double.NaN
        var remainingM = 0.0
        var offRoute = false
        var arrived = false
    }

    val progress = Progress()
    private var lastOffE = 0.0
    private var lastOffN = 0.0
    private var seg = 0
    private var offSinceMs = -1L
    private var initialized = false

    fun update(lat: Double, lon: Double, speedKmh: Float, nowMs: Long, bearingDeg: Float = Float.NaN): Progress {
        val r = route
        val p = progress
        if (r.size < 2) { p.arrived = true; return p }
        val lo = if (initialized) (seg - WINDOW_BACK).coerceAtLeast(0) else 0
        val hi = if (initialized) (seg + WINDOW_AHEAD).coerceAtMost(r.size - 2) else r.size - 2
        var best = nearest(lat, lon, lo, hi, bearingDeg, if (initialized) p.alongM else Double.NaN)
        if (best.second > OFF_ROUTE_M && initialized) {
            val keepE = lastOffE; val keepN = lastOffN
            val global = nearest(lat, lon, 0, r.size - 2, bearingDeg, Double.NaN)
            // ambil global hanya bila jauh lebih cocok (mis. GPS sempat hilang)
            if (global.second < OFF_ROUTE_M * 0.5) best = global else { lastOffE = keepE; lastOffN = keepN }
        }
        initialized = true
        seg = best.first
        val t = best.third
        p.segIndex = seg
        p.lateralM = best.second
        p.offE = lastOffE; p.offN = lastOffN
        p.alongM = r.cumM[seg] + t * (r.cumM[seg + 1] - r.cumM[seg])
        p.remainingM = (r.lengthM - p.alongM).coerceAtLeast(0.0)

        p.nextStep = -1
        p.distToStepM = Double.NaN
        for (k in r.steps.indices) {
            val s = r.steps[k]
            if (s.maneuver == Maneuver.DEPART) continue
            if (s.alongM > p.alongM + 1.0) { p.nextStep = k; p.distToStepM = s.alongM - p.alongM; break }
        }

        if (p.lateralM > OFF_ROUTE_M && speedKmh >= OFF_ROUTE_MIN_KMH) {
            if (offSinceMs < 0) offSinceMs = nowMs
        } else if (p.lateralM <= OFF_ROUTE_M) offSinceMs = -1
        p.offRoute = offSinceMs >= 0 && nowMs - offSinceMs >= OFF_ROUTE_MS

        val de = RoadGeometry.eastM(lon, r.destLon, r.destLat); val dn = RoadGeometry.northM(lat, r.destLat)
        p.arrived = sqrt(de * de + dn * dn) < ARRIVE_M || (p.remainingM < ARRIVE_M && p.lateralM < OFF_ROUTE_M)
        return p
    }

    /** Detik tersisa (durasi OSRM diskalakan dengan sisa jarak). */
    fun remainingS(): Double = if (route.lengthM <= 0) 0.0 else route.durationS * progress.remainingM / route.lengthM

    /** (segmen, jarak lateral m, t 0..1 di segmen) terdekat dalam rentang lo..hi. */
    private fun nearest(lat: Double, lon: Double, lo: Int, hi: Int, bearingDeg: Float, prevAlong: Double): Triple<Int, Double, Double> {
        val r = route
        var bestI = lo; var bestD = Double.MAX_VALUE; var bestT = 0.0; var bestScore = Double.MAX_VALUE
        var offE = 0.0; var offN = 0.0
        for (i in lo..hi) {
            // ENU lokal berpusat di titik awal segmen
            val ax = 0.0; val ay = 0.0
            val bx = RoadGeometry.eastM(r.lon[i + 1], r.lon[i], r.lat[i]); val by = RoadGeometry.northM(r.lat[i + 1], r.lat[i])
            val px = RoadGeometry.eastM(lon, r.lon[i], r.lat[i]); val py = RoadGeometry.northM(lat, r.lat[i])
            val vx = bx - ax; val vy = by - ay
            val l2 = vx * vx + vy * vy
            val t = if (l2 < 1e-9) 0.0 else ((px * vx + py * vy) / l2).coerceIn(0.0, 1.0)
            val dx = px - t * vx; val dy = py - t * vy
            val d = sqrt(dx * dx + dy * dy)
            var score = d
            if (!prevAlong.isNaN()) score += ALONG_PENALTY * abs(r.cumM[i] + t * (r.cumM[i + 1] - r.cumM[i]) - prevAlong)
            if (!bearingDeg.isNaN() && l2 > 1.0) {
                var diff = Math.toDegrees(atan2(vx, vy)) - bearingDeg
                diff = ((diff % 360) + 540) % 360 - 180
                if (abs(diff) > 100) score += WRONG_DIR_PENALTY_M
            }
            if (score < bestScore - 1e-6) { bestScore = score; bestD = d; bestI = i; bestT = t; offE = dx; offN = dy }
        }
        lastOffE = offE; lastOffN = offN
        return Triple(bestI, bestD, bestT)
    }

    companion object {
        const val WINDOW_BACK = 3
        const val WINDOW_AHEAD = 80
        const val OFF_ROUTE_M = 40.0
        const val OFF_ROUTE_MS = 5000L
        const val OFF_ROUTE_MIN_KMH = 10f
        const val ARRIVE_M = 30.0
        const val WRONG_DIR_PENALTY_M = 25.0
        const val ALONG_PENALTY = 0.02
    }
}
