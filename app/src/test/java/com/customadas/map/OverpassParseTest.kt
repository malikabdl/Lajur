package com.customadas.map

import org.junit.Assert.assertEquals
import org.junit.Test

class OverpassParseTest {

    @Test
    fun parsesWaysWithGeometry_skipsOthers() {
        val json = """
        {"version":0.6,"elements":[
          {"type":"way","id":1,"tags":{"highway":"primary","name":"Jl. Sudirman"},
           "geometry":[{"lat":-6.2001,"lon":106.8001},{"lat":-6.2005,"lon":106.8003}]},
          {"type":"way","id":2,"tags":{"highway":"residential"},"geometry":[{"lat":-6.2,"lon":106.8}]},
          {"type":"node","id":3,"lat":-6.2,"lon":106.8},
          {"type":"way","id":4,"tags":{"building":"yes"},"geometry":[{"lat":-6.2,"lon":106.8},{"lat":-6.21,"lon":106.81}]}
        ]}""".trimIndent()
        val ways = OverpassClient.parse(json)
        assertEquals(1, ways.size)
        assertEquals("primary", ways[0].type)
        assertEquals(2, ways[0].nodeCount)
        assertEquals(-6.2005, ways[0].coords[2], 1e-9)
        assertEquals(106.8003, ways[0].coords[3], 1e-9)
    }

    @Test
    fun cellGrid() {
        val c = OverpassClient.cellOf(-6.2049, 106.8051)
        assertEquals(-621, c.latIdx)
        assertEquals(10680, c.lonIdx)
        assertEquals(-6.21, c.south, 1e-9)
        assertEquals(106.81, c.east, 1e-9)
    }

    @Test
    fun emptyResponse() {
        assertEquals(0, OverpassClient.parse("""{"elements":[]}""").size)
        assertEquals(0, OverpassClient.parse("""{}""").size)
    }
}
