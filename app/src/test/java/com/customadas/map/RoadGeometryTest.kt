package com.customadas.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RoadGeometryTest {

    private val lat0 = -6.2
    private val lon0 = 106.8

    /** Ruas lurus dari (east0,north0) ke (east1,north1) meter. */
    private fun way(type: String, vararg en: Double): RoadWay {
        val c = DoubleArray(en.size)
        for (i in 0 until en.size / 2) {
            c[2 * i] = RoadGeometry.latOf(en[2 * i + 1], lat0)
            c[2 * i + 1] = RoadGeometry.lonOf(en[2 * i], lon0, lat0)
        }
        return RoadWay(type, c)
    }

    @Test
    fun enuRoundTrip_under05m() {
        for ((e, n) in listOf(0.0 to 0.0, 500.0 to -300.0, -1200.0 to 900.0)) {
            val lat = RoadGeometry.latOf(n, lat0)
            val lon = RoadGeometry.lonOf(e, lon0, lat0)
            assertEquals(e, RoadGeometry.eastM(lon, lon0, lat0), 0.5)
            assertEquals(n, RoadGeometry.northM(lat, lat0), 0.5)
        }
        // 0,01° lintang ≈ 1113 m
        assertEquals(1113.2, RoadGeometry.northM(lat0 + 0.01, lat0), 1.0)
    }

    /** v1.2.2: diagnostik jarak ego (origin) ke ruas terdekat — untuk membedakan "tak ada jalan dekat" vs bug render. */
    @Test
    fun nearestRoadDistance() {
        val m = RoadGeometry.build(listOf(way("residential", -100.0, 30.0, 100.0, 30.0), way("primary", 40.0, -200.0, 40.0, 200.0)),
            lat0, lon0, 600.0, 10_000, 1)
        assertEquals(30f, m.nearestM, 0.5f)
        val none = RoadGeometry.build(emptyList(), lat0, lon0, 600.0, 100, 1)
        assertTrue(none.nearestM.isInfinite())
    }

    @Test
    fun widthPerType() {
        assertEquals(10f, RoadGeometry.widthOf("motorway"), 0f)
        assertEquals(8f, RoadGeometry.widthOf("primary"), 0f)
        assertEquals(5f, RoadGeometry.widthOf("residential"), 0f)
        assertEquals(3.5f, RoadGeometry.widthOf("service"), 0f)
        assertEquals(0f, RoadGeometry.widthOf("footway"), 0f)
    }

    @Test
    fun straightRoad_surfaceHasRoadWidth_edgeIsWider() {
        val m = RoadGeometry.build(listOf(way("primary", 0.0, -50.0, 0.0, 50.0)), lat0, lon0, 600.0, 10_000, 1)
        assertTrue(m.vertCount > 0)
        assertEquals(6, m.edgeVerts)                       // 1 segmen = 2 segitiga
        var maxEdge = 0f; var maxSurf = 0f
        for (i in 0 until m.vertCount) {
            val x = abs(m.verts[i * 4])
            if (i < m.edgeVerts) maxEdge = maxOf(maxEdge, x) else maxSurf = maxOf(maxSurf, x)
            assertTrue(m.verts[i * 4 + 2] >= 0f)
        }
        assertEquals(4f, maxSurf, 0.05f)                   // setengah lebar primary 8 m
        assertEquals(4.25f, maxEdge, 0.05f)                // + marka tepi
    }

    @Test
    fun junction_isCoveredWithoutGap() {
        // simpang T: ruas utara-selatan + ruas ke timur yang berawal di tengah
        val ways = listOf(way("secondary", 0.0, -60.0, 0.0, 60.0), way("residential", 0.0, 0.0, 60.0, 0.0))
        val m = RoadGeometry.build(ways, lat0, lon0, 600.0, 20_000, 1)
        // titik tepat di sudut dalam simpang (2,6 m timur, 2,6 m utara) harus berada di dalam segitiga permukaan
        assertTrue(covered(m, 2.4f, 2.4f))
        assertTrue(covered(m, 0f, 0f))
        assertTrue(!covered(m, 20f, 20f))
    }

    @Test
    fun farRoadsAreDropped_andCapacityRespected() {
        val far = way("primary", 5000.0, 5000.0, 5100.0, 5000.0)
        assertEquals(0, RoadGeometry.build(listOf(far), lat0, lon0, 600.0, 1000, 1).vertCount)
        val many = (0 until 200).map { way("residential", it * 3.0, -100.0, it * 3.0, 100.0) }
        val m = RoadGeometry.build(many, lat0, lon0, 600.0, 900, 1)
        assertTrue(m.vertCount <= 900)
        assertEquals(0, m.vertCount % 3)
    }

    private fun covered(m: RoadMesh, px: Float, py: Float): Boolean {
        var i = m.edgeVerts
        while (i + 2 < m.vertCount) {
            if (inTri(px, py, m.verts, i)) return true
            i += 3
        }
        return false
    }

    private fun inTri(px: Float, py: Float, v: FloatArray, i: Int): Boolean {
        val ax = v[i * 4]; val ay = v[i * 4 + 1]
        val bx = v[(i + 1) * 4]; val by = v[(i + 1) * 4 + 1]
        val cx = v[(i + 2) * 4]; val cy = v[(i + 2) * 4 + 1]
        val d1 = (px - bx) * (ay - by) - (ax - bx) * (py - by)
        val d2 = (px - cx) * (by - cy) - (bx - cx) * (py - cy)
        val d3 = (px - ax) * (cy - ay) - (cx - ax) * (py - ay)
        val neg = d1 < 0 || d2 < 0 || d3 < 0
        val pos = d1 > 0 || d2 > 0 || d3 > 0
        return !(neg && pos)
    }
}
