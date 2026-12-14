package com.customadas.assist

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AssistLogicTest {

    /** Ekspektasi di kelas ini ditulis dalam bahasa Indonesia (v1.8: default app = English). */
    @org.junit.Before fun useIndonesian() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.ID }
    @org.junit.After fun resetLanguage() { com.customadas.util.I18n.lang = com.customadas.util.AppLang.EN }

    // ---------- batas kecepatan ----------
    @Test
    fun parseMaxspeed() {
        assertEquals(60, SpeedLimit.parseMaxspeed("60"))
        assertEquals(80, SpeedLimit.parseMaxspeed(" 80 km/h"))
        assertEquals(64, SpeedLimit.parseMaxspeed("40 mph"))
        assertNull(SpeedLimit.parseMaxspeed("none"))
        assertNull(SpeedLimit.parseMaxspeed("ID:urban"))
        assertNull(SpeedLimit.parseMaxspeed("60;80"))
        assertNull(SpeedLimit.parseMaxspeed(null))
        assertNull(SpeedLimit.parseMaxspeed("0"))
    }

    /** Jalan utara-selatan di x=0 (dua arah, 60) dan jalur tol paralel oneway ke utara di x=12 (100). */
    private fun segs() = LimitSegments(0.0, 0.0,
        ax = floatArrayOf(0f, 12f, 40f), ay = floatArrayOf(-100f, -100f, -100f),
        bx = floatArrayOf(0f, 12f, 40f), by = floatArrayOf(100f, 100f, 100f),
        fwd = intArrayOf(60, 100, 0), bwd = intArrayOf(60, -1, 0), count = 3)

    @Test
    fun matcher_directionAndOneway() {
        val s = segs()
        assertEquals(60, SpeedLimitMatcher.match(s, 2f, 0f, 0f))        // ke utara di jalan 60
        assertEquals(60, SpeedLimitMatcher.match(s, 2f, 0f, 180f))      // ke selatan juga boleh (dua arah)
        assertEquals(100, SpeedLimitMatcher.match(s, 10f, 0f, 5f))      // di tol, ke utara
        assertEquals(60, SpeedLimitMatcher.match(s, 7f, 0f, 180f))      // ke selatan dekat tol oneway → jalan biasa
        assertEquals(SpeedLimitMatcher.NO_MATCH, SpeedLimitMatcher.match(s, 2f, 0f, 90f))   // tegak lurus
        assertEquals(0, SpeedLimitMatcher.match(s, 39f, 0f, 0f))        // ruas tanpa tag
        assertEquals(SpeedLimitMatcher.NO_MATCH, SpeedLimitMatcher.match(s, 80f, 0f, 0f))  // jauh
    }

    @Test
    fun tracker_hysteresis() {
        val t = SpeedLimitTracker()
        assertEquals(60, t.update(60, 0))                // pertama langsung
        assertEquals(60, t.update(80, 100))
        assertEquals(60, t.update(80, 1500))
        assertEquals(80, t.update(80, 2200))             // stabil ≥ 2 s
        assertEquals(80, t.update(-1, 3000))
        assertEquals(80, t.update(0, 7000))
        assertEquals(0, t.update(-1, 8100))              // 5 s tanpa batas
    }

    @Test
    fun overspeed() {
        val p = OverspeedPolicy()
        assertFalse(p.update(64f, 60, 5, 0)); assertFalse(p.over)
        assertFalse(p.update(70f, 60, 5, 1000)); assertTrue(p.over)
        assertFalse(p.update(70f, 60, 5, 3500))
        assertTrue(p.update(70f, 60, 5, 4000))
        assertFalse(p.update(70f, 60, 5, 30_000))
        assertTrue(p.update(70f, 60, 5, 64_100))
        assertFalse(p.update(90f, 0, 5, 70_000)); assertFalse(p.over)
    }

    // ---------- mobil depan jalan ----------
    @Test
    fun leadDeparture_firesOnceWhenLeadMovesAway() {
        val d = LeadDeparture()
        var t = 0L
        var fired = 0
        fun step(v: Float, dist: Float, id: Int = 7, fcw: Int = 0) {
            if (d.update(v, if (dist > 0f) id else -1, dist, fcw, t)) fired++; t += 100
        }
        repeat(40) { step(0.5f, 6f + (it % 3) * 0.3f) }        // berhenti 4 s, derau jarak ±0,6 m
        assertEquals(0, fired); assertEquals(7, d.targetId)
        repeat(10) { step(0.5f, 7f + it * 0.5f) }              // mulai menjauh
        repeat(20) { step(0.5f, 12f) }
        assertEquals(1, fired)
        repeat(30) { step(0.5f, 14f) }
        assertEquals(1, fired)                                  // sekali saja
        repeat(5) { step(20f, 14f) }                            // ego jalan → reset
        repeat(40) { step(0f, 5f) }
        repeat(25) { step(0f, -1f) }                            // objek hilang padahal dekat → tidak
        assertEquals(1, fired)
    }

    @Test
    fun leadDeparture_blockedByFcwAndEgoMoving() {
        val d = LeadDeparture()
        var t = 0L
        repeat(40) { d.update(0f, 3, 6f, 0, t); t += 100 }
        repeat(30) { assertFalse(d.update(0f, 3, 12f, 1, t)); t += 100 }     // FCW aktif
        repeat(30) { assertFalse(d.update(4f, 3, 12f, 0, t)); t += 100 }     // ego merayap (3..5 km/h)
        var fired = false
        repeat(20) { fired = fired || d.update(0f, 3, 12f, 0, t); t += 100 }
        assertTrue(fired)
    }

    /** Laporan uji TS10s (parkir): orang/motor lewat di depan, lalu mobil parkir jauh jadi "terdekat". */
    @Test
    fun leadDeparture_passingObjectsDoNotFire() {
        val d = LeadDeparture()
        var t = 0L
        var fired = 0
        fun step(id: Int, dist: Float) { if (d.update(0f, id, dist, 0, t)) fired++; t += 100 }
        repeat(50) { step(-1, -1f) }                            // berhenti, tidak ada apa-apa
        repeat(20) { step(11, 9f - it * 0.25f) }                // motor lewat mendekat 9 → 4 m (bergerak)
        repeat(30) { step(12, 12f) }                            // motor hilang; mobil parkir 12 m baru 3 s
        repeat(10) { step(13, 4f) }                             // orang lewat 1 s
        repeat(40) { step(12, 12f) }                            // kembali mobil parkir (ID lain dari orang)
        assertEquals(0, fired)
        assertEquals(12, d.targetId)                            // mobil diam ≥ 3 s → siaga, tapi tidak menjauh
        repeat(30) { step(12, 12.4f) }
        assertEquals(0, fired)
    }

    @Test
    fun leadDeparture_followsTargetWhenSomethingCutsBetween() {
        val d = LeadDeparture()
        var t = 0L
        var fired = 0
        fun step(id: Int, dist: Float) { if (d.update(0f, id, dist, 0, t)) fired++; t += 100 }
        repeat(40) { step(5, 6f) }                              // mobil depan diam 6 m → siaga
        assertEquals(5, d.targetId)
        repeat(10) { step(9, 3f) }                              // motor menyelip 1 s: bukan target → diabaikan
        assertEquals(0, fired); assertEquals(5, d.targetId)
        repeat(25) { step(5, 10f) }                             // target menjauh 6 → 10 m
        assertEquals(1, fired)
    }

    @Test
    fun leadDeparture_targetLeavingSidewaysCloseDoesNotFire() {
        val d = LeadDeparture()
        var t = 0L
        var fired = 0
        fun step(id: Int, dist: Float) { if (d.update(0f, id, dist, 0, t)) fired++; t += 100 }
        repeat(40) { step(5, 5f) }
        repeat(30) { step(-1, -1f) }                            // keluar koridor dari dekat → batal
        assertEquals(0, fired); assertEquals(-1, d.targetId)
    }

    @Test
    fun leadDeparture_vehicleClasses() {
        assertTrue(LeadDeparture.isVehicle(1)); assertTrue(LeadDeparture.isVehicle(4))
        assertFalse(LeadDeparture.isVehicle(0)); assertFalse(LeadDeparture.isVehicle(5))
        assertFalse(LeadDeparture.isVehicle(6)); assertFalse(LeadDeparture.isVehicle(7))
    }

    // ---------- suara ----------
    @Test
    fun phrases() {
        assertEquals("Keluar lajur kiri", AlertPhrases.ldw(1))
        assertEquals("Keluar lajur kanan", AlertPhrases.ldw(2))
        assertEquals("Batas kecepatan 60", AlertPhrases.speedLimit(60))
        assertEquals("Sudah 2 jam menyetir, sebaiknya istirahat", AlertPhrases.restTime(2 * 3600_000L + 59_000L))
        assertEquals("Sudah 2 jam 30 menit menyetir, sebaiknya istirahat", AlertPhrases.restTime(150 * 60_000L))
    }

    // ---------- kejadian ----------
    @Test
    fun eventTrigger_hardBrakeVsNoise() {
        val e = EventTrigger()
        var t = 0L
        var r: EventTrigger.Reason? = null
        // GPS 1 Hz diulang 10 Hz, 60 km/h dengan derau ±2 km/h → tidak memicu
        for (i in 0 until 100) { r = r ?: e.update(60f + if ((i / 10) % 2 == 0) 2f else -2f, true, 0, t); t += 100 }
        assertNull(r)
        // rem: 60 → 40 dalam 1 s (5,6 m/s²)
        for (i in 0..15) { r = r ?: e.update(60f - 20f * (i / 10f).coerceAtMost(1f), true, 0, t); t += 100 }
        assertEquals(EventTrigger.Reason.BRAKE, r)
        // FCW masuk kritis
        assertEquals(EventTrigger.Reason.FCW, e.update(40f, true, 2, t))
        assertNull(e.update(40f, true, 2, t + 100))
        // kecepatan tidak segar → riwayat dibuang, tidak ada pemicu palsu
        val e2 = EventTrigger()
        assertNull(e2.update(80f, true, 0, 0)); assertNull(e2.update(0f, false, 0, 500)); assertNull(e2.update(10f, true, 0, 1200))
    }

    @Test
    fun eventRetention() {
        val names = listOf("20261206_101500_fcw", "20261205_080000_rem", "20261206_090000_manual")
        assertEquals(listOf("20261205_080000_rem"), EventRetention.toDelete(names, 2))
        assertTrue(EventRetention.toDelete(names, 3).isEmpty())
        // v1.20.5: folder terkunci tidak dihapus dan tidak dihitung dalam batas simpan
        assertEquals(listOf("20261206_090000_manual"),
            EventRetention.toDelete(names, 1, locked = setOf("20261205_080000_rem")))
        assertTrue(EventRetention.toDelete(names, 0, locked = names.toSet()).isEmpty())
    }

    // ---------- istirahat ----------
    @Test
    fun fatigue_timeAndReset() {
        val f = FatigueMonitor()
        var t = 0L
        var alerts = 0
        fun drive(ms: Long, v: Float, fcw: Boolean = false) {
            var k = 0L
            while (k < ms) { if (f.update(v, false, fcw, t) == FatigueMonitor.Alert.TIME) alerts++; t += 1000; k += 1000 }
        }
        drive(119 * 60_000L, 80f); assertEquals(0, alerts)
        drive(2 * 60_000L, 80f, fcw = true); assertEquals(0, alerts)     // ditunda saat FCW
        drive(5_000L, 80f); assertEquals(1, alerts)
        drive(31 * 60_000L, 80f); assertEquals(2, alerts)                // ulang tiap 30 menit
        drive(16 * 60_000L, 0f); assertEquals(0L, f.drivingMs)          // istirahat 16 menit → reset
        drive(60 * 60_000L, 80f); assertEquals(2, alerts)
    }

    @Test
    fun fatigue_frequentLdw() {
        val f = FatigueMonitor()
        var t = 0L
        val res = ArrayList<FatigueMonitor.Alert>()
        for (i in 0 until 4) { res.add(f.update(90f, true, false, t)); t += 60_000 }
        assertEquals(FatigueMonitor.Alert.LANE, res.last())
        // LDW berjauhan (tiap 5 menit) → tidak
        val g = FatigueMonitor()
        var u = 0L
        var lane = false
        for (i in 0 until 8) { lane = lane || g.update(90f, true, false, u) == FatigueMonitor.Alert.LANE; u += 5 * 60_000 }
        assertFalse(lane)
    }

    // ---------- perjalanan ----------
    @Test
    fun trip_distanceCountsAndEnd() {
        val tr = TripTracker()
        var t = 0L
        val epoch0 = 1_765_000_000_000L
        var done: Trip? = null
        fun run(ms: Long, v: Float, over: Boolean = false) {
            var k = 0L
            while (k < ms) { done = done ?: tr.update(v, over, t, epoch0 + t); t += 100; k += 100 }
        }
        run(10_000, 0f); assertFalse(tr.active)
        run(60_000, 36f)                     // 600 m
        tr.onFcwCritical(); tr.onLdw(); tr.onLdw(); tr.onEvent()
        run(10_000, 72f, over = true)        // 200 m, overspeed 10 s
        run(11 * 60_000L, 0f)                // diam 11 menit → selesai
        val trip = done
        assertNotNull(trip)
        trip!!
        assertEquals(800f, trip.distanceM, 5f)
        assertEquals(70f, trip.movingS.toFloat(), 1f)
        assertEquals(72f, trip.maxKmh, 0.01f)
        assertEquals(1, trip.fcwCritical); assertEquals(2, trip.ldw); assertEquals(1, trip.events)
        assertEquals(10f, trip.overspeedS.toFloat(), 1f)
        assertEquals(trip, Trip.fromJson(trip.toJson()))
        assertFalse(tr.active)
    }

    @Test
    fun trip_shortDiscarded() {
        val tr = TripTracker()
        var t = 0L
        repeat(100) { tr.update(36f, false, t, t); t += 100 }   // 100 m
        assertNull(tr.finish(t))
    }
}
