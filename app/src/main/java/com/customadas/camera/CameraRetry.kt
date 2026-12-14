package com.customadas.camera

/**
 * v1.21.1: jeda antar percobaan membuka kamera (logika murni, diuji JVM).
 *
 * Terlihat di TS10s (14 Des, sesudah APK dipasang saat dashcam streaming): firmware dashcam macet,
 * `claimInterface(force)` menggantung ±18 s lalu gagal; menutup sambungan membuat dashcam ter-reset di USB
 * (USB_DEVICE_ATTACHED baru). Dulu dicoba lagi tiap 3 s → siklus reset ±22 s tanpa henti.
 * Kini gagal membuka berturut-turut → jeda 3 → 6 → 12 → 24 → 30 s; kembali 3 s begitu kamera streaming.
 * Kamera belum ada / menunggu izin tetap 3 s (tidak menyentuh dashcam).
 */
class CameraRetry(private val baseMs: Long = 3_000L, private val maxMs: Long = 30_000L) {
    /** Gagal membuka berturut-turut. */
    var failures = 0
        private set

    /** Jeda sebelum percobaan berikutnya. */
    fun delayMs(): Long = if (failures == 0) baseMs else minOf(baseMs shl minOf(failures, 10), maxMs)

    /** Hasil percobaan: [openFailed] = perangkat ada tetapi gagal dibuka/diklaim. */
    fun onAttempt(streaming: Boolean, openFailed: Boolean) {
        failures = when {
            streaming -> 0
            openFailed -> failures + 1
            else -> 0
        }
    }
}
