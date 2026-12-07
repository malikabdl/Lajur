package com.customadas.render

/**
 * v1.6.1: tingkat detail objek menurut jarak dari ego. Dekat = sudut tumpul ([RoundedBoxMesh], 216 verteks per bagian),
 * jauh = kubus 24 verteks (di layar kecil, lengkung tak terlihat). Hysteresis 23/27 m → tidak berkedip bentuk saat
 * jarak objek bergoyang di sekitar batas. Murni (diuji JVM).
 */
object ObjectLod {
    const val NEAR_M = 23f
    const val FAR_M = 27f

    /** Status jauh baru dari status sebelumnya dan jarak horizontal [distM] (meter). */
    fun far(wasFar: Boolean, distM: Float): Boolean = if (wasFar) distM > NEAR_M else distM > FAR_M
}
