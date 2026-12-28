package com.example.driverattention.analysis

/**
 * Kare bekçisi: izleme sırasında kameradan/modelden kare gelmeye devam ediyor mu?
 *
 * Neden gerekli? Karar motoru yalnızca kare geldiğinde çalışır. Kamera durursa (başka uygulama
 * kamerayı aldı, model dondu) hiçbir uyarı üretilmez ve ekranda son durum ("Dikkatli") kalır;
 * sürücü izlendiğini sanır. Bu sınıf ayrı bir zamanlayıcıyla saniyede bir sorgulanır ve kareler
 * kesilince haber verir.
 *
 * Saf Kotlin: zaman parametre olarak gelir, birim testlerinde sahte zamanla test edilir.
 *
 * @param timeoutMs bu kadar süre kare gelmezse izleme durmuş sayılır
 * @param startGraceMs "Başlat"tan sonra İLK kare için tanınan süre. Uygulama yeni açıldıysa yüz
 *                  modelinin GPU'da hazırlanması 3–4 sn sürer; bu bir arıza değildir.
 * @param repeatMs  arıza sürerken uyarı bu aralıkla tekrarlanır
 */
class FrameWatchdog(
    private val timeoutMs: Long = 3_000,
    private val repeatMs: Long = 30_000,
    private val startGraceMs: Long = 8_000,
) {
    enum class Event {
        STALLED,   // kare gelmiyor (ilk kez ya da hatırlatma)
        RECOVERED, // kareler yeniden geliyor
    }

    private var lastFrameMs = 0L
    private var lastReportMs: Long? = null // arıza bildirildiyse son bildirim zamanı

    // Arka plandan dönüldü, henüz kare gelmedi: ilk karede "devam ediyor" denecek
    private var awaitingFirstFrame = false

    /** Uygulama arka planda: kare gelmemesi beklenen bir durumdur, arıza değildir */
    var isPaused = false
        private set

    /** İzleme başladı. İlk kare için [startGraceMs] kadar beklenir. */
    fun start(nowMs: Long) {
        lastFrameMs = nowMs + (startGraceMs - timeoutMs)
        lastReportMs = null
        awaitingFirstFrame = false
        isPaused = false
    }

    fun onFrame(nowMs: Long) {
        // Arka plana geçerken yolda olan son kare "geri geldi" sayılmasın
        if (isPaused) return
        lastFrameMs = nowMs
        if (awaitingFirstFrame) {
            awaitingFirstFrame = false
            if (lastReportMs == null) lastReportMs = nowMs // sonraki check() RECOVERED döndürsün
        }
    }

    fun pause() {
        isPaused = true
    }

    fun resume(nowMs: Long) {
        isPaused = false
        lastFrameMs = nowMs // kameranın yeniden açılmasına süre tanı
        lastReportMs = null
        awaitingFirstFrame = true
    }

    /** Periyodik çağrılır; bildirilecek bir değişiklik varsa döndürür, yoksa null */
    fun check(nowMs: Long): Event? {
        if (isPaused) return null
        val stalled = nowMs - lastFrameMs >= timeoutMs
        val reported = lastReportMs
        return when {
            stalled && (reported == null || nowMs - reported >= repeatMs) -> {
                lastReportMs = nowMs
                Event.STALLED
            }
            !stalled && reported != null -> {
                lastReportMs = null
                Event.RECOVERED
            }
            else -> null
        }
    }
}
