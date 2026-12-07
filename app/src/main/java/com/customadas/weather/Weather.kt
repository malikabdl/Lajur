package com.customadas.weather

import com.customadas.util.tr

import kotlin.math.round

/**
 * v1.7: cuaca sekarang dari Open-Meteo → efek visual di layar 3D. Murni (diuji JVM).
 *
 * Kode cuaca WMO: 0 cerah · 1 cerah berawan · 2 berawan sebagian · 3 mendung · 45/48 kabut · 51/53/55 gerimis ·
 * 56/57 gerimis beku · 61/63/65 hujan ringan/sedang/lebat · 66/67 hujan beku · 71/73/75/77 salju ·
 * 80/81/82 hujan lokal · 85/86 salju lokal · 95/96/99 badai petir. Ditambah jarak pandang (asap / kabut tipis,
 * sering di kota Indonesia) dan presipitasi (hujan yang belum tercermin di kode).
 */
data class WeatherNow(
    val code: Int,
    val precipitationMm: Float,
    val fetchedMs: Long,
    /** Jarak pandang (meter); NaN bila tidak ada. */
    val visibilityM: Float = Float.NaN
)

enum class Sky { CLEAR, CLOUDY, FOG, DRIZZLE, RAIN, STORM, SNOW }

/** Intensitas efek 0..1 per jenis (dibulatkan → dibandingkan murah, tanpa perubahan kecil tiap unduhan). */
data class WeatherFx(
    val sky: Sky = Sky.CLEAR,
    val rain: Float = 0f,
    val snow: Float = 0f,
    val fog: Float = 0f,
    val cloud: Float = 0f,
    val storm: Float = 0f
) {
    /** Teks singkat untuk HUD ("" bila cerah / berawan tipis). */
    val label: String get() = when (sky) {
        Sky.CLEAR -> ""
        Sky.CLOUDY -> if (cloud >= 0.7f) tr("Overcast", "Mendung") else ""
        Sky.FOG -> if (fog >= 0.6f) tr("Fog", "Kabut") else tr("Misty", "Berkabut")
        Sky.DRIZZLE -> tr("Drizzle", "Gerimis")
        Sky.RAIN -> when { rain < 0.5f -> tr("Light rain", "Hujan ringan"); rain < 0.9f -> tr("Rain", "Hujan"); else -> tr("Heavy rain", "Hujan lebat") }
        Sky.STORM -> tr("Thunderstorm", "Badai petir")
        Sky.SNOW -> tr("Snow", "Salju")
    }

    companion object { val NONE = WeatherFx() }
}

object Weather {
    /** Data lebih tua dari ini dianggap tidak diketahui (tanpa efek). */
    const val STALE_MS = 45 * 60_000L

    /** Mode efek cuaca (AppPrefs.weatherMode). */
    const val MODE_AUTO = 0
    const val MODE_CLEAR = 1
    const val MODE_CLOUDY = 2
    const val MODE_FOG = 3
    const val MODE_RAIN = 4
    const val MODE_STORM = 5

    /** Efek dari data cuaca; data kosong / basi → cerah. */
    fun effects(w: WeatherNow?, nowMs: Long): WeatherFx {
        if (w == null || nowMs - w.fetchedMs > STALE_MS || nowMs < w.fetchedMs - 60_000L) return WeatherFx.NONE
        var fx = when (w.code) {
            0 -> WeatherFx(Sky.CLEAR)
            1 -> WeatherFx(Sky.CLEAR, cloud = 0.15f)
            2 -> WeatherFx(Sky.CLOUDY, cloud = 0.4f)
            3 -> WeatherFx(Sky.CLOUDY, cloud = 0.75f)
            45 -> WeatherFx(Sky.FOG, fog = 0.8f, cloud = 0.5f)
            48 -> WeatherFx(Sky.FOG, fog = 0.9f, cloud = 0.5f)
            51, 56 -> drizzle(0.25f)
            53, 57 -> drizzle(0.3f)
            55 -> drizzle(0.4f)
            61, 66, 80 -> rain(0.45f)
            63, 81 -> rain(0.7f)
            65, 67, 82 -> rain(1f)
            71, 85 -> snow(0.4f)
            73 -> snow(0.7f)
            75, 77, 86 -> snow(1f)
            95 -> WeatherFx(Sky.STORM, rain = 1f, cloud = 1f, fog = 0.3f, storm = 0.7f)
            96, 99 -> WeatherFx(Sky.STORM, rain = 1f, cloud = 1f, fog = 0.3f, storm = 1f)
            else -> WeatherFx.NONE
        }
        // presipitasi terukur tetapi kode belum hujan → hujan menurut jumlah
        if (fx.rain == 0f && fx.snow == 0f && w.precipitationMm > 0.1f) {
            val r = when { w.precipitationMm >= 4f -> 1f; w.precipitationMm >= 1f -> 0.7f; else -> 0.4f }
            fx = rain(r).copy(cloud = maxOf(fx.cloud, 0.8f))
        }
        // jarak pandang rendah (kabut tipis / asap) → kabut walau kode bukan 45/48
        val haze = hazeOf(w.visibilityM)
        if (haze > fx.fog) fx = fx.copy(fog = haze, sky = if (fx.sky == Sky.CLEAR || fx.sky == Sky.CLOUDY) Sky.FOG else fx.sky)
        return fx
    }

    /** Efek paksa dari Pengaturan. */
    fun manual(mode: Int): WeatherFx = when (mode) {
        MODE_CLEAR -> WeatherFx.NONE
        MODE_CLOUDY -> WeatherFx(Sky.CLOUDY, cloud = 0.75f)
        MODE_FOG -> WeatherFx(Sky.FOG, fog = 0.8f, cloud = 0.5f)
        MODE_RAIN -> rain(0.7f)
        MODE_STORM -> WeatherFx(Sky.STORM, rain = 1f, cloud = 1f, fog = 0.3f, storm = 1f)
        else -> WeatherFx.NONE
    }

    fun hazeOf(visibilityM: Float): Float = when {
        visibilityM.isNaN() -> 0f
        visibilityM < 1000f -> 0.8f
        visibilityM < 3000f -> 0.5f
        visibilityM < 6000f -> 0.25f
        else -> 0f
    }

    private fun drizzle(r: Float) = WeatherFx(Sky.DRIZZLE, rain = r, cloud = 0.6f, fog = 0.15f)
    private fun rain(r: Float) = WeatherFx(Sky.RAIN, rain = r, cloud = 0.8f, fog = 0.15f + 0.2f * r)
    private fun snow(s: Float) = WeatherFx(Sky.SNOW, snow = s, cloud = 0.8f, fog = 0.3f)

    private val CURRENT = Regex(""""current"\s*:\s*\{([^}]*)\}""")
    private fun num(block: String, key: String): Float? =
        Regex(""""$key"\s*:\s*(-?[0-9]+(?:\.[0-9]+)?)""").find(block)?.groupValues?.get(1)?.toFloatOrNull()

    /** Ambil blok "current" dari jawaban Open-Meteo; null bila format tak dikenal. */
    fun parse(json: String, nowMs: Long): WeatherNow? {
        val block = CURRENT.find(json)?.groupValues?.get(1) ?: return null
        val code = num(block, "weather_code")?.toInt() ?: return null
        val p = maxOf(num(block, "precipitation") ?: 0f, num(block, "rain") ?: 0f, num(block, "showers") ?: 0f)
        return WeatherNow(code, p, nowMs, num(block, "visibility") ?: Float.NaN)
    }

    /** Koordinat dibulatkan ke 0,1° (±11 km) sebelum dikirim — privasi. */
    fun roundCoord(v: Double): Double = round(v * 10.0) / 10.0

    fun url(lat: Double, lon: Double): String =
        ("https://api.open-meteo.com/v1/forecast?latitude=%.1f&longitude=%.1f" +
            "&current=precipitation,rain,showers,weather_code,visibility")
            .format(java.util.Locale.US, roundCoord(lat), roundCoord(lon))
}

/** Jadwal unduh cuaca (murni): tiap [EVERY_MS], lebih cepat bila sel 0,1° berubah (≥ 60 s), coba lagi 2 menit bila gagal. */
object WeatherSchedule {
    const val EVERY_MS = 10 * 60_000L
    const val CELL_MIN_MS = 60_000L
    const val RETRY_MS = 2 * 60_000L

    fun due(nowMs: Long, lastTryMs: Long, lastOk: Boolean, cellChanged: Boolean): Boolean {
        if (lastTryMs <= 0L) return true
        val age = nowMs - lastTryMs
        if (age < 0L) return true
        if (!lastOk) return age >= RETRY_MS
        return age >= EVERY_MS || (cellChanged && age >= CELL_MIN_MS)
    }
}
