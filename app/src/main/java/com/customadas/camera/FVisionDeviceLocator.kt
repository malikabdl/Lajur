package com.customadas.camera

import android.os.Build
import android.util.Log
import java.io.File

/**
 * Port dari com.huiying.cameramjpeg.SearchUSB (F-Vision): mencari file stream
 * kamera di mount USB-storage.
 *
 * Kamera F-Vision (protokol NOR) muncul di head unit sebagai "flashdisk".
 * Di dalamnya ada file khusus:
 *   VSFILE -> stream video (dibuka oleh initUvcCamera)
 *   HWC    -> kanal perintah (dibuka oleh initUvcCmd)
 * (varian "avc"/"HWC" untuk paket com.fvacv.camera juga didukung)
 *
 * Algoritma (sama dengan aslinya):
 *   1. Baca /proc/mounts, ambil mount point berisi "udisk" atau "usb" yang bisa dibaca+tulis
 *   2. Telusuri rekursif (kedalaman path <= 4 '/'), cari file bernama VSFILE/avc
 *   3. Fallback: telusuri /storage/
 */
object FVisionDeviceLocator {

    private const val TAG = "FVisionLocator"

    data class DevFileName(val preview: String, val cmd: String, val packageName: String)

    val KNOWN_DEVICES = listOf(
        DevFileName("VSFILE", "HWC", "com.fvision.camera"),
        DevFileName("avc", "HWC", "com.fvacv.camera")
    )

    data class Result(val previewPath: String, val device: DevFileName) {
        /** Kandidat path file perintah HWC (dicoba berurutan). */
        fun cmdCandidates(): List<String> {
            val dir = File(previewPath).parentFile ?: return emptyList()
            val list = mutableListOf(
                File(dir, device.cmd).absolutePath,
                File(dir, "Android/data/${device.packageName}/${device.cmd}").absolutePath
            )
            // F-Vision juga mencoba versi /mnt/media_rw untuk path /storage
            list.addAll(list.filter { it.startsWith("/storage") }.map { it.replaceFirst("/storage", "/mnt/media_rw") })
            return list
        }
    }

    /** Cari kamera. Melakukan I/O — panggil dari thread background. */
    fun locate(lastKnownPath: String? = null): Result? {
        if (!lastKnownPath.isNullOrEmpty()) {
            val f = File(lastKnownPath)
            val dev = KNOWN_DEVICES.firstOrNull { it.preview == f.name }
            if (f.isFile && dev != null) return Result(f.absolutePath, dev)
        }
        for (mount in mountPoints()) {
            searchDir(File(mount))?.let { return it }
        }
        val fallback = searchDir(File("/storage/"))
        Log.d(TAG, "Fallback /storage/ -> ${fallback?.previewPath}")
        return fallback
    }

    fun mountPoints(): List<String> {
        val result = mutableListOf<String>()
        try {
            File("/proc/mounts").forEachLine { line ->
                val parts = line.split(' ')
                if (parts.size < 2) return@forEachLine
                val mp = parts[1]
                val lower = mp.lowercase()
                if (lower.contains("udisk") || lower.contains("usb")) {
                    val dir = File(mp)
                    if (dir.isDirectory && dir.canRead() && dir.canWrite()) result.add(mp)
                }
            }
        } catch (e: Exception) {
            Log.w(TAG, "Gagal membaca /proc/mounts: ${e.message}")
            result.add("/storage")
        }
        return result
    }

    private fun searchDir(dir: File): Result? {
        val entries = dir.listFiles() ?: return null
        for (f in entries) {
            if (f.isFile) {
                val dev = KNOWN_DEVICES.firstOrNull { it.preview == f.name }
                if (dev != null) return Result(f.absolutePath, dev)
                continue
            }
            if (!f.isDirectory) continue
            val path = f.absolutePath
            if (path.contains("sdcard")) {
                // Aturan F-Vision: lewati sdcard di model tertentu / jika isinya banyak (bukan kamera)
                if (Build.MODEL == "k80_bsp" || Build.MODEL == "sp7731e_1h10_native" ||
                    Build.BRAND.startsWith("FYT")
                ) continue
                val children = f.listFiles()
                if (children != null && children.size > 20) return null
            }
            if (path.count { it == '/' } > 4) continue
            searchDir(f)?.let { return it }
        }
        return null
    }
}
