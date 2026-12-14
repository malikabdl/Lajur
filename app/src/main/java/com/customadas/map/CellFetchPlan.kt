package com.customadas.map

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * v1.21.1: urutan & laju unduh sel Overpass (logika murni, diuji JVM).
 *
 * Uji jalan 13 Des: peta 3D kosong ±36 menit di tol. Dulu 1 sel / 20 s dalam urutan tetap (pusat lalu tetangga
 * selatan-utara-barat-timur), dan cache format lama dianggap "belum ada" sehingga ikut antre. Pada 90–100 km/h mobil
 * pindah sel tiap ±40 s → tidak terkejar, satu kegagalan server = jalan kosong. Kini:
 *  1. pusat, lalu 8 tetangga diurut menurut arah laju, lalu sel 2–3 di depan (≥ 30 km/h), lalu sel rute navigasi;
 *  2. sel yang belum ada SAMA SEKALI (format apa pun) di pusat / tetangga / 2 di depan = mendesak (jeda 5 s);
 *  3. baru kemudian menyegarkan cache lama/basi di 3×3 (jeda 20 s);
 *  4. gagal berturut-turut → jeda ×2 (mendesak maks 60 s, biasa maks 120 s).
 */
object CellFetchPlan {

    class Pick(val cell: OverpassClient.Cell, val urgent: Boolean, val reason: String)

    /**
     * Sel yang dipertimbangkan, urut prioritas. [core] = jumlah sel pertama yang menyusun mesh (3×3),
     * [urgentCount] = sel pertama yang mendesak bila belum ada, [aheadEnd] = akhir sel "di depan".
     */
    class Candidates(val cells: List<OverpassClient.Cell>, val urgentCount: Int, val core: Int, val aheadEnd: Int)

    const val LOOKAHEAD_MIN_KMH = 30f
    const val MAX_ROUTE_CELLS = 60

    fun candidates(
        center: OverpassClient.Cell,
        bearingDeg: Float,
        speedKmh: Float,
        route: List<OverpassClient.Cell> = emptyList()
    ): Candidates {
        val out = ArrayList<OverpassClient.Cell>(11 + route.size)
        out.add(center)
        val hasDir = !bearingDeg.isNaN() && speedKmh >= 5f
        val neigh = ArrayList<Pair<Int, Int>>(8)
        for (dLat in -1..1) for (dLon in -1..1) if (dLat != 0 || dLon != 0) neigh.add(dLat to dLon)
        if (hasDir) {
            neigh.sortBy { (dLat, dLon) -> angleDiff(bearingDeg, Math.toDegrees(atan2(dLon.toDouble(), dLat.toDouble())).toFloat()) }
        }
        for ((dLat, dLon) in neigh) out.add(OverpassClient.Cell(center.latIdx + dLat, center.lonIdx + dLon))
        val core = out.size
        var urgent = core
        if (hasDir && speedKmh >= LOOKAHEAD_MIN_KMH) {
            val b = Math.toRadians(bearingDeg.toDouble())
            val dN = cos(b); val dE = sin(b)
            for (k in 2..3) {
                val c = OverpassClient.Cell(center.latIdx + (k * dN).roundToInt(), center.lonIdx + (k * dE).roundToInt())
                if (c !in out) { out.add(c); if (k == 2) urgent = out.size }
            }
        }
        val aheadEnd = out.size
        var added = 0
        for (c in route) {
            if (added >= MAX_ROUTE_CELLS) break
            if (c !in out) { out.add(c); added++ }
        }
        return Candidates(out, urgent, core, aheadEnd)
    }

    /**
     * Pilih satu sel untuk diunduh. [hasAny] = ada cache format apa pun (jalan bisa digambar),
     * [isFresh] = cache format terbaru & belum basi.
     */
    fun pick(c: Candidates, hasAny: (OverpassClient.Cell) -> Boolean, isFresh: (OverpassClient.Cell) -> Boolean): Pick? {
        for ((i, cell) in c.cells.withIndex()) {
            if (!hasAny(cell)) {
                val reason = when {
                    i == 0 -> "pusat"
                    i < c.core -> "tetangga"
                    i < c.aheadEnd -> "depan"
                    else -> "rute"
                }
                return Pick(cell, i < c.urgentCount, reason)
            }
        }
        for (i in 0 until c.core) {
            val cell = c.cells[i]
            if (!isFresh(cell)) return Pick(cell, false, "segarkan")
        }
        return null
    }

    /** Selisih sudut 0..180°. */
    fun angleDiff(a: Float, b: Float): Float = abs(((a - b) % 360f + 540f) % 360f - 180f)

    /** Sel yang dilewati rute, berurutan, mulai dari titik rute terdekat dengan [fromLat]/[fromLon]. */
    fun routeCells(lat: DoubleArray, lon: DoubleArray, fromLat: Double, fromLon: Double, max: Int = MAX_ROUTE_CELLS): List<OverpassClient.Cell> {
        val n = minOf(lat.size, lon.size)
        if (n == 0) return emptyList()
        var start = 0
        var best = Double.MAX_VALUE
        val k = cos(Math.toRadians(fromLat))
        for (i in 0 until n) {
            val dy = lat[i] - fromLat; val dx = (lon[i] - fromLon) * k
            val d = dx * dx + dy * dy
            if (d < best) { best = d; start = i }
        }
        val out = ArrayList<OverpassClient.Cell>()
        for (i in start until n) {
            // titik antara bila dua titik rute berjauhan (> setengah sel) agar sel yang dilintasi tidak terlewat
            val steps = if (i == start) 1
                else maxOf(1, (maxOf(abs(lat[i] - lat[i - 1]), abs(lon[i] - lon[i - 1])) / (OverpassClient.CELL_DEG / 2)).toInt() + 1)
            for (s in 1..steps) {
                val t = s.toDouble() / steps
                val la = if (i == start) lat[i] else lat[i - 1] + (lat[i] - lat[i - 1]) * t
                val lo = if (i == start) lon[i] else lon[i - 1] + (lon[i] - lon[i - 1]) * t
                val c = OverpassClient.cellOf(la, lo)
                if (c !in out) {
                    out.add(c)
                    if (out.size >= max) return out
                }
            }
        }
        return out
    }
}

/** v1.21.1: jeda antar unduhan Overpass (mendesak 5 s / biasa 20 s; gagal → ×2). Logika murni. */
class FetchPacer(
    private val urgentMs: Long = 5_000L,
    private val normalMs: Long = 20_000L,
    private val urgentMaxMs: Long = 60_000L,
    private val normalMaxMs: Long = 120_000L
) {
    @Volatile var lastAttemptMs = Long.MIN_VALUE / 2
        private set
    @Volatile var failures = 0
        private set

    fun intervalMs(urgent: Boolean): Long {
        val base = if (urgent) urgentMs else normalMs
        val max = if (urgent) urgentMaxMs else normalMaxMs
        return minOf(base shl minOf(failures, 8), max)
    }

    fun canAttempt(nowMs: Long, urgent: Boolean): Boolean = nowMs - lastAttemptMs >= intervalMs(urgent)

    fun onAttempt(nowMs: Long) { lastAttemptMs = nowMs }

    fun onResult(ok: Boolean) { failures = if (ok) 0 else failures + 1 }
}
