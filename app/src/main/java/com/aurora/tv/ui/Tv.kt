package com.aurora.tv.ui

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
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aurora.tv.Item
import com.aurora.tv.JellyfinApi

/**
 * LA PANTALLA DE TV, con su estética propia.
 *
 * No se parece a Categorías a propósito: aquí no hay cuadrícula de carátulas, sino lo que uno
 * espera de un mando a distancia: las categorías en una columna a la izquierda y, a la derecha,
 * los canales en filas con su número, su logo y lo que están dando, con un buscador arriba.
 *
 * Categorías sigue igual que siempre, que es donde se navega la biblioteca.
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

    BoxWithConstraints(Modifier.fillMaxSize()) {
        val estrecho = maxWidth < 620.dp
        val anchoColumna = if (estrecho) 136.dp else 236.dp

        Row(Modifier.fillMaxSize().padding(start = 10.dp, end = 10.dp, bottom = 8.dp)) {

            // ------------------------------------------------- las categorías, a la izquierda
            Column(
                Modifier.width(anchoColumna).fillMaxHeight()
                    .clip(RoundedCornerShape(16.dp))
                    .background(Color(0xFF15151C))
            ) {
                Text(
                    "CATEGORÍAS",
                    color = JfMuted, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 1.4.sp,
                    modifier = Modifier.padding(start = 14.dp, top = 13.dp, bottom = 9.dp)
                )
                LazyColumn(
                    contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(categorias, key = { it.id }) { k ->
                        FilaDeCategoria(
                            nombre = k.name,
                            elegida = k.id == categoriaId,
                            estrecho = estrecho
                        ) { onCategoria(k.id) }
                    }
                }
            }

            Spacer(Modifier.width(10.dp))

            // ------------------------------------------------------ los canales, a la derecha
            Column(Modifier.weight(1f).fillMaxHeight()) {
                OutlinedTextField(
                    value = busca,
                    onValueChange = { busca = it },
                    singleLine = true,
                    placeholder = { Text("Buscar canal o número", color = JfMuted, fontSize = 13.sp) },
                    leadingIcon = { Icon(Icons.Rounded.Search, null, tint = JfMuted, modifier = Modifier.size(18.dp)) },
                    shape = RoundedCornerShape(14.dp),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = JfBlue.copy(alpha = 0.7f),
                        unfocusedBorderColor = Color(0x1FFFFFFF),
                        focusedContainerColor = Color(0xFF15151C),
                        unfocusedContainerColor = Color(0xFF15151C),
                        focusedTextColor = Color.White,
                        unfocusedTextColor = Color.White,
                        cursorColor = JfBlue
                    ),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 8.dp)
                )

                when {
                    especial != null -> especial()
                    canales == null -> cargando()
                    else -> {
                        val filtrados = if (busca.isBlank()) canales else canales.filter {
                            it.name.contains(busca.trim(), ignoreCase = true)
                        }
                        if (filtrados.isEmpty()) {
                            Message(if (busca.isBlank()) "No hay canales en esta categoría" else "Ningún canal se llama así")
                        } else {
                            LazyColumn(
                                Modifier.fillMaxSize()
                                    .clip(RoundedCornerShape(16.dp))
                                    .background(Color(0xFF15151C)),
                                contentPadding = PaddingValues(6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp)
                            ) {
                                items(filtrados, key = { it.id }) { c ->
                                    FilaDeCanalDeTv(api, c) { onCanal(c) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/** Una categoría de la columna: su barrita de color cuando está elegida y el nombre. */
@Composable
private fun FilaDeCategoria(nombre: String, elegida: Boolean, estrecho: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(11.dp))
            .background(
                if (elegida) Brush.horizontalGradient(
                    listOf(JfPurple.copy(alpha = 0.45f), JfBlue.copy(alpha = 0.25f))
                ) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
            )
            .clickable(onClick = onClick)
            .padding(start = 8.dp, end = 10.dp, top = 9.dp, bottom = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.width(3.dp).height(if (estrecho) 16.dp else 18.dp).clip(CircleShape)
                .background(if (elegida) JfGradient else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent)))
        )
        Spacer(Modifier.width(8.dp))
        Text(
            nombre,
            color = if (elegida) Color.White else Color(0xCCFFFFFF),
            fontSize = if (estrecho) 12.sp else 13.5.sp,
            fontWeight = if (elegida) FontWeight.Black else FontWeight.Medium,
            maxLines = 2, overflow = TextOverflow.Ellipsis
        )
    }
}

/** Una fila de canal: el número, el logo, el nombre, lo que dan ahora y el botón de ver. */
@Composable
private fun FilaDeCanalDeTv(api: JellyfinApi, c: Item, onClick: () -> Unit) {
    val num = numeroDeCanal(c.name)
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(Color(0x0DFFFFFF))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (num.isNotBlank()) {
            Text(
                num,
                color = JfBlue, fontSize = 15.sp, fontWeight = FontWeight.Black,
                textAlign = TextAlign.Center, maxLines = 1,
                modifier = Modifier.width(34.dp)
            )
        }
        ChipDeLogo(api, c, 52.dp, 30.dp)
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                nombreDeCanal(c.name),
                color = Color.White, fontSize = 13.5.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            programaDeCanal(c.name)?.let {
                Text(it, color = JfMuted, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.width(8.dp))
        Box(
            Modifier.size(30.dp).clip(CircleShape)
                .background(JfBlue.copy(alpha = 0.16f))
                .border(1.dp, JfBlue.copy(alpha = 0.45f), CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.PlayArrow, "Ver", tint = JfBlue, modifier = Modifier.size(17.dp))
        }
    }
}
