package com.customadas.camera

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FrameRingBufferTest {

    private fun frame(size: Int, v: Int) = ByteArray(size) { v.toByte() }

    @Test
    fun emptyBuffer_returnsNoSlot() {
        assertEquals(-1, FrameRingBuffer(16).acquireLatest(0))
    }

    @Test
    fun rejectsShortFrame() {
        assertFalse(FrameRingBuffer(16).write(ByteArray(8)))
    }

    @Test
    fun acquire_returnsNewestOnlyOnce() {
        val rb = FrameRingBuffer(16)
        assertTrue(rb.write(frame(16, 1)))
        assertTrue(rb.write(frame(16, 2)))
        val s = rb.acquireLatest(0)
        assertTrue(s >= 0)
        assertEquals(2, rb.buffer(s)[0].toInt())
        assertEquals(2L, rb.sequence(s))
        rb.release(s)
        assertEquals(-1, rb.acquireLatest(rb.sequence(s)))
    }

    @Test
    fun producer_neverOverwritesSlotBeingRead() {
        val rb = FrameRingBuffer(16)
        rb.write(frame(16, 7))
        val s = rb.acquireLatest(0)
        for (v in 10 until 30) rb.write(frame(16, v))
        assertEquals("slot yang sedang dibaca tidak boleh ditimpa", 7, rb.buffer(s)[0].toInt())
        rb.release(s)
        val n = rb.acquireLatest(1)
        assertEquals(29, rb.buffer(n)[0].toInt())
        assertEquals(21L, rb.written)
    }

    @Test
    fun i420Size_matchesFVision() {
        assertEquals(0x151800, FrameRingBuffer.I420_1280x720)
    }

    @Test
    fun copyLatest_copiesNewestWithoutTakingReaderSlot() {
        val rb = FrameRingBuffer(16)
        val dst = ByteArray(16)
        assertEquals(-1L, rb.copyLatest(dst))
        rb.write(frame(16, 7))
        val s = rb.acquireLatest(0)
        rb.write(frame(16, 9))
        assertEquals(2L, rb.copyLatest(dst))
        assertEquals(9, dst[15].toInt())
        // slot pembaca worker tetap utuh
        assertEquals(7, rb.buffer(s)[0].toInt())
        rb.release(s)
    }

    @Test
    fun latestSequence_andAwaitNewer() {
        val rb = FrameRingBuffer(16)
        assertEquals(0L, rb.latestSequence())
        assertFalse(rb.awaitNewer(0L, 20))              // tidak ada frame -> timeout
        rb.write(frame(16, 1))
        assertEquals(1L, rb.latestSequence())
        assertTrue(rb.awaitNewer(0L, 1))                // sudah ada -> langsung true
        assertFalse(rb.awaitNewer(1L, 20))
    }

    @Test
    fun awaitNewer_wakesOnWrite() {
        val rb = FrameRingBuffer(16)
        val writer = Thread {
            Thread.sleep(50)
            rb.write(frame(16, 3))
        }
        val t0 = System.nanoTime()
        writer.start()
        assertTrue(rb.awaitNewer(0L, 5_000))
        val waitedMs = (System.nanoTime() - t0) / 1_000_000
        assertTrue("dibangunkan oleh write, bukan timeout ($waitedMs ms)", waitedMs < 2_000)
        writer.join()
    }
}
