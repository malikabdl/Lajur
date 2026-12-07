package com.customadas.ui

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke

/**
 * Ikon garis sederhana HUD v1.3 (digambar di Canvas — tanpa dependensi material-icons). Semua ikon mengisi kotak
 * [DrawScope.size] persegi, stroke ±9% lebar.
 */
enum class HudIcon { VIEW_REAR, VIEW_TOP, NAVIGATE, CAMERA, MAP, MORE, FULLSCREEN, HOME, WORK, CLOSE }

fun DrawScope.drawHudIcon(icon: HudIcon, color: Color) {
    val s = size.minDimension
    val cx = size.width / 2f
    val cy = size.height / 2f
    val sw = s * 0.09f
    val stroke = Stroke(width = sw, cap = StrokeCap.Round)
    when (icon) {
        HudIcon.VIEW_REAR -> {           // jalan perspektif: dua tepi + marka tengah
            drawLine(color, Offset(cx - s * 0.16f, cy - s * 0.40f), Offset(cx - s * 0.42f, cy + s * 0.40f), sw, StrokeCap.Round)
            drawLine(color, Offset(cx + s * 0.16f, cy - s * 0.40f), Offset(cx + s * 0.42f, cy + s * 0.40f), sw, StrokeCap.Round)
            drawLine(color, Offset(cx, cy - s * 0.28f), Offset(cx, cy - s * 0.10f), sw, StrokeCap.Round)
            drawLine(color, Offset(cx, cy + s * 0.08f), Offset(cx, cy + s * 0.30f), sw, StrokeCap.Round)
        }
        HudIcon.VIEW_TOP -> {            // kotak + panah ego dari atas
            drawRoundRect(color, Offset(cx - s * 0.40f, cy - s * 0.40f), Size(s * 0.80f, s * 0.80f),
                CornerRadius(s * 0.12f), style = stroke)
            drawPath(Path().apply {
                moveTo(cx, cy - s * 0.20f); lineTo(cx + s * 0.15f, cy + s * 0.18f); lineTo(cx - s * 0.15f, cy + s * 0.18f); close()
            }, color)
        }
        HudIcon.NAVIGATE -> drawPath(Path().apply {
            moveTo(cx, cy - s * 0.44f); lineTo(cx + s * 0.34f, cy + s * 0.40f)
            lineTo(cx, cy + s * 0.22f); lineTo(cx - s * 0.34f, cy + s * 0.40f); close()
        }, color)
        HudIcon.CAMERA -> {
            drawRoundRect(color, Offset(cx - s * 0.44f, cy - s * 0.26f), Size(s * 0.88f, s * 0.62f),
                CornerRadius(s * 0.12f), style = stroke)
            drawRoundRect(color, Offset(cx - s * 0.16f, cy - s * 0.40f), Size(s * 0.32f, s * 0.12f), CornerRadius(s * 0.05f))
            drawCircle(color, s * 0.15f, Offset(cx, cy + s * 0.05f), style = stroke)
        }
        HudIcon.MAP -> drawPath(Path().apply {      // peta lipat
            moveTo(cx - s * 0.42f, cy - s * 0.30f); lineTo(cx - s * 0.14f, cy - s * 0.40f); lineTo(cx + s * 0.14f, cy - s * 0.30f)
            lineTo(cx + s * 0.42f, cy - s * 0.40f); lineTo(cx + s * 0.42f, cy + s * 0.30f); lineTo(cx + s * 0.14f, cy + s * 0.40f)
            lineTo(cx - s * 0.14f, cy + s * 0.30f); lineTo(cx - s * 0.42f, cy + s * 0.40f); close()
            moveTo(cx - s * 0.14f, cy - s * 0.40f); lineTo(cx - s * 0.14f, cy + s * 0.30f)
            moveTo(cx + s * 0.14f, cy - s * 0.30f); lineTo(cx + s * 0.14f, cy + s * 0.40f)
        }, color, style = stroke)
        HudIcon.MORE -> for (k in -1..1) drawCircle(color, s * 0.08f, Offset(cx + k * s * 0.30f, cy))
        HudIcon.FULLSCREEN -> {
            val a = s * 0.34f; val l = s * 0.20f
            for (sx in intArrayOf(-1, 1)) for (sy in intArrayOf(-1, 1)) {
                val px = cx + sx * a; val py = cy + sy * a
                drawLine(color, Offset(px, py), Offset(px - sx * l, py), sw, StrokeCap.Round)
                drawLine(color, Offset(px, py), Offset(px, py - sy * l), sw, StrokeCap.Round)
            }
        }
        HudIcon.HOME -> {                // atap + badan rumah + pintu
            drawPath(Path().apply {
                moveTo(cx - s * 0.42f, cy - s * 0.02f); lineTo(cx, cy - s * 0.40f); lineTo(cx + s * 0.42f, cy - s * 0.02f)
                moveTo(cx - s * 0.30f, cy - s * 0.12f); lineTo(cx - s * 0.30f, cy + s * 0.38f); lineTo(cx + s * 0.30f, cy + s * 0.38f)
                lineTo(cx + s * 0.30f, cy - s * 0.12f)
                moveTo(cx - s * 0.08f, cy + s * 0.38f); lineTo(cx - s * 0.08f, cy + s * 0.14f); lineTo(cx + s * 0.08f, cy + s * 0.14f)
                lineTo(cx + s * 0.08f, cy + s * 0.38f)
            }, color, style = stroke)
        }
        HudIcon.WORK -> {                // tas kerja
            drawRoundRect(color, Offset(cx - s * 0.42f, cy - s * 0.20f), Size(s * 0.84f, s * 0.56f),
                CornerRadius(s * 0.08f), style = stroke)
            drawRoundRect(color, Offset(cx - s * 0.14f, cy - s * 0.38f), Size(s * 0.28f, s * 0.18f),
                CornerRadius(s * 0.05f), style = stroke)
            drawLine(color, Offset(cx - s * 0.42f, cy + s * 0.02f), Offset(cx + s * 0.42f, cy + s * 0.02f), sw * 0.8f)
        }
        HudIcon.CLOSE -> {
            drawLine(color, Offset(cx - s * 0.28f, cy - s * 0.28f), Offset(cx + s * 0.28f, cy + s * 0.28f), sw, StrokeCap.Round)
            drawLine(color, Offset(cx + s * 0.28f, cy - s * 0.28f), Offset(cx - s * 0.28f, cy + s * 0.28f), sw, StrokeCap.Round)
        }
    }
}
