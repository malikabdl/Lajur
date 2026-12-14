package com.customadas.util

import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * v1.20.2: Software Auto Night Boost (Shadow-Lift + Highlight Roll-Off via 256-byte LUT).
 *
 * Berjalan pada kanal kecerahan `Y` (I420) di thread background `DashcamRecorder` & `EventRecorder`:
 * - Zero-allocation (`1` lookup array per piksel, ±1 ms untuk 1280×720 di Unisoc UIS7862).
 * - Mengangkat area bayangan gelap malam hari (`Y = 30..110`) hingga ±1,8× lebih terang.
 * - Menahan area terang (`Y > 185`) agar sorot lampu depan mobil lawan tidak pecah putih (overexposed).
 * - Kanal warna `U/V` tidak diubah → warna tetap natural tanpa pergeseran tint.
 */
object NightBoostLut {
    /**
     * Ambang kecerahan rata-rata frame agar Night Boost aktif otomatis. Skala SAMA dengan
     * `AdasPipeline.frameLuma` / [com.customadas.assist.Headlights.meanLuma]: rata-rata Y **0..255**
     * (≈ 0,36 × 255). Lebih tinggi dari `Headlights.DARK_LUMA` (55) → senja/hujan gelap juga terangkat.
     */
    const val DARK_LUMA_THRESHOLD = 92f

    /** LUT 256-byte pra-hitung (0..255). Murni (diuji JVM). */
    val DEFAULT_LUT: ByteArray = buildLut(gamma = 0.65, toe = 14)

    fun buildLut(gamma: Double = 0.65, toe: Int = 14): ByteArray {
        val lut = ByteArray(256)
        for (i in 0..255) {
            val out = if (i <= toe) {
                // Toe lembut: jaga level hitam dasar agar noise gelap pekat tidak ikut terangkat berlebihan
                (i * 1.15).roundToInt().coerceIn(0, 255)
            } else {
                val n = i / 255.0
                val lifted = n.pow(gamma)
                // Highlight roll-off lembut di atas 0.72 (~Y=184) supaya sorot lampu tidak pecah
                val blended = if (n > 0.72) {
                    val t = ((n - 0.72) / 0.28).coerceIn(0.0, 1.0)
                    lifted * (1.0 - t * 0.65) + n * (t * 0.65)
                } else {
                    lifted
                }
                (blended * 255.0).roundToInt().coerceIn(0, 255)
            }
            // Jamin selalu monotonik tidak turun
            val prev = if (i > 0) (lut[i - 1].toInt() and 0xFF) else 0
            lut[i] = maxOf(out, prev).coerceIn(0, 255).toByte()
        }
        return lut
    }

    /** Aktif otomatis bila rata-rata Y kamera (0..255) < [DARK_LUMA_THRESHOLD], atau saat malam jika luma belum tersedia. */
    fun shouldBoost(frameLuma: Float, isNightClock: Boolean): Boolean =
        if (!frameLuma.isNaN()) frameLuma < DARK_LUMA_THRESHOLD else isNightClock

    /** Terapkan LUT langsung pada bidang `Y` I420 secara in-place (zero-alloc). */
    fun applyToYPlane(i420: ByteArray, ySize: Int, lut: ByteArray = DEFAULT_LUT) {
        val n = minOf(ySize, i420.size)
        for (i in 0 until n) {
            i420[i] = lut[i420[i].toInt() and 0xFF]
        }
    }
}
