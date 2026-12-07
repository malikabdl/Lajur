package com.customadas.util

import android.util.Log
import org.opencv.calib3d.Calib3d
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint2f
import org.opencv.core.MatOfPoint3f
import org.opencv.core.Point3
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.core.TermCriteria
import org.opencv.imgproc.Imgproc
import kotlin.math.atan
import kotlin.math.hypot

/**
 * Kalibrasi intrinsik kamera dengan papan catur (OpenCV calibrateCamera) — Fase 2, langkah 1 wizard.
 *
 * Alur: cetak papan catur (default 9x6 sudut DALAM, kotak 25 mm), tempel di papan rata,
 * tunjukkan ke dashcam dari >= [MIN_VIEWS] posisi/sudut berbeda (tengah, pojok, miring),
 * tekan AMBIL tiap posisi, lalu HITUNG.
 *
 * Input = plane Y dari frame I420 (sudah grayscale, tanpa konversi). Deteksi sudut di
 * resolusi setengah (cepat), lalu cornerSubPix di resolusi penuh.
 * Model lensa: fx, fy, cx, cy + distorsi radial k1, k2 (tangensial & k3 dikunci 0,
 * sama dengan model di GroundProjector).
 *
 * BUKAN hot path: dipanggil dari coroutine Dispatchers.Default saat wizard terbuka.
 * Tidak thread-safe — panggil dari satu coroutine/thread sekaligus.
 */
class CheckerboardCalibrator(
    val cols: Int = 9,
    val rows: Int = 6,
    val squareM: Double = 0.025
) {
    data class Result(
        val fx: Double, val fy: Double, val cx: Double, val cy: Double,
        val k1: Double, val k2: Double,
        val rmsPx: Double, val views: Int,
        val hfovDeg: Double
    )

    enum class AddResult { OK, NOT_FOUND, TOO_SIMILAR, NO_FRAME, OPENCV_MISSING }

    private val imagePoints = ArrayList<Mat>()
    private var imageW = 0
    private var imageH = 0

    val viewCount: Int get() = imagePoints.size

    /** Deteksi papan catur pada frame I420 dan simpan bila valid & cukup berbeda dari sebelumnya. */
    fun addView(i420: ByteArray, w: Int, h: Int): AddResult {
        if (!ensureOpenCv()) return AddResult.OPENCV_MISSING
        val gray = Mat(h, w, CvType.CV_8UC1)
        val small = Mat()
        val corners = MatOfPoint2f()
        try {
            gray.put(0, 0, i420, 0, w * h)
            Imgproc.resize(gray, small, Size(w / 2.0, h / 2.0), 0.0, 0.0, Imgproc.INTER_AREA)
            val found = Calib3d.findChessboardCorners(
                small, Size(cols.toDouble(), rows.toDouble()), corners,
                Calib3d.CALIB_CB_ADAPTIVE_THRESH or Calib3d.CALIB_CB_NORMALIZE_IMAGE or Calib3d.CALIB_CB_FAST_CHECK
            )
            if (!found) return AddResult.NOT_FOUND
            Core.multiply(corners, Scalar(2.0, 2.0), corners)
            Imgproc.cornerSubPix(
                gray, corners, Size(11.0, 11.0), Size(-1.0, -1.0),
                TermCriteria(TermCriteria.EPS + TermCriteria.COUNT, 40, 0.01)
            )
            if (imagePoints.any { meanDisplacement(it, corners) < MIN_DISPLACEMENT_PX }) {
                return AddResult.TOO_SIMILAR
            }
            if (imageW != w || imageH != h) {
                clear()
                imageW = w
                imageH = h
            }
            imagePoints.add(corners.clone())
            return AddResult.OK
        } finally {
            gray.release()
            small.release()
            corners.release()
        }
    }

    /** Jalankan calibrateCamera. @return null bila view kurang / OpenCV tidak ada. */
    fun calibrate(): Result? {
        if (!ensureOpenCv() || imagePoints.size < MIN_VIEWS) return null
        val objTemplate = objectGrid()
        val objectPoints = List(imagePoints.size) { objTemplate }
        val k = Mat.eye(3, 3, CvType.CV_64F)
        val dist = Mat.zeros(5, 1, CvType.CV_64F)
        val rvecs = ArrayList<Mat>()
        val tvecs = ArrayList<Mat>()
        try {
            val rms = Calib3d.calibrateCamera(
                objectPoints, imagePoints, Size(imageW.toDouble(), imageH.toDouble()),
                k, dist, rvecs, tvecs,
                Calib3d.CALIB_ZERO_TANGENT_DIST or Calib3d.CALIB_FIX_K3
            )
            val fx = k.get(0, 0)[0]
            val r = Result(
                fx = fx, fy = k.get(1, 1)[0], cx = k.get(0, 2)[0], cy = k.get(1, 2)[0],
                k1 = dist.get(0, 0)[0], k2 = dist.get(1, 0)[0],
                rmsPx = rms, views = imagePoints.size,
                hfovDeg = hfovFromFocal(fx, imageW)
            )
            Log.i(TAG, "Kalibrasi: $r")
            return r
        } finally {
            objTemplate.release()
            k.release()
            dist.release()
            rvecs.forEach { it.release() }
            tvecs.forEach { it.release() }
        }
    }

    fun clear() {
        imagePoints.forEach { it.release() }
        imagePoints.clear()
    }

    private fun objectGrid(): MatOfPoint3f {
        val pts = ArrayList<Point3>(cols * rows)
        for (r in 0 until rows) for (c in 0 until cols) pts.add(Point3(c * squareM, r * squareM, 0.0))
        return MatOfPoint3f().apply { fromList(pts) }
    }

    private fun meanDisplacement(a: Mat, b: Mat): Double {
        val n = minOf(a.rows(), b.rows())
        if (n == 0) return Double.MAX_VALUE
        val pa = FloatArray(n * 2)
        val pb = FloatArray(n * 2)
        a.get(0, 0, pa)
        b.get(0, 0, pb)
        var sum = 0.0
        for (i in 0 until n) sum += hypot((pa[2 * i] - pb[2 * i]).toDouble(), (pa[2 * i + 1] - pb[2 * i + 1]).toDouble())
        return sum / n
    }

    companion object {
        private const val TAG = "Checkerboard"
        const val MIN_VIEWS = 8
        /** View baru harus bergeser rata-rata >= ini (px) dari semua view lama. */
        const val MIN_DISPLACEMENT_PX = 25.0
        /** RMS di atas ini = kalibrasi meragukan (papan tidak rata / blur). */
        const val GOOD_RMS_PX = 1.0

        /** HFOV (derajat) dari focal length piksel. */
        fun hfovFromFocal(fx: Double, width: Int): Double =
            Math.toDegrees(2.0 * atan(width / (2.0 * fx)))

        @Volatile private var openCvLoaded: Boolean? = null

        fun ensureOpenCv(): Boolean {
            openCvLoaded?.let { return it }
            val ok = try {
                System.loadLibrary("opencv_java4")
                true
            } catch (t: Throwable) {
                Log.e(TAG, "OpenCV gagal dimuat: $t")
                false
            }
            openCvLoaded = ok
            return ok
        }
    }
}
