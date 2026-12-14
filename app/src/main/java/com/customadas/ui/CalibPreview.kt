package com.customadas.ui

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Typeface
import androidx.compose.foundation.background
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.customadas.camera.FrameRingBuffer
import com.customadas.util.CalibOverlay
import com.customadas.util.Calibration
import com.customadas.util.DistanceEstimator
import com.customadas.util.GroundFit
import com.customadas.util.GroundProjector
import com.customadas.util.tr
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

/**
 * v1.10: pratinjau dashcam di langkah kalibrasi — gambar kamera ±5 fps dengan garis dari kalibrasi DRAFT:
 * horizon (kuning, bisa ditarik), garis jarak 5/10/15/20/30 m + tepi lajur (hijau), objek acuan (biru muda)
 * dengan jarak menurut draft. Menggeser slider langsung terlihat sebelum Simpan.
 * Hanya jalan saat Pengaturan terbuka di grup Kalibrasi (bukan hot path); buffer dialokasikan sekali.
 */
@Composable
fun CalibPreview(
    ring: FrameRingBuffer?,
    draft: Calibration,
    target: GroundFit.Target?,
    /** Geser vertikal di gambar → perubahan horizonY (pecahan tinggi). null = tidak bisa ditarik. */
    onHorizonDrag: ((Float) -> Unit)?,
    modifier: Modifier = Modifier
) {
    val fw = draft.frameWidth
    val fh = draft.frameHeight
    val tw = fw / 2
    val th = fh / 2
    var frame by remember { mutableStateOf<ImageBitmap?>(null) }

    if (ring != null) {
        LaunchedEffect(ring, fw, fh) {
            val buf = ByteArray(fw * fh * 3 / 2)
            val px = IntArray(tw * th)
            val bmps = arrayOf(Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888), Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888))
            var which = 0
            var last = 0L
            while (isActive) {
                val seq = ring.latestSequence()
                if (seq > 0L && seq != last) {
                    val bmp = bmps[which]
                    val ok = withContext(Dispatchers.Default) {
                        if (ring.copyLatest(buf) < 0) false else {
                            CalibOverlay.i420ToArgbHalf(buf, fw, fh, px)
                            bmp.setPixels(px, 0, tw, 0, 0, tw, th)
                            true
                        }
                    }
                    if (ok) { frame = bmp.asImageBitmap(); which = 1 - which; last = seq }
                }
                delay(200)
            }
        }
    }

    val lines = remember(draft) { CalibOverlay.lines(draft) }
    val targetDist = remember(draft, target) {
        target?.let {
            DistanceEstimator(GroundProjector()).apply { configure(draft) }.estimate(it.classId, it.left, it.top, it.right, it.bottom)
        } ?: -1f
    }
    val drag by rememberUpdatedState(onHorizonDrag)
    val paint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; setShadowLayer(4f, 0f, 1f, android.graphics.Color.BLACK) }
    }
    val noCam = tr("Dashcam is not sending images (camera off / DEMO)", "Dashcam belum mengirim gambar (kamera mati / DEMO)")
    val hoodLabel = tr("hood", "kap")
    val horizonLabel = if (onHorizonDrag != null) tr("horizon — drag", "horizon — tarik") else "horizon"

    Box(
        modifier.widthIn(max = 760.dp).fillMaxWidth().aspectRatio(fw.toFloat() / fh)
            .clip(RoundedCornerShape(16.dp)).background(Color(0xFF101010))
            .pointerInput(Unit) {
                detectVerticalDragGestures { change, dy ->
                    val d = drag ?: return@detectVerticalDragGestures
                    change.consume()
                    d(dy / size.height)
                }
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val img = frame
            if (img != null) drawImage(img, srcOffset = IntOffset.Zero, srcSize = IntSize(img.width, img.height),
                dstSize = IntSize(size.width.toInt(), size.height.toInt()))
            else text(noCam, size.width / 2f, size.height / 2f, 0xFFBBBBBB.toInt(), 15.dp.toPx(), paint, center = true)
            drawOverlay(lines, target, targetDist, paint, horizonLabel, draft.hoodY, hoodLabel)
        }
    }
}

private val YELLOW = Color(0xFFFFD43B)
private val GREEN = Color(0xFF4CD964)
private val CYAN = Color(0xFF3BD5FF)
private val ORANGE = Color(0xFFFF9F43)

private fun DrawScope.drawOverlay(l: CalibOverlay.Lines, target: GroundFit.Target?, dist: Float, paint: Paint, horizonLabel: String, hoodY: Float, hoodLabel: String) {
    val w = size.width
    val h = size.height
    val sw = 2.dp.toPx()
    val fs = 13.dp.toPx()

    // tepi lajur ego (polyline; NaN = tak terlihat)
    for (edge in arrayOf(l.laneL, l.laneR)) {
        var px = Float.NaN; var py = Float.NaN
        var i = 0
        while (i < edge.size) {
            val x = edge[i] * w; val y = edge[i + 1] * h
            if (!px.isNaN() && !x.isNaN()) drawLine(GREEN, Offset(px, py), Offset(x, y), sw)
            px = x; py = y
            i += 2
        }
    }
    // garis jarak
    for (i in l.rungY.indices) {
        val y = l.rungY[i]; val xl = l.rungXL[i]; val xr = l.rungXR[i]
        if (y.isNaN() || xl.isNaN() || xr.isNaN() || y > 1f) continue
        drawLine(GREEN.copy(alpha = 0.9f), Offset(xl * w, y * h), Offset(xr * w, y * h), sw)
        text("${CalibOverlay.RUNG_M[i].toInt()} m", xr * w + 6.dp.toPx(), y * h + fs * 0.35f, 0xFF4CD964.toInt(), fs, paint)
    }
    // horizon
    if (!l.horizonY.isNaN() && l.horizonY in 0f..1f) {
        val y = l.horizonY * h
        drawLine(YELLOW, Offset(0f, y), Offset(w, y), sw, pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
        text(horizonLabel, 8.dp.toPx(), y - 6.dp.toPx(), 0xFFFFD43B.toInt(), fs, paint)
    }
    // v1.21: garis kap — deteksi di bawahnya dianggap kap/dasbor sendiri
    if (hoodY < 1f) {
        val y = hoodY * h
        drawLine(ORANGE, Offset(0f, y), Offset(w, y), sw, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f)))
        text(hoodLabel, 8.dp.toPx(), y - 6.dp.toPx(), 0xFFFF9F43.toInt(), fs, paint)
    }
    // objek acuan + jarak menurut draft
    if (target != null) {
        val l0 = target.left * w; val t0 = target.top * h
        drawRect(CYAN, Offset(l0, t0), androidx.compose.ui.geometry.Size((target.right - target.left) * w, (target.bottom - target.top) * h), style = Stroke(sw))
        if (dist > 0f) text(String.format(java.util.Locale.US, "%.1f m", dist), l0, t0 - 6.dp.toPx(), 0xFF3BD5FF.toInt(), fs * 1.25f, paint)
    }
}

private fun DrawScope.text(s: String, x: Float, y: Float, color: Int, sizePx: Float, paint: Paint, center: Boolean = false) {
    paint.color = color
    paint.textSize = sizePx
    paint.textAlign = if (center) Paint.Align.CENTER else Paint.Align.LEFT
    drawContext.canvas.nativeCanvas.drawText(s, x, y, paint)
}
