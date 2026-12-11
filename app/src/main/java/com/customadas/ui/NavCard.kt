package com.customadas.ui

import com.customadas.util.I18n
import com.customadas.util.tr

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.Dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.customadas.nav.Maneuver
import com.customadas.nav.NavSource
import com.customadas.nav.NavState
import com.customadas.nav.NextStep
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Kartu belokan berikutnya.
 * - v1.3: panah + jarak besar (angka tabular) + nama jalan ringkas + sub-judul instruksi ([NavText]). Panah = ikon
 *   notifikasi Google Maps/Waze (diwarnai) atau digambar sendiri per tipe belokan.
 * - v1.4 (F2): kartu kaca NETRAL; berubah biru hanya saat belokan < 100 m (warna = perhatian).
 * - v1.4 (F3): baris "lalu ↱ <jalan> · 400 m" untuk langkah sesudahnya (rute OSM, ≤ 3 km), tidak di mode kartu.
 * Lebar dibatasi [maxWidth] supaya tidak menimpa angka kecepatan ([NavCardLayout]).
 */
@Composable
fun NavCard(nav: NavState, pal: HudPalette, modifier: Modifier = Modifier, mini: Boolean = false, maxWidth: Dp = 400.dp,
            /** v1.5 (G1): ketuk kartu → daftar belokan; null = tidak bisa diketuk. */
            onClick: (() -> Unit)? = null) {
    val near = !nav.distToManeuverM.isNaN() && nav.distToManeuverM < 100f && !nav.arrived
    val shape = RoundedCornerShape(if (mini) 16.dp else 20.dp)
    // v1.12 (P0-1): belokan < 100 m → kartu berubah biru & panah berdenyut tanpa membesar 1,05× (cegah tabrakan FCW)
    val pulse = remember { Animatable(1f) }
    LaunchedEffect(near) {
        if (near) { pulse.animateTo(1.25f, tween(160)); pulse.animateTo(1f, spring(dampingRatio = 0.4f)) }
    }
    val bg by animateColorAsState(if (near) pal.navCardNear else pal.card, tween(300), label = "navBg")
    val fg by animateColorAsState(if (near) Color.White else pal.text, tween(300), label = "navFg")
    val sub by animateColorAsState(if (near) Color(0xD9E1EBFF) else pal.dim, tween(300), label = "navSub")
    val maxW = if (mini) 260.dp else maxWidth.coerceAtLeast(NavCardLayout.MIN_W.dp)
    Column(
        modifier
            .widthIn(min = if (mini) 160.dp else NavCardLayout.MIN_W.dp, max = maxW)
            .width(IntrinsicSize.Max)
            .then(if (onClick != null && !mini) Modifier.pressable(onClick = onClick) else Modifier)
            .shadow(if (near) 10.dp else 6.dp, shape, ambientColor = Color(0x55000000), spotColor = Color(0x66000000))
            .clip(shape)
            .background(pal.card)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .background(bg)
                .padding(horizontal = if (mini) 10.dp else 16.dp, vertical = if (mini) 6.dp else 12.dp)
        ) {
            // v1.3.1: langkah berganti → isi lama bergeser keluar, yang baru masuk
            AnimatedContent(
                targetState = nav,
                contentKey = { it.maneuver.name + "|" + it.instruction },
                transitionSpec = {
                    (slideInHorizontally(tween(260)) { it / 3 } + fadeIn(tween(260))) togetherWith
                        (slideOutHorizontally(tween(180)) { -it / 3 } + fadeOut(tween(180))) using SizeTransform(clip = false)
                },
                label = "navStep"
            ) { n -> NavCardContent(n, mini, pulse.value, fg, sub) }
        }
        val then = nav.then
        if (!mini && then != null && !nav.arrived) {
            if (!near) Box(Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(1.dp).background(pal.cardBorder))
            ThenRow(then, pal)
        }
    }
}

/**
 * v1.5 (G1, pola Figma "directions"): daftar belokan berikutnya — baris aktif disorot aksen, lainnya redup;
 * kaki = Akhiri + "tiba HH.mm · sisa · menit". Ketuk judul / ⌃ untuk menutup. Tanpa gulir (maks 5 baris).
 */
@Composable
fun StepList(nav: NavState, pal: HudPalette, onClose: () -> Unit, onStop: () -> Unit, modifier: Modifier = Modifier,
             maxWidth: Dp = 400.dp, day: Boolean = true) {
    val shape = RoundedCornerShape(20.dp)
    Column(
        modifier
            .widthIn(min = 300.dp, max = maxWidth.coerceAtLeast(NavCardLayout.MIN_W.dp))
            .width(IntrinsicSize.Max)
            .shadow(10.dp, shape, ambientColor = Color(0x55000000), spotColor = Color(0x66000000))
            .clip(shape)
            .background(pal.card)
    ) {
        Row(
            Modifier.fillMaxWidth().height(52.dp).pressable(onClick = onClose).padding(horizontal = 20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(tr("Next turns", "Belokan berikutnya"), color = pal.dim, fontSize = HudType.Caption, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f))
            Canvas(Modifier.size(18.dp)) {
                val w = size.width; val h = size.height
                drawPath(Path().apply { moveTo(0f, h * 0.7f); lineTo(w / 2f, h * 0.25f); lineTo(w, h * 0.7f) }, pal.dim,
                    style = Stroke(width = w * 0.14f, cap = StrokeCap.Round, join = StrokeJoin.Round))
            }
        }
        nav.upcoming.forEachIndexed { i, s ->
            val active = i == 0
            Row(
                Modifier
                    .padding(horizontal = 8.dp)
                    .fillMaxWidth()
                    .background(if (active) pal.accent.copy(alpha = 0.16f) else Color.Transparent, RoundedCornerShape(14.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Canvas(Modifier.size(36.dp)) { drawManeuver(s.maneuver, if (active) pal.accent else pal.dim) }
                Column(Modifier.padding(start = 16.dp)) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(formatDistance(s.distM), color = if (active) pal.text else pal.dim, fontSize = HudType.Title,
                            fontWeight = FontWeight.Bold, style = HudNumberStyle)
                        Text(s.title, color = if (active) pal.text else pal.dim, fontSize = HudType.Body,
                            fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(start = 10.dp))
                    }
                    if (s.subtitle.isNotEmpty()) Text(s.subtitle, color = pal.dim, fontSize = HudType.Caption,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        Box(Modifier.padding(horizontal = 14.dp, vertical = 6.dp).fillMaxWidth().height(1.dp).background(pal.cardBorder))
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 20.dp, top = 4.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            EndNavPill(onStop, day = day)
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.End) {
                if (nav.etaEpochMs > 0L) Text(tr("arrive ${formatEta(nav.etaEpochMs)}", "tiba ${formatEta(nav.etaEpochMs)}"), color = pal.text, fontSize = HudType.Body,
                    fontWeight = FontWeight.Bold, style = HudNumberStyle)
                val min = if (nav.etaEpochMs > 0L) ((nav.etaEpochMs - System.currentTimeMillis()) / 60_000L).coerceAtLeast(0L) else -1L
                Text(formatDistance(nav.remainingM) + if (min >= 0) tr(" · $min min", " · $min mnt") else "", color = pal.dim, fontSize = HudType.Caption)
            }
        }
    }
}

/** v1.4 (F3): "lalu ↱ Jl. Medan Merdeka Barat      400 m" — sejajar dengan kolom teks kartu di atasnya. */
@Composable
private fun ThenRow(then: NextStep, pal: HudPalette) {
    Row(
        Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 9.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(Modifier.width(56.dp), contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(26.dp)) { drawManeuver(then.maneuver, pal.dim) }
        }
        Text(tr("then", "lalu"), color = pal.dim, fontSize = HudType.Caption, modifier = Modifier.padding(start = 14.dp, end = 6.dp))
        Text(then.title, color = pal.text, fontSize = HudType.Body, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(formatDistance(then.afterM), color = pal.dim, fontSize = HudType.Body, style = HudNumberStyle,
            modifier = Modifier.padding(start = 10.dp))
    }
}

@Composable
private fun NavCardContent(nav: NavState, mini: Boolean, arrowScale: Float, fg: Color, dim: Color) {
    val title = NavText.title(nav.instruction, nav.roadName)
    val src = when (nav.source) { NavSource.GMAPS -> "Google Maps"; NavSource.WAZE -> "Waze"; NavSource.OSM -> "" }
    val extra = when {
        nav.status.isNotEmpty() -> nav.status
        nav.diverged -> tr("route differs from the OSM line", "rute berbeda dari garis OSM")
        else -> ""
    }
    val sub = listOf(NavText.subtitle(nav.instruction, nav.roadName), extra, src).filter { it.isNotEmpty() }.joinToString(" · ")
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (mini) 8.dp else 14.dp)) {
        val iconSize = if (mini) 36.dp else 56.dp
        val iconMod = Modifier.size(iconSize).graphicsLayer { scaleX = arrowScale; scaleY = arrowScale }
        val icon = nav.icon
        if (icon != null) {
            val img = remember(icon) { icon.asImageBitmap() }
            Image(img, contentDescription = null, modifier = iconMod, colorFilter = ColorFilter.tint(fg, BlendMode.SrcIn))
        } else {
            Canvas(iconMod) { drawManeuver(nav.maneuver, fg) }
        }
        Column {
            Text(formatDistance(nav.distToManeuverM, nav.arrived), color = fg, fontSize = if (mini) HudType.H4 else HudType.H2,
                fontWeight = FontWeight.Bold, lineHeight = if (mini) HudType.H4 else HudType.H2, style = HudNumberStyle)
            Text(title, color = fg, fontSize = if (mini) HudType.Caption else HudType.Title, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            // Tanpa `return@Column`: return awal di lambda composable inline merusak stack grup Compose saat `mini`
            // berubah ketika recompose (crash TS10s v1.2.1 saat pindah kartu ↔ layar penuh).
            if (!mini && sub.isNotEmpty()) {
                Text(sub, color = dim, fontSize = HudType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(top = 1.dp))
            }
        }
    }
}

/** v1.4 / v1.12 (P0-1): lebar maksimum kartu belokan layar penuh (murni, dijaga NavCardLayoutTest). */
object NavCardLayout {
    const val MAX_W = 320f
    const val MIN_W = 240f
    /** setengah koridor tengah (kecepatan 84 sp + banner FCW) supaya NavCard tidak bertabrakan dengan REM!/JAGA JARAK */
    const val SPEED_HALF = 110f
    const val START_PAD = 16f

    /** [areaW] = lebar area 3D (dp). Kartu berakhir sebelum koridor kecepatan & banner FCW di tengah area. */
    fun maxWidthDp(areaW: Float): Float = (areaW / 2f - SPEED_HALF - START_PAD).coerceIn(MIN_W, MAX_W)
}

/** "350 m", "1,2 km", tr("Arrived", "Tiba"). */
fun formatDistance(m: Float, arrived: Boolean = false): String = when {
    arrived -> tr("Arrived", "Tiba")
    m.isNaN() -> "–"
    m < 1000f -> "${((m / 10f).roundToInt() * 10).coerceAtLeast(0)} m"
    else -> String.format(I18n.locale, "%.1f km", m / 1000f)
}

/** Jam tiba "10.45". */
fun formatEta(epochMs: Long): String =
    if (epochMs <= 0L) "–" else SimpleDateFormat(I18n.clockPattern, I18n.locale).format(Date(epochMs))

private fun DrawScope.drawManeuver(m: Maneuver, color: Color) {
    val w = size.width; val h = size.height
    val sw = w * 0.13f
    val stroke = Stroke(width = sw, cap = StrokeCap.Round, join = StrokeJoin.Round)
    val cx = w / 2f
    when (m) {
        Maneuver.ARRIVE -> {
            drawCircle(color, radius = w * 0.30f, center = Offset(cx, h * 0.42f))
            drawCircle(color.copy(alpha = 0.35f), radius = w * 0.14f, center = Offset(cx, h * 0.85f))
            return
        }
        Maneuver.UTURN -> {
            // v1.12 (P2-2): Indonesia lajur kiri (LHT) → putar balik melengkung searah jarum jam ke KANAN
            val p = Path().apply {
                moveTo(w * 0.32f, h * 0.92f); lineTo(w * 0.32f, h * 0.38f)
                cubicTo(w * 0.32f, h * 0.08f, w * 0.70f, h * 0.08f, w * 0.70f, h * 0.38f)
                lineTo(w * 0.70f, h * 0.62f)
            }
            drawPath(p, color, style = stroke)
            head(Offset(w * 0.70f, h * 0.72f), 180f, w * 0.22f, color)
            return
        }
        Maneuver.ROUNDABOUT -> {
            drawCircle(color, radius = w * 0.18f, center = Offset(cx, h * 0.45f), style = stroke)
            drawLine(color, Offset(cx, h * 0.95f), Offset(cx, h * 0.63f), strokeWidth = sw, cap = StrokeCap.Round)
            val a = Math.toRadians(45.0)
            val s = Offset(cx + (w * 0.18f * sin(a)).toFloat(), h * 0.45f - (w * 0.18f * cos(a)).toFloat())
            val e = Offset(s.x + (w * 0.2f * sin(a)).toFloat(), s.y - (w * 0.2f * cos(a)).toFloat())
            drawLine(color, s, e, strokeWidth = sw, cap = StrokeCap.Round)
            head(e, 45f, w * 0.22f, color)
            return
        }
        else -> Unit
    }
    val ang = when (m) {
        Maneuver.SLIGHT_LEFT -> -45f; Maneuver.LEFT -> -90f; Maneuver.SHARP_LEFT -> -135f
        Maneuver.SLIGHT_RIGHT -> 45f; Maneuver.RIGHT -> 90f; Maneuver.SHARP_RIGHT -> 135f
        Maneuver.KEEP_LEFT -> -30f; Maneuver.KEEP_RIGHT -> 30f
        else -> 0f
    }
    val bend = Offset(cx, if (ang == 0f) h * 0.30f else h * 0.55f)
    drawLine(color, Offset(cx, h * 0.95f), bend, strokeWidth = sw, cap = StrokeCap.Round)
    if (ang == 0f) { head(Offset(cx, h * 0.20f), 0f, w * 0.26f, color); return }
    val a = Math.toRadians(ang.toDouble())
    val len = w * 0.30f
    val end = Offset(bend.x + (len * sin(a)).toFloat(), bend.y - (len * cos(a)).toFloat())
    drawLine(color, bend, end, strokeWidth = sw, cap = StrokeCap.Round)
    head(Offset(end.x + (w * 0.08f * sin(a)).toFloat(), end.y - (w * 0.08f * cos(a)).toFloat()), ang, w * 0.26f, color)
}

/** Kepala panah segitiga di [tip] menghadap [angDeg] (0 = atas, searah jarum jam). */
private fun DrawScope.head(tip: Offset, angDeg: Float, size: Float, color: Color) {
    val a = Math.toRadians(angDeg.toDouble())
    val dx = sin(a).toFloat(); val dy = -cos(a).toFloat()
    val nx = -dy; val ny = dx
    val base = Offset(tip.x - dx * size, tip.y - dy * size)
    val p = Path().apply {
        moveTo(tip.x, tip.y)
        lineTo(base.x + nx * size * 0.6f, base.y + ny * size * 0.6f)
        lineTo(base.x - nx * size * 0.6f, base.y - ny * size * 0.6f)
        close()
    }
    drawPath(p, color)
}
