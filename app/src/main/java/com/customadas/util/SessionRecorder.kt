package com.customadas.util

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.util.Log
import com.customadas.camera.FrameRingBuffer
import com.customadas.fusion.WorldState
import java.io.BufferedOutputStream
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * Perekam sesi berkendara (Fase 5): frame JPEG + hasil pipeline per frame.
 *
 *   /sdcard/CustomAdas/sessions/<yyyyMMdd_HHmmss>/000001.jpg ...
 *   /sdcard/CustomAdas/sessions/<yyyyMMdd_HHmmss>/results.jsonl   (format: [SessionLog])
 *
 * Kegunaan: (1) diputar ulang sebagai sumber kamera di app (ReplaySource) untuk menguji
 * tuning tanpa harus berkendara lagi, (2) dianalisis di PC (scripts/session_view.py -> MP4 beranotasi).
 * Thread background, tidak menyentuh hot path (copyLatest). ±1 MB/s pada 10 fps — dihentikan
 * otomatis bila ruang < [MIN_FREE_BYTES] atau mencapai [MAX_FRAMES].
 */
class SessionRecorder(
    private val ring: FrameRingBuffer,
    private val speed: () -> Float,
    private val world: AtomicReference<WorldState>,
    private val rootDir: File = defaultRoot()
) {
    @Volatile var intervalMs = 100L
    @Volatile var frames = 0
        private set
    @Volatile var lastError = ""
        private set
    @Volatile var currentDir: File? = null
        private set
    val isRecording: Boolean get() = running

    @Volatile private var running = false
    private var thread: Thread? = null
    private val frame = ByteArray(FrameRingBuffer.I420_1280x720)
    private val nv21 = ByteArray(FrameRingBuffer.I420_1280x720)
    private val line = StringBuilder(4096)

    @Synchronized
    fun start(): Boolean {
        if (running) return true
        val dir = File(rootDir, SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()))
        if (!dir.mkdirs() && !dir.isDirectory) {
            lastError = tr("Can't create $dir (storage permission?)", "Tidak bisa membuat $dir (izin penyimpanan?)")
            return false
        }
        currentDir = dir
        frames = 0
        lastError = ""
        running = true
        thread = Thread({ loop(dir) }, "SessionRecorder").apply { start() }
        return true
    }

    @Synchronized
    fun stop() {
        running = false
        thread?.interrupt()
        thread?.join(2000)
        thread = null
    }

    private fun loop(dir: File) {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        var writer: BufferedWriter? = null
        var lastSeq = -1L
        try {
            writer = FileOutputStream(File(dir, SessionLog.RESULTS_FILE), true).bufferedWriter()
            while (running) {
                val t0 = System.currentTimeMillis()
                val seq = ring.copyLatest(frame)
                if (seq >= 0 && seq != lastSeq) {
                    lastSeq = seq
                    if (frames % 50 == 0 && freeBytes(dir) < MIN_FREE_BYTES) {
                        lastError = tr("Storage < 500 MB — session recording stopped", "Ruang < 500 MB — rekam sesi dihentikan")
                        break
                    }
                    val name = String.format(Locale.US, "%06d.jpg", frames + 1)
                    DatasetRecorder.i420ToNv21(frame, nv21, W, H)
                    BufferedOutputStream(FileOutputStream(File(dir, name)), 256 * 1024).use { out ->
                        YuvImage(nv21, ImageFormat.NV21, W, H, null).compressToJpeg(Rect(0, 0, W, H), JPEG_QUALITY, out)
                    }
                    line.setLength(0)
                    SessionLog.appendResult(line, name, t0, speed(), world.get()).append('\n')
                    writer.write(line.toString())
                    frames++
                    if (frames % 20 == 0) writer.flush()
                    if (frames >= MAX_FRAMES) {
                        lastError = tr("Limit of $MAX_FRAMES frames reached", "Batas $MAX_FRAMES frame tercapai")
                        break
                    }
                }
                val wait = intervalMs.coerceIn(50L, 5000L) - (System.currentTimeMillis() - t0)
                if (wait > 0) Thread.sleep(wait)
            }
        } catch (_: InterruptedException) {
        } catch (t: Throwable) {
            lastError = t.toString()
            Log.w(TAG, "Rekam sesi gagal: $t")
        } finally {
            try { writer?.close() } catch (_: Exception) {}
            running = false
            Log.i(TAG, "Sesi selesai: $dir ($frames frame)")
        }
    }

    private fun freeBytes(dir: File): Long = try {
        StatFs(dir.path).availableBytes
    } catch (_: Exception) {
        Long.MAX_VALUE
    }

    companion object {
        private const val TAG = "SessionRecorder"
        private const val W = 1280
        private const val H = 720
        private const val JPEG_QUALITY = 85
        private const val MIN_FREE_BYTES = 500L * 1024 * 1024
        /** ±30 menit pada 10 fps. */
        const val MAX_FRAMES = 18_000

        @Suppress("DEPRECATION")
        fun defaultRoot(): File = File(Environment.getExternalStorageDirectory(), "CustomAdas/sessions")

        /** Daftar folder sesi (terbaru dulu). */
        fun listSessions(root: File = defaultRoot()): List<File> =
            root.listFiles { f -> f.isDirectory }?.sortedByDescending { it.name } ?: emptyList()
    }
}
