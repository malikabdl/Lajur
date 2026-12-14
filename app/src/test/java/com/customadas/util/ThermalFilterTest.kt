package com.customadas.util

import com.customadas.util.ThermalMonitor.Level
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThermalFilterTest {

    /** Urutan sampel → level akhir, lewat median + hysteresis seperti ThermalMonitor.sample(). */
    private fun levels(vararg c: Float): List<Level> {
        val f = ThermalFilter()
        var lvl = Level.NORMAL
        return c.map { lvl = ThermalMonitor.classify(f.add(it), lvl); lvl }
    }

    @Test fun singleSpike_doesNotReachHot() {
        // pola STATS uji jalan: 55 → 63 → 54, ditambah satu lonjakan 67
        val l = levels(55f, 63f, 54f, 67f, 52f, 56f, 66f, 54f)
        assertFalse(l.contains(Level.HOT))
    }

    @Test fun sustainedHeat_reachesHot() {
        val l = levels(60f, 64f, 66f, 67f, 68f, 68f)
        assertEquals(Level.HOT, l.last())
    }

    @Test fun median_basic() {
        val f = ThermalFilter()
        assertTrue(f.median().isNaN())
        assertEquals(50f, f.add(50f), 0f)
        assertEquals(55f, f.add(60f), 0f)            // genap → rata-rata tengah
        assertEquals(50f, f.add(Float.NaN).let { f.add(40f) }, 0f)
        f.reset()
        assertTrue(f.median().isNaN())
    }

    @Test fun sustainedHot_needsThirtySeconds() {
        assertFalse(ThermalMonitor.isSustainedHot(Level.HOT, 0L, 29_999L))
        assertTrue(ThermalMonitor.isSustainedHot(Level.HOT, 0L, 30_000L))
        assertFalse(ThermalMonitor.isSustainedHot(Level.HOT, -1L, 99_999L))
        assertTrue(ThermalMonitor.isSustainedHot(Level.CRITICAL, -1L, 0L))
        assertFalse(ThermalMonitor.isSustainedHot(Level.WARM, 0L, 99_999L))
    }

    @Test fun dashcamSegment_minFrames() {
        assertFalse(DashcamRetention.keepSegment(1))     // 00000251: klip 1 frame
        assertFalse(DashcamRetention.keepSegment(14))
        assertTrue(DashcamRetention.keepSegment(15))
    }
}
