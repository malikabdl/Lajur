package com.customadas.ui

import com.customadas.util.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.imePadding
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.ui.input.pointer.pointerInput
import com.customadas.nav.GeocodeClient
import com.customadas.nav.Place
import com.customadas.nav.PlaceStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Lembar navigasi (v1.0): cari tujuan (Nominatim), favorit Rumah/Kantor, tujuan terakhir, dan dua tombol mulai:
 * OSM saja, atau OSM + app eksternal (Google Maps/Waze). Mengetik hanya saat berhenti (< 5 km/h).
 */
@Composable
fun NavSheet(
    pal: HudPalette,
    speedKmh: Float,
    places: PlaceStore.Snapshot,
    lat: Double,
    lon: Double,
    externalLabel: String,
    navigating: Boolean,
    initialQuery: String = "",
    /** v1.5: tidak ketemu di OSM → cari teks yang sama di Google Maps / Waze (app eksternal). */
    onExternalSearch: ((String) -> Unit)? = null,
    onStart: (Place, external: Boolean) -> Unit,
    onStop: () -> Unit,
    onSaveHome: () -> Unit,
    onSaveWork: () -> Unit,
    onClose: () -> Unit
) {
    // v1.5: hysteresis — derau GPS saat parkir (4–6 km/h) dulu membuat kolom ketik aktif/nonaktif bergantian
    // (keyboard tertutup sendiri). Terkunci mulai 8 km/h, terbuka lagi di bawah 5 km/h.
    var moving by remember { mutableStateOf(speedKmh >= NavSheetRules.LOCK_KMH) }
    NavSheetRules.moving(moving, speedKmh).let { if (it != moving) moving = it }
    val keyboard = LocalSoftwareKeyboardController.current
    val focus = LocalFocusManager.current
    var notFound by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf(initialQuery) }
    var results by remember { mutableStateOf<List<Place>>(emptyList()) }
    var info by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Place?>(null) }
    val scope = rememberCoroutineScope()

    // force: pencarian dari tautan geo: (bukan mengetik) boleh saat bergerak
    fun search(force: Boolean = false) {
        if (busy) return
        if (query.isBlank()) { info = tr("Type a place name or address first", "Ketik nama tempat atau alamat dulu"); return }
        if (moving && !force) { info = tr("Stop the car to search (speed ${speedKmh.toInt()} km/h)", "Berhenti dulu untuk mencari (kecepatan ${speedKmh.toInt()} km/h)"); return }
        // v1.5: tutup keyboard supaya hasil tidak tertutup (layar penuh tanpa resize)
        keyboard?.hide(); focus.clearFocus()
        busy = true; info = tr("Searching…", "Mencari…"); notFound = false
        scope.launch {
            val r = withContext(Dispatchers.IO) { GeocodeClient.searchSmart(query, lat, lon) }
            busy = false
            val ps = r.places
            when {
                ps == null -> { results = emptyList(); info = tr("Search failed: ${r.error}", "Gagal mencari: ${r.error}"); notFound = true }
                ps.isEmpty() -> { results = emptyList(); info = tr("Not found on the OSM map. Try street + city, e.g. \"Jalan Kemang Raya, Jakarta\".", "Tidak ditemukan di peta OSM. Coba nama jalan + kota, mis. \"Jalan Kemang Raya, Jakarta\"."); notFound = true }
                else -> {
                    results = ps
                    info = if (r.usedQuery.isNotEmpty() && r.usedQuery != query.trim()) tr("Results for \"${r.usedQuery}\"", "Hasil untuk \"${r.usedQuery}\"") else ""
                }
            }
        }
    }

    // v1.1: tautan geo:…?q=teks → langsung cari
    LaunchedEffect(Unit) { if (initialQuery.isNotBlank()) search(force = true) }

    Box(Modifier.fillMaxSize().background(Color(0x66000000)).clickable(onClick = onClose), contentAlignment = Alignment.Center) {
        Column(
            Modifier
                .widthIn(max = 760.dp).fillMaxWidth(0.62f).fillMaxHeight(0.88f)
                .background(pal.card, RoundedCornerShape(24.dp))
                .border(1.dp, pal.cardBorder, RoundedCornerShape(24.dp))
                // ketukan di dalam kartu tidak menutup lembar. JANGAN clickable(enabled = false): itu menambah target
                // fokus non-aktif di atas kolom teks → TextField tidak pernah dapat fokus → keyboard tidak keluar (v1.10)
                .pointerInput(Unit) { detectTapGestures { } }
                .imePadding()
                .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Navigation", "Navigasi"), color = pal.text, fontSize = HudType.H4, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                if (navigating) SheetButton(tr("Stop navigation", "Stop navigasi"), pal, accent = true) { onStop(); onClose() }
                Box(Modifier.padding(start = 8.dp)) { SheetButton(tr("Close", "Tutup"), pal) { onClose() } }
            }

            val sel = selected
            if (sel != null) {
                // konfirmasi tujuan
                Text(sel.name, color = pal.text, fontSize = HudType.H4, fontWeight = FontWeight.SemiBold)
                if (sel.address.isNotEmpty()) Text(sel.address, color = pal.dim, fontSize = HudType.Body, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SheetButton(tr("Start (OSM)", "Mulai (OSM)"), pal, accent = true) { onStart(sel, false); onClose() }
                    SheetButton(tr("Start + $externalLabel", "Mulai + $externalLabel"), pal) { onStart(sel, true); onClose() }
                    SheetButton(tr("Back", "Kembali"), pal) { selected = null }
                }
                Text(
                    tr("OSM: blue line in 3D + voice. \"+ $externalLabel\": blue line stays, directions & voice from $externalLabel (with traffic).", "OSM: garis biru di 3D + suara. \"+ $externalLabel\": garis biru tetap, petunjuk & suara dari $externalLabel (dengan info macet)."),
                    color = pal.dim, fontSize = HudType.Caption
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        enabled = !moving,
                        singleLine = true,
                        placeholder = { Text(if (moving) tr("Stop the car to type", "Berhenti dulu untuk mengetik") else tr("Search address / place", "Cari alamat / tempat"), color = pal.dim) },
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(onSearch = { search() }),
                        colors = OutlinedTextFieldDefaults.colors(focusedTextColor = pal.text, unfocusedTextColor = pal.text,
                            disabledTextColor = pal.dim, focusedBorderColor = pal.accent, unfocusedBorderColor = pal.cardBorder),
                        modifier = Modifier.weight(1f)
                    )
                    SheetButton(if (busy) "…" else tr("SEARCH", "CARI"), pal, accent = true, enabled = !moving && !busy) { search() }
                }
                if (info.isNotEmpty()) Text(info, color = if (notFound) pal.text else pal.dim, fontSize = HudType.Body)
                if (notFound && onExternalSearch != null && query.isNotBlank()) {
                    SheetButton(tr("Search \"${query.trim().take(28)}\" in $externalLabel", "Cari \"${query.trim().take(28)}\" di $externalLabel"), pal) { onExternalSearch(query.trim()); onClose() }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FavButton(tr("Home", "Rumah"), places.home, pal, onGo = { selected = it }, onSave = onSaveHome, canSave = !lat.isNaN())
                    FavButton(tr("Work", "Kantor"), places.work, pal, onGo = { selected = it }, onSave = onSaveWork, canSave = !lat.isNaN())
                }

                val list = if (results.isNotEmpty()) results else places.recent
                Text(if (results.isNotEmpty()) tr("Results", "Hasil") else tr("Recent", "Terakhir"), color = pal.dim, fontSize = HudType.Caption)
                LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(list) { p ->
                        Column(
                            Modifier.fillMaxWidth().height(64.dp)
                                .background(pal.segment, RoundedCornerShape(14.dp))
                                .clickable { selected = p }
                                .padding(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Text(p.name, color = pal.text, fontSize = HudType.Title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(p.address, color = pal.dim, fontSize = HudType.Caption, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Text(tr("Search & routing use OpenStreetMap servers (Nominatim, OSRM): the search text and position are sent there.", "Pencarian & rute memakai server OpenStreetMap (Nominatim, OSRM): teks pencarian dan posisi dikirim ke sana."),
                    color = pal.dim, fontSize = HudType.Small)
            }
        }
    }
}

@Composable
private fun FavButton(label: String, place: Place?, pal: HudPalette, onGo: (Place) -> Unit, onSave: () -> Unit, canSave: Boolean) {
    Row(
        Modifier.background(pal.segment, RoundedCornerShape(16.dp)).padding(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SheetButton(if (place == null) tr("$label (not set)", "$label (belum)") else label, pal, accent = place != null, enabled = place != null) {
            place?.let(onGo)
        }
        Box(Modifier.padding(start = 4.dp)) {
            SheetButton(tr("Save this position", "Simpan posisi ini"), pal, enabled = canSave) { onSave() }
        }
    }
}

@Composable
private fun SheetButton(label: String, pal: HudPalette, accent: Boolean = false, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .height(56.dp)
            .background(if (accent && enabled) pal.accent else pal.segment, RoundedCornerShape(14.dp))
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, color = if (accent && enabled) Color.White else if (enabled) pal.text else pal.dim,
            fontSize = HudType.Body, fontWeight = FontWeight.Bold)
    }
}

/** v1.5: aturan kunci ketik lembar navigasi (murni, diuji JVM). */
object NavSheetRules {
    const val LOCK_KMH = 8f
    const val UNLOCK_KMH = 5f
    fun moving(wasMoving: Boolean, speedKmh: Float): Boolean =
        if (wasMoving) speedKmh >= UNLOCK_KMH else speedKmh >= LOCK_KMH
}
