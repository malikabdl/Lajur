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

    /** v1.21: segmen dengan frame kurang dari ini (< 1 s pada 15 fps) dibuang saat ditutup. */
    const val MIN_SEGMENT_FRAMES = 15

    fun keepSegment(frames: Int): Boolean = frames >= MIN_SEGMENT_FRAMES

    /** Jumlah digit nomor urut di depan nama klip (`00000042-20261212_093810.mp4`). */
    const val SEQ_DIGITS = 8

    /**
     * v1.20.5: nomor urut klip dari namanya, atau −1 untuk nama lama `yyyyMMdd_HHmmss.mp4` (tanpa nomor → dianggap
     * paling tua). Urutan kuota memakai nomor ini, BUKAN tanggal: head unit sering menyala dengan jam belum sinkron,
     * sehingga klip baru bisa bernama tanggal lebih tua lalu terhapus duluan.
     */
    fun seqOf(name: String): Long {
        if (name.length <= SEQ_DIGITS || name[SEQ_DIGITS] != '-') return -1L
        for (i in 0 until SEQ_DIGITS) if (name[i] !in '0'..'9') return -1L
        return name.substring(0, SEQ_DIGITS).toLong()
    }

    /** Nomor urut berikutnya = terbesar yang ada + 1 (0 bila belum ada klip bernomor). */
    fun nextSeq(names: Iterable<String>): Long = (names.maxOfOrNull { seqOf(it) } ?: -1L).coerceAtLeast(-1L) + 1L

    fun clipName(seq: Long, stamp: String): String =
        String.format(Locale.US, "%0${SEQ_DIGITS}d-%s.mp4", seq, stamp)

    /** Bagian tanggal nama klip (tanpa nomor urut & `.mp4`) untuk judul galeri. */
    fun dateStamp(name: String): String {
        val base = name.removeSuffix(".mp4")
        return if (seqOf(name) >= 0) base.substring(SEQ_DIGITS + 1) else base
    }

    /** Dua rentang waktu [aStart, aEnd) dan [bStart, bEnd) beririsan. */
    fun overlaps(aStart: Long, aEnd: Long, bStart: Long, bEnd: Long): Boolean = aStart < bEnd && bStart < aEnd

    private val ORDER = compareBy<ClipEntry>({ seqOf(it.name) }, { it.name })

    /** Nama file nomor urut di dalam folder kejadian (nama folder tetap `yyyyMMdd_HHmmss_alasan`). */
    const val SEQ_FILE = "seq.txt"

    /**
     * v1.20.6: urutan galeri tahan jam salah — item bernomor (loop & kejadian berbagi satu penghitung) terbaru di atas,
     * lalu item lama tanpa nomor menurut waktu file. Kejadian mendapat nomor saat mulai direkam, jadi tampil tepat di
     * atas klip loop yang memuatnya.
     */
    val GALLERY_ORDER: Comparator<DashcamClip> = Comparator { a, b ->
        when {
            a.seq >= 0 && b.seq >= 0 -> b.seq.compareTo(a.seq)
            a.seq >= 0 -> -1
            b.seq >= 0 -> 1
            else -> b.modifiedMs.compareTo(a.modifiedMs)
        }
    }

    /** Nomor urut dari isi `seq.txt`, −1 bila tidak ada / rusak. */
    fun parseSeq(text: String?): Long = text?.trim()?.toLongOrNull()?.takeIf { it >= 0 } ?: -1L

    fun toDelete(entries: List<ClipEntry>, maxBytes: Long, reserveBytes: Long = 32L * 1024 * 1024): List<String> {
        if (entries.size <= 1) return emptyList()
        val limit = (maxBytes - reserveBytes).coerceAtLeast(0L)
        val sorted = entries.sortedWith(ORDER)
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
    val tag: String = "",
    /** v1.20.5: terkunci = tidak dihapus kuota loop / retensi kejadian. */
    val locked: Boolean = false,
    /** v1.20.6: nomor urut rekaman (−1 = klip lama tanpa nomor). */
    val seq: Long = -1L
)

/**
 * v1.20.6: penghitung nomor urut bersama loop dashcam & kejadian (tahan jam salah). Dimulai dari nomor terbesar yang
 * ada di `dashcam/`, `dashcam/locked/` dan `seq.txt` folder kejadian, lalu naik di memori.
 */
object ClipSeq {
    private var next = -1L

    @Synchronized
    fun take(loopRoot: File = DashcamRecorder.defaultRoot(), eventRoot: File = EventRecorder.defaultRoot()): Long {
        if (next < 0) next = scan(loopRoot, eventRoot)
        return next++
    }

    fun scan(loopRoot: File, eventRoot: File): Long {
        val names = ArrayList<String>()
        loopRoot.list()?.let { names.addAll(it) }
        DashcamRecorder.lockedRoot(loopRoot).list()?.let { names.addAll(it) }
        var best = DashcamRetention.nextSeq(names)
        eventRoot.listFiles { f -> f.isDirectory }?.forEach { d -> best = maxOf(best, readEventSeq(d) + 1) }
        return best
    }

    fun readEventSeq(dir: File): Long = try {
        val f = File(dir, DashcamRetention.SEQ_FILE)
        if (f.isFile) DashcamRetention.parseSeq(f.readText()) else -1L
    } catch (_: Exception) { -1L }
}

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
    /** v1.20.5: klip loop yang dikunci otomatis karena memuat kejadian (sejak proses mulai). */
    @Volatile var clipsLocked = 0
        private set

    private val frame = ByteArray(FrameRingBuffer.I420_1280x720)
    @Volatile private var running = false
    private var thread: Thread? = null

    // v1.20.5: rentang waktu kejadian (elapsedRealtime) yang segmennya harus dikunci; ditulis main thread, dibaca thread perekam.
    @Volatile private var protectFromMs = -1L
    @Volatile private var protectToMs = -1L

    /**
     * Kejadian terjadi sekarang (FCW kritis, rem mendadak, tombol Simpan kejadian): segmen loop yang memuat
     * −[EventRecorder.PRE_S] … +[EventRecorder.POST_MAX_S] detik di sekitar saat ini dipindah ke `locked/`,
     * sehingga kuota tidak menghapusnya. Aman dipanggil dari thread mana pun.
     */
    fun protectEvent(nowMs: Long = SystemClock.elapsedRealtime()) {
        val from = nowMs - EventRecorder.PRE_S * 1000L
        val to = nowMs + EventRecorder.POST_MAX_S * 1000L
        // Kejadian berdekatan → perpanjang rentang yang masih berlaku.
        if (protectToMs > from) protectToMs = maxOf(protectToMs, to) else { protectFromMs = from; protectToMs = to }
    }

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
        var segFile: File? = null
        var lastSeq = -1L
        var pauseStartMs = -1L
        var closeWhy = ""
        // Segmen terakhir yang sudah ditutup (kejadian bisa jatuh di awal segmen baru; pra-kejadian ada di segmen lama).
        var prevFile: File? = null
        var prevStartMs = 0L
        var prevEndMs = 0L

        fun protectedSpan(start: Long, end: Long): Boolean {
            val to = protectToMs
            return to > 0L && DashcamRetention.overlaps(start, end, protectFromMs, to)
        }

        fun closeSegment() {
            val s = session ?: return
            session = null
            recording = false
            val f = segFile
            segFile = null
            val frames = s.frames
            val why = closeWhy.ifEmpty { "60s" }
            closeWhy = ""
            val finished = s.finish()
            // v1.21: potongan < 1 s (mis. 1 frame) bukan klip berguna → buang
            if (finished && !DashcamRetention.keepSegment(frames)) {
                f?.delete()
                Log.i(TAG, "segmen terlalu pendek dibuang ($frames frame)")
                FileLog.i("DASHCAM", "segmen dibuang ($frames frame) $why")
                return
            }
            if (finished) {
                FileLog.i("DASHCAM", "tutup ${f?.name} frames=$frames $why")
                clipsSaved++
                val end = SystemClock.elapsedRealtime()
                if (f != null && protectedSpan(segStartMs, end) && autoLock(f)) {
                    prevFile = null
                } else {
                    prevFile = f; prevStartMs = segStartMs; prevEndMs = end
                }
                enforceQuota()
            }
        }

        try {
            while (running) {
              try {
                val t0 = SystemClock.elapsedRealtime()
                val pf = prevFile
                if (pf != null && protectedSpan(prevStartMs, prevEndMs)) {
                    autoLock(pf)
                    prevFile = null
                }
                if (!enabled || paused()) {
                    // v1.21: jeda singkat (< SHORT_PAUSE_MS) tidak memotong klip — encoder tetap terbuka
                    if (pauseStartMs < 0L) pauseStartMs = t0
                    if (!enabled || t0 - pauseStartMs >= SHORT_PAUSE_MS || (session != null && t0 - segStartMs >= SEGMENT_MS)) {
                        if (session != null) closeWhy = if (!enabled) "mati" else "jeda"
                        closeSegment()
                    }
                    Thread.sleep(500L)
                    continue
                }
                pauseStartMs = -1L
                // v1.21: tunggu frame baru (dulu tidur PERIOD_MS penuh → beat dengan kamera 15 fps → ±9,7 fps)
                if (ring.latestSequence() <= lastSeq) {
                    if (session != null && t0 - segStartMs >= SEGMENT_MS) closeSegment()
                    ring.awaitNewer(lastSeq, PERIOD_MS * 2)
                    continue
                }
                val seq = ring.copyLatest(frame)
                if (seq < 0 || seq == lastSeq) { Thread.sleep(PERIOD_MS); continue }
                lastSeq = seq

                if (session == null) {
                    enforceQuota()
                    if (freeBytes() < MIN_FREE_BYTES) {
                        lastError = tr("Storage < 500 MB — loop recording paused", "Ruang < 500 MB — rekam loop dijeda")
                        Thread.sleep(2000L)
                        continue
                    }
                    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
                    val out = File(rootDir, DashcamRetention.clipName(ClipSeq.take(rootDir), stamp))
                    session = Mp4ClipEncoder.Session.open(out, W, H, FPS, Mp4ClipEncoder.DEFAULT_BITRATE)
                    if (session == null) {
                        lastError = tr("Hardware H.264 encoder unavailable", "Encoder H.264 perangkat tidak tersedia")
                        Thread.sleep(5000L)
                        continue
                    }
                    lastError = ""
                    segStartMs = t0
                    segFile = out
                    recording = true
                }

                if (nightBoost && isDark()) NightBoostLut.applyToYPlane(frame, W * H)
                val ptsUs = (t0 - segStartMs).coerceAtLeast(0L) * 1000L
                session?.feedI420(frame, ptsUs)

                if (t0 - segStartMs >= SEGMENT_MS) {
                    closeSegment()
                }

                val wait = MIN_INTERVAL_MS - (SystemClock.elapsedRealtime() - t0)
                if (wait > 0L) Thread.sleep(wait)
              } catch (e: InterruptedException) {
                throw e
              } catch (e: Exception) {
                // Galat encoder/muxer/IO di tengah jalan (mis. MediaCodec.CodecException): tutup segmen ini
                // (finish() menyimpan yang sudah tertulis atau membuang .tmp), lalu coba lagi — jangan matikan thread.
                lastError = e.message ?: e.javaClass.simpleName
                Log.w(TAG, "segmen dashcam gagal, mulai ulang: $e")
                FileLog.i("DASHCAM", "galat encoder: $e")
                closeWhy = "galat"
                try { closeSegment() } catch (_: Exception) { session = null; recording = false }
                Thread.sleep(RETRY_MS)
              }
            }
        } catch (_: InterruptedException) {
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            Log.w(TAG, "DashcamRecorder gagal: $t")
        } finally {
            closeSegment()
        }
    }

    /** Pindahkan klip yang memuat kejadian ke `locked/` (dibatasi [AUTO_LOCK_MAX_BYTES] agar memori tidak penuh). */
    private fun autoLock(f: File): Boolean {
        if (!f.isFile) return false
        val dir = lockedRoot(rootDir)
        val used = dir.listFiles { x -> x.isFile && x.name.endsWith(".mp4") }?.sumOf { it.length() } ?: 0L
        if (used + f.length() > AUTO_LOCK_MAX_BYTES) {
            Log.w(TAG, "kunci otomatis dilewati: folder terkunci sudah ${DashcamRetention.formatSize(used)}")
            return false
        }
        dir.mkdirs()
        val ok = f.renameTo(File(dir, f.name))
        if (ok) { clipsLocked++; Log.i(TAG, "klip kejadian dikunci: ${f.name}") }
        return ok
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
        /** Jarak minimum antarframe yang dimasukkan: sedikit di bawah periode kamera agar tidak ada frame terlewat. */
        private const val MIN_INTERVAL_MS = PERIOD_MS - 8L
        /** Jeda lebih singkat dari ini tidak menutup segmen. */
        private const val SHORT_PAUSE_MS = 5_000L
        private const val MIN_FREE_BYTES = 500L * 1024 * 1024
        private const val RETRY_MS = 2000L
        /** Batas folder terkunci untuk kunci OTOMATIS (kunci manual di galeri tidak dibatasi). */
        const val AUTO_LOCK_MAX_BYTES = 2L * 1024 * 1024 * 1024
        /** Penanda di dalam folder kejadian: retensi "simpan N terbaru" melewatinya. */
        const val LOCK_MARKER = ".locked"

        @Suppress("DEPRECATION")
        fun defaultRoot(): File = File(Environment.getExternalStorageDirectory(), "CustomAdas/dashcam")

        /** Klip loop terkunci: di luar folder yang dipindai kuota. */
        fun lockedRoot(root: File = defaultRoot()): File = File(root, "locked")

        /**
         * Kunci / buka kunci klip dari galeri (thread IO). Loop: pindah antara `dashcam/` ↔ `dashcam/locked/`
         * (klip yang dibuka kuncinya kembali ikut kuota). Kejadian: tulis / hapus penanda [LOCK_MARKER].
         */
        fun setLocked(clip: DashcamClip, lock: Boolean, loopRoot: File = defaultRoot()): Boolean = try {
            if (clip.isEvent) {
                val marker = File(clip.dirFile, LOCK_MARKER)
                if (lock) marker.isFile || marker.createNewFile() else !marker.exists() || marker.delete()
            } else {
                val src = clip.mp4File
                val dstDir = if (lock) lockedRoot(loopRoot) else loopRoot
                if (src == null || !src.isFile) false
                else if (src.parentFile == dstDir) true
                else { dstDir.mkdirs(); src.renameTo(File(dstDir, src.name)) }
            }
        } catch (e: Exception) {
            Log.w(TAG, "kunci klip gagal: $e")
            false
        }

        @Suppress("DEPRECATION")
        fun publicMoviesDir(): File = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "Lajur")

        /** Total ukuran seluruh file MP4 loop dashcam saat ini. */
        fun totalLoopBytes(root: File = defaultRoot()): Long =
            root.listFiles { f -> f.isFile && f.name.endsWith(".mp4") }?.sumOf { it.length() } ?: 0L

        /** Daftar seluruh klip Dashcam Loop + Kejadian (terbaru di atas). */
        fun listAllClips(loopRoot: File = defaultRoot(), eventRoot: File = EventRecorder.defaultRoot()): List<DashcamClip> {
            val out = ArrayList<DashcamClip>()
            for ((dir, isLocked) in listOf(loopRoot to false, lockedRoot(loopRoot) to true)) {
                dir.listFiles { f -> f.isFile && f.name.endsWith(".mp4") }?.forEach { f ->
                    out.add(DashcamClip(
                        id = "loop:${f.name}",   // tetap sama saat dikunci/dibuka → pilihan galeri tidak hilang
                        title = formatClipDate(DashcamRetention.dateStamp(f.name)),
                        subtitle = tr("Loop 1 min", "Loop 1 mnt") + " · " + DashcamRetention.formatSize(f.length()),
                        isEvent = false,
                        mp4File = f,
                        dirFile = dir,
                        sizeBytes = f.length(),
                        modifiedMs = f.lastModified(),
                        tag = "MP4",
                        locked = isLocked,
                        seq = DashcamRetention.seqOf(f.name)
                    ))
                }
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
                    tag = if (mp4 != null) reason else "$reason · JPG",
                    locked = File(d, LOCK_MARKER).exists(),
                    seq = ClipSeq.readEventSeq(d)
                ))
            }
            out.sortWith(DashcamRetention.GALLERY_ORDER)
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
