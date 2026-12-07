package com.customadas.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.9: data mesin dari ELM327 (suhu, rpm, tegangan, kode kerusakan). */
class Elm327EngineTest {
    @Test
    fun coolantAndRpm() {
        assertEquals(90, Elm327.parseCoolantC("41 05 82\r\r"))
        assertEquals(-40, Elm327.parseCoolantC("410500"))
        assertEquals(820, Elm327.parseRpm("41 0C 0C D0\r"))
        assertEquals(820, Elm327.parseRpm("7E8 04 41 0C 0C D0\r"))      // dengan header CAN
        assertNull(Elm327.parseRpm("NO DATA\r"))
        assertNull(Elm327.parseCoolantC("?\r"))
        assertNull(Elm327.parseRpm("41 0C 0C\r"))                        // byte kurang
    }

    @Test
    fun voltage() {
        assertEquals(12.6f, Elm327.parseVoltage("12.6V\r")!!, 1e-4f)
        assertEquals(14.1f, Elm327.parseVoltage("ATRV\r14,1 V")!!, 1e-4f)
        assertNull(Elm327.parseVoltage("?"))
        assertNull(Elm327.parseVoltage("0.2V"))
    }

    @Test
    fun protocol() {
        assertTrue(Elm327.isCanProtocol("A6\r"))
        assertTrue(Elm327.isCanProtocol("6"))
        assertFalse(Elm327.isCanProtocol("A3"))
        assertFalse(Elm327.isCanProtocol(""))
    }

    @Test
    fun dtcCodes() {
        assertEquals("P0133", Elm327.decodeDtc("0133"))
        assertEquals("C0123", Elm327.decodeDtc("4123"))
        assertEquals("U0100", Elm327.decodeDtc("C100"))
        assertNull(Elm327.decodeDtc("0000"))

        assertEquals(listOf("P0133", "P0420"), Elm327.parseDtcs("43 02 01 33 04 20\r", can = true))
        assertEquals(emptyList<String>(), Elm327.parseDtcs("43 00\r", can = true))
        assertEquals(listOf("P0133"), Elm327.parseDtcs("43 01 33 00 00 00 00\r", can = false))
        assertEquals(emptyList<String>(), Elm327.parseDtcs("NO DATA\r", can = true))
        assertNull(Elm327.parseDtcs("?\r", can = true))
        // multi-frame CAN
        assertEquals(listOf("P0133", "P0420", "P0171"),
            Elm327.parseDtcs("00A\r0: 43 03 01 33 04 20\r1: 01 71 00 00 00 00 00\r", can = true))
    }
}
