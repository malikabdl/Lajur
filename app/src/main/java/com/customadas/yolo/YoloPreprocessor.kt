package com.customadas.yolo

import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Konversi frame I420 (YUV420 planar) -> tensor RGB letterbox W x H untuk YOLO,
 * langsung ke ByteBuffer input TFLite. TANPA alokasi per frame: peta sampling
 * (nearest-neighbor) dan LUT kuantisasi dihitung sekali saat [configure].
 *
 * Letterbox: gambar 1280x720 diskalakan ke W x (720*W/1280), ditaruh di tengah
 * vertikal, sisa diisi abu-abu 114 (konvensi Ultralytics). Input persegi (416x416, 44% padding) atau
 * persegi panjang (v0.8: 256x416 / 384x640, padding ~9-6%). Skala selalu mengikuti LEBAR; input yang lebih
 * pendek dari konten 16:9 akan memotong atas/bawah (tidak dipakai model kita).
 *
 * Dua jalur dengan hasil BIT-EXACT sama:
 *  - NEON  : native-bridge.cpp (Fase 2) — dipakai bila library ada DAN self-test lulus
 *  - KOTLIN: fallback (dan referensi self-test)
 * Rumus warna (BT.601 fixed-point x1024) & LUT 256 entri dipakai bersama keduanya.
 */
class YoloPreprocessor {

    enum class InputType { FLOAT32, UINT8, INT8 }

    /** Lebar input model (piksel). */
    var width = 416
        private set
    /** Tinggi input model (piksel). */
    var height = 416
        private set
    var padTop = 0
        private set
    var contentH = 0
        private set
    var scale = 1f          // input/frame
        private set
    /** "NEON" atau "KOTLIN" — jalur yang aktif setelah [configure]. */
    var backendName = "KOTLIN"
        private set

    private var srcW = 1280
    private var srcH = 720

    private var xMap = IntArray(0)   // kolom sumber per kolom tujuan
    private var yMap = IntArray(0)   // baris sumber per baris tujuan (-1 = padding)

    private var type = InputType.FLOAT32
    /** Nilai 0..255 -> float input (FLOAT32). */
    private val lutF = FloatArray(256)
    /** Nilai 0..255 -> byte terkuantisasi (UINT8/INT8). */
    private val lutQ = ByteArray(256)
    private var useNative = false

    fun configure(
        inputW: Int, inputH: Int, frameW: Int, frameH: Int,
        inputType: InputType, quantScale: Float, quantZero: Int,
        allowNative: Boolean = true
    ) {
        width = inputW
        height = inputH
        srcW = frameW
        srcH = frameH
        type = inputType
        val qScale = if (quantScale > 0f) quantScale else 1f / 255f
        for (v in 0..255) {
            lutF[v] = v * INV_255
            val q = (v * INV_255 / qScale + quantZero + 0.5f).toInt()
            lutQ[v] = when (inputType) {
                InputType.INT8 -> q.coerceIn(-128, 127).toByte()
                else -> q.coerceIn(0, 255).toByte()
            }
        }
        scale = inputW.toFloat() / frameW
        contentH = (frameH * scale).toInt().coerceAtMost(inputH)
        padTop = (inputH - contentH) / 2
        xMap = IntArray(inputW) { x -> ((x + 0.5f) / scale).toInt().coerceIn(0, frameW - 1) }
        yMap = IntArray(inputH) { y ->
            val cy = y - padTop
            if (cy < 0 || cy >= contentH) -1 else ((cy + 0.5f) / scale).toInt().coerceIn(0, frameH - 1)
        }
        useNative = allowNative && NativeBridge.available && selfTestNative()
        backendName = if (useNative) "NEON" else "KOTLIN"
        Log.i(TAG, "Preprocess ${inputW}x$inputH (padTop=$padTop) $inputType backend=$backendName")
    }

    /** Isi [out] (posisi diabaikan; tulis absolut) dari frame I420. */
    fun fill(i420: ByteArray, out: ByteBuffer) {
        if (useNative) {
            val rc = NativeBridge.i420ToRgbLetterbox(
                i420, srcW, srcH, xMap, yMap, width, height, out, type.ordinal,
                if (type == InputType.FLOAT32) lutF else null,
                if (type == InputType.FLOAT32) null else lutQ
            )
            if (rc == 0) return
            Log.e(TAG, "native preprocess gagal rc=$rc -> fallback KOTLIN")
            useNative = false
            backendName = "KOTLIN"
        }
        fillKotlin(i420, out)
    }

    /** Jalur referensi Kotlin (juga dipakai unit test). */
    fun fillKotlin(i420: ByteArray, out: ByteBuffer) {
        val w = srcW
        val ySize = w * srcH
        val uvW = w / 2
        val uOff = ySize
        val vOff = ySize + ySize / 4
        val dw = width
        val f32 = type == InputType.FLOAT32
        val bpp = if (f32) 4 else 1
        var idx = 0
        for (y in 0 until height) {
            val sy = yMap[y]
            if (sy < 0) {
                for (x in 0 until dw) {
                    put(out, idx, PAD, f32); put(out, idx + bpp, PAD, f32); put(out, idx + 2 * bpp, PAD, f32)
                    idx += 3 * bpp
                }
                continue
            }
            val yRow = sy * w
            val uvRow = (sy shr 1) * uvW
            for (x in 0 until dw) {
                val sx = xMap[x]
                val yy = (i420[yRow + sx].toInt() and 0xFF) - 16
                val uvIdx = uvRow + (sx shr 1)
                val u = (i420[uOff + uvIdx].toInt() and 0xFF) - 128
                val v = (i420[vOff + uvIdx].toInt() and 0xFF) - 128
                // BT.601 limited range, fixed-point (x1024) — sama dengan native-bridge.cpp
                val c = if (yy < 0) 0 else 1192 * yy
                var r = (c + 1634 * v) shr 10
                var g = (c - 833 * v - 400 * u) shr 10
                var b = (c + 2066 * u) shr 10
                if (r < 0) r = 0 else if (r > 255) r = 255
                if (g < 0) g = 0 else if (g > 255) g = 255
                if (b < 0) b = 0 else if (b > 255) b = 255
                put(out, idx, r, f32); put(out, idx + bpp, g, f32); put(out, idx + 2 * bpp, b, f32)
                idx += 3 * bpp
            }
        }
    }

    @Suppress("NOTHING_TO_INLINE")
    private inline fun put(out: ByteBuffer, byteIndex: Int, v255: Int, f32: Boolean) {
        if (f32) out.putFloat(byteIndex, lutF[v255]) else out.put(byteIndex, lutQ[v255])
    }

    /**
     * Bandingkan native vs Kotlin pada frame sintetis (gradien + noise, mencakup
     * semua nilai YUV ekstrem). Dipanggil sekali saat configure — alokasi di sini OK.
     */
    private fun selfTestNative(): Boolean {
        return try {
            val frame = syntheticFrame(srcW, srcH)
            val bytes = width * height * 3 * (if (type == InputType.FLOAT32) 4 else 1)
            val a = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
            val b = ByteBuffer.allocateDirect(bytes).order(ByteOrder.nativeOrder())
            fillKotlin(frame, a)
            val t0 = System.nanoTime()
            val rc = NativeBridge.i420ToRgbLetterbox(
                frame, srcW, srcH, xMap, yMap, width, height, b, type.ordinal,
                if (type == InputType.FLOAT32) lutF else null,
                if (type == InputType.FLOAT32) null else lutQ
            )
            val nativeMs = (System.nanoTime() - t0) / 1e6
            if (rc != 0) {
                Log.w(TAG, "self-test native rc=$rc")
                return false
            }
            var diff = 0
            for (i in 0 until bytes) if (a.get(i) != b.get(i)) diff++
            Log.i(TAG, "self-test native: beda=$diff/$bytes byte, native=%.2f ms".format(nativeMs))
            diff == 0
        } catch (t: Throwable) {
            Log.w(TAG, "self-test native gagal: $t")
            false
        }
    }

    companion object {
        private const val TAG = "YoloPreprocessor"
        private const val INV_255 = 1f / 255f
        private const val PAD = 114

        /** Frame I420 deterministik: gradien + LCG noise (mencakup 0..255 di semua plane). */
        fun syntheticFrame(w: Int, h: Int): ByteArray {
            val f = ByteArray(w * h * 3 / 2)
            var seed = 12345
            for (i in f.indices) {
                seed = seed * 1103515245 + 12345
                val noise = (seed ushr 16) and 0x3F
                f[i] = ((i * 7 + noise) and 0xFF).toByte()
            }
            return f
        }
    }
}
