package com.customadas.map

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Satu ruas jalan OSM: tipe `highway` + titik [lat0, lon0, lat1, lon1, ...].
 * v1.2: batas kecepatan arah maju/mundur (urutan titik): > 0 km/h, 0 = tidak ada tag, −1 = arah terlarang (oneway).
 */
class RoadWay(
    val type: String,
    val coords: DoubleArray,
    val maxFwd: Int = 0,
    val maxBwd: Int = 0,
    /** v1.11: tag `lanes` (0 = tidak ada), `bridge`, `tunnel`. */
    val lanes: Int = 0,
    val bridge: Boolean = false,
    val tunnel: Boolean = false,
    /** v1.13.2: tag OSM `lanes:forward`, `lanes:backward`, `lane_markings` (false bila =no), dan `width` (meter, 0 = tidak ada). */
    val lanesFwd: Int = 0,
    val lanesBwd: Int = 0,
    val laneMarkings: Boolean = true,
    val widthM: Float = 0f,
    /** v1.14: tingkat elevasi relatif OSM (`layer`: <0 underpass, 0 tanah, >0 flyover) & jenis permukaan (`SURFACE_*`). */
    val layer: Int = 0,
    val surface: Int = RoadGeometry.SURFACE_ASPHALT,
    /** v1.15: bitmask lajur khusus bus/BRT, bitmask trotoar (1=kiri,2=kanan), bitmask jalur sepeda, dan panah `turn:lanes`. */
    val busLaneMask: Int = 0,
    val sidewalkMask: Int = 0,
    val cyclewayMask: Int = 0,
    val turnLanes: ByteArray? = null,
    /** v1.16: PJU (`lit`: 1/0/-1), bundaran, jalan rusak parah, tanjakan/turunan curam (+1/0/-1), dan jalan tol. */
    val lit: Byte = 0,
    val roundabout: Boolean = false,
    val roughRoad: Boolean = false,
    val steepIncline: Byte = 0,
    val tollRoad: Boolean = false,
    /** v1.17: batas tinggi kolong OSM `maxheight` (meter; 0 = tidak ada). */
    val maxHeightM: Float = 0f
) {
    val nodeCount: Int get() = coords.size / 2
}

/**
 * Mesh jalan peta untuk renderer 3D (v0.9). Verteks = (x timur, y utara, z, shade) meter relatif [originLat]/[originLon].
 * [edgeVerts] verteks pertama = lapisan marka tepi (lebih lebar, di bawah); sisanya = permukaan jalan + tutup simpang.
 */
class RoadMesh(
    val originLat: Double,
    val originLon: Double,
    val verts: FloatArray,
    val vertCount: Int,
    val edgeVerts: Int,
    val version: Int,
    /** Jarak (m) origin (posisi ego saat dibangun) ke sumbu ruas terdekat; +inf bila tak ada ruas. */
    val nearestM: Float = Float.POSITIVE_INFINITY,
    /**
     * v1.11 / v1.13: awal lapisan berikutnya (indeks verteks). Urutan: tepi | permukaan | [laneMarkStart] marka
     * pembagi multi-lajur | [markStart] zebra | [railStart] rel kereta | [wallStart] dinding jembatan/terowongan
     * .. vertCount. Bawaan = tanpa lapisan itu.
     */
    val markStart: Int = vertCount,
    val railStart: Int = vertCount,
    val wallStart: Int = vertCount,
    /** v1.11: rentang dinding per ruas jembatan/terowongan — renderer menggambar hanya ruas yang sedang dilewati ego. */
    val wallWays: WallWays = WallWays.EMPTY,
    /** Setengah lebar ruas jalan terdekat dari origin (meter; 0 = tak ada ruas). Dipakai penempatan tiang rambu/APILL. */
    val nearestHalfW: Float = 0f,
    /** v1.13: awal marka pembagi multi-lajur (antara permukaan aspal dan [markStart]). */
    val laneMarkStart: Int = markStart,
    /** v1.14: awal polisi tidur 3D (antara zebra dan [railStart]). */
    val bumpStart: Int = railStart,
    /** v1.14: rentang verteks tepi & permukaan per bucket tingkat elevasi (0 = <0, 1 = 0, 2 = >0). */
    val layerBuckets: LayerBuckets = LayerBuckets.EMPTY,
    /** v1.15: lapisan dekoratif perkotaan (busway | jalur sepeda | trotoar, antara rel dan dinding; dilewati saat lowPoly). */
    val busStart: Int = wallStart,
    val cycleStart: Int = wallStart,
    val sidewalkStart: Int = wallStart
)

/**
 * Rentang verteks per tingkat elevasi (`0 = layer < 0`, `1 = layer == 0`, `2 = layer > 0`) agar renderer menggambar
 * jalan tingkat non-ego di bawah & lebih redup sebelum jalan tingkat ego (flyover/underpass bebas saling potong).
 */
class LayerBuckets(
    val edgeStart: IntArray,
    val edgeCount: IntArray,
    val surfStart: IntArray,
    val surfCount: IntArray
) {
    companion object {
        val EMPTY = LayerBuckets(IntArray(3), IntArray(3), IntArray(3), IntArray(3))
        fun bucketOf(layer: Int): Int = when {
            layer < 0 -> 0
            layer > 0 -> 2
            else -> 1
        }
    }
}

/**
 * Dinding per ruas (v1.11): verteks [first]..+[count] di lapisan dinding, sumbu [lines] (meter lokal origin mesh) dan
 * setengah lebar [halfW]. Dinding ruas lain (flyover di atas / underpass di bawah jalan kita) tidak digambar, karena
 * semua jalan rata di z 0 sehingga dindingnya akan tampak seperti tembok yang memotong jalan.
 */
class WallWays(val first: IntArray, val count: IntArray, val lines: Array<FloatArray>, val halfW: FloatArray) {
    val size: Int get() = first.size

    /** Ego (x, y) berada di ruas [k] (jarak ke sumbu ≤ setengah lebar + [SLACK_M]). Tanpa alokasi. */
    fun contains(k: Int, x: Float, y: Float): Boolean {
        val p = lines[k]; val r = halfW[k] + SLACK_M
        for (i in 0 until p.size / 2 - 1) {
            if (RoadGeometry.distanceToSegment(x, y, p[2 * i], p[2 * i + 1], p[2 * i + 2], p[2 * i + 3]) <= r) return true
        }
        return false
    }

    companion object {
        const val SLACK_M = 2f
        val EMPTY = WallWays(IntArray(0), IntArray(0), emptyArray(), FloatArray(0))
    }
}

/**
 * Geometri jalan dari OSM (fungsi murni, diuji unit; BUKAN di hot path — dibangun di thread latar saat sel peta berganti).
 * Proyeksi equirectangular lokal: galat < 0,1% dalam radius beberapa km (cukup untuk tampilan).
 */
object RoadGeometry {

    const val FLOATS_PER_VERT = 4
    private const val EARTH_R = 6378137.0
    private const val RAD = PI / 180.0
    private const val EDGE_EXTRA_M = 0.5f
    private const val CAP_SIDES = 8
    private const val Z_EDGE = 0.0f
    /** v1.12 (P1-8) / v1.13: pisahkan tiap lapisan agar bebas Z-fighting di depth buffer Mali-G52. */
    private const val Z_SURFACE = 0.012f
    const val Z_BUS_LANE = 0.015f
    const val Z_CYCLE = 0.015f
    const val Z_LANE_MARK = 0.018f
    private const val Z_RAIL_BED = 0.024f
    /** v1.14: strip polisi tidur 3D (di atas marka lajur, di bawah zebra & karpet). */
    const val Z_BUMP = 0.030f
    const val Z_SIDEWALK = 0.040f

    /** v1.15: bitmask arah panah `turn:lanes`. */
    const val TURN_LEFT = 1
    const val TURN_THROUGH = 2
    const val TURN_RIGHT = 4
    const val TURN_REVERSE = 8
    const val DECOR_RADIUS_M = 200f

    /** v1.14: kode permukaan jalan OSM (`surface`). */
    const val SURFACE_ASPHALT = 0
    const val SURFACE_CONCRETE = 1
    const val SURFACE_PAVING = 2
    const val SURFACE_UNPAVED = 3

    fun surfaceShade(surface: Int): Float = when (surface) {
        SURFACE_CONCRETE -> 1.14f
        SURFACE_PAVING -> 0.88f
        SURFACE_UNPAVED -> 0.76f
        else -> 1.0f
    }

    /** v1.11: lebar per lajur & bahu jalan utama bila tag `lanes` ada. */
    const val LANE_M = 3.2f
    const val SHOULDER_M = 1f
    /** Maksimum jumlah lajur OSM yang didukung penuh (1..12, selaras OverpassClient.lanesOf). */
    const val MAX_LANES = 12
    const val LANE_MARK_RADIUS_M = 250f
    private const val LANE_DASH_LEN_M = 3.0f
    private const val LANE_DASH_GAP_M = 5.0f
    private const val LANE_JUNCTION_CLEAR_M = 3.5f

    /** Jumlah lajur efektif untuk marka & pencocokan lajur: dari tag `lanes` (1..12) bila ada, selain itu konservatif per kelas. */
    fun effectiveLanes(type: String, tagLanes: Int): Int = when {
        widthOf(type) <= 0f -> 0
        tagLanes > 0 -> tagLanes.coerceIn(1, MAX_LANES)
        type == "motorway" || type == "trunk" || type == "primary" || type == "secondary" -> 2
        else -> 1
    }

    /** Lebar badan lajur (meter) tanpa bahu jalan, agar pembagi lajur seragam tepat selebar lajur kendaraan. */
    fun bodyWidthOf(type: String, tagLanes: Int, tagWidthM: Float = 0f): Float {
        val w = widthOf(type, tagLanes, tagWidthM)
        if (w <= 0f) return 0f
        if (tagWidthM > 0f) return w.coerceAtLeast(2.5f)
        val hasShoulder = (tagLanes > 0 && FeaturePoints.isMajor(type)) || (tagLanes <= 0 && type == "motorway")
        return (w - if (hasShoulder) SHOULDER_M else 0f).coerceAtLeast(2.5f)
    }

    /** Lebar jalan (meter): dari tag fisik `width` OSM bila wajar, selain itu dari `lanes` (1..12), selain itu per kelas `highway`. */
    fun widthOf(type: String, lanes: Int, tagWidthM: Float = 0f): Float {
        val base = widthOf(type)
        if (base <= 0f) return 0f
        if (tagWidthM > 0f) {
            val minByLanes = if (lanes > 0) lanes.coerceIn(1, MAX_LANES) * 2.5f else 2.5f
            return tagWidthM.coerceIn(minByLanes, 42f)
        }
        if (lanes <= 0) return base
        return lanes.coerceIn(1, MAX_LANES) * LANE_M + if (FeaturePoints.isMajor(type)) SHOULDER_M else 0f
    }

    /** Lebar jalan dari objek [RoadWay] (mengutamakan tag `width` & `lanes` 1..12 dari OSM). */
    fun widthOf(way: RoadWay): Float = widthOf(way.type, way.lanes, way.widthM)

    /** Lebar jalan (meter) per tipe `highway`; 0 = tidak digambar. */
    fun widthOf(type: String): Float = when (type) {
        "motorway" -> 10f
        "trunk", "primary" -> 8f
        "secondary" -> 7f
        "tertiary" -> 6f
        "motorway_link", "trunk_link", "primary_link", "secondary_link", "tertiary_link" -> 5f
        "residential", "unclassified", "living_street" -> 5f
        "service" -> 3.5f
        else -> 0f
    }

    fun eastM(lon: Double, lon0: Double, lat0: Double): Double = (lon - lon0) * RAD * EARTH_R * cos(lat0 * RAD)
    fun northM(lat: Double, lat0: Double): Double = (lat - lat0) * RAD * EARTH_R
    fun lonOf(east: Double, lon0: Double, lat0: Double): Double = lon0 + east / (EARTH_R * cos(lat0 * RAD)) / RAD
    fun latOf(north: Double, lat0: Double): Double = lat0 + north / EARTH_R / RAD

    /**
     * Bangun mesh untuk ruas yang punya titik dalam [radiusM] dari origin. Simpang = titik yang dipakai ≥ 2 ruas
     * (atau ujung ruas) → tutup segi delapan supaya sambungan tanpa celah; tikungan → tutup juga.
     * Berhenti rapi bila melebihi [maxVerts].
     */
    fun build(
        ways: List<RoadWay>, originLat: Double, originLon: Double, radiusM: Double, maxVerts: Int, version: Int,
        /** v1.11: penyeberangan & perlintasan kereta → marka zebra / rel melintang di atas jalan. */
        marks: List<RoadFeature> = emptyList(),
        /** v1.13: gambar marka pembagi multi-lajur (putus-putus & pemisah ganda 2 arah) dalam radius 250 m. */
        drawLaneMarks: Boolean = false
    ): RoadMesh {
        val out = FloatArray(maxVerts * FLOATS_PER_VERT)
        val w = Writer(out, maxVerts)

        // proyeksi + filter
        val xs = ArrayList<FloatArray>(ways.size)
        val ws = ArrayList<Float>(ways.size)
        val kinds = ArrayList<RoadWay>(ways.size)
        val r2 = radiusM * radiusM
        for (way in ways) {
            val width = widthOf(way)
            if (width <= 0f || way.nodeCount < 2) continue
            val p = FloatArray(way.nodeCount * 2)
            var near = false
            for (i in 0 until way.nodeCount) {
                val e = eastM(way.coords[2 * i + 1], originLon, originLat)
                val n = northM(way.coords[2 * i], originLat)
                p[2 * i] = e.toFloat(); p[2 * i + 1] = n.toFloat()
                if (e * e + n * n <= r2) near = true
            }
            if (!near) continue
            xs.add(p); ws.add(width); kinds.add(way)
        }

        // lapisan tepi (marka putih) lalu permukaan, dikelompokkan per bucket layer (0=<0, 1=0, 2=>0)
        val eStart = IntArray(3); val eCount = IntArray(3)
        val sStart = IntArray(3); val sCount = IntArray(3)
        for (b in 0..2) {
            eStart[b] = w.count
            for (k in xs.indices) if (LayerBuckets.bucketOf(kinds[k].layer) == b) segments(w, xs[k], ws[k] + EDGE_EXTRA_M, Z_EDGE, 1f)
            eCount[b] = w.count - eStart[b]
        }
        val edgeVerts = w.count
        for (b in 0..2) {
            sStart[b] = w.count
            for (k in xs.indices) {
                if (LayerBuckets.bucketOf(kinds[k].layer) != b) continue
                val sh = surfaceShade(kinds[k].surface)
                segments(w, xs[k], ws[k], Z_SURFACE, sh)
                val p = xs[k]
                for (i in 0 until p.size / 2) cap(w, p[2 * i], p[2 * i + 1], ws[k] / 2f, Z_SURFACE, sh)
            }
            sCount[b] = w.count - sStart[b]
        }
        val buckets = LayerBuckets(eStart, eCount, sStart, sCount)
        // v1.13 / v1.13.2: marka pembagi multi-lajur (1..12 lajur, lanes:forward/backward asimetris, hormati lane_markings=no)
        val laneMarkStart = w.count
        if (drawLaneMarks) {
            val laneBudget = (maxVerts * 0.72f).toInt()
            val lr2 = LANE_MARK_RADIUS_M * LANE_MARK_RADIUS_M
            for (k in xs.indices) {
                if (w.count >= laneBudget) break
                val way = kinds[k]
                if (!way.laneMarkings) continue
                val nLanes = effectiveLanes(way.type, way.lanes)
                if (nLanes < 2) continue
                val isOneway = way.maxFwd < 0 || way.maxBwd < 0
                val fwdLanes = if (isOneway) nLanes else splitForwardLanes(nLanes, way.lanesFwd, way.lanesBwd)
                val bodyW = bodyWidthOf(way.type, way.lanes, way.widthM)
                laneDividers(w, xs[k], bodyW, nLanes,
                    isOneway = isOneway, fwdLanes = fwdLanes,
                    isMajor = FeaturePoints.isMajor(way.type), r2 = lr2, budget = laneBudget)
                val turns = way.turnLanes
                if (turns != null && turns.isNotEmpty() && w.count < laneBudget) {
                    turnArrows(w, xs[k], bodyW, nLanes, turns, DECOR_RADIUS_M * DECOR_RADIUS_M, laneBudget)
                }
            }
        }
        // v1.11 / v1.14: zebra (putih) → polisi tidur 3D (kuning belang) → rel (baja terang + ballast) → dekoratif → dinding
        val markStart = w.count
        val r2m = (radiusM * radiusM).toFloat()
        for (m in marks) if (m.kind == FeatureKind.CROSSING) crossingAt(w, m, originLat, originLon, xs, ws, r2m, rail = false)
        val bumpStart = w.count
        for (m in marks) if (m.kind == FeatureKind.BUMP) bumpAt(w, m, originLat, originLon, xs, ws, r2m)
        val railStart = w.count
        for (m in marks) if (m.kind == FeatureKind.RAIL) crossingAt(w, m, originLat, originLon, xs, ws, r2m, rail = true)
        // v1.15: jalur khusus busway/BRT → jalur sepeda → trotoar (radius 200 m, anggaran di bawah dinding)
        val decorBudget = (maxVerts * 0.88f).toInt()
        val dr2 = DECOR_RADIUS_M * DECOR_RADIUS_M
        val busStart = w.count
        if (drawLaneMarks) {
            for (k in xs.indices) {
                if (w.count >= decorBudget) break
                val way = kinds[k]
                if (way.busLaneMask == 0) continue
                val nLanes = effectiveLanes(way.type, way.lanes)
                if (nLanes >= 1) busLanes(w, xs[k], bodyWidthOf(way.type, way.lanes, way.widthM), nLanes, way.busLaneMask, dr2, decorBudget)
            }
        }
        val cycleStart = w.count
        if (drawLaneMarks) {
            for (k in xs.indices) {
                if (w.count >= decorBudget) break
                val mask = kinds[k].cyclewayMask
                if (mask != 0) sideStrips(w, xs[k], ws[k] / 2f + 0.25f, 1.1f, mask, Z_CYCLE, 1.0f, dr2, decorBudget)
            }
        }
        val sidewalkStart = w.count
        if (drawLaneMarks) {
            for (k in xs.indices) {
                if (w.count >= decorBudget) break
                val mask = kinds[k].sidewalkMask
                if (mask != 0) {
                    val extra = if (kinds[k].cyclewayMask != 0) 1.35f else 0.25f
                    sideStrips(w, xs[k], ws[k] / 2f + extra, 0.95f, mask, Z_SIDEWALK, 0.96f, dr2, decorBudget)
                }
            }
        }
        val wallStart = w.count
        val wFirst = ArrayList<Int>(); val wCount = ArrayList<Int>(); val wLines = ArrayList<FloatArray>(); val wHalf = ArrayList<Float>()
        for (k in xs.indices) {
            val way = kinds[k]
            if (!way.tunnel && !way.bridge) continue
            val f = w.count
            walls(w, xs[k], ws[k], if (way.tunnel) TUNNEL_WALL_M else BRIDGE_WALL_M)
            if (w.count > f) { wFirst.add(f); wCount.add(w.count - f); wLines.add(xs[k]); wHalf.add(ws[k] / 2f) }
        }
        val wallWays = if (wFirst.isEmpty()) WallWays.EMPTY
        else WallWays(wFirst.toIntArray(), wCount.toIntArray(), wLines.toTypedArray(), wHalf.toFloatArray())
        var nearest = Float.POSITIVE_INFINITY
        var nearestHalfW = 0f
        for ((k, p) in xs.withIndex()) for (i in 0 until p.size / 2 - 1) {
            val d = distanceToSegment(0f, 0f, p[2 * i], p[2 * i + 1], p[2 * i + 2], p[2 * i + 3])
            if (d < nearest) { nearest = d; nearestHalfW = ws[k] / 2f }
        }
        return RoadMesh(originLat, originLon, out, w.count, edgeVerts, version, nearest, markStart, railStart, wallStart,
            wallWays, nearestHalfW, laneMarkStart, bumpStart, buckets, busStart, cycleStart, sidewalkStart)
    }

    const val ZEBRA_STRIPE_M = 0.5f
    const val ZEBRA_GAP_M = 0.5f
    const val ZEBRA_LEN_M = 3f
    const val RAIL_GAUGE_M = 1.067f       // rel KAI (cape gauge)
    const val RAIL_W_M = 0.12f
    const val MARK_SNAP_M = 15f
    const val BRIDGE_WALL_M = 0.9f
    /** v1.12 (P1-6): dinding terowongan 2,6 m bertutup atas + balok portal tiap 25 m (tidak menelan layar seperti parit 5 m). */
    const val TUNNEL_WALL_M = 2.6f
    private const val TUNNEL_PORTAL_Z = 4.6f
    private const val TUNNEL_PORTAL_STEP_M = 25f
    /** Marka 3,2 cm di atas tepi (2 cm di atas aspal): bebas z-fighting Mali dan di bawah karpet (0,044) & rute (0,076). */
    const val Z_MARK = 0.032f

    /**
     * Zebra: garis 0,5 m searah jalan, berjarak 0,5 m, selebar pita jalan, panjang 3 m. Rel: 2 batang melintang
     * (lebar rel KAI) + bantalan gelap sepanjang lebar jalan. Hanya bila ruas terdekat ≤ [MARK_SNAP_M].
     */
    private fun crossingAt(w: Writer, m: RoadFeature, lat0: Double, lon0: Double,
                           xs: List<FloatArray>, ws: List<Float>, r2: Float, rail: Boolean) {
        val px = eastM(m.lon, lon0, lat0).toFloat(); val py = northM(m.lat, lat0).toFloat()
        if (px * px + py * py > r2) return
        var best = MARK_SNAP_M; var ux = 0f; var uy = 0f; var width = 0f; var cx = px; var cy = py
        for ((k, p) in xs.withIndex()) for (i in 0 until p.size / 2 - 1) {
            val x0 = p[2 * i]; val y0 = p[2 * i + 1]; val dx = p[2 * i + 2] - x0; val dy = p[2 * i + 3] - y0
            val l2 = dx * dx + dy * dy
            if (l2 < 1e-4f) continue
            val t = (((px - x0) * dx + (py - y0) * dy) / l2).coerceIn(0f, 1f)
            val qx = x0 + t * dx; val qy = y0 + t * dy
            val d = sqrt((qx - px) * (qx - px) + (qy - py) * (qy - py))
            if (d < best) {
                best = d; val l = sqrt(l2); ux = dx / l; uy = dy / l; width = ws[k]; cx = qx; cy = qy
            }
        }
        if (width <= 0f) return
        val vx = -uy; val vy = ux                      // melintang jalan
        if (!rail) {
            val pitch = ZEBRA_STRIPE_M + ZEBRA_GAP_M
            val n = ((width - ZEBRA_GAP_M) / pitch).toInt().coerceAtLeast(1)
            val start = -(n * pitch - ZEBRA_GAP_M) / 2f + ZEBRA_STRIPE_M / 2f
            for (s in 0 until n) {
                val o = start + s * pitch
                rect(w, cx + vx * o, cy + vy * o, ux, uy, ZEBRA_LEN_M / 2f, ZEBRA_STRIPE_M / 2f, Z_MARK)
            }
        } else {
            // v1.12 (P1-7): jalur rel melampaui bahu jalan (+10 m), ballast gelap + bantalan berkala + 2 batang baja terang
            val half = width / 2f + 10f
            rect(w, cx, cy, vx, vy, half, 1.3f, Z_RAIL_BED, shade = 0.38f)               // ballast gelap
            var s = -half + 0.5f
            while (s <= half - 0.5f) {
                rect(w, cx + vx * s, cy + vy * s, ux, uy, 0.95f, 0.14f, Z_RAIL_BED + 0.004f, shade = 0.62f)
                s += 0.95f
            }
            for (sgn in intArrayOf(-1, 1)) {
                val o = sgn * RAIL_GAUGE_M / 2f
                rect(w, cx + ux * o, cy + uy * o, vx, vy, half, RAIL_W_M / 2f, Z_MARK, shade = 1f)
            }
        }
    }

    /**
     * Jumlah lajur arah maju (a→b, sisi kiri LHT) pada jalan 2 arah dengan total [nLanes].
     * Mengutamakan tag OSM `lanes:forward` / `lanes:backward` bila ada (mendukung jalan asimetris mis. 2+1 atau 3+2),
     * selain itu dibagi dua seimbang.
     */
    fun splitForwardLanes(nLanes: Int, lanesFwd: Int, lanesBwd: Int): Int = when {
        lanesFwd in 1 until nLanes -> lanesFwd
        lanesBwd in 1 until nLanes -> nLanes - lanesBwd
        else -> (nLanes / 2).coerceAtLeast(1)
    }

    /**
     * v1.13 / v1.13.2: gambar [nLanes] - 1 garis pembagi lajur sepanjang ruas [p].
     * - Searah (`isOneway`): semua garis putus-putus (3 m isi, 5 m jeda, `shade = 0,86`).
     * - Dua arah (`!isOneway`): batas antara [fwdLanes] lajur kiri (a→b, sisi `+nx` LHT) dan sisanya lajur kanan (b→a)
     *   digambar sebagai garis ganda solid putih (`shade = 0,94`, untuk jalan utama atau ≥ 3 lajur); sisanya putus-putus.
     * - Ujung ruas dipangkas [LANE_JUNCTION_CLEAR_M] agar simpang tetap bersih.
     */
    private fun laneDividers(
        w: Writer, p: FloatArray, bodyW: Float, nLanes: Int, isOneway: Boolean, fwdLanes: Int, isMajor: Boolean, r2: Float, budget: Int
    ) {
        val segs = p.size / 2 - 1
        if (segs <= 0) return
        val laneW = bodyW / nLanes
        val step = LANE_DASH_LEN_M + LANE_DASH_GAP_M
        // d berjalan dari tepi kiri (+bodyW/2 sepanjang nx) ke tepi kanan (-bodyW/2) → d == fwdLanes tepat di batas 2 arah LHT
        for (d in 1 until nLanes) {
            if (w.count >= budget) return
            val latOff = bodyW / 2f - d * laneW
            val isDoubleSolid = !isOneway && d == fwdLanes && (nLanes >= 3 || isMajor)
            var distAcc = 0f
            for (i in 0 until segs) {
                if (w.count >= budget) return
                val x0 = p[2 * i]; val y0 = p[2 * i + 1]; val x1 = p[2 * i + 2]; val y1 = p[2 * i + 3]
                val dx = x1 - x0; val dy = y1 - y0
                val len = sqrt(dx * dx + dy * dy)
                if (len < 1e-3f) continue
                val mx = (x0 + x1) * 0.5f; val my = (y0 + y1) * 0.5f
                if (mx * mx + my * my > r2) { distAcc += len; continue }
                val ux = dx / len; val uy = dy / len
                val nx = -uy; val ny = ux
                val startTrim = if (i == 0) LANE_JUNCTION_CLEAR_M else 0f
                val endTrim = if (i == segs - 1) LANE_JUNCTION_CLEAR_M else 0f
                val t0 = startTrim; val t1 = len - endTrim
                if (t1 > t0 + 0.5f) {
                    if (isDoubleSolid) {
                        val mid = (t0 + t1) * 0.5f; val hl = (t1 - t0) * 0.5f
                        val cx = x0 + ux * mid; val cy = y0 + uy * mid
                        rect(w, cx + nx * (latOff - 0.095f), cy + ny * (latOff - 0.095f), ux, uy, hl, 0.055f, Z_LANE_MARK, 0.94f)
                        rect(w, cx + nx * (latOff + 0.095f), cy + ny * (latOff + 0.095f), ux, uy, hl, 0.055f, Z_LANE_MARK, 0.94f)
                    } else {
                        val ox = nx * latOff; val oy = ny * latOff
                        var pos = kotlin.math.ceil(((distAcc + t0) / step).toDouble()).toFloat() * step - distAcc
                        if (pos - step + LANE_DASH_LEN_M > t0 + 0.4f) pos -= step
                        while (pos < t1 && w.count < budget) {
                            val a = maxOf(pos, t0)
                            val b = minOf(pos + LANE_DASH_LEN_M, t1)
                            if (b - a >= 0.4f) {
                                val mid = (a + b) * 0.5f
                                rect(w, x0 + ux * mid + ox, y0 + uy * mid + oy, ux, uy, (b - a) * 0.5f, 0.065f, Z_LANE_MARK, 0.86f)
                            }
                            pos += step
                        }
                    }
                }
                distAcc += len
            }
        }
    }

    /** v1.15: gambar pita lajur khusus bus/BRT (bit k dari kiri `+nx`) pada [Z_BUS_LANE]. */
    private fun busLanes(w: Writer, p: FloatArray, bodyW: Float, nLanes: Int, mask: Int, r2: Float, budget: Int) {
        val laneW = bodyW / nLanes
        val segs = p.size / 2 - 1
        for (l in 0 until nLanes) {
            if ((mask and (1 shl l)) == 0) continue
            val latOff = bodyW / 2f - (l + 0.5f) * laneW
            val hw = laneW * 0.46f
            for (i in 0 until segs) {
                if (w.count >= budget) return
                val x0 = p[2 * i]; val y0 = p[2 * i + 1]; val x1 = p[2 * i + 2]; val y1 = p[2 * i + 3]
                val dx = x1 - x0; val dy = y1 - y0
                val len = sqrt(dx * dx + dy * dy)
                if (len < 1f) continue
                val mx = (x0 + x1) * 0.5f; val my = (y0 + y1) * 0.5f
                if (mx * mx + my * my > r2) continue
                val ux = dx / len; val uy = dy / len; val nx = -uy; val ny = ux
                rect(w, mx + nx * latOff, my + ny * latOff, ux, uy, len * 0.5f, hw, Z_BUS_LANE, 1.0f)
            }
        }
    }

    /** v1.15: gambar pita tepi kiri (`mask & 1`) dan/atau kanan (`mask & 2`) untuk jalur sepeda / trotoar. */
    private fun sideStrips(w: Writer, p: FloatArray, innerOff: Float, stripW: Float, mask: Int, z: Float, shade: Float, r2: Float, budget: Int) {
        val segs = p.size / 2 - 1
        val midOff = innerOff + stripW * 0.5f
        val hw = stripW * 0.5f
        for (i in 0 until segs) {
            if (w.count >= budget) return
            val x0 = p[2 * i]; val y0 = p[2 * i + 1]; val x1 = p[2 * i + 2]; val y1 = p[2 * i + 3]
            val dx = x1 - x0; val dy = y1 - y0
            val len = sqrt(dx * dx + dy * dy)
            if (len < 1f) continue
            val mx = (x0 + x1) * 0.5f; val my = (y0 + y1) * 0.5f
            if (mx * mx + my * my > r2) continue
            val ux = dx / len; val uy = dy / len; val nx = -uy; val ny = ux
            if ((mask and 1) != 0) rect(w, mx + nx * midOff, my + ny * midOff, ux, uy, len * 0.5f, hw, z, shade)
            if ((mask and 2) != 0) rect(w, mx - nx * midOff, my - ny * midOff, ux, uy, len * 0.5f, hw, z, shade)
        }
    }

    /** v1.15: panah marka arah lajur (`turn:lanes`) di 10 m sebelum ujung ruas (0 draw call tambahan, ikut lapisan marka). */
    private fun turnArrows(w: Writer, p: FloatArray, bodyW: Float, nLanes: Int, turns: ByteArray, r2: Float, budget: Int) {
        val segs = p.size / 2 - 1
        if (segs <= 0) return
        val x0 = p[2 * (segs - 1)]; val y0 = p[2 * (segs - 1) + 1]
        val x1 = p[2 * segs]; val y1 = p[2 * segs + 1]
        val dx = x1 - x0; val dy = y1 - y0
        val len = sqrt(dx * dx + dy * dy)
        if (len < 8f) return
        val ux = dx / len; val uy = dy / len; val nx = -uy; val ny = ux
        val pos = (len - 10f).coerceAtLeast(len * 0.35f)
        val ax = x0 + ux * pos; val ay = y0 + uy * pos
        if (ax * ax + ay * ay > r2) return
        val laneW = bodyW / nLanes
        val count = minOf(nLanes, turns.size)
        for (l in 0 until count) {
            if (w.count >= budget) return
            val m = turns[l].toInt()
            if (m == 0) continue
            val latOff = bodyW / 2f - (l + 0.5f) * laneW
            val cx = ax + nx * latOff; val cy = ay + ny * latOff
            // Batang panah utama (panjang 2,6 m, lebar 0,24 m)
            rect(w, cx, cy, ux, uy, 1.3f, 0.12f, Z_LANE_MARK, 0.90f)
            if ((m and TURN_THROUGH) != 0) {
                // Kepala panah lurus (segitiga menunjuk +u)
                val bx = cx + ux * 1.15f; val by = cy + uy * 1.15f
                w.tri(bx + ux * 0.95f, by + uy * 0.95f, bx + nx * 0.45f, by + ny * 0.45f, bx - nx * 0.45f, by - ny * 0.45f, Z_LANE_MARK, 0.92f)
            }
            if ((m and TURN_LEFT) != 0) {
                // Cabang kiri (+nx)
                val hx = cx + ux * 0.7f + nx * 0.45f; val hy = cy + uy * 0.7f + ny * 0.45f
                rect(w, hx, hy, nx, ny, 0.45f, 0.12f, Z_LANE_MARK, 0.90f)
                w.tri(hx + nx * 0.85f, hy + ny * 0.85f, hx + ux * 0.36f, hy + uy * 0.36f, hx - ux * 0.36f, hy - uy * 0.36f, Z_LANE_MARK, 0.92f)
            }
            if ((m and TURN_RIGHT) != 0) {
                // Cabang kanan (-nx)
                val hx = cx + ux * 0.7f - nx * 0.45f; val hy = cy + uy * 0.7f - ny * 0.45f
                rect(w, hx, hy, -nx, -ny, 0.45f, 0.12f, Z_LANE_MARK, 0.90f)
                w.tri(hx - nx * 0.85f, hy - ny * 0.85f, hx + ux * 0.36f, hy + uy * 0.36f, hx - ux * 0.36f, hy - uy * 0.36f, Z_LANE_MARK, 0.92f)
            }
            if ((m and TURN_REVERSE) != 0) {
                // U-turn LHT melengkung ke kanan (-nx) lalu balik (-u)
                rect(w, cx + ux * 1.1f - nx * 0.35f, cy + uy * 1.1f - ny * 0.35f, -nx, -ny, 0.35f, 0.11f, Z_LANE_MARK, 0.90f)
                rect(w, cx + ux * 0.55f - nx * 0.65f, cy + uy * 0.55f - ny * 0.65f, ux, uy, 0.55f, 0.11f, Z_LANE_MARK, 0.90f)
            }
        }
    }

    /** v1.14: polisi tidur 3D — 3 strip belang melintang selebar jalan pada [Z_BUMP]. */
    private fun bumpAt(w: Writer, m: RoadFeature, lat0: Double, lon0: Double,
                       xs: List<FloatArray>, ws: List<Float>, r2: Float) {
        val px = eastM(m.lon, lon0, lat0).toFloat(); val py = northM(m.lat, lat0).toFloat()
        if (px * px + py * py > r2) return
        var best = MARK_SNAP_M; var ux = 0f; var uy = 0f; var width = 0f; var cx = px; var cy = py
        for ((k, p) in xs.withIndex()) for (i in 0 until p.size / 2 - 1) {
            val x0 = p[2 * i]; val y0 = p[2 * i + 1]; val dx = p[2 * i + 2] - x0; val dy = p[2 * i + 3] - y0
            val l2 = dx * dx + dy * dy
            if (l2 < 1e-4f) continue
            val t = (((px - x0) * dx + (py - y0) * dy) / l2).coerceIn(0f, 1f)
            val qx = x0 + t * dx; val qy = y0 + t * dy
            val d = sqrt((qx - px) * (qx - px) + (qy - py) * (qy - py))
            if (d < best) {
                best = d; val l = sqrt(l2); ux = dx / l; uy = dy / l; width = ws[k]; cx = qx; cy = qy
            }
        }
        if (width <= 0f) return
        val vx = -uy; val vy = ux
        val hl = width * 0.46f
        for (s in -1..1) {
            val o = s * 0.44f
            rect(w, cx + ux * o, cy + uy * o, vx, vy, hl, 0.11f, Z_BUMP, shade = if (s == 0) 1.0f else 0.85f)
        }
    }

    /** Persegi panjang berpusat (cx, cy), sumbu panjang (ax, ay) setengah-panjang [hl], setengah-lebar [hw]. */
    private fun rect(w: Writer, cx: Float, cy: Float, ax: Float, ay: Float, hl: Float, hw: Float, z: Float, shade: Float = 1f) {
        val bx = -ay; val by = ax
        val x0 = cx - ax * hl - bx * hw; val y0 = cy - ay * hl - by * hw
        val x1 = cx + ax * hl - bx * hw; val y1 = cy + ay * hl - by * hw
        val x2 = cx + ax * hl + bx * hw; val y2 = cy + ay * hl + by * hw
        val x3 = cx - ax * hl + bx * hw; val y3 = cy - ay * hl + by * hw
        w.tri(x0, y0, x1, y1, x2, y2, z, shade); w.tri(x0, y0, x2, y2, x3, y3, z, shade)
    }

    /** Dinding tegak di kedua tepi pita + tutup atas tipis (terlihat dari CAM_TOP); terowongan + balok portal tiap 25 m. */
    private fun walls(w: Writer, p: FloatArray, width: Float, h: Float) {
        val off = width / 2f + 0.15f
        val isTunnel = h >= 2f
        val capHalf = if (isTunnel) 0.14f else 0.15f
        var distAcc = 0f
        var nextPortal = 4f
        for (i in 0 until p.size / 2 - 1) {
            val x0 = p[2 * i]; val y0 = p[2 * i + 1]; val x1 = p[2 * i + 2]; val y1 = p[2 * i + 3]
            val dx = x1 - x0; val dy = y1 - y0
            val len = sqrt(dx * dx + dy * dy)
            if (len < 1e-3f) continue
            val ux = dx / len; val uy = dy / len
            val nx = -uy; val ny = ux
            for (sgn in intArrayOf(-1, 1)) {
                val ox = nx * off * sgn; val oy = ny * off * sgn
                w.quadV(x0 + ox, y0 + oy, x1 + ox, y1 + oy, h, WALL_SHADE)
                val tx = nx * capHalf * sgn; val ty = ny * capHalf * sgn
                w.tri(x0 + ox - tx, y0 + oy - ty, x1 + ox - tx, y1 + oy - ty, x1 + ox + tx, y1 + oy + ty, h)
                w.tri(x0 + ox - tx, y0 + oy - ty, x1 + ox + tx, y1 + oy + ty, x0 + ox + tx, y0 + oy + ty, h)
            }
            if (isTunnel) {
                while (nextPortal <= distAcc + len) {
                    val t = nextPortal - distAcc
                    val px = x0 + ux * t; val py = y0 + uy * t
                    // balok portal tipis melintang di atas (z = 4,6 m) + 2 pilar pendek dari dinding (2,6 → 4,6 m)
                    rect(w, px, py, nx, ny, off + capHalf, 0.24f, TUNNEL_PORTAL_Z, shade = 0.85f)
                    for (sgn in intArrayOf(-1, 1)) {
                        val ox = nx * off * sgn; val oy = ny * off * sgn
                        w.quadVRange(px + ox - ux * 0.2f, py + oy - uy * 0.2f, px + ox + ux * 0.2f, py + oy + uy * 0.2f,
                            h, TUNNEL_PORTAL_Z, WALL_SHADE)
                    }
                    nextPortal += TUNNEL_PORTAL_STEP_M
                }
                distAcc += len
            }
        }
    }

    private const val WALL_SHADE = 0.72f

    private fun segments(w: Writer, p: FloatArray, width: Float, z: Float, shade: Float = 1f) {
        val hw = width / 2f
        for (i in 0 until p.size / 2 - 1) {
            val x0 = p[2 * i]; val y0 = p[2 * i + 1]; val x1 = p[2 * i + 2]; val y1 = p[2 * i + 3]
            val dx = x1 - x0; val dy = y1 - y0
            val len = sqrt(dx * dx + dy * dy)
            if (len < 1e-3f) continue
            val nx = -dy / len * hw; val ny = dx / len * hw
            w.tri(x0 + nx, y0 + ny, x0 - nx, y0 - ny, x1 - nx, y1 - ny, z, shade)
            w.tri(x0 + nx, y0 + ny, x1 - nx, y1 - ny, x1 + nx, y1 + ny, z, shade)
        }
    }

    private fun cap(w: Writer, cx: Float, cy: Float, r: Float, z: Float, shade: Float = 1f) {
        for (s in 0 until CAP_SIDES) {
            val a0 = 2 * PI * s / CAP_SIDES; val a1 = 2 * PI * (s + 1) / CAP_SIDES
            w.tri(cx, cy, cx + r * cos(a0).toFloat(), cy + r * sin(a0).toFloat(),
                cx + r * cos(a1).toFloat(), cy + r * sin(a1).toFloat(), z, shade)
        }
    }

    private class Writer(val out: FloatArray, val max: Int) {
        var count = 0
        fun tri(ax: Float, ay: Float, bx: Float, by: Float, cx: Float, cy: Float, z: Float, shade: Float = 1f) {
            if (count + 3 > max) return
            v(ax, ay, z, shade); v(bx, by, z, shade); v(cx, cy, z, shade)
        }
        /** Quad tegak dari (ax,ay)→(bx,by), tinggi [z0]..[z1]. */
        fun quadVRange(ax: Float, ay: Float, bx: Float, by: Float, z0: Float, z1: Float, shade: Float) {
            if (count + 6 > max) return
            v(ax, ay, z0, shade); v(bx, by, z0, shade); v(bx, by, z1, shade)
            v(ax, ay, z0, shade); v(bx, by, z1, shade); v(ax, ay, z1, shade)
        }
        /** Quad tegak dari (ax,ay)→(bx,by), tinggi 0..[h]. */
        fun quadV(ax: Float, ay: Float, bx: Float, by: Float, h: Float, shade: Float) =
            quadVRange(ax, ay, bx, by, 0f, h, shade)
        private fun v(x: Float, y: Float, z: Float, shade: Float) {
            val o = count * FLOATS_PER_VERT
            out[o] = x; out[o + 1] = y; out[o + 2] = z; out[o + 3] = shade
            count++
        }
    }

    /** Jarak (m) titik (x,y) ke ruas terdekat di mesh-space; untuk uji. */
    fun distanceToSegment(px: Float, py: Float, x0: Float, y0: Float, x1: Float, y1: Float): Float {
        val dx = x1 - x0; val dy = y1 - y0
        val l2 = dx * dx + dy * dy
        val t = if (l2 <= 0f) 0f else (((px - x0) * dx + (py - y0) * dy) / l2).coerceIn(0f, 1f)
        val qx = x0 + t * dx - px; val qy = y0 + t * dy - py
        return sqrt(qx * qx + qy * qy).let { abs(it) }
    }
}
