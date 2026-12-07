package com.customadas.yolo

import com.customadas.pipeline.YoloScheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class YoloCacheTokenTest {

    @Test
    fun tokenIsFileSafeAndChangesWithModel() {
        val a = YoloEngine.cacheToken("yolov8n_int8_416.tflite", 3393672)
        assertEquals("yolov8n_int8_416_3393672", a)
        assertTrue(a.matches(Regex("[A-Za-z0-9_]+")))
        assertNotEquals(a, YoloEngine.cacheToken("yolov8n_int8_416.tflite", 3393673))   // model di-update
        assertEquals("my_model_v2_10", YoloEngine.cacheToken("my-model.v2.tflite", 10))
    }

    /** YOLO asinkron (v0.7): duty 1.0 -> N = ceil(latensi / periode frame). */
    @Test
    fun asyncSchedulerUsesFullFramePeriod() {
        fun settle(ms: Float, fps: Float, thermal: Int = 1): Int {
            val s = YoloScheduler(duty = 1.0f)
            var n = 0
            repeat(60) { s.onInference(ms); n = s.update(thermal, fps) }
            return n
        }
        assertEquals(1, settle(65f, 14.6f))    // GPU terisolasi: 65 ms < 68 ms periode kamera TS10s
        assertEquals(2, settle(130f, 14.6f))   // GPU berbagi dengan render 3D
        assertEquals(4, settle(65f, 14.6f, thermal = 4))
        assertEquals(0, settle(65f, 14.6f, thermal = 0))
    }
}
