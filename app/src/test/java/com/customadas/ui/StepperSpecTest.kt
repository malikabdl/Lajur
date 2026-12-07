package com.customadas.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class StepperSpecTest {
    @Test fun toleranceStepsAndClamps() {
        val s = StepperSpec.TOLERANCE
        assertEquals(6, s.inc(5)); assertEquals(4, s.dec(5))
        assertEquals(15, s.inc(15)); assertEquals(0, s.dec(0))
    }

    @Test fun eventKeepSnapsOldSliderValues() {
        val s = StepperSpec.EVENT_KEEP
        assertEquals(110, s.inc(100))
        assertEquals(130, s.inc(123))   // nilai slider lama 123 → kisi 10
        assertEquals(300, s.inc(295))
        assertEquals(20, s.dec(25))
    }
}

class ClockFormatTest {
    @Test fun dotSeparatedTwentyFourHour() {
        val tz = java.util.TimeZone.getTimeZone("GMT+07:00")
        // 2026-12-06 07:08 UTC = 14.08 WIB
        val ms = java.util.GregorianCalendar(java.util.TimeZone.getTimeZone("UTC")).apply { clear(); set(2026, 11, 6, 7, 8) }.timeInMillis
        com.customadas.util.I18n.lang = com.customadas.util.AppLang.ID
        try {
            assertEquals("14.08", ClockText.format(ms, tz))
        } finally {
            com.customadas.util.I18n.lang = com.customadas.util.AppLang.EN
        }
        assertEquals("14:08", ClockText.format(ms, tz))
    }
}
