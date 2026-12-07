// native-bridge.cpp — CustomAdasApp Fase 2 (Agent 2)
//
// I420 1280x720 -> tensor RGB letterbox WxH (v0.8; dulu SxS) untuk YOLO, ditulis langsung ke
// DirectByteBuffer input TFLite. Versi native dari YoloPreprocessor.fill():
//
//   * Sampling nearest-neighbor memakai peta xMap/yMap dari Kotlin (identik).
//   * Konversi warna BT.601 limited-range fixed-point x1024 (identik dengan Kotlin),
//     8 piksel per iterasi dengan ARM NEON (int32x4 x2).
//   * Kuantisasi/normalisasi lewat LUT 256 entri yang DIBANGUN DI KOTLIN, sehingga
//     hasil bit-exact dengan jalur Kotlin (diverifikasi self-test saat init).
//
// Zero-allocation: hanya buffer stack; array Java diakses via GetPrimitiveArrayCritical.

#include <jni.h>
#include <stdint.h>
#include <string.h>
#include <android/log.h>

#if defined(__ARM_NEON) || defined(__ARM_NEON__)
#include <arm_neon.h>
#define CA_HAVE_NEON 1
#else
#define CA_HAVE_NEON 0
#endif

#define TAG "NativeBridge"
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {

constexpr int kMaxSize = 1024;   // sisi input model maksimum
constexpr int kPad = 114;        // nilai padding letterbox (konvensi Ultralytics)

enum OutType { OUT_FLOAT32 = 0, OUT_UINT8 = 1, OUT_INT8 = 2 };

inline int clamp255(int v) { return v < 0 ? 0 : (v > 255 ? 255 : v); }

// Skalar — rumus PERSIS sama dengan YoloPreprocessor.kt
inline void yuvToRgbScalar(int y, int u, int v, uint8_t* rgb) {
    int yy = y - 16;
    int c = yy < 0 ? 0 : 1192 * yy;
    u -= 128;
    v -= 128;
    rgb[0] = (uint8_t)clamp255((c + 1634 * v) >> 10);
    rgb[1] = (uint8_t)clamp255((c - 833 * v - 400 * u) >> 10);
    rgb[2] = (uint8_t)clamp255((c + 2066 * u) >> 10);
}

// Konversi satu baris (n piksel) dari plane Y/U/V hasil gather ke RGB interleaved.
void convertRow(const uint8_t* ys, const uint8_t* us, const uint8_t* vs, int n, uint8_t* rgb) {
    int x = 0;
#if CA_HAVE_NEON
    const int16x8_t k16 = vdupq_n_s16(16);
    const int16x8_t k128 = vdupq_n_s16(128);
    const int32x4_t zero = vdupq_n_s32(0);
    for (; x + 8 <= n; x += 8) {
        int16x8_t y = vsubq_s16(vreinterpretq_s16_u16(vmovl_u8(vld1_u8(ys + x))), k16);
        int16x8_t u = vsubq_s16(vreinterpretq_s16_u16(vmovl_u8(vld1_u8(us + x))), k128);
        int16x8_t v = vsubq_s16(vreinterpretq_s16_u16(vmovl_u8(vld1_u8(vs + x))), k128);

        int32x4_t yl = vmaxq_s32(vmovl_s16(vget_low_s16(y)), zero);
        int32x4_t yh = vmaxq_s32(vmovl_s16(vget_high_s16(y)), zero);
        int32x4_t cl = vmulq_n_s32(yl, 1192);
        int32x4_t ch = vmulq_n_s32(yh, 1192);
        int32x4_t ul = vmovl_s16(vget_low_s16(u)), uh = vmovl_s16(vget_high_s16(u));
        int32x4_t vl = vmovl_s16(vget_low_s16(v)), vh = vmovl_s16(vget_high_s16(v));

        // >>10 aritmetika (sama dengan 'shr' Kotlin), lalu saturasi 0..255
        int32x4_t rl = vshrq_n_s32(vmlaq_n_s32(cl, vl, 1634), 10);
        int32x4_t rh = vshrq_n_s32(vmlaq_n_s32(ch, vh, 1634), 10);
        int32x4_t gl = vshrq_n_s32(vmlsq_n_s32(vmlsq_n_s32(cl, vl, 833), ul, 400), 10);
        int32x4_t gh = vshrq_n_s32(vmlsq_n_s32(vmlsq_n_s32(ch, vh, 833), uh, 400), 10);
        int32x4_t bl = vshrq_n_s32(vmlaq_n_s32(cl, ul, 2066), 10);
        int32x4_t bh = vshrq_n_s32(vmlaq_n_s32(ch, uh, 2066), 10);

        uint8x8x3_t out;
        out.val[0] = vqmovn_u16(vcombine_u16(vqmovun_s32(rl), vqmovun_s32(rh)));
        out.val[1] = vqmovn_u16(vcombine_u16(vqmovun_s32(gl), vqmovun_s32(gh)));
        out.val[2] = vqmovn_u16(vcombine_u16(vqmovun_s32(bl), vqmovun_s32(bh)));
        vst3_u8(rgb + 3 * x, out);
    }
#endif
    for (; x < n; ++x) yuvToRgbScalar(ys[x], us[x], vs[x], rgb + 3 * x);
}

}  // namespace

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_customadas_yolo_NativeBridge_hasNeon(JNIEnv*, jclass) {
    return CA_HAVE_NEON ? JNI_TRUE : JNI_FALSE;
}

/**
 * @return 0 = OK, <0 = argumen tidak valid (Kotlin lalu memakai jalur fallback).
 * lutF dipakai bila outType == FLOAT32, lutQ bila UINT8/INT8 (boleh null untuk yang tidak dipakai).
 */
JNIEXPORT jint JNICALL
Java_com_customadas_yolo_NativeBridge_i420ToRgbLetterbox(
        JNIEnv* env, jclass,
        jbyteArray jsrc, jint srcW, jint srcH,
        jintArray jxMap, jintArray jyMap, jint dstW, jint dstH,
        jobject jdst, jint outType,
        jfloatArray jlutF, jbyteArray jlutQ) {
    // v0.8: tujuan W x H (input persegi panjang mis. 256x416); persegi = W == H
    if (dstW <= 0 || dstW > kMaxSize || dstH <= 0 || dstH > kMaxSize ||
        srcW <= 0 || srcH <= 0 || (srcW & 1)) return -1;
    const jlong frameBytes = (jlong)srcW * srcH * 3 / 2;
    if (env->GetArrayLength(jsrc) < frameBytes) return -2;
    if (env->GetArrayLength(jxMap) < dstW || env->GetArrayLength(jyMap) < dstH) return -3;

    const int bpp = outType == OUT_FLOAT32 ? 4 : 1;
    uint8_t* dst = (uint8_t*)env->GetDirectBufferAddress(jdst);
    if (!dst || env->GetDirectBufferCapacity(jdst) < (jlong)dstW * dstH * 3 * bpp) return -4;

    // LUT disalin ke stack DULU (bukan critical) agar section critical tetap singkat
    float lutF[256];
    uint8_t lutQ[256];
    if (outType == OUT_FLOAT32) {
        if (!jlutF || env->GetArrayLength(jlutF) < 256) return -5;
        env->GetFloatArrayRegion(jlutF, 0, 256, lutF);
    } else {
        if (!jlutQ || env->GetArrayLength(jlutQ) < 256) return -5;
        env->GetByteArrayRegion(jlutQ, 0, 256, (jbyte*)lutQ);
    }

    uint8_t ys[kMaxSize], us[kMaxSize], vs[kMaxSize];
    uint8_t rgb[kMaxSize * 3];

    auto* src = (const uint8_t*)env->GetPrimitiveArrayCritical(jsrc, nullptr);
    auto* xMap = (const jint*)env->GetPrimitiveArrayCritical(jxMap, nullptr);
    auto* yMap = (const jint*)env->GetPrimitiveArrayCritical(jyMap, nullptr);
    if (!src || !xMap || !yMap) {
        if (yMap) env->ReleasePrimitiveArrayCritical(jyMap, (void*)yMap, JNI_ABORT);
        if (xMap) env->ReleasePrimitiveArrayCritical(jxMap, (void*)xMap, JNI_ABORT);
        if (src) env->ReleasePrimitiveArrayCritical(jsrc, (void*)src, JNI_ABORT);
        return -6;
    }

    const int ySize = srcW * srcH;
    const uint8_t* uPlane = src + ySize;
    const uint8_t* vPlane = src + ySize + ySize / 4;
    const int uvW = srcW / 2;
    const int rowBytes = dstW * 3 * bpp;

    const int n = dstW * 3;
    for (int y = 0; y < dstH; ++y) {
        uint8_t* out = dst + (size_t)y * rowBytes;
        const int sy = yMap[y];
        if (sy >= 0 && sy < srcH) {
            const uint8_t* yRow = src + (size_t)sy * srcW;
            const uint8_t* uRow = uPlane + (size_t)(sy >> 1) * uvW;
            const uint8_t* vRow = vPlane + (size_t)(sy >> 1) * uvW;
            for (int x = 0; x < dstW; ++x) {
                const int sx = xMap[x];  // dijamin 0..srcW-1 oleh Kotlin (coerceIn)
                ys[x] = yRow[sx];
                us[x] = uRow[sx >> 1];
                vs[x] = vRow[sx >> 1];
            }
            convertRow(ys, us, vs, dstW, rgb);
        } else {
            memset(rgb, kPad, (size_t)n);  // baris letterbox (abu-abu 114)
        }
        if (outType == OUT_FLOAT32) {
            float* of = (float*)out;
            for (int i = 0; i < n; ++i) of[i] = lutF[rgb[i]];
        } else {
            for (int i = 0; i < n; ++i) out[i] = lutQ[rgb[i]];
        }
    }

    env->ReleasePrimitiveArrayCritical(jyMap, (void*)yMap, JNI_ABORT);
    env->ReleasePrimitiveArrayCritical(jxMap, (void*)xMap, JNI_ABORT);
    env->ReleasePrimitiveArrayCritical(jsrc, (void*)src, JNI_ABORT);
    return 0;
}

}  // extern "C"
