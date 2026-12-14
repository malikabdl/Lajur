package com.customadas.assist

import com.customadas.map.KindPoints
import kotlin.math.sqrt

/**
 * v1.21: lampu lalu lintas OSM (`highway=traffic_signals`, cache Overpass yang sama) sebagai saksi kedua untuk deteksi
 * kamera. Uji jalan 12 Des: ±85 % "lampu" YOLO palsu (tiang, rambu, papan, langit); fitur warna lampu bisa membaca rambu
 * kuning/merah sebagai lampu. Murni (diuji JVM).
 *
 * Jarak: NaN = tidak ada data peta (tidak menahan apa pun — lampu yang belum dipetakan tetap berfungsi seperti dulu);
 * +∞ = data peta ada tetapi tidak ada lampu OSM di dekat; selain itu jarak (m).
 */
object OsmSignal {
    /** Saat melaju: lampu di depan sampai sejauh ini (m), samping ≤ [LATERAL_M]. */
    const val AHEAD_M = 200f
    const val LATERAL_M = 40f
    /** Saat berhenti / tanpa arah: lampu dalam radius ini (m) ke segala arah (mobil di garis henti). */
    const val NEAR_M = 80f
    /** Pengumuman lampu (hijau / merah / merah lama) hanya bila lampu OSM ≤ ini — atau tanpa data peta. */
    const val CONFIRM_M = 100f
    const val MIN_AGE_NS = 400_000_000L
    /** Tanpa lampu OSM di dekat: lampu kamera harus bertahan jauh lebih lama sebelum digambar. */
    const val UNMAPPED_MIN_AGE_NS = 2_000_000_000L

    fun nearest(
        kp: KindPoints?, x: Float, y: Float, headingDeg: Float, moving: Boolean, out: FloatArray
    ): Float {
        if (kp == null) return Float.NaN
        if (moving) {
            val i = SpeedCameraMatcher.ahead(kp.x, kp.y, kp.count, x, y, headingDeg, out, AHEAD_M, LATERAL_M)
            return if (i >= 0) out[0] else Float.POSITIVE_INFINITY
        }
        var best = Float.POSITIVE_INFINITY
        for (i in 0 until kp.count) {
            val dx = kp.x[i] - x; val dy = kp.y[i] - y
            val d = sqrt(dx * dx + dy * dy)
            if (d <= NEAR_M && d < best) best = d
        }
        return best
    }

    /** Boleh mengumumkan warna lampu? Tanpa data peta = ya (perilaku lama). */
    fun confirms(distM: Float): Boolean = distM.isNaN() || distM <= CONFIRM_M

    /** Umur minimum track lampu kamera sebelum ditampilkan. */
    fun lightMinAgeNs(distM: Float): Long =
        if (distM.isNaN() || distM <= AHEAD_M) MIN_AGE_NS else UNMAPPED_MIN_AGE_NS
}
