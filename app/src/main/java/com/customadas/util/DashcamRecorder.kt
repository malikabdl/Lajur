package com.customadas.util

import android.content.Context
import android.media.MediaScannerConnection
import android.os.Environment
import android.os.Process
import android.os.StatFs
import android.os.SystemClock
import android.util.Log
import com.customadas.camera.FrameRingBuffer
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v1.20: Logika kuota penyimpanan loop dashcam (murni, diuji JVM).
 * Menghapus klip `.mp4` paling tua sampai total ukuran ≤ `maxBytes - reserveBytes`.
 */
object DashcamRetention {
    data class ClipEntry(val name: String, val bytes: Long)

    fun toDelete(entries: List<ClipEntry>, maxBytes: Long, reserveBytes: Long = 32L * 1024 * 1024): List<String> {
        if (entries.size <= 1) return emptyList()
        val limit = (maxBytes - reserveBytes).coerceAtLeast(0L)
        val sorted = entries.sortedBy { it.name }
        var total = sorted.sumOf { it.bytes }
        val out = ArrayList<String>()
        // Sisakan minimal 1 klip terbaru
        for (i in 0 until sorted.size - 1) {
            if (total <= limit) break
            out.add(sorted[i].name)
            total -= sorted[i].bytes
        }
        return out
    }

    fun formatSize(bytes: Long): String = when {
        bytes >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%.2f GB", bytes / (1024.0 * 1024.0 * 1024.0))
        bytes >= 1024L * 1024 -> String.format(Locale.US, "%.1f MB", bytes / (1024.0 * 1024.0))
        bytes >= 1024L -> String.format(Locale.US, "%.0f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

/** Item video di galeri dalam aplikasi Lajur (loop dashcam maupun kejadian). */
data class DashcamClip(
    val id: String,
    val title: String,
    val subtitle: String,
    val isEvent: Boolean,
    val mp4File: File?,
    val dirFile: File,
    val sizeBytes: Long,
    val modifiedMs: Long,
    val tag: String = ""
)

/**
 * v1.20: Perekam Dashcam Loop MP4 (klip 1 menit berputar otomatis, kuota bawaan maks 5 GB).
 *
 * Menyimpan ke `/sdcard/CustomAdas/dashcam/yyyyMMdd_HHmmss.mp4` menggunakan hardware H.264
 * ([Mp4ClipEncoder]). Berjalan di thread latar berprioritas rendah (`THREAD_PRIORITY_BACKGROUND`),
 * otomatis jeda saat mode DEMO, Replay, kamera mati, atau suhu head unit `HOT`/`CRITICAL` (> 65 °C).
 */
class DashcamRecorder(
    private val ring: FrameRingBuffer,
    private val paused: () -> Boolean,
    private val isDark: () -> Boolean = { false },
    private val rootDir: File = defaultRoot()
) {
    @Volatile var enabled = true
    @Volatile var maxGb = DEFAULT_MAX_GB
    @Volatile var nightBoost = true
    @Volatile var recording = false
        private set
    @Volatile var clipsSaved = 0
        private set
    @Volatile var lastError = ""
        private set

    private val frame = ByteArray(FrameRingBuffer.I420_1280x720)
    @Volatile private var running = false
    private var thread: Thread? = null

    fun start() {
        if (running) return
        running = true
        thread = Thread({ loop() }, "DashcamRecorder").apply { start() }
    }

    fun stop() {
        running = false
        thread?.interrupt()
        thread?.join(2500)
        thread = null
        recording = false
    }

    private fun loop() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
        cleanTempFiles()
        var session: Mp4ClipEncoder.Session? = null
        var segStartMs = 0L
        var lastSeq = -1L

        fun closeSegment() {
            val s = session ?: return
            session = null
            recording = false
            if (s.finish()) {
                clipsSaved++
                enforceQuota()
            }
        }

        try {
            while (running) {
                val t0 = SystemClock.elapsedRealtime()
                if (!enabled || paused()) {
                    closeSegment()
                    Thread.sleep(500L)
                    continue
                }
                val seq = ring.copyLatest(frame)
                if (seq < 0 || seq == lastSeq) {
                    if (session != null && t0 - segStartMs >= SEGMENT_MS) closeSegment()
                    Thread.sleep(PERIOD_MS)
                    continue
                }
                lastSeq = seq

                if (session == null) {
                    enforceQuota()
                    if (freeBytes() < MIN_FREE_BYTES) {
                        lastError = tr("Storage < 500 MB — loop recording paused", "Ruang < 500 MB — rekam loop dijeda")
                        Thread.sleep(2000L)
                        continue
                    }
                    val name = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
                    val out = File(rootDir, name)
                    session = Mp4ClipEncoder.Session.open(out, W, H, FPS, Mp4ClipEncoder.DEFAULT_BITRATE)
                    if (session == null) {
                        lastError = tr("Hardware H.264 encoder unavailable", "Encoder H.264 perangkat tidak tersedia")
                        Thread.sleep(5000L)
                        continue
                    }
                    lastError = ""
                    segStartMs = t0
                    recording = true
                }

                if (nightBoost && isDark()) NightBoostLut.applyToYPlane(frame, W * H)
                val ptsUs = (t0 - segStartMs).coerceAtLeast(0L) * 1000L
                session?.feedI420(frame, ptsUs)

                if (t0 - segStartMs >= SEGMENT_MS) {
                    closeSegment()
                }

                val wait = PERIOD_MS - (SystemClock.elapsedRealtime() - t0)
                if (wait > 0L) Thread.sleep(wait)
            }
        } catch (_: InterruptedException) {
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            Log.w(TAG, "DashcamRecorder gagal: $t")
        } finally {
            closeSegment()
        }
    }

    private fun cleanTempFiles() {
        try {
            rootDir.listFiles { f -> f.isFile && f.name.endsWith(".tmp") }?.forEach { it.delete() }
        } catch (_: Exception) {}
    }

    private fun enforceQuota() {
        try {
            rootDir.mkdirs()
            val files = rootDir.listFiles { f -> f.isFile && f.name.endsWith(".mp4") } ?: return
            val entries = files.map { DashcamRetention.ClipEntry(it.name, it.length()) }
            val maxBytes = maxGb.coerceIn(MIN_GB, MAX_GB).toLong() * 1024L * 1024L * 1024L
            for (name in DashcamRetention.toDelete(entries, maxBytes)) {
                File(rootDir, name).delete()
            }
        } catch (e: Exception) {
            Log.w(TAG, "kuota loop gagal: $e")
        }
    }

    private fun freeBytes(): Long = try {
        rootDir.mkdirs()
        StatFs(rootDir.path).availableBytes
    } catch (_: Exception) {
        Long.MAX_VALUE
    }

    companion object {
        private const val TAG = "DashcamRecorder"
        private const val W = 1280
        private const val H = 720
        const val FPS = 15
        const val SEGMENT_MS = 60_000L          // klip 1 menit
        const val DEFAULT_MAX_GB = 5
        const val MIN_GB = 1
        const val MAX_GB = 10
        private const val PERIOD_MS = 1000L / FPS
        private const val MIN_FREE_BYTES = 500L * 1024 * 1024

        @Suppress("DEPRECATION")
        fun defaultRoot(): File = File(Environment.getExternalStorageDirectory(), "CustomAdas/dashcam")

        @Suppress("DEPRECATION")
        fun publicMoviesDir(): File = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Lajur")

        /** Total ukuran seluruh file MP4 loop dashcam saat ini. */
        fun totalLoopBytes(root: File = defaultRoot()): Long =
            root.listFiles { f -> f.isFile && f.name.endsWith(".mp4") }?.sumOf { it.length() } ?: 0L

        /** Daftar seluruh klip Dashcam Loop + Kejadian (terbaru di atas). */
        fun listAllClips(loopRoot: File = defaultRoot(), eventRoot: File = EventRecorder.defaultRoot()): List<DashcamClip> {
            val out = ArrayList<DashcamClip>()
            loopRoot.listFiles { f -> f.isFile && f.name.endsWith(".mp4") }?.forEach { f ->
                val base = f.nameWithoutExtension
                out.add(DashcamClip(
                    id = "loop:${f.name}",
                    title = formatClipDate(base),
                    subtitle = "Loop 1 mnt · ${DashcamRetention.formatSize(f.length())}",
                    isEvent = false,
                    mp4File = f,
                    dirFile = loopRoot,
                    sizeBytes = f.length(),
                    modifiedMs = f.lastModified(),
                    tag = "MP4"
                ))
            }
            eventRoot.listFiles { f -> f.isDirectory }?.forEach { d ->
                val mp4 = File(d, Mp4ClipEncoder.EVENT_CLIP_NAME).takeIf { it.isFile && it.length() > 1024L }
                val parts = d.name.split("_")
                val ts = if (parts.size >= 2) "${parts[0]}_${parts[1]}" else d.name
                val reason = if (parts.size >= 3) parts.drop(2).joinToString(" ").uppercase(Locale.US) else "EVENT"
                val sz = mp4?.length() ?: (d.listFiles()?.sumOf { it.length() } ?: 0L)
                out.add(DashcamClip(
                    id = "event:${d.name}",
                    title = formatClipDate(ts),
                    subtitle = "${reasonLabel(reason)} · ${DashcamRetention.formatSize(sz)}",
                    isEvent = true,
                    mp4File = mp4,
                    dirFile = d,
                    sizeBytes = sz,
                    modifiedMs = mp4?.lastModified() ?: d.lastModified(),
                    tag = if (mp4 != null) reason else "$reason · JPG"
                ))
            }
            out.sortByDescending { it.modifiedMs }
            return out
        }

        /** Salin klip MP4 ke `/sdcard/Movies/Lajur/` dan daftarkan ke Android MediaStore (Galeri). */
        fun exportToPublicGallery(ctx: Context, src: File, prefix: String = "Lajur"): File? {
            if (!src.isFile) return null
            return try {
                val dstDir = publicMoviesDir()
                dstDir.mkdirs()
                val base = if (src.name == Mp4ClipEncoder.EVENT_CLIP_NAME) "${prefix}_${src.parentFile?.name ?: "event"}.mp4" else "${prefix}_${src.name}"
                val dst = File(dstDir, base)
                src.copyTo(dst, overwrite = true)
                MediaScannerConnection.scanFile(ctx, arrayOf(dst.path), arrayOf("video/mp4"), null)
                dst
            } catch (e: Exception) {
                Log.w(TAG, "ekspor galeri gagal: $e")
                null
            }
        }

        private fun formatClipDate(raw: String): String {
            return try {
                val parsed = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).parse(raw) ?: return raw
                SimpleDateFormat("dd MMM · HH:mm:ss", I18n.locale).format(parsed)
            } catch (_: Exception) {
                raw
            }
        }

        private fun reasonLabel(reason: String): String = when (reason) {
            "FCW" -> tr("Critical FCW", "Peringatan REM!")
            "REM", "BRAKE" -> tr("Hard braking", "Rem mendadak")
            "MANUAL" -> tr("Saved manually", "Simpan manual")
            else -> reason
        }
    }
}
