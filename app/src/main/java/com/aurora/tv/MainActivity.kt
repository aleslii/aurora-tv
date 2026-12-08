package com.aurora.tv

import android.app.AlertDialog
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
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
import com.aurora.tv.ui.Chip
import com.aurora.tv.ui.DetailScreen
import com.aurora.tv.ui.GridTab
import com.aurora.tv.ui.HomeTab
import com.aurora.tv.ui.IptvTab
import com.aurora.tv.ui.JfBg
import com.aurora.tv.ui.JfGradient
import com.aurora.tv.ui.LoginScreen
import com.aurora.tv.ui.Ok
import com.aurora.tv.ui.SearchTab
import com.aurora.tv.ui.SeriesScreen
import com.aurora.tv.ui.SettingsTab
import com.aurora.tv.ui.TvButton
import com.aurora.tv.ui.openBook
import com.aurora.tv.ui.playItem
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { AuroraTheme { App() } }
    }
}

private val TABS = listOf("Inicio", "TV en directo", "Películas", "Series", "Libros", "IPTV", "Buscar", "Ajustes")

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
            onLogout = { prefs.logout(); logged = false })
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
                            .setMessage("Para instalar la actualización, permite a Aurora TV «instalar aplicaciones desconocidas» y vuelve a pulsar Actualizar.")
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

@Composable
fun MainScreen(prefs: Prefs, api: JellyfinApi, vpn: Boolean, onCheckUpdates: () -> Unit, onLogout: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tab by remember { mutableStateOf(0) }
    val stack = remember { mutableStateListOf<Item>() }
    var problem by remember { mutableStateOf("") }
    val showProblem: (String) -> Unit = { problem = it }

    val open: (Item) -> Unit = { i ->
        when (i.type) {
            "Series" -> stack.add(i)
            "Movie", "Episode", "Video", "MusicVideo" -> stack.add(i)
            "TvChannel" -> scope.launch { playItem(ctx, api, i, true, showProblem) }
            "Book" -> openBook(ctx, api, i)
            "Season" -> {}
            else -> stack.add(i)
        }
    }

    BackHandler(enabled = stack.isNotEmpty()) { stack.removeAt(stack.lastIndex) }

    Column(Modifier.fillMaxSize()) {
        // Barra superior: logotipo, pestañas y estado de la VPN
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("Aurora", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Black,
                modifier = Modifier.background(JfGradient, androidx.compose.foundation.shape.RoundedCornerShape(10.dp)).padding(horizontal = 12.dp, vertical = 4.dp))
            Spacer(Modifier.width(16.dp))
            LazyRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(TABS.size) { idx ->
                    TvButton(TABS[idx], primary = idx == tab && stack.isEmpty(), onClick = { stack.clear(); tab = idx })
                }
            }
            Spacer(Modifier.width(12.dp))
            Chip(if (vpn) "🛡 VPN" else "⚠ Sin VPN", if (vpn) Ok else Bad)
        }
        Box(Modifier.fillMaxSize()) {
            val top = stack.lastOrNull()
            if (top != null) {
                key(top.id) {
                    if (top.type == "Series") SeriesScreen(api, top, open) else DetailScreen(api, top, showProblem)
                }
            } else key(tab) { when (tab) {
                0 -> HomeTab(api, open)
                1 -> GridTab(api, { api.liveChannels() }, wide = true, empty = "No hay canales de TV en el servidor", onOpen = open)
                2 -> GridTab(api, { api.items("Movie") }, empty = "No hay películas", onOpen = open)
                3 -> GridTab(api, { api.items("Series") }, empty = "No hay series", onOpen = open)
                4 -> GridTab(api, { api.items("Book") }, empty = "No hay libros", onOpen = open)
                5 -> IptvTab(prefs)
                6 -> SearchTab(api, open)
                else -> SettingsTab(prefs, vpn, onCheckUpdates, onLogout)
            } }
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
