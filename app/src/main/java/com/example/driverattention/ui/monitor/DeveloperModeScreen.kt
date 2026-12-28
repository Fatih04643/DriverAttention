package com.example.driverattention.ui.monitor

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.driverattention.R
import com.example.driverattention.analysis.EyeStateMethod
import com.example.driverattention.analysis.FatigueLevel
import com.example.driverattention.analysis.FatigueScore
import com.example.driverattention.analysis.FatigueScoreConstants as C
import com.example.driverattention.analysis.SpeedBand
import com.example.driverattention.camera.CameraPreview
import com.example.driverattention.location.SpeedSource
import com.example.driverattention.ui.nameRes
import com.example.driverattention.ui.theme.AppColors
import com.example.driverattention.ui.theme.colors
import com.example.driverattention.ui.theme.AppType

private val PillBg = Color(0x99000000)

/**
 * Ekran 3 — İzleme / Geliştirici modu (Ayarlar → Debug modu açık).
 *
 * Üstte tam genişlik kamera (+ isteğe bağlı landmark noktaları), altında aşağıdan açılan
 * "Geliştirici paneli": CNN göz görüntüleri, üç yöntemin kararı, ölçümler, yorgunluk
 * bileşenleri ve etiketleme butonu. Panel küçültülünce kamera büyür.
 * Uyarılar burada da Ekran 2'deki tam ekran katmanla gösterilir (banner yok).
 */
@Composable
fun DeveloperModeScreen(state: MonitorUiState, viewModel: MonitorViewModel) {
    var expanded by rememberSaveable { mutableStateOf(true) }

    Column(
        Modifier
            .fillMaxSize()
            .background(AppColors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing),
    ) {
        // ---- Kamera (panel küçükken kalan tüm alanı kaplar) ----
        val cameraModifier = if (expanded) Modifier.fillMaxWidth().height(262.dp) else Modifier.fillMaxWidth().weight(1f)
        Box(cameraModifier.background(AppColors.surface2)) {
            CameraPreview(
                analysisExecutor = viewModel.analysisExecutor,
                analyzer = viewModel.frameAnalyzer,
                modifier = Modifier.fillMaxSize(),
                onCameraReady = viewModel::onCameraReady,
            )
            val face = state.face
            if (state.showOverlay && face != null) {
                LandmarkOverlay(face = face, modifier = Modifier.fillMaxSize())
            }
            CameraPills(state)
        }

        // ---- Geliştirici paneli (bottom sheet görünümü) ----
        val sheetModifier = if (expanded) Modifier.fillMaxWidth().weight(1f) else Modifier.fillMaxWidth()
        Column(
            sheetModifier
                .clip(RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp))
                .background(AppColors.surface)
                .padding(horizontal = 18.dp),
        ) {
            // Tutma çubuğu
            Box(
                Modifier
                    .padding(top = 8.dp)
                    .align(Alignment.CenterHorizontally)
                    .size(width = 40.dp, height = 4.dp)
                    .background(AppColors.border, CircleShape),
            )
            PanelHeader(state, expanded, onToggle = { expanded = !expanded })
            // Çok yorgun (skor ≥ 80): "Mola yeri bul". Sürüş modundakiyle aynı koşul; kaydırılan
            // bölümün dışında durur ki sesli "mola verin" uyarısıyla birlikte hemen görünsün.
            if (state.mode == MonitorMode.MONITORING && state.fatigue?.level == FatigueLevel.VERY_TIRED) {
                RestStopButton()
                Spacer(Modifier.height(10.dp))
            }
            // Başlat / Sürüşü bitir / Kalibre et — panel küçükken de erişilebilir
            ControlButtons(state, viewModel)
            Spacer(Modifier.height(12.dp))

            if (expanded) {
                Column(
                    Modifier.fillMaxWidth().weight(1f).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    EyeSection(state)
                    MetricGrid(state)
                    state.fatigue?.let { FatigueComponentsSection(it) }
                    state.error?.let {
                        Text(stringResource(R.string.dev_error, it), style = AppType.monoSmall, color = AppColors.critical.text)
                    }
                    if (state.mode == MonitorMode.MONITORING) {
                        LabelButton(state.groundTruthClosed, viewModel::setGroundTruthClosed)
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Kamera üstündeki haplar
// ---------------------------------------------------------------------------------------------

@Composable
private fun androidx.compose.foundation.layout.BoxScope.CameraPills(state: MonitorUiState) {
    val status = statusContent(state)
    // Sol üst: durum + yorgunluk; altında o an TESPİT EDİLEN her durum kendi adıyla.
    // Araç dururken (Faz 8) tespit edilip uyarısı susturulanlar "(susturuldu)" olarak gösterilir —
    // böylece masa başında GPS 0 km/sa iken de esnemenin algılandığı görülebilir.
    Column(
        Modifier.align(Alignment.TopStart).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Pill {
                Box(Modifier.size(8.dp).background(status.colors.main, CircleShape))
                Spacer(Modifier.width(6.dp))
                Text(status.title, style = AppType.labelSmall, color = AppColors.text)
            }
            state.fatigue?.let {
                Pill { Text(stringResource(R.string.dev_fatigue_pill, "%.0f".format(it.score)), style = AppType.labelSmall, color = AppColors.text) }
            }
        }
        // Simülasyon açıkken ölçümler gerçek değildir; araçta açık unutulmasın diye belirgin etiket
        if (state.speed.source == SpeedSource.SIMULATED || state.fatigue?.simulated == true) SimulationPill()
        val s = state.status
        if (state.mode == MonitorMode.MONITORING && s != null) {
            s.detectedConditions.sortedByDescending { it.level }.forEach { type ->
                val suppressed = type !in s.activeConditions
                Pill {
                    Box(
                        Modifier.size(8.dp).background(
                            if (suppressed) AppColors.textMuted else type.level.colors().main, CircleShape,
                        ),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        stringResource(type.nameRes()) + if (suppressed) stringResource(R.string.dev_suppressed) else "",
                        style = AppType.labelSmall,
                        color = if (suppressed) AppColors.textMuted else AppColors.text,
                    )
                }
            }
        }
    }
    // Sağ üst: FPS · işlemci
    Pill(Modifier.align(Alignment.TopEnd).padding(10.dp)) {
        Text(
            stringResource(R.string.dev_fps, "%.1f".format(state.fps), state.delegate),
            style = AppType.monoSmall, color = AppColors.text,
        )
    }
    // Sol alt: nokta sayısı · ışık
    val points = state.face?.landmarks?.size ?: 0
    val light = "%.0f".format(state.brightness) + if (state.lowLightActive) stringResource(R.string.dev_low_light) else ""
    Pill(Modifier.align(Alignment.BottomStart).padding(10.dp)) {
        Text(stringResource(R.string.dev_points_light, points, light), style = AppType.monoSmall, color = AppColors.text)
    }
}

@Composable
private fun Pill(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(modifier) {
        Row(
            Modifier.background(PillBg, CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) { content() }
    }
}

// ---------------------------------------------------------------------------------------------
// Panel başlığı
// ---------------------------------------------------------------------------------------------

@Composable
private fun PanelHeader(state: MonitorUiState, expanded: Boolean, onToggle: () -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(R.string.dev_panel_title), style = AppType.bodyMedium.copy(fontWeight = FontWeight.Bold), color = AppColors.text)
        if (state.csvRecording) {
            Spacer(Modifier.width(10.dp))
            Text(
                stringResource(R.string.dev_csv_recording),
                modifier = Modifier.background(AppColors.critical.bg, CircleShape).padding(horizontal = 10.dp, vertical = 4.dp),
                style = AppType.labelSmall.copy(fontWeight = FontWeight.Bold),
                color = AppColors.critical.text,
            )
        }
        Spacer(Modifier.weight(1f))
        // 48 dp dokunma hedefi (IconButton)
        IconButton(onClick = onToggle) {
            Icon(
                if (expanded) Icons.Filled.KeyboardArrowDown else Icons.Filled.KeyboardArrowUp,
                contentDescription = stringResource(if (expanded) R.string.dev_collapse else R.string.dev_expand),
                tint = AppColors.textMuted,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 1) Göz görüntüleri + üç yöntemin kararı
// ---------------------------------------------------------------------------------------------

@Composable
private fun EyeSection(state: MonitorUiState) {
    val crops = state.eyeCrops
    val cnn = state.cnn
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        EyeCrop(crops?.first, R.string.dev_left, cnn?.leftProb)
        EyeCrop(crops?.second, R.string.dev_right, cnn?.rightProb)
        Spacer(Modifier.width(4.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (cnn != null) stringResource(R.string.dev_eye_decision, "%.1f".format(cnn.inferenceMs))
                else stringResource(R.string.dev_eye_decision_no_cnn),
                style = AppType.labelSmall, color = AppColors.textMuted,
            )
            val d = state.eyeDecisions
            val open = stringResource(R.string.dev_open)
            val closed = stringResource(R.string.dev_closed)
            DecisionChip(
                stringResource(R.string.dev_ear_chip, if (d?.earClosed == true) closed else open),
                closed = d?.earClosed, active = state.eyeMethod == EyeStateMethod.EAR,
            )
            DecisionChip(
                stringResource(R.string.dev_cnn_chip, if (d?.cnnClosed == true) closed else open),
                closed = d?.cnnClosed, active = state.eyeMethod == EyeStateMethod.CNN,
            )
            DecisionChip(
                stringResource(
                    R.string.dev_hybrid_chip,
                    stringResource(if (d?.hybridClosed == true) R.string.dev_closed_caps else R.string.dev_open_caps),
                ),
                closed = d?.hybridClosed, active = state.eyeMethod == EyeStateMethod.HYBRID,
            )
        }
    }
}

@Composable
private fun EyeCrop(bitmap: Bitmap?, label: Int, prob: Float?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier.size(58.dp).clip(RoundedCornerShape(12.dp)).background(AppColors.surface2)
                .border(1.dp, AppColors.border, RoundedCornerShape(12.dp)),
        ) {
            bitmap?.let {
                Image(
                    it.asImageBitmap(), contentDescription = null,
                    filterQuality = FilterQuality.None, // modelin gördüğü 64×64 pikseller bulanıklaşmasın
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
        Text(
            stringResource(label) + " " + (prob?.let { "%.2f".format(it) } ?: "—"),
            style = AppType.monoSmall, color = AppColors.textMuted,
        )
    }
}

/** Karar etiketi: açık = yeşil tonlar, kapalı = kırmızı tonlar; seçili yöntem kenarlıklı */
@Composable
private fun DecisionChip(text: String, closed: Boolean?, active: Boolean) {
    val colors = when (closed) {
        true -> AppColors.critical
        false -> AppColors.ok
        null -> AppColors.neutral
    }
    Text(
        text,
        modifier = Modifier
            .background(colors.bg, CircleShape)
            .then(if (active) Modifier.border(1.5.dp, colors.main, CircleShape) else Modifier)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        style = AppType.labelSmall.copy(fontWeight = if (active) FontWeight.Bold else FontWeight.Medium),
        color = colors.text,
    )
}

// ---------------------------------------------------------------------------------------------
// 2) Ölçüm kutucukları (3 sütun)
// ---------------------------------------------------------------------------------------------

@Composable
private fun MetricGrid(state: MonitorUiState) {
    val m = state.metrics
    val pose = m?.headPose
    val refYaw = state.calibration?.baselineYawDeg ?: 0f
    val refPitch = state.calibration?.baselinePitchDeg ?: 0f
    val rules = state.speedRules

    val bandName = stringResource(
        when (rules.band) {
            SpeedBand.UNKNOWN -> R.string.band_unknown
            SpeedBand.STOPPED -> R.string.band_stopped
            SpeedBand.SLOW -> R.string.band_slow
            SpeedBand.MEDIUM -> R.string.band_medium
            SpeedBand.FAST -> R.string.band_fast
            SpeedBand.HIGHWAY -> R.string.band_highway
        }
    )
    val distractionMs = rules.distractionMs ?: state.distractionMs
    val bandSub = if (!rules.distractionAlerts) stringResource(R.string.dev_distraction_off)
    else stringResource(R.string.dev_distraction_after, "%.1f".format(distractionMs / 1000f))

    val tiles = listOf(
        Triple("EAR", m?.let { "%.3f".format(it.ear) }, stringResource(R.string.dev_threshold, "%.3f".format(state.earThreshold))),
        Triple("MAR", m?.let { "%.2f".format(it.mar) }, stringResource(R.string.dev_threshold, "%.2f".format(state.marThreshold))),
        Triple(
            "PERCLOS",
            // Türkçede yüzde işareti sayıdan önce: %15
            state.status?.let { "%%%.0f".format(it.perclos * 100) },
            stringResource(R.string.dev_threshold, "%%%.0f".format(state.perclosThreshold * 100)),
        ),
        Triple("Yaw", pose?.let { "%+.0f°".format(it.yaw) }, stringResource(R.string.dev_diff, pose?.let { "%+.0f°".format(it.yaw - refYaw) } ?: "—")),
        Triple("Pitch", pose?.let { "%+.0f°".format(it.pitch) }, stringResource(R.string.dev_diff, pose?.let { "%+.0f°".format(it.pitch - refPitch) } ?: "—")),
        Triple(stringResource(R.string.dev_speed_band), bandName, bandSub),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        tiles.chunked(3).forEach { row ->
            // IntrinsicSize.Min + fillMaxHeight: satırdaki kutucuklar eşit yükseklikte
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { (label, value, sub) ->
                    // Hız bandı sayı değil kelime ("Bilinmiyor"): sığması için daha küçük yazı
                    val small = (value?.length ?: 0) > 7
                    MetricTile(label, value ?: "—", sub, Modifier.weight(1f).fillMaxHeight(), small)
                }
            }
        }
    }
}

@Composable
private fun MetricTile(label: String, value: String, sub: String, modifier: Modifier, smallValue: Boolean = false) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(AppColors.surface2)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(label, style = AppType.labelSmall, color = AppColors.textMuted, maxLines = 1)
        Text(
            value,
            style = if (smallValue) AppType.mono.copy(fontSize = 13.sp, lineHeight = 22.sp) else AppType.mono,
            color = AppColors.text, maxLines = 1,
        )
        Text(sub, style = AppType.monoSmall.copy(fontSize = AppType.monoSmall.fontSize * 0.9f), color = AppColors.textMuted, maxLines = 1)
    }
}

// ---------------------------------------------------------------------------------------------
// 3) Yorgunluk bileşenleri
// ---------------------------------------------------------------------------------------------

@Composable
private fun FatigueComponentsSection(fatigue: FatigueScore) {
    val c = fatigue.components
    // (ad, normalize değer 0..1, ağırlık) — katkı = ağırlık × değer × 100 puan
    val rows = listOf(
        Triple(R.string.comp_perclos, c.perclosNorm, C.WEIGHT_PERCLOS),
        Triple(R.string.comp_long_closures, c.longClosuresNorm, C.WEIGHT_LONG_CLOSURES),
        Triple(R.string.comp_yawns, c.yawnsNorm, C.WEIGHT_YAWNS),
        Triple(R.string.comp_distractions, c.distractionsNorm, C.WEIGHT_DISTRACTIONS),
        Triple(R.string.comp_driving_time, c.drivingTimeNorm, C.WEIGHT_DRIVING_TIME),
        Triple(R.string.comp_blink, c.blinkDurationNorm, C.WEIGHT_BLINK_DURATION),
    )
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.dev_fatigue_components), style = AppType.label, color = AppColors.text, modifier = Modifier.weight(1f))
            Text(stringResource(R.string.dev_raw_score, "%.1f".format(fatigue.rawScore)), style = AppType.monoSmall, color = AppColors.textMuted)
        }
        rows.forEach { (name, norm, weight) ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(name), style = AppType.labelSmall, color = AppColors.textMuted, modifier = Modifier.width(128.dp), maxLines = 1)
                Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(AppColors.surface2)) {
                    Box(Modifier.fillMaxWidth(norm.coerceIn(0f, 1f)).fillMaxHeight().background(AppColors.accent))
                }
                Text(
                    "+%.1f".format(weight * norm * 100),
                    style = AppType.monoSmall, color = AppColors.text, textAlign = TextAlign.End,
                    modifier = Modifier.width(52.dp),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// 4) Etiketleme butonu (basılı tut)
// ---------------------------------------------------------------------------------------------

/**
 * Basılı tutulduğu sürece CSV'de ground_truth = 1 (Faz 9 etiketleme modu).
 * Boşta: kesik çizgili vurgu kenarlığı; basılıyken dolu vurgu zemini.
 */
@Composable
private fun LabelButton(pressed: Boolean, onPressedChange: (Boolean) -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .clip(shape)
            .background(if (pressed) AppColors.accent else AppColors.accentBg)
            .drawBehind {
                if (!pressed) {
                    drawRoundRect(
                        color = AppColors.accent,
                        cornerRadius = CornerRadius(16.dp.toPx()),
                        style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))),
                    )
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        onPressedChange(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            onPressedChange(false)
                        }
                    },
                )
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            stringResource(if (pressed) R.string.dev_labeling else R.string.dev_label_button),
            style = AppType.button,
            color = if (pressed) AppColors.bg else AppColors.accent,
        )
    }
}
