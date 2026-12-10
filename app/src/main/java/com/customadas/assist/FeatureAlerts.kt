package com.customadas.assist

import com.customadas.map.FeatureKind
import com.customadas.map.KindPoints

/**
 * v1.11: kapan mengumumkan satu titik OSM (perlintasan kereta, persimpangan berlampu, rest area, polisi tidur, exit).
 * Titik di depan pada ≤ [alertM] sambil melaju ≥ [minKmh] → sekali. Node dalam [mergeM] dari titik yang sudah
 * diumumkan (< [forgetMs]) dianggap titik yang sama (satu persimpangan punya beberapa node lampu). Pola TollGateAlerter.
 */
class PointAlerter(
    val alertM: Float,
    val minKmh: Float,
    private val mergeM: Double,
    private val forgetMs: Long = 10 * 60_000L
) {
    private val firedLat = DoubleArray(SLOTS)
    private val firedLon = DoubleArray(SLOTS)
    private val firedAt = LongArray(SLOTS) { Long.MIN_VALUE }
    private var next = 0

    fun reset() { firedAt.fill(Long.MIN_VALUE); next = 0 }

    /** @return true bila titik ini harus diumumkan sekarang. */
    fun update(lat: Double, lon: Double, distM: Float, egoKmh: Float, nowMs: Long): Boolean {
        if (distM.isNaN() || distM > alertM || egoKmh < minKmh) return false
        val cosLat = Math.cos(Math.toRadians(lat))
        for (i in 0 until SLOTS) {
            if (firedAt[i] == Long.MIN_VALUE || nowMs - firedAt[i] >= forgetMs) continue
            val dN = (lat - firedLat[i]) * 111_320.0
            val dE = (lon - firedLon[i]) * 111_320.0 * cosLat
            if (dN * dN + dE * dE <= mergeM * mergeM) return false
        }
        firedLat[next] = lat; firedLon[next] = lon; firedAt[next] = nowMs
        next = (next + 1) % SLOTS
        return true
    }

    private companion object { const val SLOTS = 24 }
}

/** Aturan per jenis titik + pencarian "di depan" (memakai [SpeedCameraMatcher]). Murni, diuji JVM. */
object FeatureAlerts {
    /** Ambang per jenis: jarak umum, kecepatan minimum, jarak gabung node, batas samping, hanya jalan utama. */
    class Rule(val alertM: Float, val minKmh: Float, val mergeM: Double, val lateralM: Float, val majorOnly: Boolean)

    val RAIL = Rule(400f, 20f, 50.0, 30f, false)
    val SIGNAL = Rule(200f, 30f, 60.0, 30f, false)
    /** Rest area berupa area di samping tol: titik pusatnya bisa ±150 m dari jalur. */
    val REST = Rule(1000f, 40f, 500.0, 250f, true)
    val BUMP = Rule(80f, 20f, 20.0, 15f, false)
    val EXIT = Rule(1000f, 40f, 200.0, 40f, true)
    /** v1.17: zona sekolah (aktif jam sekolah) & titik hazard rawan. */
    val SCHOOL = Rule(150f, 20f, 120.0, 45f, false)
    val HAZARD = Rule(250f, 25f, 80.0, 30f, false)

    fun rule(kind: Int): Rule = when (kind) {
        FeatureKind.RAIL -> RAIL
        FeatureKind.SIGNAL -> SIGNAL
        FeatureKind.REST -> REST
        FeatureKind.BUMP -> BUMP
        FeatureKind.SCHOOL -> SCHOOL
        FeatureKind.HAZARD -> HAZARD
        else -> EXIT
    }

    /** v1.17: jam sekolah Indonesia (Senin–Sabtu, 06:00–16:00 waktu lokal). */
    fun isSchoolHours(epochMs: Long, tz: java.util.TimeZone = java.util.TimeZone.getDefault()): Boolean {
        val cal = java.util.Calendar.getInstance(tz).apply { timeInMillis = epochMs }
        val dow = cal.get(java.util.Calendar.DAY_OF_WEEK)
        val hour = cal.get(java.util.Calendar.HOUR_OF_DAY)
        return dow != java.util.Calendar.SUNDAY && hour in 6..15
    }

    /** v1.17: apakah tinggi kendaraan + margin 0,2 m melewati batas tinggi kolong OSM? */
    fun maxHeightExceeded(maxHeightM: Float, vehicleHeightM: Float): Boolean =
        vehicleHeightM > 0f && maxHeightM > 0f && maxHeightM < vehicleHeightM + 0.2f

    fun alerter(kind: Int): PointAlerter = rule(kind).let { PointAlerter(it.alertM, it.minKmh, it.mergeM) }

    /**
     * Titik terdekat di depan (x, y meter lokal origin titik) sesuai aturan [kind]; jarak ke [outDist][0]. −1 = tidak ada.
     * Jalan utama saja ([Rule.majorOnly]) untuk rest area & exit (jalan biasa di samping tol tidak ikut).
     */
    fun ahead(kind: Int, kp: KindPoints, x: Float, y: Float, headingDeg: Float, outDist: FloatArray): Int {
        val r = rule(kind)
        val i = SpeedCameraMatcher.ahead(kp.x, kp.y, kp.count, x, y, headingDeg, outDist, r.alertM, r.lateralM)
        if (i >= 0 && r.majorOnly && !kp.major[i]) { outDist[0] = Float.NaN; return -1 }
        return i
    }
}

/**
 * v1.16: pengendali cooldown 5 menit untuk peringatan konteks ruas jalan (jalan rusak, turunan/tanjakan curam, bundaran).
 * Murni (diuji JVM); diam saat FCW aktif atau kecepatan < [MIN_KMH].
 */
class RoadContextAlerter {
    private var lastRoughMs = Long.MIN_VALUE / 2
    private var lastInclineMs = Long.MIN_VALUE / 2
    private var lastRoundaboutMs = Long.MIN_VALUE / 2
    private var lastHeightMs = Long.MIN_VALUE / 2

    fun reset() {
        lastRoughMs = Long.MIN_VALUE / 2
        lastInclineMs = Long.MIN_VALUE / 2
        lastRoundaboutMs = Long.MIN_VALUE / 2
        lastHeightMs = Long.MIN_VALUE / 2
    }

    /** @return jenis peringatan yang perlu diumumkan sekarang (0 = tidak ada, 1..5). */
    fun update(
        egoKmh: Float, nowMs: Long,
        steepIncline: Int, inclineOn: Boolean,
        roughRoad: Boolean, roughOn: Boolean,
        roundabout: Boolean, roundaboutOn: Boolean,
        maxHeightM: Float = 0f, vehicleHeightM: Float = 0f
    ): Int {
        if (egoKmh < MIN_KMH) return 0
        if (FeatureAlerts.maxHeightExceeded(maxHeightM, vehicleHeightM) && nowMs - lastHeightMs >= COOLDOWN_MS) {
            lastHeightMs = nowMs
            return KIND_MAX_HEIGHT
        }
        if (inclineOn && steepIncline != 0 && nowMs - lastInclineMs >= COOLDOWN_MS) {
            lastInclineMs = nowMs
            return if (steepIncline < 0) KIND_STEEP_DOWN else KIND_STEEP_UP
        }
        if (roughOn && roughRoad && nowMs - lastRoughMs >= COOLDOWN_MS) {
            lastRoughMs = nowMs
            return KIND_ROUGH
        }
        if (roundaboutOn && roundabout && nowMs - lastRoundaboutMs >= COOLDOWN_MS) {
            lastRoundaboutMs = nowMs
            return KIND_ROUNDABOUT
        }
        return 0
    }

    companion object {
        const val MIN_KMH = 15f
        const val COOLDOWN_MS = 5 * 60_000L
        const val KIND_STEEP_DOWN = 1
        const val KIND_STEEP_UP = 2
        const val KIND_ROUGH = 3
        const val KIND_ROUNDABOUT = 4
        const val KIND_MAX_HEIGHT = 5
    }
}
