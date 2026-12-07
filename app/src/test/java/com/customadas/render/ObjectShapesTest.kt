package com.customadas.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.FloatBuffer

class ObjectShapesTest {
    private val F = ObjectShapes.INST_FLOATS

    // dimensi kelas sama dengan BirdEyeRenderer (lebar, panjang, tinggi)
    private val dimW = floatArrayOf(0.6f, 1.85f, 2.5f, 2.55f, 0.8f, 0.6f, 0.4f, 0.75f)
    private val dimL = floatArrayOf(0.6f, 4.5f, 8.0f, 11.0f, 2.0f, 1.8f, 0.4f, 0.15f)
    private val dimH = floatArrayOf(1.75f, 1.5f, 3.3f, 3.2f, 1.4f, 1.5f, 3.0f, 2.2f)

    private fun build(cls: Int, lowPoly: Boolean, buf: FloatBuffer = FloatBuffer.allocate(64 * F), cap: Int = 64) =
        ObjectShapes.add(buf, 0, cap, cls, 3f, 20f, dimW[cls], dimL[cls], dimH[cls], 0.5f, 0.6f, 0.7f, lowPoly)

    @Test
    fun everyClass_hasMultiplePartsWhenNotLowPoly() {
        for (cls in 0..7) {
            val n = build(cls, lowPoly = false)
            assertTrue("kelas $cls masih kotak tunggal ($n bagian)", n >= 4)
            assertTrue("kelas $cls melebihi MAX_PARTS", n <= ObjectShapes.MAX_PARTS)
        }
    }

    @Test
    fun lowPoly_isOneBoxPerObject() {
        for (cls in 0..7) assertEquals("kelas $cls", 1, build(cls, lowPoly = true))
    }

    @Test
    fun partsStayNearFootprint_andAboveGround() {
        for (cls in 0..7) {
            val buf = FloatBuffer.allocate(64 * F)
            val n = build(cls, false, buf)
            for (i in 0 until n) {
                val o = i * F
                val x = buf[o]; val y = buf[o + 1]; val z = buf[o + 2]
                val w = buf[o + 3]; val l = buf[o + 4]; val h = buf[o + 5]
                assertTrue("kelas $cls bagian $i ukuran positif", w > 0f && l > 0f && h > 0f)
                assertTrue("kelas $cls bagian $i di atas tanah", z >= 0f)
                assertTrue("kelas $cls bagian $i lateral", kotlin.math.abs(x - 3f) + w / 2 <= dimW[cls] / 2 + 0.35f)
                assertTrue("kelas $cls bagian $i longitudinal", kotlin.math.abs(y - 20f) + l / 2 <= dimL[cls] / 2 + 0.6f)
                assertTrue("kelas $cls bagian $i tinggi", z + h <= maxOf(dimH[cls], 1.7f) + 0.01f)
                assertEquals(1f, buf[o + 9], 0f)
            }
        }
    }

    @Test
    fun egoMazda2_matchesRealDimensions() {
        val buf = FloatBuffer.allocate(64 * F)
        val n = ObjectShapes.egoMazda2(buf, 0, 64, 0f, 0f, 0.9f, 0.9f, 0.9f, lowPoly = false)
        assertTrue(n in 10..30)
        var maxZ = 0f; var minY = 0f; var maxY = 0f
        for (i in 0 until n) {
            val o = i * F
            assertTrue(buf[o + 2] >= 0f)
            assertTrue("bagian $i terlalu lebar", kotlin.math.abs(buf[o]) + buf[o + 3] / 2 <= ObjectShapes.EGO_W / 2 + 0.13f)
            maxZ = maxOf(maxZ, buf[o + 2] + buf[o + 5])
            minY = minOf(minY, buf[o + 1] - buf[o + 4] / 2); maxY = maxOf(maxY, buf[o + 1] + buf[o + 4] / 2)
        }
        assertEquals(ObjectShapes.EGO_H, maxZ, 0.01f)                 // tinggi 1,475 m
        assertEquals(ObjectShapes.EGO_L, maxY - minY, 0.15f)         // panjang ~3,885 m (bemper sedikit menonjol)
        assertEquals(1, ObjectShapes.egoMazda2(buf, 0, 64, 0f, 0f, 1f, 1f, 1f, lowPoly = true))
    }

    @Test
    fun neverWritesPastCapacity() {
        val cap = 3
        val buf = FloatBuffer.allocate(cap * F)   // menulis di luar -> IndexOutOfBounds
        for (cls in 0..7) assertEquals(cap, build(cls, false, buf, cap).coerceAtMost(cap))
        assertEquals(cap, ObjectShapes.add(buf, cap, cap, 2, 0f, 0f, 2.5f, 8f, 3.3f, 1f, 1f, 1f, false))
    }
}

/** v1.6: sudut tumpul — radius dijepit, ban silinder, tidak ada bagian kotak tajam. */
class ObjectShapesRoundTest {
    private val F = ObjectShapes.INST_FLOATS
    private val dimW = floatArrayOf(0.6f, 1.85f, 2.5f, 2.55f, 0.8f, 0.6f, 0.4f, 0.75f)
    private val dimL = floatArrayOf(0.6f, 4.5f, 8.0f, 11.0f, 2.0f, 1.8f, 0.4f, 0.15f)
    private val dimH = floatArrayOf(1.75f, 1.5f, 3.3f, 3.2f, 1.4f, 1.5f, 3.0f, 2.2f)

    @Test
    fun radiiClampedToHalfSize_andNonNegative() {
        for (cls in 0..7) {
            val buf = FloatBuffer.allocate(64 * F)
            val n = ObjectShapes.add(buf, 0, 64, cls, 0f, 10f, dimW[cls], dimL[cls], dimH[cls], 0.5f, 0.5f, 0.5f, false)
            for (i in 0 until n) {
                val o = i * F
                for (a in 0..2) {
                    val r = buf[o + 10 + a]
                    assertTrue("kelas $cls bagian $i sumbu $a", r >= 0f && r <= buf[o + 3 + a] * 0.5f + 1e-6f)
                }
                assertTrue("kelas $cls bagian $i susut", buf[o + 13] in 0f..0.5f && buf[o + 14] in 0f..0.5f)
            }
        }
    }

    @Test
    fun carBodyRounded_andTiresAreCylinders() {
        val buf = FloatBuffer.allocate(64 * F)
        val n = ObjectShapes.add(buf, 0, 64, 1, 0f, 10f, 1.85f, 4.5f, 1.5f, 0.5f, 0.5f, 0.5f, false)
        assertTrue("badan mobil membulat", buf[10] >= 0.2f && buf[11] >= 0.4f)
        var tires = 0
        for (i in 0 until n) {
            val o = i * F
            if (buf[o + 6] == 0.10f && buf[o + 3] < 0.3f) {            // ban
                assertEquals(buf[o + 4] / 2f, buf[o + 11], 1e-6f)
                assertEquals(buf[o + 5] / 2f, buf[o + 12], 1e-6f)
                tires++
            }
        }
        assertEquals(4, tires)
    }

    @Test
    fun everyPartHasSomeRounding() {
        val buf = FloatBuffer.allocate(64 * F)
        val n = ObjectShapes.egoMazda2(buf, 0, 64, 0f, 0f, 0.9f, 0.9f, 0.9f, lowPoly = false)
        for (i in 0 until n) {
            val o = i * F
            assertTrue("bagian ego $i masih bersudut tajam", buf[o + 10] > 0f && buf[o + 11] > 0f)
        }
    }
}

/** v1.7: lampu menyala = warna lampu > 1 (bercahaya); mati = warna lama. */
class ObjectShapesLitTest {
    private val F = ObjectShapes.INST_FLOATS
    private fun reds(lit: Boolean, ego: Boolean): Int {
        val buf = FloatBuffer.allocate(64 * F)
        val n = if (ego) ObjectShapes.egoMazda2(buf, 0, 64, 0f, 0f, 0.96f, 0.96f, 0.97f, false, lit)
        else ObjectShapes.add(buf, 0, 64, 1, 0f, 10f, 1.85f, 4.5f, 1.5f, 0.3f, 0.3f, 0.3f, false, lit)
        return (0 until n).count { buf[it * F + 6] == ObjectShapes.LIT_R }
    }

    @Test fun tailLightsGlowOnlyWhenLit() {
        assertEquals(2, reds(lit = true, ego = false))
        assertEquals(0, reds(lit = false, ego = false))
        assertEquals(4, reds(lit = true, ego = true))     // 2 lampu belakang + 2 lingkar samping
        assertEquals(0, reds(lit = false, ego = true))
    }

    @Test fun egoHasHeadlights() {
        val buf = FloatBuffer.allocate(64 * F)
        val n = ObjectShapes.egoMazda2(buf, 0, 64, 0f, 0f, 0.96f, 0.96f, 0.97f, false, true)
        val front = (0 until n).count { buf[it * F + 6] == ObjectShapes.HEAD_LIT && buf[it * F + 1] > 1.5f }
        assertEquals(2, front)
    }
}
