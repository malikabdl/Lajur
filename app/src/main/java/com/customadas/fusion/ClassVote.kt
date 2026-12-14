package com.customadas.fusion

/**
 * v1.21: kelas yang DITAMPILKAN per track = pemungutan suara berbobot keyakinan dengan peluruhan + hysteresis,
 * bukan kelas deteksi terakhir.
 *
 * Uji jalan 12 Des 2026: 680 track mobil sempat berubah jadi truk/bus (keyakinan median truk/bus hanya 0,40) — YOLO
 * sering salah kelas saat kendaraan dekat, terpotong bingkai, atau tampak dari samping. Akibatnya bentuk 3D melompat
 * mobil ↔ truk ↔ bus. Suara truk/bus diberi bobot lebih kecil ([BIG_WEIGHT]) karena paling sering salah.
 *
 * Bebas alokasi setelah dibuat; dipanggil dari satu thread (PerceptionFusion).
 */
class ClassVote(maxTracks: Int, private val nClasses: Int = 8) {
    private val score = FloatArray(maxTracks * nClasses)
    private val shown = IntArray(maxTracks)

    /** Track baru: kelas awal = deteksi pertama. */
    fun reset(t: Int, cls: Int, conf: Float, weight: Float = 1f): Int {
        val o = t * nClasses
        for (c in 0 until nClasses) score[o + c] = 0f
        if (cls in 0 until nClasses) score[o + cls] = vote(cls, conf, weight)
        shown[t] = cls
        return cls
    }

    /** Tambah satu deteksi; kembalikan kelas yang ditampilkan. [weight] < 1 untuk sumber lemah (mis. FCW vendor). */
    fun add(t: Int, cls: Int, conf: Float, weight: Float = 1f): Int {
        if (cls !in 0 until nClasses) return shown[t]
        val o = t * nClasses
        for (c in 0 until nClasses) score[o + c] *= DECAY
        score[o + cls] += vote(cls, conf, weight)
        var best = 0
        for (c in 1 until nClasses) if (score[o + c] > score[o + best]) best = c
        val cur = shown[t]
        if (cur !in 0 until nClasses || (best != cur && score[o + best] > score[o + cur] * SWITCH_RATIO + MIN_MARGIN)) {
            shown[t] = best
        }
        return shown[t]
    }

    fun shown(t: Int): Int = shown[t]

    companion object {
        /** Peluruhan per deteksi: ±7 deteksi terakhir berpengaruh (≈ 1 s pada YOLO 7–12 fps). */
        const val DECAY = 0.85f
        /** Kelas baru harus unggul 1,5× + margin untuk menggantikan kelas yang tampil. */
        const val SWITCH_RATIO = 1.5f
        const val MIN_MARGIN = 0.3f
        /** Bobot suara truk (2) & bus (3): kelas yang paling sering salah pada mobil dekat/terpotong. */
        const val BIG_WEIGHT = 0.6f

        fun vote(cls: Int, conf: Float, weight: Float): Float =
            conf.coerceIn(0.05f, 1f) * weight * (if (cls == 2 || cls == 3) BIG_WEIGHT else 1f)
    }
}
