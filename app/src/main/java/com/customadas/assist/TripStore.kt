package com.customadas.assist

import android.util.Log
import java.io.File

/** Riwayat perjalanan `filesDir/trips.jsonl` (v1.2): satu baris JSON per perjalanan, maks [MAX] terakhir. */
class TripStore(private val file: File) {

    @Synchronized
    fun add(t: Trip) {
        try {
            file.parentFile?.mkdirs()
            file.appendText(t.toJson() + "\n")
            val lines = file.readLines().filter { it.isNotBlank() }
            if (lines.size > MAX + 20) file.writeText(lines.takeLast(MAX).joinToString("\n", postfix = "\n"))
        } catch (e: Exception) { Log.w(TAG, "simpan perjalanan gagal: $e") }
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
