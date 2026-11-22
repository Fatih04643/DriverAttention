package com.example.driverattention.ui.history

import java.util.Calendar
import java.util.TimeZone

/**
 * Geçmiş ekranının hesapları (saf Kotlin — birim testli).
 *
 * Neden 10 sn altı oturumlar ayrı? Geliştirme sırasında "Başlat"a basıp hemen durdurulan
 * deneme oturumları listeyi ve "Son 7 gün" özetini kirletir. Gerçek sürüşler 10 sn'den uzundur.
 */
object HistorySummary {
    const val MIN_SESSION_MS = 10_000L
    const val SUMMARY_WINDOW_MS = 7 * 24 * 60 * 60 * 1000L

    /** Bir oturumun özete/listeye girmesi için gereken bilgiler (Room sınıfından bağımsız) */
    data class SessionInfo(val startTime: Long, val durationMs: Long, val alertCount: Int, val finished: Boolean)

    data class Summary(val sessionCount: Int, val totalDurationMs: Long, val totalAlerts: Int)

    /** Kısa (10 sn altı) ve bitmiş oturum mu? Devam eden oturum asla gizlenmez. */
    fun isShortTest(s: SessionInfo): Boolean = s.finished && s.durationMs < MIN_SESSION_MS

    /** Son 7 gündeki, 10 sn ve üzeri oturumların toplamı */
    fun lastSevenDays(sessions: List<SessionInfo>, nowMs: Long): Summary {
        val recent = sessions.filter { nowMs - it.startTime <= SUMMARY_WINDOW_MS && !isShortTest(it) }
        return Summary(
            sessionCount = recent.size,
            totalDurationMs = recent.sumOf { it.durationMs },
            totalAlerts = recent.sumOf { it.alertCount },
        )
    }

    enum class Day { TODAY, YESTERDAY, OTHER }

    /** Oturum tarihi bugün mü, dün mü, daha eski mi (yerel saat dilimine göre takvim günü) */
    fun dayOf(epochMs: Long, nowMs: Long, zone: TimeZone = TimeZone.getDefault()): Day {
        fun dayIndex(ms: Long): Long {
            val cal = Calendar.getInstance(zone).apply { timeInMillis = ms }
            // Takvim günü: yıl × 1000 + yılın günü (gün sınırları saat dilimine göre)
            return cal.get(Calendar.YEAR) * 1000L + cal.get(Calendar.DAY_OF_YEAR)
        }
        val today = Calendar.getInstance(zone).apply { timeInMillis = nowMs }
        val yesterday = (today.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, -1) }
        return when (dayIndex(epochMs)) {
            dayIndex(today.timeInMillis) -> Day.TODAY
            dayIndex(yesterday.timeInMillis) -> Day.YESTERDAY
            else -> Day.OTHER
        }
    }
}
