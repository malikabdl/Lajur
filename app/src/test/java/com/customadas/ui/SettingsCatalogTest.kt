package com.customadas.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SettingsCatalogTest {
    @Test fun eightGroupsInSidebarOrder() {
        assertEquals(8, SettingsCatalog.GROUPS.size)
        assertEquals("Peringatan", SettingsCatalog.GROUPS[SettingsCatalog.ALERTS].titleId)
        assertEquals("Warnings", SettingsCatalog.GROUPS[SettingsCatalog.ALERTS].titleEn)
        assertEquals("Sistem", SettingsCatalog.GROUPS[SettingsCatalog.SYSTEM].titleId)
    }

    @Test fun emptyQueryShowsAll() {
        assertEquals((0..7).toList(), SettingsCatalog.filter("  "))
    }

    @Test fun keywordFindsGroup() {
        assertEquals(listOf(SettingsCatalog.SPEED), SettingsCatalog.filter("obd"))
        assertEquals(listOf(SettingsCatalog.SYSTEM), SettingsCatalog.filter("YOLO"))
        assertTrue(SettingsCatalog.CALIB in SettingsCatalog.filter("horizon"))
        assertTrue(SettingsCatalog.DISPLAY in SettingsCatalog.filter("gelap"))
    }

    @Test fun bothLanguagesSearchable() {
        assertEquals(listOf(SettingsCatalog.DISPLAY), SettingsCatalog.filter("language"))
        assertEquals(listOf(SettingsCatalog.DISPLAY), SettingsCatalog.filter("bahasa"))
        assertTrue(SettingsCatalog.CALIB in SettingsCatalog.filter("checkerboard"))
        assertEquals(listOf(SettingsCatalog.ASSIST), SettingsCatalog.filter("speed limit tolerance"))
    }

    @Test fun punctuationAndCaseIgnored() {
        assertEquals(listOf(SettingsCatalog.RECORD), SettingsCatalog.filter("Fine-Tune"))
        assertEquals(listOf(SettingsCatalog.MAP_NAV), SettingsCatalog.filter("google  maps"))
    }

    @Test fun allWordsMustMatch() {
        assertEquals(listOf(SettingsCatalog.ASSIST), SettingsCatalog.filter("batas toleransi"))
        assertEquals(emptyList<Int>(), SettingsCatalog.filter("xyzzy"))
    }

    @Test fun effectiveKeepsCurrentWhenStillVisible() {
        assertEquals(3, SettingsCatalog.effective(3, listOf(1, 3)))
        assertEquals(1, SettingsCatalog.effective(5, listOf(1, 3)))
        assertEquals(5, SettingsCatalog.effective(5, emptyList()))
    }

    @Test fun nearestMinSpeed() {
        val o = SettingsCatalog.MIN_SPEEDS
        assertEquals(0, SettingsCatalog.nearestIndex(o, 0))
        assertEquals(1, SettingsCatalog.nearestIndex(o, 20))   // 20 → 30 (slider lama)
        assertEquals(0, SettingsCatalog.nearestIndex(o, 15))   // seri → lebih kecil
        assertEquals(3, SettingsCatalog.nearestIndex(o, 60))
        assertEquals(4, SettingsCatalog.nearestIndex(o, 120))
    }
}
