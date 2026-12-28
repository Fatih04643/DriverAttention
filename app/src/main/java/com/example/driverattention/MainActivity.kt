package com.example.driverattention

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.driverattention.ui.AppNavigation
import com.example.driverattention.ui.monitor.MonitorViewModel
import com.example.driverattention.ui.theme.DriverAttentionTheme

/**
 * Uygulamanın tek Activity'si. Tüm ekranlar Compose ile çizilir.
 */
class MainActivity : ComponentActivity() {
    // AppNavigation'daki viewModel() ile aynı örnek (ikisi de Activity seviyesinde)
    private val monitorViewModel: MonitorViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        // Sürüş sırasında ekranın kapanmaması için ekranı açık tut
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            DriverAttentionTheme {
                AppNavigation()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        monitorViewModel.onAppForegrounded()
    }

    override fun onStop() {
        super.onStop()
        // Tema değişikliği gibi yeniden oluşturmalarda ve uygulama kapanırken haber verme
        if (!isChangingConfigurations && !isFinishing) monitorViewModel.onAppBackgrounded()
    }
}
