package com.customadas.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GroundProjectorTest {

    private val px = FloatArray(2)
    private val g = FloatArray(2)

    private fun projector(cal: Calibration) = GroundProjector().apply { configure(cal) }

    @Test
    fun roundTrip_groundToPixel_thenBack_isIdentity() {
        val cals = listOf(
            Calibration(),
            Calibration(horizonY = 0.42f, cameraHeightM = 1.35f, hfovDeg = 110f),
            Calibration(horizonX = 0.47f, lateralOffsetM = 0.3f, distanceScale = 1.1f)
        )
        for (cal in cals) {
            val p = projector(cal)
            for (x in floatArrayOf(-5f, -1.75f, 0f, 1.75f, 5f)) {
                for (y in floatArrayOf(5f, 10f, 20f, 40f, 80f)) {
                    assertTrue(p.groundToPixel(x, y, px))
                    assertTrue("($x,$y) $cal", p.pixelToGround(px[0], px[1], g))
                    assertEquals(x, g[0], 1e-3f * y)
                    assertEquals(y, g[1], 1e-3f * y)
                }
            }
        }
    }

    @Test
    fun pixelAboveHorizon_doesNotHitGround() {
        val p = projector(Calibration())
        assertFalse(p.pixelToGround(640f, 100f, g))
        assertFalse(p.pixelToGround(640f, 360f, g)) // tepat di horizon (pitch 0)
    }

    @Test
    fun bottomRow_matchesPinholeFormula() {
        val cal = Calibration() // pitch 0, h 1.2 m, HFOV 100
        val p = projector(cal)
        assertTrue(p.pixelToGround(640f, 720f, g))
        val expected = cal.cameraHeightM * cal.focalPx / 360f
        assertEquals(expected, g[1], 1e-3f)
        assertEquals(0f, g[0], 1e-4f)
    }

    @Test
    fun distanceScale_scalesRangeLinearly() {
        val a = projector(Calibration())
        val b = projector(Calibration(distanceScale = 1.25f))
        assertTrue(a.pixelToGround(700f, 450f, g)); val y1 = g[1]
        assertTrue(b.pixelToGround(700f, 450f, g)); val y2 = g[1]
        assertEquals(y1 * 1.25f, y2, 1e-3f)
    }
}
