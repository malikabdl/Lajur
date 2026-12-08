package com.customadas.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class DistanceEstimatorTest {

    /** Buat bbox ternormalisasi untuk objek selebar [w] (m) berdiri di (x, y). */
    private fun bbox(cal: Calibration, x: Float, y: Float, w: Float, h: Float): FloatArray {
        val p = GroundProjector().apply { configure(cal) }
        val a = FloatArray(2)
        val b = FloatArray(2)
        assertTrue(p.groundToPixel(x - w / 2f, y, a))
        assertTrue(p.groundToPixel(x + w / 2f, y, b))
        val pxPerM = (b[0] - a[0]) / w
        val top = a[1] - h * pxPerM
        return floatArrayOf(
            a[0] / cal.frameWidth, top / cal.frameHeight,
            b[0] / cal.frameWidth, a[1] / cal.frameHeight
        )
    }

    @Test
    fun car_10to30m_errorUnder20Percent() {
        val cal = Calibration(horizonY = 0.45f)
        val est = DistanceEstimator(GroundProjector()).apply { configure(cal) }
        for (d in floatArrayOf(10f, 15f, 20f, 30f)) {
            val r = bbox(cal, 0.5f, d, 1.75f, 1.5f)
            val z = est.estimate(1, r[0], r[1], r[2], r[3])
            assertTrue("d=$d z=$z", abs(z - d) / d < 0.2f)
            assertEquals(d, est.lastY, 1e-4f + abs(z - d))
            assertEquals(0.5f, est.lastX, 0.15f * d / 10f)
        }
    }

    @Test
    fun unknownClass_fallsBackToGround() {
        val cal = Calibration()
        val est = DistanceEstimator(GroundProjector()).apply { configure(cal) }
        val r = bbox(cal, 0f, 12f, 1f, 1f)
        assertEquals(12f, est.estimate(99, r[0], r[1], r[2], r[3]), 0.05f)
    }

    /** v1.9.2: lampu lalu lintas memakai sisi pendek bbox (mendatar maupun tegak), tanpa proyeksi tanah. */
    @Test
    fun trafficLight_usesShortSide_bothOrientations() {
        val cal = Calibration()
        val est = DistanceEstimator(GroundProjector()).apply { configure(cal) }
        val f = cal.focalPx * cal.distanceScale
        for (d in floatArrayOf(15f, 30f, 60f)) {
            val side = f * 0.35f / d                 // piksel satu lampu
            val long = side * 3.1f                   // rumah 3 lampu
            // mendatar (lebar > tinggi), menggantung di atas jalan (bagian atas frame)
            val hz = est.estimate(6, 0.5f - long / 2f / cal.frameWidth, 0.2f,
                0.5f + long / 2f / cal.frameWidth, 0.2f + side / cal.frameHeight)
            assertEquals("mendatar d=$d", d, hz, d * 0.01f)
            assertEquals(0f, est.lastX, 0.01f)
            // tegak, di kanan
            val vt = est.estimate(6, 0.7f, 0.1f, 0.7f + side / cal.frameWidth, 0.1f + long / cal.frameHeight)
            assertEquals("tegak d=$d", d, vt, d * 0.01f)
            assertTrue(est.lastX > 0f)
        }
        assertEquals(-1f, est.estimate(6, 0.5f, 0.5f, 0.5f, 0.6f), 0f)
    }

    @Test
    fun realWidth_table() {
        assertEquals(1.75f, DistanceEstimator.realWidthM(1), 0f)
        assertEquals(0f, DistanceEstimator.realWidthM(-1), 0f)
        assertEquals(0f, DistanceEstimator.realWidthM(8), 0f)
    }
}
