package com.example.driverattention.analysis

/** Göz açık/kapalı kararını hangi yöntemin vereceği (Ayarlar) */
enum class EyeStateMethod { EAR, CNN, HYBRID }

/**
 * Bir karede üç yöntemin kararı. Seçili yöntemden bağımsız olarak HEPSİ hesaplanır ve CSV'ye
 * yazılır; raporda yöntemleri aynı veri üzerinde karşılaştırmak için.
 *
 * @param cnnProb  CNN'in "göz kapalı" olasılığı (iki gözün ortalaması); CNN çalışmadıysa null
 */
data class EyeStateDecisions(
    val earClosed: Boolean,
    val cnnProb: Float?,
    val cnnClosed: Boolean?,
    val hybridClosed: Boolean,
) {
    /** Seçili yöntemin kararı. CNN çalışmadıysa (göz kırpılamadı vb.) EAR'a düşülür. */
    fun closed(method: EyeStateMethod): Boolean = when (method) {
        EyeStateMethod.EAR -> earClosed
        EyeStateMethod.CNN -> cnnClosed ?: earClosed
        EyeStateMethod.HYBRID -> hybridClosed
    }
}

/**
 * EAR ve CNN kararlarını birleştirir.
 *
 * Neden hibrit? İki yöntemin zayıf noktaları farklı:
 *  - EAR geometriye dayanır: baş aşağı eğikken veya kişinin gözü doğal olarak kısıksa,
 *    göz açıkken de düşük çıkabilir (yanlış alarm).
 *  - CNN görüntüye dayanır: kötü ışıkta, yansımada veya göz kutusu kaydığında yanılabilir.
 * Hibrit kural "ikisi de kapalı diyorsa kapalı" der (yanlış alarmı azaltır); ama yöntemlerden
 * biri ÇOK eminse tek başına yeter (gerçek kapanmayı kaçırmamak için):
 *
 *   kapalı ⇔ (EAR < eşik VE p > p_eşik)  VEYA  EAR < 0.8·eşik  VEYA  p > 0.9
 */
object EyeStateFusion {
    const val STRONG_EAR_FACTOR = 0.8f
    const val STRONG_CNN_PROB = 0.9f

    fun decide(ear: Float, earThreshold: Float, cnnProb: Float?, cnnThreshold: Float): EyeStateDecisions {
        val earClosed = ear < earThreshold
        val cnnClosed = cnnProb?.let { it > cnnThreshold }
        val hybrid = if (cnnProb == null) {
            earClosed // CNN yoksa EAR
        } else {
            (earClosed && cnnClosed == true) ||
                ear < STRONG_EAR_FACTOR * earThreshold ||
                cnnProb > STRONG_CNN_PROB
        }
        return EyeStateDecisions(earClosed, cnnProb, cnnClosed, hybrid)
    }
}
