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

    fun reset() {
        head = 0; count = 0; accepted = 0; estimate = null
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
        const val MIN_POINTS = 3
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
