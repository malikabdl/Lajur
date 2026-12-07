package com.customadas.yolo

data class Detection(
    val classId: Int,              // 0-7 (COCO subset for road)
    val className: String,
    val confidence: Float,
    val bbox: BBox,                // normalized 0-1
    val distanceM: Float = -1f,    // -1 = not estimated
    val relativeSpeedKmh: Float = 0f
)

data class BBox(
    val left: Float,   // 0-1
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    fun centerX() = (left + right) / 2
    fun centerY() = (top + bottom) / 2
    fun width() = right - left
    fun height() = bottom - top
}