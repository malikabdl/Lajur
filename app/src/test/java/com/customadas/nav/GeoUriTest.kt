package com.customadas.nav

import com.customadas.ui.LayoutMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GeoUriTest {

    private fun coord(u: String) = (GeoUri.parse(u) as GeoUri.Result.Coord).place

    @Test
    fun plainCoordinates() {
        val p = coord("geo:-6.175392,106.827153")
        assertEquals(-6.175392, p.lat, 1e-9)
        assertEquals(106.827153, p.lon, 1e-9)
        assertEquals("-6.17539, 106.82715", p.name)
        assertEquals(106.8, coord("geo:-6.2,106.8?z=17").lon, 1e-9)
        assertEquals(-6.2, coord("geo:-6.2,106.8;u=35").lat, 1e-9)
    }

    @Test
    fun queryWithCoordinatesAndLabel() {
        val p = coord("geo:0,0?q=-6.1753924,106.8271528(Monumen%20Nasional)")
        assertEquals(-6.1753924, p.lat, 1e-9)
        assertEquals("Monumen Nasional", p.name)
    }

    @Test
    fun textQuery() {
        assertEquals(GeoUri.Result.Query("Monas Jakarta"), GeoUri.parse("geo:0,0?q=Monas+Jakarta"))
        assertEquals(GeoUri.Result.Query("Jl. Sudirman"), GeoUri.parse("geo:-6.2,106.8?q=Jl.%20Sudirman"))
    }

    @Test
    fun invalid() {
        assertNull(GeoUri.parse(null))
        assertNull(GeoUri.parse("https://maps.google.com"))
        assertNull(GeoUri.parse("geo:0,0"))
        assertNull(GeoUri.parse("geo:abc"))
        assertNull(GeoUri.parse("geo:95,200"))
    }

    @Test
    fun layoutMode() {
        assertFalse(LayoutMode.isCompact(1280f, 480f, true))     // layar penuh TS10s (1920×720 @ 1,5)
        assertTrue(LayoutMode.isCompact(640f, 480f, true))       // kartu homescreen
        assertTrue(LayoutMode.isCompact(1280f, 300f, true))      // jendela pendek
        assertTrue(LayoutMode.isCompact(1280f, 480f, false))     // virtual display launcher
        assertTrue(LayoutMode.isCompact(719f, 465f, true, multiWindow = true))   // kartu launcher TS10s (freeform)
        assertFalse(LayoutMode.isCompact(1333f, 800f, true, multiWindow = false)) // layar penuh TS10s 2000×1200
    }
}
