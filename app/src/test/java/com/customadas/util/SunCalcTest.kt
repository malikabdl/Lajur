package com.customadas.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class SunCalcTest {

    private val wib = TimeZone.getTimeZone("Asia/Jakarta")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        Calendar.getInstance(wib).apply { clear(); set(y, mo - 1, d, h, mi) }.timeInMillis

    private fun minuteOfDay(ms: Long): Int =
        Calendar.getInstance(wib).apply { timeInMillis = ms }.let { it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE) }

    @Test
    fun jakarta_december() {
        // Jakarta (-6,2; 106,8) 6 Des: terbit ~05:28, terbenam ~17:56 WIB (tabel publik)
        val rs = SunCalc.riseSet(at(2026, 12, 6, 12, 0), -6.2, 106.8)
        assertNotNull(rs)
        assertEquals(5 * 60 + 28.0, minuteOfDay(rs!!.first).toDouble(), 8.0)
        assertEquals(17 * 60 + 56.0, minuteOfDay(rs.second).toDouble(), 8.0)
    }

    @Test
    fun sameDayResult_fromMorningOrEvening() {
        val a = SunCalc.riseSet(at(2026, 12, 6, 4, 0), -6.2, 106.8)!!
        val b = SunCalc.riseSet(at(2026, 12, 6, 22, 0), -6.2, 106.8)!!
        assertEquals(a.first.toDouble(), b.first.toDouble(), 60_000.0 * 3)
    }

    @Test
    fun isDay_withAndWithoutGps() {
        assertTrue(SunCalc.isDay(at(2026, 12, 6, 12, 0), -6.2, 106.8, wib))
        assertFalse(SunCalc.isDay(at(2026, 12, 6, 19, 0), -6.2, 106.8, wib))
        assertFalse(SunCalc.isDay(at(2026, 12, 6, 5, 0), -6.2, 106.8, wib))
        assertTrue(SunCalc.isDay(at(2026, 12, 6, 7, 0), Double.NaN, Double.NaN, wib))
        assertFalse(SunCalc.isDay(at(2026, 12, 6, 20, 0), Double.NaN, Double.NaN, wib))
    }
}
