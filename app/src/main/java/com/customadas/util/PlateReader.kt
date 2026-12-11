package com.customadas.util

import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.util.Log
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.resume

/**
 * v1.20.1: Pembaca plat nomor Indonesia 100% offline (Google ML Kit bundled + [PlateParser]).
 * Dipanggil on-demand di Galeri Video MP4 (0 % beban saat berkendara, tidak memanaskan TS10s).
 */
object PlateReader {
    private const val TAG = "PlateReader"

    data class ScanResult(
        val plates: List<String>,
        val error: String = ""
    )

    private val recognizer by lazy {
        TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    }

    /**
     * Ekstrak frame MP4 tepat pada [posMs] dan baca plat nomor Indonesia di area jalan depan.
     * Memindai crop tengah-bawah (area kendaraan depan, lebih tajam) + fallback frame penuh.
     */
    suspend fun scanMp4Frame(mp4: File, posMs: Int): ScanResult = withContext(Dispatchers.IO) {
        if (!mp4.isFile) return@withContext ScanResult(emptyList(), tr("File not found", "File tidak ditemukan"))
        val mmr = MediaMetadataRetriever()
        val frame: Bitmap? = try {
            mmr.setDataSource(mp4.path)
            val us = posMs.coerceAtLeast(0).toLong() * 1000L
            mmr.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST)
                ?: mmr.getFrameAtTime(us, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        } catch (e: Exception) {
            Log.w(TAG, "ekstrak frame gagal: $e")
            null
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
        if (frame == null) return@withContext ScanResult(emptyList(), tr("Cannot read video frame", "Gagal membaca frame video"))

        try {
            // 1. Crop area jalan/kendaraan depan (tengah 75% lebar × bawah 65% tinggi) → lebih tajam untuk plat 3–10 m
            val w = frame.width
            val h = frame.height
            val cx = (w * 0.125f).toInt().coerceAtLeast(0)
            val cy = (h * 0.30f).toInt().coerceAtLeast(0)
            val cw = (w * 0.75f).toInt().coerceAtMost(w - cx)
            val ch = (h * 0.65f).toInt().coerceAtMost(h - cy)
            val lines = ArrayList<String>()

            if (cw > 64 && ch > 64) {
                val crop = Bitmap.createBitmap(frame, cx, cy, cw, ch)
                try {
                    lines.addAll(recognizeLines(crop))
                } finally {
                    if (crop !== frame) crop.recycle()
                }
            }
            var plates = PlateParser.extractPlates(lines)

            // 2. Fallback frame penuh jika belum ketemu (mis. mobil di lajur pinggir)
            if (plates.isEmpty()) {
                val fullLines = recognizeLines(frame)
                plates = PlateParser.extractPlates(fullLines)
            }
            ScanResult(plates)
        } catch (e: Exception) {
            Log.w(TAG, "OCR gagal: $e")
            ScanResult(emptyList(), e.message ?: "OCR error")
        } finally {
            frame.recycle()
        }
    }

    private suspend fun recognizeLines(bmp: Bitmap): List<String> = suspendCancellableCoroutine { cont ->
        val img = InputImage.fromBitmap(bmp, 0)
        recognizer.process(img)
            .addOnSuccessListener { visionText ->
                val out = ArrayList<String>()
                for (block in visionText.textBlocks) {
                    for (line in block.lines) {
                        val t = line.text.trim()
                        if (t.isNotEmpty()) out.add(t)
                    }
                }
                if (cont.isActive) cont.resume(out)
            }
            .addOnFailureListener { e ->
                Log.w(TAG, "ML Kit error: $e")
                if (cont.isActive) cont.resume(emptyList())
            }
    }
}
