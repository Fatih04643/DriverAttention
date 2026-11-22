package com.example.driverattention.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Esneme sırasında yanlış mikro uyku uyarısı (telefonda bulunan hata):
 * esneyen kişi gözlerini doğal olarak kapatır; bu, mikro uyku sayılmamalı.
 * Ama gerçek mikro uykular kaçırılmamalı.
 */
class YawnMicrosleepTest {

    private fun frame(eyesClosed: Boolean, mar: Float) =
        FaceMetrics(if (eyesClosed) 0.08f else 0.30f, 0f, 0f, mar, HeadPose(0f, 0f, 0f)).let {
            it.copy(leftEar = it.ear, rightEar = it.ear)
        }

    private class Sim(val engine: DriverStateEngine = DriverStateEngine()) {
        var t = 0L
        val alerts = mutableListOf<Pair<Long, AlertType>>()
        fun run(ms: Long, m: FaceMetrics) {
            val end = t + ms
            while (t < end) {
                engine.update(t, m).newAlerts.forEach { alerts += t to it.type }
                t += 40
            }
        }
        fun times(type: AlertType) = alerts.filter { it.second == type }.map { it.first }
    }

    @Test
    fun eyesClosedDuringYawn_isNotMicrosleep() {
        val sim = Sim()
        sim.run(1_000, frame(eyesClosed = false, mar = 0.05f))
        sim.run(500, frame(eyesClosed = false, mar = 0.8f))  // esneme başlıyor
        sim.run(3_000, frame(eyesClosed = true, mar = 0.8f))  // esnerken gözler 3 sn kapalı
        sim.run(1_000, frame(eyesClosed = false, mar = 0.05f))
        assertTrue("esneme tespit edilmeli", sim.times(AlertType.YAWN).isNotEmpty())
        assertEquals("esnerken mikro uyku olmamalı", 0, sim.times(AlertType.MICROSLEEP).size)
    }

    @Test
    fun eyesStayClosedAfterYawn_microsleepCountsFromMouthClose() {
        val sim = Sim()
        sim.run(2_000, frame(eyesClosed = true, mar = 0.8f)) // esnerken kapalı
        val mouthClosedAt = sim.t
        sim.run(3_000, frame(eyesClosed = true, mar = 0.05f)) // ağız kapandı, gözler hâlâ kapalı
        val ms = sim.times(AlertType.MICROSLEEP)
        assertEquals(1, ms.size)
        val delay = ms.first() - mouthClosedAt
        assertTrue("ağız kapandıktan ~1,5 sn sonra: $delay ms", delay in 1_500L..1_560L)
    }

    @Test
    fun mouthOpenTooLong_isNoLongerTreatedAsYawn() {
        // Uyuyan birinin çenesi düşmüş olabilir: 6 sn'den uzun "esneme" bastırılmaz
        val sim = Sim()
        sim.run(9_000, frame(eyesClosed = true, mar = 0.8f))
        val ms = sim.times(AlertType.MICROSLEEP)
        assertEquals(1, ms.size)
        assertTrue("6 sn sınırından 1,5 sn sonra: ${ms.first()}", ms.first() in 7_500L..7_600L)
    }

    @Test
    fun slightlyOpenMouth_doesNotSuppressMicrosleep() {
        // Uykuda ağız hafif açılabilir (MAR 0,3 < esneme eşiği 0,6): mikro uyku normal zamanda
        val sim = Sim()
        sim.run(2_000, frame(eyesClosed = true, mar = 0.3f))
        val ms = sim.times(AlertType.MICROSLEEP)
        assertEquals(1, ms.size)
        assertTrue(ms.first() in 1_500L..1_560L)
    }
}
