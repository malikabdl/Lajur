package com.customadas.yolo

/**
 * Geometri input YOLO (v0.8, input W x H — persegi atau persegi panjang). Fungsi murni tanpa alokasi,
 * dipakai di hot path YoloEngine dan diuji unit.
 *
 * Letterbox YoloPreprocessor: skala mengikuti LEBAR (x input 0..1 == x frame 0..1), konten setinggi
 * [contentH] piksel ditaruh mulai [padTop]. Output TFLite Ultralytics ternormalisasi PER SUMBU
 * (x / W, y / H) atau piksel input (dideteksi dari nilai maksimum).
 */
object YoloGeometry {

    /** Koordinat/ukuran sumbu-x model -> 0..1 relatif lebar input. */
    fun normX(v: Float, normalized: Boolean, inputW: Int): Float = if (normalized) v else v / inputW

    /** Koordinat/ukuran sumbu-y model -> 0..1 relatif tinggi input. */
    fun normY(v: Float, normalized: Boolean, inputH: Int): Float = if (normalized) v else v / inputH

    /** y ternormalisasi input (0..1 dari H) -> y ternormalisasi frame asli (0..1), letterbox dibuang. */
    fun frameY(yInput: Float, inputH: Int, padTop: Int, contentH: Int): Float =
        ((yInput * inputH - padTop) / contentH).coerceIn(0f, 1f)
}
