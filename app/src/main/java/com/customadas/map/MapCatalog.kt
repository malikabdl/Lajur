package com.customadas.map

import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * v1.22: daftar peta offline yang bisa diunduh dari dalam app (Pengaturan → Peta & navigasi → Peta offline).
 * File `.ljmap` + `catalog.json` dihosting sebagai aset GitHub Release tag tetap [TAG] di repo publik
 * (dibuat & diunggah oleh `scripts/offline_map/publish_maps.py`; ubah skema bersamaan).
 *
 * Skema `catalog.json`:
 * `{"version":1,"regions":[{"id":"java","name_en":"Java","name_id":"Pulau Jawa","file":"jawa.ljmap",
 *   "bytes":546000000,"sha256":"<64 hex>","snapshot":"2026-12-13"}]}`
 *
 * Keamanan: alamat unduhan selalu [BASE_URL] + nama file yang lolos [FILE_RE], bukan URL dari katalog, jadi katalog
 * tidak bisa mengarahkan app ke server lain. Privasi: GitHub hanya melihat IP + wilayah yang diunduh, tanpa GPS.
 */
data class MapRegion(
    val id: String,
    val nameEn: String,
    val nameId: String,
    val file: String,
    val bytes: Long,
    val sha256: String,
    /** Tanggal data OSM, `YYYY-MM-DD` (UTC). */
    val snapshot: String
) {
    val url: String get() = MapCatalog.BASE_URL + file
    val snapshotMs: Long get() = MapCatalog.dateMs(snapshot) ?: 0L
}

object MapCatalog {
    const val TAG = "maps"
    const val BASE_URL = "https://github.com/malikabdl/Lajur/releases/download/$TAG/"
    const val CATALOG_URL = BASE_URL + "catalog.json"

    /** Nama file aman: huruf kecil/angka/`_`/`-`, berakhiran `.ljmap`, tanpa garis miring. */
    val FILE_RE = Regex("^[a-z0-9][a-z0-9_-]{0,40}\\.ljmap$")
    private val SHA_RE = Regex("^[0-9a-f]{64}$")
    private val DATE_RE = Regex("^\\d{4}-\\d{2}-\\d{2}$")
    /** Batas masuk akal satu wilayah (GitHub Release maks 2 GB per aset). */
    const val MAX_BYTES = 2_100_000_000L

    enum class Status { NOT_INSTALLED, INSTALLED, UPDATE }

    /** Wilayah yang valid saja (yang tidak valid dilewati). Katalog rusak / versi lain → daftar kosong. */
    fun parse(json: String): List<MapRegion> {
        val root = try { JSONObject(json) } catch (_: Exception) { return emptyList() }
        if (root.optInt("version", 0) != 1) return emptyList()
        val arr = root.optJSONArray("regions") ?: return emptyList()
        val out = ArrayList<MapRegion>(arr.length())
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val r = MapRegion(
                id = o.optString("id"),
                nameEn = o.optString("name_en"),
                nameId = o.optString("name_id"),
                file = o.optString("file"),
                bytes = o.optLong("bytes", -1L),
                sha256 = o.optString("sha256").lowercase(Locale.ROOT),
                snapshot = o.optString("snapshot")
            )
            if (!valid(r) || !seen.add(r.file)) continue
            out += r
        }
        return out
    }

    fun valid(r: MapRegion): Boolean =
        r.id.isNotBlank() && r.nameEn.isNotBlank() && r.nameId.isNotBlank() &&
            FILE_RE.matches(r.file) && r.bytes in 1..MAX_BYTES && SHA_RE.matches(r.sha256) &&
            dateMs(r.snapshot) != null

    /** `YYYY-MM-DD` (UTC) → epoch ms; null bila tidak valid. */
    fun dateMs(date: String): Long? {
        if (!DATE_RE.matches(date)) return null
        return try {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC"); isLenient = false
            }.parse(date)?.time
        } catch (_: Exception) { null }
    }

    /**
     * [installedSnapshotMs] = tanggal data file yang terpasang (null = belum ada). Pembaruan hanya bila data katalog
     * lebih baru dari yang terpasang (file buatan sendiri yang lebih baru tidak ditawari "turun versi").
     */
    fun status(region: MapRegion, installedSnapshotMs: Long?): Status = when {
        installedSnapshotMs == null -> Status.NOT_INSTALLED
        region.snapshotMs > installedSnapshotMs -> Status.UPDATE
        else -> Status.INSTALLED
    }
}
