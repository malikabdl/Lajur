package com.customadas.nav

import com.customadas.map.RoadGeometry
import kotlin.math.sqrt

/** Satu langkah belokan OSRM, dipetakan ke titik geometri rute. */
data class RouteStep(
    /** Indeks titik geometri tempat manuver terjadi. */
    val pointIndex: Int,
    val maneuver: Maneuver,
    /** Keluar ke-n di bundaran (0 = tidak relevan). */
    val exit: Int,
    val name: String,
    /** Kalimat Indonesia. */
    val instruction: String,
    /** Jarak dari awal rute ke manuver (m). */
    val alongM: Double
)

/**
 * Rute dari OSRM: polyline (lat/lon) + jarak kumulatif + langkah. Imutabel.
 * Jarak kumulatif dihitung dengan proyeksi ENU lokal antar titik berurutan (galat < 0,1% untuk segmen pendek).
 */
class Route(
    val lat: DoubleArray,
    val lon: DoubleArray,
    val steps: List<RouteStep>,
    val durationS: Double,
    val destLat: Double,
    val destLon: Double,
    val destName: String
) {
    val size get() = lat.size
    val cumM: DoubleArray = DoubleArray(lat.size).also { c ->
        for (i in 1 until lat.size) c[i] = c[i - 1] + segLen(i - 1)
    }
    val lengthM get() = if (cumM.isEmpty()) 0.0 else cumM[cumM.size - 1]

    fun segLen(i: Int): Double {
        val e = RoadGeometry.eastM(lon[i + 1], lon[i], lat[i])
        val n = RoadGeometry.northM(lat[i + 1], lat[i])
        return sqrt(e * e + n * n)
    }

    companion object {
        /**
         * Bangun rute dengan langkah yang dipetakan ke titik geometri terdekat (pencarian maju agar rute bolak-balik
         * tidak salah titik). [stepLocs] = lat,lon per langkah.
         */
        fun build(
            lat: DoubleArray, lon: DoubleArray, durationS: Double, destName: String,
            stepLocs: DoubleArray, stepManeuver: List<Maneuver>, stepExit: IntArray, stepName: List<String>,
            stepInstr: List<String>
        ): Route {
            val tmp = Route(lat, lon, emptyList(), durationS, lat.last(), lon.last(), destName)
            val steps = ArrayList<RouteStep>(stepManeuver.size)
            var from = 0
            for (k in stepManeuver.indices) {
                val sLat = stepLocs[2 * k]; val sLon = stepLocs[2 * k + 1]
                var best = from; var bestD = Double.MAX_VALUE
                // jendela maju: manuver berikutnya tidak pernah sebelum manuver sebelumnya
                for (i in from until lat.size) {
                    val e = RoadGeometry.eastM(lon[i], sLon, sLat); val n = RoadGeometry.northM(lat[i], sLat)
                    val d = e * e + n * n
                    if (d < bestD) { bestD = d; best = i }
                    if (bestD < 0.25 && d > 2500.0) break   // sudah ketemu tepat & menjauh
                }
                from = best
                steps.add(RouteStep(best, stepManeuver[k], stepExit[k], stepName[k], stepInstr[k], tmp.cumM[best]))
            }
            return Route(lat, lon, steps, durationS, lat.last(), lon.last(), destName)
        }
    }
}
