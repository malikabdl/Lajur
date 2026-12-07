package com.customadas.yolo

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Jalur LUT harus identik dengan rumus kuantisasi lama (per piksel). */
class YoloPreprocessorTest {

    private fun reference(v: Int, type: YoloPreprocessor.InputType, s: Float, z: Int): Float = when (type) {
        YoloPreprocessor.InputType.FLOAT32 -> v * (1f / 255f)
        YoloPreprocessor.InputType.UINT8 -> ((v * (1f / 255f) / s + z + 0.5f).toInt().coerceIn(0, 255)).toByte().toFloat()
        YoloPreprocessor.InputType.INT8 -> ((v * (1f / 255f) / s + z + 0.5f).toInt().coerceIn(-128, 127)).toByte().toFloat()
    }

    private fun rgb(i420: ByteArray, sx: Int, sy: Int): IntArray {
        val w = 1280; val ySize = w * 720
        val yy = (i420[sy * w + sx].toInt() and 0xFF) - 16
        val uvIdx = (sy shr 1) * (w / 2) + (sx shr 1)
        val u = (i420[ySize + uvIdx].toInt() and 0xFF) - 128
        val v = (i420[ySize + ySize / 4 + uvIdx].toInt() and 0xFF) - 128
        val c = if (yy < 0) 0 else 1192 * yy
        return intArrayOf((c + 1634 * v) shr 10, (c - 833 * v - 400 * u) shr 10, (c + 2066 * u) shr 10)
            .map { it.coerceIn(0, 255) }.toIntArray()
    }

    @Test
    fun lutPath_matchesReferenceFormula() {
        // persegi (lama) dan persegi panjang (v0.8, rasio sama dengan 256x416)
        for ((w, h) in listOf(96 to 96, 96 to 64)) checkShape(w, h)
    }

    @Test
    fun rectInput_hasLittlePadding() {
        val pre = YoloPreprocessor()
        pre.configure(416, 256, 1280, 720, YoloPreprocessor.InputType.FLOAT32, 0f, 0, allowNative = false)
        assertEquals(233, pre.contentH)          // (720·0,325).toInt() — sama dengan jalur persegi
        assertEquals(11, pre.padTop)
        val sq = YoloPreprocessor()
        sq.configure(416, 416, 1280, 720, YoloPreprocessor.InputType.FLOAT32, 0f, 0, allowNative = false)
        assertEquals(233, sq.contentH)          // konten sama persis, hanya padding yang dibuang
        assertEquals(91, sq.padTop)
    }

    private fun checkShape(w: Int, h: Int) {
        val frame = YoloPreprocessor.syntheticFrame(1280, 720)
        val cases = listOf(
            Triple(YoloPreprocessor.InputType.FLOAT32, 0f, 0),
            Triple(YoloPreprocessor.InputType.INT8, 1f / 255f, -128),
            Triple(YoloPreprocessor.InputType.UINT8, 1f / 255f, 0)
        )
        for ((type, s, z) in cases) {
            val pre = YoloPreprocessor()
            pre.configure(w, h, 1280, 720, type, s, z, allowNative = false)
            val bpp = if (type == YoloPreprocessor.InputType.FLOAT32) 4 else 1
            val out = ByteBuffer.allocateDirect(w * h * 3 * bpp).order(ByteOrder.nativeOrder())
            pre.fillKotlin(frame, out)
            val sc = w.toFloat() / 1280f
            for (y in 0 until h) for (x in 0 until w) {
                val cy = y - pre.padTop
                val expected = if (cy < 0 || cy >= pre.contentH) intArrayOf(114, 114, 114) else
                    rgb(frame, ((x + 0.5f) / sc).toInt().coerceIn(0, 1279), ((cy + 0.5f) / sc).toInt().coerceIn(0, 719))
                for (ch in 0 until 3) {
                    val idx = ((y * w + x) * 3 + ch) * bpp
                    val got = if (bpp == 4) out.getFloat(idx) else out.get(idx).toFloat()
                    assertEquals("${w}x$h $type ($x,$y,$ch)", reference(expected[ch], type, if (s > 0f) s else 1f / 255f, z), got, 0f)
                }
            }
        }
    }
}
