package com.example.driverattention.ui.history

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.driverattention.R
import com.example.driverattention.analysis.AlertType
import com.example.driverattention.analysis.FatigueLevel
import com.example.driverattention.data.SessionWithAlerts
import com.example.driverattention.ui.labelRes
import com.example.driverattention.ui.tagRes
import com.example.driverattention.ui.theme.AppColors
import com.example.driverattention.ui.theme.AppType
import com.example.driverattention.ui.theme.DashCard
import com.example.driverattention.ui.theme.colors

/** Ekran 4 — Sürüş geçmişi: "Son 7 gün" özeti + oturum kartları (en yeni üstte) */
@Composable
fun HistoryScreen(
    onOpenSession: (Long) -> Unit,
    viewModel: HistoryViewModel = viewModel(),
) {
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val list = sessions
    var showShort by rememberSaveable { mutableStateOf(false) }

    if (list == null) {
        Box(Modifier.fillMaxSize().background(AppColors.bg), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = AppColors.accent)
        }
        return
    }

    val now = remember(list) { System.currentTimeMillis() }
    val infos = list.map { it.toInfo() }
    val summary = HistorySummary.lastSevenDays(infos, now)
    val shortCount = infos.count { HistorySummary.isShortTest(it) }
    val visible = if (showShort) list else list.filterIndexed { i, _ -> !HistorySummary.isShortTest(infos[i]) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(AppColors.bg),
        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item { Text(stringResource(R.string.history_title), style = AppType.screenTitle, color = AppColors.text) }
        item { SummaryCard(summary) }

        if (visible.isEmpty() && shortCount == 0) {
            item {
                Text(
                    stringResource(R.string.history_empty), style = AppType.body, color = AppColors.textMuted,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                )
            }
        }

        items(visible, key = { it.session.id }) { item ->
            SessionCard(item, now, onClick = { onOpenSession(item.session.id) })
        }

        // 10 sn altı deneme oturumları varsayılan olarak gizli
        if (shortCount > 0) {
            item {
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(if (showShort) R.string.history_shown else R.string.history_hidden, shortCount),
                        style = AppType.labelSmall, color = AppColors.textMuted, modifier = Modifier.weight(1f),
                    )
                    Text(
                        stringResource(if (showShort) R.string.history_hide else R.string.history_show),
                        style = AppType.label.copy(fontWeight = FontWeight.SemiBold),
                        color = AppColors.accent,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { showShort = !showShort }
                            .padding(horizontal = 12.dp, vertical = 14.dp), // 48 dp dokunma hedefi
                    )
                }
            }
        }
    }
}

private fun SessionWithAlerts.toInfo() = HistorySummary.SessionInfo(
    startTime = session.startTime,
    durationMs = durationMs,
    alertCount = alerts.size,
    finished = session.endTime != null,
)

@Composable
private fun SummaryCard(summary: HistorySummary.Summary) {
    DashCard(Modifier.fillMaxWidth()) {
        Column {
            Text(stringResource(R.string.history_last7), style = AppType.label, color = AppColors.textMuted)
            Spacer(Modifier.size(10.dp))
            Row(Modifier.fillMaxWidth()) {
                SummaryColumn("${summary.sessionCount}", stringResource(R.string.history_sum_drives), Modifier.weight(1f))
                SummaryColumn(formatDuration(summary.totalDurationMs), stringResource(R.string.history_sum_duration), Modifier.weight(1.4f))
                SummaryColumn("${summary.totalAlerts}", stringResource(R.string.history_sum_alerts), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SummaryColumn(value: String, label: String, modifier: Modifier) {
    Column(modifier) {
        Text(value, style = AppType.numberMedium.copy(fontSize = 22.sp), color = AppColors.text, maxLines = 1)
        Text(label, style = AppType.labelSmall, color = AppColors.textMuted)
    }
}

/**
 * Oturum kartı. Kart içinde renk sadece yorgunluk seviyesini gösterir (rozet + seviye satırı);
 * etiketler gri. Böylece göz, renge bakarak en yorgun sürüşleri hemen bulur.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SessionCard(item: SessionWithAlerts, now: Long, onClick: () -> Unit) {
    val peak = item.peakFatigue
    val level = peak?.let { FatigueLevel.fromScore(it) }
    val levelColors = level?.colors() ?: AppColors.neutral
    val counts = item.countsByType()

    DashCard(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).clickable(onClick = onClick)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            // En yüksek yorgunluk skoru rozeti
            Box(
                Modifier.size(54.dp).background(levelColors.bg, CircleShape).border(3.dp, levelColors.main, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    peak?.let { "%.0f".format(it) } ?: "—",
                    style = AppType.numberMedium.copy(fontSize = 18.sp), color = levelColors.text,
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        sessionDateLabel(item.session.startTime, now),
                        style = AppType.bodyMedium.copy(fontSize = 16.sp, fontWeight = FontWeight.SemiBold),
                        color = AppColors.text, modifier = Modifier.weight(1f), maxLines = 1,
                    )
                    Text(
                        if (item.session.endTime == null) stringResource(R.string.history_ongoing) else formatDuration(item.durationMs),
                        style = AppType.label, color = AppColors.textMuted,
                    )
                }
                val alertsText = if (item.alerts.isEmpty()) stringResource(R.string.history_no_alerts)
                else stringResource(R.string.history_alert_count, item.alerts.size)
                Text(
                    if (level != null) stringResource(R.string.history_level_line, stringResource(level.labelRes()), alertsText)
                    else alertsText,
                    style = AppType.label, color = if (level != null) levelColors.text else AppColors.textMuted,
                )
                if (counts.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        TAG_ORDER.forEach { type ->
                            counts[type]?.let { n ->
                                Text(
                                    stringResource(type.tagRes(), n),
                                    modifier = Modifier.background(AppColors.surface2, RoundedCornerShape(8.dp))
                                        .padding(horizontal = 8.dp, vertical = 3.dp),
                                    style = AppType.labelSmall, color = AppColors.textMuted,
                                )
                            }
                        }
                    }
                }
            }
            Icon(
                Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null,
                tint = AppColors.textMuted, modifier = Modifier.padding(start = 6.dp),
            )
        }
    }
}

/** Etiketlerin sırası: en önemliden aza */
private val TAG_ORDER = listOf(
    AlertType.MICROSLEEP, AlertType.FATIGUE_PERCLOS, AlertType.DISTRACTION,
    AlertType.YAWN, AlertType.FATIGUE_YAWNING, AlertType.NO_FACE,
)

/** "Bugün, 18:34" / "Dün, 09:12" / "19 Kas, 17:28" */
@Composable
fun sessionDateLabel(epochMs: Long, now: Long): String = when (HistorySummary.dayOf(epochMs, now)) {
    HistorySummary.Day.TODAY -> stringResource(R.string.history_today, formatClock(epochMs))
    HistorySummary.Day.YESTERDAY -> stringResource(R.string.history_yesterday, formatClock(epochMs))
    HistorySummary.Day.OTHER -> formatDayMonthClock(epochMs)
}
