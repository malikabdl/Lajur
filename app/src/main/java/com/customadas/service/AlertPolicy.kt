package com.customadas.service

/**
 * Logika bunyi peringatan (murni, tanpa Android — diuji di JVM).
 *
 * Prioritas: FCW kritis > FCW waspada > LDW.
 *  - FCW kritis (2): beep berulang tiap [FCW_CRITICAL_REPEAT_MS] selama masih kritis.
 *  - FCW waspada (1): satu beep saat MASUK keadaan waspada (bukan saat turun dari kritis).
 *  - LDW (1/2/3): satu bunyi saat mulai keluar lajur, cooldown [LDW_COOLDOWN_MS].
 */
class AlertPolicy {

    enum class Tone { NONE, FCW_CRITICAL, FCW_CAUTION, LDW }

    private var prevFcw = 0
    private var prevLdw = 0
    private var lastCriticalMs = Long.MIN_VALUE / 2
    private var lastLdwMs = Long.MIN_VALUE / 2

    fun reset() {
        prevFcw = 0
        prevLdw = 0
        lastCriticalMs = Long.MIN_VALUE / 2
        lastLdwMs = Long.MIN_VALUE / 2
    }

    /** Dipanggil periodik (~10 Hz). @return bunyi yang harus diputar sekarang. */
    fun update(fcwState: Int, ldwState: Int, nowMs: Long): Tone {
        val fcwRose = fcwState > prevFcw
        val ldwStarted = ldwState != 0 && prevLdw == 0
        prevFcw = fcwState
        prevLdw = ldwState

        if (fcwState >= 2) {
            if (fcwRose || nowMs - lastCriticalMs >= FCW_CRITICAL_REPEAT_MS) {
                lastCriticalMs = nowMs
                return Tone.FCW_CRITICAL
            }
            return Tone.NONE
        }
        if (fcwState == 1 && fcwRose) return Tone.FCW_CAUTION
        if (ldwStarted && fcwState == 0 && nowMs - lastLdwMs >= LDW_COOLDOWN_MS) {
            lastLdwMs = nowMs
            return Tone.LDW
        }
        return Tone.NONE
    }

    companion object {
        const val FCW_CRITICAL_REPEAT_MS = 700L
        const val LDW_COOLDOWN_MS = 2500L
    }
}
