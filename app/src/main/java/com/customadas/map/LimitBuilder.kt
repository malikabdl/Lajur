package com.customadas.map

import com.customadas.assist.LimitSegments

/** v1.2: ruas OSM → [LimitSegments] (meter lokal) untuk pencocokan batas kecepatan. Thread latar MapRoads. */
object LimitBuilder {
    fun build(ways: List<RoadWay>, originLat: Double, originLon: Double, radiusM: Double): LimitSegments {
        var n = 0
        for (w in ways) n += (w.nodeCount - 1).coerceAtLeast(0)
        val ax = FloatArray(n); val ay = FloatArray(n); val bx = FloatArray(n); val by = FloatArray(n)
        val f = IntArray(n); val b = IntArray(n)
        val r2 = radiusM * radiusM
        var c = 0
        for (w in ways) {
            var pe = 0.0; var pn = 0.0
            for (i in 0 until w.nodeCount) {
                val e = RoadGeometry.eastM(w.coords[2 * i + 1], originLon, originLat)
                val nn = RoadGeometry.northM(w.coords[2 * i], originLat)
                if (i > 0 && (pe * pe + pn * pn <= r2 || e * e + nn * nn <= r2)) {
                    ax[c] = pe.toFloat(); ay[c] = pn.toFloat(); bx[c] = e.toFloat(); by[c] = nn.toFloat()
                    f[c] = w.maxFwd; b[c] = w.maxBwd; c++
                }
                pe = e; pn = nn
            }
        }
        return LimitSegments(originLat, originLon, ax, ay, bx, by, f, b, c)
    }
}
