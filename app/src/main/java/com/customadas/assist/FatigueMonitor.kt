package com.customadas.assist

/**
 * Pengingat istirahat (v1.2, murni & diuji).
 *  - Waktu menyetir bertambah saat > [MOVING_KMH]; berhenti ≥ [REST_RESET_MS] mengosongkannya.
 *    Mencapai [FIRST_MS] → pengingat, lalu tiap [REPEAT_MS]. Ditunda selama FCW aktif.
 *  - LDW ≥ [LDW_COUNT] kali dalam [LDW_WINDOW_MS] pada ≥ [LDW_MIN_KMH] → pengingat (cooldown [LDW_COOLDOWN_MS]).
 */
class FatigueMonitor {
    enum class Alert { NONE, TIME, LANE }

    var drivingMs = 0L
        private set
    private var lastMs = Long.MIN_VALUE
    private var slowSince = Long.MIN_VALUE
    private var nextRemindMs = FIRST_MS
    private val ldwTimes = LongArray(LDW_COUNT)
    private var ldwN = 0
    private var ldwHead = 0
    private var lastLaneAlertMs = Long.MIN_VALUE / 2

    fun update(speedKmh: Float, ldwStarted: Boolean, fcwActive: Boolean, nowMs: Long): Alert {
        val dt = if (lastMs == Long.MIN_VALUE) 0L else (nowMs - lastMs).coerceIn(0L, 1000L)
        lastMs = nowMs
        if (speedKmh > MOVING_KMH) {
            drivingMs += dt
            slowSince = Long.MIN_VALUE
        } else {
            if (slowSince == Long.MIN_VALUE) slowSince = nowMs
            if (nowMs - slowSince >= REST_RESET_MS) { drivingMs = 0L; nextRemindMs = FIRST_MS; ldwN = 0 }
        }
        if (ldwStarted && speedKmh >= LDW_MIN_KMH) {
            ldwTimes[ldwHead] = nowMs; ldwHead = (ldwHead + 1) % LDW_COUNT; if (ldwN < LDW_COUNT) ldwN++
        }
        if (fcwActive) return Alert.NONE
        if (drivingMs >= nextRemindMs) { nextRemindMs = drivingMs + REPEAT_MS; return Alert.TIME }
        if (ldwN == LDW_COUNT && nowMs - lastLaneAlertMs >= LDW_COOLDOWN_MS) {
            val oldest = ldwTimes[ldwHead]           // ring penuh → slot berikutnya = tertua
            if (nowMs - oldest <= LDW_WINDOW_MS) { lastLaneAlertMs = nowMs; ldwN = 0; return Alert.LANE }
        }
        return Alert.NONE
    }

    companion object {
        const val MOVING_KMH = 10f
        const val REST_RESET_MS = 15L * 60_000
        const val FIRST_MS = 2L * 3600_000
        const val REPEAT_MS = 30L * 60_000
        const val LDW_COUNT = 4
        const val LDW_WINDOW_MS = 10L * 60_000
        const val LDW_MIN_KMH = 60f
        const val LDW_COOLDOWN_MS = 20L * 60_000
    }
}
