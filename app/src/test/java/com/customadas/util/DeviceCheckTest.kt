package com.customadas.util

import com.customadas.util.DeviceCheck.Level
import com.customadas.util.Mp4ClipEncoder.CF_FLEXIBLE
import com.customadas.util.Mp4ClipEncoder.CF_PLANAR
import com.customadas.util.Mp4ClipEncoder.CF_SEMI_PLANAR
import com.customadas.util.Mp4ClipEncoder.EncoderChoice
import com.customadas.util.Mp4ClipEncoder.EncoderInfo
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ByteBuffer

class DeviceCheckTest {

    // ---- pemilihan encoder (v1.20.4) ----

    @Test
    fun `hardware encoder offering only Flexible beats software NV12`() {
        val list = listOf(
            EncoderInfo("c2.android.avc.encoder", false, intArrayOf(CF_SEMI_PLANAR, CF_FLEXIBLE)),
            EncoderInfo("c2.unisoc.avc.encoder", true, intArrayOf(CF_FLEXIBLE, 0x7F000789))
        )
        assertEquals(EncoderChoice("c2.unisoc.avc.encoder", CF_FLEXIBLE, true), Mp4ClipEncoder.chooseEncoder(list))
    }

    @Test
    fun `hardware prefers NV12 then I420 then Flexible`() {
        val hw = EncoderInfo("omx.vendor.avc", true, intArrayOf(CF_FLEXIBLE, CF_PLANAR, CF_SEMI_PLANAR))
        assertEquals(CF_SEMI_PLANAR, Mp4ClipEncoder.chooseEncoder(listOf(hw))!!.colorFormat)
        val hw2 = EncoderInfo("omx.vendor.avc", true, intArrayOf(CF_FLEXIBLE, CF_PLANAR))
        assertEquals(CF_PLANAR, Mp4ClipEncoder.chooseEncoder(listOf(hw2))!!.colorFormat)
    }

    @Test
    fun `software fallback and none`() {
        val sw = EncoderInfo("OMX.google.h264.encoder", false, intArrayOf(CF_PLANAR))
        assertEquals(EncoderChoice("OMX.google.h264.encoder", CF_PLANAR, false), Mp4ClipEncoder.chooseEncoder(listOf(sw)))
        assertNull(Mp4ClipEncoder.chooseEncoder(listOf(EncoderInfo("x", true, intArrayOf(0x7F000789)))))
        assertNull(Mp4ClipEncoder.chooseEncoder(emptyList()))
        assertTrue(Mp4ClipEncoder.isSoftwareName("c2.android.avc.encoder"))
        assertTrue(!Mp4ClipEncoder.isSoftwareName("c2.unisoc.avc.encoder"))
    }

    // ---- salin bidang ke Image Flexible ----

    @Test
    fun `copyPlane packed and padded rows`() {
        val src = ByteArray(6) { (it + 1).toByte() }          // 3×2
        val packed = ByteBuffer.allocate(6)
        Mp4ClipEncoder.copyPlane(src, 0, 3, 2, packed, 3, 1)
        assertArrayEquals(src, packed.array())
        val padded = ByteBuffer.allocate(8)                    // rowStride 4
        Mp4ClipEncoder.copyPlane(src, 0, 3, 2, padded, 4, 1)
        assertArrayEquals(byteArrayOf(1, 2, 3, 0, 4, 5, 6, 0), padded.array())
        assertEquals(0, padded.position())
    }

    @Test
    fun `copyPlane interleaved NV12 chroma`() {
        // U dan V berbagi satu memori berselang: U di offset 0, V di offset 1, pixelStride 2
        val mem = ByteArray(8)
        val u = ByteBuffer.wrap(mem, 0, 7).slice()
        val v = ByteBuffer.wrap(mem, 1, 7).slice()
        val i420 = byteArrayOf(10, 11, 12, 13, 20, 21, 22, 23)  // U 2×2 lalu V 2×2
        Mp4ClipEncoder.copyPlane(i420, 0, 2, 2, u, 4, 2)
        Mp4ClipEncoder.copyPlane(i420, 4, 2, 2, v, 4, 2)
        assertArrayEquals(byteArrayOf(10, 20, 11, 21, 12, 22, 13, 23), mem)
    }

    // ---- PID OBD yang didukung ----

    @Test
    fun `parseSupportedPids reads the bitmap`() {
        // BE 1F B8 13: contoh umum (01,03-07, 0C-10, 11,13,14,15, 1C,1F,20)
        val pids = Elm327.parseSupportedPids("41 00 BE 1F B8 13\r\r>", 0)!!
        assertArrayEquals(intArrayOf(0x01, 0x03, 0x04, 0x05, 0x06, 0x07, 0x0C, 0x0D, 0x0E, 0x0F, 0x10,
            0x11, 0x13, 0x14, 0x15, 0x1C, 0x1F, 0x20), pids)
        assertTrue(0x02 !in pids)
        val next = Elm327.parseSupportedPids("7E8 06 41 20 80 00 00 00", 0x20)!!
        assertArrayEquals(intArrayOf(0x21), next)
        assertNull(Elm327.parseSupportedPids("NO DATA", 0))
    }

    // ---- penilaian ----

    @Test
    fun `encoder levels`() {
        val hw = EncoderChoice("c2.unisoc.avc.encoder", CF_FLEXIBLE, true)
        assertEquals(Level.OK, DeviceCheck.encoder(hw, Mp4ClipEncoder.BenchResult(true, 12f, hw), false).level)
        assertEquals(Level.WARN, DeviceCheck.encoder(hw, Mp4ClipEncoder.BenchResult(true, 50f, hw), false).level)
        assertEquals(Level.FAIL, DeviceCheck.encoder(hw, Mp4ClipEncoder.BenchResult(true, 80f, hw), false).level)
        // encoder sedang dipakai dashcam → bukan galat
        assertEquals(Level.OK, DeviceCheck.encoder(hw, Mp4ClipEncoder.BenchResult(false, Float.NaN, hw, "open"), true).level)
        val sw = EncoderChoice("c2.android.avc.encoder", CF_PLANAR, false)
        assertEquals(Level.WARN, DeviceCheck.encoder(sw, Mp4ClipEncoder.BenchResult(true, 20f, sw), false).level)
        assertEquals(Level.FAIL, DeviceCheck.encoder(null, null, false).level)
        assertTrue(DeviceCheck.encoder(hw, Mp4ClipEncoder.BenchResult(true, 12f, hw), false).detail.contains("Flexible"))
    }

    @Test
    fun `fps levels`() {
        assertEquals(Level.OK, DeviceCheck.fps("cam", 14.6f, 12f, 8f, false).level)
        assertEquals(Level.WARN, DeviceCheck.fps("cam", 10f, 12f, 8f, false).level)
        assertEquals(Level.FAIL, DeviceCheck.fps("cam", 4f, 12f, 8f, false).level)
        assertEquals(Level.FAIL, DeviceCheck.fps("cam", 0f, 12f, 8f, false).level)
        assertEquals(Level.INFO, DeviceCheck.fps("cam", 30f, 12f, 8f, true).level)
        assertEquals(Level.INFO, DeviceCheck.fps("yolo", 0f, 4f, 2f, false, off = true).level)
        assertEquals(5f, DeviceCheck.mean(floatArrayOf(4f, Float.NaN, 6f), 3), 1e-6f)
        assertTrue(DeviceCheck.mean(floatArrayOf(Float.NaN), 1).isNaN())
    }

    @Test
    fun `obd storage thermal license`() {
        assertEquals(Level.INFO, DeviceCheck.obd(false, "OFF", null).level)
        assertEquals(Level.WARN, DeviceCheck.obd(true, "CONNECTING", null).level)
        assertEquals(Level.WARN, DeviceCheck.obd(true, "CONNECTED", null).level)
        assertEquals(Level.OK, DeviceCheck.obd(true, "CONNECTED", intArrayOf(0x05, 0x0C, 0x0D)).level)
        assertEquals(Level.WARN, DeviceCheck.obd(true, "CONNECTED", intArrayOf(0x05)).level)
        assertEquals("05 0C 0D", DeviceCheck.pidList(intArrayOf(5, 12, 13)))

        assertEquals(Level.FAIL, DeviceCheck.storage(100L * 1024 * 1024).level)
        assertEquals(Level.WARN, DeviceCheck.storage(1L * 1024 * 1024 * 1024).level)
        assertEquals(Level.OK, DeviceCheck.storage(8L * 1024 * 1024 * 1024).level)

        assertEquals(Level.OK, DeviceCheck.thermal(50f, "NORMAL").level)
        assertEquals(Level.WARN, DeviceCheck.thermal(58f, "WARM").level)
        assertEquals(Level.FAIL, DeviceCheck.thermal(70f, "HOT").level)

        assertEquals(Level.OK, DeviceCheck.license(true, 1).level)
        assertEquals(Level.FAIL, DeviceCheck.license(true, 0).level)
        assertEquals(Level.INFO, DeviceCheck.license(false, 0).level)
    }

    @Test
    fun `report text has every item and no worst-case surprises`() {
        val r = DeviceCheck.Report(0L, listOf(
            DeviceCheck.Item("A", Level.OK, "fine"),
            DeviceCheck.Item("B", Level.WARN, "check me")
        ), listOf("extra line"), null)
        assertEquals(Level.WARN, r.worst)
        val t = DeviceCheck.toText(r, "1.20.4", "2026-12-12 10:00:00")
        assertTrue(t.contains("[OK] A: fine"))
        assertTrue(t.contains("[CHECK] B: check me"))
        assertTrue(t.contains("extra line"))
    }
}
