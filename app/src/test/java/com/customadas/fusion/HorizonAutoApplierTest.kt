package com.customadas.fusion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HorizonAutoApplierTest {
    private val out = FloatArray(2)
    private fun est(u: Float, v: Float) = AutoHorizon.Estimate(u, v, 120, 0.005f)

    @Test
    fun smallDeviation_neverApplies() {
        val a = HorizonAutoApplier()
        for (t in 0..20L) assertFalse(a.check(t * 60_000, est(0.505f, 0.46f), 0.5f, 0.45f, out))
    }

    @Test
    fun sustainedDeviation_appliesAfterHold_withStepLimit() {
        val a = HorizonAutoApplier(holdMs = 300_000, maxStep = 0.03f)
        assertFalse(a.check(0, est(0.5f, 0.52f), 0.5f, 0.45f, out))
        assertFalse(a.check(299_000, est(0.5f, 0.52f), 0.5f, 0.45f, out))
        assertTrue(a.check(300_000, est(0.5f, 0.52f), 0.5f, 0.45f, out))
        assertEquals(0.5f, out[0], 1e-6f)
        assertEquals(0.48f, out[1], 1e-6f)     // 0.07 dibatasi 0.03
        // langkah berikutnya butuh hold baru
        assertFalse(a.check(301_000, est(0.5f, 0.52f), 0.5f, 0.48f, out))
    }

    @Test
    fun interruptedDeviation_restartsTimer() {
        val a = HorizonAutoApplier(holdMs = 300_000)
        a.check(0, est(0.5f, 0.50f), 0.5f, 0.45f, out)
        a.check(200_000, est(0.5f, 0.455f), 0.5f, 0.45f, out)   // kembali normal -> reset
        assertFalse(a.check(400_000, est(0.5f, 0.50f), 0.5f, 0.45f, out))
        assertTrue(a.check(700_000, est(0.5f, 0.50f), 0.5f, 0.45f, out))
    }

    @Test
    fun result_isClampedToSliderRange() {
        val a = HorizonAutoApplier(holdMs = 0, maxStep = 1f)
        a.check(0, est(0.9f, 0.1f), 0.6f, 0.35f, out)
        assertTrue(a.check(1, est(0.9f, 0.1f), 0.6f, 0.35f, out))
        assertEquals(HorizonAutoApplier.MAX_X, out[0], 1e-6f)
        assertEquals(HorizonAutoApplier.MIN_Y, out[1], 1e-6f)
    }
}
