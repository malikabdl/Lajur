package com.customadas.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RouteClientTest {

    /** Ekspektasi di kelas ini ditulis dalam bahasa Indonesia (v1.8: default app = English). */
    @org.junit.Before fun useIndonesian() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.ID }
    @org.junit.After fun resetLanguage() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.EN }

    @Test
    fun polyline_officialVector() {
        // vektor resmi Google (presisi 1e5); didekode dengan presisi 1e6 → nilai / 10
        val p = RouteClient.decodePolyline6("_p~iF~ps|U_ulLnnqC_mqNvxq`@")
        val exp = doubleArrayOf(3.85, -12.02, 4.07, -12.095, 4.3252, -12.6453)
        assertEquals(6, p.size)
        for (i in exp.indices) assertEquals(exp[i], p[i], 1e-9)
    }

    @Test
    fun polyline6_roundTrip() {
        val c = doubleArrayOf(-6.195123, 106.822987, -6.19601, 106.823, -6.2, 106.81)
        val d = RouteClient.decodePolyline6(NavTestUtil.encode6(c))
        for (i in c.indices) assertEquals(c[i], d[i], 1e-7)
    }

    private fun step(type: String, mod: String, name: String, lat: Double, lon: Double, exit: Int = 0) =
        """{"name":"$name","distance":10,"maneuver":{"type":"$type","modifier":"$mod","exit":$exit,"location":[$lon,$lat]}}"""

    @Test
    fun parse_stepsMappedAndFiltered() {
        val la = doubleArrayOf(NavTestUtil.lat(0.0), NavTestUtil.lat(200.0), NavTestUtil.lat(400.0), NavTestUtil.lat(400.0))
        val lo = doubleArrayOf(NavTestUtil.lon(0.0), NavTestUtil.lon(0.0), NavTestUtil.lon(0.0), NavTestUtil.lon(300.0))
        val geom = NavTestUtil.encode6(doubleArrayOf(la[0], lo[0], la[1], lo[1], la[2], lo[2], la[3], lo[3]))
        val steps = listOf(
            step("depart", "", "Jl. A", la[0], lo[0]),
            step("new name", "straight", "Jl. B", la[1], lo[1]),          // dibuang
            step("turn", "straight", "Jl. C", la[1], lo[1]),              // dibuang (lurus di simpang)
            step("turn", "right", "Jl. M.H. Thamrin", la[2], lo[2]),
            step("arrive", "", "", la[3], lo[3])
        ).joinToString(",")
        val json = """{"code":"Ok","routes":[{"geometry":"$geom","duration":120.5,"distance":700,"legs":[{"steps":[$steps]}]}]}"""
        val r = RouteClient.parse(json, "Monas")!!
        assertEquals(4, r.size)
        assertEquals(3, r.steps.size)
        assertEquals(Maneuver.RIGHT, r.steps[1].maneuver)
        assertEquals("Belok kanan ke Jl. M.H. Thamrin", r.steps[1].instruction)
        assertEquals(2, r.steps[1].pointIndex)
        assertEquals(400.0, r.steps[1].alongM, 1.0)
        assertEquals(700.0, r.lengthM, 1.5)
        assertEquals(Maneuver.ARRIVE, r.steps[2].maneuver)
        assertEquals("Monas", r.destName)
    }

    @Test
    fun parse_noRoute() {
        assertNull(RouteClient.parse("""{"code":"NoRoute","routes":[]}""", "x"))
    }

    @Test
    fun indonesianInstructions() {
        assertEquals("Di bundaran, ambil keluar ke-2 ke Jl. Sudirman", RouteClient.instruction("roundabout", "right", "Jl. Sudirman", 2))
        assertEquals("Tetap di kiri", RouteClient.instruction("fork", "slight left", "", 0))
        assertEquals("Putar balik", RouteClient.instruction("turn", "uturn", "", 0))
        assertEquals("Agak ke kiri ke Tol Dalam Kota", RouteClient.instruction("turn", "slight left", "Tol Dalam Kota", 0))
        assertEquals("Tiba di tujuan", RouteClient.instruction("arrive", "", "x", 0))
        assertEquals(Maneuver.KEEP_RIGHT, RouteClient.maneuverOf("off ramp", "slight right"))
        assertEquals(Maneuver.ROUNDABOUT, RouteClient.maneuverOf("rotary", "left"))
    }
}
