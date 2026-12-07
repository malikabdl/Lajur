package com.customadas.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class MapZoomTest {
    @Test fun autoBySpeed() {
        assertEquals(17.5, MapZoom.level(0f, 0), 1e-9)
        assertEquals(16.5, MapZoom.level(50f, 0), 1e-9)
        assertEquals(16.0, MapZoom.level(90f, 0), 1e-9)
    }

    @Test fun manualStepsClamped() {
        assertEquals(19.5, MapZoom.level(0f, 2), 1e-9)
        assertEquals(19.5, MapZoom.level(0f, 9), 1e-9)
        assertEquals(14.5, MapZoom.level(0f, -3), 1e-9)
        assertEquals(MapZoom.DELTA_MIN, MapZoom.clampDelta(-10))
    }
}
