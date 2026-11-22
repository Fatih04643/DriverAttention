package com.example.driverattention.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp

/** Kart: surface zemin, 1 dp kenarlık, 20 dp köşe, 16 dp iç boşluk (tüm ekranlarda ortak) */
@Composable
fun DashCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(AppColors.surface)
            .border(1.dp, AppColors.border, RoundedCornerShape(20.dp))
            .padding(16.dp),
    ) { content() }
}
