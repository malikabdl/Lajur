package com.customadas.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CameraWatchdogTest {

    @Test
    fun `healthy stream never restarts`() {
        val w = CameraWatchdog()
        for (t in 0L..60_000L step 70L) {
            w.onStreaming(t)
            w.onFrame(t)
            assertFalse(w.shouldRestart(t))
        }
        assertEquals(0, w.restarts)
    }

    @Test
    fun `streaming without frames restarts after 8 s`() {
        val w = CameraWatchdog()
        w.onStreaming(1_000)
        assertFalse(w.shouldRestart(8_999))
        assertTrue(w.shouldRestart(9_000))
        assertEquals(1, w.restarts)
        // sesudah mulai ulang penghitung berhenti sampai STREAMING lagi
        assertFalse(w.shouldRestart(30_000))
    }

    @Test
    fun `repeated failures back off and a frame resets it`() {
        val w = CameraWatchdog()
        var t = 0L
        val limits = ArrayList<Long>()
        repeat(5) {
            w.onStreaming(t)
            val lim = w.limitMs()
            limits.add(lim)
            assertTrue(w.shouldRestart(t + lim))
            t += lim + 3_000
        }
        assertEquals(listOf(8_000L, 16_000L, 32_000L, 60_000L, 60_000L), limits)
        w.onStreaming(t)
        w.onFrame(t + 100)
        assertEquals(8_000L, w.limitMs())
    }

    @Test
    fun `reset stops counting while not streaming`() {
        val w = CameraWatchdog()
        w.onStreaming(0)
        w.reset()
        assertFalse(w.shouldRestart(100_000))
        w.onStreaming(100_000)
        assertFalse(w.shouldRestart(107_999))
        assertTrue(w.shouldRestart(108_000))
    }
}
