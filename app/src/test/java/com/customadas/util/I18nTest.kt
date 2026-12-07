package com.customadas.util

import com.customadas.assist.AlertPhrases
import com.customadas.nav.VoicePlanner
import com.customadas.nav.RouteClient
import com.customadas.weather.Sky
import com.customadas.weather.WeatherFx
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** v1.8: default bahasa = English; teks EN/ID berganti tanpa membuat ulang apa pun. */
class I18nTest {
    @Before fun english() { I18n.lang = AppLang.EN }
    @After fun reset() { I18n.lang = AppLang.EN }

    @Test fun defaultAndTags() {
        assertEquals(AppLang.EN, AppLang.of(null))
        assertEquals(AppLang.EN, AppLang.of("xx"))
        assertEquals(AppLang.EN, AppLang.of("en"))
        assertEquals(AppLang.ID, AppLang.of("id"))
        assertEquals(AppPrefs.LANG_EN, AppPrefs().language)
    }

    @Test fun trFollowsLanguage() {
        assertEquals("Settings", tr("Settings", "Pengaturan"))
        I18n.lang = AppLang.ID
        assertEquals("Pengaturan", tr("Settings", "Pengaturan"))
    }

    @Test fun numbersFollowLocale() {
        assertEquals("1.5 km", fmt("%.1f km", 1.5))
        I18n.lang = AppLang.ID
        assertEquals("1,5 km", fmt("%.1f km", 1.5))
    }

    @Test fun englishPhrases() {
        assertEquals("Brake!", AlertPhrases.FCW_CRITICAL)
        assertEquals("Leaving lane, left", AlertPhrases.ldw(1))
        assertEquals("Speed limit 60", AlertPhrases.speedLimit(60))
        assertEquals("You've been driving for 2 hours 30 minutes, take a break", AlertPhrases.restTime(150 * 60_000L))
        assertEquals("You've been driving for 1 hour, take a break", AlertPhrases.restTime(60 * 60_000L))
    }

    @Test fun englishInstructions() {
        assertEquals("Turn left onto Jl. Sudirman", RouteClient.instruction("turn", "left", "Jl. Sudirman", 0))
        assertEquals("At the roundabout, take exit 2", RouteClient.instruction("roundabout", "right", "", 2))
        assertEquals("Keep right", RouteClient.instruction("fork", "slight right", "", 0))
        assertEquals("Arrive at destination", RouteClient.instruction("arrive", "", "x", 0))
        assertEquals("In 200 meters, turn left", VoicePlanner.phrase(VoicePlanner.STAGE_200, 200f, "Turn left"))
    }

    @Test fun englishWeather() {
        assertEquals("Heavy rain", WeatherFx(sky = Sky.RAIN, rain = 1f).label)
    }
}
