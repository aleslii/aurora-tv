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
    val codigo: String = ""
)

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
