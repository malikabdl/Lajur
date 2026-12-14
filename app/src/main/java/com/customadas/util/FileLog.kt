package com.customadas.util

import android.os.Environment
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/**
 * v1.21: log diagnostik Lajur sendiri di `/sdcard/CustomAdas/logs/lajur_yyyyMMdd.log`.
 *
 * Alasan: buffer logcat TS10s hanya menyimpan ±1 menit log app — setelah uji jalan 12 Des 2026 log perjalanan sudah
 * tertimpa. Satu thread latar, antrean terbatas ([QUEUE]); antrean penuh = baris dibuang (pemanggil tidak pernah
 * menunggu). Dipanggil hanya dari jalur jarang (STATS tiap 5 s, transisi suhu, segmen dashcam, FCW naik, watchdog),
 * BUKAN dari callback kamera / onDrawFrame.
 *
 * Privasi: JANGAN menulis nilai lisensi, serial, IP. Koordinat hanya di baris POS bila [logLocation] dinyalakan pengguna
 * (Pengaturan → Sistem, bawaan mati); file tetap lokal di perangkat. Simpan [FileLogRetention.MAX_FILES] hari /
 * [FileLogRetention.MAX_TOTAL_BYTES]; satu file maks [FileLogRetention.MAX_FILE_BYTES].
 */
object FileLog {
    private const val TAG = "FileLog"
    private const val QUEUE = 512

    @Volatile var enabled = true
    /** v1.21: boleh menulis koordinat GPS (baris POS) — hanya bila pengguna menyalakannya di Pengaturan. */
    @Volatile var logLocation = false
    private val queue = ArrayBlockingQueue<Entry>(QUEUE)
    @Volatile private var thread: Thread? = null
    @Volatile private var dir: File? = null

    private class Entry(val ms: Long, val tag: String, val msg: String)

    /** Mulai thread penulis (idempoten). */
    @Synchronized
    fun start(root: File = File(Environment.getExternalStorageDirectory(), "CustomAdas/logs")) {
        dir = root
        if (thread != null) return
        thread = Thread({ loop() }, "FileLog").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
    }

    fun i(tag: String, msg: String) {
        if (!enabled || thread == null) return
        queue.offer(Entry(System.currentTimeMillis(), tag, msg))
    }

    private fun loop() {
        val day = SimpleDateFormat("yyyyMMdd", Locale.US)
        val time = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
        var curDay = ""
        var out: OutputStreamWriter? = null
        var curFile: File? = null
        val sb = StringBuilder(256)
        while (true) {
            try {
                val e = queue.poll(2, TimeUnit.SECONDS)
                if (e == null) { out?.flush(); continue }
                val root = dir ?: continue
                val d = Date(e.ms)
                val stamp = day.format(d)
                if (stamp != curDay || out == null) {
                    try { out?.close() } catch (_: Exception) {}
                    root.mkdirs()
                    curDay = stamp
                    curFile = File(root, FileLogRetention.fileName(stamp))
                    out = OutputStreamWriter(FileOutputStream(curFile, true), Charsets.UTF_8)
                    prune(root)
                }
                val f = curFile
                if (f != null && f.length() > FileLogRetention.MAX_FILE_BYTES) continue
                sb.setLength(0)
                sb.append(time.format(d)).append(' ').append(e.tag).append(' ').append(e.msg).append('\n')
                out.write(sb.toString())
                if (queue.isEmpty()) out.flush()
            } catch (_: InterruptedException) {
                break
            } catch (ex: Exception) {
                Log.w(TAG, "tulis log gagal: $ex")
                try { out?.close() } catch (_: Exception) {}
                out = null
                try { Thread.sleep(2000) } catch (_: InterruptedException) { break }
            }
        }
        try { out?.close() } catch (_: Exception) {}
    }

    private fun prune(root: File) {
        val files = root.listFiles { f -> FileLogRetention.isLogName(f.name) } ?: return
        val del = FileLogRetention.toDelete(files.map { it.name to it.length() })
        for (n in del) File(root, n).delete()
    }
}

/** Aturan rotasi log (murni, diuji JVM). */
object FileLogRetention {
    const val MAX_FILES = 7
    const val MAX_TOTAL_BYTES = 50L * 1024 * 1024
    const val MAX_FILE_BYTES = 20L * 1024 * 1024
    private val NAME = Regex("""lajur_\d{8}\.log""")

    fun fileName(dayStamp: String) = "lajur_$dayStamp.log"
    fun isLogName(n: String) = NAME.matches(n)

    /** File yang dihapus: terbaru disimpan sampai [MAX_FILES] berkas dan [MAX_TOTAL_BYTES]. */
    fun toDelete(files: List<Pair<String, Long>>): List<String> {
        val sorted = files.filter { isLogName(it.first) }.sortedByDescending { it.first }
        var total = 0L
        val del = ArrayList<String>()
        for ((i, f) in sorted.withIndex()) {
            total += f.second
            if (i >= MAX_FILES || (i > 0 && total > MAX_TOTAL_BYTES)) del.add(f.first)
        }
        return del
    }
}
