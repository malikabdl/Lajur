package com.customadas.render

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.3.1: transisi tema siang ↔ malam di renderer (palet kerja mendekati target, tanpa mengubah konstanta). */
class RenderPaletteTest {

    @Test
    fun copyIsIndependent() {
        val c = RenderPalette.NIGHT.copyOf()
        c.blendToward(RenderPalette.DAY, 1f)
        assertArrayEquals(floatArrayOf(0.043f, 0.059f, 0.09f), RenderPalette.NIGHT.bg, 0f)
        assertArrayEquals(RenderPalette.DAY.bg, c.bg, 1e-6f)
        assertArrayEquals(RenderPalette.DAY.wall, c.wall, 1e-6f)
        assertArrayEquals(RenderPalette.DAY.railSteel, c.railSteel, 1e-6f)
        assertArrayEquals(RenderPalette.DAY.egoPaint, c.egoPaint, 1e-6f)
        assertTrue("cat ego malam diredupkan", RenderPalette.NIGHT.egoPaint[0] < RenderPalette.DAY.egoPaint[0])
        assertEquals(RenderPalette.DAY.fogEnd, c.fogEnd, 1e-4f)
    }

    @Test
    fun convergesInAboutTwoSeconds() {
        val c = RenderPalette.NIGHT.copyOf()
        val dt = 0.05f                                   // 20 fps
        val k = 1f - kotlin.math.exp(-dt * 1.5f)          // = THEME_RATE renderer
        var t = 0f
        while (t < 2f) { c.blendToward(RenderPalette.DAY, k); t += dt }
        val gap = RenderPalette.DAY.bg[0] - RenderPalette.NIGHT.bg[0]
        assertTrue("≥ 94 % menuju siang setelah 2 s", (c.bg[0] - RenderPalette.NIGHT.bg[0]) / gap > 0.94f)
        repeat(400) { c.blendToward(RenderPalette.DAY, k) }
        assertFalse("berhenti berubah setelah sampai", c.blendToward(RenderPalette.DAY, k))
    }
}
