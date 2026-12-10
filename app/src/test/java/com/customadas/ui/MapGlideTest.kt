package com.customadas.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MapGlideTest {
    private val lat = -6.195
    private val lon = 106.823

    @Test
    fun angleDelta_takesShortestWay() {
        assertEquals(20f, MapGlide.angleDelta(350f, 10f), 1e-4f)
        assertEquals(-20f, MapGlide.angleDelta(10f, 350f), 1e-4f)
        assertEquals(0f, MapGlide.angleDelta(90f, 90f), 1e-4f)
    }

    @Test
    fun position_glidesOverDuration_thenStops() {
        val g = MapGlide(900L)
        g.setTarget(lat, lon, 0f, 0L)                       // fix pertama: langsung
        assertEquals(lat, g.lat, 1e-9)
        val lat2 = lat + 10.0 / 111_320.0                   // 10 m ke utara
        g.setTarget(lat2, lon, 0f, 1000L)
        assertTrue(g.step(1450L, 50L))
        assertEquals(lat + 5.0 / 111_320.0, g.lat, 1e-8)    // setengah jalan
        assertFalse(g.step(1900L, 50L))
        assertEquals(lat2, g.lat, 1e-12)
    }

    @Test
    fun bearing_turnsThroughNorthNotTheLongWay() {
        val g = MapGlide(1000L)
        g.setTarget(lat, lon, 350f, 0L)
        g.setTarget(lat, lon, 10f, 100L)
        g.step(600L, 50L)
        assertEquals(0f, MapGlide.angleDelta(0f, g.bearing), 0.5f)   // lewat 0°, bukan 180°
    }

    @Test
    fun bigJump_snapsWithoutAnimation() {
        val g = MapGlide()
        g.setTarget(lat, lon, 0f, 0L)
        g.setTarget(lat + 0.01, lon, 0f, 1000L)             // ±1,1 km
        assertEquals(lat + 0.01, g.lat, 1e-12)
        assertFalse(g.step(1000L, 50L))
    }

    @Test
    fun zoom_movesAtFixedRate() {
        val g = MapGlide()
        g.setZoom(17.5)
        assertEquals(17.5, g.zoom, 1e-9)
        g.setZoom(16.0)
        assertTrue(g.step(0L, 200L))
        assertEquals(17.2, g.zoom, 1e-9)                    // 1,5 / s × 0,2 s
        repeat(10) { g.step(0L, 200L) }
        assertEquals(16.0, g.zoom, 1e-9)
    }

    @Test
    fun lookAhead_putsCarAtTwoThirdsOfPanel() {
        // panel 800 px, 240 dpi (×1,5), zoom 17 di Jakarta → ±0,8 m/px → pusat ±109 m di depan mobil
        val m = MapGlide.lookAheadMeters(800, lat, 17.0, 1.5f)
        assertEquals(800 * 0.17 * MapGlide.metersPerPx(lat, 17.0, 1.5f), m, 1e-9)
        assertTrue(m in 50.0..130.0)
        val out = DoubleArray(2)
        MapGlide.ahead(lat, lon, 90f, 100.0, out)             // ke timur
        assertEquals(lat, out[0], 1e-9)
        assertEquals(100.0, MapGlide.distanceM(lat, lon, out[0], out[1]), 0.01)
        assertEquals(0.0, MapGlide.lookAheadMeters(0, lat, 17.0, 1.5f), 0.0)
    }
}
