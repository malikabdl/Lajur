package com.customadas.render

import kotlin.math.sqrt

/**
 * v1.6: mesh kotak bersudut tumpul untuk objek instanced (menggantikan kubus 8 sudut tajam).
 *
 * Satu mesh statis dipakai semua bagian objek; bentuk akhir dihitung di vertex shader per instance:
 *   R      = min(radius, skala/2) · uRound          (radius per sumbu, meter; 0 = sudut tajam)
 *   inner  = aPos·(skala − 2R) + (0, 0, R.z)        (kotak dalam yang dikecilkan)
 *   inner.xy ·= 1 − susut·aPos.z;  inner.y += geserY·aPos.z   (meruncing ke atas: kaca depan miring, kabin)
 *   posisi = inner + aNormal·R + offset            (= kotak dalam "disapu" elipsoid radius R)
 * Radius per sumbu boleh beda: (0,04, 0,3, 0,3) pada ban 0,2×0,6×0,6 m menghasilkan silinder berpinggir bulat.
 *
 * Tata letak: tiap muka kubus = grid M×M (cube-sphere; tiap tepi lengkung dibagi [SEG] segmen per muka →
 * 2·SEG segmen per 90°), lalu 24 verteks kubus biasa untuk mode lowPoly (dirender dengan uRound = 0).
 * Per verteks [FLOATS] float: pos (σ·0,5, z ∈ {0,1}), arah normal satuan, shade (pencahayaan dipanggang,
 * sama dengan kubus lama pada muka datar). Murni (diuji JVM).
 */
object RoundedBoxMesh {
    const val SEG = 2
    private const val M = 2 * (SEG + 1)
    const val FLOATS = 7
    const val ROUND_VERTS = 6 * M * M
    const val CUBE_VERTS = 24
    const val VERTS = ROUND_VERTS + CUBE_VERTS
    const val ROUND_INDICES = 6 * (M - 1) * (M - 1) * 6
    const val CUBE_INDICES = 36
    const val INDICES = ROUND_INDICES + CUBE_INDICES

    /** (sumbu normal, tanda) tiap muka; sumbu lain = u, v (urutan bebas, lilitan dibetulkan saat dibangun). */
    private val FACE_AXIS = intArrayOf(2, 2, 1, 1, 0, 0)
    private val FACE_SIGN = intArrayOf(1, -1, -1, 1, -1, 1)

    /** Shade sama dengan kubus lama: atas 1,0 · belakang (−y, menghadap kamera) 0,82 · samping 0,66 · depan 0,5 · bawah 0,3. */
    fun shade(nx: Float, ny: Float, nz: Float): Float =
        nx * nx * 0.66f + ny * ny * (if (ny < 0f) 0.82f else 0.5f) + nz * nz * (if (nz > 0f) 1.0f else 0.3f)

    fun vertices(): FloatArray {
        val v = FloatArray(VERTS * FLOATS)
        var k = 0
        val sig = IntArray(3); val d = FloatArray(3)
        for (f in 0 until 6) {
            val a = FACE_AXIS[f]; val u = (a + 1) % 3; val w = (a + 2) % 3
            for (j in 0 until M) for (i in 0 until M) {
                sig[a] = FACE_SIGN[f]; d[a] = FACE_SIGN[f].toFloat()
                sig[u] = sigma(i); d[u] = tang(i)
                sig[w] = sigma(j); d[w] = tang(j)
                val len = sqrt(d[0] * d[0] + d[1] * d[1] + d[2] * d[2])
                k = put(v, k, sig, d[0] / len, d[1] / len, d[2] / len)
            }
        }
        // kubus biasa (lowPoly): σ = sudut muka, normal = sumbu muka
        for (f in 0 until 6) {
            val a = FACE_AXIS[f]; val u = (a + 1) % 3; val w = (a + 2) % 3
            for (c in 0 until 4) {
                sig[a] = FACE_SIGN[f]
                sig[u] = if (c == 1 || c == 2) 1 else -1
                sig[w] = if (c >= 2) 1 else -1
                d[0] = 0f; d[1] = 0f; d[2] = 0f; d[a] = FACE_SIGN[f].toFloat()
                k = put(v, k, sig, d[0], d[1], d[2])
            }
        }
        return v
    }

    fun indices(): ShortArray {
        val v = vertices()
        val idx = ShortArray(INDICES)
        var o = 0
        for (f in 0 until 6) {
            val base = f * M * M
            for (j in 0 until M - 1) for (i in 0 until M - 1) {
                val a = base + j * M + i
                o = quad(idx, o, v, f, a, a + 1, a + 1 + M, a + M)
            }
        }
        for (f in 0 until 6) {
            val b = ROUND_VERTS + f * 4
            o = quad(idx, o, v, f, b, b + 1, b + 2, b + 3)
        }
        return idx
    }

    /** Posisi lokal verteks [vi] untuk satu instance — cermin persis vertex shader (uji & pratinjau PC). */
    fun place(
        v: FloatArray, vi: Int, out: FloatArray,
        w: Float, l: Float, h: Float, rx: Float, ry: Float, rz: Float,
        shrinkX: Float = 0f, shrinkY: Float = 0f, shiftY: Float = 0f
    ) {
        val o = vi * FLOATS
        val Rx = minOf(rx, w * 0.5f); val Ry = minOf(ry, l * 0.5f); val Rz = minOf(rz, h * 0.5f)
        val pz = v[o + 2]
        var ix = v[o] * (w - 2f * Rx)
        var iy = v[o + 1] * (l - 2f * Ry)
        val iz = pz * (h - 2f * Rz) + Rz
        ix *= 1f - shrinkX * pz
        iy = iy * (1f - shrinkY * pz) + shiftY * pz
        out[0] = ix + v[o + 3] * Rx
        out[1] = iy + v[o + 4] * Ry
        out[2] = iz + v[o + 5] * Rz
    }

    private fun sigma(i: Int) = if (i <= SEG) -1 else 1
    /** Koordinat tangen cube-sphere: −1..0 (sisi negatif), 0..1 (sisi positif); dua nilai 0 = pita muka datar. */
    private fun tang(i: Int) = if (i <= SEG) -1f + i.toFloat() / SEG else (i - SEG - 1).toFloat() / SEG

    private fun put(v: FloatArray, k: Int, sig: IntArray, nx: Float, ny: Float, nz: Float): Int {
        val o = k * FLOATS
        v[o] = sig[0] * 0.5f; v[o + 1] = sig[1] * 0.5f; v[o + 2] = if (sig[2] > 0) 1f else 0f
        v[o + 3] = nx; v[o + 4] = ny; v[o + 5] = nz
        v[o + 6] = shade(nx, ny, nz)
        return k + 1
    }

    /** Dua segitiga; lilitan dibuat CCW dilihat dari luar (GL_CULL_FACE aktif) diuji pada kotak contoh. */
    private fun quad(idx: ShortArray, o: Int, v: FloatArray, f: Int, a: Int, b: Int, c: Int, d: Int): Int {
        val p = FloatArray(12)
        val t = FloatArray(3)
        for ((q, vi) in intArrayOf(a, b, c, d).withIndex()) {
            place(v, vi, t, 1f, 1f, 1f, 0.25f, 0.25f, 0.25f)
            p[q * 3] = t[0]; p[q * 3 + 1] = t[1]; p[q * 3 + 2] = t[2]
        }
        // normal segitiga (a, b, c) vs arah muka
        val e1x = p[3] - p[0]; val e1y = p[4] - p[1]; val e1z = p[5] - p[2]
        val e2x = p[6] - p[0]; val e2y = p[7] - p[1]; val e2z = p[8] - p[2]
        val nAxis = when (FACE_AXIS[f]) { 0 -> e1y * e2z - e1z * e2y; 1 -> e1z * e2x - e1x * e2z; else -> e1x * e2y - e1y * e2x }
        val ccw = nAxis * FACE_SIGN[f] > 0f
        val s = if (ccw) intArrayOf(a, b, c, a, c, d) else intArrayOf(a, c, b, a, d, c)
        for (i in 0 until 6) idx[o + i] = s[i].toShort()
        return o + 6
    }
}
