package com.aurora.tv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aurora.tv.Item

/**
 * Memoria de la sesión: lo que ya se ha cargado, por dónde se iba y cómo se estaba mirando.
 * Así, al volver atrás de una película o de un canal, la carpeta aparece al instante,
 * en el mismo sitio y con los mismos filtros.
 */
object Memoria {
    val listas = HashMap<String, List<Item>>()
    val scroll = HashMap<String, Int>()
    val filtros = HashMap<String, Filtro>()

    /**
     * En qué categoría de TV se estaba. Va aquí y no en la pantalla porque al abrir un canal
     * la pantalla de TV se deshace entera, y al volver se perdía la categoría: salías a la
     * lista de categorías en vez de quedarte donde estabas para elegir otro canal.
     */
    val categoriaTv = HashMap<String, String>()

    /** El canal que estaba elegido en cada categoría de TV, para encontrarlo al volver. */
    val canalTv = HashMap<String, String>()

    /** La carpeta (p. ej. «Liga») en la que se estaba dentro de cada biblioteca. */
    val rutas = HashMap<String, List<Item>>()

    fun limpiar() {
        categoriaTv.clear()
        canalTv.clear()
        rutas.clear()
        listas.clear()
        scroll.clear()
        filtros.clear()
    }
}

/**
 * Los mismos criterios que ofrece Jellyfin al ordenar una biblioteca, con el nombre que hay
 * que mandarle al servidor: así AURA coloca exactamente igual que la web de Jellyfin.
 */
enum class Orden(val etiqueta: String, val servidor: String) {
    NOMBRE("Nombre", "SortName"),
    EPISODIO("Temporada y episodio", "ParentIndexNumber,IndexNumber,SortName"),
    ESTRENO("Fecha de estreno", "PremiereDate,ProductionYear,SortName"),
    ANADIDO("Fecha de adición", "DateCreated,SortName"),
    /** Series con episodio nuevo delante: el «Fecha de Episodio Añadido» de Jellyfin y Moonfin. */
    EPISODIO_NUEVO("Fecha de Episodio Añadido", "DateLastContentAdded,SortName"),
    JUGADO("Jugado por última vez", "DatePlayed,SortName"),
    VALORACION("Valoración de la comunidad", "CommunityRating,SortName"),
    DURACION("Duración", "Runtime,SortName"),
    ALEATORIO("Aleatorio", "Random")
}

/**
 * Los criterios que tienen sentido con lo que hay en esta carpeta, como en Jellyfin y Moonfin:
 * «Temporada y episodio» solo donde hay episodios, y «Fecha de Episodio Añadido» donde puede
 * haber series (incluso si lo que se está viendo ahora mismo son sus carpetas).
 */
fun ordenesPara(lista: List<Item>): List<Orden> {
    val tipos = lista.map { it.type }.toSet()
    val puedeHaberSeries = "Series" in tipos || "Season" in tipos || lista.any { it.isBrowsable }
    return Orden.entries.filter { o ->
        when (o) {
            Orden.EPISODIO -> "Episode" in tipos
            Orden.EPISODIO_NUEVO -> puedeHaberSeries
            else -> true
        }
    }
}

/** Sección «Filtros» del panel de Jellyfin. */
enum class Marca(val etiqueta: String) {
    SIN_VER("Sin reproducir"),
    EMPEZADO("Reanudables"),
    VISTO("Reproducidos"),
    FAVORITO("Favoritos")
}

/** Cómo se ven las tarjetas (como el selector de vista de Jellyfin). */
enum class Mirada(val etiqueta: String) {
    POSTER("Póster"),
    APAISADA("Apaisada"),
    LISTA("Lista")
}

data class Filtro(
    val orden: Orden = Orden.NOMBRE,
    val desc: Boolean = false,
    val marcas: Set<Marca> = emptySet(),
    val generos: Set<String> = emptySet(),
    val anios: Set<String> = emptySet(),
    val edades: Set<String> = emptySet(),
    /** Tipo de contenido: película, serie, episodio, libro… (los tipos de Jellyfin). */
    val tipos: Set<String> = emptySet(),
    val mirada: Mirada = Mirada.POSTER,
    /** Para que «Aleatorio» no cambie el orden en cada repintado. */
    val semilla: Int = 0
) {
    /** Cuántos filtros están puestos (el orden y la vista no cuentan). */
    val activos: Int get() = marcas.size + generos.size + anios.size + edades.size + tipos.size
}

/** Nombre en cristiano de los tipos de Jellyfin. */
fun nombreTipo(t: String): String = when (t) {
    "Movie" -> "Películas"
    "Series" -> "Series"
    "Season" -> "Temporadas"
    "Episode" -> "Episodios"
    "Book" -> "Libros"
    "BoxSet" -> "Colecciones"
    "Video" -> "Vídeos"
    "TvChannel" -> "Canales"
    "MusicAlbum" -> "Discos"
    "Audio" -> "Canciones"
    else -> t
}

/** Los tipos que de verdad hay en esta lista (solo se ofrece filtrar si hay más de uno). */
fun tiposDe(lista: List<Item>): List<String> =
    lista.filter { !it.isBrowsable }.map { it.type }.filter { it.isNotBlank() }.distinct().sorted()

/** Década de un año: 1998 -> «1990». */
private fun decada(year: Int?): String? = year?.let { ((it / 10) * 10).toString() }

/** Etiqueta de un año o década. */
fun etiquetaAnio(v: String) = if (v.length == 4 && v.endsWith("0")) "$v–${v.toInt() + 9}" else v

/** Los años (o décadas, si hay muchos) que de verdad existen en esta lista. */
fun aniosDe(lista: List<Item>): List<String> {
    val anios = lista.mapNotNull { it.year }.distinct().sortedDescending()
    if (anios.isEmpty()) return emptyList()
    return if (anios.size <= 20) anios.map { it.toString() }
    else anios.mapNotNull { decada(it) }.distinct().sortedDescending()
}

fun generosDe(lista: List<Item>): List<String> =
    lista.flatMap { it.genres }.filter { it.isNotBlank() }.distinct().sorted()

fun edadesDe(lista: List<Item>): List<String> =
    lista.mapNotNull { it.officialRating }.distinct().sorted()

/**
 * Aplica los filtros como en Jellyfin: dentro de una sección vale cualquiera de las casillas
 * marcadas, y entre secciones se tienen que cumplir todas. EL ORDEN NO SE TOCA: lo decide el
 * servidor con los mismos parámetros que la web de Jellyfin, así que la lista llega ya puesta.
 * Las carpetas no se filtran nunca (si no, desaparecerían las secciones de la biblioteca).
 */
fun aplicar(lista: List<Item>, f: Filtro): List<Item> {
    val carpetas = lista.filter { it.isBrowsable }
    var items = lista.filter { !it.isBrowsable }
    if (f.marcas.isNotEmpty()) items = items.filter { i ->
        f.marcas.any { m ->
            when (m) {
                Marca.SIN_VER -> !i.played && i.resumeTicks == 0L
                Marca.EMPEZADO -> i.resumeTicks > 0L && !i.played
                Marca.VISTO -> i.played
                Marca.FAVORITO -> i.favorite
            }
        }
    }
    if (f.generos.isNotEmpty()) items = items.filter { i -> i.genres.any { it in f.generos } }
    if (f.anios.isNotEmpty()) items = items.filter { i -> i.year?.toString() in f.anios || decada(i.year) in f.anios }
    if (f.edades.isNotEmpty()) items = items.filter { it.officialRating in f.edades }
    if (f.tipos.isNotEmpty()) items = items.filter { it.type in f.tipos }

    // Las carpetas van delante; dentro de cada grupo se respeta el orden que mandó el servidor.
    return carpetas + items
}

/** Filtro de esta carpeta, recordado durante la sesión. */
@Composable
fun recordarFiltro(clave: String, inicial: Filtro = Filtro()): MutableState<Filtro> {
    // El orden y la vista elegidos se guardan en el aparato: al cerrar la app y volver a
    // entrar, cada biblioteca o carpeta sigue ordenada como se dejó. (Los filtros de género,
    // año… no se guardan a propósito: al volver otro día se espera ver la biblioteca entera.)
    val guardado = androidx.compose.ui.platform.LocalContext.current
        .getSharedPreferences("aura_orden", android.content.Context.MODE_PRIVATE)
    val estado = remember(clave) {
        mutableStateOf(
            Memoria.filtros[clave] ?: run {
                val t = guardado.getString(clave, null)?.split('|')
                val o = t?.getOrNull(0)?.let { n -> Orden.entries.firstOrNull { it.name == n } }
                val m = t?.getOrNull(2)?.let { n -> Mirada.entries.firstOrNull { it.name == n } }
                if (o == null) inicial else inicial.copy(orden = o, desc = t.getOrNull(1) == "1", mirada = m ?: inicial.mirada)
            }
        )
    }
    LaunchedEffect(clave, estado.value) {
        val f = estado.value
        Memoria.filtros[clave] = f
        val nuevo = f.orden.name + "|" + (if (f.desc) "1" else "0") + "|" + f.mirada.name
        if (guardado.getString(clave, null) != nuevo &&
            (guardado.contains(clave) || f.orden != inicial.orden || f.desc != inicial.desc || f.mirada != inicial.mirada)
        ) guardado.edit().putString(clave, nuevo).apply()
    }
    return estado
}

/**
 * Barra de la biblioteca, como la de Jellyfin: botón de ordenar, botón de filtros (con el número
 * de filtros puestos) y selector de vista. Debajo, los filtros puestos se pueden quitar de uno en uno.
 */
@Composable
fun BarraFiltros(
    lista: List<Item>, filtro: Filtro, onCambio: (Filtro) -> Unit, soloSimbolos: Boolean = false,
    /** Si no es null, la fila empieza con «Carpetas / Todo» (true = se está en Carpetas). */
    carpetas: Boolean? = null, onCarpetas: (Boolean) -> Unit = {}
) {
    var orden by remember { mutableStateOf(false) }
    var filtros by remember { mutableStateOf(false) }
    var vista by remember { mutableStateOf(false) }
    // En la tele, como en Jellyfin: tres símbolos redondos (ordenar, filtrar, vista) junto al
    // título, sin fila propia. El de filtrar se enciende cuando hay algún filtro puesto.
    if (soloSimbolos) Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
        BotonBarra(Icons.Rounded.SwapVert, "", false) { orden = true }
        BotonBarra(Icons.Rounded.FilterList, if (filtro.activos > 0) filtro.activos.toString() else "", filtro.activos > 0) { filtros = true }
        BotonBarra(Icons.Rounded.GridView, "", false) { vista = true }
    } else Encogida(400.dp) { LazyRow(
        // Esta fila es secundaria: va más pequeña que la de carpetas para no competir con ella
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (carpetas != null) {
            item { SelectChip("Carpetas", carpetas, { onCarpetas(true) }, chico = true) }
            item { SelectChip("Todo", !carpetas, { onCarpetas(false) }, chico = true) }
        }
        item {
            BotonBarra(Icons.Rounded.SwapVert, filtro.orden.etiqueta + if (filtro.desc) "  ↓" else "  ↑", false) { orden = true }
        }
        item {
            BotonBarra(Icons.Rounded.FilterList, if (filtro.activos > 0) "Filtros (${filtro.activos})" else "Filtros", filtro.activos > 0) { filtros = true }
        }
        item { BotonBarra(Icons.Rounded.GridView, filtro.mirada.etiqueta, false) { vista = true } }
        items(filtro.marcas.toList()) { m -> SelectChip("${m.etiqueta}  ✕", true, { onCambio(filtro.copy(marcas = filtro.marcas - m)) }) }
        items(filtro.generos.toList()) { g -> SelectChip("$g  ✕", true, { onCambio(filtro.copy(generos = filtro.generos - g)) }) }
        items(filtro.anios.toList()) { a -> SelectChip("${etiquetaAnio(a)}  ✕", true, { onCambio(filtro.copy(anios = filtro.anios - a)) }) }
        items(filtro.edades.toList()) { e -> SelectChip("$e  ✕", true, { onCambio(filtro.copy(edades = filtro.edades - e)) }) }
        items(filtro.tipos.toList()) { t -> SelectChip(nombreTipo(t) + "  ✕", true, { onCambio(filtro.copy(tipos = filtro.tipos - t)) }) }
    } }

    if (orden) AlertDialog(
        onDismissRequest = { orden = false },
        title = { Text("Ordenar por") },
        text = {
            Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
                ordenesPara(lista).forEach { o ->
                    Opcion(o.etiqueta, filtro.orden == o, redonda = true) {
                        onCambio(filtro.copy(orden = o, semilla = if (o == Orden.ALEATORIO) filtro.semilla + 1 else filtro.semilla))
                    }
                }
                Apartado("Sentido")
                Opcion("Ascendente", !filtro.desc, redonda = true) { onCambio(filtro.copy(desc = false)) }
                Opcion("Descendente", filtro.desc, redonda = true) { onCambio(filtro.copy(desc = true)) }
            }
        },
        confirmButton = { TextButton(onClick = { orden = false }) { Text("Hecho") } }
    )

    if (filtros) {
        val generos = remember(lista) { generosDe(lista) }
        val anios = remember(lista) { aniosDe(lista) }
        val edades = remember(lista) { edadesDe(lista) }
        AlertDialog(
            onDismissRequest = { filtros = false },
            title = { Text("Filtros") },
            text = {
                Column(Modifier.heightIn(max = 430.dp).verticalScroll(rememberScrollState())) {
                    Marca.entries.forEach { m ->
                        Opcion(m.etiqueta, m in filtro.marcas) {
                            onCambio(filtro.copy(marcas = if (m in filtro.marcas) filtro.marcas - m else filtro.marcas + m))
                        }
                    }
                    if (generos.isNotEmpty()) {
                        Apartado("Géneros")
                        generos.forEach { g ->
                            Opcion(g, g in filtro.generos) {
                                onCambio(filtro.copy(generos = if (g in filtro.generos) filtro.generos - g else filtro.generos + g))
                            }
                        }
                    }
                    if (anios.isNotEmpty()) {
                        Apartado("Años")
                        anios.forEach { a ->
                            Opcion(etiquetaAnio(a), a in filtro.anios) {
                                onCambio(filtro.copy(anios = if (a in filtro.anios) filtro.anios - a else filtro.anios + a))
                            }
                        }
                    }
                    val tipos = tiposDe(lista)
                    if (tipos.size > 1) {
                        Apartado("Tipo")
                        tipos.forEach { t ->
                            Opcion(nombreTipo(t), t in filtro.tipos) {
                                onCambio(filtro.copy(tipos = if (t in filtro.tipos) filtro.tipos - t else filtro.tipos + t))
                            }
                        }
                    }
                    if (edades.isNotEmpty()) {
                        Apartado("Clasificación por edades")
                        edades.forEach { e ->
                            Opcion(e, e in filtro.edades) {
                                onCambio(filtro.copy(edades = if (e in filtro.edades) filtro.edades - e else filtro.edades + e))
                            }
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { filtros = false }) { Text("Hecho") } },
            dismissButton = {
                TextButton(onClick = { onCambio(Filtro(orden = filtro.orden, desc = filtro.desc, mirada = filtro.mirada, semilla = filtro.semilla)) }) {
                    Text("Quitar filtros")
                }
            }
        )
    }

    if (vista) AlertDialog(
        onDismissRequest = { vista = false },
        title = { Text("Cómo se ve") },
        text = {
            Column {
                Mirada.entries.forEach { m ->
                    Opcion(m.etiqueta, filtro.mirada == m, redonda = true) { onCambio(filtro.copy(mirada = m)); vista = false }
                }
            }
        },
        confirmButton = { TextButton(onClick = { vista = false }) { Text("Hecho") } }
    )
}

/** Botón de la barra: icono + texto, se marca cuando hay algo puesto. */
@Composable
private fun BotonBarra(icono: androidx.compose.ui.graphics.vector.ImageVector, texto: String, marcado: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(50)
    Row(
        Modifier.clip(shape)
            .then(if (marcado) Modifier.background(JfGradient) else Modifier.background(JfSurface2))
            .then(if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable { onClick() }
            .padding(horizontal = if (texto.isEmpty()) 10.dp else 11.dp, vertical = if (texto.isEmpty()) 10.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icono, null, tint = if (marcado) Color.White else JfText, modifier = Modifier.size(15.dp))
        if (texto.isNotEmpty()) {
            Spacer(Modifier.width(5.dp))
            Text(texto, color = if (marcado) Color.White else JfText, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
        }
    }
}

/** Fila con casilla (cuadrada = varias a la vez, redonda = una sola), como el panel de Jellyfin. */
@Composable
private fun Opcion(texto: String, marcado: Boolean, redonda: Boolean = false, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .then(if (focused) Modifier.background(JfSurface2) else Modifier)
            .then(if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable { onClick() }
            .padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier.size(22.dp)
                .clip(if (redonda) CircleShape else RoundedCornerShape(5.dp))
                .then(if (marcado) Modifier.background(JfGradient) else Modifier.background(JfSurface))
                .border(if (marcado) 0.dp else 2.dp, JfMuted, if (redonda) CircleShape else RoundedCornerShape(5.dp)),
            contentAlignment = Alignment.Center
        ) {
            if (marcado) Icon(Icons.Rounded.Check, null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
        Spacer(Modifier.width(12.dp))
        Text(texto, color = JfText, fontSize = 15.sp)
    }
}

@Composable
private fun Apartado(texto: String) {
    Text(texto, color = JfMuted, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
}
