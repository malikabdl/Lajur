package com.customadas.assist

import com.customadas.util.tr

/** Kalimat suara peringatan EN/ID (v1.2 → v1.8 dua bahasa, murni). Singkat: TTS harus selesai < 2 s. */
object AlertPhrases {
    val FCW_CRITICAL get() = tr("Brake!", "Awas, rem!")
    val FCW_CAUTION get() = tr("Careful, too close", "Hati-hati, jarak terlalu dekat")
    val LEAD_DEPARTED get() = tr("The car ahead is moving", "Mobil depan sudah jalan")
    val REST_LDW get() = tr("Drifting out of lane often, take a break", "Sering keluar lajur, sebaiknya istirahat")

    val GREEN_LIGHT get() = tr("The light is green", "Lampu sudah hijau")
    /** v1.9.3: banner saat lampu merah sudah ±1 menit (hanya nada pelan, tidak diucapkan). */
    val LONG_RED get() = tr("Red for a minute — get ready", "Sudah semenit merah — siap-siap jalan")
    val RED_LIGHT get() = tr("Red light ahead", "Lampu merah di depan")
    val CHARGING_LOW get() = tr("Battery is not charging well", "Pengisian aki lemah")
    val BATTERY_LOW get() = tr("Car battery is low", "Aki mobil lemah")

    fun coolantHot(c: Int): String = tr("Engine is hot, $c degrees", "Mesin panas, $c derajat")
    /** v1.12 (P3-1): pesan HMI sekilas tanpa kode mentah OBD di layar berkendara (kode lengkap tetap di Pengaturan → OBD). */
    fun checkEngine(code: String): String =
        if (code.isBlank()) tr("Check engine (inspect when stopped)", "Periksa mesin (cek saat berhenti)")
        else tr("Check engine — inspect when stopped", "Periksa mesin — cek saat berhenti")

    /** "Speed camera in 300 metres, limit 60" / "Kamera kecepatan 300 meter lagi, batas 60". */
    fun speedCamera(distM: Int, limitKmh: Int): String {
        val d = (distM / 50).coerceAtLeast(1) * 50
        return if (limitKmh > 0) tr("Speed camera in $d metres, limit $limitKmh", "Kamera kecepatan $d meter lagi, batas $limitKmh")
        else tr("Speed camera in $d metres", "Kamera kecepatan $d meter lagi")
    }

    /** "Toll gate in 500 metres" / "Gerbang tol 500 meter lagi" (+ nama gerbang bila ada di OSM). */
    fun tollGate(distM: Int, name: String): String {
        val d = ((distM + 25) / 50).coerceAtLeast(1) * 50          // dibulatkan terdekat: 498 → 500
        return if (name.isNotEmpty()) tr("Toll gate in $d metres, $name", "Gerbang tol $d meter lagi, $name")
        else tr("Toll gate in $d metres", "Gerbang tol $d meter lagi")
    }

    /** v1.11: meter dibulatkan ke 50 terdekat (≥ 50); ≥ 950 m → "1 kilometre". */
    private fun near(distM: Int): Int = ((distM + 25) / 50).coerceAtLeast(1) * 50

    fun railCrossing(distM: Int): String = near(distM).let { tr("Railway crossing in $it metres", "Perlintasan kereta $it meter lagi") }

    fun signalAhead(distM: Int): String = near(distM).let { tr("Traffic lights in $it metres", "Persimpangan berlampu $it meter lagi") }

    val SPEED_BUMP: String get() = tr("Speed bump ahead", "Polisi tidur di depan")
    val ROUGH_ROAD: String get() = tr("Rough road ahead", "Jalan rusak di depan")
    val STEEP_DESCENT: String get() = tr("Steep descent ahead, be careful", "Turunan curam di depan, hati-hati")
    val STEEP_ASCENT: String get() = tr("Steep uphill ahead", "Tanjakan curam di depan")
    val ROUNDABOUT: String get() = tr("Roundabout ahead", "Bundaran di depan")
    val SCHOOL_ZONE: String get() = tr("School zone ahead, slow down", "Zona sekolah, kurangi kecepatan")

    fun hazard(type: String): String = when {
        type.contains("curve") || type.contains("turn") -> tr("Sharp curve ahead", "Tikungan tajam di depan")
        type.contains("flood") -> tr("Flood-prone area ahead", "Area rawan banjir di depan")
        type.contains("landslide") || type.contains("rock") -> tr("Landslide-prone area ahead", "Area rawan longsor di depan")
        else -> tr("Hazard area ahead", "Area rawan di depan")
    }

    fun maxHeight(m: Float): String {
        val s = String.format(java.util.Locale.US, "%.1f", m)
        return tr("Low clearance $s metres ahead", "Batas tinggi $s meter di depan")
    }

    fun restArea(distM: Int, name: String): String {
        val d = if (distM >= 950) tr("1 kilometre", "1 kilometer") else near(distM).let { tr("$it metres", "$it meter") }
        return if (name.isNotEmpty()) tr("$name in $d", "$name $d lagi") else tr("Rest area in $d", "Rest area $d lagi")
    }

    fun exitAhead(distM: Int, text: String): String {
        val d = if (distM >= 950) tr("1 kilometre", "1 kilometer") else near(distM).let { tr("$it metres", "$it meter") }
        return if (text.isNotEmpty()) tr("Exit $text in $d", "Exit $text $d lagi") else tr("Exit in $d", "Exit $d lagi")
    }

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
