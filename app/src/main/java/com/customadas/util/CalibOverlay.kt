package com.customadas.util

/**
 * v1.10: garis bantu kalibrasi di atas gambar dashcam (Pengaturan → Kalibrasi kamera): horizon, garis jarak
 * 5/10/15/20/30 m, dan tepi lajur ego — semuanya dari [Calibration] DRAFT lewat [GroundProjector.groundToPixel],
 * jadi menggeser slider (tinggi, horizon, HFOV, offset, lebar lajur) langsung terlihat di gambar kamera.
 * Juga thumbnail I420 → ARGB setengah resolusi untuk pratinjau (tanpa alokasi; buffer milik pemanggil).
 *
 * Murni (diuji JVM). Koordinat keluaran ternormalisasi 0..1 terhadap frame.
 */
object CalibOverlay {

    val RUNG_M = floatArrayOf(5f, 10f, 15f, 20f, 30f)
    /** Sampel sepanjang tepi lajur (m) untuk polyline (melengkung bila ada distorsi). */
    val LANE_SAMPLES_M = floatArrayOf(3f, 4f, 5f, 6.5f, 8f, 10f, 13f, 16f, 20f, 25f, 32f, 40f, 55f, 80f)

    class Lines(
        /** Baris horizon (0..1) atau NaN bila di luar akal. */
        val horizonY: Float,
        /** Per garis jarak: [yKiri, xKiri, xKanan] — y sama di kiri/kanan tanpa distorsi. NaN = tak terlihat. */
        val rungY: FloatArray,
        val rungXL: FloatArray,
        val rungXR: FloatArray,
        /** Tepi lajur kiri/kanan: x,y bergantian, NaN untuk titik tak terlihat. */
        val laneL: FloatArray,
        val laneR: FloatArray
    )

    fun lines(cal: Calibration, laneWidthM: Float = cal.laneWidthM): Lines {
        val p = GroundProjector().also { it.configure(cal) }
        val out = FloatArray(2)
        val w = cal.frameWidth.toFloat()
        val h = cal.frameHeight.toFloat()
        val half = laneWidthM / 2f

        val horizon = if (p.groundToPixel(0f, 2000f, out)) out[1] / h else Float.NaN

        val n = RUNG_M.size
        val ry = FloatArray(n); val rl = FloatArray(n); val rr = FloatArray(n)
        for (i in 0 until n) {
            val d = RUNG_M[i]
            val okL = p.groundToPixel(-half, d, out)
            val yl = out[1] / h; val xl = out[0] / w
            val okR = p.groundToPixel(half, d, out)
            ry[i] = if (okL && okR) (yl + out[1] / h) / 2f else Float.NaN
            rl[i] = if (okL) xl else Float.NaN
            rr[i] = if (okR) out[0] / w else Float.NaN
        }
        return Lines(horizon, ry, rl, rr, edge(p, -half, w, h, out), edge(p, half, w, h, out))
    }

    private fun edge(p: GroundProjector, x: Float, w: Float, h: Float, out: FloatArray): FloatArray {
        val s = LANE_SAMPLES_M
        val r = FloatArray(s.size * 2)
        for (i in s.indices) {
            if (p.groundToPixel(x, s[i], out)) { r[2 * i] = out[0] / w; r[2 * i + 1] = out[1] / h }
            else { r[2 * i] = Float.NaN; r[2 * i + 1] = Float.NaN }
        }
        return r
    }

    /**
     * I420 [w]×[h] → ARGB (w/2)×(h/2) (ambil Y tiap 2 piksel; U/V plane sudah setengah resolusi).
     * Matriks BT.601 full-range (sama dengan JFIF / ReplaySource). [dst] minimal (w/2)·(h/2).
     */
    fun i420ToArgbHalf(src: ByteArray, w: Int, h: Int, dst: IntArray) {
        val hw = w / 2
        val hh = h / 2
        val uOff = w * h
        val vOff = uOff + hw * hh
        var o = 0
        for (y in 0 until hh) {
            val yRow = (2 * y) * w
            val cRow = y * hw
            for (x in 0 until hw) {
                val yy = src[yRow + 2 * x].toInt() and 0xFF
                val u = (src[uOff + cRow + x].toInt() and 0xFF) - 128
                val v = (src[vOff + cRow + x].toInt() and 0xFF) - 128
                val r = clamp(yy + ((91881 * v) shr 16))
                val g = clamp(yy - ((22554 * u + 46802 * v) shr 16))
                val b = clamp(yy + ((116130 * u) shr 16))
                dst[o++] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            }
        }
    }

    private fun clamp(c: Int) = if (c < 0) 0 else if (c > 255) 255 else c
}
