package com.example.driverattention.alert

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.speech.tts.TextToSpeech
import android.util.Log
import com.example.driverattention.analysis.AlertEvent
import com.example.driverattention.analysis.AlertLevel
import com.example.driverattention.analysis.AlertType
import com.example.driverattention.analysis.FatigueLevel
import java.util.Locale

/** Sesli (TextToSpeech) uyarı metni; null = sadece bip */
private fun AlertType.spokenMessage(): String? = when (this) {
    AlertType.MICROSLEEP, AlertType.DISTRACTION -> "Dikkat! Lütfen yola odaklanın."
    AlertType.FATIGUE_PERCLOS, AlertType.FATIGUE_YAWNING -> "Yorgun görünüyorsunuz, mola verin."
    AlertType.YAWN, AlertType.NO_FACE -> null
}

/**
 * Sesli ve titreşimli uyarıları yönetir. (Görsel uyarılar — kırmızı yanıp sönme, turuncu
 * banner — Compose arayüzünde DriverStatus'a göre çizilir.)
 *
 *  - KRİTİK : yüksek sesli alarm tonu + güçlü titreşim + Türkçe sesli uyarı; gözler açılana
 *             kadar KESİNTİSİZ sürer (bkz. [setCriticalAlarm])
 *  - UYARI  : kısa bip + kısa titreşim (+ yorgunluk/dikkat için sesli uyarı)
 *  - BİLGİ  : sadece ekranda gösterilir, ses yok
 *
 * Alarm sesi STREAM_ALARM kanalından çalınır: medya sesi kısık olsa bile duyulur.
 */
class AlertManager(context: Context) {

    // Faz 5'te Ayarlar ekranına bağlanacak
    @Volatile var soundEnabled = true
    @Volatile var vibrationEnabled = true
    @Volatile var voiceEnabled = true

    private val mainHandler = Handler(Looper.getMainLooper())
    // Kritik alarm döngüsünün adımları ayrı bir Handler'da: alarm bitince diğer mesajlara dokunmadan
    // sadece bunlar iptal edilebilsin
    private val alarmHandler = Handler(Looper.getMainLooper())
    @Volatile private var alarmOn = false
    @Volatile private var alarmLouder = false

    // İki ton üreteci (Faz 8): normal alarm %80, otoyol hızında (> 100 km/sa) %100 ve daha uzun.
    // Sistemin alarm ses ayarına dokunmuyoruz; fark ton üretecinin kendi seviyesinden gelir.
    private val toneGenerator: ToneGenerator? = createTone(NORMAL_TONE_VOLUME)
    private val loudToneGenerator: ToneGenerator? = createTone(ToneGenerator.MAX_VOLUME)

    private fun createTone(volume: Int): ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_ALARM, volume)
    } catch (e: RuntimeException) {
        Log.w(TAG, "ToneGenerator oluşturulamadı", e)
        null
    }

    private val audioManager = context.getSystemService(Context.AUDIO_SERVICE) as? AudioManager

    private val vibrator: Vibrator? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            (context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager)?.defaultVibrator
        } else {
            @Suppress("DEPRECATION")
            context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
        }

    @Volatile private var ttsReady = false
    private lateinit var tts: TextToSpeech

    init {
        tts = TextToSpeech(context.applicationContext) { status ->
            if (status == TextToSpeech.SUCCESS) {
                val result = tts.setLanguage(Locale.forLanguageTag("tr-TR"))
                ttsReady = result != TextToSpeech.LANG_MISSING_DATA &&
                    result != TextToSpeech.LANG_NOT_SUPPORTED
                if (!ttsReady) Log.w(TAG, "Türkçe TTS dili yüklü değil, sesli uyarı kapalı")
                tts.setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_NAVIGATION_GUIDANCE)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
            } else {
                Log.w(TAG, "TextToSpeech başlatılamadı: $status")
            }
        }
    }

    /**
     * Karar motorunun bu karede tetiklediği uyarıları çalar. Aynı anda birden fazla uyarı
     * gelirse sesler üst üste binmesin diye sadece en önemlisi çalınır.
     */
    fun onAlerts(events: List<AlertEvent>) {
        // audible = false olanlar (araç dururken mikro uyku) sadece ekranda gösterilir
        val event = events.filter { it.audible }.maxByOrNull { it.type.level } ?: return
        when (event.type.level) {
            // Kritik alarm çalarken daha önemsiz bir bip onu bölmesin
            AlertLevel.WARNING -> if (!alarmOn) playWarning(event.type)
            AlertLevel.CRITICAL -> Unit // olaya değil duruma bağlı: setCriticalAlarm çalar
            AlertLevel.INFO, AlertLevel.NONE -> Unit // sadece görsel
        }
    }

    /**
     * Kritik alarmı açar/kapatır. Her karede çağrılabilir; sadece durum değişince iş yapar.
     * Ne zaman çalacağına CriticalAlarmLatch karar verir.
     *
     * Döngü (~6 sn, gözler açılana kadar tekrarlanır):
     *   ton (0.7 sn) → "Dikkat! Lütfen yola odaklanın." → 3 ton daha → başa dön
     * Sesli uyarı kapalıysa tonlar aralıksız sürer. Titreşim ayrıca kesintisiz tekrarlanır.
     *
     * @Synchronized: bu fonksiyon analiz iş parçacığından, döngü ise ana iş parçacığından çalışır.
     * Kilit olmasa alarm kapatılırken döngü yeni adımlar planlayabilir ve alarm hiç susmazdı.
     */
    @Synchronized
    fun setCriticalAlarm(on: Boolean, louder: Boolean = false) {
        alarmLouder = louder
        if (on == alarmOn) return
        alarmOn = on
        Log.i(TAG, if (on) "Kritik alarm başladı" else "Kritik alarm bitti")
        if (on) {
            alarmHandler.post { alarmCycle(first = true) }
            // 0.5 sn titreşim, 0.15 sn ara; 1. adımdan itibaren sonsuz tekrar
            vibrate(longArrayOf(0, 500, 150), intArrayOf(0, 255, 0), repeatFrom = 1)
        } else {
            // Gözler açıldı: yeni ton başlatma. Çalan kısa ton ve ilk cümle kendiliğinden biter;
            // böylece çok kısa süren bir alarmda da sürücü ne olduğunu duyar.
            alarmHandler.removeCallbacksAndMessages(null)
            vibrator?.cancel()
        }
    }

    @Synchronized
    private fun alarmCycle(first: Boolean) {
        if (!alarmOn) return
        val toneMs = if (alarmLouder) CRITICAL_TONE_LOUD_MS else CRITICAL_TONE_MS
        playAlarmTone(toneMs)
        // Cümle medya kanalından okunur; o ses sıfırsa yerinde 3 sn sessizlik olurdu → sadece ton
        val speechAudible = audioManager?.getStreamVolume(AudioManager.STREAM_MUSIC) != 0
        if (!voiceEnabled || !ttsReady || !speechAudible) {
            alarmHandler.postDelayed({ alarmCycle(first = false) }, toneMs + ALARM_TONE_GAP_MS)
            return
        }
        // Cümle, ton biter bitmez (üst üste binmesin diye kısa ara)
        val message = AlertType.MICROSLEEP.spokenMessage() ?: return
        val speakAt = toneMs + 100L
        (if (first) mainHandler else alarmHandler).postDelayed({ speak(message) }, speakAt)
        // Cümle bittikten sonra sessizlik olmasın: tonlarla devam, sonra başa dön
        val fillFrom = speakAt + SPEECH_SLOT_MS
        val period = CRITICAL_TONE_MS + ALARM_TONE_GAP_MS
        repeat(ALARM_FILL_TONES) { i ->
            alarmHandler.postDelayed({ playAlarmTone(CRITICAL_TONE_MS) }, fillFrom + i * period)
        }
        alarmHandler.postDelayed({ alarmCycle(first = false) }, fillFrom + ALARM_FILL_TONES * period)
    }

    @Synchronized
    private fun playAlarmTone(durationMs: Int) {
        if (!alarmOn || !soundEnabled) return
        val generator = if (alarmLouder) loudToneGenerator else toneGenerator
        generator?.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, durationMs)
    }

    private fun playWarning(type: AlertType) {
        if (soundEnabled) toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 300)
        vibrate(longArrayOf(0, 250), intArrayOf(0, 200))
        type.spokenMessage()?.let { msg -> mainHandler.postDelayed({ speak(msg) }, 400) }
    }

    /**
     * Yorgunluk skoru uyarısı (Faz 7). Ne zaman çağrılacağına FatigueScoreCalculator karar
     * verir (10 dk'da en fazla 1 kez, seviye yükselirse hemen).
     *  - TIRED (60–79)      : sesli öneri
     *  - VERY_TIRED (80–100): titreşim + sesli uyarı
     * Sesli uyarı kapalıysa sürücü fark etsin diye kısa bir bip çalınır.
     */
    fun announceFatigue(level: FatigueLevel) {
        val message = when (level) {
            FatigueLevel.TIRED -> "Yorgunluk belirtileri artıyor, mola vermeyi düşünün."
            FatigueLevel.VERY_TIRED -> "Lütfen en kısa sürede mola verin."
            else -> return
        }
        if (level == FatigueLevel.VERY_TIRED && !alarmOn) { // alarmın sürekli titreşimini kesmesin
            vibrate(longArrayOf(0, 400, 200, 400), intArrayOf(0, 255, 0, 255))
        }
        if (voiceEnabled && ttsReady) {
            // QUEUE_ADD: o an çalan kritik bir uyarıyı kesmesin, ardından söylensin
            mainHandler.post { tts.speak(message, TextToSpeech.QUEUE_ADD, null, "fatigue") }
        } else if (soundEnabled) {
            toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 300)
        }
    }

    /**
     * Sistemin kendi durumuyla ilgili bildirim (sürücüyle ilgili değil): "izleme durdu" gibi.
     * Sürücü ekrana bakmadığı için SESLİ olmalı; aksi hâlde izlendiğini sanmaya devam eder.
     * @param problem true ise önce bip + titreşim (izleme çalışmıyor), false ise sadece cümle
     */
    fun announceSystem(message: String, problem: Boolean) {
        Log.i(TAG, "Sistem bildirimi: $message")
        val canSpeak = voiceEnabled && ttsReady
        if (problem) vibrate(longArrayOf(0, 300, 150, 300), intArrayOf(0, 255, 0, 255))
        // Sesli uyarı kapalıysa ya da Türkçe ses yüklü değilse en azından bip duyulsun
        val beep = soundEnabled && (problem || !canSpeak)
        if (beep) toneGenerator?.startTone(ToneGenerator.TONE_PROP_BEEP2, 300)
        mainHandler.postDelayed({ speak(message) }, if (beep) 400L else 0L)
    }

    /** [repeatFrom]: -1 ise bir kez; değilse bu adımdan itibaren durdurulana kadar tekrarlar */
    private fun vibrate(timings: LongArray, amplitudes: IntArray, repeatFrom: Int = -1) {
        val v = vibrator ?: return
        if (!vibrationEnabled || !v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(timings, amplitudes, repeatFrom))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(timings, repeatFrom)
        }
    }

    private fun speak(text: String) {
        if (voiceEnabled && ttsReady) {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "alert")
        }
    }

    /** Çalan tüm sesleri ve titreşimi durdurur (izleme durdurulunca) */
    @Synchronized
    fun stop() {
        alarmOn = false
        alarmHandler.removeCallbacksAndMessages(null)
        mainHandler.removeCallbacksAndMessages(null)
        toneGenerator?.stopTone()
        loudToneGenerator?.stopTone()
        vibrator?.cancel()
        if (ttsReady) tts.stop()
    }

    fun release() {
        stop()
        toneGenerator?.release()
        loudToneGenerator?.release()
        tts.shutdown()
    }

    companion object {
        private const val TAG = "AlertManager"
        private const val NORMAL_TONE_VOLUME = 80
        private const val CRITICAL_TONE_MS = 700        // kritik alarm tonu (normal)
        private const val CRITICAL_TONE_LOUD_MS = 1_200 // > 100 km/sa: daha yüksek ve biraz daha uzun
        private const val ALARM_TONE_GAP_MS = 50L       // döngüde iki ton arası
        private const val SPEECH_SLOT_MS = 2_800L       // "Dikkat! Lütfen yola odaklanın." cümlesine ayrılan süre
        private const val ALARM_FILL_TONES = 3          // cümleden sonra çalan ton sayısı
    }
}
