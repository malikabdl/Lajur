package com.customadas.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

/** v1.22.1: ruas yang dipotong per sel oleh OfflineMapBuilder (`lj_cut`/`lj_off`/`lj_len`). */
class OfflineCutTest {

    private val lat0 = -6.2
    private val lon0 = 106.8

    /** Titik utara (m) ruas lurus utara-selatan, jarak antar titik sengaja tidak rata. */
    private val norths = doubleArrayOf(-190.0, -151.0, -120.5, -77.0, -40.0, -3.5, 31.0, 70.0, 104.5, 149.0, 188.0)

    private fun coords(from: Int, to: Int): DoubleArray {
        val c = DoubleArray((to - from + 1) * 2)
        for (i in from..to) {
            c[2 * (i - from)] = RoadGeometry.latOf(norths[i], lat0)
            c[2 * (i - from) + 1] = RoadGeometry.lonOf(0.0, lon0, lat0)
        }
        return c
    }

    private fun lanePoints(ways: List<RoadWay>): List<FloatArray> {
        val m = RoadGeometry.build(ways, lat0, lon0, 600.0, 40_000, 1, drawLaneMarks = true)
        return (m.laneMarkStart until m.markStart).map { floatArrayOf(m.verts[it * 4], m.verts[it * 4 + 1]) }
    }

    private fun covered(a: List<FloatArray>, b: List<FloatArray>): Boolean =
        a.all { p -> b.any { q -> abs(p[0] - q[0]) < 0.02f && abs(p[1] - q[1]) < 0.02f } }

    @Test
    fun cutPieces_drawSameLaneDashesAsWholeWay() {
        val whole = RoadWay("motorway", coords(0, norths.size - 1), maxFwd = 100, maxBwd = -1, lanes = 2)
        // potongan A: titik 0..6 (akhir buatan), potongan B: titik 4..10 (awal buatan), tumpang tindih titik 4..6
        val len = (norths.last() - norths[0]).toFloat()
        val a = RoadWay("motorway", coords(0, 6), maxFwd = 100, maxBwd = -1, lanes = 2, cutMask = 2,
            alongOffM = 0.0, totalLenM = len)
        val b = RoadWay("motorway", coords(4, norths.size - 1), maxFwd = 100, maxBwd = -1, lanes = 2, cutMask = 1,
            alongOffM = norths[4] - norths[0], totalLenM = len)
        val pw = lanePoints(listOf(whole))
        val pc = lanePoints(listOf(a, b))
        assertTrue("ruas utuh harus punya marka", pw.size > 50)
        assertTrue("setiap putus-putus ruas utuh juga ada di potongan", covered(pw, pc))
        assertTrue("potongan tidak menambah putus-putus di tempat lain", covered(pc, pw))
    }

    @Test
    fun cutPieces_withoutCutInfo_doNotMatch() {
        // kontrol: tanpa lj_* (perilaku APK v1.22.0) potongan B salah fase → putus-putus bergeser di sambungan
        val whole = RoadWay("motorway", coords(0, norths.size - 1), maxFwd = 100, maxBwd = -1, lanes = 2)
        val a = RoadWay("motorway", coords(0, 6), maxFwd = 100, maxBwd = -1, lanes = 2)
        val b = RoadWay("motorway", coords(4, norths.size - 1), maxFwd = 100, maxBwd = -1, lanes = 2)
        assertFalse(covered(lanePoints(listOf(a, b)), lanePoints(listOf(whole))))
    }

    @Test
    fun phaseAndNextAt() {
        assertEquals(0f, RoadGeometry.phaseOf(0.0, 8f), 0f)
        assertEquals(3.5f, RoadGeometry.phaseOf(83.5, 8f), 1e-4f)
        assertEquals(1.25f, RoadGeometry.phaseOf(100_001.25, 8f), 1e-3f)
        assertEquals(0.5f, RoadGeometry.nextAt(0.5f, 22f, 0.0), 0f)
        assertEquals(0.5f, RoadGeometry.nextAt(0.5f, 22f, 0.5), 0f)
        assertEquals(22.5f, RoadGeometry.nextAt(0.5f, 22f, 0.6), 1e-4f)
        assertEquals(66.5f, RoadGeometry.nextAt(0.5f, 22f, 50.0), 1e-4f)
        assertEquals(36f, RoadGeometry.nextAt(36f, 36f, 10.0), 0f)
    }

    @Test
    fun parse_readsCutFields_andIgnoresBadValues() {
        val json = """{"elements":[
            {"type":"way","id":1,"lj_off":1234.5,"lj_cut":3,"lj_len":5000.0,
             "geometry":[{"lat":-6.2,"lon":106.8},{"lat":-6.201,"lon":106.8}],"tags":{"highway":"primary"}},
            {"type":"way","id":2,"lj_off":-5,"lj_cut":12,"lj_len":"x",
             "geometry":[{"lat":-6.2,"lon":106.8},{"lat":-6.201,"lon":106.8}],"tags":{"highway":"primary"}},
            {"type":"way","id":3,
             "geometry":[{"lat":-6.2,"lon":106.8},{"lat":-6.201,"lon":106.8}],"tags":{"highway":"primary"}}]}"""
        val ways = OverpassClient.parse(json)
        assertEquals(3, ways.size)
        with(ways[0]) {
            assertTrue(cutStart); assertTrue(cutEnd)
            assertEquals(1234.5, alongOffM, 1e-9); assertEquals(5000f, totalLenM, 1e-3f)
        }
        with(ways[1]) { assertEquals(0, cutMask); assertEquals(0.0, alongOffM, 0.0); assertEquals(0f, totalLenM, 0f) }
        with(ways[2]) { assertFalse(cutStart); assertFalse(cutEnd); assertEquals(0.0, alongOffM, 0.0) }
    }
}
