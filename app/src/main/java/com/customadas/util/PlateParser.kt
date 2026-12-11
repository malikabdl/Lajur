package com.customadas.util

import java.util.Locale

/**
 * v1.20.1: Parser & auto-koreksi plat nomor Indonesia (TNKB) dari hasil OCR mentah.
 * Format resmi: `[Kode Wilayah 1-2 huruf] [Nomor 1-4 angka] [Seri 0-3 huruf]`, mis. `B 1234 ABC`, `DK 88 XY`.
 *
 * Otomatis mengoreksi kesalahan karakter OCR yang umum berdasarkan posisi wajib huruf/angka
 * (`0↔O`, `1↔I/L`, `2↔Z`, `5↔S`, `8↔B`) serta membuang teks bulan-tahun pajak (`08·28`) & merek mobil.
 * Murni Kotlin (diuji JVM).
 */
object PlateParser {

    private val VALID_PREFIXES = setOf(
        // Jawa & Madura
        "A", "B", "D", "E", "F", "G", "H", "K", "L", "M", "N", "P", "R", "S", "T", "W", "Z",
        "AA", "AB", "AD", "AE", "AG",
        // Sumatera
        "BA", "BB", "BD", "BE", "BG", "BH", "BK", "BL", "BM", "BN", "BP",
        // Bali & Nusa Tenggara
        "DK", "DR", "EA", "EB", "ED", "DH",
        // Kalimantan
        "DA", "KB", "KH", "KT", "KU",
        // Sulawesi
        "DB", "DC", "DD", "DL", "DM", "DN", "DP", "DT", "DW",
        // Maluku & Papua
        "DE", "DG", "PA", "PB", "DS",
        // Khusus / Diplomatik
        "RI", "CD", "CC"
    )

    private val IGNORE_WORDS = setOf(
        "TOYOTA", "HONDA", "SUZUKI", "DAIHATSU", "MITSUBISHI", "NISSAN", "MAZDA", "HYUNDAI",
        "WULING", "CHERY", "AVANZA", "XENIA", "INNOVA", "FORTUNER", "PAJERO", "BRIO", "JAZZ",
        "HRV", "CRV", "XPANDER", "ERTIGA", "RUSH", "TERIOS", "CALYA", "SIGRA", "AGYA", "AYLA",
        "BINTANG", "TURBO", "HYBRID", "AUTOMATIC", "INDONESIA", "POLRI"
    )

    private val EXPIRY_RE = Regex("^\\d{2}[.\\-·\\s:]\\d{2}$")

    /**
     * Ekstrak kandidat plat nomor Indonesia dari baris-baris teks OCR.
     * Diurutkan dari skor keyakinan tertinggi (kode wilayah valid + 4 digit + seri 2-3 huruf).
     */
    fun extractPlates(lines: List<String>): List<String> {
        val scored = LinkedHashMap<String, Int>()
        for (rawLine in lines) {
            val cleaned = rawLine.uppercase(Locale.US)
                .replace(Regex("[^A-Z0-9\\s.\\-·]"), " ")
                .trim()
            if (cleaned.isEmpty() || EXPIRY_RE.matches(cleaned)) continue

            val tokens = cleaned.split(Regex("[\\s.\\-·]+")).filter { it.isNotEmpty() && it !in IGNORE_WORDS }
            if (tokens.isEmpty()) continue

            // Cari kandidat terbaik di baris ini (prioritaskan kecocokan penuh sebelum sub-jendela)
            val lineHits = LinkedHashMap<String, Int>()
            tryBestSplit(tokens.joinToString(""), lineHits)
            if (lineHits.isEmpty()) {
                for (i in tokens.indices) {
                    if (i + 2 < tokens.size) tryBestSplit(tokens[i] + tokens[i + 1] + tokens[i + 2], lineHits)
                    if (i + 1 < tokens.size) tryBestSplit(tokens[i] + tokens[i + 1], lineHits)
                    tryBestSplit(tokens[i], lineHits)
                }
            }
            val best = lineHits.maxByOrNull { it.value }
            if (best != null) {
                val prev = scored[best.key]
                if (prev == null || best.value > prev) scored[best.key] = best.value
            }
        }
        return scored.entries.sortedByDescending { it.value }.map { it.key }
    }

    private fun tryBestSplit(compact: String, out: MutableMap<String, Int>) {
        // Panjang plat Indonesia: min 2 ("RI1"), maks 9 ("AB1234XYZ")
        if (compact.length !in 2..9) return
        if (compact in IGNORE_WORDS) return

        var bestPlate: String? = null
        var bestScore = Int.MIN_VALUE

        for (pLen in 1..2) {
            if (pLen >= compact.length) continue
            val rawPrefix = compact.substring(0, pLen)
            val prefix = toLetters(rawPrefix) ?: continue
            if (prefix !in VALID_PREFIXES) continue

            val rest = compact.substring(pLen)
            for (nLen in 1..4) {
                if (nLen > rest.length) continue
                val sLen = rest.length - nLen
                if (sLen > 3) continue
                val rawNum = rest.substring(0, nLen)
                val num = toDigits(rawNum) ?: continue
                if (num.startsWith("0")) continue

                val rawSuf = rest.substring(nLen)
                val suffix = if (sLen == 0) "" else (toLetters(rawSuf) ?: continue)

                val edits = countDiff(rawPrefix, prefix) + countDiff(rawNum, num) + countDiff(rawSuf, suffix)
                if (edits > 2) continue
                if (nLen == 1 && sLen == 0 && prefix != "RI" && prefix != "CD" && prefix != "CC") continue
                val origDigits = rawNum.count { it.isDigit() }
                if (origDigits * 2 < nLen) continue

                val formatted = if (suffix.isEmpty()) "$prefix $num" else "$prefix $num $suffix"
                var score = 100 - edits * 35
                if (nLen == 4) score += 25 else if (nLen == 3) score += 12
                if (sLen in 2..3) score += 20 else if (sLen == 1) score += 8
                if (prefix == "RI" || prefix == "CD" || prefix == "CC") score += 15
                else if (prefix.length == 2) score += 6

                if (score > bestScore) {
                    bestScore = score
                    bestPlate = formatted
                }
            }
        }
        val bp = bestPlate ?: return
        val prev = out[bp]
        if (prev == null || bestScore > prev) out[bp] = bestScore
    }

    private fun toLetters(s: String): String? {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            val mapped = when (ch) {
                in 'A'..'Z' -> ch
                '0' -> 'O'
                '1' -> 'I'
                '2' -> 'Z'
                '4' -> 'A'
                '5' -> 'S'
                '6' -> 'G'
                '8' -> 'B'
                else -> return null
            }
            sb.append(mapped)
        }
        return sb.toString()
    }

    private fun toDigits(s: String): String? {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            val mapped = when (ch) {
                in '0'..'9' -> ch
                'O', 'Q', 'D' -> '0'
                'I', 'L' -> '1'
                'Z' -> '2'
                'A' -> '4'
                'S' -> '5'
                'G' -> '6'
                'T' -> '7'
                'B' -> '8'
                else -> return null
            }
            sb.append(mapped)
        }
        return sb.toString()
    }

    private fun countDiff(a: String, b: String): Int {
        var d = 0
        for (i in a.indices) if (a[i] != b[i]) d++
        return d
    }
}
