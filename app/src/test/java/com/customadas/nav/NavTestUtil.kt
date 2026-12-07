package com.customadas.nav

import com.customadas.map.RoadGeometry
import kotlin.math.roundToLong

/** Utilitas test navigasi: rute dari titik ENU (meter) di sekitar Jakarta + encoder polyline6. */
object NavTestUtil {
    const val LAT0 = -6.2
    const val LON0 = 106.8

    fun lat(n: Double) = RoadGeometry.latOf(n, LAT0)
    fun lon(e: Double) = RoadGeometry.lonOf(e, LON0, LAT0)

    /** [en] = e0,n0, e1,n1, ... ; steps = (indeks titik, maneuver). */
    fun route(en: DoubleArray, steps: List<Pair<Int, Maneuver>>, durationS: Double = 100.0): Route {
        val n = en.size / 2
        val la = DoubleArray(n) { lat(en[2 * it + 1]) }
        val lo = DoubleArray(n) { lon(en[2 * it]) }
        val locs = DoubleArray(steps.size * 2)
        steps.forEachIndexed { k, (i, _) -> locs[2 * k] = la[i]; locs[2 * k + 1] = lo[i] }
        return Route.build(la, lo, durationS, "Tujuan", locs, steps.map { it.second }, IntArray(steps.size),
            steps.map { "Jl. ${it.first}" }, steps.map { it.second.name })
    }

    fun encode6(coords: DoubleArray): String {
        val sb = StringBuilder()
        var pLat = 0L; var pLon = 0L
        for (i in 0 until coords.size / 2) {
            val la = (coords[2 * i] * 1e6).roundToLong(); val lo = (coords[2 * i + 1] * 1e6).roundToLong()
            enc(la - pLat, sb); enc(lo - pLon, sb)
            pLat = la; pLon = lo
        }
        return sb.toString()
    }

    private fun enc(v: Long, sb: StringBuilder) {
        var x = if (v < 0) (v shl 1).inv() else (v shl 1)
        while (x >= 0x20) { sb.append(((0x20 or (x and 0x1f).toInt()) + 63).toChar()); x = x shr 5 }
        sb.append((x + 63).toInt().toChar())
    }
}
