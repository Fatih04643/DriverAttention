package com.example.driverattention.ui.settings

import android.app.Application
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.driverattention.R
import com.example.driverattention.analysis.EyeStateMethod
import com.example.driverattention.data.AppSettings
import com.example.driverattention.data.SettingsRepository
import com.example.driverattention.ui.theme.AppColors
import com.example.driverattention.ui.theme.AppType
import com.example.driverattention.ui.theme.DashCard
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

class SettingsViewModel(app: Application) : AndroidViewModel(app) {
    private val repository = SettingsRepository(app)

    val settings: StateFlow<AppSettings> = repository.settings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AppSettings())

    fun update(transform: (AppSettings) -> AppSettings) {
        viewModelScope.launch { repository.update(transform) }
    }

    fun resetToDefaults() {
        viewModelScope.launch { repository.save(AppSettings()) }
    }
}

/**
 * Ekran 5 — Ayarlar. Değişiklikler anında DataStore'a kaydedilir ve izleme ekranındaki
 * karar motoruna/uyarılara otomatik uygulanır.
 *
 * Sıra: Uyarılar → Göz durumu yöntemi → Gelişmiş ayarlar (eşikler; varsayılan kapalı)
 *       → Geliştirici → Varsayılanlara dön
 * Sık değiştirilen seçenekler üstte; yanlış ayarlanırsa algılamayı bozabilecek eşikler
 * açılır-kapanır bölümde saklı.
 */
@Composable
fun SettingsScreen(viewModel: SettingsViewModel = viewModel()) {
    val s by viewModel.settings.collectAsStateWithLifecycle()
    var advancedOpen by rememberSaveable { mutableStateOf(false) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(AppColors.bg)
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(stringResource(R.string.settings_title), style = AppType.screenTitle, color = AppColors.text)

        // ---- Uyarılar ----
        SectionCard(stringResource(R.string.settings_alerts)) {
            SwitchSetting(stringResource(R.string.settings_sound), s.soundEnabled) { v -> viewModel.update { it.copy(soundEnabled = v) } }
            SwitchSetting(stringResource(R.string.settings_vibration), s.vibrationEnabled) { v -> viewModel.update { it.copy(vibrationEnabled = v) } }
            SwitchSetting(stringResource(R.string.settings_voice), s.voiceEnabled) { v -> viewModel.update { it.copy(voiceEnabled = v) } }
        }

        // ---- Göz durumu yöntemi ----
        SectionCard(stringResource(R.string.settings_eye_method)) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                val options = listOf(
                    EyeStateMethod.EAR to R.string.settings_eye_ear,
                    EyeStateMethod.CNN to R.string.settings_eye_cnn,
                    EyeStateMethod.HYBRID to R.string.settings_eye_hybrid,
                )
                options.forEachIndexed { index, (method, label) ->
                    SegmentedButton(
                        selected = s.eyeStateMethod == method,
                        onClick = { viewModel.update { it.copy(eyeStateMethod = method) } },
                        shape = SegmentedButtonDefaults.itemShape(index, options.size),
                        colors = SegmentedButtonDefaults.colors(
                            activeContainerColor = AppColors.accentBg,
                            activeContentColor = AppColors.accent,
                            activeBorderColor = AppColors.accent,
                            inactiveContainerColor = Color.Transparent,
                            inactiveContentColor = AppColors.textMuted,
                            inactiveBorderColor = AppColors.border,
                        ),
                        modifier = Modifier.heightIn(min = 48.dp),
                    ) { Text(stringResource(label), style = AppType.label) }
                }
            }
            Hint(stringResource(R.string.settings_eye_hint))
        }

        // ---- Gelişmiş ayarlar (açılır-kapanır, varsayılan kapalı) ----
        DashCard(Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .clickable { advancedOpen = !advancedOpen },
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.settings_advanced), style = AppType.bodyMedium.copy(fontWeight = FontWeight.Bold), color = AppColors.text)
                        Hint(stringResource(R.string.settings_advanced_hint))
                    }
                    Icon(
                        if (advancedOpen) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                        contentDescription = null, tint = AppColors.textMuted,
                    )
                }
                if (advancedOpen) {
                    SliderSetting(
                        stringResource(R.string.settings_calib_factor), s.earCalibrationFactor, 0.5f..0.95f, steps = 8,
                        format = { "%.2f".format(it) }, hint = stringResource(R.string.settings_calib_factor_hint),
                    ) { v -> viewModel.update { it.copy(earCalibrationFactor = v) } }
                    SliderSetting(
                        stringResource(R.string.settings_default_ear), s.defaultEarThreshold, 0.15f..0.30f, steps = 14,
                        format = { "%.2f".format(it) }, hint = stringResource(R.string.settings_default_ear_hint),
                    ) { v -> viewModel.update { it.copy(defaultEarThreshold = v) } }
                    val seconds: (Float, String) -> String = { v, f -> f.format(v) }
                    SliderSetting(
                        stringResource(R.string.settings_microsleep), s.microSleepSec, 0.5f..3f, steps = 9,
                        format = { secondsText(seconds(it, "%.2f")) },
                    ) { v -> viewModel.update { it.copy(microSleepSec = v) } }
                    SliderSetting(
                        stringResource(R.string.settings_perclos), s.perclosPercent, 5f..40f, steps = 6,
                        format = { percentText(it.roundToInt()) }, hint = stringResource(R.string.settings_perclos_hint),
                    ) { v -> viewModel.update { it.copy(perclosPercent = v) } }
                    SliderSetting(
                        stringResource(R.string.settings_mar), s.marThreshold, 0.3f..1.0f, steps = 13,
                        format = { "%.2f".format(it) },
                    ) { v -> viewModel.update { it.copy(marThreshold = v) } }
                    SliderSetting(
                        stringResource(R.string.settings_distraction), s.distractionSec, 1f..5f, steps = 7,
                        format = { secondsText(seconds(it, "%.1f")) }, hint = stringResource(R.string.settings_distraction_hint),
                    ) { v -> viewModel.update { it.copy(distractionSec = v) } }
                    SliderSetting(
                        stringResource(R.string.settings_yaw), s.yawLimitDeg, 15f..60f, steps = 8,
                        format = { degreesText(it.roundToInt()) },
                    ) { v -> viewModel.update { it.copy(yawLimitDeg = v) } }
                    SliderSetting(
                        stringResource(R.string.settings_pitch), s.pitchDownLimitDeg, 10f..40f, steps = 5,
                        format = { degreesText(it.roundToInt()) },
                    ) { v -> viewModel.update { it.copy(pitchDownLimitDeg = v) } }
                }
            }
        }

        // ---- Geliştirici ----
        SectionCard(stringResource(R.string.settings_developer)) {
            SwitchSetting(
                stringResource(R.string.settings_low_light), s.lowLightEnhancement, stringResource(R.string.settings_low_light_hint),
            ) { v -> viewModel.update { it.copy(lowLightEnhancement = v) } }
            SwitchSetting(
                stringResource(R.string.settings_overlay), s.showOverlay, stringResource(R.string.settings_overlay_hint),
            ) { v -> viewModel.update { it.copy(showOverlay = v) } }
            SwitchSetting(
                stringResource(R.string.settings_debug), s.debugMode, stringResource(R.string.settings_debug_hint),
            ) { v -> viewModel.update { it.copy(debugMode = v) } }
            // Simülasyonlar (masa başı test) debug modundan bağımsız: anahtarları hep görünür, böylece
            // açık olan bir simülasyon gizli kalmaz. Uygulama yeniden açılınca kapanırlar.
            SwitchSetting(
                stringResource(R.string.settings_sim_fatigue), s.simulateFatigue, stringResource(R.string.settings_sim_fatigue_hint),
            ) { v -> viewModel.update { it.copy(simulateFatigue = v) } }
            if (s.simulateFatigue) {
                SliderSetting(
                    stringResource(R.string.settings_sim_fatigue_value), s.simulatedFatigueScore, 0f..100f, steps = 19,
                    format = { "%d".format(it.roundToInt()) },
                ) { v -> viewModel.update { it.copy(simulatedFatigueScore = v) } }
            }
            SwitchSetting(
                stringResource(R.string.settings_sim_speed), s.simulateSpeed, stringResource(R.string.settings_sim_speed_hint),
            ) { v -> viewModel.update { it.copy(simulateSpeed = v) } }
            if (s.simulateSpeed) {
                SliderSetting(
                    stringResource(R.string.settings_sim_speed_value), s.simulatedSpeedKmh, 0f..150f, steps = 29,
                    format = { kmhText(it.roundToInt()) },
                ) { v -> viewModel.update { it.copy(simulatedSpeedKmh = v) } }
            }
        }

        Button(
            onClick = viewModel::resetToDefaults,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(16.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AppColors.surface2, contentColor = AppColors.text),
        ) { Text(stringResource(R.string.settings_reset), style = AppType.button) }
    }
}

// ---- Birimli değer metinleri (strings.xml) ----
@Composable private fun secondsText(value: String) = stringResource(R.string.unit_seconds, value)
@Composable private fun percentText(value: Int) = stringResource(R.string.unit_percent, value)
@Composable private fun degreesText(value: Int) = stringResource(R.string.unit_degrees, value)
@Composable private fun kmhText(value: Int) = stringResource(R.string.unit_kmh, value)

/** Başlıklı ayar kartı */
@Composable
private fun SectionCard(title: String, content: @Composable () -> Unit) {
    DashCard(Modifier.fillMaxWidth()) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = AppType.bodyMedium.copy(fontWeight = FontWeight.Bold), color = AppColors.text)
            content()
        }
    }
}

@Composable
private fun Hint(text: String) {
    Text(text, style = AppType.labelSmall, color = AppColors.textMuted)
}

/**
 * Kaydırıcı. steps ile değerler düzgün aralıklı durur (ör. 0,05'lik adımlar), ama CLAUDE.md
 * gereği adım noktaları (tick) çizilmez: renkleri saydam.
 */
@Composable
private fun SliderSetting(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    steps: Int,
    format: @Composable (Float) -> String,
    hint: String? = null,
    onChange: (Float) -> Unit,
) {
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, style = AppType.body, color = AppColors.text, modifier = Modifier.weight(1f))
            Text(format(value), style = AppType.monoSmall.copy(fontSize = AppType.body.fontSize), color = AppColors.accent)
        }
        Slider(
            value = value, onValueChange = onChange, valueRange = range, steps = steps,
            colors = SliderDefaults.colors(
                thumbColor = AppColors.accent,
                activeTrackColor = AppColors.accent,
                inactiveTrackColor = AppColors.surface2,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
        hint?.let { Hint(it) }
    }
}

@Composable
private fun SwitchSetting(label: String, checked: Boolean, hint: String? = null, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 48.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(label, style = AppType.body, color = AppColors.text)
            hint?.let { Hint(it) }
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = AppColors.bg,
                checkedTrackColor = AppColors.accent,
                checkedBorderColor = AppColors.accent,
                uncheckedThumbColor = AppColors.textMuted,
                uncheckedTrackColor = AppColors.surface2,
                uncheckedBorderColor = AppColors.border,
            ),
        )
    }
}
