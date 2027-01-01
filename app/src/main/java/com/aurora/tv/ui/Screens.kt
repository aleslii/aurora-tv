package com.aurora.tv.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aurora.tv.Avisos
import com.aurora.tv.BuildConfig
import com.aurora.tv.DeviceCaps
import com.aurora.tv.Item
import com.aurora.tv.JellyfinApi
import com.aurora.tv.LectorActivity
import com.aurora.tv.Libro
import com.aurora.tv.M3u
import com.aurora.tv.M3uChannel
import com.aurora.tv.MediaSource
import com.aurora.tv.PlayerActivity
import com.aurora.tv.Prefs
import com.aurora.tv.Stream
import com.aurora.tv.Vpn
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// ===================================================================== reproducir (siempre directo)
/** Pide la fuente, comprueba el aparato y, si puede, reproduce. Si no, avisa y NO reproduce. */
suspend fun playItem(
    ctx: Context,
    api: JellyfinApi,
    item: Item,
    fromStart: Boolean,
    onProblem: (String) -> Unit,
    // Los canales del panel NO llegan como «TvChannel»: el plugin los publica como películas.
    // Mirando solo el tipo, un canal entraba al reproductor como si fuera una peli, se quedaba
    // sin el motor de directo Y encima salían a la vez los mandos del reproductor y los de
    // AURA, uno encima de otro. Por eso se mira si es canal de verdad.
    live: Boolean = esCanal(item),
    /** El nombre de la categoría del canal, para enseñarlo en la lista de zapeo. */
    categoria: String = "",
    /** La fuente que la ficha ya pidió: así no se vuelve a preguntar al panel (cada pregunta cuesta un turno). */
    fuente: MediaSource? = null
) {
    try {
        val ms = fuente ?: api.playbackInfo(item.id)
        val r = DeviceCaps.check(ctx, ms)
        if (!r.ok) {
            onProblem("${r.resumen}\n\n" + r.problemas.joinToString("\n") { "• $it" } + "\n\nNo se reproduce y no se pide al servidor que lo convierta.")
            return
        }
        PlayerActivity.currentSource = ms
        val title = if (item.seriesName != null) "${item.seriesName} - ${item.name}" else item.name
        // Canales en .strm: la dirección original se abre tal cual, sin pasar por el servidor
        val remote = ms.path?.takeIf { (ms.protocol ?: "").equals("Http", true) && (it.startsWith("http://") || it.startsWith("https://")) }
        val url = remote ?: api.directStreamUrl(item.id, ms)
        // Red de seguridad: si la dirección es la de un canal del panel (…/14545.m3u8) es
        // directo, venga el elemento de donde venga.
        val directo = live || Stream.esCanal(url)
        PlayerActivity.start(
            ctx, url, title, item.id, live = directo,
            startMs = if (fromStart || directo) 0L else item.resumeTicks / 10_000,
            // Con la categoría del canal, el reproductor puede cargar sus vecinos y zapear
            padreId = if (directo) item.parentId else null,
            categoria = if (directo) categoria else ""
        )
    } catch (e: Exception) {
        onProblem(e.message ?: "No se ha podido abrir.")
    }
}

fun openBook(ctx: Context, api: JellyfinApi, item: Item) {
    val ext = (item.container ?: "").lowercase()
    val mime = when (ext) {
        "pdf" -> "application/pdf"
        "epub" -> "application/epub+zip"
        "mobi", "azw3" -> "application/x-mobipocket-ebook"
        "cbz" -> "application/vnd.comicbook+zip"
        else -> "*/*"
    }
    try {
        ctx.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(api.downloadUrl(item.id)), mime).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (e: ActivityNotFoundException) {
        Toast.makeText(ctx, "Instala un lector de ${if (ext.isBlank()) "libros" else ext.uppercase()} para abrir este libro.", Toast.LENGTH_LONG).show()
    }
}

/** Lo que entró en la biblioteca hace menos de diez días se marca como nuevo. */
fun esNuevo(i: Item): Boolean {
    val f = i.dateCreated ?: return false
    return runCatching {
        val dias = (System.currentTimeMillis() - java.time.Instant.parse(f.take(19) + "Z").toEpochMilli()) / 86_400_000
        dias in 0..9 && !i.isBrowsable && i.type != "Episode"
    }.getOrDefault(false)
}

/**
 * ¿Es un canal? Se sabe porque viene de la biblioteca de canales (se marca al cargarlo), no
 * por el nombre: hay canales sin programación y antes se colaban como si fueran películas,
 * con la carátula recortada y sin su formato.
 */
fun esCanal(i: Item): Boolean = !i.isBrowsable && (i.canalTv || i.type == "TvChannel" || i.name.contains("▶"))

fun nombreCanal(i: Item): String = i.name.substringBefore("▶").trim().trimEnd('·', ' ')

fun programaDe(i: Item): String? = i.name.substringAfter("▶", "").trim().ifBlank { null }

private fun subtitleOf(i: Item): String? = when (i.type) {
    "Episode" -> listOfNotNull(i.seriesName, i.parentIndexNumber?.let { s -> "T$s" + (i.indexNumber?.let { "E$it" } ?: "") }).joinToString(" • ")
    "TvChannel" -> i.channelNumber
    "Folder", "CollectionFolder", "BoxSet", "UserView" -> i.childCount?.let { "$it elementos" }
    else -> i.year?.toString()
}

/**
 * La proporción REAL de la carátula: la que manda el servidor en `PrimaryImageAspectRatio`.
 *
 * Es lo que hace Moonfin, y por eso allí sale todo entero y en su sitio: el arte apaisado de
 * las categorías de TV, el logo vertical de los canales de adultos y las portadas de los
 * libros. AURA ya no adivina la forma de la tarjeta por el tipo de elemento; solo cuando el
 * servidor no dice nada se usa lo de siempre.
 */
fun aspectoDe(i: Item): Float {
    val a = i.imageAspect?.toFloat()
    if (a != null && a > 0.2f && a < 3f) return a
    return when {
        i.type == "Episode" || i.type == "TvChannel" || i.type == "CollectionFolder" || i.type == "UserView" -> 16f / 9f
        i.isBrowsable -> 16f / 9f
        else -> 2f / 3f
    }
}

private fun isWide(i: Item): Boolean = aspectoDe(i) > 1.2f

/**
 * La carátula del elemento y, si no tiene (los episodios casi nunca traen una), la de SU SERIE.
 * Así no quedan huecos negros en «Añadido recientemente», que era lo que se veía mal.
 */
fun caratula(api: JellyfinApi, i: Item, alto: Int = 450, preferirSerie: Boolean = false): String? {
    val deLaSerie = i.seriesId?.let { s -> api.imageUrl(s, i.seriesImageTag, height = alto) }
    // En las filas de Inicio manda el póster de la serie (es lo que hace Moonfin); dentro de
    // una temporada, en cambio, cada episodio enseña su propio fotograma.
    if (preferirSerie && deLaSerie != null) return deLaSerie
    return api.imageUrl(i.id, i.imageTag, height = alto) ?: deLaSerie
}

private fun progressOf(i: Item): Float =
    if (i.runTimeTicks != null && i.runTimeTicks > 0) i.resumeTicks.toFloat() / i.runTimeTicks else 0f

// ===================================================================== piezas comunes
@Composable
fun RoundIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, description: String, onClick: () -> Unit, tint: Color = Color.White, modifier: Modifier = Modifier) {
    var focused by remember { mutableStateOf(false) }
    Box(
        modifier
            .size(44.dp)
            .clip(CircleShape)
            .background(if (focused) JfSurface2 else Color(0x99202020))
            .then(if (focused) Modifier.border(2.dp, Color.White, CircleShape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Icon(icon, contentDescription = description, tint = tint, modifier = Modifier.size(24.dp))
    }
}

/** Cabecera con flecha de volver y título. */
@Composable
fun BackHeader(title: String, onBack: (() -> Unit)?, trailing: @Composable () -> Unit = {}) {
    val tele = LocalIsTv.current
    Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = if (tele) 3.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (onBack != null) {
            RoundIconButton(Icons.Rounded.ArrowBack, "Volver", onBack)
            Spacer(Modifier.width(10.dp))
        }
        Text(title, color = Color.White, fontSize = if (LocalCompact.current || tele) 20.sp else 24.sp, fontWeight = FontWeight.Black,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        trailing()
    }
}

/**
 * ¿Esta carpeta es el teclado del PIN del plugin? Viene como un montón de «carpetas» que se
 * llaman 0, 1, 2… En vez de pintarlas como carátulas (que quedaba horrible) se dibuja un
 * teclado numérico de verdad.
 */
fun esTeclado(lista: List<Item>): Boolean =
    lista.count { it.name.trim().length == 1 && it.name.trim()[0].isDigit() } >= 8

/**
 * ¿Esta carpeta es la PUERTA del PIN? Dentro no hay canales: hay las formas de teclear el PIN
 * («Teclado», «QR»…). Es importante saberlo porque aquí NO se puede bajar a los descendientes:
 * el teclado lleva dentro otro teclado por cada dígito, y bajar devolvía el mismo teclado
 * repetido una y otra vez (las filas de números repetidos).
 */
fun esPuertaDePin(lista: List<Item>): Boolean = lista.any { i ->
    val n = i.name.trim().lowercase()
    n == "teclado" || n == "qr" || n == "entrar" || n.contains("pin de")
}

/**
 * «Añadido recientemente» como lo enseña Moonfin: cuando lo que ha entrado son episodios, lo
 * que se ve es LA SERIE con su carátula, no el fotograma suelto de cada episodio. El servidor
 * debería agruparlo él (GroupItems), pero no siempre lo hace, así que se agrupa aquí.
 */
fun agrupaSeries(lista: List<Item>): List<Item> {
    val vistas = HashSet<String>()
    val salida = ArrayList<Item>()
    lista.forEach { i ->
        val serie = i.seriesId
        if ((i.type == "Episode" || i.type == "Season") && !serie.isNullOrBlank()) {
            if (!vistas.add(serie)) return@forEach
            salida.add(
                i.copy(
                    id = serie,
                    name = i.seriesName?.takeIf { it.isNotBlank() } ?: i.name,
                    type = "Series",
                    imageTag = i.seriesImageTag,
                    imageAspect = null,
                    backdropTag = null,
                    seriesName = null, indexNumber = null, parentIndexNumber = null,
                    overview = "", runTimeTicks = null, resumeTicks = 0L, isFolder = false
                )
            )
        } else salida.add(i)
    }
    return salida.distinctBy { it.id }
}

/** Teclado numérico para el PIN de adultos: teclas grandes y lo demás debajo. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun Teclado(lista: List<Item>, titulo: String, onPulsar: (Item) -> Unit) {
    // Una tecla por dígito: si por lo que sea llegan repetidas, se queda la primera de cada una
    val teclas = lista.filter { it.name.trim().length == 1 && it.name.trim()[0].isDigit() }
        .distinctBy { it.name.trim() }
        .sortedBy { it.name.trim() }
    val otras = (lista - teclas.toSet()).distinctBy { it.name.trim() }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Text("Teclea tu PIN", color = JfText, fontSize = 22.sp, fontWeight = FontWeight.Black)
        if (titulo.isNotBlank()) Text(titulo, color = JfMuted, fontSize = 15.sp, letterSpacing = 3.sp)
        Spacer(Modifier.height(4.dp))
        // 1..9 en tres filas y el 0 debajo, como el teclado de un móvil
        val orden = (teclas.filter { it.name.trim() != "0" } + teclas.filter { it.name.trim() == "0" })
        orden.chunked(3).forEach { fila ->
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                fila.forEach { t -> Tecla(t.name.trim()) { onPulsar(t) } }
            }
        }
        Spacer(Modifier.height(10.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            otras.forEach { o -> TvButton(o.name, primary = o.name.contains("Entrar", true), onClick = { onPulsar(o) }) }
        }
    }
}

@Composable
private fun Tecla(numero: String, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(20.dp)
    Box(
        Modifier.size(84.dp).clip(shape)
            .then(if (focused) Modifier.background(JfGradient) else Modifier.background(JfSurface2))
            .then(if (focused) Modifier.border(3.dp, Color.White, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable { onClick() },
        contentAlignment = Alignment.Center
    ) {
        Text(numero, color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Black)
    }
}

/**
 * Rejilla de elementos: decide sola si las tarjetas son verticales o apaisadas.
 * Con `clave` se recuerda por dónde iba la rejilla, para volver al mismo sitio.
 */
@Composable
fun ItemGrid(api: JellyfinApi, list: List<Item>, onClick: (Item) -> Unit, forceWide: Boolean? = null, clave: String? = null, mirada: Mirada? = null) {
    val l = remember(list) { list.distinctBy { it.id } }
    if (mirada == Mirada.LISTA) {
        ItemList(api, l, onClick, clave)
        return
    }
    // El ancho de la columna lo marca la forma de la MAYORÍA de las carátulas; la forma de
    // cada tarjeta, la suya propia. «Apaisada» en el selector de vista sí lo fuerza todo.
    val wide = when {
        mirada == Mirada.APAISADA -> true
        forceWide != null -> forceWide
        else -> l.count { isWide(it) } * 2 > l.size
    }
    val estado = remember(clave) { LazyGridState(if (clave != null) Memoria.scroll[clave] ?: 0 else 0, 0) }
    if (clave != null) DisposableEffect(clave) {
        onDispose { Memoria.scroll[clave] = estado.firstVisibleItemIndex }
    }
    // EN LA TELE la rejilla se calcula con la ALTURA que queda libre, no solo con el ancho:
    // se ponen las columnas que hagan falta para que una fila ENTERA (carátula, título y año)
    // quepa en pantalla, y al mover el foco la rejilla se coloca con esa fila arriba del todo.
    // Antes las carátulas eran más altas que el hueco y siempre se veía una fila cortada.
    val tele = LocalIsTv.current
    val alcance = rememberCoroutineScope()
    BoxWithConstraints(Modifier.fillMaxSize()) {
    val formaFila = if (wide) 16f / 9f else 2f / 3f
    val columnasTele = if (!tele) 1 else {
        var n = if (wide) 3 else 5
        while (n < 10) {
            val w = (maxWidth - 24.dp - 10.dp * (n - 1)) / n
            val alto = (w - 8.dp) / formaFila + 54.dp      // carátula + título + año + márgenes
            if (alto * 1.08f + 14.dp <= maxHeight) break   // con el 8 % que crece la enfocada
            n++
        }
        n
    }
    val anchoTele = (maxWidth - 24.dp - 10.dp * (columnasTele - 1)) / columnasTele
    LazyVerticalGrid(
        columns = if (tele) GridCells.Fixed(columnasTele) else GridCells.Adaptive(posterWidth(wide)),
        state = estado,
        contentPadding = PaddingValues(12.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        itemsIndexed(l, key = { _, it -> it.id }) { indice, i ->
            val canal = esCanal(i)
            // Cada tarjeta con la forma de SU carátula (la que dice el servidor)
            val asp = if (mirada == Mirada.APAISADA) 16f / 9f else aspectoDe(i)
            // Sin carátula propia pero con fondo: antes el fondo que una tarjeta vacía
            val usaFondo = i.imageTag == null && i.seriesImageTag == null && i.backdropTag != null
            PosterCard(
                title = if (canal) nombreCanal(i) else i.name,
                subtitle = if (canal) programaDe(i) else subtitleOf(i),
                imageUrl = if (usaFondo) api.imageUrl(i.id, i.backdropTag, "Backdrop", 400) else caratula(api, i),
                width = if (tele) anchoTele else posterWidth(wide), aspect = if (usaFondo) 16f / 9f else asp,
                modifier = if (!tele) Modifier else Modifier.onFocusChanged { f ->
                    if (f.hasFocus) alcance.launch { estado.animateScrollToItem(indice - indice % columnasTele) }
                },
                badge = if (!canal && i.played && !i.isBrowsable) "VISTO" else null,
                progress = progressOf(i),
                // Solo se encaja a la fuerza cuando el servidor no dice la proporción
                entera = canal && i.imageAspect == null,
                carpeta = i.isBrowsable,
                cuantos = i.childCount,
                nota = if (canal) null else i.communityRating,
                nuevo = esNuevo(i),
                contador = if (i.type == "Series") i.sinVer else null,
                onClick = { onClick(i) }
            )
        }
    }
    }
}

/** Vista en lista: una fila por elemento, con la ficha resumida. Cabe mucho más en pantalla. */
@Composable
private fun ItemList(api: JellyfinApi, list: List<Item>, onClick: (Item) -> Unit, clave: String?) {
    val estado = remember(clave) { LazyListState(if (clave != null) Memoria.scroll[clave] ?: 0 else 0, 0) }
    if (clave != null) DisposableEffect(clave) {
        onDispose { Memoria.scroll[clave] = estado.firstVisibleItemIndex }
    }
    LazyColumn(state = estado, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        items(list, key = { it.id }) { i ->
            var focused by remember { mutableStateOf(false) }
            val shape = RoundedCornerShape(12.dp)
            Row(
                Modifier.fillMaxWidth().clip(shape)
                    .background(if (focused) JfSurface2 else JfSurface)
                    .then(if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier)
                    .onFocusChanged { focused = it.isFocused }
                    .clickable { onClick(i) }
                    .padding(8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (i.isBrowsable && i.imageTag == null) {
                    Box(Modifier.size(54.dp, 76.dp).clip(RoundedCornerShape(8.dp)).background(JfSurface2), contentAlignment = Alignment.Center) {
                        Icon(Icons.Rounded.Folder, null, tint = JfMuted)
                    }
                } else {
                    AsyncImage(
                        api.imageUrl(i.id, i.imageTag, height = 200), null, contentScale = ContentScale.Crop,
                        modifier = Modifier.size(54.dp, 76.dp).clip(RoundedCornerShape(8.dp)).background(JfSurface2)
                    )
                }
                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                    Text(i.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val meta = listOfNotNull(
                        subtitleOf(i),
                        i.officialRating,
                        i.communityRating?.let { "★ %.1f".format(it) },
                        i.runTimeTicks?.let { "${it / 600_000_000} min" },
                        i.genres.firstOrNull()
                    ).joinToString("  •  ")
                    if (meta.isNotBlank()) Text(meta, color = JfMuted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    if (i.overview.isNotBlank()) Text(i.overview, color = JfText, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                }
                if (i.played) Chip("VISTO", Ok)
            }
        }
    }
}

// ===================================================================== login
/**
 * Deja el código escrito como se dicta: nueve caracteres en tres grupos, 34E-234-43Z. Da igual
 * si se teclea con guiones, sin ellos o en minúsculas; AURA lo coloca.
 */
fun agrupaCodigo(escrito: String): String =
    escrito.filter { it.isDigit() }.take(9).chunked(3).joinToString(" ")

/**
 * Enseña las cifras en grupos de tres («123 456 789») SIN cambiar lo escrito: lo guardado son solo
 * las cifras y los espacios se pintan. Así el cursor se queda siempre donde toca (al final al
 * escribir), en vez de saltar al principio como pasaba al reescribir el texto con espacios.
 */
private object EnGruposDeTres : androidx.compose.ui.text.input.VisualTransformation {
    override fun filter(text: androidx.compose.ui.text.AnnotatedString): androidx.compose.ui.text.input.TransformedText {
        val cifras = text.text
        val visto = cifras.chunked(3).joinToString(" ")
        val mapa = object : androidx.compose.ui.text.input.OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                (offset + if (offset > 0) (offset - 1) / 3 else 0).coerceIn(0, visto.length)
            override fun transformedToOriginal(offset: Int): Int =
                (offset - offset / 4).coerceIn(0, cifras.length)
        }
        return androidx.compose.ui.text.input.TransformedText(androidx.compose.ui.text.AnnotatedString(visto), mapa)
    }
}

@Composable
fun LoginScreen(prefs: Prefs, api: JellyfinApi, onDone: () -> Unit) {
    var server by remember { mutableStateOf(prefs.server) }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    // En la tele, un campo de texto se quedaba con las flechas del mando: no se podía bajar de
    // «Usuario» a «Contraseña» ni del código a «Entrar». Arriba y abajo saltan siempre al
    // campo o botón de al lado.
    val foco = LocalFocusManager.current
    val conMando = Modifier.onPreviewKeyEvent { ev ->
        if (ev.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) false
        else when (ev.key) {
            androidx.compose.ui.input.key.Key.DirectionDown -> { foco.moveFocus(FocusDirection.Down); true }
            androidx.compose.ui.input.key.Key.DirectionUp -> { foco.moveFocus(FocusDirection.Up); true }
            else -> false
        }
    }

    var codigo by remember { mutableStateOf("") }
    // Modo de entrada: lo manda el plugin. Mientras no conteste, vale lo último que se supo.
    var porCodigo by remember { mutableStateOf(prefs.entradaPorCodigo) }
    var conClave by remember { mutableStateOf(prefs.usuarioYClave) }
    var modoCodigo by remember { mutableStateOf(prefs.entradaPorCodigo) }
    LaunchedEffect(Unit) {
        val c = api.pluginConfig() ?: return@LaunchedEffect
        porCodigo = c.optBoolean("codigo", false)
        conClave = c.optBoolean("usuarioYClave", true)
        prefs.entradaPorCodigo = porCodigo
        prefs.usuarioYClave = conClave
        if (porCodigo) modoCodigo = true
        if (!conClave) modoCodigo = true
    }

    val brand: @Composable (Modifier) -> Unit = { m ->
        Box(m, contentAlignment = Alignment.Center) {
            CieloAurora(Modifier.matchParentSize())
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                Marca(grande = true)
                Spacer(Modifier.height(10.dp))
                Text(
                    "MULTI",
                    color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Black, letterSpacing = 9.sp
                )
                Text(
                    "REPRODUCTOR",
                    color = Color(0xCCFFFFFF), fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 4.sp
                )

            }
        }
    }
    val entrar: (suspend () -> Unit) -> Unit = { accion ->
        error = ""
        busy = true
        scope.launch {
            try {
                val url = server.trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" }
                api.ping(url)
                prefs.server = url
                accion()
                onDone()
            } catch (e: Exception) {
                error = e.message ?: "No se ha podido conectar"
            } finally {
                busy = false
            }
        }
    }
    val form: @Composable (Modifier) -> Unit = { m ->
        Column(m.padding(28.dp), verticalArrangement = Arrangement.Center) {
            Text("Entrar", color = JfText, fontSize = 28.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(14.dp))
            // Las dos maneras de entrar están SIEMPRE a mano, salvo que el proveedor haya
            // quitado el usuario y la contraseña. Cada usuario tiene UN código, el mismo
            // para todos sus aparatos.
            if (conClave) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) { SelectChip("Código", modoCodigo, { modoCodigo = true }) }
                    Box(Modifier.weight(1f)) { SelectChip("Usuario", !modoCodigo, { modoCodigo = false }) }
                }
                Spacer(Modifier.height(14.dp))
            }
            if (porCodigo && !conClave) {
                Column(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp)).background(JfSurface).padding(13.dp)
                ) {
                    Text("ENTRADA POR CÓDIGO", color = JfBlue, fontSize = 10.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp)
                    Spacer(Modifier.height(5.dp))
                    Text(
                        "Tu proveedor la ha activado: el usuario y la contraseña ya no valen aquí, y el " +
                            "código te lo da él. Pídeselo y escríbelo abajo.",
                        color = JfMuted, fontSize = 13.sp, lineHeight = 19.sp
                    )
                }
                Spacer(Modifier.height(14.dp))
            }
            if (BuildConfig.DEFAULT_SERVER.isBlank()) {
                OutlinedTextField(server, { server = it }, label = { Text("Servidor (ej. http://192.168.1.10:8096)") }, singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                Spacer(Modifier.height(10.dp))
            }
            if (modoCodigo) {
                OutlinedTextField(
                    codigo, { escrito -> codigo = escrito.filter { it.isDigit() }.take(9) },
                    label = { Text("Código") },
                    visualTransformation = EnGruposDeTres,
                    placeholder = { Text("123 456 789") },
                    singleLine = true, modifier = Modifier.fillMaxWidth().then(conMando),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = {
                        if (!busy && codigo.isNotBlank()) entrar { api.loginConCodigo(codigo) } else foco.moveFocus(FocusDirection.Down)
                    })
                )
                Spacer(Modifier.height(8.dp))
                Text(
                    "Nueve cifras, como 123 456 789. No hace falta usuario ni contraseña.\n" +
                        "Es el mismo código para todos tus aparatos y te lo da tu proveedor.",
                    color = JfMuted, fontSize = 13.sp, lineHeight = 18.sp
                )
                Spacer(Modifier.height(16.dp))
                TvButton(if (busy) "Entrando…" else "Entrar con el código", enabled = !busy && codigo.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(), onClick = { entrar { api.loginConCodigo(codigo) } })
            } else {
                OutlinedTextField(user, { user = it }, label = { Text("Usuario") }, singleLine = true, modifier = Modifier.fillMaxWidth().then(conMando),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                    keyboardActions = KeyboardActions(onNext = { foco.moveFocus(FocusDirection.Down) }))
                Spacer(Modifier.height(10.dp))
                OutlinedTextField(pass, { pass = it }, label = { Text("Contraseña") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (!busy) entrar { api.login(user.trim(), pass) } }),
                    modifier = Modifier.fillMaxWidth().then(conMando))
                Spacer(Modifier.height(18.dp))
                TvButton(if (busy) "Conectando…" else "Entrar", enabled = !busy, modifier = Modifier.fillMaxWidth(),
                    onClick = { entrar { api.login(user.trim(), pass) } })
            }
            if (error.isNotBlank()) Text(error, color = Bad, fontSize = 14.sp, lineHeight = 19.sp, modifier = Modifier.padding(top = 14.dp))
        }
    }
    BoxWithConstraints(Modifier.fillMaxSize().background(JfBg)) {
        if (maxWidth < 600.dp) {
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                brand(Modifier.fillMaxWidth().height(300.dp))
                form(Modifier.fillMaxWidth())
            }
        } else {
            Row(Modifier.fillMaxSize()) {
                brand(Modifier.weight(1f).fillMaxHeight())
                form(Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState()))
            }
        }
    }
}

// ===================================================================== inicio (como la pantalla de inicio de Jellyfin)
/** Marca interna de la fila de «Mis bibliotecas» dentro del orden del usuario. */
private const val FILAS_BIBLIOTECAS = "\u0000bibliotecas"

private data class HomeData(
    val hero: List<Item>,
    val views: List<Item>,
    val rows: List<Pair<String, List<Item>>>
)

@Composable
fun HomeTab(api: JellyfinApi, onOpen: (Item) -> Unit) {
    var data by remember { mutableStateOf<HomeData?>(null) }
    var error by remember { mutableStateOf("") }
    // «Reintentar» a mano y, si falla por la red (VPN recién puesta), un intento solo a los 10 s
    var intento by remember { mutableStateOf(0) }
    LaunchedEffect(error) {
        if (error.isNotBlank() && intento < 3) { kotlinx.coroutines.delay(10_000); error = ""; intento++ }
    }
    LaunchedEffect(intento) {
        error = ""
        try {
            // El Live TV de Jellyfin no se usa: no sale ni en «Mis bibliotecas»
            val todas = api.views().filter { it.collectionType != "livetv" }
            // Lo que el usuario tiene puesto en Jellyfin: en qué orden quiere sus bibliotecas y
            // cuáles ha quitado de Inicio y de «Recién añadido».
            val suyo = api.ajustesUsuario()
            val orden0 = suyo.ordenBibliotecas
            val views = todas
                .filter { it.collectionType != "playlists" && it.id !in suyo.ocultasEnInicio }
                .sortedBy { v -> orden0.indexOf(v.id).let { if (it < 0) 999 else it } }
            val rows = ArrayList<Pair<String, List<Item>>>()
            coroutineScope {
                // Las secciones y su orden son las que el usuario tiene puestas en Jellyfin
                val secciones = async { api.homeSections() }
                val misListas = async { runCatching { api.listas() }.getOrDefault(emptyList()) }
                val resume = async { runCatching { api.resume() }.getOrDefault(emptyList()) }
                val next = async { runCatching { api.nextUp() }.getOrDefault(emptyList()) }
                val latest = views
                    .filter { it.id !in suyo.fueraDeRecien }
                    .map { v -> async { v to runCatching { api.latestIn(v.id) }.getOrDefault(emptyList()) } }
                val resumeL = resume.await()
                val nextL = next.await()
                val latestL = latest.awaitAll()
                val orden = secciones.await().ifEmpty { listOf("smalllibrarytiles", "resume", "nextup", "latestmedia") }
                // Como Moonfin: «lo empezado» y «lo siguiente» van en UNA fila, lo empezado
                // delante, y de lo siguiente solo lo que no estuviera ya empezado.
                val enMarcha = resumeL + nextL.filter { n -> resumeL.none { it.id == n.id } }
                var puesta = false
                orden.forEach { seccion ->
                    when (seccion) {
                        "smalllibrarytiles", "librarytiles", "librarybuttons" -> rows.add(FILAS_BIBLIOTECAS to views)
                        "resume", "nextup" -> if (!puesta && enMarcha.isNotEmpty()) {
                            rows.add("Continuar viendo y A continuación" to enMarcha)
                            puesta = true
                        }
                        "latestmedia" -> latestL.forEach { (v, l0) ->
                            // Series y miniseries: la fila enseña LA SERIE, no sus episodios
                            val l = agrupaSeries(l0)
                            if (l.isNotEmpty()) rows.add("Añadido recientemente en ${v.name}" to l)
                        }
                        // «livetv», «resumeaudio» y «resumebook» no se usan en AURA
                    }
                }
                // Si el usuario no tiene puesto «Mis bibliotecas», se enseñan igualmente al final
                if (rows.none { it.first == FILAS_BIBLIOTECAS } && views.isNotEmpty()) rows.add(FILAS_BIBLIOTECAS to views)
                misListas.await().takeIf { it.isNotEmpty() }?.let { rows.add("Mis listas" to it) }
            }
            val hero = rows.firstOrNull { it.first.startsWith("Añadido") }?.second
                ?.filter { it.backdropTag != null && (it.type == "Movie" || it.type == "Series") }?.take(6) ?: emptyList()
            data = HomeData(hero, views, rows.filter { it.second.isNotEmpty() })
        } catch (e: Exception) {
            error = e.message ?: "Error"
        }
    }
    val d = data
    when {
        error.isNotBlank() -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
            Text(error, color = Bad, fontSize = 16.sp, lineHeight = 22.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(horizontal = 32.dp))
            Spacer(Modifier.height(16.dp))
            TvButton("Reintentar", onClick = { error = ""; intento++ })
        }
        d == null -> Loading()
        d.views.isEmpty() && d.rows.isEmpty() -> Message("Tu usuario no tiene bibliotecas")
        else -> LazyColumn(contentPadding = PaddingValues(bottom = 32.dp)) {
            if (d.hero.isNotEmpty()) item { HeroBanner(api, d.hero, onOpen) }
            items(d.rows) { (titulo, lista0) ->
                val lista = lista0.distinctBy { it.id }
                if (titulo == FILAS_BIBLIOTECAS) {
                    SectionTitle("Mis bibliotecas")
                    LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        items(lista, key = { it.id }) { v ->
                            PosterCard(title = v.name, subtitle = null, imageUrl = api.imageUrl(v.id, v.imageTag, height = 360),
                                width = posterWidth(true), aspect = 16f / 9f, onClick = { onOpen(v) })
                        }
                    }
                    return@items
                }
                SectionTitle(titulo)
                // Como en Moonfin: en Inicio un episodio se enseña con el PÓSTER y el NOMBRE de
                // su serie, y debajo el episodio. Nada de fotogramas sueltos mezclados con
                // carátulas, que era lo que se veía mal en series y miniseries.
                val deSerie = lista.map { it.seriesId != null && it.type == "Episode" }
                val wideRow = lista.indices.count { isWide(lista[it]) && !deSerie[it] } * 2 > lista.size
                LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    itemsIndexed(lista, key = { _, i -> i.id }) { n, i ->
                        val canal = esCanal(i)
                        val conSerie = deSerie[n]
                        val usaFondo = !conSerie && i.imageTag == null && i.backdropTag != null
                        PosterCard(
                            title = when {
                                canal -> nombreCanal(i)
                                conSerie -> i.seriesName?.takeIf { it.isNotBlank() } ?: i.name
                                else -> i.name
                            },
                            // Arriba la serie, debajo el episodio: «T4E4 · Purificación»
                            subtitle = if (conSerie) listOfNotNull(
                                i.parentIndexNumber?.let { s -> "T$s" + (i.indexNumber?.let { "E$it" } ?: "") },
                                i.name.takeIf { it.isNotBlank() }
                            ).joinToString(" · ") else subtitleOf(i),
                            imageUrl = if (usaFondo) api.imageUrl(i.id, i.backdropTag, "Backdrop", 360)
                            else caratula(api, i, 400, preferirSerie = conSerie),
                            width = posterWidth(wideRow),
                            aspect = when {
                                usaFondo -> 16f / 9f
                                conSerie -> 2f / 3f
                                else -> aspectoDe(i)
                            },
                            progress = progressOf(i),
                            entera = canal && i.imageAspect == null,
                            nuevo = esNuevo(i),
                            contador = if (i.type == "Series") i.sinVer else null,
                            onClick = { onOpen(i) }
                        )
                    }
                }
            }
        }
    }
}

/** Cabecera grande que va pasando lo último añadido. */
@Composable
private fun HeroBanner(api: JellyfinApi, items: List<Item>, onOpen: (Item) -> Unit) {
    var index by remember { mutableIntStateOf(0) }
    var focused by remember { mutableStateOf(false) }
    // Se puede pasar a mano: deslizando con el dedo o, con el mando, izquierda y derecha
    // sobre «Ver ficha». Cada vez que se pasa a mano, la cuenta para el cambio solo vuelve a empezar.
    var aMano by remember { mutableIntStateOf(0) }
    fun pasa(sentido: Int) {
        if (items.size > 1) { index = (index + sentido + items.size) % items.size; aMano++ }
    }
    LaunchedEffect(items, focused, aMano) {
        while (!focused && items.size > 1) {
            delay(8000)
            index = (index + 1) % items.size
        }
    }
    val compact = LocalCompact.current
    Box(
        Modifier.fillMaxWidth().height(if (compact) 230.dp else 340.dp)
            .pointerInput(items.size) {
                var arrastrado = 0f
                detectHorizontalDragGestures(
                    onDragStart = { arrastrado = 0f },
                    onDragEnd = {
                        if (arrastrado < -60f) pasa(1) else if (arrastrado > 60f) pasa(-1)
                    }
                ) { _, dx -> arrastrado += dx }
            }
    ) {
        Crossfade(targetState = items[index.coerceIn(0, items.lastIndex)], label = "hero") { i ->
            BoxWithConstraints(Modifier.fillMaxSize()) {
                val foto = api.imageUrl(i.id, i.backdropTag, "Backdrop", 1080)
                // La imagen de fondo es 16:9. Si el hueco es mucho más ancho (la tele), recortarla para
                // llenarlo corta cabezas y caras: entonces se pone ENTERA a la derecha, con su
                // proporción, y el resto se rellena con la misma imagen oscurecida y fundida.
                val ancho = maxWidth / maxHeight > 1.9f
                if (ancho) {
                    // Tele: la imagen de fondo, oscurecida, solo hace de ambiente; y a la derecha va el
                    // PÓSTER entero (2:3), que es arte hecho para verse completo: nunca corta cabezas.
                    AsyncImage(foto, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
                    Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(0f to Color(0xF2101010), 0.55f to Color(0xB3101010), 1f to Color(0x80101010))))
                    val poster = api.imageUrl(i.id, i.imageTag, "Primary", 720)
                    if (poster != null) {
                        Box(
                            Modifier.align(Alignment.CenterEnd).padding(end = 44.dp, top = 14.dp, bottom = 14.dp)
                                .fillMaxHeight().aspectRatio(2f / 3f)
                                .shadow(18.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp))
                        ) {
                            AsyncImage(poster, null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
                        }
                    }
                } else {
                    AsyncImage(foto, null, contentScale = ContentScale.Crop, alignment = Alignment.TopCenter, modifier = Modifier.fillMaxSize())
                }
                if (!ancho) Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x00101010), Color(0x33101010), JfBg))))
                if (!ancho) Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xCC101010), Color(0x00101010)))))
                Column(Modifier.align(Alignment.BottomStart).padding(horizontal = 20.dp, vertical = 16.dp).fillMaxWidth(if (compact) 0.95f else 0.55f)) {
                    Text("NUEVO", color = JfBlue, fontSize = 12.sp, fontWeight = FontWeight.Black)
                    Text(i.name, color = Color.White, fontSize = if (compact) 24.sp else 34.sp, fontWeight = FontWeight.Black, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = if (compact) 28.sp else 38.sp)
                    val meta = listOfNotNull(i.year?.toString(), i.officialRating, i.communityRating?.let { "★ %.1f".format(it) }, i.genres.firstOrNull()).joinToString("  •  ")
                    if (meta.isNotBlank()) Text(meta, color = JfText, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    if (!compact && i.overview.isNotBlank()) Text(i.overview, color = JfText, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
                    Spacer(Modifier.height(10.dp))
                    TvButton("Ver ficha", icon = Icons.Rounded.PlayArrow, onClick = { onOpen(i) },
                        modifier = Modifier.onFocusChanged { focused = it.isFocused }
                            .onPreviewKeyEvent { ev ->
                                if (ev.type != androidx.compose.ui.input.key.KeyEventType.KeyDown) false
                                else when (ev.key) {
                                    androidx.compose.ui.input.key.Key.DirectionRight -> { pasa(1); true }
                                    androidx.compose.ui.input.key.Key.DirectionLeft -> { pasa(-1); true }
                                    else -> false
                                }
                            })
                }
                if (items.size > 1) Row(Modifier.align(if (ancho) Alignment.BottomCenter else Alignment.BottomEnd).padding(if (ancho) 12.dp else 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items.indices.forEach { n ->
                        Box(Modifier.size(if (n == index) 18.dp else 7.dp, 7.dp).clip(RoundedCornerShape(50)).background(if (n == index) JfBlue else Color(0x88FFFFFF)))
                    }
                }
            }
        }
    }
}

// ===================================================================== bibliotecas con carpetas (películas, series, libros)
/**
 * Navegador de una biblioteca como en Jellyfin: «Carpetas» enseña la estructura de carpetas del servidor
 * y «Todo» enseña todos los elementos seguidos.
 */
@Composable
fun Browser(
    api: JellyfinApi,
    root: Item,
    allTypes: String?,
    onOpen: (Item) -> Unit,
    onBack: (() -> Unit)? = null,
    /** Orden y vista con los que se abre la biblioteca la primera vez. */
    filtroInicial: Filtro = Filtro(),
    headerExtra: @Composable () -> Unit = {}
) {
    // La ruta de carpetas se guarda: si Android tiene que rehacer la pantalla (al volver del
    // reproductor, por ejemplo) se sigue dentro de la misma categoría y no se salta a Inicio.
    val path = rememberSaveable(
        root.id,
        saver = listSaver<SnapshotStateList<Item>, Item>(save = { it.toList() }, restore = { it.toMutableStateList() })
    ) { (Memoria.rutas[root.id] ?: emptyList()).toMutableStateList() }
    // Al abrir un canal esta pantalla se deshace entera: la carpeta en la que se estaba
    // (Liga, Deportes…) se guarda al salir para volver exactamente a ella.
    DisposableEffect(root.id) { onDispose { Memoria.rutas[root.id] = path.toList() } }
    var todo by rememberSaveable(root.id) { mutableStateOf(false) }
    val current = path.lastOrNull() ?: root
    // La carpeta recuerda sus filtros; la lista se guarda además por el orden pedido, porque
    // el orden lo hace el servidor (igual que Jellyfin) y hay que volver a pedirla al cambiarlo.
    val clave = current.id + if (todo && path.isEmpty()) ":todo" else ""
    val filtro = recordarFiltro(clave, filtroInicial)
    val claveLista = clave + ":" + filtro.value.orden.name + (if (filtro.value.desc) ":desc" else ":asc") +
        (if (filtro.value.orden == Orden.ALEATORIO) ":" + filtro.value.semilla else "")
    // El teclado del PIN no se reutiliza de la memoria: lo lleva el plugin y tiene estado.
    var list by remember(claveLista) { mutableStateOf(Memoria.listas[claveLista]?.takeIf { !esTeclado(it) }) }
    var error by remember(claveLista) { mutableStateOf("") }

    BackHandler(enabled = path.isNotEmpty()) { path.removeAt(path.lastIndex) }
    val teleBrowser = LocalIsTv.current

    LaunchedEffect(claveLista) {
        if (list != null) return@LaunchedEffect
        error = ""
        val por = filtro.value.orden.servidor
        val desc = filtro.value.desc
        try {
            var l = if (todo && path.isEmpty()) api.descendants(root.id, allTypes, sortBy = por, desc = desc)
            else api.children(current.id, sortBy = por, desc = desc)
            // Si se viene de la biblioteca de canales (por ejemplo tras el PIN de adultos), lo
            // que hay dentro son canales: se marcan para que salgan con su logo y su ficha.
            if (root.canalTv || current.canalTv) l = l.map { it.copy(canalTv = true) }
            // Biblioteca sin estructura de carpetas: se enseña todo directamente
            if (l.isEmpty() && path.isEmpty() && !todo) l = api.descendants(root.id, allTypes, sortBy = por, desc = desc)
            if (!esTeclado(l)) Memoria.listas[claveLista] = l
            list = l
        } catch (e: Exception) {
            error = e.message ?: "Error"
        }
    }
    Column(Modifier.fillMaxSize()) {
        // La línea del título solo sale cuando hace falta para volver (dentro de una carpeta, o
        // en una pantalla abierta desde otra). En la raíz de Películas o Series el nombre ya
        // lo dicen la pestaña y la pastilla marcada: quitándola se gana una fila para carátulas.
        // «Carpetas / Todo» va ahora en la fila de filtros.
        if (path.isNotEmpty() || onBack != null) BackHeader(
            title = if (path.isEmpty()) root.name else path.joinToString(" › ") { it.name },
            onBack = if (path.isNotEmpty()) ({ path.removeAt(path.lastIndex); Unit }) else onBack
        )
        val conCarpetas = allTypes != null && path.isEmpty()
        headerExtra()
        val l = list
        when {
            error.isNotBlank() -> Message(error, Bad)
            l == null -> Loading()
            l.isEmpty() -> Message("Esta carpeta está vacía")
            esTeclado(l) -> Teclado(l, if (path.isEmpty()) "" else path.joinToString(" ") { it.name }) { i ->
                if (i.isBrowsable) path.add(i) else onOpen(i)
            }
            else -> {
                // La barra de ordenar y filtrar sale SIEMPRE en una biblioteca, igual que en
                // Jellyfin: antes desaparecía en cuanto la carpeta solo tenía subcarpetas, y por
                // eso en SERIES no había manera de ordenar por episodio.
                BarraFiltros(
                    l, filtro.value, { filtro.value = it },
                    carpetas = if (conCarpetas) !todo else null, onCarpetas = { todo = !it }
                )
                val vista = aplicar(l, filtro.value)
                if (vista.isEmpty()) Message("Ningún elemento con estos filtros")
                else ItemGrid(
                    api, vista, clave = claveLista, mirada = filtro.value.mirada,
                    onClick = { i -> if (i.isBrowsable) path.add(i) else onOpen(i) }
                )
            }
        }
    }
}

/** Pestaña de un tipo de biblioteca (movies, tvshows, books). Si hay varias, se elige arriba. */
@Composable
fun LibraryTab(api: JellyfinApi, collectionType: String, allTypes: String, emptyMsg: String, onOpen: (Item) -> Unit) {
    // Los libros se abren como en Jellyfin: lo último que entró, delante.
    val inicial = if (collectionType == "books") Filtro(orden = Orden.ANADIDO, desc = true) else Filtro()
    var libs by remember { mutableStateOf<List<Item>?>(null) }
    var error by remember { mutableStateOf("") }
    var sel by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(collectionType) {
        try {
            val l = api.views().filter { it.collectionType == collectionType }
            libs = l
            if (l.none { it.id == sel }) sel = l.firstOrNull()?.id
        } catch (e: Exception) {
            error = e.message ?: "Error"
        }
    }
    val l = libs
    when {
        error.isNotBlank() -> Message(error, Bad)
        l == null -> Loading()
        l.isEmpty() -> GridTab(api, { api.items(allTypes) }, empty = emptyMsg, onOpen = onOpen)
        else -> {
            val root = l.firstOrNull { it.id == sel } ?: l.first()
            val fila = androidx.compose.foundation.lazy.rememberLazyListState()
            key(root.id) {
                Browser(api, root, allTypes, onOpen, filtroInicial = inicial, headerExtra = {
                    if (l.size > 1) {
                        // La carpeta marcada se trae siempre a la vista (centrada si se puede):
                        // antes, al elegir «CINE 2025», la pastilla marcada quedaba fuera de pantalla
                        val marcada = l.indexOfFirst { it.id == root.id }
                        LaunchedEffect(marcada) {
                            if (marcada >= 0) {
                                val info = fila.layoutInfo
                                val ancho = info.viewportEndOffset - info.viewportStartOffset
                                val suya = info.visibleItemsInfo.firstOrNull { it.index == marcada }?.size ?: (ancho / 3)
                                fila.animateScrollToItem(marcada, -((ancho - suya) / 2).coerceAtLeast(0))
                            }
                        }
                        Encogida(400.dp) {
                            LazyRow(state = fila, contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(l, key = { it.id }) { v -> SelectChip(v.name, v.id == root.id, { sel = v.id }) }
                            }
                        }
                    }
                })
            }
        }
    }
}

// ===================================================================== rejilla simple
@Composable
fun GridTab(api: JellyfinApi, load: suspend () -> List<Item>, wide: Boolean? = null, empty: String, onOpen: (Item) -> Unit) {
    var list by remember { mutableStateOf<List<Item>?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(empty) {
        try { list = load() } catch (e: Exception) { error = e.message ?: "Error" }
    }
    val l = list
    when {
        error.isNotBlank() -> Message(error, Bad)
        l == null -> Loading()
        l.isEmpty() -> Message(empty)
        else -> ItemGrid(api, l, onOpen, forceWide = wide)
    }
}

// ===================================================================== TV en directo (categorías de la biblioteca de TV + IPTV)
private val TV_NAME = Regex("(?i)(^|[^a-z])(tv|canal|canales|directo|iptv|televisi[oó]n)([^a-z]|$)")

/**
 * Busca la biblioteca de canales. NO se usa el Live TV de Jellyfin: los canales son una
 * biblioteca normal con sus carpetas, y esas carpetas son las categorías.
 */
private suspend fun resolveTvLibrary(api: JellyfinApi, prefs: Prefs): Pair<Item?, List<Item>> {
    val views = api.views().filter { it.collectionType != "livetv" && it.collectionType != "playlists" }
    val saved = prefs.tvLibraryId
    if (saved == "ASK") return null to views
    if (saved.isNotBlank()) views.firstOrNull { it.id == saved }?.let { return it to views }
    val auto = views.firstOrNull { TV_NAME.containsMatchIn(it.name) && it.collectionType != "tvshows" && it.collectionType != "movies" }
    return auto to views
}

/** ¿Hay biblioteca de canales? Si no la hay, la pestaña de TV no se enseña. */
suspend fun hayTv(api: JellyfinApi, prefs: Prefs): Boolean =
    runCatching { resolveTvLibrary(api, prefs).first != null || prefs.tvLibraryId == "ASK" }.getOrDefault(false)

@Composable
fun TvTab(api: JellyfinApi, prefs: Prefs, onOpen: (Item) -> Unit) {
    var iptv by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var lib by remember { mutableStateOf<Item?>(null) }
    var views by remember { mutableStateOf<List<Item>?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(reload) {
        try {
            val (l, v) = resolveTvLibrary(api, prefs)
            lib = l
            views = v
        } catch (e: Exception) {
            error = e.message ?: "Error"
        }
    }
    Column(Modifier.fillMaxSize()) {
        BackHeader(if (iptv) "IPTV" else "Canales por categoría", null) {
            // La lista IPTV propia solo se ofrece si hay una puesta en Ajustes
            if (prefs.m3uUrl.isNotBlank()) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                SelectChip("Canales", !iptv, { iptv = false })
                SelectChip("IPTV", iptv, { iptv = true })
            }
        }
        val l = lib
        when {
            iptv -> IptvTab(prefs)
            error.isNotBlank() -> Message(error, Bad)
            views == null -> Loading()
            l == null -> Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("¿Cuál de tus bibliotecas es la de canales?", color = JfText, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                Text("Sus carpetas se enseñarán como categorías de canales. Se puede cambiar luego en Ajustes.", color = JfMuted, fontSize = 14.sp)
                LibraryChooser(views ?: emptyList(), null) { v -> prefs.tvLibraryId = v.id; reload++ }
            }
            else -> key(l.id) { TvCategories(api, l, onOpen) }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LibraryChooser(views: List<Item>, selectedId: String?, onPick: (Item) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        views.forEach { v -> SelectChip(v.name, v.id == selectedId, { onPick(v) }) }
    }
}

/**
 * Categorías = carpetas de la biblioteca de canales. Van arriba en horizontal, y los canales
 * debajo en tarjetas verticales con su logo entero. Al pulsar un canal NO se reproduce: se abre
 * su ficha, con lo que están dando ahora y el botón de reproducir.
 */
@Composable
private fun TvCategories(api: JellyfinApi, lib: Item, onOpen: (Item) -> Unit) {
    var cats by remember { mutableStateOf<List<Item>?>(null) }
    var sueltos by remember { mutableStateOf<List<Item>>(emptyList()) }
    // La categoría se guarda en Memoria: al abrir un canal esta pantalla se deshace entera y
    // con `rememberSaveable` se perdía, así que al volver salías a las categorías en vez de
    // quedarte dentro para elegir otro canal.
    var catId by remember(lib.id) { mutableStateOf(Memoria.categoriaTv[lib.id]) }
    var channels by remember { mutableStateOf<List<Item>?>(null) }
    var error by remember { mutableStateOf("") }
    val cat = cats?.firstOrNull { it.id == catId } ?: cats?.firstOrNull()
    LaunchedEffect(lib.id) {
        try {
            val ch = Memoria.listas["tv:" + lib.id]
                ?: api.children(lib.id).map { it.copy(canalTv = !it.isBrowsable) }
                    .also { Memoria.listas["tv:" + lib.id] = it }
            cats = ch.filter { it.isBrowsable }
            sueltos = ch.filter { !it.isBrowsable }
            if (ch.none { it.isBrowsable }) channels = sueltos
        } catch (e: Exception) {
            error = e.message ?: "Error"
        }
    }
    LaunchedEffect(cat?.id) {
        val c = cat ?: return@LaunchedEffect
        // El teclado del PIN NO se guarda en memoria: lo lleva el plugin y tiene estado (va
        // recordando los dígitos ya tecleados). Una lista guardada de antes era justo lo que
        // pintaba el teclado mal la primera vez, hasta que se pulsaba una tecla.
        channels = Memoria.listas[c.id]?.takeIf { !esTeclado(it) }
        if (channels == null) {
            channels = runCatching {
                // Primero los hijos directos. Si la categoría está protegida con PIN, lo que hay
                // dentro es el teclado o la puerta del PIN: ahí NO se puede bajar a los
                // descendientes, porque el teclado lleva dentro otro teclado por cada dígito y
                // volvían todos mezclados (las filas de números repetidos). Solo se baja cuando
                // la categoría tiene subcarpetas de canales de verdad.
                val directos = api.children(c.id).map { it.copy(canalTv = true) }
                val puerta = esTeclado(directos) || esPuertaDePin(directos)
                val lista = if (directos.any { it.isBrowsable } && !puerta) {
                    api.descendants(c.id).map { it.copy(canalTv = true) }
                } else {
                    directos
                }
                lista.also { if (!esTeclado(it)) Memoria.listas[c.id] = it }
            }.getOrElse { error = it.message ?: "Error"; emptyList() }
        }
    }
    val grid: @Composable () -> Unit = {
        val l = channels
        when {
            l == null -> Loading()
            l.isEmpty() -> Message("No hay canales en esta categoría")
            esTeclado(l) -> Teclado(l, "") { i -> onOpen(i) }
            // Cada canal con la forma de su propio logo, la que diga el servidor
            else -> ItemGrid(api, l, onOpen, clave = cat?.id)
        }
    }
    val c = cats
    when {
        error.isNotBlank() -> Message(error, Bad)
        c == null -> Loading()
        c.isEmpty() -> grid()
        // TV tiene su propia estética: columna de categorías a la izquierda y los canales en
        // filas con su número y su logo. La navegación por Categorías se queda como estaba.
        else -> PantallaDeTv(
            api = api,
            categorias = c,
            categoriaId = cat?.id,
            canales = channels,
            onCategoria = { id -> catId = id; Memoria.categoriaTv[lib.id] = id },
            onCanal = onOpen,
            cargando = { Loading() },
            especial = channels?.takeIf { esTeclado(it) }?.let { l -> { Teclado(l, "") { i -> onOpen(i) } } }
        )
    }
}

@Composable
private fun CategoryRow(name: String, count: Int?, selected: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape)
            .then(if (selected) Modifier.background(JfGradient) else if (focused) Modifier.background(JfSurface2) else Modifier)
            .then(if (focused) Modifier.border(2.dp, Color.White, shape) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable { onClick() }
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(Icons.Rounded.Folder, null, tint = if (selected) Color.White else JfMuted, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(10.dp))
        Text(name, color = Color.White, fontSize = 14.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        if (count != null) Text("$count", color = if (selected) Color.White else JfMuted, fontSize = 12.sp)
    }
}

/**
 * Listas de reproducción: se puede meter la película, la serie o el episodio en una lista que
 * ya exista, o crear una nueva al vuelo. Son las listas de Jellyfin, así que salen también en
 * la web y en las apps oficiales.
 */
@Composable
private fun DialogoListas(api: JellyfinApi, item: Item, onCerrar: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var listas by remember { mutableStateOf<List<Item>?>(null) }
    var nueva by remember { mutableStateOf("") }
    var trabajando by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { listas = runCatching { api.listas() }.getOrDefault(emptyList()) }

    fun hecho(nombre: String) {
        Toast.makeText(ctx, "Añadido a «$nombre»", Toast.LENGTH_SHORT).show()
        Memoria.listas.keys.filter { it.startsWith("listas") }.forEach { Memoria.listas.remove(it) }
        onCerrar()
    }

    AlertDialog(
        onDismissRequest = onCerrar,
        title = { Text("Añadir a una lista") },
        text = {
            Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val l = listas
                when {
                    l == null -> Text("Cargando tus listas…", color = JfMuted, fontSize = 14.sp)
                    l.isEmpty() -> Text("Todavía no tienes ninguna lista. Escribe un nombre y se crea.", color = JfMuted, fontSize = 14.sp)
                    else -> l.forEach { lista ->
                        SelectChip(lista.name, false, {
                            if (!trabajando) {
                                trabajando = true
                                scope.launch {
                                    runCatching { api.aniadirALista(lista.id, item.id) }
                                        .onSuccess { hecho(lista.name) }
                                        .onFailure { Toast.makeText(ctx, it.message ?: "No se pudo añadir", Toast.LENGTH_LONG).show(); trabajando = false }
                                }
                            }
                        }, modifier = Modifier.fillMaxWidth())
                    }
                }
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(nueva, { nueva = it }, label = { Text("Lista nueva") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                TvButton("Crear y añadir", enabled = nueva.isNotBlank() && !trabajando, modifier = Modifier.fillMaxWidth(), onClick = {
                    trabajando = true
                    scope.launch {
                        runCatching { api.crearLista(nueva.trim(), item.id) }
                            .onSuccess { hecho(nueva.trim()) }
                            .onFailure { Toast.makeText(ctx, it.message ?: "No se pudo crear la lista", Toast.LENGTH_LONG).show(); trabajando = false }
                    }
                })
            }
        },
        confirmButton = { TextButton(onClick = onCerrar) { Text("Cerrar") } }
    )
}

// ===================================================================== ficha (película / episodio / vídeo)
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(api: JellyfinApi, item: Item, onProblem: (String) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isTv = LocalIsTv.current
    var ms by remember { mutableStateOf<MediaSource?>(null) }
    var check by remember { mutableStateOf<DeviceCaps.Result?>(null) }
    var fail by remember { mutableStateOf("") }
    var ficha by remember { mutableStateOf(JellyfinApi.Ficha()) }
    var listasAbierto by remember { mutableStateOf(false) }
    var noSePuede by remember { mutableStateOf(false) }
    var avisoVpn by remember { mutableStateOf(false) }
    val playFocus = remember { FocusRequester() }
    // Un canal sin programa (sin EPG) no lleva «▶» en el nombre y, abierto desde fuera de la
    // pestaña TV, tampoco viene marcado: se le reconoce por el número de canal del nombre o,
    // en cuanto llega la fuente, porque su dirección es la de un canal del panel.
    val canal = esCanal(item) ||
        (item.type != "Book" && !item.isBrowsable && Regex("""^\d{1,4} · """).containsMatchIn(item.name)) ||
        (ms?.path?.let { it.startsWith("http") && Stream.esCanal(it) } == true)
    val libro = item.type == "Book"
    // La carátula del canal y la portada del libro se ven ENTERAS, no recortadas
    val ajustar = canal || libro
    LaunchedEffect(item.id) {
        if (libro) return@LaunchedEffect
        try {
            val m = api.playbackInfo(item.id)
            ms = m
            check = DeviceCaps.check(ctx, m)
        } catch (e: Exception) {
            fail = e.message ?: "No se ha podido leer el fichero"
        }
    }
    LaunchedEffect(item.id) { if (!canal) ficha = api.ficha(item.id) }
    // Tráiler guardado en el propio servidor: si lo hay, se prefiere al de YouTube
    var trailerLocal by remember(item.id) { mutableStateOf<Item?>(null) }
    LaunchedEffect(item.id) { if (!canal && !libro) trailerLocal = api.trailersLocales(item.id).firstOrNull() }
    // Sinopsis del libro: si el servidor no la tiene (pasa casi siempre, porque Jellyfin no la
    // rellena al escanear), se saca de la ficha que el propio EPUB lleva dentro.
    // null = todavía buscando; "" = el libro tampoco la trae
    var sinopsisLibro by remember(item.id) { mutableStateOf<String?>(null) }
    if (libro) LaunchedEffect(item.id, ficha.sinopsis) {
        if (item.overview.isNotBlank() || ficha.sinopsis.isNotBlank()) sinopsisLibro = ""
        else sinopsisLibro = runCatching {
            Libro.sinopsisDelFichero(ctx, Prefs(ctx), item.id, item.container ?: "epub")
        }.getOrDefault("")
    }
    if (listasAbierto) DialogoListas(api, item) { listasAbierto = false }
    if (avisoVpn) AlertDialog(
        onDismissRequest = { avisoVpn = false },
        title = { Text("Sin VPN", fontWeight = FontWeight.Black, fontSize = 24.sp) },
        text = { Text("Vas a abrir un canal y tu conexión no va por una VPN.", fontSize = 16.sp, lineHeight = 22.sp) },
        confirmButton = {
            TextButton(onClick = { avisoVpn = false; scope.launch { playItem(ctx, api, item, false, onProblem, fuente = ms) } }) {
                Text("Ver igualmente")
            }
        },
        dismissButton = { TextButton(onClick = { avisoVpn = false }) { Text("Cancelar") } }
    )
    LaunchedEffect(Unit) { if (isTv) { delay(150); runCatching { playFocus.requestFocus() } } }

    val back = api.backdropUrl(item) ?: api.imageUrl(item.id, item.imageTag, height = 1080)
    // Por dónde se iba: se pregunta al servidor al abrir la ficha y cada vez que se vuelve a
    // ella (p. ej. al salir del reproductor). La lista de la que viene esta ficha se guarda en
    // memoria y trae el dato de cuando se cargó: por eso no salía «Continuar» tras ver un trozo.
    var porDondeIba by remember(item.id) { mutableStateOf(item.resumeTicks) }
    val cicloFicha = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(cicloFicha, item.id) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_RESUME && !canal && !libro) scope.launch {
                // El servidor tarda un instante en guardar la posición al parar
                delay(600)
                runCatching { api.item(item.id) }.getOrNull()?.let { f ->
                    porDondeIba = f.resumeTicks
                    // Y se corrige en las listas guardadas, para que al volver a la biblioteca
                    // la barrita de progreso y la marca de «visto» estén al día
                    Memoria.listas.keys.toList().forEach { k ->
                        val l = Memoria.listas[k] ?: return@forEach
                        if (l.any { it.id == item.id }) {
                            Memoria.listas[k] = l.map { if (it.id == item.id) it.copy(resumeTicks = f.resumeTicks, played = f.played) else it }
                        }
                    }
                }
            }
        }
        cicloFicha.lifecycle.addObserver(o)
        onDispose { cicloFicha.lifecycle.removeObserver(o) }
    }
    val resume = porDondeIba > 0

    val info: @Composable () -> Unit = {
        if (canal) {
            Text("EN DIRECTO", color = Bad, fontSize = 13.sp, fontWeight = FontWeight.Black)
            Text(nombreCanal(item), color = Color.White, fontSize = if (LocalCompact.current) 28.sp else 40.sp, fontWeight = FontWeight.Black,
                lineHeight = if (LocalCompact.current) 32.sp else 44.sp)
            programaDe(item)?.let { prog ->
                Spacer(Modifier.height(6.dp))
                Text("Ahora: $prog", color = JfBlue, fontSize = 17.sp, fontWeight = FontWeight.Bold, lineHeight = 22.sp)
            }
        } else {
            if (item.seriesName != null) Text(item.seriesName, color = JfBlue, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(item.name, color = Color.White, fontSize = if (LocalCompact.current) 28.sp else 40.sp, fontWeight = FontWeight.Black,
                lineHeight = if (LocalCompact.current) 32.sp else 44.sp)
            if (ficha.tagline.isNotBlank()) Text(ficha.tagline, color = JfMuted, fontSize = 15.sp, modifier = Modifier.padding(top = 4.dp))
        }
        Spacer(Modifier.height(10.dp))
        Pills(listOfNotNull(
            if (canal) item.channelNumber?.let { "Canal $it" } else item.year?.toString(),
            item.officialRating,
            item.communityRating?.let { "★ %.1f".format(it) },
            item.runTimeTicks?.takeIf { it > 0 && !canal && !libro }?.let { t -> val m = t / 600_000_000; if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min" },
            item.genres.take(3).joinToString(", ").ifBlank { null }
        ))
        Spacer(Modifier.height(18.dp))
        // Los botones saltan de línea si no caben: en un móvil estrecho «Añadir a una lista»
        // se quedaba en una «A» y el de «Tráiler» caía fuera de la pantalla
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton(
                when {
                    libro -> "Leer"
                    canal -> "Ver el canal"
                    resume -> "Continuar desde " + (porDondeIba / 10_000_000).let { s ->
                        if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
                    }
                    else -> "Reproducir"
                },
                icon = Icons.Rounded.PlayArrow,
                modifier = Modifier.focusRequester(playFocus),
                onClick = {
                    when {
                        libro -> LectorActivity.abrir(ctx, item.name, item.id, item.container ?: "epub")
                        // Pedir un canal sin VPN: se avisa antes, en grande
                        canal && !Vpn.activa(ctx) -> avisoVpn = true
                        // Este aparato no puede con el fichero: se explica en el rótulo, no en un texto suelto
                        check?.ok == false -> noSePuede = true
                        else -> scope.launch { playItem(ctx, api, item.copy(resumeTicks = porDondeIba), false, onProblem, fuente = ms) }
                    }
                })
            if (resume && !canal) TvButton("Desde el principio", icon = Icons.Rounded.Replay, primary = false,
                onClick = { if (check?.ok == false) noSePuede = true else scope.launch { playItem(ctx, api, item, true, onProblem) } })
            if (!canal) TvButton("Añadir a una lista", icon = Icons.Rounded.PlaylistAdd, primary = false,
                onClick = { listasAbierto = true })
            // Tráiler: el del servidor se ve en el reproductor de AURA; el de YouTube, en una
            // pantalla propia a pantalla completa de la que «Atrás» vuelve a esta ficha
            val remoto = ficha.trailers.firstOrNull()?.second
            val local = trailerLocal
            if (local != null || remoto != null) {
                TvButton("Tráiler", icon = Icons.Rounded.Movie, primary = false, onClick = {
                    if (local != null) scope.launch { playItem(ctx, api, local, true, onProblem) }
                    else if (remoto != null) com.aurora.tv.TrailerActivity.abre(ctx, remoto)
                })
            }
        }
        // El rótulo de «imposible en este aparato», a pantalla completa
        val malo = check
        if (noSePuede && malo != null && !malo.ok) {
            val aparato = if (isTv) "Tu tele" else "Este aparato"
            androidx.compose.ui.window.Dialog(
                onDismissRequest = { noSePuede = false },
                properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)
            ) {
                RotuloDeAura(
                    Rotulo(
                        rojo = true, icono = "nada",
                        titulo = "Imposible reproducir este vídeo en ${aparato.lowercase()}",
                        resalta = "Imposible reproducir",
                        texto = malo.problemas.joinToString(" ") + " AURA lo reproduce tal cual, sin pedir al servidor que lo convierta.",
                        nodos = emptyList(),
                        estilo = 'B', etiqueta = "Imposible reproducir",
                        tabla = malo.filas.map { LineaDeRotulo(it.que, it.video, it.aparato, it.ok) },
                        principal = "Volver a la ficha", alPrincipal = { noSePuede = false },
                        codigo = malo.resumen
                    ),
                    pideFoco = true
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        val c = check
        when {
            // En un libro no hay códecs que comprobar: se abre y ya
            libro -> Text(
                "Se abre en AURA" + (item.container?.let { " · ${it.uppercase()}" } ?: ""),
                color = JfMuted, fontSize = 13.sp
            )
            fail.isNotBlank() -> Text(fail, color = Bad, fontSize = 13.sp)
            c == null -> Text("Comprobando el fichero…", color = JfMuted, fontSize = 13.sp)
            else -> {
                if (c.resumen.isNotBlank()) Text(c.resumen, color = JfText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                if (c.ok) Chip("✔ Reproducción directa en este aparato", Ok)
                else {
                    Chip("✖ Imposible reproducir en este aparato", Bad)
                    c.problemas.forEach { Text("• $it", color = Color(0xFFFFB4AB), fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
                }
            }
        }
        // La sinopsis: la del listado, la de la ficha del servidor o, en los libros, la que
        // el propio EPUB lleva dentro.
        val sinopsis = item.overview.ifBlank { ficha.sinopsis }.ifBlank { sinopsisLibro.orEmpty() }
        if (sinopsis.isNotBlank()) {
            Spacer(Modifier.height(16.dp))
            Text(sinopsis, color = JfText, fontSize = 15.sp, lineHeight = 21.sp)
        } else if (libro) {
            Spacer(Modifier.height(16.dp))
            Text(
                if (sinopsisLibro == null) "Buscando la sinopsis dentro del libro…"
                else "Este libro no trae sinopsis, ni en el servidor ni dentro del fichero.",
                color = JfMuted, fontSize = 14.sp
            )
        }
        // Reparto, dirección y estudios (como la ficha de Jellyfin)
        if (ficha.direccion.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text("Dirección: " + ficha.direccion.take(3).joinToString(", "), color = JfMuted, fontSize = 14.sp)
        }
        if (ficha.reparto.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text("Reparto: " + ficha.reparto.take(8).joinToString(", ") { it.first }, color = JfMuted, fontSize = 14.sp, lineHeight = 19.sp)
        }
        if (ficha.estudios.isNotEmpty()) {
            Spacer(Modifier.height(4.dp))
            Text(ficha.estudios.take(3).joinToString(", "), color = JfMuted, fontSize = 13.sp)
        }
        if (item.genres.size > 3) {
            Spacer(Modifier.height(4.dp))
            Text(item.genres.joinToString(", "), color = JfMuted, fontSize = 13.sp)
        }
        Spacer(Modifier.height(30.dp))
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(JfBg)) {
        if (maxWidth < 720.dp || maxHeight > maxWidth) {
            // Móvil / vertical: imagen arriba y datos debajo
            Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
                Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f)) {
                    if (back != null) AsyncImage(
                        back, null,
                        contentScale = if (ajustar) ContentScale.Fit else ContentScale.Crop,
                        modifier = if (ajustar) Modifier.fillMaxSize().padding(28.dp) else Modifier.fillMaxSize()
                    )
                    Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x33101010), Color(0x00101010), JfBg))))
                    Box(Modifier.padding(12.dp)) { RoundIconButton(Icons.Rounded.ArrowBack, "Volver", onBack) }
                }
                Column(Modifier.padding(horizontal = 18.dp)) { info() }
            }
        } else {
            // TV / tableta: imagen de fondo y datos a la izquierda
            if (back != null) AsyncImage(
                back, null,
                contentScale = if (ajustar) ContentScale.Fit else ContentScale.Crop,
                modifier = if (ajustar) Modifier.fillMaxSize().padding(60.dp) else Modifier.fillMaxSize()
            )
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xF5101010), Color(0xD9101010), Color(0x33101010)))))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x00101010), Color(0x00101010), Color(0xCC101010)))))
            Column(Modifier.fillMaxHeight().fillMaxWidth(0.6f).verticalScroll(rememberScrollState()).padding(start = 40.dp, end = 20.dp, top = 16.dp)) {
                RoundIconButton(Icons.Rounded.ArrowBack, "Volver", onBack)
                Spacer(Modifier.height(24.dp))
                info()
            }
        }
    }
}

// ===================================================================== serie
@Composable
fun SeriesScreen(api: JellyfinApi, series: Item, onOpen: (Item) -> Unit, onBack: () -> Unit) {
    var seasons by remember { mutableStateOf<List<Item>?>(null) }
    var season by remember { mutableStateOf<Item?>(null) }
    var episodes by remember { mutableStateOf<List<Item>?>(null) }
    // Orden de los episodios, como en Jellyfin: del primero al último o al revés
    var alReves by rememberSaveable(series.id) { mutableStateOf(false) }
    LaunchedEffect(series.id) {
        seasons = runCatching { api.seasons(series.id) }.getOrDefault(emptyList())
        season = seasons?.firstOrNull()
    }
    LaunchedEffect(season?.id) {
        val s = season ?: return@LaunchedEffect
        episodes = null
        episodes = runCatching { api.episodes(series.id, s.id) }.getOrDefault(emptyList())
    }
    val compact = LocalCompact.current
    Box(Modifier.fillMaxSize().background(JfBg)) {
        api.backdropUrl(series)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxWidth().height(if (compact) 260.dp else 420.dp)) }
        Box(Modifier.fillMaxWidth().height(if (compact) 260.dp else 420.dp).background(Brush.verticalGradient(listOf(Color(0x66101010), JfBg))))
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(16.dp)) {
            item {
                RoundIconButton(Icons.Rounded.ArrowBack, "Volver", onBack)
                Spacer(Modifier.height(if (compact) 90.dp else 120.dp))
                Text(series.name, color = Color.White, fontSize = if (compact) 28.sp else 38.sp, fontWeight = FontWeight.Black)
                Spacer(Modifier.height(8.dp))
                Pills(listOfNotNull(series.year?.toString(), series.officialRating, series.communityRating?.let { "★ %.1f".format(it) }, series.genres.take(3).joinToString(", ").ifBlank { null }))
                if (series.overview.isNotBlank()) Text(series.overview, color = JfText, fontSize = 14.sp, maxLines = 4, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(vertical = 10.dp).fillMaxWidth(if (compact) 1f else 0.7f))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                    items(seasons ?: emptyList(), key = { it.id }) { s -> SelectChip(s.name, s.id == season?.id, { season = s }) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
                    SelectChip("Episodio 1 → último", !alReves, { alReves = false })
                    SelectChip("Último → 1", alReves, { alReves = true })
                }
                Spacer(Modifier.height(8.dp))
            }
            val e = episodes?.let { lista ->
                val porNumero = lista.sortedWith(compareBy({ it.parentIndexNumber ?: 0 }, { it.indexNumber ?: 0 }))
                if (alReves) porNumero.reversed() else porNumero
            }
            when {
                e == null -> item { Box(Modifier.height(200.dp)) { Loading() } }
                e.isEmpty() -> item { Text("Sin episodios", color = JfMuted) }
                compact -> items(e, key = { it.id }) { ep -> EpisodeRow(api, ep) { onOpen(ep) } }
                else -> item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        items(e, key = { it.id }) { ep ->
                            PosterCard(
                                title = "${ep.indexNumber ?: ""}. ${ep.name}", subtitle = ep.runTimeTicks?.let { "${it / 600_000_000} min" },
                                imageUrl = api.imageUrl(ep.id, ep.imageTag, height = 360), width = 280.dp, aspect = 16f / 9f,
                                badge = if (ep.played) "VISTO" else null, progress = progressOf(ep),
                                onClick = { onOpen(ep) }
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun EpisodeRow(api: JellyfinApi, ep: Item, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(12.dp)
    Row(
        Modifier.fillMaxWidth().padding(vertical = 5.dp).clip(shape)
            .background(if (focused) JfSurface2 else JfSurface)
            .onFocusChanged { focused = it.isFocused }
            .clickable { onClick() }
            .padding(8.dp)
    ) {
        Box(Modifier.width(140.dp).aspectRatio(16f / 9f).clip(RoundedCornerShape(8.dp)).background(JfSurface2)) {
            api.imageUrl(ep.id, ep.imageTag, height = 240)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
            val p = progressOf(ep)
            if (p > 0f) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(p.coerceIn(0f, 1f)).height(3.dp).background(JfBlue))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text("${ep.indexNumber ?: ""}. ${ep.name}", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(ep.runTimeTicks?.let { "${it / 600_000_000} min" }, if (ep.played) "Visto" else null).joinToString(" • ")
            if (meta.isNotBlank()) Text(meta, color = JfMuted, fontSize = 12.sp)
            if (ep.overview.isNotBlank()) Text(ep.overview, color = JfMuted, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

// ===================================================================== IPTV (lista M3U)
@Composable
fun IptvTab(prefs: Prefs) {
    val ctx = LocalContext.current
    var channels by remember { mutableStateOf<List<M3uChannel>?>(null) }
    var error by remember { mutableStateOf("") }
    var group by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(prefs.m3uUrl) {
        if (prefs.m3uUrl.isBlank()) return@LaunchedEffect
        try {
            channels = M3u.load(prefs.m3uUrl)
            group = channels?.firstOrNull()?.group
        } catch (e: Exception) {
            error = "No se ha podido cargar la lista: ${e.message}"
        }
    }
    val chs = channels
    when {
        prefs.m3uUrl.isBlank() -> Message("Pon la dirección de tu lista IPTV (M3U) en Ajustes.")
        error.isNotBlank() -> Message(error, Bad)
        chs == null -> Loading()
        else -> {
            val groups = chs.map { it.group }.distinct()
            val grid: @Composable () -> Unit = {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(posterWidth(true)), contentPadding = PaddingValues(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(chs.filter { it.group == group }) { c ->
                        PosterCard(title = c.name, subtitle = c.group, imageUrl = c.logo, width = posterWidth(true), aspect = 16f / 9f,
                            onClick = { PlayerActivity.currentSource = null; PlayerActivity.start(ctx, c.url, c.name, null, live = true) })
                    }
                }
            }
            if (LocalCompact.current) Column(Modifier.fillMaxSize()) {
                LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(groups) { g -> SelectChip(g, g == group, { group = g }) }
                }
                grid()
            } else Row(Modifier.fillMaxSize()) {
                LazyColumn(
                    Modifier.width(250.dp).fillMaxHeight().padding(start = 12.dp, bottom = 12.dp).clip(RoundedCornerShape(16.dp)).background(JfSurface),
                    contentPadding = PaddingValues(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    items(groups) { g -> CategoryRow(g, chs.count { it.group == g }, g == group) { group = g } }
                }
                Box(Modifier.weight(1f).fillMaxHeight()) { grid() }
            }
        }
    }
}

// ===================================================================== buscar
@Composable
fun SearchTab(api: JellyfinApi, onOpen: (Item) -> Unit) {
    var text by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<Item>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    LaunchedEffect(text) {
        if (text.trim().length < 2) { results = emptyList(); return@LaunchedEffect }
        delay(400)
        busy = true
        results = runCatching { api.search(text.trim()) }.getOrDefault(emptyList())
        busy = false
    }
    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            text, { text = it }, singleLine = true,
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            placeholder = { Text("Películas, series, episodios, libros o canales") },
            shape = RoundedCornerShape(28.dp),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
        )
        when {
            busy -> Text("Buscando…", color = JfMuted, modifier = Modifier.padding(16.dp))
            text.trim().length >= 2 && results.isEmpty() -> Message("Sin resultados")
            else -> ItemGrid(api, results, onOpen)
        }
    }
}

// ===================================================================== ajustes
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsTab(prefs: Prefs, api: JellyfinApi, vpn: Boolean, onCheckUpdates: () -> Unit, onLogout: () -> Unit) {
    var avisar by remember { mutableStateOf(prefs.avisarSinVpn) }
    var tvLib by remember { mutableStateOf(prefs.tvLibraryId) }
    var audio by remember { mutableStateOf(prefs.audioIdioma) }
    var subs by remember { mutableStateOf(prefs.subsIdioma) }
    var subsSiempre by remember { mutableStateOf(prefs.subsSiempre) }
    var refuerzo by remember { mutableStateOf(prefs.refuerzoDeSonido) }
    var refuerzoEstereo by remember { mutableStateOf(prefs.refuerzoEnEstereo) }
    var views by remember { mutableStateOf<List<Item>>(emptyList()) }
    var codigo by remember { mutableStateOf(prefs.entradaPorCodigo) }
    /** El código de ESTE usuario, el mismo en todos sus aparatos. Lo da el plugin. */
    var miCodigo by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        views = runCatching { api.views() }.getOrDefault(emptyList())
        api.pluginConfig()?.let { c ->
            codigo = c.optBoolean("codigo", prefs.entradaPorCodigo)
            prefs.entradaPorCodigo = codigo
            prefs.usuarioYClave = c.optBoolean("usuarioYClave", true)
            miCodigo = agrupaCodigo(c.optString("miCodigo", ""))
        }
    }
    val card = Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(JfSurface).padding(18.dp)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Ajustes", color = JfText, fontSize = 26.sp, fontWeight = FontWeight.Black)

        // TU código, el mismo para todos tus aparatos. Lo da el servidor, que es el único
        // que sabe quién eres: la app, antes de entrar, no puede saberlo.
        Column(card) {
            Text("Tu código de entrada", color = JfText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            if (miCodigo.isBlank()) {
                Text(
                    "Tu proveedor todavía no ha activado los códigos. Cuando lo haga, aquí saldrá el " +
                        "tuyo y te servirá para entrar en todos tus aparatos.",
                    color = JfMuted, fontSize = 14.sp, lineHeight = 19.sp
                )
            } else {
                Text(
                    "El mismo para todos tus aparatos. Escríbelo al entrar, o enseña el QR.",
                    color = JfMuted, fontSize = 14.sp, lineHeight = 19.sp
                )
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.clip(RoundedCornerShape(12.dp)).background(Color.White).padding(6.dp)) {
                        CodigoQr(miCodigo, 104.dp)
                    }
                    Spacer(Modifier.width(16.dp))
                    Text(
                        miCodigo,
                        color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Black, letterSpacing = 2.sp
                    )
                }
            }
        }

        // Para poder comprobar de un vistazo si los avisos del servidor van a llegar
        Column(card) {
            Text("Avisos del servidor", color = JfText, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            val vivo = Avisos.conectado.value
            Text(
                if (vivo) "Conectado. Los avisos que mande tu proveedor saldrán aquí al momento."
                else "Sin conexión. Se vuelve a intentar solo cada poco.",
                color = if (vivo) Ok else Warn, fontSize = 14.sp, lineHeight = 19.sp
            )
        }
        Column(card, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Usuario: ${prefs.userName}", color = JfText, fontWeight = FontWeight.Bold)
            Text("Servidor: ${prefs.server}", color = JfMuted, fontSize = 13.sp)
            Text("Versión ${BuildConfig.VERSION_NAME}", color = JfMuted, fontSize = 12.sp)
        }
        Column(card, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Chip(if (vpn) "VPN activa" else "Sin VPN", if (vpn) Ok else Bad)
                Spacer(Modifier.width(12.dp))
                Text("Avisar al abrir si no hay VPN", color = JfText, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Switch(checked = avisar, onCheckedChange = { avisar = it; prefs.avisarSinVpn = it })
            }
        }
        // Audio y subtítulos: lo que elegirá solo el reproductor cuando el canal o la película
        // traiga varias pistas.
        Column(card, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Audio y subtítulos", color = JfText, fontWeight = FontWeight.Bold)
            Text("Idioma del audio", color = JfMuted, fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IDIOMAS.forEach { (cod, nombre) ->
                    SelectChip(nombre, audio == cod, { audio = cod; prefs.audioIdioma = cod })
                }
            }
            Text("Idioma de los subtítulos", color = JfMuted, fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                IDIOMAS.forEach { (cod, nombre) ->
                    SelectChip(nombre, subs == cod, { subs = cod; prefs.subsIdioma = cod })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Poner subtítulos siempre que los haya", color = JfText, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Switch(checked = subsSiempre, onCheckedChange = { subsSiempre = it; prefs.subsSiempre = it })
            }
        }
        Column(card, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Refuerzo del sonido", color = JfText, fontWeight = FontWeight.Bold)
            Text(
                "Las películas con sonido 5.1 suelen oírse más bajas que la tele normal. El refuerzo sube su volumen " +
                    "con un limitador para que no distorsione. Si tu tele suena baja con todo (algunas Xiaomi), " +
                    "enciende también «Reforzar el estéreo». Se aplica al empezar la siguiente reproducción.",
                color = JfMuted, fontSize = 13.sp
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(0 to "Apagado", 1 to "Suave (+4 dB)", 2 to "Medio (+7 dB)", 3 to "Fuerte (+10 dB)", 4 to "Máximo (+14 dB)").forEach { (n, nombre) ->
                    SelectChip(nombre, refuerzo == n, { refuerzo = n; prefs.refuerzoDeSonido = n })
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Reforzar también el estéreo (canales y series)", color = JfText, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Switch(checked = refuerzoEstereo, onCheckedChange = { refuerzoEstereo = it; prefs.refuerzoEnEstereo = it })
            }
        }
        Column(card, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val contexto = LocalContext.current
            var seguro by remember { mutableStateOf(com.aurora.tv.Motor.audioSeguro(contexto)) }
            Text("Sonido seguro", color = JfText, fontWeight = FontWeight.Bold)
            Text(
                "Actívalo si en este aparato una película o un canal da error de sonido o se queda mudo. AURA descodifica " +
                    "ella el sonido (Dolby, DTS…) en vez de pasárselo tal cual a la tele o a la barra de sonido. " +
                    "Si AURA detecta el fallo, lo activa sola. Se aplica al empezar la siguiente reproducción.",
                color = JfMuted, fontSize = 13.sp
            )
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Descodificar el sonido en AURA", color = JfText, fontSize = 14.sp, modifier = Modifier.weight(1f))
                Switch(checked = seguro, onCheckedChange = { seguro = it; com.aurora.tv.Motor.ponAudioSeguro(contexto, it) })
            }
        }
        Column(card, verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Biblioteca de canales", color = JfText, fontWeight = FontWeight.Bold)
            Text("Sus carpetas se enseñan como categorías de canales.", color = JfMuted, fontSize = 13.sp)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SelectChip("Detectar sola", tvLib.isBlank(), { tvLib = ""; prefs.tvLibraryId = "" })
                views.forEach { v -> SelectChip(v.name, v.id == tvLib, { tvLib = v.id; prefs.tvLibraryId = v.id }) }
            }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            TvButton("Buscar actualización", primary = false, onClick = onCheckUpdates)
            TvButton("Cerrar sesión", primary = false, onClick = onLogout)
        }
        Spacer(Modifier.height(20.dp))
    }
}

/** Los idiomas que se pueden elegir para el audio y los subtítulos. */
private val IDIOMAS = listOf(
    "spa" to "Español", "eng" to "Inglés", "cat" to "Catalán",
    "glg" to "Gallego", "eus" to "Euskera", "fra" to "Francés", "por" to "Portugués"
)
