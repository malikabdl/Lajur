package com.customadas.assist

import android.util.Log
import java.io.File

/**
 * Riwayat perjalanan `filesDir/trips.jsonl` (v1.2): satu baris JSON per perjalanan, maks [MAX] terakhir.
 * v1.21: salinan ke [mirror] (`/sdcard/CustomAdas/trips.jsonl`) supaya bisa ditarik lewat adb (ROM memblokir run-as).
 * Isi tanpa koordinat (waktu, jarak, hitungan peringatan).
 */
class TripStore(private val file: File, private val mirror: File? = null) {

    @Synchronized
    fun add(t: Trip) {
        try {
            file.parentFile?.mkdirs()
            file.appendText(t.toJson() + "\n")
            val lines = file.readLines().filter { it.isNotBlank() }
            if (lines.size > MAX + 20) file.writeText(lines.takeLast(MAX).joinToString("\n", postfix = "\n"))
        } catch (e: Exception) { Log.w(TAG, "simpan perjalanan gagal: $e") }
        val m = mirror ?: return
        try {
            m.parentFile?.mkdirs()
            val tmp = File(m.parentFile, m.name + ".tmp")
            file.copyTo(tmp, overwrite = true)
            if (!tmp.renameTo(m)) { m.delete(); tmp.renameTo(m) }
        } catch (e: Exception) { Log.w(TAG, "salin perjalanan ke sdcard gagal: $e") }
    }

    /** Terbaru dulu. */
    @Synchronized
    fun list(): List<Trip> = try {
        if (!file.exists()) emptyList() else file.readLines().mapNotNull { Trip.fromJson(it) }.asReversed()
    } catch (e: Exception) { emptyList() }

    companion object {
        private const val TAG = "TripStore"
        const val MAX = 200
    }
}
