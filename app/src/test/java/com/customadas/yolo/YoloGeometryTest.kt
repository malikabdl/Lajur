package com.customadas.yolo

import org.junit.Assert.assertEquals
import org.junit.Test

class YoloGeometryTest {

    @Test
    fun perAxisNormalisation_forPixelOutput() {
        assertEquals(0.5f, YoloGeometry.normX(208f, false, 416), 1e-6f)
        assertEquals(0.5f, YoloGeometry.normY(128f, false, 256), 1e-6f)     // 256x416: y dibagi H, bukan W
        assertEquals(0.3f, YoloGeometry.normX(0.3f, true, 416), 0f)
        assertEquals(0.3f, YoloGeometry.normY(0.3f, true, 256), 0f)
    }

    @Test
    fun frameY_removesLetterbox_squareAndRect() {
        // 416x416: padTop 91, konten 234 -> tengah input = tengah frame
        assertEquals(0.5f, YoloGeometry.frameY(0.5f, 416, 91, 234), 1e-3f)
        assertEquals(0f, YoloGeometry.frameY(91f / 416f, 416, 91, 234), 1e-6f)
        // 256x416: padTop 11, konten 234
        assertEquals(0.5f, YoloGeometry.frameY((11f + 117f) / 256f, 256, 11, 234), 1e-6f)
        assertEquals(1f, YoloGeometry.frameY((11f + 234f) / 256f, 256, 11, 234), 1e-6f)
        assertEquals(0f, YoloGeometry.frameY(0.01f, 256, 11, 234), 0f)       // di area padding -> dijepit
    }

    @Test
    fun sameObject_sameFrameBox_inSquareAndRectInput() {
        // Objek di y_frame = 0.7: posisi input berbeda per bentuk input, hasil frame harus sama
        val ySq = (91f + 0.7f * 234f) / 416f
        val yRect = (11f + 0.7f * 234f) / 256f
        assertEquals(YoloGeometry.frameY(ySq, 416, 91, 234), YoloGeometry.frameY(yRect, 256, 11, 234), 1e-5f)
    }
}
