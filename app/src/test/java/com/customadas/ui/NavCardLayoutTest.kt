package com.customadas.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.4 (F2): kartu belokan tidak boleh menimpa angka kecepatan di tengah area 3D. */
class NavCardLayoutTest {

    @Test
    fun cardEndsBeforeSpeedDigits() {
        // TS10s 1333 dp: panel peta 22..45 % → area 3D 1040..733 dp; tanpa peta 1333 dp; layar 1280×480 juga
        for (area in listOf(1333f, 1040f, 933f, 733f, 896f)) {
            val w = NavCardLayout.maxWidthDp(area)
            val end = NavCardLayout.START_PAD + w
            assertTrue("area $area: kartu berakhir $end", end <= area / 2f - NavCardLayout.SPEED_HALF + 0.01f || w == NavCardLayout.MIN_W)
        }
    }

    @Test
    fun clampedToRange() {
        assertEquals(NavCardLayout.MAX_W, NavCardLayout.maxWidthDp(2000f), 0f)
        assertEquals(NavCardLayout.MIN_W, NavCardLayout.maxWidthDp(400f), 0f)
        // v1.12 (P0-1): koridor tengah ≥ 220 dp & kartu maks 320 dp agar tidak bertabrakan dengan banner FCW
        assertTrue(NavCardLayout.MAX_W <= 320f && NavCardLayout.SPEED_HALF >= 110f)
    }
}
