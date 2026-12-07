package com.customadas.nav

import android.graphics.Bitmap

/** Tipe belokan (untuk panah kartu & suara). */
enum class Maneuver {
    DEPART, STRAIGHT, SLIGHT_LEFT, LEFT, SHARP_LEFT, SLIGHT_RIGHT, RIGHT, SHARP_RIGHT, UTURN,
    ROUNDABOUT, KEEP_LEFT, KEEP_RIGHT, MERGE, ARRIVE, UNKNOWN
}

/** Asal petunjuk belokan: rute OSM bawaan, atau notifikasi Google Maps / Waze. */
enum class NavSource { OSM, GMAPS, WAZE }

/** Tempat (hasil cari / favorit / terakhir). */
data class Place(val name: String, val address: String, val lat: Double, val lon: Double)

/**
 * Snapshot navigasi untuk HUD (v1.0, IMUTABEL). Terpisah dari WorldState (kontrak perception tidak diubah).
 * Garis rute 3D TIDAK ada di sini — renderer membaca [NavigationManager.routeMesh] + indeks segmen.
 */
data class NavState(
    val source: NavSource,
    val maneuver: Maneuver,
    /** Jarak ke belokan berikutnya (m), NaN = tidak diketahui. */
    val distToManeuverM: Float,
    /** Kalimat lengkap, mis. "Belok kanan ke Jl. M.H. Thamrin". */
    val instruction: String,
    val roadName: String,
    /** Perkiraan tiba (epoch ms), 0 = tidak diketahui. */
    val etaEpochMs: Long,
    /** Teks ETA mentah dari app eksternal bila ada (mis. "12 mnt · 5,2 km"). */
    val etaText: String,
    /** Sisa jarak rute (m), NaN = tidak diketahui. */
    val remainingM: Float,
    /** Panah dari notifikasi Google Maps/Waze (sumber eksternal saja). */
    val icon: Bitmap?,
    /** Rute OSM aktif (garis biru di 3D). */
    val routeActive: Boolean,
    val offRoute: Boolean,
    /** Rute eksternal berbeda dari rute OSM > 30 s (garis diredupkan). */
    val diverged: Boolean,
    val arrived: Boolean,
    val destination: String,
    /** Status singkat: "Menghitung rute…", "Tidak bisa hitung ulang rute", dst. Kosong = normal. */
    val status: String,
    /** v1.4 (F3): langkah sesudah belokan berikutnya ("lalu ↱ Jl. … · 400 m"); null = tidak ada / sumber eksternal. */
    val then: NextStep? = null,
    /** v1.5 (G1): belokan berikutnya s/d [NavMerge.UPCOMING_MAX] untuk daftar belokan; kosong = sumber eksternal. */
    val upcoming: List<UpcomingStep> = emptyList()
)

/** Satu baris daftar belokan: [distM] = jarak dari mobil ke belokan ini. */
data class UpcomingStep(val maneuver: Maneuver, val title: String, val subtitle: String, val distM: Float)

/** Langkah sesudah belokan berikutnya; [afterM] = jarak dari belokan berikutnya ke langkah ini. */
data class NextStep(val maneuver: Maneuver, val title: String, val afterM: Float)
