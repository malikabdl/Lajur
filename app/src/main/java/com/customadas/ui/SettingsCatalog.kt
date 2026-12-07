package com.customadas.ui

import java.text.Normalizer
import java.util.Locale

/**
 * v1.4 (F6, pola Figma "Settings"): daftar grup Pengaturan + kata kunci pencarian. Murni (diuji JVM).
 * Urutan = urutan sidebar; indeks dipakai [SettingsScreen].
 */
object SettingsCatalog {
    const val ALERTS = 0
    const val ASSIST = 1
    const val DISPLAY = 2
    const val MAP_NAV = 3
    const val SPEED = 4
    const val RECORD = 5
    const val CALIB = 6
    const val SYSTEM = 7

    data class Group(val title: String, val keywords: List<String>)

    val GROUPS = listOf(
        Group("Peringatan", listOf("fcw", "ldw", "tabrakan", "lajur", "stop go", "bunyi", "nada", "suara", "sensitivitas",
            "kecepatan minimum", "latar belakang", "demo")),
        Group("Asisten", listOf("batas kecepatan", "toleransi", "rambu", "mobil depan", "istirahat", "lelah", "perjalanan", "trip")),
        Group("Tampilan", listOf("tema", "terang", "gelap", "siang", "malam", "otomatis", "lampu", "hujan", "cuaca", "open-meteo", "kabut", "mendung", "badai", "petir", "salju", "gerimis")),
        Group("Peta & navigasi", listOf("peta", "osm", "rute", "google maps", "waze", "notifikasi", "suara navigasi")),
        Group("Kecepatan (OBD)", listOf("obd", "elm327", "bluetooth", "gps", "kecepatan")),
        Group("Rekaman & data", listOf("rekam", "kejadian", "dataset", "sesi", "replay", "putar ulang", "fine-tune")),
        Group("Kalibrasi kamera", listOf("kalibrasi", "hfov", "papan catur", "distorsi", "horizon", "tinggi kamera",
            "jarak", "skala", "lebar lajur", "intrinsik", "ekstrinsik", "pitch")),
        Group("Sistem", listOf("yolo", "model", "versi", "lisensi"))
    )

    /** Indeks grup yang cocok dengan [query] (judul atau kata kunci, tanpa beda huruf besar/diakritik); kosong = semua. */
    fun filter(query: String): List<Int> {
        val q = norm(query)
        if (q.isEmpty()) return GROUPS.indices.toList()
        val words = q.split(' ').filter { it.isNotEmpty() }
        return GROUPS.indices.filter { i ->
            val g = GROUPS[i]
            val hay = norm(g.title) + " " + g.keywords.joinToString(" ") { norm(it) }
            words.all { hay.contains(it) }
        }
    }

    /** Grup yang ditampilkan: [current] bila masih lolos filter, selain itu hasil pertama (atau [current] bila kosong). */
    fun effective(current: Int, matches: List<Int>): Int =
        if (matches.isEmpty() || current in matches) current else matches.first()

    /** Pilihan kecepatan minimum peringatan (km/h); 0 = selalu aktif. */
    val MIN_SPEEDS = intArrayOf(0, 30, 50, 60, 80)

    /** Indeks pilihan terdekat dengan nilai lama (mis. 20 dari slider v1.3 → 30). Seri → yang lebih kecil. */
    fun nearestIndex(options: IntArray, v: Int): Int {
        var best = 0
        for (i in options.indices) if (kotlin.math.abs(options[i] - v) < kotlin.math.abs(options[best] - v)) best = i
        return best
    }

    private fun norm(s: String): String =
        Normalizer.normalize(s.lowercase(Locale.ROOT), Normalizer.Form.NFD)
            .replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^a-z0-9]+"), " ")
            .trim()
}
