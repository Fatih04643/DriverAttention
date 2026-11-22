package com.example.driverattention.ui.monitor

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.driverattention.analysis.EyeStateDecisions
import com.example.driverattention.analysis.EyeStateMethod
import com.example.driverattention.detection.CnnEyeResult

/**
 * Debug: CNN'e giren iki göz görüntüsü (64×64, gri, büyütülmüş) ve sonuçlar.
 * Görüntüde gözün ortada ve tamamen görünür olması gerekir; değilse kırpma hatalıdır.
 */
@Composable
fun EyeCnnDebug(
    crops: Pair<Bitmap, Bitmap>?,
    cnn: CnnEyeResult?,
    decisions: EyeStateDecisions?,
    method: EyeStateMethod,
    accelerator: String,
    style: TextStyle,
) {
    if (crops != null) {
        Row(
            modifier = Modifier.padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            EyeImage(crops.first, cnn?.leftProb, cnn?.threshold)
            EyeImage(crops.second, cnn?.rightProb, cnn?.threshold)
        }
    }
    val cnnText = cnn?.let { "p=%.2f · %.1f ms".format(it.closedProb, it.inferenceMs) } ?: "—"
    Text("CNN ($accelerator): $cnnText", style = style)
    decisions?.let { d ->
        fun mark(closed: Boolean?) = when (closed) {
            true -> "K"
            false -> "A"
            null -> "-"
        }
        // A = açık, K = kapalı; seçili yöntem köşeli parantezde
        val ear = mark(d.earClosed)
        val cnnMark = mark(d.cnnClosed)
        val hyb = mark(d.hybridClosed)
        Text(
            "Göz: EAR %s  CNN %s  Hib %s".format(
                if (method == EyeStateMethod.EAR) "[$ear]" else ear,
                if (method == EyeStateMethod.CNN) "[$cnnMark]" else cnnMark,
                if (method == EyeStateMethod.HYBRID) "[$hyb]" else hyb,
            ),
            style = style.copy(color = if (d.closed(method)) Color(0xFFFF5252) else Color.White),
        )
    }
}

@Composable
private fun EyeImage(bitmap: Bitmap, prob: Float?, threshold: Float?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Image(
            bitmap = bitmap.asImageBitmap(),
            contentDescription = "Modele giren göz görüntüsü",
            // Pikselleri bulanıklaştırmadan büyüt: model tam olarak bu 64×64'ü görüyor
            filterQuality = FilterQuality.None,
            modifier = Modifier.size(56.dp).border(1.dp, Color.White.copy(alpha = 0.6f)),
        )
        prob?.let {
            Text(
                "%.2f".format(it),
                color = if (threshold != null && it > threshold) Color(0xFFFF5252) else Color(0xFF00E676),
                fontSize = 10.sp,
            )
        }
    }
}

/**
 * Etiketleme modu butonu: basılı tutulduğu sürece "gözlerim kapalı" etiketi CSV'ye yazılır
 * (ground_truth = 1). Böylece kendi yüzünüzle etiketli test verisi toplayıp EAR, CNN ve
 * hibrit yöntemlerin doğruluğunu karşılaştırabilirsiniz.
 */
@Composable
fun GroundTruthButton(pressed: Boolean, onPressedChange: (Boolean) -> Unit, modifier: Modifier = Modifier) {
    Text(
        text = if (pressed) "● Etiket: GÖZLER KAPALI" else "Gözlerim kapalı (basılı tut)",
        modifier = modifier
            .fillMaxWidth()
            .background(if (pressed) Color(0xFFD50000) else Color(0xCC37474F), RoundedCornerShape(12.dp))
            .pointerInput(Unit) {
                detectTapGestures(
                    onPress = {
                        onPressedChange(true)
                        try {
                            tryAwaitRelease()
                        } finally {
                            onPressedChange(false)
                        }
                    },
                )
            }
            .padding(vertical = 14.dp),
        color = Color.White,
        fontWeight = FontWeight.Bold,
        textAlign = TextAlign.Center,
    )
}
