package com.customadas.nav

import android.util.Log
import com.customadas.util.I18n
import org.json.JSONObject
import java.net.URLEncoder
import java.util.Locale

/**
 * v1.19: Klien rute lalu lintas real-time (BYOK) via TomTom Routing API v1.
 * Opsional — hanya dipakai bila pengguna mengisi API key sendiri di Pengaturan (gratis 2.500 req/hari tanpa CC).
 * API key TIDAK pernah ditulis ke log. Gagal / 403 / 429 → mengembalikan null agar [RouteClient] jatuh ke OSRM.
 */
object TomTomRouteClient {
    private const val TAG = "TomTomRouteClient"
    private const val BASE = "https://api.tomtom.com/routing/1/calculateRoute/"

    fun fetch(fromLat: Double, fromLon: Double, bearingDeg: Float?, to: Place, apiKey: String): Route? {
        val key = apiKey.trim()
        if (key.isEmpty()) return null
        val lang = if (I18n.isId) "id-ID" else "en-US"
        val url = buildString {
            append(BASE)
            append(String.format(Locale.US, "%.6f,%.6f:%.6f,%.6f", fromLat, fromLon, to.lat, to.lon))
            append("/json?traffic=true&sectionType=traffic&instructionsType=text&routeRepresentation=polyline")
            append("&language=").append(lang)
            if (bearingDeg != null) append("&vehicleHeading=").append(((bearingDeg.toInt() % 360) + 360) % 360)
            append("&key=").append(URLEncoder.encode(key, "UTF-8"))
        }
        val res = RouteClient.httpGetDetailed(url)
        val body = res.body ?: run {
            Log.w(TAG, "TomTom gagal (${res.error}), fallback ke OSRM")
            return null
        }
        return try {
            parse(body, to.name)
        } catch (e: Exception) {
            Log.w(TAG, "respon TomTom tidak valid: ${e.javaClass.simpleName}")
            null
        }
    }

    /** Parse JSON TomTom Routing API v1 → [Route] dengan [Route.traffic] per segmen & [Route.trafficDelayS]. Murni (diuji JVM). */
    fun parse(json: String, destName: String): Route? {
        val root = JSONObject(json)
        val r = root.optJSONArray("routes")?.optJSONObject(0) ?: return null
        val legs = r.optJSONArray("legs") ?: return null
        val latList = ArrayList<Double>()
        val lonList = ArrayList<Double>()
        for (li in 0 until legs.length()) {
            val pts = legs.getJSONObject(li).optJSONArray("points") ?: continue
            for (pi in 0 until pts.length()) {
                val p = pts.getJSONObject(pi)
                latList.add(p.getDouble("latitude"))
                lonList.add(p.getDouble("longitude"))
            }
        }
        val n = latList.size
        if (n < 2) return null
        val lat = DoubleArray(n) { latList[it] }
        val lon = DoubleArray(n) { lonList[it] }

        val summary = r.optJSONObject("summary")
        val durationS = summary?.optDouble("travelTimeInSeconds", 0.0) ?: 0.0
        val delayS = summary?.optInt("trafficDelayInSeconds", 0) ?: 0

        // Segmen kepadatan lalu lintas (sections[sectionType == "TRAFFIC"])
        val traffic = ByteArray(n - 1)
        val sections = r.optJSONArray("sections")
        if (sections != null) {
            for (si in 0 until sections.length()) {
                val sec = sections.optJSONObject(si) ?: continue
                if (!sec.optString("sectionType").equals("TRAFFIC", ignoreCase = true)) continue
                val startIdx = sec.optInt("startPointIndex", 0).coerceIn(0, n - 2)
                val endIdx = sec.optInt("endPointIndex", startIdx).coerceIn(startIdx, n - 1)
                val level = trafficLevelOf(sec.optInt("magnitudeOfDelay", 0))
                if (level == Route.TRAFFIC_FREE) continue
                val toSeg = (endIdx - 1).coerceIn(startIdx, n - 2)
                for (k in startIdx..toSeg) {
                    if (level > traffic[k]) traffic[k] = level
                }
            }
        }

        // Langkah belokan (guidance.instructions)
        val locs = ArrayList<Double>()
        val man = ArrayList<Maneuver>()
        val exits = ArrayList<Int>()
        val names = ArrayList<String>()
        val instr = ArrayList<String>()
        val guidance = r.optJSONObject("guidance")?.optJSONArray("instructions")
        if (guidance != null) {
            for (i in 0 until guidance.length()) {
                val g = guidance.optJSONObject(i) ?: continue
                val mv = maneuverOf(g.optString("maneuver"))
                if (mv == Maneuver.STRAIGHT || mv == Maneuver.UNKNOWN) continue
                val pt = g.optJSONObject("point") ?: continue
                val road = g.optString("street").ifEmpty { g.optJSONArray("roadNumbers")?.optString(0).orEmpty() }
                val text = g.optString("message").trim()
                locs.add(pt.getDouble("latitude")); locs.add(pt.getDouble("longitude"))
                man.add(mv)
                exits.add(g.optInt("roundaboutExitNumber", 0))
                names.add(road)
                instr.add(text)
            }
        }
        return Route.build(lat, lon, durationS, destName, locs.toDoubleArray(), man, exits.toIntArray(), names, instr,
            traffic = traffic, trafficDelayS = delayS, provider = "TomTom")
    }

    /** Konversi TomTom `magnitudeOfDelay` (0..4) → `Route.TRAFFIC_*` (0..3). */
    fun trafficLevelOf(magnitudeOfDelay: Int): Byte = when {
        magnitudeOfDelay >= 3 -> Route.TRAFFIC_JAM
        magnitudeOfDelay == 2 -> Route.TRAFFIC_HEAVY
        magnitudeOfDelay == 1 -> Route.TRAFFIC_MODERATE
        else -> Route.TRAFFIC_FREE
    }

    /** Pemetaan kode manuver TomTom ke enum [Maneuver] Lajur. */
    fun maneuverOf(code: String): Maneuver = when (code.uppercase(Locale.ROOT)) {
        "TURN_LEFT", "BEAR_LEFT" -> Maneuver.LEFT
        "SHARP_LEFT" -> Maneuver.SHARP_LEFT
        "KEEP_LEFT", "TAKE_EXIT_LEFT", "MOTORWAY_EXIT_LEFT" -> Maneuver.SLIGHT_LEFT
        "TURN_RIGHT", "BEAR_RIGHT" -> Maneuver.RIGHT
        "SHARP_RIGHT" -> Maneuver.SHARP_RIGHT
        "KEEP_RIGHT", "TAKE_EXIT_RIGHT", "MOTORWAY_EXIT_RIGHT", "TAKE_EXIT" -> Maneuver.SLIGHT_RIGHT
        "MAKE_UTURN" -> Maneuver.UTURN
        "ROUNDABOUT_CROSS", "ROUNDABOUT_RIGHT", "ROUNDABOUT_LEFT", "ROUNDABOUT_BACK", "ENTER_ROUNDABOUT" -> Maneuver.ROUNDABOUT
        "ARRIVE", "ARRIVE_LEFT", "ARRIVE_RIGHT" -> Maneuver.ARRIVE
        "DEPART", "FOLLOW", "STRAIGHT", "ENTER_MOTORWAY", "ENTER_HIGHWAY" -> Maneuver.STRAIGHT
        else -> Maneuver.UNKNOWN
    }
}
