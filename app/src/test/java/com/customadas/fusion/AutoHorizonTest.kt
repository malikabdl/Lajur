package com.customadas.fusion

import com.customadas.util.Calibration
import com.customadas.util.GroundProjector
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import kotlin.random.Random

class AutoHorizonTest {

    /** Lajur lurus ±1.75 m (5..40 m) diproyeksikan kamera berdistorsi, lalu di-undistort seperti PerceptionFusion. */
    private fun lanes(cal: Calibration, rnd: Random, noisePx: Float, curve: Float = 0f): Pair<FloatArray, FloatArray> {
        val p = GroundProjector().apply { configure(cal) }
        val tmp = FloatArray(2)
        fun lane(x0: Float): FloatArray {
            val out = ArrayList<Float>()
            for (y in listOf(5f, 8f, 12f, 17f, 23f, 30f, 40f)) {
                val x = x0 + curve * y * y
                if (!p.groundToPixel(x, y, tmp)) continue
                val px = tmp[0] + (rnd.nextFloat() - 0.5f) * 2f * noisePx
                val py = tmp[1] + (rnd.nextFloat() - 0.5f) * 2f * noisePx
                p.undistortPixel(px, py, tmp)
                out += tmp[0]; out += tmp[1]
            }
            return out.toFloatArray()
        }
        return lane(-1.75f) to lane(1.75f)
    }

    @Test
    fun recoversHorizonFromStraightLanes_withDistortionAndNoise() {
        val cal = Calibration(hfovDeg = 104f, horizonX = 0.52f, horizonY = 0.44f, principalY = 0.48f, k1 = -0.2f, k2 = 0.04f)
        val ah = AutoHorizon()
        val rnd = Random(3)
        repeat(200) {
            val (l, r) = lanes(cal, rnd, 1.0f)
            ah.add(l, l.size / 2, r, r.size / 2, 70f)
        }
        val e = ah.estimate
        assertNotNull(e)
        assertEquals(0.52f, e!!.u, 0.01f)
        assertEquals(0.44f, e.v, 0.01f)
    }

    @Test
    fun rejectsSlowSpeed_andCurves() {
        val cal = Calibration(horizonY = 0.45f)
        val rnd = Random(1)
        val ah = AutoHorizon()
        val (l, r) = lanes(cal, rnd, 0f)
        assertFalse(ah.add(l, l.size / 2, r, r.size / 2, 20f))           // terlalu pelan
        val (cl, cr) = lanes(cal, rnd, 0f, curve = 0.01f)               // tikungan
        assertFalse(ah.add(cl, cl.size / 2, cr, cr.size / 2, 80f))
        assertNull(ah.estimate)
    }

    @Test
    fun noEstimate_untilEnoughSamples() {
        val cal = Calibration(horizonY = 0.45f)
        val ah = AutoHorizon()
        val rnd = Random(2)
        repeat(AutoHorizon.MIN_SAMPLES - 1) {
            val (l, r) = lanes(cal, rnd, 0.5f)
            ah.add(l, l.size / 2, r, r.size / 2, 60f)
        }
        assertNull(ah.estimate)
    }

    /** v1.21: hanya satu garis per frame (kota), kamera menoleh (yaw) → rata-rata median kiri & kanan tetap tepat. */
    @Test
    fun singleLanes_bothSides_cancelYaw() {
        val ah = AutoHorizon()
        val vpY = 300f
        val vpX = 640f + 30f            // titik hilang nyata bergeser 30 px karena yaw
        val rnd = Random(5)
        repeat(60) { i ->
            val left = i % 3 == 0       // garis kiri lebih jarang (seperti data 12 Des)
            val a = if (left) -1.6f else 1.6f
            fun x(y: Float) = vpX + a * (y - vpY)
            val y1 = 450f + rnd.nextFloat() * 20f; val y2 = 650f + rnd.nextFloat() * 20f
            val p = floatArrayOf(x(y1), y1, x(y2), y2)
            ah.addSingle(p, 2, left, 30f, 0.5f)
        }
        val e = ah.estimate
        assertNotNull(e)
        assertEquals(vpY / 720f, e!!.v, 0.004f)
    }

    @Test
    fun singleLanes_needBothSides_andSpeed() {
        val ah = AutoHorizon()
        repeat(80) { ah.addSingle(floatArrayOf(700f, 450f, 1020f, 650f), 2, false, 30f, 0.5f) }
        assertNull(ah.estimate)                                 // hanya kanan → tidak terbit
        assertFalse(ah.addSingle(floatArrayOf(580f, 450f, 260f, 650f), 2, true, 15f, 0.5f))   // terlalu pelan
    }
}
