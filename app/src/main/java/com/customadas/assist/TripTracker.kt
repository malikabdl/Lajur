package com.customadas.assist

import org.json.JSONObject

/** Satu perjalanan selesai (v1.2). */
data class Trip(
    val startEpochMs: Long,
    val endEpochMs: Long,
    val distanceM: Float,
    val movingS: Int,
    val maxKmh: Float,
    val fcwCritical: Int,
    val fcwCaution: Int,
    val ldw: Int,
    val overspeedS: Int,
    val events: Int,
    val rests: Int
) {
    val durationS: Int get() = ((endEpochMs - startEpochMs) / 1000L).toInt().coerceAtLeast(0)
    val avgKmh: Float get() = if (movingS > 0) distanceM / movingS * 3.6f else 0f

    fun toJson(): String = JSONObject()
        .put("start", startEpochMs).put("end", endEpochMs).put("dist", distanceM.toDouble())
        .put("moving", movingS).put("max", maxKmh.toDouble()).put("fcw2", fcwCritical).put("fcw1", fcwCaution)
        .put("ldw", ldw).put("over", overspeedS).put("ev", events).put("rest", rests).toString()

    companion object {
        fun fromJson(s: String): Trip? = try {
            val o = JSONObject(s)
            Trip(o.getLong("start"), o.getLong("end"), o.getDouble("dist").toFloat(), o.optInt("moving"),
                o.optDouble("max").toFloat(), o.optInt("fcw2"), o.optInt("fcw1"), o.optInt("ldw"), o.optInt("over"),
                o.optInt("ev"), o.optInt("rest"))
        } catch (e: Exception) { null }
    }
}

/**
 * Pelacak perjalanan (v1.2, murni & diuji). Mulai saat > [START_KMH]; selesai saat diam (< [STILL_KMH]) ≥ [END_STILL_MS]
 * atau [finish] (service berhenti). Perjalanan < [MIN_DIST_M] dibuang. Jarak = integral kecepatan (dt maks 1 s).
 */
class TripTracker {
    var active = false
        private set
    private var startEpoch = 0L
    private var lastMs = Long.MIN_VALUE
    private var stillSinceEpoch = Long.MIN_VALUE
    private var stillSinceMs = Long.MIN_VALUE
    var distanceM = 0f
        private set
    private var movingMs = 0L
    private var maxKmh = 0f
    private var fcw2 = 0; private var fcw1 = 0; private var ldw = 0
    private var overMs = 0L; private var events = 0; private var rests = 0

    fun onFcwCritical() { if (active) fcw2++ }
    fun onFcwCaution() { if (active) fcw1++ }
    fun onLdw() { if (active) ldw++ }
    fun onEvent() { if (active) events++ }
    fun onRest() { if (active) rests++ }

    /** @return perjalanan yang baru selesai, atau null. */
    fun update(speedKmh: Float, overspeed: Boolean, nowMs: Long, epochMs: Long): Trip? {
        val dt = if (lastMs == Long.MIN_VALUE) 0L else (nowMs - lastMs).coerceIn(0L, 1000L)
        lastMs = nowMs
        val v = if (speedKmh.isNaN()) 0f else speedKmh
        if (!active) {
            if (v > START_KMH) { begin(epochMs) } else return null
        }
        distanceM += v / 3.6f * dt / 1000f
        if (v > maxKmh) maxKmh = v
        if (v >= STILL_KMH) { movingMs += dt; stillSinceMs = Long.MIN_VALUE }
        else {
            if (stillSinceMs == Long.MIN_VALUE) { stillSinceMs = nowMs; stillSinceEpoch = epochMs }
            if (nowMs - stillSinceMs >= END_STILL_MS) return end(stillSinceEpoch)
        }
        if (overspeed) overMs += dt
        return null
    }

    /** Akhiri sekarang (service berhenti). */
    fun finish(epochMs: Long): Trip? = if (active) end(if (stillSinceMs != Long.MIN_VALUE) stillSinceEpoch else epochMs) else null

    fun current(epochMs: Long): Trip? = if (active) snapshot(epochMs) else null

    private fun begin(epochMs: Long) {
        active = true; startEpoch = epochMs; distanceM = 0f; movingMs = 0L; maxKmh = 0f
        fcw2 = 0; fcw1 = 0; ldw = 0; overMs = 0L; events = 0; rests = 0; stillSinceMs = Long.MIN_VALUE
    }

    private fun snapshot(endEpoch: Long) = Trip(startEpoch, endEpoch, distanceM, (movingMs / 1000L).toInt(), maxKmh,
        fcw2, fcw1, ldw, (overMs / 1000L).toInt(), events, rests)

    private fun end(endEpoch: Long): Trip? {
        val t = snapshot(endEpoch)
        active = false
        return t.takeIf { it.distanceM >= MIN_DIST_M }
    }

    companion object {
        const val START_KMH = 10f
        const val STILL_KMH = 5f
        const val END_STILL_MS = 10L * 60_000
        const val MIN_DIST_M = 300f
    }
}
