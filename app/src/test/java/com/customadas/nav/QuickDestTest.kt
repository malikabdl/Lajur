package com.customadas.nav

import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.4 (F4): jarak garis lurus untuk kartu Rumah/Kantor (tanpa jaringan). */
class QuickDestTest {

    /** Ekspektasi di kelas ini ditulis dalam bahasa Indonesia (v1.8: default app = English). */
    @org.junit.Before fun useIndonesian() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.ID }
    @org.junit.After fun resetLanguage() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.EN }
    private val monas = Place("Kantor", "", -6.1754, 106.8272)

    @Test
    fun labels() {
        assertEquals("di sini", QuickDest.distanceLabel(-6.1754, 106.8272, monas))
        assertEquals("≈ 350 m", QuickDest.distanceLabel(-6.1754 - 350.0 / 111_195.0, 106.8272, monas))
        assertEquals("≈ 5,6 km", QuickDest.distanceLabel(-6.2254, 106.8272, monas))
        val far = QuickDest.distanceLabel(-6.9175, 107.6191, monas)   // Bandung, > 100 km → tanpa desimal
        assertEquals(true, far.matches(Regex("≈ 1[0-9]{2} km")))
        assertEquals("", QuickDest.distanceLabel(Double.NaN, 106.8, monas))
    }
}
