package com.customadas.util

import com.customadas.fusion.BBox
import com.customadas.fusion.FusedObject
import com.customadas.fusion.WorldState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionLogTest {

    private fun world() = WorldState(
        timestampNs = 0, egoSpeedKmh = 61f,
        leftLanePoints = floatArrayOf(-1.75f, 5f, -1.8f, 20f),
        rightLanePoints = floatArrayOf(1.75f, 5f),
        ldwAlertState = 1, fcwAlertState = 2,
        objects = listOf(
            FusedObject(7, 1, "car", 0.82f, BBox(0.41f, 0.48f, 0.56f, 0.62f), android.graphics.PointF(0.3f, 23.4f),
                23.4f, -5.1f, 2, true)
        ),
        ldwState = 1, fcwState = 2, verifyResult = 1, timestampEpochMs = 0
    )

    @Test
    fun line_isCompactJson_andRoundTrips() {
        val s = SessionLog.appendResult(StringBuilder(), "000012.jpg", 1765000000123L, 61.25f, world()).toString()
        assertTrue(s, s.startsWith("{\"f\":\"000012.jpg\",\"t\":1765000000123,\"v\":61.25,\"ldw\":1,\"fcw\":2,\"obj\":[{\"id\":7,\"c\":1,\"n\":\"car\""))
        assertTrue(s, s.contains("\"b\":[0.41,0.48,0.56,0.62],\"d\":23.4,\"rv\":-5.1"))
        assertTrue(s, s.endsWith("\"ll\":[-1.75,5,-1.8,20],\"rl\":[1.75,5],\"fv\":2,\"fr\":\"\",\"fo\":-1}"))
        val e = SessionLog.parseEntry(s)!!
        assertEquals("000012.jpg", e.file)
        assertEquals(1765000000123L, e.epochMs)
        assertEquals(61.25f, e.speedKmh, 1e-4f)
    }

    @Test
    fun parse_rejectsPathTraversal_andGarbage() {
        assertNull(SessionLog.parseEntry("{\"f\":\"../../x.jpg\",\"t\":1,\"v\":0}"))
        assertNull(SessionLog.parseEntry("bukan json"))
    }
}
