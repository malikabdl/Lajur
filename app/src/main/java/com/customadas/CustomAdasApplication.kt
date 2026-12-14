package com.customadas

import android.app.Application
import android.util.Log
import com.customadas.map.MapRoads
import com.customadas.nav.NavigationManager
import com.customadas.pipeline.AdasPipeline
import com.customadas.util.AppSettings
import com.customadas.util.AppPrefs
import com.customadas.util.CalibrationManager
import com.customadas.util.DashcamRecorder
import com.customadas.util.DatasetRecorder
import com.customadas.util.IntrinsicCalibrationSession
import com.customadas.util.SessionRecorder
import com.customadas.util.SpeedProvider
import com.customadas.util.ThermalMonitor

/**
 * Pemegang singleton aplikasi (Agent 1).
 *
 * Pipeline hidup di level Application (bukan Activity) supaya rotasi /
 * recreate Activity tidak me-restart kamera & engine native. Library native
 * TIDAK dimuat di sini: dimuat malas oleh AdasJniInterface / UvcCamera di
 * thread worker, sehingga crash JNI tidak terjadi saat app baru dibuka.
 */
class CustomAdasApplication : Application() {

    lateinit var calibration: CalibrationManager
        private set
    lateinit var speed: SpeedProvider
        private set
    lateinit var thermal: ThermalMonitor
        private set
    lateinit var pipeline: AdasPipeline
        private set
    lateinit var settings: AppSettings
        private set
    /** Perekam dataset dashcam (dijalankan oleh AdasService). */
    val recorder by lazy { DatasetRecorder(pipeline.ring, speed, pipeline.latestWorld) }

    /** Perekam sesi berkendara (frame + hasil) untuk replay & analisis PC (Fase 5). */
    val session by lazy { SessionRecorder(pipeline.ring, { pipeline.egoSpeedKmh }, pipeline.latestWorld) }

    /** v1.20: perekam dashcam loop MP4 H.264 (klip 1 menit, kuota maks GB di memori head unit). */
    val dashcam by lazy {
        DashcamRecorder(
            pipeline.ring,
            paused = { pipeline.demoMode || pipeline.replay.isRunning || thermal.sustainedHot },
            isDark = { com.customadas.util.NightBoostLut.shouldBoost(pipeline.frameLuma, !com.customadas.util.SunCalc.isDay(System.currentTimeMillis(), speed.lat, speed.lon)) }
        )
    }

    /** Terapkan preferensi ke komponen yang sedang hidup. */
    fun applyPrefs(p: AppPrefs) {
        settings.update(p)
        recorder.enabled = p.recordDataset
        recorder.intervalMs = (p.recordIntervalS * 1000).toLong()
        recorder.minSpeedKmh = p.recordMinSpeedKmh
        recorder.smart = p.datasetSmart
        dashcam.enabled = p.dashcamLoopRec
        dashcam.maxGb = p.dashcamMaxGb
        dashcam.nightBoost = p.nightBoost
        com.customadas.util.FileLog.enabled = p.diagLog
        com.customadas.util.FileLog.logLocation = p.diagLog && p.diagLogLocation
        pipeline.setYoloModel(p.yoloModel)
        pipeline.cameraSource = p.cameraSource
        speed.configureObd(p.obdEnabled, p.obdAddress)
        nav.voiceEnabled = p.navVoice
        nav.externalEnabled = p.navExternal
    }

    /** Jalan peta OSM untuk 3D (v0.9) — cache di filesDir/maps. */
    val mapRoads by lazy { MapRoads(filesDir) }

    /** v1.7: cuaca Open-Meteo (efek hujan) — diperbarui dari loop MainActivity tiap ~2 s. */
    val weather by lazy { com.customadas.weather.WeatherMonitor() }

    /** v1.7: lampu mobil otomatis (malam / kamera gelap); dipakai di main thread. */
    val headlights by lazy { com.customadas.assist.Headlights() }

    /** Asisten v1.2 (batas kecepatan, mobil depan jalan, kejadian, istirahat, perjalanan); dijalankan AdasService. */
    val assist by lazy { com.customadas.assist.AssistCenter(this) }

    /** Navigasi gabungan OSM + Google Maps/Waze (v1.0); tick dijalankan AdasService. */
    val nav by lazy { NavigationManager(this, speed) }

    /** Sesi kalibrasi papan catur (dibuat saat wizard pertama dibuka). */
    val intrinsic by lazy { IntrinsicCalibrationSession(pipeline.ring) }

    override fun onCreate() {
        super.onCreate()
        settings = AppSettings(this)
        calibration = CalibrationManager(this)
        speed = SpeedProvider(this)
        thermal = ThermalMonitor()
        com.customadas.util.FileLog.start()
        thermal.onLevelChange = { old, new, smooth, raw ->
            com.customadas.util.FileLog.i("THERMAL", String.format(java.util.Locale.US, "%s -> %s smooth=%.1f raw=%.1f", old, new, smooth, raw))
        }
        pipeline = AdasPipeline(this, calibration, speed)
        applyPrefs(settings.current)
        Log.i(TAG, "CustomAdas ${BuildConfig.VERSION_NAME} siap (abi=${android.os.Build.SUPPORTED_ABIS.joinToString()})")
        com.customadas.util.FileLog.i("APP", "start ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
        calibration.current().let { c ->
            com.customadas.util.FileLog.i("CALIB", String.format(java.util.Locale.US,
                "terkalibrasi=%b horizon=%.3f,%.3f hfov=%.1f tinggi=%.2f k1=%.3f k2=%.3f skala=%.2f kap=%.2f",
                c.isCalibrated, c.horizonX, c.horizonY, c.hfovDeg, c.cameraHeightM, c.k1, c.k2, c.distanceScale, c.hoodY))
        }
    }

    companion object {
        private const val TAG = "CustomAdas"
    }
}
