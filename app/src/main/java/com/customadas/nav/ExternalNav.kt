package com.customadas.nav

import android.graphics.Bitmap
import java.util.Locale
import java.util.concurrent.atomic.AtomicReference

/** Petunjuk navigasi dari notifikasi Google Maps / Waze (v1.0). Hanya di memori; tidak disimpan/dikirim. */
data class ExternalNav(
    val source: NavSource,
    val distanceM: Float,
    val instruction: String,
    val roadName: String,
    val maneuver: Maneuver,
    val etaText: String,
    val icon: Bitmap?,
    /** SystemClock.elapsedRealtime() saat diterima. */
    val receivedMs: Long,
    val key: String
)

/** Titik temu listener → NavigationManager (listener hidup di proses yang sama). */
object ExternalNavHub {
    val latest = AtomicReference<ExternalNav?>(null)
    @Volatile var listenerConnected = false
}

/** Parser teks notifikasi navigasi (murni, diuji unit). Tahan beda bahasa (Indonesia/Inggris) & urutan field. */
object NavNotificationParser {

    const val PKG_GMAPS = "com.google.android.apps.maps"
    const val PKG_WAZE = "com.waze"

    fun sourceOf(pkg: String): NavSource? = when (pkg) {
        PKG_GMAPS -> NavSource.GMAPS
        PKG_WAZE -> NavSource.WAZE
        else -> null
    }

    private val DIST = Regex("""(\d+(?:[.,]\d+)?)\s*(km|m)(?![\p{L}])""", RegexOption.IGNORE_CASE)
    private val ROAD_KEYS = listOf(" ke arah ", " menuju ", " ke ", " onto ", " towards ", " toward ", " on ")

    class Parsed(val distanceM: Float, val instruction: String, val roadName: String, val maneuver: Maneuver, val etaText: String)

    /** null bila tidak ada jarak maupun instruksi yang bisa dipakai. */
    fun parse(title: CharSequence?, text: CharSequence?, subText: CharSequence?, bigText: CharSequence?): Parsed? {
        val t = title?.toString()?.trim().orEmpty()
        val x = text?.toString()?.trim().orEmpty()
        val b = bigText?.toString()?.trim().orEmpty()
        var dist = Float.NaN
        for (f in listOf(t, x)) {
            val m = DIST.find(f) ?: continue
            dist = distance(m.groupValues[1], m.groupValues[2]); break
        }
        // instruksi: field (tanpa angka jarak) yang berisi kata belokan; bila tidak ada, yang hurufnya terbanyak
        val cands = listOf(t, x, b).map { clean(it) }.filter { it.isNotEmpty() }
        val instr = (cands.firstOrNull { maneuverOf(it) != Maneuver.UNKNOWN }
            ?: cands.maxByOrNull { s -> s.count { it.isLetter() } }).orEmpty()
            .replaceFirstChar { it.titlecase(Locale.ROOT) }
        if (dist.isNaN() && instr.isEmpty()) return null
        val road = roadOf(instr).ifEmpty { cands.firstNotNullOfOrNull { c -> roadOf(c).takeIf { it.isNotEmpty() } }.orEmpty() }
        return Parsed(dist, instr, road, maneuverOf(instr), subText?.toString()?.trim().orEmpty())
    }

    fun distance(num: String, unit: String): Float {
        val v = num.replace(',', '.').toFloatOrNull() ?: return Float.NaN
        return if (unit.lowercase(Locale.ROOT) == "km") v * 1000f else v
    }

    /** Buang angka jarak + pemisah/awalan ("dalam", "in", "·", "-"). */
    fun clean(s: String): String {
        var r = DIST.replace(s, " ")
        r = r.replace(Regex("""^\s*(dalam|in)\b""", RegexOption.IGNORE_CASE), " ")
        r = r.replace(Regex("""\s*[·•\-–—|]\s*"""), " ").replace(Regex("""\s+"""), " ").trim()
        return if (r.count { it.isLetter() } < 2) "" else r
    }

    fun roadOf(instr: String): String {
        val low = instr.lowercase(Locale.ROOT)
        for (k in ROAD_KEYS) {
            val i = low.indexOf(k)
            if (i >= 0) return instr.substring(i + k.length).trim()
        }
        val l = low.trimStart()
        return if (l.startsWith("jl") || l.startsWith("jalan") || l.startsWith("tol ") || l.startsWith("gg")) instr.trim() else ""
    }

    fun maneuverOf(instr: String): Maneuver {
        val s = " " + instr.lowercase(Locale.ROOT) + " "
        fun has(vararg k: String) = k.any { s.contains(it) }
        val right = has("kanan", "right"); val left = has("kiri", "left")
        return when {
            has("putar balik", "u-turn", "uturn", "make a u") -> Maneuver.UTURN
            has("bundaran", "roundabout", "rotary") -> Maneuver.ROUNDABOUT
            has("tiba", "arrive", "destination", "tujuan anda", "your destination") -> Maneuver.ARRIVE
            has("tetap di", "keep ", "lajur", "jalur") && right -> Maneuver.KEEP_RIGHT
            has("tetap di", "keep ", "lajur", "jalur") && left -> Maneuver.KEEP_LEFT
            has("tajam", "sharp") && right -> Maneuver.SHARP_RIGHT
            has("tajam", "sharp") && left -> Maneuver.SHARP_LEFT
            has("agak", "sedikit", "serong", "slight") && right -> Maneuver.SLIGHT_RIGHT
            has("agak", "sedikit", "serong", "slight") && left -> Maneuver.SLIGHT_LEFT
            right -> Maneuver.RIGHT
            left -> Maneuver.LEFT
            has("lurus", "straight", "continue", "lanjut", "ikuti") -> Maneuver.STRAIGHT
            has("bergabung", "merge") -> Maneuver.MERGE
            else -> Maneuver.UNKNOWN
        }
    }
}
