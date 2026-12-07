package com.customadas.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.5 (G1): daftar belokan berikutnya. */
class UpcomingStepsTest {

    /** Ekspektasi di kelas ini ditulis dalam bahasa Indonesia (v1.8: default app = English). */
    @org.junit.Before fun useIndonesian() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.ID }
    @org.junit.After fun resetLanguage() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.EN }
    private fun route(vararg steps: RouteStep): Route {
        val lat = DoubleArray(10) { -6.2 + it * 0.001 }
        val lon = DoubleArray(10) { 106.8 }
        return Route(lat, lon, steps.toList(), 600.0, lat.last(), lon.last(), "Ancol")
    }

    private fun st(m: Maneuver, name: String, instr: String, along: Double) = RouteStep(0, m, 0, name, instr, along)

    private val r = route(
        st(Maneuver.DEPART, "Jalan A", "Berangkat", 0.0),
        st(Maneuver.ROUNDABOUT, "Jalan Mohammad Husni Thamrin", "Di bundaran, ambil keluar ke-2", 350.0),
        st(Maneuver.RIGHT, "Jalan Medan Merdeka Barat", "Belok kanan ke Jalan Medan Merdeka Barat", 750.0),
        st(Maneuver.LEFT, "Jalan Veteran", "Belok kiri ke Jalan Veteran", 1800.0),
        st(Maneuver.KEEP_RIGHT, "", "Tetap di kanan", 3000.0),
        st(Maneuver.RIGHT, "Jalan Gunung Sahari", "Belok kanan ke Jalan Gunung Sahari", 4200.0),
        st(Maneuver.ARRIVE, "", "Tiba di tujuan", 5100.0)
    )

    @Test fun distancesFromCarAndTitles() {
        val u = NavMerge.upcoming(r, 1, 120f)
        assertEquals(NavMerge.UPCOMING_MAX, u.size)
        assertEquals(120f, u[0].distM, 0.01f)
        assertEquals("Jl. Mohammad Husni Thamrin", u[0].title)
        assertEquals("Di bundaran, ambil keluar ke-2", u[0].subtitle)
        assertEquals(520f, u[1].distM, 0.01f)
        assertEquals("Belok kanan", u[1].subtitle)
        assertEquals("Tetap di kanan", u[3].title)
        assertEquals("", u[3].subtitle)
    }

    @Test fun arriveRowUsesDestinationName() {
        val u = NavMerge.upcoming(r, 5, 300f)
        assertEquals(2, u.size)
        assertEquals("Ancol", u[1].title)
        assertEquals("Tiba di tujuan", u[1].subtitle)
        assertEquals(1200f, u[1].distM, 0.01f)
    }

    @Test fun invalidIndexEmpty() {
        assertTrue(NavMerge.upcoming(r, -1, 0f).isEmpty())
        assertTrue(NavMerge.upcoming(r, 99, 0f).isEmpty())
    }
}
