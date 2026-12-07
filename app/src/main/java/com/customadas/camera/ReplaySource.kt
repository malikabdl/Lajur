package com.customadas.camera

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Process
import android.os.SystemClock
import android.util.Log
import com.customadas.util.SessionLog
import java.io.File

/**
 * Sumber kamera pengganti: memutar ulang sesi rekaman (Fase 5).
 *
 * Membaca JPEG + timestamp dari folder sesi ([SessionLog]), decode -> ARGB (Bitmap dipakai ulang
 * lewat inBitmap) -> I420 1280x720 (JFIF full-range, kebalikan persis YuvImage NV21->JPEG)
 * lalu ditulis ke [FrameRingBuffer] seperti callback kamera asli. Tempo mengikuti timestamp
 * rekaman, berulang (loop). Kecepatan ego diambil dari log sesi.
 *
 * Pipeline lengkap (ADAS F-Vision, YOLO, fusi, render, peringatan) berjalan apa adanya —
 * cocok untuk membandingkan tuning / model YOLO pada rute yang sama tanpa berkendara ulang.
 * Hanya satu produsen ring buffer boleh aktif: pipeline mematikan kamera sebelum memulai replay.
 */
class ReplaySource(private val ring: FrameRingBuffer) {

    @Volatile var dir: File? = null
        private set
    @Volatile var position = 0
        private set
    @Volatile var total = 0
        private set
    @Volatile var speedKmh = 0f
        private set
    @Volatile var error = ""
        private set
    val isRunning: Boolean get() = running

    @Volatile private var running = false
    private var thread: Thread? = null
    private val argb = IntArray(W * H)
    private val i420 = ByteArray(FrameRingBuffer.I420_1280x720)

    @Synchronized
    fun start(sessionDir: File): Boolean {
        stop()
        val entries = SessionLog.readEntries(sessionDir)
        if (entries.isEmpty()) {
            error = "Sesi kosong: ${sessionDir.name}"
            return false
        }
        dir = sessionDir
        total = entries.size
        position = 0
        error = ""
        running = true
        thread = Thread({ loop(sessionDir, entries) }, "ReplaySource").apply { start() }
        Log.i(TAG, "Replay ${sessionDir.name}: ${entries.size} frame")
        return true
    }

    @Synchronized
    fun stop() {
        running = false
        thread?.interrupt()
        thread?.join(2000)
        thread = null
        dir = null
        speedKmh = 0f
    }

    private fun loop(sessionDir: File, entries: List<SessionLog.Entry>) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
        val opts = BitmapFactory.Options().apply {
            inPreferredConfig = Bitmap.Config.ARGB_8888
            inMutable = true
        }
        try {
            while (running) {
                var prevT = entries[0].epochMs
                for (i in entries.indices) {
                    if (!running) return
                    val e = entries[i]
                    val t0 = SystemClock.elapsedRealtime()
                    val bmp = BitmapFactory.decodeFile(File(sessionDir, e.file).path, opts)
                    if (bmp == null || bmp.width != W || bmp.height != H) {
                        error = "Frame ${e.file} bukan JPEG 1280x720"
                        continue
                    }
                    opts.inBitmap = bmp
                    bmp.getPixels(argb, 0, W, 0, 0, W, H)
                    argbToI420(argb, i420, W, H)
                    val gap = (e.epochMs - prevT).coerceIn(0L, 1000L)
                    prevT = e.epochMs
                    val wait = gap - (SystemClock.elapsedRealtime() - t0)
                    if (wait > 0) Thread.sleep(wait)
                    speedKmh = e.speedKmh
                    ring.write(i420)
                    position = i + 1
                }
            }
        } catch (_: InterruptedException) {
        } catch (t: Throwable) {
            error = t.toString()
            Log.e(TAG, "Replay gagal", t)
        } finally {
            running = false
        }
    }

    companion object {
        private const val TAG = "ReplaySource"
        const val W = 1280
        const val H = 720

        /**
         * ARGB_8888 -> I420 dengan matriks JFIF (full-range, sama dengan decoder JPEG):
         *   Y  = 0.299R + 0.587G + 0.114B
         *   Cb = 128 - 0.168736R - 0.331264G + 0.5B
         *   Cr = 128 + 0.5R - 0.418688G - 0.081312B
         * Kroma = rata-rata blok 2x2. Fixed-point 16 bit, tanpa alokasi.
         */
        fun argbToI420(argb: IntArray, dst: ByteArray, w: Int, h: Int) {
            val ySize = w * h
            val uOff = ySize
            val vOff = ySize + ySize / 4
            for (y in 0 until h) {
                val row = y * w
                for (x in 0 until w) {
                    val c = argb[row + x]
                    val r = (c shr 16) and 0xFF; val g = (c shr 8) and 0xFF; val b = c and 0xFF
                    dst[row + x] = ((19595 * r + 38470 * g + 7471 * b + 32768) shr 16).toByte()
                }
            }
            val cw = w / 2
            for (cy in 0 until h / 2) {
                for (cx in 0 until cw) {
                    var r = 0; var g = 0; var b = 0
                    val p0 = (2 * cy) * w + 2 * cx
                    for (k in 0..3) {
                        val c = argb[p0 + (k shr 1) * w + (k and 1)]
                        r += (c shr 16) and 0xFF; g += (c shr 8) and 0xFF; b += c and 0xFF
                    }
                    // jumlah 4 piksel -> bagi 4 digabung ke shift (16 + 2)
                    val u = (-11059 * r - 21709 * g + 32768 * b + (128 shl 18) + (1 shl 17)) shr 18
                    val v = (32768 * r - 27439 * g - 5329 * b + (128 shl 18) + (1 shl 17)) shr 18
                    dst[uOff + cy * cw + cx] = u.coerceIn(0, 255).toByte()
                    dst[vOff + cy * cw + cx] = v.coerceIn(0, 255).toByte()
                }
            }
        }
    }
}
