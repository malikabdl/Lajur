package com.customadas.assist

import com.customadas.map.KindPoints
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OsmSignalTest {

    private fun pts(vararg xy: Float): KindPoints {
        val n = xy.size / 2
        return KindPoints(FloatArray(n) { xy[2 * it] }, FloatArray(n) { xy[2 * it + 1] }, FloatArray(n), BooleanArray(n),
            DoubleArray(n), DoubleArray(n), Array(n) { "" }, n)
    }

    private val out = FloatArray(1)

    @Test fun noMapData_neverBlocks() {
        val d = OsmSignal.nearest(null, 0f, 0f, 0f, true, out)
        assertTrue(d.isNaN())
        assertTrue(OsmSignal.confirms(d))
        assertEquals(OsmSignal.MIN_AGE_NS, OsmSignal.lightMinAgeNs(d))
    }

    @Test fun moving_signalAhead_confirmed() {
        val d = OsmSignal.nearest(pts(2f, 60f), 0f, 0f, 0f, true, out)   // utara, mobil menghadap utara
        assertEquals(60f, d, 0.5f)
        assertTrue(OsmSignal.confirms(d))
    }

    @Test fun moving_signalBehind_notCounted() {
        val d = OsmSignal.nearest(pts(0f, -50f), 0f, 0f, 0f, true, out)
        assertEquals(Float.POSITIVE_INFINITY, d, 0f)
        assertFalse(OsmSignal.confirms(d))
        assertEquals(OsmSignal.UNMAPPED_MIN_AGE_NS, OsmSignal.lightMinAgeNs(d))
    }

    @Test fun stopped_signalAnyDirectionWithinRadius() {
        // di garis henti: lampu di seberang simpang 30 m (arah GPS tak bisa dipercaya saat diam)
        assertEquals(30f, OsmSignal.nearest(pts(-30f, 0f), 0f, 0f, 0f, false, out), 0.01f)
        assertEquals(Float.POSITIVE_INFINITY, OsmSignal.nearest(pts(0f, 150f), 0f, 0f, 0f, false, out), 0f)
    }

    @Test fun farSignal_drawnButNotAnnounced() {
        val d = 150f
        assertFalse(OsmSignal.confirms(d))                                // > 100 m: belum diumumkan
        assertEquals(OsmSignal.MIN_AGE_NS, OsmSignal.lightMinAgeNs(d))    // ≤ 200 m: digambar seperti biasa
    }
}
