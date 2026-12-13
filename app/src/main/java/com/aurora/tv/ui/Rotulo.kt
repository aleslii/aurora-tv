package com.aurora.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.WifiOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * EL RÓTULO DE DIAGNÓSTICO («la cadena»).
 *
 * Cuando algo no se puede reproducir, AURA no enseña un código: explica QUÉ pasa y DE QUIÉN es
 * el problema con una cadena de tres eslabones (la película → AURA → tu tele) que marca en rojo
 * dónde se corta, y ofrece el arreglo en un botón si lo hay.
 *
 *  · ámbar: tiene arreglo (botón principal en degradado);
 *  · rojo:  imposible en este aparato (solo queda volver).
 */
class Rotulo(
    val rojo: Boolean,
    /** "audio", "video", "red" o "nada". */
    val icono: String,
    val titulo: String,
    /** El trozo del título que va resaltado. */
    val resalta: String,
    val texto: String,
    /** Los eslabones: rótulo, dato principal y detalle. El ÚLTIMO es el que falla. Vacío = sin cadena. */
    val nodos: List<Triple<String, String, String>>,
    val principal: String,
    val alPrincipal: () -> Unit,
    val secundario: String? = null,
    val alSecundario: () -> Unit = {},
    /** La letra pequeña para soporte: el código exacto del fallo. */
    val codigo: String = "",
    /**
     * Cómo se pinta, según lo que haya pasado:
     *  · 'A' la cadena: un eslabón falla y (casi siempre) tiene arreglo: el sonido, el panel;
     *  · 'B' la ficha comparada: imposible en este aparato; se ve línea a línea qué no casa;
     *  · 'C' la cinta inferior: algo pasajero (la red, el servidor), sin tapar la pantalla.
     */
    val estilo: Char = 'A',
    /** Para el estilo B: qué, lo que pide el vídeo, lo que da el aparato y si casa. */
    val tabla: List<LineaDeRotulo> = emptyList(),
    /** La etiqueta de arriba en el estilo B («IMPOSIBLE REPRODUCIR»). */
    val etiqueta: String = ""
)

class LineaDeRotulo(val que: String, val video: String, val aparato: String, val ok: Boolean)

private val Ambar = Color(0xFFFFB020)
private val Rojo = Color(0xFFFF4655)
private val Verde = Color(0xFF3CDC96)

/** [elegido]: qué botón lleva el foco del mando (0 el principal, 1 el secundario). */
@Composable
fun RotuloDeAura(r: Rotulo, elegido: Int = 0, pideFoco: Boolean = false) {
    val tono = if (r.rojo) Rojo else Ambar
    // Fuera del reproductor (en la ficha) el botón principal coge el foco de verdad
    val foco = remember { androidx.compose.ui.focus.FocusRequester() }
    if (pideFoco) LaunchedEffect(r) { runCatching { foco.requestFocus() } }
    if (r.estilo == 'B') { RotuloComparado(r, tono, elegido, foco); return }
    if (r.estilo == 'C') { RotuloEnCinta(r, tono, elegido, foco); return }

    Box(
        Modifier.fillMaxSize()
            .background(
                Brush.radialGradient(listOf(Color(0xE6101320), Color(0xF505060A)), radius = 1400f)
            )
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(Modifier.padding(horizontal = 18.dp, vertical = 14.dp)) {
            val ancho = maxWidth >= 620.dp
            val forma = RoundedCornerShape(if (ancho) 26.dp else 20.dp)
            Column(
                Modifier.widthIn(max = 860.dp)
                    .shadow(30.dp, forma, ambientColor = JfBlue, spotColor = JfPurple)
                    .clip(forma)
                    .background(Brush.verticalGradient(listOf(Color(0xFA161822), Color(0xFC0A0B11))))
                    .border(1.5.dp, Brush.linearGradient(listOf(JfPurple.copy(alpha = 0.75f), JfBlue.copy(alpha = 0.55f))), forma)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = if (ancho) 34.dp else 20.dp, vertical = if (ancho) 28.dp else 20.dp)
            ) {
                // ---- cabecera: el aro con el icono y la frase
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val aro = if (ancho) 84.dp else 60.dp
                    Box(
                        Modifier.size(aro)
                            .shadow(18.dp, CircleShape, ambientColor = tono, spotColor = tono)
                            .clip(CircleShape)
                            .background(Brush.radialGradient(listOf(tono.copy(alpha = 0.26f), Color(0xFF12131B))))
                            .border(3.dp, Brush.sweepGradient(listOf(tono, Color(0xFFFF7A45), tono)), CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            when (r.icono) {
                                "audio" -> Icons.Rounded.VolumeOff
                                "video" -> Icons.Rounded.Tv
                                "red" -> Icons.Rounded.WifiOff
                                else -> Icons.Rounded.Block
                            },
                            null, tint = tono, modifier = Modifier.size(aro * 0.46f)
                        )
                    }
                    Spacer(Modifier.width(if (ancho) 22.dp else 14.dp))
                    Column(Modifier.weight(1f)) {
                        val i = if (r.resalta.isBlank()) -1 else r.titulo.indexOf(r.resalta)
                        Text(
                            buildAnnotatedString {
                                if (i < 0) append(r.titulo) else {
                                    append(r.titulo.substring(0, i))
                                    withStyle(SpanStyle(color = if (r.rojo) Rojo else JfBlue)) { append(r.resalta) }
                                    append(r.titulo.substring(i + r.resalta.length))
                                }
                            },
                            color = Color.White, fontWeight = FontWeight.Black,
                            fontSize = if (ancho) 27.sp else 20.sp, lineHeight = if (ancho) 32.sp else 25.sp
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            r.texto, color = Color(0xFFC3CAD8),
                            fontSize = if (ancho) 15.5.sp else 14.sp, lineHeight = if (ancho) 22.sp else 20.sp
                        )
                    }
                }

                // ---- la cadena
                if (r.nodos.isNotEmpty()) {
                    Spacer(Modifier.height(if (ancho) 24.dp else 16.dp))
                    if (ancho) {
                        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
                            r.nodos.forEachIndexed { n, nodo ->
                                val falla = n == r.nodos.lastIndex
                                if (n > 0) Enlace(falla, Modifier.width(58.dp))
                                Eslabon(nodo, falla, Modifier.weight(1f).fillMaxHeight())
                            }
                        }
                    } else {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            r.nodos.forEachIndexed { n, nodo ->
                                val falla = n == r.nodos.lastIndex
                                if (n > 0) Enlace(falla, Modifier.height(26.dp), vertical = true)
                                Eslabon(nodo, falla, Modifier.fillMaxWidth())
                            }
                        }
                    }
                }

                // ---- los botones y la letra pequeña
                Spacer(Modifier.height(if (ancho) 24.dp else 18.dp))
                @Composable
                fun botones() {
                    BotonDeRotulo(r.principal, true, elegido == 0, r.alPrincipal, Modifier.focusRequester(foco))
                    if (r.secundario != null) BotonDeRotulo(r.secundario, false, elegido == 1, r.alSecundario)
                }
                if (ancho) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        botones()
                        Spacer(Modifier.weight(1f))
                        Text(
                            r.codigo, color = Color(0xFF6F7889), fontSize = 10.5.sp, lineHeight = 15.sp,
                            fontFamily = FontFamily.Monospace, modifier = Modifier.widthIn(max = 300.dp)
                        )
                    }
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        botones()
                        if (r.codigo.isNotBlank()) Text(
                            r.codigo, color = Color(0xFF6F7889), fontSize = 10.sp, lineHeight = 14.sp,
                            fontFamily = FontFamily.Monospace
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Eslabon(nodo: Triple<String, String, String>, falla: Boolean, modifier: Modifier) {
    val forma = RoundedCornerShape(16.dp)
    Column(
        modifier
            .then(if (falla) Modifier.shadow(14.dp, forma, ambientColor = Rojo, spotColor = Rojo) else Modifier)
            .clip(forma)
            .background(if (falla) Color(0xFF2A1218) else Color(0xFF1B1D27))
            .border(1.5.dp, if (falla) Rojo else Verde.copy(alpha = 0.55f), forma)
            .padding(horizontal = 14.dp, vertical = 12.dp)
    ) {
        Text(
            nodo.first.uppercase(), color = if (falla) Color(0xFFFF9AA3) else Color(0xFF8D96A8),
            fontSize = 10.5.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp
        )
        Spacer(Modifier.height(4.dp))
        Text(nodo.second, color = Color.White, fontSize = 15.5.sp, fontWeight = FontWeight.Black, lineHeight = 19.sp)
        if (nodo.third.isNotBlank()) Text(nodo.third, color = Color(0xFFAAB2C2), fontSize = 12.5.sp, lineHeight = 16.sp)
    }
}

/** La unión entre dos eslabones: verde con ✓ si pasa, roja con ✕ si ahí se corta. */
@Composable
private fun Enlace(corta: Boolean, modifier: Modifier, vertical: Boolean = false) {
    val color = if (corta) Rojo else Verde
    Box(modifier, contentAlignment = Alignment.Center) {
        Box(
            (if (vertical) Modifier.width(3.dp).fillMaxHeight() else Modifier.height(3.dp).fillMaxWidth())
                .background(color.copy(alpha = if (corta) 0.55f else 1f))
        )
        Box(
            Modifier.size(24.dp)
                .then(if (corta) Modifier.shadow(10.dp, CircleShape, ambientColor = Rojo, spotColor = Rojo) else Modifier)
                .clip(CircleShape).background(color),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                if (corta) Icons.Rounded.Close else Icons.Rounded.Check, null,
                tint = if (corta) Color.White else Color(0xFF06281A), modifier = Modifier.size(16.dp)
            )
        }
    }
}

@Composable
private fun BotonDeRotulo(texto: String, principal: Boolean, elegido: Boolean, onClick: () -> Unit, modifier: Modifier = Modifier) {
    var conFoco by remember { mutableStateOf(false) }
    val enfocado = elegido || conFoco
    val forma = RoundedCornerShape(50)
    Box(
        modifier
            .onFocusChanged { conFoco = it.isFocused }
            .then(if (principal) Modifier.shadow(if (enfocado) 22.dp else 12.dp, forma, ambientColor = JfBlue, spotColor = JfBlue) else Modifier)
            .clip(forma)
            .then(if (principal) Modifier.background(JfGradient) else Modifier.background(Color(0x14FFFFFF)))
            .border(
                if (enfocado) 3.dp else if (principal) 2.dp else 1.5.dp,
                if (enfocado || principal) Color.White else Color(0x38FFFFFF), forma
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 22.dp, vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(texto, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Black, maxLines = 1)
    }
}


/** El título con su trozo resaltado. */
@Composable
private fun TituloDeRotulo(r: Rotulo, grande: Int, linea: Int) {
    val i = if (r.resalta.isBlank()) -1 else r.titulo.indexOf(r.resalta)
    Text(
        buildAnnotatedString {
            if (i < 0) append(r.titulo) else {
                append(r.titulo.substring(0, i))
                withStyle(SpanStyle(color = if (r.rojo) Rojo else JfBlue)) { append(r.resalta) }
                append(r.titulo.substring(i + r.resalta.length))
            }
        },
        color = Color.White, fontWeight = FontWeight.Black, fontSize = grande.sp, lineHeight = linea.sp
    )
}

/** ESTILO B · la ficha comparada: titular a un lado y, al otro, la tabla «el vídeo / tu aparato». */
@Composable
private fun RotuloComparado(r: Rotulo, tono: Color, elegido: Int, foco: androidx.compose.ui.focus.FocusRequester) {
    Box(
        Modifier.fillMaxSize()
            .background(Brush.radialGradient(listOf(Color(0xF0101320), Color(0xFA05060A)), radius = 1500f))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {},
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(Modifier.padding(horizontal = 22.dp, vertical = 16.dp)) {
            val ancho = maxWidth >= 700.dp
            val titular: @Composable () -> Unit = {
                if (r.etiqueta.isNotBlank()) {
                    Text(
                        r.etiqueta.uppercase(), color = if (r.rojo) Color(0xFFFF9AA3) else Color(0xFFFFCF73),
                        fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(tono.copy(alpha = 0.14f))
                            .border(1.5.dp, tono, RoundedCornerShape(50)).padding(horizontal = 12.dp, vertical = 5.dp)
                    )
                    Spacer(Modifier.height(14.dp))
                }
                TituloDeRotulo(r, if (ancho) 34 else 23, if (ancho) 39 else 28)
                Spacer(Modifier.height(10.dp))
                Text(r.texto, color = Color(0xFFC3CAD8), fontSize = if (ancho) 16.sp else 14.sp, lineHeight = if (ancho) 23.sp else 20.sp)
                Spacer(Modifier.height(if (ancho) 22.dp else 16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    BotonDeRotulo(r.principal, true, elegido == 0, r.alPrincipal, Modifier.focusRequester(foco))
                    if (r.secundario != null) BotonDeRotulo(r.secundario, false, elegido == 1, r.alSecundario)
                }
            }
            val tabla: @Composable (Modifier) -> Unit = { m ->
                val forma = RoundedCornerShape(22.dp)
                Column(
                    m.shadow(24.dp, forma, ambientColor = tono, spotColor = JfPurple).clip(forma)
                        .background(Brush.verticalGradient(listOf(Color(0xF2181A25), Color(0xF80B0C12))))
                        .border(1.5.dp, Color(0x24FFFFFF), forma).padding(14.dp)
                ) {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp)) {
                        Spacer(Modifier.width(74.dp))
                        Text("EL VÍDEO", color = Color(0xFF8D96A8), fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp, modifier = Modifier.weight(1f))
                        Text("ESTE APARATO", color = Color(0xFF8D96A8), fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.3.sp, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(22.dp))
                    }
                    r.tabla.forEach { l ->
                        val f = RoundedCornerShape(12.dp)
                        Row(
                            Modifier.fillMaxWidth().padding(vertical = 3.dp)
                                .then(if (l.ok) Modifier else Modifier.shadow(10.dp, f, ambientColor = Rojo, spotColor = Rojo))
                                .clip(f).background(if (l.ok) Color(0x0DFFFFFF) else Color(0xFF2A1218))
                                .then(if (l.ok) Modifier else Modifier.border(1.5.dp, Rojo, f))
                                .padding(horizontal = 10.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(l.que, color = Color(0xFF8D96A8), fontSize = 12.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(72.dp))
                            Text(l.video, color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Black, lineHeight = 17.sp, modifier = Modifier.weight(1f))
                            Text(
                                l.aparato, color = if (l.ok) Color(0xFFC3CAD8) else Color(0xFFFF9AA3), fontSize = 13.5.sp,
                                fontWeight = if (l.ok) FontWeight.Medium else FontWeight.Black, lineHeight = 17.sp, modifier = Modifier.weight(1f)
                            )
                            Icon(if (l.ok) Icons.Rounded.Check else Icons.Rounded.Close, null, tint = if (l.ok) Verde else Rojo, modifier = Modifier.size(20.dp))
                        }
                    }
                    if (r.codigo.isNotBlank()) Text(
                        r.codigo, color = Color(0xFF6F7889), fontSize = 10.sp, lineHeight = 14.sp,
                        fontFamily = FontFamily.Monospace, modifier = Modifier.padding(start = 8.dp, top = 8.dp, end = 8.dp)
                    )
                }
            }
            if (ancho) Row(Modifier.widthIn(max = 1000.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1.25f)) { titular() }
                Spacer(Modifier.width(30.dp))
                tabla(Modifier.weight(1f))
            } else Column(Modifier.verticalScroll(rememberScrollState())) {
                titular()
                Spacer(Modifier.height(18.dp))
                tabla(Modifier.fillMaxWidth())
            }
        }
    }
}

/** ESTILO C · la cinta inferior: el aviso abajo, con su línea de luz, sin tapar la pantalla. */
@Composable
private fun RotuloEnCinta(r: Rotulo, tono: Color, elegido: Int, foco: androidx.compose.ui.focus.FocusRequester) {
    Box(
        Modifier.fillMaxSize().background(Color(0x66000000))
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
    ) {
        BoxWithConstraints(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xEB05060A), Color(0xFF05060A))))
                .padding(start = 26.dp, end = 26.dp, top = 40.dp, bottom = 24.dp)
        ) {
            val ancho = maxWidth >= 640.dp
            Column {
                Box(
                    Modifier.fillMaxWidth().height(4.dp).shadow(12.dp, RoundedCornerShape(2.dp), ambientColor = tono, spotColor = tono)
                        .clip(RoundedCornerShape(2.dp))
                        .background(Brush.horizontalGradient(listOf(tono, Color(0xFFFF7A45), Color.Transparent)))
                )
                Spacer(Modifier.height(16.dp))
                val botones: @Composable () -> Unit = {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        BotonDeRotulo(r.principal, true, elegido == 0, r.alPrincipal, Modifier.focusRequester(foco))
                        if (r.secundario != null) BotonDeRotulo(r.secundario, false, elegido == 1, r.alSecundario)
                    }
                }
                val frase: @Composable () -> Unit = {
                    TituloDeRotulo(r, if (ancho) 24 else 19, if (ancho) 29 else 24)
                    Spacer(Modifier.height(4.dp))
                    Text(r.texto, color = Color(0xFFC3CAD8), fontSize = if (ancho) 14.5.sp else 13.5.sp, lineHeight = 20.sp)
                    if (r.codigo.isNotBlank()) Text(
                        r.codigo.replace("\n", " · "), color = Color(0xFF6F7889), fontSize = 10.sp,
                        fontFamily = FontFamily.Monospace, modifier = Modifier.padding(top = 6.dp)
                    )
                }
                if (ancho) Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { frase() }
                    Spacer(Modifier.width(20.dp))
                    botones()
                } else {
                    frase()
                    Spacer(Modifier.height(12.dp))
                    botones()
                }
            }
        }
    }
}
