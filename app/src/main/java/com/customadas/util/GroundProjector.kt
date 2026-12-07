package com.customadas.util

import kotlin.math.cos
import kotlin.math.sin

/**
 * Proyeksi piksel kamera -> bidang jalan (Inverse Perspective Mapping) dengan
 * model pinhole + pitch. Ini adalah "homography" ground-plane yang dipakai
 * PerceptionFusion & DistanceEstimator.
 *
 * Kamera: tinggi h di atas aspal, menunduk sebesar θ (pitch).
 * Sinar kamera untuk piksel (px,py): d = ((px-cx)/f, (py-cy)/f, 1)   [x kanan, y bawah, z depan]
 * Setelah rotasi pitch:  dy' = dy·cosθ + sinθ ,  dz' = -dy·sinθ + cosθ
 * Potong bidang jalan y = h:  t = h / dy'  ->  X = t·dx (kanan), Z = t·dz' (maju)
 *
 * Distorsi lensa (Fase 2): bila k1/k2 != 0, piksel terdistorsi dikoreksi dulu
 * (model radial Brown, pusat = principal point hasil kalibrasi) sebelum IPM; [groundToPixel]
 * menerapkan distorsi kembali. k1 = k2 = 0 -> perilaku identik pinhole.
 *
 * Bebas alokasi: hasil ditulis ke array [out] milik pemanggil.
 */
class GroundProjector {

    private var f = 1f
    private var cx = 640f
    private var cy = 360f
    private var h = 1.2f
    private var sinP = 0f
    private var cosP = 1f
    private var scale = 1f
    private var lateral = 0f
    private var width = 1280
    private var height = 720
    private var k1 = 0f
    private var k2 = 0f
    private var ucx = 640f       // pusat distorsi = principal point
    private var ucy = 360f
    private val hasDistortion get() = k1 != 0f || k2 != 0f

    fun configure(cal: Calibration) {
        width = cal.frameWidth
        height = cal.frameHeight
        f = cal.focalPx
        cx = cal.horizonX * width       // titik hilang horizontal = sumbu optik efektif
        cy = cal.principalY * height    // baris sumbu optik (default tengah gambar)
        h = cal.cameraHeightM
        val p = cal.pitchRad
        sinP = sin(p)
        cosP = cos(p)
        scale = cal.distanceScale
        lateral = cal.lateralOffsetM
        k1 = cal.k1
        k2 = cal.k2
        ucx = cal.principalX * width
        ucy = cal.principalY * height
    }

    /**
     * Proyeksikan piksel (koordinat piksel frame) ke tanah.
     * @param out out[0] = x kanan (m), out[1] = y maju (m)
     * @return false jika piksel di atas horizon / terlalu jauh (tidak menyentuh tanah)
     */
    fun pixelToGround(px: Float, py: Float, out: FloatArray): Boolean {
        if (!undistortPixel(px, py, out)) return false
        val upx = out[0]
        val upy = out[1]
        val dx = (upx - cx) / f
        val dy = (upy - cy) / f
        val dyR = dy * cosP + sinP
        if (dyR <= MIN_DY) return false
        val dzR = -dy * sinP + cosP
        val t = h / dyR
        val z = t * dzR * scale
        if (z <= 0f || z > MAX_RANGE_M) return false
        out[0] = t * dx * scale + lateral
        out[1] = z
        return true
    }

    /**
     * Koreksi distorsi lensa: piksel terdistorsi -> piksel pinhole ideal (out[0], out[1]).
     * Tanpa distorsi (k1 = k2 = 0) menyalin apa adanya.
     * @return false bila di luar domain monoton model lensa.
     */
    fun undistortPixel(px: Float, py: Float, out: FloatArray): Boolean {
        out[0] = px
        out[1] = py
        if (!hasDistortion) return true
        // Inversi distorsi radial: Newton pada jari-jari, rd = ru·(1 + k1·ru² + k2·ru⁴)
        val xd = (px - ucx) / f
        val yd = (py - ucy) / f
        val rd = kotlin.math.sqrt(xd * xd + yd * yd)
        if (rd <= 1e-6f) return true
        var ru = rd
        for (i in 0 until UNDISTORT_ITERS) {
            val r2 = ru * ru
            val fr = ru * (1f + k1 * r2 + k2 * r2 * r2) - rd
            val dfr = 1f + 3f * k1 * r2 + 5f * k2 * r2 * r2
            if (dfr <= 0.05f) return false
            val step = fr / dfr
            ru -= step
            if (kotlin.math.abs(step) < 1e-6f) break
        }
        if (ru <= 0f) return false
        val k = ru / rd
        out[0] = ucx + xd * k * f
        out[1] = ucy + yd * k * f
        return true
    }

    /** Versi koordinat ternormalisasi (0..1). */
    fun normToGround(u: Float, v: Float, out: FloatArray): Boolean =
        pixelToGround(u * width, v * height, out)

    /**
     * Kebalikan: titik tanah (x kanan, y maju) -> piksel. Dipakai overlay & uji.
     * @return false jika titik di belakang kamera.
     */
    fun groundToPixel(x: Float, y: Float, out: FloatArray): Boolean {
        val xs = (x - lateral) / scale
        val zs = y / scale
        // Titik dunia relatif kamera (y bawah): (xs, h, zs); rotasi balik pitch
        val yc = h * cosP - zs * sinP
        val zc = h * sinP + zs * cosP
        if (zc <= 0.01f) return false
        var u = cx + f * xs / zc
        var v = cy + f * yc / zc
        if (hasDistortion) {
            val xn = (u - ucx) / f
            val yn = (v - ucy) / f
            val r2 = xn * xn + yn * yn
            val s = 1f + k1 * r2 + k2 * r2 * r2
            u = ucx + xn * s * f
            v = ucy + yn * s * f
        }
        out[0] = u
        out[1] = v
        return true
    }

    companion object {
        const val MAX_RANGE_M = 150f
        private const val MIN_DY = 1e-4f
        private const val UNDISTORT_ITERS = 10
    }
}
