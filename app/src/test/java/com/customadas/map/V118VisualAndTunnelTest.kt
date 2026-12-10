package com.customadas.map

import com.customadas.assist.Headlights
import com.customadas.render.ObjectShapes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class V118VisualAndTunnelTest {

    @Test
    fun headlightsTurnOnInstantlyInTunnelWithoutLumaDelay() {
        val hl = Headlights()
        // Siang hari, kamera terang (200) atau DEMO (NaN) -> normal mati
        assertFalse(hl.update(nowMs = 0L, mode = Headlights.MODE_AUTO, night = false, luma = 200f, inTunnel = false))
        assertFalse(hl.update(nowMs = 100L, mode = Headlights.MODE_AUTO, night = false, luma = Float.NaN, inTunnel = false))
        // Begitu masuk mulut terowongan -> nyala seketika (0 ms jeda)
        assertTrue(hl.update(nowMs = 100L, mode = Headlights.MODE_AUTO, night = false, luma = 200f, inTunnel = true))
        assertTrue(hl.update(nowMs = 100L, mode = Headlights.MODE_AUTO, night = false, luma = Float.NaN, inTunnel = true))
        // Begitu keluar terowongan di siang hari -> padam lagi
        assertFalse(hl.update(nowMs = 200L, mode = Headlights.MODE_AUTO, night = false, luma = 200f, inTunnel = false))
        // MODE_OFF tetap mematikan lampu
        assertFalse(hl.update(nowMs = 200L, mode = Headlights.MODE_OFF, night = false, luma = 200f, inTunnel = true))
    }

    @Test
    fun bridgeStylesAndWaterwayCellV6Parsing() {
        assertEquals(RoadGeometry.BRIDGE_NONE, OverpassClient.bridgeStyleOf(null, 0, "primary"))
        assertEquals(RoadGeometry.BRIDGE_CONCRETE, OverpassClient.bridgeStyleOf("yes", 0, "secondary"))
        assertEquals(RoadGeometry.BRIDGE_VIADUCT, OverpassClient.bridgeStyleOf("viaduct", 1, "motorway"))
        assertEquals(RoadGeometry.BRIDGE_VIADUCT, OverpassClient.bridgeStyleOf(null, 1, "primary"))
        assertEquals(RoadGeometry.BRIDGE_ARCH, OverpassClient.bridgeStyleOf("arch", 0, "primary"))
        assertEquals(RoadGeometry.BRIDGE_ARCH, OverpassClient.bridgeStyleOf("truss", 0, "secondary"))

        val cell = OverpassClient.Cell(-620, 10680)
        assertTrue(cell.key.startsWith("cellv6_"))
        assertTrue(cell.oldKeys.first().startsWith("cellv5_"))
        assertTrue(cell.oldKeys.any { it.startsWith("cellv4_") })

        val json = """
            {"elements":[
              {"type":"way","tags":{"waterway":"river"},"geometry":[{"lat":-6.2,"lon":106.8},{"lat":-6.2,"lon":106.802}]},
              {"type":"way","tags":{"waterway":"stream"},"geometry":[{"lat":-6.2,"lon":106.8},{"lat":-6.2,"lon":106.801}]}
            ]}
        """.trimIndent()
        val ww = OverpassClient.parseWaterways(json)
        assertEquals(1, ww.size)
        assertEquals(4, ww[0].size)
    }

    @Test
    fun roadGeometryBuildsZossSidewalkGuideWaterBridgeTunnelAndFlyoverLayers() {
        val lat0 = -6.2000; val lon0 = 106.8000
        val roadCoords = doubleArrayOf(lat0 - 0.0005, lon0, lat0 + 0.0008, lon0)
        val riverCoords = doubleArrayOf(lat0 + 0.0001, lon0 - 0.0004, lat0 + 0.0001, lon0 + 0.0004)

        val school = RoadFeature(FeatureKind.SCHOOL, lat0 + 0.0001, lon0, "SDN 01")
        val cityWay = RoadWay("primary", roadCoords, lanes = 2, sidewalkMask = 3)
        val meshCity = RoadGeometry.build(listOf(cityWay), lat0, lon0, 300.0, 40_000, 1,
            marks = listOf(school), drawLaneMarks = true)
        assertTrue("ZoSS red carpet vertices expected", meshCity.bumpStart > meshCity.zossStart)
        assertTrue("ZoSS entry rumble strips expected", meshCity.railStart > meshCity.bumpStart)
        assertTrue("Sidewalk + painted kerb expected", meshCity.guideStart > meshCity.sidewalkStart)
        assertTrue("Yellow guiding block expected", meshCity.waterStart > meshCity.guideStart)

        val bridgeWay = RoadWay("primary", roadCoords, lanes = 2, bridge = true, bridgeStyle = RoadGeometry.BRIDGE_CONCRETE)
        val meshBridge = RoadGeometry.build(listOf(bridgeWay), lat0, lon0, 300.0, 40_000, 2,
            drawLaneMarks = true, waterways = listOf(riverCoords))
        assertTrue("River band vertices expected", meshBridge.wallStart > meshBridge.waterStart)
        assertTrue("Bridge arch/guardrail wall vertices expected", meshBridge.ledStart > meshBridge.wallStart)

        val tunnelWay = RoadWay("primary", roadCoords, lanes = 2, tunnel = true)
        val meshTunnel = RoadGeometry.build(listOf(tunnelWay), lat0, lon0, 300.0, 40_000, 3, drawLaneMarks = true)
        assertTrue("Tunnel walls expected", meshTunnel.ledStart > meshTunnel.wallStart)
        assertTrue("Tunnel LED strips expected", meshTunnel.vertCount > meshTunnel.ledStart)

        val flyoverWay = RoadWay("motorway", roadCoords, lanes = 3, layer = 1, bridgeStyle = RoadGeometry.BRIDGE_VIADUCT)
        val meshFly = RoadGeometry.build(listOf(flyoverWay), lat0, lon0, 300.0, 40_000, 4, drawLaneMarks = true)
        assertTrue("Flyover walls + PJU poles expected", meshFly.ledStart > meshFly.wallStart)
        assertTrue("Flyover PJU lamp heads expected", meshFly.vertCount > meshFly.ledStart)
    }

    @Test
    fun newObjectShapesRespectPartBudgetsAndLowPoly() {
        val cap = 64
        val buf = ByteBuffer.allocateDirect(cap * ObjectShapes.INST_FLOATS * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        assertEquals(ObjectShapes.SCHOOL_PARTS, ObjectShapes.schoolSign(buf, 0, cap, -4f, 20f, false))
        assertEquals(1, ObjectShapes.schoolSign(buf, 0, cap, -4f, 20f, true))

        assertEquals(ObjectShapes.CAMERA_PARTS, ObjectShapes.speedCamera(buf, 0, cap, 0f, 25f, 3.5f, false))
        assertEquals(1, ObjectShapes.speedCamera(buf, 0, cap, 0f, 25f, 3.5f, true))

        assertEquals(ObjectShapes.REST_PARTS, ObjectShapes.restSign(buf, 0, cap, 0f, 30f, 5f, false))
        assertEquals(1, ObjectShapes.restSign(buf, 0, cap, 0f, 30f, 5f, true))

        assertEquals(ObjectShapes.HAZARD_PARTS, ObjectShapes.hazardSign(buf, 0, cap, -4f, 22f, false))
        assertEquals(1, ObjectShapes.hazardSign(buf, 0, cap, -4f, 22f, true))

        assertEquals(ObjectShapes.HEIGHT_PARTS - 2, ObjectShapes.heightPortal(buf, 0, cap, 0f, 24f, 3.5f, 3.5f, false))
        assertEquals(1, ObjectShapes.heightPortal(buf, 0, cap, 0f, 24f, 3.5f, 3.5f, true))
    }
}
