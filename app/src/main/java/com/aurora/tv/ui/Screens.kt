package com.aurora.tv.ui

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.aurora.tv.BuildConfig
import com.aurora.tv.DeviceCaps
import com.aurora.tv.Item
import com.aurora.tv.JellyfinApi
import com.aurora.tv.M3u
import com.aurora.tv.M3uChannel
import com.aurora.tv.MediaSource
import com.aurora.tv.PlayerActivity
import com.aurora.tv.Prefs
import kotlinx.coroutines.launch

// ===================================================================== reproducir (siempre directo)
/** Pide la fuente, comprueba el aparato y, si puede, reproduce. Si no, avisa y NO reproduce. */
suspend fun playItem(ctx: Context, api: JellyfinApi, item: Item, fromStart: Boolean, onProblem: (String) -> Unit) {
    try {
        val ms = api.playbackInfo(item.id)
        val r = DeviceCaps.check(ctx, ms)
        if (!r.ok) {
            onProblem("${r.resumen}\n\n" + r.problemas.joinToString("\n") { "• $it" } + "\n\nNo se reproduce y no se pide al servidor que lo convierta.")
            return
        }
        PlayerActivity.currentSource = ms
        val title = if (item.seriesName != null) "${item.seriesName} - ${item.name}" else item.name
        PlayerActivity.start(ctx, api.directStreamUrl(item.id, ms), title, item.id, live = item.type == "TvChannel", startMs = if (fromStart) 0L else item.resumeTicks / 10_000)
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

private fun subtitleOf(i: Item): String? = when (i.type) {
    "Episode" -> listOfNotNull(i.seriesName, i.parentIndexNumber?.let { s -> "T$s" + (i.indexNumber?.let { "E$it" } ?: "") }).joinToString(" • ")
    "TvChannel" -> i.channelNumber
    else -> i.year?.toString()
}

// ===================================================================== login
@Composable
fun LoginScreen(prefs: Prefs, api: JellyfinApi, onDone: () -> Unit) {
    var server by remember { mutableStateOf(prefs.server) }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxSize().background(JfBg)) {
        Box(Modifier.weight(1f).fillMaxHeight().background(JfGradient), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("Aurora TV", color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Black)
                Text("TV • Películas • Series • Libros", color = Color.White, fontSize = 18.sp)
                Spacer(Modifier.height(30.dp))
                Text("Código de este aparato", color = Color(0xCCFFFFFF), fontSize = 13.sp)
                Text(prefs.deviceCode, color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Black)
                Text("Solo los aparatos autorizados para tu usuario pueden entrar", color = Color(0xCCFFFFFF), fontSize = 12.sp)
            }
        }
        Column(Modifier.weight(1f).fillMaxHeight().padding(48.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
            Text("Entrar", color = JfText, fontSize = 30.sp, fontWeight = FontWeight.Black)
            Spacer(Modifier.height(16.dp))
            if (BuildConfig.DEFAULT_SERVER.isBlank()) {
                OutlinedTextField(server, { server = it }, label = { Text("Servidor (ej. http://192.168.1.10:8096)") }, singleLine = true, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
                Spacer(Modifier.height(10.dp))
            }
            OutlinedTextField(user, { user = it }, label = { Text("Usuario") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(pass, { pass = it }, label = { Text("Contraseña") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password), modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(18.dp))
            TvButton(if (busy) "Conectando…" else "Entrar", enabled = !busy, onClick = {
                error = ""
                busy = true
                scope.launch {
                    try {
                        val url = server.trim().trimEnd('/').let { if (it.startsWith("http")) it else "http://$it" }
                        api.ping(url)
                        prefs.server = url
                        api.login(user.trim(), pass)
                        onDone()
                    } catch (e: Exception) {
                        error = e.message ?: "No se ha podido conectar"
                    } finally {
                        busy = false
                    }
                }
            })
            if (error.isNotBlank()) Text(error, color = Bad, fontSize = 14.sp, modifier = Modifier.padding(top = 14.dp))
        }
    }
}

// ===================================================================== inicio
@Composable
fun HomeTab(api: JellyfinApi, onOpen: (Item) -> Unit) {
    var rows by remember { mutableStateOf<List<Pair<String, List<Item>>>?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(Unit) {
        try {
            val r = ArrayList<Pair<String, List<Item>>>()
            runCatching { api.resume() }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { r.add("Seguir viendo" to it) }
            runCatching { api.latest("Movie") }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { r.add("Últimas películas" to it) }
            runCatching { api.latest("Series") }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { r.add("Últimas series" to it) }
            runCatching { api.liveChannels().take(30) }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { r.add("TV en directo" to it) }
            runCatching { api.latest("Book") }.getOrNull()?.takeIf { it.isNotEmpty() }?.let { r.add("Libros nuevos" to it) }
            rows = r
        } catch (e: Exception) {
            error = e.message ?: "Error"
        }
    }
    when {
        error.isNotBlank() -> Message(error, Bad)
        rows == null -> Loading()
        rows!!.isEmpty() -> Message("La biblioteca está vacía")
        else -> LazyColumn(contentPadding = PaddingValues(bottom = 40.dp)) {
            items(rows!!) { (titulo, lista) ->
                SectionTitle(titulo)
                LazyRow(contentPadding = PaddingValues(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(lista) { i ->
                        val wide = i.type == "TvChannel" || titulo == "Seguir viendo"
                        PosterCard(
                            title = i.name, subtitle = subtitleOf(i),
                            imageUrl = api.imageUrl(i.id, i.imageTag, height = 400),
                            width = if (wide) 220.dp else 140.dp, aspect = if (wide) 16f / 9f else 2f / 3f,
                            progress = if (i.runTimeTicks != null && i.runTimeTicks > 0) i.resumeTicks.toFloat() / i.runTimeTicks else 0f,
                            onClick = { onOpen(i) }
                        )
                    }
                }
            }
        }
    }
}

// ===================================================================== rejilla (películas, series, libros, canales)
@Composable
fun GridTab(api: JellyfinApi, load: suspend () -> List<Item>, wide: Boolean = false, empty: String, onOpen: (Item) -> Unit) {
    var list by remember { mutableStateOf<List<Item>?>(null) }
    var error by remember { mutableStateOf("") }
    LaunchedEffect(empty) {
        try { list = load() } catch (e: Exception) { error = e.message ?: "Error" }
    }
    when {
        error.isNotBlank() -> Message(error, Bad)
        list == null -> Loading()
        list!!.isEmpty() -> Message(empty)
        else -> LazyVerticalGrid(
            columns = GridCells.Adaptive(if (wide) 220.dp else 150.dp),
            contentPadding = PaddingValues(12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            items(list!!) { i ->
                PosterCard(
                    title = i.name, subtitle = subtitleOf(i),
                    imageUrl = api.imageUrl(i.id, i.imageTag, height = 450),
                    width = if (wide) 220.dp else 150.dp, aspect = if (wide) 16f / 9f else 2f / 3f,
                    badge = if (i.played) "VISTO" else null,
                    onClick = { onOpen(i) }
                )
            }
        }
    }
}

// ===================================================================== ficha (película / episodio)
@Composable
fun DetailScreen(api: JellyfinApi, item: Item, onProblem: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var ms by remember { mutableStateOf<MediaSource?>(null) }
    var check by remember { mutableStateOf<DeviceCaps.Result?>(null) }
    LaunchedEffect(item.id) {
        runCatching { api.playbackInfo(item.id) }.getOrNull()?.let { m ->
            ms = m
            check = DeviceCaps.check(ctx, m)
        }
    }
    Box(Modifier.fillMaxSize()) {
        val back = api.backdropUrl(item) ?: api.imageUrl(item.id, item.imageTag, height = 1080)
        if (back != null) AsyncImage(back, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(listOf(Color(0xF2101010), Color(0xCC101010), Color(0x33101010)))))
        Column(Modifier.fillMaxHeight().fillMaxWidth(0.62f).padding(48.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center) {
            if (item.seriesName != null) Text(item.seriesName, color = JfBlue, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text(item.name, color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Black, lineHeight = 44.sp)
            Spacer(Modifier.height(10.dp))
            Pills(listOfNotNull(
                item.year?.toString(), item.officialRating,
                item.communityRating?.let { "★ %.1f".format(it) },
                item.runTimeTicks?.let { "${it / 600_000_000} min" },
                item.genres.take(3).joinToString(", ").ifBlank { null }
            ))
            Spacer(Modifier.height(14.dp))
            val c = check
            when {
                ms == null -> Text("Comprobando el fichero…", color = JfMuted, fontSize = 13.sp)
                c != null -> {
                    Text(c.resumen, color = JfText, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(6.dp))
                    if (c.ok) Chip("✔ Reproducción directa en este aparato", Ok)
                    else {
                        Chip("✖ Este aparato no puede reproducirlo", Bad)
                        c.problemas.forEach { Text("• $it", color = Color(0xFFFFB4AB), fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(item.overview, color = JfText, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 8)
            Spacer(Modifier.height(22.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val resume = item.resumeTicks > 0
                TvButton(if (resume) "▶ Continuar" else "▶ Reproducir", onClick = { scope.launch { playItem(ctx, api, item, false, onProblem) } })
                if (resume) TvButton("Desde el principio", primary = false, onClick = { scope.launch { playItem(ctx, api, item, true, onProblem) } })
            }
        }
    }
}

// ===================================================================== serie
@Composable
fun SeriesScreen(api: JellyfinApi, series: Item, onOpen: (Item) -> Unit) {
    var seasons by remember { mutableStateOf<List<Item>?>(null) }
    var season by remember { mutableStateOf<Item?>(null) }
    var episodes by remember { mutableStateOf<List<Item>?>(null) }
    LaunchedEffect(series.id) {
        seasons = runCatching { api.seasons(series.id) }.getOrDefault(emptyList())
        season = seasons?.firstOrNull()
    }
    LaunchedEffect(season?.id) {
        val s = season ?: return@LaunchedEffect
        episodes = null
        episodes = runCatching { api.episodes(series.id, s.id) }.getOrDefault(emptyList())
    }
    Box(Modifier.fillMaxSize()) {
        api.backdropUrl(series)?.let { AsyncImage(it, null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize()) }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color(0x99101010), Color(0xF2101010)))))
        Column(Modifier.fillMaxSize().padding(24.dp)) {
            Text(series.name, color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Black)
            Pills(listOfNotNull(series.year?.toString(), series.officialRating, series.communityRating?.let { "★ %.1f".format(it) }))
            Text(series.overview, color = JfText, fontSize = 14.sp, maxLines = 3, modifier = Modifier.padding(vertical = 10.dp).fillMaxWidth(0.7f))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(seasons ?: emptyList()) { s ->
                    TvButton(s.name, primary = s.id == season?.id, onClick = { season = s })
                }
            }
            Spacer(Modifier.height(14.dp))
            when {
                episodes == null -> Loading()
                episodes!!.isEmpty() -> Message("Sin episodios")
                else -> LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(horizontal = 4.dp)) {
                    items(episodes!!) { e ->
                        PosterCard(
                            title = "${e.indexNumber ?: ""}. ${e.name}", subtitle = e.runTimeTicks?.let { "${it / 600_000_000} min" },
                            imageUrl = api.imageUrl(e.id, e.imageTag, height = 360), width = 260.dp, aspect = 16f / 9f,
                            badge = if (e.played) "VISTO" else null,
                            progress = if (e.runTimeTicks != null && e.runTimeTicks > 0) e.resumeTicks.toFloat() / e.runTimeTicks else 0f,
                            onClick = { onOpen(e) }
                        )
                    }
                }
            }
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
    when {
        prefs.m3uUrl.isBlank() -> Message("Pon la dirección de tu lista IPTV (M3U) en Ajustes.\nLos canales de TV del servidor están en «TV en directo».")
        error.isNotBlank() -> Message(error, Bad)
        channels == null -> Loading()
        else -> Row(Modifier.fillMaxSize()) {
            val groups = channels!!.map { it.group }.distinct()
            LazyColumn(Modifier.width(240.dp).fillMaxHeight().background(JfSurface).padding(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(groups) { g ->
                    TvButton("$g (${channels!!.count { it.group == g }})", primary = g == group, onClick = { group = g }, modifier = Modifier.fillMaxWidth())
                }
            }
            LazyVerticalGrid(
                columns = GridCells.Adaptive(200.dp), contentPadding = PaddingValues(12.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                items(channels!!.filter { it.group == group }) { c ->
                    PosterCard(title = c.name, subtitle = c.group, imageUrl = c.logo, width = 200.dp, aspect = 16f / 9f,
                        onClick = { PlayerActivity.currentSource = null; PlayerActivity.start(ctx, c.url, c.name, null, live = true) })
                }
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
        kotlinx.coroutines.delay(400)
        busy = true
        results = runCatching { api.search(text.trim()) }.getOrDefault(emptyList())
        busy = false
    }
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        OutlinedTextField(text, { text = it }, label = { Text("Buscar películas, series, episodios, libros o canales") }, singleLine = true, modifier = Modifier.fillMaxWidth(0.7f))
        Spacer(Modifier.height(12.dp))
        if (busy) Text("Buscando…", color = JfMuted)
        LazyVerticalGrid(columns = GridCells.Adaptive(150.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            items(results) { i ->
                PosterCard(title = i.name, subtitle = (i.type.let { t -> mapOf("Movie" to "Película", "Series" to "Serie", "Episode" to "Episodio", "Book" to "Libro", "TvChannel" to "Canal")[t] ?: t }) + (subtitleOf(i)?.let { " • $it" } ?: ""),
                    imageUrl = api.imageUrl(i.id, i.imageTag), onClick = { onOpen(i) })
            }
        }
    }
}

// ===================================================================== ajustes
@Composable
fun SettingsTab(prefs: Prefs, vpn: Boolean, onCheckUpdates: () -> Unit, onLogout: () -> Unit) {
    var m3u by remember { mutableStateOf(prefs.m3uUrl) }
    var avisar by remember { mutableStateOf(prefs.avisarSinVpn) }
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize().padding(24.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text("Ajustes", color = JfText, fontSize = 28.sp, fontWeight = FontWeight.Black)
        Box(Modifier.fillMaxWidth(0.8f).clip(RoundedCornerShape(16.dp)).background(JfSurface).padding(18.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Usuario: ${prefs.userName}", color = JfText, fontWeight = FontWeight.Bold)
                Text("Servidor: ${prefs.server}", color = JfMuted)
                Text("Código de este aparato: ${prefs.deviceCode}", color = JfText, fontWeight = FontWeight.Bold)
                Text("Identificador completo: ${prefs.deviceId}", color = JfMuted, fontSize = 12.sp)
                Text("Versión ${BuildConfig.VERSION_NAME}", color = JfMuted, fontSize = 12.sp)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Chip(if (vpn) "🛡 VPN activa" else "⚠ Sin VPN", if (vpn) Ok else Bad)
            Text("Avisar al abrir si no hay VPN", color = JfText)
            Switch(checked = avisar, onCheckedChange = { avisar = it; prefs.avisarSinVpn = it })
        }
        OutlinedTextField(m3u, { m3u = it }, label = { Text("Lista IPTV (URL M3U o get.php de Xtream con type=m3u_plus)") }, singleLine = true, modifier = Modifier.fillMaxWidth(0.8f), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            TvButton("Guardar lista IPTV", onClick = { prefs.m3uUrl = m3u; Toast.makeText(ctx, "Lista guardada", Toast.LENGTH_SHORT).show() })
            TvButton("Buscar actualización", primary = false, onClick = onCheckUpdates)
            TvButton("Cerrar sesión", primary = false, onClick = onLogout)
        }
    }
}
