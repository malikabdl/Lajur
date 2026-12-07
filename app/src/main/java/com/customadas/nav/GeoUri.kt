package com.customadas.nav

import java.net.URLDecoder

/**
 * Pengurai URI `geo:` (v1.1, murni & diuji) — tautan lokasi dari WhatsApp, kontak, browser, dsb.
 *
 * - `geo:lat,lon` / `geo:lat,lon?z=17`            → koordinat
 * - `geo:0,0?q=lat,lon(Label)`                     → koordinat + label
 * - `geo:0,0?q=Monas+Jakarta` / `geo:lat,lon?q=…`  → teks pencarian
 */
object GeoUri {

    sealed class Result {
        data class Coord(val place: Place) : Result()
        data class Query(val text: String) : Result()
    }

    private val COORD = Regex("""^\s*(-?\d+(?:\.\d+)?)\s*,\s*(-?\d+(?:\.\d+)?)\s*(?:\((.*)\))?\s*$""")

    fun parse(uri: String?): Result? {
        if (uri == null || !uri.startsWith("geo:", ignoreCase = true)) return null
        val body = uri.substring(4)
        val path = body.substringBefore('?')
        val query = if ('?' in body) body.substringAfter('?') else ""
        val q = query.split('&').firstOrNull { it.startsWith("q=") }?.substring(2)?.let { decode(it) }?.trim()

        if (!q.isNullOrEmpty()) {
            COORD.matchEntire(q)?.let { m -> coord(m.groupValues[1], m.groupValues[2], m.groupValues[3])?.let { return it } }
            return Result.Query(q)
        }
        val m = COORD.matchEntire(decode(path.substringBefore(';'))) ?: return null
        return coord(m.groupValues[1], m.groupValues[2], m.groupValues[3])
    }

    private fun coord(la: String, lo: String, label: String): Result? {
        val lat = la.toDoubleOrNull() ?: return null
        val lon = lo.toDoubleOrNull() ?: return null
        if (lat !in -90.0..90.0 || lon !in -180.0..180.0) return null
        if (lat == 0.0 && lon == 0.0) return null          // "geo:0,0" tanpa q = tidak ada lokasi
        val name = label.trim().ifEmpty { String.format(java.util.Locale.US, "%.5f, %.5f", lat, lon) }
        return Result.Coord(Place(name, "", lat, lon))
    }

    private fun decode(s: String): String = try { URLDecoder.decode(s, "UTF-8") } catch (e: Exception) { s }
}
