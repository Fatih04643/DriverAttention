package com.example.driverattention.analysis

import com.example.driverattention.analysis.FrameWatchdog.Event
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class FrameWatchdogTest {

    /** Saniyede bir sorgular; [frames] true ise o saniyede kare gelmiştir */
    private class Sim {
        val dog = FrameWatchdog().apply { start(0) }
        var t = 0L
        val events = mutableListOf<Pair<Long, Event>>()
        fun run(seconds: Int, frames: Boolean) = repeat(seconds) {
            t += 1_000
            if (frames) dog.onFrame(t - 20)
            dog.check(t)?.let { events += t to it }
        }
    }

    @Test
    fun normalStream_isSilent() {
        val sim = Sim()
        sim.run(60, frames = true)
        assertEquals(emptyList<Any>(), sim.events)
    }

    @Test
    fun framesNeverArrive_reportedAfterGrace_andRepeatedEvery30s() {
        val sim = Sim()
        sim.run(40, frames = false)
        assertEquals(listOf(8_000L to Event.STALLED, 38_000L to Event.STALLED), sim.events)
    }

    @Test
    fun modelStillLoadingAtStart_isNotAFault() {
        val sim = Sim()
        sim.run(5, frames = false) // model 5 sn'de hazır oldu
        sim.run(5, frames = true)
        assertEquals(emptyList<Any>(), sim.events)
    }

    @Test
    fun framesStopAfterStart_reportedAfter3s() {
        val sim = Sim()
        sim.run(10, frames = true)
        sim.run(4, frames = false)
        assertEquals(listOf(13_000L to Event.STALLED), sim.events)
    }

    @Test
    fun recovery_isReportedOnce() {
        val sim = Sim()
        sim.run(5, frames = true)
        sim.run(5, frames = false)
        sim.run(5, frames = true)
        assertEquals(listOf(Event.STALLED, Event.RECOVERED), sim.events.map { it.second })
    }

    @Test
    fun background_isNotAFault_andResumeIsConfirmedByFrame() {
        val sim = Sim()
        sim.run(5, frames = true)
        sim.dog.pause()
        sim.dog.onFrame(sim.t + 10) // yolda kalmış son kare
        sim.run(60, frames = false)
        assertEquals("arka planda arıza bildirilmez", 0, sim.events.size)
        sim.dog.resume(sim.t)
        assertNull("kare gelmeden 'devam ediyor' denmez", sim.dog.check(sim.t + 500))
        sim.run(5, frames = true)
        assertEquals(listOf(Event.RECOVERED), sim.events.map { it.second })
    }

    @Test
    fun cameraDoesNotComeBack_isReported() {
        val sim = Sim()
        sim.dog.pause()
        sim.run(10, frames = false)
        sim.dog.resume(sim.t)
        sim.run(4, frames = false)
        assertEquals(listOf(13_000L to Event.STALLED), sim.events)
    }
}
