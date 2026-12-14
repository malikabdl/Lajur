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

        // v1.21: bobot proyeksi tanah turun MULUS dengan jarak (0,7 sampai 15 m → 0 di 45 m). Dulu ≥ 60 m memakai tanah
        // saja dan di atas horizon langsung ukuran → bawah kotak di dekat horizon membuat jarak melompat 2× antar frame
        // (12 Des: 15 → 27 m, 68 → 13 m dengan kotak yang sama; 577 objek > 80 m). Di dekat horizon gy → ∞ sehingga
        // bobotnya sudah 0 sebelum proyeksi gagal → tidak ada lompatan.
        val wg = if (groundOk) GROUND_W * ((GROUND_FADE_END_M - gy) / (GROUND_FADE_END_M - GROUND_FADE_START_M)).coerceIn(0f, 1f) else 0f
        val z = when {
            sizeZ > 0f && groundOk -> wg * gy + (1f - wg) * sizeZ
            groundOk -> gy
            sizeZ > 0f -> sizeZ
            else -> return -1f
        }
        // Lateral: dari arah sinar pusat bbox pada jarak z
        val side = sideLateral(classId, left, right, bottom, z)
        lastX = if (!side.isNaN()) side else if (groundOk) gx * (z / gy) else ((cxN - 0.5f) * frameW / focalPx) * z
        lastY = z
        return z
    }

    /**
     * v1.21: posisi lateral kendaraan yang seluruh kotaknya di satu sisi (lawan arah / di lajur sebelah).
     *
     * Kotak kendaraan di samping memuat sisi bodinya yang memanjang ke belakang ke arah TENGAH gambar, sehingga pusat
     * kotak tertarik ke tengah; makin dekat makin parah, dan saat tepi luar terpotong bingkai pusatnya makin bergeser.
     * Uji jalan 12 Des: mobil lawan arah tampak 5,6 m → 1,7 m dari ego saat mendekat (menempel di 3D).
     * - Tepi LUAR kotak = sudut depan-luar (muka terdekat, kedalaman z) → pusat = tepi luar ∓ setengah lebar.
     * - Tepi luar terpotong bingkai → pakai tepi DALAM = sudut belakang-dalam (kedalaman z + panjang) ± setengah lebar.
     * @return NaN bila tidak berlaku (bukan kendaraan, atau kotak melintasi tengah).
     */
    private fun sideLateral(classId: Int, left: Float, right: Float, bottom: Float, z: Float): Float {
        if (classId !in 1..5) return Float.NaN
        val halfW = realWidthM(classId) / 2f
        val len = REAL_LENGTH_M[classId]
        return when {
            left > 0.5f ->
                if (right < 1f - EDGE_CLIP) rayX(right, bottom, z) - halfW
                else rayX(left, bottom, z + len) + halfW
            right < 0.5f ->
                if (left > EDGE_CLIP) rayX(left, bottom, z) + halfW
                else rayX(right, bottom, z + len) - halfW
            else -> Float.NaN
        }
    }

    /** Lateral (m) sinar kolom [u] pada kedalaman [depth]; arah dari proyeksi tanah (ikut distorsi) bila bisa. */
    private fun rayX(u: Float, v: Float, depth: Float): Float {
        if (projector.normToGround(u, v, tmp) && tmp[1] > 0.5f) return tmp[0] * (depth / tmp[1])
        return ((u - 0.5f) * frameW / focalPx) * depth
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

        private const val GROUND_W = 0.7f
        private const val GROUND_FADE_START_M = 15f
        private const val GROUND_FADE_END_M = 45f

        /** Tepi kotak sejauh ini dari tepi bingkai = terpotong. */
        private const val EDGE_CLIP = 0.01f

        /** Panjang fisik tipikal (m) per kelas — untuk sudut belakang kendaraan di samping. */
        private val REAL_LENGTH_M = floatArrayOf(0.5f, 4.2f, 7f, 10f, 1.9f, 1.7f, 0.35f, 0.1f)

        fun realWidthM(classId: Int): Float =
            if (classId in REAL_WIDTH_M.indices) REAL_WIDTH_M[classId] else 0f
    }
}
