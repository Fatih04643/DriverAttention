package com.example.driverattention.analysis

/**
 * Kritik alarm (mikro uyku) şu anda ÇALMALI MI?
 *
 * Karar motorunun uyarı olayları 5 sn'de bir gelir (cooldown); bu, kayıtlar için doğrudur ama
 * uyuyan birini uyandırmak için yetersizdir: 90 km/sa'te 5 sn = 125 m. Bu yüzden alarm olaya
 * değil DURUMA bağlıdır: gözler kapalı olduğu sürece çalar, açılınca susar.
 *
 * "Uyanığım" butonu alarmı susturur; ama gözler [silenceMs] sonra hâlâ kapalıysa alarm yeniden
 * başlar (sürücü butona basıp tekrar uyumuş olabilir).
 *
 * Saf Kotlin: zaman parametre olarak gelir, birim testlerinde sahte zamanla test edilir.
 */
class CriticalAlarmLatch(private val silenceMs: Long = 5_000) {

    private var critical = false
    private var acknowledgedAt: Long? = null

    /** "Uyanığım"a basıldı ve susturma süresi sürüyor (kritik katman da bu sürede kapalı kalır) */
    val isAcknowledged: Boolean get() = acknowledgedAt != null

    /**
     * Her karede çağrılır.
     * @param critical kritik durum sürüyor mu (gözler sınırdan uzun süredir kapalı)
     * @param audible  bu hızda alarm sesli mi (araç dururken yalnızca görsel uyarı verilir)
     * @return alarm çalmalı mı
     */
    fun update(nowMs: Long, critical: Boolean, audible: Boolean): Boolean {
        this.critical = critical
        val ack = acknowledgedAt
        // Gözler açıldıysa onay o olayla birlikte biter; yeni bir kapanmada alarm hemen çalar
        if (!critical || (ack != null && nowMs - ack >= silenceMs)) acknowledgedAt = null
        return critical && audible && acknowledgedAt == null
    }

    fun acknowledge(nowMs: Long) {
        // Kritik durum bitmişse susturulacak bir şey yok; sonraki alarm geciktirilmemeli
        if (critical) acknowledgedAt = nowMs
    }

    fun reset() {
        critical = false
        acknowledgedAt = null
    }
}
