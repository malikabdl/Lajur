package com.customadas.render

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ObjectLodTest {
    @Test fun nearStaysNearUntilFarThreshold() {
        assertFalse(ObjectLod.far(false, 10f))
        assertFalse(ObjectLod.far(false, 26f))
        assertTrue(ObjectLod.far(false, 27.5f))
    }

    @Test fun farStaysFarUntilNearThreshold() {
        assertTrue(ObjectLod.far(true, 24f))
        assertFalse(ObjectLod.far(true, 22.9f))
    }

    @Test fun jitterAroundBoundaryDoesNotFlip() {
        var far = false
        for (d in floatArrayOf(24.5f, 25.5f, 24.8f, 26.2f, 25f)) { far = ObjectLod.far(far, d); assertFalse(far) }
        far = true
        for (d in floatArrayOf(25.5f, 24.5f, 26.2f, 23.5f)) { far = ObjectLod.far(far, d); assertTrue(far) }
    }
}
