package com.customadas.assist

/** Kalimat suara peringatan bahasa Indonesia (v1.2, murni). Singkat: TTS harus selesai < 2 s. */
object AlertPhrases {
    const val FCW_CRITICAL = "Awas, rem!"
    const val FCW_CAUTION = "Hati-hati, jarak terlalu dekat"
    const val LEAD_DEPARTED = "Mobil depan sudah jalan"
    const val REST_LDW = "Sering keluar lajur, sebaiknya istirahat"

    fun ldw(state: Int): String = when (state) {
        1 -> "Keluar lajur kiri"
        2 -> "Keluar lajur kanan"
        else -> "Keluar lajur"
    }

    fun speedLimit(kmh: Int): String = "Batas kecepatan $kmh"

    /** "Sudah 2 jam menyetir, …" / "Sudah 2 jam 30 menit menyetir, …". */
    fun restTime(drivingMs: Long): String {
        val min = (drivingMs / 60_000L).toInt()
        val h = min / 60; val m = (min % 60) / 10 * 10
        val dur = if (m == 0) "$h jam" else "$h jam $m menit"
        return "Sudah $dur menyetir, sebaiknya istirahat"
    }
}
