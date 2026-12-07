package com.customadas.ui

import com.customadas.util.tr

import android.content.Context
import android.view.MotionEvent
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.delay
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Polyline
import org.osmdroid.views.overlay.TilesOverlay
import com.customadas.nav.Place
import com.customadas.nav.QuickDest
import com.customadas.nav.Route
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import java.io.File

/** v1.4 (F4): data kartu tujuan cepat (tampil hanya bila tidak sedang navigasi). */
data class QuickDestUi(
    val home: Place?,
    val work: Place?,
    /** mulai navigasi ke favorit */
    val onGo: (Place) -> Unit,
    /** buka lembar navigasi (cari / atur favorit) */
    val onSearch: () -> Unit
)

/** Pose untuk panel peta (terpisah dari HudState supaya hanya peta yang di-recompose saat bergerak). */
data class MapPose(val lat: Double = Double.NaN, val lon: Double = Double.NaN, val bearingDeg: Float = 0f) {
    val valid: Boolean get() = !lat.isNaN() && !lon.isNaN()
}

/**
 * Panel peta OSM 2D (v0.9) — heading-up, mengikuti posisi, panah ego di tengah. osmdroid (Java murni).
 * Tile disimpan di folder app (tanpa izin storage) → rute yang pernah dilewati tetap tampil saat offline.
 * Tema malam = warna tile dibalik.
 */
@Composable
fun MapPanel(
    pose: MapPose,
    day: Boolean,
    palette: HudPalette,
    onHide: () -> Unit,
    modifier: Modifier = Modifier,
    route: Route? = null,
    speedKmh: Float = 0f,
    /** v1.3.1: seret tepi kanan (px, hanya saat berhenti) untuk mengubah lebar panel. */
    onResize: ((Float) -> Unit)? = null,
    onResizeEnd: () -> Unit = {},
    /** v1.4 (F4): kartu "Mau ke mana? / Rumah | Kantor" di atas peta; null = sembunyi (sedang navigasi). */
    quick: QuickDestUi? = null,
    /** v1.5 (G2): utara di atas (false = mengikuti arah mobil); kompas mengganti mode. */
    northUp: Boolean = false,
    onToggleNorthUp: () -> Unit = {}
) {
    val ctx = LocalContext.current
    // v1.3.1: peta bisa digeser/dicubit HANYA saat berhenti; selama digeser tidak mengikuti mobil →
    // tombol tr("Back to position", "Kembali ke posisi") (otomatis kembali setelah 20 s atau saat > 10 km/h)
    var follow by remember { mutableStateOf(true) }
    val speedRef = remember { floatArrayOf(0f) }
    speedRef[0] = speedKmh
    val map = remember {
        createMap(ctx).apply {
            setOnTouchListener { _, e ->
                if (speedRef[0] > DRIVE_LOCK_KMH) true            // berkendara: sentuhan diabaikan
                else {
                    if (e.actionMasked == MotionEvent.ACTION_MOVE) follow = false
                    false
                }
            }
        }
    }
    LaunchedEffect(follow) { if (!follow) { delay(20_000); follow = true } }
    val fast = speedKmh > 10f
    // v1.5 (G2): zoom manual (hanya saat berhenti), kembali ke zoom otomatis setelah 20 s atau saat > 10 km/h
    var zoomDelta by remember { mutableIntStateOf(0) }
    LaunchedEffect(zoomDelta) { if (zoomDelta != 0) { delay(20_000); zoomDelta = 0 } }
    LaunchedEffect(fast) { if (fast) { follow = true; zoomDelta = 0 } }
    // v1.0: garis rute + penanda tujuan (dibangun ulang hanya saat rute berganti)
    val routeLine = remember { Polyline(map).apply { outlinePaint.color = 0xFF2F6BFF.toInt(); outlinePaint.strokeWidth = 12f } }
    val destMarker = remember { Marker(map).apply { setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM); setInfoWindow(null) } }
    val shown = remember { arrayOfNulls<Any>(1) }
    val zoomNow = remember { doubleArrayOf(17.0) }
    DisposableEffect(map) {
        map.onResume()
        onDispose { map.onPause(); map.onDetach() }
    }
    Box(
        modifier
            .shadow(10.dp, RoundedCornerShape(20.dp))
            .clip(RoundedCornerShape(20.dp))
            .background(palette.card)
    ) {
        AndroidView(
            factory = { map },
            modifier = Modifier.fillMaxSize(),
            update = { m ->
                m.overlayManager.tilesOverlay.setColorFilter(if (day) null else TilesOverlay.INVERT_COLORS)
                if (route !== shown[0]) {
                    shown[0] = route
                    m.overlays.remove(routeLine); m.overlays.remove(destMarker)
                    if (route != null) {
                        routeLine.setPoints(List(route.size) { GeoPoint(route.lat[it], route.lon[it]) })
                        destMarker.position = GeoPoint(route.destLat, route.destLon)
                        m.overlays.add(routeLine); m.overlays.add(destMarker)
                    }
                    m.invalidate()
                }
                // zoom menurut kecepatan (lebih jauh terlihat saat cepat)
                val z = MapZoom.level(speedKmh, zoomDelta)
                if (z != zoomNow[0]) { zoomNow[0] = z; m.controller.setZoom(z) }
                if (pose.valid && follow) {
                    m.controller.setCenter(GeoPoint(pose.lat, pose.lon))
                    m.mapOrientation = if (northUp) 0f else -pose.bearingDeg
                }
            }
        )
        if (pose.valid) {
            // panah ego (heading-up -> selalu menghadap ke atas; utara-di-atas -> diputar sesuai arah mobil)
            Canvas(Modifier.align(Alignment.Center).size(34.dp).graphicsLayer { rotationZ = if (northUp) pose.bearingDeg else 0f }) {
                val w = size.width; val h = size.height
                val path = Path().apply {
                    moveTo(w / 2f, 0f); lineTo(w, h); lineTo(w / 2f, h * 0.74f); lineTo(0f, h); close()
                }
                drawPath(path, Color(0xFF2F6BFF))
                drawCircle(Color.White, radius = w * 0.09f, center = Offset(w / 2f, h * 0.62f))
            }
        } else {
            Text(
                tr("Waiting for GPS…", "Menunggu GPS…"),
                color = palette.text,
                fontSize = HudType.Title,
                modifier = Modifier.align(Alignment.Center)
                    .background(palette.card, RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
        if (quick != null && follow) {
            QuickDestCard(quick, pose, palette, Modifier.align(Alignment.TopStart).padding(start = 12.dp, top = 12.dp, end = 64.dp))
        }
        if (follow) {
            Box(
                Modifier.align(Alignment.TopEnd).padding(10.dp).size(44.dp)
                    .pressable(tr("Hide map", "Sembunyikan peta"), onClick = onHide)
                    .shadow(4.dp, CircleShape)
                    .background(palette.card, CircleShape),
                contentAlignment = Alignment.Center
            ) { Text("✕", color = palette.text, fontSize = HudType.Title, fontWeight = FontWeight.Bold) }
        } else {
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 16.dp)
                    .pressable { follow = true; if (pose.valid) map.controller.animateTo(GeoPoint(pose.lat, pose.lon)) }
                    .shadow(6.dp, RoundedCornerShape(24.dp))
                    .background(palette.accent, RoundedCornerShape(24.dp))
                    .padding(horizontal = 18.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Canvas(Modifier.size(18.dp)) { drawHudIcon(HudIcon.NAVIGATE, Color.White) }
                Text(tr("Back to position", "Kembali ke posisi"), color = Color.White, fontSize = HudType.Body, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 8.dp))
            }
        }
        // v1.5 (G2): kompas (selalu tampil; ketuk hanya saat berhenti) + zoom ± (hanya saat berhenti)
        val stopped = speedKmh <= DRIVE_LOCK_KMH
        Column(
            Modifier.align(Alignment.BottomEnd).padding(end = 12.dp, bottom = 88.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                Modifier.size(52.dp)
                    .then(if (stopped) Modifier.pressable(tr("Compass: heading-up or north-up", "Kompas: arah atau utara di atas"),
                        onClick = onToggleNorthUp) else Modifier)
                    .shadow(6.dp, CircleShape)
                    .background(palette.card, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                val rot = if (northUp) 0f else -pose.bearingDeg
                Canvas(Modifier.size(30.dp).graphicsLayer { rotationZ = rot }) { drawCompassNeedle(palette.dim) }
            }
            Text(if (northUp) tr("North", "Utara") else tr("Heading", "Arah"), color = palette.dim, fontSize = HudType.Caption,
                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 2.dp))
            if (stopped) {
                Column(
                    Modifier.padding(top = 10.dp).width(52.dp)
                        .shadow(6.dp, RoundedCornerShape(26.dp))
                        .background(palette.card, RoundedCornerShape(26.dp)),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Box(Modifier.size(52.dp).pressable(tr("Zoom in", "Perbesar")) { zoomDelta = MapZoom.clampDelta(zoomDelta + 1) }, contentAlignment = Alignment.Center) {
                        Text("+", color = palette.text, fontSize = HudType.H4, fontWeight = FontWeight.Bold)
                    }
                    Box(Modifier.width(32.dp).height(1.dp).background(palette.cardBorder))
                    Box(Modifier.size(52.dp).pressable(tr("Zoom out", "Perkecil")) { zoomDelta = MapZoom.clampDelta(zoomDelta - 1) }, contentAlignment = Alignment.Center) {
                        Text("−", color = palette.text, fontSize = HudType.H4, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        // v1.3.1: pegangan ubah lebar (hanya saat berhenti)
        if (onResize != null && speedKmh <= DRIVE_LOCK_KMH) {
            val rs by rememberUpdatedState(onResize)
            val re by rememberUpdatedState(onResizeEnd)
            Box(
                Modifier.align(Alignment.CenterEnd).size(width = 28.dp, height = 96.dp)
                    .pointerInput(Unit) {
                        detectHorizontalDragGestures(onDragEnd = { re() }, onDragCancel = { re() }) { ch, dx -> ch.consume(); rs?.invoke(dx) }
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(Modifier.size(width = 6.dp, height = 56.dp).background(palette.dim.copy(alpha = 0.7f), RoundedCornerShape(3.dp)))
            }
        }
        Text(
            "© OpenStreetMap",
            color = palette.dim,
            fontSize = HudType.Small,
            modifier = Modifier.align(Alignment.BottomStart).padding(8.dp)
        )
    }
}

/**
 * v1.4 (F4, pola Figma "Destination Summary"): satu kartu — baris cari di atas, Rumah | Kantor di bawah.
 * Favorit belum diatur → tr("not set", "belum diatur"), ketuk membuka lembar navigasi (tempat menyimpan favorit).
 */
@Composable
private fun QuickDestCard(q: QuickDestUi, pose: MapPose, pal: HudPalette, modifier: Modifier) {
    val shape = RoundedCornerShape(18.dp)
    Column(
        modifier
            .fillMaxWidth()
            .shadow(8.dp, shape, ambientColor = Color(0x40000000), spotColor = Color(0x55000000))
            .background(pal.card, shape)
    ) {
        Row(
            Modifier.fillMaxWidth().height(56.dp).pressable(onClick = q.onSearch).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Canvas(Modifier.size(22.dp)) { drawSearchIcon(pal.dim) }
            Text(tr("Where to?", "Mau ke mana?"), color = pal.dim, fontSize = HudType.Title, modifier = Modifier.padding(start = 12.dp))
        }
        Box(Modifier.padding(horizontal = 14.dp).fillMaxWidth().height(1.dp).background(pal.cardBorder))
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min)) {
            QuickFav(tr("Home", "Rumah"), HudIcon.HOME, q.home, pose, pal, Modifier.weight(1f)) { p -> if (p != null) q.onGo(p) else q.onSearch() }
            Box(Modifier.padding(vertical = 12.dp).width(1.dp).fillMaxHeight().background(pal.cardBorder))
            QuickFav(tr("Work", "Kantor"), HudIcon.WORK, q.work, pose, pal, Modifier.weight(1f)) { p -> if (p != null) q.onGo(p) else q.onSearch() }
        }
    }
}

@Composable
private fun QuickFav(label: String, icon: HudIcon, place: Place?, pose: MapPose, pal: HudPalette, modifier: Modifier,
                     onClick: (Place?) -> Unit) {
    Row(
        modifier.height(58.dp).pressable { onClick(place) }.padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(Modifier.size(22.dp)) { drawHudIcon(icon, if (place != null) pal.text else pal.dim) }
        Column(Modifier.padding(start = 10.dp)) {
            Text(label, color = pal.text, fontSize = HudType.Body, fontWeight = FontWeight.Bold, maxLines = 1)
            val sub = if (place == null) tr("not set", "belum diatur") else QuickDest.distanceLabel(pose.lat, pose.lon, place)
            if (sub.isNotEmpty()) Text(sub, color = pal.dim, fontSize = HudType.Caption, maxLines = 1)
        }
    }
}

/** v1.5 (G2): zoom peta = otomatis menurut kecepatan + langkah manual (dijepit). Murni, diuji JVM. */
object MapZoom {
    const val DELTA_MIN = -3
    const val DELTA_MAX = 2
    fun auto(speedKmh: Float): Double = if (speedKmh < 30f) 17.5 else if (speedKmh < 70f) 16.5 else 16.0
    fun clampDelta(d: Int): Int = d.coerceIn(DELTA_MIN, DELTA_MAX)
    fun level(speedKmh: Float, delta: Int): Double = auto(speedKmh) + clampDelta(delta)
}

/** Jarum kompas: ujung utara merah, selatan abu-abu. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCompassNeedle(south: Color) {
    val w = size.width; val h = size.height; val cx = w / 2f; val cy = h / 2f
    drawPath(Path().apply { moveTo(cx, 0f); lineTo(cx + w * 0.22f, cy); lineTo(cx - w * 0.22f, cy); close() }, Color(0xFFE5484D))
    drawPath(Path().apply { moveTo(cx, h); lineTo(cx + w * 0.22f, cy); lineTo(cx - w * 0.22f, cy); close() }, south)
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawSearchIcon(c: Color) {
    val s = size.width
    val sw = s * 0.12f
    drawCircle(c, radius = s * 0.3f, center = Offset(s * 0.42f, s * 0.42f),
        style = androidx.compose.ui.graphics.drawscope.Stroke(width = sw))
    drawLine(c, Offset(s * 0.64f, s * 0.64f), Offset(s * 0.92f, s * 0.92f), strokeWidth = sw,
        cap = androidx.compose.ui.graphics.StrokeCap.Round)
}

private fun createMap(ctx: Context): MapView {
    Configuration.getInstance().apply {
        load(ctx, ctx.getSharedPreferences("osmdroid", Context.MODE_PRIVATE))
        userAgentValue = "CustomAdasApp/0.9"
        val base = File(ctx.getExternalFilesDir(null) ?: ctx.filesDir, "osmdroid")
        osmdroidBasePath = base
        osmdroidTileCache = File(base, "tiles")
    }
    return MapView(ctx).apply {
        setTileSource(TileSourceFactory.MAPNIK)
        setMultiTouchControls(true)            // v1.3.1: cubit/geser hanya saat berhenti (lihat setOnTouchListener)
        zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER)
        controller.setZoom(17.0)
        isTilesScaledToDpi = true
    }
}
