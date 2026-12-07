package com.customadas.assist

import com.customadas.util.tr

/** Kalimat suara peringatan EN/ID (v1.2 → v1.8 dua bahasa, murni). Singkat: TTS harus selesai < 2 s. */
object AlertPhrases {
    val FCW_CRITICAL get() = tr("Brake!", "Awas, rem!")
    val FCW_CAUTION get() = tr("Careful, too close", "Hati-hati, jarak terlalu dekat")
    val LEAD_DEPARTED get() = tr("The car ahead is moving", "Mobil depan sudah jalan")
    val REST_LDW get() = tr("Drifting out of lane often, take a break", "Sering keluar lajur, sebaiknya istirahat")

    fun ldw(state: Int): String = when (state) {
        1 -> tr("Leaving lane, left", "Keluar lajur kiri")
        2 -> tr("Leaving lane, right", "Keluar lajur kanan")
        else -> tr("Leaving lane", "Keluar lajur")
    }

    fun speedLimit(kmh: Int): String = tr("Speed limit $kmh", "Batas kecepatan $kmh")

    /** "Sudah 2 jam menyetir, …" / "You've been driving for 2 hours 30 minutes, …". */
    fun restTime(drivingMs: Long): String {
        val min = (drivingMs / 60_000L).toInt()
        val h = min / 60; val m = (min % 60) / 10 * 10
        val hEn = if (h == 1) "1 hour" else "$h hours"
        val dur = if (m == 0) tr(hEn, "$h jam") else tr("$hEn $m minutes", "$h jam $m menit")
        return tr("You've been driving for $dur, take a break", "Sudah $dur menyetir, sebaiknya istirahat")
    }
}
