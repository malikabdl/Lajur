package com.customadas.assist

import com.customadas.yolo.Detection

/**
 * Lampu lalu lintas (v1.9, murni & diuji JVM).
 *
 * [TrafficLightColor] membaca warna lampu yang menyala dari potongan frame I420 di dalam kotak deteksi YOLO
 * kelas `traffic_light`. Hanya piksel terang (lampu menyala) yang dihitung; warna dari kroma (Cb/Cr):
 *  - merah   : Cr tinggi, Cb tidak rendah sekali
 *  - kuning  : Cr tinggi + Cb rendah (oranye/amber)
 *  - hijau   : Cr rendah (LED hijau-kebiruan)
 * Tanpa alokasi; dipanggil di thread YoloWorker sesudah inferensi.
 *
 * [TrafficLightMonitor] memutuskan kapan mengumumkan:
 *  - "Lampu sudah hijau": mobil berhenti ≥ [TrafficLightMonitor.STOP_ARM_MS], selama berhenti terlihat MERAH stabil,
 *    lalu HIJAU stabil → sekali per berhenti.
 *  - "Lampu merah di depan" (eksperimental, opsi): melaju ≥ [TrafficLightMonitor.RED_MIN_KMH], lampu cukup dekat
 *    (kotak tinggi ≥ [TrafficLightMonitor.RED_MIN_HEIGHT]) dan MERAH stabil → sekali sampai lampu hilang / mobil pelan.
 */
object TrafficLightColor {
    const val NONE = 0
    const val RED = 1
    const val YELLOW = 2
    const val GREEN = 3

    const val CLASS_ID = 6
    const val MIN_CONF = 0.35f
    const val MIN_HEIGHT = 0.012f

    /** Ambang kecerahan piksel lampu menyala. */
    const val BRIGHT_Y = 130
    /** Minimal piksel berwarna (resolusi kroma) agar warna dipercaya. */
    const val MIN_PIXELS = 3

    /**
     * Pilih lampu yang paling relevan: kelas lampu lalu lintas, cukup yakin, tidak di pinggir jauh, terbesar.
     * @return indeks di [dets] atau −1.
     */
    fun pick(dets: List<Detection>): Int {
        var best = -1
        var bestArea = 0f
        for (i in dets.indices) {
            val d = dets[i]
            if (d.classId != CLASS_ID || d.confidence < MIN_CONF) continue
            val b = d.bbox
            if (b.height() < MIN_HEIGHT) continue
            val cx = b.centerX()
            if (cx < 0.15f || cx > 0.85f || b.centerY() > 0.65f) continue
            val area = b.width() * b.height()
            if (area > bestArea) { bestArea = area; best = i }
        }
        return best
    }

    /**
     * Warna lampu menyala di kotak (koordinat ternormalisasi 0..1) pada frame I420 [w]×[h].
     * @return [NONE], [RED], [YELLOW] atau [GREEN].
     */
    fun classify(i420: ByteArray, w: Int, h: Int, left: Float, top: Float, right: Float, bottom: Float): Int {
        val cw = w / 2; val ch = h / 2
        val x0 = (left * cw).toInt().coerceIn(0, cw - 1)
        val x1 = (right * cw).toInt().coerceIn(x0 + 1, cw)
        val y0 = (top * ch).toInt().coerceIn(0, ch - 1)
        val y1 = (bottom * ch).toInt().coerceIn(y0 + 1, ch)
        val uBase = w * h
        val vBase = uBase + cw * ch
        var red = 0; var yellow = 0; var green = 0
        for (cy in y0 until y1) {
            val yRow = (cy * 2) * w
            val cRow = cy * cw
            for (cx in x0 until x1) {
                val yv = i420[yRow + cx * 2].toInt() and 0xFF
                if (yv < BRIGHT_Y) continue
                val cb = i420[uBase + cRow + cx].toInt() and 0xFF
                val cr = i420[vBase + cRow + cx].toInt() and 0xFF
                when {
                    cr >= 150 && cb < 105 && cr < 190 -> yellow++
                    cr >= 150 && cb < 150 -> red++
                    cr <= 116 && cb >= 110 -> green++
                }
            }
        }
        val total = red + yellow + green
        if (total < MIN_PIXELS) return NONE
        val top3 = maxOf(red, yellow, green)
        if (top3 * 10 < total * 6) return NONE          // tidak ada warna dominan (≥ 60 %)
        return when (top3) { red -> RED; green -> GREEN; else -> YELLOW }
    }
}

class TrafficLightMonitor {
    enum class Alert { NONE, GREEN_GO, RED_AHEAD, LONG_RED }

    var stable = TrafficLightColor.NONE
        private set
    private var candidate = TrafficLightColor.NONE
    private var candidateSince = 0L
    private var lastSeenMs = Long.MIN_VALUE / 2

    private var stoppedSince = Long.MIN_VALUE
    private var sawRedWhileStopped = false
    private var greenFired = false
    private var redFired = false
    // v1.9.3 merah lama: sejak kapan MERAH stabil terlihat terus selama berhenti
    private var redSince = Long.MIN_VALUE
    private var redLastMs = Long.MIN_VALUE / 2
    private var longRedFired = false

    /** Lama (ms) lampu merah sudah terlihat terus selama berhenti; 0 bila tidak sedang merah. */
    fun redHeldMs(nowMs: Long): Long = if (redSince == Long.MIN_VALUE) 0L else nowMs - redSince

    fun reset() {
        stable = TrafficLightColor.NONE; candidate = TrafficLightColor.NONE
        stoppedSince = Long.MIN_VALUE; sawRedWhileStopped = false; greenFired = false; redFired = false
        lastSeenMs = Long.MIN_VALUE / 2
        redSince = Long.MIN_VALUE; redLastMs = Long.MIN_VALUE / 2; longRedFired = false
    }

    /**
     * @param color warna lampu terbaru ([TrafficLightColor.NONE] = tidak ada / basi).
     * @param height tinggi kotak lampu (pecahan frame), 0 bila tidak ada.
     * @param longRed v1.9.3: beri [Alert.LONG_RED] sekali per berhenti bila MERAH yang sama terlihat terus
     *   ≥ [LONG_RED_MS] (hilang sebentar ≤ [RED_GAP_MS], mis. tertutup truk, tidak mengulang hitungan; berganti
     *   kuning/hijau atau hilang lebih lama = lampu lain/siklus baru → mulai dari nol).
     */
    fun update(color: Int, height: Float, egoKmh: Float, redWarning: Boolean, nowMs: Long, longRed: Boolean = false): Alert {
        // ---- warna stabil ----
        if (color != TrafficLightColor.NONE) lastSeenMs = nowMs
        if (color != candidate) { candidate = color; candidateSince = nowMs }
        val hold = if (candidate == TrafficLightColor.NONE) LOST_MS else STABLE_MS
        if (candidate != stable && nowMs - candidateSince >= hold) stable = candidate

        // ---- lampu hijau saat berhenti ----
        var alert = Alert.NONE
        if (egoKmh < STOP_KMH) {
            if (stoppedSince == Long.MIN_VALUE) stoppedSince = nowMs
            if (stable == TrafficLightColor.RED) sawRedWhileStopped = true
            if (!greenFired && sawRedWhileStopped && stable == TrafficLightColor.GREEN &&
                nowMs - stoppedSince >= STOP_ARM_MS
            ) { greenFired = true; alert = Alert.GREEN_GO }
            // ---- merah lama: siap-siap jalan ----
            if (stable == TrafficLightColor.RED) {
                if (redSince == Long.MIN_VALUE) redSince = nowMs
                redLastMs = nowMs
            } else if (stable != TrafficLightColor.NONE || nowMs - redLastMs > RED_GAP_MS) {
                redSince = Long.MIN_VALUE
            }
            if (longRed && !longRedFired && alert == Alert.NONE && redSince != Long.MIN_VALUE &&
                nowMs - redSince >= LONG_RED_MS
            ) { longRedFired = true; alert = Alert.LONG_RED }
        } else if (egoKmh > RESET_KMH) {
            stoppedSince = Long.MIN_VALUE; sawRedWhileStopped = false; greenFired = false
            redSince = Long.MIN_VALUE; longRedFired = false
        }

        // ---- lampu merah di depan (eksperimental) ----
        if (redFired && (nowMs - lastSeenMs > RED_REARM_MS || egoKmh < RED_REARM_KMH)) redFired = false
        if (redWarning && !redFired && alert == Alert.NONE && egoKmh >= RED_MIN_KMH &&
            stable == TrafficLightColor.RED && color == TrafficLightColor.RED && height >= RED_MIN_HEIGHT
        ) { redFired = true; alert = Alert.RED_AHEAD }
        return alert
    }

    companion object {
        const val STABLE_MS = 500L
        const val LOST_MS = 1500L
        const val STOP_KMH = 3f
        const val RESET_KMH = 8f
        const val STOP_ARM_MS = 2000L
        const val RED_MIN_KMH = 30f
        const val RED_MIN_HEIGHT = 0.03f
        const val RED_REARM_MS = 5000L
        const val RED_REARM_KMH = 10f
        /** v1.9.3: merah terlihat terus selama ini saat berhenti → nada pelan "siap-siap jalan". */
        const val LONG_RED_MS = 60_000L
        /** Celah hilang (tertutup kendaraan) yang masih dianggap lampu merah yang sama. */
        const val RED_GAP_MS = 5_000L
    }
}
