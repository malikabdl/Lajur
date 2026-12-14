package com.customadas.util

import android.content.Context
import android.content.SharedPreferences
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Parameter kalibrasi kamera (immutable snapshot).
 *
 * Konvensi koordinat gambar: dinormalisasi 0..1, (0,0) = kiri-atas.
 * Konvensi dunia (bird's-eye): x = kanan (m), y = maju (m), ego di (0,0).
 */
data class Calibration(
    /** Tinggi lensa kamera dari aspal (m). Default F-Vision: 1.2 */
    val cameraHeightM: Float = 1.2f,
    /** Field of view horizontal lensa (derajat). Dashcam umumnya 90–120. */
    val hfovDeg: Float = 100f,
    /** Posisi garis horizon / titik hilang di gambar (0..1). Menentukan pitch. */
    val horizonX: Float = 0.5f,
    val horizonY: Float = 0.5f,
    /** Offset lateral kamera dari tengah mobil (m, + = kanan). */
    val lateralOffsetM: Float = 0f,
    /** Lebar lajur jalan (m). Indonesia: jalan nasional ~3.5, tol ~3.6. */
    val laneWidthM: Float = 3.5f,
    /** Lebar kendaraan sendiri (m). Default F-Vision: 1.6 */
    val vehicleWidthM: Float = 1.6f,
    /** v1.21: garis kap (0..1 dari atas): deteksi di bawahnya = kap/dasbor sendiri; 1 = tidak diatur. */
    val hoodY: Float = 1.0f,
    /** Faktor koreksi jarak hasil langkah-3 kalibrasi (jarak asli / jarak estimasi). */
    val distanceScale: Float = 1.0f,
    /**
     * Distorsi radial lensa (model Brown k1,k2; pusat = tengah gambar, satuan = koordinat
     * ternormalisasi f). 0 = pinhole ideal. Diisi oleh kalibrasi checkerboard (Fase 2).
     */
    val k1: Float = 0f,
    val k2: Float = 0f,
    /**
     * Titik pusat optik (principal point) ternormalisasi 0..1 hasil kalibrasi papan catur.
     * Dipakai sebagai pusat distorsi & sumbu optik IPM. Default 0.5 = tengah gambar.
     */
    val principalX: Float = 0.5f,
    val principalY: Float = 0.5f,
    /** Galat reproyeksi RMS checkerboard terakhir (px); -1 = belum pernah. */
    val intrinsicRmsPx: Float = -1f,
    /** Resolusi frame kamera. */
    val frameWidth: Int = 1280,
    val frameHeight: Int = 720,
    /** true setelah wizard kalibrasi selesai minimal sekali. */
    val isCalibrated: Boolean = false
) {
    /** Focal length dalam piksel (dari HFOV). */
    val focalPx: Float
        get() = (frameWidth / 2f) / kotlin.math.tan(Math.toRadians(hfovDeg / 2.0)).toFloat()

    /**
     * Pitch kamera (rad, + = menunduk) diturunkan dari posisi horizon:
     * baris horizon v_h = cy - f·tan(θ)  =>  θ = atan((cy - v_h) / f), cy = principalY·H.
     * Horizon di atas pusat optik (horizonY < principalY) berarti kamera menunduk.
     */
    val pitchRad: Float
        get() = kotlin.math.atan(((principalY - horizonY) * frameHeight) / focalPx)
}

/**
 * Menyimpan & memuat [Calibration] di SharedPreferences.
 * Thread-safe: snapshot immutable dibaca via [current].
 */
class CalibrationManager(context: Context) {

    fun interface Listener {
        fun onCalibrationChanged(calibration: Calibration)
    }

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
    private val listeners = CopyOnWriteArrayList<Listener>()

    @Volatile
    private var snapshot: Calibration = load()

    fun current(): Calibration = snapshot

    fun update(calibration: Calibration) {
        snapshot = calibration
        prefs.edit()
            .putFloat(K_HEIGHT, calibration.cameraHeightM)
            .putFloat(K_HFOV, calibration.hfovDeg)
            .putFloat(K_HX, calibration.horizonX)
            .putFloat(K_HY, calibration.horizonY)
            .putFloat(K_LAT, calibration.lateralOffsetM)
            .putFloat(K_LANE, calibration.laneWidthM)
            .putFloat(K_VW, calibration.vehicleWidthM)
            .putFloat(K_HOOD, calibration.hoodY)
            .putFloat(K_DSCALE, calibration.distanceScale)
            .putFloat(K_K1, calibration.k1)
            .putFloat(K_K2, calibration.k2)
            .putFloat(K_RMS, calibration.intrinsicRmsPx)
            .putFloat(K_PPX, calibration.principalX)
            .putFloat(K_PPY, calibration.principalY)
            .putBoolean(K_DONE, calibration.isCalibrated)
            .apply()
        for (l in listeners) l.onCalibrationChanged(calibration)
    }

    fun reset() = update(Calibration())

    fun addListener(l: Listener) {
        listeners.add(l)
    }

    fun removeListener(l: Listener) {
        listeners.remove(l)
    }

    private fun load(): Calibration {
        val d = Calibration()
        return Calibration(
            cameraHeightM = prefs.getFloat(K_HEIGHT, d.cameraHeightM),
            hfovDeg = prefs.getFloat(K_HFOV, d.hfovDeg),
            horizonX = prefs.getFloat(K_HX, d.horizonX),
            horizonY = prefs.getFloat(K_HY, d.horizonY),
            lateralOffsetM = prefs.getFloat(K_LAT, d.lateralOffsetM),
            laneWidthM = prefs.getFloat(K_LANE, d.laneWidthM),
            vehicleWidthM = prefs.getFloat(K_VW, d.vehicleWidthM),
            hoodY = prefs.getFloat(K_HOOD, d.hoodY),
            distanceScale = prefs.getFloat(K_DSCALE, d.distanceScale),
            k1 = prefs.getFloat(K_K1, d.k1),
            k2 = prefs.getFloat(K_K2, d.k2),
            intrinsicRmsPx = prefs.getFloat(K_RMS, d.intrinsicRmsPx),
            principalX = prefs.getFloat(K_PPX, d.principalX),
            principalY = prefs.getFloat(K_PPY, d.principalY),
            isCalibrated = prefs.getBoolean(K_DONE, false)
        )
    }

    companion object {
        private const val PREFS = "calibration"
        private const val K_HEIGHT = "camera_height_m"
        private const val K_HFOV = "hfov_deg"
        private const val K_HX = "horizon_x"
        private const val K_HY = "horizon_y"
        private const val K_LAT = "lateral_offset_m"
        private const val K_LANE = "lane_width_m"
        private const val K_VW = "vehicle_width_m"
        private const val K_HOOD = "hood_y"
        private const val K_DSCALE = "distance_scale"
        private const val K_DONE = "is_calibrated"
        private const val K_K1 = "dist_k1"
        private const val K_K2 = "dist_k2"
        private const val K_RMS = "intrinsic_rms_px"
        private const val K_PPX = "principal_x"
        private const val K_PPY = "principal_y"
    }
}
