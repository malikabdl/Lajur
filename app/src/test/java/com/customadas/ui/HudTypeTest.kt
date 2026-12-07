package com.customadas.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.4 (F1): skala tipografi tetap. */
class HudTypeTest {

    @Test
    fun scaleIsTheFigmaScale() {
        val s = listOf(HudType.H1, HudType.H2, HudType.H3, HudType.H4, HudType.Title, HudType.Body, HudType.Caption, HudType.Small)
            .map { it.value }
        assertEquals(listOf(46f, 36f, 28f, 24f, 18f, 16f, 14f, 12f), s)
    }

    @Test
    fun snapMapsOldSizesToNearestStep() {
        assertEquals(12f, HudType.snap(11f), 0f)
        assertEquals(14f, HudType.snap(13f), 0f)
        assertEquals(16f, HudType.snap(15f), 0f)
        assertEquals(18f, HudType.snap(17f), 0f)
        assertEquals(18f, HudType.snap(20f), 0f)
        assertEquals(24f, HudType.snap(22f), 0f)
        assertEquals(36f, HudType.snap(32f), 0f)
        assertEquals(46f, HudType.snap(44f), 0f)
        assertEquals(84f, HudType.snap(84f), 0f)     // display (kecepatan) tidak diubah
        for (v in 10..60) assertTrue(HudType.snap(v.toFloat()) in setOf(12f, 14f, 16f, 18f, 24f, 28f, 36f, 46f))
    }
}
