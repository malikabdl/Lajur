package com.customadas.weather

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.7: cuaca Open-Meteo → efek layar. */
class WeatherTest {

    /** Ekspektasi di kelas ini ditulis dalam bahasa Indonesia (v1.8: default app = English). */
    @org.junit.Before fun useIndonesian() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.ID }
    @org.junit.After fun resetLanguage() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.EN }
    private val now = 1_800_000_000_000L
    private fun w(code: Int, p: Float = 0f, vis: Float = Float.NaN) = WeatherNow(code, p, now, vis)

    @Test fun parseCurrentBlockOnly() {
        val json = """{"latitude":-6.2,"current_units":{"precipitation":"mm","weather_code":"wmo code"},
            "current":{"time":"2026-12-07T15:00","interval":900,"precipitation":1.20,"rain":0.9,"showers":0.0,
            "weather_code":63,"visibility":2400.0}}"""
        val r = Weather.parse(json, now)!!
        assertEquals(63, r.code)
        assertEquals(1.2f, r.precipitationMm, 1e-4f)
        assertEquals(2400f, r.visibilityM, 1e-3f)
        assertNull(Weather.parse("""{"error":true}""", now))
    }

    @Test fun everyKindMapped() {
        assertEquals(Sky.CLEAR, Weather.effects(w(0), now).sky)
        assertEquals(Sky.CLOUDY, Weather.effects(w(3), now).sky)
        assertEquals(Sky.FOG, Weather.effects(w(45), now).sky)
        assertEquals(Sky.DRIZZLE, Weather.effects(w(53), now).sky)
        assertEquals(Sky.RAIN, Weather.effects(w(81), now).sky)
        assertEquals(Sky.SNOW, Weather.effects(w(73), now).sky)
        val storm = Weather.effects(w(99), now)
        assertEquals(Sky.STORM, storm.sky); assertEquals(1f, storm.storm, 0f); assertEquals(1f, storm.rain, 0f)
        assertTrue(Weather.effects(w(65), now).rain > Weather.effects(w(61), now).rain)
    }

    @Test fun precipitationWithoutRainCodeBecomesRain() {
        val fx = Weather.effects(w(2, p = 1.5f), now)
        assertEquals(Sky.RAIN, fx.sky); assertEquals(0.7f, fx.rain, 0f)
        assertEquals(0f, Weather.effects(w(2, p = 0.05f), now).rain, 0f)
    }

    @Test fun lowVisibilityIsHaze() {
        val fx = Weather.effects(w(1, vis = 2000f), now)
        assertEquals(Sky.FOG, fx.sky); assertEquals(0.5f, fx.fog, 0f)
        assertEquals(Sky.RAIN, Weather.effects(w(63, vis = 800f), now).sky)   // hujan tetap hujan, kabut ikut
        assertEquals(0.8f, Weather.effects(w(63, vis = 800f), now).fog, 0f)
        assertEquals(0f, Weather.effects(w(0, vis = 20000f), now).fog, 0f)
    }

    @Test fun staleOrMissingIsClear() {
        assertEquals(WeatherFx.NONE, Weather.effects(null, now))
        assertEquals(WeatherFx.NONE, Weather.effects(w(95), now + Weather.STALE_MS + 1))
    }

    @Test fun labels() {
        assertEquals("", Weather.effects(w(0), now).label)
        assertEquals("Mendung", Weather.effects(w(3), now).label)
        assertEquals("Kabut", Weather.effects(w(45), now).label)
        assertEquals("Gerimis", Weather.effects(w(51), now).label)
        assertEquals("Hujan lebat", Weather.effects(w(65), now).label)
        assertEquals("Badai petir", Weather.effects(w(95), now).label)
        assertEquals("Salju", Weather.effects(w(71), now).label)
    }

    @Test fun manualModes() {
        assertEquals(WeatherFx.NONE, Weather.manual(Weather.MODE_CLEAR))
        assertEquals(Sky.STORM, Weather.manual(Weather.MODE_STORM).sky)
        assertEquals(Sky.FOG, Weather.manual(Weather.MODE_FOG).sky)
        assertTrue(Weather.manual(Weather.MODE_RAIN).rain > 0f)
    }

    @Test fun urlRoundsCoordinatesForPrivacy() {
        val u = Weather.url(-6.20871, 106.84559)
        assertTrue(u, u.contains("latitude=-6.2&longitude=106.8"))
        assertFalse(u.contains("6.208"))
        assertTrue(u.startsWith("https://api.open-meteo.com/"))
    }

    @Test fun schedule() {
        assertTrue(WeatherSchedule.due(1000, 0, true, false))
        assertFalse(WeatherSchedule.due(5 * 60_000L, 1, true, false))
        assertTrue(WeatherSchedule.due(10 * 60_000L + 1, 1, true, false))
        assertTrue(WeatherSchedule.due(61_000L + 1, 1, true, true))           // pindah sel 0,1°
        assertFalse(WeatherSchedule.due(60_000L, 1, false, false))            // gagal → tunggu 2 menit
        assertTrue(WeatherSchedule.due(2 * 60_000L + 1, 1, false, false))
    }
}
