package com.example.driverattention.ui.theme

import androidx.compose.ui.graphics.Color
import com.example.driverattention.analysis.AlertLevel
import com.example.driverattention.analysis.FatigueLevel

/**
 * "Gece gösterge paneli" renk sistemi (CLAUDE.md Faz 10). Tüm renkler SADECE burada tanımlanır.
 *
 * Kural: Yeşil / sarı / turuncu / kırmızı yalnızca sürücü durumu ve yorgunluk seviyesi içindir.
 * Etkileşimli öğeler (seçili sekme, link, anahtar, kaydırıcı) tek bir vurgu rengi kullanır: [accent].
 */
object AppColors {
    val bg = Color(0xFF0B0F14)         // ekran zemini
    val surface = Color(0xFF131A23)    // kartlar
    val surface2 = Color(0xFF1B2430)   // kart içi kutucuklar, ikincil buton, kamera arka planı
    val border = Color(0xFF263142)     // kart kenarlığı (1 dp)
    val navBar = Color(0xFF0F141B)     // alt menü zemini
    val text = Color(0xFFE8EDF3)       // ana metin
    val textMuted = Color(0xFF93A1B2)  // etiketler, ikincil metin
    val accent = Color(0xFF38BDF8)     // seçili sekme, linkler, geliştirici vurguları
    val accentBg = Color(0xFF0E2230)   // vurgu renginin koyu zemini (etiketleme butonu vb.)

    val ok = LevelColors(main = Color(0xFF34D399), text = Color(0xFF6EE7B7), bg = Color(0xFF10251D))
    val mild = LevelColors(main = Color(0xFFFACC15), text = Color(0xFFFDE68A), bg = Color(0xFF2A2410))
    val warn = LevelColors(main = Color(0xFFFB923C), text = Color(0xFFFDBA74), bg = Color(0xFF2B1A0E))
    val critical = LevelColors(main = Color(0xFFDC2626), text = Color(0xFFFCA5A5), bg = Color(0xFF1A0709))
    val criticalLight = Color(0xFFEF4444)
    val neutral = LevelColors(main = textMuted, text = textMuted, bg = surface2) // durduruldu / yüz yok

    // "Sürüşü bitir" butonu
    val stopButtonBg = Color(0xFF2A1215)
    val stopButtonBorder = Color(0xFF5B2328)
}

/** Bir seviyenin üç tonu: ana renk (yay, nokta), metin rengi, koyu zemin */
data class LevelColors(val main: Color, val text: Color, val bg: Color)

fun FatigueLevel.colors(): LevelColors = when (this) {
    FatigueLevel.NORMAL -> AppColors.ok
    FatigueLevel.MILD -> AppColors.mild
    FatigueLevel.TIRED -> AppColors.warn
    FatigueLevel.VERY_TIRED -> AppColors.critical
}

fun AlertLevel.colors(): LevelColors = when (this) {
    AlertLevel.NONE -> AppColors.ok
    AlertLevel.INFO -> AppColors.neutral
    AlertLevel.WARNING -> AppColors.warn
    AlertLevel.CRITICAL -> AppColors.critical
}
