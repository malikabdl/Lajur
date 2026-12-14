package com.customadas.util

import android.os.Handler
import android.os.Looper
import android.util.Log
import java.io.File

/**
 * Monitor suhu SoC dari /sys/class/thermal (UIS7862) + kebijakan throttling.
 *
 * Level (render v0.8: data baru hanya ~15 Hz, GPU dibagi dengan YOLO):
 *   NORMAL   < 55 °C : YOLO tiap frame terjadwal, render 20 FPS
 *   WARM     55–65 °C: YOLO tiap 2 siklus, render 20 FPS
 *   HOT      65–75 °C: YOLO tiap 4 siklus, render low-poly 15 FPS
 *   CRITICAL > 75 °C : YOLO mati, ADAS vendor saja, render 10 FPS
 * Hysteresis [HYSTERESIS_C]: naik level langsung, turun hanya bila suhu < ambang − 2 °C
 * (tanpa ini level berkedip tiap 2 s saat suhu parkir ~55 °C).
 * v1.21: level dihitung dari MEDIAN 5 sampel ([ThermalFilter], ±10 s), bukan maksimum sesaat; [rawC] = nilai sesaat.
 * [sustainedHot] (CRITICAL, atau HOT ≥ [SUSTAINED_HOT_MS]) dipakai perekam dashcam & kejadian untuk jeda.
 */
class ThermalMonitor(private val intervalMs: Long = 2000L) {

    enum class Level(val yoloEvery: Int, val renderFps: Int, val lowPoly: Boolean) {
        NORMAL(1, 20, false),
        WARM(2, 20, false),
        HOT(4, 15, true),
        CRITICAL(0, 10, true)
    }

    fun interface Listener {
        fun onThermal(tempC: Float, level: Level)
    }

    /** Suhu dihaluskan (median) — dasar [level]. */
    @Volatile var tempC: Float = Float.NaN
        private set
    /** Maksimum sesaat semua zona (untuk log). */
    @Volatile var rawC: Float = Float.NaN
        private set
    private val filter = ThermalFilter()
    @Volatile private var hotSinceMs = -1L
    /** CRITICAL, atau HOT yang bertahan ≥ [SUSTAINED_HOT_MS]: perekam boleh jeda. */
    val sustainedHot: Boolean
        get() = isSustainedHot(level, hotSinceMs, android.os.SystemClock.elapsedRealtime())
    /** Dipanggil saat level berubah (untuk log file). */
    @Volatile var onLevelChange: ((old: Level, new: Level, smoothC: Float, rawC: Float) -> Unit)? = null
    @Volatile var level: Level = Level.NORMAL
        private set

    private var listener: Listener? = null
    private val handler = Handler(Looper.getMainLooper())
    private var zones: List<File> = emptyList()
    private var running = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            sample()
            handler.postDelayed(this, intervalMs)
        }
    }

    fun start(listener: Listener?) {
        this.listener = listener
        zones = discoverZones()
        Log.i(TAG, "Thermal zones: ${zones.map { it.parentFile?.name }}")
        running = true
        handler.post(tick)
    }

    fun stop() {
        running = false
        handler.removeCallbacks(tick)
    }

    private fun discoverZones(): List<File> {
        val base = File("/sys/class/thermal")
        val dirs = base.listFiles { f -> f.name.startsWith("thermal_zone") } ?: return emptyList()
        // Prioritaskan zona CPU/SoC; fallback semua zona yang terbaca
        val preferred = dirs.filter { d ->
            val type = runCatching { File(d, "type").readText().trim().lowercase() }.getOrDefault("")
            type.contains("cpu") || type.contains("soc") || type.contains("board") || type.contains("gpu")
        }
        return (preferred.ifEmpty { dirs.toList() }).map { File(it, "temp") }.filter { it.canRead() }
    }

    private fun sample() {
        var max = Float.NaN
        for (z in zones) {
            val raw = runCatching { z.readText().trim().toFloat() }.getOrNull() ?: continue
            // Kernel melaporkan mili-derajat (45000) atau derajat (45)
            val c = if (raw > 1000f) raw / 1000f else raw
            if (c in 0f..150f && (max.isNaN() || c > max)) max = c
        }
        rawC = max
        val smooth = filter.add(max)
        tempC = smooth
        val old = level
        val nl = classify(smooth, old)
        level = nl
        val now = android.os.SystemClock.elapsedRealtime()
        hotSinceMs = if (nl.ordinal >= Level.HOT.ordinal) (if (hotSinceMs < 0L) now else hotSinceMs) else -1L
        if (nl != old) onLevelChange?.invoke(old, nl, smooth, max)
        listener?.onThermal(smooth, nl)
    }

    companion object {
        private const val TAG = "ThermalMonitor"
        const val ALERT_C = 55f

        const val HYSTERESIS_C = 2f
        const val SUSTAINED_HOT_MS = 30_000L

        fun isSustainedHot(level: Level, hotSinceMs: Long, nowMs: Long): Boolean =
            level == Level.CRITICAL || (level == Level.HOT && hotSinceMs >= 0L && nowMs - hotSinceMs >= SUSTAINED_HOT_MS)

        fun classify(c: Float): Level = when {
            c.isNaN() -> Level.NORMAL
            c >= 75f -> Level.CRITICAL
            c >= 65f -> Level.HOT
            c >= ALERT_C -> Level.WARM
            else -> Level.NORMAL
        }

        /** Dengan hysteresis: level lebih tinggi dipakai langsung; turun hanya bila c + [HYSTERESIS_C] juga turun. */
        fun classify(c: Float, prev: Level): Level {
            if (c.isNaN()) return prev
            val up = classify(c)
            if (up.ordinal >= prev.ordinal) return up
            val down = classify(c + HYSTERESIS_C)
            return if (down.ordinal < prev.ordinal) down else prev
        }
    }
}
