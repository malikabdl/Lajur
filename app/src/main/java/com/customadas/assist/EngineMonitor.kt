package com.customadas.assist

/**
 * Peringatan mesin dari OBD-II (v1.9, murni & diuji JVM). Dipanggil AssistCenter ~1 Hz.
 *
 *  - Mesin panas: pendingin ≥ [HOT_C] selama [HOT_HOLD_MS] → sekali, ulang tiap [HOT_REPEAT_MS] selama masih panas;
 *    lepas setelah turun < [HOT_C] − 5.
 *  - Pengisian lemah: mesin hidup (rpm ≥ [RUN_RPM]) dan tegangan < [CHARGE_MIN_V] selama [CHARGE_HOLD_MS] → sekali
 *    per sesi sampai tegangan pulih ≥ [CHARGE_MIN_V] + 0,3.
 *  - Aki lemah: mesin mati (rpm 0 / tidak ada) dan tegangan < [BATTERY_MIN_V] selama 10 s → sekali per sesi.
 *  - Kode kerusakan baru: setiap kode yang belum pernah diumumkan sejak [reset] → sekali per kode.
 */
class EngineMonitor {
    sealed class Alert {
        data class Hot(val celsius: Int) : Alert()
        object ChargingLow : Alert()
        object BatteryLow : Alert()
        data class Dtc(val code: String) : Alert()
    }

    private var hotSince = Long.MIN_VALUE
    private var hotLastFired = Long.MIN_VALUE
    private var lowChargeSince = Long.MIN_VALUE
    private var chargeFired = false
    private var lowBattSince = Long.MIN_VALUE
    private var battFired = false
    private val announced = HashSet<String>()

    fun reset() {
        hotSince = Long.MIN_VALUE; hotLastFired = Long.MIN_VALUE
        lowChargeSince = Long.MIN_VALUE; chargeFired = false
        lowBattSince = Long.MIN_VALUE; battFired = false
        announced.clear()
    }

    /**
     * @param coolantC suhu pendingin, [Int.MIN_VALUE] = tidak ada.
     * @param rpm putaran mesin, −1 = tidak ada.
     * @param voltage tegangan aki, NaN = tidak ada.
     * @param dtcs kode tersimpan, null = belum dibaca.
     * @return peringatan paling penting saat ini (maks satu per panggilan) atau null.
     */
    fun update(coolantC: Int, rpm: Int, voltage: Float, dtcs: List<String>?, nowMs: Long): Alert? {
        var out: Alert? = null

        // ---- suhu ----
        if (coolantC != Int.MIN_VALUE && coolantC >= HOT_C) {
            if (hotSince == Long.MIN_VALUE) hotSince = nowMs
            if (nowMs - hotSince >= HOT_HOLD_MS &&
                (hotLastFired == Long.MIN_VALUE || nowMs - hotLastFired >= HOT_REPEAT_MS)
            ) { hotLastFired = nowMs; out = Alert.Hot(coolantC) }
        } else if (coolantC == Int.MIN_VALUE || coolantC < HOT_C - 5) {
            hotSince = Long.MIN_VALUE; hotLastFired = Long.MIN_VALUE
        } else hotSince = Long.MIN_VALUE

        // ---- tegangan ----
        val running = rpm >= RUN_RPM
        if (!voltage.isNaN()) {
            if (running && voltage < CHARGE_MIN_V) {
                if (lowChargeSince == Long.MIN_VALUE) lowChargeSince = nowMs
                if (!chargeFired && nowMs - lowChargeSince >= CHARGE_HOLD_MS && out == null) {
                    chargeFired = true; out = Alert.ChargingLow
                }
            } else {
                lowChargeSince = Long.MIN_VALUE
                if (voltage >= CHARGE_MIN_V + 0.3f) chargeFired = false
            }
            if (rpm <= 0 && voltage < BATTERY_MIN_V) {
                if (lowBattSince == Long.MIN_VALUE) lowBattSince = nowMs
                if (!battFired && nowMs - lowBattSince >= BATTERY_HOLD_MS && out == null) {
                    battFired = true; out = Alert.BatteryLow
                }
            } else lowBattSince = Long.MIN_VALUE
        }

        // ---- kode kerusakan ----
        if (out == null && dtcs != null) {
            for (c in dtcs) if (announced.add(c)) return Alert.Dtc(c)
        }
        return out
    }

    companion object {
        const val HOT_C = 105
        const val HOT_HOLD_MS = 10_000L
        const val HOT_REPEAT_MS = 5 * 60_000L
        const val RUN_RPM = 400
        const val CHARGE_MIN_V = 12.4f
        const val CHARGE_HOLD_MS = 60_000L
        const val BATTERY_MIN_V = 11.8f
        const val BATTERY_HOLD_MS = 10_000L
    }
}
