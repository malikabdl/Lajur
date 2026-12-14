package com.customadas.fusion

import kotlin.math.abs
import kotlin.math.max

/**
 * v1.21: aturan FCW berbasis TTC/jarak (dipindah dari `PerceptionFusion.ttcAlert`), murni & tanpa alokasi.
 *
 * Perubahan dari uji jalan 12 Des 2026 (69 FCW palsu dalam ±72 menit, lihat `scripts/fcw_replay.py`):
 *  - koridor = setengah lebar ego + [CORRIDOR_MARGIN_M] (dulu setengah lebar LAJUR ±1,75 m → motor di samping ikut);
 *  - confidence ≥ [MIN_CONF];
 *  - kecepatan mendekat > ego + [MAX_EXCESS_CLOSING_KMH] = derau Kalman (kotak kecil/jauh) → diabaikan untuk TTC;
 *  - jarak kritis [CRITICAL_DIST_M] 2,5 m (dulu 4 m; bawah objek tertutup kap selalu terbaca < 4 m);
 *  - kritis harus bertahan ≥ [HOLD_NS] 0,25 s (selama menunggu = waspada); < [IMMEDIATE_DIST_M] dengan conf tinggi langsung.
 *
 * Pemakaian per siklus (satu thread): [begin] → [consider] untuk tiap objek → [finish].
 * Setelah [finish]: [reason], [objectId], [objClass], [objDist], [objRelKmh], [objX] menjelaskan pemicunya.
 * PERHATIAN: `scripts/fcw_replay.py` mencerminkan aturan ini — ubah keduanya bersamaan.
 */
class FcwRule {

    @Volatile var reason = REASON_NONE; private set
    @Volatile var objectId = -1; private set
    @Volatile var objClass = -1; private set
    @Volatile var objDist = 0f; private set
    @Volatile var objRelKmh = 0f; private set
    @Volatile var objX = 0f; private set

    private var ego = 0f
    private var half = 1.1f
    private var raw = 0
    private var immediate = false
    private var cReason = REASON_NONE
    private var cId = -1
    private var cClass = -1
    private var cDist = 0f
    private var cRel = 0f
    private var cX = 0f
    private var critSinceNs = -1L

    /** @param vehicleWidthM lebar mobil ego (kalibrasi). */
    fun begin(egoSpeedKmh: Float, vehicleWidthM: Float) {
        ego = egoSpeedKmh
        half = corridorHalfWidth(vehicleWidthM)
        raw = 0
        immediate = false
        cReason = REASON_NONE; cId = -1; cClass = -1; cDist = 0f; cRel = 0f; cX = 0f
    }

    fun consider(id: Int, classId: Int, confidence: Float, x: Float, distanceM: Float, relKmh: Float, valid: Boolean) {
        if (ego < FCW_MIN_SPEED_KMH || !valid || distanceM <= 0f) return
        if (abs(x) > half || confidence < MIN_CONF) return
        if (!isVehicle(classId) && classId != CLASS_PERSON) return
        val closingKmh = -relKmh
        var lv = 0
        var why = REASON_NONE
        if (distanceM < CRITICAL_DIST_M) {
            lv = 2; why = REASON_DIST
            if (distanceM < IMMEDIATE_DIST_M && confidence >= IMMEDIATE_CONF) immediate = true
        } else if (closingKmh > 1.8f && closingKmh <= ego + MAX_EXCESS_CLOSING_KMH) {
            val ttc = distanceM / (closingKmh / 3.6f)
            if (ttc < TTC_CRITICAL_S) { lv = 2; why = REASON_TTC }
            else if (ttc < TTC_WARN_S) { lv = 1; why = REASON_TTC }
        }
        if (lv == 0) return
        // simpan kandidat paling berat; seri → yang terdekat
        if (lv > raw || (lv == raw && distanceM < cDist)) {
            raw = max(raw, lv)
            cReason = why; cId = id; cClass = classId; cDist = distanceM; cRel = relKmh; cX = x
        }
    }

    /**
     * @param vendorState FCW vendor (0..2) — diteruskan apa adanya (max).
     * @return level FCW akhir 0..2.
     */
    fun finish(vendorState: Int, nowNs: Long): Int {
        var level = raw
        if (raw == 2) {
            if (critSinceNs < 0L) critSinceNs = nowNs
            if (!immediate && nowNs - critSinceNs < HOLD_NS) level = 1
        } else {
            critSinceNs = -1L
        }
        val v = vendorState.coerceIn(0, 2)
        if (v > level) {
            reason = REASON_VENDOR; objectId = -1; objClass = -1; objDist = 0f; objRelKmh = 0f; objX = 0f
            return v
        }
        if (level == 0) {
            reason = REASON_NONE; objectId = -1; objClass = -1; objDist = 0f; objRelKmh = 0f; objX = 0f
        } else {
            reason = cReason; objectId = cId; objClass = cClass; objDist = cDist; objRelKmh = cRel; objX = cX
        }
        return level
    }

    fun reset() {
        critSinceNs = -1L
        reason = REASON_NONE; objectId = -1; objClass = -1
    }

    companion object {
        const val REASON_NONE = 0
        const val REASON_DIST = 1
        const val REASON_TTC = 2
        const val REASON_VENDOR = 3

        const val FCW_MIN_SPEED_KMH = 15f
        const val TTC_WARN_S = 2.7f
        const val TTC_CRITICAL_S = 1.5f
        const val CRITICAL_DIST_M = 2.5f
        const val IMMEDIATE_DIST_M = 1.5f
        const val IMMEDIATE_CONF = 0.5f
        const val MIN_CONF = 0.4f
        const val CORRIDOR_MARGIN_M = 0.3f
        const val MAX_EXCESS_CLOSING_KMH = 15f
        const val HOLD_NS = 250_000_000L
        private const val CLASS_PERSON = 0

        fun corridorHalfWidth(vehicleWidthM: Float): Float =
            vehicleWidthM.coerceIn(1.2f, 2.6f) / 2f + CORRIDOR_MARGIN_M

        fun isVehicle(cls: Int) = cls == 1 || cls == 2 || cls == 3 || cls == 4

        fun reasonTag(r: Int): String = when (r) {
            REASON_DIST -> "dist"
            REASON_TTC -> "ttc"
            REASON_VENDOR -> "vendor"
            else -> ""
        }
    }
}
