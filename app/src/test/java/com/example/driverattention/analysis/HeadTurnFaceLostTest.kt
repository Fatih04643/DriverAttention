package com.example.driverattention.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Baş çok yana dönünce (~60°) MediaPipe yüzü kaybeder (telefonda bulunan hata): dikkat
 * dağınıklığı süresi her kayıpta sıfırlandığı için uyarı hiç gelmiyordu.
 */
class HeadTurnFaceLostTest {

    private fun face(yaw: Float) = FaceMetrics(0.30f, 0.30f, 0.30f, 0.05f, HeadPose(yaw, 0f, 0f))

    private class Sim(val rules: SpeedRules = SpeedPolicy.rulesFor(50f)) {
        val engine = DriverStateEngine()
        var t = 0L
        val alerts = mutableListOf<Pair<Long, AlertType>>()
        fun run(ms: Long, m: FaceMetrics?) {
            val end = t + ms
            while (t < end) {
                engine.update(t, m, rules).newAlerts.forEach { alerts += t to it.type }
                t += 40
            }
        }
        fun times(type: AlertType) = alerts.filter { it.second == type }.map { it.first }
    }

    @Test
    fun faceLostWhileTurned_stillAlertsOnTime_bothSides() {
        for (side in listOf(-1f, 1f)) {
            val sim = Sim()
            sim.run(1_000, face(0f))
            sim.run(400, face(45f * side)) // dönüş başladı (t = 1000)
            sim.run(2_600, null)           // yüz kayboldu, baş hâlâ yana dönük
            val first = sim.times(AlertType.DISTRACTION).first()
            assertTrue("2 sn sonra uyarı: $first", first in 3_000L..3_060L)
            assertEquals("aynı anda 'yüz yok' çalmamalı", 0, sim.times(AlertType.NO_FACE).size)
        }
    }

    @Test
    fun flickeringDetection_doesNotResetTimer() {
        val sim = Sim()
        repeat(10) { // 3 sn boyunca yüz bir görünüp bir kayboluyor
            sim.run(120, face(-60f))
            sim.run(180, null)
        }
        assertEquals(1, sim.times(AlertType.DISTRACTION).size)
    }

    @Test
    fun fastTurn_lostBeforeLimit_countsFromLoss() {
        // Hızlı dönüşte 5 karelik ortalama geride kalır: son görülen açı 30° sınırının altında
        val sim = Sim()
        sim.run(400, face(-26f))
        sim.run(2_400, null)
        assertTrue(sim.times(AlertType.DISTRACTION).first() in 2_400L..2_460L)
    }

    @Test
    fun faceLostWhileLookingAhead_isNoFace_notDistraction() {
        val sim = Sim()
        sim.run(1_000, face(5f))
        sim.run(5_000, null)
        assertEquals(0, sim.times(AlertType.DISTRACTION).size)
        assertEquals(1, sim.times(AlertType.NO_FACE).size)
    }

    @Test
    fun lookingBackAtRoad_resetsTimer() {
        val sim = Sim()
        sim.run(400, face(45f))
        sim.run(1_000, null)
        sim.run(200, face(0f)) // yola baktı
        sim.run(400, face(45f))
        sim.run(1_000, null)
        sim.run(400, face(0f))
        assertTrue(sim.alerts.isEmpty())
    }

    @Test
    fun faceGoneForLong_becomesNoFace() {
        // 10 sn'den uzun kayıp: sürücü artık kamerada değil → "yüz yok"
        val sim = Sim()
        sim.run(400, face(45f))
        sim.run(14_000, null)
        assertTrue(sim.times(AlertType.DISTRACTION).all { it <= 10_500 })
        assertTrue(sim.times(AlertType.NO_FACE).first() in 10_360L..10_500L)
    }

    @Test
    fun stoppedCar_staysSilentForDistraction_butReportsNoFace() {
        val sim = Sim(SpeedPolicy.rulesFor(0f))
        sim.run(400, face(45f))
        sim.run(3_500, null)
        assertEquals(0, sim.times(AlertType.DISTRACTION).size)
        assertEquals(1, sim.times(AlertType.NO_FACE).size)
    }
}
