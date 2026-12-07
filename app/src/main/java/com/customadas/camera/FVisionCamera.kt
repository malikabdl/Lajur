package com.customadas.camera

import com.customadas.util.tr

import android.content.Context
import android.util.Log
import com.serenegiant.usb.IEventCallback
import com.customadas.util.FpsCounter
import com.huiying.cameramjpeg.UvcCamera
import com.serenegiant.usb.IFrameCallback

/**
 * Facade kamera F-Vision (Agent 2). Dua protokol, sama dengan F-Vision asli:
 *   ENDPOINT (200, dicoba dulu): UsbDevice 1902:3241 -> izin USB -> openDevice ->
 *     nativeInitEndPointCamera(fd) -> claimInterface -> callback -> startPreview(0)
 *   NOR (100, fallback): locate VSFILE -> initUvcCamera(path) -> [initUvcCmd(HWC)] ->
 *     setStateFrameCallback -> setAdasFrameCallback -> setMainRuning(true) -> startPreview(fd)
 *
 * Frame ADAS dari native = I420 1280x720 (0x151800 byte). Callback hanya
 * menyalin ke [FrameRingBuffer] (zero-allocation di sisi Java); semua
 * pemrosesan dilakukan di thread worker AdasPipeline.
 *
 * [start] melakukan I/O & JNI blocking — panggil dari thread background.
 */
class FVisionCamera(private val ring: FrameRingBuffer, private val context: Context) : FrameSource {

    enum class Status { IDLE, SEARCHING, NOT_FOUND, USB_PERMISSION, LIB_LOAD_FAILED, OPEN_FAILED, STREAMING, STOPPED }

    private val usbLink = UsbEndpointLink(context)

    /** "ENDPOINT" / "NOR" / "" — protokol yang sedang dipakai. */
    @Volatile var protocol: String = ""
        private set

    // Native melaporkan event (mis. stream putus) -> tandai untuk reconnect oleh worker.
    private val eventCallback = IEventCallback { ev ->
        Log.w(TAG, "Event kamera native: $ev — reconnect")
        status = Status.OPEN_FAILED
        message = tr("Camera event $ev (reconnect)", "Event kamera $ev (reconnect)")
    }

    @Volatile override var status: Status = Status.IDLE
        private set
    @Volatile override var devicePath: String? = null
        private set
    @Volatile override var message: String = ""
        private set

    /** FPS frame ADAS yang diterima dari kamera. */
    override val fps = FpsCounter()
    override val hasNativePreview = true

    @Volatile var droppedBadSize = 0L
        private set

    private var camera: UvcCamera? = null

    private val adasCallback = IFrameCallback { frame ->
        if (frame != null && frame.size == FrameRingBuffer.I420_1280x720) {
            ring.write(frame)
            fps.tick()
        } else {
            droppedBadSize++
        }
    }

    /** Word status kamera (byte 0..1 state frame, layout CameraStateBean F-Vision); -1 = belum ada. */
    @Volatile var stateWord = -1
        private set

    // State frame 512 byte dari native (CameraStateBean F-Vision). Hanya dicatat saat berubah.
    private val stateCallback = IFrameCallback { frame ->
        if (frame != null && frame.size >= 2) {
            val be = ((frame[0].toInt() and 0xFF) shl 8) or (frame[1].toInt() and 0xFF)
            if (be != stateWord) {
                stateWord = be
                Log.i(TAG, "State kamera: " + describeState(frame))
            }
        }
    }

    @Synchronized
    override fun start(lastKnownPath: String?): Boolean {
        if (status == Status.STREAMING) return true
        if (camera != null) stop()          // sisa sesi lama (event/putus)
        if (!com.customadas.util.VendorLibs.cameraAvailable(context)) {
            status = Status.LIB_LOAD_FAILED
            message = com.customadas.util.VendorLibs.MISSING_MSG
            return false
        }
        status = Status.SEARCHING

        val usbDev = usbLink.findDevice()
        if (usbDev != null) return startEndpoint(usbDev)

        val found = FVisionDeviceLocator.locate(lastKnownPath)
        if (found == null) {
            status = Status.NOT_FOUND
            message = tr("Camera (VSFILE) not found on the USB mount", "Kamera (VSFILE) tidak ditemukan di mount USB")
            return false
        }
        devicePath = found.previewPath

        val cam = try {
            UvcCamera.getInstance()
        } catch (t: LinkageError) {
            status = Status.LIB_LOAD_FAILED
            message = "libuvccamera-lib: ${t.message}"
            Log.e(TAG, message, t)
            return false
        }
        camera = cam
        // F-Vision App.onCreate memanggil ini SEBELUM init kamera: gerbang native callback frame ADAS (I420)
        cam.SetUploadAdasDataStatus(true)

        val fd = cam.openByPath(found.previewPath)
        if (fd <= 0) {
            status = Status.OPEN_FAILED
            message = tr("initUvcCamera failed: ${cam.fdMessage}", "initUvcCamera gagal: ${cam.fdMessage}")
            return false
        }

        // Kanal perintah (opsional; tidak wajib untuk stream ADAS)
        for (cmd in found.cmdCandidates()) {
            if (java.io.File(cmd).exists() && cam.openCmdByPath(cmd) > 0) break
        }

        cam.setStateFrameCallback(stateCallback)
        cam.setAdasFrameCallback(adasCallback)
        cam.setMainRuning(true)
        val ret = cam.startPreviewNor()
        return if (ret >= 0) {
            status = Status.STREAMING
            protocol = "NOR"
            message = tr("Streaming from ${found.previewPath}", "Streaming dari ${found.previewPath}")
            Log.i(TAG, message)
            true
        } else {
            status = Status.OPEN_FAILED
            message = tr("startPreview failed ($ret)", "startPreview gagal ($ret)")
            false
        }
    }

    private fun startEndpoint(dev: android.hardware.usb.UsbDevice): Boolean {
        if (!usbLink.hasPermission(dev)) {
            usbLink.requestPermission(dev)
            status = Status.USB_PERMISSION
            message = if (usbLink.permissionDenied) tr("Camera USB permission DENIED — unplug and replug the camera, then allow", "Izin USB kamera DITOLAK — cabut-colok kamera lalu izinkan")
            else tr("Allow camera USB access on screen (tick 'always')", "Izinkan akses USB kamera di layar (centang 'selalu')")
            return false
        }
        val cam = try {
            UvcCamera.getInstance()
        } catch (t: LinkageError) {
            status = Status.LIB_LOAD_FAILED
            message = "libuvccamera-lib: ${t.message}"
            Log.e(TAG, message, t)
            return false
        }
        camera = cam
        // F-Vision App.onCreate memanggil ini SEBELUM init kamera: gerbang native callback frame ADAS (I420)
        cam.SetUploadAdasDataStatus(true)
        val fd = usbLink.open(dev)
        if (fd <= 0) {
            status = Status.OPEN_FAILED
            message = tr("USB openDevice failed (camera used by another app? close F-Vision)", "openDevice USB gagal (kamera dipakai app lain? tutup F-Vision)")
            usbLink.close()
            return false
        }
        val handle = cam.initEndPoint(fd, eventCallback)
        if (!usbLink.claim()) {
            status = Status.OPEN_FAILED
            message = tr("claimInterface failed (handle=$handle) — camera used by another app?", "claimInterface gagal (handle=$handle) — kamera dipakai app lain?")
            stop()
            status = Status.OPEN_FAILED
            return false
        }
        cam.setStateFrameCallback(stateCallback)
        cam.setAdasFrameCallback(adasCallback)
        cam.setMainRuning(true)
        val ret = cam.startPreviewEndpoint()
        return if (ret >= 0) {
            status = Status.STREAMING
            protocol = "ENDPOINT"
            devicePath = dev.deviceName
            message = "Streaming USB endpoint ${dev.deviceName} (handle=$handle)"
            Log.i(TAG, message)
            true
        } else {
            stop()
            status = Status.OPEN_FAILED
            message = tr("startPreview endpoint failed ($ret, handle=$handle)", "startPreview endpoint gagal ($ret, handle=$handle)")
            false
        }
    }

    @Synchronized
    override fun stop() {
        val cam = camera ?: return
        try {
            cam.setMainRuning(false)
            cam.release()          // NOR: stopPreview+releaseUvcCamera; ENDPOINT: stopPreview(0)
        } catch (t: Throwable) {
            Log.w(TAG, "stop: $t")
        }
        usbLink.close()
        camera = null
        protocol = ""
        status = Status.STOPPED
    }

    companion object {
        private const val TAG = "FVisionCamera"

        /** Dekode bit status (CameraStateBean.isCam_*: mode 0x8000, rec 0x4000, play 0x1000, sd 0x200, format 0x40, plist 0x20). */
        fun describeState(f: ByteArray): String {
            val be = ((f[0].toInt() and 0xFF) shl 8) or (f[1].toInt() and 0xFF)
            val le = ((f[1].toInt() and 0xFF) shl 8) or (f[0].toInt() and 0xFF)
            fun bits(v: Int) = buildString {
                append(String.format("0x%04X", v))
                if (v and 0x8000 != 0) append(" MODE")
                if (v and 0x4000 != 0) append(" REC")
                if (v and 0x1000 != 0) append(" PLAY")
                if (v and 0x0200 != 0) append(" SD")
                if (v and 0x0040 != 0) append(" FORMAT")
                if (v and 0x0020 != 0) append(" PLIST")
            }
            val ver = if (f.size >= 40) String(f, 28, 12, Charsets.US_ASCII).trim { it <= ' ' } else ""
            val head = f.take(16).joinToString(" ") { String.format("%02X", it) }
            return "BE[${bits(be)}] LE[${bits(le)}] adas=${if (f.size > 50) f[50] else -1} ver='$ver' head=$head"
        }
    }
}
