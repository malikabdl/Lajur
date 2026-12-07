package com.customadas.util

/**
 * Penghitung FPS bebas alokasi (jendela 1 detik). Panggil [tick] tiap frame.
 */
class FpsCounter {
    @Volatile var fps: Float = 0f
        private set

    private var windowStartNs = 0L
    private var frames = 0

    fun tick(nowNs: Long = System.nanoTime()) {
        if (windowStartNs == 0L) windowStartNs = nowNs
        frames++
        val elapsed = nowNs - windowStartNs
        if (elapsed >= 1_000_000_000L) {
            fps = frames * 1_000_000_000f / elapsed
            frames = 0
            windowStartNs = nowNs
        }
    }
}
