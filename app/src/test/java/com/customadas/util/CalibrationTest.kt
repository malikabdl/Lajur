package com.customadas.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CalibrationTest {

    @Test
    fun focal_fromHfov() {
        assertEquals(640f, Calibration(hfovDeg = 90f).focalPx, 1e-3f)
    }

    @Test
    fun pitch_signFollowsHorizon() {
        assertEquals(0f, Calibration(horizonY = 0.5f).pitchRad, 1e-6f)
        assertTrue("horizon di atas tengah = menunduk", Calibration(horizonY = 0.4f).pitchRad > 0f)
        assertTrue(Calibration(horizonY = 0.6f).pitchRad < 0f)
    }

    @Test
    fun thermal_classification() {
        assertEquals(ThermalMonitor.Level.NORMAL, ThermalMonitor.classify(Float.NaN))
        assertEquals(ThermalMonitor.Level.NORMAL, ThermalMonitor.classify(54.9f))
        assertEquals(ThermalMonitor.Level.WARM, ThermalMonitor.classify(55f))
        assertEquals(ThermalMonitor.Level.HOT, ThermalMonitor.classify(70f))
        assertEquals(ThermalMonitor.Level.CRITICAL, ThermalMonitor.classify(80f))
        assertEquals(0, ThermalMonitor.Level.CRITICAL.yoloEvery)
    }
}
