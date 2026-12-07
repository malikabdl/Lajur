package com.customadas.map

import com.customadas.util.tr

import android.util.Log
import com.customadas.assist.CameraPoints
import com.customadas.assist.LimitSegments
import com.customadas.assist.SpeedCam
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/**
 * Pengelola jalan peta untuk 3D (v0.9): memuat sel OSM 3×3 di sekitar posisi (cache → unduh), membangun [RoadMesh]
 * berpusat di posisi ego, dan membangun ulang bila ego bergeser > [REBUILD_M]. Semua kerja di satu thread latar.
 * [latest] dibaca renderer (upload ke VBO hanya saat versi berubah).
 */
class MapRoads(cacheRoot: File) {

    private val client = OverpassClient(File(cacheRoot, "maps"))
    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "MapRoads").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    private val busy = AtomicBoolean(false)
    private var version = 0

    val latest = AtomicReference<RoadMesh?>(null)
    /** v1.2: segmen jalan + batas kecepatan di sekitar ego (dibangun bersama mesh). */
    val limits = AtomicReference<LimitSegments?>(null)
    /** v1.9: kamera kecepatan OSM di sekitar ego. */
    val cameras = AtomicReference<CameraPoints?>(null)

    @Volatile var status: String = "-"
        private set

    /**
     * Panggil berkala (~2 s) dari main thread. Murah bila mesh masih valid.
     * @param allowDownload false saat termal HOT/CRITICAL atau peta dimatikan (pakai cache saja).
     */
    fun update(lat: Double, lon: Double, allowDownload: Boolean) {
        if (lat.isNaN() || lon.isNaN()) return
        val cur = latest.get()
        if (cur != null) {
            val dE = RoadGeometry.eastM(lon, cur.originLon, cur.originLat)
            val dN = RoadGeometry.northM(lat, cur.originLat)
            val moved = dE * dE + dN * dN >= REBUILD_M * REBUILD_M
            val retry = pendingDownload && allowDownload && System.currentTimeMillis() - lastAttemptMs > RETRY_MS
            if (!moved && !retry) return
        }
        if (!busy.compareAndSet(false, true)) return
        exec.execute {
            try { rebuild(lat, lon, allowDownload) } catch (e: Exception) { Log.w(TAG, "rebuild gagal: $e") } finally { busy.set(false) }
        }
    }

    @Volatile private var pendingDownload = false
    @Volatile private var lastAttemptMs = 0L

    private fun rebuild(lat: Double, lon: Double, allowDownload: Boolean) {
        val center = OverpassClient.cellOf(lat, lon)
        val ways = ArrayList<RoadWay>()
        val cams = ArrayList<SpeedCam>()
        var missing = 0
        // unduhan dibatasi: maks 1 percobaan per 20 s (aturan pakai Overpass publik)
        val now = System.currentTimeMillis()
        var mayDownload = allowDownload && now - lastAttemptMs > RETRY_MS
        // v1.2.1: sel tengah dulu (unduhan 1 sel/20 s — dulu sel barat daya duluan, jalan di sekitar ego kosong lama)
        for ((dLat, dLon) in CELL_ORDER) {
            val cell = OverpassClient.Cell(center.latIdx + dLat, center.lonIdx + dLon)
            val dl = mayDownload && !client.isCached(cell)
            if (dl) { lastAttemptMs = now; mayDownload = false }   // satu sel per siklus
            val w = client.load(cell, allowDownload = dl)
            if (w == null) missing++ else { ways.addAll(w.ways); cams.addAll(w.cameras) }
        }
        pendingDownload = missing > 0 && allowDownload
        val mesh = RoadGeometry.build(ways, lat, lon, RADIUS_M, MAX_VERTS, ++version)
        latest.set(mesh)
        limits.set(LimitBuilder.build(ways, lat, lon, LIMIT_RADIUS_M))
        cameras.set(buildCameras(cams, lat, lon))
        status = "${ways.size} ruas · ${mesh.vertCount / 3} segitiga · terdekat ${mesh.nearestM.toInt()} m" +
            if (missing > 0) tr(" · $missing cells missing", " · $missing sel belum ada") else ""
        Log.i(TAG, "mesh v$version: $status")
    }

    private fun buildCameras(cams: List<SpeedCam>, lat: Double, lon: Double): CameraPoints {
        val n = cams.size
        val x = FloatArray(n); val y = FloatArray(n); val m = IntArray(n); val la = DoubleArray(n); val lo = DoubleArray(n)
        for (i in 0 until n) {
            x[i] = RoadGeometry.eastM(cams[i].lon, lon, lat).toFloat()
            y[i] = RoadGeometry.northM(cams[i].lat, lat).toFloat()
            m[i] = cams[i].maxKmh; la[i] = cams[i].lat; lo[i] = cams[i].lon
        }
        return CameraPoints(lat, lon, x, y, m, la, lo, n)
    }

    fun shutdown() = exec.shutdownNow()

    companion object {
        private const val TAG = "MapRoads"
        const val REBUILD_M = 150.0
        const val RADIUS_M = 600.0
        const val LIMIT_RADIUS_M = 400.0
        private val CELL_ORDER = listOf(0 to 0, 1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, 1 to -1, -1 to 1, -1 to -1)
        /** Kapasitas VBO jalan peta (verteks). 150k × 16 B = 2,4 MB. */
        const val MAX_VERTS = 150_000
        private const val RETRY_MS = 20_000L
    }
}
