package com.customadas.assist

import com.customadas.map.FeatureKind
import com.customadas.map.KindPoints
import com.customadas.util.AppLang
import com.customadas.util.I18n
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class FeatureAlertsTest {
    @Before fun id() { I18n.lang = AppLang.ID }
    @After fun en() { I18n.lang = AppLang.EN }

    private fun points(vararg xyMajor: Any): KindPoints {
        val n = xyMajor.size / 3
        return KindPoints(FloatArray(n) { (xyMajor[3 * it] as Number).toFloat() }, FloatArray(n) { (xyMajor[3 * it + 1] as Number).toFloat() },
            FloatArray(n) { 0f }, BooleanArray(n) { xyMajor[3 * it + 2] as Boolean },
            DoubleArray(n) { -6.2 + (xyMajor[3 * it + 1] as Number).toDouble() / 111_320.0 }, DoubleArray(n) { 106.8 },
            Array(n) { "" }, n)
    }

    private val out = FloatArray(1)

    @Test
    fun rail_aheadWithin400_once() {
        val kp = points(0, 380, false)
        val a = FeatureAlerts.alerter(FeatureKind.RAIL)
        val i = FeatureAlerts.ahead(FeatureKind.RAIL, kp, 0f, 0f, 0f, out)
        assertEquals(0, i)
        assertTrue(a.update(kp.lat[0], kp.lon[0], out[0], 40f, 0L))
        assertFalse(a.update(kp.lat[0], kp.lon[0], out[0] - 50f, 40f, 1000L))     // sekali saja
        assertEquals(-1, FeatureAlerts.ahead(FeatureKind.RAIL, kp, 0f, 0f, 180f, out))  // di belakang
    }

    @Test
    fun signal_tooFarOrSlow_noAlert_nodesMerged() {
        val kp = points(0, 150, false, 8, 170, false)
        val a = FeatureAlerts.alerter(FeatureKind.SIGNAL)
        assertFalse(a.update(kp.lat[0], kp.lon[0], 150f, 20f, 0L))               // < 30 km/h
        assertFalse(a.update(kp.lat[0], kp.lon[0], 250f, 50f, 0L))               // > 200 m
        assertTrue(a.update(kp.lat[0], kp.lon[0], 150f, 50f, 0L))
        assertFalse(a.update(kp.lat[1], kp.lon[1], 170f, 50f, 100L))             // node lain persimpangan sama
    }

    @Test
    fun restArea_majorRoadOnly_allowsSideOffset() {
        val onToll = points(120, 900, true)
        assertEquals(0, FeatureAlerts.ahead(FeatureKind.REST, onToll, 0f, 0f, 0f, out))   // 120 m di samping tetap
        val city = points(20, 600, false)
        assertEquals(-1, FeatureAlerts.ahead(FeatureKind.REST, city, 0f, 0f, 0f, out))
    }

    @Test
    fun bump_shortRange() {
        val kp = points(0, 60, false)
        assertEquals(0, FeatureAlerts.ahead(FeatureKind.BUMP, kp, 0f, 0f, 0f, out))
        assertEquals(-1, FeatureAlerts.ahead(FeatureKind.BUMP, points(0, 120, false), 0f, 0f, 0f, out))
    }

    @Test
    fun phrases() {
        assertEquals("Perlintasan kereta 400 meter lagi", AlertPhrases.railCrossing(388))
        assertEquals("Persimpangan berlampu 200 meter lagi", AlertPhrases.signalAhead(190))
        assertEquals("Rest Area KM 57 1 kilometer lagi", AlertPhrases.restArea(980, "Rest Area KM 57"))
        assertEquals("Exit 14 · Cikampek 1 kilometer lagi", AlertPhrases.exitAhead(1000, "14 · Cikampek"))
        I18n.lang = AppLang.EN
        assertEquals("Railway crossing in 400 metres", AlertPhrases.railCrossing(400))
        assertEquals("Rest area in 500 metres", AlertPhrases.restArea(510, ""))
    }
}
