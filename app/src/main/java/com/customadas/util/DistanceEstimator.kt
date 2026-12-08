package com.customadas.util

/**
 * Estimasi jarak monokular (Agent 3) — gabungan dua metode:
 *
 *  1. Ground-plane: titik bawah-tengah bounding box diproyeksikan ke aspal
 *     ([GroundProjector]). Akurat di jarak dekat-menengah bila pitch/tinggi
 *     kamera terkalibrasi.
 *  2. Ukuran objek: Z = f · lebarAsli / lebarPiksel. Lebih stabil di jarak jauh
 *     dan saat jalan menanjak/menurun (asumsi tanah datar gagal).
 *
 * Bobot: ground 0.7 / ukuran 0.3 bila keduanya valid dan < 60 m; selain itu
 * pakai yang valid. Target error < 20% pada 10–30 m (AGENTS.md).
 *
 * Bebas alokasi (pakai buffer internal) — panggil dari SATU thread.
 */
class DistanceEstimator(private val projector: GroundProjector) {

    private val tmp = FloatArray(2)
    private var focalPx = 537f
    private var frameW = 1280
    private var frameH = 720
    private var scale = 1f

    /** Hasil terakhir: posisi lateral (m) & jarak maju (m). */
    var lastX = 0f
        private set
    var lastY = 0f
        private set

    fun configure(cal: Calibration) {
        projector.configure(cal)
        focalPx = cal.focalPx
        frameW = cal.frameWidth
        frameH = cal.frameHeight
        scale = cal.distanceScale
    }

    /**
     * @param left,top,right,bottom bbox ternormalisasi 0..1
     * @return jarak maju (m), atau -1 jika tidak bisa diestimasi. Posisi di [lastX]/[lastY].
     */
    fun estimate(classId: Int, left: Float, top: Float, right: Float, bottom: Float): Float {
        val wPx = (right - left) * frameW
        val cxN = (left + right) / 2f

        // v1.9.2: lampu lalu lintas menggantung di udara → proyeksi tanah (bawah bbox) salah.
        // Ukuran dari SISI PENDEK kotak (diameter lampu ±0,35 m): rumah mendatar lebar ±1,1 m
        // tapi tingginya tetap satu lampu, jadi lebar bbox memberi jarak ±3× terlalu jauh.
        if (classId == CLASS_TRAFFIC_LIGHT) {
            val sidePx = minOf(wPx, (bottom - top) * frameH)
            if (sidePx <= 2f) return -1f
            val z = focalPx * LAMP_SIDE_M / sidePx * scale
            lastX = ((cxN - 0.5f) * frameW / focalPx) * z
            lastY = z
            return z
        }

        var groundOk = projector.normToGround(cxN, bottom, tmp)
        val gx = tmp[0]
        val gy = tmp[1]
        if (groundOk && (gy < 0.5f || gy > GroundProjector.MAX_RANGE_M)) groundOk = false

        val realW = realWidthM(classId)
        val sizeZ = if (wPx > 2f && realW > 0f) focalPx * realW / wPx * scale else -1f

        val z = when {
            groundOk && sizeZ > 0f && gy < 60f -> 0.7f * gy + 0.3f * sizeZ
            groundOk -> gy
            sizeZ > 0f -> sizeZ
            else -> return -1f
        }
        // Lateral: dari arah sinar pusat bbox pada jarak z
        lastX = if (groundOk) gx * (z / gy) else ((cxN - 0.5f) * frameW / focalPx) * z
        lastY = z
        return z
    }

    companion object {
        const val CLASS_TRAFFIC_LIGHT = 6
        /** Sisi pendek rumah lampu lalu lintas (m) = satu lampu + bingkai. */
        const val LAMP_SIDE_M = 0.35f

        /** Lebar fisik tipikal (m) per kelas jalan (indeks = Detection.classId). */
        private val REAL_WIDTH_M = floatArrayOf(
            0.5f,  // 0 person
            1.75f, // 1 car
            2.4f,  // 2 truck
            2.5f,  // 3 bus
            0.75f, // 4 motorcycle (dominan di Indonesia)
            0.6f,  // 5 bicycle
            0.35f, // 6 traffic_light
            0.75f  // 7 stop_sign
        )

        fun realWidthM(classId: Int): Float =
            if (classId in REAL_WIDTH_M.indices) REAL_WIDTH_M[classId] else 0f
    }
}
