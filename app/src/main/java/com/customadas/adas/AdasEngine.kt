package com.customadas.adas

import com.customadas.util.tr

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.adasplus.adas.AdasInterface
import com.adasplus.adas.AdasJniInterface
import com.adasplus.data.DataHead
import com.adasplus.data.GpsInfo
import com.customadas.util.CalibrationManager

/**
 * Facade Kotlin untuk engine ADAS adasplus (libAdasLib.so) — LDW + FCW.
 *
 * Urutan init direplikasi dari adas.dex asli (AdasInterface.adasInit +
 * AdasVr.active) TANPA komponen jaringan (OSS upload / request uuid):
 *   1. provisioning file lisensi + model .dat ke filesDir/adas
 *   2. AdasInterface.sDeviceCode/sUuid (dibaca native)
 *   3. setUserInfo(DataHead)          -> native ADAS_USER_INFO_LOAD
 *   4. verifySecretKey(ctx,key,"DS3212") -> 1 = lisensi valid (menyalakan g_isLicense_android)
 *   5. adasInit(filesDir/adas)        -> 1 = sukses (return 0 bila lisensi belum valid)
 *   6. setConfig(AdasConfig)
 * Per frame (I420 1280x720, format 2, sama seperti F-Vision):
 *   saveRegularData(gps,...) -> adasProcessInC(...) -> getLdwInfo / getFcwInfo
 *
 * SEMUA method harus dipanggil dari SATU thread worker yang sama.
 */
class AdasEngine(
    private val context: Context,
    private val calibration: CalibrationManager
) {

    enum class State { NOT_INITIALIZED, LIB_LOAD_FAILED, NO_LICENSE_DATA, INIT_FAILED, UNLICENSED, READY }

    @Volatile var state: State = State.NOT_INITIALIZED
        private set
    @Volatile var verifyResult: Int = 0
    /** v1.2: nilai mentah `adasGetStopGo()` (arti belum terdokumentasi) — dicatat di STATS untuk dibandingkan dengan
     *  logika "mobil depan sudah jalan" sendiri. −1 = belum ada / gagal. */
    @Volatile var stopGo: Int = -1
        private set
    @Volatile var lastError: String = ""
        private set

    private val gps = GpsInfo()          // pre-allocated, dipakai ulang tiap frame
    private var lastProcessMs = 0L

    /** @return true bila engine siap memproses frame. */
    fun init(): Boolean {
        if (state == State.READY || state == State.UNLICENSED) return true
        if (!com.customadas.util.VendorLibs.adasAvailable(context)) {
            state = State.LIB_LOAD_FAILED
            lastError = com.customadas.util.VendorLibs.MISSING_MSG
            return false
        }
        val provisioner = LicenseProvisioner(context)
        val creds = provisioner.credentials()
        if (!provisioner.provision()) {
            state = State.NO_LICENSE_DATA
            lastError = tr("license.properties / model .dat not ready", "license.properties / model .dat belum siap")
            return false
        }
        try {
            AdasInterface.setIdentity(creds.deviceCode, creds.uuid)

            val head = DataHead().apply {
                version = SDK_VERSION
                imei = creds.deviceCode
                prodid = creds.uuid
                carid = "123"
                userid = "123"
                usernum = "13812341234"
                insureid = "123"
                boottime = System.currentTimeMillis() / 1000L
            }
            AdasJniInterface.setUserInfo(head)

            // URUTAN PENTING (terverifikasi disassembly libAdasLib, 2026-12-06): native a()/adasInit
            // langsung return 0 bila global g_isLicense_android == 0 -> verifySecretKey HARUS dulu.
            verifyResult = AdasJniInterface.verifySecretKey(
                context, creds.keyPart, AdasJniInterface.VERIFY_TAG
            )
            Log.i(TAG, "verifyResult = $verifyResult")

            val initRet = AdasJniInterface.adasInit(provisioner.adasDir.absolutePath)
            Log.i(TAG, "adasInit -> $initRet")
            if (initRet != 1) {
                state = State.INIT_FAILED          // JANGAN UNLICENSED: process() pada lib belum init = crash
                lastError = if (verifyResult != 1) "Lisensi ditolak (verifyResult=$verifyResult) — adasInit diblokir"
                else "adasInit mengembalikan $initRet"
                return false
            }

            applyConfig(AdasConfig())
            state = if (verifyResult == 1) State.READY else State.UNLICENSED
            if (state == State.UNLICENSED) {
                lastError = tr("License rejected (verifyResult=$verifyResult) — check license.properties", "Lisensi ditolak (verifyResult=$verifyResult) — cek license.properties")
            }
            return true
        } catch (t: LinkageError) {
            state = State.LIB_LOAD_FAILED
            lastError = "JNI: ${t.message}"
            Log.e(TAG, "Gagal load/link libAdasLib", t)
        } catch (t: Throwable) {
            state = State.INIT_FAILED
            lastError = t.toString()
            Log.e(TAG, "Init ADAS gagal", t)
        }
        return false
    }

    /** Terapkan konfigurasi ADAS (enable flag, sensitivitas, kalibrasi titik hilang). */
    fun applyConfig(cfg: AdasConfig) {
        val nc = AdasJniInterface.getAdasConfig() ?: com.adasplus.data.AdasConfig()
        val cal = calibration.current()
        nc.isLdwEnable = cfg.isLdwEnable
        nc.isFcwEnable = cfg.isFcwEnable
        nc.isStopgoEnable = cfg.isStopgoEnable
        nc.ldwMinVelocity = cfg.ldwMinVelocity
        nc.fcwMinVelocity = cfg.fcwMinVelocity
        nc.fcwSensitivity = cfg.fcwSensitivity
        nc.ldwSensitivity = cfg.ldwSensitivity
        if (nc.isCalibCredible == 0) {
            // Default F-Vision: titik hilang (320,180) di ruang ADAS 640x360,
            // tinggi kamera 1.2 m, lebar kendaraan 1.6 m. Lihat [AdasCoords].
            nc.x = AdasCoords.frameNormToAdasX(cal.horizonX)
            nc.y = AdasCoords.frameNormToAdasY(cal.horizonY)
            nc.vehicleHeight = cal.cameraHeightM
            nc.vehicleWidth = cal.vehicleWidthM
        }
        val credible = nc.isCalibCredible
        AdasJniInterface.setConfig(nc)
        // v1.21: catat kalibrasi yang benar-benar dipakai vendor (dibaca ulang) — tanpa data pribadi
        val back = AdasJniInterface.getAdasConfig()
        com.customadas.util.FileLog.i("ADASCFG", String.format(java.util.Locale.US,
            "credibleSebelum=%d credible=%d vp=%.1f,%.1f tinggi=%.2f lebar=%.2f (dari kalibrasi app: %s)",
            credible, back?.isCalibCredible ?: -1, back?.x ?: Float.NaN, back?.y ?: Float.NaN,
            back?.vehicleHeight ?: Float.NaN, back?.vehicleWidth ?: Float.NaN, if (credible == 0) "ya" else "tidak"))
    }

    /**
     * Proses satu frame. Dibatasi min. [MIN_INTERVAL_MS] (seperti F-Vision, ~12 FPS).
     * @return hasil baru, atau null jika di-skip / engine belum siap.
     */
    fun process(i420: ByteArray, width: Int, height: Int, speedKmh: Float): AdasResult? {
        if (state != State.READY && state != State.UNLICENSED) return null
        if (i420.size < width * height * 3 / 2) return null
        val now = SystemClock.elapsedRealtime()
        if (now - lastProcessMs < MIN_INTERVAL_MS) return null
        lastProcessMs = now

        val t0 = System.nanoTime()
        gps.speed = speedKmh
        gps.time = System.currentTimeMillis()
        gps.flag = if (speedKmh > 0f) 1 else 0
        AdasJniInterface.saveRegularData(gps, 0, 0, 0f, 0)
        val ret = AdasJniInterface.adasProcessInC(i420, width, height, FORMAT_I420, speedKmh)
        val ldw = convertLdw(AdasJniInterface.adasGetLdwInfo())
        val fcw = convertFcw(AdasJniInterface.adasGetFcwInfo(), width)
        stopGo = try { AdasJniInterface.adasGetStopGo() } catch (t: Throwable) { -1 }
        val ms = (System.nanoTime() - t0) / 1_000_000f
        return AdasResult(ldw, fcw, verifyResult, ret, ms, System.nanoTime())
    }

    fun release() {
        if (state == State.READY || state == State.UNLICENSED) {
            try {
                AdasJniInterface.adasRelease()
            } catch (t: Throwable) {
                Log.w(TAG, "adasRelease: $t")
            }
        }
        state = State.NOT_INITIALIZED
    }

    private fun convertLane(src: com.adasplus.data.LaneInfo?): LaneInfo {
        if (src == null) return LaneInfo.EMPTY
        val pts = src.points ?: return LaneInfo.EMPTY
        val arr = FloatArray(pts.size * 2)
        var j = 0
        for (p in pts) {
            if (p == null) continue
            arr[j++] = AdasCoords.adasToFrameX(p.x.toFloat())
            arr[j++] = AdasCoords.adasToFrameY(p.y.toFloat())
        }
        return LaneInfo(src.isCredible, if (j == arr.size) arr else arr.copyOf(j))
    }

    private fun convertLdw(src: com.adasplus.data.LdwInfo?): LdwInfo {
        if (src == null) return LdwInfo.EMPTY
        return LdwInfo(src.state, convertLane(src.left), convertLane(src.right))
    }

    private fun convertFcw(src: com.adasplus.data.FcwInfo?, frameWidth: Int): FcwInfo {
        if (src == null) return FcwInfo.EMPTY
        val cars = src.car ?: return FcwInfo(src.state, emptyArray())
        val n = minOf(src.carNum.coerceAtLeast(0), cars.size)
        val out = ArrayList<CarInfo>(n)
        for (i in 0 until n) {
            val c = cars[i] ?: continue
            val r = c.carRect
            val left = AdasCoords.adasToFrameX(r?.x?.toFloat() ?: 0f)
            val top = AdasCoords.adasToFrameY(r?.y?.toFloat() ?: 0f)
            val w = (r?.w?.toFloat() ?: 0f) * AdasCoords.SCALE
            val h = (r?.h?.toFloat() ?: 0f) * AdasCoords.SCALE
            val cx = left + w / 2f
            out.add(
                CarInfo(
                    distance = c.dis,
                    position = (cx / frameWidth) * 2f - 1f,
                    speed = c.s,
                    type = c.state,
                    width = w,
                    height = h,
                    rectLeft = left,
                    rectTop = top,
                    ttcSeconds = c.t
                )
            )
        }
        return FcwInfo(src.state, out.toTypedArray())
    }

    companion object {
        private const val TAG = "AdasEngine"
        const val SDK_VERSION = "30.0.5.004"
        const val FORMAT_I420 = 2
        const val MIN_INTERVAL_MS = 85L
    }
}

/**
 * Ruang koordinat output libAdasLib.
 *
 * Dari F-Vision SVDraw: titik ADAS digambar di kanvas 800x450 sebagai
 * (p + (80,45)) * (lebarView/800). Artinya hasil ADAS berada di ruang 640x360
 * yang menempati tengah kanvas 800x450 yang mewakili frame penuh 1280x720.
 * Maka:  frame_px = (adas + offset) * 1280/800.
 * AdasConfig.x/y (titik hilang) memakai ruang yang sama (default 320,180 = tengah).
 */
object AdasCoords {
    const val OFFSET_X = 80f
    const val OFFSET_Y = 45f
    const val SCALE = 1280f / 800f   // 1.6

    fun adasToFrameX(x: Float): Float = (x + OFFSET_X) * SCALE
    fun adasToFrameY(y: Float): Float = (y + OFFSET_Y) * SCALE

    /** Posisi ternormalisasi frame (0..1) -> koordinat ADAS (untuk AdasConfig.x/y). */
    fun frameNormToAdasX(u: Float): Float = u * 800f - OFFSET_X
    fun frameNormToAdasY(v: Float): Float = v * 450f - OFFSET_Y
}
