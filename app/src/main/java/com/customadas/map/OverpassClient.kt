package com.customadas.map

import android.util.Log
import com.customadas.assist.SpeedLimit
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.floor

/**
 * Data jalan OSM per sel grid 0,01° (~1,1 km) dari Overpass API, dengan cache file (v0.9).
 *
 * Privasi: permintaan hanya berisi bbox sel (koordinat dibulatkan ke grid 0,01°) dan User-Agent generik — tanpa
 * identitas pengguna/perangkat. Dipanggil HANYA dari thread latar [MapRoads].
 */
class OverpassClient(private val cacheDir: File) {

    data class Cell(val latIdx: Int, val lonIdx: Int) {
        val south get() = latIdx * CELL_DEG
        val west get() = lonIdx * CELL_DEG
        val north get() = south + CELL_DEG
        val east get() = west + CELL_DEG
        val key get() = "cell_${latIdx}_$lonIdx"
    }

    /** Ruas jalan sel; dari cache bila segar, atau unduh bila [allowDownload]. null = tidak tersedia. */
    fun load(cell: Cell, allowDownload: Boolean, nowMs: Long = System.currentTimeMillis()): List<RoadWay>? {
        val f = File(cacheDir, cell.key + ".json")
        val fresh = f.exists() && nowMs - f.lastModified() < CACHE_TTL_MS
        if (fresh || (f.exists() && !allowDownload)) {
            try { return parse(f.readText()) } catch (e: Exception) { Log.w(TAG, "cache rusak ${f.name}: $e"); f.delete() }
        }
        if (!allowDownload) return null
        val body = download(cell) ?: return if (f.exists()) runCatching { parse(f.readText()) }.getOrNull() else null
        val ways = try { parse(body) } catch (e: Exception) { Log.w(TAG, "respon Overpass tidak valid: $e"); return null }
        cacheDir.mkdirs()
        val tmp = File(cacheDir, cell.key + ".tmp")
        tmp.writeText(body)
        tmp.renameTo(f)
        return ways
    }

    fun isCached(cell: Cell): Boolean = File(cacheDir, cell.key + ".json").exists()

    private fun download(cell: Cell): String? {
        val bbox = String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f", cell.south, cell.west, cell.north, cell.east)
        val q = "[out:json][timeout:25];way[\"highway\"~\"$HIGHWAY_RE\"]($bbox);out geom;"
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(ENDPOINT).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 30_000
                doOutput = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            conn.outputStream.use { it.write(("data=" + URLEncoder.encode(q, "UTF-8")).toByteArray()) }
            if (conn.responseCode != 200) {
                Log.w(TAG, "Overpass HTTP ${conn.responseCode} untuk ${cell.key}")
                null
            } else conn.inputStream.bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            Log.w(TAG, "unduh ${cell.key} gagal: ${e.javaClass.simpleName}")
            null
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private const val TAG = "OverpassClient"
        const val CELL_DEG = 0.01
        private const val CACHE_TTL_MS = 30L * 24 * 3600 * 1000
        private const val ENDPOINT = "https://overpass-api.de/api/interpreter"
        private const val USER_AGENT = "CustomAdasApp/0.9 (DIY head unit ADAS)"
        const val HIGHWAY_RE =
            "^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|service|" +
                "motorway_link|trunk_link|primary_link|secondary_link|tertiary_link)$"

        /** v1.2: (maju, mundur) dari maxspeed[:forward/:backward] + oneway (motorway & bundaran = oneway tersirat). */
        fun limitsOf(type: String, tags: JSONObject?): Pair<Int, Int> {
            if (tags == null) return 0 to 0
            fun tag(k: String): String? = if (tags.has(k)) tags.optString(k) else null
            val base = SpeedLimit.parseMaxspeed(tag("maxspeed")) ?: 0
            var f = SpeedLimit.parseMaxspeed(tag("maxspeed:forward")) ?: base
            var b = SpeedLimit.parseMaxspeed(tag("maxspeed:backward")) ?: base
            val ow = tag("oneway")?.lowercase()
            val implied = type == "motorway" || tag("junction") == "roundabout"
            when {
                ow == "-1" || ow == "reverse" -> f = -1
                ow == "yes" || ow == "1" || ow == "true" || (implied && ow != "no") -> b = -1
            }
            return f to b
        }

        fun cellOf(lat: Double, lon: Double) = Cell(floor(lat / CELL_DEG).toInt(), floor(lon / CELL_DEG).toInt())

        /** Parse JSON Overpass `out geom` → ruas. Elemen tanpa geometri/tipe diabaikan. */
        fun parse(json: String): List<RoadWay> {
            val els = JSONObject(json).optJSONArray("elements") ?: return emptyList()
            val out = ArrayList<RoadWay>(els.length())
            for (i in 0 until els.length()) {
                val e = els.optJSONObject(i) ?: continue
                if (e.optString("type") != "way") continue
                val tags = e.optJSONObject("tags")
                val type = tags?.optString("highway").orEmpty()
                val geom = e.optJSONArray("geometry") ?: continue
                if (type.isEmpty() || geom.length() < 2) continue
                val c = DoubleArray(geom.length() * 2)
                for (k in 0 until geom.length()) {
                    val g = geom.getJSONObject(k)
                    c[2 * k] = g.getDouble("lat"); c[2 * k + 1] = g.getDouble("lon")
                }
                out.add(limitsOf(type, tags).let { (f, b) -> RoadWay(type, c, f, b) })
            }
            return out
        }
    }
}
