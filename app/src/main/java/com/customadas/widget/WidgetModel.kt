package com.customadas.widget

import com.customadas.util.tr

import android.graphics.Bitmap
import com.customadas.nav.Maneuver
import com.customadas.nav.NavState
import com.customadas.ui.formatDistance
import kotlin.math.roundToInt

/**
 * Isi widget homescreen (v1.1, murni & diuji). Nilai sudah dibulatkan ke yang tampil di layar, sehingga
 * `equals` = "tampilan berubah" → RemoteViews hanya dibuat & dikirim saat ada yang berbeda.
 */
data class WidgetModel(
    val running: Boolean,
    val day: Boolean = false,
    val speedKmh: Int = 0,
    /** "Depan 25 m" atau kosong. */
    val leadText: String = "",
    /** 0 = aman, 1 = FCW waspada, 2 = LDW, 3 = FCW kritis. */
    val alert: Int = 0,
    val navActive: Boolean = false,
    val maneuver: Maneuver = Maneuver.STRAIGHT,
    /** Panah dari notifikasi Google Maps/Waze (referensi; sama = bitmap yang sama). */
    val icon: Bitmap? = null,
    val distText: String = "",
    val instruction: String = "",
    /** v1.2: batas kecepatan OSM (0 = tidak ada) & lewat batas. */
    val limitKmh: Int = 0,
    val overspeed: Boolean = false
) {
    companion object {
        val OFF = WidgetModel(running = false)

        /** Jarak depan dibulatkan 5 m (< 50 m) / 10 m — derau jarak tidak memicu update tiap detik. */
        fun leadText(distM: Float): String = when {
            distM.isNaN() || distM <= 0f || distM > 150f -> ""
            distM < 50f -> tr("Ahead ${((distM / 5f).roundToInt() * 5).coerceAtLeast(5)} m", "Depan ${((distM / 5f).roundToInt() * 5).coerceAtLeast(5)} m")
            else -> tr("Ahead ${(distM / 10f).roundToInt() * 10} m", "Depan ${(distM / 10f).roundToInt() * 10} m")
        }

        fun alertOf(fcwState: Int, ldwState: Int): Int = when {
            fcwState == 2 -> 3
            ldwState != 0 -> 2
            fcwState == 1 -> 1
            else -> 0
        }

        fun of(day: Boolean, speedKmh: Float, leadDistM: Float, fcwState: Int, ldwState: Int, nav: NavState?,
               limitKmh: Int = 0, overspeed: Boolean = false): WidgetModel =
            WidgetModel(
                running = true,
                day = day,
                speedKmh = if (speedKmh.isNaN()) 0 else speedKmh.roundToInt().coerceAtLeast(0),
                leadText = leadText(leadDistM),
                alert = alertOf(fcwState, ldwState),
                navActive = nav != null,
                maneuver = nav?.maneuver ?: Maneuver.STRAIGHT,
                icon = nav?.icon,
                distText = nav?.let { formatDistance(it.distToManeuverM, it.arrived) } ?: "",
                instruction = nav?.instruction ?: "",
                limitKmh = limitKmh,
                overspeed = overspeed && limitKmh > 0
            )
    }
}
