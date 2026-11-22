package com.example.driverattention.ui.monitor

import android.Manifest
import com.example.driverattention.ui.theme.AppType
import com.example.driverattention.ui.theme.AppColors
import com.example.driverattention.R
import androidx.compose.ui.res.stringResource
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import kotlinx.coroutines.delay
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.foundation.layout.Row
import androidx.compose.material3.ButtonDefaults
import com.example.driverattention.analysis.AlertLevel
import com.example.driverattention.analysis.FatigueLevel
import com.example.driverattention.camera.CameraPreview
import com.example.driverattention.ui.calibration.CalibrationOverlay

/**
 * İzleme (Monitor) ekranı.
 * Kamera iznini kontrol eder; izin varsa önizleme + landmark overlay + FPS bilgisini gösterir.
 */
@Composable
fun MonitorScreen(viewModel: MonitorViewModel) {
    val context = LocalContext.current

    // Uygulama açıldığında izin zaten verilmiş mi?
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    // Kullanıcı izni reddettiyse açıklama ekranı gösterilir
    var permissionDenied by remember { mutableStateOf(false) }

    // Android'in standart izin diyaloğunu açan başlatıcı
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        permissionDenied = !granted
    }

    // İlk açılışta kamera + konum (Faz 8) izinleri birlikte istenir. Böylece izin pencereleri
    // kalibrasyon başlamadan kapanmış olur (pencereye bakarken kalibrasyon bozulmasın).
    val firstRunLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { result ->
        val camera = result[Manifest.permission.CAMERA] == true
        hasCameraPermission = camera
        permissionDenied = !camera
        viewModel.onLocationPermissionResult()
    }

    // Kamera izni önceden verilmiş ama konum hiç sorulmamışsa (Faz 8'den önceki kurulumlar):
    // sadece konumu sor; pencere kalibrasyon sırasında açıldığı için cevaptan sonra kalibrasyonu yenile
    val locationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onLocationPermissionResult()
        viewModel.restartCalibrationIfInProgress()
    }
    var locationAsked by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.onLocationPermissionResult() // mevcut izin durumunu oku
        val locationGranted = ContextCompat.checkSelfPermission(
            context, Manifest.permission.ACCESS_FINE_LOCATION,
        ) == PackageManager.PERMISSION_GRANTED
        when {
            !hasCameraPermission -> firstRunLauncher.launch(
                arrayOf(
                    Manifest.permission.CAMERA,
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION,
                )
            )
            !locationGranted && !locationAsked -> {
                locationAsked = true
                locationLauncher.launch(
                    arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
                )
            }
        }
    }

    Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        when {
            hasCameraPermission -> MonitorContent(viewModel)

            permissionDenied -> PermissionRationale(
                onRetry = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onOpenSettings = {
                    // "Bir daha sorma" seçildiyse diyalog açılmaz; kullanıcıyı uygulama ayarlarına yönlendir
                    val intent = Intent(
                        Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        Uri.fromParts("package", context.packageName, null)
                    )
                    context.startActivity(intent)
                }
            )

            else -> Box(Modifier.fillMaxSize().background(AppColors.bg), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.perm_waiting), style = AppType.body, color = AppColors.textMuted)
            }
        }
    }
}

/** İzin verildikten sonraki asıl ekran: kamera + overlay + bilgi paneli */
@Composable
private fun MonitorContent(viewModel: MonitorViewModel) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()

    Box(Modifier.fillMaxSize()) {
        if (!state.debugMode) {
            // Faz 10 — Ekran 1: sürüş modu (teknik sayı yok)
            DrivingModeScreen(state, viewModel)
        } else {
            // Faz 10 — Ekran 3: geliştirici modu (kamera + aşağıdan açılan panel)
            DeveloperModeScreen(state, viewModel)
        }

        // Kalibrasyon sırasında yönlendirme ekranı
        val step = state.calibrationStep
        if (state.mode == MonitorMode.CALIBRATING && step != null) {
            CalibrationOverlay(
                step = step,
                onSkip = viewModel::skipCalibration,
                onRetry = viewModel::startCalibration,
            )
        }

        // Faz 10 — Ekran 2: KRİTİK uyarıda tam ekran katman (sürüş ve geliştirici modunda aynı)
        CriticalOverlayHost(state, viewModel)
    }
}

/**
 * Kritik katmanın ne zaman görüneceğine karar verir:
 *  - KRİTİK seviye başlayınca açılır.
 *  - Gözler açılınca (KRİTİK biter) 1 sn daha kalır, sonra kendiliğinden kapanır.
 *  - "Uyanığım"a basılınca alarm susturulur ve katman hemen kapanır; aynı KRİTİK
 *    olay sürdüğü sürece tekrar açılmaz (yeni bir olay başlarsa açılır).
 */
@Composable
private fun CriticalOverlayHost(state: MonitorUiState, viewModel: MonitorViewModel) {
    val critical = state.mode == MonitorMode.MONITORING && state.status?.level == AlertLevel.CRITICAL
    var visible by remember { mutableStateOf(false) }
    var acknowledged by remember { mutableStateOf(false) }
    // Gözler açıldıktan sonraki 1 sn'de son süre ekranda kalsın (0'a düşüp kaybolmasın)
    var lastClosedMs by remember { mutableLongStateOf(0L) }
    val closedNow = state.status?.eyesClosedMs ?: 0L
    if (closedNow > 0) lastClosedMs = closedNow

    LaunchedEffect(critical) {
        if (critical) {
            if (!acknowledged) visible = true
        } else {
            delay(CRITICAL_LINGER_MS)
            visible = false
            acknowledged = false
        }
    }

    if (visible) {
        CriticalAlertOverlay(
            state = state,
            eyesClosedMs = if (critical) closedNow else lastClosedMs,
            onAcknowledge = {
                viewModel.acknowledgeCriticalAlert()
                acknowledged = true
                visible = false
            },
        )
    }
}

private const val CRITICAL_LINGER_MS = 1_000L

@Composable
private fun PermissionRationale(onRetry: () -> Unit, onOpenSettings: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxSize().background(AppColors.bg).padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.perm_rationale),
            style = AppType.body, color = AppColors.text, textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(24.dp))
        Button(
            onClick = onRetry,
            modifier = Modifier.height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent, contentColor = AppColors.bg),
        ) { Text(stringResource(R.string.perm_grant), style = AppType.button) }
        Spacer(Modifier.height(10.dp))
        Button(
            onClick = onOpenSettings,
            modifier = Modifier.height(52.dp),
            colors = ButtonDefaults.buttonColors(containerColor = AppColors.surface2, contentColor = AppColors.text),
        ) { Text(stringResource(R.string.perm_open_settings), style = AppType.button) }
    }
}
