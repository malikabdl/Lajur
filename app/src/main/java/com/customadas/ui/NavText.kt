package com.customadas.ui

/**
 * Teks kartu belokan v1.3 (murni & diuji): judul = nama jalan ringkas ("Jl. …"), sub-judul = instruksi tanpa
 * "ke/menuju/melalui <jalan>". Tanpa nama jalan → judul = instruksi penuh, sub-judul kosong.
 */
object NavText {
    private val PREFIX = Regex("^(Jalan|JALAN|jalan)\\s+")

    /** "Jalan Mohammad Husni Thamrin" → "Jl. Mohammad Husni Thamrin". */
    fun shortRoad(road: String): String = road.trim().replace(PREFIX, "Jl. ")

    fun title(instruction: String, roadName: String): String =
        if (roadName.isBlank()) instruction.trim() else shortRoad(roadName)

    fun subtitle(instruction: String, roadName: String): String {
        val ins = instruction.trim()
        val road = roadName.trim()
        if (road.isEmpty()) return ""
        for (w in CONNECTORS) {
            val tail = " $w $road"
            if (ins.endsWith(tail)) return ins.dropLast(tail.length).trimEnd(',', ' ')
        }
        if (ins == road) return ""
        // Instruksi tidak menyebut jalan (mis. "Belok kiri") → tampilkan apa adanya
        return if (ins.contains(road)) ins.replace(road, "").replace(Regex("\\s{2,}"), " ").trim().trimEnd(',', ' ') else ins
    }

    private val CONNECTORS = listOf("ke", "menuju", "melalui", "onto", "toward", "on")
}
