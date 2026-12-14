package com.customadas.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DashcamRetentionTest {

    @Test
    fun `under 5 GB quota deletes nothing`() {
        val clips = listOf(
            DashcamRetention.ClipEntry("20261211_120000.mp4", 20L * 1024 * 1024),
            DashcamRetention.ClipEntry("20261211_120100.mp4", 20L * 1024 * 1024)
        )
        val del = DashcamRetention.toDelete(clips, maxBytes = 5L * 1024 * 1024 * 1024)
        assertTrue(del.isEmpty())
    }

    @Test
    fun `exceeding quota deletes oldest clips first and keeps newest`() {
        val gb = 1024L * 1024 * 1024
        val clips = listOf(
            DashcamRetention.ClipEntry("20261211_120200.mp4", 2L * gb),
            DashcamRetention.ClipEntry("20261211_120000.mp4", 2L * gb),
            DashcamRetention.ClipEntry("20261211_120100.mp4", 2L * gb)
        )
        // Total 6 GB, max 5 GB (reserve 32 MB) -> hapus 1 klip tertua (120000) -> sisa 4 GB <= 4.96 GB
        val del = DashcamRetention.toDelete(clips, maxBytes = 5L * gb)
        assertEquals(listOf("20261211_120000.mp4"), del)
    }

    @Test
    fun `never deletes the last remaining newest clip`() {
        val gb = 1024L * 1024 * 1024
        val clips = listOf(
            DashcamRetention.ClipEntry("20261211_120000.mp4", 3L * gb),
            DashcamRetention.ClipEntry("20261211_120100.mp4", 3L * gb)
        )
        val del = DashcamRetention.toDelete(clips, maxBytes = 1L * gb)
        assertEquals(listOf("20261211_120000.mp4"), del)
    }

    @Test
    fun `i420ToNv12 preserves Y plane and interleaves U and V`() {
        // 4x2 frame: Y = 8 bytes, U = 2 bytes, V = 2 bytes
        val src = byteArrayOf(
            1, 2, 3, 4, 5, 6, 7, 8,     // Y
            10, 20,                      // U
            30, 40                       // V
        )
        val dst = ByteArray(12)
        Mp4ClipEncoder.i420ToNv12(src, dst, 4, 2)
        assertArrayEquals(
            byteArrayOf(
                1, 2, 3, 4, 5, 6, 7, 8,  // Y
                10, 30, 20, 40           // UVUV
            ),
            dst
        )
    }

    @Test
    fun `formatSize formats MB and GB cleanly`() {
        assertEquals("18.5 MB", DashcamRetention.formatSize((18.5 * 1024 * 1024).toLong()))
        assertEquals("5.00 GB", DashcamRetention.formatSize(5L * 1024 * 1024 * 1024))
    }

    // ---------- v1.20.5: urutan tahan jam salah ----------

    @Test
    fun `sequence number is parsed and old date names count as oldest`() {
        assertEquals(42L, DashcamRetention.seqOf("00000042-20261212_093810.mp4"))
        assertEquals(-1L, DashcamRetention.seqOf("20261212_093810.mp4"))
        assertEquals(-1L, DashcamRetention.seqOf("0000004x-20261212_093810.mp4"))
        assertEquals("00000007-20261212_093810.mp4", DashcamRetention.clipName(7, "20261212_093810"))
        assertEquals("20261212_093810", DashcamRetention.dateStamp("00000007-20261212_093810.mp4"))
        assertEquals("20261212_093810", DashcamRetention.dateStamp("20261212_093810.mp4"))
    }

    @Test
    fun `next sequence follows the largest existing number`() {
        assertEquals(0L, DashcamRetention.nextSeq(emptyList()))
        assertEquals(0L, DashcamRetention.nextSeq(listOf("20261212_093810.mp4", "locked")))
        assertEquals(13L, DashcamRetention.nextSeq(listOf("00000003-20300101_000000.mp4", "00000012-20000101_000000.mp4")))
    }

    @Test
    fun `wrong clock does not delete the newest clip first`() {
        val gb = 1024L * 1024 * 1024
        // Klip 5 & 6 direkam setelah jam head unit kembali ke 2000 (belum sinkron) → nama tanggalnya lebih tua.
        val clips = listOf(
            DashcamRetention.ClipEntry("00000006-20000101_000100.mp4", 2L * gb),
            DashcamRetention.ClipEntry("00000004-20261212_093810.mp4", 2L * gb),
            DashcamRetention.ClipEntry("00000005-20000101_000000.mp4", 2L * gb),
            DashcamRetention.ClipEntry("20261211_080000.mp4", 2L * gb)
        )
        val del = DashcamRetention.toDelete(clips, maxBytes = 5L * gb)
        assertEquals(listOf("20261211_080000.mp4", "00000004-20261212_093810.mp4"), del)
    }

    @Test
    fun `event window overlap decides which segments get locked`() {
        // segmen 0..60 s, kejadian di 65 s → rentang 55..95 s mengenai segmen lama (pra-kejadian) dan segmen baru
        assertTrue(DashcamRetention.overlaps(0, 60_000, 55_000, 95_000))
        assertTrue(DashcamRetention.overlaps(60_000, 120_000, 55_000, 95_000))
        assertFalse(DashcamRetention.overlaps(120_000, 180_000, 55_000, 95_000))
        assertFalse(DashcamRetention.overlaps(0, 55_000, 55_000, 95_000))
    }

    // ---------- v1.20.6: urutan galeri ----------

    private fun clip(id: String, seq: Long, modifiedMs: Long, event: Boolean = false) =
        DashcamClip(id, id, "", event, null, java.io.File("x"), 0L, modifiedMs, seq = seq)

    @Test
    fun `gallery puts numbered clips first by sequence even when the clock jumped back`() {
        val list = listOf(
            clip("old-a", -1, modifiedMs = 9_000),            // klip lama tanpa nomor
            clip("loop-4", 4, modifiedMs = 5_000),
            clip("event-5", 5, modifiedMs = 100, event = true), // jam mundur → waktu file kecil
            clip("loop-6", 6, modifiedMs = 200),
            clip("old-b", -1, modifiedMs = 12_000)
        )
        val order = list.sortedWith(DashcamRetention.GALLERY_ORDER).map { it.id }
        assertEquals(listOf("loop-6", "event-5", "loop-4", "old-b", "old-a"), order)
    }

    @Test
    fun `seq file text is parsed safely`() {
        assertEquals(17L, DashcamRetention.parseSeq(" 17\n"))
        assertEquals(-1L, DashcamRetention.parseSeq("abc"))
        assertEquals(-1L, DashcamRetention.parseSeq("-3"))
        assertEquals(-1L, DashcamRetention.parseSeq(null))
    }

    @Test
    fun `shared counter continues after the largest loop or event number`() {
        val tmp = java.nio.file.Files.createTempDirectory("lajurseq").toFile()
        try {
            val loop = java.io.File(tmp, "dashcam").apply { mkdirs() }
            val events = java.io.File(tmp, "events").apply { mkdirs() }
            java.io.File(loop, "00000003-20000101_000000.mp4").writeText("")
            java.io.File(loop, "locked").mkdirs()
            java.io.File(java.io.File(loop, "locked"), "00000007-20000101_000100.mp4").writeText("")
            val ev = java.io.File(events, "20261212_095009_manual").apply { mkdirs() }
            java.io.File(ev, DashcamRetention.SEQ_FILE).writeText("9")
            java.io.File(events, "20261201_080000_fcw").mkdirs()   // kejadian lama tanpa seq.txt
            assertEquals(9L, ClipSeq.readEventSeq(ev))
            assertEquals(10L, ClipSeq.scan(loop, events))
            java.io.File(ev, DashcamRetention.SEQ_FILE).delete()
            assertEquals(8L, ClipSeq.scan(loop, events))
        } finally {
            tmp.deleteRecursively()
        }
    }
}
