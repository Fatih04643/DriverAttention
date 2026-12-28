package com.example.driverattention.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Kritik alarm gözler açılana kadar kesintisiz çalmalı; "Uyanığım" geçici olarak susturmalı */
class CriticalAlarmLatchTest {

    private fun face(closed: Boolean): FaceMetrics {
        val ear = if (closed) 0.08f else 0.30f
        return FaceMetrics(ear, ear, ear, 0.05f, HeadPose(0f, 0f, 0f))
    }

    /** Gerçek karar motoru + alarm: 25 FPS'te alarmın çaldığı kareleri kaydeder */
    private class Sim(speedKmh: Float?) {
        val rules = SpeedPolicy.rulesFor(speedKmh)
        val engine = DriverStateEngine()
        val latch = CriticalAlarmLatch()
        var t = 0L
        val on = mutableListOf<Long>()
        var alertCount = 0
        fun run(ms: Long, m: FaceMetrics?) {
            val end = t + ms
            while (t < end) {
                val out = engine.update(t, m, rules)
                alertCount += out.newAlerts.count { it.type == AlertType.MICROSLEEP }
                if (latch.update(t, AlertType.MICROSLEEP in out.status.activeConditions, rules.microsleepAudible)) on += t
                t += 40
            }
        }
    }

    @Test
    fun alarm_isContinuousUntilEyesOpen() {
        val sim = Sim(80f)
        sim.run(1_000, face(closed = false))
        sim.run(12_000, face(closed = true)) // t = 1000'de kapandı
        val opened = sim.t
        sim.run(2_000, face(closed = false))
        assertTrue("1,5 sn'de başlamalı: ${sim.on.first()}", sim.on.first() in 2_500L..2_560L)
        assertTrue("gözler açılınca hemen susmalı", sim.on.last() < opened)
        assertTrue("arada hiç kesilmemeli", sim.on.zipWithNext().all { (a, b) -> b - a == 40L })
        // Kayıtlar değişmedi: uyarı yine 5 sn'de bir yazılır (2,5 / 7,5 / 12,5. sn)
        assertEquals(3, sim.alertCount)
    }

    @Test
    fun alarm_continuesWhenHeadDropsOutOfView() {
        val sim = Sim(80f)
        sim.run(2_000, face(closed = true))
        sim.run(5_000, null)
        assertTrue("yüz kaybolunca susmamalı: ${sim.on.last()}", sim.on.last() >= 6_900)
        assertTrue(sim.on.zipWithNext().all { (a, b) -> b - a == 40L })
    }

    @Test
    fun acknowledge_silences_thenResumesIfEyesStayClosed() {
        val latch = CriticalAlarmLatch()
        assertTrue(latch.update(0, critical = true, audible = true))
        latch.acknowledge(100)
        assertTrue(latch.isAcknowledged)
        assertFalse(latch.update(140, critical = true, audible = true))
        assertFalse(latch.update(5_060, critical = true, audible = true))
        assertTrue("5 sn sonra hâlâ kapalı: yeniden çalmalı", latch.update(5_100, critical = true, audible = true))
        assertFalse(latch.isAcknowledged)
    }

    @Test
    fun newClosureAfterAcknowledge_alarmsImmediately() {
        val latch = CriticalAlarmLatch()
        latch.update(0, critical = true, audible = true)
        latch.acknowledge(100)
        latch.update(200, critical = false, audible = true) // gözler açıldı
        assertTrue(latch.update(1_800, critical = true, audible = true))
    }

    @Test
    fun acknowledgeAfterEyesOpened_doesNotDelayNextAlarm() {
        // Katman gözler açıldıktan sonra 1 sn daha görünür; o sırada basılırsa sonraki alarm gecikmemeli
        val latch = CriticalAlarmLatch()
        latch.update(0, critical = true, audible = true)
        latch.update(40, critical = false, audible = true)
        latch.acknowledge(500)
        assertFalse(latch.isAcknowledged)
        assertTrue(latch.update(2_100, critical = true, audible = true))
    }

    @Test
    fun stoppedCar_staysSilent() {
        val sim = Sim(0f)
        sim.run(6_000, face(closed = true))
        assertTrue(sim.on.isEmpty())
        assertTrue("uyarı yine kaydedilir", sim.alertCount >= 1)
    }
}
