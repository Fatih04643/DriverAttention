package com.example.driverattention.analysis

import kotlin.math.abs

/** Sürücünün o anki durumu (ekranda gösterilir) */
data class DriverStatus(
    val level: AlertLevel,
    val activeConditions: Set<AlertType>, // uyarı verilen (ekranda gösterilen) koşullar
    val perclos: Float,
    val eyesClosedMs: Long,
    val recentYawnCount: Int,
    // Tespit edilen TÜM koşullar. Araç dururken bazı koşullar tespit edilir ama uyarılmaz
    // (Faz 8); bunlar burada kalır → CSV'ye ve yorgunluk skoruna yine girer.
    val detectedConditions: Set<AlertType> = activeConditions,
    val speedBand: SpeedBand = SpeedBand.UNKNOWN,
)

/** Her kare için motorun çıktısı: anlık durum + bu karede yeni tetiklenen uyarılar */
data class EngineOutput(
    val status: DriverStatus,
    val newAlerts: List<AlertEvent>,
)

/**
 * Karar motoru: her karenin (yumuşatılmış) metriklerine bakarak sürücü durumuna karar verir.
 *
 * Temel fikir "süre koşulu": tek bir karede gözün kapalı görünmesi göz kırpmadır, tehlike
 * değildir. Bu yüzden her koşul için "ne zamandan beri sürüyor?" zaman damgası tutulur ve
 * koşul belirlenen süreyi aştığında uyarı verilir:
 *   - Mikro uyku      : EAR < eşik, ≥ 1.5 sn kesintisiz            → KRİTİK
 *                       (esneme sırasındaki göz kapanması sayılmaz;
 *                       gözler kapalıyken yüz kaybolursa süre devam eder)
 *   - Yorgunluk       : PERCLOS ≥ %15 (60 sn pencere)              → UYARI
 *   - Esneme          : MAR > 0.6, ≥ 1 sn; 5 dk'da ≥ 3 → yorgunluk → UYARI
 *   - Dikkat dağınıklığı: |yaw| > 30° veya pitch < -20°, ≥ 2 sn    → UYARI
 *                       (baş yana dönükken yüz kaybolursa süre devam eder)
 *   - Yüz yok         : ≥ 3 sn                                     → BİLGİ
 *
 * Hıza duyarlılık (Faz 8): [update]'e verilen [SpeedRules] dikkat dağınıklığı süresini
 * değiştirir ve araç dururken bazı uyarıları susturur. Koşullar yine TESPİT edilir; sadece
 * uyarıya dönüşmez. Hız bilinmiyorsa (SpeedRules.UNKNOWN) davranış Faz 4 ile aynıdır.
 *
 * Aynı uyarının art arda çalmasını önlemek için her uyarı türünün son çalma zamanı tutulur
 * (cooldown). Zaman, kameranın kare zaman damgasından gelir; böylece sınıf saf Kotlin'dir ve
 * birim testlerinde sahte zamanla test edilebilir.
 */
class DriverStateEngine(config: DetectionConfig = DetectionConfig()) {

    var config: DetectionConfig = config
        set(value) {
            field = value
            reset()
        }

    private var perclosTracker = PerclosTracker(config.perclosWindowMs)

    // "Ne zamandan beri?" zaman damgaları (null = koşul şu an yok)
    private var eyesClosedSince: Long? = null
    private var mouthOpenSince: Long? = null
    private var distractedSince: Long? = null
    private var noFaceSince: Long? = null
    private var turnedAtLastFace = false // yüzün görüldüğü son karede baş yana/aşağı dönük müydü?
    private var closedMsAtLastFace = 0L  // yüzün görüldüğü son karede gözler ne zamandır kapalıydı?
    private var lastUpdateMs: Long? = null

    private var currentYawnCounted = false     // aynı esneme iki kez sayılmasın
    private val yawnTimes = ArrayDeque<Long>() // son 5 dk'daki esnemeler
    private val lastAlertAt = mutableMapOf<AlertType, Long>()

    /**
     * @param timestampMs Karenin zamanı (ms)
     * @param metrics     Yüz metrikleri; yüz bulunamadıysa null
     * @param speedRules  Araç hızına göre kurallar (bkz. SpeedPolicy)
     * @param eyesClosed  Seçili yöntemin (EAR / CNN / hibrit, Faz 9) göz kapalı kararı;
     *                    null ise EAR < eşik kullanılır (Faz 4 davranışı)
     */
    fun update(
        timestampMs: Long,
        metrics: FaceMetrics?,
        speedRules: SpeedRules = SpeedRules.UNKNOWN,
        eyesClosed: Boolean? = null,
    ): EngineOutput {
        val t = timestampMs
        val active = mutableSetOf<AlertType>()
        var eyesClosedMs = 0L

        // Kare akışı kesildiyse (uygulama arka plandaydı, kamera durdu) aradaki süreyi bilmiyoruz.
        // Sayaçlar sürseydi geri dönüşteki tek bir kırpma "60 sn'dir kapalı" sanılıp alarm çalardı.
        val previous = lastUpdateMs
        if (previous != null && t - previous > config.frameGapResetMs) resetTimers()
        lastUpdateMs = t

        // Pencere dışına çıkmış eski esnemeleri at
        while (yawnTimes.isNotEmpty() && t - yawnTimes.first() > config.yawnCountWindowMs) {
            yawnTimes.removeFirst()
        }

        if (metrics == null) {
            // ---- Yüz yok ----
            if (noFaceSince == null) noFaceSince = t
            val lostMs = t - noFaceSince!!

            // Yüz neden kayboldu? Baş çok yana dönünce (~60°) MediaPipe yüzü göremez. Son görülen
            // karede baş zaten dönükse sürücü hâlâ yola bakmıyordur: dikkat dağınıklığı süresi
            // SIFIRLANMAZ, saymaya devam eder. (Sıfırlansaydı en tehlikeli bakış uyarısız kalırdı.)
            val turnedAway = turnedAtLastFace && lostMs <= config.faceLostTurnedMaxMs
            if (turnedAway) {
                if (distractedSince == null) distractedSince = t
                val requiredMs = speedRules.distractionMs ?: config.distractionMs
                if (t - distractedSince!! >= requiredMs) active += AlertType.DISTRACTION
            } else {
                distractedSince = null
            }

            // Gözler kapalıyken yüz kaybolduysa en tehlikeli durum olabilir: sürücü uyudu ve başı
            // düştü. Süre SIFIRLANMAZ, saymaya devam eder ve mikro uyku alarmı çalar.
            // Kısa kopmada (titreme) süre her durumda korunur; uzun kayıpta ise yalnızca gözler
            // kırpmadan uzun süredir kapalıysa (baş çevirirken kırpmak uyku değildir).
            val closedStart = eyesClosedSince
            val maybeAsleep = closedStart != null && (
                lostMs <= config.faceLostBridgeMs ||
                    (closedMsAtLastFace >= config.faceLostEyesClosedMinMs && lostMs <= config.faceLostAsleepMaxMs)
                )
            if (closedStart != null && maybeAsleep) {
                eyesClosedMs = t - closedStart
                if (eyesClosedMs >= config.microSleepMs) active += AlertType.MICROSLEEP
            } else {
                eyesClosedSince = null
            }

            // Nedenini bildiğimiz kayıpta "yola bakın" / "uyanın" yeterli; ayrıca "yüz yok" denmez.
            // Araç dururken dikkat uyarısı kapalı olduğundan "yüz yok" bilgisi korunur.
            val coveredByDistraction = turnedAway && speedRules.distractionAlerts
            val reasonKnown = coveredByDistraction || AlertType.MICROSLEEP in active
            if (lostMs >= config.noFaceMs && !reasonKnown) active += AlertType.NO_FACE

            // Yüz yokken ağız süresi anlamsız: sıfırla
            mouthOpenSince = null
            currentYawnCounted = false
        } else {
            noFaceSince = null

            // ---- 1) Mikro uyku: gözler kesintisiz kapalı mı? ----
            val eyesClosedNow = eyesClosed ?: (metrics.ear < config.earThreshold)
            perclosTracker.add(t, eyesClosedNow)

            // Esneme sırasında gözlerin kapanması bir refleks; mikro uyku değildir.
            // Ağız esneme eşiğinin üzerinde açıkken (en fazla ~6 sn) mikro uyku sayacı çalışmaz.
            // Ağız kapanınca sayaç SIFIRDAN başlar: gözler esnemeden sonra da 1,5 sn kapalı
            // kalırsa mikro uyku yine verilir.
            val mouthOpenStart = mouthOpenSince ?: t
            val yawningNow = metrics.mar > config.marThreshold &&
                t - mouthOpenStart <= config.yawnMicrosleepSuppressMaxMs

            if (eyesClosedNow && !yawningNow) {
                if (eyesClosedSince == null) eyesClosedSince = t
                eyesClosedMs = t - eyesClosedSince!!
                if (eyesClosedMs >= config.microSleepMs) active += AlertType.MICROSLEEP
            } else {
                eyesClosedSince = null // göz açıldı (ya da esneniyor): sayaç baştan başlar
            }
            closedMsAtLastFace = eyesClosedMs // yüz bir sonraki karede kaybolursa kullanılacak

            // ---- 2) PERCLOS: son 60 sn'de kapalı kare oranı ----
            if (perclosTracker.coveredMs >= config.perclosMinCoverageMs &&
                perclosTracker.perclos >= config.perclosThreshold
            ) {
                active += AlertType.FATIGUE_PERCLOS
            }

            // ---- 3) Esneme: ağız yeterince uzun süre açık mı? ----
            if (metrics.mar > config.marThreshold) {
                if (mouthOpenSince == null) mouthOpenSince = t
                if (!currentYawnCounted && t - mouthOpenSince!! >= config.yawnMinMs) {
                    currentYawnCounted = true
                    yawnTimes.addLast(t)
                }
                if (currentYawnCounted) active += AlertType.YAWN
            } else {
                mouthOpenSince = null
                currentYawnCounted = false
            }

            // ---- 4) Dikkat dağınıklığı: baş yoldan başka yöne mi dönük? ----
            // Açılar kalibrasyonda ölçülen düz bakış açısına göre (fark olarak) değerlendirilir
            val pose = metrics.headPose
            val lookingAway = pose != null && (
                abs(pose.yaw - config.baselineYawDeg) > config.yawLimitDeg ||
                    pose.pitch - config.baselinePitchDeg < config.pitchDownLimitDeg
                )
            if (lookingAway) {
                if (distractedSince == null) distractedSince = t
                // Hız biliniyorsa süre hıza göre (yüksek hızda daha kısa), yoksa ayarlardaki değer
                val requiredMs = speedRules.distractionMs ?: config.distractionMs
                if (t - distractedSince!! >= requiredMs) active += AlertType.DISTRACTION
            } else {
                distractedSince = null
            }
            // Yüz bir sonraki karede kaybolursa kullanılacak
            turnedAtLastFace = lookingAway ||
                (pose != null && abs(pose.yaw - config.baselineYawDeg) > config.faceLostTurnedYawDeg)
        }

        // ---- 5) Sık esneme → yorgunluk ----
        if (yawnTimes.size >= config.yawnsForFatigue) active += AlertType.FATIGUE_YAWNING

        // ---- Hız kuralları: hangi koşullar uyarıya dönüşür? ----
        val alertable = active.filterTo(mutableSetOf()) { type ->
            when (type) {
                AlertType.DISTRACTION -> speedRules.distractionAlerts
                AlertType.YAWN, AlertType.FATIGUE_YAWNING, AlertType.FATIGUE_PERCLOS -> speedRules.nonCriticalAlerts
                AlertType.MICROSLEEP, AlertType.NO_FACE -> true // mikro uyku dururken de en az görsel
            }
        }

        // ---- Uyarı tetikleme (cooldown kontrolü) ----
        val newAlerts = alertable
            .filter { type ->
                val last = lastAlertAt[type]
                last == null || t - last >= cooldownFor(type)
            }
            .toMutableList()
        newAlerts.forEach { lastAlertAt[it] = t }
        // Üçüncü esneme anında hem "esneme" hem "sık esneme" tetiklenirse sadece ikincisini çal.
        // YAWN'ın zamanı yukarıda yine de kaydedildi; böylece sonraki karede tekrar tetiklenmez.
        if (AlertType.FATIGUE_YAWNING in newAlerts) newAlerts.remove(AlertType.YAWN)

        val status = DriverStatus(
            level = alertable.maxOfOrNull { it.level } ?: AlertLevel.NONE,
            activeConditions = alertable,
            perclos = perclosTracker.perclos,
            eyesClosedMs = eyesClosedMs,
            recentYawnCount = yawnTimes.size,
            detectedConditions = active,
            speedBand = speedRules.band,
        )
        return EngineOutput(
            status = status,
            newAlerts = newAlerts
                .sortedByDescending { it.level } // en önemli uyarı önce
                .map { type ->
                    // Araç dururken mikro uyku: kaydedilir ve ekranda gösterilir ama ses/titreşim yok
                    val audible = !(type == AlertType.MICROSLEEP && !speedRules.microsleepAudible)
                    AlertEvent(type, t, audible)
                },
        )
    }

    private fun cooldownFor(type: AlertType): Long = when (type) {
        AlertType.FATIGUE_PERCLOS, AlertType.FATIGUE_YAWNING -> config.fatigueRepeatMs
        else -> config.cooldownMs
    }

    /** İzleme yeniden başlatıldığında tüm geçmişi temizler */
    fun reset() {
        resetTimers()
        lastUpdateMs = null
        yawnTimes.clear()
        lastAlertAt.clear()
    }

    /** Kesintisiz gözlem gerektiren ölçümleri baştan başlatır (esneme sayısı ve cooldown kalır) */
    private fun resetTimers() {
        perclosTracker = PerclosTracker(config.perclosWindowMs)
        eyesClosedSince = null
        closedMsAtLastFace = 0L
        mouthOpenSince = null
        distractedSince = null
        noFaceSince = null
        turnedAtLastFace = false
        currentYawnCounted = false
    }
}
