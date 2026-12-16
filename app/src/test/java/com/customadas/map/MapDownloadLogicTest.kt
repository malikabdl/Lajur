package com.customadas.map

import com.customadas.map.MapDownloadLogic.Action
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MapDownloadLogicTest {
    @Test fun resumeFromKeepsValidPartAndResetsOversized() {
        assertEquals(0L, MapDownloadLogic.resumeFrom(0L, 1000L))
        assertEquals(400L, MapDownloadLogic.resumeFrom(400L, 1000L))
        assertEquals(1000L, MapDownloadLogic.resumeFrom(1000L, 1000L))
        assertEquals(0L, MapDownloadLogic.resumeFrom(1500L, 1000L))
    }

    /** v1.22.2: .part versi peta lain (atau tanpa penanda dari app lama) tidak dilanjutkan. */
    @Test fun resumeOnlyWhenPartBelongsToSameVersion() {
        val sha = "a".repeat(64)
        assertEquals(400L, MapDownloadLogic.resumeFrom(400L, 1000L, sha, sha))
        assertEquals(400L, MapDownloadLogic.resumeFrom(400L, 1000L, sha.uppercase(), sha))
        assertEquals(0L, MapDownloadLogic.resumeFrom(400L, 1000L, "b".repeat(64), sha))
        assertEquals(0L, MapDownloadLogic.resumeFrom(400L, 1000L, null, sha))
        assertEquals(0L, MapDownloadLogic.resumeFrom(1500L, 1000L, sha, sha))
    }

    @Test fun actionPerHttpCode() {
        assertEquals(Action.APPEND, MapDownloadLogic.action(206, 400L))
        assertEquals(Action.RESTART, MapDownloadLogic.action(200, 400L))
        assertEquals(Action.RESTART, MapDownloadLogic.action(200, 0L))
        assertEquals(Action.COMPLETE, MapDownloadLogic.action(416, 1000L))
        assertEquals(Action.FAIL, MapDownloadLogic.action(206, 0L))
        assertEquals(Action.FAIL, MapDownloadLogic.action(404, 0L))
        assertEquals(Action.FAIL, MapDownloadLogic.action(416, 0L))
    }

    @Test fun roomNeedsRemainingBytesPlusSpare() {
        val total = 500_000_000L
        assertEquals(total + MapDownloadLogic.SPARE_BYTES, MapDownloadLogic.needBytes(total, 0L))
        assertEquals(100_000_000L + MapDownloadLogic.SPARE_BYTES, MapDownloadLogic.needBytes(total, 400_000_000L))
        assertTrue(MapDownloadLogic.hasRoom(2_000_000_000L, total, 0L))
        assertFalse(MapDownloadLogic.hasRoom(1_200_000_000L, total, 0L))
        assertTrue(MapDownloadLogic.hasRoom(1_200_000_000L, total, 400_000_000L))
    }

    @Test fun backoffDoublesUpToOneMinute() {
        assertEquals(2_000L, MapDownloadLogic.backoffMs(1))
        assertEquals(4_000L, MapDownloadLogic.backoffMs(2))
        assertEquals(32_000L, MapDownloadLogic.backoffMs(5))
        assertEquals(60_000L, MapDownloadLogic.backoffMs(6))
        assertEquals(60_000L, MapDownloadLogic.backoffMs(20))
    }

    @Test fun sha256OfFile() {
        val f = File.createTempFile("ljmap", ".part")
        try {
            f.writeText("abc")
            assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", MapDownloadLogic.sha256Hex(f))
        } finally { f.delete() }
    }
}
