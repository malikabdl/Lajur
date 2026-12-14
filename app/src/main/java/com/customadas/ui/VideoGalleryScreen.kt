package com.customadas.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.VideoView
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.customadas.util.DashcamClip
import com.customadas.util.DashcamRecorder
import com.customadas.util.DashcamRetention
import com.customadas.util.Mp4ClipEncoder
import com.customadas.util.PlateReader
import com.customadas.util.tr
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * v1.20: Galeri & Pemutar Video MP4 langsung di dalam Lajur (split-view landscape TS10s).
 * Semua tombol kontrol ≥ 52 dp, mendukung tema Siang/Malam, ekspor ke `/sdcard/Movies/Lajur/`,
 * dan konversi 1-ketuk untuk folder kejadian lama yang belum memiliki `clip.mp4`.
 */
@Composable
fun VideoGalleryScreen(
    day: Boolean,
    maxGb: Int,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val pal = animatedHudPalette(day)
    val bg = if (day) Color(0xFFF4F6FA) else Color(0xFF0E131D)
    val surface = if (day) Color.White else Color(0xFF171E2C)
    val border = if (day) Color(0xFFD6DEE8) else Color(0xFF2B3548)

    var filter by remember { mutableIntStateOf(0) } // 0=Semua, 1=Dashcam Loop, 2=Kejadian
    var clips by remember { mutableStateOf<List<DashcamClip>>(emptyList()) }
    var loopUsedBytes by remember { mutableStateOf(0L) }
    var selected by remember { mutableStateOf<DashcamClip?>(null) }
    var statusMsg by remember { mutableStateOf("") }
    var encodingId by remember { mutableStateOf<String?>(null) }
    var refreshTick by remember { mutableIntStateOf(0) }

    LaunchedEffect(refreshTick) {
        val loaded = withContext(Dispatchers.IO) {
            DashcamRecorder.listAllClips() to DashcamRecorder.totalLoopBytes()
        }
        clips = loaded.first
        loopUsedBytes = loaded.second
        val sel = selected
        if (sel != null) {
            selected = clips.firstOrNull { it.id == sel.id } ?: clips.firstOrNull()
        } else if (clips.isNotEmpty()) {
            selected = clips.first()
        }
    }

    LaunchedEffect(statusMsg) {
        if (statusMsg.isNotEmpty()) {
            delay(3500L)
            statusMsg = ""
        }
    }

    val filtered = remember(clips, filter) {
        when (filter) {
            1 -> clips.filter { !it.isEvent }
            2 -> clips.filter { it.isEvent }
            else -> clips
        }
    }

    Column(modifier.fillMaxSize().background(bg)) {
        // ---- Header ----
        Row(
            Modifier
                .fillMaxWidth()
                .background(surface)
                .padding(horizontal = 20.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    tr("Dashcam Video Gallery", "Galeri Video Dashcam"),
                    color = pal.text, fontSize = HudType.H3, fontWeight = FontWeight.Bold
                )
                Text(
                    tr(
                        "Loop storage: ${DashcamRetention.formatSize(loopUsedBytes)} / $maxGb GB · ${clips.size} clips",
                        "Ruang loop: ${DashcamRetention.formatSize(loopUsedBytes)} / $maxGb GB · ${clips.size} klip"
                    ),
                    color = pal.dim, fontSize = HudType.Caption, style = HudNumberStyle
                )
            }
            FilterChipBtn(tr("All", "Semua"), filter == 0, pal) { filter = 0 }
            FilterChipBtn(tr("Loop MP4", "Loop MP4"), filter == 1, pal) { filter = 1 }
            FilterChipBtn(tr("Events", "Kejadian"), filter == 2, pal) { filter = 2 }
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .height(52.dp)
                    .pressable(tr("Close gallery", "Tutup galeri"), onClick = onClose)
                    .background(pal.segment, RoundedCornerShape(26.dp))
                    .border(1.dp, border, RoundedCornerShape(26.dp))
                    .padding(horizontal = 22.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(tr("Close", "Tutup"), color = pal.text, fontSize = HudType.Body, fontWeight = FontWeight.Bold)
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(border))

        // ---- Body: Split List (kiri) + Video Player (kanan) ----
        Row(Modifier.fillMaxSize().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // Kiri: Daftar Klip
            Column(Modifier.weight(0.42f).fillMaxHeight()) {
                if (filtered.isEmpty()) {
                    Box(
                        Modifier.fillMaxSize().background(surface, RoundedCornerShape(20.dp))
                            .border(1.dp, border, RoundedCornerShape(20.dp)).padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            tr(
                                "No MP4 recordings yet.\nLoop clips are saved automatically every 1 minute while the camera is active.",
                                "Belum ada rekaman MP4.\nKlip loop tersimpan otomatis tiap 1 menit saat kamera aktif."
                            ),
                            color = pal.dim, fontSize = HudType.Body
                        )
                    }
                } else {
                    LazyColumn(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 12.dp)
                    ) {
                        items(filtered, key = { it.id }) { clip ->
                            ClipListCard(
                                clip = clip,
                                active = selected?.id == clip.id,
                                encoding = encodingId == clip.id,
                                pal = pal,
                                surface = surface,
                                border = border,
                                onClick = { selected = clip }
                            )
                        }
                    }
                }
            }

            // Kanan: Pemutar MP4 + Kontrol 52 dp
            Box(
                Modifier
                    .weight(0.58f)
                    .fillMaxHeight()
                    .background(surface, RoundedCornerShape(20.dp))
                    .border(1.dp, border, RoundedCornerShape(20.dp))
                    .padding(16.dp)
            ) {
                val cur = selected
                if (cur == null) {
                    Text(
                        tr("Select a video on the left to play", "Pilih video di sebelah kiri untuk memutar"),
                        color = pal.dim, fontSize = HudType.Title, modifier = Modifier.align(Alignment.Center)
                    )
                } else {
                    ClipPlayerPane(
                        clip = cur,
                        pal = pal,
                        day = day,
                        border = border,
                        encoding = encodingId == cur.id,
                        statusMsg = statusMsg,
                        onConvertMp4 = {
                            if (encodingId == null) {
                                encodingId = cur.id
                                scope.launch {
                                    val ok = withContext(Dispatchers.IO) {
                                        Mp4ClipEncoder.encodeJpegDirToMp4(cur.dirFile)
                                    }
                                    encodingId = null
                                    statusMsg = if (ok) tr("MP4 ready!", "MP4 siap diputar!") else tr("Failed to create MP4", "Gagal membuat MP4")
                                    refreshTick++
                                }
                            }
                        },
                        onExportGallery = { mp4 ->
                            scope.launch {
                                val dst = withContext(Dispatchers.IO) { DashcamRecorder.exportToPublicGallery(ctx, mp4) }
                                statusMsg = if (dst != null)
                                    tr("Saved to Movies/Lajur", "Tersimpan di Galeri (Movies/Lajur)")
                                else tr("Export failed", "Gagal menyimpan ke Galeri")
                            }
                        },
                        onToggleLock = {
                            scope.launch {
                                val lock = !cur.locked
                                val ok = withContext(Dispatchers.IO) { DashcamRecorder.setLocked(cur, lock) }
                                statusMsg = when {
                                    !ok -> tr("Could not change the lock", "Gagal mengubah kunci")
                                    lock -> tr("Locked — quota will not delete it", "Terkunci — tidak dihapus kuota")
                                    else -> tr("Unlocked — quota may delete it", "Kunci dibuka — bisa dihapus kuota")
                                }
                                refreshTick++
                            }
                        },
                        onDelete = {
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    if (cur.isEvent) cur.dirFile.deleteRecursively() else cur.mp4File?.delete()
                                }
                                statusMsg = tr("Recording deleted", "Rekaman dihapus")
                                selected = null
                                refreshTick++
                            }
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterChipBtn(label: String, active: Boolean, pal: HudPalette, onClick: () -> Unit) {
    val shape = RoundedCornerShape(26.dp)
    Box(
        Modifier
            .height(52.dp)
            .pressable(label, onClick = onClick)
            .background(if (active) pal.accent else pal.segment, shape)
            .padding(horizontal = 18.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (active) Color.White else pal.text, fontSize = HudType.Body, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun ClipListCard(
    clip: DashcamClip,
    active: Boolean,
    encoding: Boolean,
    pal: HudPalette,
    surface: Color,
    border: Color,
    onClick: () -> Unit
) {
    var thumb by remember(clip.id, clip.mp4File?.path) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(clip.id, clip.mp4File?.path) {
        thumb = withContext(Dispatchers.IO) { loadThumb(clip) }
    }
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 84.dp)
            .pressable(clip.title, onClick = onClick)
            .background(if (active) pal.accent.copy(alpha = 0.14f) else surface, shape)
            .border(if (active) 2.dp else 1.dp, if (active) pal.accent else border, shape)
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Box(
            Modifier.size(width = 112.dp, height = 64.dp).clip(RoundedCornerShape(10.dp)).background(Color(0xFF10151F)),
            contentAlignment = Alignment.Center
        ) {
            val bmp = thumb
            if (bmp != null) {
                Image(bmp.asImageBitmap(), contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
            } else {
                Text("MP4", color = Color(0xFF64748B), fontSize = HudType.Caption, fontWeight = FontWeight.Bold)
            }
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(clip.title, color = pal.text, fontSize = HudType.Body, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                val tagBg = if (clip.isEvent) Color(0x2EE5484D) else Color(0x262563EB)
                val tagFg = if (clip.isEvent) Color(0xFFE5484D) else pal.accent
                Text(
                    if (encoding) "..." else clip.tag,
                    color = tagFg, fontSize = HudType.Small, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(tagBg, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp)
                )
                if (clip.locked) Text(
                    tr("Locked", "Terkunci"),
                    color = Color.White, fontSize = HudType.Small, fontWeight = FontWeight.Bold,
                    modifier = Modifier.background(pal.accent, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            Text(clip.subtitle, color = pal.dim, fontSize = HudType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ClipPlayerPane(
    clip: DashcamClip,
    pal: HudPalette,
    day: Boolean,
    border: Color,
    encoding: Boolean,
    statusMsg: String,
    onConvertMp4: () -> Unit,
    onExportGallery: (File) -> Unit,
    onToggleLock: () -> Unit,
    onDelete: () -> Unit
) {
    val mp4 = clip.mp4File
    var videoView by remember { mutableStateOf<VideoView?>(null) }
    var playing by remember(clip.id) { mutableStateOf(true) }
    var posMs by remember(clip.id) { mutableIntStateOf(0) }
    var durMs by remember(clip.id) { mutableIntStateOf(1) }
    var confirmDel by remember(clip.id) { mutableStateOf(false) }
    var scanningPlate by remember(clip.id) { mutableStateOf(false) }
    var detectedPlates by remember(clip.id) { mutableStateOf<List<String>>(emptyList()) }
    var plateMsg by remember(clip.id) { mutableStateOf("") }
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(confirmDel) {
        if (confirmDel) { delay(3000L); confirmDel = false }
    }

    LaunchedEffect(clip.id, mp4?.path, videoView) {
        while (mp4 != null) {
            val vv = videoView
            if (vv != null) {
                try {
                    val d = vv.duration
                    if (d > 0) durMs = d
                    posMs = vv.currentPosition.coerceIn(0, durMs)
                    playing = vv.isPlaying
                } catch (_: Exception) {}
            }
            delay(250L)
        }
    }

    // v1.21.1: dulu onDispose(clip.id) menghentikan VideoView yang SAMA setelah klip baru dimuat → pilih klip lain
    // = layar hitam. Kini tiap klip punya VideoView sendiri (key) yang dilepas lewat onRelease.
    var playError by remember(clip.id) { mutableStateOf<String?>(null) }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        // Video Viewport (16:9)
        Box(
            Modifier
                .fillMaxWidth()
                .weight(1f)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            if (mp4 != null && mp4.isFile) {
                key(mp4.path) {
                    AndroidView(
                        factory = { c ->
                            VideoView(c).apply {
                                setOnPreparedListener { mp ->
                                    mp.isLooping = true
                                    durMs = mp.duration.coerceAtLeast(1)
                                    playError = null
                                    start()
                                    playing = true
                                }
                                setOnErrorListener { _, what, extra ->
                                    playError = tr("Cannot play this video ($what/$extra)", "Video tidak bisa diputar ($what/$extra)")
                                    playing = false
                                    true   // tanpa dialog bawaan
                                }
                                setVideoURI(Uri.fromFile(mp4))
                                videoView = this
                            }
                        },
                        onRelease = { vv ->
                            try { vv.stopPlayback() } catch (_: Exception) {}
                            if (videoView === vv) videoView = null
                        },
                        modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f)
                    )
                }
                playError?.let {
                    Text(it, color = Color(0xFFFCA5A5), fontSize = HudType.Body,
                        modifier = Modifier.align(Alignment.BottomCenter).padding(12.dp))
                }
            } else {
                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        tr("Legacy event folder (JPEG frames)", "Folder kejadian lama (frame JPEG)"),
                        color = Color(0xFFCBD5E1), fontSize = HudType.Title, fontWeight = FontWeight.SemiBold
                    )
                    Box(
                        Modifier
                            .height(52.dp)
                            .pressable(onClick = onConvertMp4)
                            .background(pal.accent, RoundedCornerShape(26.dp))
                            .padding(horizontal = 24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            if (encoding) tr("Creating MP4…", "Membuat MP4…") else tr("Convert to MP4 & Play", "Buat MP4 & Putar"),
                            color = Color.White, fontSize = HudType.Body, fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
        }

        // Timeline scrubber
        if (mp4 != null) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(fmtTime(posMs), color = pal.dim, fontSize = HudType.Caption, style = HudNumberStyle)
                Slider(
                    value = posMs.toFloat(),
                    onValueChange = { v ->
                        posMs = v.toInt()
                        try { videoView?.seekTo(posMs) } catch (_: Exception) {}
                    },
                    valueRange = 0f..durMs.coerceAtLeast(1).toFloat(),
                    colors = SliderDefaults.colors(thumbColor = pal.accent, activeTrackColor = pal.accent),
                    modifier = Modifier.weight(1f)
                )
                Text(fmtTime(durMs), color = pal.dim, fontSize = HudType.Caption, style = HudNumberStyle)
            }
        }

        // Info + Status + Hasil Baca Plat Indonesia
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(Modifier.weight(1f)) {
                Text(clip.title, color = pal.text, fontSize = HudType.Title, fontWeight = FontWeight.Bold)
                val infoLine = when {
                    statusMsg.isNotEmpty() -> statusMsg
                    plateMsg.isNotEmpty() -> plateMsg
                    else -> clip.subtitle
                }
                Text(infoLine,
                    color = if (statusMsg.isNotEmpty() || plateMsg.isNotEmpty()) pal.accent else pal.dim,
                    fontSize = HudType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (detectedPlates.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    detectedPlates.take(2).forEach { plate ->
                        val plateShape = RoundedCornerShape(8.dp)
                        Box(
                            Modifier
                                .height(40.dp)
                                .pressable {
                                    val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    cm?.setPrimaryClip(ClipData.newPlainText("Plate", plate))
                                    plateMsg = tr("Copied: $plate", "Disalin: $plate")
                                }
                                .background(Color(0xFF0F172A), plateShape)
                                .border(2.dp, Color.White, plateShape)
                                .padding(horizontal = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(plate, color = Color.White, fontSize = HudType.Body, fontWeight = FontWeight.ExtraBold, style = HudNumberStyle)
                        }
                    }
                }
            }
        }

        // Kontrol 52 dp: Putar/Jeda | Baca Plat | Simpan ke Galeri | Hapus
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (mp4 != null) {
                Box(
                    Modifier
                        .height(52.dp)
                        .pressable {
                            val vv = videoView ?: return@pressable
                            if (vv.isPlaying) { vv.pause(); playing = false } else { vv.start(); playing = true }
                        }
                        .background(pal.accent, RoundedCornerShape(26.dp))
                        .padding(horizontal = 20.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (playing) tr("Pause", "Jeda") else tr("Play", "Putar"),
                        color = Color.White, fontSize = HudType.Body, fontWeight = FontWeight.Bold)
                }
                Box(
                    Modifier
                        .height(52.dp)
                        .pressable {
                            if (scanningPlate) return@pressable
                            try { videoView?.pause(); playing = false } catch (_: Exception) {}
                            scanningPlate = true
                            plateMsg = tr("Reading license plate…", "Membaca plat nomor…")
                            detectedPlates = emptyList()
                            val targetMs = try { videoView?.currentPosition ?: posMs } catch (_: Exception) { posMs }
                            scope.launch {
                                val res = PlateReader.scanMp4Frame(mp4, targetMs)
                                scanningPlate = false
                                detectedPlates = res.plates
                                plateMsg = when {
                                    res.plates.isNotEmpty() -> tr("Detected (tap to copy)", "Plat terbaca (ketuk untuk salin)")
                                    res.error.isNotEmpty() -> res.error
                                    else -> tr("No plate readable on this frame — pause closer", "Plat tidak terbaca di frame ini — jeda saat lebih dekat")
                                }
                            }
                        }
                        .background(pal.segment, RoundedCornerShape(26.dp))
                        .border(1.dp, border, RoundedCornerShape(26.dp))
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(if (scanningPlate) tr("Scanning…", "Memindai…") else tr("Read Plate", "Baca Plat"),
                        color = pal.text, fontSize = HudType.Body, fontWeight = FontWeight.SemiBold)
                }
                Box(
                    Modifier
                        .height(52.dp)
                        .pressable { onExportGallery(mp4) }
                        .background(pal.segment, RoundedCornerShape(26.dp))
                        .border(1.dp, border, RoundedCornerShape(26.dp))
                        .padding(horizontal = 16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(tr("Save to Gallery", "Simpan Galeri"),
                        color = pal.text, fontSize = HudType.Body, fontWeight = FontWeight.SemiBold)
                }
            }
            // v1.20.5: kunci klip (loop → folder locked/, kejadian → penanda .locked)
            Box(
                Modifier
                    .height(52.dp)
                    .pressable(
                        label = tr("Lock clip", "Kunci klip"),
                        state = if (clip.locked) tr("Locked", "Terkunci") else tr("Not locked", "Tidak terkunci"),
                        onClick = onToggleLock
                    )
                    .background(if (clip.locked) pal.accent else pal.segment, RoundedCornerShape(26.dp))
                    .border(1.dp, if (clip.locked) pal.accent else border, RoundedCornerShape(26.dp))
                    .padding(horizontal = 16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(if (clip.locked) tr("Unlock", "Buka kunci") else tr("Lock clip", "Kunci klip"),
                    color = if (clip.locked) Color.White else pal.text, fontSize = HudType.Body, fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.weight(1f))
            val delBg = if (confirmDel) EndNav.RED else if (day) EndNav.RED_SOFT else EndNav.RED_SOFT_NIGHT
            val delFg = if (confirmDel) Color.White else if (day) EndNav.RED else EndNav.RED_NIGHT
            Box(
                Modifier
                    .height(52.dp)
                    .pressable {
                        if (confirmDel) { confirmDel = false; onDelete() } else confirmDel = true
                    }
                    .background(delBg, RoundedCornerShape(26.dp))
                    .padding(horizontal = 20.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(if (confirmDel) tr("Sure?", "Yakin?") else tr("Delete", "Hapus"),
                    color = delFg, fontSize = HudType.Body, fontWeight = FontWeight.Bold)
            }
        }
    }
}

private fun loadThumb(clip: DashcamClip): Bitmap? {
    val mp4 = clip.mp4File
    if (mp4 != null && mp4.isFile) {
        val mmr = MediaMetadataRetriever()
        return try {
            mmr.setDataSource(mp4.path)
            val raw = mmr.getFrameAtTime(0L, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
            raw?.let { Bitmap.createScaledBitmap(it, 224, 126, true) }
        } catch (_: Exception) {
            null
        } finally {
            try { mmr.release() } catch (_: Exception) {}
        }
    }
    // Fallback folder kejadian lama (JPEG)
    val jpg = clip.dirFile.listFiles { f -> f.isFile && f.name.endsWith(".jpg", true) }?.minByOrNull { it.name } ?: return null
    val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
    return try { BitmapFactory.decodeFile(jpg.path, opts) } catch (_: Exception) { null }
}

private fun fmtTime(ms: Int): String {
    val sec = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60)
}
