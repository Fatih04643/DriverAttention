package com.example.driverattention.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.driverattention.R

/**
 * Yazı tipleri (res/font içine gömülü, internetsiz çalışır; hepsi SIL Open Font License):
 *  - Inter           → tüm metinler
 *  - Space Grotesk   → büyük sayılar (süre, hız, yorgunluk skoru)
 *  - JetBrains Mono  → geliştirici panelindeki ölçümler
 *
 * Dosyalar "değişken font"tur (tek dosyada tüm kalınlıklar). Her kalınlık için aynı dosya,
 * FontVariation.weight ile istenen kalınlıkta çizilir (Android 8+; daha eskide normal kalınlık).
 */
@OptIn(ExperimentalTextApi::class) // değişken font ayarı (FontVariation) Compose'da hâlâ "deneysel" işaretli
private fun variableFamily(resId: Int, vararg weights: FontWeight) = FontFamily(
    weights.map { w ->
        Font(resId, weight = w, variationSettings = FontVariation.Settings(FontVariation.weight(w.weight)))
    }
)

val InterFamily = variableFamily(
    R.font.inter, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold, FontWeight.ExtraBold,
)
val SpaceGroteskFamily = variableFamily(R.font.space_grotesk, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold)
val JetBrainsMonoFamily = variableFamily(R.font.jetbrains_mono, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold)

/** "tnum": tüm rakamlar eşit genişlikte → değer değişirken sayı sağa sola zıplamaz */
private const val TABULAR = "tnum"

/** Uygulamaya özel yazı stilleri (CLAUDE.md'deki boyutlar) */
object AppType {
    val screenTitle = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 28.sp)
    val statusTitle = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Bold, fontSize = 22.sp)
    val body = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 20.sp)
    val bodyMedium = body.copy(fontWeight = FontWeight.Medium)
    val label = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 13.sp)
    val labelSmall = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.Medium, fontSize = 12.sp)
    val button = TextStyle(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)

    // Büyük sayılar: Space Grotesk + sabit genişlikli rakamlar
    val timer = TextStyle(
        fontFamily = SpaceGroteskFamily, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, fontFeatureSettings = TABULAR,
    )
    val numberLarge = TextStyle(
        fontFamily = SpaceGroteskFamily, fontWeight = FontWeight.Bold, fontSize = 44.sp, fontFeatureSettings = TABULAR,
    )
    val numberMedium = TextStyle(
        fontFamily = SpaceGroteskFamily, fontWeight = FontWeight.Bold, fontSize = 30.sp, fontFeatureSettings = TABULAR,
    )

    // Geliştirici paneli
    val mono = TextStyle(
        fontFamily = JetBrainsMonoFamily, fontWeight = FontWeight.Medium, fontSize = 17.sp, fontFeatureSettings = TABULAR,
    )
    val monoSmall = mono.copy(fontSize = 12.sp)
}

/** Material bileşenlerinin (Button, Switch, Text…) varsayılan yazı tipi de Inter olsun */
private val base = Typography()
val AppTypography = Typography(
    displayLarge = base.displayLarge.copy(fontFamily = InterFamily),
    displayMedium = base.displayMedium.copy(fontFamily = InterFamily),
    displaySmall = base.displaySmall.copy(fontFamily = InterFamily),
    headlineLarge = base.headlineLarge.copy(fontFamily = InterFamily),
    headlineMedium = base.headlineMedium.copy(fontFamily = InterFamily),
    headlineSmall = base.headlineSmall.copy(fontFamily = InterFamily, fontWeight = FontWeight.Bold),
    titleLarge = base.titleLarge.copy(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold),
    titleMedium = base.titleMedium.copy(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold),
    titleSmall = base.titleSmall.copy(fontFamily = InterFamily),
    bodyLarge = base.bodyLarge.copy(fontFamily = InterFamily),
    bodyMedium = base.bodyMedium.copy(fontFamily = InterFamily),
    bodySmall = base.bodySmall.copy(fontFamily = InterFamily),
    labelLarge = base.labelLarge.copy(fontFamily = InterFamily, fontWeight = FontWeight.SemiBold),
    labelMedium = base.labelMedium.copy(fontFamily = InterFamily),
    labelSmall = base.labelSmall.copy(fontFamily = InterFamily),
)
