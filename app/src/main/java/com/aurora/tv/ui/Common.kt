package com.aurora.tv.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.ui.composed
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Folder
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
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
    /** Carpeta: en vez de un rótulo feo, un iconito discreto con lo que lleva dentro. */
    carpeta: Boolean = false,
    cuantos: Int? = null,
    /** Valoración, en dorado, como en las fichas de cine. */
    nota: Double? = null,
    nuevo: Boolean = false,
    /** Episodios sin ver de una serie: el globito azul, como en Jellyfin y Moonfin. */
    contador: Int? = null,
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
            // Los rótulos de encima de la carátula (NUEVO, VISTO, la cuenta, la nota) van a un
            // tamaño fijo respecto a la carátula: no crecen con la «letra grande» del sistema,
            // que los hacía desproporcionados en el móvil.
            val densidadFija = androidx.compose.ui.unit.Density(androidx.compose.ui.platform.LocalDensity.current.density, 1f)
            androidx.compose.runtime.CompositionLocalProvider(androidx.compose.ui.platform.LocalDensity provides densidadFija) {
            // Esquina de arriba a la derecha: carpeta con su cuenta, o el rótulo que toque
            Row(Modifier.align(Alignment.TopEnd).padding(6.dp), horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                if (contador != null && contador > 0) Text(
                    if (contador > 99) "99+" else "$contador",
                    color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.clip(RoundedCornerShape(50)).background(JfBlue).padding(horizontal = 7.dp, vertical = 3.dp)
                )
                if (nuevo) Text(
                    "NUEVO", color = Color.White, fontSize = 9.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(JfGradient).padding(horizontal = 6.dp, vertical = 2.dp)
                )
                if (carpeta) Row(
                    Modifier.clip(RoundedCornerShape(50)).background(Color(0xB3000000)).padding(horizontal = 7.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Rounded.Folder, null, tint = Color.White, modifier = Modifier.size(12.dp))
                    if (cuantos != null && cuantos > 0) {
                        Spacer(Modifier.width(4.dp))
                        Text("$cuantos", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    }
                } else if (badge != null) Text(
                    badge, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Black,
                    modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Ok).padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            // Nota de la comunidad abajo a la izquierda, en dorado
            if (nota != null && nota > 0 && progress <= 0f) Row(
                Modifier.align(Alignment.BottomStart).padding(6.dp).clip(RoundedCornerShape(50))
                    .background(Color(0xA6000000)).padding(horizontal = 7.dp, vertical = 3.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("★", color = Oro, fontSize = 10.sp)
                Spacer(Modifier.width(3.dp))
                Text("%.1f".format(nota), color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
            }
            }
            if (progress > 0f) {
                Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(6.dp).clip(RoundedCornerShape(3.dp)).background(Color(0x73000000))) {
                    Box(Modifier.fillMaxWidth(progress.coerceIn(0f, 1f)).height(4.dp).background(JfGradient))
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
    // En la tele hay mucha anchura y poca altura: carátulas algo más pequeñas (6 por fila)
    // para que se vea una fila entera con su título y asome la siguiente
    LocalIsTv.current -> if (wide) 200.dp else 136.dp
    LocalCompact.current -> if (wide) 200.dp else 112.dp
    else -> if (wide) 240.dp else 150.dp
}

/** Chip seleccionable (filtros, categorías, temporadas). */
@Composable
fun SelectChip(text: String, selected: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier, chico: Boolean = false) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Text(
        text, color = if (selected) Color.White else JfText, fontSize = if (chico) 12.sp else 14.sp, fontWeight = FontWeight.SemiBold,
        maxLines = 1, softWrap = false,
        modifier = modifier
            .clip(shape)
            .then(if (selected) Modifier.background(JfGradient) else Modifier.background(JfSurface2))
            .then(if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable { onClick() }
            .padding(horizontal = if (chico) 12.dp else 16.dp, vertical = if (chico) 6.dp else 8.dp)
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
        items.filter { it.isNotBlank() }.forEach { texto ->
            // Cada dato con su color, como en las fichas de Jellyfin: la nota en dorado, la
            // edad recuadrada, los datos técnicos en azul claro y el resto en gris.
            when {
                texto.startsWith("★") -> Pastilla(texto, Oro, borde = true)
                texto.startsWith("EN DIRECTO") -> Pastilla(texto, Bad, relleno = true)
                texto.contains("4K") || texto.contains("HDR") || texto.contains("Dolby") -> Pastilla(texto, Tecnico, borde = true)
                EDADES.any { texto.startsWith(it) } || texto.matches(Regex("""[A-Z]{1,3}-?\d{1,2}""")) -> Pastilla(texto, JfMuted, borde = true)
                else -> Pastilla(texto, JfText)
            }
        }
    }
}

private val EDADES = listOf("TP", "APTA", "NR", "PG", "R", "ES-", "+")

/** Pastilla de dato: rellena, con borde de color o lisa. */
@Composable
fun Pastilla(texto: String, color: Color, borde: Boolean = false, relleno: Boolean = false) {
    val shape = RoundedCornerShape(50)
    Text(
        texto,
        color = if (relleno) Color.White else color,
        fontSize = 12.sp,
        fontWeight = FontWeight.Bold,
        maxLines = 1,
        softWrap = false,
        modifier = Modifier
            .clip(shape)
            .then(
                when {
                    relleno -> Modifier.background(color)
                    borde -> Modifier.background(Color(0x40000000)).border(1.dp, color.copy(alpha = 0.7f), shape)
                    else -> Modifier.background(Color(0xCC2A2A2A))
                }
            )
            .padding(horizontal = 12.dp, vertical = 5.dp)
    )
}

/**
 * La marca AURA. Letras anchas y separadas, con una raya de degradado debajo: así no queda
 * como un texto cualquiera sino como un logotipo.
 */
@Composable
fun Marca(grande: Boolean = false, color: Color = Color.White) {
    val blanca = color == Color.White
    Column(horizontalAlignment = Alignment.Start) {
        Text(
            "AURA",
            style = TextStyle(
                brush = if (blanca) SolidColor(Color.White) else JfGradient,
                fontSize = if (grande) 54.sp else 23.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = if (grande) 16.sp else 6.sp,
                shadow = if (blanca) Shadow(Color(0x55000000), Offset(0f, 3f), 10f) else null
            ),
            maxLines = 1
        )
        Spacer(Modifier.height(if (grande) 8.dp else 4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.width(if (grande) 92.dp else 40.dp).height(if (grande) 3.dp else 2.dp)
                    .clip(RoundedCornerShape(50))
                    .then(if (blanca) Modifier.background(Color(0x80FFFFFF)) else Modifier.background(JfGradient))
            )
            Spacer(Modifier.width(if (grande) 8.dp else 5.dp))
            Box(
                Modifier.size(if (grande) 6.dp else 4.dp).clip(RoundedCornerShape(50))
                    .background(if (blanca) Color(0xCCFFFFFF) else JfBlue)
            )
        }
    }
}


/**
 * El foco del mando a distancia, igual en toda la app: un borde blanco bien visible alrededor
 * del botón enfocado. Va SIEMPRE justo antes de `.clickable`. Con el dedo no hay foco, así que
 * en móvil y tableta no se nota.
 */
fun Modifier.focoTv(shape: androidx.compose.ui.graphics.Shape = RoundedCornerShape(10.dp)): Modifier =
    this.composed {
        val estado = androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
        val enfocado = estado.value
        Modifier.onFocusChanged { estado.value = it.isFocused }
            .then(if (enfocado) Modifier.border(2.5.dp, Color.White, shape) else Modifier)
    }


/**
 * Dibuja su contenido como si la pantalla midiera al menos `anchoMinimo`: si es más estrecha
 * (o el sistema tiene la letra muy grande), todo se encoge en la misma proporción.
 */
@Composable
fun Encogida(anchoMinimo: androidx.compose.ui.unit.Dp, contenido: @Composable () -> Unit) {
    androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth()) {
        val d = androidx.compose.ui.platform.LocalDensity.current
        // La letra grande del sistema también cuenta: con letra al 130 % hace falta un 30 % más de ancho
        val necesario = anchoMinimo * d.fontScale.coerceAtLeast(1f)
        val escala = (maxWidth / necesario).coerceAtMost(1f)
        if (escala >= 0.999f) contenido()
        else androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.ui.platform.LocalDensity provides androidx.compose.ui.unit.Density(d.density * escala, d.fontScale)
        ) { contenido() }
    }
}
