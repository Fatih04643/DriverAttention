package com.example.driverattention.camera

/**
 * Son birkaç kamera karesinin piksellerini zaman damgasıyla saklar (Faz 9).
 *
 * Neden gerekli? CNN göz modeli, gözü kırpmak için yüz landmark'larına ihtiyaç duyar. Ama
 * MediaPipe LIVE_STREAM modunda landmark'lar kareden SONRA, başka bir thread'de gelir. O anda
 * kamera çoktan yeni kareye geçmiştir. Bu yüzden kareleri kısa süre saklayıp, sonuç gelince
 * aynı zaman damgalı kareyi bulup gözü oradan kırpıyoruz.
 *
 * Halka tampon (4 yuva): her karede yeni bellek ayırmak (~1.2 MB) çöp toplayıcıyı yorardı;
 * yuvalar yeniden kullanılır.
 *
 * Saklanan pikseller düşük ışık iyileştirmesinden ÖNCEKİ hâldir: CNN eğitimde böyle bir
 * işlem görmedi, ön işleme model_info.json'dakiyle birebir kalmalı.
 */
class FrameStore(capacity: Int = 4) {

    private class Slot {
        var timestampMs = -1L
        var width = 0
        var height = 0
        var pixels = IntArray(0)
    }

    private val slots = Array(capacity) { Slot() }
    private var next = 0

    @Synchronized
    fun put(timestampMs: Long, pixels: IntArray, width: Int, height: Int) {
        val slot = slots[next]
        if (slot.pixels.size != pixels.size) slot.pixels = IntArray(pixels.size)
        System.arraycopy(pixels, 0, slot.pixels, 0, pixels.size)
        slot.timestampMs = timestampMs
        slot.width = width
        slot.height = height
        next = (next + 1) % slots.size
    }

    /**
     * [timestampMs] zamanlı kare hâlâ saklıysa [block]'u onun pikselleriyle çalıştırır.
     * Kilit içinde çalışır: blok kısa tutulmalı (sadece kırpma).
     */
    @Synchronized
    fun <T> withFrame(timestampMs: Long, block: (pixels: IntArray, width: Int, height: Int) -> T): T? {
        val slot = slots.firstOrNull { it.timestampMs == timestampMs } ?: return null
        return block(slot.pixels, slot.width, slot.height)
    }
}
