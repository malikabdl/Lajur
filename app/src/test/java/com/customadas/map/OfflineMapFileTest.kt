package com.customadas.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.io.File
import java.util.zip.GZIPOutputStream

/** v1.21.1: pembaca .ljmap (format ditulis scripts/offline_map/OfflineMapBuilder.java; penulis di sini cerminannya). */
class OfflineMapFileTest {
    @get:Rule val tmp = TemporaryFolder()

    /** JSON sel persis seperti keluaran OfflineMapBuilder. */
    private val cellJson = """{"version":0.6,"generator":"Lajur offline","elements":[""" +
        """{"type":"way","id":10,"geometry":[{"lat":-6.2000000,"lon":106.8000000},{"lat":-6.2050000,"lon":106.8050000}],""" +
        """"tags":{"highway":"motorway","lanes":"3","oneway":"yes","toll":"yes","maxspeed":"100"}},""" +
        """{"type":"node","id":20,"lat":-6.2010000,"lon":106.8010000,"tags":{"barrier":"toll_booth","name":"GT Contoh"}},""" +
        """{"type":"node","id":21,"lat":-6.2020000,"lon":106.8020000,"tags":{"highway":"motorway_junction","ref":"14","name":"Contoh"}},""" +
        """{"type":"way","id":30,"center":{"lat":-6.2030000,"lon":106.8030000},"tags":{"highway":"rest_area","name":"KM 19"}}]}"""

    private fun gz(s: String): ByteArray {
        val bo = ByteArrayOutputStream()
        GZIPOutputStream(bo).use { it.write(s.toByteArray()) }
        return bo.toByteArray()
    }

    /** Wilayah 3×3 sel mulai (lat0, lon0); semua tercakup kecuali (lat0+2, lon0+2); hanya sel tengah berisi. */
    private fun writeFile(lat0: Int, lon0: Int): File {
        val f = tmp.newFile("uji.ljmap")
        val bm = ByteArray(2)
        for (bit in 0 until 9) if (bit != 8) bm[bit ushr 3] = (bm[bit ushr 3].toInt() or (1 shl (bit and 7))).toByte()
        val blob = gz(cellJson)
        val headerLen = 8 + 8 + 16 + bm.size + 4 + 20
        DataOutputStream(f.outputStream()).use { o ->
            o.write(OfflineMapFile.MAGIC)
            o.writeLong(1_700_000_000_000L)
            o.writeInt(lat0); o.writeInt(lon0); o.writeInt(3); o.writeInt(3)
            o.write(bm)
            o.writeInt(1)
            o.writeLong(OfflineMapFile.key(lat0 + 1, lon0 + 1)); o.writeLong(headerLen.toLong()); o.writeInt(blob.size)
            o.write(blob)
        }
        return f
    }

    @Test
    fun coverage_entry_emptyAndOutside() {
        val c = OverpassClient.cellOf(-6.2005, 106.8005)
        val m = OfflineMapFile.open(writeFile(c.latIdx - 1, c.lonIdx - 1))!!
        assertEquals(1_700_000_000_000L, m.snapshotMs)
        assertEquals(1, m.cellCount)
        assertTrue(m.covers(c))
        assertEquals(cellJson, m.read(c))
        // tercakup tanpa entri = tidak ada jalan
        assertEquals(OfflineMapFile.EMPTY, m.read(OverpassClient.Cell(c.latIdx - 1, c.lonIdx)))
        // bit cakupan mati & di luar kotak = null (pakai Overpass)
        assertNull(m.read(OverpassClient.Cell(c.latIdx + 1, c.lonIdx + 1)))
        assertFalse(m.covers(OverpassClient.Cell(c.latIdx + 5, c.lonIdx)))
        m.close()
    }

    @Test
    fun builderJson_parsesLikeOverpass() {
        val d = OverpassClient.parseCell(cellJson)
        assertEquals(1, d.ways.size)
        assertEquals(3, d.ways[0].lanes)
        assertEquals(1, d.tolls.size)
        assertEquals("GT Contoh", d.tolls[0].name)
        val kinds = d.features.map { it.kind }.toSet()
        assertTrue(FeatureKind.EXIT in kinds)
        assertTrue(FeatureKind.REST in kinds)
        assertEquals(0, OverpassClient.parseCell(OfflineMapFile.EMPTY).ways.size)
    }

    /** File .ljmap asli (env LAJUR_LJMAP, mis. jawa.ljmap di luar repo); dilewati bila tidak ada. */
    @Test
    fun realFile_ifPresent() {
        val path = System.getenv("LAJUR_LJMAP")
        org.junit.Assume.assumeTrue(path != null && File(path).isFile)
        val m = OfflineMapFile.open(File(path!!))!!
        val c = OverpassClient.cellOf(-6.1950, 106.8230)          // Bundaran HI (tempat umum)
        assertTrue(m.covers(c))
        val d = OverpassClient.parseCell(m.read(c)!!)
        assertTrue(d.ways.size > 100)
        assertTrue(d.features.isNotEmpty())
        // laut Jawa di utara Jakarta = tercakup, tanpa jalan
        assertEquals(OfflineMapFile.EMPTY, m.read(OverpassClient.cellOf(-5.5, 106.8)))
        m.close()
    }

    /**
     * v1.22.2: file diganti di path yang sama (unduhan selesai) → objek lama tetap membaca file lamanya; sesudah
     * close() tidak dibuka ulang lewat path (dulu: posisi data lama dibaca dari file baru) → ClosedException.
     */
    @Test
    fun replacedFile_oldObjectKeepsOldData_closedThrows() {
        val c = OverpassClient.cellOf(-6.2005, 106.8005)
        val f = writeFile(c.latIdx - 1, c.lonIdx - 1)
        val m = OfflineMapFile.open(f)!!
        // ganti isi path (posisi data berbeda): satu sel berisi teks lain
        val repl = tmp.newFile("baru.ljmap")
        val other = gz("""{"elements":[]}""" + " ".repeat(300))
        val bm = ByteArray(2) { 0xFF.toByte() }
        DataOutputStream(repl.outputStream()).use { o ->
            o.write(OfflineMapFile.MAGIC); o.writeLong(1_800_000_000_000L)
            o.writeInt(c.latIdx - 1); o.writeInt(c.lonIdx - 1); o.writeInt(3); o.writeInt(3)
            o.write(bm); o.writeInt(1)
            o.writeLong(OfflineMapFile.key(c.latIdx + 1, c.lonIdx + 1)); o.writeLong(56L); o.writeInt(other.size)
            o.write(other)
        }
        val replaced = repl.renameTo(f) || run { f.delete(); repl.renameTo(f) }
        if (replaced) assertEquals(cellJson, m.read(c))   // Windows bisa menolak ganti file yang terbuka
        m.close()
        try {
            m.read(c); org.junit.Assert.fail("read sesudah close harus gagal")
        } catch (_: OfflineMapFile.ClosedException) {}
        // sel di luar cakupan tidak menyentuh file → tetap null
        assertNull(m.read(OverpassClient.Cell(c.latIdx + 5, c.lonIdx)))
    }

    @Test
    fun notLjmap_returnsNull() {
        val f = tmp.newFile("bukan.ljmap"); f.writeText("halo dunia, bukan peta")
        assertNull(OfflineMapFile.open(f))
    }
}
