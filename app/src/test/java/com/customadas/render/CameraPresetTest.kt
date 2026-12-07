package com.customadas.render

import com.customadas.ui.PipLayout
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt
import kotlin.math.tan

/** Ego (Mazda 2) harus utuh di layar untuk kedua preset kamera v0.9 (perspektif 50°, layar 1920×720, 1280×720 &
 * 2000×1200 = layar TS10s sebenarnya, terverifikasi v1.2.1). */
class CameraPresetTest {

    private fun ndc(cam: FloatArray, aspect: Float, x: Float, y: Float, z: Float, shiftX: Float = 0f,
                    shiftY: Float = BirdEyeRenderer.LENS_SHIFT_Y): FloatArray {
        // lookAt (z atas) + perspektif fovy 50°, seperti Matrix.setLookAtM/perspectiveM
        val ex = cam[0]; val ey = cam[1]; val ez = cam[2]
        var fx = cam[3] - ex; var fy = cam[4] - ey; var fz = cam[5] - ez
        val fl = sqrt(fx * fx + fy * fy + fz * fz); fx /= fl; fy /= fl; fz /= fl
        // s = f × up(0,0,1)
        var sx = fy; var sy = -fx; val sz = 0f
        val sl = sqrt(sx * sx + sy * sy); sx /= sl; sy /= sl
        // u = s × f
        val ux = sy * fz - sz * fy; val uy = sz * fx - sx * fz; val uz = sx * fy - sy * fx
        val px = x - ex; val py = y - ey; val pz = z - ez
        val cx = sx * px + sy * py + sz * pz
        val cy = ux * px + uy * py + uz * pz
        val cz = fx * px + fy * py + fz * pz        // kedalaman (positif = di depan kamera)
        val t = 1f / tan(Math.toRadians(25.0)).toFloat()
        // + lens shift renderer (x: panel peta, y: LENS_SHIFT_Y)
        return floatArrayOf(cx * t / aspect / cz + shiftX, cy * t / cz + shiftY, cz)
    }

    /** Ego harus di atas bar bawah HUD (±15% tinggi layar -> NDC y > -0,68) dan di kanan panel peta 30%. */
    private fun egoVisible(cam: FloatArray, aspect: Float) {
        for (shiftX in floatArrayOf(0f, 0.30f)) egoVisible(cam, aspect, shiftX)
    }

    private fun egoVisible(cam: FloatArray, aspect: Float, shiftX: Float) {
        val hw = ObjectShapes.EGO_W / 2; val hl = ObjectShapes.EGO_L / 2
        for (x in floatArrayOf(-hw, hw)) for (y in floatArrayOf(-hl - 0.1f, hl)) for (z in floatArrayOf(0f, ObjectShapes.EGO_H)) {
            val p = ndc(cam, aspect, x, y, z, shiftX)
            assertTrue("titik ego ($x,$y,$z) di belakang kamera", p[2] > 0.5f)
            val minX = -0.98f + 2f * shiftX
            assertTrue("titik ego ($x,$y,$z) keluar area: ${p[0]}, ${p[1]}", p[0] in minX..0.98f && p[1] in -0.68f..0.98f)
        }
    }

    @Test
    fun rearView_showsEgoAndRoadAhead() {
        for (aspect in FULL_ASPECTS) {
            egoVisible(BirdEyeRenderer.CAM_REAR, aspect)
            val ahead = ndc(BirdEyeRenderer.CAM_REAR, aspect, 0f, 40f, 0f)
            assertTrue("40 m di depan terlihat", ahead[1] in -0.9f..0.9f)
        }
    }

    /** v1.1 mode kartu: tanpa panel peta & bar bawah; aspek kartu 16:9, 3:2, 4:3. Ego utuh + jalan 30 m terlihat. */
    @Test
    fun compactCard_showsEgoAndRoad() {
        val sy = BirdEyeRenderer.LENS_SHIFT_Y_COMPACT
        for (cam in listOf(BirdEyeRenderer.CAM_REAR, BirdEyeRenderer.CAM_TOP)) for (aspect in floatArrayOf(16f / 9f, 5f / 3f, 1.5f, 4f / 3f)) {
            val hw = ObjectShapes.EGO_W / 2; val hl = ObjectShapes.EGO_L / 2
            for (x in floatArrayOf(-hw, hw)) for (y in floatArrayOf(-hl - 0.1f, hl)) for (z in floatArrayOf(0f, ObjectShapes.EGO_H)) {
                val p = ndc(cam, aspect, x, y, z, 0f, sy)
                assertTrue("kartu $aspect: ego ($x,$y,$z) keluar: ${p[0]}, ${p[1]}", p[0] in -0.95f..0.95f && p[1] in -0.94f..0.5f)
            }
            val ahead = ndc(cam, aspect, 0f, 30f, 0f, 0f, sy)
            assertTrue("kartu $aspect: 30 m di depan terlihat (${ahead[1]})", ahead[1] in -0.9f..0.95f)
        }
    }

    @Test
    fun topView_showsEgo() {
        for (aspect in FULL_ASPECTS) egoVisible(BirdEyeRenderer.CAM_TOP, aspect)
    }

    /**
     * v1.2.2: PiP kamera (tata letak penuh) tidak boleh menutupi ego (hasil proyeksi), blok kecepatan tengah atas,
     * maupun panel peta — layar TS10s 1333×800 dp (5:3) dan 1280×480 dp (8:3), dengan & tanpa panel peta.
     */
    @Test
    fun cameraPip_clearOfEgoSpeedAndMap() {
        for ((w, h) in listOf(1333f to 800f, 1280f to 480f)) for (withMap in listOf(true, false)) {
            val mapW = if (withMap) w * 0.30f else 0f
            val pip = PipLayout.compute(w, h, mapW)
            val tag = "${w}x$h map=$withMap pip=$pip"
            assertTrue("$tag: di dalam layar", pip.left >= mapW && pip.right <= w && pip.top >= 0f && pip.bottom <= h)
            assertTrue("$tag: 16:9", kotlin.math.abs(pip.width / pip.height - 16f / 9f) < 0.01f)
            assertTrue("$tag: cukup besar", pip.width >= PipLayout.MIN_W - 0.5f)
            val center = mapW + (w - mapW) / 2f
            assertTrue("$tag: kanan blok kecepatan", pip.left >= center + PipLayout.CENTER_RESERVE - 0.5f || pip.top >= 210f)
            for (cam in listOf(BirdEyeRenderer.CAM_REAR, BirdEyeRenderer.CAM_TOP)) {
                var l = Float.MAX_VALUE; var r = -Float.MAX_VALUE; var t = Float.MAX_VALUE; var b = -Float.MAX_VALUE
                val hw = ObjectShapes.EGO_W / 2; val hl = ObjectShapes.EGO_L / 2
                for (x in floatArrayOf(-hw, hw)) for (y in floatArrayOf(-hl - 0.1f, hl)) for (z in floatArrayOf(0f, ObjectShapes.EGO_H)) {
                    val p = ndc(cam, w / h, x, y, z, if (withMap) 0.30f else 0f)
                    val sx = (p[0] + 1f) / 2f * w; val sy = (1f - p[1]) / 2f * h
                    l = minOf(l, sx); r = maxOf(r, sx); t = minOf(t, sy); b = maxOf(b, sy)
                }
                val overlap = pip.left < r && pip.right > l && pip.top < b && pip.bottom > t
                assertFalse("$tag: PiP menutupi ego ($l..$r, $t..$b)", overlap)
            }
        }
    }

    private companion object {
        val FULL_ASPECTS = floatArrayOf(1920f / 720f, 1280f / 720f, 2000f / 1200f)
    }
}
