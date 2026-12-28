package com.example.driverattention.analysis

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Uyuyan sürücünün başı düşünce yüz kaybolabilir. Süre her kayıpta sıfırlandığı için mikro uyku
 * alarmı hiç çalmıyordu (inceleme sırasında bulunan hata). Kare akışı kopunca ise tam tersi:
 * eski süreler devam edip yanlış alarm veriyordu.
 */
class FaceLostEyesClosedTest {

    private fun face(closed: Boolean, yaw: Float = 0f, mar: Float = 0.05f): FaceMetrics {
        val ear = if (closed) 0.08f else 0.30f
        return FaceMetrics(ear, ear, ear, mar, HeadPose(yaw, 0f, 0f))
    }

    private class Sim(val rules: SpeedRules = SpeedPolicy.rulesFor(80f)) {
        val engine = DriverStateEngine()
        var t = 0L
        val alerts = mutableListOf<Pair<Long, AlertEvent>>()
        lateinit var last: EngineOutput
        fun run(ms: Long, m: FaceMetrics?) {
            val end = t + ms
            while (t < end) {
                last = engine.update(t, m, rules)
                last.newAlerts.forEach { alerts += t to it }
                t += 40
            }
        }
        fun times(type: AlertType) = alerts.filter { it.second.type == type }.map { it.first }
    }

    @Test
    fun headDropsWhileAsleep_microsleepStillFiresOnTime() {
        val sim = Sim()
        sim.run(1_000, face(closed = false))
        sim.run(1_000, face(closed = true)) // gözler t = 1000'de kapandı
        sim.run(8_000, null)                // baş düştü, yüz kayboldu
        val times = sim.times(AlertType.MICROSLEEP)
        assertTrue("1,5 sn'de alarm: $times", times.first() in 2_500L..2_560L)
        assertTrue("uyku sürdükçe tekrarlanmalı: $times", times.size >= 2)
        assertTrue(sim.alerts.first { it.second.type == AlertType.MICROSLEEP }.second.audible)
        assertEquals("ayrıca 'yüz yok' denmemeli", 0, sim.times(AlertType.NO_FACE).size)
        assertTrue("ekrandaki süre artmalı", sim.last.status.eyesClosedMs > 8_000)
    }

    @Test
    fun flickeringDetection_doesNotResetMicrosleep() {
        val sim = Sim()
        repeat(6) {
            sim.run(320, face(closed = true))
            sim.run(120, null)
        }
        assertEquals(1, sim.times(AlertType.MICROSLEEP).size)
    }

    @Test
    fun blinkWhileFaceIsLost_isNotMicrosleep() {
        // Baş çevirirken kırpmak doğaldır: 200 ms kapalı göz + yüz kaybı uyku değildir
        val sim = Sim()
        sim.run(1_000, face(closed = false))
        sim.run(200, face(closed = true))
        sim.run(6_000, null)
        assertEquals(0, sim.times(AlertType.MICROSLEEP).size)
        assertEquals(1, sim.times(AlertType.NO_FACE).size)
    }

    @Test
    fun eyesOpenWhenFaceReturns_resetsTimer() {
        val sim = Sim()
        sim.run(800, face(closed = true))
        sim.run(400, null)
        sim.run(200, face(closed = false))
        sim.run(1_200, face(closed = true))
        assertEquals(0, sim.times(AlertType.MICROSLEEP).size)
    }

    @Test
    fun faceGoneVeryLong_becomesNoFace() {
        val sim = Sim()
        sim.run(1_000, face(closed = true))
        sim.run(40_000, null)
        assertTrue(sim.times(AlertType.MICROSLEEP).all { it <= 31_100 })
        assertTrue(sim.times(AlertType.NO_FACE).first() in 31_000L..31_200L)
    }

    @Test
    fun yawnThenFaceLost_isNotMicrosleep() {
        val sim = Sim()
        sim.run(2_000, face(closed = true, mar = 0.8f))
        sim.run(2_500, null)
        assertEquals(0, sim.times(AlertType.MICROSLEEP).size)
    }

    // ---- Kare akışı koptuğunda (uygulama arka plandaydı) ----

    @Test
    fun returningFromBackground_oldTimersDoNotAlert() {
        val sim = Sim()
        sim.run(400, face(closed = true, yaw = 45f))
        sim.t += 60_000 // arka planda 60 sn: hiç kare yok
        sim.run(400, face(closed = true, yaw = 45f))
        assertTrue("alarm olmamalı: ${sim.alerts}", sim.alerts.isEmpty())
        // Ama gerçekten kapalı kalırsa, dönüşten 1,5 sn sonra alarm yine çalar
        sim.run(1_400, face(closed = true))
        assertEquals(1, sim.times(AlertType.MICROSLEEP).size)
    }

    @Test
    fun shortFrameDrop_keepsTimer() {
        // 1 sn'lik takılma (işlemci yoğunluğu) süreyi sıfırlamamalı
        val sim = Sim()
        sim.run(400, face(closed = true))
        sim.t += 1_000
        sim.run(400, face(closed = true))
        assertEquals(1, sim.times(AlertType.MICROSLEEP).size)
    }

    @Test
    fun fatigueScore_backgroundTimeIsNotLongClosure() {
        val calc = FatigueScoreCalculator()
        fun update(t: Long, closed: Boolean) = calc.update(t, closed, 0f, yawnActive = false, distractionActive = false)
        update(0, false)
        update(50, true)
        update(60_000, false)
        assertEquals(0, update(61_100, false).components.longClosureCount)
    }
}
