package com.customadas.util

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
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
}
