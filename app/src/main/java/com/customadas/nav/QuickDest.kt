package com.customadas.nav

import com.customadas.util.I18n
import com.customadas.util.tr

import com.customadas.map.RoadGeometry
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * v1.4 (F4): kartu tujuan cepat di panel peta (tanpa navigasi aktif) — "Mau ke mana?" + Rumah | Kantor.
 * Keterangan di bawah nama = jarak garis lurus dari posisi kini, dihitung lokal (TANPA permintaan rute/jaringan).
 */
object QuickDest {
    /** "≈ 8,2 km" / "≈ 350 m" / tr("here", "di sini") ; "" bila posisi tidak diketahui. */
    fun distanceLabel(lat: Double, lon: Double, p: Place): String {
        if (lat.isNaN() || lon.isNaN()) return ""
        val e = RoadGeometry.eastM(p.lon, lon, lat)
        val n = RoadGeometry.northM(p.lat, lat)
        val d = sqrt(e * e + n * n)
        return when {
            d < 100.0 -> tr("here", "di sini")
            d < 1000.0 -> "≈ ${((d / 50.0).roundToInt() * 50)} m"
            d < 100_000.0 -> "≈ " + String.format(I18n.locale, "%.1f km", d / 1000.0)
            else -> "≈ ${(d / 1000.0).roundToInt()} km"
        }
    }
}
