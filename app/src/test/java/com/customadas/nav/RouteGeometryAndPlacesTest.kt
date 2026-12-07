package com.customadas.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class RouteGeometryAndPlacesTest {

    @Test
    fun ribbonLayoutAndWidth() {
        val r = NavTestUtil.route(doubleArrayOf(0.0, 0.0, 0.0, 100.0, 100.0, 100.0),
            listOf(0 to Maneuver.DEPART, 1 to Maneuver.RIGHT, 2 to Maneuver.ARRIVE))
        val m = RouteGeometry.build(r, 7)
        assertEquals(2, m.segCount)
        assertEquals(2 * RouteGeometry.VERTS_PER_SEG, m.arrowFirst)
        assertEquals(3, m.arrowCount)
        assertEquals(m.arrowFirst + 3 * RouteGeometry.VERTS_PER_ARROW, m.vertCount)
        // pita segmen 0 (utara): |x| = setengah lebar
        for (i in 0 until 6) assertEquals(RouteGeometry.HALF_W, abs(m.verts[i * 4]), 0.02f)
        // semua verteks di atas permukaan jalan
        for (i in 0 until m.vertCount) assertTrue(m.verts[i * 4 + 2] > 0.004f)
        // batas gambar: 60 m di depan dari awal → masih di segmen 0
        assertEquals(1, RouteGeometry.endSeg(r, 0, 0.0, 60.0))
        assertEquals(2, RouteGeometry.endSeg(r, 0, 0.0, 600.0))
    }

    @Test
    fun capacityCapped() {
        val n = RouteGeometry.MAX_SEGS + 50
        val en = DoubleArray(n * 2) { if (it % 2 == 0) 0.0 else (it / 2) * 2.0 }
        val m = RouteGeometry.build(NavTestUtil.route(en, listOf(0 to Maneuver.DEPART)), 1)
        assertTrue(m.vertCount <= RouteGeometry.MAX_VERTS)
        assertEquals(RouteGeometry.MAX_SEGS, m.segCount)
    }

    @Test
    fun nominatimParse() {
        val json = """[
          {"lat":"-6.1753924","lon":"106.8271528","name":"Monumen Nasional","display_name":"Monumen Nasional, Jalan Medan Merdeka, Gambir, Jakarta Pusat"},
          {"lat":"-6.19","lon":"106.82","display_name":"Bundaran HI, Menteng, Jakarta"},
          {"lat":"x","lon":"1"}
        ]"""
        val p = GeocodeClient.parse(json)
        assertEquals(2, p.size)
        assertEquals("Monumen Nasional", p[0].name)
        assertEquals("Jalan Medan Merdeka, Gambir, Jakarta Pusat", p[0].address)
        assertEquals(-6.1753924, p[0].lat, 1e-9)
        assertEquals("Bundaran HI", p[1].name)
    }

    @Test
    fun placesJsonRoundTrip() {
        val s = PlaceStore.Snapshot(Place("Rumah", "", -6.3, 106.7), null,
            listOf(Place("Monas", "Gambir", -6.175, 106.827), Place("GBK", "", -6.218, 106.802)))
        val back = PlaceStore.fromJson(PlaceStore.toJson(s))
        assertEquals(s.home, back.home)
        assertNull(back.work)
        assertEquals(s.recent, back.recent)
    }
}
