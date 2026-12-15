package com.customadas.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MapCatalogTest {
    private val sha = "a".repeat(64)

    private fun region(file: String = "jawa.ljmap", bytes: Long = 546_000_000L, sha256: String = sha, snapshot: String = "2026-12-13") =
        """{"id":"java","name_en":"Java","name_id":"Pulau Jawa","file":"$file","bytes":$bytes,"sha256":"$sha256","snapshot":"$snapshot"}"""

    private fun catalog(vararg regions: String, version: Int = 1) = """{"version":$version,"regions":[${regions.joinToString(",")}]}"""

    @Test fun parsesValidRegion() {
        val list = MapCatalog.parse(catalog(region()))
        assertEquals(1, list.size)
        val r = list[0]
        assertEquals("jawa.ljmap", r.file)
        assertEquals(546_000_000L, r.bytes)
        assertEquals("https://github.com/malikabdl/Lajur/releases/download/maps/jawa.ljmap", r.url)
        assertEquals(MapCatalog.dateMs("2026-12-13"), r.snapshotMs)
    }

    @Test fun uppercaseShaIsNormalised() {
        assertEquals(sha, MapCatalog.parse(catalog(region(sha256 = sha.uppercase())))[0].sha256)
    }

    @Test fun rejectsUnsafeFileNames() {
        for (bad in listOf("../jawa.ljmap", "maps/jawa.ljmap", "https://evil.example/x.ljmap", "jawa.zip", ".ljmap", "Jawa.ljmap")) {
            assertTrue(bad, MapCatalog.parse(catalog(region(file = bad))).isEmpty())
        }
    }

    @Test fun rejectsBadShaSizeAndDate() {
        assertTrue(MapCatalog.parse(catalog(region(sha256 = "abc"))).isEmpty())
        assertTrue(MapCatalog.parse(catalog(region(bytes = 0))).isEmpty())
        assertTrue(MapCatalog.parse(catalog(region(bytes = 3_000_000_000L))).isEmpty())
        assertTrue(MapCatalog.parse(catalog(region(snapshot = "2026-13-40"))).isEmpty())
        assertTrue(MapCatalog.parse(catalog(region(snapshot = "13-12-2026"))).isEmpty())
    }

    @Test fun skipsInvalidKeepsValidAndDropsDuplicates() {
        val list = MapCatalog.parse(catalog(region(file = "../x.ljmap"), region(), region(), region(file = "sumatra.ljmap")))
        assertEquals(listOf("jawa.ljmap", "sumatra.ljmap"), list.map { it.file })
    }

    @Test fun otherVersionOrGarbageIsEmpty() {
        assertTrue(MapCatalog.parse(catalog(region(), version = 2)).isEmpty())
        assertTrue(MapCatalog.parse("<html>not json</html>").isEmpty())
        assertTrue(MapCatalog.parse("{}").isEmpty())
    }

    @Test fun statusComparesSnapshotDates() {
        val r = MapCatalog.parse(catalog(region()))[0]
        assertEquals(MapCatalog.Status.NOT_INSTALLED, MapCatalog.status(r, null))
        assertEquals(MapCatalog.Status.INSTALLED, MapCatalog.status(r, r.snapshotMs))
        assertEquals(MapCatalog.Status.UPDATE, MapCatalog.status(r, MapCatalog.dateMs("2026-11-01")))
        // file buatan sendiri yang lebih baru tidak ditawari "turun versi"
        assertEquals(MapCatalog.Status.INSTALLED, MapCatalog.status(r, MapCatalog.dateMs("2027-01-05")))
    }

    @Test fun dateMsIsUtcMidnight() {
        assertEquals(1_765_584_000_000L, MapCatalog.dateMs("2025-12-13"))
        assertNull(MapCatalog.dateMs("2025-02-30"))
    }
}
