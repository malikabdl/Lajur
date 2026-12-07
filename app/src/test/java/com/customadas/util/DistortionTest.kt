package com.customadas.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DistortionTest {

    private val px = FloatArray(2)
    private val g = FloatArray(2)

    @Test
    fun roundTrip_withBarrelDistortion() {
        for ((k1, k2) in listOf(-0.25f to 0.05f, -0.1f to 0f, 0.08f to -0.01f)) {
            val cal = Calibration(hfovDeg = 105f, horizonY = 0.45f, k1 = k1, k2 = k2)
            val p = GroundProjector().apply { configure(cal) }
            for (x in floatArrayOf(-6f, -1.75f, 0f, 1.75f, 6f)) {
                for (y in floatArrayOf(4f, 8f, 15f, 30f, 60f)) {
                    if (!p.groundToPixel(x, y, px)) continue
                    if (px[0] !in 0f..1280f || px[1] !in 0f..720f) continue
                    assertTrue("k1=$k1 ($x,$y)", p.pixelToGround(px[0], px[1], g))
                    assertEquals(x, g[0], 2e-3f * y)
                    assertEquals(y, g[1], 2e-3f * y)
                }
            }
        }
    }

    @Test
    fun barrelDistortion_pullsPointsTowardCenter() {
        val pin = GroundProjector().apply { configure(Calibration(horizonY = 0.45f)) }
        val dist = GroundProjector().apply { configure(Calibration(horizonY = 0.45f, k1 = -0.2f)) }
        val a = FloatArray(2)
        assertTrue(pin.groundToPixel(-3f, 5f, a))
        assertTrue(dist.groundToPixel(-3f, 5f, px))
        assertTrue(abs(px[0] - 640f) < abs(a[0] - 640f))
        assertTrue(abs(px[1] - 360f) < abs(a[1] - 360f))
    }

    @Test
    fun hfovFromFocal_matchesCalibrationFocal() {
        val cal = Calibration(hfovDeg = 104f)
        assertEquals(104.0, CheckerboardCalibrator.hfovFromFocal(cal.focalPx.toDouble(), 1280), 1e-3)
    }

    @Test
    fun roundTrip_withOffCenterPrincipalPoint() {
        val cal = Calibration(hfovDeg = 102f, horizonY = 0.44f, principalX = 0.53f, principalY = 0.47f, k1 = -0.2f, k2 = 0.04f)
        val p = GroundProjector().apply { configure(cal) }
        for (x in floatArrayOf(-4f, 0f, 4f)) for (y in floatArrayOf(5f, 12f, 35f)) {
            assertTrue(p.groundToPixel(x, y, px))
            assertTrue(p.pixelToGround(px[0], px[1], g))
            assertEquals(x, g[0], 2e-3f * y)
            assertEquals(y, g[1], 2e-3f * y)
        }
    }

    @Test
    fun pitchIsZero_whenHorizonOnPrincipalRow() {
        assertEquals(0f, Calibration(horizonY = 0.47f, principalY = 0.47f).pitchRad, 1e-6f)
        // horizon di atas sumbu optik -> kamera menunduk (pitch positif)
        assertTrue(Calibration(horizonY = 0.40f, principalY = 0.47f).pitchRad > 0f)
    }
}
