package com.customadas.widget

import com.customadas.util.tr

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.customadas.MainActivity
import com.customadas.R
import com.customadas.ui.ManeuverBitmap

/** [WidgetModel] → [RemoteViews] (v1.1). Ketuk di mana saja = buka MainActivity. */
object WidgetRenderer {
    private const val GREEN = 0xFF2ECC71.toInt()
    private const val AMBER = 0xFFFFB020.toInt()
    private const val RED = 0xFFFF3B30.toInt()
    private const val GREY = 0xFF7A828C.toInt()

    fun build(ctx: Context, m: WidgetModel): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_adas)
        val text = if (m.day) 0xFF111418.toInt() else 0xFFFFFFFF.toInt()
        val dim = if (m.day) 0xFF5F6873.toInt() else 0xFF9AA3AD.toInt()
        v.setInt(R.id.w_root, "setBackgroundResource", if (m.day) R.drawable.widget_bg_day else R.drawable.widget_bg_night)
        v.setOnClickPendingIntent(R.id.w_root, openApp(ctx))

        if (!m.running) {
            v.setViewVisibility(R.id.w_content, View.GONE)
            v.setViewVisibility(R.id.w_off, View.VISIBLE)
            v.setTextViewText(R.id.w_off, tr("ADAS off — tap to start", "ADAS mati — ketuk untuk mulai"))
            v.setTextColor(R.id.w_off, text)
            v.setInt(R.id.w_band, "setColorFilter", GREY)
            return v
        }
        v.setViewVisibility(R.id.w_content, View.VISIBLE)
        v.setViewVisibility(R.id.w_off, View.GONE)

        v.setTextViewText(R.id.w_speed, m.speedKmh.toString())
        v.setTextColor(R.id.w_speed, if (m.overspeed) RED else text)
        v.setViewVisibility(R.id.w_limit, if (m.limitKmh > 0) View.VISIBLE else View.GONE)
        v.setTextViewText(R.id.w_limit, m.limitKmh.toString())
        v.setTextColor(R.id.w_unit, dim)
        v.setTextViewText(R.id.w_lead, m.leadText)
        v.setTextColor(R.id.w_lead, if (m.alert == 1 || m.alert == 3) alertColor(m.alert) else text)
        v.setViewVisibility(R.id.w_lead, if (m.leadText.isEmpty()) View.GONE else View.VISIBLE)

        v.setViewVisibility(R.id.w_nav, if (m.navActive) View.VISIBLE else View.GONE)
        v.setViewVisibility(R.id.w_title, if (m.navActive) View.GONE else View.VISIBLE)
        v.setTextColor(R.id.w_title, dim)
        if (m.navActive) {
            val icon = m.icon
            if (icon != null) {
                v.setImageViewBitmap(R.id.w_arrow, icon)
                v.setInt(R.id.w_arrow, "setColorFilter", text)
            } else {
                v.setImageViewBitmap(R.id.w_arrow, ManeuverBitmap.get(m.maneuver, text))
                v.setInt(R.id.w_arrow, "setColorFilter", 0)
            }
            v.setTextViewText(R.id.w_dist, m.distText)
            v.setTextColor(R.id.w_dist, text)
            v.setTextViewText(R.id.w_instr, m.instruction)
            v.setTextColor(R.id.w_instr, text)
        }
        v.setInt(R.id.w_band, "setColorFilter", alertColor(m.alert))
        return v
    }

    private fun alertColor(a: Int): Int = when (a) { 3, 2 -> RED; 1 -> AMBER; else -> GREEN }

    private fun openApp(ctx: Context): PendingIntent = PendingIntent.getActivity(
        ctx, 10,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )
}
