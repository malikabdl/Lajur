package com.customadas.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.osmdroid.tileprovider.tilesource.TileSourceFactory

class MapTilesTest {
    @Test
    fun url_isRetinaPngWithKey() {
        assertEquals("https://basemaps.cartocdn.com/dark_all/17/104614/67893@2x.png?key=abc123",
            MapTiles.url("dark_all", 17, 104614, 67893, "abc123"))
    }

    @Test
    fun noKey_fallsBackToMapnikWithInvertAtNight() {
        val src = MapTiles.forTheme(true, "")
        assertSame(TileSourceFactory.MAPNIK, src)
        assertSame(TileSourceFactory.MAPNIK, MapTiles.forTheme(false, "  \n"))
        assertTrue(MapTiles.needsInvert(src, isDay = false))
        assertFalse(MapTiles.needsInvert(src, isDay = true))
        assertEquals(MapTiles.ATTRIBUTION_OSM, MapTiles.attribution(""))
    }

    @Test
    fun withKey_cartoDayAndNight_noInvert() {
        val d = MapTiles.forTheme(true, "k1")
        val n = MapTiles.forTheme(false, "k1")
        assertNotEquals(TileSourceFactory.MAPNIK, d)
        assertNotEquals(d.name(), n.name())                   // cache siang & malam terpisah
        assertSame(d, MapTiles.forTheme(true, "k1"))          // tidak dibuat ulang tiap frame
        assertFalse(MapTiles.needsInvert(n, isDay = false))
        assertEquals(256, d.tileSizePixels)
        assertEquals(MapTiles.ATTRIBUTION_CARTO, MapTiles.attribution("k1"))
    }

    @Test
    fun loadingColors_matchStyle() {
        // Mapnik malam dibalik oleh filter → kotak memuat tetap terang (hasil akhirnya gelap)
        assertEquals(MapTiles.LOAD_BG_LIGHT, MapTiles.loadingBg(MapTiles.forTheme(false, "")))
        assertEquals(MapTiles.LOAD_BG_DARK, MapTiles.loadingBg(MapTiles.forTheme(false, "k1")))
        assertEquals(MapTiles.LOAD_BG_DARK, MapTiles.loadingBg(MapTiles.forTheme(false, "k1", labels = false)))
        assertEquals(MapTiles.LOAD_LINE_DARK, MapTiles.loadingLine(MapTiles.forTheme(false, "k1")))
        assertNotEquals(MapTiles.LOAD_BG_DARK, MapTiles.loadingBg(MapTiles.forTheme(true, "k1")))
        assertTrue(MapTiles.CACHE_TRIM_BYTES < MapTiles.CACHE_MAX_BYTES)
    }

    @Test
    fun cleanStyle_separateSourcesAndNoLabelUrls() {
        val clean = MapTiles.forTheme(true, "k1", labels = false)
        val labelled = MapTiles.forTheme(true, "k1", labels = true)
        assertNotEquals(clean.name(), labelled.name())              // cache terpisah
        assertNotEquals(MapTiles.forTheme(false, "k1", false).name(), clean.name())
        assertSame(TileSourceFactory.MAPNIK, MapTiles.forTheme(true, "", labels = false))   // tanpa key: Mapnik
        val idx = org.osmdroid.util.MapTileIndex.getTileIndex(17, 104614, 67893)
        assertTrue((clean as org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase).getTileURLString(idx)
            .startsWith("https://basemaps.cartocdn.com/rastertiles/voyager_nolabels/17/"))
    }

    @Test
    fun cleanKey_dropsPastedWhitespace() {
        assertEquals("AbC-12_x", MapTiles.cleanKey(" AbC-12_x \n"))
        assertEquals("ab", MapTiles.cleanKey("a b\t"))
        assertEquals("", MapTiles.cleanKey(" &/?= "))
    }
}
