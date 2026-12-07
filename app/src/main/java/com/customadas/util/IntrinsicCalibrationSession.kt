package com.customadas.util

import com.customadas.camera.FrameRingBuffer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Sesi kalibrasi checkerboard untuk wizard (langkah 1). Mengambil frame terbaru dari
 * ring buffer kamera (tanpa mengganggu worker ADAS) dan menjalankan OpenCV di
 * Dispatchers.Default. Mutex menjamin [CheckerboardCalibrator] dipakai satu coroutine.
 */
class IntrinsicCalibrationSession(private val ring: FrameRingBuffer, private val w: Int = 1280, private val h: Int = 720) {

    private val mutex = Mutex()
    private var frame: ByteArray? = null
    private var lastSeq = -1L

    @Volatile var calibrator = CheckerboardCalibrator()
        private set

    val viewCount: Int get() = calibrator.viewCount

    /** Ganti pola papan (menghapus view yang sudah diambil). */
    suspend fun setPattern(cols: Int, rows: Int, squareMm: Float) = mutex.withLock {
        val c = calibrator
        if (c.cols != cols || c.rows != rows || c.squareM != squareMm / 1000.0) {
            c.clear()
            calibrator = CheckerboardCalibrator(cols, rows, squareMm / 1000.0)
        }
    }

    suspend fun capture(): CheckerboardCalibrator.AddResult = withContext(Dispatchers.Default) {
        mutex.withLock {
            val buf = frame ?: ByteArray(ring.frameSize).also { frame = it }
            val seq = ring.copyLatest(buf)
            if (seq < 0 || seq == lastSeq) return@withLock CheckerboardCalibrator.AddResult.NO_FRAME
            lastSeq = seq
            calibrator.addView(buf, w, h)
        }
    }

    suspend fun calibrate(): CheckerboardCalibrator.Result? = withContext(Dispatchers.Default) {
        mutex.withLock { calibrator.calibrate() }
    }

    suspend fun clear() = mutex.withLock { calibrator.clear() }
}
