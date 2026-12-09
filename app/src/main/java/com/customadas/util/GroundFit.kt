package com.customadas.util

import com.customadas.fusion.FusedObject
import kotlin.math.abs
import kotlin.math.atan
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * v1.10: kalibrasi jarak dari objek yang jaraknya diukur (meteran), dipakai langkah "Jarak" di Pengaturan.
 *
 * Model sama dengan [GroundProjector] (pinhole + pitch θ, tinggi h): titik tanah pada jarak maju Z tampil di
 * baris v = cy + f·tan(atan(h/Z) − θ), tidak bergantung kolom. Jadi:
 *  - 1 titik (v, Z) + HFOV kini → pitch θ → baris horizon v_h = cy − f·tanθ;
 *  - ≥ 2 titik pada jarak berbeda → HFOV (f) DAN horizon sekaligus (pindai HFOV, θ = rata-rata per titik,
 *    pilih galat baris terkecil).
 * Dulu langkah ini hanya mengalikan skala jarak (0,5–2): salah horizon tidak bisa dibetulkan dengan satu skala
 * (galatnya beda di tiap jarak), dan dashcam yang belum dikalibrasi bisa meleset 2,6× (21 m vs 8 m nyata).
 *
 * Murni (diuji JVM), di luar hot path.
 */
object GroundFit {

    /** Satu titik ukur: baris bawah objek (piksel, sudah dikoreksi distorsi) + jarak maju sebenarnya (m). */
    data class Point(val vPx: Float, val distM: Float)

    /** Objek acuan langsung (kelas + kotak ternormalisasi) untuk pratinjau & titik ukur. */
    data class Target(val classId: Int, val left: Float, val top: Float, val right: Float, val bottom: Float)

    data class Result(
        val hfovDeg: Float,
        val horizonY: Float,      // ternormalisasi 0..1 (0 = atas)
        val pitchDeg: Float,
        val rmsPx: Float,         // galat baris sisa antar titik (0 bila 1 titik)
        val fittedFov: Boolean    // true = HFOV ikut dihitung (≥ 2 titik yang cukup berbeda)
    )

    const val MIN_HFOV = 40f
    const val MAX_HFOV = 140f
    /** Dua jarak harus berbeda ≥ 1,5× dan baris bawahnya ≥ 12 px agar HFOV bisa dipisahkan dari pitch. */
    const val MIN_DIST_RATIO = 1.5f
    const val MIN_ROW_SPREAD_PX = 12f

    fun focalFor(hfovDeg: Float, frameW: Int): Double =
        (frameW / 2.0) / tan(Math.toRadians(hfovDeg / 2.0))

    fun hfovFor(focalPx: Double, frameW: Int): Float =
        Math.toDegrees(2.0 * atan((frameW / 2.0) / focalPx)).toFloat()

    /** Pitch (rad, + = menunduk) yang membuat titik pada jarak [distM] tampil di baris [vPx]. */
    fun pitchFor(vPx: Float, distM: Float, f: Double, cy: Double, h: Double): Double =
        atan(h / distM) - atan((vPx - cy) / f)

    fun predictRow(distM: Float, f: Double, cy: Double, h: Double, pitch: Double): Double =
        cy + f * tan(atan(h / distM) - pitch)

    /** Cukup berbeda untuk menghitung HFOV? */
    fun canFitFov(points: List<Point>): Boolean {
        if (points.size < 2) return false
        val dMin = points.minOf { it.distM }
        val dMax = points.maxOf { it.distM }
        val vMin = points.minOf { it.vPx }
        val vMax = points.maxOf { it.vPx }
        return dMax >= dMin * MIN_DIST_RATIO && vMax - vMin >= MIN_ROW_SPREAD_PX
    }

    /**
     * @param principalY pusat optik (0..1) dari kalibrasi intrinsik (default 0,5)
     * @param cameraHeightM tinggi lensa dari aspal (harus benar — langkah Ekstrinsik)
     * @param currentHfov dipakai bila HFOV tidak bisa dihitung (1 titik / titik terlalu mirip)
     * @return null bila tidak ada titik valid atau hasil di luar akal (horizon di luar 0,15–0,85)
     */
    fun fit(points: List<Point>, frameW: Int, frameH: Int, principalY: Float, cameraHeightM: Float, currentHfov: Float): Result? {
        val pts = points.filter { it.distM > 0.5f && it.vPx.isFinite() }
        if (pts.isEmpty() || cameraHeightM <= 0f) return null
        val cy = principalY.toDouble() * frameH
        val h = cameraHeightM.toDouble()
        val fitFov = canFitFov(pts)

        var bestHfov = currentHfov
        var bestPitch = meanPitch(pts, focalFor(currentHfov, frameW), cy, h)
        var bestErr = rowError(pts, focalFor(currentHfov, frameW), cy, h, bestPitch)
        if (fitFov) {
            bestErr = Double.MAX_VALUE
            var hf = MIN_HFOV
            while (hf <= MAX_HFOV + 1e-3f) {
                val f = focalFor(hf, frameW)
                val p = meanPitch(pts, f, cy, h)
                val e = rowError(pts, f, cy, h, p)
                if (e < bestErr) { bestErr = e; bestHfov = hf; bestPitch = p }
                hf += 0.1f
            }
        }
        val f = focalFor(bestHfov, frameW)
        val horizonY = ((cy - f * tan(bestPitch)) / frameH).toFloat()
        if (!horizonY.isFinite() || horizonY < 0.15f || horizonY > 0.85f) return null
        return Result(
            hfovDeg = Math.round(bestHfov * 10f) / 10f,
            horizonY = horizonY,
            pitchDeg = Math.toDegrees(bestPitch).toFloat(),
            rmsPx = sqrt(bestErr).toFloat(),
            fittedFov = fitFov
        )
    }

    private fun meanPitch(pts: List<Point>, f: Double, cy: Double, h: Double): Double {
        var s = 0.0
        for (p in pts) s += pitchFor(p.vPx, p.distM, f, cy, h)
        return s / pts.size
    }

    /** Rata-rata kuadrat galat baris (px²). */
    private fun rowError(pts: List<Point>, f: Double, cy: Double, h: Double, pitch: Double): Double {
        var s = 0.0
        for (p in pts) {
            val d = predictRow(p.distM, f, cy, h, pitch) - p.vPx
            s += d * d
        }
        return s / pts.size
    }

    /**
     * Objek acuan untuk kalibrasi: deteksi YOLO kendaraan/orang (bukan lampu/rambu, bukan FCW saja) yang
     * pusatnya di tengah gambar (0,3–0,7) dan paling dekat (bawah kotak paling rendah). Tidak memakai jarak
     * terestimasi — itu justru yang sedang dikalibrasi.
     * @return indeks di [objs], atau −1
     */
    fun targetIndex(objs: List<FusedObject>): Int {
        var best = -1
        var bestBottom = -1f
        for (i in objs.indices) {
            val o = objs[i]
            if (!o.isValid || o.source == 1) continue
            if (o.classId !in 0..5) continue
            val b = o.bbox
            val cx = (b.left + b.right) / 2f
            if (abs(cx - 0.5f) > 0.2f || b.bottom <= b.top) continue
            if (b.bottom > bestBottom) { bestBottom = b.bottom; best = i }
        }
        return best
    }
}
