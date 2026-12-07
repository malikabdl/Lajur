package com.customadas.util

/**
 * Parser respons ELM327 (OBD-II) — murni, diuji di JVM.
 *
 * Mode 01 PID 0D = kecepatan kendaraan, 1 byte, km/h. Respons umum:
 *   "41 0D 3C"            (spasi, ATS1)
 *   "410D3C"              (ATS0)
 *   "7E8 03 41 0D 3C"     (header aktif, ATH1)
 *   "010D\r41 0D 3C\r\r>" (echo aktif)
 *   "SEARCHING...\r41 0D 00"
 *   "NO DATA", "UNABLE TO CONNECT", "?" -> null
 * Bila beberapa ECU menjawab, diambil jawaban valid pertama.
 */
object Elm327 {

    /** Perintah inisialisasi: reset, echo off, linefeed off, spasi off, header off, protokol otomatis. */
    val INIT_COMMANDS = listOf("ATZ", "ATE0", "ATL0", "ATS0", "ATH0", "ATSP0")
    const val SPEED_PID = "010D"

    fun parseSpeedKmh(response: String): Int? {
        for (rawLine in response.split('\r', '\n', '>')) {
            val hex = rawLine.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }
            if (rawLine.uppercase().contains("NO DATA") || rawLine.contains('?')) continue
            // cari "410D" lalu 1 byte data
            var idx = hex.indexOf("410D")
            while (idx >= 0) {
                // offset boleh ganjil: header CAN 3 digit (mis. "7E8") menggeser posisi
                if (idx + 6 <= hex.length) {
                    val v = hex.substring(idx + 4, idx + 6).toIntOrNull(16)
                    if (v != null) return v
                }
                idx = hex.indexOf("410D", idx + 1)
            }
        }
        return null
    }

    /** Nama perangkat Bluetooth yang umum dipakai adaptor ELM327. */
    fun looksLikeObd(name: String?): Boolean {
        val n = name?.uppercase() ?: return false
        return OBD_NAME_HINTS.any { n.contains(it) }
    }

    private val OBD_NAME_HINTS = listOf("OBD", "ELM", "V-LINK", "VLINK", "KONNWEI", "VGATE", "ICAR", "CAN OBD")
}
