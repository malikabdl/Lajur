package com.customadas.util

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.os.Environment
import android.os.StatFs
import android.os.SystemClock
import android.util.Log
import com.customadas.BuildConfig
import com.customadas.CustomAdasApplication
import com.customadas.camera.FVisionCamera
import com.customadas.ui.HudState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * v1.20.4: menjalankan [DeviceCheck] di perangkat: sampel fps dari HUD 10 × 1 s, daftar encoder + uji encode 30 frame,
 * kamera Camera2, PID OBD, suhu, GPS, ruang simpan, lisensi (valid/tidak saja). Laporan ditulis ke
 * `/sdcard/CustomAdas/diagnostics/diag_<waktu>.txt` (10 terbaru disimpan). Dipanggil saat mobil berhenti.
 */
object DeviceCheckRunner {
    private const val TAG = "DeviceCheck"
    const val SAMPLE_S = 10
    private const val KEEP = 10

    @Suppress("DEPRECATION")
    fun defaultRoot(): File = File(Environment.getExternalStorageDirectory(), "CustomAdas/diagnostics")

    /** [hud] dibaca tiap detik (state HUD terbaru); [onProgress] menerima 0..100. */
    suspend fun run(ctx: Context, app: CustomAdasApplication, hud: () -> HudState, onProgress: (Int) -> Unit): DeviceCheck.Report {
        val cam = FloatArray(SAMPLE_S); val adas = FloatArray(SAMPLE_S)
        val yolo = FloatArray(SAMPLE_S); val render = FloatArray(SAMPLE_S)
        val temp = FloatArray(SAMPLE_S)
        var streamingSeen = false
        var demoSeen = false
        for (i in 0 until SAMPLE_S) {
            val h = hud()
            cam[i] = h.cameraFps; adas[i] = h.adasFps; yolo[i] = h.yoloFps; render[i] = h.renderFps; temp[i] = h.tempC
            if (h.cameraStatus == FVisionCamera.Status.STREAMING || h.cameraFps > 1f) streamingSeen = true
            if (h.demoMode) demoSeen = true
            onProgress(i * 80 / SAMPLE_S)
            delay(1000L)
        }
        val last = hud()
        val pipe = app.pipeline
        val prefs = app.settings.current

        return withContext(Dispatchers.IO) {
            val items = ArrayList<DeviceCheck.Item>()
            val extra = ArrayList<String>()

            // 1. encoder: daftar + uji encode (setelah sampel fps supaya tidak menurunkan angka fps)
            val encoders = try { Mp4ClipEncoder.listEncoders() } catch (e: Exception) { emptyList() }
            val choice = Mp4ClipEncoder.chooseEncoder(encoders)
            onProgress(85)
            val bench = try { Mp4ClipEncoder.benchmark(ctx.cacheDir) } catch (e: Exception) { null }
            items.add(DeviceCheck.encoder(choice, bench, app.dashcam.recording))
            extra.add(tr("H.264 encoders:", "Encoder H.264:"))
            for (e in encoders) extra.add("  " + e.name + (if (e.hardware) " [hw]" else " [sw]") + " " +
                e.colorFormats.joinToString(",") { "0x" + Integer.toHexString(it) })
            if (encoders.isEmpty()) extra.add("  -")

            // 2. kamera
            var c2Total = 0; var c2Ext = 0
            try {
                val mgr = ctx.getSystemService(Context.CAMERA_SERVICE) as CameraManager
                for (id in mgr.cameraIdList) {
                    c2Total++
                    if (mgr.getCameraCharacteristics(id).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_EXTERNAL) c2Ext++
                }
            } catch (e: Exception) { Log.w(TAG, "Camera2: $e") }
            val srcName = if (pipe.camera is FVisionCamera) "F-Vision" else tr("Android camera", "Kamera Android")
            items.add(DeviceCheck.camera(VendorLibs.cameraAvailable(ctx), srcName, c2Total, c2Ext, streamingSeen))

            // 3. fps tiap tahap (rata-rata 10 s)
            val demo = demoSeen || last.demoMode
            items.add(DeviceCheck.fps(tr("Camera fps", "fps kamera"), DeviceCheck.mean(cam, SAMPLE_S), 12f, 8f, demo))
            items.add(DeviceCheck.fps(tr("ADAS fps", "fps ADAS"), DeviceCheck.mean(adas, SAMPLE_S), 8f, 5f, demo,
                off = !pipe.adasEnabled || !VendorLibs.adasAvailable(ctx)))
            items.add(DeviceCheck.fps(tr("YOLO fps", "fps YOLO"), DeviceCheck.mean(yolo, SAMPLE_S), 4f, 2f, demo, off = !pipe.yoloEnabled))
            items.add(DeviceCheck.fps(tr("3D render fps", "fps render 3D"), DeviceCheck.mean(render, SAMPLE_S), 15f, 10f, false))
            extra.add(fmt("YOLO: %s · %.0f ms", last.yoloBackend, last.yoloMs))

            // 4. suhu, GPS, OBD, ruang, lisensi
            items.add(DeviceCheck.thermal(DeviceCheck.mean(temp, SAMPLE_S), last.thermalLevel.name))
            val s = app.speed
            val ageS = if (s.fixRealtimeNs == 0L) Float.POSITIVE_INFINITY
                else (SystemClock.elapsedRealtimeNanos() - s.fixRealtimeNs) / 1e9f
            items.add(DeviceCheck.gps(s.hasFix, ageS))
            val pids = s.obd.supportedPids
            items.add(DeviceCheck.obd(prefs.obdEnabled, s.obd.status.name, pids))
            if (prefs.obdEnabled) extra.add("OBD PID: " + DeviceCheck.pidList(pids))
            val root = defaultRoot()
            val free = try { root.parentFile?.mkdirs(); StatFs((root.parentFile ?: root).path).availableBytes } catch (_: Exception) { -1L }
            items.add(DeviceCheck.storage(free))
            items.add(DeviceCheck.license(VendorLibs.adasAvailable(ctx), last.verifyResult))
            val cal = app.calibration.current()
            val ah = app.pipeline.autoHorizon.estimate
            items.add(DeviceCheck.calibration(cal.isCalibrated, cal.horizonY, cal.hfovDeg, cal.cameraHeightM, cal.k1,
                ah?.v ?: Float.NaN, ah?.samples ?: 0))
            extra.add("Android ${android.os.Build.VERSION.RELEASE} (API ${android.os.Build.VERSION.SDK_INT}) · " +
                "${android.os.Build.HARDWARE} · ${android.os.Build.SUPPORTED_ABIS.joinToString(",")}")

            onProgress(95)
            val now = System.currentTimeMillis()
            val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date(now))
            val draft = DeviceCheck.Report(now, items, extra, null)
            val path = try {
                root.mkdirs()
                val f = File(root, "diag_$stamp.txt")
                f.writeText(DeviceCheck.toText(draft, BuildConfig.VERSION_NAME,
                    SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(now))))
                root.listFiles { x -> x.isFile && x.name.startsWith("diag_") }?.sortedByDescending { it.name }
                    ?.drop(KEEP)?.forEach { it.delete() }
                f.path
            } catch (e: Exception) {
                Log.w(TAG, "laporan gagal ditulis: $e")
                null
            }
            onProgress(100)
            Log.i(TAG, "pemeriksaan selesai: ${draft.worst} → ${path ?: "-"}")
            draft.copy(path = path)
        }
    }
}
