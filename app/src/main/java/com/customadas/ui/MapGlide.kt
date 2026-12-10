package com.customadas.ui

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * v1.11: gerak panel peta yang mulus. Posisi GPS datang ±1 Hz (panel menerima pose 10 Hz yang dibulatkan) → dulu
 * peta melompat tiap fix. Kini posisi & arah diinterpolasi selama [durMs] (arah lewat sudut terpendek), zoom
 * mendekati target dengan laju tetap. Murni (tanpa Android), diuji JVM; dipanggil MapPanel di main thread.
 */
class MapGlide(private val durMs: Long = 900L) {
    var lat = Double.NaN; private set
    var lon = Double.NaN; private set
    var bearing = 0f; private set
    var zoom = Double.NaN; private set

    private var fLat = 0.0; private var fLon = 0.0; private var fBrg = 0f
    private var tLat = Double.NaN; private var tLon = Double.NaN; private var tBrg = 0f
    private var tZoom = Double.NaN
    private var t0 = 0L

    fun setTarget(lat: Double, lon: Double, bearingDeg: Float, nowMs: Long) {
        if (lat.isNaN() || lon.isNaN()) return
        if (this.lat.isNaN() || distanceM(this.lat, this.lon, lat, lon) > SNAP_M) {
            this.lat = lat; this.lon = lon; bearing = norm(bearingDeg)
            fLat = lat; fLon = lon; fBrg = bearing; tLat = lat; tLon = lon; tBrg = bearing; t0 = nowMs - durMs
            return
        }
        if (lat == tLat && lon == tLon && norm(bearingDeg) == tBrg) return
        interpolate(nowMs)
        fLat = this.lat; fLon = this.lon; fBrg = bearing
        tLat = lat; tLon = lon; tBrg = norm(bearingDeg); t0 = nowMs
    }

    fun setZoom(z: Double) {
        tZoom = z
        if (zoom.isNaN()) zoom = z
    }

    /** Maju ke [nowMs]; true = masih bergerak (posisi, arah, atau zoom belum sampai). */
    fun step(nowMs: Long, dtMs: Long): Boolean {
        val k = interpolate(nowMs)
        if (!tZoom.isNaN() && zoom != tZoom) {
            val maxStep = ZOOM_RATE * dtMs.coerceIn(0L, 200L) / 1000.0
            val d = tZoom - zoom
            zoom = if (abs(d) <= maxStep) tZoom else zoom + maxStep * if (d > 0) 1 else -1
        }
        return k < 1f || (!tZoom.isNaN() && zoom != tZoom)
    }

    private fun interpolate(nowMs: Long): Float {
        if (tLat.isNaN()) return 1f
        val k = ((nowMs - t0).toFloat() / durMs).coerceIn(0f, 1f)
        lat = fLat + (tLat - fLat) * k
        lon = fLon + (tLon - fLon) * k
        bearing = norm(fBrg + angleDelta(fBrg, tBrg) * k)
        return k
    }

    companion object {
        /** Lompatan lebih jauh (GPS baru dapat fix, replay) langsung dipindah tanpa animasi. */
        const val SNAP_M = 300.0
        /** Tingkat zoom per detik. */
        const val ZOOM_RATE = 1.5
        /** Mobil di 67 % dari atas panel → pusat peta 17 % tinggi panel di depan mobil. */
        const val LOOK_AHEAD_FRAC = 0.17

        /** Selisih sudut terpendek a → b, −180..180. */
        fun angleDelta(a: Float, b: Float): Float = ((b - a) % 360f + 540f) % 360f - 180f

        fun norm(a: Float): Float = ((a % 360f) + 360f) % 360f

        /** Meter per piksel layar (tile 256 diskalakan kepadatan layar, `isTilesScaledToDpi`). */
        fun metersPerPx(lat: Double, zoom: Double, density: Float): Double =
            156543.03392 * cos(lat * PI / 180.0) / 2.0.pow(zoom) / density

        fun lookAheadMeters(panelHeightPx: Int, lat: Double, zoom: Double, density: Float): Double =
            if (panelHeightPx <= 0 || zoom.isNaN()) 0.0
            else panelHeightPx * LOOK_AHEAD_FRAC * metersPerPx(lat, zoom, density)

        /** Titik [meters] di depan (lat, lon) searah [bearingDeg] → out[0]=lat, out[1]=lon. */
        fun ahead(lat: Double, lon: Double, bearingDeg: Float, meters: Double, out: DoubleArray) {
            val b = bearingDeg * PI / 180.0
            out[0] = lat + meters * cos(b) / 111_320.0
            out[1] = lon + meters * sin(b) / (111_320.0 * cos(lat * PI / 180.0))
        }

        fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
            val dy = (lat2 - lat1) * 111_320.0
            val dx = (lon2 - lon1) * 111_320.0 * cos(lat1 * PI / 180.0)
            return sqrt(dx * dx + dy * dy)
        }
    }
}
