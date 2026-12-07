package com.customadas.util


import android.content.Context
import dalvik.system.BaseDexClassLoader

/**
 * Pustaka native F-Vision/adasplus (libAdasLib, libcrypto, libuvccamera-lib) tidak ikut di repo publik:
 * pengguna memasangnya sendiri (`scripts/setup_vendor.py`). Cek keberadaannya SEBELUM menyentuh kelas shim
 * (`AdasJniInterface`, `UvcCamera`) — static init yang gagal membuat akses berikutnya NoClassDefFoundError.
 */
object VendorLibs {
    val MISSING_MSG get() = tr("F-Vision libraries not installed — use DEMO / replay", "Pustaka F-Vision tidak terpasang — pakai DEMO / replay")

    fun adasAvailable(ctx: Context): Boolean = has(ctx, "crypto") && has(ctx, "AdasLib")
    fun cameraAvailable(ctx: Context): Boolean = has(ctx, "uvccamera-lib")

    private fun has(ctx: Context, name: String): Boolean {
        val cl = ctx.classLoader as? BaseDexClassLoader ?: return true   // tak bisa dicek → coba muat seperti biasa
        return cl.findLibrary(name) != null
    }
}
