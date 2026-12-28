package com.example.driverattention.ui.monitor

import android.app.Application
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.driverattention.alert.AlertManager
import com.example.driverattention.analysis.CalibrationOutcome
import com.example.driverattention.analysis.CalibrationResult
import com.example.driverattention.analysis.Calibrator
import com.example.driverattention.analysis.DetectionConfig
import com.example.driverattention.analysis.DriverStateEngine
import com.example.driverattention.analysis.DriverStatus
import com.example.driverattention.analysis.FaceMetrics
import com.example.driverattention.analysis.FaceMetricsCalculator
import com.example.driverattention.analysis.AlertLevel
import com.example.driverattention.analysis.AlertType
import com.example.driverattention.analysis.FatigueScore
import com.example.driverattention.analysis.FatigueScoreCalculator
import com.example.driverattention.analysis.FatigueScoreConstants
import com.example.driverattention.analysis.CriticalAlarmLatch
import com.example.driverattention.analysis.FrameWatchdog
import com.example.driverattention.analysis.SpeedPolicy
import com.example.driverattention.analysis.SpeedRules
import com.example.driverattention.location.SpeedProvider
import com.example.driverattention.location.SpeedReading
import com.example.driverattention.location.SpeedSource
import com.example.driverattention.analysis.Point2
import com.example.driverattention.camera.FrameAnalyzer
import com.example.driverattention.camera.FrameInfo
import com.example.driverattention.camera.FrameStore
import com.example.driverattention.analysis.EyeStateDecisions
import com.example.driverattention.analysis.EyeStateFusion
import com.example.driverattention.analysis.EyeStateMethod
import com.example.driverattention.detection.CnnEyeResult
import com.example.driverattention.detection.EyePreprocessing
import com.example.driverattention.detection.EyeStateClassifier
import com.example.driverattention.data.AppSettings
import com.example.driverattention.data.MetricsCsvLogger
import com.example.driverattention.data.SessionRepository
import com.example.driverattention.data.SettingsRepository
import com.example.driverattention.detection.FaceFrame
import com.example.driverattention.detection.FaceLandmarkerHelper
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.math.ceil

/** Uygulamanın çalışma modu */
enum class MonitorMode { CALIBRATING, MONITORING, STOPPED }

/** İzlemenin çalışmasını engelleyen arıza (sürücüyle değil, sistemle ilgili) */
enum class MonitorFault {
    MODEL,     // yüz modeli yüklenemedi
    CAMERA,    // kamera açılamadı
    NO_FRAMES, // izleme sırasında kare gelmiyor (kamera kesildi / model dondu)
}

/** Kalibrasyon ekranının o anki adımı */
sealed interface CalibrationStep {
    data class Countdown(val secondsLeft: Int) : CalibrationStep
    data class Measuring(val progress: Float) : CalibrationStep
    data class Failed(val reason: String) : CalibrationStep
}

/** Monitor ekranının tüm durumu (UI bunu gözlemler) */
data class MonitorUiState(
    val mode: MonitorMode = MonitorMode.STOPPED,     // açılışta bekleme: Kalibre et / Başlat kullanıcıda
    val calibrationStep: CalibrationStep? = null,
    val calibration: CalibrationResult? = null, // null = varsayılan eşik kullanılıyor
    val earThreshold: Float = DetectionConfig.DEFAULT_EAR_THRESHOLD,
    val status: DriverStatus? = null,           // sadece izleme sırasında dolu
    val face: FaceFrame? = null,
    val metrics: FaceMetrics? = null,           // yüz yoksa null
    val fps: Float = 0f,
    val processingTimeMs: Long = 0,
    val delegate: String = "-",
    val showOverlay: Boolean = true,
    val debugMode: Boolean = false,
    val brightness: Float = 0f,          // kamera karesinin ortalama parlaklığı
    val lowLightActive: Boolean = false, // bu karede histogram eşitleme uygulandı mı
    val preprocessMs: Long = 0,
    val fatigue: FatigueScore? = null, // sadece izleme sırasında dolu (Faz 7)
    val speed: SpeedReading = SpeedReading.NONE, // Faz 8: anlık hız ve kaynağı
    val speedRules: SpeedRules = SpeedRules.UNKNOWN,
    val locationPermission: Boolean = false,
    // Faz 9: CNN göz modeli
    val cnnAccelerator: String = "-",          // "GPU" / "CPU" / "yok" (model yüklenemedi)
    val cnn: CnnEyeResult? = null,             // son karenin CNN sonucu
    val eyeDecisions: EyeStateDecisions? = null,
    val eyeMethod: EyeStateMethod = EyeStateMethod.HYBRID,
    val eyeCrops: Pair<Bitmap, Bitmap>? = null, // debug: modele giren 64×64 göz görüntüleri (sol, sağ)
    val groundTruthClosed: Boolean = false,    // etiketleme butonu basılı mı
    // Faz 10 (sadece gösterim): sürüş süresi sayacı ve durum kartındaki metin için
    val drivingStartedAt: Long? = null,        // SystemClock.elapsedRealtime; izleme yokken null
    val distractionMs: Long = 2_000,           // ayarlardaki dikkat dağınıklığı süresi
    val microSleepMs: Long = 1_500,            // mikro uyku sınırı ("Sınır: 1,5 sn")
    val marThreshold: Float = 0.6f,            // geliştirici paneli: MAR eşiği
    val perclosThreshold: Float = 0.15f,       // geliştirici paneli: PERCLOS eşiği
    val criticalAlertCount: Int = 0,           // bu sürüşteki kritik uyarı sayısı ("N. uyarı")
    val criticalThumb: Bitmap? = null,         // kritik katmandaki küçük kamera görüntüsü
    val criticalAcknowledged: Boolean = false, // "Uyanığım"a basıldı, susturma süresi sürüyor
    val csvRecording: Boolean = false,
    val fault: MonitorFault? = null,           // dolu ise izleme ÇALIŞMIYOR; ekranda ve sesli bildirilir
    val error: String? = null,
)

/**
 * Monitor ekranının ViewModel'i (MVVM).
 *
 * Akış (kullanıcı yönetir, hiçbir şey kendiliğinden başlamaz):
 *   "Kalibre et" → kalibrasyon (3 sn geri sayım + 5 sn ölçüm) → bekleme
 *   "Başlat"     → izleme (son kalibrasyonla; hiç yapılmadıysa varsayılan eşikle)
 *   "Sürüşü bitir" → bekleme
 *
 * Her kare için: landmark → metrikler (EAR/MAR/poz) → [kalibrasyon örneği | karar motoru]
 * → uyarılar (AlertManager + veritabanı) → StateFlow ile arayüze.
 * Her "izleme" dönemi veritabanında bir sürüş oturumu olarak kaydedilir.
 */
class MonitorViewModel(app: Application) : AndroidViewModel(app) {

    private val _uiState = MutableStateFlow(MonitorUiState())
    val uiState: StateFlow<MonitorUiState> = _uiState.asStateFlow()

    /** Tüm görüntü işleme bu tek arka plan thread'inde yapılır (ana thread bloklanmaz) */
    val analysisExecutor: ExecutorService = Executors.newSingleThreadExecutor()

    private var helper: FaceLandmarkerHelper? = null
    private val metricsCalculator = FaceMetricsCalculator(windowSize = 5)
    private val engine = DriverStateEngine()
    private var fatigueCalculator = FatigueScoreCalculator()
    // Kritik uyarı katmanı (Faz 10): son KRİTİK karenin zamanı; küçük görüntü sadece bu sırada üretilir
    private var lastCriticalFrameMs: Long? = null
    private var lastScoreSaveMs: Long? = null
    private val alertManager = AlertManager(app)
    private val speedProvider = SpeedProvider(app)
    private val sessionRepository = SessionRepository.get(app)
    private val settingsRepository = SettingsRepository(app)

    // Kare thread'i ile ana thread (buton tıklamaları) aynı alanlara eriştiği için kilit
    private val lock = Any()
    private var mode = MonitorMode.STOPPED
    private var settings = AppSettings()
    private var calibration: CalibrationResult? = null
    private var calibrationStartMs: Long? = null   // ilk karede belirlenir
    private var calibrationFailed = false
    private val calibrationSamples = mutableListOf<FaceMetrics>()
    private var csvLogger: MetricsCsvLogger? = null
    // Kareler kesilirse sürücüye haber veren bekçi (lock içinde kullanılır)
    private val watchdog = FrameWatchdog()
    // Kritik alarm şu an çalmalı mı? (lock içinde kullanılır)
    private val alarmLatch = CriticalAlarmLatch()
    private var watchdogJob: Job? = null

    // --- FPS ölçümü: 1 sn'lik pencerede gelen sonuç sayısı ---
    private var fpsFrameCount = 0
    private var fpsWindowStartMs = SystemClock.uptimeMillis()
    private var lastFps = 0f

    // Analiz thread'inden okunan ayar ve son kare bilgisi
    @Volatile private var lowLightEnabled = true
    @Volatile private var lastFrameInfo = FrameInfo(0f, false, 0)

    // ---- Faz 9: CNN göz modeli ----
    // Kareler (iyileştirme öncesi) zaman damgasıyla saklanır; landmark'lar gelince göz buradan kırpılır
    private val frameStore = FrameStore()
    // LiteRT yorumlayıcısı (özellikle GPU delegate) tek thread'de oluşturulup kullanılmalı
    private val cnnExecutor: ExecutorService = Executors.newSingleThreadExecutor()
    @Volatile private var eyeClassifier: EyeStateClassifier? = null
    // Etiketleme modu: "Gözlerim kapalı" butonu basılıyken true → CSV ground_truth = 1
    @Volatile private var groundTruthClosed = false

    init {
        // Model, kareleri işleyecek aynı thread'de yüklenir (GPU delegate gereksinimi)
        analysisExecutor.execute {
            helper = FaceLandmarkerHelper(
                context = getApplication(),
                onResult = ::onFaceResult,
                onError = { msg -> _uiState.update { it.copy(error = msg) } },
            ).also { h ->
                _uiState.update {
                    it.copy(delegate = h.activeDelegate, fault = if (h.isReady) it.fault else MonitorFault.MODEL)
                }
            }
        }

        // CNN göz modeli kendi thread'inde yüklenir; yüklenemezse uygulama EAR ile çalışır
        cnnExecutor.execute {
            eyeClassifier = EyeStateClassifier.create(getApplication())
            _uiState.update { it.copy(cnnAccelerator = eyeClassifier?.acceleratorName ?: "yok") }
        }

        // Ayarlar değiştikçe (Ayarlar ekranı) eşikleri ve uyarı seçeneklerini uygula
        viewModelScope.launch {
            // Önceki kullanımdan açık kalmış simülasyon gerçek sürüşe taşınmasın
            settingsRepository.update { it.withoutSimulations() }
            settingsRepository.settings.collect { applySettings(it) }
        }
    }

    /** CameraX'e verilecek analizör: her kareyi MediaPipe'a yollar */
    val frameAnalyzer = FrameAnalyzer(
        isLowLightEnabled = { lowLightEnabled },
        frameStore = frameStore,
    ) { bitmap, frameTimeMs, info ->
        lastFrameInfo = info
        helper?.detectAsync(bitmap, frameTimeMs)
    }

    private fun applySettings(newSettings: AppSettings) = synchronized(lock) {
        val thresholdsChanged = newSettings.toDetectionConfig(calibration) != settings.toDetectionConfig(calibration)
        settings = newSettings
        lowLightEnabled = newSettings.lowLightEnhancement
        alertManager.soundEnabled = newSettings.soundEnabled
        alertManager.vibrationEnabled = newSettings.vibrationEnabled
        alertManager.voiceEnabled = newSettings.voiceEnabled
        if (thresholdsChanged) engine.config = newSettings.toDetectionConfig(calibration)
        _uiState.update {
            it.copy(
                showOverlay = newSettings.showOverlay,
                debugMode = newSettings.debugMode,
                eyeMethod = newSettings.eyeStateMethod,
                earThreshold = engine.config.earThreshold,
                distractionMs = engine.config.distractionMs,
                microSleepMs = engine.config.microSleepMs,
                marThreshold = engine.config.marThreshold,
                perclosThreshold = engine.config.perclosThreshold,
            )
        }
    }

    // ---------------------------------------------------------------------
    // Kare işleme (MediaPipe sonuç thread'i)
    // ---------------------------------------------------------------------

    private fun onFaceResult(frame: FaceFrame) {
        val metrics = if (frame.hasFace) {
            val points = frame.landmarks.map {
                Point2.fromNormalized(it.x(), it.y(), frame.imageWidth, frame.imageHeight)
            }
            metricsCalculator.update(points, frame.transformMatrix)
        } else {
            metricsCalculator.reset() // yüz kaybolunca eski değerler yeni yüzü etkilemesin
            null
        }

        measureFps()

        // ---- Faz 9: CNN göz modeli (yüz varsa, her modda: debug görüntüsü kalibrasyonda da görünsün) ----
        val cnnRun = if (frame.hasFace) runEyeCnn(frame) else null
        val cnn = cnnRun?.result

        synchronized(lock) {
            // Üç yöntemin kararı (her zaman hesaplanır, CSV'ye üçü de yazılır):
            //  - motor için yumuşatılmış EAR, kırpma süresi için ham EAR (Faz 7 ile aynı mantık)
            val cnnThreshold = eyeClassifier?.threshold ?: 0.5f
            val decisions = metrics?.let {
                EyeStateFusion.decide(it.ear, engine.config.earThreshold, cnn?.closedProb, cnnThreshold)
            }
            val rawDecisions = metrics?.let {
                EyeStateFusion.decide(it.rawEar, engine.config.earThreshold, cnn?.closedProb, cnnThreshold)
            }
            val method = settings.eyeStateMethod
            _uiState.update {
                it.copy(
                    cnn = cnn,
                    eyeDecisions = decisions,
                    eyeCrops = if (settings.debugMode) cnnRun?.crops else null,
                )
            }
            when (mode) {
                MonitorMode.CALIBRATING -> processCalibration(frame.timestampMs, metrics)
                MonitorMode.MONITORING -> {
                    watchdog.onFrame(SystemClock.uptimeMillis())
                    // ---- Hız (Faz 8): simülasyon açıksa elle verilen hız, değilse GPS ----
                    val speed = if (settings.simulateSpeed) {
                        SpeedReading(settings.simulatedSpeedKmh, SpeedSource.SIMULATED)
                    } else {
                        speedProvider.current(frame.timestampMs)
                    }
                    val speedRules = SpeedPolicy.rulesFor(speed.kmh)

                    val output = engine.update(
                        frame.timestampMs, metrics, speedRules,
                        eyesClosed = decisions?.closed(method), // seçili yöntem: EAR / CNN / hibrit
                    )
                    // Kritik alarm: gözler kapalı olduğu sürece kesintisiz. Diğer uyarılardan ÖNCE
                    // ayarlanır ki aynı karedeki daha önemsiz bir bip alarmı bölmesin.
                    val alarmOn = alarmLatch.update(
                        frame.timestampMs,
                        critical = AlertType.MICROSLEEP in output.status.activeConditions,
                        // Arka plana geçerken yolda kalan son kare alarmı yeniden açmasın: sonraki kare
                        // gelmeyeceği için onu kapatacak kimse olmazdı
                        audible = speedRules.microsleepAudible && !watchdog.isPaused,
                    )
                    alertManager.setCriticalAlarm(alarmOn, louder = speedRules.louderAlarm)
                    if (output.newAlerts.isNotEmpty()) {
                        alertManager.onAlerts(output.newAlerts)
                        sessionRepository.recordAlerts(output.newAlerts)
                        val newCritical = output.newAlerts.count { it.type.level == AlertLevel.CRITICAL }
                        if (newCritical > 0) {
                            _uiState.update { it.copy(criticalAlertCount = it.criticalAlertCount + newCritical) }
                        }
                    }
                    // Kritik uyarı sürerken (ve bittikten sonraki 2 sn) katmandaki küçük kamera görüntüsü
                    if (output.status.level == AlertLevel.CRITICAL) lastCriticalFrameMs = frame.timestampMs
                    val lastCritical = lastCriticalFrameMs
                    val thumb = if (lastCritical != null && frame.timestampMs - lastCritical <= CRITICAL_THUMB_LINGER_MS) {
                        frameStore.withFrame(frame.timestampMs) { pixels, w, h -> thumbnail(pixels, w, h) }
                    } else {
                        null
                    }

                    // ---- Yorgunluk skoru (Faz 7) ----
                    // Kırpma süresi için yumuşatılmamış EAR kullanılır (bkz. FaceMetrics.rawEar)
                    val fatigue = fatigueCalculator.update(
                        timestampMs = frame.timestampMs,
                        eyesClosed = rawDecisions?.closed(method),
                        perclos = output.status.perclos,
                        // Araç dururken esneme uyarılmaz ama skora yine sayılır ("kaydedilir")
                        yawnActive = AlertType.YAWN in output.status.detectedConditions,
                        distractionActive = AlertType.DISTRACTION in output.status.activeConditions,
                        overrideScore = if (settings.simulateFatigue) settings.simulatedFatigueScore else null,
                    )
                    fatigue.announcement?.let { alertManager.announceFatigue(it) }
                    val lastSave = lastScoreSaveMs
                    if (lastSave == null || frame.timestampMs - lastSave >= FatigueScoreConstants.SAVE_INTERVAL_MS) {
                        sessionRepository.recordScore(fatigue.score)
                        lastScoreSaveMs = frame.timestampMs
                    }

                    val info = lastFrameInfo
                    csvLogger?.log(
                        frame.timestampMs, metrics, output.status, lastFps, frame.processingTimeMs,
                        info.brightness, info.enhanced, fatigue.score,
                        speed.kmh, speed.source.csvName,
                        method.name, decisions, cnn?.inferenceMs, groundTruthClosed,
                    )
                    _uiState.update {
                        it.copy(
                            status = output.status, fatigue = fatigue, speed = speed, speedRules = speedRules,
                            criticalThumb = thumb, criticalAcknowledged = alarmLatch.isAcknowledged,
                        )
                    }
                }
                MonitorMode.STOPPED -> Unit
            }
        }

        _uiState.update { state ->
            state.copy(
                face = frame,
                metrics = metrics,
                processingTimeMs = frame.processingTimeMs,
                fps = lastFps,
                brightness = lastFrameInfo.brightness,
                lowLightActive = lastFrameInfo.enhanced,
                preprocessMs = lastFrameInfo.preprocessMs,
            )
        }
    }

    /** CNN çalıştırmasının sonucu + debug için modele giren göz görüntüleri */
    private class CnnRun(val result: CnnEyeResult, val crops: Pair<Bitmap, Bitmap>?)

    /**
     * Bu karenin iki gözünü kırpar, ön işler ve CNN'e verir.
     * Kırpma, landmark'larla AYNI zaman damgalı kareden yapılır (FrameStore).
     */
    private fun runEyeCnn(frame: FaceFrame): CnnRun? {
        val classifier = eyeClassifier ?: return null
        val inputs = frameStore.withFrame(frame.timestampMs) { pixels, w, h ->
            fun eyeInput(indices: IntArray): FloatArray? {
                // Landmark'lar aynalı karede; aynalanmamış görüntünün koordinatlarına çevir
                val points = indices.map { i ->
                    val lm = frame.landmarks[i]
                    EyePreprocessing.toUnmirroredPixel(lm.x(), lm.y(), w, h, sourceMirrored = true)
                }
                val box = EyePreprocessing.eyeBox(points, w, h) ?: return null
                return EyePreprocessing.preprocess(pixels, w, box, sourceMirrored = true)
            }
            val left = eyeInput(EyePreprocessing.LEFT_EYE_BOX)
            val right = eyeInput(EyePreprocessing.RIGHT_EYE_BOX)
            if (left != null && right != null) left to right else null
        } ?: return null

        val result = try {
            cnnExecutor.submit<CnnEyeResult> { classifier.classify(inputs.first, inputs.second) }
                .get(CNN_TIMEOUT_MS, TimeUnit.MILLISECONDS)
        } catch (e: Exception) {
            return null // zaman aşımı / hata: bu karede CNN yok, EAR'a düşülür
        }
        val crops = if (settings.debugMode) inputs.first.toGrayBitmap() to inputs.second.toGrayBitmap() else null
        return CnnRun(result, crops)
    }

    /** Modelin gördüğü 64×64 girdiyi (0..1) ekranda gösterilecek gri bitmap'e çevirir */
    private fun FloatArray.toGrayBitmap(): Bitmap {
        val size = EyePreprocessing.INPUT_SIZE
        val colors = IntArray(size * size) { i ->
            val v = (this[i] * 255f).toInt().coerceIn(0, 255)
            (0xFF shl 24) or (v shl 16) or (v shl 8) or v
        }
        return Bitmap.createBitmap(colors, size, size, Bitmap.Config.ARGB_8888)
    }

    /**
     * Kritik katman için küçük kamera görüntüsü: analiz karesinden (zaten aynalı, önizlemeyle aynı
     * görünüm) her 4. pikseli alarak ~120×160 bir bitmap üretir. Kamera aynı anda tek önizlemeye
     * bağlanabildiği için ikinci bir önizleme açmak yerine bu yol kullanılır; maliyeti çok düşük.
     */
    private fun thumbnail(pixels: IntArray, w: Int, h: Int): Bitmap {
        val step = 4
        val tw = w / step
        val th = h / step
        val out = IntArray(tw * th) { i -> pixels[(i / tw) * step * w + (i % tw) * step] }
        return Bitmap.createBitmap(out, tw, th, Bitmap.Config.ARGB_8888)
    }

    /**
     * "Uyanığım" butonu: çalan alarmı ve sesli uyarıyı susturur, katmanı kapatır. Gözler 5 sn
     * sonra hâlâ kapalıysa alarm ve katman yeniden açılır (bkz. CriticalAlarmLatch).
     */
    fun acknowledgeCriticalAlert() = synchronized(lock) {
        alarmLatch.acknowledge(SystemClock.uptimeMillis())
        alertManager.stop()
        _uiState.update { it.copy(criticalAcknowledged = alarmLatch.isAcknowledged) }
    }

    /** Etiketleme modu: "Gözlerim kapalı" butonu basılı / bırakıldı */
    fun setGroundTruthClosed(closed: Boolean) {
        groundTruthClosed = closed
        _uiState.update { it.copy(groundTruthClosed = closed) }
    }

    private fun measureFps() {
        fpsFrameCount++
        val now = SystemClock.uptimeMillis()
        val elapsed = now - fpsWindowStartMs
        if (elapsed < 1000) return
        lastFps = fpsFrameCount * 1000f / elapsed
        fpsFrameCount = 0
        fpsWindowStartMs = now
    }

    /**
     * Kalibrasyon zamanlaması (kare zaman damgalarıyla):
     *   0–3 sn : geri sayım (kullanıcı pozisyon alır, ölçüm yok)
     *   3–8 sn : ölçüm (yüz görülen her karenin metrikleri toplanır)
     *   8. sn  : sonuç hesaplanır → başarılıysa izleme otomatik başlar
     */
    private fun processCalibration(t: Long, metrics: FaceMetrics?) {
        if (calibrationFailed) return
        val start = calibrationStartMs ?: t.also { calibrationStartMs = it }
        val elapsed = t - start

        when {
            elapsed < COUNTDOWN_MS -> {
                val secondsLeft = ceil((COUNTDOWN_MS - elapsed) / 1000.0).toInt()
                _uiState.update { it.copy(calibrationStep = CalibrationStep.Countdown(secondsLeft)) }
            }
            elapsed < COUNTDOWN_MS + MEASURE_MS -> {
                metrics?.let { calibrationSamples += it }
                val progress = (elapsed - COUNTDOWN_MS).toFloat() / MEASURE_MS
                _uiState.update { it.copy(calibrationStep = CalibrationStep.Measuring(progress)) }
            }
            else -> when (val outcome = Calibrator.compute(calibrationSamples, settings.earCalibrationFactor)) {
                is CalibrationOutcome.Success -> {
                    Log.i("Calibration", "Başarılı: ${outcome.result}")
                    finishCalibration(outcome.result)
                }
                is CalibrationOutcome.Failure -> {
                    calibrationFailed = true
                    _uiState.update { it.copy(calibrationStep = CalibrationStep.Failed(outcome.reason)) }
                }
            }
        }
    }

    /** İzlemeyi başlatır ve yeni bir sürüş oturumu açar (lock içinde çağrılmalı) */
    private fun beginMonitoring(newCalibration: CalibrationResult?) {
        calibration = newCalibration
        engine.config = settings.toDetectionConfig(newCalibration) // motoru da sıfırlar
        // Yeni oturum = yeni sürüş: skor ve "kesintisiz sürüş süresi" sıfırdan başlar (mola verildi)
        fatigueCalculator = FatigueScoreCalculator()
        lastScoreSaveMs = null
        mode = MonitorMode.MONITORING

        sessionRepository.startSession(engine.config.earThreshold, calibrated = newCalibration != null)
        speedProvider.start() // konum izni yoksa hiçbir şey yapmaz
        csvLogger = if (settings.debugMode) MetricsCsvLogger.create(getApplication()) else null
        alarmLatch.reset()
        startWatchdog()

        _uiState.update {
            it.copy(
                mode = mode,
                calibrationStep = null,
                calibration = newCalibration,
                drivingStartedAt = SystemClock.elapsedRealtime(),
                criticalAlertCount = 0,
                criticalThumb = null,
                criticalAcknowledged = false,
                earThreshold = engine.config.earThreshold,
                distractionMs = engine.config.distractionMs,
                microSleepMs = engine.config.microSleepMs,
                marThreshold = engine.config.marThreshold,
                perclosThreshold = engine.config.perclosThreshold,
                status = null,
                fatigue = null,
                csvRecording = csvLogger != null,
            )
        }
    }

    // ---------------------------------------------------------------------
    // İzleme gerçekten çalışıyor mu? (bekçi + arka plan)
    // ---------------------------------------------------------------------

    /**
     * Saniyede bir kare gelip gelmediğini kontrol eder. Karelerin gelmesine bağlı olmadığı için
     * (ayrı bir zamanlayıcı) kamera tamamen dursa bile çalışır. (lock içinde çağrılmalı)
     */
    private fun startWatchdog() {
        watchdog.start(SystemClock.uptimeMillis())
        watchdogJob?.cancel()
        watchdogJob = viewModelScope.launch {
            while (true) {
                delay(WATCHDOG_INTERVAL_MS)
                synchronized(lock) { checkFrames() }
            }
        }
    }

    private fun checkFrames() {
        if (mode != MonitorMode.MONITORING) return
        when (watchdog.check(SystemClock.uptimeMillis())) {
            FrameWatchdog.Event.STALLED -> {
                // Görüntü yokken gözlerin durumu bilinmiyor: çalan alarm sonsuza kadar sürmesin
                alarmLatch.reset()
                alertManager.stop()
                alertManager.announceSystem(MSG_NO_FRAMES, problem = true)
                // Son durum ("Dikkatli") ekranda donup kalmasın
                _uiState.update {
                    it.copy(
                        fault = it.fault ?: MonitorFault.NO_FRAMES,
                        status = null, face = null, metrics = null, eyeDecisions = null, criticalThumb = null,
                    )
                }
            }
            FrameWatchdog.Event.RECOVERED -> {
                alertManager.announceSystem(MSG_RESUMED, problem = false)
                _uiState.update { it.copy(fault = null) }
            }
            null -> Unit
        }
    }

    /**
     * Uygulama ekrandan gitti (navigasyon açıldı, telefon geldi, ekran kapandı). Android arka
     * planda kamerayı kapatır, yani sürücü İZLENMİYOR: bunu sesli olarak bildir.
     */
    fun onAppBackgrounded() = synchronized(lock) {
        if (mode != MonitorMode.MONITORING) return@synchronized
        watchdog.pause()
        alarmLatch.reset()
        alertManager.stop() // ekranda olmayan bir alarm çalmaya devam etmesin
        speedProvider.stop()
        alertManager.announceSystem(MSG_BACKGROUND, problem = true)
    }

    /** Uygulama geri geldi: kamera kendiliğinden açılır; karar motoru sayaçları baştan başlatır */
    fun onAppForegrounded() = synchronized(lock) {
        if (mode != MonitorMode.MONITORING || !watchdog.isPaused) return@synchronized
        alertManager.stop() // "izleme durdu" cümlesi hâlâ okunuyorsa kes
        speedProvider.start()
        // "Devam ediyor" demek için ilk karenin gerçekten gelmesi beklenir (RECOVERED)
        watchdog.resume(SystemClock.uptimeMillis())
    }

    /** Kamera bağlandı / bağlanamadı (CameraPreview'dan) */
    fun onCameraReady(ready: Boolean) = _uiState.update {
        when {
            !ready -> it.copy(fault = it.fault ?: MonitorFault.CAMERA)
            it.fault == MonitorFault.CAMERA -> it.copy(fault = null)
            else -> it
        }
    }

    /** Açık oturumu kapatır (lock içinde çağrılmalı) */
    private fun endSessionIfMonitoring() {
        if (mode != MonitorMode.MONITORING) return
        watchdogJob?.cancel()
        watchdogJob = null
        alertManager.stop()
        speedProvider.stop() // izleme yokken GPS'i kapat (pil)
        val path = csvLogger?.let { it.close(); it.file.absolutePath }
        csvLogger = null
        sessionRepository.finishSession(path)
        _uiState.update {
            it.copy(csvRecording = false, fault = it.fault.takeIf { f -> f != MonitorFault.NO_FRAMES })
        }
    }

    // ---------------------------------------------------------------------
    // Kullanıcı eylemleri (ana thread)
    // ---------------------------------------------------------------------

    /** Kalibrasyonu (yeniden) başlatır */
    /** Kalibrasyon sürerken araya bir izin penceresi girdiyse ölçümü baştan al */
    fun restartCalibrationIfInProgress() {
        if (synchronized(lock) { mode == MonitorMode.CALIBRATING }) startCalibration()
    }

    fun startCalibration() = synchronized(lock) {
        endSessionIfMonitoring()
        mode = MonitorMode.CALIBRATING
        calibrationStartMs = null
        calibrationFailed = false
        calibrationSamples.clear()
        _uiState.update {
            it.copy(
                mode = mode, calibrationStep = CalibrationStep.Countdown(3), status = null, fatigue = null,
                drivingStartedAt = null,
            )
        }
    }

    /** Kalibrasyonu atla: varsayılan eşik (ayarlardaki EAR eşiği, açı referansı 0°) */
    fun skipCalibration() = synchronized(lock) {
        finishCalibration(newCalibration = null)
    }

    /**
     * Kalibrasyon bitti (ya da atlandı): sonucu sakla, eşikleri güncelle ve beklemeye dön.
     * İzleme kullanıcı "Başlat"a basınca başlar. (lock içinde çağrılmalı)
     */
    private fun finishCalibration(newCalibration: CalibrationResult?) {
        calibration = newCalibration
        engine.config = settings.toDetectionConfig(newCalibration)
        mode = MonitorMode.STOPPED
        _uiState.update {
            it.copy(
                mode = mode,
                calibrationStep = null,
                calibration = newCalibration,
                earThreshold = engine.config.earThreshold,
                distractionMs = engine.config.distractionMs,
                microSleepMs = engine.config.microSleepMs,
                marThreshold = engine.config.marThreshold,
                perclosThreshold = engine.config.perclosThreshold,
            )
        }
    }

    /** "Başlat": son kalibrasyonla yeni oturum */
    fun startMonitoring() = synchronized(lock) {
        if (mode == MonitorMode.STOPPED) beginMonitoring(calibration)
    }

    fun stopMonitoring() = synchronized(lock) {
        endSessionIfMonitoring()
        mode = MonitorMode.STOPPED
        _uiState.update {
            it.copy(mode = mode, status = null, fatigue = null, speed = SpeedReading.NONE, drivingStartedAt = null)
        }
    }

    fun toggleOverlay() {
        viewModelScope.launch {
            settingsRepository.update { it.copy(showOverlay = !it.showOverlay) }
        }
    }

    /** Konum izni sonucu (ekrandan). İzin izleme sırasında verildiyse GPS hemen başlar. */
    fun onLocationPermissionResult() = synchronized(lock) {
        val granted = speedProvider.hasPermission()
        _uiState.update { it.copy(locationPermission = granted) }
        if (granted && mode == MonitorMode.MONITORING) speedProvider.start()
    }

    override fun onCleared() {
        synchronized(lock) { endSessionIfMonitoring() }
        alertManager.release()
        // Modeli de aynı thread'de kapat, sonra thread'i sonlandır
        analysisExecutor.execute {
            helper?.close()
            helper = null
        }
        analysisExecutor.shutdown()
        cnnExecutor.execute {
            eyeClassifier?.close()
            eyeClassifier = null
        }
        cnnExecutor.shutdown()
    }

    companion object {
        private const val COUNTDOWN_MS = 3_000L
        private const val MEASURE_MS = 5_000L
        private const val CNN_TIMEOUT_MS = 200L
        private const val CRITICAL_THUMB_LINGER_MS = 2_000L
        private const val WATCHDOG_INTERVAL_MS = 1_000L

        // Sesli cümleler (AlertManager'daki diğer cümleler gibi kodda)
        private const val MSG_NO_FRAMES = "Dikkat! Kamera görüntüsü alınamıyor. Şu anda izlenmiyorsunuz."
        private const val MSG_BACKGROUND = "İzleme durdu. Uygulama ekranda değilken sizi izleyemez."
        private const val MSG_RESUMED = "İzleme devam ediyor."
    }
}
