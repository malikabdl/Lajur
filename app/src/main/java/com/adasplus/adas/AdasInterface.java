package com.adasplus.adas;

/**
 * KONTRAK JNI — libAdasLib.so membaca static field class ini langsung dari
 * native (string ".so": "com/adasplus/adas/AdasInterface", "sDeviceCode",
 * "sZdFilePath"). Nama, tipe, dan sifat static HARUS identik dengan adas.dex:
 *   public  static String sDeviceCode  -> deviceCode kamera (dicek saat verifikasi lisensi)
 *   public  static String sUuid
 *   private static String sZdFilePath  -> path file event (null = tidak ada)
 *
 * Di adas.dex asli class ini adalah implementasi IAdasInterface penuh (dengan
 * upload OSS/okhttp). Di app ini cukup sebagai "pemegang" static field;
 * orkestrasi ada di com.customadas.adas.AdasEngine (Kotlin).
 */
public final class AdasInterface {

    public static String sDeviceCode;
    public static String sUuid;
    @SuppressWarnings("unused")
    private static String sZdFilePath;

    private AdasInterface() {
    }

    public static void setIdentity(String deviceCode, String uuid) {
        sDeviceCode = deviceCode;
        sUuid = uuid;
        sZdFilePath = null;
    }
}
