package com.aurora.tv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aurora.tv.Item
import com.aurora.tv.JellyfinApi
import kotlinx.coroutines.launch

/**
 * Mis listas: crear, abrir, renombrar, borrar y quitar títulos de dentro.
 *
 * Son las listas de reproducción del propio Jellyfin, así que lo que se haga aquí se ve
 * también en la web y en cualquier otra app. Quitar un título de una lista NO lo borra de
 * la biblioteca: solo lo saca de la lista.
 */
@Composable
fun ListasTab(api: JellyfinApi, onOpen: (Item) -> Unit) {
    var listas by remember { mutableStateOf<List<Item>?>(null) }
    var error by remember { mutableStateOf("") }
    var abierta by remember { mutableStateOf<Item?>(null) }
    var creando by remember { mutableStateOf(false) }
    var recarga by remember { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(recarga) {
        error = ""
        listas = runCatching { api.listas() }.getOrElse { error = it.message ?: "Error"; emptyList() }
    }

    val dentro = abierta
    if (dentro != null) {
        ListaAbierta(api, dentro, onOpen, onCambio = { recarga++ }, onBack = { abierta = null })
        return
    }

    Column(Modifier.fillMaxSize()) {
        BackHeader("Mis listas", null) {
            TvButton("Nueva lista", onClick = { creando = true })
        }
        val l = listas
        when {
            error.isNotBlank() -> Message(error, Bad)
            l == null -> Loading()
            l.isEmpty() -> Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Todavía no tienes ninguna lista.", color = JfText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Una lista es tu propia selección de películas, series o canales. Créala aquí " +
                        "y ve añadiendo títulos desde su ficha, con el botón «Añadir a una lista».",
                    color = JfMuted, fontSize = 14.sp
                )
                Spacer(Modifier.height(6.dp))
                TvButton("Crear mi primera lista", onClick = { creando = true })
            }
            else -> ItemGrid(api, l, onClick = { abierta = it }, clave = "mislistas")
        }
    }

    if (creando) DialogoNombre(
        titulo = "Nueva lista",
        inicial = "",
        onCerrar = { creando = false },
        onHecho = { nombre ->
            creando = false
            scope.launch {
                runCatching { api.crearListaVacia(nombre) }
                Memoria.listas.clear()
                recarga++
            }
        }
    )
}

/** Lo que hay dentro de una lista, con el modo «quitar» para sacar títulos de ella. */
@Composable
private fun ListaAbierta(
    api: JellyfinApi,
    lista: Item,
    onOpen: (Item) -> Unit,
    onCambio: () -> Unit,
    onBack: () -> Unit
) {
    var items by remember(lista.id) { mutableStateOf<List<Item>?>(null) }
    var error by remember(lista.id) { mutableStateOf("") }
    var quitando by remember(lista.id) { mutableStateOf(false) }
    var renombrando by remember(lista.id) { mutableStateOf(false) }
    var borrando by remember(lista.id) { mutableStateOf(false) }
    var nombre by remember(lista.id) { mutableStateOf(lista.name) }
    var recarga by remember(lista.id) { mutableStateOf(0) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(lista.id, recarga) {
        error = ""
        items = runCatching { api.itemsDeLista(lista.id) }.getOrElse { error = it.message ?: "Error"; emptyList() }
    }

    Column(Modifier.fillMaxSize()) {
        BackHeader(nombre, onBack) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SelectChip(if (quitando) "Quitando títulos" else "Quitar títulos", quitando, { quitando = !quitando })
                SelectChip("Renombrar", false, { renombrando = true })
                SelectChip("Borrar lista", false, { borrando = true })
            }
        }
        if (quitando) Text(
            "Toca un título para sacarlo de la lista. No se borra de la biblioteca.",
            color = JfMuted, fontSize = 13.sp,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 4.dp)
        )
        val l = items
        when {
            error.isNotBlank() -> Message(error, Bad)
            l == null -> Loading()
            l.isEmpty() -> Message("Esta lista está vacía. Añade títulos desde su ficha.")
            else -> ItemGrid(
                api, l, clave = "lista:" + lista.id,
                onClick = { i ->
                    if (!quitando) onOpen(i)
                    else scope.launch {
                        val entrada = i.entradaEnLista
                        if (entrada != null) runCatching { api.quitarDeLista(lista.id, listOf(entrada)) }
                        Memoria.listas.clear()
                        recarga++
                        onCambio()
                    }
                }
            )
        }
    }

    if (renombrando) DialogoNombre(
        titulo = "Renombrar la lista",
        inicial = nombre,
        onCerrar = { renombrando = false },
        onHecho = { nuevo ->
            renombrando = false
            nombre = nuevo
            scope.launch {
                runCatching { api.renombrarLista(lista.id, nuevo) }
                Memoria.listas.clear()
                onCambio()
            }
        }
    )

    if (borrando) AlertDialog(
        onDismissRequest = { borrando = false },
        title = { Text("Borrar «$nombre»") },
        text = { Text("Se borra la lista entera. Las películas y series siguen en la biblioteca.") },
        confirmButton = {
            TextButton(onClick = {
                borrando = false
                scope.launch {
                    runCatching { api.borrarLista(lista.id) }
                    Memoria.listas.clear()
                    onCambio()
                    onBack()
                }
            }) { Text("Borrar") }
        },
        dismissButton = { TextButton(onClick = { borrando = false }) { Text("Cancelar") } }
    )
}

@Composable
private fun DialogoNombre(titulo: String, inicial: String, onCerrar: () -> Unit, onHecho: (String) -> Unit) {
    var texto by remember { mutableStateOf(inicial) }
    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text(titulo) },
        text = {
            OutlinedTextField(
                texto, { texto = it },
                label = { Text("Nombre de la lista") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        },
        confirmButton = {
            TextButton(enabled = texto.isNotBlank(), onClick = { onHecho(texto.trim()) }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onCerrar) { Text("Cancelar") } }
    )
}
