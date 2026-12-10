package com.customadas.map

import com.customadas.assist.TollPoints

/** v1.11: jenis titik jalan dari OSM (kueri Overpass sel yang sama dengan jalan). */
object FeatureKind {
    const val SIGNAL = 0      // highway=traffic_signals
    const val CROSSING = 1    // highway=crossing (bermarka)
    const val RAIL = 2        // railway=level_crossing
    const val BUMP = 3        // traffic_calming=bump|hump|table|cushion
    const val EXIT = 4        // highway=motorway_junction
    const val REST = 5        // highway=rest_area|services (titik tengah area)
    const val SCHOOL = 6      // v1.17: amenity=school (titik tengah area)
    const val HAZARD = 7      // v1.17: node hazard=* (curve, flood, landslide, ...)
    const val COUNT = 8
}

/** Satu titik OSM. [text] = nomor/nama exit atau nama rest area; kosong bila tidak ada. */
class RoadFeature(val kind: Int, val lat: Double, val lon: Double, val text: String = "")

/**
 * Titik satu jenis di sekitar ego dalam meter lokal (x = timur, y = utara) terhadap origin; dibangun di thread MapRoads.
 * [roadDeg] = arah ruas terdekat 0..180° (NaN bila > 40 m dari jalan), [major] = ruas terdekat motorway/trunk.
 */
class KindPoints(
    val x: FloatArray,
    val y: FloatArray,
    val roadDeg: FloatArray,
    val major: BooleanArray,
    val lat: DoubleArray,
    val lon: DoubleArray,
    val text: Array<String>,
    val count: Int,
    /** Lebar pita ruas terdekat (m; 7 bila tidak ada) — tiang lampu di tepi kiri = setengah lebar + 0,8 m. */
    val roadW: FloatArray = FloatArray(count) { DEFAULT_ROAD_W }
) {
    companion object {
        const val DEFAULT_ROAD_W = 7f
        val EMPTY = KindPoints(FloatArray(0), FloatArray(0), FloatArray(0), BooleanArray(0), DoubleArray(0), DoubleArray(0),
            emptyArray(), 0)
    }
}

/** Semua titik di sekitar ego, per jenis ([FeatureKind]). */
class FeaturePoints(val originLat: Double, val originLon: Double, val byKind: Array<KindPoints>) {
    operator fun get(kind: Int): KindPoints = byKind[kind]

    companion object {
        /** Ruas motorway/trunk (+ link) = jalan tol/arteri utama. */
        fun isMajor(type: String): Boolean = type.startsWith("motorway") || type.startsWith("trunk")

        /**
         * Kelompokkan [list] per jenis; buang duplikat posisi; arah & kelas ruas terdekat dari [ways].
         * Murni (diuji JVM).
         */
        fun build(list: List<RoadFeature>, ways: List<RoadWay>, lat: Double, lon: Double): FeaturePoints {
            val uniq = list.distinctBy { (Math.round(it.lat * 1e6) * 31 + Math.round(it.lon * 1e6)) * 8 + it.kind }
            val lines = if (uniq.isEmpty()) emptyList() else ways.map { w ->
                val c = w.coords
                DoubleArray(c.size) { k -> if (k % 2 == 0) RoadGeometry.eastM(c[k + 1], lon, lat) else RoadGeometry.northM(c[k - 1], lat) }
            }
            val out = Array(FeatureKind.COUNT) { kind ->
                val sel = uniq.filter { it.kind == kind }
                if (sel.isEmpty()) KindPoints.EMPTY else {
                    val n = sel.size
                    val x = FloatArray(n); val y = FloatArray(n); val deg = FloatArray(n); val maj = BooleanArray(n)
                    val rw = FloatArray(n)
                    val la = DoubleArray(n); val lo = DoubleArray(n)
                    for (i in 0 until n) {
                        val f = sel[i]
                        val fx = RoadGeometry.eastM(f.lon, lon, lat); val fy = RoadGeometry.northM(f.lat, lat)
                        x[i] = fx.toFloat(); y[i] = fy.toFloat(); la[i] = f.lat; lo[i] = f.lon
                        deg[i] = TollPoints.roadBearing(fx, fy, lines)
                        val wi = nearestWay(fx, fy, lines)
                        maj[i] = wi >= 0 && isMajor(ways[wi].type)
                        rw[i] = if (wi >= 0) RoadGeometry.widthOf(ways[wi]).takeIf { it > 0f }
                            ?: KindPoints.DEFAULT_ROAD_W else KindPoints.DEFAULT_ROAD_W
                    }
                    KindPoints(x, y, deg, maj, la, lo, Array(n) { sel[it].text }, n, rw)
                }
            }
            return FeaturePoints(lat, lon, out)
        }

        /** Indeks ruas terdekat ≤ [TollPoints.ROAD_SNAP_M], atau −1. */
        fun nearestWay(px: Double, py: Double, lines: List<DoubleArray>): Int {
            var best = TollPoints.ROAD_SNAP_M * TollPoints.ROAD_SNAP_M
            var idx = -1
            for ((li, c) in lines.withIndex()) {
                var k = 0
                while (k + 3 < c.size) {
                    val ax = c[k]; val ay = c[k + 1]; val dx = c[k + 2] - ax; val dy = c[k + 3] - ay
                    k += 2
                    val l2 = dx * dx + dy * dy
                    if (l2 < 1e-6) continue
                    val t = (((px - ax) * dx + (py - ay) * dy) / l2).coerceIn(0.0, 1.0)
                    val ex = ax + t * dx - px; val ey = ay + t * dy - py
                    val d2 = ex * ex + ey * ey
                    if (d2 < best) { best = d2; idx = li }
                }
            }
            return idx
        }
    }
}

/**
 * Ruas terowongan (`tunnel=yes`) dalam meter lokal (v1.11): untuk tahu ego sedang di dalam terowongan (palet 3D gelap +
 * lampu mobil). [lines] = x,y,x,y… per ruas, [halfW] = setengah lebar + 2 m toleransi GPS.
 */
class TunnelZones(val originLat: Double, val originLon: Double, val lines: List<FloatArray>, val halfW: FloatArray) {
    /** (x, y) dalam meter lokal origin ini berada di salah satu ruas terowongan. */
    fun contains(x: Float, y: Float): Boolean {
        for ((i, p) in lines.withIndex()) {
            val r = halfW[i]
            for (k in 0 until p.size / 2 - 1) {
                if (RoadGeometry.distanceToSegment(x, y, p[2 * k], p[2 * k + 1], p[2 * k + 2], p[2 * k + 3]) <= r) return true
            }
        }
        return false
    }

    companion object {
        const val GPS_SLACK_M = 2f

        fun build(ways: List<RoadWay>, lat: Double, lon: Double): TunnelZones {
            val t = ways.filter { it.tunnel && it.nodeCount >= 2 }
            if (t.isEmpty()) return TunnelZones(lat, lon, emptyList(), FloatArray(0))
            val lines = t.map { w ->
                FloatArray(w.coords.size) { k ->
                    (if (k % 2 == 0) RoadGeometry.eastM(w.coords[k + 1], lon, lat) else RoadGeometry.northM(w.coords[k - 1], lat)).toFloat()
                }
            }
            val hw = FloatArray(t.size) { RoadGeometry.widthOf(t[it].type, t[it].lanes) / 2f + GPS_SLACK_M }
            return TunnelZones(lat, lon, lines, hw)
        }
    }
}
