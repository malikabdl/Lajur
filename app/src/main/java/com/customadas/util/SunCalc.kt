package com.customadas.util

import java.util.Calendar
import java.util.TimeZone
import kotlin.math.PI
import kotlin.math.acos
import kotlin.math.asin
import kotlin.math.cos
import kotlin.math.round
import kotlin.math.sin

/**
 * Matahari terbit/terbenam (persamaan matahari terbit, akurasi ~1–2 menit di lintang tropis) — v0.9 tema otomatis.
 * Fungsi murni: tanpa Android, tanpa alokasi berarti; dipanggil ~tiap 2 s dari main thread.
 */
object SunCalc {

    private const val J2000 = 2451545.0
    private const val UNIX_EPOCH_JD = 2440587.5
    private const val DAY_MS = 86_400_000.0
    private const val RAD = PI / 180.0

    /** [rise, set] dalam epoch ms untuk hari matahari lokal terdekat dengan [nowMs]; null = kutub (siang/malam abadi). */
    fun riseSet(nowMs: Long, latDeg: Double, lonDeg: Double): Pair<Long, Long>? {
        val jd = nowMs / DAY_MS + UNIX_EPOCH_JD
        val n = round(jd - J2000 - 0.0008 + lonDeg / 360.0)
        val jStar = n - lonDeg / 360.0
        val m = ((357.5291 + 0.98560028 * jStar) % 360.0 + 360.0) % 360.0
        val mr = m * RAD
        val c = 1.9148 * sin(mr) + 0.02 * sin(2 * mr) + 0.0003 * sin(3 * mr)
        val lambda = ((m + c + 180.0 + 102.9372) % 360.0) * RAD
        val jTransit = J2000 + jStar + 0.0053 * sin(mr) - 0.0069 * sin(2 * lambda)
        val decl = asin(sin(lambda) * sin(23.4397 * RAD))
        val phi = latDeg * RAD
        val cosW = (sin(-0.833 * RAD) - sin(phi) * sin(decl)) / (cos(phi) * cos(decl))
        if (cosW < -1.0 || cosW > 1.0) return null
        val w = acos(cosW) / (2 * PI)       // fraksi hari
        return toMs(jTransit - w) to toMs(jTransit + w)
    }

    private fun toMs(jd: Double): Long = ((jd - UNIX_EPOCH_JD) * DAY_MS).toLong()

    /**
     * true = siang. Dengan GPS: antara terbit dan terbenam. Tanpa GPS: jam lokal 06:00–18:00.
     * Kutub: siang bila deklinasi searah lintang (tidak relevan untuk Indonesia; fallback jam).
     */
    fun isDay(nowMs: Long, latDeg: Double, lonDeg: Double, tz: TimeZone = TimeZone.getDefault()): Boolean {
        if (!latDeg.isNaN() && !lonDeg.isNaN()) {
            val rs = riseSet(nowMs, latDeg, lonDeg)
            if (rs != null) return nowMs >= rs.first && nowMs < rs.second
        }
        val cal = Calendar.getInstance(tz).apply { timeInMillis = nowMs }
        val h = cal.get(Calendar.HOUR_OF_DAY)
        return h in 6 until 18
    }
}
