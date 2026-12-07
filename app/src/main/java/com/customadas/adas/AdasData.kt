package com.customadas.adas

/**
 * Kontrak data ADAS (Agent 2 -> Agent 3/4), sesuai AGENTS.md §3.2.
 *
 * Ini adalah salinan IMMUTABLE yang aman dibagikan antar-thread, dikonversi
 * dari objek mentah com.adasplus.data.* (yang di-reuse/ditimpa oleh native).
 * Koordinat titik lajur & kotak mobil dalam PIKSEL frame kamera 1280x720.
 */
data class PointF(val x: Float, val y: Float)

data class LaneInfo(
    val isCredible: Int,           // 0=invalid, 1=valid
    val points: FloatArray         // [x1,y1, x2,y2, ...] pixel coordinates
) {
    val pointCount: Int get() = points.size / 2

    override fun equals(other: Any?): Boolean =
        other is LaneInfo && other.isCredible == isCredible && other.points.contentEquals(points)

    override fun hashCode(): Int = 31 * isCredible + points.contentHashCode()

    companion object {
        val EMPTY = LaneInfo(0, FloatArray(0))
    }
}

data class LdwInfo(
    val state: Int,                // 0=none, 1=left depart, 2=right depart, 3=both
    val left: LaneInfo,
    val right: LaneInfo
) {
    companion object {
        val EMPTY = LdwInfo(0, LaneInfo.EMPTY, LaneInfo.EMPTY)
    }
}

data class CarInfo(
    val distance: Float,           // meters (CarInfo.dis)
    val position: Float,           // lateral position (-1.0 left to 1.0 right), dari pusat kotak
    val speed: Float,              // CarInfo.s (relatif, satuan vendor)
    val type: Int,                 // CarInfo.state (status peringatan per mobil)
    val width: Float,              // lebar kotak (pixel)
    val height: Float,             // tinggi kotak (pixel)
    val rectLeft: Float = 0f,      // kotak di frame kamera (pixel)
    val rectTop: Float = 0f,
    val ttcSeconds: Float = 0f     // CarInfo.t
)

data class FcwInfo(
    val state: Int,                // 0=none, 1=warning, 2=critical
    val car: Array<CarInfo>
) {
    override fun equals(other: Any?): Boolean =
        other is FcwInfo && other.state == state && other.car.contentEquals(car)

    override fun hashCode(): Int = 31 * state + car.contentHashCode()

    companion object {
        val EMPTY = FcwInfo(0, emptyArray())
    }
}

data class AdasConfig(
    var isLdwEnable: Int = 1,
    var isFcwEnable: Int = 1,
    var isStopgoEnable: Int = 1,
    var isCalibCredible: Int = 0,
    var ldwMinVelocity: Int = 0,
    var fcwMinVelocity: Int = 0,
    var adasSensor: Int = 0,
    var fcwSensitivity: Int = 0,
    var ldwSensitivity: Int = 0
)

/** Hasil satu siklus ADAS (dipublikasikan ke PerceptionFusion). */
data class AdasResult(
    val ldw: LdwInfo,
    val fcw: FcwInfo,
    val verifyResult: Int,
    val processReturn: Int,
    val processTimeMs: Float,
    val timestampNs: Long
) {
    companion object {
        val EMPTY = AdasResult(LdwInfo.EMPTY, FcwInfo.EMPTY, 0, 0, 0f, 0L)
    }
}
