package com.customadas.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RoadLaneMatcherTest {

    private val lat0 = -6.2
    private val lon0 = 106.8

    private fun way(type: String, lanes: Int, oneway: Boolean, vararg en: Double): RoadWay {
        val c = DoubleArray(en.size)
        for (i in 0 until en.size / 2) {
            c[2 * i] = RoadGeometry.latOf(en[2 * i + 1], lat0)
            c[2 * i + 1] = RoadGeometry.lonOf(en[2 * i], lon0, lat0)
        }
        return RoadWay(type, c, maxFwd = 80, maxBwd = if (oneway) -1 else 80, lanes = lanes)
    }

    @Test
    fun oneway3Lanes_initialLaneSelection_andGpsDriftClamp() {
        // Tol 3 lajur searah ke utara (sumbu E=0, bodyW=9,6 m → pusat lajur: -3,2 / 0 / +3,2; roadHalf=5,3 m)
        val segs = RoadSnapSegments.build(listOf(way("motorway", 3, true, 0.0, -200.0, 0.0, 200.0)), lat0, lon0)

        // Mulai di tengah → lajur 2 (indeks 1), shift ≈ 0
        val mMid = RoadLaneMatcher()
        mMid.update(segs, 0.2f, 0f, 0f, 0f, 3.2f)
        assertTrue(mMid.matched)
        assertEquals(3, mMid.totalLanes)
        assertEquals(1, mMid.egoLaneIndex)
        assertTrue(mMid.hasOsmLaneMarks)
        assertEquals(0.2f, mMid.shiftE, 0.05f)
        assertEquals(6.1f, mMid.leftKerbM, 0.05f)
        assertEquals(6.1f, mMid.rightKerbM, 0.05f)

        // GPS melenceng 8 m ke kanan (keluar aspal 5,3 m) → terjepit ke lajur 3 (indeks 2, pusat +3,2 m)
        val mRight = RoadLaneMatcher()
        mRight.update(segs, 8.0f, 0f, 0f, 0f, 3.2f)
        assertTrue(mRight.matched)
        assertEquals(2, mRight.egoLaneIndex)
        assertEquals(4.8f, mRight.shiftE, 0.05f)   // 8,0 - 3,2 = geser peta +4,8 m ke timur
        // Di lajur 3 (paling kanan): bahu kiri jauh (5,3 + 3,2 + 0,8 = 9,3 m), bahu kanan dekat (5,3 - 3,2 + 0,8 = 2,9 m)
        assertEquals(9.3f, mRight.leftKerbM, 0.05f)
        assertEquals(2.9f, mRight.rightKerbM, 0.05f)

        // Di lajur 1 (paling kiri): bahu kiri dekat (2,9 m), bahu kanan jauh (9,3 m)
        val mLeft = RoadLaneMatcher()
        mLeft.update(segs, -3.1f, 0f, 0f, 0f, 3.2f)
        assertEquals(0, mLeft.egoLaneIndex)
        assertEquals(2.9f, mLeft.leftKerbM, 0.05f)
        assertEquals(9.3f, mLeft.rightKerbM, 0.05f)
    }

    @Test
    fun cameraAdas_laneChangeLeftAndRight_andBrushLineRejected() {
        val segs = RoadSnapSegments.build(listOf(way("motorway", 3, true, 0.0, -200.0, 0.0, 200.0)), lat0, lon0)
        val m = RoadLaneMatcher()
        // Mulai tenang di lajur 2 (indeks 1), kamera melihat marka di -1,6 & +1,6 (center = 0)
        m.update(segs, 0f, 0f, 0f, 0f, 3.2f, hasLeft = true, hasRight = true, leftNearX = -1.6f, rightNearX = 1.6f)
        assertEquals(1, m.egoLaneIndex)

        // 1. Senggol garis kiri (+1,0 m) lalu balik tenang ke tengah (0,0 m) → TIDAK pindah lajur!
        m.update(segs, 0f, 5f, 0f, 0.1f, 3.2f, hasLeft = true, hasRight = true, leftNearX = -0.6f, rightNearX = 2.6f, ldwState = 1)
        repeat(10) {
            m.update(segs, 0f, 10f + it, 0f, 0.1f, 3.2f, hasLeft = true, hasRight = true, leftNearX = -1.6f, rightNearX = 1.6f)
        }
        assertEquals("senggol garis lalu balik tidak boleh pindah lajur", 1, m.egoLaneIndex)

        // 2. Pindah beneran ke KIRI (lajur 2 → lajur 1): mendekati garis kiri (+1,1 m) → kamera lompat kunci lajur baru (-0,9 m)
        m.update(segs, 0f, 25f, 0f, 0.1f, 3.2f, hasLeft = true, hasRight = true, leftNearX = -0.5f, rightNearX = 2.7f, ldwState = 1)
        m.update(segs, 0f, 27f, 0f, 0.1f, 3.2f, hasLeft = true, hasRight = true, leftNearX = -2.5f, rightNearX = 0.7f, ldwState = 0)
        assertEquals("lompatan pusat lajur ke kiri harus pindah ke lajur 1 (indeks 0)", 0, m.egoLaneIndex)

        // Lewati cooldown 1,5 s sambil melaju di lajur 1
        repeat(20) {
            m.update(segs, 0f, 30f + it, 0f, 0.1f, 3.2f, hasLeft = true, hasRight = true, leftNearX = -1.6f, rightNearX = 1.6f)
        }
        assertEquals(0, m.egoLaneIndex)

        // 3. Pindah ke KANAN dengan marka sempat hilang saat ban di atas garis + LDW kanan (lajur 1 → lajur 2)
        m.update(segs, 0f, 55f, 0f, 0.1f, 3.2f, hasLeft = true, hasRight = true, leftNearX = -2.6f, rightNearX = 0.6f, ldwState = 2)
        // Marka hilang 0,3 s saat melintasi garis
        repeat(3) {
            m.update(segs, 0f, 57f + it, 0f, 0.1f, 3.2f, hasLeft = false, hasRight = false, ldwState = 2)
        }
        // Kamera mengunci lajur baru di sebelah kanan (center = +0,85 m)
        m.update(segs, 0f, 62f, 0f, 0.1f, 3.2f, hasLeft = true, hasRight = true, leftNearX = -0.75f, rightNearX = 2.45f, ldwState = 0)
        assertEquals("crossing kanan dengan jeda hilang marka harus pindah ke lajur 2 (indeks 1)", 1, m.egoLaneIndex)
    }

    @Test
    fun twoWay4Lanes_indonesiaLht_staysOnLeftHalf() {
        // Arteri 4 lajur 2 arah (bodyW = 12,8 m, half = 6,4 m): lajur arah kita hanya 0 (-4,8 m) dan 1 (-1,6 m)
        val segs = RoadSnapSegments.build(listOf(way("primary", 4, false, 0.0, -200.0, 0.0, 200.0)), lat0, lon0)
        val m = RoadLaneMatcher()
        // Walau GPS drift ke +3,5 m (sisi arus berlawanan), ego dijepit ke lajur kiri dalam (indeks 1 = -1,6 m)
        m.update(segs, 3.5f, 0f, 0f, 0f, 3.2f)
        assertTrue(m.matched)
        assertFalse(m.isOneway)
        assertEquals(4, m.totalLanes)
        assertEquals("LHT 4 lajur 2 arah maksimal indeks 1 (sisi kiri)", 1, m.egoLaneIndex)
        assertEquals(3.5f - (-1.6f), m.shiftE, 0.05f)
    }

    @Test
    fun gpsFallback_changesLaneWithHysteresis_whenCameraAbsent() {
        val segs = RoadSnapSegments.build(listOf(way("motorway", 3, true, 0.0, -200.0, 0.0, 200.0)), lat0, lon0)
        val m = RoadLaneMatcher()
        m.update(segs, 0f, 0f, 0f, 0f, 3.2f)
        assertEquals(1, m.egoLaneIndex)
        // Jitter GPS +1,5 m (< 2,2 m hysteresis) tanpa kamera → tetap lajur 2
        repeat(20) { m.update(segs, 1.5f, it * 2f, 0f, 0.1f, 3.2f) }
        assertEquals(1, m.egoLaneIndex)
        // Geser GPS +2,6 m (> 2,2 m) setelah kamera kosong > 1,5 s → pindah ke lajur 3
        m.update(segs, 2.6f, 50f, 0f, 0.1f, 3.2f)
        assertEquals(2, m.egoLaneIndex)
    }

    @Test
    fun stickyBonus_preventsJumpingToParallelRoad() {
        // Jalan utama di E=0 (3 lajur) dan jalan sejajar di E=14 (2 lajur)
        val segs = RoadSnapSegments.build(listOf(
            way("motorway", 3, true, 0.0, -200.0, 0.0, 200.0),
            way("secondary", 2, true, 14.0, -200.0, 14.0, 200.0)
        ), lat0, lon0)
        val m = RoadLaneMatcher()
        m.update(segs, 1.0f, 0f, 0f, 0f, 3.2f)
        assertEquals(3, m.totalLanes)
        // GPS drift ke E=7,8 (sedikit lebih dekat ke jalan sejajar 6,2 m vs 7,8 m), sticky 3 m tetap menahan di jalan utama
        m.update(segs, 7.8f, 10f, 0f, 0.1f, 3.2f)
        assertEquals("sticky hysteresis harus menahan ruas aktif", 3, m.totalLanes)
    }

    @Test
    fun twoWay2And4Lanes_centerDividerX_andOncomingDetection() {
        // 1. Jalan 2 lajur 2 arah (secondary 7 m, bodyW 7 m → ego di kiri -1,75 m → dividerX = +1,75 m)
        val segs2 = RoadSnapSegments.build(listOf(way("secondary", 2, false, 0.0, -200.0, 0.0, 200.0)), lat0, lon0)
        val m2 = RoadLaneMatcher()
        m2.update(segs2, -1.5f, 0f, 0f, 0f, 3.2f)
        assertTrue(m2.matched)
        assertFalse(m2.isOneway)
        assertEquals(0, m2.egoLaneIndex)
        assertEquals(1.6f, m2.centerDividerX, 0.1f)

        // Kendaraan di lajur kanan lawan (x = +3,2 m) → tampak depan meski relSpeed = 0 (track baru)
        assertTrue(RoadLaneMatcher.isOncoming(false, 3.2f, 0f, 50f, m2.centerDividerX))
        // Kendaraan menyalip di lajur kanan dengan kecepatan absolut searah (+65 km/h) → tetap tampak belakang
        assertFalse(RoadLaneMatcher.isOncoming(false, 3.2f, 15f, 50f, m2.centerDividerX))
        // Kendaraan di lajur kita (x = 0 m) → tampak belakang
        assertFalse(RoadLaneMatcher.isOncoming(false, 0f, -5f, 50f, m2.centerDividerX))
        // Hysteresis: sudah oncoming lalu agak mendekati garis (+1,5 m > 1,6 - 0,25) → tetap oncoming
        assertTrue(RoadLaneMatcher.isOncoming(true, 1.5f, -80f, 50f, m2.centerDividerX))

        // 2. Jalan 4 lajur 2 arah (ego di lajur 0 paling kiri = -4,8 m → dividerX = +4,8 m)
        val segs4 = RoadSnapSegments.build(listOf(way("primary", 4, false, 0.0, -200.0, 0.0, 200.0)), lat0, lon0)
        val m4 = RoadLaneMatcher()
        m4.update(segs4, -4.5f, 0f, 0f, 0f, 3.2f)
        assertEquals(0, m4.egoLaneIndex)
        assertEquals(4.8f, m4.centerDividerX, 0.1f)
        // Lajur 2 kiri searah (x = +3,2 m < 4,8 m) → tetap searah (tampak belakang)!
        assertFalse(RoadLaneMatcher.isOncoming(false, 3.2f, 0f, 50f, m4.centerDividerX))
        // Lajur 3 lawan (x = +6,4 m > 4,8 m) → berlawanan arah (tampak depan)!
        assertTrue(RoadLaneMatcher.isOncoming(false, 6.4f, 0f, 50f, m4.centerDividerX))

        // 3. Jalan 1 arah: centerDividerX = NaN; mobil di kanan searah tidak oncoming, tapi gerak lawan cepat terdeteksi
        val segs1 = RoadSnapSegments.build(listOf(way("motorway", 3, true, 0.0, -200.0, 0.0, 200.0)), lat0, lon0)
        val m1 = RoadLaneMatcher()
        m1.update(segs1, 0f, 0f, 0f, 0f, 3.2f)
        assertTrue(m1.centerDividerX.isNaN())
        assertFalse(RoadLaneMatcher.isOncoming(false, 3.2f, 0f, 80f, Float.NaN))
        assertTrue(RoadLaneMatcher.isOncoming(false, 3.2f, -80f, 40f, Float.NaN))   // abs = -40 km/h
    }

    @Test
    fun tenAndTwelveLanes_andAsymmetricForwardBackward_andNoMarkings() {
        // 1. Jalan 10 lajur 2 arah (bodyW = 32 m, half = 16 m → 5 lajur kiri: indeks 0..4, 5 lajur kanan lawan)
        val segs10 = RoadSnapSegments.build(listOf(way("primary", 10, false, 0.0, -200.0, 0.0, 200.0)), lat0, lon0)
        val m10 = RoadLaneMatcher()
        m10.update(segs10, -14.0f, 0f, 0f, 0f, 3.2f)
        assertTrue(m10.matched)
        assertEquals(10, m10.totalLanes)
        assertEquals(0, m10.egoLaneIndex)             // lajur 1 paling kiri (-14,4 m)
        assertEquals(14.4f, m10.centerDividerX, 0.1f) // garis tengah 14,4 m di kanan ego
        // GPS drift ke sisi arus lawan (+5 m) → dijepit ke lajur 5 kiri dalam (indeks 4 = -1,6 m)
        val m10c = RoadLaneMatcher()
        m10c.update(segs10, 5.0f, 0f, 0f, 0f, 3.2f)
        assertEquals(4, m10c.egoLaneIndex)
        assertEquals(1.6f, m10c.centerDividerX, 0.1f)
        assertTrue(RoadLaneMatcher.isOncoming(false, 3.2f, 0f, 50f, m10c.centerDividerX))

        // 2. Jalan 12 lajur 1 arah → semua 12 lajur (0..11) didukung penuh
        val segs12 = RoadSnapSegments.build(listOf(way("motorway", 12, true, 0.0, -200.0, 0.0, 200.0)), lat0, lon0)
        val m12 = RoadLaneMatcher()
        m12.update(segs12, 17.5f, 0f, 0f, 0f, 3.2f)
        assertEquals(12, m12.totalLanes)
        assertEquals(11, m12.egoLaneIndex)
        assertTrue(m12.centerDividerX.isNaN())

        // 3. Jalan asimetris OSM: lanes=3, lanes:forward=2, lanes:backward=1 (2 arah, 2 lajur ke utara, 1 lajur ke selatan)
        val c3 = doubleArrayOf(
            RoadGeometry.latOf(-200.0, lat0), RoadGeometry.lonOf(0.0, lon0, lat0),
            RoadGeometry.latOf(200.0, lat0), RoadGeometry.lonOf(0.0, lon0, lat0)
        )
        val asym = RoadWay("primary", c3, maxFwd = 60, maxBwd = 60, lanes = 3, lanesFwd = 2, lanesBwd = 1)
        val segsA = RoadSnapSegments.build(listOf(asym), lat0, lon0)
        // Melaju ke UTARA (heading 0°): punya 2 lajur (indeks 0 = -3,2 m & indeks 1 = 0,0 m), garis tengah di +1,6 m
        val mNorth = RoadLaneMatcher()
        mNorth.update(segsA, 0.1f, 0f, 0f, 0f, 3.2f)
        assertEquals(1, mNorth.egoLaneIndex)
        assertEquals(1.6f, mNorth.centerDividerX, 0.1f)
        assertTrue(RoadLaneMatcher.isOncoming(false, 3.2f, 0f, 50f, mNorth.centerDividerX))
        // Melaju ke SELATAN (heading 180°): hanya punya 1 lajur (indeks 0 = -3,2 m), garis tengah di +1,6 m (2 lajur lawan di kanan)
        val mSouth = RoadLaneMatcher()
        mSouth.update(segsA, 0.0f, 0f, 180f, 0f, 3.2f)
        assertEquals(0, mSouth.egoLaneIndex)
        assertEquals(1.6f, mSouth.centerDividerX, 0.1f)

        // 4. Jalan dengan lane_markings=no → hasOsmLaneMarks = false
        val noMark = RoadWay("secondary", c3, maxFwd = 40, maxBwd = 40, lanes = 2, laneMarkings = false)
        val mNo = RoadLaneMatcher()
        mNo.update(RoadSnapSegments.build(listOf(noMark), lat0, lon0), -1.5f, 0f, 0f, 0f, 3.2f)
        assertTrue(mNo.matched)
        assertFalse(mNo.hasOsmLaneMarks)

        // 5. Flyover (layer=1, concrete) di atas jalan tanah (layer=0, asphalt): sticky menahan egoLayer=1
        val fly = RoadWay("motorway", c3, maxFwd = 80, maxBwd = -1, lanes = 2, bridge = true, layer = 1, surface = RoadGeometry.SURFACE_CONCRETE)
        val gnd = RoadWay("primary", c3, maxFwd = 60, maxBwd = 60, lanes = 4, layer = 0, surface = RoadGeometry.SURFACE_ASPHALT)
        val mFly = RoadLaneMatcher()
        mFly.update(RoadSnapSegments.build(listOf(fly), lat0, lon0), 0f, 0f, 0f, 0f, 3.2f)
        assertEquals(1, mFly.egoLayer)
        assertEquals(RoadGeometry.SURFACE_CONCRETE, mFly.egoSurface)
        // Masuk segmen yang berisi keduanya di posisi yang sama → tetap bertahan di layer=1 (flyover)
        mFly.update(RoadSnapSegments.build(listOf(gnd, fly), lat0, lon0), 0f, 10f, 0f, 0.1f, 3.2f)
        assertEquals(1, mFly.egoLayer)

        // 6. Jalur Busway (lajur kanan indeks 2 = bit 4): saat GPS dekat lajur 2 (kanan), ego otomatis pilih lajur 1 (umum)
        val busRoad = RoadWay("primary", c3, maxFwd = 60, maxBwd = -1, lanes = 3, busLaneMask = 4)
        val mBus = RoadLaneMatcher()
        mBus.update(RoadSnapSegments.build(listOf(busRoad), lat0, lon0), 3.1f, 0f, 0f, 0f, 3.2f)
        assertEquals("lajur busway tidak boleh jadi pilihan default mobil pribadi", 1, mBus.egoLaneIndex)

        // 7. Fase 3: PJU lit, bundaran (menahan pindah lajur palsu), jalan rusak, turunan curam (arah balik = tanjakan), tol
        assertEquals(1.toByte(), OverpassClient.litOf("yes"))
        assertEquals((-1).toByte(), OverpassClient.litOf("no"))
        assertTrue(OverpassClient.roughOf("very_bad"))
        assertFalse(OverpassClient.roughOf("good"))
        assertEquals((-1).toByte(), OverpassClient.steepInclineOf("-10%"))
        assertEquals(1.toByte(), OverpassClient.steepInclineOf("12%"))
        assertEquals(0.toByte(), OverpassClient.steepInclineOf("4%"))

        val hill = RoadWay("primary", c3, maxFwd = 60, maxBwd = 60, lanes = 2,
            lit = -1, roundabout = true, roughRoad = true, steepIncline = -1, tollRoad = true)
        val mH = RoadLaneMatcher()
        val segsH = RoadSnapSegments.build(listOf(hill), lat0, lon0)
        mH.update(segsH, -1.6f, 0f, 0f, 0f, 3.2f)
        assertTrue(mH.isRoundabout && mH.isRoughRoad && mH.isTollRoad)
        assertEquals(-1, mH.litState)
        assertEquals(-1, mH.steepIncline) // ke utara = turunan
        // Melaju arah balik (selatan 180°) → turunan jadi tanjakan (+1)
        val mRev = RoadLaneMatcher()
        mRev.update(segsH, 1.6f, 0f, 180f, 0f, 3.2f)
        assertEquals(1, mRev.steepIncline)
        // Cooldown RoadContextAlerter
        val alerter = com.customadas.assist.RoadContextAlerter()
        assertEquals(com.customadas.assist.RoadContextAlerter.KIND_STEEP_DOWN,
            alerter.update(40f, 1000L, -1, true, false, false, false, false))
        assertEquals(0, alerter.update(40f, 2000L, -1, true, false, false, false, false)) // cooldown 5 mnt
    }
}
