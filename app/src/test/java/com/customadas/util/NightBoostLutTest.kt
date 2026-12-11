package com.customadas.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NightBoostLutTest {

    @Test
    fun `lut is monotonically non-decreasing across 0 to 255`() {
        val lut = NightBoostLut.DEFAULT_LUT
        assertEquals(256, lut.size)
        for (i in 1..255) {
            val prev = lut[i - 1].toInt() and 0xFF
            val cur = lut[i].toInt() and 0xFF
            assertTrue("LUT dropped at $i: $prev -> $cur", cur >= prev)
        }
    }

    @Test
    fun `lifts dark shadows significantly without clipping highlights early`() {
        val lut = NightBoostLut.DEFAULT_LUT
        val shadow = lut[40].toInt() and 0xFF
        val mid = lut[90].toInt() and 0xFF
        val bright = lut[220].toInt() and 0xFF
        assertTrue("expected shadow Y=40 boosted >= 68, got $shadow", shadow >= 68)
        assertTrue("expected mid Y=90 boosted >= 125, got $mid", mid >= 125)
        assertTrue("expected highlight Y=220 not clipped to 255, got $bright", bright < 250)
    }

    @Test
    fun `applyToYPlane modifies only Y and leaves UV untouched`() {
        val buf = byteArrayOf(40, 90, 200.toByte(), 10, 128.toByte(), 128.toByte())
        NightBoostLut.applyToYPlane(buf, ySize = 4)
        assertEquals(NightBoostLut.DEFAULT_LUT[40], buf[0])
        assertEquals(NightBoostLut.DEFAULT_LUT[90], buf[1])
        // UV bytes untouched
        assertEquals(128.toByte(), buf[4])
        assertEquals(128.toByte(), buf[5])
    }

    @Test
    fun `shouldBoost activates only when dark`() {
        assertTrue(NightBoostLut.shouldBoost(0.20f, isNightClock = false))
        assertFalse(NightBoostLut.shouldBoost(0.65f, isNightClock = true))
        assertTrue(NightBoostLut.shouldBoost(Float.NaN, isNightClock = true))
        assertFalse(NightBoostLut.shouldBoost(Float.NaN, isNightClock = false))
    }
}
