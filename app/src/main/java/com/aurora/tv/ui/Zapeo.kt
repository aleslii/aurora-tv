package com.aurora.tv.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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

/** Una pista elegible (audio o subtítulos) o una velocidad, tal y como sale en su panel. */
data class Opcion(val id: String, val texto: String, val insignia: String = "", val elegida: Boolean = false)

/** Lo que hay que saber para pintar los mandos. */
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
    val favorito: Boolean = false,
    /** Solo en directo se pintan la marca de DIRECTO, la lista y la ficha del canal. */
    val esDirecto: Boolean = false,

    // ---- lo que hace falta para la barra de las películas
    val subtitulo: String = "",
    val posicionMs: Long = 0,
    val duracionMs: Long = 0,
    val reproduciendo: Boolean = true,
    val velocidad: Float = 1f,

    // ---- el panel flotante que esté abierto: "", "audio", "subs", "velocidad" o "datos"
    val panel: String = "",
    val opciones: List<Opcion> = emptyList(),
    val datos: List<Pair<String, String>> = emptyList()
)

/** Lo que se puede hacer desde los mandos. */
class AccionesDirecto(
    val canal: (Int) -> Unit,
    val play: () -> Unit = {},
    val buscar: (Long) -> Unit = {},
    val elige: (String) -> Unit = {},
    val pantalla: () -> Unit = {},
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
        if (e.esDirecto && e.tecleado.isNotBlank()) {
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
            visible = e.visible && e.esDirecto,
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
            visible = e.esDirecto && e.listaVisible && e.canales.isNotEmpty(),
            enter = slideInHorizontally { it } + fadeIn(),
            exit = slideOutHorizontally { it } + fadeOut(),
            modifier = Modifier.align(Alignment.CenterEnd)
        ) {
            ListaDeZapeo(api, e, a.canal)
        }

        // Abajo: la ficha del canal y los mandos
        AnimatedVisibility(
            visible = e.visible && e.esDirecto,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xD9000000), Color(0xF2000000))))
                    .padding(start = 20.dp, end = 20.dp, top = 44.dp, bottom = 16.dp)
            ) {
                e.canales.getOrNull(e.actual)?.let { c -> FichaDeCanal(api, c) }
                    ?: Text(e.titulo, color = Color.White, fontSize = 21.sp, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis)

                Spacer(Modifier.height(12.dp))
                // Hilo con el degradado de la marca, a modo de raya de separación
                Box(Modifier.fillMaxWidth().height(2.dp).clip(RoundedCornerShape(50)).background(JfGradient))
                Spacer(Modifier.height(12.dp))

                // Los mandos, en una fila que se desliza: así caben todos en cualquier pantalla
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Mando("🔊", "Audio", e.audio, destacado = true, onClick = a.audio)
                    Mando("💬", "Subtítulos", e.subtitulos, onClick = a.subtitulos)
                    Mando("☰", "Canales", null, onClick = a.lista)
                    Mando("⇄", "Formato", e.formato, onClick = a.formato)
                    Mando("⤢", "Imagen", null, onClick = a.imagen)
                    Mando(if (e.favorito) "★" else "☆", "Favorito", null, onClick = a.favorito)
                    Mando("ℹ", "Datos", null, onClick = a.datos)
                }
                Spacer(Modifier.height(9.dp))
                Text(
                    "Teclea un número para ir a ese canal",
                    color = JfMuted, fontSize = 11.sp
                )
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

// ===================================================================== la barra de las películas
/**
 * LOS MANDOS DE UNA PELÍCULA O UN EPISODIO.
 *
 * Aquí no hay canales ni zapeo: hay una barra de avance y los botones justos. Arriba, el
 * título con su degradado; abajo, la barra con el degradado de Jellyfin y, en la misma fila,
 * reproducir, el tiempo y los botones que abren su panel flotante.
 */
@Composable
fun MandosDeCine(e: EstadoDirecto, a: AccionesDirecto) {
    Box(Modifier.fillMaxSize()) {
        AnimatedVisibility(
            visible = e.visible,
            enter = fadeIn() + slideInVertically { -it / 2 },
            exit = fadeOut() + slideOutVertically { -it / 2 },
            modifier = Modifier.align(Alignment.TopCenter)
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xD9000000), Color.Transparent)))
                    .padding(start = 22.dp, end = 22.dp, top = 18.dp, bottom = 38.dp)
            ) {
                Text(
                    e.titulo, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
                if (e.subtitulo.isNotBlank()) {
                    Text(e.subtitulo, color = JfMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        AnimatedVisibility(
            visible = e.visible,
            enter = fadeIn() + slideInVertically { it / 2 },
            exit = fadeOut() + slideOutVertically { it / 2 },
            modifier = Modifier.align(Alignment.BottomCenter)
        ) {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xA6000000), Color(0xF2000000))))
                    .padding(start = 20.dp, end = 20.dp, top = 40.dp, bottom = 14.dp)
            ) {
                BarraDeAvance(e, a.buscar)
                Spacer(Modifier.height(6.dp))
                Row(
                    Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Mando(if (e.reproduciendo) "⏸" else "▶", if (e.reproduciendo) "Pausa" else "Seguir", null, onClick = a.play)
                    Text(
                        "${reloj(e.posicionMs)} / ${reloj(e.duracionMs)}",
                        color = JfMuted, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 4.dp)
                    )
                    Mando("🔊", "Audio", e.audio, destacado = e.panel == "audio", onClick = a.audio)
                    Mando("💬", "Subtítulos", e.subtitulos, destacado = e.panel == "subs", onClick = a.subtitulos)
                    Mando("⏱", "Velocidad", velocidadComoTexto(e.velocidad), destacado = e.panel == "velocidad", onClick = a.formato)
                    Mando("⤢", "Imagen", null, onClick = a.imagen)
                    Mando("ℹ", "Datos", null, destacado = e.panel == "datos", onClick = a.datos)
                }
            }
        }
    }
}

/** La barra de avance, con el degradado de Jellyfin y su bolita blanca. */
@Composable
private fun BarraDeAvance(e: EstadoDirecto, onBuscar: (Long) -> Unit) {
    val total = e.duracionMs.coerceAtLeast(1L)
    Slider(
        value = (e.posicionMs.toFloat() / total).coerceIn(0f, 1f),
        onValueChange = { onBuscar((it * total).toLong()) },
        colors = SliderDefaults.colors(
            thumbColor = Color.White,
            activeTrackColor = JfBlue,
            inactiveTrackColor = Color(0x38FFFFFF)
        ),
        modifier = Modifier.fillMaxWidth().height(22.dp)
    )
}

private fun reloj(ms: Long): String {
    if (ms <= 0) return "00:00"
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

fun velocidadComoTexto(v: Float): String =
    if (v == v.toInt().toFloat()) "${v.toInt()}x" else "${v}x".replace(".0x", "x")

// ===================================================================== el panel flotante
/**
 * El panel que sale sobre los mandos al pulsar Audio, Subtítulos, Velocidad o Datos.
 *
 * Es el mismo para la tele y para el cine, y es mucho mejor que el cuadro gris del sistema:
 * se queda encima de la imagen, enseña la insignia de cada pista (el códec, el formato del
 * subtítulo) y marca la elegida con el degradado de Jellyfin.
 */
@Composable
fun PanelFlotante(e: EstadoDirecto, onElige: (String) -> Unit, onCerrar: () -> Unit) {
    if (e.panel.isBlank()) return
    val titulo = when (e.panel) {
        "audio" -> "PISTA DE AUDIO"
        "subs" -> "SUBTÍTULOS"
        "velocidad" -> "VELOCIDAD"
        else -> "INFORMACIÓN TÉCNICA"
    }
    Box(Modifier.fillMaxSize().clickable(onClick = onCerrar)) {
        Column(
            Modifier.align(Alignment.BottomEnd)
                .padding(end = 20.dp, bottom = 118.dp)
                .width(290.dp)
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xEB101218))
                .border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(14.dp))
                .padding(12.dp)
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    titulo,
                    color = JfMuted, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp,
                    modifier = Modifier.weight(1f)
                )
                if (e.panel == "datos" && e.formato.isNotBlank()) {
                    Text(
                        e.formato,
                        color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black,
                        modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(JfGradient)
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Color(0x1AFFFFFF)))
            Spacer(Modifier.height(6.dp))

            if (e.panel == "datos") {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    e.datos.forEach { (que, valor) ->
                        Row(Modifier.fillMaxWidth().padding(vertical = 5.dp, horizontal = 4.dp)) {
                            Text(que, color = JfMuted, fontSize = 12.5.sp, modifier = Modifier.weight(1f))
                            Text(
                                valor, color = Color.White, fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
                                textAlign = TextAlign.End
                            )
                        }
                    }
                }
            } else {
                Column(Modifier.heightIn(max = 320.dp).verticalScroll(rememberScrollState())) {
                    if (e.opciones.isEmpty()) {
                        Text("No hay nada que elegir aquí.", color = JfMuted, fontSize = 13.sp, modifier = Modifier.padding(10.dp))
                    }
                    e.opciones.forEach { o -> FilaDeOpcion(o) { onElige(o.id) } }
                }
            }
        }
    }
}

@Composable
private fun FilaDeOpcion(o: Opcion, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 2.dp)
            .clip(RoundedCornerShape(8.dp))
            .then(
                if (o.elegida) Modifier.background(
                    Brush.horizontalGradient(listOf(JfPurple.copy(alpha = 0.35f), JfBlue.copy(alpha = 0.35f)))
                ) else Modifier
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            o.texto,
            color = Color.White, fontSize = 13.5.sp,
            fontWeight = if (o.elegida) FontWeight.Bold else FontWeight.Normal,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        if (o.insignia.isNotBlank()) {
            Spacer(Modifier.width(8.dp))
            Text(
                o.insignia,
                color = if (o.elegida) Color(0xFF05080C) else JfMuted,
                fontSize = 10.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.clip(RoundedCornerShape(5.dp))
                    .background(if (o.elegida) JfBlue else Color(0x1FFFFFFF))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            )
        }
    }
}
