package com.customadas.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NavNotificationParserTest {

    @Test
    fun googleMaps_indonesian_distanceInTitle() {
        val p = NavNotificationParser.parse("300 m", "Belok kanan ke Jl. M.H. Thamrin", "12 mnt · 5,2 km · Tiba 10.45", null)!!
        assertEquals(300f, p.distanceM, 0f)
        assertEquals("Belok kanan ke Jl. M.H. Thamrin", p.instruction)
        assertEquals("Jl. M.H. Thamrin", p.roadName)
        assertEquals(Maneuver.RIGHT, p.maneuver)
        assertEquals("12 mnt · 5,2 km · Tiba 10.45", p.etaText)
    }

    @Test
    fun googleMaps_english_kmWithComma_andDot() {
        val p = NavNotificationParser.parse("Turn left onto Jalan Sudirman", "1,2 km", null, null)!!
        assertEquals(1200f, p.distanceM, 0.01f)
        assertEquals(Maneuver.LEFT, p.maneuver)
        assertEquals("Jalan Sudirman", p.roadName)
        assertEquals(1500f, NavNotificationParser.parse("1.5 km", "Keep right", null, null)!!.distanceM, 0.01f)
        assertEquals(Maneuver.KEEP_RIGHT, NavNotificationParser.parse("1.5 km", "Keep right", null, null)!!.maneuver)
    }

    @Test
    fun waze_style_combinedLine() {
        val p = NavNotificationParser.parse("Dalam 150 m belok kiri", "Jl. Gatot Subroto", null, null)!!
        assertEquals(150f, p.distanceM, 0f)
        assertEquals(Maneuver.LEFT, p.maneuver)
        assertEquals("Belok kiri", p.instruction)
        assertEquals("Jl. Gatot Subroto", p.roadName)
    }

    @Test
    fun maneuvers() {
        assertEquals(Maneuver.UTURN, NavNotificationParser.maneuverOf("Putar balik di Jl. Casablanca"))
        assertEquals(Maneuver.ROUNDABOUT, NavNotificationParser.maneuverOf("Di bundaran, ambil jalan keluar ke-2"))
        assertEquals(Maneuver.SLIGHT_RIGHT, NavNotificationParser.maneuverOf("Belok agak ke kanan"))
        assertEquals(Maneuver.SHARP_LEFT, NavNotificationParser.maneuverOf("Belok tajam ke kiri"))
        assertEquals(Maneuver.ARRIVE, NavNotificationParser.maneuverOf("Anda telah tiba"))
        assertEquals(Maneuver.STRAIGHT, NavNotificationParser.maneuverOf("Lanjutkan lurus"))
        assertEquals(Maneuver.KEEP_LEFT, NavNotificationParser.maneuverOf("Tetap di kiri"))
    }

    @Test
    fun nothingUseful() {
        assertNull(NavNotificationParser.parse("", "  ", null, null))
        assertNull(NavNotificationParser.parse("·", null, null, null))
        assertEquals(NavSource.WAZE, NavNotificationParser.sourceOf("com.waze"))
        assertNull(NavNotificationParser.sourceOf("com.whatsapp"))
    }
}
