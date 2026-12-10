package com.customadas.nav

import com.customadas.util.I18n
import com.customadas.util.tr

import android.util.Log
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale

/**
 * Rute mobil dari OSRM publik FOSSGIS (routing.openstreetmap.de) — v1.0.
 * Privasi: permintaan berisi koordinat awal & tujuan (wajib untuk menghitung rute) + User-Agent generik.
 * Server publik = pemakaian ringan: dipanggil hanya saat mulai navigasi & hitung ulang (dibatasi NavigationManager).
 */
object RouteClient {
    private const val TAG = "RouteClient"
    private const val ENDPOINT = "https://routing.openstreetmap.de/routed-car/route/v1/driving/"
    const val USER_AGENT = "CustomAdasApp/1.0 (DIY head unit ADAS)"

    /** Unduh rute; bila [tomtomKey] diisi coba TomTom live traffic dulu lalu fallback otomatis ke OSRM. Panggil dari thread latar. */
    fun fetch(fromLat: Double, fromLon: Double, bearingDeg: Float?, to: Place, tomtomKey: String = ""): Route? {
        if (tomtomKey.isNotBlank()) {
            TomTomRouteClient.fetch(fromLat, fromLon, bearingDeg, to, tomtomKey)?.let { return it }
        }
        val url = buildString {
            append(ENDPOINT)
            append(String.format(Locale.US, "%.6f,%.6f;%.6f,%.6f", fromLon, fromLat, to.lon, to.lat))
            append("?overview=full&geometries=polyline6&steps=true&alternatives=false")
            // arah berangkat sesuai arah mobil (hindari rute "putar balik dulu")
            if (bearingDeg != null) append(String.format(Locale.US, "&bearings=%d,60;", ((bearingDeg.toInt() % 360) + 360) % 360))
        }
        val body = httpGet(url) ?: return null
        return try { parse(body, to.name) } catch (e: Exception) { Log.w(TAG, "respon OSRM tidak valid: $e"); null }
    }

    internal fun httpGet(url: String): String? = httpGetDetailed(url).body

    /** Isi respon, atau [Http.error] yang bisa dibaca pengguna (mis. "HTTP 403", "SSL — cek jam & tanggal head unit"). */
    data class Http(val body: String?, val error: String = "")

    internal fun httpGetDetailed(url: String): Http {
        var conn: HttpURLConnection? = null
        return try {
            conn = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 20_000
                setRequestProperty("User-Agent", USER_AGENT)
            }
            val code = conn.responseCode
            if (code != 200) { Log.w(TAG, "HTTP $code"); Http(null, "HTTP $code") }
            else Http(conn.inputStream.bufferedReader().use { it.readText() })
        } catch (e: Exception) {
            Log.w(TAG, "permintaan gagal: ${e.javaClass.simpleName}")
            Http(null, errorText(e))
        } finally {
            conn?.disconnect()
        }
    }

    /** Pesan galat jaringan untuk pengguna (tanpa URL/isi permintaan). */
    fun errorText(e: Exception): String = when (e) {
        is java.net.UnknownHostException -> tr("no internet / DNS", "tidak ada internet / DNS")
        is java.net.SocketTimeoutException -> tr("timed out — weak signal", "waktu habis — sinyal lemah")
        is javax.net.ssl.SSLException -> tr("SSL failed — check the head unit's date & time", "SSL gagal — cek jam & tanggal head unit")
        is java.security.cert.CertificateException -> tr("certificate rejected — check the head unit's date & time", "sertifikat ditolak — cek jam & tanggal head unit")
        is java.net.ConnectException -> tr("can't connect", "tidak bisa terhubung")
        else -> e.javaClass.simpleName
    }

    /** Parse JSON OSRM (route pertama, semua leg). Langkah lurus ("new name", "turn straight", dst.) & "notification" dibuang. */
    fun parse(json: String, destName: String): Route? {
        val root = JSONObject(json)
        if (root.optString("code") != "Ok") return null
        val r = root.optJSONArray("routes")?.optJSONObject(0) ?: return null
        val pts = decodePolyline6(r.getString("geometry"))
        if (pts.size < 4) return null
        val n = pts.size / 2
        val lat = DoubleArray(n) { pts[2 * it] }
        val lon = DoubleArray(n) { pts[2 * it + 1] }
        val locs = ArrayList<Double>()
        val man = ArrayList<Maneuver>(); val exits = ArrayList<Int>(); val names = ArrayList<String>(); val instr = ArrayList<String>()
        val legs = r.optJSONArray("legs")
        if (legs != null) for (li in 0 until legs.length()) {
            val steps = legs.getJSONObject(li).optJSONArray("steps") ?: continue
            for (si in 0 until steps.length()) {
                val s = steps.getJSONObject(si)
                val m = s.getJSONObject("maneuver")
                val type = m.optString("type")
                val mod = m.optString("modifier")
                if (!isRealManeuver(type, mod)) continue
                val mv = maneuverOf(type, mod)
                if (mv == Maneuver.STRAIGHT) continue          // "lurus terus" di simpang: tidak diumumkan
                val loc = m.getJSONArray("location")
                val name = s.optString("name").ifEmpty { s.optString("ref") }
                val exit = m.optInt("exit", 0)
                locs.add(loc.getDouble(1)); locs.add(loc.getDouble(0))
                man.add(mv); exits.add(exit); names.add(name)
                instr.add(instruction(type, mod, name, exit))
            }
        }
        return Route.build(lat, lon, r.optDouble("duration", 0.0), destName, locs.toDoubleArray(), man,
            exits.toIntArray(), names, instr)
    }

    fun isRealManeuver(type: String, mod: String): Boolean = when (type) {
        "new name", "notification", "exit roundabout", "exit rotary" -> false
        "continue" -> mod != "straight" && mod.isNotEmpty()
        else -> true
    }

    fun maneuverOf(type: String, mod: String): Maneuver = when (type) {
        "depart" -> Maneuver.DEPART
        "arrive" -> Maneuver.ARRIVE
        "roundabout", "rotary", "roundabout turn" -> Maneuver.ROUNDABOUT
        "merge" -> Maneuver.MERGE
        "fork", "off ramp" -> if (mod.contains("left")) Maneuver.KEEP_LEFT else if (mod.contains("right")) Maneuver.KEEP_RIGHT else Maneuver.STRAIGHT
        else -> when (mod) {
            "uturn" -> Maneuver.UTURN
            "sharp right" -> Maneuver.SHARP_RIGHT
            "right" -> Maneuver.RIGHT
            "slight right" -> Maneuver.SLIGHT_RIGHT
            "sharp left" -> Maneuver.SHARP_LEFT
            "left" -> Maneuver.LEFT
            "slight left" -> Maneuver.SLIGHT_LEFT
            "straight" -> Maneuver.STRAIGHT
            else -> Maneuver.UNKNOWN
        }
    }

    /** Kalimat petunjuk dalam bahasa aktif (v1.8). Dibuat saat rute diunduh; ganti bahasa berlaku di rute berikutnya. */
    fun instruction(type: String, mod: String, name: String, exit: Int): String =
        if (I18n.isId) instructionId(type, mod, name, exit) else instructionEn(type, mod, name, exit)

    fun instructionEn(type: String, mod: String, name: String, exit: Int): String {
        val onto = if (name.isNotEmpty()) " onto $name" else ""
        return when (type) {
            "depart" -> if (name.isNotEmpty()) "Head out on $name" else "Head out"
            "arrive" -> "Arrive at destination"
            "roundabout", "rotary", "roundabout turn" ->
                (if (exit > 0) "At the roundabout, take exit $exit" else "Enter the roundabout") + onto
            "fork" -> (if (mod.contains("left")) "Keep left" else if (mod.contains("right")) "Keep right" else "Continue straight") + onto
            "merge" -> "Merge$onto"
            "on ramp" -> "Take the ramp$onto"
            "off ramp" -> "Take the exit" + (if (mod.contains("left")) " on the left" else if (mod.contains("right")) " on the right" else "") + onto
            else -> when (mod) {
                "uturn" -> "Make a U-turn$onto"
                "sharp right" -> "Turn sharp right$onto"
                "right" -> "Turn right$onto"
                "slight right" -> "Bear right$onto"
                "sharp left" -> "Turn sharp left$onto"
                "left" -> "Turn left$onto"
                "slight left" -> "Bear left$onto"
                else -> "Continue straight$onto"
            }
        }
    }

    /** Kalimat petunjuk bahasa Indonesia. */
    fun instructionId(type: String, mod: String, name: String, exit: Int): String {
        val ke = if (name.isNotEmpty()) " ke $name" else ""
        return when (type) {
            "depart" -> if (name.isNotEmpty()) "Berangkat melalui $name" else "Berangkat"
            "arrive" -> "Tiba di tujuan"
            "roundabout", "rotary", "roundabout turn" ->
                (if (exit > 0) "Di bundaran, ambil keluar ke-$exit" else "Masuk bundaran") + ke
            "fork" -> (if (mod.contains("left")) "Tetap di kiri" else if (mod.contains("right")) "Tetap di kanan" else "Lurus terus") + ke
            "merge" -> "Bergabung$ke"
            "on ramp" -> "Masuk jalur$ke"
            "off ramp" -> "Ambil jalur keluar" + (if (mod.contains("left")) " kiri" else if (mod.contains("right")) " kanan" else "") + ke
            else -> when (mod) {
                "uturn" -> "Putar balik$ke"
                "sharp right" -> "Belok tajam ke kanan" + (if (name.isNotEmpty()) " menuju $name" else "")
                "right" -> "Belok kanan$ke"
                "slight right" -> "Agak ke kanan$ke"
                "sharp left" -> "Belok tajam ke kiri" + (if (name.isNotEmpty()) " menuju $name" else "")
                "left" -> "Belok kiri$ke"
                "slight left" -> "Agak ke kiri$ke"
                else -> "Lurus terus$ke"
            }
        }
    }

    /** Dekode polyline presisi 1e-6 (format Google, OSRM `geometries=polyline6`) → [lat0, lon0, lat1, lon1, ...]. */
    fun decodePolyline6(s: String): DoubleArray {
        val out = ArrayList<Double>(s.length / 2)
        var i = 0; var lat = 0L; var lon = 0L
        while (i < s.length) {
            for (axis in 0..1) {
                var result = 0L; var shift = 0
                var b: Int
                do {
                    b = s[i++].code - 63
                    result = result or ((b and 0x1f).toLong() shl shift)
                    shift += 5
                } while (b >= 0x20 && i < s.length)
                val d = if (result and 1L != 0L) (result shr 1).inv() else (result shr 1)
                if (axis == 0) lat += d else lon += d
            }
            out.add(lat / 1e6); out.add(lon / 1e6)
        }
        return out.toDoubleArray()
    }
}
