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

    // ---- v1.9: data mesin ----
    const val COOLANT_PID = "0105"
    const val RPM_PID = "010C"
    const val VOLTAGE_CMD = "ATRV"
    const val PROTOCOL_CMD = "ATDPN"
    const val DTC_CMD = "03"
    /** v1.20.4: bitmap PID mode 01 yang didukung ECU (0100 = PID 01–20, 0120 = 21–40). */
    const val SUPPORTED_PIDS_CMD = "0100"
    const val SUPPORTED_PIDS_CMD_2 = "0120"

    /**
     * Jawaban `41 00 AA BB CC DD` / `41 20 …` → nomor PID yang didukung (base+1 … base+32, bit tertinggi = PID terkecil).
     * null = tidak ada jawaban yang bisa dibaca. Murni (diuji JVM).
     */
    fun parseSupportedPids(response: String, base: Int = 0): IntArray? {
        val pid = "01" + String.format(java.util.Locale.US, "%02X", base)
        val b = parsePidBytes(response, pid, 4) ?: return null
        var n = 0
        for (k in 0 until 32) if ((b[k / 8] shr (7 - k % 8)) and 1 == 1) n++
        val out = IntArray(n)
        var i = 0
        for (k in 0 until 32) if ((b[k / 8] shr (7 - k % 8)) and 1 == 1) out[i++] = base + k + 1
        return out
    }

    /**
     * Byte data jawaban mode 01 untuk [pid] ("0105" → cari "4105"), maks [n] byte. null = tidak ada / NO DATA.
     * Format sama dengan [parseSpeedKmh] (spasi/tanpa spasi, header, echo, beberapa ECU).
     */
    fun parsePidBytes(response: String, pid: String, n: Int): IntArray? {
        val key = "4" + pid.substring(1).uppercase()
        for (rawLine in response.split('\r', '\n', '>')) {
            val up = rawLine.uppercase()
            if (up.contains("NO DATA") || rawLine.contains('?')) continue
            val hex = up.filter { it in '0'..'9' || it in 'A'..'F' }
            var idx = hex.indexOf(key)
            while (idx >= 0) {
                val start = idx + key.length
                if (start + 2 * n <= hex.length) {
                    val out = IntArray(n)
                    var ok = true
                    for (k in 0 until n) {
                        val v = hex.substring(start + 2 * k, start + 2 * k + 2).toIntOrNull(16)
                        if (v == null) { ok = false; break }
                        out[k] = v
                    }
                    if (ok) return out
                }
                idx = hex.indexOf(key, idx + 1)
            }
        }
        return null
    }

    /** Suhu cairan pendingin °C (PID 05: A − 40). */
    fun parseCoolantC(response: String): Int? = parsePidBytes(response, COOLANT_PID, 1)?.let { it[0] - 40 }

    /** Putaran mesin rpm (PID 0C: (256·A + B) / 4). */
    fun parseRpm(response: String): Int? = parsePidBytes(response, RPM_PID, 2)?.let { (it[0] * 256 + it[1]) / 4 }

    /** Tegangan dari "ATRV" ("12.6V", "14,1 V") → volt; di luar 6..20 V → null. */
    fun parseVoltage(response: String): Float? {
        val m = Regex("""(\d{1,2})[.,](\d)\s*V""", RegexOption.IGNORE_CASE).find(response) ?: return null
        val v = (m.groupValues[1] + "." + m.groupValues[2]).toFloat()
        return v.takeIf { it in 6f..20f }
    }

    /** Jawaban "ATDPN" ("A6", "6", "A7") → protokol CAN (6..C)? */
    fun isCanProtocol(response: String): Boolean {
        val c = response.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }.lastOrNull() ?: return false
        return c in '6'..'9' || c in 'A'..'C'
    }

    /**
     * Kode kerusakan dari mode 03. CAN: "43 02 01 33 02 01" (byte jumlah sesudah 43); protokol lama: "43 01 33 00 00 00 00"
     * (3 kode per baris, sisa 0000). Respons multi-frame CAN ("0: 43 07 …", "1: …") digabung dulu.
     * @return daftar kode unik ("P0133"), kosong = tidak ada kode; null = jawaban tidak terbaca.
     */
    fun parseDtcs(response: String, can: Boolean): List<String>? {
        val lines = response.split('\r', '\n', '>').map { it.trim() }.filter { it.isNotEmpty() }
        if (lines.any { it.uppercase().contains("NO DATA") }) return emptyList()
        // buang baris panjang byte multi-frame ("00E") dan awalan nomor frame ("0:")
        val parts = lines.filter { !Regex("""^[0-9A-Fa-f]{3}$""").matches(it) }
            .map { it.replace(Regex("""^[0-9A-Fa-f]:\s*"""), "") }
        val out = LinkedHashSet<String>()
        var found = false
        if (can) {
            val hex = parts.joinToString("") { l -> l.uppercase().filter { it in '0'..'9' || it in 'A'..'F' } }
            val i = hex.indexOf("43")
            if (i < 0) return null
            found = true
            val count = hex.substring(i + 2).take(2).toIntOrNull(16) ?: 0
            var p = i + 4
            for (k in 0 until count) {
                if (p + 4 > hex.length) break
                decodeDtc(hex.substring(p, p + 4))?.let { out.add(it) }
                p += 4
            }
        } else {
            for (l in parts) {
                val hex = l.uppercase().filter { it in '0'..'9' || it in 'A'..'F' }
                if (!hex.startsWith("43")) continue
                found = true
                var p = 2
                while (p + 4 <= hex.length) { decodeDtc(hex.substring(p, p + 4))?.let { out.add(it) }; p += 4 }
            }
        }
        return if (found) out.toList() else null
    }

    /** "0133" → "P0133"; "0000" → null. Bit 7-6 byte pertama: P/C/B/U. */
    fun decodeDtc(fourHex: String): String? {
        val v = fourHex.toIntOrNull(16) ?: return null
        if (v == 0) return null
        val a = v shr 8; val b = v and 0xFF
        val sys = "PCBU"[(a shr 6) and 3]
        return sys + ((a shr 4) and 3).toString() + "%X".format(a and 0xF) + "%02X".format(b)
    }

    /** Nama perangkat Bluetooth yang umum dipakai adaptor ELM327. */
    fun looksLikeObd(name: String?): Boolean {
        val n = name?.uppercase() ?: return false
        return OBD_NAME_HINTS.any { n.contains(it) }
    }

    private val OBD_NAME_HINTS = listOf("OBD", "ELM", "V-LINK", "VLINK", "KONNWEI", "VGATE", "ICAR", "CAN OBD")
}
