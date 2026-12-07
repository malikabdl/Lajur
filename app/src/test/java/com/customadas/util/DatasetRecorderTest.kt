package com.customadas.util

import org.junit.Assert.assertArrayEquals
import org.junit.Test

class DatasetRecorderTest {
    @Test
    fun i420ToNv21_interleavesVU() {
        // 4x2: Y=8 byte, U=2, V=2
        val src = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 10, 11, 20, 21)
        val dst = ByteArray(12)
        DatasetRecorder.i420ToNv21(src, dst, 4, 2)
        assertArrayEquals(byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 20, 10, 21, 11), dst)
    }
}
