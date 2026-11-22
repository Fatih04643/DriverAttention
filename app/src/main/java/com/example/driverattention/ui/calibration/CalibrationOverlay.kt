package com.example.driverattention.ui.calibration

import androidx.compose.foundation.background
import com.example.driverattention.ui.theme.AppType
import com.example.driverattention.ui.theme.AppColors
import com.example.driverattention.R
import androidx.compose.ui.res.stringResource
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.driverattention.ui.monitor.CalibrationStep

/**
 * Kalibrasyon ekranı. Kamera önizlemesinin üzerine yarı saydam olarak çizilir, böylece
 * kullanıcı kendini görüp pozisyon alabilir.
 *
 *  1) Geri sayım: telefonu yerleştirip yola bakar gibi düz bakması istenir
 *  2) Ölçüm: ~5 sn boyunca açık göz EAR'ı ve düz bakış açıları ölçülür
 *  3) Hata olursa: tekrar dene / varsayılan eşikle devam et
 */
@Composable
fun CalibrationOverlay(
    step: CalibrationStep,
    onSkip: () -> Unit,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.fillMaxSize().background(Color(0x99000000)),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            modifier = Modifier
                .padding(24.dp)
                .background(AppColors.surface, RoundedCornerShape(20.dp))
                .border(1.dp, AppColors.border, RoundedCornerShape(20.dp))
                .padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(stringResource(R.string.calib_title), style = AppType.statusTitle, color = AppColors.text)

            when (step) {
                is CalibrationStep.Countdown -> {
                    Text(
                        stringResource(R.string.calib_countdown_desc),
                        style = AppType.body, textAlign = TextAlign.Center, color = AppColors.textMuted,
                    )
                    Text("${step.secondsLeft}", style = AppType.numberLarge.copy(fontSize = 64.sp), color = AppColors.accent)
                    TextButton(onClick = onSkip) { Text(stringResource(R.string.calib_skip), color = AppColors.accent) }
                }

                is CalibrationStep.Measuring -> {
                    Text(
                        stringResource(R.string.calib_measuring_desc),
                        style = AppType.body, textAlign = TextAlign.Center, color = AppColors.textMuted,
                    )
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { step.progress },
                        modifier = Modifier.fillMaxWidth().height(8.dp),
                        color = AppColors.accent,
                        trackColor = AppColors.surface2,
                    )
                    TextButton(onClick = onSkip) { Text(stringResource(R.string.calib_skip), color = AppColors.accent) }
                }

                is CalibrationStep.Failed -> {
                    Text(step.reason, style = AppType.body, textAlign = TextAlign.Center, color = AppColors.warn.text)
                    Button(
                        onClick = onRetry,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent, contentColor = AppColors.bg),
                    ) { Text(stringResource(R.string.calib_retry), style = AppType.button) }
                    Button(
                        onClick = onSkip,
                        colors = ButtonDefaults.buttonColors(containerColor = AppColors.surface2, contentColor = AppColors.text),
                    ) { Text(stringResource(R.string.calib_continue_default), style = AppType.button) }
                }
            }
        }
    }
}
