package com.customadas.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.json.JSONObject

class RoadFeatureTest {
    private val lat0 = -6.2
    private val lon0 = 106.8

    private fun way(type: String, vararg en: Double, lanes: Int = 0, bridge: Boolean = false, tunnel: Boolean = false): RoadWay {
        val c = DoubleArray(en.size)
        for (i in 0 until en.size / 2) {
            c[2 * i] = RoadGeometry.latOf(en[2 * i + 1], lat0)
            c[2 * i + 1] = RoadGeometry.lonOf(en[2 * i], lon0, lat0)
        }
        return RoadWay(type, c, lanes = lanes, bridge = bridge, tunnel = tunnel)
    }

    private fun at(kind: Int, e: Double, n: Double, text: String = "") =
        RoadFeature(kind, RoadGeometry.latOf(n, lat0), RoadGeometry.lonOf(e, lon0, lat0), text)

    private val json = """
    {"elements":[
      {"type":"node","id":1,"lat":-6.2,"lon":106.8,"tags":{"highway":"traffic_signals"}},
      {"type":"node","id":2,"lat":-6.201,"lon":106.8,"tags":{"highway":"crossing","crossing":"zebra"}},
      {"type":"node","id":3,"lat":-6.202,"lon":106.8,"tags":{"highway":"crossing","crossing":"unmarked"}},
      {"type":"node","id":4,"lat":-6.203,"lon":106.8,"tags":{"railway":"level_crossing"}},
      {"type":"node","id":5,"lat":-6.204,"lon":106.8,"tags":{"traffic_calming":"hump"}},
      {"type":"node","id":6,"lat":-6.205,"lon":106.8,"tags":{"highway":"motorway_junction","ref":"14","exit_to":"Cikampek"}},
      {"type":"way","id":7,"center":{"lat":-6.3,"lon":107.1},"tags":{"highway":"rest_area","name":"Rest Area KM 57"}},
      {"type":"way","id":8,"tags":{"highway":"primary","lanes":"2;3","bridge":"yes"},
       "geometry":[{"lat":-6.2,"lon":106.8},{"lat":-6.21,"lon":106.8}]},
      {"type":"way","id":9,"tags":{"highway":"primary","tunnel":"building_passage"},
       "geometry":[{"lat":-6.2,"lon":106.8},{"lat":-6.21,"lon":106.8}]}
    ]}""".trimIndent()

    @Test
    fun parseFeatures_allKinds_dropsUnmarked() {
        val f = OverpassClient.parseFeatures(json)
        assertEquals(listOf(FeatureKind.SIGNAL, FeatureKind.CROSSING, FeatureKind.RAIL, FeatureKind.BUMP,
            FeatureKind.EXIT, FeatureKind.REST), f.map { it.kind })
        assertEquals("14 · Cikampek", f[4].text)
        assertEquals("Rest Area KM 57", f[5].text)
        assertEquals(-6.3, f[5].lat, 1e-9)                  // pusat dari `out center`
    }

    @Test
    fun parseWays_lanesBridgeTunnel_restAreaNotARoad() {
        val ways = OverpassClient.parse(json)
        assertEquals(2, ways.size)
        assertEquals(2, ways[0].lanes)                      // "2;3" → 2
        assertTrue(ways[0].bridge)
        assertFalse(ways[1].tunnel)                         // building_passage bukan terowongan
        val cell = OverpassClient.parseCell(json)
        assertEquals(6, cell.features.size)
    }

    @Test
    fun lanesOf_tolerant() {
        assertEquals(3, OverpassClient.lanesOf("3 "))
        assertEquals(2, OverpassClient.lanesOf("2.5"))
        assertEquals(2, OverpassClient.lanesOf("2;3"))
        assertEquals(0, OverpassClient.lanesOf("dua"))
        assertEquals(0, OverpassClient.lanesOf(""))
        assertEquals(0, OverpassClient.lanesOf(null))
        assertEquals(0, OverpassClient.lanesOf("40"))
    }

    @Test
    fun exitText_refAndName() {
        assertEquals("14", OverpassClient.exitText(JSONObject("""{"ref":"14"}""")))
        assertEquals("Cikampek", OverpassClient.exitText(JSONObject("""{"name":"Cikampek"}""")))
        assertEquals("", OverpassClient.exitText(JSONObject("{}")))
    }

    @Test
    fun widthFromLanes() {
        assertEquals(8f, RoadGeometry.widthOf("primary", 0), 0f)            // tanpa tag: per kelas
        assertEquals(19.2f, RoadGeometry.widthOf("primary", 6), 1e-4f)
        assertEquals(3 * 3.2f + 1f, RoadGeometry.widthOf("motorway", 3), 1e-4f)
        assertEquals(10 * 3.2f + 1f, RoadGeometry.widthOf("motorway", 10), 1e-4f)
        assertEquals(0f, RoadGeometry.widthOf("footway", 2), 0f)           // tipe tidak digambar tetap tidak
        assertEquals(12.8f, OverpassClient.widthOf("12.8 m"), 1e-4f)
        assertEquals(0f, OverpassClient.widthOf("1.5"), 0f)                // terlalu sempit (< 2,5 m) diabaikan
    }

    @Test
    fun featurePoints_groupedWithRoadDirection() {
        val road = way("motorway", 0.0, -200.0, 0.0, 200.0)
        val fp = FeaturePoints.build(listOf(at(FeatureKind.SIGNAL, 3.0, 50.0), at(FeatureKind.SIGNAL, 3.0, 50.0),
            at(FeatureKind.EXIT, 2.0, 100.0, "14")), listOf(road), lat0, lon0)
        assertEquals(1, fp[FeatureKind.SIGNAL].count)                       // duplikat dibuang
        assertEquals(0f, fp[FeatureKind.SIGNAL].roadDeg[0], 0.5f)           // jalan utara-selatan
        assertTrue(fp[FeatureKind.EXIT].major[0])
        assertEquals(0, fp[FeatureKind.RAIL].count)
    }

    @Test
    fun mesh_zebraRailAndWallLayers() {
        val road = way("primary", 0.0, -100.0, 0.0, 100.0, lanes = 4, bridge = true)
        val m = RoadGeometry.build(listOf(road), lat0, lon0, 600.0, 50_000, 1,
            listOf(at(FeatureKind.CROSSING, 1.0, 20.0), at(FeatureKind.RAIL, -1.0, -30.0), at(FeatureKind.CROSSING, 60.0, 0.0)))
        val zebraVerts = m.railStart - m.markStart
        // lebar 12,8 m → 12 garis × 2 segitiga × 3 verteks; crossing 60 m dari jalan diabaikan
        assertEquals(12 * 6, zebraVerts)
        // v1.12 (P1-7): ballast + bantalan berkala + 2 batang rel baja (> 3 quad lama)
        val railVerts = m.wallStart - m.railStart
        assertTrue("rel harus punya ballast + bantalan + 2 rel ($railVerts)", railVerts > 10 * 6 && railVerts % 6 == 0)
        assertTrue(m.vertCount > m.wallStart)                               // dinding jembatan
        // dinding per ruas: hanya digambar saat ego di ruas itu (flyover menyilang tidak jadi tembok)
        assertEquals(1, m.wallWays.size)
        assertEquals(m.wallStart, m.wallWays.first[0])
        assertEquals(m.vertCount - m.wallStart, m.wallWays.count[0])
        assertTrue(m.wallWays.contains(0, 0f, 0f))
        assertFalse(m.wallWays.contains(0, 40f, 0f))
        // zebra di atas aspal, di bawah rute
        val z = m.verts[m.markStart * RoadGeometry.FLOATS_PER_VERT + 2]
        assertEquals(RoadGeometry.Z_MARK, z, 0f)
        assertTrue(z < com.customadas.nav.RouteGeometry.Z_RIBBON)
        // tanpa tanda: lapisan kosong (kompatibel)
        val plain = RoadGeometry.build(listOf(way("primary", 0.0, -100.0, 0.0, 100.0)), lat0, lon0, 600.0, 50_000, 1)
        assertEquals(plain.vertCount, plain.markStart)
        assertEquals(plain.vertCount, plain.wallStart)
    }

    @Test
    fun tunnelZones_contains() {
        val t = TunnelZones.build(listOf(way("primary", 0.0, 0.0, 0.0, 300.0, tunnel = true), way("primary", 50.0, 0.0, 50.0, 300.0)),
            lat0, lon0)
        assertTrue(t.contains(1f, 100f))
        assertTrue(t.contains(5.5f, 100f))                                  // 4 m + 2 m toleransi
        assertFalse(t.contains(50f, 100f))
        assertFalse(t.contains(0f, 320f))
    }

    @Test
    fun fase4_cellv5_school_hazard_andMaxHeight() {
        val cell = OverpassClient.Cell(-620, 10680)
        assertTrue(cell.key.startsWith("cellv6_"))
        assertTrue(cell.oldKeys.first().startsWith("cellv5_"))
        assertTrue(cell.oldKeys.any { it.startsWith("cellv4_") })

        val json = """{"elements":[
            {"type":"way","center":{"lat":-6.2,"lon":106.8},"tags":{"amenity":"school","name":"SDN 01"}},
            {"type":"node","lat":-6.201,"lon":106.8,"tags":{"hazard":"curve"}}
        ]}"""
        val feats = OverpassClient.parseFeatures(json)
        assertEquals(2, feats.size)
        assertEquals(FeatureKind.SCHOOL, feats[0].kind)
        assertEquals("SDN 01", feats[0].text)
        assertEquals(FeatureKind.HAZARD, feats[1].kind)
        assertEquals("curve", feats[1].text)

        val tz = java.util.TimeZone.getTimeZone("Asia/Jakarta")
        val cal = java.util.Calendar.getInstance(tz)
        cal.set(2026, java.util.Calendar.DECEMBER, 7, 8, 0, 0)   // Senin 08:00
        assertTrue(com.customadas.assist.FeatureAlerts.isSchoolHours(cal.timeInMillis, tz))
        cal.set(2026, java.util.Calendar.DECEMBER, 7, 21, 0, 0)  // Senin 21:00
        assertFalse(com.customadas.assist.FeatureAlerts.isSchoolHours(cal.timeInMillis, tz))
        cal.set(2026, java.util.Calendar.DECEMBER, 6, 8, 0, 0)   // Minggu 08:00
        assertFalse(com.customadas.assist.FeatureAlerts.isSchoolHours(cal.timeInMillis, tz))

        assertEquals(3.5f, OverpassClient.maxHeightOf("3.5 m"), 1e-4f)
        assertEquals(0f, OverpassClient.maxHeightOf("0.5"), 0f)
        assertTrue(com.customadas.assist.FeatureAlerts.maxHeightExceeded(2.3f, 2.2f))
        assertFalse(com.customadas.assist.FeatureAlerts.maxHeightExceeded(3.5f, 2.2f))
        assertFalse(com.customadas.assist.FeatureAlerts.maxHeightExceeded(2.0f, 0f))
    }
}
