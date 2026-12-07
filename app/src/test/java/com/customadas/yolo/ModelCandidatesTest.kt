package com.customadas.yolo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.File

class ModelCandidatesTest {

    /** Model di assets yang tidak ada di daftar akan ditolak diam-diam saat dipilih di Pengaturan (bug v0.8 awal). */
    @Test
    fun everyAssetModel_isACandidate() {
        val dir = listOf(File("src/main/assets"), File("app/src/main/assets")).first { it.isDirectory }
        val assets = dir.listFiles { f -> f.name.endsWith(".tflite") }!!.map { it.name }
        // klon bersih (repo publik / CI) belum punya model: dibuat scripts/export_yolo.py
        assumeTrue("belum ada model .tflite di assets", assets.isNotEmpty())
        for (a in assets) assertTrue("$a tidak ada di MODEL_CANDIDATES", a in YoloEngine.MODEL_CANDIDATES)
    }

    @Test
    fun defaultOrder_v08() {
        assertEquals("yolov8n_int8_416.tflite", YoloEngine.MODEL_CANDIDATES[0])
        assertEquals("yolov8n_int8_384x640.tflite", YoloEngine.MODEL_CANDIDATES[1])
    }
}
