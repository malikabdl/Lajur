package com.customadas.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GeocodeQueryTest {
    @Test fun googleStyleAddressGetsStreetPlusCity() {
        val v = GeocodeQuery.variants("Jl. Kemang Raya No. 10, RT.1/RW.2, Bangka, Kec. Mampang Prpt., Kota Jakarta Selatan, Daerah Khusus Ibukota Jakarta 12730")
        assertEquals("Jl. Kemang Raya No. 10, RT.1/RW.2, Bangka, Kec. Mampang Prpt., Kota Jakarta Selatan, Daerah Khusus Ibukota Jakarta 12730", v[0])
        assertEquals("Jalan Kemang Raya, Bangka, Mampang Prpt, Jakarta Selatan, Jakarta", v[1])
        assertEquals("Jalan Kemang Raya, Jakarta", v[2])
        assertEquals("Jalan Kemang Raya", v[3])
        assertEquals(GeocodeQuery.MAX_VARIANTS, v.size)
    }

    @Test fun simplePlaceNameIsSingleVariant() {
        assertEquals(listOf("Monas"), GeocodeQuery.variants("  Monas "))
        assertEquals(listOf("Stasiun Bogor"), GeocodeQuery.variants("Stasiun Bogor"))
    }

    @Test fun abbreviationsExpandedAndNumbersDropped() {
        val v = GeocodeQuery.variants("Gg. Mawar No 5A, Depok")
        assertTrue(v.contains("Gang Mawar, Depok"))
        assertTrue(v.contains("Gang Mawar"))
        assertEquals(listOf("Jalan Margonda Raya", "Depok"), GeocodeQuery.parts("Jl Margonda Raya, Kota Depok 16424"))
    }

    @Test fun rtRwAndIndonesiaRemoved() {
        assertEquals(listOf("Jalan Melati", "Bogor"), GeocodeQuery.parts("Jln. Melati RT 03 / RW 07, Kab. Bogor, Indonesia"))
    }

    @Test fun emptyQuery() {
        assertEquals(emptyList<String>(), GeocodeQuery.variants("   "))
    }
}
