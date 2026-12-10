package com.customadas.render

/**
 * Palet warna renderer 3D (v0.9). Dua instance konstan → ganti tema = tukar referensi (tanpa alokasi di onDrawFrame).
 * DAY mengikuti tampilan referensi pengguna: tanah putih-abu, jalan abu, marka putih, kendaraan lain abu gelap.
 */
class RenderPalette(
    val bg: FloatArray,          // latar + fog (rgb)
    val ground: FloatArray,      // v1.3: tanah dekat (bawah layar) pada gradien latar (rgb)
    val skyTop: FloatArray,      // v1.3: langit di tepi atas (rgb); cakrawala = bg
    var vignette: Float,         // v1.3: kekuatan vinyet (0 = mati)
    var shadowAlpha: Float,      // v1.3: bayangan lembut di bawah mobil ego
    var glowAlpha: Float,        // v1.3: sorot mobil depan
    val road: FloatArray,        // permukaan jalan (rgb)
    val roadEdge: FloatArray,    // marka tepi jalan peta (rgb)
    val wall: FloatArray,        // v1.11: dinding beton jembatan & terowongan (rgb; sisi ×0,72, atas ×1,0)
    val railSteel: FloatArray,   // v1.12 (P1-7): baja rel kereta (terang, bukan balok hitam)
    val zoss: FloatArray,        // v1.18: karpet merah Zona Selamat Sekolah (ZoSS)
    val bump: FloatArray,        // v1.14: strip polisi tidur 3D (kuning-oranye redup)
    val busLane: FloatArray,     // v1.15: jalur khusus busway/TransJakarta (merah-bata lembut)
    val cycleLane: FloatArray,   // v1.15: jalur sepeda perkotaan (hijau lembut)
    val sidewalk: FloatArray,    // v1.15: trotoar pejalan kaki (beton terang)
    val guideBlock: FloatArray,  // v1.18: guiding block kuning tunanetra di trotoar
    val water: FloatArray,       // v1.18: pita sungai/kanal biru lembut di bawah jembatan
    val tunnelLed: FloatArray,   // v1.18: lampu LED putih-hangat terowongan & PJU flyover
    val egoPaint: FloatArray,    // v1.12 (P1-4): cat mobil ego adaptif siang/malam (cegah silau atap malam)
    val marking: FloatArray,     // marka putus-putus (rgba)
    val lane: FloatArray,        // pita lajur ADAS (rgb)
    val carpet: FloatArray,      // karpet jalur ego normal (rgb)
    var carpetAlpha: Float,
    val fov: FloatArray,         // kerucut FOV (rgba)
    val vehicle: FloatArray,     // mobil/truk/bus lain (rgb)
    val route: FloatArray,       // v1.0: garis rute navigasi (rgba)
    var fogStart: Float,
    var fogEnd: Float
) {
    /** Salinan kerja (array baru) — dipakai renderer untuk transisi tema; dibuat sekali, bukan per frame. */
    fun copyOf(): RenderPalette = RenderPalette(
        bg.copyOf(), ground.copyOf(), skyTop.copyOf(), vignette, shadowAlpha, glowAlpha, road.copyOf(), roadEdge.copyOf(),
        wall.copyOf(), railSteel.copyOf(), zoss.copyOf(), bump.copyOf(), busLane.copyOf(), cycleLane.copyOf(), sidewalk.copyOf(),
        guideBlock.copyOf(), water.copyOf(), tunnelLed.copyOf(), egoPaint.copyOf(), marking.copyOf(), lane.copyOf(), carpet.copyOf(), carpetAlpha,
        fov.copyOf(), vehicle.copyOf(), route.copyOf(), fogStart, fogEnd
    )

    /**
     * v1.3.1: dekati [t] sebesar [k] (0..1) — transisi siang ↔ malam halus, tanpa alokasi.
     * @return true bila masih berubah.
     */
    fun blendToward(t: RenderPalette, k: Float): Boolean {
        var d = 0f
        d += mix(bg, t.bg, k); d += mix(ground, t.ground, k); d += mix(skyTop, t.skyTop, k)
        d += mix(road, t.road, k); d += mix(roadEdge, t.roadEdge, k); d += mix(wall, t.wall, k)
        d += mix(railSteel, t.railSteel, k); d += mix(zoss, t.zoss, k); d += mix(bump, t.bump, k); d += mix(busLane, t.busLane, k)
        d += mix(cycleLane, t.cycleLane, k); d += mix(sidewalk, t.sidewalk, k); d += mix(guideBlock, t.guideBlock, k)
        d += mix(water, t.water, k); d += mix(tunnelLed, t.tunnelLed, k); d += mix(egoPaint, t.egoPaint, k); d += mix(marking, t.marking, k)
        d += mix(lane, t.lane, k); d += mix(carpet, t.carpet, k); d += mix(fov, t.fov, k)
        d += mix(vehicle, t.vehicle, k); d += mix(route, t.route, k)
        carpetAlpha += (t.carpetAlpha - carpetAlpha) * k
        vignette += (t.vignette - vignette) * k
        shadowAlpha += (t.shadowAlpha - shadowAlpha) * k
        glowAlpha += (t.glowAlpha - glowAlpha) * k
        fogStart += (t.fogStart - fogStart) * k
        fogEnd += (t.fogEnd - fogEnd) * k
        return d > 1e-3f
    }

    private fun mix(a: FloatArray, b: FloatArray, k: Float): Float {
        var d = 0f
        for (i in a.indices) { val e = b[i] - a[i]; a[i] += e * k; d += kotlin.math.abs(e) }
        return d
    }

    companion object {
        val NIGHT = RenderPalette(
            bg = floatArrayOf(0.043f, 0.059f, 0.09f),
            ground = floatArrayOf(0.035f, 0.045f, 0.07f),
            skyTop = floatArrayOf(0.005f, 0.01f, 0.03f),
            vignette = 0.35f, shadowAlpha = 0.55f, glowAlpha = 0.55f,
            road = floatArrayOf(0.10f, 0.12f, 0.16f),
            roadEdge = floatArrayOf(0.30f, 0.33f, 0.40f),
            wall = floatArrayOf(0.32f, 0.35f, 0.42f),
            railSteel = floatArrayOf(0.45f, 0.48f, 0.54f),
            zoss = floatArrayOf(0.42f, 0.12f, 0.12f),
            bump = floatArrayOf(0.76f, 0.60f, 0.14f),
            busLane = floatArrayOf(0.42f, 0.20f, 0.18f),
            cycleLane = floatArrayOf(0.16f, 0.36f, 0.24f),
            sidewalk = floatArrayOf(0.22f, 0.25f, 0.30f),
            guideBlock = floatArrayOf(0.62f, 0.50f, 0.12f),
            water = floatArrayOf(0.09f, 0.17f, 0.28f),
            tunnelLed = floatArrayOf(1.00f, 0.95f, 0.80f),
            egoPaint = floatArrayOf(0.72f, 0.75f, 0.80f),
            marking = floatArrayOf(0.55f, 0.58f, 0.65f, 0.55f),
            lane = floatArrayOf(0.95f, 0.95f, 1f),
            carpet = floatArrayOf(0.24f, 0.55f, 1f),
            carpetAlpha = 0.22f,
            fov = floatArrayOf(1f, 1f, 1f, 0.05f),
            vehicle = floatArrayOf(0.62f, 0.68f, 0.78f),
            route = floatArrayOf(0.25f, 0.62f, 1f, 0.85f),
            fogStart = 55f, fogEnd = 150f
        )
        val DAY = RenderPalette(
            bg = floatArrayOf(0.90f, 0.91f, 0.93f),
            ground = floatArrayOf(0.86f, 0.875f, 0.90f),
            skyTop = floatArrayOf(0.56f, 0.70f, 0.90f),
            vignette = 0.16f, shadowAlpha = 0.30f, glowAlpha = 0.45f,
            road = floatArrayOf(0.66f, 0.68f, 0.71f),
            roadEdge = floatArrayOf(0.97f, 0.97f, 0.98f),
            wall = floatArrayOf(0.52f, 0.55f, 0.60f),
            railSteel = floatArrayOf(0.62f, 0.65f, 0.70f),
            zoss = floatArrayOf(0.76f, 0.22f, 0.20f),
            bump = floatArrayOf(0.88f, 0.72f, 0.16f),
            busLane = floatArrayOf(0.76f, 0.42f, 0.36f),
            cycleLane = floatArrayOf(0.40f, 0.72f, 0.50f),
            sidewalk = floatArrayOf(0.80f, 0.81f, 0.83f),
            guideBlock = floatArrayOf(0.94f, 0.78f, 0.16f),
            water = floatArrayOf(0.46f, 0.68f, 0.86f),
            tunnelLed = floatArrayOf(1.00f, 0.95f, 0.82f),
            egoPaint = floatArrayOf(0.96f, 0.96f, 0.97f),
            marking = floatArrayOf(0.98f, 0.98f, 0.99f, 0.95f),
            lane = floatArrayOf(0.99f, 0.99f, 1f),
            carpet = floatArrayOf(0.20f, 0.45f, 0.95f),
            carpetAlpha = 0.28f,
            fov = floatArrayOf(1f, 1f, 1f, 0.12f),
            vehicle = floatArrayOf(0.32f, 0.35f, 0.40f),
            route = floatArrayOf(0.12f, 0.45f, 1f, 0.85f),
            fogStart = 60f, fogEnd = 160f
        )
    }
}
