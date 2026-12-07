package com.customadas.camera

import android.content.Context
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.util.Log
import com.customadas.render.FrameRateLimiter
import com.huiying.cameramjpeg.UvcCamera
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Preview video kamera, digambar OLEH NATIVE (libuvccamera-lib) persis seperti
 * F-Vision MainActivity: initGles(1280,720) -> changeESLayout(w,h) -> drawESFrame().
 * Dipakai sebagai picture-in-picture di atas tampilan bird's-eye.
 *
 * v0.8: WHEN_DIRTY + [FrameRateLimiter] 20 fps (kamera hanya ~15 fps). Sebelumnya CONTINUOUSLY = ~60 Hz
 * drawESFrame di GPU yang juga dipakai YOLO.
 */
class CameraPreviewView(context: Context) : GLSurfaceView(context) {

    init {
        setEGLContextClientVersion(2)
        setZOrderMediaOverlay(true)
        setRenderer(PreviewRenderer())
        renderMode = RENDERMODE_WHEN_DIRTY
    }

    private val limiter = FrameRateLimiter(PREVIEW_FPS) { requestRender() }

    override fun onResume() {
        super.onResume()
        limiter.start()
    }

    override fun onPause() {
        limiter.stop()
        super.onPause()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        limiter.start()   // view dibuat dinamis (toggle KAMERA) — tidak selalu menerima onResume
    }

    override fun onDetachedFromWindow() {
        limiter.stop()
        super.onDetachedFromWindow()
    }

    companion object {
        const val PREVIEW_FPS = 20
    }

    private class PreviewRenderer : Renderer {
        private var available = true

        override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
            available = try {
                UvcCamera.getInstance().initGles(1280, 720)
                true
            } catch (t: Throwable) {
                Log.w("CameraPreview", "initGles gagal: $t")
                false
            }
        }

        override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
            if (available) {
                UvcCamera.getInstance().changeESLayout(width, height)
            } else {
                GLES20.glViewport(0, 0, width, height)
            }
        }

        override fun onDrawFrame(gl: GL10?) {
            if (available) {
                UvcCamera.getInstance().drawESFrame()
            } else {
                GLES20.glClearColor(0.05f, 0.05f, 0.08f, 1f)
                GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT)
            }
        }
    }
}
