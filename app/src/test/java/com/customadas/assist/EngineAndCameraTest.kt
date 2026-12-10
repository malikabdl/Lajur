package com.customadas.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EngineAndCameraTest {
    private val none = Int.MIN_VALUE

    @Test
    fun hotEngine_afterHold_thenRepeatEvery5Min() {
        val m = EngineMonitor()
        assertNull(m.update(110, 800, 14f, emptyList(), 0))
        assertNull(m.update(110, 800, 14f, emptyList(), 9_000))
        assertEquals(EngineMonitor.Alert.Hot(110), m.update(110, 800, 14f, emptyList(), 10_000))
        assertNull(m.update(110, 800, 14f, emptyList(), 60_000))
        assertEquals(EngineMonitor.Alert.Hot(111), m.update(111, 800, 14f, emptyList(), 10_000 + 5 * 60_000))
        // pendek di atas ambang lalu turun → tidak
        val m2 = EngineMonitor()
        assertNull(m2.update(106, 800, 14f, null, 0))
        assertNull(m2.update(95, 800, 14f, null, 5_000))
        assertNull(m2.update(106, 800, 14f, null, 12_000))
    }

    @Test
    fun charging_and_battery() {
        val m = EngineMonitor()
        assertNull(m.update(none, 800, 12.0f, null, 0))
        assertEquals(EngineMonitor.Alert.ChargingLow, m.update(none, 800, 12.0f, null, 60_000))
        assertNull(m.update(none, 800, 12.0f, null, 120_000))               // sekali
        // mesin mati, aki rendah
        val b = EngineMonitor()
        assertNull(b.update(none, 0, 11.5f, null, 0))
        assertEquals(EngineMonitor.Alert.BatteryLow, b.update(none, 0, 11.5f, null, 10_000))
        assertNull(b.update(none, 0, 11.5f, null, 20_000))
        // mesin mati 12,2 V = normal
        val ok = EngineMonitor()
        assertNull(ok.update(none, -1, 12.2f, null, 0)); assertNull(ok.update(none, -1, 12.2f, null, 70_000))
    }

    @Test
    fun dtc_oncePerCode() {
        val m = EngineMonitor()
        assertEquals(EngineMonitor.Alert.Dtc("P0133"), m.update(none, -1, Float.NaN, listOf("P0133"), 0))
        assertNull(m.update(none, -1, Float.NaN, listOf("P0133"), 1000))
        assertEquals(EngineMonitor.Alert.Dtc("P0420"), m.update(none, -1, Float.NaN, listOf("P0133", "P0420"), 2000))
    }

    private fun cams(vararg xy: Float): CameraPoints {
        val n = xy.size / 2
        return CameraPoints(0.0, 0.0, FloatArray(n) { xy[2 * it] }, FloatArray(n) { xy[2 * it + 1] }, IntArray(n) { 60 },
            DoubleArray(n) { it * 0.01 }, DoubleArray(n) { it * 0.01 }, n)
    }

    @Test
    fun cameraAhead() {
        val d = FloatArray(1)
        // ego di (0,0) menghadap utara; kamera 300 m di depan sedikit ke kanan
        assertEquals(0, SpeedCameraMatcher.ahead(cams(5f, 300f), 0f, 0f, 0f, d))
        assertEquals(300f, d[0], 1f)
        // di belakang / jalan paralel 80 m ke samping / terlalu jauh → tidak
        assertEquals(-1, SpeedCameraMatcher.ahead(cams(0f, -200f), 0f, 0f, 0f, d))
        assertEquals(-1, SpeedCameraMatcher.ahead(cams(80f, 300f), 0f, 0f, 0f, d))
        assertEquals(-1, SpeedCameraMatcher.ahead(cams(0f, 900f), 0f, 0f, 0f, d))
        // menghadap timur: kamera di timur
        assertEquals(1, SpeedCameraMatcher.ahead(cams(0f, 300f, 250f, 2f), 0f, 0f, 90f, d))
        // pilih yang terdekat
        assertEquals(1, SpeedCameraMatcher.ahead(cams(0f, 500f, 0f, 200f), 0f, 0f, 0f, d))
    }

    @Test
    fun cameraAlert_oncePerCamera() {
        val a = SpeedCameraAlerter()
        assertFalse(a.update(-6.2, 106.8, 550f, 60f, 0))          // masih jauh
        assertTrue(a.update(-6.2, 106.8, 390f, 60f, 1000))
        assertFalse(a.update(-6.2, 106.8, 200f, 60f, 5000))
        assertFalse(a.update(-6.3, 106.8, 300f, 10f, 6000))       // terlalu pelan
        assertTrue(a.update(-6.3, 106.8, 300f, 50f, 7000))         // kamera lain
        assertTrue(a.update(-6.2, 106.8, 300f, 60f, 1000 + SpeedCameraAlerter.FORGET_MS))
    }

    @Test
    fun phrases() {
        com.customadas.util.I18n.lang = com.customadas.util.AppLang.EN
        assertEquals("Speed camera in 300 metres, limit 60", AlertPhrases.speedCamera(320, 60))
        assertEquals("Speed camera in 50 metres", AlertPhrases.speedCamera(20, 0))
        assertEquals("Check engine — inspect when stopped", AlertPhrases.checkEngine("P0133"))
    }
}
