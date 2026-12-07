package com.customadas.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** v1.2.2: tujuan navigasi aktif bertahan saat proses app mati. */
class ActiveNavTest {

    private val monas = Place("Monumen Nasional", "Gambir, Jakarta", -6.1753924, 106.8271528)
    private val t0 = 1_800_000_000_000L

    @Test
    fun roundTrip() {
        assertEquals(monas, ActiveNav.parse(ActiveNav.toJson(monas, t0), t0 + 60_000))
    }

    @Test
    fun staleOrFutureIsIgnored() {
        val j = ActiveNav.toJson(monas, t0)
        assertEquals(monas, ActiveNav.parse(j, t0 + ActiveNav.MAX_AGE_MS))
        assertNull(ActiveNav.parse(j, t0 + ActiveNav.MAX_AGE_MS + 1))
        assertNull(ActiveNav.parse(j, t0 - 1))            // jam mundur / file dari masa depan
    }

    @Test
    fun invalidIsIgnored() {
        assertNull(ActiveNav.parse(null, t0))
        assertNull(ActiveNav.parse("", t0))
        assertNull(ActiveNav.parse("{rusak", t0))
        assertNull(ActiveNav.parse("""{"lat":95,"lon":106,"savedAt":$t0}""", t0))
        assertNull(ActiveNav.parse("""{"name":"x","savedAt":$t0}""", t0))
    }
}
