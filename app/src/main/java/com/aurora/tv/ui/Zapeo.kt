package com.aurora.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aurora.tv.Item
import com.aurora.tv.JellyfinApi

/** Lo que hay que saber para pintar los mandos de un canal en directo. */
data class EstadoDirecto(
    val titulo: String,
    val canales: List<Item> = emptyList(),
    val actual: Int = -1,
    val categoria: String = "",
    val tecleado: String = "",
    val visible: Boolean = false,
    val listaVisible: Boolean = false,
    val audio: String = "—",
    val subtitulos: String = "No",
    val formato: String = "",
    val hora: String = "",
    val aviso: String = "",
    val favorito: Boolean = false
)

/** Lo que se puede hacer desde los mandos. */
class AccionesDirecto(
    val canal: (Int) -> Unit,
    val audio: () -> Unit,
    val subtitulos: () -> Unit,
    val formato: () -> Unit,
    val imagen: () -> Unit,
    val favorito: () -> Unit,
    val datos: () -> Unit,
    val lista: () -> Unit
)

/**
 * LOS MANDOS DE LA TELE EN DIRECTO.
 *
 * Todo va encima del vídeo y nada se queda fijo: aparece al zapear o al tocar, y se va solo.
 * Mientras no está, la imagen se ve limpia, sin un solo rótulo.
 *
 * Tiene tres zonas, cada una donde la busca el ojo:
 *
 *  · arriba, la marca de DIRECTO y la hora;
 *  · a la derecha, la lista de la categoría para saltar de canal sin perder la imagen;
 *  · abajo, EN GRANDE, qué estás viendo, y debajo los mandos en pastillas que dicen no solo
 *    qué hacen sino cómo está cada cosa ahora («Audio · Español 5.1»), que es lo que hace
 *    falta de un vistazo desde el sofá.
 */
@Composable
fun MandosDeDirecto(api: JellyfinApi, e: EstadoDirecto, a: AccionesDirecto) {
    Box(Modifier.fillMaxSize()) {

        // El número que se va tecleando manda sobre todo lo demás
        if (e.tecleado.isNotBlank()) {
            Box(
                Modifier.align(Alignment.Center)
                    .clip(RoundedCornerShape(22.dp))
                    .background(Color(0xF0000000))
                    .padding(horizontal = 40.dp, vertical = 24.dp)
            ) {
                Text(
                    e.tecleado,
                    color = Color.White, fontSize = 64.sp, fontWeight = FontWeight.Black, letterSpacing = 8.sp
                )
            }
        }

        // Arriba: DIRECTO y la hora. Solo con los mandos a la vista.
        AnimatedVisibility(
            visible = e.visible,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Box(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
                    .padding(horizontal = 22.dp, vertical = 16.dp)
            ) {
                Text(
                    "DIRECTO",
                    color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.6.sp,
                    modifier = Modifier.align(Alignment.CenterStart)
                        .clip(RoundedCornerShape(7.dp)).background(JfGradient)
                        .padding(horizontal = 11.dp, vertical = 5.dp)
                )
                if (e.hora.isNotBlank()) {
                    Text(
                        e.hora,
                        color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.CenterEnd)
                    )
                }
            }
        }

        // A la derecha: la lista de la categoría
        AnimatedVisibility(
            visible = e.listaVisible && e.canales.isNotEmpty(),
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            ListaDeZapeo(api, e, a.canal)
        }

        // Abajo: la ficha del canal y los mandos
        AnimatedVisibility(
            visible = e.visible,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000), Color(0xF2000000))))
                    .padding(start = 22.dp, end = 22.dp, top = 40.dp, bottom = 18.dp)
            ) {
                e.canales.getOrNull(e.actual)?.let { c -> FichaDeCanal(api, c) }
                    ?: Text(e.titulo, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black)

                Spacer(Modifier.height(12.dp))
                // Hilo con el degradado de la marca, a modo de raya de separación
                Box(Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(50)).background(JfGradient))
                Spacer(Modifier.height(14.dp))

                Row(verticalAlignment = Alignment.CenterVertically) {
                    Row(
                        Modifier.weight(1f, fill = false),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Mando("🔊", "Audio", e.audio, destacado = true, onClick = a.audio)
                        Mando("💬", "Subtítulos", e.subtitulos, onClick = a.subtitulos)
                        Mando("⇄", "Formato", e.formato, onClick = a.formato)
                        Mando("⤢", "Imagen", null, onClick = a.imagen)
                        Mando(if (e.favorito) "★" else "☆", "Favorito", null, onClick = a.favorito)
                        Mando("☰", "Canales", null, onClick = a.lista)
                        Mando("ℹ", "Datos", null, onClick = a.datos)
                    }
                    Spacer(Modifier.width(14.dp))
                    Text(
                        "Teclea un número\npara ir a ese canal",
                        color = JfMuted, fontSize = 11.sp, lineHeight = 15.sp, textAlign = TextAlign.End
                    )
                }
            }
        }

        // Los avisos, abajo y por encima de los mandos
        if (e.aviso.isNotBlank()) {
            Box(
                Modifier.align(Alignment.BottomCenter).padding(bottom = if (e.visible) 190.dp else 28.dp, start = 22.dp, end = 22.dp)
                    .clip(RoundedCornerShape(14.dp)).background(JfSurface)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Text(e.aviso, color = Color.White, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }
    }
}

/**
 * Un mando: icono, qué hace y CÓMO ESTÁ AHORA. El que lleva valor lo enseña detrás del punto
 * («Audio · Español 5.1»), que es lo que de verdad hace falta saber sin entrar en ningún menú.
 */
@Composable
private fun Mando(icono: String, que: String, valor: String?, destacado: Boolean = false, onClick: () -> Unit) {
    val tinta = Color.White
    Row(
        Modifier.clip(RoundedCornerShape(10.dp))
            .then(if (destacado) Modifier.background(JfGradient) else Modifier.background(JfSurface2))
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(icono, fontSize = 14.sp, color = tinta)
        Spacer(Modifier.width(7.dp))
        Text(que, color = tinta, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        if (!valor.isNullOrBlank()) {
            Text(
                " · $valor",
                color = Color(0xCCFFFFFF),
                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun ListaDeZapeo(api: JellyfinApi, e: EstadoDirecto, onCanal: (Int) -> Unit) {
    val estado = rememberLazyListState()
    LaunchedEffect(e.actual) {
        if (e.actual in e.canales.indices) estado.animateScrollToItem((e.actual - 2).coerceAtLeast(0))
    }
    Column(
        Modifier.padding(18.dp).width(340.dp).fillMaxHeight(0.74f)
            .clip(RoundedCornerShape(16.dp))
            .background(Color(0xF01A1A1A))
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 14.dp, end = 14.dp, top = 13.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                e.categoria.ifBlank { "Canales" },
                color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Black,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.width(8.dp))
            Text("${e.canales.size} canales", color = JfMuted, fontSize = 11.sp, modifier = Modifier.weight(1f))
            Text("▲ ▼ zapear", color = JfMuted, fontSize = 11.sp)
        }
        LazyColumn(state = estado, modifier = Modifier.fillMaxWidth()) {
            itemsIndexed(e.canales, key = { _, c -> c.id }) { n, c ->
                FilaDeCanal(api, c, n == e.actual) { onCanal(n) }
            }
        }
    }
}

@Composable
private fun FilaDeCanal(api: JellyfinApi, c: Item, puesto: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .background(if (puesto) JfBlue.copy(alpha = 0.20f) else Color.Transparent)
            .clickable(onClick = onClick)
            .padding(horizontal = 13.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            numeroDeCanal(c.name).ifBlank { "·" },
            color = if (puesto) JfBlue else JfMuted,
            fontSize = 13.sp, fontWeight = FontWeight.Black,
            modifier = Modifier.width(30.dp)
        )
        ChipDeLogo(api, c, 46.dp, 24.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                nombreDeCanal(c.name),
                color = if (puesto) Color.White else JfText,
                fontSize = 13.5.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            programaDeCanal(c.name)?.let {
                Text(it, color = JfMuted, fontSize = 11.5.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** El logo del canal en su chapita, y si no hay logo, sus iniciales. */
@Composable
private fun ChipDeLogo(api: JellyfinApi, c: Item, ancho: androidx.compose.ui.unit.Dp, alto: androidx.compose.ui.unit.Dp) {
    val logo = api.imageUrl(c.id, c.imageTag, height = 96)
    Box(
        Modifier.size(ancho, alto).clip(RoundedCornerShape(6.dp)).background(Color(0x1FFFFFFF)),
        contentAlignment = Alignment.Center
    ) {
        if (logo != null) {
            AsyncImage(logo, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize().padding(3.dp))
        } else {
            Text(
                iniciales(nombreDeCanal(c.name)),
                color = Color.White, fontSize = 8.sp, fontWeight = FontWeight.Black, letterSpacing = 0.5.sp,
                maxLines = 1
            )
        }
    }
}

/** Lo que se está viendo: número enorme, logo, nombre y programa. */
@Composable
private fun FichaDeCanal(api: JellyfinApi, c: Item) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        val num = numeroDeCanal(c.name)
        if (num.isNotBlank()) {
            Text(num, color = Color.White, fontSize = 44.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.width(14.dp))
        }
        ChipDeLogo(api, c, 72.dp, 40.dp)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(
                nombreDeCanal(c.name),
                color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Black,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            programaDeCanal(c.name)?.let {
                Spacer(Modifier.height(2.dp))
                Text(it, color = Color(0xCCFFFFFF), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

// --------------------------------------------------------------- despiezar el nombre del canal
/*
 * Los canales vienen con el nombre montado por el plugin: «06 · MOVISTAR ACCIÓN HD ▶ Qué echan».
 * De ahí salen el número, el nombre del canal y el programa.
 */

fun numeroDeCanal(nombre: String): String =
    Regex("""^\s*(\d{1,4})\s*[·.\-]""").find(nombre)?.groupValues?.get(1)?.trimStart('0')?.ifBlank { "0" } ?: ""

fun nombreDeCanal(nombre: String): String = nombre
    .substringBefore("▶")
    .replace(Regex("""^\s*\d{1,4}\s*[·.\-]\s*"""), "")
    .trim()
    .ifBlank { nombre.trim() }

fun programaDeCanal(nombre: String): String? =
    nombre.substringAfter("▶", "").trim().ifBlank { null }

private fun iniciales(nombre: String): String =
    nombre.split(' ', '-', '·').filter { it.isNotBlank() }.take(2)
        .joinToString("") { it.take(if (it.length > 3) 3 else it.length) }.uppercase().take(7)
