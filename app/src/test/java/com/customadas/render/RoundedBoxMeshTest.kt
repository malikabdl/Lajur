package com.customadas.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

/** v1.6: mesh kotak bersudut tumpul (cermin CPU vertex shader). */
class RoundedBoxMeshTest {
    private val v = RoundedBoxMesh.vertices()
    private val idx = RoundedBoxMesh.indices()

    private fun pos(vi: Int, w: Float, l: Float, h: Float, rx: Float, ry: Float, rz: Float,
                    sx: Float = 0f, sy: Float = 0f, dy: Float = 0f): FloatArray {
        val o = FloatArray(3); RoundedBoxMesh.place(v, vi, o, w, l, h, rx, ry, rz, sx, sy, dy); return o
    }

    @Test
    fun sizes() {
        assertEquals(RoundedBoxMesh.VERTS * RoundedBoxMesh.FLOATS, v.size)
        assertEquals(RoundedBoxMesh.INDICES, idx.size)
        assertTrue(idx.all { it >= 0 && it < RoundedBoxMesh.VERTS })
        assertTrue("indeks kubus lowPoly di ujung", (RoundedBoxMesh.ROUND_INDICES until RoundedBoxMesh.INDICES)
            .all { idx[it] >= RoundedBoxMesh.ROUND_VERTS })
    }

    @Test
    fun normalsUnit_andFlatFacesKeepOldShade() {
        for (i in 0 until RoundedBoxMesh.VERTS) {
            val o = i * RoundedBoxMesh.FLOATS
            val n = sqrt(v[o + 3] * v[o + 3] + v[o + 4] * v[o + 4] + v[o + 5] * v[o + 5])
            assertEquals(1f, n, 1e-5f)
        }
        assertEquals(1.0f, RoundedBoxMesh.shade(0f, 0f, 1f), 0f)
        assertEquals(0.82f, RoundedBoxMesh.shade(0f, -1f, 0f), 0f)
        assertEquals(0.66f, RoundedBoxMesh.shade(1f, 0f, 0f), 0f)
    }

    @Test
    fun extentsMatchBox_withAndWithoutRounding() {
        for (r in floatArrayOf(0f, 0.1f, 0.3f)) {
            var minX = 9f; var maxX = -9f; var minY = 9f; var maxY = -9f; var minZ = 9f; var maxZ = -9f
            for (i in 0 until RoundedBoxMesh.ROUND_VERTS) {
                val p = pos(i, 1.8f, 4.4f, 0.8f, r, r, r)
                minX = minOf(minX, p[0]); maxX = maxOf(maxX, p[0]); minY = minOf(minY, p[1]); maxY = maxOf(maxY, p[1])
                minZ = minOf(minZ, p[2]); maxZ = maxOf(maxZ, p[2])
            }
            assertEquals(-0.9f, minX, 1e-5f); assertEquals(0.9f, maxX, 1e-5f)
            assertEquals(-2.2f, minY, 1e-5f); assertEquals(2.2f, maxY, 1e-5f)
            assertEquals(0f, minZ, 1e-5f); assertEquals(0.8f, maxZ, 1e-5f)
        }
    }

    @Test
    fun cornerIsActuallyRounded() {
        // tidak ada verteks yang menyentuh sudut kubus (0,9; 2,2; 0,8) bila radius > 0
        var nearest = 9f
        for (i in 0 until RoundedBoxMesh.ROUND_VERTS) {
            val p = pos(i, 1.8f, 4.4f, 0.8f, 0.2f, 0.2f, 0.2f)
            val d = sqrt((p[0] - 0.9f).let { it * it } + (p[1] - 2.2f).let { it * it } + (p[2] - 0.8f).let { it * it })
            nearest = minOf(nearest, d)
        }
        assertEquals(0.2f * (sqrt(3f) - 1f), nearest, 0.01f)
    }

    @Test
    fun allTrianglesFaceOutward() {
        for ((w, l, h, r) in listOf(listOf(1.8f, 4.4f, 0.8f, 0.2f), listOf(1f, 1f, 1f, 0f), listOf(0.2f, 0.6f, 0.6f, 0.3f))) {
            val rx = if (w < 0.3f) 0.04f else r
            val tris = if (r == 0f) RoundedBoxMesh.ROUND_INDICES / 3 else RoundedBoxMesh.ROUND_INDICES / 3
            for (t in 0 until tris) {
                val a = pos(idx[t * 3].toInt(), w, l, h, rx, r, r)
                val b = pos(idx[t * 3 + 1].toInt(), w, l, h, rx, r, r)
                val c = pos(idx[t * 3 + 2].toInt(), w, l, h, rx, r, r)
                val nx = (b[1] - a[1]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[1] - a[1])
                val ny = (b[2] - a[2]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[2] - a[2])
                val nz = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
                val area = sqrt(nx * nx + ny * ny + nz * nz)
                if (area < 1e-6f) continue                       // runtuh (radius = setengah sisi) → tak terlihat
                val cx = (a[0] + b[0] + c[0]) / 3f; val cy = (a[1] + b[1] + c[1]) / 3f; val cz = (a[2] + b[2] + c[2]) / 3f - h / 2f
                assertTrue("segitiga $t menghadap ke dalam (w=$w r=$r)", nx * cx + ny * cy + nz * cz > 0f)
            }
        }
        // kubus lowPoly (radius 0)
        for (t in RoundedBoxMesh.ROUND_INDICES / 3 until RoundedBoxMesh.INDICES / 3) {
            val a = pos(idx[t * 3].toInt(), 1f, 1f, 1f, 0f, 0f, 0f)
            val b = pos(idx[t * 3 + 1].toInt(), 1f, 1f, 1f, 0f, 0f, 0f)
            val c = pos(idx[t * 3 + 2].toInt(), 1f, 1f, 1f, 0f, 0f, 0f)
            val nx = (b[1] - a[1]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[1] - a[1])
            val ny = (b[2] - a[2]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[2] - a[2])
            val nz = (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])
            val cx = (a[0] + b[0] + c[0]) / 3f; val cy = (a[1] + b[1] + c[1]) / 3f; val cz = (a[2] + b[2] + c[2]) / 3f - 0.5f
            assertTrue("kubus segitiga $t", nx * cx + ny * cy + nz * cz > 0f)
        }
    }

    @Test
    fun watertight_sharedEdgesCoincide() {
        // setiap posisi verteks muncul ≥ 2× (tepi muka bersebelahan / pita datar), kecuali tidak ada yang yatim
        val keys = HashMap<String, Int>()
        for (i in 0 until RoundedBoxMesh.ROUND_VERTS) {
            val p = pos(i, 1.8f, 4.4f, 0.8f, 0.2f, 0.3f, 0.15f)
            val k = "%.4f,%.4f,%.4f".format(p[0], p[1], p[2])
            keys[k] = (keys[k] ?: 0) + 1
        }
        // verteks di tepi grid muka harus berpasangan dengan muka tetangga
        for (i in 0 until RoundedBoxMesh.ROUND_VERTS) {
            val m = 2 * (RoundedBoxMesh.SEG + 1)
            val g = i % (m * m); val gi = g % m; val gj = g / m
            if (gi == 0 || gi == m - 1 || gj == 0 || gj == m - 1) {
                val p = pos(i, 1.8f, 4.4f, 0.8f, 0.2f, 0.3f, 0.15f)
                assertTrue("tepi $i tanpa pasangan", (keys["%.4f,%.4f,%.4f".format(p[0], p[1], p[2])] ?: 0) >= 2)
            }
        }
    }

    @Test
    fun taperMovesTopOnly() {
        for (i in 0 until RoundedBoxMesh.ROUND_VERTS) {
            val flat = pos(i, 1.5f, 2.7f, 0.45f, 0.12f, 0.3f, 0.05f)
            val tap = pos(i, 1.5f, 2.7f, 0.45f, 0.12f, 0.3f, 0.05f, 0.12f, 0.2f, -0.25f)
            val o = i * RoundedBoxMesh.FLOATS
            if (v[o + 2] == 0f) { assertEquals(flat[0], tap[0], 1e-6f); assertEquals(flat[1], tap[1], 1e-6f) }
            assertEquals(flat[2], tap[2], 1e-6f)
            assertTrue(abs(tap[0]) <= abs(flat[0]) + 1e-6f)
        }
    }
}
