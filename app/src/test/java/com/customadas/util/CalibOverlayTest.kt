package com.customadas.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalibOverlayTest {

    @Test
    fun horizonMatchesCalibration() {
        for (hy in floatArrayOf(0.35f, 0.42f, 0.5f)) {
            val l = CalibOverlay.lines(Calibration(hfovDeg = 65f, horizonY = hy))
            assertEquals(hy, l.horizonY, 0.003f)
        }
    }

    @Test
    fun rungsBelowHorizon_closerIsLower() {
        val l = CalibOverlay.lines(Calibration(hfovDeg = 65f, horizonY = 0.40f, cameraHeightM = 1.3f))
        for (i in l.rungY.indices) assertTrue(l.rungY[i] > l.horizonY)
        for (i in 1 until l.rungY.size) assertTrue(l.rungY[i] < l.rungY[i - 1])
    }

    @Test
    fun higherCamera_movesRungsDown() {
        val lo = CalibOverlay.lines(Calibration(hfovDeg = 65f, horizonY = 0.40f, cameraHeightM = 1.0f))
        val hi = CalibOverlay.lines(Calibration(hfovDeg = 65f, horizonY = 0.40f, cameraHeightM = 1.5f))
        assertTrue(hi.rungY[1] > lo.rungY[1])
    }

    @Test
    fun laneEdgesSymmetricAndConvergeToVanishingPoint() {
        val l = CalibOverlay.lines(Calibration(hfovDeg = 65f, horizonY = 0.40f, horizonX = 0.5f, laneWidthM = 3.4f))
        for (i in l.rungXL.indices) assertEquals(0.5f - l.rungXL[i], l.rungXR[i] - 0.5f, 1e-3f)
        val n = CalibOverlay.LANE_SAMPLES_M.size
        val farGap = l.laneR[2 * (n - 1)] - l.laneL[2 * (n - 1)]
        val nearGap = l.laneR[0] - l.laneL[0]
        assertTrue(farGap < nearGap)
    }

    @Test
    fun thumbnail_grayAndRed() {
        val w = 4; val h = 2
        val src = ByteArray(w * h * 3 / 2) { 128.toByte() }
        val dst = IntArray(2)
        CalibOverlay.i420ToArgbHalf(src, w, h, dst)
        assertEquals(0xFF808080.toInt(), dst[0])
        // V tinggi pada piksel pertama → merah
        val vOff = w * h + (w / 2) * (h / 2)
        src[vOff] = 255.toByte()
        CalibOverlay.i420ToArgbHalf(src, w, h, dst)
        val r = (dst[0] shr 16) and 0xFF
        val g = (dst[0] shr 8) and 0xFF
        assertTrue(r > 200 && g < 100)
    }
}
