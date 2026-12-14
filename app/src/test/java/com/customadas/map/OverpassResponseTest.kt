package com.customadas.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** v1.21.1: respon Overpass yang galat walau HTTP 200 tidak boleh disimpan ke cache. */
class OverpassResponseTest {

    @Test
    fun normalJson_ok() {
        assertNull(OverpassClient.badResponse("""{"version":0.6,"osm3s":{},"elements":[]}"""))
    }

    @Test
    fun htmlErrorPage_rejected() {
        val html = "<?xml version=\"1.0\"?><html><body>Error: runtime error: open64: 2 No such file</body></html>"
        assertEquals("respon bukan JSON", OverpassClient.badResponse(html))
    }

    @Test
    fun partialJsonWithRuntimeRemark_rejected() {
        val partial = """{"version":0.6,"elements":[{"type":"way","id":1}],"remark":"runtime error: Query timed out in \"query\" at line 1 after 26 seconds."}"""
        assertNotNull(OverpassClient.badResponse(partial))
    }

    @Test
    fun banMessageWithoutElements_rejected() {
        assertNotNull(OverpassClient.badResponse("""{"error":"Your queries are banned"}"""))
    }

    @Test
    fun serversAndLabels_match() {
        assertEquals(OverpassClient.ENDPOINTS.size, OverpassClient.SERVER_LABELS.size)
    }
}
