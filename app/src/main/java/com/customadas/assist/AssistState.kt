package com.customadas.assist

/** Status asisten untuk HUD/widget (v1.2, immutable; nilai sudah dibulatkan untuk tampilan). */
data class AssistState(
    /** Batas kecepatan yang ditampilkan (km/h), 0 = tidak ada. */
    val limitKmh: Int = 0,
    val overspeed: Boolean = false,
    /** Banner info singkat (kosong = tidak ada). */
    val banner: String = "",
    val bannerKind: Int = BANNER_NONE,
    /** Sedang menulis kejadian. */
    val recording: Boolean = false,
    /** Perjalanan berjalan: jarak 0,1 km & menit menyetir (−1 = tidak ada perjalanan). */
    val tripKm: Float = -1f,
    val tripMin: Int = 0,
    /** v1.18: badge pasif kontekstual di sebelah rambu batas kecepatan (BADGE_*). */
    val zoneBadge: Int = BADGE_NONE,
    val zoneBadgeText: String = "",
    /** v1.18: pil biru Rest Area terdekat di tol (kosong = tidak ada). */
    val restTag: String = ""
) {
    companion object {
        const val BANNER_NONE = 0
        const val BANNER_LEAD = 1
        const val BANNER_REST = 2
        const val BANNER_EVENT = 3
        const val BANNER_LIGHT = 4
        const val BANNER_CAMERA = 5
        const val BANNER_ENGINE = 6

        const val BADGE_NONE = 0
        const val BADGE_SCHOOL = 1
        const val BADGE_ETLE = 2
        const val BADGE_HAZARD = 3
        const val BADGE_MAXHEIGHT = 4
        const val BADGE_INCLINE = 5
        const val BADGE_ROUGH = 6
    }
}
