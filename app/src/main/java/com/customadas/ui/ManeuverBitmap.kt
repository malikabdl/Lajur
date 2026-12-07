package com.customadas.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import com.customadas.nav.Maneuver
import kotlin.math.cos
import kotlin.math.sin

/**
 * Panah belokan sebagai [Bitmap] (v1.1, untuk widget RemoteViews) — bentuk sama dengan `drawManeuver` di NavCard.
 * Dicache per (tipe, warna); hanya dipanggil saat isi widget berubah (≤ 1 Hz, main thread).
 */
object ManeuverBitmap {
    private const val SIZE = 96
    private val cache = HashMap<Long, Bitmap>()

    @Synchronized
    fun get(m: Maneuver, color: Int): Bitmap =
        cache.getOrPut((m.ordinal.toLong() shl 32) or (color.toLong() and 0xFFFFFFFFL)) { draw(m, color) }

    private fun draw(m: Maneuver, color: Int): Bitmap {
        val bmp = Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        val w = SIZE.toFloat(); val h = SIZE.toFloat()
        val sw = w * 0.13f
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color; style = Paint.Style.STROKE; strokeWidth = sw
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }
        val cx = w / 2f
        when (m) {
            Maneuver.ARRIVE -> {
                c.drawCircle(cx, h * 0.42f, w * 0.30f, fill)
                fill.alpha = 90
                c.drawCircle(cx, h * 0.85f, w * 0.14f, fill)
                return bmp
            }
            Maneuver.UTURN -> {
                val p = Path().apply {
                    moveTo(w * 0.68f, h * 0.92f); lineTo(w * 0.68f, h * 0.38f)
                    cubicTo(w * 0.68f, h * 0.08f, w * 0.30f, h * 0.08f, w * 0.30f, h * 0.38f)
                    lineTo(w * 0.30f, h * 0.62f)
                }
                c.drawPath(p, stroke)
                head(c, w * 0.30f, h * 0.72f, 180f, w * 0.22f, fill)
                return bmp
            }
            Maneuver.ROUNDABOUT -> {
                c.drawCircle(cx, h * 0.45f, w * 0.18f, stroke)
                c.drawLine(cx, h * 0.95f, cx, h * 0.63f, stroke)
                val a = Math.toRadians(45.0)
                val sx = cx + (w * 0.18f * sin(a)).toFloat(); val sy = h * 0.45f - (w * 0.18f * cos(a)).toFloat()
                val ex = sx + (w * 0.2f * sin(a)).toFloat(); val ey = sy - (w * 0.2f * cos(a)).toFloat()
                c.drawLine(sx, sy, ex, ey, stroke)
                head(c, ex, ey, 45f, w * 0.22f, fill)
                return bmp
            }
            else -> Unit
        }
        val ang = when (m) {
            Maneuver.SLIGHT_LEFT -> -45f; Maneuver.LEFT -> -90f; Maneuver.SHARP_LEFT -> -135f
            Maneuver.SLIGHT_RIGHT -> 45f; Maneuver.RIGHT -> 90f; Maneuver.SHARP_RIGHT -> 135f
            Maneuver.KEEP_LEFT -> -30f; Maneuver.KEEP_RIGHT -> 30f
            else -> 0f
        }
        val by = if (ang == 0f) h * 0.30f else h * 0.55f
        c.drawLine(cx, h * 0.95f, cx, by, stroke)
        if (ang == 0f) { head(c, cx, h * 0.20f, 0f, w * 0.26f, fill); return bmp }
        val a = Math.toRadians(ang.toDouble())
        val len = w * 0.30f
        val ex = cx + (len * sin(a)).toFloat(); val ey = by - (len * cos(a)).toFloat()
        c.drawLine(cx, by, ex, ey, stroke)
        head(c, ex + (w * 0.08f * sin(a)).toFloat(), ey - (w * 0.08f * cos(a)).toFloat(), ang, w * 0.26f, fill)
        return bmp
    }

    /** Segitiga kepala panah di (tx,ty) menghadap [angDeg] (0 = atas, searah jarum jam). */
    private fun head(c: Canvas, tx: Float, ty: Float, angDeg: Float, size: Float, p: Paint) {
        val a = Math.toRadians(angDeg.toDouble())
        val dx = sin(a).toFloat(); val dy = -cos(a).toFloat()      // arah maju
        val px = -dy; val py = dx                                   // tegak lurus
        val bx = tx - dx * size; val by = ty - dy * size
        val path = Path().apply {
            moveTo(tx, ty)
            lineTo(bx + px * size * 0.6f, by + py * size * 0.6f)
            lineTo(bx - px * size * 0.6f, by - py * size * 0.6f)
            close()
        }
        c.drawPath(path, p)
    }
}
