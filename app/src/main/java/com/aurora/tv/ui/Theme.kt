package com.aurora.tv.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color

// Colores de Jellyfin
val JfPurple = Color(0xFFAA5CC3)
val JfBlue = Color(0xFF00A4DC)
val JfBg = Color(0xFF101010)
val JfSurface = Color(0xFF202020)
val JfSurface2 = Color(0xFF2A2A2A)
val JfText = Color(0xFFEEEEEE)
val JfMuted = Color(0xFF9A9A9A)
val Ok = Color(0xFF2ECC71)
val Bad = Color(0xFFE74C3C)
val Warn = Color(0xFFF5A623)

/** Para las valoraciones: el dorado de las estrellas. */
val Oro = Color(0xFFF5C518)
/** Para los datos técnicos (4K, HDR, Dolby) y los rótulos de calidad. */
val Tecnico = Color(0xFF7CE0FF)

val JfGradient = Brush.linearGradient(listOf(JfPurple, JfBlue))
/** Degradado más largo, para la marca y los fondos grandes. */
val JfGradientLargo = Brush.linearGradient(listOf(JfPurple, JfBlue, Tecnico))

@Composable
fun AuroraTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = JfBlue,
            secondary = JfPurple,
            background = JfBg,
            surface = JfSurface,
            surfaceVariant = JfSurface2,
            onPrimary = Color.White,
            onSecondary = Color.White,
            onBackground = JfText,
            onSurface = JfText
        ),
        content = content
    )
}
