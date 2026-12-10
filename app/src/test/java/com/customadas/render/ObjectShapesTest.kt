package com.customadas.render

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.FloatBuffer

class ObjectShapesTest {
    private val F = ObjectShapes.INST_FLOATS

    // dimensi kelas sama dengan BirdEyeRenderer (lebar, panjang, tinggi)
    private val dimW = floatArrayOf(0.6f, 1.85f, 2.5f, 2.55f, 0.8f, 0.6f, 0.4f, 0.75f)
    private val dimL = floatArrayOf(0.6f, 4.5f, 8.0f, 11.0f, 2.0f, 1.8f, 0.4f, 0.15f)
    private val dimH = floatArrayOf(1.75f, 1.5f, 3.3f, 3.2f, 1.4f, 1.5f, 3.5f, 2.2f)

    private fun build(cls: Int, lowPoly: Boolean, buf: FloatBuffer = FloatBuffer.allocate(64 * F), cap: Int = 64) =
        ObjectShapes.add(buf, 0, cap, cls, 3f, 20f, dimW[cls], dimL[cls], dimH[cls], 0.5f, 0.6f, 0.7f, lowPoly)

    @Test
    fun everyClass_hasMultiplePartsWhenNotLowPoly() {
        for (cls in 0..7) {
            val n = build(cls, lowPoly = false)
            assertTrue("kelas $cls masih kotak tunggal ($n bagian)", n >= 4)
            assertTrue("kelas $cls melebihi MAX_PARTS", n <= ObjectShapes.MAX_PARTS)
        }
    }

    @Test
    fun lowPoly_isOneBoxPerObject() {
        for (cls in 0..7) assertEquals("kelas $cls", 1, build(cls, lowPoly = true))
    }

    @Test
    fun partsStayNearFootprint_andAboveGround() {
        for (cls in 0..7) {
            val buf = FloatBuffer.allocate(64 * F)
            val n = build(cls, false, buf)
            for (i in 0 until n) {
                val o = i * F
                val x = buf[o]; val y = buf[o + 1]; val z = buf[o + 2]
                val w = buf[o + 3]; val l = buf[o + 4]; val h = buf[o + 5]
                assertTrue("kelas $cls bagian $i ukuran positif", w > 0f && l > 0f && h > 0f)
                assertTrue("kelas $cls bagian $i di atas tanah", z >= 0f)
                assertTrue("kelas $cls bagian $i lateral", kotlin.math.abs(x - 3f) + w / 2 <= dimW[cls] / 2 + 0.35f)
                assertTrue("kelas $cls bagian $i longitudinal", kotlin.math.abs(y - 20f) + l / 2 <= dimL[cls] / 2 + 0.6f)
                assertTrue("kelas $cls bagian $i tinggi (${z + h} > ${dimH[cls]})", z + h <= dimH[cls] + 0.01f)
                assertEquals(1f, buf[o + 9], 0f)
            }
        }
    }

    @Test
    fun egoMazda2_matchesRealDimensions() {
        val buf = FloatBuffer.allocate(64 * F)
        val n = ObjectShapes.egoMazda2(buf, 0, 64, 0f, 0f, 0.9f, 0.9f, 0.9f, lowPoly = false)
        assertTrue(n in 10..30)
        var maxZ = 0f; var minY = 0f; var maxY = 0f
        for (i in 0 until n) {
            val o = i * F
            assertTrue(buf[o + 2] >= 0f)
            assertTrue("bagian $i terlalu lebar", kotlin.math.abs(buf[o]) + buf[o + 3] / 2 <= ObjectShapes.EGO_W / 2 + 0.13f)
            maxZ = maxOf(maxZ, buf[o + 2] + buf[o + 5])
            minY = minOf(minY, buf[o + 1] - buf[o + 4] / 2); maxY = maxOf(maxY, buf[o + 1] + buf[o + 4] / 2)
        }
        assertEquals(ObjectShapes.EGO_H, maxZ, 0.01f)                 // tinggi 1,475 m
        assertEquals(ObjectShapes.EGO_L, maxY - minY, 0.15f)         // panjang ~3,885 m (bemper sedikit menonjol)
        assertEquals(1, ObjectShapes.egoMazda2(buf, 0, 64, 0f, 0f, 1f, 1f, 1f, lowPoly = true))
    }

    @Test
    fun oncomingVehicles_faceCameraWithHeadlights_andStayInFootprint() {
        for (cls in 1..5) {
            val buf = FloatBuffer.allocate(32 * F)
            val n = ObjectShapes.add(buf, 0, 32, cls, 3f, 20f, dimW[cls], dimL[cls], dimH[cls],
                0.4f, 0.45f, 0.5f, lowPoly = false, lit = true, oncoming = true)
            assertTrue("kelas $cls oncoming bagian=$n", n in 4..ObjectShapes.MAX_PARTS)
            var hasHeadlight = false
            for (i in 0 until n) {
                val o = i * F
                val x = buf[o]; val y = buf[o + 1]; val z = buf[o + 2]
                val w = buf[o + 3]; val l = buf[o + 4]; val h = buf[o + 5]
                assertTrue("kelas $cls oncoming bagian $i di atas tanah", z >= 0f)
                assertTrue("kelas $cls oncoming bagian $i tinggi", z + h <= dimH[cls] + 0.01f)
                assertTrue("kelas $cls oncoming bagian $i lateral", kotlin.math.abs(x - 3f) + w / 2 <= dimW[cls] / 2 + 0.35f)
                assertTrue("kelas $cls oncoming bagian $i longitudinal", kotlin.math.abs(y - 20f) + l / 2 <= dimL[cls] / 2 + 0.6f)
                // Lampu depan menyala putih-kuning (R > 2 dan G > 2, bukan merah R>1 G<0.6)
                if (buf[o + 6] > 2f && buf[o + 7] > 2f && y < 20f) hasHeadlight = true
            }
            if (cls in 1..4) assertTrue("kelas $cls oncoming saat malam harus punya lampu depan putih-kuning", hasHeadlight)
        }
        // Truk oncoming: kabin berada di sisi kamera (y lebih kecil daripada bak muatan)
        val tb = FloatBuffer.allocate(32 * F)
        ObjectShapes.add(tb, 0, 32, 2, 0f, 20f, dimW[2], dimL[2], dimH[2], 0.4f, 0.4f, 0.4f, lowPoly = false, lit = false, oncoming = true)
        val cargoY = tb[1]; val cabY = tb[F + 1]
        assertTrue("truk oncoming kabin ($cabY) harus di depan menghadap kamera (< bak $cargoY)", cabY < cargoY)
    }

    @Test
    fun neverWritesPastCapacity() {
        val cap = 3
        val buf = FloatBuffer.allocate(cap * F)   // menulis di luar -> IndexOutOfBounds
        for (cls in 0..7) assertEquals(cap, build(cls, false, buf, cap).coerceAtMost(cap))
        assertEquals(cap, ObjectShapes.add(buf, cap, cap, 2, 0f, 0f, 2.5f, 8f, 3.3f, 1f, 1f, 1f, false))
    }

    // ── v1.9.2 lampu lalu lintas dua tipe ──

    @Test
    fun trafficLight_typeFromBboxAspect_withHysteresis() {
        // rumah mendatar: 3 lampu berjajar → kotak ±3× lebih lebar (dalam piksel)
        assertTrue(ObjectShapes.trafficLightOverhead(false, 0.06f, 0.034f))          // aspek 3,1
        assertTrue(!ObjectShapes.trafficLightOverhead(true, 0.02f, 0.11f))           // tegak, aspek 0,32
        // hampir persegi → pertahankan tipe sebelumnya
        assertTrue(ObjectShapes.trafficLightOverhead(true, 0.03f, 0.053f))           // aspek ~1,0
        assertTrue(!ObjectShapes.trafficLightOverhead(false, 0.03f, 0.053f))
        assertTrue(ObjectShapes.trafficLightOverhead(true, 0f, 0.05f))               // kotak rusak → tetap
    }

    @Test
    fun trafficLight_overhead_poleAtLeftKerb_houseHigh() {
        val buf = FloatBuffer.allocate(16 * F)
        val n = ObjectShapes.trafficLight(buf, 0, 16, 0f, 25f, overhead = true, active = 0)
        assertTrue(n in 4..ObjectShapes.MAX_PARTS)
        // bagian 0 = tiang: di tepi kiri, berdiri di tanah, setinggi lengan
        assertEquals(ObjectShapes.TL_KERB_X, buf[0], 1e-4f)
        assertEquals(0f, buf[2], 0f)
        assertTrue(buf[5] > ObjectShapes.TL_ARM_Z)
        // rumah (bagian 2) mendatar di atas jalan
        assertTrue(buf[2 * F + 3] > buf[2 * F + 5] * 2f)
        assertEquals(ObjectShapes.TL_ARM_Z, buf[2 * F + 2] + buf[2 * F + 5] / 2f, 0.01f)
        // lengan menyambung tiang → rumah
        val armL = buf[F] - buf[F + 3] / 2f
        val armR = buf[F] + buf[F + 3] / 2f
        assertTrue(armL <= buf[0] && armR >= 0f)
        // lampu di kiri jauh → tiang lebih kiri lagi, lengan tetap 2,5..8 m
        assertEquals(-8.5f, ObjectShapes.trafficArmPoleX(-6f), 1e-4f)
        assertEquals(-4.5f, ObjectShapes.trafficArmPoleX(3f), 1e-4f)
        assertEquals(1f, ObjectShapes.trafficArmPoleX(9f), 1e-4f)
        // jalan multi-lajur (lebar 12,8 m → roadHalfW = 6,4 m → kerbHalf = 8,8 m): tiang tetap di luar garis tepi putih
        val kerb4 = ObjectShapes.kerbHalfWidth(6.4f, 3.2f)
        assertEquals(8.8f, kerb4, 1e-4f)
        assertEquals(4.5f, ObjectShapes.kerbHalfWidth(3.2f, 3.2f), 1e-4f)
        assertEquals(-kerb4, ObjectShapes.trafficArmPoleX(-0.5f, -kerb4), 1e-4f)
        assertEquals(-kerb4, ObjectShapes.trafficArmPoleX(1.5f, -kerb4), 1e-4f)
        // rambu tepi jalan (STOP/tiang berdiri) tidak pernah masuk ke aspal (simetris & asimetris)
        assertEquals(-kerb4, ObjectShapes.roadsideX(-6.5f, kerb4), 1e-4f)
        assertEquals(-9.2f, ObjectShapes.roadsideX(-9.2f, kerb4), 1e-4f)
        assertEquals(kerb4, ObjectShapes.roadsideX(3.0f, kerb4), 1e-4f)
        assertEquals(-2.9f, ObjectShapes.roadsideX(-1.5f, 2.9f, 9.3f), 1e-4f)
        assertEquals(9.3f, ObjectShapes.roadsideX(4.0f, 2.9f, 9.3f), 1e-4f)
        // v1.12 (P2-5): standar Permenhub PM 49/2014 horizontal = Merah (kiri) – Kuning (tengah) – Hijau (kanan)
        val redBuf = FloatBuffer.allocate(16 * F)
        val nr = ObjectShapes.trafficLight(redBuf, 0, 16, 0f, 25f, overhead = true, active = 1)
        val redLamp = (0 until nr).first { redBuf[it * F + 3] == 0.2f && redBuf[it * F + 6] > 1f }
        assertTrue("lampu merah di kiri rumah horizontal", redBuf[redLamp * F] < -0.2f)
        // lowPoly: satu kotak, tetap menggantung
        assertEquals(1, ObjectShapes.trafficLight(buf, 0, 16, 0f, 25f, overhead = true, active = 1, lowPoly = true))
        assertTrue(buf[2] > 5f)
    }

    @Test
    fun trafficLight_activeColorGlows_othersDim() {
        for (overhead in listOf(false, true)) for (active in 1..3) {
            val buf = FloatBuffer.allocate(16 * F)
            val n = ObjectShapes.trafficLight(buf, 0, 16, 2f, 20f, overhead, active)
            val lamps = (0 until n).filter { buf[it * F + 3] == 0.2f && buf[it * F + 4] == 0.04f }
            assertEquals(3, lamps.size)
            val glowing = lamps.filter { maxOf(buf[it * F + 6], buf[it * F + 7]) > 1f }
            assertEquals("overhead=$overhead active=$active", 1, glowing.size)
            val i = glowing[0] * F
            when (active) {
                1 -> assertTrue(buf[i + 6] > 1f && buf[i + 7] < 0.5f)               // merah
                2 -> assertTrue(buf[i + 6] > 1f && buf[i + 7] > 1f)                 // kuning
                3 -> assertTrue(buf[i + 7] > 1f && buf[i + 6] < 0.5f)               // hijau
            }
            for (j in lamps) if (j != glowing[0]) assertTrue(maxOf(buf[j * F + 6], buf[j * F + 7]) < 0.3f)
        }
        // tidak diketahui: tidak ada yang memancar
        val buf = FloatBuffer.allocate(16 * F)
        val n = ObjectShapes.trafficLight(buf, 0, 16, 0f, 20f, false, 0)
        assertTrue((0 until n).none { buf[it * F + 6] > 1f || buf[it * F + 7] > 1f })
    }

    @Test
    fun trafficLight_standing_redOnTop() {
        val buf = FloatBuffer.allocate(16 * F)
        val n = ObjectShapes.trafficLight(buf, 0, 16, 0f, 20f, overhead = false, active = 1)
        val lamps = (0 until n).filter { buf[it * F + 3] == 0.2f && buf[it * F + 4] == 0.04f }
        val top = lamps.maxByOrNull { buf[it * F + 2] }!!
        assertTrue(buf[top * F + 6] > 1f)
        var maxZ = 0f
        for (i in 0 until n) maxZ = maxOf(maxZ, buf[i * F + 2] + buf[i * F + 5])
        assertEquals(ObjectShapes.TL_POLE_H, maxZ, 0.01f)
    }

    // ── v1.11.1 audit objek 3D: perlintasan kereta, papan exit, stopSign, truk/bus, motor ──

    @Test
    fun railCrossing_partsLitLowPolyAndFade() {
        val buf = FloatBuffer.allocate(32 * F)
        val nLit = ObjectShapes.railCrossing(buf, 0, 32, 0f, 40f, 5f, lit = true, lowPoly = false)
        assertEquals(ObjectShapes.RAIL_PARTS, nLit)
        var glowing = 0
        for (i in 0 until nLit) {
            val o = i * F
            assertTrue("bagian $i di atas tanah", buf[o + 2] >= 0f)
            if (buf[o + 6] > 1f) glowing++
        }
        assertEquals("4 lampu merah menyala saat lit=true", 4, glowing)

        val nDim = ObjectShapes.railCrossing(buf, 0, 32, 0f, 40f, 5f, lit = false, lowPoly = false)
        assertEquals(ObjectShapes.RAIL_PARTS, nDim)
        assertEquals("tidak ada lampu > 1 saat lit=false", 0, (0 until nDim).count { buf[it * F + 6] > 1f })

        assertEquals(2, ObjectShapes.railCrossing(buf, 0, 32, 0f, 40f, 5f, lit = false, lowPoly = true))
        assertEquals(5, ObjectShapes.railCrossing(buf, 0, 5, 0f, 40f, 5f, lit = true, lowPoly = false))

        // fade jarak ke latar (bg = 1,1,1) mencerahkan warna kotak lampu hitam
        val faded = FloatBuffer.allocate(32 * F)
        ObjectShapes.railCrossing(faded, 0, 32, 0f, 100f, 5f, lit = false, lowPoly = false, fade = 0.5f, bgR = 1f, bgG = 1f, bgB = 1f)
        assertTrue(faded[1 * F + 6] > 0.4f)
        // v1.12 (P1-7): orientasi ruas miring (ux, uy) memutar posisi y dua tiang
        val skew = FloatBuffer.allocate(32 * F)
        ObjectShapes.railCrossing(skew, 0, 32, 0f, 40f, 5f, lit = false, lowPoly = true, ux = 0.866f, uy = -0.5f)
        assertTrue("tiang kiri & kanan bergeser y mengikuti sudut ruas", kotlin.math.abs(skew[1] - skew[F + 1]) > 5f)
    }

    @Test
    fun exitSign_partsGroundedLeftSideAndFade() {
        val buf = FloatBuffer.allocate(16 * F)
        val n = ObjectShapes.exitSign(buf, 0, 16, 0f, 80f, 7f, lowPoly = false)
        assertEquals(ObjectShapes.EXIT_PARTS, n)
        assertEquals("tiang menyentuh tanah", 0f, buf[2], 0f)
        assertTrue("papan di sisi kiri jalan", ObjectShapes.exitPanelX(0f, 7f) < 0f)
        assertEquals(ObjectShapes.EXIT_PANEL_Z, buf[2 * F + 2], 1e-4f)
        assertEquals(1, ObjectShapes.exitSign(buf, 0, 16, 0f, 80f, 7f, lowPoly = true))
        assertEquals(3, ObjectShapes.exitSign(buf, 0, 3, 0f, 80f, 7f, lowPoly = false))

        val faded = FloatBuffer.allocate(16 * F)
        ObjectShapes.exitSign(faded, 0, 16, 0f, 200f, 7f, lowPoly = false, fade = 0.5f, bgR = 0.9f, bgG = 0.9f, bgB = 0.9f)
        assertTrue("hijau papan memudar ke latar", faded[2 * F + 6] > 0.4f)
    }

    @Test
    fun stopSign_singleRoundedDiscNoCross() {
        val buf = FloatBuffer.allocate(16 * F)
        val n = build(7, lowPoly = false, buf = buf)
        assertEquals(4, n)
        // bagian 2 = 1 pelat cakram merah tumpul (rx & rz ≥ 0,35·w), bukan 2 kotak silang '+'
        assertTrue("pelat merah membulat segi-delapan", buf[2 * F + 10] >= dimW[7] * 0.35f && buf[2 * F + 12] >= dimW[7] * 0.35f)
    }

    @Test
    fun truckAndBus_separateLeftRightWheels() {
        for ((cls, expectedWheels) in listOf(2 to 6, 3 to 4)) {
            val buf = FloatBuffer.allocate(32 * F)
            val n = build(cls, lowPoly = false, buf = buf)
            var wheels = 0
            for (i in 0 until n) {
                val o = i * F
                if (buf[o + 6] == 0.10f && buf[o + 2] == 0f) {
                    assertTrue("kelas $cls roda $i bukan silinder penuh", buf[o + 3] < 0.5f)
                    wheels++
                }
            }
            assertEquals("kelas $cls jumlah roda terpisah", expectedWheels, wheels)
        }
    }
}

/** v1.6: sudut tumpul — radius dijepit, ban silinder, tidak ada bagian kotak tajam. */
class ObjectShapesRoundTest {
    private val F = ObjectShapes.INST_FLOATS
    private val dimW = floatArrayOf(0.6f, 1.85f, 2.5f, 2.55f, 0.8f, 0.6f, 0.4f, 0.75f)
    private val dimL = floatArrayOf(0.6f, 4.5f, 8.0f, 11.0f, 2.0f, 1.8f, 0.4f, 0.15f)
    private val dimH = floatArrayOf(1.75f, 1.5f, 3.3f, 3.2f, 1.4f, 1.5f, 3.5f, 2.2f)

    @Test
    fun radiiClampedToHalfSize_andNonNegative() {
        for (cls in 0..7) {
            val buf = FloatBuffer.allocate(64 * F)
            val n = ObjectShapes.add(buf, 0, 64, cls, 0f, 10f, dimW[cls], dimL[cls], dimH[cls], 0.5f, 0.5f, 0.5f, false)
            for (i in 0 until n) {
                val o = i * F
                for (a in 0..2) {
                    val r = buf[o + 10 + a]
                    assertTrue("kelas $cls bagian $i sumbu $a", r >= 0f && r <= buf[o + 3 + a] * 0.5f + 1e-6f)
                }
                assertTrue("kelas $cls bagian $i susut", buf[o + 13] in 0f..0.5f && buf[o + 14] in 0f..0.5f)
            }
        }
    }

    @Test
    fun carBodyRounded_andTiresAreCylinders() {
        val buf = FloatBuffer.allocate(64 * F)
        val n = ObjectShapes.add(buf, 0, 64, 1, 0f, 10f, 1.85f, 4.5f, 1.5f, 0.5f, 0.5f, 0.5f, false)
        assertTrue("badan mobil membulat", buf[10] >= 0.2f && buf[11] >= 0.4f)
        var tires = 0
        for (i in 0 until n) {
            val o = i * F
            if (buf[o + 6] == 0.10f && buf[o + 3] < 0.3f) {            // ban
                assertEquals(buf[o + 4] / 2f, buf[o + 11], 1e-6f)
                assertEquals(buf[o + 5] / 2f, buf[o + 12], 1e-6f)
                tires++
            }
        }
        assertEquals(4, tires)
    }

    @Test
    fun everyPartHasSomeRounding() {
        val buf = FloatBuffer.allocate(64 * F)
        val n = ObjectShapes.egoMazda2(buf, 0, 64, 0f, 0f, 0.9f, 0.9f, 0.9f, lowPoly = false)
        for (i in 0 until n) {
            val o = i * F
            assertTrue("bagian ego $i masih bersudut tajam", buf[o + 10] > 0f && buf[o + 11] > 0f)
        }
    }
}

/** v1.7: lampu menyala = warna lampu > 1 (bercahaya); mati = warna lama. */
class ObjectShapesLitTest {
    private val F = ObjectShapes.INST_FLOATS
    private fun reds(lit: Boolean, ego: Boolean): Int {
        val buf = FloatBuffer.allocate(64 * F)
        val n = if (ego) ObjectShapes.egoMazda2(buf, 0, 64, 0f, 0f, 0.96f, 0.96f, 0.97f, false, lit)
        else ObjectShapes.add(buf, 0, 64, 1, 0f, 10f, 1.85f, 4.5f, 1.5f, 0.3f, 0.3f, 0.3f, false, lit)
        return (0 until n).count { buf[it * F + 6] == ObjectShapes.LIT_R }
    }

    @Test fun tailLightsGlowOnlyWhenLit() {
        assertEquals(2, reds(lit = true, ego = false))
        assertEquals(0, reds(lit = false, ego = false))
        assertEquals(4, reds(lit = true, ego = true))     // 2 lampu belakang + 2 lingkar samping
        assertEquals(0, reds(lit = false, ego = true))
        // v1.11.1: motor juga punya lampu belakang menyala saat lit=true
        val buf = FloatBuffer.allocate(32 * F)
        val nOn = ObjectShapes.add(buf, 0, 32, 4, 0f, 10f, 0.8f, 2.0f, 1.4f, 0.3f, 0.8f, 0.9f, false, lit = true)
        assertEquals(1, (0 until nOn).count { buf[it * F + 6] == ObjectShapes.LIT_R })
        val nOff = ObjectShapes.add(buf, 0, 32, 4, 0f, 10f, 0.8f, 2.0f, 1.4f, 0.3f, 0.8f, 0.9f, false, lit = false)
        assertEquals(0, (0 until nOff).count { buf[it * F + 6] == ObjectShapes.LIT_R })
    }

    @Test fun egoHasHeadlights() {
        val buf = FloatBuffer.allocate(64 * F)
        val n = ObjectShapes.egoMazda2(buf, 0, 64, 0f, 0f, 0.96f, 0.96f, 0.97f, false, true)
        val front = (0 until n).count { buf[it * F + 6] == ObjectShapes.HEAD_LIT && buf[it * F + 1] > 1.5f }
        assertEquals(2, front)
    }
}
