package com.example.driverattention.ui.history

import com.example.driverattention.ui.history.HistorySummary.Day
import com.example.driverattention.ui.history.HistorySummary.SessionInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

class HistorySummaryTest {

    private val tz = TimeZone.getTimeZone("Europe/Istanbul")

    private fun at(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        Calendar.getInstance(tz).apply { clear(); set(year, month - 1, day, hour, minute) }.timeInMillis

    private val now = at(2026, 11, 22, 18, 30)

    @Test
    fun shortFinishedSessions_areTestRuns_ongoingNever() {
        assertTrue(HistorySummary.isShortTest(SessionInfo(now, 9_999, 0, finished = true)))
        assertFalse(HistorySummary.isShortTest(SessionInfo(now, 10_000, 0, finished = true)))
        assertFalse(HistorySummary.isShortTest(SessionInfo(now, 3_000, 0, finished = false))) // devam ediyor
    }

    @Test
    fun lastSevenDays_excludesShortAndOldSessions() {
        val day = 24 * 60 * 60 * 1000L
        val sessions = listOf(
            SessionInfo(now - 1 * day, 180_000, 3, true),   // dahil
            SessionInfo(now - 2 * day, 103_000, 2, true),   // dahil
            SessionInfo(now - 3 * day, 5_000, 4, true),     // kısa test → hariç
            SessionInfo(now - 8 * day, 600_000, 9, true),   // 7 günden eski → hariç
        )
        val s = HistorySummary.lastSevenDays(sessions, now)
        assertEquals(2, s.sessionCount)
        assertEquals(283_000L, s.totalDurationMs) // 4 dk 43 sn
        assertEquals(5, s.totalAlerts)
    }

    @Test
    fun dayLabels_followCalendarDays_notLast24Hours() {
        assertEquals(Day.TODAY, HistorySummary.dayOf(at(2026, 11, 22, 0, 5), now, tz))
        assertEquals(Day.YESTERDAY, HistorySummary.dayOf(at(2026, 11, 21, 23, 55), now, tz)) // 35 dk önce ama dün
        assertEquals(Day.YESTERDAY, HistorySummary.dayOf(at(2026, 11, 21, 9, 12), now, tz))
        assertEquals(Day.OTHER, HistorySummary.dayOf(at(2026, 11, 19, 17, 28), now, tz))
    }

    @Test
    fun dayLabels_handleYearBoundary() {
        val newYear = at(2027, 1, 1, 10, 0)
        assertEquals(Day.YESTERDAY, HistorySummary.dayOf(at(2026, 12, 31, 22, 0), newYear, tz))
    }
}
