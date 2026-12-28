package com.example.driverattention.ui.monitor

import android.os.SystemClock
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.driverattention.R
import com.example.driverattention.analysis.AlertLevel
import com.example.driverattention.analysis.AlertType
import com.example.driverattention.analysis.FatigueLevel
import com.example.driverattention.analysis.FatigueScore
import com.example.driverattention.analysis.SpeedBand
import com.example.driverattention.camera.CameraPreview
import com.example.driverattention.detection.FaceFrame
import com.example.driverattention.location.SpeedSource
import com.example.driverattention.ui.labelRes
import com.example.driverattention.ui.theme.AppColors
import com.example.driverattention.ui.theme.AppIcons
import com.example.driverattention.ui.theme.AppType
import com.example.driverattention.ui.theme.DashCard
import com.example.driverattention.ui.theme.LevelColors
import com.example.driverattention.ui.theme.colors
import kotlin.math.max

/**
 * Ekran 1 — İzleme / Sürüş modu (debug kapalıyken).
 *
 * Sürücüye sadece ihtiyacı olanı gösterir: süre, kamera (yüz çerçevesiyle), tek cümlelik durum,
 * yorgunluk ve hız. Teknik sayılar (EAR, FPS…) burada yok — onlar geliştirici panelinde.
 * Küçük ekranlarda öğeler üst üste binmesin diye içerik kaydırılabilir.
 */
@Composable
fun DrivingModeScreen(state: MonitorUiState, viewModel: MonitorViewModel) {
    val monitoring = state.mode == MonitorMode.MONITORING

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.bg)
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        TopRow(state)
        CameraCard(state, viewModel)
        StatusCard(state)

        // Yorgunluk + hız yan yana, eşit yükseklikte
        Row(
            modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            FatigueTile(state.fatigue.takeIf { monitoring }, Modifier.weight(1f).fillMaxHeight())
            SpeedTile(state, Modifier.weight(1f).fillMaxHeight())
        }

        // Çok yorgun (80+): yakındaki mola yerleri (Faz 7)
        if (monitoring && state.fatigue?.level == FatigueLevel.VERY_TIRED) {
            RestStopButton()
        }

        ControlButtons(state, viewModel)
    }
}

// ---------------------------------------------------------------------------------------------
// Üst satır: sürüş süresi + durum hapı
// ---------------------------------------------------------------------------------------------

@Composable
private fun TopRow(state: MonitorUiState) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(stringResource(R.string.driving_time), style = AppType.label, color = AppColors.textMuted)
            Text(formatElapsed(rememberElapsedMs(state.drivingStartedAt)), style = AppType.timer, color = AppColors.text)
        }
        when (state.mode) {
            // Arıza varken yeşil "İzleniyor" yazmak yanıltıcı olur
            MonitorMode.MONITORING ->
                if (state.fault != null) StatusPill(R.string.pill_fault, AppColors.warn)
                else StatusPill(R.string.pill_monitoring, AppColors.ok)
            MonitorMode.STOPPED -> StatusPill(R.string.pill_stopped, AppColors.neutral)
            MonitorMode.CALIBRATING -> StatusPill(
                R.string.pill_calibrating,
                LevelColors(main = AppColors.accent, text = AppColors.accent, bg = AppColors.accentBg),
            )
        }
    }
}

/** Sürüş süresi: her saniye yeniden çizilir; izleme yokken 0 */
@Composable
private fun rememberElapsedMs(startedAt: Long?): Long {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(startedAt) {
        while (startedAt != null) {
            now = SystemClock.elapsedRealtime()
            kotlinx.coroutines.delay(1_000)
        }
    }
    return if (startedAt == null) 0 else (now - startedAt).coerceAtLeast(0)
}

private fun formatElapsed(ms: Long): String {
    val s = ms / 1000
    return "%02d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
}

@Composable
private fun StatusPill(@StringRes text: Int, colors: LevelColors) {
    Row(
        modifier = Modifier
            .background(colors.bg, CircleShape)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).background(colors.main, CircleShape))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(text), style = AppType.label, color = colors.text)
    }
}

// ---------------------------------------------------------------------------------------------
// Kamera kartı: kırpılmış önizleme + yüz çerçevesi + haplar
// ---------------------------------------------------------------------------------------------

@Composable
private fun CameraCard(state: MonitorUiState, viewModel: MonitorViewModel) {
    val face = state.face
    val hasFace = face?.hasFace == true
    // Çerçeve rengi sürücü durumuna göre: normal yeşil, uyarı turuncu, kritik kırmızı
    val frameColor = when (state.status?.level) {
        AlertLevel.WARNING -> AppColors.warn.main
        AlertLevel.CRITICAL -> AppColors.critical.main
        else -> AppColors.ok.main
    }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(300.dp)
            .clip(RoundedCornerShape(24.dp))
            .background(AppColors.surface2),
    ) {
        CameraPreview(
            analysisExecutor = viewModel.analysisExecutor,
            analyzer = viewModel.frameAnalyzer,
            modifier = Modifier.fillMaxSize(),
            onCameraReady = viewModel::onCameraReady,
        )
        if (face != null && face.hasFace) {
            FaceCornerFrame(face, frameColor, Modifier.fillMaxSize())
        }

        // Sol alt: yarı saydam bilgi hapları
        Row(
            modifier = Modifier.align(Alignment.BottomStart).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            CameraPill(stringResource(if (hasFace) R.string.face_detected else R.string.face_not_found))
            val eyesClosed = state.eyeDecisions?.closed(state.eyeMethod)
            if (hasFace && eyesClosed != null) {
                CameraPill(stringResource(if (eyesClosed) R.string.eyes_closed else R.string.eyes_open))
            }
        }
    }
}

@Composable
private fun CameraPill(text: String) {
    Text(
        text = text,
        modifier = Modifier
            .background(Color(0x99000000), CircleShape)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        style = AppType.labelSmall,
        color = AppColors.text,
    )
}

/**
 * Yüzün etrafında 4 köşe çerçevesi. Landmark'ların kapladığı kutu, önizlemeyle aynı
 * FILL_CENTER ölçeğiyle ekran koordinatına çevrilir (LandmarkOverlay ile aynı hesap).
 */
@Composable
private fun FaceCornerFrame(face: FaceFrame, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        val imgW = face.imageWidth.toFloat()
        val imgH = face.imageHeight.toFloat()
        if (imgW == 0f || face.landmarks.isEmpty()) return@Canvas
        val scale = max(size.width / imgW, size.height / imgH)
        val offX = (size.width - imgW * scale) / 2f
        val offY = (size.height - imgH * scale) / 2f

        val xs = face.landmarks.map { it.x() * imgW * scale + offX }
        val ys = face.landmarks.map { it.y() * imgH * scale + offY }
        val pad = (xs.max() - xs.min()) * 0.08f
        val left = xs.min() - pad
        val right = xs.max() + pad
        val top = ys.min() - pad
        val bottom = ys.max() + pad
        val len = (right - left) * 0.18f
        val stroke = 3.dp.toPx()

        fun corner(x: Float, y: Float, dx: Float, dy: Float) {
            drawLine(color, Offset(x, y), Offset(x + dx * len, y), stroke, StrokeCap.Round)
            drawLine(color, Offset(x, y), Offset(x, y + dy * len), stroke, StrokeCap.Round)
        }
        corner(left, top, 1f, 1f)
        corner(right, top, -1f, 1f)
        corner(left, bottom, 1f, -1f)
        corner(right, bottom, -1f, -1f)
    }
}

// ---------------------------------------------------------------------------------------------
// Durum kartı
// ---------------------------------------------------------------------------------------------

internal enum class StatusIcon { CHECK, ALERT, EYE }

internal data class StatusContent(
    val title: String,
    val description: String,
    val colors: LevelColors,
    val icon: StatusIcon,
)

@Composable
internal fun statusContent(state: MonitorUiState): StatusContent {
    // Sistem arızası her şeyden önce gelir: izleme çalışmıyorken "Dikkatli" ya da "Hazır" denmez
    state.fault?.let { fault ->
        val desc = when (fault) {
            MonitorFault.MODEL -> R.string.status_fault_model_desc
            MonitorFault.CAMERA -> R.string.status_fault_camera_desc
            MonitorFault.NO_FRAMES -> R.string.status_fault_no_frames_desc
        }
        return StatusContent(
            stringResource(R.string.status_fault_title), stringResource(desc), AppColors.warn, StatusIcon.ALERT,
        )
    }
    if (state.mode == MonitorMode.CALIBRATING) {
        return StatusContent(
            stringResource(R.string.status_calibrating_title), stringResource(R.string.status_calibrating_desc),
            AppColors.neutral, StatusIcon.EYE,
        )
    }
    val status = state.status
    if (state.mode != MonitorMode.MONITORING || status == null) {
        // Kalibrasyon yapılmadıysa önce onu öner (kişiye özel eşik daha doğru sonuç verir)
        val desc = if (state.calibration == null) R.string.status_ready_desc_uncalibrated else R.string.status_ready_desc
        return StatusContent(
            stringResource(R.string.status_ready_title), stringResource(desc),
            AppColors.neutral, StatusIcon.EYE,
        )
    }
    val active = status.activeConditions
    return when {
        AlertType.MICROSLEEP in active -> StatusContent(
            stringResource(R.string.status_microsleep_title), stringResource(R.string.status_microsleep_desc),
            AppColors.critical, StatusIcon.ALERT,
        )
        AlertType.DISTRACTION in active -> {
            // O anki hız bandının süresi (Faz 8); hız bilinmiyorsa ayarlardaki süre
            val ms = state.speedRules.distractionMs ?: state.distractionMs
            val seconds = if (ms % 1000 == 0L) "${ms / 1000}" else "%.1f".format(ms / 1000f)
            StatusContent(
                stringResource(R.string.status_distraction_title),
                stringResource(R.string.status_distraction_desc, seconds),
                AppColors.warn, StatusIcon.ALERT,
            )
        }
        active.any { it == AlertType.YAWN || it == AlertType.FATIGUE_PERCLOS || it == AlertType.FATIGUE_YAWNING } -> {
            // Başlık aynı; açıklama hangi belirtinin algılandığını söyler.
            // Birden fazlası aynı anda varsa en bilgilendirici olan: sık esneme > PERCLOS > tek esneme
            val desc = when {
                AlertType.FATIGUE_YAWNING in active -> R.string.status_fatigue_yawning_desc
                AlertType.FATIGUE_PERCLOS in active -> R.string.status_fatigue_perclos_desc
                else -> R.string.status_fatigue_yawn_desc
            }
            StatusContent(
                stringResource(R.string.status_fatigue_title), stringResource(desc),
                AppColors.warn, StatusIcon.ALERT,
            )
        }
        AlertType.NO_FACE in active -> StatusContent(
            stringResource(R.string.status_no_face_title), stringResource(R.string.status_no_face_desc),
            AppColors.neutral, StatusIcon.EYE,
        )
        else -> StatusContent(
            stringResource(R.string.status_ok_title), stringResource(R.string.status_ok_desc),
            AppColors.ok, StatusIcon.CHECK,
        )
    }
}

@Composable
private fun StatusCard(state: MonitorUiState) {
    val content = statusContent(state)
    DashCard(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier.size(48.dp).background(content.colors.bg, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                when (content.icon) {
                    StatusIcon.CHECK -> Icon(Icons.Filled.Check, null, tint = content.colors.main, modifier = Modifier.size(26.dp))
                    StatusIcon.EYE -> Icon(AppIcons.Eye, null, tint = content.colors.main, modifier = Modifier.size(24.dp))
                    StatusIcon.ALERT -> Text("!", color = content.colors.main, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold)
                }
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(content.title, style = AppType.statusTitle, color = content.colors.text)
                Text(content.description, style = AppType.body, color = AppColors.textMuted)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Yorgunluk ve hız kutucukları
// ---------------------------------------------------------------------------------------------

@Composable
private fun FatigueTile(fatigue: FatigueScore?, modifier: Modifier) {
    val level = fatigue?.level
    val levelColors = level?.colors()
    DashCard(modifier) {
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                stringResource(R.string.fatigue), style = AppType.label, color = AppColors.textMuted,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(8.dp))
            // Yarım daire yay — ibre yok. Sayı yayın ALTINDA durur, çizgiyle asla kesişmez.
            Canvas(Modifier.fillMaxWidth(0.82f).aspectRatio(2f)) {
                val stroke = 14.dp.toPx()
                val diameter = size.width - stroke
                val topLeft = Offset(stroke / 2, stroke / 2)
                val arcSize = androidx.compose.ui.geometry.Size(diameter, diameter)
                drawArc(AppColors.border, 180f, 180f, false, topLeft, arcSize, style = Stroke(stroke, cap = StrokeCap.Round))
                if (fatigue != null && levelColors != null && fatigue.score > 0.5f) {
                    drawArc(
                        levelColors.main, 180f, fatigue.score.coerceIn(0f, 100f) * 1.8f, false, topLeft, arcSize,
                        style = Stroke(stroke, cap = StrokeCap.Round),
                    )
                }
            }
            Text(
                text = fatigue?.let { "%.0f".format(it.score) } ?: "—",
                style = AppType.numberMedium,
                color = AppColors.text,
            )
            Text(
                text = stringResource(level?.labelRes() ?: R.string.not_started),
                style = AppType.label,
                color = levelColors?.text ?: AppColors.textMuted,
                textAlign = TextAlign.Center,
            )
            if (fatigue?.simulated == true) {
                Spacer(Modifier.height(6.dp))
                SimulationPill()
            }
        }
    }
}


@Composable
private fun SpeedTile(state: MonitorUiState, modifier: Modifier) {
    val monitoring = state.mode == MonitorMode.MONITORING
    val speed = state.speed
    DashCard(modifier) {
        Column(Modifier.fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
            Text(stringResource(R.string.speed), style = AppType.label, color = AppColors.textMuted)
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = speed.kmh?.takeIf { monitoring }?.let { "%.0f".format(it) } ?: "—",
                    style = AppType.numberLarge,
                    color = AppColors.text,
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    stringResource(R.string.speed_unit), style = AppType.bodyMedium, color = AppColors.textMuted,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
            }
            if (monitoring && speed.source == SpeedSource.SIMULATED) {
                SimulationPill()
            } else {
                val textRes = when {
                    !monitoring -> R.string.gps_waiting
                    speed.kmh == null && !state.locationPermission -> R.string.gps_no_permission
                    speed.kmh == null -> R.string.gps_waiting
                    state.speedRules.band == SpeedBand.STOPPED -> R.string.gps_stopped
                    else -> R.string.gps_driving
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.LocationOn, null, tint = AppColors.textMuted, modifier = Modifier.size(14.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(textRes), style = AppType.labelSmall, color = AppColors.textMuted)
                }
            }
        }
    }
}

/** Simülasyon etiketi: vurgu rengi değil uyarı (turuncu) renkleri — gerçek veriyle karışmasın */
@Composable
internal fun SimulationPill() {
    Text(
        text = stringResource(R.string.simulation),
        modifier = Modifier
            .background(AppColors.warn.bg, CircleShape)
            .border(1.dp, AppColors.warn.main, CircleShape)
            .padding(horizontal = 10.dp, vertical = 3.dp),
        style = AppType.labelSmall.copy(fontWeight = FontWeight.Bold),
        color = AppColors.warn.text,
    )
}

// ---------------------------------------------------------------------------------------------
// Butonlar
// ---------------------------------------------------------------------------------------------

@Composable
internal fun ControlButtons(state: MonitorUiState, viewModel: MonitorViewModel) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val shape = RoundedCornerShape(16.dp)
        if (state.mode == MonitorMode.MONITORING) {
            Button(
                onClick = viewModel::stopMonitoring,
                modifier = Modifier.weight(1f).height(56.dp),
                shape = shape,
                border = BorderStroke(1.dp, AppColors.stopButtonBorder),
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.stopButtonBg, contentColor = AppColors.critical.text,
                ),
            ) { Text(stringResource(R.string.end_drive), style = AppType.button) }
        } else {
            Button(
                onClick = viewModel::startMonitoring,
                enabled = state.mode == MonitorMode.STOPPED,
                modifier = Modifier.weight(1f).height(56.dp),
                shape = shape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = AppColors.accent, contentColor = AppColors.bg,
                    disabledContainerColor = AppColors.surface2, disabledContentColor = AppColors.textMuted,
                ),
            ) { Text(stringResource(R.string.start), style = AppType.button) }
        }
        Button(
            onClick = viewModel::startCalibration,
            modifier = Modifier.width(132.dp).height(56.dp),
            shape = shape,
            colors = ButtonDefaults.buttonColors(containerColor = AppColors.surface2, contentColor = AppColors.text),
        ) { Text(stringResource(R.string.calibrate), style = AppType.button) }
    }
}
