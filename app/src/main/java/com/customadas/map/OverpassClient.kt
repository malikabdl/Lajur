package com.customadas.map

import android.util.Log
import com.customadas.assist.SpeedCam
import com.customadas.assist.SpeedLimit
import com.customadas.assist.TollGate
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
        /** v1.10: cache berisi jalan + kamera kecepatan + gerbang tol. */
        val key get() = "cellv3_${latIdx}_$lonIdx"
        /** Cache lama (v1.9: tanpa gerbang tol; v0.9–v1.8: jalan saja), dipakai selama sel belum diunduh ulang. */
        val oldKeys get() = listOf("cellv2_${latIdx}_$lonIdx", "cell_${latIdx}_$lonIdx")
    }

    /** Isi sel: ruas jalan + kamera kecepatan + gerbang tol (v1.10). */
    class CellData(val ways: List<RoadWay>, val cameras: List<SpeedCam>, val tolls: List<TollGate> = emptyList())

    /** Isi sel; dari cache bila segar, atau unduh bila [allowDownload]. null = tidak tersedia. */
    fun load(cell: Cell, allowDownload: Boolean, nowMs: Long = System.currentTimeMillis()): CellData? {
        val f = File(cacheDir, cell.key + ".json")
        val fresh = f.exists() && nowMs - f.lastModified() < CACHE_TTL_MS
        if (fresh || (f.exists() && !allowDownload)) {
            try { return parseCell(f.readText()) } catch (e: Exception) { Log.w(TAG, "cache rusak ${f.name}: $e"); f.delete() }
        }
        val olds = cell.oldKeys.map { File(cacheDir, "$it.json") }
        fun fallback(): CellData? {
            if (f.exists()) runCatching { parseCell(f.readText()) }.getOrNull()?.let { return it }
            for (o in olds) if (o.exists()) runCatching { parseCell(o.readText()) }.getOrNull()?.let { return it }
            return null
        }
        if (!allowDownload) return fallback()
        val body = download(cell) ?: return fallback()
        val data = try { parseCell(body) } catch (e: Exception) { Log.w(TAG, "respon Overpass tidak valid: $e"); return fallback() }
        cacheDir.mkdirs()
        val tmp = File(cacheDir, cell.key + ".tmp")
        tmp.writeText(body)
        tmp.renameTo(f)
        for (o in olds) if (o.exists()) o.delete()
        return data
    }

    /** Sudah diunduh dalam format v1.10 (cache lama tetap memicu unduh ulang, dibatasi 1 sel/20 s oleh MapRoads). */
    fun isCached(cell: Cell): Boolean = File(cacheDir, cell.key + ".json").exists()

    private fun download(cell: Cell): String? {
        val bbox = String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f", cell.south, cell.west, cell.north, cell.east)
        val q = "[out:json][timeout:25];(way[\"highway\"~\"$HIGHWAY_RE\"]($bbox);" +
            "node[\"highway\"=\"speed_camera\"]($bbox);node[\"barrier\"=\"toll_booth\"]($bbox););out geom;"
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

        fun parseCell(json: String): CellData = CellData(parse(json), parseCameras(json), parseTolls(json))

        /** v1.10: node `barrier=toll_booth` → gerbang tol (tag name bila ada). Way toll_booth diabaikan. */
        fun parseTolls(json: String): List<TollGate> {
            val els = JSONObject(json).optJSONArray("elements") ?: return emptyList()
            val out = ArrayList<TollGate>()
            for (i in 0 until els.length()) {
                val e = els.optJSONObject(i) ?: continue
                if (e.optString("type") != "node" || !e.has("lat") || !e.has("lon")) continue
                val tags = e.optJSONObject("tags") ?: continue
                if (tags.optString("barrier") != "toll_booth") continue
                out.add(TollGate(e.getDouble("lat"), e.getDouble("lon"), tags.optString("name").trim()))
            }
            return out
        }

        /** v1.9: node `highway=speed_camera` → kamera (maxspeed bila ada). */
        fun parseCameras(json: String): List<SpeedCam> {
            val els = JSONObject(json).optJSONArray("elements") ?: return emptyList()
            val out = ArrayList<SpeedCam>()
            for (i in 0 until els.length()) {
                val e = els.optJSONObject(i) ?: continue
                if (e.optString("type") != "node" || !e.has("lat") || !e.has("lon")) continue
                val tags = e.optJSONObject("tags") ?: continue
                if (tags.optString("highway") != "speed_camera") continue
                val max = SpeedLimit.parseMaxspeed(if (tags.has("maxspeed")) tags.optString("maxspeed") else null) ?: 0
                out.add(SpeedCam(e.getDouble("lat"), e.getDouble("lon"), max))
            }
            return out
        }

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
