package com.example.driverattention.ui.monitor

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import com.example.driverattention.R
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.driverattention.analysis.FatigueComponents
import com.example.driverattention.analysis.FatigueLevel
import com.example.driverattention.analysis.FatigueScore
import com.example.driverattention.analysis.FatigueScoreConstants as C
import com.example.driverattention.ui.theme.AppColors
import com.example.driverattention.ui.theme.AppType
import kotlin.math.cos
import kotlin.math.sin

/**
 * "Mola yeri bul" (skor ≥ 80): harita uygulamasında yakındaki dinlenme tesislerini arar.
 * Tek buton: yorgun sürücüye seçenek sunmak yerine tek dokunuşla sonuca götürür. Türkiye'de
 * yol kenarı dinlenme tesislerinin çoğu akaryakıt istasyonuyla birlikte olduğundan ayrı bir
 * "benzin istasyonu" araması gerekmez.
 * geo: URI'si Android'in standart harita intent'idir; konum izni istemez, aramayı harita
 * uygulaması kendi konumuyla yapar.
 */
@Composable
fun RestStopButton(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    // Vurgu rengi (camgöbeği): kırmızı yalnızca sürücünün durumunu anlatır, bu ise dokunulacak bir
    // öneri. Ayrıca hemen altındaki kırmızı "Sürüşü bitir" butonuyla karışmaz.
    Button(
        onClick = { openRestStopSearch(context) },
        modifier = modifier.fillMaxWidth().height(56.dp),
        shape = RoundedCornerShape(16.dp),
        colors = ButtonDefaults.buttonColors(containerColor = AppColors.accent, contentColor = AppColors.bg),
    ) { Text(stringResource(R.string.find_rest_stop), style = AppType.button) }
}

/** Harita uygulamasında yakındaki dinlenme tesislerini açar (kritik uyarı katmanı da kullanır) */
fun openRestStopSearch(context: Context) {
    val intent = Intent(Intent.ACTION_VIEW, Uri.parse("geo:0,0?q=" + Uri.encode(REST_STOP_QUERY)))
    try {
        context.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(context, context.getString(R.string.no_map_app), Toast.LENGTH_SHORT).show()
    }
}

private const val REST_STOP_QUERY = "dinlenme tesisi"
