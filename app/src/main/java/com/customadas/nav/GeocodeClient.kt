package com.customadas.nav

import com.customadas.util.I18n
import com.customadas.util.tr

import org.json.JSONArray
import java.net.URLEncoder
import java.util.Locale

/**
 * Pencarian tempat lewat Nominatim OSM (v1.0).
 * Aturan pakai Nominatim: maks 1 permintaan/detik, tanpa autocomplete per huruf → hanya dipanggil saat tombol CARI.
 * Privasi: berisi teks pencarian + kotak ±0,5° di sekitar posisi (untuk mengutamakan hasil dekat) + User-Agent generik.
 */
object GeocodeClient {
    private const val ENDPOINT = "https://nominatim.openstreetmap.org/search"
    private var lastMs = 0L

    /**
     * Hasil pencarian. [places] null = gagal (lihat [error]); kosong = tidak ditemukan di semua variasi.
     * [usedQuery] = variasi teks yang memberi hasil (bisa beda dari ketikan, mis. "Jalan Kemang Raya, Jakarta").
     */
    data class Result(val places: List<Place>?, val error: String = "", val usedQuery: String = "")

    /** Cari dengan variasi [GeocodeQuery.variants] sampai ada hasil. Panggil dari thread latar (bisa ±4,5 s). */
    fun searchSmart(query: String, nearLat: Double, nearLon: Double): Result {
        val vs = GeocodeQuery.variants(query)
        if (vs.isEmpty()) return Result(emptyList())
        var lastErr = ""
        var anyOk = false
        for (q in vs) {
            val r = searchOnce(q, nearLat, nearLon)
            if (r.places == null) { lastErr = r.error; if (r.error.startsWith("HTTP 4")) break else continue }
            anyOk = true
            if (r.places.isNotEmpty()) return r
        }
        return if (anyOk) Result(emptyList()) else Result(null, lastErr.ifEmpty { tr("no response", "tanpa respon") })
    }

    /** Lama (v1.0): null = gagal, list kosong = tidak ditemukan. */
    fun search(query: String, nearLat: Double, nearLon: Double): List<Place>? = searchOnce(query, nearLat, nearLon).places

    @Synchronized
    private fun searchOnce(query: String, nearLat: Double, nearLon: Double): Result {
        val q = query.trim()
        if (q.isEmpty()) return Result(emptyList())
        val now = System.currentTimeMillis()
        if (now - lastMs < 1100) Thread.sleep(1100 - (now - lastMs))
        lastMs = System.currentTimeMillis()
        val url = buildString {
            append(ENDPOINT).append("?format=jsonv2&limit=8&countrycodes=id&accept-language=" + (if (I18n.isId) "id" else "en,id") + "&q=")
            append(URLEncoder.encode(q, "UTF-8"))
            if (!nearLat.isNaN() && !nearLon.isNaN()) {
                append(String.format(Locale.US, "&viewbox=%.3f,%.3f,%.3f,%.3f", nearLon - 0.5, nearLat + 0.5, nearLon + 0.5, nearLat - 0.5))
            }
        }
        val resp = RouteClient.httpGetDetailed(url)
        val body = resp.body ?: return Result(null, resp.error)
        return try { Result(parse(body), usedQuery = q) } catch (e: Exception) { Result(null, tr("invalid response", "respon tidak valid")) }
    }

    /** Parse array JSON Nominatim → tempat (nama = `name` atau bagian pertama `display_name`). */
    fun parse(json: String): List<Place> {
        val arr = JSONArray(json)
        val out = ArrayList<Place>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val lat = o.optString("lat").toDoubleOrNull() ?: continue
            val lon = o.optString("lon").toDoubleOrNull() ?: continue
            val display = o.optString("display_name")
            val name = o.optString("name").ifEmpty { display.substringBefore(',').trim() }
            val addr = display.removePrefix(name).trimStart(',', ' ')
            out.add(Place(name, addr, lat, lon))
        }
        return out
    }
}
