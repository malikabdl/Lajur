package com.customadas.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FileLogRetentionTest {

    private val mb = 1024L * 1024

    @Test fun names() {
        assertEquals("lajur_20261212.log", FileLogRetention.fileName("20261212"))
        assertTrue(FileLogRetention.isLogName("lajur_20261212.log"))
        assertFalse(FileLogRetention.isLogName("lajur_2026.log"))
        assertFalse(FileLogRetention.isLogName("trips.jsonl"))
    }

    @Test fun keepsNewestSevenDays() {
        val files = (1..10).map { "lajur_202612%02d.log".format(it) to 1 * mb }
        val del = FileLogRetention.toDelete(files)
        assertEquals(listOf("lajur_20261203.log", "lajur_20261202.log", "lajur_20261201.log"), del)
    }

    @Test fun totalSizeCap_butNeverTodaysFile() {
        val files = listOf("lajur_20261212.log" to 30 * mb, "lajur_20261211.log" to 15 * mb, "lajur_20261210.log" to 10 * mb)
        assertEquals(listOf("lajur_20261210.log"), FileLogRetention.toDelete(files))
        // file terbaru sendiri melebihi batas total → tetap disimpan
        assertEquals(emptyList<String>(), FileLogRetention.toDelete(listOf("lajur_20261212.log" to 60 * mb)))
    }

    @Test fun ignoresOtherFiles() {
        assertEquals(emptyList<String>(), FileLogRetention.toDelete(listOf("readme.txt" to 99 * mb)))
    }
}
