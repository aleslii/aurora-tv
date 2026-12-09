package com.aurora.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aurora.tv.Aviso
import com.aurora.tv.Avisos
import kotlinx.coroutines.delay

/**
 * Los avisos del plugin, en pantalla.
 *
 * El plugin manda dos clases y aquí se respetan las dos:
 *
 *  · Con duración (canal caído, «ponte la VPN»…): sale una tarjeta arriba y se va sola.
 *  · Sin duración: sale una ventana con «Aceptar» y no se va hasta que se lee. Son los que el
 *    plugin marca como importantes, y por eso no se pueden ignorar.
 */
@Composable
fun AvisoEnPantalla() {
    val aviso = Avisos.pendientes.firstOrNull() ?: return

    if (aviso.hayQueCerrarlo) {
        AlertDialog(
            onDismissRequest = { Avisos.cierra(aviso) },
            title = { Text(aviso.titulo, fontWeight = FontWeight.Black, fontSize = 22.sp) },
            text = { Text(aviso.texto, fontSize = 16.sp, lineHeight = 23.sp) },
            confirmButton = { TextButton(onClick = { Avisos.cierra(aviso) }) { Text("Aceptar") } }
        )
        return
    }

    LaunchedEffect(aviso.id) {
        delay(aviso.segundos.coerceIn(4, 120) * 1000L)
        Avisos.cierra(aviso)
    }
    TarjetaDeAviso(aviso) { Avisos.cierra(aviso) }
}

/** La tarjeta de arriba, con la marca del aviso y su texto. */
@Composable
fun TarjetaDeAviso(aviso: Aviso, onCerrar: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(18.dp))
                .background(JfSurface2)
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.height(16.dp).clip(RoundedCornerShape(50)).background(JfGradient).padding(horizontal = 6.dp))
                Spacer(Modifier.height(0.dp))
                Text(
                    aviso.titulo.uppercase(),
                    color = JfBlue, fontSize = 12.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp,
                    modifier = Modifier.padding(start = 8.dp)
                )
                Spacer(Modifier.fillMaxWidth(0.01f))
            }
            Spacer(Modifier.height(6.dp))
            Text(aviso.texto, color = Color.White, fontSize = 15.sp, lineHeight = 21.sp)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onCerrar) { Text("Cerrar") }
            }
        }
    }
}
