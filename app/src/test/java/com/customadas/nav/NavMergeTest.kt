package com.customadas.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavMergeTest {

    /** Ekspektasi di kelas ini ditulis dalam bahasa Indonesia (v1.8: default app = English). */
    @org.junit.Before fun useIndonesian() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.ID }
    @org.junit.After fun resetLanguage() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.EN }

    private val internal = InternalNav(Maneuver.RIGHT, 250f, "Belok kanan ke Jl. Thamrin", "Jl. Thamrin", 123L, 5200f,
        offRoute = true, arrived = false, destination = "Monas", status = "")
    private fun ext(ms: Long = 0) = ExternalNav(NavSource.GMAPS, 300f, "Belok kiri", "Jl. Sudirman", Maneuver.LEFT,
        "12 mnt", null, ms, "k")

    @Test
    fun externalWinsCard_internalKeepsRouteAndEta() {
        val s = NavMerge.merge(internal, ext(), diverged = false)!!
        assertEquals(NavSource.GMAPS, s.source)
        assertEquals(Maneuver.LEFT, s.maneuver)
        assertEquals(300f, s.distToManeuverM, 0f)
        assertEquals(123L, s.etaEpochMs)
        assertEquals(5200f, s.remainingM, 0f)
        assertTrue(s.routeActive)
        assertFalse(s.offRoute)
        assertEquals("Monas", s.destination)
    }

    @Test
    fun externalOnly_noRouteLine() {
        val s = NavMerge.merge(null, ext(), diverged = true)!!
        assertFalse(s.routeActive)
        assertFalse(s.diverged)
        assertTrue(s.remainingM.isNaN())
        assertEquals("12 mnt", s.etaText)
    }

    @Test
    fun internalOnly_andNothing() {
        val s = NavMerge.merge(internal, null, false)!!
        assertEquals(NavSource.OSM, s.source)
        assertTrue(s.offRoute)
        assertNull(NavMerge.merge(null, null, false))
    }

    @Test
    fun freshness() {
        assertTrue(NavMerge.isFresh(ext(1000), 6000))
        assertFalse(NavMerge.isFresh(ext(1000), 8000))
        assertFalse(NavMerge.isFresh(null, 0))
    }

    @Test
    fun roadNamesAndDivergence() {
        assertTrue(NavMerge.sameRoad("Jl. M.H. Thamrin", "Jalan MH Thamrin"))
        assertTrue(NavMerge.sameRoad("Jl. Sudirman", ""))
        assertFalse(NavMerge.sameRoad("Jl. Sudirman", "Jl. Gatot Subroto"))
        val d = NavMerge.Divergence()
        assertFalse(d.update("Jl. Sudirman", "Jl. Gatot Subroto", 0))
        assertFalse(d.update("Jl. Sudirman", "Jl. Gatot Subroto", 29_000))
        assertTrue(d.update("Jl. Sudirman", "Jl. Gatot Subroto", 31_000))
        assertFalse(d.update("Jl. Sudirman", "Jalan Sudirman", 32_000))
    }

    @Test
    fun voiceStages() {
        val v = VoicePlanner()
        assertEquals(0, v.next(1, 800f, 70f))
        assertEquals(VoicePlanner.STAGE_500, v.next(1, 480f, 70f))
        assertEquals(0, v.next(1, 450f, 70f))
        assertEquals(VoicePlanner.STAGE_200, v.next(1, 190f, 50f))
        assertEquals(VoicePlanner.STAGE_50, v.next(1, 48f, 30f))
        assertEquals(VoicePlanner.STAGE_NOW, v.next(1, 20f, 30f))
        assertEquals(0, v.next(1, 5f, 30f))
        // pelan: 500 m tidak diucapkan; langkah baru mulai lagi
        assertEquals(0, v.next(2, 480f, 40f))
        // lompat dari jauh langsung ke dekat (mis. setelah hitung ulang rute) → hanya tahap terdekat
        assertEquals(VoicePlanner.STAGE_50, v.next(3, 45f, 20f))
        assertEquals(0, v.next(3, 40f, 20f))
        assertEquals("Dalam 200 meter, belok kanan ke Jl. Thamrin", VoicePlanner.phrase(VoicePlanner.STAGE_200, 190f, "Belok kanan ke Jl. Thamrin"))
        assertEquals("Belok kanan", VoicePlanner.phrase(VoicePlanner.STAGE_NOW, 10f, "Belok kanan"))
    }
}
