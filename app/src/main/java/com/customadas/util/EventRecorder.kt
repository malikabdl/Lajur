package com.customadas.util

import android.graphics.ImageFormat
import android.graphics.Rect
import android.graphics.YuvImage
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.SystemClock
import android.util.Log
import com.customadas.assist.EventRetention
import com.customadas.camera.FrameRingBuffer
import com.customadas.fusion.WorldState
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/**
 * Rekam kejadian otomatis (v1.2). Thread latar menyimpan pra-buffer melingkar [PRE_S] s × [FPS] fps JPEG di memori;
 * [trigger] menulis pra-buffer + [POST_S] s berikutnya ke `/sdcard/CustomAdas/events/<tgl_jam>_<alasan>/` dengan
 * format sesi (`NNNNNN.jpg` + `results.jsonl`) → bisa diputar di Replay & `scripts/session_view.py`.
 * Pemicu baru selama merekam memperpanjang perekaman (total pasca-pemicu maks [POST_MAX_S] s).
 * Bukan hot path: menyalin frame terbaru 4×/s (sama seperti SessionRecorder).
 */
class EventRecorder(
    private val ring: FrameRingBuffer,
    private val speed: () -> Float,
    private val world: AtomicReference<WorldState>,
    /** true = jeda pra-buffer (termal HOT/CRITICAL, replay). */
    private val paused: () -> Boolean,
    private val isDark: () -> Boolean = { false },
    private val rootDir: File = defaultRoot(),
    /** v1.21: aturan FCW pipeline — alasan & objek penyebab ikut ditulis ke results.jsonl. */
    private val fcwCause: () -> com.customadas.fusion.FcwRule? = { null }
) {
    @Volatile var enabled = true
    @Volatile var keep = 100
    @Volatile var nightBoost = true
    @Volatile var recording = false
        private set
    @Volatile var savedEvents = 0
        private set
    @Volatile var lastError = ""
        private set
    @Volatile var lastDir: File? = null
        private set

    private class JpegBuf : ByteArrayOutputStream(160 * 1024) { fun bytes(): ByteArray = buf }

    private class Slot {
        val jpeg = JpegBuf()
        var epochMs = 0L
        var speedKmh = 0f
        var world: WorldState? = null
        var fcwReason = 0
        var fcwObj = -1
    }

    private val slots = Array(PRE_S * FPS) { Slot() }
    private var head = 0
    private var filled = 0
    private val frame = ByteArray(FrameRingBuffer.I420_1280x720)
    private val nv21 = ByteArray(FrameRingBuffer.I420_1280x720)
    private val rect = Rect(0, 0, W, H)
    private val line = StringBuilder(4096)

    @Volatile private var running = false
    private var thread: Thread? = null
    @Volatile private var pendingReason: String? = null
    @Volatile private var postEndMs = 0L
    private var postStartMs = 0L

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "EventRecorder").apply { start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread?.join(1500)
        thread = null
    }

    /** Thread apa saja. @param reason tag folder ("fcw", "rem", "manual"). */
    fun trigger(reason: String) {
        if (!enabled || !running) return
        val now = SystemClock.elapsedRealtime()
        if (recording) {
            postEndMs = minOf(now + POST_S * 1000L, postStartMs + POST_MAX_S * 1000L)
        } else pendingReason = reason
    }

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        var lastSeq = -1L
        try {
            while (running) {
                val t0 = SystemClock.elapsedRealtime()
                val reason = pendingReason
                if (reason != null && !recording) {
                    pendingReason = null
                    beginEvent(reason, t0)
                }
                if (enabled && (recording || !paused())) {
                    val seq = ring.copyLatest(frame)
                    if (seq >= 0 && seq != lastSeq) {
                        lastSeq = seq
                        val s = slots[head]
                        encode(s)
                        if (recording) writeFrame(s)
                        head = (head + 1) % slots.size
                        if (filled < slots.size) filled++
                    }
                }
                if (recording && t0 >= postEndMs) endEvent()
                val wait = PERIOD_MS - (SystemClock.elapsedRealtime() - t0)
                if (wait > 0) Thread.sleep(wait)
            }
        } catch (_: InterruptedException) {
        } catch (t: Throwable) {
            lastError = t.toString()
            Log.w(TAG, "Rekam kejadian gagal: $t")
        } finally {
            if (recording) endEvent()
        }
    }

    private fun encode(s: Slot) {
        if (nightBoost && isDark()) NightBoostLut.applyToYPlane(frame, W * H)
        DatasetRecorder.i420ToNv21(frame, nv21, W, H)
        s.jpeg.reset()
        YuvImage(nv21, ImageFormat.NV21, W, H, null).compressToJpeg(rect, JPEG_QUALITY, s.jpeg)
        s.epochMs = System.currentTimeMillis()
        s.speedKmh = speed()
        s.world = world.get()
        val r = fcwCause()
        s.fcwReason = r?.reason ?: 0
        s.fcwObj = r?.objectId ?: -1
    }

    // ---- penulisan (hanya thread EventRecorder) ----
    private var dir: File? = null
    private var writer: java.io.BufferedWriter? = null
    private var frames = 0

    private fun beginEvent(reason: String, nowMs: Long) {
        if (freeBytes() < MIN_FREE_BYTES) { lastError = tr("Storage < 500 MB — event not saved", "Ruang < 500 MB — kejadian tidak disimpan"); return }
        val name = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + "_" + reason
        val d = File(rootDir, name)
        if (!d.mkdirs()) { lastError = tr("Can't create $d (storage permission?)", "Tidak bisa membuat $d (izin penyimpanan?)"); return }
        // v1.20.6: nomor urut bersama loop dashcam → urutan galeri tidak bergantung jam head unit
        try { File(d, DashcamRetention.SEQ_FILE).writeText(ClipSeq.take(eventRoot = rootDir).toString()) }
        catch (e: Exception) { Log.w(TAG, "seq kejadian gagal: $e") }
        dir = d; frames = 0
        writer = FileOutputStream(File(d, SessionLog.RESULTS_FILE)).bufferedWriter()
        recording = true
        postStartMs = nowMs
        postEndMs = nowMs + POST_S * 1000L
        // pra-buffer: tertua → terbaru
        for (k in 0 until filled) writeFrame(slots[(head - filled + k + slots.size) % slots.size])
        Log.i(TAG, "Kejadian $name: pra-buffer $filled frame")
    }

    private fun writeFrame(s: Slot) {
        val d = dir ?: return
        val w = s.world ?: return
        frames++
        val name = String.format(Locale.US, "%06d.jpg", frames)
        FileOutputStream(File(d, name)).use { it.write(s.jpeg.bytes(), 0, s.jpeg.size()) }
        line.setLength(0)
        SessionLog.appendResult(line, name, s.epochMs, s.speedKmh, w, s.fcwReason, s.fcwObj).append('\n')
        writer?.write(line.toString())
    }

    private fun endEvent() {
        try { writer?.close() } catch (_: Exception) {}
        writer = null
        recording = false
        val d = dir
        dir = null
        if (frames == 0) {                       // DEMO / kamera mati: tidak ada gambar → jangan tinggalkan folder kosong
            d?.deleteRecursively()
            Log.i(TAG, "Kejadian tanpa frame dibuang: $d")
            return
        }
        lastDir = d
        savedEvents++
        Log.i(TAG, "Kejadian selesai: $lastDir ($frames frame)")
        // v1.20: langsung kemas kejadian ke clip.mp4 (H.264) di thread latar agar langsung bisa diputar di Galeri Lajur
        if (d != null) {
            try {
                val ok = Mp4ClipEncoder.encodeJpegDirToMp4(d, File(d, Mp4ClipEncoder.EVENT_CLIP_NAME), FPS)
                Log.i(TAG, "Kejadian MP4 ${d.name}: ${if (ok) "ok" else "skip"}")
            } catch (e: Exception) {
                Log.w(TAG, "encode MP4 kejadian gagal: $e")
            }
        }
        try {
            val names = rootDir.list()?.toList() ?: emptyList()
            val locked = names.filter { File(File(rootDir, it), DashcamRecorder.LOCK_MARKER).exists() }.toSet()
            for (n in EventRetention.toDelete(names, keep, locked)) File(rootDir, n).deleteRecursively()
        } catch (e: Exception) { Log.w(TAG, "retensi gagal: $e") }
    }

    private fun freeBytes(): Long = try {
        rootDir.mkdirs()
        StatFs(rootDir.path).availableBytes
    } catch (_: Exception) {
        Long.MAX_VALUE
    }

    companion object {
        private const val TAG = "EventRecorder"
        private const val W = 1280
        private const val H = 720
        private const val JPEG_QUALITY = 70
        const val FPS = 4
        const val PRE_S = 10
        const val POST_S = 10
        const val POST_MAX_S = 30
        private const val PERIOD_MS = 1000L / FPS
        private const val MIN_FREE_BYTES = 500L * 1024 * 1024

        @Suppress("DEPRECATION") // targetSdk 29 + requestLegacyExternalStorage
        fun defaultRoot(): File = File(Environment.getExternalStorageDirectory(), "CustomAdas/events")
    }
}
