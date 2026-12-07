package com.customadas.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Elm327Test {
    @Test
    fun parsesCommonFormats() {
        assertEquals(60, Elm327.parseSpeedKmh("41 0D 3C\r\r"))
        assertEquals(60, Elm327.parseSpeedKmh("410D3C"))
        assertEquals(0, Elm327.parseSpeedKmh("SEARCHING...\r41 0D 00\r"))
        assertEquals(255, Elm327.parseSpeedKmh("010D\r41 0D FF\r\r>"))      // echo aktif
        assertEquals(60, Elm327.parseSpeedKmh("7E8 03 41 0D 3C"))           // header CAN
        assertEquals(60, Elm327.parseSpeedKmh("7E803410D3C"))
        assertEquals(88, Elm327.parseSpeedKmh("7E8 03 41 0D 58\r7E9 03 41 0D 58"))
    }

    @Test
    fun rejectsErrors() {
        assertNull(Elm327.parseSpeedKmh("NO DATA"))
        assertNull(Elm327.parseSpeedKmh("UNABLE TO CONNECT"))
        assertNull(Elm327.parseSpeedKmh("?"))
        assertNull(Elm327.parseSpeedKmh("41 0D"))            // terpotong
        assertNull(Elm327.parseSpeedKmh(""))
    }

    @Test
    fun recognisesAdapterNames() {
        assertTrue(Elm327.looksLikeObd("OBDII"))
        assertTrue(Elm327.looksLikeObd("V-LINK"))
        assertTrue(Elm327.looksLikeObd("vgate iCar Pro"))
        assertFalse(Elm327.looksLikeObd("Galaxy Buds"))
        assertFalse(Elm327.looksLikeObd(null))
    }
}
