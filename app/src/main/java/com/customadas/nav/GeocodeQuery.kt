package com.customadas.nav

/**
 * v1.5: variasi teks pencarian untuk alamat Indonesia. Nominatim memberi 0 hasil untuk alamat lengkap gaya Google
 * ("Jl. Kemang Raya No. 10, RT.1/RW.2, Bangka, Kec. Mampang Prpt., Kota Jakarta Selatan") tetapi menemukan
 * "Jalan Kemang Raya, Jakarta Selatan" (diuji 2026-12-06). Dicoba berurutan sampai ada hasil. Murni (diuji JVM).
 */
object GeocodeQuery {
    const val MAX_VARIANTS = 4

    private val HOUSE_NO = Regex("""\b(No|Nomor|Nmr)\.?\s*[0-9]+[A-Za-z0-9/\-]*""", RegexOption.IGNORE_CASE)
    private val RT_RW = Regex("""\bR[TW]\.?\s*0*[0-9]+(\s*/\s*R[TW]\.?\s*0*[0-9]+)?""", RegexOption.IGNORE_CASE)
    private val POSTAL = Regex("""\b[0-9]{5}\b""")
    private val ADMIN_PREFIX = Regex(
        """^(Kec\.?|Kecamatan|Kel\.?|Kelurahan|Desa|Kota|Kab\.?|Kabupaten|Prov\.?|Provinsi|Daerah Khusus Ibukota|Daerah Istimewa|DKI)\s+""",
        RegexOption.IGNORE_CASE
    )
    private val JALAN = Regex("""^(Jl|Jln|Jalan)\.?\s+""", RegexOption.IGNORE_CASE)
    private val GANG = Regex("""^Gg\.?\s+""", RegexOption.IGNORE_CASE)
    private val SPACES = Regex("""\s+""")

    /** Bagian alamat yang sudah dibersihkan (tanpa nomor rumah, RT/RW, kode pos, awalan wilayah, "Indonesia"). */
    fun parts(query: String): List<String> =
        query.split(',').map { cleanPart(it) }.filter { it.isNotEmpty() && !it.equals("Indonesia", ignoreCase = true) }

    private fun cleanPart(raw: String): String {
        var s = raw.replace(HOUSE_NO, " ").replace(RT_RW, " ").replace(POSTAL, " ")
        s = s.replace(SPACES, " ").trim().trim('.', '-', '/', ' ')
        s = s.replace(ADMIN_PREFIX, "")
        s = s.replace(JALAN, "Jalan ").replace(GANG, "Gang ")
        return s.trim()
    }

    /**
     * Urutan coba: teks asli → semua bagian bersih → jalan + kota (bagian terakhir) → jalan saja; tanpa duplikat,
     * maks [MAX_VARIANTS] (= maks 4 permintaan, ±4,5 s dengan batas 1/s Nominatim). "Jalan saja" hanya bila ≥ 4 huruf.
     */
    fun variants(query: String): List<String> {
        val raw = query.replace(SPACES, " ").trim()
        if (raw.isEmpty()) return emptyList()
        val p = parts(raw)
        val out = LinkedHashSet<String>()
        out.add(raw)
        if (p.isNotEmpty()) {
            out.add(p.joinToString(", "))
            if (p.size >= 2) out.add(p.first() + ", " + p.last())
            if (p.first().length >= 4) out.add(p.first())
        }
        return out.take(MAX_VARIANTS)
    }
}
