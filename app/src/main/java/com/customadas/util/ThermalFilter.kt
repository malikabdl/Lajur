package com.customadas.util

/**
 * v1.21: median bergulir suhu (murni, tanpa alokasi setelah konstruksi).
 *
 * Uji jalan 12 Des 2026: maksimum SESAAT zona CPU/GPU melompat 55 → 63 → 54 °C dalam 5 s (lonjakan beban, bukan suhu
 * nyata). Satu sampel ≥ 65 °C membuat level HOT → dashcam & rekam kejadian jeda → 324 jeda 2–8 s (±18,8 menit hilang).
 * Median [window] sampel (±10 s pada tick 2 s) membuang lonjakan tunggal; panas sungguhan tetap terlihat ±6 s kemudian.
 */
class ThermalFilter(private val window: Int = 5) {
    private val buf = FloatArray(window)
    private val tmp = FloatArray(window)
    private var count = 0
    private var next = 0

    /** Tambah sampel (NaN diabaikan) dan kembalikan median saat ini (NaN bila belum ada sampel). */
    fun add(c: Float): Float {
        if (!c.isNaN()) {
            buf[next] = c
            next = (next + 1) % window
            if (count < window) count++
        }
        return median()
    }

    fun median(): Float {
        if (count == 0) return Float.NaN
        for (i in 0 until count) tmp[i] = buf[i]
        // insertion sort (≤ 5 elemen)
        for (i in 1 until count) {
            val v = tmp[i]; var j = i - 1
            while (j >= 0 && tmp[j] > v) { tmp[j + 1] = tmp[j]; j-- }
            tmp[j + 1] = v
        }
        return if (count % 2 == 1) tmp[count / 2] else (tmp[count / 2 - 1] + tmp[count / 2]) / 2f
    }

    fun reset() { count = 0; next = 0 }
}
