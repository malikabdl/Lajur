package com.customadas.pipeline

import org.junit.Assert.assertEquals
import org.junit.Test

class YoloSchedulerTest {

    private fun settle(s: YoloScheduler, ms: Float, thermal: Int = 1, fps: Float = 30f): Int {
        repeat(60) { s.onInference(ms) }
        return s.update(thermal, fps)
    }

    @Test
    fun fastModel_everyFrame_slowModel_skips() {
        assertEquals(1, settle(YoloScheduler(), 15f))
        assertEquals(2, settle(YoloScheduler(), 22f))
        assertEquals(3, settle(YoloScheduler(), 55f))
    }

    @Test
    fun thermalLevel_isFloor_andCriticalDisables() {
        assertEquals(4, settle(YoloScheduler(), 15f, thermal = 4))
        assertEquals(0, settle(YoloScheduler(), 15f, thermal = 0))
        assertEquals(4, settle(YoloScheduler(), 55f, thermal = 4))
    }

    @Test
    fun hysteresis_preventsFlapping_nearBoundary() {
        val s = YoloScheduler()
        assertEquals(2, settle(s, 25f))          // budget 20 ms -> 2
        assertEquals(2, settle(s, 19f))          // sedikit di bawah batas: tetap 2 (butuh <= 16 ms)
        assertEquals(1, settle(s, 14f))
    }

    @Test
    fun stepsDown_afterSlowWarmup() {
        // Regresi TS10s: inferensi pertama lambat (N tinggi) lalu stabil 125 ms @14,6 fps (budget 68,5 ms)
        val s = YoloScheduler(duty = 1.0f)
        repeat(30) { s.onInference(300f); s.update(1, 14.6f) }
        assertEquals(5, s.every)
        repeat(200) { s.onInference(125f); s.update(1, 14.6f) }
        assertEquals(3, s.every)                 // turun ke 2 butuh EMA <= 0,8·2·68,5 = 109,6 ms
        repeat(200) { s.onInference(50f); s.update(1, 14.6f) }   // ke 1 butuh <= 54,8 ms
        assertEquals(1, s.every)
    }

    @Test
    fun slowerSource_givesMoreBudget() {
        assertEquals(1, settle(YoloScheduler(), 55f, fps = 10f))   // replay 10 fps: budget 60 ms
    }

    @Test
    fun cappedAtMax() {
        assertEquals(8, settle(YoloScheduler(), 1000f))
    }
}
