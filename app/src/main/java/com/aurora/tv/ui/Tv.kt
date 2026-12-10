package com.aurora.tv.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aurora.tv.Item
import com.aurora.tv.JellyfinApi
import kotlinx.coroutines.launch

/**
 * LA PANTALLA DE TV, con su estética propia.
 *
 * Nada que ver con Categorías: a la izquierda, ocupando todo el hueco, el visor del canal
 * elegido, centrado y con su marco de escuadras; debajo, el cartel con el número, el logo y el
 * nombre, y la botonera del reproductor. A la derecha, una franja estrecha con el buscador
 * arriba, el desplegable de categorías justo debajo y los canales en filas pequeñas.
 */
@Composable
fun PantallaDeTv(
    api: JellyfinApi,
    categorias: List<Item>,
    categoriaId: String?,
    canales: List<Item>?,
    onCategoria: (String) -> Unit,
    onCanal: (Item) -> Unit,
    cargando: @Composable () -> Unit,
    especial: (@Composable () -> Unit)? = null
) {
    var busca by remember { mutableStateOf("") }
    var desplegado by remember { mutableStateOf(false) }
    var elegido by remember(categoriaId) { mutableStateOf<Item?>(null) }
    var favorito by remember(elegido?.id) { mutableStateOf(elegido?.favorite ?: false) }
    var franjaVisible by remember { mutableStateOf(true) }
    val tareas = rememberCoroutineScope()

    val categoria = categorias.firstOrNull { it.id == categoriaId }
    val filtrados = remember(canales, busca) {
        val l = canales.orEmpty()
        if (busca.isBlank()) l else l.filter { it.name.contains(busca.trim(), ignoreCase = true) }
    }
    // Si no has tocado nada todavía, el visor enseña el primero de la categoría
    LaunchedEffect(filtrados) { if (elegido == null) elegido = filtrados.firstOrNull() }

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val anchoFranja = if (maxWidth < 620.dp) (maxWidth * 0.42f).coerceAtMost(190.dp) else 240.dp

        Row(Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp, bottom = 6.dp)) {

            // ------------------------------------------------- el visor y su botonera, a la izquierda
            Column(Modifier.weight(1f).fillMaxHeight()) {
                Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                    when {
                        especial != null -> especial()
                        canales == null -> cargando()
                        else -> VisorDeCanal(api, elegido) { elegido?.let(onCanal) }
                    }
                }

                if (especial == null) {
                    CartelDeTv(api, elegido)
                    Spacer(Modifier.height(9.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PastillaDeTv(Icons.Rounded.PlayArrow, "Ver") { elegido?.let(onCanal) }
                        PastillaDeTv(Icons.Rounded.FormatListBulleted, "Guía", encendida = franjaVisible) {
                            franjaVisible = !franjaVisible
                        }
                        RedondoDeEstrella(favorito) {
                            val c = elegido ?: return@RedondoDeEstrella
                            favorito = !favorito
                            tareas.launch { runCatching { api.marcarFavorito(c.id, favorito) } }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }

            if (franjaVisible && especial == null) {
                Spacer(Modifier.width(9.dp))

                // --------------------------------------- la franja de canales, estrecha, a la derecha
                Column(
                    Modifier.width(anchoFranja).fillMaxHeight()
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xEB0E1017))
                        .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(14.dp))
                        .padding(8.dp)
                ) {
                    // Buscar
                    OutlinedTextField(
                        value = busca,
                        onValueChange = { busca = it },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 12.sp, color = Color.White),
                        placeholder = { Text("Buscar", color = JfMuted, fontSize = 12.sp) },
                        leadingIcon = {
                            Icon(Icons.Rounded.Search, null, tint = JfMuted, modifier = Modifier.size(15.dp))
                        },
                        shape = RoundedCornerShape(11.dp),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = JfBlue.copy(alpha = 0.6f),
                            unfocusedBorderColor = Color(0x1FFFFFFF),
                            focusedContainerColor = Color(0x14FFFFFF),
                            unfocusedContainerColor = Color(0x14FFFFFF),
                            cursorColor = JfBlue
                        ),
                        modifier = Modifier.fillMaxWidth().height(48.dp)
                    )

                    Spacer(Modifier.height(6.dp))

                    // La categoría, justo debajo del buscador y con su desplegable
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(11.dp))
                            .background(
                                Brush.horizontalGradient(
                                    listOf(JfPurple.copy(alpha = 0.40f), JfBlue.copy(alpha = 0.26f))
                                )
                            )
                            .border(1.dp, JfBlue.copy(alpha = 0.35f), RoundedCornerShape(11.dp))
                            .clickable { desplegado = !desplegado }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            categoria?.name ?: "Todas",
                            color = Color.White, fontSize = 11.5.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        Icon(
                            if (desplegado) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                            "Elegir categoría", tint = Color.White, modifier = Modifier.size(16.dp)
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    if (desplegado) {
                        // El desplegable, dentro de la propia franja
                        LazyColumn(
                            Modifier.fillMaxWidth().weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(Color(0x14FFFFFF)),
                            contentPadding = PaddingValues(5.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            items(categorias, key = { it.id }) { k ->
                                Text(
                                    k.name,
                                    color = if (k.id == categoriaId) Color.White else Color(0xCCFFFFFF),
                                    fontSize = 11.5.sp,
                                    fontWeight = if (k.id == categoriaId) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (k.id == categoriaId)
                                                Brush.horizontalGradient(
                                                    listOf(JfPurple.copy(alpha = 0.45f), JfBlue.copy(alpha = 0.25f))
                                                )
                                            else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                                        )
                                        .clickable { onCategoria(k.id); desplegado = false; elegido = null }
                                        .padding(horizontal = 8.dp, vertical = 7.dp)
                                )
                            }
                        }
                    } else {
                        when {
                            canales == null -> cargando()
                            filtrados.isEmpty() -> Message(
                                if (busca.isBlank()) "No hay canales" else "Ningún canal se llama así"
                            )
                            else -> LazyColumn(
                                Modifier.fillMaxSize(),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                items(filtrados, key = { it.id }) { c ->
                                    FilaDeFranja(
                                        api = api,
                                        c = c,
                                        puesto = c.id == elegido?.id,
                                        onElegir = { elegido = c; favorito = c.favorite },
                                        onVer = { onCanal(c) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** El visor: el canal elegido en grande, centrado y con el marco de escuadras. */
@Composable
private fun VisorDeCanal(api: JellyfinApi, c: Item?, onVer: () -> Unit) {
    Box(
        Modifier.fillMaxWidth().fillMaxHeight()
            .padding(4.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                Brush.verticalGradient(listOf(Color(0xFF14101E), Color(0xFF071017)))
            )
            .clickable(onClick = onVer),
        contentAlignment = Alignment.Center
    ) {
        MarcoConEscuadras()
        if (c == null) {
            Text("Elige un canal en la lista", color = JfMuted, fontSize = 12.sp)
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ChipDeLogo(api, c, 148.dp, 84.dp)
                Spacer(Modifier.height(14.dp))
                Text(
                    nombreDeCanal(c.name),
                    color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
                programaDeCanal(c.name)?.let {
                    Spacer(Modifier.height(3.dp))
                    Text(it, color = JfMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(16.dp))
                Box(
                    Modifier.size(54.dp).clip(CircleShape).background(JfGradient)
                        .clickable(onClick = onVer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(Icons.Rounded.PlayArrow, "Ver", tint = Color.White, modifier = Modifier.size(28.dp))
                }
            }
        }
    }
}

/** El marco cian con las cuatro escuadras, el mismo que lleva el reproductor. */
@Composable
private fun MarcoConEscuadras() {
    Canvas(Modifier.fillMaxSize().padding(6.dp)) {
        val radio = 16.dp.toPx()
        drawRoundRect(
            color = JfBlue.copy(alpha = 0.22f),
            cornerRadius = CornerRadius(radio, radio),
            style = Stroke(width = 1.dp.toPx())
        )
        val o = 13.dp.toPx()
        val l = 24.dp.toPx()
        val c = JfBlue.copy(alpha = 0.8f)
        val g = 2.dp.toPx()
        val an = size.width
        val al = size.height
        listOf(
            Offset(o, o) to Offset(o + l, o), Offset(o, o) to Offset(o, o + l),
            Offset(an - o, o) to Offset(an - o - l, o), Offset(an - o, o) to Offset(an - o, o + l),
            Offset(o, al - o) to Offset(o + l, al - o), Offset(o, al - o) to Offset(o, al - o - l),
            Offset(an - o, al - o) to Offset(an - o - l, al - o),
            Offset(an - o, al - o) to Offset(an - o, al - o - l)
        ).forEach { (de, a) -> drawLine(c, de, a, strokeWidth = g, cap = StrokeCap.Round) }
    }
}

/** El cartel de debajo del visor: número en degradado, logo y nombre. */
@Composable
private fun CartelDeTv(api: JellyfinApi, c: Item?) {
    if (c == null) return
    val num = numeroDeCanal(c.name)
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (num.isNotBlank()) {
            Text(num, style = TextStyle(brush = JfGradient, fontSize = 24.sp, fontWeight = FontWeight.Black))
            Spacer(Modifier.width(10.dp))
        }
        ChipDeLogo(api, c, 46.dp, 26.dp)
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                nombreDeCanal(c.name),
                color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            programaDeCanal(c.name)?.let {
                Text(it, color = JfMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Una pastilla de la botonera, la misma del reproductor. */
@Composable
private fun PastillaDeTv(
    icono: androidx.compose.ui.graphics.vector.ImageVector,
    texto: String,
    encendida: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        Modifier.height(34.dp).clip(RoundedCornerShape(50))
            .background(if (encendida) JfBlue.copy(alpha = 0.2f) else Color(0x14FFFFFF))
            .border(
                1.dp,
                if (encendida) JfBlue.copy(alpha = 0.65f) else JfBlue.copy(alpha = 0.3f),
                RoundedCornerShape(50)
            )
            .clickable(onClick = onClick)
            .padding(start = 11.dp, end = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(icono, texto, tint = if (encendida) JfBlue else Color.White, modifier = Modifier.size(15.dp))
        Text(
            texto,
            color = if (encendida) JfBlue else Color(0xFFEAEFF6),
            fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1
        )
    }
}

/** La estrella del canal, en degradado cuando ya es de los tuyos. */
@Composable
private fun RedondoDeEstrella(marcado: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(34.dp).clip(CircleShape)
            .then(if (marcado) Modifier.background(JfGradient) else Modifier.background(Color(0x14FFFFFF)))
            .border(1.dp, if (marcado) Color.Transparent else JfBlue.copy(alpha = 0.3f), CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (marcado) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            "Favorito",
            tint = if (marcado) Color(0xFFFFD54F) else Color.White,
            modifier = Modifier.size(18.dp)
        )
    }
}

/** Una fila de la franja: pequeña, con el número, el logo y el nombre en letra menuda. */
@Composable
private fun FilaDeFranja(
    api: JellyfinApi,
    c: Item,
    puesto: Boolean,
    onElegir: () -> Unit,
    onVer: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(
                if (puesto) Brush.horizontalGradient(listOf(Color(0x45AA5CC3), Color(0x3D00A4DC)))
                else Brush.horizontalGradient(listOf(Color(0x0DFFFFFF), Color(0x0DFFFFFF)))
            )
            .border(
                1.dp,
                if (puesto) JfBlue.copy(alpha = 0.55f) else Color.Transparent,
                RoundedCornerShape(9.dp)
            )
            .clickable(onClick = onElegir)
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            numeroDeCanal(c.name),
            color = if (puesto) JfBlue else Color(0xFF8B95A5),
            fontSize = 10.5.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, modifier = Modifier.width(20.dp)
        )
        ChipDeLogo(api, c, 32.dp, 19.dp)
        Column(Modifier.weight(1f)) {
            Text(
                nombreDeCanal(c.name),
                color = Color.White, fontSize = 10.5.sp,
                fontWeight = if (puesto) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            programaDeCanal(c.name)?.let {
                Text(
                    it, color = Color(0xFF7D8796), fontSize = 9.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            Modifier.size(22.dp).clip(CircleShape)
                .background(JfBlue.copy(alpha = 0.16f))
                .border(1.dp, JfBlue.copy(alpha = 0.45f), CircleShape)
                .clickable(onClick = onVer),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.PlayArrow, "Ver", tint = JfBlue, modifier = Modifier.size(13.dp))
        }
    }
}
