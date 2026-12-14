package com.customadas.util

import com.customadas.fusion.WorldState
import java.io.File
import java.util.Locale

/**
 * Format log sesi berkendara (Fase 5) — murni, diuji di JVM.
 *
 * Satu baris JSON per frame di `results.jsonl` (JSON Lines, mudah dibaca Python):
 * ```
 * {"f":"000012.jpg","t":1765000000000,"v":61.0,"ldw":0,"fcw":1,
 *  "obj":[{"id":3,"c":1,"n":"car","p":0.82,"b":[0.41,0.48,0.56,0.62],"d":23.4,"rv":-5.1,"x":0.30,"y":23.4,"s":2}],
 *  "ll":[x,y,...],"rl":[x,y,...]}
 * ```
 * f=nama file JPEG, t=epoch ms, v=kecepatan ego km/h, b=bbox ternormalisasi (l,t,r,b),
 * d=jarak m, rv=kecepatan relatif km/h, x/y=posisi bird's-eye m, s=sumber (0 YOLO,1 FCW,2 fusi),
 * ll/rl=titik lajur kiri/kanan bird's-eye (m).
 * v1.21 (di akhir baris): fv=FCW vendor 0..2, fr=alasan FCW ("", "dist", "ttc", "vendor"), fo=id objek penyebab (−1).
 */
object SessionLog {

    const val RESULTS_FILE = "results.jsonl"

    data class Entry(val file: String, val epochMs: Long, val speedKmh: Float)

    fun appendResult(
        sb: StringBuilder, file: String, epochMs: Long, speedKmh: Float, w: WorldState,
        fcwReason: Int = 0, fcwObj: Int = -1
    ): StringBuilder {
        sb.append("{\"f\":\"").append(escape(file)).append("\",\"t\":").append(epochMs)
        sb.append(",\"v\":").append(fmt(speedKmh))
        sb.append(",\"ldw\":").append(w.ldwAlertState).append(",\"fcw\":").append(w.fcwAlertState)
        sb.append(",\"obj\":[")
        w.objects.forEachIndexed { i, o ->
            if (i > 0) sb.append(',')
            sb.append("{\"id\":").append(o.id)
                .append(",\"c\":").append(o.classId)
                .append(",\"n\":\"").append(escape(o.className)).append('"')
                .append(",\"p\":").append(fmt(o.confidence))
                .append(",\"b\":[").append(fmt(o.bbox.left)).append(',').append(fmt(o.bbox.top)).append(',')
                .append(fmt(o.bbox.right)).append(',').append(fmt(o.bbox.bottom)).append(']')
                .append(",\"d\":").append(fmt(o.distanceM))
                .append(",\"rv\":").append(fmt(o.relativeSpeedKmh))
                .append(",\"x\":").append(fmt(o.position.x))
                .append(",\"y\":").append(fmt(o.position.y))
                .append(",\"s\":").append(o.source)
                .append('}')
        }
        sb.append("],\"ll\":")
        appendArray(sb, w.leftLanePoints)
        sb.append(",\"rl\":")
        appendArray(sb, w.rightLanePoints)
        sb.append(",\"fv\":").append(w.fcwState)
        sb.append(",\"fr\":\"").append(com.customadas.fusion.FcwRule.reasonTag(fcwReason)).append('"')
        sb.append(",\"fo\":").append(fcwObj)
        return sb.append('}')
    }

    /** Ambil field f, t, v dari satu baris (parser minimal — cukup untuk format milik sendiri). */
    fun parseEntry(line: String): Entry? {
        val f = Regex("\"f\":\"([^\"]+)\"").find(line)?.groupValues?.get(1) ?: return null
        val t = Regex("\"t\":(-?\\d+)").find(line)?.groupValues?.get(1)?.toLongOrNull() ?: return null
        val v = Regex("\"v\":(-?[0-9.]+|NaN)").find(line)?.groupValues?.get(1)?.toFloatOrNull() ?: 0f
        if (f.contains('/') || f.contains('\\') || f.contains("..")) return null   // hanya nama file di folder sesi
        return Entry(f, t, if (v.isNaN()) 0f else v)
    }

    fun readEntries(dir: File): List<Entry> {
        val f = File(dir, RESULTS_FILE)
        val fromLog = if (f.isFile) f.readLines().mapNotNull { parseEntry(it) } else emptyList()
        if (fromLog.isNotEmpty()) return fromLog
        // Tanpa log (mis. folder dataset): urutkan JPEG, jarak 100 ms
        return dir.listFiles { x -> x.isFile && x.name.endsWith(".jpg", true) }
            ?.sortedBy { it.name }
            ?.mapIndexed { i, x -> Entry(x.name, i * 100L, 0f) }
            ?: emptyList()
    }

    private fun appendArray(sb: StringBuilder, a: FloatArray) {
        sb.append('[')
        for (i in a.indices) {
            if (i > 0) sb.append(',')
            sb.append(fmt(a[i]))
        }
        sb.append(']')
    }

    private fun fmt(v: Float): String = if (v.isNaN() || v.isInfinite()) "0" else String.format(Locale.US, "%.3f", v).trimEnd('0').trimEnd('.')

    private fun escape(s: String): String = s.replace("\\", "\\\\").replace("\"", "\\\"")
}
