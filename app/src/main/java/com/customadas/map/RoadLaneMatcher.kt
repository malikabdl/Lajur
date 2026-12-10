package com.customadas.map

import com.customadas.assist.SpeedLimit
import com.customadas.render.ObjectShapes
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * Segmen jalan OSM untuk map-matching 3D & pelacakan lajur aktif (v1.13).
 * Dibangun di thread latar [MapRoads] bersama [RoadMesh]; array datar agar [RoadLaneMatcher] bebas alokasi.
 * [onewayDir]: 0 = dua arah, +1 = searah a→b saja, −1 = searah b→a saja.
 */
class RoadSnapSegments(
    val originLat: Double,
    val originLon: Double,
    val ax: FloatArray,
    val ay: FloatArray,
    val bx: FloatArray,
    val by: FloatArray,
    val ux: FloatArray,
    val uy: FloatArray,
    val halfW: FloatArray,
    val bodyHalfW: FloatArray,
    val lanes: IntArray,
    val fwdLanes: IntArray,
    val onewayDir: ByteArray,
    val hasMarkings: BooleanArray,
    val layer: ByteArray,
    val surface: ByteArray,
    val busLaneMask: IntArray,
    /** v1.16: bitmask sifat ruas (FLAG_ROUNDABOUT, FLAG_ROUGH, FLAG_TOLL, FLAG_LIT_YES, FLAG_LIT_NO, FLAG_STEEP_DOWN, FLAG_STEEP_UP). */
    val flags: ByteArray,
    /** v1.17: batas tinggi kolong OSM `maxheight` per segmen (meter; 0 = tidak ada). */
    val maxHeightM: FloatArray,
    val count: Int
) {
    companion object {
        const val DEFAULT_RADIUS_M = 300.0
        const val FLAG_ROUNDABOUT = 1
        const val FLAG_ROUGH = 2
        const val FLAG_TOLL = 4
        const val FLAG_LIT_YES = 8
        const val FLAG_LIT_NO = 16
        const val FLAG_STEEP_DOWN = 32
        const val FLAG_STEEP_UP = 64

        fun build(ways: List<RoadWay>, originLat: Double, originLon: Double, radiusM: Double = DEFAULT_RADIUS_M): RoadSnapSegments {
            var cap = 0
            for (w in ways) if (RoadGeometry.widthOf(w) > 0f && w.nodeCount >= 2) cap += w.nodeCount - 1
            val ax = FloatArray(cap); val ay = FloatArray(cap)
            val bx = FloatArray(cap); val by = FloatArray(cap)
            val ux = FloatArray(cap); val uy = FloatArray(cap)
            val halfW = FloatArray(cap); val bodyHalfW = FloatArray(cap)
            val lanes = IntArray(cap); val fwdLanes = IntArray(cap)
            val onewayDir = ByteArray(cap); val hasMarkings = BooleanArray(cap)
            val layer = ByteArray(cap); val surface = ByteArray(cap)
            val busLaneMask = IntArray(cap); val flags = ByteArray(cap); val maxHeightM = FloatArray(cap)
            val r2 = radiusM * radiusM
            var c = 0
            for (w in ways) {
                val width = RoadGeometry.widthOf(w)
                if (width <= 0f || w.nodeCount < 2) continue
                val nLanes = RoadGeometry.effectiveLanes(w.type, w.lanes).coerceIn(1, RoadGeometry.MAX_LANES)
                val bodyW = RoadGeometry.bodyWidthOf(w.type, w.lanes, w.widthM)
                val ow: Byte = when {
                    w.maxBwd < 0 && w.maxFwd >= 0 -> 1
                    w.maxFwd < 0 && w.maxBwd >= 0 -> -1
                    else -> 0
                }
                val fLanes = if (ow != 0.toByte()) nLanes else RoadGeometry.splitForwardLanes(nLanes, w.lanesFwd, w.lanesBwd)
                val lay = w.layer.coerceIn(-5, 5).toByte()
                val surf = w.surface.toByte()
                val busM = w.busLaneMask
                var fl = 0
                if (w.roundabout) fl = fl or FLAG_ROUNDABOUT
                if (w.roughRoad) fl = fl or FLAG_ROUGH
                if (w.tollRoad) fl = fl or FLAG_TOLL
                if (w.lit > 0) fl = fl or FLAG_LIT_YES else if (w.lit < 0) fl = fl or FLAG_LIT_NO
                if (w.steepIncline < 0) fl = fl or FLAG_STEEP_DOWN else if (w.steepIncline > 0) fl = fl or FLAG_STEEP_UP
                val flByte = fl.toByte()
                var pe = 0.0; var pn = 0.0
                for (i in 0 until w.nodeCount) {
                    val e = RoadGeometry.eastM(w.coords[2 * i + 1], originLon, originLat)
                    val n = RoadGeometry.northM(w.coords[2 * i], originLat)
                    if (i > 0 && (pe * pe + pn * pn <= r2 || e * e + n * n <= r2)) {
                        val dx = (e - pe).toFloat(); val dy = (n - pn).toFloat()
                        val len = sqrt(dx * dx + dy * dy)
                        if (len >= 0.5f) {
                            ax[c] = pe.toFloat(); ay[c] = pn.toFloat()
                            bx[c] = e.toFloat(); by[c] = n.toFloat()
                            ux[c] = dx / len; uy[c] = dy / len
                            halfW[c] = width * 0.5f
                            bodyHalfW[c] = bodyW * 0.5f
                            lanes[c] = nLanes
                            fwdLanes[c] = fLanes
                            onewayDir[c] = ow
                            hasMarkings[c] = w.laneMarkings && nLanes >= 2
                            layer[c] = lay
                            surface[c] = surf
                            busLaneMask[c] = busM
                            flags[c] = flByte
                            maxHeightM[c] = w.maxHeightM
                            c++
                        }
                    }
                    pe = e; pn = n
                }
            }
            return RoadSnapSegments(originLat, originLon, ax, ay, bx, by, ux, uy, halfW, bodyHalfW, lanes, fwdLanes, onewayDir, hasMarkings, layer, surface, busLaneMask, flags, maxHeightM, c)
        }
    }
}

/**
 * Pencocokan posisi ego ke ruas jalan OSM + pelacakan lajur aktif (`1..N`) berbantuan **Kamera ADAS** (v1.13).
 *
 * - **Zero-allocation** di hot path (`onDrawFrame` / 30 FPS): semua hasil ditulis ke field primitif.
 * - **Jalan 2 arah (Indonesia LHT)**: ego selalu dibatasi pada lajur sisi KIRI arah melaju agar tidak masuk arus lawan.
 * - **Perpindahan lajur `1 ↔ 2 ↔ 3`**:
 *   1. Pemicu utama = **Kamera ADAS**: pergeseran mikro di dalam lajur mengikuti `-laneCenterX` dan pindah lajur
 *      terdeteksi saat `laneCenterX` melompat melintasi marka (*wrap-around* `Δ ≥ 1,4 m` sesudah mendekati marka
 *      `> 0,60 m` atau disertai `ldwState == 1/2`). Menyenggol marka lalu kembali ke tengah tidak memicu pindah.
 *   2. Cadangan = **GPS ber-hysteresis** (`±2,2 m`) bila kamera ADAS tidak melihat marka > `1,5 s`.
 * - Menghasilkan `(shiftE, shiftN)` untuk menggeser mesh peta & fitur OSM secara konsisten, serta jarak tepi jalan
 *   aktual (`leftKerbM`, `rightKerbM`) agar tiang APILL & rambu STOP berdiri tepat di bahu jalan pada lajur mana pun.
 */
class RoadLaneMatcher {

    /** Ruas cocok ditemukan dalam [MAX_DIST_M]. */
    var matched = false
        private set
    /** Jumlah total lajur ruas aktif (1..8). */
    var totalLanes = 1
        private set
    /** Indeks lajur ego saat ini (0 = paling kiri arah melaju .. totalLanes - 1). */
    var egoLaneIndex = 0
        private set
    /** Ruas aktif satu arah? */
    var isOneway = false
        private set
    /** Ruas aktif punya marka pembagi OSM (`totalLanes >= 2`). */
    var hasOsmLaneMarks = false
        private set
    /** Geser halus peta ENU (meter) agar mobil duduk di lajur aktif dan tidak keluar aspal. */
    var shiftE = 0f
        private set
    var shiftN = 0f
        private set
    /** Jarak aktual (meter) dari ego ke luar tepi kiri & kanan jalan (+ margin bahu 0,8 m). */
    var leftKerbM = -ObjectShapes.TL_KERB_X
        private set
    var rightKerbM = -ObjectShapes.TL_KERB_X
        private set
    /**
     * v1.13.1: koordinat X (meter, frame ego, + = kanan) garis pemisah tengah pada jalan 2 arah (Indonesia LHT).
     * `NaN` bila jalan searah, 1 lajur, atau tidak cocok peta. Dipakai mendeteksi kendaraan berlawanan arah.
     */
    var centerDividerX = Float.NaN
        private set
    /** v1.14: tingkat elevasi (`layer`) & permukaan (`surface`) ruas aktif yang sedang dilewati ego. */
    var egoLayer = 0
        private set
    var egoSurface = RoadGeometry.SURFACE_ASPHALT
        private set
    /** v1.16: konteks ruas aktif (bundaran, PJU lit 1/0/-1, jalan rusak, tanjakan/turunan curam, tol). */
    var isRoundabout = false
        private set
    var litState = 0
        private set
    var isRoughRoad = false
        private set
    var steepIncline = 0
        private set
    var isTollRoad = false
        private set
    /** v1.17: batas tinggi kolong ruas aktif (meter; 0 = tidak ada). */
    var egoMaxHeightM = 0f
        private set

    // State internal (semua primitif, tanpa alokasi)
    private var lastSeg = -1
    private var lastSegRef: RoadSnapSegments? = null
    private var lastDir = 0
    private var laneInit = false
    private var smoothInLane = 0f

    // Pelacakan pindah lajur kamera ADAS
    private var hasLastCam = false
    private var lastCamCenterX = 0f
    private var pendingDir = 0         // -1 = menuju kiri, +1 = menuju kanan, 0 = normal
    private var pendingAgeS = 0f
    private var lostDuringCross = false
    private var calmAgeS = 0f
    private var noCamAgeS = 0f
    private var changeCooldownS = 0f

    fun reset() {
        matched = false; totalLanes = 1; egoLaneIndex = 0; isOneway = false; hasOsmLaneMarks = false
        shiftE = 0f; shiftN = 0f
        leftKerbM = -ObjectShapes.TL_KERB_X; rightKerbM = -ObjectShapes.TL_KERB_X
        centerDividerX = Float.NaN
        egoLayer = 0; egoSurface = RoadGeometry.SURFACE_ASPHALT
        isRoundabout = false; litState = 0; isRoughRoad = false; steepIncline = 0; isTollRoad = false; egoMaxHeightM = 0f
        lastSeg = -1; lastSegRef = null; lastDir = 0; laneInit = false; smoothInLane = 0f
        clearCamState()
    }

    private fun clearCamState() {
        hasLastCam = false; lastCamCenterX = 0f; pendingDir = 0; pendingAgeS = 0f
        lostDuringCross = false; calmAgeS = 0f; noCamAgeS = 0f; changeCooldownS = 0f
    }

    /**
     * Perbarui pencocokan jalan & lajur.
     * [egoX], [egoY] = posisi ego dalam meter lokal relatif origin [segs] (timur, utara).
     * [headingDeg] = arah mobil (0 = utara, searah jarum jam).
     * [hasLeft]/[hasRight], [leftNearX]/[rightNearX] = titik marka kamera ADAS terdekat (meter, frame ego).
     * [ldwState] = 0 normal, 1 kiri, 2 kanan.
     */
    fun update(
        segs: RoadSnapSegments?,
        egoX: Float, egoY: Float, headingDeg: Float, dt: Float, laneWidthM: Float,
        hasLeft: Boolean = false, hasRight: Boolean = false,
        leftNearX: Float = 0f, rightNearX: Float = 0f,
        ldwState: Int = 0
    ) {
        val d = dt.coerceIn(0f, 0.2f)
        val ks = if (d <= 0f) 1f else 1f - exp(-d * SHIFT_RATE)
        if (segs == null || segs.count <= 0) {
            decayUnmatched(ks, laneWidthM)
            return
        }
        if (segs !== lastSegRef) {
            lastSeg = -1
            lastSegRef = segs
        }

        // 1. Cari segmen jalan OSM terbaik (jarak + selisih arah + cek oneway + sticky bonus anti-lompat)
        var bestIdx = -1
        var bestDir = 1
        var bestScore = Float.MAX_VALUE
        var bestLat = 0f
        var bestRx = 1f
        var bestRy = 0f

        for (i in 0 until segs.count) {
            val ax = segs.ax[i]; val ay = segs.ay[i]
            val dx = segs.bx[i] - ax; val dy = segs.by[i] - ay
            val l2 = dx * dx + dy * dy
            if (l2 < 1e-4f) continue
            val t = (((egoX - ax) * dx + (egoY - ay) * dy) / l2).coerceIn(0f, 1f)
            val px = ax + t * dx; val py = ay + t * dy
            val vx = egoX - px; val vy = egoY - py
            val dist = sqrt(vx * vx + vy * vy)
            val maxDist = segs.halfW[i] + MAX_EXTRA_DIST_M
            if (dist > maxDist) continue

            val b = SpeedLimit.bearingOf(segs.ux[i], segs.uy[i])
            val dF = SpeedLimit.angleDiff(headingDeg, b)
            val dB = SpeedLimit.angleDiff(headingDeg, b + 180f)
            val dir: Int
            val ang: Float
            if (dF <= dB) { dir = 1; ang = dF } else { dir = -1; ang = dB }
            if (ang >= MAX_ANGLE_DEG) continue
            val ow = segs.onewayDir[i].toInt()
            if (ow != 0 && ow != dir) continue

            var score = dist + ang * ANGLE_WEIGHT
            if (i == lastSeg && dir == lastDir) score -= STICKY_BONUS_M
            else if (matched && segs.layer[i].toInt() != egoLayer) score += LAYER_CHANGE_PENALTY_M
            if (score < bestScore) {
                bestScore = score
                bestIdx = i
                bestDir = dir
                val fx = segs.ux[i] * dir
                val fy = segs.uy[i] * dir
                bestRx = fy
                bestRy = -fx
                bestLat = vx * bestRx + vy * bestRy
            }
        }

        if (bestIdx < 0) {
            decayUnmatched(ks, laneWidthM)
            return
        }

        val nLanes = segs.lanes[bestIdx].coerceIn(1, RoadGeometry.MAX_LANES)
        val oneway = segs.onewayDir[bestIdx].toInt() != 0
        val bodyHalf = segs.bodyHalfW[bestIdx]
        val roadHalf = segs.halfW[bestIdx]
        val laneW = (2f * bodyHalf) / nLanes
        // Indonesia LHT: jalan 2 arah hanya menempati lajur sisi KIRI sesuai jumlah lajur arah ego (mendukung lanes:forward/backward asimetris!)
        val myLanes = when {
            oneway || nLanes <= 1 -> nLanes
            bestDir > 0 -> segs.fwdLanes[bestIdx].coerceIn(1, nLanes - 1)
            else -> (nLanes - segs.fwdLanes[bestIdx]).coerceIn(1, nLanes - 1)
        }
        val minLane = 0
        val maxLane = (myLanes - 1).coerceAtLeast(0)

        val roadChanged = !matched || !laneInit || nLanes != totalLanes || oneway != isOneway
        lastSeg = bestIdx
        lastDir = bestDir
        matched = true
        totalLanes = nLanes
        isOneway = oneway
        hasOsmLaneMarks = segs.hasMarkings[bestIdx]
        egoLayer = segs.layer[bestIdx].toInt()
        egoSurface = segs.surface[bestIdx].toInt()
        val fl = segs.flags[bestIdx].toInt()
        isRoundabout = (fl and RoadSnapSegments.FLAG_ROUNDABOUT) != 0
        isRoughRoad = (fl and RoadSnapSegments.FLAG_ROUGH) != 0
        isTollRoad = (fl and RoadSnapSegments.FLAG_TOLL) != 0
        litState = when {
            (fl and RoadSnapSegments.FLAG_LIT_YES) != 0 -> 1
            (fl and RoadSnapSegments.FLAG_LIT_NO) != 0 -> -1
            else -> 0
        }
        val rawSteep = when {
            (fl and RoadSnapSegments.FLAG_STEEP_DOWN) != 0 -> -1
            (fl and RoadSnapSegments.FLAG_STEEP_UP) != 0 -> 1
            else -> 0
        }
        // Arah tanjakan/turunan OSM mengikuti urutan node a→b; bila ego melaju b→a (bestDir < 0), tandanya dibalik
        steepIncline = rawSteep * bestDir
        egoMaxHeightM = segs.maxHeightM[bestIdx]

        // 2. Pilih lajur awal bila baru masuk ruas / jumlah lajur berubah (lewati lajur khusus busway bila ada)
        val busMask = if (bestDir > 0) segs.busLaneMask[bestIdx] else 0
        if (roadChanged) {
            egoLaneIndex = nearestValidLane(bestLat, bodyHalf, laneW, minLane, maxLane, busMask)
            laneInit = true
            clearCamState()
        } else {
            egoLaneIndex = egoLaneIndex.coerceIn(minLane, maxLane)
        }

        // 3. Fusi Kamera ADAS & cadangan GPS (ditahan saat berputar di bundaran agar tidak salah pindah lajur)
        if (changeCooldownS > 0f) changeCooldownS = (changeCooldownS - d).coerceAtLeast(0f)
        val hasBoth = hasLeft && hasRight
        var inLaneTarget = 0f
        if (isRoundabout) {
            clearCamState()
        } else if (hasBoth) {
            noCamAgeS = 0f
            val camCenterX = (leftNearX + rightNearX) * 0.5f
            val maxMicro = laneW * 0.44f
            inLaneTarget = (-camCenterX).coerceIn(-maxMicro, maxMicro)

            // 3a. Cek dulu apakah terjadi lompatan pusat lajur (wrap-around) dari pendingDir sebelumnya
            var committed = false
            if (changeCooldownS <= 0f && pendingDir != 0) {
                val jump = if (hasLastCam) camCenterX - lastCamCenterX else 0f
                if (pendingDir == -1 && camCenterX < -CROSS_COMMIT_M && (jump < -WRAP_JUMP_M || lostDuringCross)) {
                    if (egoLaneIndex > minLane) egoLaneIndex--
                    pendingDir = 0; lostDuringCross = false; changeCooldownS = CAM_COOLDOWN_S; committed = true
                } else if (pendingDir == 1 && camCenterX > CROSS_COMMIT_M && (jump > WRAP_JUMP_M || lostDuringCross)) {
                    if (egoLaneIndex < maxLane) egoLaneIndex++
                    pendingDir = 0; lostDuringCross = false; changeCooldownS = CAM_COOLDOWN_S; committed = true
                }
            }

            // 3b. Bila belum commit & di luar cooldown, perbarui status persiapan pindah lajur
            if (!committed && changeCooldownS <= 0f) {
                if (ldwState == 1 || camCenterX > APPROACH_THRESH_M) {
                    if (pendingDir != -1) { pendingDir = -1; pendingAgeS = 0f; lostDuringCross = false }
                    else pendingAgeS = 0f
                    calmAgeS = 0f
                } else if (ldwState == 2 || camCenterX < -APPROACH_THRESH_M) {
                    if (pendingDir != 1) { pendingDir = 1; pendingAgeS = 0f; lostDuringCross = false }
                    else pendingAgeS = 0f
                    calmAgeS = 0f
                } else if (pendingDir != 0) {
                    pendingAgeS += d
                    if (pendingAgeS > CROSS_WINDOW_S) {
                        pendingDir = 0; lostDuringCross = false
                    } else if (abs(camCenterX) < CALM_THRESH_M) {
                        // Kembali tenang ke tengah lajur yang sama → batalkan pending (bukan pindah lajur)
                        calmAgeS += d
                        if (calmAgeS >= CALM_RESET_S) { pendingDir = 0; lostDuringCross = false }
                    } else {
                        calmAgeS = 0f
                    }
                }
            }
            lastCamCenterX = camCenterX
            hasLastCam = true
        } else {
            noCamAgeS += d
            if (ldwState == 1) { pendingDir = -1; pendingAgeS = 0f; lostDuringCross = true }
            else if (ldwState == 2) { pendingDir = 1; pendingAgeS = 0f; lostDuringCross = true }
            else if (pendingDir != 0) {
                pendingAgeS += d
                lostDuringCross = true
                if (pendingAgeS > CROSS_WINDOW_S) { pendingDir = 0; lostDuringCross = false }
            }
            hasLastCam = false

            // Cadangan GPS ber-hysteresis bila kamera tidak melihat marka > GPS_FALLBACK_S
            if (noCamAgeS >= GPS_FALLBACK_S && changeCooldownS <= 0f) {
                val curCenter = laneCenter(egoLaneIndex, bodyHalf, laneW)
                if (bestLat < curCenter - GPS_HYST_M && egoLaneIndex > minLane) {
                    egoLaneIndex--
                    changeCooldownS = GPS_COOLDOWN_S
                } else if (bestLat > curCenter + GPS_HYST_M && egoLaneIndex < maxLane) {
                    egoLaneIndex++
                    changeCooldownS = GPS_COOLDOWN_S
                }
            }
        }

        val ki = if (d <= 0f) 1f else 1f - exp(-d * IN_LANE_RATE)
        smoothInLane += (inLaneTarget - smoothInLane) * ki

        // 4. Hitung geser peta (mapShift) agar mobil duduk di desiredLat & hitung kerb kiri/kanan aktual
        val desiredLat = (laneCenter(egoLaneIndex, bodyHalf, laneW) + smoothInLane)
            .coerceIn(-roadHalf + 0.9f, roadHalf - 0.9f)
        val deltaLat = (bestLat - desiredLat).coerceIn(-MAX_SHIFT_M, MAX_SHIFT_M)
        val targetE = deltaLat * bestRx
        val targetN = deltaLat * bestRy
        shiftE += (targetE - shiftE) * ks
        shiftN += (targetN - shiftN) * ks

        leftKerbM = (roadHalf + desiredLat + ObjectShapes.KERB_MARGIN_M).coerceAtLeast(MIN_KERB_M)
        rightKerbM = (roadHalf - desiredLat + ObjectShapes.KERB_MARGIN_M).coerceAtLeast(MIN_KERB_M)
        // Posisi garis pemisah 2 arah relatif terhadap ego (mendukung jalan simetris maupun asimetris lanes:forward/backward)
        val dividerRoadLat = -bodyHalf + myLanes * laneW
        centerDividerX = if (!oneway && nLanes >= 2) dividerRoadLat - desiredLat else Float.NaN
    }

    private fun decayUnmatched(ks: Float, laneWidthM: Float) {
        matched = false
        hasOsmLaneMarks = false
        laneInit = false
        lastSeg = -1
        shiftE += (0f - shiftE) * ks
        shiftN += (0f - shiftN) * ks
        smoothInLane += (0f - smoothInLane) * ks
        val defKerb = ObjectShapes.kerbHalfWidth(0f, laneWidthM)
        leftKerbM = defKerb
        rightKerbM = defKerb
        centerDividerX = Float.NaN
        egoLayer = 0; egoSurface = RoadGeometry.SURFACE_ASPHALT
        isRoundabout = false; litState = 0; isRoughRoad = false; steepIncline = 0; isTollRoad = false; egoMaxHeightM = 0f
        clearCamState()
    }

    private fun laneCenter(idx: Int, bodyHalf: Float, laneW: Float): Float =
        -bodyHalf + (idx + 0.5f) * laneW

    private fun nearestValidLane(lat: Float, bodyHalf: Float, laneW: Float, minLane: Int, maxLane: Int, busMask: Int = 0): Int {
        val raw = ((lat + bodyHalf) / laneW - 0.5f).roundToInt().coerceIn(minLane, maxLane)
        if (busMask == 0 || (busMask and (1 shl raw)) == 0) return raw
        // Cari lajur kendaraan umum terdekat (bukan jalur khusus busway/TransJakarta)
        var best = raw
        var bestDist = Int.MAX_VALUE
        for (l in minLane..maxLane) {
            if ((busMask and (1 shl l)) != 0) continue
            val d = abs(l - raw)
            if (d < bestDist) { bestDist = d; best = l }
        }
        return best
    }

    companion object {
        const val MAX_EXTRA_DIST_M = 10f
        const val MAX_ANGLE_DEG = 40f
        const val ANGLE_WEIGHT = 0.2f
        const val STICKY_BONUS_M = 3.0f
        const val LAYER_CHANGE_PENALTY_M = 1.5f
        const val MAX_SHIFT_M = 22f
        const val MIN_KERB_M = 2.4f

        // Parameter deteksi pindah lajur kamera ADAS
        const val APPROACH_THRESH_M = 0.60f
        const val CROSS_COMMIT_M = 0.45f
        const val WRAP_JUMP_M = 1.40f
        const val CROSS_WINDOW_S = 2.5f
        const val CALM_THRESH_M = 0.25f
        const val CALM_RESET_S = 0.6f
        const val CAM_COOLDOWN_S = 1.5f

        // Parameter cadangan GPS & smoothing
        const val GPS_FALLBACK_S = 1.5f
        const val GPS_HYST_M = 2.2f
        const val GPS_COOLDOWN_S = 2.0f
        const val SHIFT_RATE = 4.0f
        const val IN_LANE_RATE = 6.0f

        /**
         * v1.13.1: apakah kendaraan pada posisi lateral [x] (frame ego) datang dari arah berlawanan (tampak depan)?
         * - Di jalan 2 arah ([dividerX] valid, Indonesia LHT): sisi kanan garis tengah (`x > dividerX + 0,35 m`,
         *   dengan hysteresis `−0,25 m` saat keluar) dianggap berlawanan arah KECUALI Kalman memastikan kendaraan itu
         *   melaju searah maju > 12 km/h (mis. sedang menyalip di lajur kanan).
         * - Tanpa peta 2 arah ([dividerX] = NaN): hanya bila kecepatan absolut Kalman di tanah nyata mundur
         *   mendekati kita (`egoSpeedKmh + relSpeedKmh < −15 km/h`) di sisi kanan.
         */
        fun isOncoming(prev: Boolean, x: Float, relSpeedKmh: Float, egoSpeedKmh: Float, dividerX: Float): Boolean {
            val absSpeedKmh = egoSpeedKmh + relSpeedKmh
            if (!dividerX.isNaN()) {
                val thresh = if (prev) dividerX - 0.25f else dividerX + 0.35f
                if (x > thresh) {
                    // Jika Kalman sudah aktif (relSpeedKmh != 0) dan kecepatan absolut nyata searah maju → bukan lawan
                    return !(relSpeedKmh != 0f && absSpeedKmh > 12f)
                }
                // Di sisi kiri (lajur kita): hanya bila nyata melaju berlawanan arah cepat (melawan arus)
                return relSpeedKmh < -20f && absSpeedKmh < -18f
            }
            // Cadangan tanpa peta 2 arah (mis. peta belum termuat)
            return if (prev) x > 0f && absSpeedKmh < -6f
            else x > 0.5f && relSpeedKmh < -15f && absSpeedKmh < -15f
        }
    }
}
