package com.customadas.assist

/**
 * v1.7: apakah lampu mobil dianggap menyala (untuk tampilan 3D: sorot lampu di jalan, lampu belakang menyala).
 * Head unit tidak membaca saklar lampu mobil, jadi mode OTOMATIS menebak: malam (terbit/terbenam) ATAU gambar
 * dashcam gelap (terowongan, parkiran bawah tanah, mendung pekat). Gelap dengan hysteresis: rata-rata kecerahan
 * < [DARK_LUMA] selama [DARK_HOLD_MS] → nyala; > [BRIGHT_LUMA] selama [BRIGHT_HOLD_MS] → padam. Murni (diuji JVM).
 */
class Headlights {
    private var camDark = false
    private var sinceMs = -1L

    /** [luma] = rata-rata kecerahan Y 0..255 (NaN = tidak ada gambar kamera, mis. DEMO). [inTunnel] = nyala instan 0 ms. */
    fun update(nowMs: Long, mode: Int, night: Boolean, luma: Float, inTunnel: Boolean = false): Boolean {
        if (luma.isNaN()) { camDark = false; sinceMs = -1L }
        else {
            val wantChange = if (camDark) luma > BRIGHT_LUMA else luma < DARK_LUMA
            if (!wantChange) sinceMs = -1L
            else {
                if (sinceMs < 0L) sinceMs = nowMs
                if (nowMs - sinceMs >= (if (camDark) BRIGHT_HOLD_MS else DARK_HOLD_MS)) { camDark = !camDark; sinceMs = -1L }
            }
        }
        return when (mode) {
            MODE_ON -> true
            MODE_OFF -> false
            else -> night || inTunnel || camDark
        }
    }

    companion object {
        const val MODE_AUTO = 0
        const val MODE_ON = 1
        const val MODE_OFF = 2
        const val DARK_LUMA = 55f
        const val BRIGHT_LUMA = 85f
        const val DARK_HOLD_MS = 2_000L
        const val BRIGHT_HOLD_MS = 5_000L

        /** Rata-rata kecerahan bidang Y frame I420 [w]×[h], sampel grid 40×24 (tanpa alokasi). */
        fun meanLuma(frame: ByteArray, w: Int, h: Int): Float {
            var sum = 0L; var n = 0
            val sx = w / 40; val sy = h / 24
            var y = sy / 2
            while (y < h) {
                var x = sx / 2
                val row = y * w
                while (x < w) { sum += frame[row + x].toInt() and 0xFF; n++; x += sx }
                y += sy
            }
            return if (n == 0) Float.NaN else sum.toFloat() / n
        }
    }
}
