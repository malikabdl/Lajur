package com.customadas.camera

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import android.util.Log

/**
 * Koneksi USB-host ke dashcam F-Vision untuk protokol ENDPOINT (200).
 *
 * Port dari com.serenegiant.usb.USBUtil + UvcCamera.initEndPoint() F-Vision:
 *  - cari UsbDevice vendor 0x1902 produk 0x3241/0x3333
 *  - tanpa izin -> UsbManager.requestPermission (dialog di head unit, sekali; pilih "selalu"
 *    lewat dialog USB_DEVICE_ATTACHED agar permanen)
 *  - openDevice -> interface 0 -> fd untuk nativeInitEndPointCamera
 *  - setelah init native: releaseInterface + claimInterface(force) seperti F-Vision
 */
class UsbEndpointLink(context: Context) {

    private val ctx = context.applicationContext
    private val usb = ctx.getSystemService(Context.USB_SERVICE) as UsbManager?
    private var connection: UsbDeviceConnection? = null
    private var iface: UsbInterface? = null
    @Volatile private var lastRequestMs = 0L
    @Volatile var permissionDenied = false
        private set

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            if (intent.action == ACTION_PERMISSION) {
                val ok = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                permissionDenied = !ok
                Log.i(TAG, "Izin USB kamera: ${if (ok) "DIBERIKAN" else "DITOLAK"}")
            }
        }
    }

    init {
        ctx.registerReceiver(receiver, IntentFilter(ACTION_PERMISSION))
    }

    fun findDevice(): UsbDevice? =
        usb?.deviceList?.values?.firstOrNull { it.vendorId == VENDOR_ID && it.productId in PRODUCT_IDS }

    fun hasPermission(dev: UsbDevice): Boolean = usb?.hasPermission(dev) == true

    /** Minta izin (dibatasi 1x per 10 s agar dialog tidak menumpuk). */
    fun requestPermission(dev: UsbDevice) {
        val now = System.currentTimeMillis()
        if (now - lastRequestMs < 10_000) return
        lastRequestMs = now
        val pi = PendingIntent.getBroadcast(ctx, 0, Intent(ACTION_PERMISSION).setPackage(ctx.packageName), 0)
        usb?.requestPermission(dev, pi)
        Log.i(TAG, "Minta izin USB untuk ${dev.deviceName}")
    }

    /** Buka perangkat; @return fd koneksi (>0) atau -1. */
    fun open(dev: UsbDevice): Int {
        close()
        if (dev.interfaceCount == 0) return -1
        val itf = dev.getInterface(0)
        val conn = usb?.openDevice(dev) ?: return -1
        connection = conn
        iface = itf
        for (i in 0 until itf.endpointCount) {
            val ep = itf.getEndpoint(i)
            Log.d(TAG, "endpoint ${if (ep.direction == 128) "IN" else "OUT"} addr=${ep.address}")
        }
        return conn.fileDescriptor
    }

    /** Langkah F-Vision setelah nativeInitEndPointCamera: releaseInterface lalu claimInterface(force). */
    fun claim(): Boolean {
        val conn = connection ?: return false
        val itf = iface ?: return false
        val rel = conn.releaseInterface(itf)
        val ok = conn.claimInterface(itf, true)
        Log.i(TAG, "releaseInterface=$rel claimInterface=$ok")
        return ok
    }

    fun close() {
        val conn = connection ?: return
        try {
            iface?.let { conn.releaseInterface(it) }
            conn.close()
        } catch (t: Throwable) {
            Log.w(TAG, "close: $t")
        }
        connection = null
        iface = null
    }

    companion object {
        private const val TAG = "UsbEndpointLink"
        const val VENDOR_ID = 0x1902
        val PRODUCT_IDS = intArrayOf(0x3241, 0x3333)
        const val ACTION_PERMISSION = "com.customadas.USB_PERMISSION"
    }
}
