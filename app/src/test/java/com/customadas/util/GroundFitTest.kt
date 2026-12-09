package com.customadas.util

import com.customadas.fusion.BBox
import com.customadas.fusion.FusedObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroundFitTest {

    private val w = 1280
    private val h = 720

    /** Baris bawah objek pada jarak [d] menurut GroundProjector dengan kalibrasi [cal] (kebenaran sintetis). */
    private fun rowAt(cal: Calibration, d: Float): Float {
        val p = GroundProjector(); p.configure(cal)
        val out = FloatArray(2)
        assertTrue(p.groundToPixel(0f, d, out))
        return out[1]
    }

    private fun truth(hfov: Float, horizonY: Float, height: Float) =
        Calibration(hfovDeg = hfov, horizonY = horizonY, cameraHeightM = height)

    @Test
    fun twoPoints_recoverHfovAndHorizon() {
        val t = truth(63f, 0.36f, 1.3f)
        val pts = listOf(GroundFit.Point(rowAt(t, 5f), 5f), GroundFit.Point(rowAt(t, 15f), 15f))
        val r = GroundFit.fit(pts, w, h, 0.5f, 1.3f, currentHfov = 100f)!!
        assertTrue(r.fittedFov)
        assertEquals(63f, r.hfovDeg, 0.3f)
        assertEquals(0.36f, r.horizonY, 0.003f)
        assertTrue(r.rmsPx < 0.5f)
    }

    @Test
    fun fittedCalibration_givesMeasuredDistanceBack() {
        val t = truth(58f, 0.33f, 1.25f)
        val pts = listOf(GroundFit.Point(rowAt(t, 6f), 6f), GroundFit.Point(rowAt(t, 12f), 12f), GroundFit.Point(rowAt(t, 20f), 20f))
        val r = GroundFit.fit(pts, w, h, 0.5f, 1.25f, currentHfov = 100f)!!
        val cal = Calibration(hfovDeg = r.hfovDeg, horizonY = r.horizonY, cameraHeightM = 1.25f)
        val p = GroundProjector(); p.configure(cal)
        val out = FloatArray(2)
        for (d in floatArrayOf(6f, 8f, 12f, 20f)) {
            assertTrue(p.pixelToGround(640f, rowAt(t, d), out))
            assertEquals(d, out[1], d * 0.03f)
        }
    }

    @Test
    fun onePoint_keepsHfovAndSolvesHorizonExactly() {
        // kasus nyata di head unit: bawah motor di baris 0,53 (381,6 px), 8 m, kalibrasi bawaan HFOV 100°, h 1,2 m
        val r = GroundFit.fit(listOf(GroundFit.Point(381.6f, 8f)), w, h, 0.5f, 1.2f, currentHfov = 100f)!!
        assertFalse(r.fittedFov)
        assertEquals(100f, r.hfovDeg, 1e-3f)
        assertEquals(0.419f, r.horizonY, 0.003f)
        val cal = Calibration(hfovDeg = 100f, horizonY = r.horizonY, cameraHeightM = 1.2f)
        val p = GroundProjector(); p.configure(cal)
        val out = FloatArray(2)
        assertTrue(p.pixelToGround(640f, 381.6f, out))
        assertEquals(8f, out[1], 0.05f)
    }

    @Test
    fun pointsTooSimilar_doNotFitHfov() {
        val t = truth(63f, 0.36f, 1.3f)
        val pts = listOf(GroundFit.Point(rowAt(t, 10f), 10f), GroundFit.Point(rowAt(t, 12f), 12f))
        assertFalse(GroundFit.canFitFov(pts))
        val r = GroundFit.fit(pts, w, h, 0.5f, 1.3f, currentHfov = 80f)!!
        assertFalse(r.fittedFov)
        assertEquals(80f, r.hfovDeg, 1e-3f)
    }

    @Test
    fun emptyOrNonsense_returnsNull() {
        assertNull(GroundFit.fit(emptyList(), w, h, 0.5f, 1.2f, 100f))
        assertNull(GroundFit.fit(listOf(GroundFit.Point(400f, 0.2f)), w, h, 0.5f, 1.2f, 100f))
        // baris jauh di atas pusat untuk objek 3 m → horizon di luar gambar → ditolak
        assertNull(GroundFit.fit(listOf(GroundFit.Point(100f, 3f)), w, h, 0.5f, 1.2f, 100f))
    }

    private fun obj(id: Int, cls: Int, b: BBox, source: Int = 0, valid: Boolean = true) =
        FusedObject(id, cls, "x", 0.8f, b, android.graphics.PointF(0f, 10f), 10f, 0f, source, valid)

    @Test
    fun target_isClosestCentredVehicleOrPerson() {
        val objs = listOf(
            obj(1, 4, BBox(0.44f, 0.30f, 0.53f, 0.53f)),            // motor tengah
            obj(2, 4, BBox(0.55f, 0.34f, 0.64f, 0.54f)),            // motor tengah-kanan, lebih dekat
            obj(3, 1, BBox(0.05f, 0.40f, 0.25f, 0.80f)),            // mobil di pinggir (abaikan)
            obj(4, 6, BBox(0.48f, 0.10f, 0.52f, 0.90f)),            // lampu lalu lintas (abaikan)
            obj(5, 1, BBox(0.40f, 0.40f, 0.60f, 0.95f), source = 1) // FCW saja (abaikan)
        )
        assertEquals(1, GroundFit.targetIndex(objs))
        assertEquals(-1, GroundFit.targetIndex(listOf(objs[2], objs[3], objs[4])))
    }
}
