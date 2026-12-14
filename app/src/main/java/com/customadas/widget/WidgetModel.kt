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

        /**
         * v1.21: tata letak penuh butuh ±300×130 dp (kolom kiri angka 46 sp + km/h + "Depan … m" ±95 dp + padding/pita
         * 34 dp; panah 56 dp + jarak 24 sp). Lebih kecil = ringkas. Kecil minimum = minResize di widget_adas_info.xml.
         */
        const val FULL_MIN_W_DP = 300
        const val FULL_MIN_H_DP = 130
        const val SMALL_MIN_W_DP = 180
        const val SMALL_MIN_H_DP = 90

        /** Untuk API < 31 (tanpa RemoteViews responsif): ukuran widget dari opsi launcher (dp). 0 = tak diketahui → penuh. */
        fun compactLayout(widthDp: Int, heightDp: Int): Boolean =
            widthDp > 0 && heightDp > 0 && (widthDp < FULL_MIN_W_DP || heightDp < FULL_MIN_H_DP)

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
