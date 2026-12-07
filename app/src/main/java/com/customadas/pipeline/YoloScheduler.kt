package com.customadas.pipeline

import kotlin.math.ceil

/**
 * Penjadwal YOLO adaptif (Fase 6): menentukan "YOLO tiap N frame" dari latensi terukur
 * DAN level termal, bukan dari termal saja.
 *
 * Worker memproses frame berurutan; bila YOLO (pre + inferensi) lebih lama dari porsi
 * [duty] periode frame, ADAS vendor & fusi ikut tertunda dan frame terbuang. Maka:
 *   N_latensi = ceil(EMA_ms / (periodeFrame · duty))       (hysteresis turun 20%)
 *   N         = max(N_latensi, N_termal), dibatasi [maxEvery]; termal CRITICAL (0) = YOLO mati.
 * Contoh: GPU 22 ms @30 fps -> N=2 (15 Hz); CPU 60 ms -> N=3 (10 Hz); CPU 60 ms + HOT -> 4.
 * Murni & tanpa alokasi (dipanggil per frame di worker).
 */
class YoloScheduler(private val duty: Float = 0.6f, private val maxEvery: Int = 8) {

    @Volatile var every = 1
        private set
    @Volatile var emaMs = 0f
        private set
    private var latencyEvery = 1

    fun reset() {
        emaMs = 0f
        latencyEvery = 1
    }

    /** Catat durasi YOLO terakhir (preprocess + inferensi, ms). */
    fun onInference(totalMs: Float) {
        if (totalMs <= 0f || totalMs.isNaN()) return
        emaMs = if (emaMs <= 0f) totalMs else emaMs + ALPHA * (totalMs - emaMs)
    }

    /**
     * @param thermalEvery Level.yoloEvery (0 = mati)
     * @param cameraFps fps sumber frame (<= 0 -> anggap 30)
     */
    fun update(thermalEvery: Int, cameraFps: Float): Int {
        if (thermalEvery <= 0) {
            every = 0
            return 0
        }
        val period = if (cameraFps > 1f) (1000f / cameraFps).coerceIn(15f, 200f) else 33.3f
        val budget = period * duty
        if (emaMs > 0f) {
            val need = ceil(emaMs / budget).toInt().coerceIn(1, maxEvery)
            // Naik langsung; turun satu tingkat per update bila EMA muat di tingkat bawah dengan cadangan 20%.
            // (v0.6 membandingkan dengan `need` -> macet di N tinggi bila EMA di (0,8·need·b, need·b]; ketemu di TS10s.)
            if (need > latencyEvery) latencyEvery = need
            else if (need < latencyEvery && emaMs <= HYSTERESIS * (latencyEvery - 1) * budget) latencyEvery--
        }
        every = maxOf(latencyEvery, thermalEvery).coerceAtMost(maxEvery)
        return every
    }

    private companion object {
        const val ALPHA = 0.15f
        const val HYSTERESIS = 0.8f
    }
}
