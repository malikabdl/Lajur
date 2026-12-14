package com.customadas.fusion

import kotlin.math.abs

/**
 * v1.21: penyaring deteksi YOLO sebelum tracking (murni, tanpa alokasi).
 *
 * Uji jalan 12 Des 2026: kap/dasbor mobil sendiri terbaca "car" (p 0,26–0,42) dengan kotak yang menutup seluruh
 * bagian bawah gambar (bawah 0,95–0,98, lebar > 0,5, tepat di tengah) → jarak 1,5 m di lajur ego → REM! palsu
 * (252 frame / 22 kejadian). Pengendara motor juga terdeteksi dua kali (person + motorcycle).
 */
object DetectionFilter {

    const val HOOD_MIN_BOTTOM = 0.90f
    const val HOOD_MIN_WIDTH = 0.5f
    const val HOOD_MAX_CENTER_OFF = 0.2f
    /** Kotak motor/sepeda diperlebar sekian (pecahan lebarnya) saat mencari pengendaranya. */
    const val RIDER_EXPAND = 0.10f

    /**
     * Kotak (koordinat 0..1) = kap/dasbor mobil sendiri?
     * @param hoodY garis kap dari kalibrasi (1 = tidak diatur): kotak yang seluruhnya di bawahnya juga dibuang.
     */
    fun isHood(left: Float, top: Float, right: Float, bottom: Float, hoodY: Float): Boolean {
        if (hoodY < 1f && top >= hoodY) return true
        return bottom > HOOD_MIN_BOTTOM && right - left > HOOD_MIN_WIDTH &&
            abs((left + right) / 2f - 0.5f) < HOOD_MAX_CENTER_OFF
    }

    /** Bawah kotak untuk estimasi jarak: dijepit ke garis kap (bawah objek tak terlihat di balik kap). */
    fun visibleBottom(bottom: Float, hoodY: Float): Float = if (hoodY < 1f && bottom > hoodY) hoodY else bottom

    /** Orang (kotak p*) adalah pengendara kendaraan roda dua (kotak v*): pusat-bawahnya di dalam kotak kendaraan. */
    fun isRider(
        pl: Float, pt: Float, pr: Float, pb: Float,
        vl: Float, vt: Float, vr: Float, vb: Float
    ): Boolean {
        val ex = (vr - vl) * RIDER_EXPAND
        val cx = (pl + pr) / 2f
        val h = vb - vt
        return cx >= vl - ex && cx <= vr + ex && pb >= vt && pb <= vb + h * RIDER_EXPAND && pt <= vb
    }

    fun isTwoWheeler(cls: Int) = cls == 4 || cls == 5

    /** Mobil/truk/bus: NMS YOLO per kelas meloloskan kotak ganda satu kendaraan dengan kelas berbeda. */
    fun isFourWheeler(cls: Int) = cls == 1 || cls == 2 || cls == 3

    /**
     * v1.21: kotak kendaraan [a] adalah duplikat kotak [b] (kelas beda, kendaraan sama) → buang [a] bila [b] lebih yakin.
     * Uji jalan 12 Des: 969 frame berisi mobil+truk / truk+bus dengan IoU > 0,6 (sampai 0,98) → dua model 3D bertumpuk.
     * Seri keyakinan: indeks lebih kecil menang ([aFirst] = a lebih dulu di daftar).
     */
    fun isDuplicateVehicle(aConf: Float, bConf: Float, aFirst: Boolean, iou: Float): Boolean =
        iou > DUP_IOU && (bConf > aConf || (bConf == aConf && !aFirst))

    const val DUP_IOU = 0.6f
}
