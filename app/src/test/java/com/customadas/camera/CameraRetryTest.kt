package com.customadas.camera

import org.junit.Assert.assertEquals
import org.junit.Test

class CameraRetryTest {
    @Test
    fun openFailures_backOffUpToMax() {
        val r = CameraRetry()
        assertEquals(3_000L, r.delayMs())
        val seen = (1..6).map { r.onAttempt(streaming = false, openFailed = true); r.delayMs() }
        assertEquals(listOf(6_000L, 12_000L, 24_000L, 30_000L, 30_000L, 30_000L), seen)
    }

    @Test
    fun streaming_resetsDelay() {
        val r = CameraRetry()
        repeat(4) { r.onAttempt(streaming = false, openFailed = true) }
        r.onAttempt(streaming = true, openFailed = false)
        assertEquals(0, r.failures)
        assertEquals(3_000L, r.delayMs())
    }

    @Test
    fun notFoundOrPermission_keepsBaseDelay() {
        val r = CameraRetry()
        repeat(5) { r.onAttempt(streaming = false, openFailed = false) }
        assertEquals(3_000L, r.delayMs())
    }

    @Test
    fun manyFailures_noOverflow() {
        val r = CameraRetry()
        repeat(200) { r.onAttempt(streaming = false, openFailed = true) }
        assertEquals(30_000L, r.delayMs())
    }
}
