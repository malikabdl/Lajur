package com.customadas.assist

import com.customadas.map.OverpassClient
import com.customadas.render.ObjectShapes
import com.customadas.util.AppLang
import com.customadas.util.I18n
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.FloatBuffer

class TollGateTest {

    @Test
    fun parseTolls_onlyTollBoothNodes() {
        val json = """{"elements":[
            {"type":"node","id":1,"lat":-6.2,"lon":106.8,"tags":{"barrier":"toll_booth","name":"Gerbang Tol Contoh"}},
            {"type":"node","id":2,"lat":-6.21,"lon":106.81,"tags":{"barrier":"toll_booth"}},
            {"type":"node","id":3,"lat":-6.22,"lon":106.82,"tags":{"highway":"speed_camera"}},
            {"type":"way","id":4,"tags":{"barrier":"toll_booth"},"geometry":[{"lat":-6.2,"lon":106.8},{"lat":-6.2,"lon":106.9}]}
        ]}"""
        val t = OverpassClient.parseTolls(json)
        assertEquals(2, t.size)
        assertEquals("Gerbang Tol Contoh", t[0].name)
        assertEquals("", t[1].name)
        assertEquals(1, OverpassClient.parseCameras(json).size)
        assertEquals(2, OverpassClient.parseCell(json).tolls.size)
    }

    @Test
    fun roadBearing_nearestSegment_foldedTo180() {
        val northSouth = doubleArrayOf(0.0, -100.0, 0.0, 100.0)          // x,y: jalan utara-selatan di x = 0
        val eastWest = doubleArrayOf(-100.0, 30.0, 100.0, 30.0)          // jalan timur-barat di y = 30
        assertEquals(0f, TollPoints.roadBearing(2.0, 0.0, listOf(northSouth, eastWest)), 0.01f)
        assertEquals(90f, TollPoints.roadBearing(50.0, 28.0, listOf(northSouth, eastWest)), 0.01f)
        // arah sebaliknya (selatan → utara digambar terbalik) tetap 0..180
        val reversed = doubleArrayOf(0.0, 100.0, 0.0, -100.0)
        assertEquals(0f, TollPoints.roadBearing(1.0, 0.0, listOf(reversed)), 0.01f)
        assertTrue(TollPoints.roadBearing(500.0, 500.0, listOf(northSouth)).isNaN())   // > 40 m
    }

    @Test
    fun matcher_arrays_aheadOnly() {
        val x = floatArrayOf(0f, 0f, 200f)
        val y = floatArrayOf(450f, -100f, 300f)
        val d = FloatArray(1)
        assertEquals(0, SpeedCameraMatcher.ahead(x, y, 3, 0f, 0f, 0f, d))     // menghadap utara
        assertEquals(450f, d[0], 0.01f)
        assertEquals(1, SpeedCameraMatcher.ahead(x, y, 3, 0f, 0f, 180f, d))   // menghadap selatan
        assertEquals(-1, SpeedCameraMatcher.ahead(x, y, 3, 0f, 0f, 90f, d))   // menghadap timur: 200 m menyamping > 25°
    }

    @Test
    fun alerter_oncePerGate_mergesBoothsAndNeedsSpeed() {
        val a = TollGateAlerter()
        assertFalse(a.update(-6.2, 106.8, 600f, 80f, 0L))                    // masih jauh
        assertFalse(a.update(-6.2, 106.8, 480f, 10f, 1000L))                 // terlalu pelan
        assertTrue(a.update(-6.2, 106.8, 480f, 80f, 2000L))
        assertFalse(a.update(-6.2, 106.8, 300f, 80f, 3000L))                 // gerbang sama
        assertFalse(a.update(-6.2003, 106.8002, 300f, 80f, 4000L))           // loket lain ±40 m: satu gerbang
        assertTrue(a.update(-6.25, 106.8, 450f, 80f, 5000L))                 // gerbang lain
        assertTrue(a.update(-6.2, 106.8, 450f, 80f, 5000L + TollGateAlerter.FORGET_MS))   // lewat lagi nanti
    }

    @Test
    fun phrases_bothLanguages() {
        assertEquals("Toll gate in 500 metres", AlertPhrases.tollGate(498, ""))
        try {
            I18n.lang = AppLang.ID
            assertEquals("Gerbang tol 500 meter lagi", AlertPhrases.tollGate(510, ""))
            assertEquals("Gerbang tol 300 meter lagi, Cikarang Utama", AlertPhrases.tollGate(320, "Cikarang Utama"))
        } finally {
            I18n.lang = AppLang.EN
        }
    }

    @Test
    fun tollCross_perpendicularToRoad_rejectsCrossRoads() {
        val uv = FloatArray(2)
        assertTrue(ObjectShapes.tollCross(90f, 90f, uv))                       // jalan searah mobil
        assertEquals(1f, uv[0], 1e-5f); assertEquals(0f, uv[1], 1e-5f)
        assertTrue(ObjectShapes.tollCross(Float.NaN, 33f, uv))                 // tanpa jalan: tegak lurus arah mobil
        assertEquals(1f, uv[0], 1e-5f)
        assertTrue(ObjectShapes.tollCross(10f, 190f, uv))                      // arah berlawanan = jalan yang sama
        assertTrue(ObjectShapes.tollCross(20f, 0f, uv))
        assertEquals(1f, uv[0] * uv[0] + uv[1] * uv[1], 1e-5f)
        assertTrue(uv[1] < 0f)                                                 // jalan menyerong ke kanan → kanopi miring
        assertFalse(ObjectShapes.tollCross(90f, 0f, uv))                       // jalan menyilang
    }

    @Test
    fun tollGate_partsWithinLimit_lowPolyOneBox() {
        val f = ObjectShapes.INST_FLOATS
        val buf = FloatBuffer.allocate(128 * f)
        // Lurus (uy = 0): kanopi & list biru digabung 1 kotak utuh → hemat 10 instance & bebas Z-fighting sambungan
        val nStraight = ObjectShapes.tollGate(buf, 0, 128, 0f, 100f, 1f, 0f, lit = true, lowPoly = false)
        assertEquals(ObjectShapes.TOLL_PARTS - (ObjectShapes.TOLL_LANES - 1) * 2, nStraight)
        var maxZ = 0f
        for (i in 0 until nStraight) maxZ = maxOf(maxZ, buf.get(i * f + 2) + buf.get(i * f + 5))
        assertTrue("kanopi di atas truk", maxZ > 6f)
        // Menyerong: kanopi bertahap per lajur (TOLL_PARTS penuh) dengan selisih z 4 mm antar-segmen
        val nSkew = ObjectShapes.tollGate(buf, 0, 128, 0f, 100f, 0.9f, -0.436f, lit = true, lowPoly = false)
        assertEquals(ObjectShapes.TOLL_PARTS, nSkew)
        assertEquals(1, ObjectShapes.tollGate(buf, 0, 128, 0f, 100f, 1f, 0f, lit = false, lowPoly = true))
        assertEquals(10, ObjectShapes.tollGate(buf, 0, 10, 0f, 100f, 1f, 0f, lit = false, lowPoly = false))   // tidak lewat cap
    }
}
