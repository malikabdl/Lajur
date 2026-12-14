package com.customadas.util

import java.util.Locale
import kotlin.math.abs

/**
 * v1.20.4: Pemeriksaan perangkat sekali ketuk (Pengaturan → Sistem). Bagian MURNI (diuji JVM): menilai angka yang
 * dikumpulkan [DeviceCheckRunner] menjadi daftar butir OK / PERLU DICEK / GAGAL / INFO dan teks laporan.
 *
 * Tujuan: satu kali duduk di mobil (parkir) menjawab daftar "belum diuji di perangkat" — encoder H.264 hardware,
 * Camera2, PID OBD, fps kamera/ADAS/YOLO/render, suhu, GPS, ruang simpan, lisensi.
 * Privasi: laporan TIDAK memuat serial, MAC Bluetooth, nilai lisensi, maupun koordinat.
 */
object DeviceCheck {
    enum class Level { OK, WARN, FAIL, INFO }

    data class Item(val title: String, val level: Level, val detail: String)

    data class Report(val createdMs: Long, val items: List<Item>, val extra: List<String>, val path: String?) {
        val worst: Level get() = when {
            items.any { it.level == Level.FAIL } -> Level.FAIL
            items.any { it.level == Level.WARN } -> Level.WARN
            else -> Level.OK
        }
    }

    // ---- batas (dari uji TS10s §10.2/§10.10/§10.16 dan anggaran 15 fps) ----
    const val ENC_OK_MS = 40f          // ms/frame encode; anggaran 15 fps = 66 ms, sisakan ruang untuk CPU lain
    const val ENC_MAX_MS = 66f
    const val TEMP_WARN_C = 55f
    const val TEMP_FAIL_C = 65f
    const val MIN_FREE_GB = 2.0

    /** Rata-rata nilai yang terbaca (NaN dibuang); NaN bila kosong. */
    fun mean(values: FloatArray, n: Int): Float {
        var s = 0f; var k = 0
        for (i in 0 until n.coerceAtMost(values.size)) { val v = values[i]; if (!v.isNaN()) { s += v; k++ } }
        return if (k == 0) Float.NaN else s / k
    }

    fun encoder(
        choice: Mp4ClipEncoder.EncoderChoice?,
        bench: Mp4ClipEncoder.BenchResult?,
        dashcamRecording: Boolean
    ): Item {
        val title = tr("H.264 encoder (dashcam)", "Encoder H.264 (dashcam)")
        if (choice == null) return Item(title, Level.FAIL, tr("No H.264 encoder found — MP4 recording cannot work.",
            "Tidak ada encoder H.264 — rekaman MP4 tidak bisa jalan."))
        val kind = if (choice.hardware) tr("hardware", "hardware") else tr("software", "software")
        val base = "${choice.name} · ${choice.formatLabel} · $kind"
        if (bench == null || !bench.ok) {
            return if (dashcamRecording && choice.hardware)
                Item(title, Level.OK, base + tr(" · in use by the dashcam recorder", " · sedang dipakai perekam dashcam"))
            else Item(title, if (choice.hardware) Level.WARN else Level.FAIL,
                base + tr(" · test encode failed", " · uji encode gagal") + (bench?.error?.let { if (it.isEmpty()) "" else " ($it)" } ?: ""))
        }
        val ms = bench.msPerFrame
        val msText = fmt(tr(" · %.0f ms/frame", " · %.0f ms/frame"), ms)
        return when {
            !choice.hardware -> Item(title, Level.WARN, base + msText +
                tr(" — software only: heavy on the CPU, the head unit may heat up.", " — hanya software: berat di CPU, head unit bisa panas."))
            ms > ENC_MAX_MS -> Item(title, Level.FAIL, base + msText + tr(" — too slow for 15 fps.", " — terlalu lambat untuk 15 fps."))
            ms > ENC_OK_MS -> Item(title, Level.WARN, base + msText + tr(" — close to the 15 fps limit.", " — mendekati batas 15 fps."))
            else -> Item(title, Level.OK, base + msText)
        }
    }

    /** fps rata-rata satu tahap pipeline. [off] = tahap sengaja mati (mis. YOLO dimatikan) → INFO. */
    fun fps(title: String, value: Float, okMin: Float, warnMin: Float, demo: Boolean, off: Boolean = false): Item = when {
        demo -> Item(title, Level.INFO, tr("DEMO is on — turn it off to measure the real camera.", "DEMO aktif — matikan untuk mengukur kamera asli."))
        off -> Item(title, Level.INFO, tr("Turned off", "Dimatikan"))
        value.isNaN() || value <= 0.05f -> Item(title, Level.FAIL, tr("0 fps — not running", "0 fps — tidak berjalan"))
        value >= okMin -> Item(title, Level.OK, fmt("%.1f fps", value))
        value >= warnMin -> Item(title, Level.WARN, fmt(tr("%.1f fps — below the usual %.0f fps", "%.1f fps — di bawah biasanya %.0f fps"), value, okMin))
        else -> Item(title, Level.FAIL, fmt(tr("%.1f fps — too low", "%.1f fps — terlalu rendah"), value))
    }

    fun thermal(tempC: Float, levelName: String): Item {
        val title = tr("Temperature", "Suhu")
        if (tempC.isNaN()) return Item(title, Level.INFO, tr("No temperature sensor readable", "Sensor suhu tidak terbaca"))
        val d = fmt("%.0f °C · %s", tempC, levelName)
        return when {
            tempC >= TEMP_FAIL_C -> Item(title, Level.FAIL, d + tr(" — hot: YOLO and 3D are throttled", " — panas: YOLO & 3D diperlambat"))
            tempC >= TEMP_WARN_C -> Item(title, Level.WARN, d)
            else -> Item(title, Level.OK, d)
        }
    }

    /** OBD: hanya status & PID yang didukung (bukan nama/MAC adaptor). */
    fun obd(enabled: Boolean, statusName: String, pids: IntArray?): Item {
        val title = tr("OBD-II (ELM327)", "OBD-II (ELM327)")
        if (!enabled) return Item(title, Level.INFO, tr("Off in Settings → Speed (OBD)", "Mati di Pengaturan → Kecepatan (OBD)"))
        if (statusName != "CONNECTED") return Item(title, Level.WARN, tr("Status: ", "Status: ") + statusName)
        if (pids == null) return Item(title, Level.WARN, tr("Connected, but the ECU did not list its PIDs (0100).",
            "Tersambung, tetapi ECU tidak menyebut PID-nya (0100)."))
        fun has(p: Int) = if (p in pids) tr("yes", "ya") else tr("no", "tidak")
        val d = fmt(tr("%d PIDs · speed %s · rpm %s · coolant %s", "%d PID · kecepatan %s · rpm %s · suhu mesin %s"),
            pids.size, has(0x0D), has(0x0C), has(0x05))
        return Item(title, if (0x0D in pids) Level.OK else Level.WARN, d)
    }

    fun pidList(pids: IntArray?): String =
        pids?.joinToString(" ") { String.format(Locale.US, "%02X", it) } ?: "-"

    fun camera(vendorLib: Boolean, sourceName: String, camera2Total: Int, camera2External: Int, streaming: Boolean): Item {
        val title = tr("Camera", "Kamera")
        val c2 = fmt(tr("Android cameras: %d (USB/external %d)", "Kamera Android: %d (USB/eksternal %d)"), camera2Total, camera2External)
        val src = tr("source ", "sumber ") + sourceName
        val lib = if (vendorLib) "F-Vision" else tr("no F-Vision libraries", "tanpa pustaka F-Vision")
        val d = "$src · $lib · $c2"
        return when {
            streaming -> Item(title, Level.OK, d)
            !vendorLib && camera2Total == 0 -> Item(title, Level.FAIL, d + tr(" — no usable camera", " — tidak ada kamera yang bisa dipakai"))
            else -> Item(title, Level.WARN, d + tr(" — not streaming", " — belum mengalir"))
        }
    }

    /**
     * v1.21: nilai kalibrasi kamera di laporan (bukan data pribadi) — analisis uji jalan butuh horizon/HFOV/tinggi.
     * Belum dikalibrasi = CEK: horizon juga dikirim ke ADAS vendor sebagai titik hilang (deteksi lajur ikut buruk).
     */
    fun calibration(isCalibrated: Boolean, horizonY: Float, hfovDeg: Float, heightM: Float, k1: Float, autoV: Float, autoN: Int): Item {
        val title = tr("Camera calibration", "Kalibrasi kamera")
        var d = fmt(tr("horizon %.3f · HFOV %.0f° · height %.2f m · k1 %.2f", "horizon %.3f · HFOV %.0f° · tinggi %.2f m · k1 %.2f"), horizonY, hfovDeg, heightM, k1)
        if (!autoV.isNaN()) d += fmt(tr(" · auto horizon %.3f (%d samples)", " · horizon otomatis %.3f (%d sampel)"), autoV, autoN)
        return when {
            !isCalibrated -> Item(title, Level.WARN, d + tr(" — not calibrated (Settings → Camera calibration)", " — belum dikalibrasi (Pengaturan → Kalibrasi kamera)"))
            !autoV.isNaN() && abs(autoV - horizonY) > 0.03f -> Item(title, Level.WARN, d + tr(" — horizon differs from the lane estimate", " — horizon berbeda dari estimasi lajur"))
            else -> Item(title, Level.OK, d)
        }
    }

    fun storage(freeBytes: Long): Item {
        val title = tr("Storage", "Ruang simpan")
        if (freeBytes < 0L || freeBytes == Long.MAX_VALUE) return Item(title, Level.INFO, tr("Unknown", "Tidak diketahui"))
        val gb = freeBytes / (1024.0 * 1024.0 * 1024.0)
        val d = fmt(tr("%.1f GB free", "%.1f GB kosong"), gb)
        return when {
            freeBytes < 500L * 1024 * 1024 -> Item(title, Level.FAIL, d + tr(" — recording stops below 500 MB", " — rekaman berhenti di bawah 500 MB"))
            gb < MIN_FREE_GB -> Item(title, Level.WARN, d)
            else -> Item(title, Level.OK, d)
        }
    }

    /** Lisensi ADAS: hanya valid/tidak — nilai kredensial tidak pernah dibaca di sini. */
    fun license(adasLib: Boolean, verifyResult: Int): Item {
        val title = tr("ADAS license", "Lisensi ADAS")
        return when {
            !adasLib -> Item(title, Level.INFO, tr("Vendor ADAS libraries not installed", "Pustaka ADAS vendor tidak terpasang"))
            verifyResult == 1 -> Item(title, Level.OK, tr("Valid", "Valid"))
            else -> Item(title, Level.FAIL, tr("Not valid — lane and collision warnings are off", "Tidak valid — peringatan lajur & tabrakan mati"))
        }
    }

    fun gps(hasFix: Boolean, fixAgeS: Float): Item {
        val title = "GPS"
        return when {
            !hasFix -> Item(title, Level.WARN, tr("No fix yet (indoors / parking garage?)", "Belum dapat posisi (di dalam ruangan / parkiran?)"))
            fixAgeS > 5f -> Item(title, Level.WARN, fmt(tr("Last fix %.0f s ago", "Posisi terakhir %.0f s lalu"), fixAgeS))
            else -> Item(title, Level.OK, tr("Fix OK", "Posisi OK"))
        }
    }

    fun levelLabel(l: Level): String = when (l) {
        Level.OK -> "OK"
        Level.WARN -> tr("CHECK", "CEK")
        Level.FAIL -> tr("FAIL", "GAGAL")
        Level.INFO -> "INFO"
    }

    /** Teks laporan untuk file `.txt` (dibagikan pengguna ke developer bila perlu). */
    fun toText(r: Report, version: String, timeText: String): String {
        val sb = StringBuilder(1024)
        sb.append("Lajur ").append(version).append(" — ").append(tr("device check", "pemeriksaan perangkat"))
            .append(" — ").append(timeText).append('\n')
        for (it in r.items) sb.append('[').append(levelLabel(it.level)).append("] ").append(it.title).append(": ").append(it.detail).append('\n')
        if (r.extra.isNotEmpty()) {
            sb.append('\n')
            for (e in r.extra) sb.append(e).append('\n')
        }
        return sb.toString()
    }
}
