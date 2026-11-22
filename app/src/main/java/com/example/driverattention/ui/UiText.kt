package com.example.driverattention.ui

import com.example.driverattention.R
import com.example.driverattention.analysis.AlertType
import com.example.driverattention.analysis.FatigueLevel

/**
 * Analiz türlerinin ekrandaki adları (strings.xml'deki karşılıkları).
 * Metinler kodda değil kaynak dosyasında durur; tek yerden değiştirilebilir.
 */

fun FatigueLevel.labelRes(): Int = when (this) {
    FatigueLevel.NORMAL -> R.string.fatigue_level_normal
    FatigueLevel.MILD -> R.string.fatigue_level_mild
    FatigueLevel.TIRED -> R.string.fatigue_level_tired
    FatigueLevel.VERY_TIRED -> R.string.fatigue_level_very_tired
}

/** Kısa ad (detaydaki sayaçlar): "Mikro uyku" */
fun AlertType.nameRes(): Int = when (this) {
    AlertType.MICROSLEEP -> R.string.type_microsleep
    AlertType.DISTRACTION -> R.string.type_distraction
    AlertType.FATIGUE_PERCLOS -> R.string.type_perclos
    AlertType.YAWN -> R.string.type_yawn
    AlertType.FATIGUE_YAWNING -> R.string.type_yawning
    AlertType.NO_FACE -> R.string.type_no_face
}

/** Geçmiş kartındaki etiket: "Mikro uyku 3" */
fun AlertType.tagRes(): Int = when (this) {
    AlertType.MICROSLEEP -> R.string.tag_microsleep
    AlertType.DISTRACTION -> R.string.tag_distraction
    AlertType.FATIGUE_PERCLOS -> R.string.tag_perclos
    AlertType.YAWN -> R.string.tag_yawn
    AlertType.FATIGUE_YAWNING -> R.string.tag_yawning
    AlertType.NO_FACE -> R.string.tag_no_face
}

/** Detaydaki uyarı listesinde açıklama: "Gözler kapalı (mikro uyku)" */
fun AlertType.messageRes(): Int = when (this) {
    AlertType.MICROSLEEP -> R.string.alert_msg_microsleep
    AlertType.DISTRACTION -> R.string.alert_msg_distraction
    AlertType.FATIGUE_PERCLOS -> R.string.alert_msg_perclos
    AlertType.YAWN -> R.string.alert_msg_yawn
    AlertType.FATIGUE_YAWNING -> R.string.alert_msg_yawning
    AlertType.NO_FACE -> R.string.alert_msg_no_face
}
