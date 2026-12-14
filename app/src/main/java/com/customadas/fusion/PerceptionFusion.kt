package com.customadas.fusion

import android.graphics.PointF
import com.customadas.adas.AdasResult
import com.customadas.adas.CarInfo
import com.customadas.adas.LaneInfo
import com.customadas.util.Calibration
import com.customadas.util.DistanceEstimator
import com.customadas.util.GroundProjector
import com.customadas.yolo.Detection
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Sensor fusion (Agent 4): ADAS vendor (LDW/FCW) + YOLO -> [WorldState] immutable.
 *
 * 1. Lajur: titik lajur ADAS (piksel frame) -> bird's-eye (meter) via
 *    [GroundProjector] (inverse perspective / ground-plane homography).
 * 2. Objek: tiap deteksi YOLO -> jarak & posisi via [DistanceEstimator].
 *    Mobil FCW vendor dicocokkan ke deteksi YOLO (IoU >= 0.3):
 *      cocok    -> source=2 (Fused), jarak = 0.6·vendor + 0.4·YOLO
 *      tidak    -> source=1 (FCW saja)
 *    Deteksi YOLO tanpa pasangan -> source=0.
 * 3. Tracking (Fase 4): asosiasi nearest-neighbour terhadap posisi PREDIKSI, lalu filter
 *    Kalman kecepatan-konstan per track (sumbu maju & lateral terpisah, [KalmanCvBank]).
 *    Noise ukur tumbuh dengan jarak & bergantung sumber (FCW/fused lebih akurat dari YOLO).
 *    Kecepatan relatif (km/h, negatif = mendekat) baru dilaporkan setelah [MIN_HITS_VEL] update.
 * 4. FCW = max(state vendor, [FcwRule]: TTC/jarak objek di koridor ego, ditahan ≥ 0,25 s).
 *    v1.21: kap/dasbor & pengendara ganda disaring dulu ([DetectionFilter]).
 *
 * Dipanggil dari SATU thread (worker pipeline). Tabel track pre-allocated.
 * Alokasi yang tersisa hanyalah pembuatan WorldState immutable itu sendiri
 * (kontrak AGENTS.md §3.1), ~10–15 Hz di thread worker — bukan di callback
 * kamera maupun onDrawFrame.
 */
class PerceptionFusion {

    private val projector = GroundProjector()
    private val estimator = DistanceEstimator(GroundProjector())
    private val tmp = FloatArray(2)
    private var cal = Calibration()

    // --- tabel track (pre-allocated) ---
    private val trId = IntArray(MAX_TRACKS)
    private val trClass = IntArray(MAX_TRACKS)
    /** v1.21: kelas tampil per track (suara berbobot, bukan deteksi terakhir). */
    private val classVote = ClassVote(MAX_TRACKS)
    /** v1.21: kotak terakhir per track (l,t,r,b) — asosiasi cadangan bila jarak melompat tapi kotaknya sama. */
    private val trBox = FloatArray(MAX_TRACKS * 4)
    /** v1.21: waktu track lahir — lampu lalu lintas & rambu baru ditampilkan setelah [MIN_STATIC_AGE_NS]. */
    private val trBornNs = LongArray(MAX_TRACKS)
    /** Umur minimum lampu lalu lintas sebelum ditampilkan — lebih lama bila OSM tidak mencatat lampu di dekat (AdasPipeline). */
    @Volatile var lightMinAgeNs = MIN_STATIC_AGE_NS
    private val kx = KalmanCvBank(MAX_TRACKS, LAT_ACCEL_SIGMA)   // lateral (m, m/s)
    private val ky = KalmanCvBank(MAX_TRACKS, LON_ACCEL_SIGMA)   // maju (m, m/s; + = menjauh)
    private val trHits = IntArray(MAX_TRACKS)
    private val trSeenNs = LongArray(MAX_TRACKS)
    private val trActive = BooleanArray(MAX_TRACKS)
    private val trUsed = BooleanArray(MAX_TRACKS)
    private var nextId = 1

    // --- buffer observasi per siklus ---
    private val obClass = IntArray(MAX_OBS)
    private val obConf = FloatArray(MAX_OBS)
    private val obX = FloatArray(MAX_OBS)
    private val obY = FloatArray(MAX_OBS)
    private val obSource = IntArray(MAX_OBS)
    private val obBox = FloatArray(MAX_OBS * 4)
    private val fcwMatched = BooleanArray(64)

    /** Estimasi horizon otomatis dari lajur (Fase 5) — dibaca UI lewat [AutoHorizon.estimate]. */
    val autoHorizon = AutoHorizon()

    /** v1.21: aturan FCW (TTC/jarak) — alasan pemicu terakhir dibaca perekam & log lewat field-nya. */
    val fcwRule = FcwRule()
    private val hzLeft = FloatArray(MAX_LANE_FLOATS)
    private val hzRight = FloatArray(MAX_LANE_FLOATS)

    fun configure(calibration: Calibration) {
        val old = cal
        // Sampel titik hilang bergantung intrinsik (undistort); horizon/tinggi tidak memengaruhi
        if (old.hfovDeg != calibration.hfovDeg || old.k1 != calibration.k1 || old.k2 != calibration.k2 ||
            old.principalX != calibration.principalX || old.principalY != calibration.principalY
        ) autoHorizon.reset()
        cal = calibration
        projector.configure(calibration)
        estimator.configure(calibration)
    }

    fun fuse(
        adas: AdasResult?,
        detections: List<Detection>,
        egoSpeedKmh: Float,
        nowNs: Long = System.nanoTime()
    ): WorldState {
        val ldw = adas?.ldw
        val left = lanePointsToGround(ldw?.left)
        val right = lanePointsToGround(ldw?.right)
        feedHorizon(ldw?.left, ldw?.right, egoSpeedKmh)

        val nObs = buildObservations(adas, detections)
        val objects = track(nObs, nowNs)

        val fcwVendor = adas?.fcw?.state ?: 0
        fcwRule.begin(egoSpeedKmh, cal.vehicleWidthM)
        for (i in objects.indices) {
            val o = objects[i]
            fcwRule.consider(o.id, o.classId, o.confidence, o.position.x, o.distanceM, o.relativeSpeedKmh, o.isValid)
        }
        val fcwLevel = fcwRule.finish(fcwVendor, nowNs)
        val ldwState = ldw?.state ?: 0

        return WorldState(
            timestampNs = nowNs,
            egoSpeedKmh = egoSpeedKmh,
            leftLanePoints = left,
            rightLanePoints = right,
            ldwAlertState = ldwState.coerceIn(0, 3),
            fcwAlertState = fcwLevel,
            objects = objects,
            ldwState = ldwState,
            fcwState = fcwVendor,
            verifyResult = adas?.verifyResult ?: 0,
            timestampEpochMs = System.currentTimeMillis()
        )
    }

    // ------------------------------------------------------------------
    // Lajur
    // ------------------------------------------------------------------
    private fun lanePointsToGround(lane: LaneInfo?): FloatArray {
        if (lane == null || lane.isCredible == 0 || lane.points.size < 4) return EMPTY
        val src = lane.points
        val out = FloatArray(src.size)
        var j = 0
        var i = 0
        while (i + 1 < src.size) {
            if (projector.pixelToGround(src[i], src[i + 1], tmp) && tmp[1] <= MAX_LANE_RANGE_M) {
                out[j++] = tmp[0]
                out[j++] = tmp[1]
            }
            i += 2
        }
        return if (j < 4) EMPTY else out.copyOf(j)
    }

    private fun feedHorizon(l: LaneInfo?, r: LaneInfo?, egoKmh: Float) {
        if (egoKmh < AutoHorizon.MIN_SPEED_SINGLE_KMH) return
        val okL = l != null && l.isCredible != 0
        val okR = r != null && r.isCredible != 0
        val nl = if (okL) undistortLane(l!!.points, hzLeft) else 0
        val nr = if (okR) undistortLane(r!!.points, hzRight) else 0
        // v1.21: tiap garis juga dipakai sendiri (kota: hampir selalu satu sisi saja)
        if (okL) autoHorizon.addSingle(hzLeft, nl, true, egoKmh, cal.horizonX)
        if (okR) autoHorizon.addSingle(hzRight, nr, false, egoKmh, cal.horizonX)
        if (okL && okR && egoKmh >= AutoHorizon.MIN_SPEED_KMH) autoHorizon.add(hzLeft, nl, hzRight, nr, egoKmh)
    }

    /** @return jumlah titik (pasangan) yang ditulis ke [dst]. */
    private fun undistortLane(src: FloatArray, dst: FloatArray): Int {
        var n = 0
        var i = 0
        while (i + 1 < src.size && 2 * n + 1 < dst.size) {
            if (projector.undistortPixel(src[i], src[i + 1], tmp)) {
                dst[2 * n] = tmp[0]; dst[2 * n + 1] = tmp[1]; n++
            }
            i += 2
        }
        return n
    }

    // ------------------------------------------------------------------
    // Observasi (YOLO + FCW vendor)
    // ------------------------------------------------------------------
    private fun buildObservations(adas: AdasResult?, detections: List<Detection>): Int {
        var n = 0
        val cars: Array<CarInfo> = adas?.fcw?.car ?: NO_CARS
        val nCars = min(cars.size, fcwMatched.size)
        for (k in 0 until nCars) fcwMatched[k] = false
        val fw = cal.frameWidth.toFloat()
        val fh = cal.frameHeight.toFloat()

        val hoodY = cal.hoodY
        for (di in detections.indices) {
            if (n >= MAX_OBS) break
            val d = detections[di]
            val b = d.bbox
            // v1.21: kap/dasbor sendiri & pengendara ganda (person di atas motor) dibuang sebelum tracking
            if (DetectionFilter.isHood(b.left, b.top, b.right, b.bottom, hoodY)) continue
            if (d.classId == CLASS_PERSON && isRiderOfAny(b.left, b.top, b.right, b.bottom, detections)) continue
            if (DetectionFilter.isFourWheeler(d.classId) && isDuplicateVehicle(di, detections)) continue
            val bottom = DetectionFilter.visibleBottom(b.bottom, hoodY)
            val z = estimator.estimate(d.classId, b.left, b.top, b.right, bottom)
            if (z <= 0f) continue
            var x = estimator.lastX
            var y = estimator.lastY
            var source = SOURCE_YOLO
            if (isVehicle(d.classId)) {
                var bestK = -1
                var bestIou = FCW_IOU_MIN
                for (k in 0 until nCars) {
                    if (fcwMatched[k]) continue
                    val c = cars[k]
                    if (c.distance <= 0f) continue
                    val iou = iou(
                        b.left, b.top, b.right, b.bottom,
                        c.rectLeft / fw, c.rectTop / fh,
                        (c.rectLeft + c.width) / fw, (c.rectTop + c.height) / fh
                    )
                    if (iou > bestIou) {
                        bestIou = iou; bestK = k
                    }
                }
                if (bestK >= 0) {
                    fcwMatched[bestK] = true
                    val fused = 0.6f * cars[bestK].distance + 0.4f * y
                    x *= fused / y
                    y = fused
                    source = SOURCE_FUSED
                }
            }
            putObs(n++, d.classId, d.confidence, x, y, source, b.left, b.top, b.right, b.bottom)
        }

        // Mobil FCW vendor yang tidak terlihat YOLO (mis. model YOLO tidak ada)
        for (k in 0 until nCars) {
            if (n >= MAX_OBS) break
            if (fcwMatched[k]) continue
            val c = cars[k]
            if (c.distance <= 0f || c.width <= 0f) continue
            val cxPx = c.rectLeft + c.width / 2f
            val bottomPx = c.rectTop + c.height
            val x = if (projector.pixelToGround(cxPx, bottomPx, tmp)) tmp[0] * (c.distance / tmp[1])
            else (cxPx - fw / 2f) / cal.focalPx * c.distance
            putObs(
                n++, CLASS_CAR, 0.9f, x, c.distance, SOURCE_FCW,
                c.rectLeft / fw, c.rectTop / fh, (c.rectLeft + c.width) / fw, bottomPx / fh
            )
        }
        return n
    }

    private fun putObs(
        i: Int, cls: Int, conf: Float, x: Float, y: Float, src: Int,
        l: Float, t: Float, r: Float, b: Float
    ) {
        obClass[i] = cls; obConf[i] = conf; obX[i] = x; obY[i] = y; obSource[i] = src
        val o = i * 4
        obBox[o] = l; obBox[o + 1] = t; obBox[o + 2] = r; obBox[o + 3] = b
    }

    // ------------------------------------------------------------------
    // Tracking
    // ------------------------------------------------------------------
    private fun track(nObs: Int, nowNs: Long): List<FusedObject> {
        for (t in 0 until MAX_TRACKS) {
            trUsed[t] = false
            if (trActive[t] && nowNs - trSeenNs[t] > TRACK_TIMEOUT_NS) trActive[t] = false
        }
        val out = ArrayList<FusedObject>(nObs)
        for (i in 0 until nObs) {
            // cari track sefamili terdekat terhadap posisi PREDIKSI (bukan posisi terakhir)
            var best = -1
            var bestD = Float.MAX_VALUE
            for (t in 0 until MAX_TRACKS) {
                if (!trActive[t] || trUsed[t] || family(trClass[t]) != family(obClass[i])) continue
                val dt = (nowNs - trSeenNs[t]) / 1e9f
                val px = kx.pos[t] + kx.vel[t] * dt
                val py = ky.pos[t] + ky.vel[t] * dt
                val d = abs(px - obX[i]) + abs(py - obY[i]) * 0.5f
                val gate = GATE_M + GATE_PER_M * obY[i]
                if (d < gate && d < bestD) {
                    bestD = d; best = t
                }
            }
            // v1.21: kotak hampir sama dengan track yang baru terlihat = objek sama walau jarak estimasi melompat
            // (12 Des: 920 dari 1424 pergantian ID karena jarak lompat > gerbang dengan kotak IoU > 0,5).
            if (best < 0) {
                var bestIou = TRACK_IOU_MIN
                val ob = i * 4
                for (t in 0 until MAX_TRACKS) {
                    if (!trActive[t] || trUsed[t] || family(trClass[t]) != family(obClass[i])) continue
                    if (nowNs - trSeenNs[t] > TRACK_IOU_MAX_AGE_NS) continue
                    val tb = t * 4
                    val v = iou(obBox[ob], obBox[ob + 1], obBox[ob + 2], obBox[ob + 3], trBox[tb], trBox[tb + 1], trBox[tb + 2], trBox[tb + 3])
                    if (v > bestIou) { bestIou = v; best = t }
                }
            }
            val t = if (best >= 0) best else allocTrack(obClass[i], obX[i], obY[i], obSource[i], nowNs)
            if (t < 0) continue
            if (best < 0) classVote.reset(t, obClass[i], obConf[i], voteWeight(obSource[i]))
            System.arraycopy(obBox, i * 4, trBox, t * 4, 4)
            trUsed[t] = true
            if (best >= 0) {
                val dt = ((nowNs - trSeenNs[t]) / 1e9f).coerceIn(0f, 1f)
                kx.predict(t, dt)
                ky.predict(t, dt)
                kx.update(t, obX[i], lateralSigma(obY[i]))
                ky.update(t, obY[i], rangeSigma(obSource[i], obY[i]))
                trHits[t]++
                trSeenNs[t] = nowNs
                trClass[t] = classVote.add(t, obClass[i], obConf[i], voteWeight(obSource[i]))
            }
            val o = i * 4
            val cls = trClass[t]
            // v1.21: 12 Des — ±85 % deteksi "lampu lalu lintas" palsu (tiang, kabel, pohon, rambu, papan, langit) dan
            // 49 dari 55 hanya muncul satu kali; lampu asli bertahan. Track tetap diperbarui, hanya belum ditampilkan.
            if (cls == CLASS_TRAFFIC_LIGHT && nowNs - trBornNs[t] < lightMinAgeNs) continue
            if (cls == CLASS_STOP_SIGN && nowNs - trBornNs[t] < MIN_STATIC_AGE_NS) continue
            val y = ky.pos[t]
            out.add(
                FusedObject(
                    id = trId[t],
                    classId = cls,
                    className = CLASS_NAMES.getOrElse(cls) { "object" },
                    confidence = obConf[i],
                    bbox = BBox(obBox[o], obBox[o + 1], obBox[o + 2], obBox[o + 3]),
                    position = PointF(kx.pos[t], y),
                    distanceM = y,
                    relativeSpeedKmh = if (trHits[t] >= MIN_HITS_VEL) ky.vel[t] * 3.6f else 0f,
                    source = obSource[i],
                    isValid = y > 0f
                )
            )
        }
        return out
    }

    private fun allocTrack(cls: Int, x: Float, y: Float, src: Int, nowNs: Long): Int {
        var slot = -1
        var oldest = Long.MAX_VALUE
        for (t in 0 until MAX_TRACKS) {
            if (!trActive[t]) {
                slot = t; break
            }
            if (!trUsed[t] && trSeenNs[t] < oldest) {
                oldest = trSeenNs[t]; slot = t
            }
        }
        if (slot < 0) return -1
        trActive[slot] = true
        trId[slot] = nextId++
        trClass[slot] = cls
        trBornNs[slot] = nowNs
        kx.init(slot, x, lateralSigma(y))
        ky.init(slot, y, rangeSigma(src, y))
        trHits[slot] = 1
        trSeenNs[slot] = nowNs
        return slot
    }

    private fun isDuplicateVehicle(i: Int, detections: List<Detection>): Boolean {
        val a = detections[i]
        val ab = a.bbox
        for (k in detections.indices) {
            if (k == i) continue
            val o = detections[k]
            if (!DetectionFilter.isFourWheeler(o.classId)) continue
            val ob = o.bbox
            val v = iou(ab.left, ab.top, ab.right, ab.bottom, ob.left, ob.top, ob.right, ob.bottom)
            if (DetectionFilter.isDuplicateVehicle(a.confidence, o.confidence, i < k, v)) return true
        }
        return false
    }

    private fun isRiderOfAny(l: Float, t: Float, r: Float, b: Float, detections: List<Detection>): Boolean {
        for (k in detections.indices) {
            val v = detections[k]
            if (!DetectionFilter.isTwoWheeler(v.classId)) continue
            val vb = v.bbox
            if (DetectionFilter.isRider(l, t, r, b, vb.left, vb.top, vb.right, vb.bottom)) return true
        }
        return false
    }

    private fun iou(
        al: Float, at: Float, ar: Float, ab: Float,
        bl: Float, bt: Float, br: Float, bb: Float
    ): Float {
        val iw = min(ar, br) - max(al, bl)
        val ih = min(ab, bb) - max(at, bt)
        if (iw <= 0f || ih <= 0f) return 0f
        val inter = iw * ih
        val union = (ar - al) * (ab - at) + (br - bl) * (bb - bt) - inter
        return if (union <= 0f) 0f else inter / union
    }

    companion object {
        const val SOURCE_YOLO = 0
        const val SOURCE_FCW = 1
        const val SOURCE_FUSED = 2

        private const val CLASS_PERSON = 0
        private const val CLASS_CAR = 1
        private const val MAX_TRACKS = 32
        private const val MAX_OBS = 64
        private const val MAX_LANE_FLOATS = 256
        private const val GATE_M = 3.0f
        /** Gerbang asosiasi melebar dengan jarak (estimasi jauh lebih bergetar). */
        private const val GATE_PER_M = 0.05f
        /** Deviasi percepatan relatif (m/s²): pengereman keras ~6, lateral (pindah lajur) lebih kecil. */
        private const val LON_ACCEL_SIGMA = 4f
        private const val LAT_ACCEL_SIGMA = 1.5f
        /** Jumlah update minimal sebelum kecepatan relatif dipercaya (TTC/HUD). */
        const val MIN_HITS_VEL = 3
        private const val TRACK_TIMEOUT_NS = 800_000_000L
        private const val TRACK_IOU_MIN = 0.45f
        private const val CLASS_TRAFFIC_LIGHT = 6
        private const val CLASS_STOP_SIGN = 7
        const val MIN_STATIC_AGE_NS = 400_000_000L
        private const val TRACK_IOU_MAX_AGE_NS = 500_000_000L
        private const val FCW_IOU_MIN = 0.3f
        private const val MAX_LANE_RANGE_M = 80f

        private val EMPTY = FloatArray(0)
        private val NO_CARS = emptyArray<CarInfo>()

        val CLASS_NAMES = arrayOf(
            "person", "car", "truck", "bus", "motorcycle", "bicycle", "traffic_light", "stop_sign"
        )

        /** Deviasi ukur jarak maju (m): monokular YOLO ~6%, radar-like vendor FCW/fused lebih baik. */
        fun rangeSigma(source: Int, y: Float): Float = when (source) {
            SOURCE_FUSED -> 0.3f + 0.03f * y
            SOURCE_FCW -> 0.4f + 0.04f * y
            else -> 0.5f + 0.06f * y
        }

        fun lateralSigma(y: Float): Float = 0.15f + 0.02f * y

        fun isVehicle(cls: Int) = cls == 1 || cls == 2 || cls == 3 || cls == 4

        /** FCW vendor selalu melapor "mobil" (tak membedakan truk/bus) → suaranya lemah. */
        private fun voteWeight(src: Int) = if (src == SOURCE_FCW) 0.3f else 1f

        /** Famili kelas untuk tracking: kendaraan roda-4 saling boleh ditukar. */
        private fun family(cls: Int) = when (cls) {
            1, 2, 3 -> 1
            else -> cls + 10
        }
    }
}
