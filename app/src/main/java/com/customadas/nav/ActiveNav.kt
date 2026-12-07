package com.customadas.nav

import org.json.JSONObject

/**
 * Tujuan navigasi aktif yang disimpan ke disk (v1.2.2, murni & diuji) — supaya navigasi berlanjut bila proses app
 * mati (crash, install ulang, dibunuh sistem, head unit mati-nyala). Hanya tujuan yang disimpan; rute dihitung ulang
 * dari posisi saat itu. Tujuan lebih tua dari [MAX_AGE_MS] diabaikan (perjalanan lain hari tidak melanjutkan rute lama).
 */
object ActiveNav {
    const val MAX_AGE_MS = 6L * 60 * 60 * 1000

    fun toJson(p: Place, savedAtMs: Long): String =
        JSONObject().put("name", p.name).put("address", p.address).put("lat", p.lat).put("lon", p.lon)
            .put("savedAt", savedAtMs).toString()

    /** @return tujuan bila valid & segar, selain itu null. */
    fun parse(json: String?, nowMs: Long): Place? = try {
        if (json.isNullOrBlank()) null else {
            val o = JSONObject(json)
            val age = nowMs - o.getLong("savedAt")
            val lat = o.getDouble("lat"); val lon = o.getDouble("lon")
            if (age < 0 || age > MAX_AGE_MS || lat !in -90.0..90.0 || lon !in -180.0..180.0 || lat.isNaN() || lon.isNaN()) null
            else Place(o.optString("name"), o.optString("address"), lat, lon)
        }
    } catch (_: Exception) {
        null
    }
}
