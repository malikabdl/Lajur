package com.customadas.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.7: lampu mobil otomatis (malam / kamera gelap) + manual. */
class HeadlightsTest {
    private val AUTO = Headlights.MODE_AUTO

    @Test fun nightTurnsOnWithoutCamera() {
        val h = Headlights()
        assertTrue(h.update(0, AUTO, night = true, luma = Float.NaN))
        assertFalse(h.update(100, AUTO, night = false, luma = Float.NaN))
    }

    @Test fun darkCameraNeedsHoldTime_tunnel() {
        val h = Headlights()
        assertFalse(h.update(0, AUTO, false, 30f))
        assertFalse(h.update(1_500, AUTO, false, 30f))
        assertTrue(h.update(2_000, AUTO, false, 30f))           // gelap ≥ 2 s
        assertTrue(h.update(4_000, AUTO, false, 120f))          // keluar terowongan: masih nyala (tahan 5 s)
        assertTrue(h.update(8_900, AUTO, false, 120f))
        assertFalse(h.update(9_000, AUTO, false, 120f))
    }

    @Test fun shortShadowDoesNotFlip() {
        val h = Headlights()
        for (t in 0L..1_900L step 100L) assertFalse(h.update(t, AUTO, false, 30f))
        assertFalse(h.update(2_000, AUTO, false, 70f))          // antara ambang → hitung ulang
        assertFalse(h.update(3_000, AUTO, false, 30f))
        assertFalse(h.update(4_900, AUTO, false, 30f))
        assertTrue(h.update(5_000, AUTO, false, 30f))
    }

    @Test fun manualOverrides() {
        val h = Headlights()
        assertTrue(h.update(0, Headlights.MODE_ON, false, 200f))
        assertFalse(h.update(0, Headlights.MODE_OFF, true, 10f))
    }

    @Test fun meanLumaOfFlatFrame() {
        val f = ByteArray(1280 * 720 * 3 / 2) { 40 }
        assertEquals(40f, Headlights.meanLuma(f, 1280, 720), 0.01f)
        java.util.Arrays.fill(f, 0, 1280 * 720, 200.toByte())
        assertEquals(200f, Headlights.meanLuma(f, 1280, 720), 0.01f)   // byte tak bertanda dibaca benar
    }
}
