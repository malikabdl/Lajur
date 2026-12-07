package com.customadas.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v1.4 (F3): baris "lalu …" = langkah sesudah belokan berikutnya. */
class ThenStepTest {

    /** Ekspektasi di kelas ini ditulis dalam bahasa Indonesia (v1.8: default app = English). */
    @org.junit.Before fun useIndonesian() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.ID }
    @org.junit.After fun resetLanguage() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.EN }

    private fun route(vararg steps: RouteStep): Route {
        val lat = DoubleArray(10) { -6.2 + it * 0.001 }
        val lon = DoubleArray(10) { 106.8 }
        return Route(lat, lon, steps.toList(), 600.0, lat.last(), lon.last(), "Tujuan")
    }

    private fun st(m: Maneuver, name: String, instr: String, along: Double) = RouteStep(0, m, 0, name, instr, along)

    @Test
    fun nextStepWithRoadNameAndGap() {
        val r = route(
            st(Maneuver.DEPART, "Jalan A", "Berangkat", 0.0),
            st(Maneuver.ROUNDABOUT, "Jalan Mohammad Husni Thamrin", "Di bundaran, ambil keluar ke-2", 350.0),
            st(Maneuver.RIGHT, "Jalan Medan Merdeka Barat", "Belok kanan ke Jalan Medan Merdeka Barat", 750.0)
        )
        val t = NavMerge.thenStep(r, 1)!!
        assertEquals(Maneuver.RIGHT, t.maneuver)
        assertEquals("Jl. Medan Merdeka Barat", t.title)
        assertEquals(400f, t.afterM, 0.01f)
    }

    @Test
    fun lastStepOrFarStepGivesNull() {
        val r = route(
            st(Maneuver.LEFT, "", "Belok kiri", 100.0),
            st(Maneuver.RIGHT, "Jalan Tol", "Belok kanan ke Jalan Tol", 100.0 + NavMerge.THEN_MAX_M + 1.0)
        )
        assertNull(NavMerge.thenStep(r, 1))   // tidak ada langkah sesudahnya
        assertNull(NavMerge.thenStep(r, 0))   // terlalu jauh
        assertNull(NavMerge.thenStep(r, -1))
    }

    @Test
    fun arriveAndUnnamedSteps() {
        val r = route(
            st(Maneuver.LEFT, "", "Belok kiri", 100.0),
            st(Maneuver.KEEP_RIGHT, "", "Tetap di kanan", 300.0),
            st(Maneuver.ARRIVE, "", "Tiba di tujuan", 500.0)
        )
        assertEquals("Tetap di kanan", NavMerge.thenStep(r, 0)!!.title)
        assertEquals("tiba di tujuan", NavMerge.thenStep(r, 1)!!.title)
    }
}
