package com.customadas.fusion

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetectionFilterTest {

    @Test fun hoodBox_fromRoadTest_isHood() {
        // 20261212_112954_fcw: "car" menutup bawah gambar
        assertTrue(DetectionFilter.isHood(0.0f, 0.33f, 1.0f, 0.95f, 1f))
        assertTrue(DetectionFilter.isHood(0.15f, 0.40f, 0.85f, 0.97f, 1f))
    }

    @Test fun realCloseCarAside_notHood() {
        // mobil gelap dekat di kanan (20261212_141403_fcw): lebar tapi tidak di tengah
        assertFalse(DetectionFilter.isHood(0.67f, 0.30f, 1.0f, 0.79f, 1f))
        // mobil di depan biasa
        assertFalse(DetectionFilter.isHood(0.45f, 0.27f, 0.65f, 0.52f, 1f))
        // lebar & di tengah tetapi bawahnya masih di atas 0,9 (truk dekat)
        assertFalse(DetectionFilter.isHood(0.2f, 0.1f, 0.8f, 0.85f, 1f))
    }

    @Test fun hoodLine_dropsBoxesEntirelyBelow() {
        assertTrue(DetectionFilter.isHood(0.4f, 0.82f, 0.5f, 0.9f, 0.80f))
        assertFalse(DetectionFilter.isHood(0.4f, 0.70f, 0.5f, 0.9f, 0.80f))
        assertFalse(DetectionFilter.isHood(0.4f, 0.82f, 0.5f, 0.9f, 1.0f))   // garis kap mati
    }

    @Test fun visibleBottom_clampedToHood() {
        assertEquals(0.80f, DetectionFilter.visibleBottom(0.88f, 0.80f), 1e-6f)
        assertEquals(0.70f, DetectionFilter.visibleBottom(0.70f, 0.80f), 1e-6f)
        assertEquals(0.88f, DetectionFilter.visibleBottom(0.88f, 1.0f), 1e-6f)
    }

    @Test fun riderOnMotorcycle_detected() {
        // orang 0,44–0,52 × 0,30–0,55 di atas motor 0,42–0,55 × 0,38–0,62
        assertTrue(DetectionFilter.isRider(0.44f, 0.30f, 0.52f, 0.55f, 0.42f, 0.38f, 0.55f, 0.62f))
    }

    @Test fun pedestrianNextToMotorcycle_notRider() {
        assertFalse(DetectionFilter.isRider(0.60f, 0.30f, 0.66f, 0.58f, 0.42f, 0.38f, 0.55f, 0.62f))
        // orang jauh di atas (bawahnya di atas motor) — bukan pengendara
        assertFalse(DetectionFilter.isRider(0.45f, 0.05f, 0.50f, 0.20f, 0.42f, 0.38f, 0.55f, 0.62f))
    }

    @Test fun duplicateVehicle_lowerConfidenceDropped() {
        // mobil 0,62 dan truk 0,41 pada kotak yang sama (IoU 0,95) → truk dibuang, mobil tetap
        org.junit.Assert.assertTrue(DetectionFilter.isDuplicateVehicle(0.41f, 0.62f, false, 0.95f))
        org.junit.Assert.assertFalse(DetectionFilter.isDuplicateVehicle(0.62f, 0.41f, true, 0.95f))
        // kendaraan berdampingan (IoU kecil) keduanya tetap
        org.junit.Assert.assertFalse(DetectionFilter.isDuplicateVehicle(0.41f, 0.62f, false, 0.3f))
        // keyakinan sama → yang lebih dulu menang, tepat satu dibuang
        org.junit.Assert.assertFalse(DetectionFilter.isDuplicateVehicle(0.5f, 0.5f, true, 0.9f))
        org.junit.Assert.assertTrue(DetectionFilter.isDuplicateVehicle(0.5f, 0.5f, false, 0.9f))
    }
}
