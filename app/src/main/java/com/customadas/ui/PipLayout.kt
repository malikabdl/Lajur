package com.customadas.ui

/**
 * Posisi pratinjau kamera (PiP) di tata letak penuh (v1.2.2, murni & diuji).
 *
 * Dulu PiP 480×270 dp tetap di kiri bawah area 3D → di TS10s (2000×1200 @240 dpi = 1333×800 dp, panel peta 30%)
 * menutupi mobil ego. Kini di **kanan atas** area 3D: menutupi jalan jauh di lajur kanan (paling tidak kritis),
 * bukan ego / lajur di sampingnya. Lebar adaptif = ruang di kanan blok kecepatan (+ rambu batas) di tengah atas.
 */
object PipLayout {
    /** Persegi dalam dp, origin kiri atas layar. */
    data class Rect(val left: Float, val top: Float, val width: Float, val height: Float) {
        val right get() = left + width
        val bottom get() = top + height
    }

    const val MAX_W = 480f
    const val MIN_W = 200f
    const val MARGIN = 16f
    const val TOP = 12f
    /** Setengah lebar blok tengah atas: kartu kecepatan (±130 dp) + rambu batas (64 dp + jarak 10) + jarak 6. */
    const val CENTER_RESERVE = 210f

    /** @param mapWidthDp lebar panel peta kiri (0 bila tersembunyi). */
    fun compute(widthDp: Float, heightDp: Float, mapWidthDp: Float): Rect {
        val center = mapWidthDp + (widthDp - mapWidthDp) / 2f
        val free = widthDp - MARGIN - (center + CENTER_RESERVE)
        var w = free.coerceIn(MIN_W, MAX_W).coerceAtMost(widthDp - mapWidthDp - 2 * MARGIN)
        val h = (w * 9f / 16f).coerceAtMost(heightDp * 0.4f)
        w = h * 16f / 9f                                   // tetap 16:9 bila tinggi dibatasi
        return Rect(widthDp - MARGIN - w, TOP, w, h)
    }
}
