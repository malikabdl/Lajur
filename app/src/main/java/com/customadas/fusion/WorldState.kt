package com.customadas.fusion

import android.graphics.PointF

/**
 * Kontrak data antar Agent 2/3 (perception) → Agent 4 (renderer).
 * IMUTABEL - tidak boleh dimodifikasi setelah dibuat.
 * Dibuat oleh PerceptionFusion, dikonsumsi oleh BirdEyeRenderer.
 */
data class WorldState(
    val timestampNs: Long,                    // System.nanoTime()
    val egoSpeedKmh: Float,                   // Kecepatan ego vehicle (km/h)
    val leftLanePoints: FloatArray,           // [x1,y1, x2,y2, ...] dalam meter (bird's-eye)
    val rightLanePoints: FloatArray,          // Koordinat bird's-eye (x,y) meter
    val ldwAlertState: Int,                   // 0=Normal, 1=Left Warn, 2=Right Warn, 3=Both
    val fcwAlertState: Int,                   // 0=Safe, 1=Caution, 2=Critical
    val objects: List<FusedObject>,           // Fused YOLO + FCW distance/speed
    val ldwState: Int,                        // LDW state dari F-Vision (0=none, 1=left, 2=right)
    val fcwState: Int,                        // FCW state dari F-Vision
    val verifyResult: Int,                    // 0=invalid, 1=valid license
    val timestampEpochMs: Long                // System.currentTimeMillis()
)

data class FusedObject(
    val id: Int,                              // Unique tracking ID
    val classId: Int,                         // 0=person, 1=car, 2=truck, 3=bus, 4=motorcycle, 5=bicycle, 6=traffic_light, 7=stop_sign
    val className: String,                    // Human-readable
    val confidence: Float,                    // 0.0 - 1.0
    val bbox: BBox,                           // Camera frame coordinates (normalized 0-1)
    val position: PointF,                     // Bird's-eye position (meters, x=right, y=forward)
    val distanceM: Float,                     // Estimated distance (meters)
    val relativeSpeedKmh: Float,              // Relative speed (km/h), negative = approaching
    val source: Int,                          // 0=YOLO, 1=FCW, 2=Fused
    val isValid: Boolean                      // Valid fusion result
)

data class BBox(
    val left: Float,    // 0.0 - 1.0 (normalized)
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun centerX() = (left + right) / 2
    fun centerY() = (top + bottom) / 2
    fun width() = right - left
    fun height() = bottom - top
}