package com.customadas.ui

/**
 * Pilih tata letak (v1.1, murni & diuji). Kompak = app tampil di kartu homescreen launcher / jendela kecil
 * (multi-window, freeform) atau di display selain layar utama (launcher yang menyematkan app di virtual display).
 */
object LayoutMode {
    const val COMPACT_MAX_WIDTH_DP = 700f
    const val COMPACT_MAX_HEIGHT_DP = 380f

    /**
     * @param multiWindow activity di jendela freeform/split/PiP. Terverifikasi di TS10s (2026-12-06): launcher DoFun
     *  menampilkan app peta pilihan (`/data/tw/custom_pip_app_name`) sebagai task **freeform** 719×465 dp — di atas
     *  ambang lebar, jadi mode jendela harus ikut menentukan.
     */
    fun isCompact(widthDp: Float, heightDp: Float, onDefaultDisplay: Boolean, multiWindow: Boolean = false): Boolean =
        multiWindow || !onDefaultDisplay || widthDp < COMPACT_MAX_WIDTH_DP || heightDp < COMPACT_MAX_HEIGHT_DP
}
