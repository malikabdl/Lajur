package com.customadas.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class ReplaySourceTest {

    private fun conv(color: Int): Triple<Int, Int, Int> {
        val w = 4; val h = 2
        val dst = ByteArray(w * h * 3 / 2)
        ReplaySource.argbToI420(IntArray(w * h) { color }, dst, w, h)
        return Triple(dst[0].toInt() and 0xFF, dst[w * h].toInt() and 0xFF, dst[w * h + 2].toInt() and 0xFF)
    }

    @Test
    fun grayIsNeutral() {
        assertEquals(Triple(128, 128, 128), conv(0xFF808080.toInt()))
        assertEquals(Triple(0, 128, 128), conv(0xFF000000.toInt()))
        assertEquals(Triple(255, 128, 128), conv(0xFFFFFFFF.toInt()))
    }

    @Test
    fun primaries_matchJfif() {
        // JFIF: merah -> Y 76, Cb 85, Cr 255 ; biru -> Y 29, Cb 255, Cr 107
        assertEquals(Triple(76, 85, 255), conv(0xFFFF0000.toInt()))
        assertEquals(Triple(29, 255, 107), conv(0xFF0000FF.toInt()))
    }

    /** I420 -> RGB (JFIF) -> I420 harus kembali ~identik (selisih pembulatan <= 2). */
    @Test
    fun roundTrip_withJpegDecoderMatrix() {
        val w = 8; val h = 8
        // nilai dalam gamut RGB (Y 60..195, kroma ±20) agar tidak ada clipping
        val src = ByteArray(w * h * 3 / 2) { i ->
            if (i < w * h) ((i * 37 + 11) % 136 + 60).toByte() else (128 + (i * 13) % 41 - 20).toByte()
        }
        // kroma seragam per blok sudah dijamin (1 nilai per 2x2)
        val argb = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val Y = src[y * w + x].toInt() and 0xFF
            val cb = (src[w * h + (y / 2) * (w / 2) + x / 2].toInt() and 0xFF) - 128
            val cr = (src[w * h + w * h / 4 + (y / 2) * (w / 2) + x / 2].toInt() and 0xFF) - 128
            val r = (Y + 1.402 * cr).toInt().coerceIn(0, 255)
            val g = (Y - 0.344136 * cb - 0.714136 * cr).toInt().coerceIn(0, 255)
            val b = (Y + 1.772 * cb).toInt().coerceIn(0, 255)
            argb[y * w + x] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val back = ByteArray(src.size)
        ReplaySource.argbToI420(argb, back, w, h)
        var maxY = 0
        for (i in 0 until w * h) maxY = maxOf(maxY, kotlin.math.abs((src[i].toInt() and 0xFF) - (back[i].toInt() and 0xFF)))
        assert(maxY <= 2) { "maxY=$maxY" }
    }
}
