package com.example.driverattention.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EyeStateFusionTest {

    private val earThr = 0.20f
    private val cnnThr = 0.45f

    private fun decide(ear: Float, p: Float?) = EyeStateFusion.decide(ear, earThr, p, cnnThr)

    @Test
    fun hybrid_bothAgree_closed() {
        assertTrue(decide(ear = 0.18f, p = 0.6f).hybridClosed)
    }

    @Test
    fun hybrid_onlyOneWeaklyClosed_open() {
        // EAR biraz eşiğin altında ama CNN "açık" diyor → açık (ör. aşağı bakış, kısık göz)
        assertFalse(decide(ear = 0.18f, p = 0.2f).hybridClosed)
        // CNN biraz eşiğin üstünde ama EAR açık → açık (ör. yansıma)
        assertFalse(decide(ear = 0.25f, p = 0.6f).hybridClosed)
    }

    @Test
    fun hybrid_strongEvidenceAloneIsEnough() {
        assertTrue("EAR < 0.8 × eşik", decide(ear = 0.15f, p = 0.1f).hybridClosed)
        assertTrue("p > 0.9", decide(ear = 0.30f, p = 0.95f).hybridClosed)
    }

    @Test
    fun hybrid_withoutCnn_fallsBackToEar() {
        val d = decide(ear = 0.18f, p = null)
        assertNull(d.cnnClosed)
        assertTrue(d.hybridClosed)
        assertTrue(d.closed(EyeStateMethod.CNN)) // CNN seçili ama çalışmadı → EAR
    }

    @Test
    fun allThreeDecisionsAreReported() {
        val d = decide(ear = 0.25f, p = 0.7f)
        assertFalse(d.earClosed)
        assertEquals(true, d.cnnClosed)
        assertFalse(d.hybridClosed)
        assertFalse(d.closed(EyeStateMethod.EAR))
        assertTrue(d.closed(EyeStateMethod.CNN))
        assertFalse(d.closed(EyeStateMethod.HYBRID))
    }

    @Test
    fun cnnThreshold_comesFromModelInfo_strictlyGreater() {
        assertFalse(decide(ear = 0.3f, p = 0.45f).cnnClosed!!) // "closedProb > threshold"
        assertTrue(decide(ear = 0.3f, p = 0.46f).cnnClosed!!)
    }

    @Test
    fun engine_usesExternalEyeDecision() {
        // EAR açık görünüyor ama seçili yöntem (CNN) kapalı diyor → mikro uyku CNN'e göre
        val engine = DriverStateEngine()
        val open = FaceMetrics(0.3f, 0.3f, 0.3f, 0.05f, HeadPose(0f, 0f, 0f))
        var alerts = 0
        var t = 0L
        while (t < 2_000) {
            alerts += engine.update(t, open, eyesClosed = true).newAlerts.count { it.type == AlertType.MICROSLEEP }
            t += 40
        }
        assertEquals(1, alerts)
    }
}
