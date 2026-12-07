package com.serenegiant.usb;

/**
 * KONTRAK JNI — jangan ubah nama package/class/method.
 * libuvccamera-lib.so memanggil onFrame([B)V lewat GetMethodID pada objek ini.
 * Sumber: smali F-Vision com/serenegiant/usb/IFrameCallback.smali
 */
public interface IFrameCallback {
    void onFrame(byte[] frame);
}
