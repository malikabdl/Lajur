package com.customadas.nav

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Favorit (Rumah, Kantor) + 10 tujuan terakhir di `filesDir/nav/places.json` (v1.0). Hanya disimpan lokal.
 * Thread-safe sederhana (synchronized); dibaca UI, ditulis saat navigasi dimulai / favorit disimpan.
 */
class PlaceStore(private val file: File) {

    data class Snapshot(val home: Place?, val work: Place?, val recent: List<Place>)

    @Volatile var snapshot: Snapshot = load()
        private set

    @Synchronized fun setHome(p: Place?) { snapshot = snapshot.copy(home = p); save() }
    @Synchronized fun setWork(p: Place?) { snapshot = snapshot.copy(work = p); save() }

    @Synchronized fun addRecent(p: Place) {
        val list = ArrayList<Place>(MAX_RECENT)
        list.add(p)
        for (q in snapshot.recent) if (!same(q, p) && list.size < MAX_RECENT) list.add(q)
        snapshot = snapshot.copy(recent = list)
        save()
    }

    private fun same(a: Place, b: Place) = Math.abs(a.lat - b.lat) < 1e-4 && Math.abs(a.lon - b.lon) < 1e-4

    private fun load(): Snapshot = try {
        if (!file.exists()) Snapshot(null, null, emptyList()) else fromJson(file.readText())
    } catch (e: Exception) {
        Snapshot(null, null, emptyList())
    }

    private fun save() {
        file.parentFile?.mkdirs()
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(toJson(snapshot))
        tmp.renameTo(file)
    }

    companion object {
        const val MAX_RECENT = 10

        fun toJson(s: Snapshot): String {
            fun p(x: Place) = JSONObject().put("name", x.name).put("address", x.address).put("lat", x.lat).put("lon", x.lon)
            val o = JSONObject()
            s.home?.let { o.put("home", p(it)) }
            s.work?.let { o.put("work", p(it)) }
            o.put("recent", JSONArray().also { a -> s.recent.forEach { a.put(p(it)) } })
            return o.toString()
        }

        fun fromJson(json: String): Snapshot {
            val o = JSONObject(json)
            fun p(x: JSONObject?) = x?.let { Place(it.optString("name"), it.optString("address"), it.getDouble("lat"), it.getDouble("lon")) }
            val rec = o.optJSONArray("recent")
            val list = ArrayList<Place>()
            if (rec != null) for (i in 0 until rec.length()) p(rec.optJSONObject(i))?.let { list.add(it) }
            return Snapshot(p(o.optJSONObject("home")), p(o.optJSONObject("work")), list.take(MAX_RECENT))
        }
    }
}
