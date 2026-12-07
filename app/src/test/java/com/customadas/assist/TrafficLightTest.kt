package com.customadas.assist

import com.customadas.yolo.BBox
import com.customadas.yolo.Detection
import org.junit.Assert.assertEquals
import org.junit.Test

class TrafficLightTest {
    private val w = 1280
    private val h = 720

    /** Frame I420 gelap dengan kotak [x0,y0,x1,y1) (piksel) berwarna YCbCr. */
    private fun frame(x0: Int, y0: Int, x1: Int, y1: Int, yv: Int, cb: Int, cr: Int): ByteArray {
        val f = ByteArray(w * h * 3 / 2)
        for (i in 0 until w * h) f[i] = 20
        val cw = w / 2; val ch = h / 2
        for (i in 0 until cw * ch) { f[w * h + i] = 128.toByte(); f[w * h + cw * ch + i] = 128.toByte() }
        for (y in y0 until y1) for (x in x0 until x1) {
            f[y * w + x] = yv.toByte()
            val i = (y / 2) * cw + x / 2
            f[w * h + i] = cb.toByte(); f[w * h + cw * ch + i] = cr.toByte()
        }
        return f
    }

    private fun classify(f: ByteArray) =
        TrafficLightColor.classify(f, w, h, 600f / w, 200f / h, 640f / w, 300f / h)

    @Test
    fun classifiesColours() {
        // merah LED: Y 150, Cb 100…120, Cr 200
        assertEquals(TrafficLightColor.RED, classify(frame(610, 210, 630, 230, 150, 110, 200)))
        // kuning/amber: Cr tinggi, Cb rendah
        assertEquals(TrafficLightColor.YELLOW, classify(frame(610, 240, 630, 260, 180, 60, 170)))
        // hijau-kebiruan: Cr rendah, Cb ≥ 110
        assertEquals(TrafficLightColor.GREEN, classify(frame(610, 270, 630, 290, 160, 140, 80)))
        // gelap = tidak ada lampu menyala
        assertEquals(TrafficLightColor.NONE, classify(frame(610, 210, 630, 230, 60, 110, 200)))
        // putih terang (Cb, Cr netral) = bukan lampu
        assertEquals(TrafficLightColor.NONE, classify(frame(610, 210, 630, 230, 230, 128, 128)))
    }

    @Test
    fun picksLargestCentralLight() {
        fun d(cls: Int, conf: Float, l: Float, t: Float, r: Float, b: Float) =
            Detection(cls, "x", conf, BBox(l, t, r, b))
        val dets = listOf(
            d(1, 0.9f, 0.4f, 0.5f, 0.6f, 0.8f),            // mobil
            d(6, 0.8f, 0.02f, 0.1f, 0.05f, 0.2f),          // lampu di pinggir kiri → abaikan
            d(6, 0.6f, 0.45f, 0.2f, 0.47f, 0.25f),         // kecil
            d(6, 0.7f, 0.50f, 0.1f, 0.53f, 0.2f),          // terbesar di tengah
            d(6, 0.2f, 0.40f, 0.1f, 0.50f, 0.4f)           // ragu → abaikan
        )
        assertEquals(3, TrafficLightColor.pick(dets))
        assertEquals(-1, TrafficLightColor.pick(dets.take(2)))
    }

    @Test
    fun greenAfterRedWhileStopped_once() {
        val m = TrafficLightMonitor()
        var t = 0L
        fun step(c: Int, kmh: Float = 0f) = m.update(c, 0.05f, kmh, false, t).also { t += 100 }
        repeat(30) { assertEquals(TrafficLightMonitor.Alert.NONE, step(TrafficLightColor.RED)) }   // 3 s merah
        val alerts = (0 until 20).map { step(TrafficLightColor.GREEN) }
        assertEquals(1, alerts.count { it == TrafficLightMonitor.Alert.GREEN_GO })
        // masih berhenti, hijau terus → tidak diulang
        repeat(30) { assertEquals(TrafficLightMonitor.Alert.NONE, step(TrafficLightColor.GREEN)) }
    }

    @Test
    fun noGreenWithoutRedOrWhileMoving() {
        val m = TrafficLightMonitor()
        var t = 0L
        // berhenti, hanya hijau (lampu sudah hijau saat tiba) → diam
        repeat(50) { assertEquals(TrafficLightMonitor.Alert.NONE, m.update(TrafficLightColor.GREEN, 0.05f, 0f, false, t)); t += 100 }
        // melaju: merah → hijau → diam (bukan sedang berhenti)
        val m2 = TrafficLightMonitor()
        repeat(20) { m2.update(TrafficLightColor.RED, 0.05f, 40f, false, t); t += 100 }
        repeat(20) { assertEquals(TrafficLightMonitor.Alert.NONE, m2.update(TrafficLightColor.GREEN, 0.05f, 40f, false, t)); t += 100 }
    }

    @Test
    fun redFlickerIgnored() {
        // merah 300 ms saja (< STABLE_MS) saat berhenti tidak "mempersenjatai" pengumuman hijau
        val m = TrafficLightMonitor()
        var t = 0L
        repeat(25) { m.update(TrafficLightColor.NONE, 0f, 0f, false, t); t += 100 }
        repeat(3) { m.update(TrafficLightColor.RED, 0.05f, 0f, false, t); t += 100 }
        repeat(20) { assertEquals(TrafficLightMonitor.Alert.NONE, m.update(TrafficLightColor.GREEN, 0.05f, 0f, false, t)); t += 100 }
    }

    @Test
    fun redAhead_optInOnce() {
        var t = 0L
        val off = TrafficLightMonitor()
        repeat(20) { assertEquals(TrafficLightMonitor.Alert.NONE, off.update(TrafficLightColor.RED, 0.05f, 50f, false, t)); t += 100 }
        val on = TrafficLightMonitor()
        val alerts = (0 until 30).map { on.update(TrafficLightColor.RED, 0.05f, 50f, true, t).also { t += 100 } }
        assertEquals(1, alerts.count { it == TrafficLightMonitor.Alert.RED_AHEAD })
        // lampu jauh (kotak kecil) → tidak
        val far = TrafficLightMonitor()
        repeat(20) { assertEquals(TrafficLightMonitor.Alert.NONE, far.update(TrafficLightColor.RED, 0.01f, 50f, true, t)); t += 100 }
    }
}
