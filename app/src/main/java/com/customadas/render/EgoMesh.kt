package com.customadas.render

import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * v1.9.1: mesh mobil sendiri (Mazda 2 DE hatchback, dimodelkan sendiri di Blender — tanpa logo) dari aset
 * [ASSET], menggantikan susunan kotak [ObjectShapes.egoMazda2] kecuali saat lowPoly (HOT/CRITICAL).
 *
 * Format LJM1 (little-endian): "LJM1", int32 nVert, int32 nIndex, int32 nRange,
 * nRange × (int32 material, int32 firstIndex, int32 indexCount), nVert × float (x, y, z, nx, ny, nz),
 * nIndex × uint16. Koordinat ego: x kanan, y maju, z atas, meter; pusat (0,0), z = 0 di tanah.
 * Hasil: verteks [FLOATS] float (pos, normal, shade) — tata letak sama dengan [RoundedBoxMesh]. Murni (diuji JVM).
 */
class EgoMesh private constructor(
    val vertices: FloatArray,
    val indices: ShortArray,
    /** Kembar tiga (material, firstIndex, indexCount); rentang berurutan & menutup semua indeks. */
    val ranges: IntArray,
) {
    val vertexCount: Int get() = vertices.size / FLOATS
    val rangeCount: Int get() = ranges.size / 3

    companion object {
        /** Dimodelkan sendiri (blender) — ikut repo & APK publik. */
        const val ASSET = "models/ego_mazda2.bin"
        /** Mesh pribadi pemilik (aset pihak ketiga) — gitignored, tidak ikut repo publik; diutamakan bila ada. */
        const val ASSET_LOCAL = "models/ego_local.bin"
        const val FLOATS = RoundedBoxMesh.FLOATS

        const val MAT_PAINT = 0
        const val MAT_GLASS = 1
        const val MAT_BLACK = 2
        const val MAT_HEAD = 3
        const val MAT_TAIL = 4
        const val MAT_TIRE = 5
        const val MAT_RIM = 6
        const val MAT_GREY = 7
        const val MATERIALS = 8

        private const val MAX_VERTS = 65_535
        private const val MAX_INDICES = 60_000

        /** null bila data rusak / bukan LJM1 (renderer lalu memakai susunan kotak lama). */
        fun parse(bytes: ByteArray): EgoMesh? {
            if (bytes.size < 16) return null
            val bb = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            if (bb.get() != 'L'.code.toByte() || bb.get() != 'J'.code.toByte() ||
                bb.get() != 'M'.code.toByte() || bb.get() != '1'.code.toByte()) return null
            val nVert = bb.int; val nIndex = bb.int; val nRange = bb.int
            if (nVert !in 3..MAX_VERTS || nIndex !in 3..MAX_INDICES || nIndex % 3 != 0 || nRange !in 1..64) return null
            val need = 16L + nRange * 12L + nVert * 24L + nIndex * 2L
            if (bytes.size < need) return null
            val ranges = IntArray(nRange * 3)
            var next = 0
            for (r in 0 until nRange) {
                val mat = bb.int; val first = bb.int; val count = bb.int
                if (mat !in 0 until MATERIALS || first != next || count <= 0 || count % 3 != 0) return null
                ranges[r * 3] = mat; ranges[r * 3 + 1] = first; ranges[r * 3 + 2] = count
                next = first + count
            }
            if (next != nIndex) return null
            val v = FloatArray(nVert * FLOATS)
            for (i in 0 until nVert) {
                val o = i * FLOATS
                v[o] = bb.float; v[o + 1] = bb.float; v[o + 2] = bb.float
                val nx = bb.float; val ny = bb.float; val nz = bb.float
                if (!(v[o].isFinite() && v[o + 1].isFinite() && v[o + 2].isFinite() &&
                        nx.isFinite() && ny.isFinite() && nz.isFinite())) return null
                v[o + 3] = nx; v[o + 4] = ny; v[o + 5] = nz
                v[o + 6] = RoundedBoxMesh.shade(nx, ny, nz)
            }
            val idx = ShortArray(nIndex)
            for (i in 0 until nIndex) {
                val k = bb.short.toInt() and 0xFFFF
                if (k >= nVert) return null
                idx[i] = k.toShort()
            }
            smoothNormals(v, idx)
            return EgoMesh(v, idx, ranges)
        }

        /**
         * v1.19.1: rata-ratakan normal muka (area-weighted) antar-segitiga yang berbagi posisi (kuantisasi 1 mm)
         * bila sudut ≤ 38° → menghilangkan efek patah antar-poligon di lekukan bodi sambil menjaga garis tegas pintu/kaca.
         * Jalan sekali saat startup (0 biaya per-frame).
         */
        internal fun smoothNormals(v: FloatArray, idx: ShortArray) {
            val nVert = v.size / FLOATS
            val nTri = idx.size / 3
            if (nVert < 3 || nTri < 1) return
            val fnx = FloatArray(nTri); val fny = FloatArray(nTri); val fnz = FloatArray(nTri)
            val fux = FloatArray(nTri); val fuy = FloatArray(nTri); val fuz = FloatArray(nTri)
            val buckets = HashMap<Long, IntArray>(nVert)
            val counts = HashMap<Long, Int>(nVert)
            fun keyOf(vi: Int): Long {
                val o = vi * FLOATS
                val qx = (Math.round(v[o] * 1000f) + 32768).toLong() and 0xFFFFL
                val qy = (Math.round(v[o + 1] * 1000f) + 32768).toLong() and 0xFFFFL
                val qz = (Math.round(v[o + 2] * 1000f) + 32768).toLong() and 0xFFFFL
                return (qx shl 32) or (qy shl 16) or qz
            }
            for (t in 0 until nTri) {
                val i0 = (idx[t * 3].toInt() and 0xFFFF) * FLOATS
                val i1 = (idx[t * 3 + 1].toInt() and 0xFFFF) * FLOATS
                val i2 = (idx[t * 3 + 2].toInt() and 0xFFFF) * FLOATS
                val ax = v[i1] - v[i0]; val ay = v[i1 + 1] - v[i0 + 1]; val az = v[i1 + 2] - v[i0 + 2]
                val bx = v[i2] - v[i0]; val by = v[i2 + 1] - v[i0 + 1]; val bz = v[i2 + 2] - v[i0 + 2]
                val cx = ay * bz - az * by; val cy = az * bx - ax * bz; val cz = ax * by - ay * bx
                val len = kotlin.math.sqrt(cx * cx + cy * cy + cz * cz)
                fnx[t] = cx; fny[t] = cy; fnz[t] = cz
                if (len > 1e-8f) { fux[t] = cx / len; fuy[t] = cy / len; fuz[t] = cz / len }
                for (c in 0 until 3) {
                    val vi = idx[t * 3 + c].toInt() and 0xFFFF
                    val k = keyOf(vi)
                    val cur = counts[k] ?: 0
                    var arr = buckets[k]
                    if (arr == null) { arr = IntArray(8); buckets[k] = arr }
                    else if (cur >= arr.size) { arr = arr.copyOf(arr.size * 2); buckets[k] = arr }
                    arr[cur] = t
                    counts[k] = cur + 1
                }
            }
            val cosThresh = 0.788f // cos(38°)
            for (vi in 0 until nVert) {
                val o = vi * FLOATS
                var rx = v[o + 3]; var ry = v[o + 4]; var rz = v[o + 5]
                val rl = kotlin.math.sqrt(rx * rx + ry * ry + rz * rz)
                if (rl > 1e-8f) { rx /= rl; ry /= rl; rz /= rl } else continue
                val k = keyOf(vi)
                val cnt = counts[k] ?: continue
                val arr = buckets[k] ?: continue
                var sx = 0f; var sy = 0f; var sz = 0f
                for (j in 0 until cnt) {
                    val t = arr[j]
                    val dot = rx * fux[t] + ry * fuy[t] + rz * fuz[t]
                    if (dot >= cosThresh) { sx += fnx[t]; sy += fny[t]; sz += fnz[t] }
                    else if (dot <= -cosThresh) { sx -= fnx[t]; sy -= fny[t]; sz -= fnz[t] }
                }
                val sl = kotlin.math.sqrt(sx * sx + sy * sy + sz * sz)
                val nx: Float; val ny: Float; val nz: Float
                if (sl > 1e-8f) { nx = sx / sl; ny = sy / sl; nz = sz / sl }
                else { nx = rx; ny = ry; nz = rz }
                v[o + 3] = nx; v[o + 4] = ny; v[o + 5] = nz
                v[o + 6] = RoundedBoxMesh.shade(nx, ny, nz)
            }
        }

        /**
         * Warna RGBA per material ke [out] (tanpa alokasi — dipanggil di onDrawFrame). Cat = [pr],[pg],[pb]
         * (putih Mazda 2). Lampu menyala ([lit]) = warna > 1: tetap terang setelah shade muka (depan 0,5,
         * belakang 0,82), tampak bercahaya seperti [ObjectShapes.LIT_R] / [ObjectShapes.HEAD_LIT].
         */
        fun color(mat: Int, lit: Boolean, pr: Float, pg: Float, pb: Float, out: FloatArray) {
            var r: Float; var g: Float; var b: Float
            when (mat) {
                MAT_GLASS -> { r = 0.11f; g = 0.13f; b = 0.16f }
                MAT_BLACK -> { r = 0.06f; g = 0.06f; b = 0.07f }
                MAT_HEAD -> if (lit) { r = 2.6f; g = 2.5f; b = 2.2f } else { r = 1.0f; g = 1.0f; b = 1.06f }
                MAT_TAIL -> if (lit) { r = ObjectShapes.LIT_R * 1.25f; g = ObjectShapes.LIT_G; b = ObjectShapes.LIT_B }
                            else { r = 0.9f; g = 0.12f; b = 0.12f }
                MAT_TIRE -> { r = 0.07f; g = 0.07f; b = 0.08f }
                MAT_RIM -> { r = 0.72f; g = 0.73f; b = 0.76f }
                MAT_GREY -> { r = 0.42f; g = 0.43f; b = 0.45f }
                else -> { r = pr; g = pg; b = pb }
            }
            out[0] = r; out[1] = g; out[2] = b; out[3] = 1f
        }
    }
}
