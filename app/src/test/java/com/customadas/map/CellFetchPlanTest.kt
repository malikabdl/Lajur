package com.customadas.map

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CellFetchPlanTest {
    private val c0 = OverpassClient.Cell(-630, 10680)
    private fun cell(dLat: Int, dLon: Int) = OverpassClient.Cell(c0.latIdx + dLat, c0.lonIdx + dLon)

    @Test
    fun heading_east_neighbourAheadFirst_andLookahead() {
        val c = CellFetchPlan.candidates(c0, bearingDeg = 90f, speedKmh = 90f)
        assertEquals(c0, c.cells[0])
        assertEquals(cell(0, 1), c.cells[1])          // timur = depan
        assertEquals(cell(0, -1), c.cells[8])         // barat = paling akhir di 3×3
        assertEquals(9, c.core)
        assertEquals(cell(0, 2), c.cells[9])          // 2 sel di depan
        assertEquals(cell(0, 3), c.cells[10])         // 3 sel di depan
        assertEquals(10, c.urgentCount)
    }

    @Test
    fun slow_noLookahead() {
        val c = CellFetchPlan.candidates(c0, bearingDeg = 0f, speedKmh = 20f)
        assertEquals(9, c.cells.size)
        assertEquals(cell(1, 0), c.cells[1])          // utara = depan
    }

    @Test
    fun missingCenter_isUrgent_beforeStaleRefresh() {
        val c = CellFetchPlan.candidates(c0, 90f, 90f)
        val p = CellFetchPlan.pick(c, hasAny = { it != c0 }, isFresh = { false })!!
        assertEquals(c0, p.cell); assertTrue(p.urgent); assertEquals("pusat", p.reason)
    }

    @Test
    fun missingLookahead2_urgent_lookahead3_not() {
        val c = CellFetchPlan.candidates(c0, 90f, 90f)
        val p2 = CellFetchPlan.pick(c, hasAny = { it != cell(0, 2) }, isFresh = { true })!!
        assertEquals(cell(0, 2), p2.cell); assertTrue(p2.urgent); assertEquals("depan", p2.reason)
        val p3 = CellFetchPlan.pick(c, hasAny = { it != cell(0, 3) }, isFresh = { true })!!
        assertEquals(cell(0, 3), p3.cell); assertFalse(p3.urgent)
    }

    @Test
    fun oldFormatOnly_refreshedNotUrgent_andRouteAfterAhead() {
        val route = listOf(cell(5, 5))
        val c = CellFetchPlan.candidates(c0, 90f, 90f, route)
        // semua ada kecuali sel rute → rute dulu (sebelum penyegaran)
        val pr = CellFetchPlan.pick(c, hasAny = { it != cell(5, 5) }, isFresh = { false })!!
        assertEquals(cell(5, 5), pr.cell); assertFalse(pr.urgent); assertEquals("rute", pr.reason)
        // semua ada, pusat format lama → segarkan pusat, tidak mendesak
        val ps = CellFetchPlan.pick(c, hasAny = { true }, isFresh = { it != c0 })!!
        assertEquals(c0, ps.cell); assertFalse(ps.urgent); assertEquals("segarkan", ps.reason)
        assertNull(CellFetchPlan.pick(c, hasAny = { true }, isFresh = { true }))
    }

    @Test
    fun routeCells_fromNearestPoint_noGaps() {
        val d = OverpassClient.CELL_DEG
        val baseLat = c0.latIdx * d + d / 2; val baseLon = c0.lonIdx * d + d / 2
        // rute: 2 sel di selatan → ego → lurus ke timur 5 sel (hanya titik ujung) → sel antara tetap tercakup
        val lat = doubleArrayOf(baseLat - 2 * d, baseLat, baseLat)
        val lon = doubleArrayOf(baseLon, baseLon, baseLon + 5 * d)
        val cells = CellFetchPlan.routeCells(lat, lon, baseLat, baseLon)
        assertEquals((0..5).map { cell(0, it) }, cells)   // mulai dari titik terdekat, titik di belakang dilewati
    }

    @Test
    fun pacer_urgentFasterAndBacksOff() {
        val p = FetchPacer()
        assertTrue(p.canAttempt(0L, urgent = true))
        p.onAttempt(1_000L)
        assertFalse(p.canAttempt(5_000L, urgent = true))
        assertTrue(p.canAttempt(6_000L, urgent = true))
        assertFalse(p.canAttempt(6_000L, urgent = false))
        p.onResult(false); p.onResult(false)
        assertEquals(20_000L, p.intervalMs(true))
        assertEquals(80_000L, p.intervalMs(false))
        repeat(10) { p.onResult(false) }
        assertEquals(60_000L, p.intervalMs(true))
        assertEquals(120_000L, p.intervalMs(false))
        p.onResult(true)
        assertEquals(5_000L, p.intervalMs(true))
    }

    @Test
    fun angleDiff_wraps() {
        assertEquals(10f, CellFetchPlan.angleDiff(355f, 5f), 1e-4f)
        assertEquals(180f, CellFetchPlan.angleDiff(0f, 180f), 1e-4f)
    }
}
