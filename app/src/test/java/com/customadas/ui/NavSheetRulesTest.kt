package com.customadas.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavSheetRulesTest {
    @Test fun gpsNoiseWhileParkedDoesNotLock() {
        var m = false
        for (v in floatArrayOf(0f, 4.2f, 6.1f, 5.4f, 7.9f, 3f)) { m = NavSheetRules.moving(m, v); assertFalse("v=$v", m) }
    }

    @Test fun locksWhenDrivingAndUnlocksBelowFive() {
        var m = NavSheetRules.moving(false, 12f); assertTrue(m)
        m = NavSheetRules.moving(m, 6f); assertTrue(m)        // masih terkunci (hysteresis)
        m = NavSheetRules.moving(m, 4.9f); assertFalse(m)
    }
}
