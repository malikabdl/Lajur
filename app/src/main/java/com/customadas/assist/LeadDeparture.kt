package com.customadas.assist

import com.customadas.fusion.FusedObject

/**
 * "Mobil depan sudah jalan" (v1.2, murni & diuji; v1.10.1 mengunci satu kendaraan).
 *
 * v1.10.1: dulu memakai objek TERDEKAT di koridor apa pun jenisnya → orang/motor yang lewat saat parkir memicu
 * (orang 4 m menyiagakan, lalu hilang; objek terdekat berikutnya mobil 12 m = "jarak naik 8 m").
 * Kini:
 * - Kandidat = kendaraan (mobil/truk/bus/motor, [isVehicle]) terdekat di koridor, dengan ID track.
 * - Siaga: ego < [STOP_KMH] ≥ [ARM_MS] DAN kandidat yang SAMA terlihat ≥ [ARM_MS] di ≤ [ARM_DIST_M] dengan jarak
 *   hampir tetap (rentang ≤ [STILL_M]) → kendaraan yang ikut berhenti di depan, bukan yang lewat.
 * - Sesudah siaga hanya kendaraan itu ([targetId]) yang diikuti, walau objek lain lewat di antaranya.
 * - Picu sekali: jaraknya naik ≥ [GAP_M] dari minimum (atau hilang setelah > [LOST_DIST_M] sambil menjauh ≥ 1 m),
 *   bertahan ≥ [CONFIRM_MS], ego masih berhenti, FCW = 0. Hilang dekat ≥ [DROP_MS] (keluar ke samping / tertutup)
 *   → siaga batal tanpa pengumuman. Lepas saat ego > [RESET_KMH].
 */
class LeadDeparture {
    private var stoppedSince = Long.MIN_VALUE
    private var armed = false
    private var fired = false
    private var refDist = Float.MAX_VALUE
    private var lastDist = -1f
    private var condSince = Long.MIN_VALUE

    private var candId = -1
    private var candSince = Long.MIN_VALUE
    private var candMin = 0f
    private var candMax = 0f
    private var missingSince = Long.MIN_VALUE

    /** ID kendaraan yang sedang diikuti (siaga), −1 = belum ada. Pemanggil memberi jarak objek INI selama siaga. */
    var targetId = -1
        private set

    fun reset() {
        stoppedSince = Long.MIN_VALUE; armed = false; fired = false
        refDist = Float.MAX_VALUE; lastDist = -1f; condSince = Long.MIN_VALUE
        resetCandidate(); targetId = -1; missingSince = Long.MIN_VALUE
    }

    private fun resetCandidate() { candId = -1; candSince = Long.MIN_VALUE }

    private fun disarm() {
        armed = false; targetId = -1; refDist = Float.MAX_VALUE; lastDist = -1f
        condSince = Long.MIN_VALUE; missingSince = Long.MIN_VALUE; resetCandidate()
    }

    /**
     * @param leadId ID track objek: saat siaga = [targetId] bila masih terlihat di koridor, selain itu kendaraan
     *   terdekat ([pick]); −1 = tidak ada.
     * @param leadDistM jarak objek itu, ≤ 0 = tidak ada.
     * @return true = umumkan sekarang.
     */
    fun update(egoKmh: Float, leadId: Int, leadDistM: Float, fcwState: Int, nowMs: Long): Boolean {
        if (egoKmh > RESET_KMH) { reset(); return false }
        if (egoKmh >= STOP_KMH) {
            stoppedSince = Long.MIN_VALUE; condSince = Long.MIN_VALUE
            if (!armed) resetCandidate()
            return false
        }
        if (stoppedSince == Long.MIN_VALUE) stoppedSince = nowMs
        val has = leadId >= 0 && leadDistM > 0f

        if (!armed) {
            if (fired) return false
            if (!has) { resetCandidate(); return false }
            if (leadId != candId) {
                candId = leadId; candSince = nowMs; candMin = leadDistM; candMax = leadDistM
            } else {
                if (leadDistM < candMin) candMin = leadDistM
                if (leadDistM > candMax) candMax = leadDistM
            }
            if (candMax - candMin > STILL_M) {   // bergerak → mulai hitung ulang dari sekarang
                candSince = nowMs; candMin = leadDistM; candMax = leadDistM
            }
            if (leadDistM <= ARM_DIST_M && nowMs - stoppedSince >= ARM_MS && nowMs - candSince >= ARM_MS) {
                armed = true; targetId = candId; refDist = candMin; lastDist = leadDistM
                missingSince = Long.MIN_VALUE
            }
            return false
        }

        val seen = has && leadId == targetId
        if (seen) {
            missingSince = Long.MIN_VALUE
            if (leadDistM < refDist) refDist = leadDistM
        } else if (missingSince == Long.MIN_VALUE) missingSince = nowMs

        val departed = if (seen) leadDistM >= refDist + GAP_M
                       else lastDist > LOST_DIST_M && lastDist >= refDist + 1f
        if (seen) lastDist = leadDistM
        if (!seen && !departed && nowMs - missingSince >= DROP_MS) { disarm(); return false }
        if (!departed || fcwState != 0) { condSince = Long.MIN_VALUE; return false }
        if (condSince == Long.MIN_VALUE) condSince = nowMs
        if (nowMs - condSince >= CONFIRM_MS) { disarm(); fired = true; return true }
        return false
    }

    companion object {
        const val STOP_KMH = 3f
        const val RESET_KMH = 5f
        const val ARM_MS = 3000L
        const val ARM_DIST_M = 15f
        const val STILL_M = 1.5f
        const val GAP_M = 3f
        const val LOST_DIST_M = 8f
        const val CONFIRM_MS = 1500L
        const val DROP_MS = 2000L
        const val HALF_CORRIDOR_M = 1.6f   // = HudState.EGO_HALF_CORRIDOR_M

        /** mobil, truk, bus, motor — bukan orang, sepeda, lampu, rambu. */
        fun isVehicle(classId: Int) = classId in 1..4

        /**
         * Indeks objek yang diikuti: [wantId] bila ≥ 0 dan masih di koridor, selain itu kendaraan terdekat di
         * koridor; −1 = tidak ada. Tanpa alokasi.
         */
        fun pick(objs: List<FusedObject>, wantId: Int): Int {
            var best = -1
            for (i in objs.indices) {
                val o = objs[i]
                if (!o.isValid || o.distanceM <= 0f || kotlin.math.abs(o.position.x) > HALF_CORRIDOR_M) continue
                if (wantId >= 0) { if (o.id == wantId) return i; continue }
                if (!isVehicle(o.classId)) continue
                if (best < 0 || o.distanceM < objs[best].distanceM) best = i
            }
            return best
        }
    }
}
