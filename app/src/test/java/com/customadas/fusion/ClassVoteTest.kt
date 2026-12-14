package com.customadas.fusion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ClassVoteTest {

    @Test fun car_staysCar_whenCloseFramesFlickerToTruckOrBus() {
        val v = ClassVote(4)
        v.reset(0, 1, 0.7f)
        repeat(10) { v.add(0, 1, 0.7f) }
        // dekat: YOLO berganti-ganti truk/bus dengan keyakinan rendah (data 12 Des: median 0,40)
        val seq = intArrayOf(2, 1, 3, 2, 2, 1, 3, 2)
        for (c in seq) assertEquals(1, v.add(0, c, if (c == 1) 0.6f else 0.4f))
    }

    @Test fun realTruck_firstSeenAsCar_switchesWithinAboutOneSecond() {
        val v = ClassVote(4)
        v.reset(0, 1, 0.5f)
        var shown = 1
        var frames = 0
        while (shown != 2 && frames < 30) { shown = v.add(0, 2, 0.8f); frames++ }
        assertEquals(2, shown)
        assertTrue("frames=$frames", frames <= 10)
    }

    @Test fun weakSourceVotes_doNotOverrideYolo() {
        val v = ClassVote(4)
        v.reset(0, 2, 0.8f)
        repeat(5) { v.add(0, 2, 0.8f) }
        repeat(6) { assertEquals(2, v.add(0, 1, 0.9f, 0.3f)) }   // FCW vendor selalu "mobil"
    }

    @Test fun tracksAreIndependent() {
        val v = ClassVote(4)
        v.reset(0, 1, 0.8f)
        v.reset(1, 4, 0.8f)
        assertEquals(1, v.add(0, 1, 0.8f))
        assertEquals(4, v.add(1, 4, 0.8f))
    }
}
