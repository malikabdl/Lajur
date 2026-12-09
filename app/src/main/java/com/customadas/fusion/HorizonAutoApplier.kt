package com.customadas.fusion

import kotlin.math.abs

/**
 * Penerapan otomatis horizon dari [AutoHorizon] (Fase 6, opt-in).
 *
 * Kalibrasi horizon hanya diganti bila estimasi lajur menyimpang > [threshold] (fraksi
 * lebar/tinggi gambar, default 1,5%) dari kalibrasi aktif SECARA TERUS-MENERUS selama
 * [holdMs] (default 5 menit) — kejadian sesaat (jalan menanjak, beban bagasi) tidak
 * mengubah apa pun. Perubahan per langkah dibatasi [maxStep] dan hasil dijepit ke
 * rentang slider Pengaturan, sehingga estimasi buruk tidak bisa merusak kalibrasi.
 * Murni (tanpa Android) — dipanggil berkala (~2 s) dari service.
 */
class HorizonAutoApplier(
    private val holdMs: Long = 5 * 60_000L,
    private val threshold: Float = 0.015f,
    private val maxStep: Float = 0.03f
) {
    private var deviatingSinceMs = -1L

    /** Lama (ms) estimasi sudah menyimpang terus-menerus; 0 bila tidak. */
    fun deviatingForMs(nowMs: Long): Long = if (deviatingSinceMs < 0) 0 else nowMs - deviatingSinceMs

    fun reset() {
        deviatingSinceMs = -1L
    }

    /**
     * @param est estimasi terbaru (null = belum ada -> status tidak berubah)
     * @param out diisi (horizonX, horizonY) baru bila harus diterapkan
     * @return true bila kalibrasi harus diperbarui dengan [out]
     */
    fun check(nowMs: Long, est: AutoHorizon.Estimate?, curX: Float, curY: Float, out: FloatArray): Boolean {
        if (est == null) return false
        val dx = est.u - curX
        val dy = est.v - curY
        if (abs(dx) <= threshold && abs(dy) <= threshold) {
            deviatingSinceMs = -1L
            return false
        }
        if (deviatingSinceMs < 0) {
            deviatingSinceMs = nowMs
            return false
        }
        if (nowMs - deviatingSinceMs < holdMs) return false
        out[0] = (curX + dx.coerceIn(-maxStep, maxStep)).coerceIn(MIN_X, MAX_X)
        out[1] = (curY + dy.coerceIn(-maxStep, maxStep)).coerceIn(MIN_Y, MAX_Y)
        deviatingSinceMs = -1L
        return abs(out[0] - curX) > 1e-4f || abs(out[1] - curY) > 1e-4f
    }

    companion object {
        // sama dengan rentang slider Pengaturan langkah 2
        const val MIN_X = 0.35f
        const val MAX_X = 0.65f
        // v1.10: 0,30–0,70 → 0,20–0,80 — dashcam TS10s menunduk ±8° (horizon ±0,29, di luar rentang lama)
        const val MIN_Y = 0.20f
        const val MAX_Y = 0.80f
    }
}
