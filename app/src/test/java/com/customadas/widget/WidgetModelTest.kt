package com.customadas.widget

import com.customadas.nav.Maneuver
import com.customadas.nav.NavSource
import com.customadas.nav.NavState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WidgetModelTest {

    /** Ekspektasi di kelas ini ditulis dalam bahasa Indonesia (v1.8: default app = English). */
    @org.junit.Before fun useIndonesian() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.ID }
    @org.junit.After fun resetLanguage() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.EN }

    private fun nav(dist: Float, m: Maneuver = Maneuver.RIGHT) = NavState(
        source = NavSource.OSM, maneuver = m, distToManeuverM = dist, instruction = "Belok kanan ke Jl. Sudirman",
        roadName = "Jl. Sudirman", etaEpochMs = 0L, etaText = "", remainingM = 1200f, icon = null,
        routeActive = true, offRoute = false, diverged = false, arrived = false, destination = "Monas", status = ""
    )

    @Test
    fun noiseDoesNotChangeModel() {
        val a = WidgetModel.of(false, 61.3f, 23.1f, 0, 0, nav(352f))
        val b = WidgetModel.of(false, 60.8f, 24.4f, 0, 0, nav(348f))
        assertEquals(a, b)                     // 61 km/h, "Depan 25 m", "350 m"
        assertEquals("Depan 25 m", a.leadText)
        assertEquals("350 m", a.distText)
    }

    @Test
    fun visibleChangesChangeModel() {
        val base = WidgetModel.of(false, 60f, 30f, 0, 0, null)
        assertNotEquals(base, WidgetModel.of(false, 62f, 30f, 0, 0, null))
        assertNotEquals(base, WidgetModel.of(false, 60f, 40f, 0, 0, null))
        assertNotEquals(base, WidgetModel.of(false, 60f, 30f, 1, 0, null))
        assertNotEquals(base, WidgetModel.of(true, 60f, 30f, 0, 0, null))
        assertNotEquals(base, WidgetModel.of(false, 60f, 30f, 0, 0, nav(200f)))
    }

    @Test
    fun speedLimit() {
        val a = WidgetModel.of(false, 70f, 0f, 0, 0, null, limitKmh = 60, overspeed = true)
        assertEquals(60, a.limitKmh); assertEquals(true, a.overspeed)
        assertNotEquals(a, WidgetModel.of(false, 70f, 0f, 0, 0, null, limitKmh = 80))
        assertEquals(false, WidgetModel.of(false, 70f, 0f, 0, 0, null, limitKmh = 0, overspeed = true).overspeed)
    }

    @Test
    fun alertPriorityAndLead() {
        assertEquals(3, WidgetModel.alertOf(2, 1))
        assertEquals(2, WidgetModel.alertOf(1, 2))
        assertEquals(1, WidgetModel.alertOf(1, 0))
        assertEquals(0, WidgetModel.alertOf(0, 0))
        assertEquals("", WidgetModel.leadText(Float.NaN))
        assertEquals("", WidgetModel.leadText(-1f))
        assertEquals("", WidgetModel.leadText(200f))
        assertEquals("Depan 5 m", WidgetModel.leadText(1.2f))
        assertEquals("Depan 80 m", WidgetModel.leadText(78f))
        assertEquals(0, WidgetModel.of(false, Float.NaN, 0f, 0, 0, null).speedKmh)
    }

    /** v1.21: widget kecil (min 250×110 dp) memakai tata letak ringkas; 4×2 (±340×150) penuh; ukuran tak diketahui = penuh. */
    @Test
    fun compactLayout_bySize() {
        assertTrue(WidgetModel.compactLayout(250, 110))
        assertTrue(WidgetModel.compactLayout(340, 120))   // lebar cukup, tinggi kurang
        assertTrue(WidgetModel.compactLayout(280, 150))   // tinggi cukup, lebar kurang
        assertFalse(WidgetModel.compactLayout(340, 150))
        assertFalse(WidgetModel.compactLayout(WidgetModel.FULL_MIN_W_DP, WidgetModel.FULL_MIN_H_DP))
        assertFalse(WidgetModel.compactLayout(0, 0))
        // ringkas minimum = minResize di widget_adas_info.xml
        assertTrue(WidgetModel.SMALL_MIN_W_DP <= 180 && WidgetModel.SMALL_MIN_H_DP <= 90)
    }
}
