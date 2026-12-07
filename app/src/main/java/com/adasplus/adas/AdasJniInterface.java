package com.adasplus.adas;

import android.content.Context;

import com.adasplus.data.AdasConfig;
import com.adasplus.data.DataHead;
import com.adasplus.data.FcwInfo;
import com.adasplus.data.GpsInfo;
import com.adasplus.data.LdwInfo;

/**
 * Shim JNI untuk libAdasLib.so (adasplus SDK 30.0.5.004).
 *
 * libAdasLib.so mendaftarkan method di bawah via RegisterNatives di JNI_OnLoad
 * terhadap class "com/adasplus/adas/AdasJniInterface". Jika SATU saja nama /
 * descriptor beda, RegisterNatives gagal -> UnsatisfiedLinkError saat load.
 * Nama obfuscated (a, aa, b, ...) & descriptor diambil dari adas.dex asli dan
 * tabel string .so; diverifikasi oleh scripts/verify_jni_contract.py.
 *
 * Pemetaan (dari wrapper publik di adas.dex):
 *   a(String)              = adasInit(path model .dat)
 *   p([B,I,I,I,F)          = adasProcessInC(frame, w, h, format, speedKmh)
 *   g()                    = getLdwInfo
 *   aa()                   = getFcwInfo
 *   bb(Context,String,Str) = verifySecretKey(ctx, secretKey, "DS3212") -> 1 = lisensi valid
 *   cc(AdasConfig)         = setConfig
 *   f()                    = getAdasConfig
 *   dd(DataHead)           = setUserInfo
 *   ff(GpsInfo,I,I,F,I)    = saveRegularData(gps, motion, direction, turnAngle, imageTransmit)
 *   e()                    = adasRelease
 *   ee()                   = getStopGo
 *   b/c/d([B,F)            = carDetect / carTrack / laneDetect
 *   encrypt([B)            = getSecureCode helper
 */
public final class AdasJniInterface {

    /** Konstanta yang dipakai adas.dex asli saat memanggil verifySecretKey. */
    public static final String VERIFY_TAG = "DS3212";

    static {
        // libAdasLib.so NEEDED libcrypto.so -> muat versi bundel ADAS lebih dulu
        System.loadLibrary("crypto");
        System.loadLibrary("AdasLib");
    }

    public AdasJniInterface() {
    }

    // ---------------- wrapper publik (identik dengan adas.dex) ----------------
    public static int adasInit(String modelDir) { return a(modelDir); }
    public static int adasProcessInC(byte[] frame, int w, int h, int format, float speedKmh) {
        return p(frame, w, h, format, speedKmh);
    }
    public static LdwInfo adasGetLdwInfo() { return g(); }
    public static FcwInfo adasGetFcwInfo() { return aa(); }
    public static int verifySecretKey(Context ctx, String key, String tag) { return bb(ctx, key, tag); }
    public static int setConfig(AdasConfig config) { return cc(config); }
    public static AdasConfig getAdasConfig() { return f(); }
    public static int setUserInfo(DataHead head) { return dd(head); }
    public static int saveRegularData(GpsInfo gps, int motion, int direction, float turnAngle, int imageTransmit) {
        return ff(gps, motion, direction, turnAngle, imageTransmit);
    }
    public static int adasRelease() { return e(); }
    public static int adasGetStopGo() { return ee(); }
    public static int adasCarDetect(byte[] frame, float speed) { return b(frame, speed); }
    public static int adasCarTrack(byte[] frame, float speed) { return c(frame, speed); }
    public static int adasLaneDetect(byte[] frame, float speed) { return d(frame, speed); }

    // ---------------- native (JANGAN UBAH) ----------------
    private static native int a(String path);
    private static native FcwInfo aa();
    private static native int b(byte[] frame, float speed);
    private static native int bb(Context ctx, String key, String tag);
    private static native int c(byte[] frame, float speed);
    private static native int cc(AdasConfig config);
    private static native int d(byte[] frame, float speed);
    private static native int dd(DataHead head);
    private static native int e();
    private static native int ee();
    private static native byte[] encrypt(byte[] data);
    private static native AdasConfig f();
    private static native int ff(GpsInfo gps, int motion, int direction, float turnAngle, int imageTransmit);
    private static native LdwInfo g();
    private static native int p(byte[] frame, int w, int h, int format, float speedKmh);
}
