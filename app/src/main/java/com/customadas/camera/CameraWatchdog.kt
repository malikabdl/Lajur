package com.customadas.camera

/**
 * v1.20.6: penjaga kamera macet (logika murni, diuji JVM, tanpa alokasi).
 *
 * Terlihat di TS10s: sesudah dashcam dicabut-pasang / menyala ulang, pustaka vendor bisa langsung `startPreview → 0`
 * (status STREAMING) padahal dashcam belum selesai boot, lalu terus mengirim frame kosong ("videoFrameSize = 0")
 * tanpa event putus — kamera 0 fps sampai app dimulai ulang. Penjaga ini meminta mulai ulang kamera bila status
 * STREAMING tetapi tidak ada frame selama [stallMs]; jeda bertambah (×2, maks [maxStallMs]) bila terus gagal,
 * kembali normal begitu frame pertama datang.
 */
class CameraWatchdog(
    private val stallMs: Long = 8_000L,
    private val maxStallMs: Long = 60_000L
) {
    private var sinceMs = -1L
    private var failures = 0

    /** Jumlah mulai ulang yang diminta sejak proses mulai (untuk log/diagnostik). */
    var restarts = 0
        private set

    /** Dipanggil tiap putaran worker selama kamera berstatus STREAMING (mulai menghitung bila belum). */
    fun onStreaming(nowMs: Long) {
        if (sinceMs < 0) sinceMs = nowMs
    }

    /** Frame baru diterima: kamera sehat. */
    fun onFrame(nowMs: Long) {
        sinceMs = nowMs
        failures = 0
    }

    /** Kamera tidak streaming / replay: berhenti menghitung (jeda gagal tetap diingat). */
    fun reset() {
        sinceMs = -1L
    }

    /** Batas tanpa frame saat ini (8 → 16 → 32 → 60 s). */
    fun limitMs(): Long = minOf(stallMs shl failures, maxStallMs)

    /** true = kamera macet → hentikan supaya jalur reconnect membukanya lagi. */
    fun shouldRestart(nowMs: Long): Boolean {
        if (sinceMs < 0 || nowMs - sinceMs < limitMs()) return false
        sinceMs = -1L
        if (failures < MAX_SHIFT) failures++
        restarts++
        return true
    }

    private companion object {
        const val MAX_SHIFT = 3
    }
}
