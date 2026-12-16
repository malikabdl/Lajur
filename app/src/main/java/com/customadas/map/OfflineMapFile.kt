package com.customadas.map

import android.util.Log
import java.io.File
import java.io.RandomAccessFile
import java.util.zip.GZIPInputStream

/**
 * v1.21.1: peta offline `.ljmap` (dibuat di PC oleh `scripts/offline_map/OfflineMapBuilder.java` dari extract OSM,
 * mis. Pulau Jawa). Isi sel = JSON berbentuk respon Overpass → dibaca [OverpassClient.parseCell] tanpa perubahan.
 * Format: lihat komentar di OfflineMapBuilder.java (ubah bersamaan).
 *
 * Privasi: sel yang tercakup TIDAK diminta ke server mana pun.
 */
class OfflineMapFile private constructor(
    val file: File,
    /** Tanggal data OSM (epoch ms, UTC). */
    val snapshotMs: Long,
    private val lat0: Int, private val lon0: Int, private val nLat: Int, private val nLon: Int,
    private val bitmap: ByteArray,
    private val keys: LongArray, private val offsets: LongArray, private val lengths: IntArray,
    /**
     * v1.22.2: handle yang dipakai saat header dibaca, tetap terbuka → bila file diganti di path yang sama (unduhan
     * selesai), objek ini tetap membaca file lamanya sampai [close]; sesudah [close] tidak dibuka ulang (dulu dibuka
     * lagi lewat path → posisi data lama dibaca dari file baru, dan handle-nya tak pernah ditutup).
     */
    private var raf: RandomAccessFile?
) {
    private val lock = Any()

    /** Dibaca sesudah [close] (pemindaian ulang folder); pemanggil mencari file lagi. */
    class ClosedException : java.io.IOException("offline map closed")

    val cellCount: Int get() = keys.size

    /** Pusat sel di dalam wilayah peta (tercakup; sel tanpa entri = tidak ada jalan). */
    fun covers(cell: OverpassClient.Cell): Boolean {
        val a = cell.latIdx - lat0; val b = cell.lonIdx - lon0
        if (a < 0 || b < 0 || a >= nLat || b >= nLon) return false
        val bit = a * nLon + b
        return (bitmap[bit ushr 3].toInt() and (1 shl (bit and 7))) != 0
    }

    /** JSON sel; null = di luar wilayah. Sel tercakup tanpa jalan → [EMPTY]. */
    fun read(cell: OverpassClient.Cell): String? {
        if (!covers(cell)) return null
        val i = keys.binarySearch(key(cell.latIdx, cell.lonIdx))
        if (i < 0) return EMPTY
        val buf = ByteArray(lengths[i])
        synchronized(lock) {
            val r = raf ?: throw ClosedException()
            r.seek(offsets[i])
            r.readFully(buf)
        }
        return GZIPInputStream(buf.inputStream()).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    fun close() = synchronized(lock) { try { raf?.close() } catch (_: Exception) {}; raf = null }

    companion object {
        private const val TAG = "OfflineMap"
        const val EMPTY = "{\"elements\":[]}"
        val MAGIC = "LJMAP1\n\u0000".toByteArray(Charsets.ISO_8859_1)

        fun key(latIdx: Int, lonIdx: Int): Long = (latIdx + 50000L) * 100000L + (lonIdx + 50000L)

        /** v1.22: tanggal data (epoch ms) dari header saja, tanpa membaca indeks; null bila bukan .ljmap. */
        fun readSnapshot(f: File): Long? = try {
            RandomAccessFile(f, "r").use { r ->
                val magic = ByteArray(8); r.readFully(magic)
                if (magic.contentEquals(MAGIC)) r.readLong() else null
            }
        } catch (_: Exception) { null }

        /** Buka header + indeks (±20 B per sel di memori); null bila bukan file .ljmap yang valid. */
        fun open(f: File): OfflineMapFile? {
            var r: RandomAccessFile? = null
            return try {
                r = RandomAccessFile(f, "r")
                val magic = ByteArray(8); r.readFully(magic)
                if (!magic.contentEquals(MAGIC)) { r.close(); return null }
                val snap = r.readLong()
                val lat0 = r.readInt(); val lon0 = r.readInt(); val nLat = r.readInt(); val nLon = r.readInt()
                if (nLat <= 0 || nLon <= 0 || nLat.toLong() * nLon > 50_000_000L) { r.close(); return null }
                val bm = ByteArray(((nLat.toLong() * nLon + 7) / 8).toInt()); r.readFully(bm)
                val n = r.readInt()
                if (n < 0 || n > 20_000_000) { r.close(); return null }
                val idx = ByteArray(n * 20); r.readFully(idx)
                val bb = java.nio.ByteBuffer.wrap(idx)
                val keys = LongArray(n); val offs = LongArray(n); val lens = IntArray(n)
                for (k in 0 until n) { keys[k] = bb.long; offs[k] = bb.long; lens[k] = bb.int }
                OfflineMapFile(f, snap, lat0, lon0, nLat, nLon, bm, keys, offs, lens, r)
            } catch (e: Exception) {
                try { r?.close() } catch (_: Exception) {}
                Log.w(TAG, "peta offline ${f.name} tidak terbaca: ${e.javaClass.simpleName}")
                null
            }
        }
    }
}

/**
 * v1.21.1: semua `*.ljmap` di satu folder (bawaan `/sdcard/CustomAdas/maps`). Dipindai ulang bila isi folder berubah
 * (dicek maks tiap 60 s), jadi file baru bisa disalin tanpa memulai ulang app.
 */
class OfflineMaps(private val dir: File) {
    @Volatile private var files: List<OfflineMapFile> = emptyList()
    private var sig = ""
    private var lastScanMs = 0L
    private var seenGeneration = -1

    @Synchronized
    private fun refresh() {
        val now = System.currentTimeMillis()
        val gen = generation
        if (gen == seenGeneration && lastScanMs != 0L && now - lastScanMs < 60_000L) return
        seenGeneration = gen
        lastScanMs = now
        val list = dir.listFiles { f -> f.isFile && f.name.endsWith(".ljmap") }?.sortedBy { it.name } ?: emptyList()
        val s = list.joinToString("|") { "${it.name}:${it.length()}:${it.lastModified()}" }
        if (s == sig) return
        sig = s
        val old = files
        files = list.mapNotNull { OfflineMapFile.open(it) }
        old.forEach { it.close() }   // pembaca yang masih memegang objek lama → ClosedException → cari lagi
        val msg = if (files.isEmpty()) "peta offline: tidak ada"
            else "peta offline: " + files.joinToString { "${it.file.name} ${it.cellCount} sel" }
        Log.i("OfflineMap", msg)
        com.customadas.util.FileLog.i("MAP", msg)
    }

    /** File yang mencakup [cell], atau null. */
    fun find(cell: OverpassClient.Cell): OfflineMapFile? {
        refresh()
        return files.firstOrNull { it.covers(cell) }
    }

    companion object {
        /** Folder bawaan peta offline (disalin manual atau diunduh dari Pengaturan). */
        val DEFAULT_DIR: File get() = File(android.os.Environment.getExternalStorageDirectory(), "CustomAdas/maps")

        @Volatile private var generation = 0

        /** v1.22: file dipasang/dihapus dari app → pindai ulang pada pencarian berikutnya (tanpa tunggu 60 s). */
        fun invalidate() { generation++ }
    }
}
