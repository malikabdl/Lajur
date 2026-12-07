package com.customadas.pipeline

import com.customadas.adas.AdasResult
import com.customadas.adas.CarInfo
import com.customadas.adas.FcwInfo
import com.customadas.adas.LaneInfo
import com.customadas.adas.LdwInfo
import com.customadas.util.Calibration
import com.customadas.util.GroundProjector
import com.customadas.yolo.BBox
import com.customadas.yolo.Detection
import kotlin.math.sin

/**
 * Mode demo: membuat skenario jalan sintetis di ruang DUNIA (meter), lalu
 * memproyeksikannya ke ruang KAMERA (lajur piksel ADAS + bbox YOLO) memakai
 * [GroundProjector]. Hasilnya dimasukkan ke PerceptionFusion yang ASLI —
 * jadi demo sekaligus menguji rantai proyeksi -> fusion -> renderer -> HUD
 * tanpa kamera / head unit.
 *
 * Skenario (berulang 30 s): jalan berbelok pelan, mobil di depan mengerem
 * (FCW), motor menyalip dari kiri, truk di lajur kanan, sesekali ego
 * keluar lajur (LDW).
 */
class DemoScenario {

    private val projector = GroundProjector()
    private val tmp = FloatArray(2)
    private var cal = Calibration()
    private val startNs = System.nanoTime()

    val egoSpeedKmh: Float
        get() = 60f + 10f * sin(t() * 0.2f)

    fun configure(calibration: Calibration) {
        cal = calibration
        projector.configure(calibration)
    }

    private fun t(): Float = ((System.nanoTime() - startNs) / 1e9f) % PERIOD_S

    fun adasResult(): AdasResult {
        val t = t()
        val half = cal.laneWidthM / 2f
        // ego bergeser lateral: keluar ke kiri di t=12..14
        val drift = if (t in 12f..14f) (t - 12f) * 0.45f else 0f
        val curve = 0.0012f * sin(t * 0.15f)
        val left = lane(-half + drift, curve)
        val right = lane(half + drift, curve)
        val ldwState = if (drift > 0.6f) 1 else 0

        // Mobil depan: jarak berosilasi, mengerem keras pada t=20..24
        val leadDist = if (t in 20f..24f) 25f - (t - 20f) * 5f else 25f + 5f * sin(t * 0.3f)
        val fcwState = when {
            leadDist < 8f -> 2
            leadDist < 12f -> 1
            else -> 0
        }
        val cars = ArrayList<CarInfo>()
        carRect(0f + drift, leadDist, 1.8f, 1.5f)?.let { r ->
            cars.add(CarInfo(leadDist, 0f, 0f, fcwState, r[2] - r[0], r[3] - r[1], r[0], r[1], 0f))
        }
        return AdasResult(
            ldw = LdwInfo(ldwState, left, right),
            fcw = FcwInfo(fcwState, cars.toTypedArray()),
            verifyResult = 1,
            processReturn = 0,
            processTimeMs = 0f,
            timestampNs = System.nanoTime()
        )
    }

    fun detections(): List<Detection> {
        val t = t()
        val half = cal.laneWidthM / 2f
        val out = ArrayList<Detection>()
        val leadDist = if (t in 20f..24f) 25f - (t - 20f) * 5f else 25f + 5f * sin(t * 0.3f)
        det(1, 0f, leadDist, 1.8f, 1.5f)?.let(out::add)
        // truk lajur kanan
        det(2, cal.laneWidthM, 40f + 8f * sin(t * 0.1f), 2.5f, 3.2f)?.let(out::add)
        // motor menyalip dari kiri (maju dari 3 m ke 30 m)
        val motoY = 3f + ((t * 4f) % 30f)
        det(4, -half - 0.8f, motoY, 0.8f, 1.4f)?.let(out::add)
        // bus jauh lajur kiri
        det(3, -cal.laneWidthM, 60f, 2.5f, 3.2f)?.let(out::add)
        return out
    }

    /** Polyline lajur (piksel frame) dari x = offset + curve*y². */
    private fun lane(offset: Float, curve: Float): LaneInfo {
        val pts = FloatArray(LANE_SAMPLES * 2)
        var j = 0
        for (k in 0 until LANE_SAMPLES) {
            val y = 4f + k * 3f
            val x = offset + curve * y * y
            if (projector.groundToPixel(x, y, tmp)) {
                pts[j++] = tmp[0]; pts[j++] = tmp[1]
            }
        }
        return LaneInfo(1, pts.copyOf(j))
    }

    /** Kotak (piksel) objek selebar w, tinggi h, berdiri di (x,y). */
    private fun carRect(x: Float, y: Float, w: Float, h: Float): FloatArray? {
        if (!projector.groundToPixel(x - w / 2f, y, tmp)) return null
        val l = tmp[0]; val b = tmp[1]
        if (!projector.groundToPixel(x + w / 2f, y, tmp)) return null
        val r = tmp[0]
        val pxPerM = (r - l) / w
        val top = b - h * pxPerM
        return floatArrayOf(l, top, r, b)
    }

    private fun det(cls: Int, x: Float, y: Float, w: Float, h: Float): Detection? {
        val r = carRect(x, y, w, h) ?: return null
        val fw = cal.frameWidth.toFloat()
        val fh = cal.frameHeight.toFloat()
        val box = BBox(
            (r[0] / fw).coerceIn(0f, 1f), (r[1] / fh).coerceIn(0f, 1f),
            (r[2] / fw).coerceIn(0f, 1f), (r[3] / fh).coerceIn(0f, 1f)
        )
        if (box.width() <= 0.002f || box.height() <= 0.002f) return null
        return Detection(cls, NAMES[cls], 0.9f, box)
    }

    companion object {
        private const val PERIOD_S = 30f
        private const val LANE_SAMPLES = 16
        private val NAMES = arrayOf(
            "person", "car", "truck", "bus", "motorcycle", "bicycle", "traffic_light", "stop_sign"
        )
    }
}
