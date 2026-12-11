package com.customadas.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PlateParserTest {

    @Test
    fun `parses standard Indonesian plates`() {
        val plates = PlateParser.extractPlates(listOf("B 1234 ABC", "08·28", "TOYOTA AVANZA"))
        assertEquals(listOf("B 1234 ABC"), plates)
    }

    @Test
    fun `parses two-letter regional prefix and compact OCR output`() {
        val plates = PlateParser.extractPlates(listOf("DK890XY", "11.27"))
        assertEquals(listOf("DK 890 XY"), plates)
    }

    @Test
    fun `auto-corrects common OCR confusions by slot`() {
        // '8' di posisi prefiks -> 'B', 'Z' di posisi angka -> '2', '0' di posisi angka sudah angka
        val plates = PlateParser.extractPlates(listOf("8 1Z34 ABC"))
        assertTrue("expected B 1234 ABC in $plates", plates.contains("B 1234 ABC"))

        val plates2 = PlateParser.extractPlates(listOf("AB 4O12 K"))
        assertTrue("expected AB 4012 K in $plates2", plates2.contains("AB 4012 K"))
    }

    @Test
    fun `ignores tax expiry dates and car brand emblems`() {
        val plates = PlateParser.extractPlates(listOf("08.28", "12-29", "AVANZA", "XPANDER", "HYBRID"))
        assertTrue("expected empty, got $plates", plates.isEmpty())
    }

    @Test
    fun `handles presidential or diplomatic plates`() {
        val plates = PlateParser.extractPlates(listOf("RI 1"))
        assertEquals(listOf("RI 1"), plates)
    }
}
