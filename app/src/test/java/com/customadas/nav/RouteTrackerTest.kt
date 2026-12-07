package com.customadas.nav

import com.customadas.nav.NavTestUtil.lat
import com.customadas.nav.NavTestUtil.lon
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RouteTrackerTest {

    /** Utara 500 m lalu timur 500 m; belok kanan di sudut. */
    private val lRoute = NavTestUtil.route(
        doubleArrayOf(0.0, 0.0, 0.0, 250.0, 0.0, 500.0, 250.0, 500.0, 500.0, 500.0),
        listOf(0 to Maneuver.DEPART, 2 to Maneuver.RIGHT, 4 to Maneuver.ARRIVE), durationS = 100.0
    )

    @Test
    fun progressAndNextStep() {
        val t = RouteTracker(lRoute)
        val p = t.update(lat(100.0), lon(3.0), 40f, 0)
        assertEquals(100.0, p.alongM, 1.0)
        assertEquals(3.0, p.lateralM, 0.5)
        assertEquals(3.0, p.offE, 0.5)          // ego 3 m di timur garis rute
        assertEquals(0.0, p.offN, 0.5)
        assertEquals(1, p.nextStep)
        assertEquals(400.0, p.distToStepM, 1.0)
        assertEquals(900.0, p.remainingM, 1.0)
        assertEquals(90.0, t.remainingS(), 0.5)
        assertFalse(p.offRoute); assertFalse(p.arrived)
        // setelah belok: langkah berikutnya = tiba
        val q = t.update(lat(500.0), lon(200.0), 40f, 1000)
        assertEquals(700.0, q.alongM, 1.0)
        assertEquals(2, q.nextStep)
        assertEquals(300.0, q.distToStepM, 1.0)
    }

    @Test
    fun offRoute_needsTimeAndSpeed() {
        val t = RouteTracker(lRoute)
        t.update(lat(200.0), lon(0.0), 40f, 0)
        // 60 m ke barat dari rute
        for (ms in 0L..4000L step 1000) assertFalse(t.update(lat(220.0), lon(-60.0), 40f, 1000 + ms).offRoute)
        assertTrue(t.update(lat(225.0), lon(-60.0), 40f, 6500).offRoute)
        // pelan (macet/parkir) → tidak dianggap keluar rute
        val slow = RouteTracker(lRoute)
        slow.update(lat(200.0), lon(0.0), 40f, 0)
        for (ms in 0L..8000L step 1000) assertFalse(slow.update(lat(220.0), lon(-60.0), 5f, 1000 + ms).offRoute)
        // kembali ke rute → reset
        assertFalse(t.update(lat(240.0), lon(2.0), 40f, 7000).offRoute)
    }

    @Test
    fun arrive() {
        val t = RouteTracker(lRoute)
        t.update(lat(500.0), lon(300.0), 30f, 0)
        assertTrue(t.update(lat(500.0), lon(485.0), 10f, 1000).arrived)
    }

    @Test
    fun outAndBack_doesNotJumpToReturnLeg() {
        // utara 300 m lalu kembali ke selatan di jalan yang sama (putar balik)
        val r = NavTestUtil.route(
            doubleArrayOf(0.0, 0.0, 0.0, 150.0, 0.0, 300.0, 0.0, 150.0, 0.0, 0.0),
            listOf(0 to Maneuver.DEPART, 2 to Maneuver.UTURN, 4 to Maneuver.ARRIVE)
        )
        val t = RouteTracker(r)
        assertEquals(0.0, t.update(lat(0.0), lon(0.0), 30f, 0, 0f).alongM, 1.0)
        assertEquals(100.0, t.update(lat(100.0), lon(0.0), 30f, 1000, 0f).alongM, 1.0)
        assertEquals(1, t.progress.nextStep)
        assertEquals(290.0, t.update(lat(290.0), lon(0.0), 30f, 2000, 0f).alongM, 1.0)
        // tanpa arah: tetap di kaki berangkat (penalti jarak-sepanjang-rute)
        assertEquals(295.0, t.update(lat(295.0), lon(0.0), 30f, 2500).alongM, 1.0)
        // setelah putar balik (arah selatan)
        assertEquals(310.0, t.update(lat(290.0), lon(0.0), 30f, 3000, 180f).alongM, 1.0)
        assertEquals(500.0, t.update(lat(100.0), lon(0.0), 30f, 4000, 180f).alongM, 1.0)
        assertEquals(2, t.progress.nextStep)
    }
}
