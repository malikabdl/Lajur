package com.customadas.fusion

import org.junit.Assert.assertEquals
import org.junit.Test

/** Kasus dari uji jalan 12 Des 2026 (Lajur_data/20261212_ujijalan, lihat ANALISIS.md). */
class FcwRuleTest {

    private val ms = 1_000_000L

    /** Satu siklus dengan satu objek; mengembalikan level. */
    private fun FcwRule.step(
        t: Long, ego: Float, cls: Int, conf: Float, x: Float, d: Float, rv: Float, vendor: Int = 0
    ): Int {
        begin(ego, 1.6f)
        consider(7, cls, conf, x, d, rv, true)
        return finish(vendor, t)
    }

    @Test fun motorcycleAlongside_outsideCorridor_noAlert() {
        // 20261212_112854_fcw: motor x=1,64 m, 2,5 m, rv −16,6 km/h saat 16 km/h
        val r = FcwRule()
        for (i in 0..10) assertEquals(0, r.step(i * 100 * ms, 16.3f, 4, 0.59f, 1.64f, 2.5f, -16.6f))
    }

    @Test fun personBesideCar_outsideCorridor_noAlert() {
        val r = FcwRule()
        for (i in 0..10) assertEquals(0, r.step(i * 100 * ms, 27.5f, 0, 0.75f, 1.49f, 2.8f, -23.5f))
    }

    @Test fun implausibleClosingSpeed_ignored() {
        // 20261212_113158_fcw: mobil 17,7 m rv −66,5 km/h saat ego 15,8 km/h → TTC palsu 0,96 s
        val r = FcwRule()
        for (i in 0..10) assertEquals(0, r.step(i * 100 * ms, 15.8f, 1, 0.6f, 0.41f, 17.7f, -66.5f))
    }

    @Test fun lowConfidence_ignored() {
        val r = FcwRule()
        for (i in 0..10) assertEquals(0, r.step(i * 100 * ms, 21f, 1, 0.26f, 0f, 2.0f, 0f))
    }

    @Test fun belowMinSpeed_noAlert() {
        val r = FcwRule()
        assertEquals(0, r.step(0, 10f, 1, 0.9f, 0f, 2f, -10f))
    }

    @Test fun realLeadApproaching_alertsAfterHold() {
        // 20261212_113647_fcw #67: mobil 7,4 m mendekat 18,7 km/h, x 0,65 → TTC 1,43 s
        val r = FcwRule()
        assertEquals(1, r.step(0, 15.3f, 1, 0.62f, 0.65f, 7.4f, -18.7f))           // menunggu → waspada
        assertEquals(1, r.step(200 * ms, 15.3f, 1, 0.62f, 0.65f, 7.2f, -18.7f))
        assertEquals(2, r.step(500 * ms, 15.3f, 1, 0.62f, 0.65f, 7.0f, -18.7f))     // ≥ 0,25 s → kritis
        assertEquals(FcwRule.REASON_TTC, r.reason)
        assertEquals(7, r.objectId)
    }

    @Test fun singleFrameSpike_neverCritical() {
        val r = FcwRule()
        assertEquals(1, r.step(0, 20f, 1, 0.7f, 0f, 2.0f, 0f))
        assertEquals(0, r.step(100 * ms, 20f, 1, 0.7f, 0f, 12f, 0f))
        assertEquals(1, r.step(200 * ms, 20f, 1, 0.7f, 0f, 2.0f, 0f))   // hitungan mulai lagi
        assertEquals(1, r.step(400 * ms, 20f, 1, 0.7f, 0f, 2.0f, 0f))
    }

    @Test fun veryCloseConfident_immediate() {
        val r = FcwRule()
        assertEquals(2, r.step(0, 20f, 1, 0.8f, 0.2f, 1.2f, -5f))
        assertEquals(FcwRule.REASON_DIST, r.reason)
    }

    @Test fun vendorCritical_passedThrough() {
        val r = FcwRule()
        r.begin(30f, 1.6f)
        assertEquals(2, r.finish(2, 0))
        assertEquals(FcwRule.REASON_VENDOR, r.reason)
    }

    @Test fun ttcWarn_band() {
        val r = FcwRule()
        // 10 m, mendekat 18 km/h (5 m/s) → TTC 2,0 s → waspada
        assertEquals(1, r.step(0, 30f, 1, 0.7f, 0f, 10f, -18f))
        assertEquals(FcwRule.REASON_TTC, r.reason)
    }

    @Test fun corridor_followsVehicleWidth() {
        assertEquals(1.1f, FcwRule.corridorHalfWidth(1.6f), 1e-4f)
        assertEquals(0.9f, FcwRule.corridorHalfWidth(0.5f), 1e-4f)   // dijepit 1,2 m
    }
}
