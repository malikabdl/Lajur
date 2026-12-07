package com.customadas.adas

import android.content.Context
import android.util.Log
import com.customadas.BuildConfig
import java.io.File

/**
 * Menyiapkan file yang dibaca libAdasLib / adasplus SDK di filesDir/adas/:
 *
 *   adas/imei       -> deviceCode kamera           (AdasUtils.getDeviceCode)
 *   adas/SecretKey  -> "<key>,<systime>"           (AdasVr.active -> split(",")[0])
 *   adas/Uuid       -> "<uuid>"                    (AdasVr.<init>)
 *   adas/<nama>.dat -> model deteksi lajur/mobil   (AdasJniInterface.a(path))
 *
 * Format & lokasi diambil dari disassembly adas.dex (AdasUtils, AdasVr).
 * Kredensial berasal dari BuildConfig (diisi dari license.properties lokal).
 */
class LicenseProvisioner(private val context: Context) {

    data class Credentials(val deviceCode: String, val secretKey: String, val uuid: String) {
        val isComplete: Boolean
            get() = deviceCode.isNotBlank() && secretKey.contains(',') && uuid.isNotBlank()

        /** Bagian kunci sebelum koma — yang diteruskan ke verifySecretKey(). */
        val keyPart: String get() = secretKey.substringBefore(',').trim()
    }

    val adasDir: File get() = File(context.filesDir, "adas")

    fun credentials(): Credentials = Credentials(
        deviceCode = BuildConfig.ADAS_DEVICE_CODE.trim(),
        secretKey = BuildConfig.ADAS_SECRET_KEY.trim(),
        uuid = BuildConfig.ADAS_UUID.trim()
    )

    /**
     * @return true jika semua file siap. Tidak pernah mencetak kunci ke log.
     */
    fun provision(): Boolean {
        val creds = credentials()
        if (!creds.isComplete) {
            Log.e(TAG, "license.properties kosong/tidak lengkap — ADAS tidak akan terverifikasi")
            return false
        }
        if (!adasDir.exists() && !adasDir.mkdirs()) {
            Log.e(TAG, "Gagal membuat ${adasDir.absolutePath}")
            return false
        }
        writeIfDifferent(File(adasDir, "imei"), creds.deviceCode)
        writeIfDifferent(File(adasDir, "SecretKey"), creds.secretKey)
        writeIfDifferent(File(adasDir, "Uuid"), creds.uuid)

        var ok = true
        for (name in MODEL_FILES) {
            ok = copyAssetIfNeeded("adas/$name", File(adasDir, name)) && ok
        }
        Log.i(TAG, "Provisioning ADAS selesai (deviceCode=${mask(creds.deviceCode)}, model=$ok)")
        return ok
    }

    private fun writeIfDifferent(file: File, content: String) {
        if (file.exists() && file.readText() == content) return
        file.writeText(content)
    }

    private fun copyAssetIfNeeded(assetPath: String, dest: File): Boolean = try {
        // openFd hanya bisa untuk asset tak-terkompresi (noCompress "dat" di gradle);
        // jika gagal, anggap ukuran tidak diketahui dan salin ulang.
        val assetSize = try {
            context.assets.openFd(assetPath).use { it.length }
        } catch (e: Exception) {
            -1L
        }
        if (!dest.exists() || assetSize < 0 || dest.length() != assetSize) {
            context.assets.open(assetPath).use { input ->
                dest.outputStream().use { output -> input.copyTo(output) }
            }
        }
        true
    } catch (e: Exception) {
        Log.e(TAG, "Gagal menyalin asset $assetPath: ${e.message}")
        false
    }

    companion object {
        private const val TAG = "AdasLicense"
        val MODEL_FILES = listOf("2102136405363718.dat", "210213640546278.dat")

        fun mask(value: String): String =
            if (value.length <= 6) "***" else value.take(4) + "…" + value.takeLast(2)
    }
}
