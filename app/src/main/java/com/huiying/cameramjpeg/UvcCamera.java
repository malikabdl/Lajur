package com.huiying.cameramjpeg;

import android.util.Log;
import android.view.Surface;

import com.serenegiant.usb.IEventCallback;
import com.serenegiant.usb.IFrameCallback;

/**
 * Shim JNI untuk libuvccamera-lib.so (kamera F-Vision / Huiying).
 *
 * KONTRAK JNI — TIDAK BOLEH diubah:
 *   - package  : com.huiying.cameramjpeg
 *   - class    : UvcCamera
 *   - semua deklarasi {@code native} di bawah (nama + descriptor)
 *   - static method {@code onFrameData([B)V} (dipanggil balik dari native)
 * Semua signature diverifikasi terhadap simbol ekspor .so dan smali F-Vision
 * oleh scripts/verify_jni_contract.py.
 *
 * Dua protokol (sama dengan F-Vision, lihat AGENTS.md §10.2):
 *   NOR (100)      : video lewat FILE "VSFILE" di mount USB-storage (FVisionDeviceLocator).
 *   ENDPOINT (200) : perangkat USB 1902:3241 dibuka lewat UsbManager, fd koneksi diberikan ke
 *                    nativeInitEndPointCamera(fd); native membaca bulk-endpoint sendiri.
 *                    Dipakai head unit yang TIDAK me-mount kamera sebagai storage (mis. TS10s).
 *
 * Kelas ini sengaja "tipis": logika ada di com.customadas.camera.FVisionCamera.
 */
public final class UvcCamera {

    private static final String TAG = "UvcCamera";

    public static final int USB_PROTOCOL_NOR = 100;       // 0x64
    public static final int USB_PROTOCOL_ENDPOINT = 200;  // 0xc8

    static {
        System.loadLibrary("uvccamera-lib");
    }

    private static volatile UvcCamera sInstance;
    private static volatile IFrameCallback mFrameCallback;
    private static volatile IFrameCallback mStateFrameCallback;

    private int nativeFd = 0;
    private int nativeCmdFd = 0;
    private String devpath = null;
    private String fdMessage = "";
    private boolean isInit = false;
    private boolean isPreviewing = false;
    private boolean endpointMode = false;
    private long endpointHandle = 0;

    private UvcCamera() {
    }

    public static UvcCamera getInstance() {
        if (sInstance == null) {
            synchronized (UvcCamera.class) {
                if (sInstance == null) {
                    sInstance = new UvcCamera();
                }
            }
        }
        return sInstance;
    }

    // ------------------------------------------------------------------
    // Dipanggil balik dari native (jangan ubah nama/descriptor)
    // ------------------------------------------------------------------
    public static void onFrameData(byte[] data) {
        IFrameCallback cb = mFrameCallback;
        if (data != null && cb != null) {
            cb.onFrame(data);
        }
    }

    // ------------------------------------------------------------------
    // API Java untuk facade Kotlin
    // ------------------------------------------------------------------

    /**
     * Buka file video kamera (VSFILE). Format balikan native: "<fd>_<pesan>".
     * @return fd (>0 berarti sukses)
     */
    public synchronized int openByPath(String path) {
        if (isInit) {
            return nativeFd;
        }
        devpath = path;
        String result = initUvcCamera(path);
        nativeFd = parseFd(result);
        fdMessage = parseMessage(result);
        isInit = nativeFd > 0;
        Log.i(TAG, "initUvcCamera(" + path + ") -> " + result);
        return nativeFd;
    }

    /** Buka file perintah kamera (HWC). Opsional — tidak wajib untuk preview. */
    public synchronized int openCmdByPath(String cmdPath) {
        String result = initUvcCmd(cmdPath);
        nativeCmdFd = parseFd(result);
        Log.i(TAG, "initUvcCmd(" + cmdPath + ") -> " + result);
        return nativeCmdFd;
    }

    public synchronized int startPreviewNor() {
        int ret = startPreview(nativeFd);
        isPreviewing = ret >= 0;
        return ret;
    }

    public synchronized int stopPreviewNor() {
        isPreviewing = false;
        // Sama seperti F-Vision: untuk protokol NOR pakai nativeFd, dan hanya jika > 0
        return nativeFd > 0 ? stopPreview(nativeFd) : -1;
    }

    /**
     * Protokol ENDPOINT: sama dengan UvcCamera.initUvccamera(int) F-Vision —
     * pasang event-callback lalu nativeInitEndPointCamera(fd koneksi USB).
     * @return handle native (0 = gagal; F-Vision tetap melanjutkan, jadi hanya dicatat)
     */
    public synchronized long initEndPoint(int usbFd, IEventCallback eventCallback) {
        if (eventCallback != null) {
            nativeEventCallback(eventCallback);
        }
        endpointHandle = nativeInitEndPointCamera(usbFd);
        endpointMode = true;
        nativeFd = 1;        // F-Vision: nativeFd = 1 setelah claimInterface sukses
        nativeCmdFd = 1;
        isInit = true;
        devpath = "usb-endpoint";
        fdMessage = "endpoint handle " + endpointHandle;
        Log.i(TAG, "nativeInitEndPointCamera(" + usbFd + ") -> " + endpointHandle);
        return endpointHandle;
    }

    /** F-Vision startPreview() endpoint: stopPreview(0) -> jeda 500 ms -> startPreview(0). */
    public synchronized int startPreviewEndpoint() {
        stopPreview(0);
        try {
            Thread.sleep(500);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
        int ret = startPreview(0);
        isPreviewing = ret >= 0;
        Log.i(TAG, "startPreview(0) endpoint -> " + ret);
        return ret;
    }

    public boolean isEndpointMode() {
        return endpointMode;
    }

    public synchronized void release() {
        if (endpointMode) {
            // F-Vision releaseUvccamera() protokol 200: stopPreview(0) lalu tutup port USB (oleh pemanggil)
            stopPreview(0);
            isPreviewing = false;
            endpointMode = false;
            endpointHandle = 0;
        } else {
            if (isPreviewing) {
                stopPreviewNor();
            }
            if (isInit) {
                releaseUvcCamera(nativeFd);
            }
        }
        isInit = false;
        nativeFd = 0;
        nativeCmdFd = 0;
    }

    public void setFrameCallback(IFrameCallback callback) {
        mFrameCallback = callback;
        nativeFrameCallback(callback);
    }

    /** Callback frame ADAS: I420 1280x720 (0x151800 byte), format=2 untuk AdasLib. */
    public void setAdasFrameCallback(IFrameCallback callback) {
        if (callback != null) {
            nativeAdasFrameCallback(callback);
        }
    }

    public void setStateFrameCallback(IFrameCallback callback) {
        mStateFrameCallback = callback;
        nativeStateFrameCallback(callback);
    }

    public void setEventCallback(IEventCallback callback) {
        nativeEventCallback(callback);
    }

    public void setMainRuning(boolean running) {
        nativeSetMainRuning(running);
    }

    public int sendCmd(int reqType, int req, int v1, int v2, int v3, byte[] data) {
        return nativeSendCmd(nativeCmdFd, reqType, req, v1, v2, v3, data);
    }

    public boolean isInit() {
        return isInit;
    }

    public boolean isPreviewing() {
        return isPreviewing;
    }

    public String getDevpath() {
        return devpath;
    }

    public String getFdMessage() {
        return fdMessage;
    }

    static int parseFd(String result) {
        if (result == null) return -1;
        int idx = result.indexOf('_');
        String head = idx >= 0 ? result.substring(0, idx) : result;
        try {
            return Integer.parseInt(head.trim());
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    static String parseMessage(String result) {
        if (result == null) return "null";
        int idx = result.indexOf('_');
        return idx >= 0 ? result.substring(idx + 1) : "";
    }

    // ------------------------------------------------------------------
    // Deklarasi native — HARUS identik dengan smali F-Vision
    // ------------------------------------------------------------------
    private native String initUvcCamera(String devPath);
    private native String initUvcCmd(String cmdPath);
    private native int initUvcFile(String filePath);
    private native void nativeAdasFrameCallback(IFrameCallback callback);
    private native boolean nativeDownloadFile(String src, String dst, ProgressCallback callback);
    private native void nativeEventCallback(IEventCallback callback);
    private native void nativeFrameCallback(IFrameCallback callback);
    private native int nativeGetFile(int fd, byte[] buf, int len);
    private native int nativeGetFileCount(int fd, byte[] buf);
    private native long nativeInitEndPointCamera(int fd);
    private native int nativeSendCmd(int fd, int reqType, int req, int v1, int v2, int v3, byte[] data);
    private native void nativeSetFrameCallback(int type, IFrameCallback callback);
    private native void nativeSetMainRuning(boolean running);
    private native void nativeStartAdas(byte[] data);
    private native void nativeStateFrameCallback(IFrameCallback callback);
    private native boolean nativeTakesnoshot(String path);
    private native int releaseUvcCamera(int fd);
    private native int setPx3(boolean isPx3);
    private native int startPreview(int fd);
    private native int stopPreview(int fd);

    public native boolean GetLibDispStatus();
    public native int GetStatus();
    public native boolean GetUploadAdasDataStatus();
    public native void SetLibDispStatus(boolean status);
    public native void SetUploadAdasDataStatus(boolean status);
    public native void changeESLayout(int width, int height);
    public native int drawESFrame();
    public native int getLanePara(int index, byte[] out);
    public native int getLanePos(byte[] out);
    public native void initGles(int width, int height);
    public native void nativeClose(long handler, int fd);
    public native int nativeReset(long handler);
    public native void setDisplaySurface(Surface surface);
    public native int setLanePara(int a, int b, int c, float d, int e, int f, int g, int h, int i);
    public native int setLanePos(int a, int b);
}
