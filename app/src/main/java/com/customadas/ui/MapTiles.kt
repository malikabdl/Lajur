package com.customadas.ui

import org.osmdroid.tileprovider.tilesource.ITileSource
import org.osmdroid.tileprovider.tilesource.OnlineTileSourceBase
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.MapTileIndex

/**
 * v1.11: tile panel peta.
 * - Dengan key CARTO (Pengaturan → Peta & navigasi): siang Voyager, malam Dark Matter (gelap yang dirancang).
 * - Peta bersih (bawaan, `mapLabels` mati): siang Positron `light_nolabels`, malam `dark_nolabels` — hanya jalan, tanpa
 *   nama jalan/POI → tidak ada teks yang ikut berputar saat heading-up (nama jalan ada di kartu belokan).
 * - Tanpa key: Mapnik osm.org seperti dulu (malam = warna dibalik, [needsInvert]).
 *
 * CARTO mewajibkan key sejak 2026 (tanpa key setiap tile bertanda "API KEY REQUIRED"). Key gratis untuk pemakaian
 * non-komersial, diminta sendiri oleh pengguna dan TIDAK boleh dibagikan → hanya disimpan di prefs perangkat, tidak
 * pernah di repo / BuildConfig / APK rilis.
 *
 * Gambar @2x (512 px) dideklarasikan sebagai tile 256: dengan `isTilesScaledToDpi` (TS10s 240 dpi → ×1,5) tile
 * digambar 384 px dari gambar 512 px → tajam, dan huruf label berukuran benar untuk kepadatan layar.
 */
object MapTiles {
    const val ATTRIBUTION_CARTO = "© OpenStreetMap contributors © CARTO"
    const val ATTRIBUTION_OSM = "© OpenStreetMap"
    private const val HOST = "https://basemaps.cartocdn.com/"

    /** Key yang dipakai: hanya huruf, angka, '-' dan '_' (spasi/baris baru dari tempel dibuang). */
    fun cleanKey(raw: String): String = raw.filter { it.isLetterOrDigit() || it == '-' || it == '_' }

    /** `https://basemaps.cartocdn.com/{style}/{z}/{x}/{y}@2x.png?key=…` */
    fun url(style: String, z: Int, x: Int, y: Int, key: String): String = "$HOST$style/$z/$x/$y@2x.png?key=$key"

    private class Carto(name: String, private val style: String, private val key: String,
                        val loadBg: Int, val loadLine: Int) :
        OnlineTileSourceBase(name, 0, 20, 256, "@2x.png", arrayOf(HOST), ATTRIBUTION_CARTO) {
        override fun getTileURLString(pMapTileIndex: Long): String =
            url(style, MapTileIndex.getZoom(pMapTileIndex), MapTileIndex.getX(pMapTileIndex),
                MapTileIndex.getY(pMapTileIndex), key)
    }

    // dibuat ulang hanya bila key berganti (osmdroid membandingkan objek sumber)
    private var builtFor: String? = null
    private var day: ITileSource = TileSourceFactory.MAPNIK
    private var night: ITileSource = TileSourceFactory.MAPNIK
    private var dayClean: ITileSource = TileSourceFactory.MAPNIK
    private var nightClean: ITileSource = TileSourceFactory.MAPNIK

    /** Nama sumber = folder cache osmdroid (tanpa key → ganti key tidak membuang cache). */
    @Synchronized
    fun forTheme(isDay: Boolean, rawKey: String, labels: Boolean = true): ITileSource {
        val key = cleanKey(rawKey)
        if (key.isEmpty()) return TileSourceFactory.MAPNIK
        if (key != builtFor) {
            day = Carto("CartoVoyager2x", "rastertiles/voyager", key, 0xFFF7F3EC.toInt(), 0xFFECE6DB.toInt())
            night = Carto("CartoDarkMatter2x", "dark_all", key, LOAD_BG_DARK, LOAD_LINE_DARK)
            // v1.12 (P2-1): voyager_nolabels (kontras jalan-daratan-air jauh lebih jelas siang hari dibanding Positron light_nolabels)
            dayClean = Carto("CartoVoyagerClean2x", "rastertiles/voyager_nolabels", key, 0xFFF7F3EC.toInt(), 0xFFECE6DB.toInt())
            nightClean = Carto("CartoDarkClean2x", "dark_nolabels", key, LOAD_BG_DARK, LOAD_LINE_DARK)
            builtFor = key
        }
        return if (labels) { if (isDay) day else night } else { if (isDay) dayClean else nightClean }
    }

    /** Mapnik tidak punya gaya gelap → dibalik warnanya saat malam (perilaku lama). */
    fun needsInvert(src: ITileSource, isDay: Boolean): Boolean = !isDay && src === TileSourceFactory.MAPNIK

    // latar kotak tile yang belum termuat (osmdroid bawaan: kotak-kotak abu-abu → kilatan saat geser/zoom/tema)
    const val LOAD_BG_LIGHT = 0xFFF2EFE9.toInt()      // daratan Mapnik / Voyager
    const val LOAD_LINE_LIGHT = 0xFFE6E2DA.toInt()
    const val LOAD_BG_DARK = 0xFF0E0E0E.toInt()       // daratan Dark Matter
    const val LOAD_LINE_DARK = 0xFF181818.toInt()

    /** Warna latar gaya CARTO; Mapnik (juga saat malam: filter pembalik ikut mengenai kotak ini) = warna terang. */
    fun loadingBg(src: ITileSource): Int = (src as? Carto)?.loadBg ?: LOAD_BG_LIGHT
    fun loadingLine(src: ITileSource): Int = (src as? Carto)?.loadLine ?: LOAD_LINE_LIGHT

    /** Cache tile di disk (osmdroid bawaan 600 MB): cukup untuk rute harian, tidak menghabiskan penyimpanan head unit. */
    const val CACHE_MAX_BYTES = 200L * 1024 * 1024
    const val CACHE_TRIM_BYTES = 160L * 1024 * 1024

    fun attribution(rawKey: String): String = if (cleanKey(rawKey).isEmpty()) ATTRIBUTION_OSM else ATTRIBUTION_CARTO
}
