package com.customadas.map

import com.customadas.util.tr

import android.util.Log
import com.customadas.assist.CameraPoints
import com.customadas.assist.LimitSegments
import com.customadas.assist.SpeedCam
import com.customadas.assist.TollGate
import com.customadas.assist.TollPoints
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
    /** v1.10: gerbang tol OSM di sekitar ego (+ arah jalan untuk gambar 3D). */
    val tolls = AtomicReference<TollPoints?>(null)
    /** v1.11: titik jalan OSM (lampu, zebra, kereta, polisi tidur, exit, rest area) di sekitar ego. */
    val features = AtomicReference<FeaturePoints?>(null)
    /** v1.11: ruas terowongan di sekitar ego (palet gelap + lampu mobil saat di dalamnya). */
    val tunnels = AtomicReference<TunnelZones?>(null)
    /** v1.13: segmen jalan OSM untuk map-matching 3D & pelacakan lajur aktif (1/2/3). */
    val snapSegments = AtomicReference<RoadSnapSegments?>(null)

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
            if (!moved && !retry && !forceRebuild) return
        }
        if (!busy.compareAndSet(false, true)) return
        forceRebuild = false
        exec.execute {
            try { rebuild(lat, lon, allowDownload) } catch (e: Exception) { Log.w(TAG, "rebuild gagal: $e") } finally { busy.set(false) }
        }
    }

    /**
     * v1.11: "Objek jalan dari peta" (Pengaturan → Tampilan). Mati = mesh tanpa zebra/rel/dinding & lebar menurut kelas
     * (titik tetap dibangun untuk peringatan). Berubah → bangun ulang di update berikutnya.
     */
    @Volatile var markingsEnabled = true
        set(v) { if (field != v) { field = v; forceRebuild = true } }
    @Volatile private var forceRebuild = false

    @Volatile private var pendingDownload = false
    @Volatile private var lastAttemptMs = 0L

    private fun rebuild(lat: Double, lon: Double, allowDownload: Boolean) {
        val center = OverpassClient.cellOf(lat, lon)
        val ways = ArrayList<RoadWay>()
        val cams = ArrayList<SpeedCam>()
        val tollList = ArrayList<TollGate>()
        val feats = ArrayList<RoadFeature>()
        val waterList = ArrayList<DoubleArray>()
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
            if (w == null) missing++ else {
                ways.addAll(w.ways); cams.addAll(w.cameras); tollList.addAll(w.tolls)
                feats.addAll(w.features); waterList.addAll(w.waterways)
            }
        }
        pendingDownload = missing > 0 && allowDownload
        val marks = if (markingsEnabled) feats.filter {
            it.kind == FeatureKind.CROSSING || it.kind == FeatureKind.RAIL || it.kind == FeatureKind.BUMP || it.kind == FeatureKind.SCHOOL
        } else emptyList()
        val drawWays = if (markingsEnabled) ways else ways.map { if (it.bridge || it.tunnel || it.lanes > 0) RoadWay(it.type, it.coords, it.maxFwd, it.maxBwd) else it }
        val mesh = RoadGeometry.build(drawWays, lat, lon, RADIUS_M, MAX_VERTS, ++version, marks, drawLaneMarks = markingsEnabled,
            waterways = if (markingsEnabled) waterList else emptyList())
        latest.set(mesh)
        snapSegments.set(if (markingsEnabled) RoadSnapSegments.build(ways, lat, lon) else null)
        limits.set(LimitBuilder.build(ways, lat, lon, LIMIT_RADIUS_M))
        cameras.set(buildCameras(cams, lat, lon))
        tolls.set(buildTolls(tollList, ways, lat, lon))
        features.set(FeaturePoints.build(feats, ways, lat, lon))
        tunnels.set(TunnelZones.build(ways, lat, lon))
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

    private fun buildTolls(gates: List<TollGate>, ways: List<RoadWay>, lat: Double, lon: Double): TollPoints {
        // jaga-jaga: buang node dengan posisi sama
        val uniq = gates.distinctBy { Math.round(it.lat * 1e6) * 31 + Math.round(it.lon * 1e6) }
        val n = uniq.size
        val x = FloatArray(n); val y = FloatArray(n); val deg = FloatArray(n)
        val la = DoubleArray(n); val lo = DoubleArray(n)
        val names = Array(n) { uniq[it].name }
        // ruas dalam meter lokal hanya bila ada gerbang (umumnya tidak ada)
        val lines = if (n == 0) emptyList() else ways.map { w ->
            val c = w.coords
            DoubleArray(c.size) { k -> if (k % 2 == 0) RoadGeometry.eastM(c[k + 1], lon, lat) else RoadGeometry.northM(c[k - 1], lat) }
        }
        for (i in 0 until n) {
            val g = uniq[i]
            val gx = RoadGeometry.eastM(g.lon, lon, lat); val gy = RoadGeometry.northM(g.lat, lat)
            x[i] = gx.toFloat(); y[i] = gy.toFloat(); la[i] = g.lat; lo[i] = g.lon
            deg[i] = TollPoints.roadBearing(gx, gy, lines)
        }
        return TollPoints(lat, lon, x, y, deg, la, lo, names, n)
    }

    fun shutdown() = exec.shutdownNow()

    companion object {
        private const val TAG = "MapRoads"
        const val REBUILD_M = 150.0
        const val RADIUS_M = 600.0
        const val LIMIT_RADIUS_M = 400.0
        private val CELL_ORDER = listOf(0 to 0, 1 to 0, -1 to 0, 0 to 1, 0 to -1, 1 to 1, 1 to -1, -1 to 1, -1 to -1)
        /** Kapasitas VBO jalan peta (verteks). 180k × 16 B = 2,88 MB. */
        const val MAX_VERTS = 180_000
        private const val RETRY_MS = 20_000L
    }
}
