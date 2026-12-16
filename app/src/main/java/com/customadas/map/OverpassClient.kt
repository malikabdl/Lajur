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
class OverpassClient(private val cacheDir: File, private val offline: OfflineMaps? = null) {

    data class Cell(val latIdx: Int, val lonIdx: Int) {
        val south get() = latIdx * CELL_DEG
        val west get() = lonIdx * CELL_DEG
        val north get() = south + CELL_DEG
        val east get() = west + CELL_DEG
        /** v1.18: cache berisi jalan + kamera + gerbang tol + titik jalan + zona sekolah & hazard + sungai/kanal. */
        val key get() = "cellv6_${latIdx}_$lonIdx"
        /** Cache lama (v1.17 cellv5, v1.11–v1.16 cellv4, v1.10 cellv3, v1.9 cellv2, v0.9 cell), dipakai selama belum diunduh ulang. */
        val oldKeys get() = listOf("cellv5_${latIdx}_$lonIdx", "cellv4_${latIdx}_$lonIdx", "cellv3_${latIdx}_$lonIdx", "cellv2_${latIdx}_$lonIdx", "cell_${latIdx}_$lonIdx")
    }

    /** Isi sel: ruas jalan + kamera kecepatan + gerbang tol + fitur + sungai/kanal (v1.18). */
    class CellData(
        val ways: List<RoadWay>,
        val cameras: List<SpeedCam>,
        val tolls: List<TollGate> = emptyList(),
        val features: List<RoadFeature> = emptyList(),
        val waterways: List<DoubleArray> = emptyList()
    )

    /** Isi sel; dari cache bila segar, atau unduh bila [allowDownload]. null = tidak tersedia. */
    fun load(cell: Cell, allowDownload: Boolean, nowMs: Long = System.currentTimeMillis()): CellData? {
        val f = File(cacheDir, cell.key + ".json")
        // v1.21.1: peta offline lebih dulu (kecuali cache Overpass lebih baru dari tanggal data offline)
        // v1.22.2: file ditutup oleh pemindaian ulang (peta baru dipasang) di tengah baca → cari sekali lagi
        for (attempt in 0..1) {
            val off = offline?.find(cell) ?: break
            if (f.exists() && f.lastModified() > off.snapshotMs) break
            try { off.read(cell)?.let { return parseCell(it) }; break }
            catch (_: OfflineMapFile.ClosedException) { continue }
            catch (e: Exception) { Log.w(TAG, "sel offline rusak: $e"); break }
        }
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
        val r = download(cell)
        val body = r.body ?: return fallback()
        val data = try { parseCell(body) } catch (e: Exception) { Log.w(TAG, "respon Overpass tidak valid: $e"); return fallback() }
        save(cell, body)
        return data
    }

    private fun save(cell: Cell, body: String) {
        cacheDir.mkdirs()
        val f = File(cacheDir, cell.key + ".json")
        val tmp = File(cacheDir, cell.key + ".tmp")
        tmp.writeText(body)
        tmp.renameTo(f)
        for (k in cell.oldKeys) File(cacheDir, "$k.json").let { if (it.exists()) it.delete() }
    }

    /** Sudah diunduh dalam format terbaru (cache lama tetap memicu unduh ulang). */
    fun isCached(cell: Cell): Boolean = File(cacheDir, cell.key + ".json").exists()

    /** v1.21.1: ada cache format apa pun (jalan bisa digambar walau format lama / basi). */
    fun hasAny(cell: Cell): Boolean = offline?.find(cell) != null || isCached(cell) || cell.oldKeys.any { File(cacheDir, "$it.json").exists() }

    /** v1.21.1: cache format terbaru & belum basi. */
    fun isFresh(cell: Cell, nowMs: Long = System.currentTimeMillis()): Boolean {
        if (offline?.find(cell) != null) return true   // wilayah offline: tidak pernah diunduh
        val f = File(cacheDir, cell.key + ".json")
        return f.exists() && nowMs - f.lastModified() < CACHE_TTL_MS
    }

    /** Hasil unduh: [body] null = gagal; [code] HTTP (0 = tidak sampai server); [error] jenis galat (tanpa URL/isi). */
    class FetchResult(
        val body: String?, val code: Int, val error: String?, val ms: Long,
        /** Server yang terakhir dicoba (label pendek) & berapa server gagal sebelumnya. */
        val server: String = "", val fallbacks: Int = 0
    )

    /** v1.21.1: unduh satu sel & simpan ke cache (tanpa membangun data). Respon yang tidak bisa diurai tidak disimpan. */
    fun fetch(cell: Cell): FetchResult {
        val r = download(cell)
        val body = r.body ?: return r
        return try {
            parseCell(body)
            save(cell, body)
            r
        } catch (e: Exception) {
            Log.w(TAG, "respon Overpass tidak valid: $e")
            FetchResult(null, r.code, "${r.server} respon tidak valid", r.ms, r.server, r.fallbacks)
        }
    }

    private fun download(cell: Cell): FetchResult {
        val bbox = String.format(Locale.US, "%.4f,%.4f,%.4f,%.4f", cell.south, cell.west, cell.north, cell.east)
        val q = "[out:json][timeout:25];(way[\"highway\"~\"$HIGHWAY_RE\"]($bbox);" +
            "node[\"highway\"=\"speed_camera\"]($bbox);node[\"barrier\"=\"toll_booth\"]($bbox);" +
            // v1.11: lampu, penyeberangan, exit tol, perlintasan kereta, polisi tidur, rest area
            "node[\"highway\"~\"^(traffic_signals|crossing|motorway_junction)$\"]($bbox);" +
            "node[\"railway\"=\"level_crossing\"]($bbox);" +
            "node[\"traffic_calming\"~\"^(bump|hump|table|cushion)$\"]($bbox);" +
            "node[\"hazard\"]($bbox);" +
            "way[\"waterway\"~\"^(river|canal)$\"]($bbox);" +
            ");out geom;" +
            // rest area & sekolah: hanya titik pusat (poligon besar tidak masuk cache)
            "nwr[\"highway\"~\"^(rest_area|services)$\"]($bbox);out center;" +
            "nwr[\"amenity\"=\"school\"]($bbox);out center;"
        // v1.21.1: server utama dulu (atau yang terakhir berhasil); gagal → server cadangan berikutnya.
        // 400 = kueri salah → tidak diulang ke server lain.
        val t0 = System.currentTimeMillis()
        val start = preferred
        var last: FetchResult? = null
        for (k in ENDPOINTS.indices) {
            val idx = (start + k) % ENDPOINTS.size
            val r = post(ENDPOINTS[idx], q, cell)
            val bad = r.body?.let { badResponse(it) }
            if (r.body != null && bad == null) {
                preferred = idx
                return FetchResult(r.body, r.code, null, System.currentTimeMillis() - t0, SERVER_LABELS[idx], k)
            }
            last = FetchResult(null, r.code, "${SERVER_LABELS[idx]} ${bad ?: r.error}", System.currentTimeMillis() - t0, SERVER_LABELS[idx], k)
            if (r.code == 400) break
        }
        // semua gagal → coba server utama dulu lagi lain kali
        preferred = 0
        return last!!
    }

    @Volatile private var preferred = 0

    private fun post(endpoint: String, q: String, cell: Cell): FetchResult {
        var conn: HttpURLConnection? = null
        val t0 = System.currentTimeMillis()
        return try {
            conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 10_000
                readTimeout = 30_000
                doOutput = true
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            }
            conn.outputStream.use { it.write(("data=" + URLEncoder.encode(q, "UTF-8")).toByteArray()) }
            val code = conn.responseCode
            if (code != 200) {
                Log.w(TAG, "Overpass HTTP $code untuk ${cell.key} ($endpoint)")
                FetchResult(null, code, "HTTP $code", System.currentTimeMillis() - t0)
            } else FetchResult(conn.inputStream.bufferedReader().use { it.readText() }, code, null, System.currentTimeMillis() - t0)
        } catch (e: Exception) {
            Log.w(TAG, "unduh ${cell.key} gagal: ${e.javaClass.simpleName} ($endpoint)")
            FetchResult(null, 0, e.javaClass.simpleName, System.currentTimeMillis() - t0)
        } finally {
            conn?.disconnect()
        }
    }

    companion object {
        private const val TAG = "OverpassClient"
        const val CELL_DEG = 0.01
        private const val CACHE_TTL_MS = 30L * 24 * 3600 * 1000
        /**
         * v1.21.1: server utama + cadangan (disetujui pemilik 2026-12-14). Isi permintaan sama (bbox sel 0,01°,
         * User-Agent generik); cadangan hanya dipakai bila server sebelumnya gagal.
         */
        val ENDPOINTS = arrayOf(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.openstreetmap.fr/api/interpreter",
            "https://overpass.private.coffee/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter"
        )
        val SERVER_LABELS = arrayOf("de", "fr", "coffee", "kumi")

        /**
         * v1.21.1: respon HTTP 200 yang sebenarnya galat → alasan, null = baik. Server bisa mengirim halaman HTML
         * "runtime error" dengan kode 200 (cadangan, 14 Des), dan Overpass yang kehabisan waktu mengirim JSON SEBAGIAN
         * dengan "remark": "runtime error…" — dulu ikut disimpan 30 hari sebagai sel lengkap.
         */
        fun badResponse(body: String): String? {
            val head = body.trimStart()
            if (!head.startsWith("{")) return "respon bukan JSON"
            val i = body.indexOf("\"remark\"")
            if (i >= 0) {
                val tail = body.substring(i, minOf(body.length, i + 200))
                if (tail.contains("runtime error") || tail.contains("timed out") || tail.contains("out of memory")) return "respon terpotong (remark)"
            }
            if (!body.contains("\"elements\"")) return "respon tanpa elements"
            return null
        }
        // v1.21.1: UA lama "CustomAdasApp/0.9 …" ditolak (403) server cadangan; tetap generik, tanpa identitas pengguna
        private const val USER_AGENT = "Lajur/1.21 (open-source ADAS app)"
        const val HIGHWAY_RE =
            "^(motorway|trunk|primary|secondary|tertiary|unclassified|residential|living_street|service|busway|" +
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

        fun parseCell(json: String): CellData = CellData(parse(json), parseCameras(json), parseTolls(json), parseFeatures(json), parseWaterways(json))

        /** Penyeberangan tanpa marka tidak digambar sebagai zebra. */
        private val UNMARKED = setOf("unmarked", "no", "informal")

        /**
         * v1.11: titik jalan ([FeatureKind]). Node biasa; rest area/services juga way/relation → pusat `bounds`
         * (atau rata-rata `geometry`). Ruas jalan biasa (way highway=…) tidak ikut.
         */
        fun parseFeatures(json: String): List<RoadFeature> {
            val els = JSONObject(json).optJSONArray("elements") ?: return emptyList()
            val out = ArrayList<RoadFeature>()
            for (i in 0 until els.length()) {
                val e = els.optJSONObject(i) ?: continue
                val tags = e.optJSONObject("tags") ?: continue
                val hw = tags.optString("highway")
                if (hw == "rest_area" || hw == "services") {
                    val c = centerOf(e) ?: continue
                    out.add(RoadFeature(FeatureKind.REST, c.first, c.second, tags.optString("name").trim()))
                    continue
                }
                if (tags.optString("amenity") == "school") {
                    val c = centerOf(e) ?: continue
                    out.add(RoadFeature(FeatureKind.SCHOOL, c.first, c.second, tags.optString("name").trim()))
                    continue
                }
                if (e.optString("type") != "node" || !e.has("lat") || !e.has("lon")) continue
                val lat = e.getDouble("lat"); val lon = e.getDouble("lon")
                val hz = tags.optString("hazard").trim().lowercase()
                val kind = when {
                    hw == "traffic_signals" -> FeatureKind.SIGNAL
                    hw == "crossing" -> if (tags.optString("crossing") in UNMARKED) -1 else FeatureKind.CROSSING
                    hw == "motorway_junction" -> FeatureKind.EXIT
                    tags.optString("railway") == "level_crossing" -> FeatureKind.RAIL
                    tags.optString("traffic_calming").isNotEmpty() -> FeatureKind.BUMP
                    hz.isNotEmpty() -> FeatureKind.HAZARD
                    else -> -1
                }
                if (kind < 0) continue
                val text = when (kind) {
                    FeatureKind.EXIT -> exitText(tags)
                    FeatureKind.HAZARD -> hz
                    else -> ""
                }
                out.add(RoadFeature(kind, lat, lon, text))
            }
            return out
        }

        /** "14 · Cikampek": ref (nomor exit) + name / exit_to / destination. */
        fun exitText(tags: JSONObject): String {
            val ref = tags.optString("ref").trim()
            val name = listOf("name", "exit_to", "destination").map { tags.optString(it).trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
            return listOf(ref, name).filter { it.isNotEmpty() }.joinToString(" · ")
        }

        private fun centerOf(e: JSONObject): Pair<Double, Double>? {
            if (e.has("lat") && e.has("lon")) return e.getDouble("lat") to e.getDouble("lon")
            e.optJSONObject("center")?.let { c -> if (c.has("lat")) return c.getDouble("lat") to c.getDouble("lon") }
            e.optJSONObject("bounds")?.let { b ->
                return (b.getDouble("minlat") + b.getDouble("maxlat")) / 2 to (b.getDouble("minlon") + b.getDouble("maxlon")) / 2
            }
            val g = e.optJSONArray("geometry") ?: return null
            var la = 0.0; var lo = 0.0; var n = 0
            for (k in 0 until g.length()) {
                val p = g.optJSONObject(k) ?: continue
                if (!p.has("lat")) continue
                la += p.getDouble("lat"); lo += p.getDouble("lon"); n++
            }
            return if (n == 0) null else la / n to lo / n
        }

        /** Angka pertama dari tag `lanes` ("3", "2;3" → 2); 0 = tidak ada/tidak valid. Mendukung 1..12 lajur. */
        fun lanesOf(raw: String?): Int = raw?.trim()?.takeWhile { it.isDigit() }?.toIntOrNull()?.takeIf { it in 1..12 } ?: 0

        /** Lebar fisik jalan OSM dalam meter ("12.8", "7.5 m", "10" → float); 0 = tidak ada / di luar rentang wajar mobil (2,5..42 m). */
        fun widthOf(raw: String?): Float {
            if (raw.isNullOrBlank()) return 0f
            val s = raw.trim().lowercase().removeSuffix("m").trim()
            val v = s.toFloatOrNull() ?: return 0f
            return if (v in 2.5f..42f) v else 0f
        }

        /** v1.14: tingkat elevasi relatif OSM `layer` (−5..+5); otomatis +1 untuk jembatan / −1 untuk terowongan tanpa tag layer. */
        fun layerOf(raw: String?, bridge: Boolean, tunnel: Boolean): Int {
            val parsed = raw?.trim()?.toIntOrNull()
            if (parsed != null) return parsed.coerceIn(-5, 5)
            return when {
                bridge -> 1
                tunnel -> -1
                else -> 0
            }
        }

        /** v1.15: bitmask sisi trotoar / jalur sepeda OSM (1 = kiri, 2 = kanan, 3 = keduanya). */
        fun sideMaskOf(tags: JSONObject?, key: String): Int {
            if (tags == null) return 0
            fun on(v: String?): Boolean {
                val s = v?.trim()?.lowercase() ?: return false
                return s.isNotEmpty() && s != "no" && s != "none" && s != "separate"
            }
            var m = 0
            when (tags.optString(key).trim().lowercase()) {
                "both", "yes", "lane", "track", "shared_lane" -> m = 3
                "left" -> m = m or 1
                "right" -> m = m or 2
            }
            if (on(tags.optString("$key:left"))) m = m or 1
            if (on(tags.optString("$key:right"))) m = m or 2
            if (on(tags.optString("$key:both"))) m = 3
            return m
        }

        /** v1.15: bitmask lajur khusus bus/TransJakarta (bit k = 1 bila lajur ke-k dari kiri khusus bus/PSV). */
        fun busLaneMaskOf(tags: JSONObject?, totalLanes: Int): Int {
            if (tags == null || totalLanes <= 0) return 0
            val raw = listOf("bus:lanes", "bus:lanes:forward", "psv:lanes", "psv:lanes:forward")
                .map { tags.optString(it).trim() }.firstOrNull { it.isNotEmpty() }
            if (raw != null) {
                val parts = raw.split('|')
                var mask = 0
                for (i in parts.indices) {
                    if (i >= totalLanes) break
                    val v = parts[i].trim().lowercase()
                    if (v == "designated" || v == "yes" || v == "only") mask = mask or (1 shl i)
                }
                if (mask != 0) return mask
            }
            val bw = tags.optString("busway").trim().lowercase()
            val bwL = tags.optString("busway:left").trim().lowercase()
            val bwR = tags.optString("busway:right").trim().lowercase()
            val busCount = lanesOf(tags.optString("lanes:bus"))
            var mask = 0
            if (bw == "lane" || bw == "yes" || bwR == "lane" || bwR == "yes" || busCount > 0) {
                mask = mask or (1 shl (totalLanes - 1).coerceAtLeast(0))
            }
            if (bwL == "lane" || bwL == "yes") mask = mask or 1
            return mask
        }

        /** v1.15: parsing `turn:lanes` / `turn:lanes:forward` → bitmask arah per lajur (`RoadGeometry.TURN_*`), null bila kosong. */
        fun turnLanesOf(tags: JSONObject?): ByteArray? {
            if (tags == null) return null
            val raw = listOf("turn:lanes:forward", "turn:lanes")
                .map { tags.optString(it).trim() }.firstOrNull { it.isNotEmpty() } ?: return null
            val parts = raw.split('|')
            if (parts.isEmpty() || parts.size > RoadGeometry.MAX_LANES) return null
            val out = ByteArray(parts.size)
            var any = false
            for (i in parts.indices) {
                var m = 0
                for (tok in parts[i].lowercase().split(';')) {
                    when (tok.trim()) {
                        "left", "slight_left", "sharp_left" -> m = m or RoadGeometry.TURN_LEFT
                        "through" -> m = m or RoadGeometry.TURN_THROUGH
                        "right", "slight_right", "sharp_right" -> m = m or RoadGeometry.TURN_RIGHT
                        "reverse" -> m = m or RoadGeometry.TURN_REVERSE
                    }
                }
                out[i] = m.toByte()
                if (m != 0) any = true
            }
            return if (any) out else null
        }

        /** v1.16: penerangan jalan (PJU) OSM `lit`: 1 = ya, −1 = tidak, 0 = tidak diketahui. */
        fun litOf(raw: String?): Byte = when (raw?.trim()?.lowercase()) {
            "yes", "24/7", "automatic", "sunset-sunrise" -> 1
            "no", "disused" -> -1
            else -> 0
        }

        /** v1.16: kondisi permukaan rusak parah (`smoothness`). */
        fun roughOf(raw: String?): Boolean = when (raw?.trim()?.lowercase()) {
            "bad", "very_bad", "horrible", "very_horrible", "impassable" -> true
            else -> false
        }

        /** v1.17: batas tinggi kolong OSM `maxheight` ("4.2", "3.5 m" → float meter 1,5..8,0; 0 = tidak ada/tidak valid). */
        fun maxHeightOf(raw: String?): Float {
            if (raw.isNullOrBlank()) return 0f
            val s = raw.trim().lowercase().removeSuffix("m").trim()
            val v = s.toFloatOrNull() ?: return 0f
            return if (v in 1.5f..8.0f) v else 0f
        }

        /** v1.16: tanjakan/turunan curam (`incline`): −1 = turunan curam (≤ −8% / "down"), +1 = tanjakan curam (≥ 8% / "up"), 0 = normal. */
        fun steepInclineOf(raw: String?): Byte {
            val s = raw?.trim()?.lowercase() ?: return 0
            if (s.isEmpty()) return 0
            if (s == "down") return -1
            if (s == "up") return 1
            val num = s.removeSuffix("%").removeSuffix("°").trim().toFloatOrNull() ?: return 0
            return when {
                num <= -8f -> -1
                num >= 8f -> 1
                else -> 0
            }
        }

        /** v1.14: jenis permukaan jalan OSM → konstanta `RoadGeometry.SURFACE_*`. */
        fun surfaceOf(raw: String?): Int = when (raw?.trim()?.lowercase()) {
            "concrete", "concrete:plates", "concrete:lanes" -> RoadGeometry.SURFACE_CONCRETE
            "paving_stones", "cobblestone", "sett", "unhewn_cobblestone", "brick" -> RoadGeometry.SURFACE_PAVING
            "unpaved", "gravel", "fine_gravel", "compacted", "dirt", "earth", "mud", "sand", "ground", "grass", "pebblestone" ->
                RoadGeometry.SURFACE_UNPAVED
            else -> RoadGeometry.SURFACE_ASPHALT
        }

        /** v1.18: sub-tipe jembatan OSM → BRIDGE_NONE / CONCRETE / VIADUCT / ARCH. */
        fun bridgeStyleOf(raw: String?, layer: Int, highwayType: String): Byte {
            val s = raw?.trim()?.lowercase()
            if (s == null || s.isEmpty() || s == "no" || s == "false") {
                return if (layer > 0) RoadGeometry.BRIDGE_VIADUCT else RoadGeometry.BRIDGE_NONE
            }
            return when {
                s == "viaduct" || (layer > 0 && FeaturePoints.isMajor(highwayType)) -> RoadGeometry.BRIDGE_VIADUCT
                s == "truss" || s == "arch" || s == "suspension" || s == "cable_stayed" || s == "cantilever" -> RoadGeometry.BRIDGE_ARCH
                else -> RoadGeometry.BRIDGE_CONCRETE
            }
        }

        /** v1.18: parse garis sungai/kanal OSM (`waterway=river|canal`) untuk jembatan sungai 3D. */
        fun parseWaterways(json: String): List<DoubleArray> {
            val els = JSONObject(json).optJSONArray("elements") ?: return emptyList()
            val out = ArrayList<DoubleArray>()
            for (i in 0 until els.length()) {
                val e = els.optJSONObject(i) ?: continue
                if (e.optString("type") != "way") continue
                val tags = e.optJSONObject("tags") ?: continue
                val ww = tags.optString("waterway")
                if (ww != "river" && ww != "canal") continue
                val geom = e.optJSONArray("geometry") ?: continue
                if (geom.length() < 2) continue
                val c = DoubleArray(geom.length() * 2)
                for (k in 0 until geom.length()) {
                    val g = geom.getJSONObject(k)
                    c[2 * k] = g.getDouble("lat"); c[2 * k + 1] = g.getDouble("lon")
                }
                out.add(c)
            }
            return out
        }

        private fun yes(v: String?): Boolean = v != null && v != "no" && v != "false" && v.isNotEmpty()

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
                if (type.isEmpty() || geom.length() < 2 || type == "rest_area" || type == "services") continue
                val c = DoubleArray(geom.length() * 2)
                for (k in 0 until geom.length()) {
                    val g = geom.getJSONObject(k)
                    c[2 * k] = g.getDouble("lat"); c[2 * k + 1] = g.getDouble("lon")
                }
                var lanes = lanesOf(tags?.optString("lanes"))
                var lanesFwd = lanesOf(tags?.optString("lanes:forward"))
                var lanesBwd = lanesOf(tags?.optString("lanes:backward"))
                if (lanes == 0 && (lanesFwd > 0 || lanesBwd > 0)) {
                    lanes = (lanesFwd + lanesBwd).coerceIn(1, 12)
                } else if (lanes > 0) {
                    if (lanesFwd > 0 && lanesBwd == 0 && lanes > lanesFwd) lanesBwd = lanes - lanesFwd
                    else if (lanesBwd > 0 && lanesFwd == 0 && lanes > lanesBwd) lanesFwd = lanes - lanesBwd
                }
                val laneMarkings = tags?.optString("lane_markings")?.lowercase() != "no"
                val widthM = widthOf(tags?.optString("width"))
                val bridgeRaw = tags?.optString("bridge")?.takeIf { it.isNotEmpty() }
                val bridge = yes(bridgeRaw)
                val tunnel = yes(tags?.optString("tunnel")?.takeIf { it.isNotEmpty() && it != "building_passage" })
                val layer = layerOf(tags?.optString("layer")?.takeIf { it.isNotEmpty() }, bridge, tunnel)
                val bridgeStyle = bridgeStyleOf(bridgeRaw, layer, type)
                val surface = surfaceOf(tags?.optString("surface"))
                val effLanes = RoadGeometry.effectiveLanes(type, lanes)
                val busMask = if (type == "busway") 1 else busLaneMaskOf(tags, effLanes)
                val swMask = sideMaskOf(tags, "sidewalk")
                val cwMask = sideMaskOf(tags, "cycleway")
                val turns = turnLanesOf(tags)
                val lit = litOf(tags?.optString("lit"))
                val roundabout = tags?.optString("junction")?.equals("roundabout", ignoreCase = true) == true
                val roughRoad = roughOf(tags?.optString("smoothness"))
                val steepIncline = steepInclineOf(tags?.optString("incline"))
                val tollRoad = yes(tags?.optString("toll")?.takeIf { it.isNotEmpty() })
                val maxHeightM = maxHeightOf(tags?.optString("maxheight"))
                out.add(limitsOf(type, tags).let { (f, b) ->
                    RoadWay(type, c, f, b, lanes, bridge, tunnel, lanesFwd, lanesBwd, laneMarkings, widthM, layer, surface,
                        busMask, swMask, cwMask, turns, lit, roundabout, roughRoad, steepIncline, tollRoad, maxHeightM, bridgeStyle,
                        cutMask = e.optInt("lj_cut", 0) and 3,
                        alongOffM = e.optDouble("lj_off", 0.0).takeIf { it.isFinite() && it > 0.0 } ?: 0.0,
                        totalLenM = e.optDouble("lj_len", 0.0).takeIf { it.isFinite() && it > 0.0 }?.toFloat() ?: 0f)
                })
            }
            return out
        }
    }
}
