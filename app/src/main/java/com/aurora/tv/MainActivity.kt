package com.aurora.tv

import android.app.AlertDialog
import android.app.UiModeManager
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.Configuration
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.LiveTv
import androidx.compose.material.icons.rounded.PlaylistPlay
import androidx.compose.material.icons.rounded.Movie
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Tv
import androidx.compose.material.icons.rounded.VpnLock
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.Dp
import com.aurora.tv.ui.focoTv
import com.aurora.tv.ui.Encogida
import com.aurora.tv.ui.Browser
import com.aurora.tv.ui.LibraryTab
import com.aurora.tv.ui.ListasTab
import com.aurora.tv.ui.LocalCompact
import com.aurora.tv.ui.LocalIsTv
import com.aurora.tv.ui.AvisoEnPantalla
import com.aurora.tv.ui.Marca
import com.aurora.tv.ui.RoundIconButton
import com.aurora.tv.ui.TvTab
import com.aurora.tv.ui.JfMuted
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.snapshots.SnapshotStateList
import androidx.compose.runtime.toMutableStateList
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog as M3AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aurora.tv.ui.AuroraTheme
import com.aurora.tv.ui.Bad
import com.aurora.tv.ui.DetailScreen
import com.aurora.tv.ui.HomeTab
import com.aurora.tv.ui.hayTv
import com.aurora.tv.ui.JfBg
import com.aurora.tv.ui.JfGradient
import com.aurora.tv.ui.LoginScreen
import com.aurora.tv.ui.Ok
import com.aurora.tv.ui.SearchTab
import com.aurora.tv.ui.SeriesScreen
import com.aurora.tv.ui.SettingsTab
import com.aurora.tv.ui.playItem
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // Tableta: siempre en horizontal. Móvil: siempre en vertical (en horizontal no cabe:
        // la barra de arriba y el menú de abajo se comen la pantalla). En la tele no se toca.
        if (!esTele(this)) {
            requestedOrientation =
                if (resources.configuration.smallestScreenWidthDp >= 600)
                    android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                else android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
        }
        setContent {
            // Con la letra del sistema muy grande los botones se cortaban (p. ej. «Ver ficha» del
            // cartel de Inicio): la letra crece con el ajuste del teléfono, pero como mucho un 15 %
            val d = androidx.compose.ui.platform.LocalDensity.current
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.ui.platform.LocalDensity provides
                    androidx.compose.ui.unit.Density(d.density, d.fontScale.coerceAtMost(1.15f))
            ) { AuroraTheme { App() } }
        }
    }
}


@Composable
fun App() {
    val ctx = LocalContext.current
    val prefs = remember { Prefs(ctx) }
    val api = remember { JellyfinApi(prefs) }
    var logged by remember { mutableStateOf(prefs.loggedIn) }
    val vpn by rememberVpnState()
    var vpnDialog by remember { mutableStateOf(false) }
    var update by remember { mutableStateOf<Updater.Update?>(null) }
    var updateMsg by remember { mutableStateOf("") }
    var downloading by remember { mutableStateOf(-1) }
    val scope = rememberCoroutineScope()

    // Aviso automático de VPN al abrir
    LaunchedEffect(Unit) {
        if (!Vpn.activa(ctx) && prefs.avisarSinVpn) vpnDialog = true
        update = Updater.check()
    }

    Box(Modifier.fillMaxSize().background(JfBg)) {
        if (!logged) LoginScreen(prefs, api) { logged = true }
        else MainScreen(prefs, api, vpn,
            onCheckUpdates = {
                scope.launch {
                    val u = Updater.check()
                    if (u == null) updateMsg = "Ya tienes la última versión (${BuildConfig.VERSION_NAME})." else update = u
                }
            },
            onLogout = {
                Avisos.para()
                // Primero se cierra en el servidor, con el testigo todavía guardado; luego aquí
                val api = JellyfinApi(prefs)
                Thread { kotlinx.coroutines.runBlocking { api.cierraSesion() }; prefs.logout() }.apply { start(); join(3_000) }
                prefs.logout()
                logged = false
            })
    }

    if (vpnDialog) {
        M3AlertDialog(
            onDismissRequest = { vpnDialog = false },
            title = { Text("⚠ No hay VPN activa") },
            text = { Text("Tu conexión no va por una VPN. Actívala antes de ver los canales si quieres navegar protegido.") },
            confirmButton = { TextButton(onClick = { vpnDialog = false }) { Text("Continuar") } },
            dismissButton = { TextButton(onClick = { prefs.avisarSinVpn = false; vpnDialog = false }) { Text("No volver a avisar") } }
        )
    }
    if (updateMsg.isNotBlank()) {
        M3AlertDialog(onDismissRequest = { updateMsg = "" }, title = { Text("Actualizaciones") }, text = { Text(updateMsg) },
            confirmButton = { TextButton(onClick = { updateMsg = "" }) { Text("Aceptar") } })
    }
    val u = update
    if (u != null) {
        M3AlertDialog(
            onDismissRequest = { if (downloading < 0) update = null },
            title = { Text("Nueva versión disponible: ${u.name}") },
            text = {
                Column {
                    if (u.notes.isNotBlank()) Text(u.notes.take(600))
                    if (downloading >= 0) {
                        Spacer(Modifier.padding(6.dp))
                        Text("Descargando… $downloading %")
                        LinearProgressIndicator(progress = { downloading / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                }
            },
            confirmButton = {
                TextButton(enabled = downloading < 0, onClick = click@{
                    if (!Updater.canInstall(ctx)) {
                        AlertDialog.Builder(ctx).setTitle("Permiso necesario")
                            .setMessage("Para instalar la actualización, permite a AURA «instalar aplicaciones desconocidas» y vuelve a pulsar Actualizar.")
                            .setPositiveButton("Abrir ajustes") { _, _ -> Updater.openInstallPermission(ctx) }
                            .setNegativeButton("Cancelar", null).show()
                        return@click
                    }
                    downloading = 0
                    scope.launch {
                        try {
                            val f = Updater.download(ctx, u) { p -> downloading = p }
                            Updater.install(ctx, f)
                        } catch (e: Exception) {
                            updateMsg = "No se ha podido descargar: ${e.message}"
                        } finally {
                            downloading = -1
                            update = null
                        }
                    }
                }) { Text("Actualizar ahora") }
            },
            dismissButton = { TextButton(enabled = downloading < 0, onClick = { update = null }) { Text("Más tarde") } }
        )
    }
}

enum class Dest(val label: String, val icon: ImageVector) {
    INICIO("Inicio", Icons.Rounded.Home),
    TV("TV", Icons.Rounded.LiveTv),
    PELICULAS("Películas", Icons.Rounded.Movie),
    SERIES("Series", Icons.Rounded.Tv),
    LIBROS("Libros", Icons.Rounded.Book),
    BUSCAR("Buscar", Icons.Rounded.Search),
    LISTAS("Mis listas", Icons.Rounded.PlaylistPlay),
    AJUSTES("Ajustes", Icons.Rounded.Settings)
}

private val PRINCIPALES = listOf(Dest.INICIO, Dest.TV, Dest.PELICULAS, Dest.SERIES, Dest.LIBROS)

/** Secciones del menú. Si el servidor no tiene biblioteca de canales, TV no se enseña. */
/** En la tele no se ofrece «Libros»: el lector es táctil y de cerca, a 3 metros no se lee. */
private fun principales(hayCanales: Boolean, tele: Boolean = false) =
    PRINCIPALES.filter { (it != Dest.TV || hayCanales) && (it != Dest.LIBROS || !tele) }

/** Android TV, Google TV o Fire TV (se maneja con mando). */
fun esTele(ctx: Context): Boolean {
    val ui = ctx.getSystemService(Context.UI_MODE_SERVICE) as? UiModeManager
    return ui?.currentModeType == Configuration.UI_MODE_TYPE_TELEVISION ||
        ctx.packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK) ||
        ctx.packageManager.hasSystemFeature("amazon.hardware.fire_tv")
}

private fun tiposDe(collectionType: String?): String? = when (collectionType) {
    "movies" -> "Movie"
    "tvshows" -> "Series"
    "books" -> "Book"
    else -> null
}

@Composable
fun MainScreen(prefs: Prefs, api: JellyfinApi, vpn: Boolean, onCheckUpdates: () -> Unit, onLogout: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isTv = remember { esTele(ctx) }
    // Dónde se estaba y por qué carpetas se había entrado: se guarda, así al volver del
    // reproductor (o si Android rehace la pantalla) se vuelve al mismo sitio y no a Inicio.
    var destName by rememberSaveable { mutableStateOf(Dest.INICIO.name) }
    val dest = Dest.valueOf(destName)
    val stack = rememberSaveable(
        saver = listSaver<SnapshotStateList<Item>, Item>(save = { it.toList() }, restore = { it.toMutableStateList() })
    ) { mutableStateListOf<Item>() }
    var hayCanales by rememberSaveable { mutableStateOf(true) }
    var avisoVpnTv by remember { mutableStateOf(false) }
    // Aviso grande al entrar en TV: siempre que no haya VPN, como se pidió
    LaunchedEffect(destName) {
        if (destName == Dest.TV.name && !Vpn.activa(ctx)) avisoVpnTv = true
    }
    LaunchedEffect(Unit) {
        hayCanales = hayTv(api, prefs)
        if (!hayCanales && destName == Dest.TV.name) destName = Dest.INICIO.name
    }
    var problem by remember { mutableStateOf("") }
    val showProblem: (String) -> Unit = { problem = it }
    val pop: () -> Unit = { if (stack.isNotEmpty()) stack.removeAt(stack.lastIndex) }
    val go: (Dest) -> Unit = { d -> stack.clear(); destName = d.name }

    val open: (Item) -> Unit = { i ->
        when {
            // Los libros también tienen su ficha: carátula, de qué van y botón de leer
            i.type == "Book" -> stack.add(i)
            i.type == "Season" -> {}
            else -> stack.add(i)
        }
    }

    if (avisoVpnTv) M3AlertDialog(
        onDismissRequest = { avisoVpnTv = false },
        icon = { Icon(Icons.Rounded.Warning, null, tint = Bad, modifier = Modifier.size(42.dp)) },
        title = { Text("Sin VPN", fontWeight = FontWeight.Black, fontSize = 26.sp) },
        text = {
            Text(
                "Tu conexión NO va por una VPN.\n\n" +
                    "Para ver los canales conviene encenderla antes: sin ella, tu operador ve lo que estás viendo.",
                fontSize = 16.sp, lineHeight = 22.sp
            )
        },
        confirmButton = { TextButton(onClick = { avisoVpnTv = false }) { Text("Lo he entendido", fontSize = 16.sp) } }
    )

    BackHandler(enabled = stack.isNotEmpty()) { pop() }
    BackHandler(enabled = stack.isEmpty() && dest != Dest.INICIO) { destName = Dest.INICIO.name }

    // La conexión con el servidor por la que llegan los avisos del plugin (canal caído, cuenta
    // a punto de caducar, aviso del operador…). Se abre al entrar y se cierra al salir.
    DisposableEffect(Unit) {
        Avisos.arranca(prefs)
        onDispose { }
    }
    // Y se le dice qué sabe hacer este aparato, para que salga bien en el panel del servidor
    LaunchedEffect(Unit) { api.anunciaElAparato() }

    val content: @Composable () -> Unit = {
        val top = stack.lastOrNull()
        if (top != null) {
            key(top.id) {
                when {
                    top.type == "Series" -> SeriesScreen(api, top, open, pop)
                    top.isBrowsable -> Browser(api, top, tiposDe(top.collectionType), open, onBack = pop)
                    else -> DetailScreen(api, top, showProblem, pop)
                }
            }
        } else key(dest) {
            when (dest) {
                Dest.INICIO -> HomeTab(api, open)
                Dest.TV -> TvTab(api, prefs, open)
                Dest.PELICULAS -> LibraryTab(api, "movies", "Movie", "No hay películas", open)
                Dest.SERIES -> LibraryTab(api, "tvshows", "Series", "No hay series", open)
                Dest.LIBROS -> LibraryTab(api, "books", "Book", "No hay libros", open)
                Dest.BUSCAR -> SearchTab(api, open)
                Dest.LISTAS -> ListasTab(api, open)
                Dest.AJUSTES -> SettingsTab(prefs, api, vpn, onCheckUpdates, onLogout)
            }
        }
    }

    BoxWithConstraints(Modifier.fillMaxSize().background(JfBg)) {
        val compact = !isTv && maxWidth < 600.dp
        CompositionLocalProvider(LocalCompact provides compact, LocalIsTv provides isTv) {
            // Mismo esquema en móvil, móvil desplegable, tableta y tele: barra de arriba con la
            // marca y la VPN, y menú abajo. Sin barras laterales negras comiendo pantalla.
            // En la tele: margen de seguridad (muchos televisores recortan un 3-5 % del borde
            // de la imagen) y el menú de secciones ARRIBA, para no tener que bajar por todo
            // el catálogo con el mando para cambiar de pestaña.
            Column(if (isTv) Modifier.fillMaxSize().padding(horizontal = 36.dp, vertical = 20.dp) else Modifier.fillMaxSize()) {
                if (stack.isEmpty()) TopBar(
                    vpn,
                    onSearch = { go(Dest.BUSCAR) },
                    onListas = { go(Dest.LISTAS) },
                    onSettings = { go(Dest.AJUSTES) }
                )
                if (isTv && stack.isEmpty()) BottomBar(dest.takeIf { it in PRINCIPALES }, principales(hayCanales, true), onSelect = go)
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    content()
                    // Los avisos del plugin van por encima de todo
                    AvisoEnPantalla()
                }
                if (!isTv) BottomBar(dest.takeIf { it in PRINCIPALES }, principales(hayCanales), onSelect = go)
            }
        }
    }

    if (problem.isNotBlank()) {
        M3AlertDialog(
            onDismissRequest = { problem = "" },
            title = { Text("No se puede reproducir en este aparato") },
            text = { Text(problem) },
            confirmButton = { TextButton(onClick = { problem = "" }) { Text("Aceptar") } }
        )
    }
}

/** Marca de AURA: cuadrado con el degradado de Jellyfin y un triángulo de reproducir. */
@Composable
private fun LogoMark(size: Dp) {
    Box(Modifier.size(size).clip(RoundedCornerShape(size / 3.5f)).background(JfGradient), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.PlayArrow, null, tint = Color.White, modifier = Modifier.size(size * 0.7f))
    }
}

@Composable
private fun VpnBadge(vpn: Boolean, onClick: () -> Unit) {
    var focused by remember { mutableStateOf(false) }
    val c = if (vpn) Ok else Bad
    Row(
        Modifier.clip(RoundedCornerShape(50)).background(c.copy(alpha = 0.18f))
            .then(if (focused) Modifier.border(2.dp, Color.White, RoundedCornerShape(50)) else Modifier)
            .onFocusChanged { focused = it.isFocused }
            .clickable { onClick() }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(if (vpn) Icons.Rounded.VpnLock else Icons.Rounded.Warning, null, tint = c, modifier = Modifier.size(16.dp))
        Spacer(Modifier.width(5.dp))
        Text(if (vpn) "VPN" else "Sin VPN", color = c, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

@Composable
private fun TopBar(
    vpn: Boolean, onSearch: () -> Unit, onListas: () -> Unit, onSettings: () -> Unit,
    // En la tele las secciones van AQUÍ, en la misma línea que la marca: una tele tiene muy
    // poca altura útil y una segunda barra entera se comía media carátula.
    secciones: List<Dest> = emptyList(), elegida: Dest? = null, onSeccion: (Dest) -> Unit = {}
) {
    // En pantallas estrechas (móvil plegado, letra grande del sistema) la barra entera se
    // encoge en proporción para que quepan la marca, la VPN y los tres botones sin cortarse
    Encogida(400.dp) {
    Row(Modifier.fillMaxWidth().height(if (secciones.isEmpty()) 60.dp else 50.dp).padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        LogoMark(30.dp)
        Spacer(Modifier.width(10.dp))
        Marca()
        if (secciones.isNotEmpty()) {
            Spacer(Modifier.width(22.dp))
            secciones.forEach { d ->
                val sel = d == elegida
                Row(
                    Modifier.padding(end = 6.dp).clip(RoundedCornerShape(50))
                        .then(if (sel) Modifier.background(JfGradient) else Modifier)
                        .focoTv(RoundedCornerShape(50)).clickable { onSeccion(d) }
                        .padding(horizontal = 13.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(d.icon, null, tint = if (sel) Color.White else JfMuted, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(d.label, color = if (sel) Color.White else JfMuted, fontSize = 13.sp,
                        fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
                }
            }
        }
        Spacer(Modifier.weight(1f))
        VpnBadge(vpn, onSettings)
        Spacer(Modifier.width(6.dp))
        RoundIconButton(Icons.Rounded.Search, "Buscar", onSearch)
        Spacer(Modifier.width(4.dp))
        RoundIconButton(Icons.Rounded.PlaylistPlay, "Mis listas", onListas)
        Spacer(Modifier.width(4.dp))
        RoundIconButton(Icons.Rounded.Settings, "Ajustes", onSettings)
    }
    }
}


@Composable
private fun BottomBar(selected: Dest?, secciones: List<Dest>, onSelect: (Dest) -> Unit) {
    // Cada sección necesita unos 78 dp para que su nombre («Películas») no se corte
    Encogida(78.dp * secciones.size.coerceAtLeast(1)) {
    Row(
        Modifier.fillMaxWidth().background(Color(0xFF181818)).padding(top = 6.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.SpaceEvenly
    ) {
        secciones.forEach { d ->
            val sel = d == selected
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(12.dp)).focoTv(RoundedCornerShape(12.dp)).clickable { onSelect(d) }.padding(vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Box(
                    Modifier.size(width = 56.dp, height = 30.dp).clip(RoundedCornerShape(50))
                        .then(if (sel) Modifier.background(JfGradient) else Modifier),
                    contentAlignment = Alignment.Center
                ) { Icon(d.icon, d.label, tint = if (sel) Color.White else JfMuted, modifier = Modifier.size(22.dp)) }
                Spacer(Modifier.height(3.dp))
                Text(d.label, color = if (sel) Color.White else JfMuted, fontSize = 11.sp, fontWeight = if (sel) FontWeight.Bold else FontWeight.Medium, maxLines = 1)
            }
        }
    }
    }
}
