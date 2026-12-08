package com.customadas.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** v1.9.1: mesh ego Mazda 2 dari aset LJM1. */
class EgoMeshTest {
    private val bytes = File("src/main/assets/" + EgoMesh.ASSET).readBytes()
    private val mesh = EgoMesh.parse(bytes)!!

    @Test
    fun sizeMatchesMazda2() {
        var x0 = 9f; var x1 = -9f; var y0 = 9f; var y1 = -9f; var z0 = 9f; var z1 = -9f
        val v = mesh.vertices
        for (i in 0 until mesh.vertexCount) {
            val o = i * EgoMesh.FLOATS
            x0 = minOf(x0, v[o]); x1 = maxOf(x1, v[o]); y0 = minOf(y0, v[o + 1]); y1 = maxOf(y1, v[o + 1])
            z0 = minOf(z0, v[o + 2]); z1 = maxOf(z1, v[o + 2])
        }
        // P×T Mazda 2 DE 3,885 × 1,475 m; lebar bodi 1,695 (+ spion); pusat di (0,0), ban di tanah
        assertEquals(3.885f, y1 - y0, 0.06f)
        assertEquals(0f, (y0 + y1) / 2f, 0.02f)
        assertEquals(1.475f, z1, 0.02f)
        assertEquals(0f, z0, 0.01f)
        assertTrue("lebar ${x1 - x0}", x1 - x0 in 1.69f..2.05f)
        assertEquals(0f, (x0 + x1) / 2f, 0.01f)
        assertTrue("segitiga ${mesh.indices.size / 3}", mesh.indices.size / 3 in 1500..4500)
    }

    @Test
    fun hasAllMaterials() {
        val seen = BooleanArray(EgoMesh.MATERIALS)
        for (r in 0 until mesh.rangeCount) seen[mesh.ranges[r * 3]] = true
        for (m in 0 until EgoMesh.MATERIALS) assertTrue("material $m", seen[m])
    }

    @Test
    fun trianglesFaceOutward() {
        // GL_CULL_FACE (CCW = depan): lilitan segitiga harus searah normal verteks
        val v = mesh.vertices; val idx = mesh.indices
        var bad = 0
        for (t in 0 until idx.size / 3) {
            val a = (idx[t * 3].toInt() and 0xFFFF) * EgoMesh.FLOATS
            val b = (idx[t * 3 + 1].toInt() and 0xFFFF) * EgoMesh.FLOATS
            val c = (idx[t * 3 + 2].toInt() and 0xFFFF) * EgoMesh.FLOATS
            val ux = v[b] - v[a]; val uy = v[b + 1] - v[a + 1]; val uz = v[b + 2] - v[a + 2]
            val wx = v[c] - v[a]; val wy = v[c + 1] - v[a + 1]; val wz = v[c + 2] - v[a + 2]
            val nx = uy * wz - uz * wy; val ny = uz * wx - ux * wz; val nz = ux * wy - uy * wx
            val dot = nx * (v[a + 3] + v[b + 3] + v[c + 3]) + ny * (v[a + 4] + v[b + 4] + v[c + 4]) +
                nz * (v[a + 5] + v[b + 5] + v[c + 5])
            if (dot <= 0f) bad++
        }
        assertTrue("$bad dari ${idx.size / 3} terbalik", bad * 100 < idx.size / 3)
    }

    @Test
    fun shadeBakedAndNormalsUnit() {
        val v = mesh.vertices
        for (i in 0 until mesh.vertexCount) {
            val o = i * EgoMesh.FLOATS
            val len = v[o + 3] * v[o + 3] + v[o + 4] * v[o + 4] + v[o + 5] * v[o + 5]
            assertEquals(1f, len, 0.02f)
            assertEquals(RoundedBoxMesh.shade(v[o + 3], v[o + 4], v[o + 5]), v[o + 6], 1e-6f)
        }
    }

    @Test
    fun rejectsBadData() {
        assertNull(EgoMesh.parse(ByteArray(0)))
        assertNull(EgoMesh.parse(bytes.copyOf(bytes.size / 2)))
        val wrong = bytes.copyOf(); wrong[0] = 'X'.code.toByte()
        assertNull(EgoMesh.parse(wrong))
        val badIdx = bytes.copyOf(); badIdx[badIdx.size - 1] = 0xFF.toByte(); badIdx[badIdx.size - 2] = 0xFF.toByte()
        // 2 byte terakhir = indeks terakhir (jumlah indeks genap) → 65535 di luar jangkauan; ganjil = pad
        val parsed = EgoMesh.parse(badIdx)
        if (mesh.indices.size % 2 == 0) assertNull(parsed) else assertNotNull(parsed)
    }

    @Test
    fun localMeshValidIfPresent() {
        // aset pribadi (gitignored): hanya diuji di mesin pemilik, dilewati di CI publik
        val f = File("src/main/assets/" + EgoMesh.ASSET_LOCAL)
        org.junit.Assume.assumeTrue(f.isFile)
        val m = EgoMesh.parse(f.readBytes())
        assertNotNull(m)
        var y0 = 9f; var y1 = -9f; var z1 = -9f
        for (i in 0 until m!!.vertexCount) {
            val o = i * EgoMesh.FLOATS
            y0 = minOf(y0, m.vertices[o + 1]); y1 = maxOf(y1, m.vertices[o + 1]); z1 = maxOf(z1, m.vertices[o + 2])
        }
        assertEquals(3.885f, y1 - y0, 0.08f)
        assertEquals(1.475f, z1, 0.05f)
        assertTrue("segitiga ${m.indices.size / 3}", m.indices.size / 3 <= 8000)   // anggaran GPU Mali-G52
    }

    @Test
    fun lampsGlowWhenLit() {
        val c = FloatArray(4)
        EgoMesh.color(EgoMesh.MAT_TAIL, true, 1f, 1f, 1f, c); assertTrue(c[0] > 1f)
        EgoMesh.color(EgoMesh.MAT_HEAD, true, 1f, 1f, 1f, c); assertTrue(c[0] * 0.5f > 1f)   // muka depan shade 0,5
        EgoMesh.color(EgoMesh.MAT_TAIL, false, 1f, 1f, 1f, c); assertTrue(c[0] < 1f)
        EgoMesh.color(EgoMesh.MAT_PAINT, true, 0.96f, 0.95f, 0.97f, c)
        assertEquals(0.95f, c[1], 0f)
    }
}
