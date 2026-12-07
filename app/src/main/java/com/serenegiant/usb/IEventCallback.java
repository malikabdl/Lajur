package com.serenegiant.usb;

/**
 * KONTRAK JNI — jangan ubah nama package/class/method.
 * libuvccamera-lib.so memanggil onEvent(I)V.
 */
public interface IEventCallback {
    void onEvent(int event);
}
