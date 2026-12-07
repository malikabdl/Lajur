package com.customadas.assist

import com.customadas.map.LimitBuilder
import com.customadas.map.OverpassClient
import com.customadas.map.RoadGeometry
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Test

class SpeedLimitOsmTest {
    private fun tags(s: String) = JSONObject(s)

    @Test
    fun limitsFromTags() {
        assertEquals(60 to 60, OverpassClient.limitsOf("primary", tags("""{"maxspeed":"60"}""")))
        assertEquals(80 to -1, OverpassClient.limitsOf("trunk", tags("""{"maxspeed":"80","oneway":"yes"}""")))
        assertEquals(100 to -1, OverpassClient.limitsOf("motorway", tags("""{"maxspeed":"100"}""")))
        assertEquals(40 to 40, OverpassClient.limitsOf("motorway", tags("""{"maxspeed":"40","oneway":"no"}""")))
        assertEquals(-1 to 50, OverpassClient.limitsOf("primary", tags("""{"maxspeed":"50","oneway":"-1"}""")))
        assertEquals(60 to 40, OverpassClient.limitsOf("primary", tags("""{"maxspeed:forward":"60","maxspeed:backward":"40"}""")))
        assertEquals(0 to -1, OverpassClient.limitsOf("tertiary", tags("""{"junction":"roundabout"}""")))
        assertEquals(0 to 0, OverpassClient.limitsOf("residential", null))
    }

    @Test
    fun parseAndMatchFromOverpassJson() {
        val lat0 = -6.2; val lon0 = 106.8
        val lat1 = RoadGeometry.latOf(200.0, lat0)
        val json = """{"elements":[{"type":"way","tags":{"highway":"primary","maxspeed":"50"},
            "geometry":[{"lat":$lat0,"lon":$lon0},{"lat":$lat1,"lon":$lon0}]}]}"""
        val ways = OverpassClient.parse(json)
        val seg = LimitBuilder.build(ways, lat0, lon0, 400.0)
        assertEquals(1, seg.count)
        assertEquals(50, SpeedLimitMatcher.match(seg, 3f, 100f, 2f))
    }
}
