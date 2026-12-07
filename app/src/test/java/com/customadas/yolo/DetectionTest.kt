package com.customadas.yolo

import org.junit.Assert.assertEquals
import org.junit.Test

class DetectionTest {
    @Test
    fun bbox_helpers() {
        val b = BBox(0.2f, 0.4f, 0.6f, 0.9f)
        assertEquals(0.4f, b.centerX(), 1e-6f)
        assertEquals(0.65f, b.centerY(), 1e-6f)
        assertEquals(0.4f, b.width(), 1e-6f)
        assertEquals(0.5f, b.height(), 1e-6f)
        assertEquals(-1f, Detection(1, "car", 0.9f, b).distanceM, 0f)
    }
}
