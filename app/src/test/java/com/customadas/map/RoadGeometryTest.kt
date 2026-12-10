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

    @Test
    fun multiLaneDividers_onewayAndTwoWay_zLayerAndJunctionClearance() {
        // 3 lajur searah: 2 garis pembagi putus-putus di ±1,6 m, Z = Z_LANE_MARK
        val w3 = RoadWay("motorway", doubleArrayOf(
            RoadGeometry.latOf(-60.0, lat0), RoadGeometry.lonOf(0.0, lon0, lat0),
            RoadGeometry.latOf(60.0, lat0), RoadGeometry.lonOf(0.0, lon0, lat0)
        ), maxFwd = 100, maxBwd = -1, lanes = 3)
        val m3 = RoadGeometry.build(listOf(w3), lat0, lon0, 600.0, 20_000, 1, drawLaneMarks = true)
        assertTrue("marka 3 lajur harus terbentuk", m3.markStart > m3.laneMarkStart)
        var minX = Float.MAX_VALUE; var maxX = -Float.MAX_VALUE
        for (i in m3.laneMarkStart until m3.markStart) {
            val x = m3.verts[i * 4]; val y = m3.verts[i * 4 + 1]; val z = m3.verts[i * 4 + 2]
            assertEquals(RoadGeometry.Z_LANE_MARK, z, 1e-5f)
            assertTrue("ujung ruas harus dipangkas untuk simpang (y=$y)", abs(y) <= 60f - 3.4f)
            if (x < minX) minX = x; if (x > maxX) maxX = x
        }
        assertEquals(-1.665f, minX, 0.05f)
        assertEquals(1.665f, maxX, 0.05f)

        // 4 lajur 2 arah: garis ganda solid tengah (shade 0,88) + 2 garis putus-putus (shade 0,72)
        val w4 = RoadWay("primary", doubleArrayOf(
            RoadGeometry.latOf(-50.0, lat0), RoadGeometry.lonOf(0.0, lon0, lat0),
            RoadGeometry.latOf(50.0, lat0), RoadGeometry.lonOf(0.0, lon0, lat0)
        ), maxFwd = 60, maxBwd = 60, lanes = 4)
        val m4 = RoadGeometry.build(listOf(w4), lat0, lon0, 600.0, 20_000, 1, drawLaneMarks = true)
        var hasDouble = false; var hasDash = false
        for (i in m4.laneMarkStart until m4.markStart) {
            val sh = m4.verts[i * 4 + 3]
            if (sh > 0.9f) hasDouble = true
            if (sh < 0.9f) hasDash = true
        }
        assertTrue("4 lajur 2 arah harus punya garis ganda tengah", hasDouble)
        assertTrue("4 lajur 2 arah harus punya garis putus-putus antar lajur", hasDash)

        // 10 lajur 2 arah: didukung penuh (bukan jatuh ke 2 lajur!) → 9 garis (1 ganda tengah + 8 putus-putus)
        assertEquals(10, RoadGeometry.effectiveLanes("primary", 10))
        assertEquals(12, RoadGeometry.effectiveLanes("motorway", 12))
        assertEquals(10 * 3.2f, RoadGeometry.widthOf("primary", 10), 0.01f)
        assertEquals(14.5f, RoadGeometry.widthOf("secondary", 4, 14.5f), 0.01f)

        // lane_markings=no: tidak menggambar marka pembagi lajur
        val wNo = RoadWay("secondary", doubleArrayOf(
            RoadGeometry.latOf(-50.0, lat0), RoadGeometry.lonOf(0.0, lon0, lat0),
            RoadGeometry.latOf(50.0, lat0), RoadGeometry.lonOf(0.0, lon0, lat0)
        ), maxFwd = 40, maxBwd = 40, lanes = 2, laneMarkings = false)
        val mNo = RoadGeometry.build(listOf(wNo), lat0, lon0, 600.0, 20_000, 1, drawLaneMarks = true)
        assertEquals("lane_markings=no tidak boleh menggambar marka lajur", mNo.laneMarkStart, mNo.markStart)
    }

    @Test
    fun fase1_layerBuckets_surfaceShades_and3dSpeedBumps() {
        val ground = RoadWay("primary", doubleArrayOf(
            RoadGeometry.latOf(-50.0, lat0), RoadGeometry.lonOf(0.0, lon0, lat0),
            RoadGeometry.latOf(50.0, lat0), RoadGeometry.lonOf(0.0, lon0, lat0)
        ), layer = 0, surface = RoadGeometry.SURFACE_ASPHALT)
        val flyover = RoadWay("motorway", doubleArrayOf(
            RoadGeometry.latOf(0.0, lat0), RoadGeometry.lonOf(-50.0, lon0, lat0),
            RoadGeometry.latOf(0.0, lat0), RoadGeometry.lonOf(50.0, lon0, lat0)
        ), bridge = true, layer = 1, surface = RoadGeometry.SURFACE_CONCRETE)
        val under = RoadWay("secondary", doubleArrayOf(
            RoadGeometry.latOf(-30.0, lat0), RoadGeometry.lonOf(20.0, lon0, lat0),
            RoadGeometry.latOf(30.0, lat0), RoadGeometry.lonOf(20.0, lon0, lat0)
        ), tunnel = true, layer = -1, surface = RoadGeometry.SURFACE_UNPAVED)
        val bump = RoadFeature(FeatureKind.BUMP, RoadGeometry.latOf(15.0, lat0), RoadGeometry.lonOf(0.0, lon0, lat0))

        val m = RoadGeometry.build(listOf(ground, flyover, under), lat0, lon0, 600.0, 30_000, 1, marks = listOf(bump))
        // Ketiga bucket layer (<0, 0, >0) terisi & permukaan beton (1,14) > aspal (1,0) > tanah (0,76)
        assertTrue(m.layerBuckets.surfCount[0] > 0)
        assertTrue(m.layerBuckets.surfCount[1] > 0)
        assertTrue(m.layerBuckets.surfCount[2] > 0)
        assertEquals(0.76f, m.verts[m.layerBuckets.surfStart[0] * 4 + 3], 1e-4f)
        assertEquals(1.00f, m.verts[m.layerBuckets.surfStart[1] * 4 + 3], 1e-4f)
        assertEquals(1.14f, m.verts[m.layerBuckets.surfStart[2] * 4 + 3], 1e-4f)
        // Polisi tidur 3D: 3 strip × 6 verteks = 18 verteks pada Z_BUMP
        assertEquals(18, m.railStart - m.bumpStart)
        assertEquals(RoadGeometry.Z_BUMP, m.verts[m.bumpStart * 4 + 2], 1e-5f)
        // OverpassClient parser
        assertEquals(1, OverpassClient.layerOf(null, bridge = true, tunnel = false))
        assertEquals(-1, OverpassClient.layerOf(null, bridge = false, tunnel = true))
        assertEquals(2, OverpassClient.layerOf("2", bridge = false, tunnel = false))
        assertEquals(RoadGeometry.SURFACE_CONCRETE, OverpassClient.surfaceOf("concrete"))
        assertEquals(RoadGeometry.SURFACE_PAVING, OverpassClient.surfaceOf("paving_stones"))
        assertEquals(RoadGeometry.SURFACE_UNPAVED, OverpassClient.surfaceOf("gravel"))
    }

    @Test
    fun fase2_busway_turnLanes_cycleway_andSidewalk() {
        val tags = org.json.JSONObject("""{
            "bus:lanes": "no|no|designated",
            "turn:lanes": "left|through|through;right",
            "sidewalk": "both",
            "cycleway:left": "lane"
        }""")
        val busM = OverpassClient.busLaneMaskOf(tags, 3)
        assertEquals(4, busM)                                // bit 2 = lajur kanan khusus TransJakarta
        assertEquals(3, OverpassClient.sideMaskOf(tags, "sidewalk"))
        assertEquals(1, OverpassClient.sideMaskOf(tags, "cycleway"))
        val turns = OverpassClient.turnLanesOf(tags)!!
        assertEquals(RoadGeometry.TURN_LEFT, turns[0].toInt())
        assertEquals(RoadGeometry.TURN_THROUGH, turns[1].toInt())
        assertEquals(RoadGeometry.TURN_THROUGH or RoadGeometry.TURN_RIGHT, turns[2].toInt())

        val urban = RoadWay("primary", doubleArrayOf(
            RoadGeometry.latOf(-40.0, lat0), RoadGeometry.lonOf(0.0, lon0, lat0),
            RoadGeometry.latOf(40.0, lat0), RoadGeometry.lonOf(0.0, lon0, lat0)
        ), maxFwd = 60, maxBwd = -1, lanes = 3, busLaneMask = busM, sidewalkMask = 3, cyclewayMask = 1, turnLanes = turns)
        val m = RoadGeometry.build(listOf(urban), lat0, lon0, 600.0, 40_000, 1, drawLaneMarks = true)
        assertTrue("jalur busway harus tergambar", m.cycleStart > m.busStart)
        assertTrue("jalur sepeda harus tergambar", m.sidewalkStart > m.cycleStart)
        assertTrue("trotoar harus tergambar", m.wallStart > m.sidewalkStart)
        assertEquals(RoadGeometry.Z_BUS_LANE, m.verts[m.busStart * 4 + 2], 1e-5f)
        assertEquals(RoadGeometry.Z_CYCLE, m.verts[m.cycleStart * 4 + 2], 1e-5f)
        assertEquals(RoadGeometry.Z_SIDEWALK, m.verts[m.sidewalkStart * 4 + 2], 1e-5f)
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
