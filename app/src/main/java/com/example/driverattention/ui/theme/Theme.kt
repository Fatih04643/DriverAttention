package com.example.driverattention.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/**
 * Uygulama her zaman koyu temada çalışır (sistem temasından bağımsız) — araç içinde gece
 * göz kamaştırmasın. Material 3'ün varsayılan mor tonlarının hiçbiri kalmasın diye renk
 * şemasının TÜM rolleri AppColors'tan doldurulur (dinamik renk kullanılmaz).
 */
private val NightDashboardColors = darkColorScheme(
    primary = AppColors.accent,
    onPrimary = AppColors.bg,
    primaryContainer = AppColors.accentBg,
    onPrimaryContainer = AppColors.accent,
    inversePrimary = AppColors.accent,
    secondary = AppColors.accent,
    onSecondary = AppColors.bg,
    secondaryContainer = AppColors.surface2,
    onSecondaryContainer = AppColors.text,
    tertiary = AppColors.accent,
    onTertiary = AppColors.bg,
    tertiaryContainer = AppColors.surface2,
    onTertiaryContainer = AppColors.text,
    background = AppColors.bg,
    onBackground = AppColors.text,
    surface = AppColors.surface,
    onSurface = AppColors.text,
    surfaceVariant = AppColors.surface2,
    onSurfaceVariant = AppColors.textMuted,
    surfaceTint = Color.Transparent, // yükseltilmiş yüzeylere renk karışmasın
    inverseSurface = AppColors.text,
    inverseOnSurface = AppColors.bg,
    error = AppColors.criticalLight,
    onError = Color.White,
    errorContainer = AppColors.critical.bg,
    onErrorContainer = AppColors.critical.text,
    outline = AppColors.border,
    outlineVariant = AppColors.border,
    scrim = Color.Black,
    surfaceBright = AppColors.surface2,
    surfaceDim = AppColors.bg,
    surfaceContainerLowest = AppColors.bg,
    surfaceContainerLow = AppColors.surface,
    surfaceContainer = AppColors.surface,
    surfaceContainerHigh = AppColors.surface2,
    surfaceContainerHighest = AppColors.surface2,
)

@Composable
fun DriverAttentionTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = NightDashboardColors, typography = AppTypography, content = content)
}
