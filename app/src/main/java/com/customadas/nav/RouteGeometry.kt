package com.customadas.nav

import com.customadas.map.RoadGeometry
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Mesh garis rute untuk 3D (v1.0), format verteks sama dengan jalan peta (x, y, z, shade) dalam meter ENU
 * relatif [originLat]/[originLon] (titik awal rute).
 *
 * Tata letak tetap agar renderer bisa menggambar SEBAGIAN tanpa alokasi:
 * - segmen i (titik i→i+1): verteks [i·[VERTS_PER_SEG], (i+1)·[VERTS_PER_SEG]) = pita (6) + tutup sambungan
 *   segi delapan di titik i (24);
 * - panah belokan langkah k: verteks [arrowFirst + k·[VERTS_PER_ARROW], …) — panah putih rata di jalan.
 */
class RouteMesh(
    val originLat: Double,
    val originLon: Double,
    val verts: FloatArray,
    val segCount: Int,
    val arrowFirst: Int,
    val arrowCount: Int,
    val vertCount: Int,
    val version: Int
)

object RouteGeometry {
    const val VERTS_PER_SEG = 30
    const val VERTS_PER_ARROW = 15
    const val HALF_W = 1.2f          // lebar pita 2,4 m
    const val Z_RIBBON = 0.076f      // v1.12 (P1-8): di atas semua lapisan tanah (zebra 0,032, karpet 0,044, bayangan 0,056, lead 0,070)
    const val Z_ARROW = 0.082f
    /** Kapasitas VBO rute (verteks): 6000 segmen + 400 panah. 186k × 16 B ≈ 3 MB. */
    const val MAX_SEGS = 6000
    const val MAX_ARROWS = 400
    const val MAX_VERTS = MAX_SEGS * VERTS_PER_SEG + MAX_ARROWS * VERTS_PER_ARROW

    fun build(route: Route, version: Int): RouteMesh {
        val oLat = route.lat[0]; val oLon = route.lon[0]
        val segs = (route.size - 1).coerceIn(0, MAX_SEGS)
        val arrows = route.steps.size.coerceAtMost(MAX_ARROWS)
        val v = FloatArray((segs * VERTS_PER_SEG + arrows * VERTS_PER_ARROW) * 4)
        val ex = DoubleArray(route.size) { RoadGeometry.eastM(route.lon[it], oLon, oLat) }
        val ny = DoubleArray(route.size) { RoadGeometry.northM(route.lat[it], oLat) }
        var o = 0
        fun put(x: Double, y: Double, z: Float) {
            v[o++] = x.toFloat(); v[o++] = y.toFloat(); v[o++] = z; v[o++] = 1f
        }
        for (i in 0 until segs) {
            val ax = ex[i]; val ay = ny[i]; val bx = ex[i + 1]; val by = ny[i + 1]
            var dx = bx - ax; var dy = by - ay
            val len = sqrt(dx * dx + dy * dy)
            if (len < 1e-6) { dx = 0.0; dy = 0.0 } else { dx /= len; dy /= len }
            val nx = -dy * HALF_W; val nyy = dx * HALF_W
            put(ax + nx, ay + nyy, Z_RIBBON); put(ax - nx, ay - nyy, Z_RIBBON); put(bx - nx, by - nyy, Z_RIBBON)
            put(ax + nx, ay + nyy, Z_RIBBON); put(bx - nx, by - nyy, Z_RIBBON); put(bx + nx, by + nyy, Z_RIBBON)
            // tutup segi delapan di titik i (menutup celah di tikungan)
            for (k in 0 until 8) {
                val a0 = k * Math.PI / 4; val a1 = (k + 1) * Math.PI / 4
                put(ax, ay, Z_RIBBON)
                put(ax + cos(a0) * HALF_W, ay + sin(a0) * HALF_W, Z_RIBBON)
                put(ax + cos(a1) * HALF_W, ay + sin(a1) * HALF_W, Z_RIBBON)
            }
        }
        val arrowFirst = o / 4
        for (k in 0 until arrows) {
            val idx = route.steps[k].pointIndex.coerceIn(0, route.size - 1)
            // arah keluar: dari titik manuver ke titik ±8 m sesudahnya; arah masuk: dari ±8 m sebelumnya
            val inI = back(route, idx, 8.0); val outI = fwd(route, idx, 8.0)
            val px = ex[idx]; val py = ny[idx]
            var ix = px - ex[inI]; var iy = py - ny[inI]
            var ox = ex[outI] - px; var oy = ny[outI] - py
            val il = sqrt(ix * ix + iy * iy); val ol = sqrt(ox * ox + oy * oy)
            if (il < 1e-3) { ix = ox; iy = oy } else { ix /= il; iy /= il }
            if (ol < 1e-3) { ox = ix; oy = iy } else { ox /= ol; oy /= ol }
            if (il < 1e-3 && ol >= 1e-3) { ix = ox; iy = oy }
            val w = 0.3
            // batang masuk (5 m sebelum titik) + batang keluar (3,5 m) + kepala panah
            quad(::put, px - ix * 5, py - iy * 5, px, py, w)
            quad(::put, px, py, px + ox * 3.5, py + oy * 3.5, w)
            val hx = px + ox * 3.5; val hy = py + oy * 3.5
            val nx = -oy; val nyy = ox
            put(hx + nx * 1.0, hy + nyy * 1.0, Z_ARROW); put(hx - nx * 1.0, hy - nyy * 1.0, Z_ARROW)
            put(hx + ox * 1.8, hy + oy * 1.8, Z_ARROW)
        }
        return RouteMesh(oLat, oLon, v, segs, arrowFirst, arrows, o / 4, version)
    }

    private fun quad(put: (Double, Double, Float) -> Unit, ax: Double, ay: Double, bx: Double, by: Double, w: Double) {
        var dx = bx - ax; var dy = by - ay
        val l = sqrt(dx * dx + dy * dy)
        if (l < 1e-6) { dx = 1.0; dy = 0.0 } else { dx /= l; dy /= l }
        val nx = -dy * w; val ny = dx * w
        put(ax + nx, ay + ny, Z_ARROW); put(ax - nx, ay - ny, Z_ARROW); put(bx - nx, by - ny, Z_ARROW)
        put(ax + nx, ay + ny, Z_ARROW); put(bx - nx, by - ny, Z_ARROW); put(bx + nx, by + ny, Z_ARROW)
    }

    private fun back(r: Route, i: Int, m: Double): Int {
        var k = i
        while (k > 0 && r.cumM[i] - r.cumM[k] < m) k--
        return k
    }

    private fun fwd(r: Route, i: Int, m: Double): Int {
        var k = i
        while (k < r.size - 1 && r.cumM[k] - r.cumM[i] < m) k++
        return k
    }

    /** Segmen terakhir (eksklusif) yang masih ≤ [aheadM] di depan [alongM] — batas gambar 3D. */
    fun endSeg(r: Route, fromSeg: Int, alongM: Double, aheadM: Double): Int {
        var k = fromSeg
        val lim = (r.size - 1).coerceAtMost(MAX_SEGS)
        while (k < lim && r.cumM[k] < alongM + aheadM) k++
        return k.coerceAtMost(lim)
    }
}
