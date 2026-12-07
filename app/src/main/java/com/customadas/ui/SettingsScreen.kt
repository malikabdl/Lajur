package com.customadas.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.customadas.BuildConfig
import com.customadas.adas.AdasConfig
import com.customadas.assist.Trip
import com.customadas.fusion.AutoHorizon
import com.customadas.util.AppPrefs
import com.customadas.util.Calibration
import com.customadas.util.CheckerboardCalibrator
import com.customadas.util.IntrinsicCalibrationSession
import kotlinx.coroutines.launch
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Pengaturan v1.4 (F6, pola Figma "Settings"): sidebar 8 grup ([SettingsCatalog]) + pencarian, isi berupa daftar
 * baris (sakelar + keterangan, pilihan bersegmen, slider). Kalibrasi 4 langkah ada di grup "Kalibrasi kamera".
 *
 *  1. Intrinsik  : HFOV manual ATAU kalibrasi papan catur OpenCV (fx -> HFOV, distorsi k1/k2).
 *  2. Ekstrinsik : tinggi kamera, garis horizon (=> pitch), titik hilang X, offset lateral.
 *  3. Jarak      : parkir di belakang mobil pada jarak yang diketahui → distanceScale dikoreksi.
 *  4. Lebar lajur: berkendara lurus di tengah lajur, tekan "Ambil" -> lebar lajur dari ADAS.
 *
 * Semua perubahan disimpan ke draft; baru diterapkan saat SIMPAN.
 */
@Composable
fun SettingsScreen(
    initial: Calibration,
    initialAdas: AdasConfig,
    initialPrefs: AppPrefs,
    intrinsic: IntrinsicCalibrationSession,
    cameraStreaming: Boolean,
    obdDevices: List<Pair<String, String>>,   // (nama, MAC) perangkat Bluetooth paired
    obdStatus: String,
    autoHorizon: AutoHorizon.Estimate?,   // null = belum cukup sampel lurus
    autoHorizonSamples: Int,
    session: SessionUi,
    onToggleSessionRec: () -> Unit,
    onReplay: (String?) -> Unit,          // nama folder sesi, null = kembali ke kamera
    liveLeadDistanceM: Float,        // -1 bila tidak ada objek di depan
    liveLaneWidthM: Float,           // -1 bila lajur belum terdeteksi
    onSave: (Calibration, AdasConfig, AppPrefs) -> Unit,
    onReset: () -> Unit,
    onClose: () -> Unit,
    /** v1.2: riwayat perjalanan (terbaru dulu) + ringkasan folder kejadian. */
    trips: List<Trip> = emptyList(),
    eventsInfo: String = "",
    /** v1.4: tema layar Pengaturan mengikuti HUD. */
    day: Boolean = false,
    /** v1.4: "Uji peringatan (DEMO)" — tutup Pengaturan & nyalakan skenario DEMO. */
    onDemo: () -> Unit = {},
    /** v1.4: teks status lisensi di kaki sidebar. */
    licenseText: String = ""
) {
    val c = if (day) SetColors.DAY else SetColors.NIGHT
    var group by remember { mutableIntStateOf(SettingsCatalog.ALERTS) }
    var query by remember { mutableStateOf("") }
    var calStep by remember { mutableIntStateOf(0) }
    var draft by remember { mutableStateOf(initial) }
    var adas by remember { mutableStateOf(initialAdas.copy()) }
    var prefs by remember { mutableStateOf(initialPrefs) }
    var info by remember { mutableStateOf("") }
    var dirty by remember { mutableStateOf(false) }

    val matches = SettingsCatalog.filter(query)
    val shown = SettingsCatalog.effective(group, matches)

    CompositionLocalProvider(LocalSet provides c) {
        Row(Modifier.fillMaxSize().background(c.bg)) {
            // ---- sidebar ----
            Column(Modifier.width(300.dp).fillMaxHeight().background(c.side).padding(vertical = 24.dp)) {
                Text("Pengaturan", color = c.text, fontSize = HudType.H3, fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(start = 28.dp, bottom = 20.dp))
                Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    SettingsCatalog.GROUPS.forEachIndexed { i, g ->
                        val visible = i in matches
                        if (visible) SideItem(i, g.title, i == shown) { group = i; info = "" }
                    }
                    if (matches.isEmpty()) Text("Tidak ada yang cocok", color = c.dim, fontSize = HudType.Caption,
                        modifier = Modifier.padding(start = 28.dp, top = 8.dp))
                }
                Text("Lajur ${BuildConfig.VERSION_NAME}" + if (licenseText.isNotEmpty()) " · $licenseText" else "",
                    color = c.dim, fontSize = HudType.Small, modifier = Modifier.padding(start = 28.dp, end = 12.dp))
            }

            // ---- isi ----
            Column(Modifier.weight(1f).fillMaxHeight().padding(start = 48.dp, end = 48.dp, top = 24.dp, bottom = 20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    SearchField(query, { query = it }, Modifier.weight(1f))
                    Spacer(Modifier.width(16.dp))
                    PillButton2("Tutup", primary = false, onClick = onClose)
                    Spacer(Modifier.width(10.dp))
                    PillButton2("Simpan", primary = true, onClick = {
                        onSave(draft.copy(isCalibrated = true), adas, prefs)
                        dirty = false
                        info = "Tersimpan."
                    })
                }
                Spacer(Modifier.height(20.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(SettingsCatalog.GROUPS[shown].title.uppercase(Locale("id", "ID")), color = c.dim,
                        fontSize = HudType.Caption, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                    if (shown == SettingsCatalog.ALERTS) LinkText("Uji peringatan (DEMO)", onDemo)
                }
                Spacer(Modifier.height(8.dp))
                Column(
                    Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val setPrefs: (AppPrefs) -> Unit = { prefs = it; dirty = true }
                    val setAdas: (AdasConfig) -> Unit = { adas = it; dirty = true }
                    when (shown) {
                        SettingsCatalog.ALERTS -> AlertsGroup(adas, prefs, setAdas, setPrefs)
                        SettingsCatalog.ASSIST -> AssistGroup(prefs, trips, setPrefs)
                        SettingsCatalog.DISPLAY -> DisplayGroup(prefs, setPrefs)
                        SettingsCatalog.MAP_NAV -> MapNavGroup(prefs, setPrefs)
                        SettingsCatalog.SPEED -> SpeedGroup(prefs, obdDevices, obdStatus, setPrefs)
                        SettingsCatalog.RECORD -> RecordGroup(prefs, session, eventsInfo, onToggleSessionRec, onReplay, setPrefs)
                        SettingsCatalog.CALIB -> {
                            Segmented(null, CAL_STEPS, calStep, null) { calStep = it; info = "" }
                            CalibrationStep(
                                calStep, draft, { draft = it; dirty = true }, prefs, setPrefs, intrinsic, cameraStreaming,
                                autoHorizon, autoHorizonSamples, liveLeadDistanceM, liveLaneWidthM
                            ) { info = it }
                            Spacer(Modifier.height(8.dp))
                            PillButton2("Kembalikan kalibrasi default", primary = false, onClick = {
                                onReset()
                                draft = Calibration()
                                info = "Kalibrasi dikembalikan ke default."
                            })
                        }
                        else -> SystemGroup(prefs, setPrefs)
                    }
                    Spacer(Modifier.height(24.dp))
                }
                if (info.isNotEmpty()) Text(info, color = c.accent, fontSize = HudType.Body, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(top = 8.dp))
                else if (dirty) Text("Ada perubahan belum disimpan", color = c.dim, fontSize = HudType.Caption,
                    modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Grup

@Composable
private fun AlertsGroup(adas: AdasConfig, prefs: AppPrefs, onAdas: (AdasConfig) -> Unit, onPrefs: (AppPrefs) -> Unit) {
    ToggleRow("Peringatan tabrakan depan (FCW)", "Nada + suara \"Awas, rem!\" bila jarak ke mobil depan berbahaya",
        adas.isFcwEnable == 1) { onAdas(adas.copy(isFcwEnable = if (it) 1 else 0)) }
    ToggleRow("Peringatan keluar lajur (LDW)", "Sisi lajur berkedip merah + suara \"Keluar lajur kiri/kanan\"",
        adas.isLdwEnable == 1) { onAdas(adas.copy(isLdwEnable = if (it) 1 else 0)) }
    ToggleRow("Stop & Go engine ADAS", "Deteksi mobil depan mulai jalan dari pustaka ADAS",
        adas.isStopgoEnable == 1) { onAdas(adas.copy(isStopgoEnable = if (it) 1 else 0)) }
    ToggleRow("Bunyi peringatan", "Nada FCW / LDW lewat speaker head unit", prefs.alertSound) { onPrefs(prefs.copy(alertSound = it)) }
    ToggleRow("Suara peringatan", "Diucapkan dalam bahasa Indonesia; mati = hanya nada", prefs.alertVoice) {
        onPrefs(prefs.copy(alertVoice = it))
    }
    Divider()
    Segmented("Sensitivitas FCW", SENS, adas.fcwSensitivity.coerceIn(0, 2), "Tinggi = peringatan lebih awal, lebih sering") {
        onAdas(adas.copy(fcwSensitivity = it))
    }
    Segmented("Sensitivitas LDW", SENS, adas.ldwSensitivity.coerceIn(0, 2), null) { onAdas(adas.copy(ldwSensitivity = it)) }
    Segmented("FCW aktif mulai", MIN_SPEED_LABELS, SettingsCatalog.nearestIndex(SettingsCatalog.MIN_SPEEDS, adas.fcwMinVelocity),
        "km/h — di bawah ini peringatan tabrakan diam") { onAdas(adas.copy(fcwMinVelocity = SettingsCatalog.MIN_SPEEDS[it])) }
    Segmented("LDW aktif mulai", MIN_SPEED_LABELS, SettingsCatalog.nearestIndex(SettingsCatalog.MIN_SPEEDS, adas.ldwMinVelocity),
        "km/h — di bawah ini peringatan lajur diam (macet, gang)") { onAdas(adas.copy(ldwMinVelocity = SettingsCatalog.MIN_SPEEDS[it])) }
    Divider()
    ToggleRow("Tetap jalan di latar belakang", "Peringatan tetap berbunyi walau app lain dibuka layar penuh", prefs.backgroundMode) {
        onPrefs(prefs.copy(backgroundMode = it))
    }
    if (prefs.compactSeen) Hint("Dinyalakan otomatis saat app dipakai sebagai kartu homescreen. Selama app tampil di kartu, ADAS tetap jalan.")
}

@Composable
private fun AssistGroup(prefs: AppPrefs, trips: List<Trip>, onChange: (AppPrefs) -> Unit) {
    ToggleRow("Batas kecepatan dari OSM", "Rambu di samping kecepatan; peringatan bila lewat batas + toleransi", prefs.speedLimit) {
        onChange(prefs.copy(speedLimit = it))
    }
    if (prefs.speedLimit) {
        Stepper("Toleransi lewat batas", "km/h di atas batas sebelum peringatan", prefs.speedTolerance,
            StepperSpec.TOLERANCE) { onChange(prefs.copy(speedTolerance = it)) }
        Hint("Hanya di jalan yang batasnya tercatat di OpenStreetMap (di Indonesia belum semua). Rambu di jalan tetap yang utama.")
    }
    ToggleRow("\"Mobil depan sudah jalan\"", "Saat berhenti di belakang mobil lain", prefs.leadDeparture) {
        onChange(prefs.copy(leadDeparture = it))
    }
    ToggleRow("Pengingat istirahat", "Setelah 2 jam menyetir atau sering keluar lajur", prefs.restReminder) {
        onChange(prefs.copy(restReminder = it))
    }
    Divider()
    SectionTitle("Perjalanan")
    val c = LocalSet.current
    if (trips.isEmpty()) Hint("Belum ada perjalanan tercatat (mulai otomatis di atas 10 km/h, selesai setelah diam 10 menit).")
    val df = java.text.SimpleDateFormat("EEE d MMM HH.mm", Locale("id", "ID"))
    trips.take(30).forEach { t ->
        Column(Modifier.fillMaxWidth().background(c.card, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Text(String.format(Locale("id", "ID"), "%s · %.1f km · %d mnt", df.format(java.util.Date(t.startEpochMs)),
                t.distanceM / 1000f, t.durationS / 60), color = c.text, fontSize = HudType.Body, fontWeight = FontWeight.SemiBold)
            Text(String.format(Locale("id", "ID"),
                "rata-rata %.0f km/h · maks %.0f · FCW kritis %d · waspada %d · keluar lajur %d · lewat batas %d s · kejadian %d · istirahat %d",
                t.avgKmh, t.maxKmh, t.fcwCritical, t.fcwCaution, t.ldw, t.overspeedS, t.events, t.rests),
                color = c.dim, fontSize = HudType.Caption)
        }
    }
}

@Composable
private fun DisplayGroup(prefs: AppPrefs, onChange: (AppPrefs) -> Unit) {
    val modes = listOf(AppPrefs.THEME_AUTO, AppPrefs.THEME_DAY, AppPrefs.THEME_NIGHT)
    Segmented("Tema", listOf("Otomatis", "Terang", "Gelap"), modes.indexOf(prefs.themeMode).coerceAtLeast(0),
        "Otomatis = terang saat siang, gelap setelah matahari terbenam (dari GPS; tanpa GPS 06.00–18.00)") {
        onChange(prefs.copy(themeMode = modes[it]))
    }
    Divider()
    // v1.7: lampu mobil & hujan di tampilan 3D
    Segmented("Lampu mobil di layar", listOf("Otomatis", "Nyala", "Mati"), prefs.headlightMode.coerceIn(0, 2),
        "Otomatis = menyala saat malam atau gambar kamera gelap (terowongan, parkiran). Head unit tidak membaca saklar lampu mobil") {
        onChange(prefs.copy(headlightMode = it))
    }
    Segmented("Efek cuaca", listOf("Otomatis", "Cerah", "Mendung", "Kabut", "Hujan", "Badai"), prefs.weatherMode.coerceIn(0, 5),
        "Otomatis = mengikuti cuaca internet di sekitar mobil: mendung, kabut/asap, gerimis, hujan, badai petir (kilat), salju. " +
            "Cerah = tanpa efek") {
        onChange(prefs.copy(weatherMode = it))
    }
    ToggleRow("Cuaca internet (Open-Meteo)",
        "Posisi dibulatkan ±11 km, dikirim tiap 10 menit untuk mengetahui cuaca sekitar", prefs.weatherEnabled) {
        onChange(prefs.copy(weatherEnabled = it))
    }
    Hint("Data cuaca: Open-Meteo.com (CC BY 4.0)")
    Divider()
    Hint("Tampak belakang / atas dan lebar panel peta diatur langsung di layar utama (dock, ketuk ganda, seret tepi peta).")
}

@Composable
private fun MapNavGroup(prefs: AppPrefs, onChange: (AppPrefs) -> Unit) {
    ToggleRow("Peta OSM", "Panel peta di kiri + jalan dari peta di 3D. Posisi GPS terkirim ke server OpenStreetMap saat mengambil peta",
        prefs.mapEnabled) { onChange(prefs.copy(mapEnabled = it)) }
    Divider()
    NavSettings(prefs, onChange)
}

@Composable
private fun SpeedGroup(prefs: AppPrefs, obdDevices: List<Pair<String, String>>, obdStatus: String, onChange: (AppPrefs) -> Unit) {
    ToggleRow("Kecepatan dari OBD-II (ELM327)", "Lebih akurat dari GPS (terowongan, kecepatan rendah)", prefs.obdEnabled) {
        onChange(prefs.copy(obdEnabled = it))
    }
    Value("Status", obdStatus.ifEmpty { "-" })
    if (prefs.obdEnabled) {
        val opts = listOf("Otomatis" to "") + obdDevices.take(4).map { (name, mac) -> name.take(14) to mac }
        Segmented("Adaptor", opts.map { it.first }, opts.indexOfFirst { it.second == prefs.obdAddress }.coerceAtLeast(0), null) {
            onChange(prefs.copy(obdAddress = opts[it].second))
        }
    }
    Hint("Pair adaptor ELM327 Bluetooth di Pengaturan Bluetooth head unit (PIN 1234/0000), lalu aktifkan. " +
        "Tanpa OBD kecepatan diambil dari GPS.")
}

@Composable
private fun RecordGroup(prefs: AppPrefs, session: SessionUi, eventsInfo: String, onToggleSessionRec: () -> Unit,
                        onReplay: (String?) -> Unit, onChange: (AppPrefs) -> Unit) {
    ToggleRow("Rekam kejadian otomatis", "FCW kritis, rem mendadak, atau tahan layar 3D: 10 s sebelum + 10 s sesudah",
        prefs.eventRec) { onChange(prefs.copy(eventRec = it)) }
    if (prefs.eventRec) {
        Stepper("Simpan kejadian terakhir", "Yang tertua dihapus otomatis (±6 MB per kejadian)", prefs.eventKeep,
            StepperSpec.EVENT_KEEP) { onChange(prefs.copy(eventKeep = it)) }
        Hint("Di /sdcard/CustomAdas/events (yang tertua dihapus otomatis). $eventsInfo")
    }
    Divider()
    ToggleRow("Rekam dataset", "Foto dashcam untuk fine-tune YOLO jalan Indonesia (±200 KB per foto)", prefs.recordDataset) {
        onChange(prefs.copy(recordDataset = it))
    }
    if (prefs.recordDataset) {
        LabeledSlider("Interval rekam", prefs.recordIntervalS, 0.5f..10f, "%.1f s") { onChange(prefs.copy(recordIntervalS = it)) }
        LabeledSlider("Rekam hanya di atas", prefs.recordMinSpeedKmh, 0f..60f, "%.0f km/h", steps = 11) {
            onChange(prefs.copy(recordMinSpeedKmh = it))
        }
        ToggleRow("Dataset pintar", "Tambahan frame sulit: motor padat, deteksi ragu, FCW waspada (akhiran _h)", prefs.datasetSmart) {
            onChange(prefs.copy(datasetSmart = it))
        }
    }
    Divider()
    SectionTitle("Sesi & putar ulang")
    Hint("Rekam sesi: frame ±10 fps + hasil ADAS/YOLO ke /sdcard/CustomAdas/sessions (±1 MB/detik). " +
        "Putar ulang di sini atau jadikan video di PC: scripts/session_view.py.")
    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PillButton2(if (session.recording) "Stop rekam sesi (${session.frames})" else "Mulai rekam sesi",
            primary = session.recording, onClick = onToggleSessionRec)
        if (session.replaying != null) PillButton2("Stop replay", primary = true, onClick = { onReplay(null) })
    }
    if (session.error.isNotEmpty()) Value("Sesi", session.error)
    if (session.replaying != null) Value("Replay", "${session.replaying}  ${session.replayPos}/${session.replayTotal}")
    session.sessions.take(8).forEach { name ->
        ListRow(name, if (session.replaying == name) "sedang diputar" else "putar", active = session.replaying == name) { onReplay(name) }
    }
}

@Composable
private fun SystemGroup(prefs: AppPrefs, onChange: (AppPrefs) -> Unit) {
    SectionTitle("Model YOLO")
    Hint("Berlaku setelah Simpan. Otomatis = YOLOv8n 416. 256×416 lebih cepat, sedikit kurang akurat; 384×640 seakurat 640 " +
        "dan lebih cepat. YOLO11n sedikit lebih akurat tapi lebih lambat — bandingkan 'YOLO … ms' di Diagnostik.")
    YOLO_CHOICES.chunked(3).forEach { row ->
        Segmented(null, row.map { it.first }, row.indexOfFirst { it.second == prefs.yoloModel }, null) {
            onChange(prefs.copy(yoloModel = row[it].second))
        }
    }
}

@Composable
private fun CalibrationStep(
    step: Int,
    draft: Calibration,
    setDraft: (Calibration) -> Unit,
    prefs: AppPrefs,
    setPrefs: (AppPrefs) -> Unit,
    intrinsic: IntrinsicCalibrationSession,
    cameraStreaming: Boolean,
    autoHorizon: AutoHorizon.Estimate?,
    autoHorizonSamples: Int,
    liveLeadDistanceM: Float,
    liveLaneWidthM: Float,
    setInfo: (String) -> Unit
) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var views by remember { mutableIntStateOf(intrinsic.viewCount) }
    var boardCols by remember { mutableIntStateOf(intrinsic.calibrator.cols) }
    var boardRows by remember { mutableIntStateOf(intrinsic.calibrator.rows) }
    var squareMm by remember { mutableFloatStateOf((intrinsic.calibrator.squareM * 1000).toFloat()) }
    var trueDistance by remember { mutableFloatStateOf(10f) }

    when (step) {
        0 -> {
            Hint("Cara cepat: atur HFOV manual (F-Vision umumnya 100–110°). Cara akurat: kalibrasi papan catur — cetak papan " +
                "catur, tempel di papan RATA, tunjukkan ke dashcam dari ${CheckerboardCalibrator.MIN_VIEWS}+ posisi berbeda " +
                "(tengah, keempat pojok, miring), tekan Ambil tiap posisi, lalu Hitung.")
            LabeledSlider("HFOV", draft.hfovDeg, 60f..140f, "%.1f°") { setDraft(draft.copy(hfovDeg = it)) }
            Value("Focal length", String.format(Locale.US, "%.0f px", draft.focalPx))
            Value(
                "Distorsi k1 / k2",
                String.format(Locale.US, "%+.3f / %+.3f", draft.k1, draft.k2) +
                    if (draft.intrinsicRmsPx >= 0f) String.format(Locale.US, "  (RMS %.2f px)", draft.intrinsicRmsPx) else ""
            )
            LabeledSlider("Papan: sudut dalam horizontal", boardCols.toFloat(), 4f..12f, "%.0f", steps = 7) { boardCols = it.toInt() }
            LabeledSlider("Papan: sudut dalam vertikal", boardRows.toFloat(), 3f..10f, "%.0f", steps = 6) { boardRows = it.toInt() }
            LabeledSlider("Sisi kotak", squareMm, 10f..100f, "%.0f mm") { squareMm = it }
            Value("Gambar diambil", "$views / min ${CheckerboardCalibrator.MIN_VIEWS}")
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton2(if (busy) "Memproses…" else "Ambil", primary = false, onClick = {
                    if (busy) {
                        // abaikan
                    } else if (!cameraStreaming) {
                        setInfo("Kamera belum streaming.")
                    } else {
                        busy = true
                        scope.launch {
                            intrinsic.setPattern(boardCols, boardRows, squareMm)
                            val r = intrinsic.capture()
                            views = intrinsic.viewCount
                            setInfo(when (r) {
                                CheckerboardCalibrator.AddResult.OK -> "Papan terdeteksi ($views gambar)."
                                CheckerboardCalibrator.AddResult.NOT_FOUND -> "Papan tidak terdeteksi — pastikan seluruh papan terlihat & tidak blur."
                                CheckerboardCalibrator.AddResult.TOO_SIMILAR -> "Terlalu mirip gambar sebelumnya — pindahkan/miringkan papan."
                                CheckerboardCalibrator.AddResult.NO_FRAME -> "Belum ada frame baru dari kamera."
                                CheckerboardCalibrator.AddResult.OPENCV_MISSING -> "OpenCV gagal dimuat."
                            })
                            busy = false
                        }
                    }
                })
                PillButton2("Hitung", primary = false, onClick = {
                    if (busy) {
                        // abaikan
                    } else if (views < CheckerboardCalibrator.MIN_VIEWS) {
                        setInfo("Butuh minimal ${CheckerboardCalibrator.MIN_VIEWS} gambar.")
                    } else {
                        busy = true
                        scope.launch {
                            val r = intrinsic.calibrate()
                            if (r == null) {
                                setInfo("Kalibrasi gagal.")
                            } else {
                                setDraft(draft.copy(
                                    hfovDeg = r.hfovDeg.toFloat().coerceIn(60f, 140f),
                                    k1 = r.k1.toFloat(), k2 = r.k2.toFloat(),
                                    principalX = (r.cx / 1280.0).toFloat().coerceIn(0.3f, 0.7f),
                                    principalY = (r.cy / 720.0).toFloat().coerceIn(0.3f, 0.7f),
                                    intrinsicRmsPx = r.rmsPx.toFloat()
                                ))
                                setInfo(String.format(
                                    Locale.US, "fx=%.0f fy=%.0f cx=%.0f cy=%.0f HFOV=%.1f° k1=%+.3f k2=%+.3f RMS=%.2f px%s",
                                    r.fx, r.fy, r.cx, r.cy, r.hfovDeg, r.k1, r.k2, r.rmsPx,
                                    if (r.rmsPx > CheckerboardCalibrator.GOOD_RMS_PX) " — RMS tinggi, ulangi dgn papan lebih rata" else " — tekan Simpan"
                                ))
                            }
                            busy = false
                        }
                    }
                })
                PillButton2("Hapus", primary = false, onClick = {
                    if (!busy) scope.launch { intrinsic.clear(); views = 0; setInfo("Gambar dihapus.") }
                })
                PillButton2("Tanpa distorsi", primary = false, onClick = {
                    setDraft(draft.copy(k1 = 0f, k2 = 0f, intrinsicRmsPx = -1f, principalX = 0.5f, principalY = 0.5f))
                    setInfo("Distorsi direset (model pinhole).")
                })
            }
        }
        1 -> {
            Hint("Ukur tinggi lensa dari tanah. Geser garis horizon sampai sama dengan titik hilang jalan lurus pada " +
                "pratinjau kamera (tombol Kamera di dock).")
            LabeledSlider("Tinggi kamera", draft.cameraHeightM, 0.8f..2.2f, "%.2f m") { setDraft(draft.copy(cameraHeightM = it)) }
            LabeledSlider("Horizon (Y, 0 = atas)", draft.horizonY, 0.30f..0.70f, "%.3f") { setDraft(draft.copy(horizonY = it)) }
            Value(
                "Horizon otomatis (dari lajur)",
                if (autoHorizon != null) String.format(
                    Locale.US, "X %.3f  Y %.3f  (%d sampel)", autoHorizon.u, autoHorizon.v, autoHorizon.samples
                ) else "mengumpulkan… $autoHorizonSamples sampel (jalan lurus ≥ 40 km/h)"
            )
            PillButton2("Pakai horizon otomatis", primary = false, onClick = {
                if (autoHorizon == null) {
                    setInfo("Belum ada estimasi stabil — berkendara lurus di jalan datar beberapa menit.")
                } else {
                    val nd = draft.copy(
                        horizonX = autoHorizon.u.coerceIn(0.35f, 0.65f),
                        horizonY = autoHorizon.v.coerceIn(0.30f, 0.70f)
                    )
                    setDraft(nd)
                    setInfo(String.format(Locale.US, "Horizon -> X %.3f Y %.3f (tekan Simpan)", nd.horizonX, nd.horizonY))
                }
            })
            ToggleRow("Terapkan horizon otomatis", "Bila estimasi menyimpang > 1,5% selama 5 menit", prefs.autoHorizonApply) {
                setPrefs(prefs.copy(autoHorizonApply = it))
            }
            Value("Pitch kamera", String.format(Locale.US, "%.1f°", Math.toDegrees(draft.pitchRad.toDouble())))
            LabeledSlider("Titik hilang (X)", draft.horizonX, 0.35f..0.65f, "%.3f") { setDraft(draft.copy(horizonX = it)) }
            LabeledSlider("Offset lateral kamera", draft.lateralOffsetM, -1f..1f, "%+.2f m") { setDraft(draft.copy(lateralOffsetM = it)) }
            LabeledSlider("Lebar kendaraan", draft.vehicleWidthM, 1.4f..2.2f, "%.2f m") { setDraft(draft.copy(vehicleWidthM = it)) }
        }
        2 -> {
            Hint("Parkir lurus di belakang mobil. Ukur jarak sebenarnya (meteran), pilih di slider, lalu tekan Hitung. " +
                "Ulangi di 5, 10, 20, 30 m — skala dirata-rata otomatis.")
            Value("Jarak terukur sekarang",
                if (liveLeadDistanceM > 0f) String.format(Locale.US, "%.1f m", liveLeadDistanceM) else "tidak ada objek")
            LabeledSlider("Jarak sebenarnya", trueDistance, 5f..30f, "%.0f m", steps = 4) { trueDistance = it }
            Value("Skala jarak", String.format(Locale.US, "%.3f", draft.distanceScale))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                PillButton2("Hitung", primary = false, onClick = {
                    if (liveLeadDistanceM > 0.5f) {
                        val ratio = trueDistance / liveLeadDistanceM
                        // rata-rata eksponensial supaya beberapa titik ukur saling melengkapi
                        val target = (draft.distanceScale * ratio).coerceIn(0.5f, 2f)
                        val blended = if (draft.isCalibrated) (draft.distanceScale + target) / 2f else target
                        setDraft(draft.copy(distanceScale = blended, isCalibrated = true))
                        setInfo(String.format(Locale.US, "Skala -> %.3f (rasio %.2f)", blended, ratio))
                    } else {
                        setInfo("Belum ada objek terdeteksi di depan.")
                    }
                })
                PillButton2("Skala = 1", primary = false, onClick = {
                    setDraft(draft.copy(distanceScale = 1f))
                    setInfo("Skala direset.")
                })
            }
        }
        else -> {
            Hint("Berkendara lurus di tengah lajur dengan ADAS aktif, lalu tekan Ambil. " +
                "Atau atur manual (tol Indonesia ±3,6 m, jalan kota ±3,0 m).")
            Value("Lebar lajur terdeteksi",
                if (liveLaneWidthM > 0f) String.format(Locale.US, "%.2f m", liveLaneWidthM) else "belum terdeteksi")
            LabeledSlider("Lebar lajur", draft.laneWidthM, 2.5f..4.5f, "%.2f m") { setDraft(draft.copy(laneWidthM = it)) }
            PillButton2("Ambil", primary = false, onClick = {
                if (liveLaneWidthM in 2.3f..4.8f) {
                    setDraft(draft.copy(laneWidthM = liveLaneWidthM))
                    setInfo(String.format(Locale.US, "Lebar lajur -> %.2f m", liveLaneWidthM))
                } else {
                    setInfo("Lebar lajur belum valid (dua garis lajur harus terdeteksi).")
                }
            })
        }
    }
}

/** v1.0: pengaturan navigasi (suara, Google Maps/Waze, akses notifikasi). */
@Composable
private fun NavSettings(prefs: AppPrefs, onChange: (AppPrefs) -> Unit) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val listenerOn = remember {
        android.provider.Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners")
            ?.contains(ctx.packageName) == true
    }
    ToggleRow("Suara navigasi", "Petunjuk belokan diucapkan (500 / 200 / 50 m)", prefs.navVoice) { onChange(prefs.copy(navVoice = it)) }
    ToggleRow("Petunjuk dari Google Maps / Waze", "Kartu belokan memakai petunjuk app navigasi yang sedang memandu",
        prefs.navExternal) { onChange(prefs.copy(navExternal = it)) }
    val apps = listOf(AppPrefs.NAV_APP_GMAPS, AppPrefs.NAV_APP_WAZE)
    Segmented("App untuk \"Mulai + …\"", listOf("Google Maps", "Waze"), apps.indexOf(prefs.navApp).coerceAtLeast(0), null) {
        onChange(prefs.copy(navApp = apps[it]))
    }
    Value("Akses notifikasi", if (listenerOn) "aktif" else "belum aktif")
    if (!listenerOn) {
        Hint("Tanpa akses notifikasi petunjuk Google Maps/Waze tidak terbaca. Bila layarnya tidak ada di head unit: " +
            "adb shell cmd notification allow_listener com.customadas.teslakw/com.customadas.nav.NavNotificationListener")
        PillButton2("Buka akses notifikasi", primary = false, onClick = {
            try {
                ctx.startActivity(android.content.Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS")
                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (e: Exception) {
                android.widget.Toast.makeText(ctx, "Layar akses notifikasi tidak tersedia — pakai perintah adb", android.widget.Toast.LENGTH_LONG).show()
            }
        })
    }
    Hint("Teks pencarian, posisi, dan tujuan dikirim ke server OpenStreetMap (Nominatim/OSRM). Garis rute tanpa info macet.")
}

private val YOLO_CHOICES = listOf(
    "Otomatis" to AppPrefs.YOLO_AUTO,
    "v8n 416" to "yolov8n_int8_416.tflite",
    "v8n 256×416" to "yolov8n_int8_256x416.tflite",
    "v8n 640" to "yolov8n_int8_640.tflite",
    "v8n 384×640" to "yolov8n_int8_384x640.tflite",
    "YOLO11n 416" to "yolo11n_int8_416.tflite"
)

private val CAL_STEPS = listOf("1 Intrinsik", "2 Ekstrinsik", "3 Jarak", "4 Lebar lajur")
private val SENS = listOf("Rendah", "Sedang", "Tinggi")
private val MIN_SPEED_LABELS = SettingsCatalog.MIN_SPEEDS.map { if (it == 0) "Selalu" else "$it" }

/** Status rekam/replay sesi untuk grup Rekaman. */
data class SessionUi(
    val recording: Boolean = false,
    val frames: Int = 0,
    val error: String = "",
    val sessions: List<String> = emptyList(),   // terbaru dulu
    val replaying: String? = null,
    val replayPos: Int = 0,
    val replayTotal: Int = 0
)

// ---------------------------------------------------------------------------------------------------------------
// Komponen (pola kit Figma: baris sakelar + keterangan, segmen, tautan biru)

/** Warna layar Pengaturan (abu netral seperti kit Figma; aksen = biru HUD). */
data class SetColors(
    val bg: Color, val side: Color, val text: Color, val dim: Color, val line: Color,
    val seg: Color, val segOn: Color, val card: Color, val accent: Color
) {
    companion object {
        val DAY = SetColors(Color(0xFFF0F0F0), Color(0xFFFAFAFA), Color(0xFF171717), Color(0xFF6E6E6E), Color(0xFFE0E0E0),
            Color(0xFFE0E0E0), Color.White, Color.White, Color(0xFF1A6BFF))
        val NIGHT = SetColors(Color(0xFF171717), Color(0xFF212121), Color(0xFFF0F0F0), Color(0xFFA2A3A5), Color(0xFF414141),
            Color(0xFF373737), Color(0xFF6B6B6B), Color(0xFF262626), Color(0xFF4D8DFF))
    }
}

private val LocalSet = staticCompositionLocalOf { SetColors.NIGHT }

@Composable
private fun SideItem(index: Int, title: String, selected: Boolean, onClick: () -> Unit) {
    val c = LocalSet.current
    val bg by animateColorAsState(if (selected) c.accent else Color.Transparent, tween(150), label = "side")
    val fg = if (selected) Color.White else c.text
    Row(
        Modifier
            .padding(horizontal = 14.dp, vertical = 3.dp)
            .fillMaxWidth()
            .height(52.dp)
            .background(bg, RoundedCornerShape(12.dp))
            .pressable(onClick)
            .padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(Modifier.size(24.dp)) { drawGroupIcon(index, if (selected) Color.White else c.dim) }
        Text(title, color = fg, fontSize = HudType.Title, fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 14.dp))
    }
}

@Composable
private fun SearchField(value: String, onChange: (String) -> Unit, modifier: Modifier) {
    val c = LocalSet.current
    Row(
        modifier.height(52.dp).background(c.seg, RoundedCornerShape(12.dp)).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Canvas(Modifier.size(22.dp)) { drawSearch(c.dim) }
        Box(Modifier.weight(1f).padding(start = 12.dp), contentAlignment = Alignment.CenterStart) {
            if (value.isEmpty()) Text("Cari pengaturan", color = c.dim, fontSize = HudType.Body)
            BasicTextField(
                value = value, onValueChange = onChange, singleLine = true,
                textStyle = TextStyle(color = c.text, fontSize = HudType.Body),
                cursorBrush = SolidColor(c.accent),
                modifier = Modifier.fillMaxWidth()
            )
        }
        if (value.isNotEmpty()) Box(Modifier.size(36.dp).pressable { onChange("") }, contentAlignment = Alignment.Center) {
            Canvas(Modifier.size(16.dp)) { drawHudIcon(HudIcon.CLOSE, c.dim) }
        }
    }
}

@Composable
private fun ToggleRow(title: String, sub: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    val c = LocalSet.current
    Row(
        Modifier.fillMaxWidth().heightIn(min = 64.dp).pressable { onChange(!checked) }.padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Toggle(checked)
        Column(Modifier.padding(start = 20.dp).weight(1f)) {
            Text(title, color = c.text, fontSize = HudType.Title, fontWeight = FontWeight.Bold)
            if (sub != null) Text(sub, color = c.dim, fontSize = HudType.Caption, lineHeight = 18.sp)
        }
    }
}

@Composable
private fun Toggle(on: Boolean) {
    val c = LocalSet.current
    val track by animateColorAsState(if (on) c.accent else c.seg, tween(150), label = "trk")
    val x by animateDpAsState(if (on) 28.dp else 4.dp, tween(150), label = "knob")
    Box(Modifier.size(width = 56.dp, height = 32.dp).background(track, RoundedCornerShape(16.dp))) {
        Box(Modifier.offset(x = x, y = 4.dp).size(24.dp).background(Color.White, CircleShape))
    }
}

/** Pilihan bersegmen; [selected] −1 = belum ada yang cocok. */
@Composable
private fun Segmented(title: String?, options: List<String>, selected: Int, sub: String?, onSelect: (Int) -> Unit) {
    val c = LocalSet.current
    Column(Modifier.padding(vertical = 6.dp)) {
        if (title != null) Text(title, color = c.text, fontSize = HudType.Title, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(bottom = 8.dp))
        Row(Modifier.background(c.seg, RoundedCornerShape(12.dp)).padding(4.dp)) {
            options.forEachIndexed { i, o ->
                val on = i == selected
                Box(
                    Modifier
                        .widthIn(min = 112.dp)
                        .height(44.dp)
                        .background(if (on) c.segOn else Color.Transparent, RoundedCornerShape(10.dp))
                        .pressable { onSelect(i) }
                        .padding(horizontal = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(o, color = if (on) c.text else c.dim, fontSize = HudType.Body,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
        if (sub != null) Text(sub, color = c.dim, fontSize = HudType.Caption, modifier = Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun PillButton2(label: String, primary: Boolean, onClick: () -> Unit) {
    val c = LocalSet.current
    Box(
        Modifier
            .height(48.dp)
            .widthIn(min = 104.dp)
            .background(if (primary) c.accent else c.seg, RoundedCornerShape(24.dp))
            .pressable(onClick)
            .padding(horizontal = 20.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (primary) Color.White else c.text, fontSize = HudType.Body, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun ListRow(title: String, action: String, active: Boolean, onClick: () -> Unit) {
    val c = LocalSet.current
    Row(
        Modifier.fillMaxWidth().height(52.dp).background(c.card, RoundedCornerShape(12.dp)).pressable(onClick).padding(horizontal = 16.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(title, color = c.text, fontSize = HudType.Body, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        Text(action, color = if (active) c.accent else c.dim, fontSize = HudType.Caption, fontWeight = FontWeight.SemiBold)
    }
}

/**
 * v1.5 (G5, pola Figma "Cruise Follow Distance"): − nilai + untuk angka kecil — lebih mudah disentuh tepat
 * daripada slider di head unit. Tombol mati di batas.
 */
@Composable
private fun Stepper(title: String, sub: String?, value: Int, spec: StepperSpec, onChange: (Int) -> Unit) {
    val c = LocalSet.current
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, color = c.text, fontSize = HudType.Title, fontWeight = FontWeight.Bold)
            if (sub != null) Text(sub, color = c.dim, fontSize = HudType.Caption)
        }
        Row(Modifier.background(c.seg, RoundedCornerShape(12.dp)).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            val canDec = value > spec.min
            val canInc = value < spec.max
            Box(
                Modifier.size(width = 60.dp, height = 48.dp)
                    .background(if (canDec) c.segOn else Color.Transparent, RoundedCornerShape(10.dp))
                    .then(if (canDec) Modifier.pressable { onChange(spec.dec(value)) } else Modifier),
                contentAlignment = Alignment.Center
            ) { Text("−", color = if (canDec) c.text else c.dim, fontSize = HudType.H4, fontWeight = FontWeight.Bold) }
            Text("$value", color = c.text, fontSize = HudType.Title, fontWeight = FontWeight.Bold, style = HudNumberStyle,
                modifier = Modifier.widthIn(min = 96.dp).padding(horizontal = 8.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            Box(
                Modifier.size(width = 60.dp, height = 48.dp)
                    .background(if (canInc) c.segOn else Color.Transparent, RoundedCornerShape(10.dp))
                    .then(if (canInc) Modifier.pressable { onChange(spec.inc(value)) } else Modifier),
                contentAlignment = Alignment.Center
            ) { Text("+", color = if (canInc) c.text else c.dim, fontSize = HudType.H4, fontWeight = FontWeight.Bold) }
        }
    }
}

@Composable
private fun LinkText(text: String, onClick: () -> Unit) {
    Text(text, color = LocalSet.current.accent, fontSize = HudType.Body, fontWeight = FontWeight.Bold,
        modifier = Modifier.pressable(onClick).padding(vertical = 6.dp))
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, color = LocalSet.current.text, fontSize = HudType.H4, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
}

@Composable
private fun Divider() {
    Box(Modifier.padding(vertical = 10.dp).fillMaxWidth().height(1.dp).background(LocalSet.current.line))
}

@Composable
private fun Hint(text: String) {
    Text(text, color = LocalSet.current.dim, fontSize = HudType.Caption, lineHeight = 20.sp)
}

@Composable
private fun Value(label: String, value: String) {
    val c = LocalSet.current
    Row(Modifier.padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = c.dim, fontSize = HudType.Body, modifier = Modifier.width(300.dp))
        Text(value, color = c.text, fontSize = HudType.Title, fontWeight = FontWeight.Bold)
    }
}

@Composable
private fun LabeledSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    format: String,
    steps: Int = 0,
    onChange: (Float) -> Unit
) {
    val c = LocalSet.current
    Column(Modifier.padding(top = 6.dp)) {
        Row {
            Text(label, color = c.text, fontSize = HudType.Title, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Text(String.format(Locale.US, format, value), color = c.text, fontSize = HudType.Title, fontWeight = FontWeight.Bold,
                style = HudNumberStyle)
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onChange,
            valueRange = range,
            steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = c.accent,
                activeTrackColor = c.accent,
                inactiveTrackColor = c.seg
            ),
            modifier = Modifier.fillMaxWidth().height(48.dp)
        )
    }
}

// ---------------------------------------------------------------------------------------------------------------
// Ikon sidebar (garis sederhana, tanpa material-icons)

private fun DrawScope.drawSearch(col: Color) {
    val s = size.width
    val sw = s * 0.11f
    drawCircle(col, radius = s * 0.3f, center = Offset(s * 0.42f, s * 0.42f), style = Stroke(width = sw))
    drawLine(col, Offset(s * 0.64f, s * 0.64f), Offset(s * 0.92f, s * 0.92f), strokeWidth = sw, cap = StrokeCap.Round)
}

private fun DrawScope.drawGroupIcon(index: Int, col: Color) {
    val s = size.minDimension
    val cx = size.width / 2f
    val cy = size.height / 2f
    val sw = s * 0.09f
    val st = Stroke(width = sw, cap = StrokeCap.Round)
    when (index) {
        SettingsCatalog.ALERTS -> {        // segitiga + tanda seru
            drawPath(Path().apply {
                moveTo(cx, cy - s * 0.40f); lineTo(cx + s * 0.44f, cy + s * 0.36f); lineTo(cx - s * 0.44f, cy + s * 0.36f); close()
            }, col, style = st)
            drawLine(col, Offset(cx, cy - s * 0.12f), Offset(cx, cy + s * 0.10f), sw, StrokeCap.Round)
            drawCircle(col, sw * 0.6f, Offset(cx, cy + s * 0.24f))
        }
        SettingsCatalog.ASSIST -> {        // gelembung bicara
            drawRoundRect(col, Offset(cx - s * 0.42f, cy - s * 0.36f), androidx.compose.ui.geometry.Size(s * 0.84f, s * 0.56f),
                androidx.compose.ui.geometry.CornerRadius(s * 0.14f), style = st)
            drawLine(col, Offset(cx - s * 0.18f, cy + s * 0.20f), Offset(cx - s * 0.26f, cy + s * 0.40f), sw, StrokeCap.Round)
            for (k in -1..1) drawCircle(col, sw * 0.6f, Offset(cx + k * s * 0.18f, cy - s * 0.08f))
        }
        SettingsCatalog.DISPLAY -> {       // matahari setengah (tema)
            drawCircle(col, s * 0.22f, Offset(cx, cy), style = st)
            for (k in 0 until 8) {
                val a = k * Math.PI / 4
                val dx = kotlin.math.cos(a).toFloat(); val dy = kotlin.math.sin(a).toFloat()
                drawLine(col, Offset(cx + dx * s * 0.34f, cy + dy * s * 0.34f), Offset(cx + dx * s * 0.44f, cy + dy * s * 0.44f), sw, StrokeCap.Round)
            }
        }
        SettingsCatalog.MAP_NAV -> drawHudIcon(HudIcon.MAP, col)
        SettingsCatalog.SPEED -> {         // speedometer
            drawArc(col, 150f, 240f, false, Offset(cx - s * 0.40f, cy - s * 0.36f),
                androidx.compose.ui.geometry.Size(s * 0.80f, s * 0.80f), style = st)
            drawLine(col, Offset(cx, cy + s * 0.04f), Offset(cx + s * 0.20f, cy - s * 0.18f), sw, StrokeCap.Round)
        }
        SettingsCatalog.RECORD -> {        // tombol rekam
            drawCircle(col, s * 0.40f, Offset(cx, cy), style = st)
            drawCircle(col, s * 0.18f, Offset(cx, cy))
        }
        SettingsCatalog.CALIB -> drawHudIcon(HudIcon.CAMERA, col)
        else -> {                          // roda gigi
            drawCircle(col, s * 0.26f, Offset(cx, cy), style = st)
            drawCircle(col, s * 0.08f, Offset(cx, cy))
            for (k in 0 until 6) {
                val a = k * Math.PI / 3
                val dx = kotlin.math.cos(a).toFloat(); val dy = kotlin.math.sin(a).toFloat()
                drawLine(col, Offset(cx + dx * s * 0.30f, cy + dy * s * 0.30f), Offset(cx + dx * s * 0.44f, cy + dy * s * 0.44f), sw * 1.3f, StrokeCap.Round)
            }
        }
    }
}

/** v1.5 (G5): rentang + langkah stepper (murni, diuji JVM). Nilai lama di luar kisi dibulatkan ke kisi saat diubah. */
data class StepperSpec(val min: Int, val max: Int, val step: Int) {
    fun inc(v: Int): Int = snap(v + step)
    fun dec(v: Int): Int = snap(v - step)
    fun snap(v: Int): Int {
        val c = v.coerceIn(min, max)
        val k = Math.round((c - min).toFloat() / step)
        return (min + k * step).coerceIn(min, max)
    }

    companion object {
        val TOLERANCE = StepperSpec(0, 15, 1)
        val EVENT_KEEP = StepperSpec(20, 300, 10)
    }
}
