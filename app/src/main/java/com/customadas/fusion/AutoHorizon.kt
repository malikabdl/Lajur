package com.customadas.fusion

import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Estimasi horizon / titik hilang online dari garis lajur ADAS (Fase 5).
 *
 * Saat melaju lurus di jalan datar, kedua garis lajur (dalam piksel pinhole, sudah
 * dikoreksi distorsi) adalah garis lurus yang berpotongan di titik hilang = titik
 * horizon (horizonX, horizonY) yang dipakai GroundProjector untuk pitch & arah depan.
 *
 * Sampel diterima hanya bila: kecepatan >= [MIN_SPEED_KMH], tiap lajur >= [MIN_POINTS]
 * titik, kedua garis lurus (RMS residu < [MAX_FIT_RMS_PX]), kemiringan berlawanan
 * (kiri condong ke kanan atas, kanan ke kiri atas), dan potongan di area wajar.
 * Estimasi = median [WINDOW] sampel terakhir; dipublikasikan bila sebaran (MAD) kecil.
 *
 * Model x = a·y + b (lajur hampir vertikal di gambar). Semua buffer pre-allocated;
 * dipanggil dari thread worker (PerceptionFusion). [estimate] dibaca thread UI (volatile).
 */
class AutoHorizon(private val width: Int = 1280, private val height: Int = 720) {

    /** Hasil terpublikasi (immutable). */
    data class Estimate(val u: Float, val v: Float, val samples: Int, val madV: Float)

    @Volatile var estimate: Estimate? = null
        private set
    @Volatile var accepted = 0
        private set

    private val su = FloatArray(WINDOW)
    private val sv = FloatArray(WINDOW)
    private val scratch = FloatArray(WINDOW)
    private var head = 0
    private var count = 0
    private val fit = FloatArray(3)    // a, b, rms
    // v1.21: jalur satu garis — cincin terpisah per sisi (kiri/kanan) agar yaw kamera saling menghapus
    private val sideV = arrayOf(FloatArray(WINDOW_SIDE), FloatArray(WINDOW_SIDE))
    private val sideHead = IntArray(2)
    private val sideCount = IntArray(2)
    @Volatile var acceptedSingle = 0
        private set

    fun reset() {
        head = 0; count = 0; accepted = 0; estimate = null
        sideHead[0] = 0; sideHead[1] = 0; sideCount[0] = 0; sideCount[1] = 0; acceptedSingle = 0
    }

    /**
     * v1.21: sampel dari SATU garis lajur. Uji jalan 12 Des (kota, ≤ 55 km/h): ADAS vendor hanya memberi garis di 12 %
     * frame, hampir selalu satu sisi (2 titik), dua sisi hanya 9 frame dan tidak pernah ≥ 40 km/h → jalur dua garis
     * tidak pernah berjalan, padahal garis lajur di 3D melebar (horizon meleset).
     *
     * Garis lajur lurus melewati titik hilang; dengan asumsi titik hilang di kolom [uRef] (horizonX saat ini) maka
     * horizon = baris garis pada kolom itu. Yaw kamera/mobil menggeser kolom titik hilang → galat baris BERLAWANAN
     * tanda untuk garis kiri (kemiringan negatif) dan kanan → estimasi = rata-rata median KIRI dan median KANAN, hanya
     * bila kedua sisi punya ≥ [MIN_SIDE_SAMPLES]. Jalur dua garis ([add]) tetap diutamakan bila cukup sampel.
     */
    fun addSingle(p: FloatArray, n: Int, isLeft: Boolean, speedKmh: Float, uRef: Float): Boolean {
        if (speedKmh < MIN_SPEED_SINGLE_KMH || n < MIN_POINTS) return false
        if (!fitLine(p, n)) return false
        val a = fit[0]; val b = fit[1]
        if (isLeft && a >= -MIN_SLOPE) return false
        if (!isLeft && a <= MIN_SLOPE) return false
        val y = (uRef * width - b) / a
        if (y < height * 0.2f || y > height * 0.8f) return false
        val s = if (isLeft) 0 else 1
        sideV[s][sideHead[s]] = y / height
        sideHead[s] = (sideHead[s] + 1) % WINDOW_SIDE
        if (sideCount[s] < WINDOW_SIDE) sideCount[s]++
        acceptedSingle++
        if (acceptedSingle % PUBLISH_EVERY == 0 && count < MIN_SAMPLES &&
            sideCount[0] >= MIN_SIDE_SAMPLES && sideCount[1] >= MIN_SIDE_SAMPLES) publishSingle(uRef)
        return true
    }

    private fun publishSingle(uRef: Float) {
        val mL = sideMedian(0); val madL = sideMad(0, mL)
        val mR = sideMedian(1); val madR = sideMad(1, mR)
        val mad = maxOf(madL, madR)
        if (mad <= MAX_MAD_V_SINGLE) estimate = Estimate(uRef, (mL + mR) / 2f, sideCount[0] + sideCount[1], mad)
    }

    private fun sideMedian(s: Int): Float {
        val c = sideCount[s]
        System.arraycopy(sideV[s], 0, scratch, 0, c)
        java.util.Arrays.sort(scratch, 0, c)
        return scratch[c / 2]
    }

    private fun sideMad(s: Int, m: Float): Float {
        val c = sideCount[s]
        for (i in 0 until c) scratch[i] = abs(sideV[s][i] - m)
        java.util.Arrays.sort(scratch, 0, c)
        return scratch[c / 2]
    }

    /**
     * @param left,right titik lajur [x0,y0,x1,y1,...] piksel pinhole (sudah undistort)
     * @return true bila sampel diterima
     */
    fun add(left: FloatArray, nLeft: Int, right: FloatArray, nRight: Int, speedKmh: Float): Boolean {
        if (speedKmh < MIN_SPEED_KMH || nLeft < MIN_POINTS || nRight < MIN_POINTS) return false
        if (!fitLine(left, nLeft)) return false
        val a1 = fit[0]; val b1 = fit[1]
        if (!fitLine(right, nRight)) return false
        val a2 = fit[0]; val b2 = fit[1]
        // lajur kiri: x naik saat y turun (a < 0); kanan: a > 0
        if (a1 >= -MIN_SLOPE || a2 <= MIN_SLOPE) return false
        val y = (b2 - b1) / (a1 - a2)
        val x = a1 * y + b1
        if (y < height * 0.2f || y > height * 0.8f || x < width * 0.2f || x > width * 0.8f) return false

        su[head] = x / width
        sv[head] = y / height
        head = (head + 1) % WINDOW
        if (count < WINDOW) count++
        accepted++
        if (accepted % PUBLISH_EVERY == 0 && count >= MIN_SAMPLES) publish()
        return true
    }

    private fun publish() {
        val mu = median(su)
        val mv = median(sv)
        for (i in 0 until count) scratch[i] = abs(sv[i] - mv)
        java.util.Arrays.sort(scratch, 0, count)
        val mad = scratch[count / 2]
        if (mad <= MAX_MAD_V) estimate = Estimate(mu, mv, count, mad)
    }

    private fun median(src: FloatArray): Float {
        System.arraycopy(src, 0, scratch, 0, count)
        java.util.Arrays.sort(scratch, 0, count)
        return scratch[count / 2]
    }

    /** Least squares x = a·y + b pada n titik (pasangan). Hasil di [fit]. */
    private fun fitLine(p: FloatArray, n: Int): Boolean {
        var sy = 0.0; var sx = 0.0; var syy = 0.0; var sxy = 0.0
        for (i in 0 until n) {
            val x = p[2 * i].toDouble(); val y = p[2 * i + 1].toDouble()
            sy += y; sx += x; syy += y * y; sxy += x * y
        }
        val den = n * syy - sy * sy
        if (den < 1e-6 * n * n) return false          // titik-titik pada satu baris
        val a = (n * sxy - sx * sy) / den
        val b = (sx - a * sy) / n
        var se = 0.0
        for (i in 0 until n) {
            val r = p[2 * i] - (a * p[2 * i + 1] + b)
            se += r * r
        }
        val rms = sqrt(se / n)
        if (rms > MAX_FIT_RMS_PX) return false        // lajur melengkung (tikungan)
        // sebaran vertikal minimal agar kemiringan bermakna
        val spanY = sqrt(den) / n
        if (spanY < MIN_SPAN_Y_PX) return false
        fit[0] = a.toFloat(); fit[1] = b.toFloat(); fit[2] = rms.toFloat()
        return true
    }

    companion object {
        const val MIN_SPEED_KMH = 40f
        /** v1.21: 2 (dulu 3) — ADAS vendor memberi garis lajur sebagai 2 titik ujung. */
        const val MIN_POINTS = 2
        const val MIN_SPEED_SINGLE_KMH = 25f
        const val WINDOW_SIDE = 151
        const val MIN_SIDE_SAMPLES = 20
        const val MAX_MAD_V_SINGLE = 0.02f
        const val MAX_FIT_RMS_PX = 3f
        const val MIN_SLOPE = 0.15f
        const val MIN_SPAN_Y_PX = 15.0
        const val WINDOW = 301
        const val MIN_SAMPLES = 60
        const val PUBLISH_EVERY = 10
        /** MAD vertikal maksimum (fraksi tinggi gambar) agar estimasi dianggap stabil. */
        const val MAX_MAD_V = 0.015f
    }
}
