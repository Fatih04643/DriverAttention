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
 *  - KRİTİK : yüksek sesli alarm tonu + güçlü titreşim + ardından Türkçe sesli uyarı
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
    fun onAlerts(events: List<AlertEvent>, louder: Boolean = false) {
        // audible = false olanlar (araç dururken mikro uyku) sadece ekranda gösterilir
        val event = events.filter { it.audible }.maxByOrNull { it.type.level } ?: return
        when (event.type.level) {
            AlertLevel.CRITICAL -> playCritical(event.type, louder)
            AlertLevel.WARNING -> playWarning(event.type)
            AlertLevel.INFO, AlertLevel.NONE -> Unit // sadece görsel
        }
    }

    private fun playCritical(type: AlertType, louder: Boolean) {
        // Ton kısa tutulur: sürücü önce dikkat çekici sesi duyar, hemen ardından NE yapması
        // gerektiğini söyleyen cümleyi. (Önceden ton 1.5 sn sürüyordu ve cümle gözler
        // kapandıktan ~3 sn sonra başlıyordu; şimdi ~2.3 sn sonra.)
        val toneMs = if (louder) CRITICAL_TONE_LOUD_MS else CRITICAL_TONE_MS
        if (soundEnabled) {
            val generator = if (louder) loudToneGenerator else toneGenerator
            generator?.startTone(ToneGenerator.TONE_CDMA_EMERGENCY_RINGBACK, toneMs)
        }
        // Güçlü titreşim: 3 uzun darbe
        vibrate(longArrayOf(0, 500, 150, 500, 150, 500), intArrayOf(0, 255, 0, 255, 0, 255))
        // Sesli uyarı alarm tonu biter bitmez (üst üste binmesin diye 100 ms ara)
        val delay = toneMs + 100L
        type.spokenMessage()?.let { msg -> mainHandler.postDelayed({ speak(msg) }, delay) }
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
        if (level == FatigueLevel.VERY_TIRED) {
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

    private fun vibrate(timings: LongArray, amplitudes: IntArray) {
        val v = vibrator ?: return
        if (!vibrationEnabled || !v.hasVibrator()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            v.vibrate(VibrationEffect.createWaveform(timings, amplitudes, -1))
        } else {
            @Suppress("DEPRECATION")
            v.vibrate(timings, -1)
        }
    }

    private fun speak(text: String) {
        if (voiceEnabled && ttsReady) {
            tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "alert")
        }
    }

    /** Çalan tüm sesleri ve titreşimi durdurur (izleme durdurulunca) */
    fun stop() {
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
    }
}
