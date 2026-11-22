package com.example.driverattention.ui.history

import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.driverattention.R
import com.example.driverattention.analysis.AlertLevel
import com.example.driverattention.analysis.FatigueLevel
import com.example.driverattention.data.SessionWithAlerts
import com.example.driverattention.ui.labelRes
import com.example.driverattention.ui.messageRes
import com.example.driverattention.ui.nameRes
import com.example.driverattention.ui.theme.AppColors
import com.example.driverattention.ui.theme.AppType
import com.example.driverattention.ui.theme.DashCard
import com.example.driverattention.ui.theme.colors
import java.io.File

/** Uyarı seviyesinin işaret rengi (kırmızı = kritik, turuncu = uyarı, gri = bilgi) */
internal fun AlertLevel.markColor(): Color = when (this) {
    AlertLevel.CRITICAL -> AppColors.criticalLight
    AlertLevel.WARNING -> AppColors.warn.main
    AlertLevel.INFO, AlertLevel.NONE -> AppColors.textMuted
}

/** Tek oturumun ayrıntısı: özet, yorgunluk grafiği, uyarı sayıları ve listesi, CSV paylaşma, silme */
@Composable
fun SessionDetailScreen(
    sessionId: Long,
    onBack: () -> Unit,
    viewModel: HistoryViewModel = viewModel(),
) {
    val sessions by viewModel.sessions.collectAsStateWithLifecycle()
    val item = sessions?.firstOrNull { it.session.id == sessionId }
    val context = LocalContext.current
    var confirmDelete by remember { mutableStateOf(false) }

    if (item == null) {
        Box(Modifier.fillMaxSize().background(AppColors.bg), contentAlignment = Alignment.Center) {
            Text(stringResource(R.string.detail_not_found), style = AppType.body, color = AppColors.textMuted)
        }
        return
    }

    val counts = item.countsByType()
    val sortedAlerts = item.alerts.sortedBy { it.timestamp }
    val now = remember { System.currentTimeMillis() }

    LazyColumn(
        modifier = Modifier.fillMaxSize().background(AppColors.bg),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // ---- Başlık ----
        item {
            Column {
                IconButton(onClick = onBack, modifier = Modifier.padding(start = 0.dp)) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.detail_back), tint = AppColors.text)
                }
                Text(sessionDateLabel(item.session.startTime, now), style = AppType.screenTitle, color = AppColors.text)
                Text(
                    stringResource(
                        R.string.detail_meta,
                        formatDuration(item.durationMs),
                        "%.3f".format(item.session.earThreshold),
                        stringResource(if (item.session.calibrated) R.string.detail_calibrated else R.string.detail_default),
                    ),
                    style = AppType.label, color = AppColors.textMuted,
                )
            }
        }

        // ---- Yorgunluk skoru–zaman grafiği (Faz 7). Faz 7 öncesi oturumlarda skor kaydı yok ----
        if (item.scores.isNotEmpty()) item {
            DashCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.detail_fatigue), style = AppType.bodyMedium.copy(fontWeight = FontWeight.Bold), color = AppColors.text)
                    item.peakFatigue?.let { peak ->
                        val level = FatigueLevel.fromScore(peak)
                        Text(
                            stringResource(
                                R.string.detail_peak, "%.0f".format(peak), stringResource(level.labelRes()),
                                "%.0f".format(item.scores.map { it.score }.average()),
                            ),
                            style = AppType.label, color = level.colors().text,
                        )
                    }
                    FatigueChart(item)
                    FatigueChartLegend()
                }
            }
        }

        // ---- Uyarı sayıları ----
        item {
            DashCard(Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        stringResource(R.string.detail_alerts, item.alerts.size),
                        style = AppType.bodyMedium.copy(fontWeight = FontWeight.Bold), color = AppColors.text,
                    )
                    if (counts.isEmpty()) {
                        Text(stringResource(R.string.detail_no_alerts), style = AppType.body, color = AppColors.textMuted)
                    }
                    counts.entries.sortedByDescending { it.key.level }.forEach { (type, count) ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).background(type.level.markColor(), CircleShape))
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(type.nameRes()), style = AppType.body, color = AppColors.text, modifier = Modifier.weight(1f))
                            Text("$count", style = AppType.mono.copy(fontSize = AppType.body.fontSize), color = AppColors.text)
                        }
                    }
                }
            }
        }

        // ---- Zaman çizelgesi (skor kaydı olmayan eski oturumlar) ----
        if (item.scores.isEmpty() && item.alerts.isNotEmpty()) item {
            DashCard(Modifier.fillMaxWidth()) {
                Column {
                    Text(stringResource(R.string.detail_timeline), style = AppType.bodyMedium.copy(fontWeight = FontWeight.Bold), color = AppColors.text)
                    Spacer(Modifier.height(12.dp))
                    AlertTimeline(item)
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(formatTime(item.session.startTime), style = AppType.monoSmall, color = AppColors.textMuted)
                        Text(formatTime(item.session.startTime + item.durationMs), style = AppType.monoSmall, color = AppColors.textMuted)
                    }
                }
            }
        }

        // ---- Uyarı listesi ----
        if (sortedAlerts.isNotEmpty()) item {
            DashCard(Modifier.fillMaxWidth()) {
                Column {
                    Text(stringResource(R.string.detail_alert_list), style = AppType.bodyMedium.copy(fontWeight = FontWeight.Bold), color = AppColors.text)
                    Spacer(Modifier.height(4.dp))
                    sortedAlerts.forEachIndexed { index, alert ->
                        val type = alert.type.toAlertType()
                        if (index > 0) HorizontalDivider(color = AppColors.border)
                        Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).background((type?.level ?: AlertLevel.NONE).markColor(), CircleShape))
                            Spacer(Modifier.width(10.dp))
                            Text(formatTime(alert.timestamp), style = AppType.monoSmall, color = AppColors.textMuted)
                            Spacer(Modifier.width(10.dp))
                            Text(type?.let { stringResource(it.messageRes()) } ?: alert.type, style = AppType.body, color = AppColors.text)
                        }
                    }
                }
            }
        }

        // ---- İşlemler ----
        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.padding(top = 4.dp)) {
                item.session.csvPath?.let { path ->
                    Button(
                        onClick = { shareCsv(context, path) },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                        shape = RoundedCornerShape(16.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent, contentColor = AppColors.bg),
                    ) { Text(stringResource(R.string.detail_share_csv), style = AppType.button) }
                }
                Button(
                    onClick = { confirmDelete = true },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(1.dp, AppColors.stopButtonBorder),
                    colors = ButtonDefaults.buttonColors(containerColor = AppColors.stopButtonBg, contentColor = AppColors.critical.text),
                ) { Text(stringResource(R.string.detail_delete), style = AppType.button) }
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            containerColor = AppColors.surface,
            titleContentColor = AppColors.text,
            textContentColor = AppColors.textMuted,
            title = { Text(stringResource(R.string.detail_delete_title)) },
            text = { Text(stringResource(R.string.detail_delete_text)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    item.session.csvPath?.let { File(it).delete() }
                    viewModel.delete(sessionId)
                    onBack()
                }) { Text(stringResource(R.string.detail_delete_confirm), color = AppColors.critical.text) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text(stringResource(R.string.detail_cancel), color = AppColors.accent) }
            },
        )
    }
}

/**
 * Yatay zaman çizelgesi (skor kaydı olmayan eski oturumlar için): çubuk oturumun tamamı,
 * her uyarı başlangıçtan geçen süreye orantılı konumda, seviyesinin renginde bir işaret.
 */
@Composable
private fun AlertTimeline(item: SessionWithAlerts) {
    val start = item.session.startTime
    val duration = item.durationMs.coerceAtLeast(1)
    Canvas(Modifier.fillMaxWidth().height(36.dp)) {
        val barTop = size.height * 0.35f
        val barHeight = size.height * 0.3f
        drawRoundRect(
            color = AppColors.surface2,
            topLeft = Offset(0f, barTop),
            size = androidx.compose.ui.geometry.Size(size.width, barHeight),
            cornerRadius = CornerRadius(barHeight / 2),
        )
        item.alerts.forEach { alert ->
            val level = alert.type.toAlertType()?.level ?: AlertLevel.NONE
            val x = ((alert.timestamp - start).toFloat() / duration).coerceIn(0f, 1f) * size.width
            drawLine(level.markColor(), Offset(x, 0f), Offset(x, size.height), strokeWidth = 4.dp.toPx())
        }
    }
}

/** CSV dosyasını Android paylaşım menüsüyle gönderir (e-posta, Drive, WhatsApp vb.) */
private fun shareCsv(context: Context, path: String) {
    val file = File(path)
    if (!file.exists()) {
        Toast.makeText(context, context.getString(R.string.detail_csv_missing), Toast.LENGTH_SHORT).show()
        return
    }
    // FileProvider: dosyayı diğer uygulamalara güvenli, geçici izinli bir content:// adresiyle verir
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val intent = Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(intent, context.getString(R.string.detail_share_title)))
}
