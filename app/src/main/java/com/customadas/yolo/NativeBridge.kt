package com.customadas.yolo

import android.util.Log
import java.nio.ByteBuffer

/**
 * JNI ke libcustomadas-native.so (app/src/main/cpp/native-bridge.cpp) — Fase 2.
 *
 * Dimuat malas & aman: bila library gagal dimuat (mis. build tanpa NDK),
 * [available] = false dan YoloPreprocessor memakai jalur Kotlin.
 */
object NativeBridge {

    private const val TAG = "NativeBridge"

    val available: Boolean by lazy {
        try {
            System.loadLibrary("customadas-native")
            Log.i(TAG, "libcustomadas-native dimuat (NEON=${hasNeon()})")
            true
        } catch (t: Throwable) {
            Log.w(TAG, "libcustomadas-native tidak tersedia: $t")
            false
        }
    }

    @JvmStatic external fun hasNeon(): Boolean

    /**
     * Lihat native-bridge.cpp. @return 0 = OK, <0 = argumen tidak valid.
     * @param outType 0=FLOAT32, 1=UINT8, 2=INT8 (urutan YoloPreprocessor.InputType)
     */
    @JvmStatic external fun i420ToRgbLetterbox(
        src: ByteArray, srcW: Int, srcH: Int,
        xMap: IntArray, yMap: IntArray, dstW: Int, dstH: Int,
        dst: ByteBuffer, outType: Int,
        lutF: FloatArray?, lutQ: ByteArray?
    ): Int
}
