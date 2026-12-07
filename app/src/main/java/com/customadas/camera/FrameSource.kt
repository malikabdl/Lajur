package com.customadas.camera

import com.customadas.util.FpsCounter

/**
 * Sumber frame kamera untuk [com.customadas.pipeline.AdasPipeline] (v1.9): menulis I420 1280×720 ke [FrameRingBuffer].
 * Implementasi: [FVisionCamera] (dashcam F-Vision lewat pustaka vendor) dan [Camera2Source] (kamera Android apa pun).
 * [start] / [stop] dipanggil dari thread worker pipeline.
 */
interface FrameSource {
    val status: FVisionCamera.Status
    val message: String
    val devicePath: String?
    val fps: FpsCounter
    /** true = pratinjau PiP native ([CameraPreviewView]) tersedia; hanya F-Vision. */
    val hasNativePreview: Boolean
    fun start(lastKnownPath: String?): Boolean
    fun stop()
}
