package com.customadas.render

import java.nio.FloatBuffer

/**
 * Bentuk 3D per kelas dari beberapa instance kotak (v0.8.1) — menggantikan "kotak polos" untuk orang, motor,
 * sepeda, lampu lalu lintas dan rambu stop, dan menambah roda/lampu belakang pada kendaraan.
 *
 * Semua bagian memakai mesh kotak statis yang sama (instanced, 1 draw call) → tanpa VBO baru dan tanpa alokasi
 * di onDrawFrame. Satu instance = [INST_FLOATS] float: x, y, z0, lebar, panjang, tinggi, r, g, b, a,
 * radius sudut rx, ry, rz, susutX, susutY, geserY (kotak x,y ∈ [-w/2, w/2] × [-l/2, l/2], z ∈ [z0, z0+h];
 * y = maju, sisi y negatif menghadap kamera).
 *
 * v1.6 sudut tumpul ([RoundedBoxMesh]): [box] membulatkan sudut otomatis (≤ [AUTO_R]); [rbox] memberi radius per
 * sumbu (ban = silinder, kepala = bola, badan mobil membulat) + kabin meruncing ke atas (kaca depan miring).
 *
 * lowPoly (termal HOT/CRITICAL): kendaraan = badan saja, kelas lain = satu kotak (perilaku lama).
 */
object ObjectShapes {

    const val INST_FLOATS = 16

    /** Radius sudut otomatis maksimum [box] (meter) dan pecahannya dari sisi terpendek. */
    const val AUTO_R = 0.06f
    private const val AUTO_FRAC = 0.25f

    /** Jumlah instance maksimum satu objek (truk penuh: muatan, kabin, kaca depan, 6 roda, 2 lampu belakang). */
    const val MAX_PARTS = 11

    // Warna bagian netral
    private const val TIRE = 0.10f
    private const val POLE = 0.55f
    private const val DARK_GLASS = 0.13f

    /**
     * Tambahkan bentuk objek kelas [cls] (0..7, sama dengan FusedObject.classId) di (x, y).
     * [w], [l], [h] = dimensi kelas (meter). Mengembalikan jumlah instance baru; tidak pernah melewati [cap].
     */
    fun add(
        buf: FloatBuffer, n: Int, cap: Int, cls: Int, x: Float, y: Float,
        w: Float, l: Float, h: Float, r: Float, g: Float, b: Float, lowPoly: Boolean, lit: Boolean = false,
        tlOverhead: Boolean = false, tlActive: Int = 0, kerbX: Float = TL_KERB_X, oncoming: Boolean = false
    ): Int = when (cls) {
        1 -> car(buf, n, cap, x, y, w, l, h, r, g, b, lowPoly, lit, oncoming)
        2 -> truck(buf, n, cap, x, y, w, l, h, r, g, b, lowPoly, lit, oncoming)
        3 -> bus(buf, n, cap, x, y, w, l, h, r, g, b, lowPoly, lit, oncoming)
        6 -> trafficLight(buf, n, cap, x, y, tlOverhead, tlActive, lowPoly, kerbX)
        else -> if (lowPoly) box(buf, n, cap, x, y, 0f, w, l, h, r, g, b) else when (cls) {
            0 -> person(buf, n, cap, x, y, w, l, h, r, g, b)
            4 -> twoWheeler(buf, n, cap, x, y, l, r, g, b, motor = true, lit = lit, oncoming = oncoming)
            5 -> twoWheeler(buf, n, cap, x, y, l, r, g, b, motor = false, lit = false, oncoming = oncoming)
            7 -> stopSign(buf, n, cap, x, y, w, h)
            else -> box(buf, n, cap, x, y, 0f, w, l, h, r, g, b)
        }
    }

    /** Mobil: badan + kabin + 4 roda + lampu belakang (atau kaca depan, gril & lampu depan bila [oncoming]). */
    fun car(
        buf: FloatBuffer, n0: Int, cap: Int, x: Float, y: Float, w: Float, l: Float, h: Float,
        r: Float, g: Float, b: Float, lowPoly: Boolean, lit: Boolean = false, oncoming: Boolean = false
    ): Int {
        var n = rbox(buf, n0, cap, x, y, 0.25f, w, l, h * 0.5f, r, g, b, 0.22f, 0.45f, 0.14f)
        if (lowPoly) return n
        // kabin sedikit masuk ke badan (tanpa celah di sudut bawah yang membulat), puncak tepat di tinggi h
        val cabZ = 0.2f + h * 0.5f
        val cabH = (h - cabZ).coerceAtLeast(h * 0.3f)
        val dir = if (oncoming) -1f else 1f
        n = rbox(buf, n, cap, x, y - l * 0.05f * dir, cabZ, w * 0.84f, l * 0.5f, cabH,
            r * 0.75f, g * 0.75f, b * 0.8f, 0.14f, 0.35f, 0.08f, 0.12f, 0.3f, -0.12f * dir)
        n = wheels(buf, n, cap, x, y, w, l * 0.32f, 0.22f, 0.62f)
        if (!oncoming) return tailLights(buf, n, cap, x, y, w, l, 0.25f + h * 0.3f, lit)
        // tampak depan: kaca depan gelap menghadap kamera (-y), gril depan, dan 2 lampu depan putih-kuning
        n = rbox(buf, n, cap, x, y - l * 0.14f, cabZ + 0.04f, w * 0.74f, 0.28f, cabH * 0.82f,
            DARK_GLASS, DARK_GLASS + 0.03f, DARK_GLASS + 0.07f, 0.08f, 0.08f, 0.06f, 0.10f, 0.15f, 0.10f)
        n = rbox(buf, n, cap, x, y - l / 2f + 0.01f, 0.36f, w * 0.44f, 0.05f, 0.20f, 0.12f, 0.13f, 0.15f, 0.04f, 0.02f, 0.04f)
        return headLights(buf, n, cap, x, y, w, l, 0.25f + h * 0.26f, lit)
    }

    // Mazda 2 DE (2007–2014) hatchback 5 pintu: P 3,885 · L 1,695 · T 1,475 m, jarak sumbu 2,49 m, ban 185/55R15.
    const val EGO_L = 3.885f
    const val EGO_W = 1.695f
    const val EGO_H = 1.475f

    /**
     * Mobil sendiri (ego) = Mazda 2 DE hatchback putih (mengikuti foto mobil pengguna, 2026-12-06):
     * garis jendela tinggi (bodi putih s/d ~0,97 m), kaca gelap, pilar B hitam, pilar C putih tebal, atap + spoiler
     * dengan lampu rem ketiga, lampu belakang mendatar yang melingkar ke samping di bahu bodi, bemper putih besar
     * dengan diffuser hitam + reflektor merah kiri, spion hitam, velg silver.
     * Pusat (x, y) = tengah mobil; overhang depan 0,80 m, belakang 0,60 m; sisi y negatif = belakang (menghadap kamera).
     */
    fun egoMazda2(
        buf: FloatBuffer, n0: Int, cap: Int, x: Float, y: Float,
        r: Float, g: Float, b: Float, lowPoly: Boolean, lit: Boolean = false
    ): Int {
        val l = EGO_L; val w = EGO_W; val h = EGO_H
        val rearY = -l * 0.49f                                                         // muka belakang bodi
        var n = rbox(buf, n0, cap, x, y, 0.25f, w, l * 0.98f, 0.6f, r, g, b, 0.2f, 0.5f, 0.12f) // bodi bawah s/d 0,85 (kap)
        if (lowPoly) return n
        val cabRear = -l / 2f + 0.1f
        val cabFront = l / 2f - 1.1f                                                   // kap ~1 m + dasar kaca depan
        val cabY = (cabRear + cabFront) / 2f
        val cabL = cabFront - cabRear
        val beltZ = 0.97f
        val glassH = h - 0.06f - beltZ                                                 // kaca s/d h−0,06 (atap di atasnya)
        // bahu bodi (garis jendela tinggi) di sepanjang kabin
        n = rbox(buf, n, cap, x, y + cabY, 0.82f, w * 0.93f, cabL, beltZ + 0.01f - 0.82f, r, g, b, 0.16f, 0.3f, 0.05f)
        // kaca: meruncing ke atas (samping 12 %), kaca depan miring ±45° (GLASS_SY + GLASS_DY), belakang hampir tegak
        n = rbox(buf, n, cap, x, y + cabY, beltZ, w * 0.86f, cabL, glassH, DARK_GLASS, DARK_GLASS + 0.03f, DARK_GLASS + 0.07f,
            GLASS_R, 0.3f, 0.05f, GLASS_SX, GLASS_SY, GLASS_DY)
        // atap mengikuti puncak kaca (lebar/panjang/posisi setelah meruncing)
        val topHalfW = (w * 0.43f - GLASS_R) * (1f - GLASS_SX) + GLASS_R
        val topL = (cabL - 0.6f) * (1f - GLASS_SY) + 0.6f
        n = rbox(buf, n, cap, x, y + cabY + GLASS_DY, h - 0.07f, topHalfW * 2f + 0.03f, topL + 0.03f, 0.07f, r, g, b,
            0.12f, 0.3f, 0.03f)                                                                      // atap
        // spoiler atap + lampu rem ketiga (di ujung belakang atap)
        val roofRear = cabY + GLASS_DY - topL / 2f
        n = rbox(buf, n, cap, x, y + roofRear + 0.06f, h - 0.1f, w * 0.72f, 0.2f, 0.08f, r, g, b, 0.1f, 0.08f, 0.03f)
        n = box(buf, n, cap, x, y + roofRear - 0.045f, h - 0.095f, 0.4f, 0.03f, 0.035f, 0.9f, 0.1f, 0.1f)
        // pilar B hitam, pilar C putih tebal — ikut meruncing seperti kaca (sedikit menonjol)
        val pillarW = w * 0.87f
        val bRel = 0.1f
        n = rbox(buf, n, cap, x, y + cabY + bRel, beltZ, pillarW, 0.1f, glassH - 0.01f, 0.06f, 0.06f, 0.07f,
            GLASS_R, 0.04f, 0.02f, GLASS_SX, 0f, -bRel * GLASS_SY + GLASS_DY)
        val cRel = cabRear + 0.26f - cabY
        n = rbox(buf, n, cap, x, y + cabY + cRel, beltZ, pillarW, 0.42f, glassH - 0.01f, r, g, b,
            GLASS_R, 0.12f, 0.04f, GLASS_SX, 0f, -(cRel - 0.21f) * GLASS_SY + GLASS_DY)
        // roda + velg silver di sisi luar: depan y = l/2 − 0,80, belakang y = −l/2 + 0,60
        val t = 0.2f; val d = 0.6f
        val wx = w / 2f - t / 2f + 0.02f
        val hx = wx + t / 2f + 0.015f
        n = alloyAxle(buf, n, cap, x, y + l / 2f - 0.8f, wx, hx, t, d)   // tanpa alokasi (onDrawFrame)
        n = alloyAxle(buf, n, cap, x, y - l / 2f + 0.6f, wx, hx, t, d)
        // lampu belakang mendatar di bahu, melingkar ke samping
        val tly = y + rearY - 0.02f
        val tlx = w / 2f - 0.22f
        // v1.7: lampu menyala = warna > 1 (setelah shade muka tetap terang, terlihat "bercahaya")
        val tr = if (lit) LIT_R else 0.9f; val tg = if (lit) LIT_G else 0.12f; val tb = if (lit) LIT_B else 0.12f
        n = rbox(buf, n, cap, x - tlx, tly, 0.78f, 0.42f, 0.06f, 0.16f, tr, tg, tb, 0.07f, 0.03f, 0.06f)
        n = rbox(buf, n, cap, x + tlx, tly, 0.78f, 0.42f, 0.06f, 0.16f, tr, tg, tb, 0.07f, 0.03f, 0.06f)
        n = box(buf, n, cap, x - w / 2f, y + rearY + 0.17f, 0.78f, 0.05f, 0.34f, 0.16f, tr, tg, tb)
        n = box(buf, n, cap, x + w / 2f, y + rearY + 0.17f, 0.78f, 0.05f, 0.34f, 0.16f, tr, tg, tb)
        // v1.7: lampu depan (terlihat di tampak atas / saat kamera berputar)
        val hlx = w / 2f - 0.3f; val hly = y + l * 0.49f - 0.06f
        val hr = if (lit) HEAD_LIT else 0.78f; val hb = if (lit) HEAD_LIT * 0.86f else 0.84f
        n = rbox(buf, n, cap, x - hlx, hly, 0.68f, 0.36f, 0.16f, 0.12f, hr, hr * 0.97f, hb, 0.1f, 0.08f, 0.05f)
        n = rbox(buf, n, cap, x + hlx, hly, 0.68f, 0.36f, 0.16f, 0.12f, hr, hr * 0.97f, hb, 0.1f, 0.08f, 0.05f)
        // bemper putih besar + diffuser hitam lebar + reflektor merah kiri bawah
        n = rbox(buf, n, cap, x, tly - 0.02f, 0.33f, w * 0.97f, 0.08f, 0.27f, r * 0.95f, g * 0.95f, b * 0.95f, 0.18f, 0.04f, 0.1f)
        n = rbox(buf, n, cap, x, tly - 0.02f, 0.2f, w * 0.92f, 0.08f, 0.14f, 0.08f, 0.08f, 0.09f, 0.12f, 0.04f, 0.05f)
        n = box(buf, n, cap, x - w * 0.32f, tly - 0.065f, 0.24f, 0.14f, 0.02f, 0.05f, 0.85f, 0.1f, 0.1f)
        // spion hitam
        val my = y + cabFront - 0.15f
        n = rbox(buf, n, cap, x - (w / 2f + 0.06f), my, 0.95f, 0.12f, 0.15f, 0.1f, 0.06f, 0.06f, 0.07f, 0.05f, 0.06f, 0.05f)
        return rbox(buf, n, cap, x + (w / 2f + 0.06f), my, 0.95f, 0.12f, 0.15f, 0.1f, 0.06f, 0.06f, 0.07f, 0.05f, 0.06f, 0.05f)
    }

    /** v1.7: warna lampu menyala (> 1 → tetap terang setelah shade muka, tampak bercahaya). */
    const val LIT_R = 1.45f
    const val LIT_G = 0.42f
    const val LIT_B = 0.34f
    /** Selaras EgoMesh.MAT_HEAD: muka depan punya shade 0,5 → 2,2 × 0,5 > 1 (putih terang). */
    const val HEAD_LIT = 2.2f

    private const val GLASS_R = 0.12f
    private const val GLASS_SX = 0.12f
    private const val GLASS_SY = 0.2f
    private const val GLASS_DY = -0.25f

    /** Satu gandar: 2 ban + velg silver di sisi luar. */
    private fun alloyAxle(
        buf: FloatBuffer, n0: Int, cap: Int, x: Float, y: Float, wx: Float, hx: Float, t: Float, d: Float
    ): Int {
        var n = tire(buf, n0, cap, x - wx, y, 0f, t, d)
        n = tire(buf, n, cap, x + wx, y, 0f, t, d)
        n = rbox(buf, n, cap, x - hx, y, 0.11f, 0.03f, 0.38f, 0.38f, 0.72f, 0.74f, 0.77f, 0.01f, 0.19f, 0.19f)
        return rbox(buf, n, cap, x + hx, y, 0.11f, 0.03f, 0.38f, 0.38f, 0.72f, 0.74f, 0.77f, 0.01f, 0.19f, 0.19f)
    }

    /** Truk: kotak muatan (belakang) + kabin + kaca depan (depan) + 3 gandar roda kiri/kanan + lampu belakang. */
    /** Truk: bak muatan + kabin + kaca depan + 3 gandar roda kiri/kanan + lampu (dibalik saat [oncoming]). */
    private fun truck(
        buf: FloatBuffer, n0: Int, cap: Int, x: Float, y: Float, w: Float, l: Float, h: Float,
        r: Float, g: Float, b: Float, lowPoly: Boolean, lit: Boolean, oncoming: Boolean = false
    ): Int {
        if (lowPoly) return box(buf, n0, cap, x, y, 0.45f, w, l, h - 0.45f, r, g, b)
        val dir = if (oncoming) -1f else 1f
        val cab = minOf(2.2f, l * 0.28f)
        val cargoL = l - cab - 0.15f
        val cabY = y + (l / 2f - cab / 2f) * dir
        val cabH = h * 0.85f - 0.45f
        var n = rbox(buf, n0, cap, x, y + (-l / 2f + cargoL / 2f) * dir, 0.55f, w, cargoL, h - 0.55f,
            (r * 0.72f + 0.24f).coerceAtMost(0.95f), (g * 0.72f + 0.24f).coerceAtMost(0.95f), (b * 0.72f + 0.22f).coerceAtMost(0.95f),
            0.08f, 0.08f, 0.08f)
        n = rbox(buf, n, cap, x, cabY, 0.45f, w * 0.95f, cab, cabH, r, g, b,
            0.18f, 0.3f, 0.2f, 0.06f, 0.1f, -0.08f * dir)
        // kaca depan & samping atas kabin (saat oncoming menghadap kamera di sisi -y)
        n = rbox(buf, n, cap, x, cabY + cab * 0.08f * dir, 0.45f + cabH * 0.52f, w * 0.96f, cab * 0.82f, cabH * 0.32f,
            DARK_GLASS, DARK_GLASS + 0.03f, DARK_GLASS + 0.07f, 0.12f, 0.18f, 0.08f, 0.06f, 0.1f, -0.04f * dir)
        // 3 gandar roda kiri/kanan terpisah
        n = axlePair(buf, n, cap, x, y + (l / 2f - cab * 0.5f) * dir, w, 0.32f, 0.95f)
        n = axlePair(buf, n, cap, x, y - l * 0.15f * dir, w, 0.36f, 0.95f)
        n = axlePair(buf, n, cap, x, y - l * 0.38f * dir, w, 0.36f, 0.95f)
        return if (oncoming) headLights(buf, n, cap, x, y, w, l, 0.65f, lit)
        else tailLights(buf, n, cap, x, y, w, l, 0.75f, lit)
    }

    /** Bus: badan + pita jendela + kaca belakang (atau kaca depan lebar + lampu depan saat [oncoming]). */
    private fun bus(
        buf: FloatBuffer, n0: Int, cap: Int, x: Float, y: Float, w: Float, l: Float, h: Float,
        r: Float, g: Float, b: Float, lowPoly: Boolean, lit: Boolean, oncoming: Boolean = false
    ): Int {
        val bodyH = h - 0.35f
        // v1.12 (P2-3): nada bodi bus sedikit lebih sejuk & kaca lebih tinggi agar jelas berbeda dari truk
        var n = rbox(buf, n0, cap, x, y, 0.35f, w, l, bodyH, r * 0.92f, g * 0.96f, (b * 1.08f).coerceAtMost(1f), 0.22f, 0.45f, 0.25f)
        if (lowPoly) return n
        val winZ = 0.35f + bodyH * 0.53f
        val dir = if (oncoming) -1f else 1f
        n = rbox(buf, n, cap, x, y + l * 0.02f * dir, winZ, w + 0.05f, l * 0.9f, bodyH * 0.30f, 0.15f, 0.18f, 0.24f, 0.12f, 0.2f, 0.1f)
        val endWinZ = if (oncoming) winZ - bodyH * 0.08f else winZ
        val endWinH = if (oncoming) bodyH * 0.44f else bodyH * 0.34f
        n = rbox(buf, n, cap, x, y - l / 2f - 0.01f, endWinZ, w * 0.84f, 0.04f, endWinH, 0.15f, 0.18f, 0.24f, 0.15f, 0.02f, 0.15f)
        n = axlePair(buf, n, cap, x, y + l * 0.32f, w, 0.34f, 1.0f)
        n = axlePair(buf, n, cap, x, y - l * 0.32f, w, 0.34f, 1.0f)
        return if (oncoming) headLights(buf, n, cap, x, y, w, l, 0.55f, lit)
        else tailLights(buf, n, cap, x, y, w, l, 0.6f, lit)
    }

    /** Pejalan kaki: kaki + badan + 2 lengan (menempel bahu) + kepala bulat proporsional. */
    private fun person(
        buf: FloatBuffer, n0: Int, cap: Int, x: Float, y: Float, w: Float, l: Float, h: Float,
        r: Float, g: Float, b: Float
    ): Int {
        var n = rbox(buf, n0, cap, x, y, 0f, w * 0.5f, l * 0.3f, h * 0.47f, r * 0.55f, g * 0.55f, b * 0.6f, 0.07f, 0.07f, 0.05f)
        n = rbox(buf, n, cap, x, y, h * 0.47f, w * 0.62f, l * 0.4f, h * 0.35f, r, g, b, 0.12f, 0.1f, 0.12f, 0.1f, 0f, 0f)
        val ax = w * 0.31f + 0.04f
        n = rbox(buf, n, cap, x - ax, y, h * 0.5f, 0.1f, 0.12f, h * 0.3f, r * 0.85f, g * 0.85f, b * 0.85f, 0.05f, 0.06f, 0.06f)
        n = rbox(buf, n, cap, x + ax, y, h * 0.5f, 0.1f, 0.12f, h * 0.3f, r * 0.85f, g * 0.85f, b * 0.85f, 0.05f, 0.06f, 0.06f)
        return rbox(buf, n, cap, x, y, h * 0.84f, w * 0.34f, l * 0.34f, h * 0.14f,
            r * 0.5f + 0.45f, g * 0.5f + 0.4f, b * 0.5f + 0.35f, 0.5f, 0.5f, 0.5f)                 // kepala bulat
    }

    /** Motor / sepeda: 2 roda + rangka (+ lampu belakang merah atau lampu depan putih bila [oncoming]) + pengendara. */
    private fun twoWheeler(
        buf: FloatBuffer, n0: Int, cap: Int, x: Float, y: Float, l: Float,
        r: Float, g: Float, b: Float, motor: Boolean, lit: Boolean, oncoming: Boolean = false
    ): Int {
        val d = if (motor) 0.62f else 0.68f
        val t = if (motor) 0.14f else 0.06f
        val dir = if (oncoming) -1f else 1f
        var n = tire(buf, n0, cap, x, y + l * 0.32f, 0f, t, d)
        n = tire(buf, n, cap, x, y - l * 0.32f, 0f, t, d)
        n = if (motor) rbox(buf, n, cap, x, y, 0.3f, 0.36f, l * 0.55f, 0.42f, r * 0.6f, g * 0.6f, b * 0.65f, 0.14f, 0.25f, 0.16f)
        else rbox(buf, n, cap, x, y, 0.45f, 0.06f, l * 0.5f, 0.1f, r * 0.6f, g * 0.6f, b * 0.65f, 0.03f, 0.05f, 0.05f)
        if (motor) {
            if (oncoming) {
                val hr = if (lit) HEAD_LIT_R else 0.96f; val hg = if (lit) HEAD_LIT_G else 0.96f; val hb = if (lit) HEAD_LIT_B else 0.98f
                n = rbox(buf, n, cap, x, y - l * 0.28f, 0.68f, 0.16f, 0.06f, 0.14f, hr, hg, hb, 0.07f, 0.03f, 0.06f)
            } else {
                val tr = if (lit) LIT_R else 0.95f; val tg = if (lit) LIT_G else 0.12f; val tb = if (lit) LIT_B else 0.12f
                n = rbox(buf, n, cap, x, y - l * 0.28f, 0.60f, 0.14f, 0.05f, 0.08f, tr, tg, tb, 0.03f, 0.02f, 0.03f)
            }
        }
        val seat = if (motor) 0.68f else 0.76f
        val torsoH = if (motor) 0.46f else 0.48f
        n = rbox(buf, n, cap, x, y - l * 0.05f * dir, seat, 0.42f, 0.3f, torsoH, r, g, b, 0.16f, 0.13f, 0.16f, 0.15f, 0f, 0f)
        return rbox(buf, n, cap, x, y - l * 0.05f * dir, seat + torsoH + 0.02f, 0.24f, 0.24f, 0.24f,
            r * 0.5f + 0.45f, g * 0.5f + 0.4f, b * 0.5f + 0.35f, 0.5f, 0.5f, 0.5f)
    }

    // v1.9.2 lampu lalu lintas dua tipe
    /** Tinggi tengah rumah lampu tipe lengan (menggantung di atas jalan), meter. */
    const val TL_ARM_Z = 5.5f
    /** Tinggi puncak rumah lampu tipe tiang berdiri, meter. */
    const val TL_POLE_H = 3.5f
    /** Margin dari tepi aspal ke sumbu tiang rambu/lampu (m); konsisten dengan SIG_KERB_M & exitSign. */
    const val KERB_MARGIN_M = 0.8f
    /** Tiang tipe lengan berdiri di tepi kiri jalan (lajur kiri): bawaan jalan 2 lajur, diperluas mengikuti lebar ruas OSM. */
    const val TL_KERB_X = -4.5f
    const val TL_ARM_MIN = 2.5f
    const val TL_ARM_MAX = 8f
    /** Hysteresis rasio lebar/tinggi bbox (piksel) untuk memilih tipe lengan (rumah mendatar). */
    const val TL_WIDE_ON = 1.3f
    const val TL_WIDE_OFF = 0.77f

    /**
     * Rumah lampu mendatar (tipe lengan)? [bw], [bh] = lebar/tinggi bbox ternormalisasi, [frameAspect] = lebar/tinggi
     * frame kamera (1280×720 → 16:9). Kotak yang lebih lebar daripada tingginya = rumah mendatar; di antara
     * [TL_WIDE_OFF]..[TL_WIDE_ON] tipe sebelumnya dipertahankan ([prev]) → tidak berkedip saat kotak hampir persegi.
     */
    fun trafficLightOverhead(prev: Boolean, bw: Float, bh: Float, frameAspect: Float = 16f / 9f): Boolean {
        if (bw <= 0f || bh <= 0f) return prev
        val a = bw * frameAspect / bh
        return when {
            a >= TL_WIDE_ON -> true
            a <= TL_WIDE_OFF -> false
            else -> prev
        }
    }

    /**
     * Jarak lateral tepi luar jalan (kerb) dari posisi ego berdasarkan setengah lebar ruas OSM [roadHalfW]
     * dan lebar lajur [laneWidthM]. Pada jalan multi-lajur (> 2 lajur) ditambah kelonggaran setengah lajur agar tiang
     * tetap berdiri di luar garis tepi putih walau ego tidak tepat di sumbu tengah ruas.
     */
    fun kerbHalfWidth(roadHalfW: Float, laneWidthM: Float): Float {
        val multiLaneSlack = if (roadHalfW > 4.2f) laneWidthM * 0.5f else 0f
        val fromRoad = if (roadHalfW > 0f) roadHalfW + KERB_MARGIN_M + multiLaneSlack else laneWidthM * 1.25f
        return maxOf(-TL_KERB_X, fromRoad)
    }

    /**
     * x tiang tipe lengan untuk lampu di [x]: berdiri di luar tepi kiri jalan ([kerbX], bawaan [TL_KERB_X] = −4,5 m;
     * pada jalan lebar multi-lajur diperluas agar tiang tidak berdiri di badan aspal).
     */
    fun trafficArmPoleX(x: Float, kerbX: Float = TL_KERB_X): Float {
        val armMax = maxOf(TL_ARM_MAX, -kerbX + 3.5f)
        return minOf(x - TL_ARM_MIN, kerbX).coerceAtLeast(x - armMax)
    }

    /**
     * Pastikan tiang rambu tepi jalan (STOP, lampu berdiri) berada di luar tepi badan jalan.
     * Versi asimetris ([leftKerbM], [rightKerbM]) mengikuti posisi lajur ego aktual (mis. lajur 1 kiri vs lajur 3 kanan).
     */
    fun roadsideX(x: Float, leftKerbM: Float, rightKerbM: Float): Float =
        if (x <= 0f) minOf(x, -leftKerbM) else maxOf(x, rightKerbM)

    /** Versi simetris (kompatibilitas). */
    fun roadsideX(x: Float, kerbHalf: Float): Float = roadsideX(x, kerbHalf, kerbHalf)

    /**
     * v1.21: posisi gambar kendaraan lawan arah — tidak pernah masuk lajur ego. Batas = garis tengah 2 arah peta
     * ([dividerX]) + setengah lebar kendaraan + 0,2 m; tanpa peta = setengah [laneWidthM] lajur ego + setengah lebar + 0,2 m.
     */
    fun oncomingX(x: Float, dividerX: Float, laneWidthM: Float, widthM: Float): Float {
        val edge = if (dividerX.isNaN()) laneWidthM / 2f else dividerX
        return maxOf(x, edge + widthM / 2f + 0.2f)
    }

    /**
     * Lampu lalu lintas. [active] = warna terbaca kamera (TrafficLightColor: 1 merah, 2 kuning, 3 hijau, 0 = tidak
     * diketahui): lampu itu memancar (warna > 1), dua lainnya redup; 0 = ketiganya setengah terang (perilaku lama).
     * [overhead] = tipe lengan: tiang di tepi kiri jalan ([kerbX]), lengan menjulur, rumah mendatar di [TL_ARM_Z]
     * (Merah kiri – Kuning tengah – Hijau kanan, PM 49/2014); selain itu tiang berdiri [TL_POLE_H] dengan rumah tegak
     * (merah di atas). Maksimal 6 bagian.
     */
    fun trafficLight(
        buf: FloatBuffer, n0: Int, cap: Int, x: Float, y: Float, overhead: Boolean, active: Int,
        lowPoly: Boolean = false, kerbX: Float = TL_KERB_X
    ): Int {
        val houseC = 0.1f
        if (overhead) {
            val houseW = 1.1f; val houseH = 0.38f
            val z0 = TL_ARM_Z - houseH / 2f
            if (lowPoly) return box(buf, n0, cap, x, y, z0, houseW, 0.32f, houseH, houseC, houseC, houseC * 1.2f)
            val px = trafficArmPoleX(x, kerbX)
            val armZ = TL_ARM_Z + 0.32f
            var n = rbox(buf, n0, cap, px, y, 0f, 0.2f, 0.2f, armZ + 0.12f, POLE, POLE, POLE, 0.1f, 0.1f, 0f)
            val armEnd = x + houseW * 0.25f
            n = rbox(buf, n, cap, (px + armEnd) / 2f, y, armZ - 0.06f, armEnd - px, 0.12f, 0.12f,
                POLE, POLE, POLE, 0.02f, 0.06f, 0.06f)
            n = rbox(buf, n, cap, x, y, z0, houseW, 0.32f, houseH, houseC, houseC, houseC * 1.2f, 0.08f, 0.08f, 0.08f)
            val ly = y - 0.17f
            val lz = z0 + 0.09f
            // v1.12 (P2-5): standar Permenhub PM 49/2014 horizontal = Merah (kiri) – Kuning (tengah) – Hijau (kanan)
            n = lamp(buf, n, cap, x - 0.34f, ly, lz, 1, active)
            n = lamp(buf, n, cap, x, ly, lz, 2, active)
            return lamp(buf, n, cap, x + 0.34f, ly, lz, 3, active)
        }
        val houseH = 0.95f
        val z0 = TL_POLE_H - houseH
        if (lowPoly) return box(buf, n0, cap, x, y, 0f, 0.38f, 0.32f, TL_POLE_H, houseC, houseC, houseC * 1.2f)
        var n = rbox(buf, n0, cap, x, y, 0f, 0.12f, 0.12f, z0, POLE, POLE, POLE, 0.06f, 0.06f, 0f)   // tiang silinder
        n = rbox(buf, n, cap, x, y, z0, 0.38f, 0.32f, houseH, houseC, houseC, houseC * 1.2f, 0.08f, 0.08f, 0.08f)
        val ly = y - 0.17f
        n = lamp(buf, n, cap, x, ly, z0 + 0.07f, 3, active)
        n = lamp(buf, n, cap, x, ly, z0 + 0.37f, 2, active)
        return lamp(buf, n, cap, x, ly, z0 + 0.67f, 1, active)
    }

    // ---- v1.10 gerbang tol (dari OSM barrier=toll_booth) ----
    const val TOLL_LANES = 6
    const val TOLL_LANE_W = 3.6f
    const val TOLL_CANOPY_Z = 5.6f
    const val TOLL_CANOPY_L = 10f
    /** Instance satu gerbang: (lajur+1) pulau × 2 + lajur × 4. */
    const val TOLL_PARTS = (TOLL_LANES + 1) * 2 + TOLL_LANES * 4
    /** Gerbang yang ruas jalannya menyilang lebih dari ini terhadap arah mobil tidak digambar (jalan lain). */
    const val TOLL_MAX_SKEW_DEG = 40f

    /**
     * Sumbu melintang gerbang di frame ego (x kanan, y maju) dari arah ruas [roadDeg] (0..180 dari utara, NaN = tegak
     * lurus arah mobil) dan arah mobil [headingDeg]: [out] = (ux, uy) satuan. @return false bila ruas terlalu menyilang.
     */
    fun tollCross(roadDeg: Float, headingDeg: Float, out: FloatArray): Boolean {
        var rel = if (roadDeg.isNaN()) 0f else roadDeg - headingDeg
        while (rel > 90f) rel -= 180f
        while (rel < -90f) rel += 180f
        if (kotlin.math.abs(rel) > TOLL_MAX_SKEW_DEG) return false
        val r = Math.toRadians(rel.toDouble())
        out[0] = kotlin.math.cos(r).toFloat(); out[1] = (-kotlin.math.sin(r)).toFloat()
        return true
    }

    /**
     * Gerbang tol berpusat di (cx, cy), melintang searah (ux, uy): kanopi putih di [TOLL_CANOPY_Z] dengan list biru di
     * muka depan, [TOLL_LANES] lajur (palang merah setinggi 1 m + lampu lajur hijau di bawah kanopi), pulau loket +
     * tiang di antara lajur. Tiap bagian tetap sejajar sumbu ego (instance tanpa rotasi) — gerbang hampir selalu
     * dilihat dari depan ([tollCross] menolak yang menyilang). [fade] 0..1 = memudar ke ([bgR],[bgG],[bgB]).
     * lowPoly = satu kotak kanopi. Maksimal [TOLL_PARTS] bagian.
     */
    fun tollGate(
        buf: FloatBuffer, n0: Int, cap: Int, cx: Float, cy: Float, ux: Float, uy: Float, lit: Boolean, lowPoly: Boolean,
        fade: Float = 0f, bgR: Float = 0f, bgG: Float = 0f, bgB: Float = 0f
    ): Int {
        val fx = -uy; val fy = ux                                  // arah jalan (maju)
        val half = TOLL_LANES * TOLL_LANE_W / 2f
        val wx = kotlin.math.abs(ux) * TOLL_LANE_W + kotlin.math.abs(fx) * TOLL_CANOPY_L * 0.15f
        fun m(c: Float, bg: Float) = c + (bg - c) * fade
        val cw = 0.9f; val cr = m(cw, bgR); val cg = m(cw, bgG); val cb = m(cw * 1.02f, bgB)
        if (lowPoly) {
            return box(buf, n0, cap, cx, cy, TOLL_CANOPY_Z, TOLL_LANES * TOLL_LANE_W * kotlin.math.abs(ux) + 2f,
                TOLL_CANOPY_L, 0.7f, cr, cg, cb)
        }
        var n = n0
        // pulau loket + tiang
        for (k in 0..TOLL_LANES) {
            val a = -half + k * TOLL_LANE_W
            val px = cx + a * ux; val py = cy + a * uy
            n = rbox(buf, n, cap, px, py, 0f, 1.3f, 4.2f, 2.5f, m(0.72f, bgR), m(0.74f, bgG), m(0.78f, bgB), 0.25f, 0.6f, 0.12f)
            n = rbox(buf, n, cap, px + fx * 1.4f, py + fy * 1.4f, 2.5f, 0.45f, 0.45f, TOLL_CANOPY_Z - 2.5f,
                m(POLE, bgR), m(POLE, bgG), m(POLE, bgB), 0.22f, 0.22f, 0f)
        }
        // per lajur: kanopi (+ list biru), palang, lampu lajur
        val lc = lampColor(3, if (lit) 2 else 1)
        val lr = m(lc[0], bgR); val lg = m(lc[1], bgG); val lb = m(lc[2], bgB)
        val front = -TOLL_CANOPY_L / 2f - 0.05f
        // v1.11.1: lurus (|uy| < 0,05) → satu kanopi & list utuh (hemat 10 instance / 3.000 segitiga & bebas Z-fighting sambungan)
        val straight = kotlin.math.abs(uy) < 0.05f
        if (straight) {
            val totalW = TOLL_LANES * TOLL_LANE_W + 0.6f
            n = rbox(buf, n, cap, cx, cy, TOLL_CANOPY_Z, totalW, TOLL_CANOPY_L, 0.7f, cr, cg, cb, 0.12f, 0.3f, 0.2f)
            n = rbox(buf, n, cap, cx + fx * front, cy + fy * front, TOLL_CANOPY_Z + 0.12f, totalW, 0.1f, 0.42f,
                m(0.16f, bgR), m(0.4f, bgG), m(0.82f, bgB), 0.05f, 0.04f, 0.04f)
        }
        for (k in 0 until TOLL_LANES) {
            val a = -half + (k + 0.5f) * TOLL_LANE_W
            val px = cx + a * ux; val py = cy + a * uy
            if (!straight) {
                val dz = (k and 1) * 0.004f   // beda 4 mm antar-segmen miring → cegah Z-fighting koplanar
                n = rbox(buf, n, cap, px, py, TOLL_CANOPY_Z + dz, wx + 0.04f, TOLL_CANOPY_L, 0.7f, cr, cg, cb, 0.02f, 0.3f, 0.2f)
                n = rbox(buf, n, cap, px + fx * front, py + fy * front, TOLL_CANOPY_Z + 0.12f + dz, wx + 0.04f, 0.1f, 0.42f,
                    m(0.16f, bgR), m(0.4f, bgG), m(0.82f, bgB), 0.02f, 0.04f, 0.04f)
            }
            val gate = -1.6f
            n = rbox(buf, n, cap, px - ux * 0.2f + fx * gate, py - uy * 0.2f + fy * gate, 0.95f, TOLL_LANE_W * 0.62f,
                0.09f, 0.09f, m(0.92f, bgR), m(0.18f, bgG), m(0.18f, bgB), 0.03f, 0.04f, 0.04f)
            n = rbox(buf, n, cap, px + fx * (front + 0.4f), py + fy * (front + 0.4f), TOLL_CANOPY_Z - 0.3f,
                0.36f, 0.06f, 0.3f, lr, lg, lb, 0.12f, 0.02f, 0.12f)
        }
        return n
    }

    // ---- v1.11 perlintasan kereta & papan exit tol (dari OSM) ----
    /** Bagian satu perlintasan: per sisi tiang, kotak lampu, 2 lampu, palang tegak 4 strip. */
    const val RAIL_PARTS = 16
    /** Bagian satu papan exit: tiang, lengan, papan hijau, list putih, 2 garis teks. */
    const val EXIT_PARTS = 6
    const val EXIT_PANEL_Z = 5.4f
    const val EXIT_PANEL_H = 1.6f
    const val EXIT_PANEL_W = 4.6f
    // ---- v1.18: 5 objek 3D baru (ZoSS sekolah, ETLE, Rest Area biru, Hazard, Portal maxheight) ----
    const val SCHOOL_PARTS = 5
    const val CAMERA_PARTS = 8
    const val REST_PARTS = 7
    const val HAZARD_PARTS = 5
    const val HEIGHT_PARTS = 11

    /** v1.18: rambu kuning Zona Selamat Sekolah (tiang + papan kuning + 2 figur anak menyeberang) di luar tepi jalan. */
    fun schoolSign(
        buf: FloatBuffer, n0: Int, cap: Int, px: Float, py: Float, lowPoly: Boolean,
        fade: Float = 0f, bgR: Float = 0f, bgG: Float = 0f, bgB: Float = 0f
    ): Int {
        fun m(c: Float, bg: Float) = c + (bg - c) * fade
        val yr = m(0.96f, bgR); val yg = m(0.78f, bgG); val yb = m(0.10f, bgB)
        if (lowPoly) return box(buf, n0, cap, px, py, 0f, 0.70f, 0.12f, 2.8f, yr, yg, yb)
        var n = n0
        n = box(buf, n, cap, px, py, 0f, 0.09f, 0.09f, 2.55f, m(POLE, bgR), m(POLE, bgG), m(POLE, bgB))
        n = box(buf, n, cap, px, py - 0.02f, 2.25f, 0.82f, 0.07f, 0.82f, m(0.14f, bgR), m(0.14f, bgG), m(0.16f, bgB))
        n = box(buf, n, cap, px, py - 0.06f, 2.31f, 0.70f, 0.04f, 0.70f, yr, yg, yb)
        val dr = m(0.10f, bgR); val dg = m(0.10f, bgG); val db = m(0.12f, bgB)
        n = box(buf, n, cap, px - 0.10f, py - 0.09f, 2.46f, 0.12f, 0.03f, 0.34f, dr, dg, db)
        n = box(buf, n, cap, px + 0.10f, py - 0.09f, 2.46f, 0.10f, 0.03f, 0.28f, dr, dg, db)
        return n
    }

    /** v1.18: gantry kamera kecepatan / ETLE di luar tepi kiri dengan 2 unit kamera + LED merah di atas lajur. */
    fun speedCamera(
        buf: FloatBuffer, n0: Int, cap: Int, cx: Float, cy: Float, halfRoad: Float, lowPoly: Boolean,
        fade: Float = 0f, bgR: Float = 0f, bgG: Float = 0f, bgB: Float = 0f
    ): Int {
        fun m(c: Float, bg: Float) = c + (bg - c) * fade
        val pr = m(POLE, bgR); val pg = m(POLE, bgG); val pb = m(POLE, bgB)
        val poleX = cx - halfRoad - 1.1f
        val armW = (halfRoad * 1.55f + 1.4f).coerceIn(5.5f, 9.5f)
        if (lowPoly) return box(buf, n0, cap, poleX, cy, 0f, 0.28f, 0.28f, 5.1f, pr, pg, pb)
        var n = n0
        n = box(buf, n, cap, poleX, cy, 0f, 0.24f, 0.24f, 5.10f, pr, pg, pb)
        n = box(buf, n, cap, poleX + armW / 2f, cy, 4.90f, armW, 0.20f, 0.22f, pr, pg, pb)
        val wr = m(0.94f, bgR); val wg = m(0.95f, bgG); val wb = m(0.97f, bgB)
        val lr = m(0.10f, bgR); val lg = m(0.12f, bgG); val lb = m(0.16f, bgB)
        val rr = m(0.98f, bgR); val rg = m(0.20f, bgG); val rb = m(0.18f, bgB)
        for (k in 0 until 2) {
            val camX = poleX + armW * (if (k == 0) 0.42f else 0.80f)
            n = box(buf, n, cap, camX, cy - 0.16f, 4.42f, 0.50f, 0.58f, 0.40f, wr, wg, wb)
            n = box(buf, n, cap, camX, cy - 0.46f, 4.48f, 0.24f, 0.08f, 0.22f, lr, lg, lb)
            n = box(buf, n, cap, camX + 0.18f, cy - 0.46f, 4.54f, 0.10f, 0.06f, 0.10f, rr, rg, rb)
        }
        return n
    }

    /** v1.18: papan biru Rest Area Tol Indonesia di tepi kiri (pasangan exitSign hijau) dengan 3 blok ikon putih. */
    fun restSign(
        buf: FloatBuffer, n0: Int, cap: Int, cx: Float, cy: Float, halfRoad: Float, lowPoly: Boolean,
        fade: Float = 0f, bgR: Float = 0f, bgG: Float = 0f, bgB: Float = 0f
    ): Int {
        fun m(c: Float, bg: Float) = c + (bg - c) * fade
        val poleX = cx - halfRoad - 0.95f
        val panelX = poleX + 1.75f
        val br = m(0.08f, bgR); val bg2 = m(0.36f, bgG); val bb = m(0.78f, bgB)
        if (lowPoly) return box(buf, n0, cap, panelX, cy, 3.4f, 3.6f, 0.18f, 1.45f, br, bg2, bb)
        var n = n0
        n = box(buf, n, cap, poleX, cy, 0f, 0.22f, 0.22f, 4.40f, m(POLE, bgR), m(POLE, bgG), m(POLE, bgB))
        n = box(buf, n, cap, panelX, cy, 3.35f, 3.60f, 0.14f, 1.45f, br, bg2, bb)
        val wr = m(0.96f, bgR); val wg = m(0.97f, bgG); val wb = m(0.99f, bgB)
        n = box(buf, n, cap, panelX, cy - 0.08f, 4.36f, 3.10f, 0.04f, 0.14f, wr, wg, wb)
        n = box(buf, n, cap, panelX, cy - 0.08f, 4.02f, 2.55f, 0.04f, 0.12f, wr, wg, wb)
        for (k in -1..1) {
            n = box(buf, n, cap, panelX + k * 0.90f, cy - 0.08f, 3.48f, 0.42f, 0.04f, 0.38f, wr, wg, wb)
        }
        return n
    }

    /** v1.18: rambu peringatan kuning tanda seru (!) untuk area rawan (HAZARD) di luar tepi jalan. */
    fun hazardSign(
        buf: FloatBuffer, n0: Int, cap: Int, px: Float, py: Float, lowPoly: Boolean,
        fade: Float = 0f, bgR: Float = 0f, bgG: Float = 0f, bgB: Float = 0f
    ): Int {
        fun m(c: Float, bg: Float) = c + (bg - c) * fade
        val yr = m(0.98f, bgR); val yg = m(0.80f, bgG); val yb = m(0.10f, bgB)
        if (lowPoly) return box(buf, n0, cap, px, py, 0f, 0.78f, 0.12f, 2.9f, yr, yg, yb)
        var n = n0
        n = box(buf, n, cap, px, py, 0f, 0.10f, 0.10f, 2.85f, m(POLE, bgR), m(POLE, bgG), m(POLE, bgB))
        val dr = m(0.12f, bgR); val dg = m(0.12f, bgG); val db = m(0.14f, bgB)
        n = box(buf, n, cap, px, py - 0.02f, 2.40f, 0.92f, 0.08f, 0.92f, dr, dg, db)
        n = box(buf, n, cap, px, py - 0.06f, 2.46f, 0.80f, 0.04f, 0.80f, yr, yg, yb)
        n = box(buf, n, cap, px, py - 0.09f, 2.78f, 0.12f, 0.03f, 0.34f, dr, dg, db)
        n = box(buf, n, cap, px, py - 0.09f, 2.58f, 0.12f, 0.03f, 0.12f, dr, dg, db)
        return n
    }

    /** v1.18: portal batas tinggi kolong (maxheight) belang kuning-hitam + rambu bundar di tengah palang. */
    fun heightPortal(
        buf: FloatBuffer, n0: Int, cap: Int, cx: Float, cy: Float, halfRoad: Float, maxHeightM: Float, lowPoly: Boolean,
        fade: Float = 0f, bgR: Float = 0f, bgG: Float = 0f, bgB: Float = 0f
    ): Int {
        fun m(c: Float, bg: Float) = c + (bg - c) * fade
        val zBar = maxHeightM.coerceIn(2.2f, 5.2f)
        val span = (halfRoad + 0.65f) * 2f
        val yr = m(0.96f, bgR); val yg = m(0.78f, bgG); val yb = m(0.10f, bgB)
        if (lowPoly) return box(buf, n0, cap, cx, cy, zBar, span, 0.24f, 0.42f, yr, yg, yb)
        var n = n0
        val pr = m(POLE, bgR); val pg = m(POLE, bgG); val pb = m(POLE, bgB)
        n = box(buf, n, cap, cx - halfRoad - 0.55f, cy, 0f, 0.26f, 0.26f, zBar + 0.35f, pr, pg, pb)
        n = box(buf, n, cap, cx + halfRoad + 0.55f, cy, 0f, 0.26f, 0.26f, zBar + 0.35f, pr, pg, pb)
        n = box(buf, n, cap, cx, cy, zBar, span, 0.24f, 0.40f, yr, yg, yb)
        val dr = m(0.12f, bgR); val dg = m(0.12f, bgG); val db = m(0.14f, bgB)
        for (k in -2..2) {
            if (k == 0) continue
            n = box(buf, n, cap, cx + k * (halfRoad * 0.42f), cy - 0.13f, zBar, 0.44f, 0.04f, 0.40f, dr, dg, db)
        }
        n = box(buf, n, cap, cx, cy - 0.15f, zBar - 0.22f, 0.86f, 0.06f, 0.86f, m(0.88f, bgR), m(0.18f, bgG), m(0.16f, bgB))
        n = box(buf, n, cap, cx, cy - 0.19f, zBar - 0.12f, 0.64f, 0.04f, 0.64f, m(0.96f, bgR), m(0.96f, bgG), m(0.98f, bgB))
        return n
    }

    /**
     * Perlintasan kereta di jarak [cy]: di kedua tepi jalan (± [halfRoad] + 1 m) tiang abu, kotak lampu hitam dengan
     * 2 lampu merah (menyala saat [lit]), dan palang merah-putih terangkat (tegak). Sejajar sumbu ego (jalan lurus ke
     * depan). lowPoly = satu kotak per sisi.
     */
    private val RAIL_SIDES = intArrayOf(-1, 1)

    /**
     * Perlintasan kereta di jarak [cy]: di kedua tepi jalan (± ([halfRoad] + 1 m) sepanjang vektor melintang [ux],[uy])
     * tiang abu, kotak lampu hitam dengan 2 lampu merah (menyala saat [lit]), dan palang merah-putih terangkat.
     * Tanpa alokasi di hot path. lowPoly = satu kotak per sisi.
     */
    fun railCrossing(
        buf: FloatBuffer, n0: Int, cap: Int, cx: Float, cy: Float, halfRoad: Float, lit: Boolean, lowPoly: Boolean,
        fade: Float = 0f, bgR: Float = 0f, bgG: Float = 0f, bgB: Float = 0f,
        ux: Float = 1f, uy: Float = 0f
    ): Int {
        var n = n0
        fun m(c: Float, bg: Float) = c + (bg - c) * fade
        val lc = lampColor(1, if (lit) 2 else 1)
        val lr = m(lc[0], bgR); val lg = m(lc[1], bgG); val lb = m(lc[2], bgB)
        val pr = m(POLE, bgR); val pg = m(POLE, bgG); val pb = m(POLE, bgB)
        val hr = m(0.08f, bgR); val hg = m(0.08f, bgG); val hb = m(0.08f, bgB)
        val rr = m(0.86f, bgR); val rg = m(0.16f, bgG); val rb = m(0.16f, bgB)
        val wr = m(0.95f, bgR); val wg = m(0.95f, bgG); val wb = m(0.95f, bgB)
        for (si in 0 until 2) {
            val side = RAIL_SIDES[si]
            val off = side * (halfRoad + 1f)
            val px = cx + off * ux
            val py = cy + off * uy
            if (lowPoly) { n = box(buf, n, cap, px, py, 0f, 0.5f, 0.3f, 4.2f, m(0.85f, bgR), m(0.2f, bgG), m(0.2f, bgB)); continue }
            n = rbox(buf, n, cap, px, py, 0f, 0.18f, 0.18f, 2.5f, pr, pg, pb, 0.09f, 0.09f, 0f)
            n = rbox(buf, n, cap, px, py - 0.1f, 1.9f, 0.95f, 0.16f, 0.34f, hr, hg, hb, 0.06f, 0.04f, 0.06f)
            n = rbox(buf, n, cap, px - 0.28f, py - 0.2f, 1.96f, 0.22f, 0.04f, 0.22f, lr, lg, lb, 0.11f, 0.015f, 0.11f)
            n = rbox(buf, n, cap, px + 0.28f, py - 0.2f, 1.96f, 0.22f, 0.04f, 0.22f, lr, lg, lb, 0.11f, 0.015f, 0.11f)
            // palang terangkat: 4 strip merah/putih tegak di samping tiang
            val bx = px - side * 0.35f * ux
            val by = py - side * 0.35f * uy
            for (k in 0 until 4) {
                val red = k % 2 == 0
                n = rbox(buf, n, cap, bx, by, 1.0f + k * 0.85f, 0.12f, 0.12f, 0.85f,
                    if (red) rr else wr, if (red) rg else wg, if (red) rb else wb, 0.05f, 0.05f, 0f)
            }
        }
        return n
    }

    /** x pusat papan exit: menggantung di atas lajur kiri (Indonesia lajur kiri; exit tol di kiri). */
    fun exitPanelX(cx: Float, halfRoad: Float): Float = cx - halfRoad + EXIT_PANEL_W / 2f + 0.3f

    /** Papan exit hijau di atas lajur kiri dengan tiang di tepi kiri. Teks = label HUD (renderer tanpa tekstur). */
    fun exitSign(
        buf: FloatBuffer, n0: Int, cap: Int, cx: Float, cy: Float, halfRoad: Float, lowPoly: Boolean,
        fade: Float = 0f, bgR: Float = 0f, bgG: Float = 0f, bgB: Float = 0f
    ): Int {
        fun m(c: Float, bg: Float) = c + (bg - c) * fade
        val panelX = exitPanelX(cx, halfRoad)
        val z0 = EXIT_PANEL_Z
        if (lowPoly) return box(buf, n0, cap, panelX, cy, z0, EXIT_PANEL_W, 0.2f, EXIT_PANEL_H,
            m(0.1f, bgR), m(0.5f, bgG), m(0.28f, bgB))
        val postX = cx - halfRoad - 0.8f
        val pr = m(POLE, bgR); val pg = m(POLE, bgG); val pb = m(POLE, bgB)
        val wr = m(0.95f, bgR); val wg = m(0.95f, bgG); val wb = m(0.95f, bgB)
        var n = rbox(buf, n0, cap, postX, cy, 0f, 0.3f, 0.3f, z0 + EXIT_PANEL_H, pr, pg, pb, 0.15f, 0.15f, 0f)
        val armEnd = panelX + EXIT_PANEL_W / 2f
        n = rbox(buf, n, cap, (postX + armEnd) / 2f, cy + 0.15f, z0 + EXIT_PANEL_H - 0.3f, armEnd - postX, 0.16f, 0.16f,
            pr, pg, pb, 0.02f, 0.08f, 0.08f)
        n = rbox(buf, n, cap, panelX, cy, z0, EXIT_PANEL_W, 0.14f, EXIT_PANEL_H,
            m(0.06f, bgR), m(0.42f, bgG), m(0.24f, bgB), 0.05f, 0.03f, 0.05f)
        n = rbox(buf, n, cap, panelX, cy - 0.08f, z0 + 0.06f, EXIT_PANEL_W - 0.12f, 0.02f, 0.05f, wr, wg, wb, 0.01f, 0.01f, 0.01f)
        n = rbox(buf, n, cap, panelX - 0.4f, cy - 0.08f, z0 + 1.05f, 2.8f, 0.02f, 0.22f, wr, wg, wb, 0.02f, 0.01f, 0.02f)
        return rbox(buf, n, cap, panelX - 0.8f, cy - 0.08f, z0 + 0.55f, 2.0f, 0.02f, 0.18f, wr, wg, wb, 0.02f, 0.01f, 0.02f)
    }

    /** Satu lampu bulat (cakram menghadap kamera) warna [which] (1 merah, 2 kuning, 3 hijau). */
    private fun lamp(buf: FloatBuffer, n: Int, cap: Int, x: Float, y: Float, z: Float, which: Int, active: Int): Int {
        val level = when {
            active == 0 -> 1      // tidak diketahui: setengah terang
            active == which -> 2  // memancar
            else -> 0             // redup
        }
        val c = lampColor(which, level)
        return rbox(buf, n, cap, x, y, z, 0.2f, 0.04f, 0.2f, c[0], c[1], c[2], 0.1f, 0.015f, 0.1f)
    }

    private val LAMP_TMP = FloatArray(3)

    /** Warna lampu [which] pada [level]: 0 redup, 1 setengah (lama), 2 memancar (> 1). Satu thread (GL). */
    internal fun lampColor(which: Int, level: Int): FloatArray {
        val o = LAMP_TMP
        when (which) {
            1 -> { o[0] = 0.8f; o[1] = 0.16f; o[2] = 0.16f }
            2 -> { o[0] = 0.8f; o[1] = 0.6f; o[2] = 0.12f }
            else -> { o[0] = 0.2f; o[1] = 0.75f; o[2] = 0.32f }
        }
        val m = when (level) { 2 -> 2f; 1 -> 1f; else -> 0.3f }
        o[0] *= m; o[1] *= m; o[2] *= m
        return o
    }

    /** Rambu stop (v1.12 P2-3): alas tiang + tiang + 1 pelat cakram segi-delapan merah (bebas bentuk '+' & bebas Z-fighting) + strip putih "STOP". */
    private fun stopSign(buf: FloatBuffer, n0: Int, cap: Int, x: Float, y: Float, w: Float, h: Float): Int {
        val z0 = h - w
        var n = rbox(buf, n0, cap, x, y, 0f, 0.22f, 0.22f, 0.12f, 0.25f, 0.25f, 0.27f, 0.11f, 0.11f, 0.02f)
        n = rbox(buf, n, cap, x, y, 0.1f, 0.08f, 0.08f, z0 - 0.1f, POLE, POLE, POLE, 0.04f, 0.04f, 0f)
        n = rbox(buf, n, cap, x, y, z0, w, 0.06f, w, 0.85f, 0.1f, 0.12f, w * 0.40f, 0.02f, w * 0.40f)
        return box(buf, n, cap, x, y - 0.03f, z0 + w * 0.43f, w * 0.66f, 0.03f, w * 0.14f, 0.95f, 0.95f, 0.95f)
    }

    /** Satu gandar roda kiri & kanan terpisah (untuk truk/bus — ruang kolong terlihat dari belakang). */
    private fun axlePair(buf: FloatBuffer, n0: Int, cap: Int, x: Float, y: Float, w: Float, t: Float, d: Float): Int {
        val wx = w / 2f - t / 2f + 0.03f
        val n = tire(buf, n0, cap, x - wx, y, 0f, t, d)
        return tire(buf, n, cap, x + wx, y, 0f, t, d)
    }

    /** Dua gandar (depan/belakang di ±[axleY]), roda menonjol sedikit dari badan. */
    private fun wheels(
        buf: FloatBuffer, n0: Int, cap: Int, x: Float, y: Float, w: Float, axleY: Float, t: Float, d: Float
    ): Int {
        val wx = w / 2f - t / 2f + 0.03f
        var n = tire(buf, n0, cap, x - wx, y + axleY, 0f, t, d)
        n = tire(buf, n, cap, x + wx, y + axleY, 0f, t, d)
        n = tire(buf, n, cap, x - wx, y - axleY, 0f, t, d)
        return tire(buf, n, cap, x + wx, y - axleY, 0f, t, d)
    }

    /** Dua lampu depan putih-kuning untuk kendaraan berlawanan arah (menghadap kamera di sisi -y). */
    private fun headLights(
        buf: FloatBuffer, n0: Int, cap: Int, x: Float, y: Float, w: Float, l: Float, z: Float, lit: Boolean
    ): Int {
        val ly = y - l / 2f + 0.01f
        val lx = w / 2f - 0.34f
        val r = if (lit) HEAD_LIT_R else 0.96f; val g = if (lit) HEAD_LIT_G else 0.96f; val b = if (lit) HEAD_LIT_B else 0.98f
        val n = rbox(buf, n0, cap, x - lx, ly, z, 0.32f, 0.06f, 0.15f, r, g, b, 0.05f, 0.03f, 0.05f)
        return rbox(buf, n, cap, x + lx, ly, z, 0.32f, 0.06f, 0.15f, r, g, b, 0.05f, 0.03f, 0.05f)
    }

    private const val HEAD_LIT_R = 2.4f
    private const val HEAD_LIT_G = 2.3f
    private const val HEAD_LIT_B = 1.95f

    /** Dua lampu belakang merah menempel rapat di muka belakang (masuk ke dalam lengkung sudut bodi). */
    private fun tailLights(
        buf: FloatBuffer, n0: Int, cap: Int, x: Float, y: Float, w: Float, l: Float, z: Float, lit: Boolean
    ): Int {
        val ly = y - l / 2f + 0.01f
        val lx = w / 2f - 0.34f
        val r = if (lit) LIT_R else 0.95f; val g = if (lit) LIT_G else 0.12f; val b = if (lit) LIT_B else 0.12f
        val n = rbox(buf, n0, cap, x - lx, ly, z, 0.30f, 0.06f, 0.14f, r, g, b, 0.05f, 0.03f, 0.05f)
        return rbox(buf, n, cap, x + lx, ly, z, 0.30f, 0.06f, 0.14f, r, g, b, 0.05f, 0.03f, 0.05f)
    }

    /** Ban/gandar sepanjang x: silinder (radius = d/2 di bidang y-z) berpinggir bulat 0,04 m (atau t/4 bila tipis). */
    private fun tire(buf: FloatBuffer, n: Int, cap: Int, x: Float, y: Float, z: Float, t: Float, d: Float): Int =
        rbox(buf, n, cap, x, y, z, t, d, d, TIRE, TIRE, TIRE, minOf(0.04f, t * 0.25f), d * 0.5f, d * 0.5f)

    /** Kotak dengan sudut membulat otomatis: min([AUTO_R], 25 % sisi terpendek). */
    fun box(
        buf: FloatBuffer, n: Int, cap: Int, x: Float, y: Float, z: Float, w: Float, l: Float, h: Float,
        r: Float, g: Float, b: Float
    ): Int {
        val rr = minOf(AUTO_R, AUTO_FRAC * minOf(w, minOf(l, h)))
        return rbox(buf, n, cap, x, y, z, w, l, h, r, g, b, rr, rr, rr)
    }

    /**
     * Kotak dengan radius sudut per sumbu ([rx], [ry], [rz], dijepit ke setengah sisi) dan meruncing ke atas:
     * puncak menyusut [shrinkX]/[shrinkY] (pecahan bagian datar) dan bergeser [shiftY] meter.
     */
    fun rbox(
        buf: FloatBuffer, n: Int, cap: Int, x: Float, y: Float, z: Float, w: Float, l: Float, h: Float,
        r: Float, g: Float, b: Float, rx: Float, ry: Float, rz: Float,
        shrinkX: Float = 0f, shrinkY: Float = 0f, shiftY: Float = 0f
    ): Int {
        if (n >= cap) return n
        val o = n * INST_FLOATS
        buf.put(o, x); buf.put(o + 1, y); buf.put(o + 2, z)
        buf.put(o + 3, w); buf.put(o + 4, l); buf.put(o + 5, h)
        buf.put(o + 6, r); buf.put(o + 7, g); buf.put(o + 8, b); buf.put(o + 9, 1f)
        buf.put(o + 10, minOf(rx, w * 0.5f)); buf.put(o + 11, minOf(ry, l * 0.5f)); buf.put(o + 12, minOf(rz, h * 0.5f))
        buf.put(o + 13, shrinkX); buf.put(o + 14, shrinkY); buf.put(o + 15, shiftY)
        return n + 1
    }
}
