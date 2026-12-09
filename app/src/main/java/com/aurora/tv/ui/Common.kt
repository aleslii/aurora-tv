package com.aurora.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage

/** Tarjeta con póster: crece y se marca con el degradado de Jellyfin al seleccionarla con el mando. */
@Composable
fun PosterCard(
    title: String,
    subtitle: String?,
    imageUrl: String?,
    onClick: () -> Unit,
    width: Dp = 150.dp,
    aspect: Float = 2f / 3f,
    badge: String? = null,
    progress: Float = 0f,
    /** Para logos de canal: se ve entero dentro de la tarjeta en vez de recortarse. */
    entera: Boolean = false,
    modifier: Modifier = Modifier
) {
    var focused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(if (focused) 1.08f else 1f, label = "scale")
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier
            .width(width)
            .graphicsLayer { scaleX = scale; scaleY = scale }
            .onFocusChanged { focused = it.isFocused || it.hasFocus }
            .clickable { onClick() }
            .padding(4.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .aspectRatio(aspect)
                .clip(shape)
                .background(JfSurface2)
                .then(if (focused) Modifier.border(3.dp, JfGradient, shape) else Modifier)
        ) {
            if (imageUrl != null) {
                AsyncImage(
                    model = imageUrl, contentDescription = title,
                    contentScale = if (entera) ContentScale.Fit else ContentScale.Crop,
                    modifier = if (entera) Modifier.fillMaxSize().padding(10.dp) else Modifier.fillMaxSize()
                )
            } else {
                Text(title, color = JfMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.align(Alignment.Center).padding(8.dp), maxLines = 4)
            }
            if (badge != null) {
                Text(
                    badge, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).clip(RoundedCornerShape(6.dp)).background(JfGradient).padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            if (progress > 0f) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x66000000))) {
                    Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).padding(vertical = 2.dp).background(JfBlue))
                }
            }
        }
        Text(title, color = if (focused) Color.White else JfText, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
        if (!subtitle.isNullOrBlank()) Text(subtitle, color = JfMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Botón grande enfocable con el mando. */
@Composable
fun TvButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, primary: Boolean = true, enabled: Boolean = true, icon: ImageVector? = null) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        modifier
            .clip(shape)
            .then(if (primary) Modifier.background(JfGradient) else Modifier.background(JfSurface2))
            .then(if (focused) Modifier.border(3.dp, Color.White, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable(enabled = enabled) { onClick() }
            .padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.Center
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, tint = Color.White, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
        }
        Text(text, color = if (enabled) Color.White else JfMuted, fontWeight = FontWeight.Bold, fontSize = 15.sp, maxLines = 1)
    }
}

@Composable
fun Chip(text: String, color: Color) {
    Text(
        text, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
        modifier = Modifier.clip(RoundedCornerShape(50)).background(color).padding(horizontal = 12.dp, vertical = 5.dp)
    )
}

/** true en pantallas estrechas (móvil en vertical): tarjetas y textos más compactos. */
val LocalCompact = staticCompositionLocalOf { false }

/** true en Android TV / Google TV / Fire TV (se maneja con mando). */
val LocalIsTv = staticCompositionLocalOf { false }

/** Ancho de póster según la pantalla. */
@Composable
fun posterWidth(wide: Boolean = false): Dp = when {
    LocalCompact.current -> if (wide) 200.dp else 112.dp
    else -> if (wide) 240.dp else 150.dp
}

/** Chip seleccionable (filtros, categorías, temporadas). */
@Composable
fun SelectChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Text(
        text, color = if (selected) Color.White else JfText, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
        maxLines = 1, softWrap = false,
        modifier = modifier
            .clip(shape)
            .then(if (selected) Modifier.background(JfGradient) else Modifier.background(JfSurface2))
            .then(if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable { onClick() }
            .padding(horizontal = 16.dp, vertical = 8.dp)
    )
}

@Composable
fun SectionTitle(text: String) {
    Text(text, color = JfText, fontSize = 20.sp, fontWeight = FontWeight.Black, modifier = Modifier.padding(start = 8.dp, top = 18.dp, bottom = 8.dp))
}

@Composable
fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator(color = JfBlue) }
}

@Composable
fun Message(text: String, color: Color = JfMuted) {
    Box(Modifier.fillMaxSize().padding(40.dp), contentAlignment = Alignment.Center) {
        Text(text, color = color, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Pills(items: List<String>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items.filter { it.isNotBlank() }.forEach { Chip(it, Color(0xCC2A2A2A)) }
    }
}

/**
 * La marca AURA. Letras anchas y separadas, con una raya de degradado debajo: así no queda
 * como un texto cualquiera sino como un logotipo.
 */
@Composable
fun Marca(grande: Boolean = false, color: Color = Color.White) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            "AURA",
            color = color,
            fontSize = if (grande) 52.sp else 22.sp,
            fontWeight = FontWeight.Black,
            letterSpacing = if (grande) 14.sp else 5.sp,
            maxLines = 1
        )
        Spacer(Modifier.height(if (grande) 6.dp else 3.dp))
        val raya = Modifier
            .width(if (grande) 118.dp else 56.dp)
            .height(if (grande) 4.dp else 2.dp)
            .clip(RoundedCornerShape(50))
        // Sobre el degradado de la marca la raya va en blanco; sobre fondo oscuro, con el degradado
        if (color == Color.White) Box(raya.background(Color(0x66FFFFFF))) else Box(raya.background(JfGradient))
    }
}
