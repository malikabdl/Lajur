package com.customadas.nav

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class TomTomRouteClientTest {

    @Test
    fun parseFullTomTomResponseWithTrafficSectionsAndInstructions() {
        val json = """
            {
              "routes": [{
                "summary": {
                  "lengthInMeters": 4200,
                  "travelTimeInSeconds": 780,
                  "trafficDelayInSeconds": 240
                },
                "legs": [{
                  "points": [
                    {"latitude": -6.2000, "longitude": 106.8000},
                    {"latitude": -6.1980, "longitude": 106.8000},
                    {"latitude": -6.1960, "longitude": 106.8000},
                    {"latitude": -6.1960, "longitude": 106.8020},
                    {"latitude": -6.1960, "longitude": 106.8040}
                  ]
                }],
                "sections": [
                  {"startPointIndex": 1, "endPointIndex": 3, "sectionType": "TRAFFIC", "magnitudeOfDelay": 2},
                  {"startPointIndex": 3, "endPointIndex": 4, "sectionType": "TRAFFIC", "magnitudeOfDelay": 3}
                ],
                "guidance": {
                  "instructions": [
                    {"point": {"latitude": -6.2000, "longitude": 106.8000}, "maneuver": "DEPART", "message": "Mulai perjalanan"},
                    {"point": {"latitude": -6.1960, "longitude": 106.8000}, "maneuver": "TURN_RIGHT", "street": "Jl. Sudirman", "message": "Belok kanan ke Jl. Sudirman"},
                    {"point": {"latitude": -6.1960, "longitude": 106.8040}, "maneuver": "ARRIVE", "message": "Tiba di tujuan"}
                  ]
                }
              }]
            }
        """.trimIndent()

        val route = TomTomRouteClient.parse(json, "Grand Indonesia")
        assertNotNull(route)
        route!!
        assertEquals("TomTom", route.provider)
        assertEquals(5, route.size)
        assertEquals(780.0, route.durationS, 0.1)
        assertEquals(240, route.trafficDelayS)
        assertEquals(2, route.steps.size)
        assertEquals(Maneuver.RIGHT, route.steps[0].maneuver)
        assertEquals("Jl. Sudirman", route.steps[0].name)
        assertEquals(Maneuver.ARRIVE, route.steps[1].maneuver)

        val tf = route.traffic
        assertNotNull(tf)
        assertEquals(4, tf!!.size)
        assertEquals(Route.TRAFFIC_FREE, tf[0])
        assertEquals(Route.TRAFFIC_HEAVY, tf[1])
        assertEquals(Route.TRAFFIC_HEAVY, tf[2])
        assertEquals(Route.TRAFFIC_JAM, tf[3])
    }

    @Test
    fun parseRejectsEmptyOrInvalidRoutes() {
        assertNull(TomTomRouteClient.parse("""{"routes":[]}""", "Dest"))
        assertEquals(Route.TRAFFIC_FREE, TomTomRouteClient.trafficLevelOf(0))
        assertEquals(Route.TRAFFIC_MODERATE, TomTomRouteClient.trafficLevelOf(1))
        assertEquals(Route.TRAFFIC_HEAVY, TomTomRouteClient.trafficLevelOf(2))
        assertEquals(Route.TRAFFIC_JAM, TomTomRouteClient.trafficLevelOf(4))
        assertEquals(Maneuver.UTURN, TomTomRouteClient.maneuverOf("MAKE_UTURN"))
        assertEquals(Maneuver.ROUNDABOUT, TomTomRouteClient.maneuverOf("ROUNDABOUT_RIGHT"))
    }
}
