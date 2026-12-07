package com.customadas.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** v1.3: kartu belokan ringkas (judul jalan + sub-judul instruksi). */
class NavTextTest {

    @Test
    fun roundaboutSplitsRoadAndInstruction() {
        val ins = "Di bundaran, ambil keluar ke-2 ke Jalan Mohammad Husni Thamrin"
        val road = "Jalan Mohammad Husni Thamrin"
        assertEquals("Jl. Mohammad Husni Thamrin", NavText.title(ins, road))
        assertEquals("Di bundaran, ambil keluar ke-2", NavText.subtitle(ins, road))
    }

    @Test
    fun noRoadNameKeepsInstruction() {
        assertEquals("Belok kiri", NavText.title("Belok kiri", ""))
        assertEquals("", NavText.subtitle("Belok kiri", ""))
    }

    @Test
    fun instructionWithoutRoadShownAsSubtitle() {
        assertEquals("Belok kiri", NavText.subtitle("Belok kiri", "Jalan Medan Merdeka Selatan"))
        assertEquals("Berangkat", NavText.subtitle("Berangkat melalui Jalan Teluk Betung", "Jalan Teluk Betung"))
        assertEquals("", NavText.subtitle("Jl. Sudirman", "Jl. Sudirman"))
    }

    @Test
    fun shortRoadOnlyReplacesLeadingJalan() {
        assertEquals("Jl. Raya Bogor", NavText.shortRoad("Jalan Raya Bogor"))
        assertEquals("Gang Ikhlas", NavText.shortRoad("Gang Ikhlas"))
        assertEquals("Tol Jagorawi", NavText.shortRoad(" Tol Jagorawi "))
    }
}
