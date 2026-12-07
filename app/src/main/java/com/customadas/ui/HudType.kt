package com.customadas.ui

import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.sp

/**
 * v1.4 (F1): skala tipografi tetap untuk seluruh UI (pola kit Figma "Model 3 UI": 46/36/28/24/18/16/14).
 * Satu tempat untuk mengatur ukuran huruf; angka kecepatan (84 sp) adalah ukuran "display" tersendiri.
 */
object HudType {
    val H1: TextUnit = 46.sp       // judul layar besar
    val H2: TextUnit = 36.sp       // jarak belokan
    val H3: TextUnit = 28.sp       // judul bagian / banner peringatan kecil
    val H4: TextUnit = 24.sp       // angka dock (tiba, sisa)
    val Title: TextUnit = 18.sp    // nama jalan, judul baris
    val Body: TextUnit = 16.sp     // isi
    val Caption: TextUnit = 14.sp  // keterangan abu-abu
    val Small: TextUnit = 12.sp    // label ikon, atribusi

    /** Ukuran lama (sp) → tingkat skala terdekat; dipakai saat migrasi & dijaga [HudTypeTest]. */
    fun snap(sp: Float): Float = when {
        sp <= 12.5f -> 12f
        sp <= 14.5f -> 14f
        sp <= 16.5f -> 16f
        sp <= 20f -> 18f
        sp <= 25f -> 24f
        sp <= 31f -> 28f
        sp <= 40f -> 36f
        sp <= 60f -> 46f
        else -> sp
    }
}
