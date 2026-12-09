package com.aurora.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Lo que no se puede reproducir en ESTE aparato, contado como es debido.
 *
 * AURA reproduce siempre en directo: nunca le pide al servidor que convierta nada. Esa es la
 * decisión de fondo y es la que mantiene al servidor libre y la imagen intacta. La contrapartida
 * es que, cuando un aparato no puede con algo, hay que decirlo — y decirlo bien, no con un
 * diálogo gris del sistema.
 *
 * Este panel dice tres cosas, en este orden: QUÉ no se puede, POR QUÉ (en cristiano, un punto
 * por motivo) y QUÉ se puede hacer.
 */
data class Incompatibilidad(
    /** El título de lo que se intentaba abrir. */
    val que: String,
    /** Una línea: «Este aparato no puede con este vídeo». */
    val resumen: String,
    /** Los motivos concretos, uno por línea. */
    val puntos: List<String>,
    /** Qué puede hacer la persona. Si está vacío, se pone el de siempre. */
    val salida: String = ""
)

@Composable
fun PanelIncompatible(i: Incompatibilidad, onCerrar: () -> Unit) {
    val compact = LocalCompact.current
    Box(
        Modifier.fillMaxSize().background(Color(0xCC000000)).clickable(onClick = onCerrar),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .widthIn(max = 560.dp)
                .padding(horizontal = if (compact) 16.dp else 32.dp)
                .clip(RoundedCornerShape(26.dp))
                .background(JfSurface)
                .border(1.dp, Color(0x22FFFFFF), RoundedCornerShape(26.dp))
                // El clic de dentro no cierra: solo el de fuera y el botón
                .clickable(enabled = false) {}
        ) {
            // Franja de arriba: el degradado de la marca y la etiqueta roja
            Box(Modifier.fillMaxWidth().height(5.dp).background(JfGradient))
            Column(Modifier.padding(horizontal = 22.dp, vertical = 20.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "NO COMPATIBLE",
                        color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Bad).padding(horizontal = 11.dp, vertical = 4.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        "EN ESTE APARATO",
                        color = JfMuted, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.sp
                    )
                    Spacer(Modifier.weight(1f))
                    Box(
                        Modifier.size(30.dp).clip(RoundedCornerShape(50)).background(JfSurface2).clickable(onClick = onCerrar),
                        contentAlignment = Alignment.Center
                    ) { Icon(Icons.Rounded.Close, "Cerrar", tint = JfText, modifier = Modifier.size(17.dp)) }
                }

                Spacer(Modifier.height(14.dp))
                Text(
                    i.resumen,
                    color = Color.White,
                    fontSize = if (compact) 21.sp else 25.sp,
                    fontWeight = FontWeight.Black,
                    lineHeight = if (compact) 26.sp else 30.sp
                )
                if (i.que.isNotBlank()) {
                    Spacer(Modifier.height(4.dp))
                    Text(i.que, color = JfMuted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }

                if (i.puntos.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Column(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(JfBg)
                            .heightIn(max = 230.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        i.puntos.forEach { p ->
                            Row(verticalAlignment = Alignment.Top) {
                                Text("✕", color = Bad, fontSize = 14.sp, fontWeight = FontWeight.Black)
                                Spacer(Modifier.width(10.dp))
                                Text(p, color = JfText, fontSize = 14.sp, lineHeight = 20.sp)
                            }
                        }
                    }
                }

                Spacer(Modifier.height(16.dp))
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(JfSurface2).padding(13.dp),
                    verticalAlignment = Alignment.Top
                ) {
                    Box(Modifier.width(3.dp).height(34.dp).clip(RoundedCornerShape(50)).background(JfGradient))
                    Spacer(Modifier.width(11.dp))
                    Text(
                        i.salida.ifBlank {
                            "AURA reproduce siempre tal cual, sin pedirle al servidor que lo convierta: " +
                                "así la imagen llega intacta y el servidor se queda libre. Prueba en otro aparato " +
                                "o pídele a tu proveedor una versión compatible."
                        },
                        color = JfMuted, fontSize = 13.sp, lineHeight = 19.sp
                    )
                }

                Spacer(Modifier.height(16.dp))
                TvButton("Entendido", onClick = onCerrar, modifier = Modifier.fillMaxWidth())
            }
        }
    }
}
