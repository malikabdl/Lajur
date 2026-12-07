package com.customadas.map

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Satu ruas jalan OSM: tipe `highway` + titik [lat0, lon0, lat1, lon1, ...].
 * v1.2: batas kecepatan arah maju/mundur (urutan titik): > 0 km/h, 0 = tidak ada tag, −1 = arah terlarang (oneway).
 */
class RoadWay(val type: String, val coords: DoubleArray, val maxFwd: Int = 0, val maxBwd: Int = 0) {
    val nodeCount: Int get() = coords.size / 2
}

/**
 * Mesh jalan peta untuk renderer 3D (v0.9). Verteks = (x timur, y utara, z, shade) meter relatif [originLat]/[originLon].
 * [edgeVerts] verteks pertama = lapisan marka tepi (lebih lebar, di bawah); sisanya = permukaan jalan + tutup simpang.
 */
class RoadMesh(
    val originLat: Double,
    val originLon: Double,
    val verts: FloatArray,
    val vertCount: Int,
    val edgeVerts: Int,
    val version: Int,
    /** Jarak (m) origin (posisi ego saat dibangun) ke sumbu ruas terdekat; +inf bila tak ada ruas. */
    val nearestM: Float = Float.POSITIVE_INFINITY
)

/**
 * Geometri jalan dari OSM (fungsi murni, diuji unit; BUKAN di hot path — dibangun di thread latar saat sel peta berganti).
 * Proyeksi equirectangular lokal: galat < 0,1% dalam radius beberapa km (cukup untuk tampilan).
 */
object RoadGeometry {

    const val FLOATS_PER_VERT = 4
    private const val EARTH_R = 6378137.0
    private const val RAD = PI / 180.0
    private const val EDGE_EXTRA_M = 0.5f
    private const val CAP_SIDES = 8
    private const val Z_EDGE = 0.0f
    private const val Z_SURFACE = 0.004f

    /** Lebar jalan (meter) per tipe `highway`; 0 = tidak digambar. */
    fun widthOf(type: String): Float = when (type) {
        "motorway" -> 10f
        "trunk", "primary" -> 8f
        "secondary" -> 7f
        "tertiary" -> 6f
        "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link" -> 5f
        "residential", "unclassified", "living_street" -> 5f
        "service" -> 3.5f
        else -> 0f
    }

    fun eastM(lon: Double, lon0: Double, lat0: Double): Double = (lon - lon0) * RAD * EARTH_R * cos(lat0 * RAD)
    fun northM(lat: Double, lat0: Double): Double = (lat - lat0) * RAD * EARTH_R
    fun lonOf(east: Double, lon0: Double, lat0: Double): Double = lon0 + east / (EARTH_R * cos(lat0 * RAD)) / RAD
    fun latOf(north: Double, lat0: Double): Double = lat0 + north / EARTH_R / RAD

    /**
     * Bangun mesh untuk ruas yang punya titik dalam [radiusM] dari origin. Simpang = titik yang dipakai ≥ 2 ruas
     * (atau ujung ruas) → tutup segi delapan supaya sambungan tanpa celah; tikungan → tutup juga.
     * Berhenti rapi bila melebihi [maxVerts].
     */
    fun build(ways: List<RoadWay>, originLat: Double, originLon: Double, radiusM: Double, maxVerts: Int, version: Int): RoadMesh {
        val out = FloatArray(maxVerts * FLOATS_PER_VERT)
        val w = Writer(out, maxVerts)

        // proyeksi + filter
        val xs = ArrayList<FloatArray>(ways.size)
        val ws = ArrayList<Float>(ways.size)
        val r2 = radiusM * radiusM
        for (way in ways) {
            val width = widthOf(way.type)
            if (width <= 0f || way.nodeCount < 2) continue
            val p = FloatArray(way.nodeCount * 2)
            var near = false
            for (i in 0 until way.nodeCount) {
                val e = eastM(way.coords[2 * i + 1], originLon, originLat)
                val n = northM(way.coords[2 * i], originLat)
                p[2 * i] = e.toFloat(); p[2 * i + 1] = n.toFloat()
                if (e * e + n * n <= r2) near = true
            }
            if (!near) continue
            xs.add(p); ws.add(width)
        }

        // lapisan tepi (marka putih) lalu permukaan
        for (k in xs.indices) segments(w, xs[k], ws[k] + EDGE_EXTRA_M, Z_EDGE)
        val edgeVerts = w.count
        for (k in xs.indices) segments(w, xs[k], ws[k], Z_SURFACE)
        // tutup di setiap titik (simpang/tikungan/ujung) — permukaan, lebih tinggi sedikit dari tepi
        for (k in xs.indices) {
            val p = xs[k]
            for (i in 0 until p.size / 2) cap(w, p[2 * i], p[2 * i + 1], ws[k] / 2f, Z_SURFACE)
        }
        var nearest = Float.POSITIVE_INFINITY
        for (p in xs) for (i in 0 until p.size / 2 - 1) {
            val d = distanceToSegment(0f, 0f, p[2 * i], p[2 * i + 1], p[2 * i + 2], p[2 * i + 3])
            if (d < nearest) nearest = d
        }
        return RoadMesh(originLat, originLon, out, w.count, edgeVerts, version, nearest)
    }

    private fun segments(w: Writer, p: FloatArray, width: Float, z: Float) {
        val hw = width / 2f
        for (i in 0 until p.size / 2 - 1) {
            val x0 = p[2 * i]; val y0 = p[2 * i + 1]; val x1 = p[2 * i + 2]; val y1 = p[2 * i + 3]
            val dx = x1 - x0; val dy = y1 - y0
            val len = sqrt(dx * dx + dy * dy)
            if (len < 1e-3f) continue
            val nx = -dy / len * hw; val ny = dx / len * hw
            w.tri(x0 + nx, y0 + ny, x0 - nx, y0 - ny, x1 - nx, y1 - ny, z)
            w.tri(x0 + nx, y0 + ny, x1 - nx, y1 - ny, x1 + nx, y1 + ny, z)
        }
    }

    private fun cap(w: Writer, cx: Float, cy: Float, r: Float, z: Float) {
        for (s in 0 until CAP_SIDES) {
            val a0 = 2 * PI * s / CAP_SIDES; val a1 = 2 * PI * (s + 1) / CAP_SIDES
            w.tri(cx, cy, cx + r * cos(a0).toFloat(), cy + r * sin(a0).toFloat(),
                cx + r * cos(a1).toFloat(), cy + r * sin(a1).toFloat(), z)
        }
    }

    private class Writer(val out: FloatArray, val max: Int) {
        var count = 0
        fun tri(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, z: Float) {
            if (count + 3 > max) return
            v(ax, ay, z); v(bx, by, z); v(cx, cy, z)
        }
        private fun v(x: Float, y: Float, z: Float) {
            val o = count * FLOATS_PER_VERT
            out[o] = x; out[o + 1] = y; out[o + 2] = z; out[o + 3] = 1f
            count++
        }
    }

    /** Jarak (m) titik (x,y) ke ruas terdekat di mesh-space; untuk uji. */
    fun distanceToSegment(px: Float, py: Float, x0: Float, y0: Float, x1: Float, y1: Float): Float {
        val dx = x1 - x0; val dy = y1 - y0
        val l2 = dx * dx + dy * dy
        val t = if (l2 <= 0f) 0f else (((px - x0) * dx + (py - y0) * dy) / l2).coerceIn(0f, 1f)
        val qx = x0 + t * dx - px; val qy = y0 + t * dy - py
        return sqrt(qx * qx + qy * qy).let { abs(it) }
    }
}
