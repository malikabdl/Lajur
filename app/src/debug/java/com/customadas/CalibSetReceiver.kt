package com.customadas

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import java.util.Locale

/**
 * HANYA build debug: isi nilai kalibrasi persis dari PC (slider Pengaturan tidak bisa digeser tepat lewat adb).
 * Dilindungi izin DUMP (hanya shell adb). Field yang tidak dikirim tetap nilai sekarang.
 *
 * adb shell am broadcast -n com.customadas.teslakw/com.customadas.CalibSetReceiver \
 *   --ef horizonY 0.336 --ef horizonX 0.486 --ef hoodY 0.70 --ef cameraHeightM 1.25 \
 *   --ef hfovDeg 65 --ef vehicleWidthM 1.70
 * Tanpa extra = hanya mencetak kalibrasi sekarang. Hasil: logcat tag CalibSet.
 */
class CalibSetReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val mgr = (context.applicationContext as CustomAdasApplication).calibration
        val old = mgr.current()
        fun f(key: String, cur: Float): Float = if (intent.hasExtra(key)) intent.getFloatExtra(key, cur) else cur
        val keys = listOf("cameraHeightM", "hfovDeg", "horizonX", "horizonY", "lateralOffsetM",
            "laneWidthM", "vehicleWidthM", "hoodY", "distanceScale")
        val changed = keys.any { intent.hasExtra(it) }
        if (changed) {
            val nc = old.copy(
                cameraHeightM = f("cameraHeightM", old.cameraHeightM).coerceIn(0.8f, 2.2f),
                hfovDeg = f("hfovDeg", old.hfovDeg).coerceIn(40f, 140f),
                horizonX = f("horizonX", old.horizonX).coerceIn(0.35f, 0.65f),
                horizonY = f("horizonY", old.horizonY).coerceIn(0.20f, 0.80f),
                lateralOffsetM = f("lateralOffsetM", old.lateralOffsetM).coerceIn(-1f, 1f),
                laneWidthM = f("laneWidthM", old.laneWidthM).coerceIn(2.5f, 4.5f),
                vehicleWidthM = f("vehicleWidthM", old.vehicleWidthM).coerceIn(1.4f, 2.2f),
                hoodY = f("hoodY", old.hoodY).coerceIn(0.6f, 1.0f),
                distanceScale = f("distanceScale", old.distanceScale).coerceIn(0.5f, 2f),
                isCalibrated = true
            )
            mgr.update(nc)
        }
        val c = mgr.current()
        Log.i(TAG, String.format(Locale.US,
            "%s tinggi=%.2f hfov=%.1f hx=%.3f hy=%.3f kap=%.2f lat=%.2f lajur=%.2f lebar=%.2f skala=%.2f k1=%.3f k2=%.3f pp=%.3f,%.3f done=%b",
            if (changed) "DISET" else "SEKARANG", c.cameraHeightM, c.hfovDeg, c.horizonX, c.horizonY, c.hoodY,
            c.lateralOffsetM, c.laneWidthM, c.vehicleWidthM, c.distanceScale, c.k1, c.k2, c.principalX, c.principalY,
            c.isCalibrated))
    }

    private companion object {
        const val TAG = "CalibSet"
    }
}
