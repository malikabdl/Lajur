package com.customadas.widget

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.customadas.CustomAdasApplication
import com.customadas.ui.HudState
import com.customadas.util.AppPrefs
import com.customadas.util.SunCalc

/**
 * Pembaru widget (v1.1), dijalankan [com.customadas.service.AdasService] di main thread tiap 1 s.
 * Tidak menyentuh hot path; tanpa widget terpasang hanya satu panggilan `getAppWidgetIds`.
 * RemoteViews dibuat & dikirim hanya bila [WidgetModel] (nilai yang tampil) berubah.
 */
class WidgetUpdater(private val app: CustomAdasApplication) {

    private val handler = Handler(Looper.getMainLooper())
    private val component = ComponentName(app, AdasWidgetProvider::class.java)
    private var running = false

    private val tick = object : Runnable {
        override fun run() {
            if (!running) return
            try { update() } catch (e: Exception) { Log.w(TAG, "update widget gagal: $e") }
            handler.postDelayed(this, PERIOD_MS)
        }
    }

    fun start() {
        if (running) return
        running = true
        last = null
        handler.post(tick)
    }

    /** Hentikan dan tampilkan "ADAS mati". */
    fun stop() {
        running = false
        handler.removeCallbacks(tick)
        push(WidgetModel.OFF)
    }

    private fun update() {
        val prefs = app.settings.current
        val sp = app.speed
        val p = app.pipeline
        val world = p.latestWorld.get()
        val day = when (prefs.themeMode) {
            AppPrefs.THEME_DAY -> true
            AppPrefs.THEME_NIGHT -> false
            else -> SunCalc.isDay(System.currentTimeMillis(), sp.lat, sp.lon)
        }
        val (lead, _) = HudState.leadOf(world)
        val m = WidgetModel.of(
            day = day,
            speedKmh = if (p.demoMode) world.egoSpeedKmh else p.egoSpeedKmh,
            leadDistM = lead,
            fcwState = world.fcwAlertState,
            ldwState = world.ldwAlertState,
            nav = app.nav.state.get(),
            limitKmh = app.assist.state.get().limitKmh,
            overspeed = app.assist.state.get().overspeed
        )
        push(m)
    }

    private fun push(m: WidgetModel) {
        if (m == last) return
        val mgr = AppWidgetManager.getInstance(app)
        val ids = mgr.getAppWidgetIds(component)
        if (ids.isEmpty()) return
        mgr.updateAppWidget(ids, WidgetRenderer.build(app, m))
        last = m
    }

    companion object {
        private const val TAG = "WidgetUpdater"
        private const val PERIOD_MS = 1000L
        /** Model terakhir yang terkirim; null = kirim ulang pada tick berikutnya (widget baru dipasang). */
        @Volatile private var last: WidgetModel? = null
        fun invalidate() { last = null }
    }
}
