package com.customadas.util

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.Environment
import android.os.Process
import android.os.SystemClock
import android.os.StatFs
import android.util.Log
import com.customadas.camera.FrameRingBuffer
import com.customadas.fusion.WorldState
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * Perekam dataset dashcam (Fase 3) untuk fine-tune YOLO jalan Indonesia.
 *
 * Thread sendiri (prioritas background) — BUKAN hot path: tiap [intervalMs] mengambil
 * salinan frame terbaru dari ring buffer (copyLatest, tidak mengganggu worker ADAS),
 * mengubah I420 -> NV21 (buffer pre-allocated), lalu JPEG kualitas 92 ke:
 *   /sdcard/CustomAdas/dataset/<yyyyMMdd>/<HHmmss_SSS>.jpg  (+ meta.csv per hari)
 * meta.csv: file, epochMs, kecepatan, ldw, fcw, jumlah objek — membantu memilih frame
 * menarik (peringatan, kemacetan) saat melabeli.
 *
 * Hanya merekam saat kecepatan >= [minSpeedKmh] (hindari ribuan frame parkir) dan
 * berhenti sendiri bila ruang kosong < [MIN_FREE_BYTES].
 */
class DatasetRecorder(
    private val ring: FrameRingBuffer,
    private val speed: SpeedProvider,
    private val world: AtomicReference<WorldState>,
    private val rootDir: File = defaultRoot()
) {
    @Volatile var enabled = false
    @Volatile var intervalMs = 2000L
    @Volatile var minSpeedKmh = 10f
    /** v1.2: simpan juga frame "sulit" (motor padat / deteksi ragu / FCW waspada) di antara interval, maks 1 per 2 s. */
    @Volatile var smart = true
    @Volatile var hardCount = 0
        private set
    private var lastSaveMs = 0L

    @Volatile var savedCount = 0
        private set
    @Volatile var lastError = ""
        private set
    val directory: File get() = rootDir

    @Volatile private var running = false
    private var thread: Thread? = null
    private val frame = ByteArray(FrameRingBuffer.I420_1280x720)
    private val nv21 = ByteArray(FrameRingBuffer.I420_1280x720)
    private var lastSeq = -1L

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "DatasetRecorder").apply { start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread?.join(1000)
        thread = null
    }

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        while (running) {
            try {
                Thread.sleep(if (smart) SMART_POLL_MS else intervalMs.coerceIn(250L, 60_000L))
            } catch (_: InterruptedException) {
                break
            }
            if (!enabled || speed.currentKmh < minSpeedKmh) continue
            val now = SystemClock.elapsedRealtime()
            val hard = smart && isHard(world.get())
            val due = now - lastSaveMs >= intervalMs.coerceIn(250L, 60_000L)
            if (!due && !(hard && now - lastSaveMs >= SMART_MIN_GAP_MS)) continue
            try {
                if (captureOnce(if (hard && !due) "_h" else "")) { lastSaveMs = now; if (hard && !due) hardCount++ }
            } catch (t: Throwable) {
                lastError = t.toString()
                Log.w(TAG, "Gagal merekam: $t")
            }
        }
    }

    /** @param suffix "_h" = frame sulit (mode pintar). @return true bila tersimpan. */
    private fun captureOnce(suffix: String): Boolean {
        val seq = ring.copyLatest(frame)
        if (seq < 0 || seq == lastSeq) return false
        lastSeq = seq
        if (freeBytes() < MIN_FREE_BYTES) {
            enabled = false
            lastError = tr("Storage < 500 MB — recording stopped", "Ruang penyimpanan < 500 MB — rekam dihentikan")
            Log.w(TAG, lastError)
            return false
        }
        val now = System.currentTimeMillis()
        val date = Date(now)
        val dayDir = File(rootDir, SimpleDateFormat("yyyyMMdd", Locale.US).format(date))
        if (!dayDir.exists() && !dayDir.mkdirs()) {
            lastError = tr("Can't create $dayDir (storage permission?)", "Tidak bisa membuat $dayDir (izin penyimpanan?)")
            return false
        }
        val name = SimpleDateFormat("HHmmss_SSS", Locale.US).format(date) + suffix + ".jpg"
        i420ToNv21(frame, nv21, W, H)
        BufferedOutputStream(FileOutputStream(File(dayDir, name)), 256 * 1024).use { out ->
            YuvImage(nv21, ImageFormat.NV21, W, H, null).compressToJpeg(Rect(0, 0, W, H), JPEG_QUALITY, out)
        }
        val w = world.get()
        val meta = File(dayDir, "meta.csv")
        val header = !meta.exists()
        FileOutputStream(meta, true).bufferedWriter().use { wr ->
            if (header) wr.write("file,epoch_ms,speed_kmh,ldw,fcw,objects\n")
            wr.write(String.format(Locale.US, "%s,%d,%.1f,%d,%d,%d\n",
                name, now, speed.currentKmh, w.ldwAlertState, w.fcwAlertState, w.objects.size))
        }
        savedCount++
        lastError = ""
        return true
    }

    private fun freeBytes(): Long = try {
        rootDir.mkdirs()
        StatFs(rootDir.path).availableBytes
    } catch (_: Exception) {
        Long.MAX_VALUE
    }

    companion object {
        private const val TAG = "DatasetRecorder"
        private const val W = 1280
        private const val H = 720
        private const val JPEG_QUALITY = 92
        private const val MIN_FREE_BYTES = 500L * 1024 * 1024
        private const val SMART_POLL_MS = 500L
        private const val SMART_MIN_GAP_MS = 2000L

        /** Frame sulit untuk fine-tune Indonesia: ≥ 3 motor, deteksi YOLO ragu (0,25–0,5), atau FCW waspada. */
        fun isHard(w: WorldState): Boolean {
            if (w.fcwAlertState == 1) return true
            var moto = 0
            for (o in w.objects) {
                if (o.classId == 4) moto++
                if (o.source != 1 && o.confidence in 0.25f..0.5f) return true
            }
            return moto >= 3
        }

        @Suppress("DEPRECATION") // targetSdk 29 + requestLegacyExternalStorage
        fun defaultRoot(): File = File(Environment.getExternalStorageDirectory(), "CustomAdas/dataset")

        /** I420 (Y, U, V planar) -> NV21 (Y, lalu VU interleaved). Tanpa alokasi. */
        fun i420ToNv21(src: ByteArray, dst: ByteArray, w: Int, h: Int) {
            val ySize = w * h
            val q = ySize / 4
            System.arraycopy(src, 0, dst, 0, ySize)
            var o = ySize
            for (i in 0 until q) {
                dst[o++] = src[ySize + q + i]   // V
                dst[o++] = src[ySize + i]       // U
            }
        }
    }
}
