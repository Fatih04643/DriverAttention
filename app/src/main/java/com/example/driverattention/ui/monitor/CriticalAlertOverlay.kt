package com.example.driverattention.ui.monitor

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.StartOffset
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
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
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.driverattention.R
import com.example.driverattention.ui.theme.AppColors
import com.example.driverattention.ui.theme.AppIcons
import com.example.driverattention.ui.theme.AppType
import com.example.driverattention.ui.theme.InterFamily

private val CriticalCardBg = Color(0xFF2A0E11)
private val CriticalTrack = Color(0xFF3A1215)
private val AckTextColor = Color(0xFF7F1D1D)

/**
 * Ekran 2 — Kritik uyarı (mikro uyku). Normal ekranın üstüne tam ekran açılan katman.
 *
 * Amaç: sürücüye tek bir şey söylemek — UYAN. Bu yüzden yorgunluk göstergesi gibi başka
 * bilgiler burada YOK ("KRİTİK" ile "Dinç" aynı anda görünüp çelişmesin).
 *
 * @param eyesClosedMs  gözlerin ne zamandır kapalı olduğu (canlı artar)
 * @param onAcknowledge "Uyanığım": alarmı susturur ve katmanı kapatır
 */
@Composable
fun CriticalAlertOverlay(
    state: MonitorUiState,
    eyesClosedMs: Long,
    onAcknowledge: () -> Unit,
) {
    val context = LocalContext.current
    val transition = rememberInfiniteTransition(label = "critical")
    // Ekran kenarındaki kırmızı çerçeve 1 Hz yanıp söner (0.5 sn parlak → 0.5 sn sönük)
    val borderAlpha by transition.animateFloat(
        initialValue = 1f, targetValue = 0.25f,
        animationSpec = infiniteRepeatable(tween(500, easing = LinearEasing), RepeatMode.Reverse),
        label = "border",
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.critical.bg)
            // Arkadaki ekrana dokunulmasın (katman tüm dokunuşları yutar)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
            .border(6.dp, AppColors.critical.main.copy(alpha = borderAlpha)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            // ---- Üst satır: KRİTİK hapı + hız ----
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.critical_badge),
                    modifier = Modifier.background(AppColors.critical.main, CircleShape).padding(horizontal = 14.dp, vertical = 7.dp),
                    style = AppType.label.copy(fontWeight = FontWeight.Bold),
                    color = Color.White,
                )
                Spacer(Modifier.weight(1f))
                Text(
                    stringResource(R.string.speed_value, state.speed.kmh?.let { "%.0f".format(it) } ?: "—"),
                    style = AppType.timer,
                    color = AppColors.critical.text,
                )
            }

            // ---- Küçük kamera + gözler kapalı süresi ----
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .size(width = 120.dp, height = 150.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color.Black)
                        .border(2.dp, AppColors.critical.main, RoundedCornerShape(16.dp)),
                ) {
                    state.criticalThumb?.let {
                        Image(
                            bitmap = it.asImageBitmap(),
                            contentDescription = null,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }
                }
                ClosedDurationCard(eyesClosedMs, state.microSleepMs, Modifier.weight(1f).height(150.dp))
            }

            // ---- Ortada nabız atan kapalı göz ikonu ----
            Box(Modifier.fillMaxWidth().height(170.dp), contentAlignment = Alignment.Center) {
                PulseRing(transition, delayMs = 0)
                PulseRing(transition, delayMs = 600)
                Box(
                    modifier = Modifier.size(112.dp).background(AppColors.critical.main, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(AppIcons.EyeClosed, contentDescription = null, tint = Color.White, modifier = Modifier.size(56.dp))
                }
            }

            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    stringResource(R.string.critical_wake_up),
                    fontFamily = InterFamily, fontWeight = FontWeight.ExtraBold, fontSize = 46.sp,
                    color = Color.White,
                )
                Text(
                    stringResource(R.string.critical_desc),
                    style = AppType.body, color = AppColors.critical.text, textAlign = TextAlign.Center,
                )
            }

            // ---- Uyanığım ----
            Button(
                onClick = onAcknowledge,
                modifier = Modifier.fillMaxWidth().height(64.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = AckTextColor),
            ) {
                Text(stringResource(R.string.critical_ack), fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 20.sp)
            }

            // ---- Uyarı sayısı + mola yeri ----
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(20.dp))
                    .background(AppColors.stopButtonBg)
                    .border(1.dp, AppColors.stopButtonBorder, RoundedCornerShape(20.dp))
                    .padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    stringResource(R.string.critical_count, state.criticalAlertCount.coerceAtLeast(1)),
                    style = AppType.body, color = AppColors.critical.text, modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(12.dp))
                Text(
                    stringResource(R.string.critical_rest_link),
                    style = AppType.bodyMedium.copy(fontWeight = FontWeight.Bold),
                    color = AppColors.accent,
                    // 48 dp dokunma hedefi
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { openRestStopSearch(context) }
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                )
            }
        }
    }
}

/** "Gözler kapalı · 2,9 sn" kartı: süre canlı artar, çubuk dolar, sınır çizgisi işaretli */
@Composable
private fun ClosedDurationCard(eyesClosedMs: Long, limitMs: Long, modifier: Modifier) {
    // Çubuk sınırın 2 katına kadar ölçeklenir: sınır çubuğun tam ortasında işaretlidir
    val scaleMs = (limitMs * 2).coerceAtLeast(1)
    val progress = (eyesClosedMs.toFloat() / scaleMs).coerceIn(0f, 1f)
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(16.dp))
            .background(CriticalCardBg)
            .border(1.dp, AppColors.stopButtonBorder, RoundedCornerShape(16.dp))
            .padding(14.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(stringResource(R.string.critical_eyes_closed), style = AppType.label, color = AppColors.critical.text)
        Text(
            stringResource(R.string.critical_seconds, "%.1f".format(eyesClosedMs / 1000f)),
            style = AppType.numberLarge.copy(fontSize = 38.sp),
            color = Color.White,
        )
        Box(Modifier.fillMaxWidth().height(8.dp).clip(CircleShape).background(CriticalTrack)) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(AppColors.criticalLight))
            // Sınır işareti (ortada)
            Box(Modifier.align(Alignment.Center).width(2.dp).fillMaxHeight().background(Color.White.copy(alpha = 0.7f)))
        }
        Text(
            stringResource(R.string.critical_limit, "%.1f".format(limitMs / 1000f)),
            style = AppType.labelSmall, color = AppColors.critical.text,
        )
    }
}

/** Ortadaki dairenin etrafında genişleyip sönen halka (nabız). İki halka yarım tur farkla. */
@Composable
private fun PulseRing(transition: androidx.compose.animation.core.InfiniteTransition, delayMs: Int) {
    val progress by transition.animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(
            tween(1_200, easing = LinearEasing), RepeatMode.Restart, initialStartOffset = StartOffset(delayMs),
        ),
        label = "pulse$delayMs",
    )
    Box(
        modifier = Modifier
            .size(112.dp)
            .graphicsLayer {
                val scale = 1f + 0.5f * progress
                scaleX = scale
                scaleY = scale
                alpha = 0.6f * (1f - progress)
            }
            .border(2.dp, AppColors.criticalLight, CircleShape),
    )
}
