package com.customadas.ui

import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.11: label papan exit tol tidak boleh menimpa angka kecepatan atau panel peta. */
class ExitTagLayoutTest {

    private fun runPlace(
        fx: Float, fy: Float, tagW: Int = 220, tagH: Int = 40,
        fullW: Int = 2000, fullH: Int = 1200, padPx: Int = 600,
        compact: Boolean = false, hasLimit: Boolean = false
    ): IntArray {
        val out = IntArray(2)
        // TS10s density = 1.5 (240 dpi)
        ExitTagLayout.place(
            fx, fy, tagW, tagH, fullW, fullH, padPx, compact, hasLimit,
            gapPx = 6, marginPx = 12, speedHalfPx = 138, speedLimitExtraPx = 84,
            speedBottomPx = 162, compactSpeedWPx = 222, compactSpeedHPx = 144, out = out
        )
        return out
    }

    @Test
    fun avoidsTopCenterSpeedDigits() {
        // Skenario v111_exit_tol_siang: papan jauh di depan sehingga proyeksi dekat tengah atas area 3D
        val p = runPlace(fx = 0.60f, fy = 0.06f)
        val cx = 600 + (2000 - 600) / 2 // 1300
        val speedL = cx - 138           // 1162
        val speedR = cx + 138           // 1438
        val overlaps = p[0] < speedR && p[0] + 220 > speedL && p[1] < 162
        assertTrue("label (${p[0]}, ${p[1]}) masih menimpa kecepatan", !overlaps)
        assertTrue("label meluber ke panel peta: x=${p[0]}", p[0] >= 600 + 12)
    }

    @Test
    fun staysClearWhenLimitSignVisible() {
        val p = runPlace(fx = 0.72f, fy = 0.05f, hasLimit = true)
        val cx = 600 + (2000 - 600) / 2
        val speedL = cx - 138
        val speedR = cx + 138 + 84
        val overlaps = p[0] < speedR && p[0] + 220 > speedL && p[1] < 162
        assertTrue("label (${p[0]}, ${p[1]}) menimpa rambu batas kecepatan", !overlaps)
    }

    @Test
    fun fallsBelowSpeedInCompactMode() {
        val p = runPlace(fx = 0.12f, fy = 0.08f, fullW = 720, fullH = 465, padPx = 0, compact = true)
        val overlaps = p[0] < 222 && p[1] < 144
        assertTrue("mode kartu: label (${p[0]}, ${p[1]}) menimpa kecepatan kiri atas", !overlaps)
    }

    @Test
    fun untouchedWhenClearOfSpeed() {
        val p = runPlace(fx = 0.50f, fy = 0.25f)
        assertTrue("x mendekati posisi proyeksi: ${p[0]}", p[0] in 880..900)
        assertTrue("y tepat di atas papan: ${p[1]}", p[1] in 250..260)
    }

    @Test
    fun avoidsNavCardAndSpeedDigits() {
        // v1.12 (P0-2): saat NavCard aktif di kiri atas (600..1116 px), ExitTag tidak boleh menimpa NavCard maupun kecepatan
        val out = IntArray(2)
        val navRight = 600 + 516   // pad 600 + NavCard 320 dp * 1.5 + margin
        val navBottom = 252        // 168 dp * 1.5
        ExitTagLayout.place(
            fx = 0.58f, fy = 0.06f, tagW = 240, tagH = 40, fullW = 2000, fullH = 1200,
            padStartPx = 600, compact = false, hasLimit = false,
            gapPx = 6, marginPx = 12, speedHalfPx = 138, speedLimitExtraPx = 84,
            speedBottomPx = 162, compactSpeedWPx = 222, compactSpeedHPx = 144,
            out = out, navRightPx = navRight, navBottomPx = navBottom
        )
        val cx = 600 + (2000 - 600) / 2
        val hitSpeed = out[0] < cx + 138 && out[0] + 240 > cx - 138 && out[1] < 162
        val hitNav = out[0] < navRight && out[1] < navBottom
        assertTrue("tidak menimpa kecepatan: (${out[0]}, ${out[1]})", !hitSpeed)
        assertTrue("tidak menimpa NavCard: (${out[0]}, ${out[1]})", !hitNav)
    }
}
