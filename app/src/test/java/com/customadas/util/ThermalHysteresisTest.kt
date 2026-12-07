package com.customadas.util

import com.customadas.render.BirdEyeRenderer
import com.customadas.render.FrameRateLimiter
import com.customadas.util.ThermalMonitor.Level
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThermalHysteresisTest {

    @Test
    fun goesUpImmediately_downOnlyBelowThresholdMinus2() {
        assertEquals(Level.WARM, ThermalMonitor.classify(55.1f, Level.NORMAL))
        assertEquals(Level.WARM, ThermalMonitor.classify(54.0f, Level.WARM))     // 54 > 53: tetap
        assertEquals(Level.NORMAL, ThermalMonitor.classify(52.9f, Level.WARM))
        assertEquals(Level.HOT, ThermalMonitor.classify(64.0f, Level.HOT))
        assertEquals(Level.WARM, ThermalMonitor.classify(62.5f, Level.HOT))      // langsung ke level yang sesuai
        assertEquals(Level.CRITICAL, ThermalMonitor.classify(80f, Level.NORMAL))
        assertEquals(Level.HOT, ThermalMonitor.classify(Float.NaN, Level.HOT))   // sensor gagal: pertahankan
    }

    @Test
    fun noFlappingAroundAlertThreshold() {
        var lvl = Level.NORMAL
        var changes = 0
        for (c in floatArrayOf(54.8f, 55.2f, 54.6f, 55.4f, 54.9f, 55.1f, 54.5f)) {
            val n = ThermalMonitor.classify(c, lvl)
            if (n != lvl) changes++
            lvl = n
        }
        assertEquals(1, changes)
        assertEquals(Level.WARM, lvl)
    }

    @Test
    fun renderFps_followsDataRate() {
        assertEquals(20, Level.NORMAL.renderFps)
        assertEquals(20, Level.WARM.renderFps)
        assertTrue(Level.HOT.renderFps < Level.WARM.renderFps)
        assertTrue(Level.CRITICAL.renderFps < Level.HOT.renderFps)
    }

    @Test
    fun frameRateLimiter_20fpsOnVsync60() {
        val lim = FrameRateLimiter(20) {}
        val vsync = 16_666_667L
        var drawn = 0
        for (i in 1..60) if (lim.due(1_000_000_000L + i * vsync)) drawn++
        assertEquals(20, drawn)                 // 1 detik vsync 60 Hz -> 20 gambar
        lim.setFps(30)
        drawn = 0
        for (i in 61..120) if (lim.due(1_000_000_000L + i * vsync)) drawn++
        assertEquals(30, drawn)
        assertFalse(lim.due(1_000_000_000L + 120 * vsync))   // frame yang sama tidak digambar dua kali
    }

    @Test
    fun smoothing_isFrameRateIndependent() {
        // posisi tersisa setelah 1 detik harus sama pada 30 fps dan 15 fps
        fun remaining(fps: Int): Double {
            var r = 1.0
            repeat(fps) { r *= 1.0 - BirdEyeRenderer.smoothAlpha(1f / fps) }
            return r
        }
        assertEquals(remaining(30), remaining(15), 1e-6)
        assertEquals(0.35f, BirdEyeRenderer.smoothAlpha(1f / 30f), 1e-4f)
        assertEquals(1f, BirdEyeRenderer.smoothAlpha(0f), 0f)
    }
}
