package com.customadas.map

import android.content.Context
import android.net.ConnectivityManager
import android.os.StatFs
import android.util.Log
import com.customadas.util.FileLog
import com.customadas.util.fmt
import com.customadas.util.tr
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/**
 * v1.22: unduh peta offline `.ljmap` dari katalog [MapCatalog] ke [OfflineMaps.DEFAULT_DIR].
 *
 * - satu unduhan sekaligus, thread latar "MapDownload" (tetap jalan saat Pengaturan ditutup);
 * - ditulis ke `<file>.part`, dilanjutkan dengan HTTP Range setelah sinyal putus atau app dimulai ulang;
 * - selesai → SHA-256 dicek, file dibuka sebagai .ljmap, fsync, lalu rename ke `<file>` (menimpa versi lama);
 *   gagal cek → `.part` dibuang.
 *
 * Privasi: hanya ke [MapCatalog.BASE_URL] (GitHub Releases); tidak ada lokasi yang dikirim.
 */
object MapDownloader {
    private const val LOG_TAG = "MapDownloader"
    private const val USER_AGENT = "Lajur/1.22 (open-source ADAS app)"
    private const val BUF = 64 * 1024
    private const val MAX_RETRIES = 6

    enum class Phase { IDLE, DOWNLOADING, VERIFYING, DONE, FAILED, CANCELLED }

    data class State(
        val file: String? = null,
        val phase: Phase = Phase.IDLE,
        val done: Long = 0L,
        val total: Long = 0L,
        val error: String? = null
    ) {
        val running: Boolean get() = phase == Phase.DOWNLOADING || phase == Phase.VERIFYING
        val percent: Int get() = if (total > 0) ((done * 100) / total).toInt().coerceIn(0, 100) else 0
    }

    @Volatile var state = State(); private set
    @Volatile var catalog: List<MapRegion> = emptyList(); private set
    @Volatile private var cancel = false
    private var worker: Thread? = null

    // ---------- katalog ----------

    /** Ambil `catalog.json` (hanya saat pengguna mengetuk "Muat daftar"). Mengembalikan pesan galat atau null. */
    fun loadCatalog(): String? {
        var conn: HttpURLConnection? = null
        return try {
            conn = open(MapCatalog.CATALOG_URL, 0L)
            val code = conn.responseCode
            if (code != 200) return "HTTP $code"
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val list = MapCatalog.parse(text)
            if (list.isEmpty()) return tr("The map list is empty or damaged", "Daftar peta kosong atau rusak")
            catalog = list
            null
        } catch (e: Exception) {
            Log.w(LOG_TAG, "katalog gagal: ${e.javaClass.simpleName}")
            netError(e)
        } finally { conn?.disconnect() }
    }

    // ---------- file terpasang ----------

    /** Tanggal data file terpasang, atau null bila belum ada. */
    fun installedSnapshot(region: MapRegion, dir: File = OfflineMaps.DEFAULT_DIR): Long? {
        val f = File(dir, region.file)
        return if (f.isFile) OfflineMapFile.readSnapshot(f) else null
    }

    /**
     * Ukuran `.part` yang bisa dilanjutkan (0 = belum ada). v1.22.2: hanya bila `.part.sha` = SHA-256 katalog — sisa
     * unduhan versi peta lama (file diganti dengan nama sama) tidak ditempeli byte versi baru.
     */
    fun partialBytes(region: MapRegion, dir: File = OfflineMaps.DEFAULT_DIR): Long =
        MapDownloadLogic.resumeFrom(File(dir, region.file + ".part").length(), region.bytes,
            readPartSha(dir, region), region.sha256)

    private fun shaFile(dir: File, region: MapRegion) = File(dir, region.file + ".part.sha")

    private fun readPartSha(dir: File, region: MapRegion): String? =
        try { shaFile(dir, region).takeIf { it.isFile && it.length() < 256 }?.readText()?.trim() } catch (_: Exception) { null }

    /** Hapus file terpasang dan sisa unduhan wilayah ini. */
    fun delete(region: MapRegion, dir: File = OfflineMaps.DEFAULT_DIR) {
        if (state.running && state.file == region.file) return
        File(dir, region.file).delete()
        File(dir, region.file + ".part").delete()
        shaFile(dir, region).delete()
        OfflineMaps.invalidate()
        FileLog.i("MAP", "peta offline dihapus: ${region.file}")
    }

    /** Jaringan berbayar (sering: hotspot HP)? Dipakai UI untuk peringatan kuota. */
    fun isMetered(context: Context): Boolean = try {
        (context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered
    } catch (_: Exception) { true }

    // ---------- unduh ----------

    @Synchronized
    fun start(region: MapRegion, dir: File = OfflineMaps.DEFAULT_DIR): Boolean {
        if (state.running || !MapCatalog.valid(region)) return false
        cancel = false
        state = State(region.file, Phase.DOWNLOADING, partialBytes(region, dir), region.bytes)
        worker = Thread({ run(region, dir) }, "MapDownload").apply { isDaemon = true; priority = Thread.MIN_PRIORITY; start() }
        return true
    }

    fun cancel() { cancel = true }

    private fun run(region: MapRegion, dir: File) {
        val part = File(dir, region.file + ".part")
        val target = File(dir, region.file)
        FileLog.i("MAP", "unduh peta offline mulai: ${region.file} ${region.bytes / 1_000_000} MB")
        try {
            if (!dir.isDirectory && !dir.mkdirs()) throw IOException("mkdir")
            val have = partialBytes(region, dir)
            if (have == 0L && part.exists()) part.delete()
            // tandai versi .part sebelum byte pertama ditulis
            shaFile(dir, region).writeText(region.sha256)
            val avail = try { StatFs(dir.path).availableBytes } catch (_: Exception) { Long.MAX_VALUE }
            if (!MapDownloadLogic.hasRoom(avail, region.bytes, have)) {
                fail(region, fmt(tr("Not enough free space (need %d MB)", "Ruang kosong kurang (butuh %d MB)"),
                    MapDownloadLogic.needBytes(region.bytes, have) / 1_000_000))
                return
            }
            download(region, part)
            if (cancel) { state = state.copy(phase = Phase.CANCELLED); FileLog.i("MAP", "unduh dibatalkan: ${region.file}"); return }

            state = state.copy(phase = Phase.VERIFYING, done = region.bytes)
            val sha = MapDownloadLogic.sha256Hex(part) { cancel }
            if (cancel) { state = state.copy(phase = Phase.CANCELLED); return }
            if (sha != region.sha256) {
                part.delete(); shaFile(dir, region).delete()
                fail(region, tr("Download damaged (checksum mismatch), deleted. Try again.", "Unduhan rusak (checksum beda), dibuang. Coba lagi."))
                return
            }
            val check = OfflineMapFile.open(part)
            if (check == null) {
                part.delete(); shaFile(dir, region).delete()
                fail(region, tr("File is not a valid offline map, deleted", "File bukan peta offline yang valid, dibuang"))
                return
            }
            check.close()
            FileOutputStream(part, true).use { it.fd.sync() }
            if (!part.renameTo(target)) throw IOException("rename")
            shaFile(dir, region).delete()
            OfflineMaps.invalidate()
            state = state.copy(phase = Phase.DONE, done = region.bytes, error = null)
            FileLog.i("MAP", "peta offline terpasang: ${region.file} data ${region.snapshot}")
        } catch (e: Exception) {
            Log.w(LOG_TAG, "unduh ${region.file} gagal: ${e.javaClass.simpleName}")
            fail(region, netError(e) + tr(" — tap Download to continue", " — ketuk Unduh untuk melanjutkan"))
        }
    }

    /** Unduh sampai `.part` lengkap; putus di tengah → coba lagi dari posisi terakhir (maks [MAX_RETRIES]). */
    private fun download(region: MapRegion, part: File) {
        var tries = 0
        while (!cancel) {
            val from = MapDownloadLogic.resumeFrom(part.length(), region.bytes)
            if (from == region.bytes) return
            var conn: HttpURLConnection? = null
            try {
                conn = open(region.url, from)
                val code = conn.responseCode
                val start = when (MapDownloadLogic.action(code, from)) {
                    MapDownloadLogic.Action.APPEND -> from
                    MapDownloadLogic.Action.RESTART -> 0L
                    MapDownloadLogic.Action.COMPLETE -> return
                    MapDownloadLogic.Action.FAIL -> throw IOException("HTTP $code")
                }
                var got = 0L
                RandomAccessFile(part, "rw").use { out ->
                    out.setLength(start)
                    out.seek(start)
                    var pos = start
                    val buf = ByteArray(BUF)
                    conn.inputStream.use { inp ->
                        while (!cancel) {
                            val n = inp.read(buf)
                            if (n < 0) break
                            if (pos + n > region.bytes) throw IOException("too long")
                            out.write(buf, 0, n)
                            pos += n
                            got += n
                            state = state.copy(done = pos)
                        }
                    }
                }
                // v1.22.2: server menutup tanpa mengirim byte (tanpa galat) = percobaan gagal → jeda & batas tetap
                // berlaku (dulu hitungan di-reset → loop cepat tanpa akhir)
                if (got > 0L) tries = 0
                else if (!cancel && part.length() < region.bytes) {
                    if (++tries > MAX_RETRIES) throw IOException("no data")
                    sleepQuietly(MapDownloadLogic.backoffMs(tries))
                }
            } catch (e: IOException) {
                if (e.message?.startsWith("HTTP ") == true || e.message == "too long" || e.message == "no data") {
                    if (e.message == "too long") part.delete()
                    throw e
                }
                if (++tries > MAX_RETRIES) throw e
                Log.w(LOG_TAG, "unduh terputus (${e.javaClass.simpleName}), coba lagi #$tries")
                sleepQuietly(MapDownloadLogic.backoffMs(tries))
            } finally { conn?.disconnect() }
        }
    }

    private fun open(url: String, from: Long): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", USER_AGENT)
            setRequestProperty("Accept-Encoding", "identity")
            if (from > 0) setRequestProperty("Range", "bytes=$from-")
        }

    private fun fail(region: MapRegion, msg: String) {
        state = state.copy(phase = Phase.FAILED, error = msg)
        FileLog.i("MAP", "unduh peta offline gagal: ${region.file} ($msg)")
    }

    private fun netError(e: Exception): String = when (e) {
        is java.net.UnknownHostException -> tr("No internet / DNS", "Tidak ada internet / DNS")
        is java.net.SocketTimeoutException -> tr("Connection timed out", "Sambungan habis waktu")
        is javax.net.ssl.SSLException -> tr("SSL failed — check the head unit's date and time", "SSL gagal — cek jam & tanggal head unit")
        else -> if (e.message == "no data") tr("The server sends no data", "Server tidak mengirim data") else e.message?.takeIf { it.startsWith("HTTP ") } ?: e.javaClass.simpleName
    }

    private fun sleepQuietly(ms: Long) {
        var left = ms
        while (left > 0 && !cancel) { try { Thread.sleep(minOf(left, 250L)) } catch (_: InterruptedException) { return }; left -= 250L }
    }
}

/** Bagian murni dari [MapDownloader] (diuji JVM). */
object MapDownloadLogic {
    /** Ruang cadangan di atas ukuran unduhan (rekaman dashcam & lainnya tetap punya ruang). */
    const val SPARE_BYTES = 1_000_000_000L

    enum class Action { APPEND, RESTART, COMPLETE, FAIL }

    /** Posisi lanjut dari `.part` sepanjang [partLen]; lebih besar dari [total] = rusak → mulai dari 0. */
    fun resumeFrom(partLen: Long, total: Long): Long = if (partLen in 0..total) partLen else 0L

    /**
     * v1.22.2: seperti [resumeFrom], tetapi 0 bila `.part` milik versi lain ([partSha] = SHA-256 katalog saat
     * `.part` mulai ditulis; null = `.part` dari app lama tanpa penanda → tidak bisa dipastikan → mulai dari 0).
     */
    fun resumeFrom(partLen: Long, total: Long, partSha: String?, wantSha: String): Long =
        if (partSha != null && partSha.equals(wantSha, ignoreCase = true)) resumeFrom(partLen, total) else 0L

    /** Respon server untuk permintaan mulai di [from]. */
    fun action(code: Int, from: Long): Action = when {
        code == 206 && from > 0 -> Action.APPEND
        code == 200 -> Action.RESTART          // server mengabaikan Range → tulis ulang dari awal
        code == 416 && from > 0 -> Action.COMPLETE // sudah lengkap; SHA-256 yang memutuskan
        else -> Action.FAIL
    }

    fun needBytes(total: Long, have: Long): Long = (total - have).coerceAtLeast(0L) + SPARE_BYTES

    fun hasRoom(available: Long, total: Long, have: Long): Boolean = available >= needBytes(total, have)

    /** 2, 4, 8 … maks 60 s. */
    fun backoffMs(tries: Int): Long = (2_000L shl (tries - 1).coerceIn(0, 5)).coerceAtMost(60_000L)

    /** SHA-256 heksadesimal huruf kecil; berhenti lebih awal bila [cancelled]. */
    fun sha256Hex(f: File, cancelled: () -> Boolean = { false }): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { inp ->
            val buf = ByteArray(256 * 1024)
            while (true) {
                if (cancelled()) break
                val n = inp.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
