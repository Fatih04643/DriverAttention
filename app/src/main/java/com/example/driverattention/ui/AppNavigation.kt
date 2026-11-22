package com.example.driverattention.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.driverattention.R
import com.example.driverattention.ui.theme.AppColors
import com.example.driverattention.ui.theme.AppIcons
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.navigation.navArgument
import com.example.driverattention.ui.history.HistoryScreen
import com.example.driverattention.ui.history.SessionDetailScreen
import com.example.driverattention.ui.monitor.MonitorMode
import com.example.driverattention.ui.monitor.MonitorScreen
import com.example.driverattention.ui.monitor.MonitorViewModel
import com.example.driverattention.ui.settings.SettingsScreen

private object Routes {
    const val MONITOR = "monitor"
    const val HISTORY = "history"
    const val SESSION = "history/{sessionId}"
    const val SETTINGS = "settings"
    fun session(id: Long) = "history/$id"
}

private data class BottomTab(val route: String, @param:StringRes val label: Int, val icon: ImageVector)

// Faz 10: göz / geçmiş (saat) / kaydırıcı ikonları
private val tabs = listOf(
    BottomTab(Routes.MONITOR, R.string.tab_monitor, AppIcons.Eye),
    BottomTab(Routes.HISTORY, R.string.tab_history, AppIcons.History),
    BottomTab(Routes.SETTINGS, R.string.tab_settings, AppIcons.Sliders),
)

/**
 * Uygulamanın ekranlar arası geçişi (Navigation Compose) ve alt menüsü.
 *
 * MonitorViewModel Activity seviyesinde oluşturulur; böylece Geçmiş/Ayarlar'a geçip
 * dönünce kalibrasyon ve model kaybolmaz.
 *
 * Güvenlik: izleme veya kalibrasyon sürerken alt menü gizlenir — sürücü araç kullanırken
 * menüde gezinmemeli, ayrıca izleme ekranından çıkılırsa kamera kapanır.
 */
@Composable
fun AppNavigation() {
    val navController = rememberNavController()
    val monitorViewModel: MonitorViewModel = viewModel()
    val monitorState by monitorViewModel.uiState.collectAsStateWithLifecycle()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route

    val showBottomBar = monitorState.mode == MonitorMode.STOPPED

    Scaffold(
        // Kenar boşluklarını her ekran kendisi yönetir (izleme ekranı tam ekran kamera)
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = AppColors.bg,
        bottomBar = {
            if (showBottomBar) {
                // Zemin navBar, üstte 1 dp ayırıcı çizgi; seçili sekme sadece vurgu rengiyle (arka hap yok)
                HorizontalDivider(thickness = 1.dp, color = AppColors.surface2)
                NavigationBar(containerColor = AppColors.navBar, tonalElevation = 0.dp) {
                    tabs.forEach { tab ->
                        val selected = currentRoute == tab.route ||
                            (tab.route == Routes.HISTORY && currentRoute == Routes.SESSION)
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    // Sekmeler arasında geçerken geri yığınını şişirme
                                    popUpTo(navController.graph.findStartDestination().id) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = stringResource(tab.label)) },
                            label = { Text(stringResource(tab.label)) },
                            colors = NavigationBarItemDefaults.colors(
                                selectedIconColor = AppColors.accent,
                                selectedTextColor = AppColors.accent,
                                unselectedIconColor = AppColors.textMuted,
                                unselectedTextColor = AppColors.textMuted,
                                indicatorColor = Color.Transparent,
                            ),
                        )
                    }
                }
            }
        },
    ) { padding ->
        NavHost(
            navController = navController,
            startDestination = Routes.MONITOR,
            // consumeWindowInsets: alt menü görünürken ekranlar sistem çubuğu boşluğunu ikinci kez eklemesin
            modifier = Modifier.padding(padding).consumeWindowInsets(padding),
        ) {
            composable(Routes.MONITOR) { MonitorScreen(monitorViewModel) }
            composable(Routes.HISTORY) {
                Box(Modifier.statusBarsPadding()) {
                    HistoryScreen(onOpenSession = { id -> navController.navigate(Routes.session(id)) })
                }
            }
            composable(
                Routes.SESSION,
                arguments = listOf(navArgument("sessionId") { type = NavType.LongType }),
            ) { entry ->
                Box(Modifier.statusBarsPadding()) {
                    SessionDetailScreen(
                        sessionId = entry.arguments?.getLong("sessionId") ?: 0L,
                        onBack = { navController.popBackStack() },
                    )
                }
            }
            composable(Routes.SETTINGS) {
                Box(Modifier.statusBarsPadding()) { SettingsScreen() }
            }
        }
    }
}
