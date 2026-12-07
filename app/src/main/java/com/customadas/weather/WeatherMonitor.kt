package com.customadas.weather

import android.util.Log
import com.customadas.nav.RouteClient
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicReference

/**
 * v1.7: unduh cuaca Open-Meteo (gratis, tanpa kunci) di thread latar. Dipanggil berkala (~2 s) dari main thread;
 * hanya mengunduh menurut [WeatherSchedule]. **Privasi**: hanya koordinat dibulatkan 0,1° (±11 km) + User-Agent
 * generik yang terkirim; dimatikan lewat Pengaturan → Cuaca internet.
 */
class WeatherMonitor {
    val latest = AtomicReference<WeatherNow?>(null)
    @Volatile var lastError = ""
        private set

    private val exec = Executors.newSingleThreadExecutor { r -> Thread(r, "Weather").apply { isDaemon = true; priority = Thread.MIN_PRIORITY } }
    @Volatile private var busy = false
    private var lastTryMs = 0L
    private var lastOk = true
    private var lastCellLat = Double.NaN
    private var lastCellLon = Double.NaN

    fun update(lat: Double, lon: Double, hasLocation: Boolean, enabled: Boolean, nowMs: Long = System.currentTimeMillis()) {
        if (!enabled) { latest.set(null); return }
        if (!hasLocation || busy) return
        val cl = Weather.roundCoord(lat); val co = Weather.roundCoord(lon)
        val changed = cl != lastCellLat || co != lastCellLon
        if (!WeatherSchedule.due(nowMs, lastTryMs, lastOk, changed)) return
        lastTryMs = nowMs; lastCellLat = cl; lastCellLon = co
        busy = true
        val url = Weather.url(lat, lon)
        exec.execute {
            try {
                val r = RouteClient.httpGetDetailed(url)
                val w = r.body?.let { Weather.parse(it, System.currentTimeMillis()) }
                lastOk = w != null
                if (w != null) { latest.set(w); lastError = "" } else lastError = r.error.ifEmpty { "format tak dikenal" }
                Log.i(TAG, if (w != null) "cuaca kode=${w.code} p=${w.precipitationMm}" else "cuaca gagal: $lastError")
            } catch (t: Throwable) {
                lastOk = false; lastError = t.javaClass.simpleName
            } finally { busy = false }
        }
    }

    companion object { private const val TAG = "Weather" }
}
