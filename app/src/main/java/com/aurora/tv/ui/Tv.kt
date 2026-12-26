package com.aurora.tv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.aspectRatio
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.coerceIn
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import com.aurora.tv.Compatibilidad
import com.aurora.tv.Hls
import com.aurora.tv.Item
import com.aurora.tv.JellyfinApi
import com.aurora.tv.Motor
import com.aurora.tv.Stream
import kotlinx.coroutines.launch
import kotlinx.coroutines.delay
import android.app.Activity
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.foundation.horizontalScroll
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Density
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

/**
 * LA PANTALLA DE TV, con su estética propia.
 *
 * Nada que ver con Categorías: a la izquierda, ocupando todo el hueco, el visor del canal
 * elegido, centrado y con su marco de escuadras; debajo, el cartel con el número, el logo y el
 * nombre, y la botonera del reproductor. A la derecha, una franja estrecha con el buscador
 * arriba, el desplegable de categorías justo debajo y los canales en filas pequeñas.
 */
@OptIn(UnstableApi::class)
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
    var desplegado by remember { mutableStateOf(false) }
    var elegido by remember(categoriaId) { mutableStateOf<Item?>(null) }
    var favorito by remember(elegido?.id) { mutableStateOf(elegido?.favorite ?: false) }
    var franjaVisible by remember { mutableStateOf(true) }
    var panel by remember { mutableStateOf("") }
    var completa by remember { mutableStateOf(false) }
    var aspecto by remember { mutableIntStateOf(0) }
    val tareas = rememberCoroutineScope()
    val ctx = LocalContext.current

    // ---- el reproductor que vive DENTRO de la pestaña, para no saltar a otra pantalla
    val reproductor = remember {
        ExoPlayer.Builder(ctx, Motor.renderizadores(ctx))
            .setLoadControl(Motor.loadControl(true, ctx))
            .setMediaSourceFactory(Motor.fabricaDeFuentes(true))
            .build().also { Motor.enganchaRefuerzo(ctx, it) }
    }
    var direcciones by remember { mutableStateOf<List<String>>(emptyList()) }
    var intento by remember { mutableIntStateOf(0) }
    var enMarcha by remember { mutableStateOf(false) }
    var reproduciendo by remember { mutableStateOf(false) }
    var pistas by remember { mutableStateOf(0) }
    var problema by remember { mutableStateOf("") }

    val informe = remember { InformeTv(api, tareas) }
    val reconexiones = remember { intArrayOf(0) }
    val hayImagen = remember { booleanArrayOf(false) }
    val arranqueEn = remember { longArrayOf(0L) }

    fun pon(url: String) {
        // UNA sola conexión al panel: lo anterior se cierra antes de abrir lo nuevo
        Motor.ultimoFalloDeCarga = ""
        Motor.olvidaMp2()
        arranqueEn[0] = android.os.SystemClock.elapsedRealtime()
        hayImagen[0] = false
        reproductor.stop()
        reproductor.clearMediaItems()
        reproductor.setMediaItem(Motor.item(url, true))
        reproductor.prepare()
        reproductor.playWhenReady = true
        enMarcha = true
        problema = ""
    }

    // ---- anticortes de la pestaña TV (el mismo criterio que el reproductor grande)

    /** Reconecta el canal: cierra, espera 1-2-4 s y vuelve a abrir. Nunca dos conexiones a la vez. */
    fun reconecta() {
        val url = direcciones.getOrNull(intento) ?: return
        if (reconexiones[0] >= 6) {
            reproductor.stop(); reproductor.clearMediaItems()
            problema = "Este canal no responde" + Motor.falloEntreParentesis()
            enMarcha = false
            return
        }
        reconexiones[0]++
        hayImagen[0] = false
        reproductor.stop()
        reproductor.clearMediaItems()
        val espera = minOf(1000L shl minOf(reconexiones[0] - 1, 2), 4000L)
        tareas.launch {
            kotlinx.coroutines.delay(espera)
            if (enMarcha && direcciones.getOrNull(intento) == url) pon(url)
        }
    }

    // Vigilante: canal cortado por el panel, sin datos o con la imagen congelada -> reconecta
    LaunchedEffect(enMarcha) {
        if (!enMarcha) return@LaunchedEffect
        var sinDatosDesde = 0L
        var quietoDesde = 0L
        var bienDesde = 0L
        var ultima = -1L
        var bytesVistos = Motor.bytesRecibidos.get()
        var datosEn = 0L
        while (true) {
            kotlinx.coroutines.delay(500)
            val ahora = android.os.SystemClock.elapsedRealtime()
            when {
                !reproductor.playWhenReady -> { sinDatosDesde = 0L; quietoDesde = 0L; bienDesde = 0L }
                // Arranque (aún sin imagen). HLS: 12 s y se prueba el TS. TS: se espera mientras
                // lleguen datos (hasta 30 s); si no llega nada en 8 s, se reconecta.
                !hayImagen[0] -> {
                    val t = ahora - arranqueEn[0]
                    val b = Motor.bytesRecibidos.get()
                    if (b != bytesVistos) { bytesVistos = b; datosEn = ahora }
                    val sinDatos = ahora - maxOf(datosEn, arranqueEn[0])
                    val enHls = Stream.formato(direcciones.getOrNull(intento) ?: "") == "HLS"
                    if (enHls && t > 12_000 && intento + 1 < direcciones.size) {
                        intento += 1
                        pon(direcciones[intento])
                    } else if (sinDatos > 8_000 || t > 30_000) {
                        reconecta()
                    }
                }
                hayImagen[0] && reproductor.playbackState == Player.STATE_BUFFERING &&
                    reproductor.totalBufferedDuration < 400 -> {
                    bienDesde = 0L
                    if (sinDatosDesde == 0L) sinDatosDesde = ahora
                    else if (ahora - sinDatosDesde > 4_000) { sinDatosDesde = 0L; reconecta() }
                }
                reproductor.isPlaying -> {
                    sinDatosDesde = 0L
                    val pos = reproductor.currentPosition
                    if (pos == ultima) {
                        if (quietoDesde == 0L) quietoDesde = ahora
                        else if (ahora - quietoDesde > 6_000) { quietoDesde = 0L; bienDesde = 0L; reconecta() }
                    } else {
                        ultima = pos; quietoDesde = 0L
                        if (bienDesde == 0L) bienDesde = ahora
                        // 20 s yendo bien: se olvidan los intentos anteriores
                        else if (ahora - bienDesde > 20_000) reconexiones[0] = 0
                    }
                }
                else -> sinDatosDesde = 0L
            }
        }
    }

    fun arranca(c: Item?) {
        val canal = c ?: return
        reconexiones[0] = 0
        hayImagen[0] = false
        // Una carpeta (la puerta del PIN de adultos: «Teclado», «QR»…) no se reproduce: se abre
        // en su pantalla de siempre
        if (canal.isBrowsable) { onCanal(canal); return }
        problema = ""
        informe.cierra()
        tareas.launch {
            runCatching {
                val ms = api.playbackInfo(canal.id)
                informe.nuevo(canal.id, ms)
                val suyo = ms.path?.takeIf {
                    (ms.protocol ?: "").equals("Http", true) && it.startsWith("http")
                }
                val base = suyo ?: api.directStreamUrl(canal.id, ms)
                // La norma: HLS primero y TS solo si falla
                // HLS siempre, salvo que el ffprobe del servidor (ya viene en PlaybackInfo, sin
                // pedir nada más al panel) diga que el canal lleva un códec que el HLS no lleva
                direcciones = Stream.intentos(base, hlsPrimero = Compatibilidad.tsPorFicha(ms) == null)
                intento = 0
                val primera = direcciones.firstOrNull() ?: base
                pon(primera)
                // Analizador corto en paralelo: si el flujo lleva un códec que el HLS no sabe
                // llevar, se corta el HLS y se pasa a TS en el acto
            }.onFailure { problema = it.message ?: "No se ha podido abrir el canal" }
        }
    }

    // Canal parado (a mano, por fallo o al salir): se le dice al servidor que ya no se está viendo
    LaunchedEffect(enMarcha) { if (!enMarcha) informe.cierra(alSalir = true) }

    // Mientras hay un canal en marcha la pantalla NO se apaga ni entra en reposo
    val vistaRaiz = androidx.compose.ui.platform.LocalView.current
    DisposableEffect(enMarcha) {
        vistaRaiz.keepScreenOn = enMarcha
        onDispose { vistaRaiz.keepScreenOn = false }
    }

    // Si la app pasa a segundo plano se suelta la conexión del panel (no se queda ocupada)
    val ciclo = androidx.compose.ui.platform.LocalLifecycleOwner.current
    DisposableEffect(ciclo) {
        val o = androidx.lifecycle.LifecycleEventObserver { _, ev ->
            if (ev == androidx.lifecycle.Lifecycle.Event.ON_STOP && enMarcha) {
                reproductor.stop(); reproductor.clearMediaItems()
                enMarcha = false; reproduciendo = false
            }
        }
        ciclo.lifecycle.addObserver(o)
        onDispose { ciclo.lifecycle.removeObserver(o) }
    }

    DisposableEffect(Unit) {
        val oido = object : Player.Listener {
            override fun onIsPlayingChanged(va: Boolean) { reproduciendo = va }
            override fun onTracksChanged(t: androidx.media3.common.Tracks) {
                pistas++
                // Audio MPEG capa II (MP2): dentro del HLS no suena en ningún aparato; en TS sí
                // (lo saca FFmpeg). Es el mismo criterio que usa el reproductor grande.
                val enHls = Stream.formato(direcciones.getOrNull(intento) ?: "") == "HLS"
                if (enHls && intento + 1 < direcciones.size) {
                    val mp2 = t.groups.any { g ->
                        g.type == C.TRACK_TYPE_AUDIO && (0 until g.length).any { i ->
                            val m = g.getTrackFormat(i).sampleMimeType
                            m == androidx.media3.common.MimeTypes.AUDIO_MPEG_L2 || m == androidx.media3.common.MimeTypes.AUDIO_MPEG_L1
                        }
                    }
                    if (mp2) {
                        intento += 1
                        pon(direcciones[intento])
                    }
                }
            }
            override fun onRenderedFirstFrame() { hayImagen[0] = true; informe.imagen() }
            override fun onPlaybackStateChanged(estado: Int) {
                // El panel ha cerrado la emisión: para el reproductor es «fin del vídeo»
                if (estado == Player.STATE_ENDED && enMarcha) reconecta()
            }
            override fun onPlayerError(e: PlaybackException) {
                when {
                    // «Te has quedado atrás del directo»: no es un fallo, se salta al directo
                    e.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                        reproductor.seekToDefaultPosition(); reproductor.prepare()
                    }
                    // El HLS no llegó a dar imagen: se prueba con el TS
                    !hayImagen[0] && intento + 1 < direcciones.size -> {
                        intento += 1
                        pon(direcciones[intento])
                    }
                    // Un corte con el canal ya en marcha: se reconecta (hasta 6 veces)
                    else -> reconecta()
                }
            }
        }
        reproductor.addListener(oido)
        onDispose { informe.cierra(alSalir = true); reproductor.removeListener(oido); reproductor.release() }
    }

    // «Atrás» dentro de TV: primero cierra el panel o el desplegable y después PARA el canal,
    // pero se queda en la categoría para elegir otro. Sin esto, con el reproductor dentro de la
    // pestaña, «atrás» sacaba de TV y mandaba a Inicio.
    BackHandler(enabled = enMarcha || panel.isNotBlank() || desplegado) {
        when {
            panel.isNotBlank() -> panel = ""
            desplegado -> desplegado = false
            else -> {
                reproductor.stop()
                reproductor.clearMediaItems()
                enMarcha = false
                reproduciendo = false
                problema = ""
            }
        }
    }

    val categoria = categorias.firstOrNull { it.id == categoriaId }
    val filtrados = remember(canales, busca) {
        val l = canales.orEmpty()
        if (busca.isBlank()) l else l.filter { it.name.contains(busca.trim(), ignoreCase = true) }
    }
    // Si no has tocado nada todavía, el visor enseña el primero de la categoría
    LaunchedEffect(filtrados) {
        if (elegido == null) {
            // Al volver de otra pantalla, el canal que se tenía elegido en esta categoría
            elegido = categoriaId?.let { k -> Memoria.canalTv[k] }
                ?.let { id -> filtrados.firstOrNull { it.id == id } }
                ?: filtrados.firstOrNull()
        }
    }
    // Cambiar de canal con el visor encendido zapea de verdad, sin tocar nada más
    LaunchedEffect(elegido?.id) {
        val k = categoriaId
        val e = elegido
        if (k != null && e != null && !e.isBrowsable) Memoria.canalTv[k] = e.id
        if (enMarcha) arranca(e)
    }

    // Las letras de esta pantalla no crecen con el tamaño de letra del sistema: así los
    // canales, la categoría y el buscador caben siempre
    val densidad = LocalDensity.current
    // En la tele se ve desde el sofá: toda la pantalla de TV (lista, buscador, botones) va un
    // 25 % más grande. Y se maneja con el mando: `focoPlay` es el botón de reproducir, al que
    // salta el foco al elegir un canal; `focoLista`, la lista de canales.
    val tele = LocalIsTv.current
    val focoPlay = remember { FocusRequester() }
    val focoLista = remember { FocusRequester() }
    val focoBuscar = remember { FocusRequester() }
    val focoCampo = remember { FocusRequester() }
    var buscando by remember { mutableStateOf(false) }
    BackHandler(enabled = buscando) { buscando = false; runCatching { focoBuscar.requestFocus() } }
    CompositionLocalProvider(LocalDensity provides Density(densidad.density * (if (tele) 1.25f else 1f), 1f)) {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val estrecho = maxWidth < 620.dp
        val compacto = maxHeight < 480.dp

        val visorDeCanal: @Composable (Modifier) -> Unit = { mod ->
            Box(mod, contentAlignment = Alignment.Center) {
                    when {
                        especial != null -> especial()
                        canales == null -> cargando()
                        else -> VisorDeCanal(api, elegido, reproductor, enMarcha && !completa, problema)
                    }
                    // Los paneles de audio, subtítulos e información salen sobre el visor
                    if (panel.isNotBlank()) {
                        PanelDelVisor(
                            panel = panel,
                            reproductor = reproductor,
                            marca = pistas,
                            contenedor = Stream.formato(direcciones.getOrNull(intento) ?: ""),
                            onCerrar = { panel = "" }
                        )
                    }
                }
        }

        val franja: @Composable (Modifier) -> Unit = { mod ->
                Column(
                    mod
                        .clip(RoundedCornerShape(14.dp))
                        .background(Color(0xEB0E1017))
                        .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(14.dp))
                        .padding(8.dp)
                ) {
                    val campo: @Composable (Modifier) -> Unit = { m ->
                        Row(
                            m.height(34.dp).clip(RoundedCornerShape(10.dp))
                                .background(Color(0x14FFFFFF))
                                .border(1.dp, Color(0x1FFFFFFF), RoundedCornerShape(10.dp))
                                // En la tele el buscador es un botón más: se pasa por encima con
                                // el mando sin que salte el teclado, y solo al pulsar OK se abre
                                .then(
                                    if (tele) Modifier.focusRequester(focoBuscar).focoTv(RoundedCornerShape(10.dp))
                                        .clickable { buscando = true }
                                    else Modifier
                                )
                                .padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Rounded.Search, null, tint = JfMuted, modifier = Modifier.size(14.dp))
                            Spacer(Modifier.width(6.dp))
                            Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                                if (busca.isEmpty()) {
                                    Text("Buscar", color = JfMuted, fontSize = 11.sp, maxLines = 1)
                                }
                                if (tele && !buscando) {
                                    Text(busca, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                } else {
                                    BasicTextField(
                                        value = busca,
                                        onValueChange = { busca = it },
                                        singleLine = true,
                                        textStyle = TextStyle(fontSize = 11.sp, color = Color.White),
                                        cursorBrush = SolidColor(JfBlue),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                                        keyboardActions = KeyboardActions(onDone = {
                                            if (tele) { buscando = false; runCatching { focoLista.requestFocus() } }
                                        }),
                                        modifier = Modifier.fillMaxWidth().focusRequester(focoCampo)
                                    )
                                    if (tele) LaunchedEffect(Unit) { runCatching { focoCampo.requestFocus() } }
                                }
                            }
                        }
                    }
                    val selector: @Composable (Modifier) -> Unit = { m ->
                        Row(
                            m.height(34.dp).clip(RoundedCornerShape(10.dp))
                                .background(
                                    Brush.horizontalGradient(
                                        listOf(JfPurple.copy(alpha = 0.40f), JfBlue.copy(alpha = 0.26f))
                                    )
                                )
                                .border(1.dp, JfBlue.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                                .focoTv().clickable { desplegado = !desplegado }
                                .padding(horizontal = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                categoria?.name ?: "Todas",
                                color = Color.White, fontSize = 10.5.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Icon(
                                if (desplegado) Icons.Rounded.KeyboardArrowUp else Icons.Rounded.KeyboardArrowDown,
                                "Elegir categoría", tint = Color.White, modifier = Modifier.size(15.dp)
                            )
                        }
                    }
                    if (estrecho) {
                        // Móvil en vertical: buscar y categoría en la misma línea, para dejar sitio a los canales
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            campo(Modifier.weight(1f))
                            selector(Modifier.weight(1f))
                        }
                    } else {
                        campo(Modifier.fillMaxWidth())
                        Spacer(Modifier.height(6.dp))
                        selector(Modifier.fillMaxWidth())
                    }
                    Spacer(Modifier.height(6.dp))

                    if (desplegado) {
                        // El desplegable, dentro de la propia franja
                        LazyColumn(
                            Modifier.fillMaxWidth().weight(1f)
                                .clip(RoundedCornerShape(11.dp))
                                .background(Color(0x14FFFFFF)),
                            contentPadding = PaddingValues(5.dp),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            items(categorias, key = { it.id }) { k ->
                                Text(
                                    k.name,
                                    color = if (k.id == categoriaId) Color.White else Color(0xCCFFFFFF),
                                    fontSize = 11.5.sp,
                                    fontWeight = if (k.id == categoriaId) FontWeight.Bold else FontWeight.Normal,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .background(
                                            if (k.id == categoriaId)
                                                Brush.horizontalGradient(
                                                    listOf(JfPurple.copy(alpha = 0.45f), JfBlue.copy(alpha = 0.25f))
                                                )
                                            else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
                                        )
                                        .focoTv().clickable { onCategoria(k.id); desplegado = false; elegido = null }
                                        .padding(horizontal = 8.dp, vertical = 7.dp)
                                )
                            }
                        }
                    } else {
                        when {
                            canales == null -> cargando()
                            filtrados.isEmpty() -> Message(
                                if (busca.isBlank()) "No hay canales" else "Ningún canal se llama así"
                            )
                            else -> LazyColumn(
                                Modifier.fillMaxSize().focusRequester(focoLista).focusGroup(),
                                verticalArrangement = Arrangement.spacedBy(3.dp)
                            ) {
                                items(filtrados, key = { it.id }) { c ->
                                    FilaDeFranja(
                                        api = api,
                                        c = c,
                                        tele = tele,
                                        focoPlay = focoPlay,
                                        puesto = c.id == elegido?.id,
                                        onElegir = { if (c.isBrowsable) onCanal(c) else { elegido = c; favorito = c.favorite } },
                                        onVer = {
                                            // Con el visor encendido, cambiar de canal ya lo arranca
                                            // el efecto de abajo: pedirlo dos veces era el retraso
                                            val mismo = c.id == elegido?.id
                                            elegido = c
                                            favorito = c.favorite
                                            if (mismo || !enMarcha) arranca(c)
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
        }

        val barra: @Composable () -> Unit = {
            Column(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF2080910))))
                    .padding(start = 4.dp, end = 4.dp, top = 2.dp, bottom = 8.dp)
            ) {
            CartelDeTv(api, elegido, reproduciendo, compacto = estrecho || compacto)
            Spacer(Modifier.height(6.dp))
            // Todo en una sola fila, también en el móvil en vertical
            val botones: List<@Composable () -> Unit> = listOf(
                {
                    Box(Modifier.focusRequester(focoPlay)) {
                    BotonDePlay(reproduciendo) {
                        when {
                            !enMarcha -> arranca(elegido)
                            reproduciendo -> reproductor.pause()
                            else -> reproductor.play()
                        }
                    }
                    }
                },
                {
                    PastillaDeTv(Icons.Rounded.Subtitles, null, encendida = panel == "subs") {
                        panel = if (panel == "subs") "" else "subs"
                    }
                },
                {
                    PastillaDeTv(Icons.Rounded.MusicNote, null, encendida = panel == "audio") {
                        panel = if (panel == "audio") "" else "audio"
                    }
                },
                {
                    PastillaDeTv(
                        Icons.Rounded.SwapHoriz,
                        if (estrecho) null
                        else "Formato"
                    ) {
                        if (direcciones.size > 1) {
                            intento = (intento + 1) % direcciones.size
                            pon(direcciones[intento])
                        }
                    }
                },
                {
                    PastillaDeTv(Icons.Rounded.Info, null, encendida = panel == "datos") {
                        panel = if (panel == "datos") "" else "datos"
                    }
                },
                {
                    PastillaDeTv(Icons.Rounded.FormatListBulleted, null, encendida = franjaVisible) {
                        franjaVisible = !franjaVisible
                    }
                },
                {
                    RedondoDeEstrella(favorito) {
                        val c = elegido ?: return@RedondoDeEstrella
                        favorito = !favorito
                        tareas.launch { runCatching { api.marcarFavorito(c.id, favorito) } }
                    }
                },
                {
                    BotonPantallaCompleta {
                        panel = ""
                        completa = true
                        if (!enMarcha) arranca(elegido)
                    }
                }
            )
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = if (estrecho) Arrangement.SpaceBetween else Arrangement.spacedBy(7.dp),
                verticalAlignment = Alignment.CenterVertically
            ) { botones.forEach { it() } }
            }
        }

        if (estrecho) {
            // Móvil en vertical: visor a todo el ancho, botonera debajo y la lista de canales
            Column(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
                if (especial != null) {
                    visorDeCanal(Modifier.weight(1f).fillMaxWidth())
                } else {
                    visorDeCanal(Modifier.fillMaxWidth().aspectRatio(16f / 9f))
                    barra()
                    if (franjaVisible) franja(Modifier.fillMaxWidth().weight(1f)) else Spacer(Modifier.weight(1f))
                }
            }
        } else if (!tele && especial == null) {
            // Móvil o tableta en horizontal, al estilo IPTV Smarters: la lista de canales a la
            // izquierda (es lo único que se desliza) y a la derecha el visor FIJO arriba, con el
            // canal y la botonera debajo. Así el visor no encoge ni se va al mover la lista.
            val anchoLista = (maxWidth * 0.36f).coerceIn(210.dp, 330.dp)
            Row(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
                if (franjaVisible) {
                    franja(Modifier.width(anchoLista).fillMaxHeight())
                    Spacer(Modifier.width(9.dp))
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                    // Sitio para el canal y los botones debajo; el visor se queda con el resto,
                    // siempre en 16:9 y sin pasarse del ancho
                    val bajo = if (compacto) 92.dp else 112.dp
                    val alto = minOf(maxWidth * 9f / 16f, (maxHeight - bajo).coerceAtLeast(90.dp))
                    Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                        visorDeCanal(Modifier.height(alto).width(alto * 16f / 9f))
                        Column(
                            Modifier.fillMaxWidth().weight(1f)
                                .verticalScroll(rememberScrollState())
                        ) { barra() }
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize()) {
                Row(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 10.dp)) {
                    visorDeCanal(Modifier.weight(1f).fillMaxHeight())
                    if (franjaVisible && especial == null) {
                        Spacer(Modifier.width(9.dp))
                        franja(Modifier.width(if (compacto) 210.dp else 240.dp).fillMaxHeight())
                    }
                }
                if (especial == null) Box(Modifier.padding(horizontal = 10.dp)) { barra() }
            }
        }

        // ---- pantalla completa: se hace aquí mismo, sin saltar a otra pantalla
        if (completa) {
            PantallaCompleta(
                c = elegido,
                reproductor = reproductor,
                reproduciendo = reproduciendo,
                problema = problema,
                panel = panel,
                onPanel = { panel = if (panel == it) "" else it },
                pistas = pistas,
                formato = Stream.formato(direcciones.getOrNull(intento) ?: ""),
                onFormato = {
                    if (direcciones.size > 1) {
                        intento = (intento + 1) % direcciones.size
                        pon(direcciones[intento])
                    }
                },
                favorito = favorito,
                onFavorito = {
                    val c = elegido
                    if (c != null) {
                        favorito = !favorito
                        tareas.launch { runCatching { api.marcarFavorito(c.id, favorito) } }
                    }
                },
                aspecto = aspecto,
                onAspecto = { aspecto = (aspecto + 1) % 3 },
                onAlternar = {
                    when {
                        !enMarcha -> arranca(elegido)
                        reproduciendo -> reproductor.pause()
                        else -> reproductor.play()
                    }
                },
                onAnterior = {
                    val i = filtrados.indexOfFirst { it.id == elegido?.id }
                    if (i > 0) elegido = filtrados[i - 1]
                },
                onSiguiente = {
                    val i = filtrados.indexOfFirst { it.id == elegido?.id }
                    if (i >= 0 && i < filtrados.lastIndex) elegido = filtrados[i + 1]
                },
                onCerrar = { completa = false }
            )
        }
    }
    }
}

/**
 * El visor. Apagado enseña el canal elegido con su logo; encendido, la imagen de verdad, que
 * se reproduce aquí dentro sin cambiar de pantalla. El marco de escuadras se queda siempre.
 */
@OptIn(UnstableApi::class)
@Composable
private fun VisorDeCanal(
    api: JellyfinApi,
    c: Item?,
    reproductor: ExoPlayer,
    enMarcha: Boolean,
    problema: String
) {
    // El visor guarda el 16:9 y se queda centrado en el hueco, ni estirado ni cortado
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
    val cabeDeAncho = maxWidth / 16f * 9f <= maxHeight
    val pequeno = maxHeight < 210.dp || maxWidth < 300.dp
    Box(
        (if (cabeDeAncho) Modifier.fillMaxWidth() else Modifier.fillMaxHeight())
            .aspectRatio(16f / 9f)
            .padding(4.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(
                if (enMarcha) Brush.verticalGradient(listOf(Color.Black, Color.Black))
                else Brush.verticalGradient(listOf(Color(0xFF14101E), Color(0xFF071017)))
            ),
        contentAlignment = Alignment.Center
    ) {
        if (enMarcha) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        player = reproductor
                        useController = false
                        isFocusable = false
                        descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
        } else if (c == null) {
            Text("Elige un canal en la lista", color = JfMuted, fontSize = 12.sp)
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                ChipDeLogo(api, c, if (pequeno) 84.dp else 148.dp, if (pequeno) 48.dp else 84.dp)
                Spacer(Modifier.height(if (pequeno) 6.dp else 14.dp))
                Text(
                    nombreDeCanal(c.name),
                    color = Color.White, fontSize = if (pequeno) 13.sp else 17.sp, fontWeight = FontWeight.Black,
                    textAlign = TextAlign.Center, maxLines = 2, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 18.dp)
                )
                programaDeCanal(c.name)?.takeIf { !pequeno }?.let {
                    Spacer(Modifier.height(3.dp))
                    Text(it, color = JfMuted, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        if (problema.isNotBlank()) {
            Text(
                problema,
                color = Color.White, fontSize = 12.sp,
                modifier = Modifier.align(Alignment.BottomCenter).padding(14.dp)
                    .clip(RoundedCornerShape(10.dp)).background(Color(0xCC7F1D1D))
                    .padding(horizontal = 12.dp, vertical = 7.dp)
            )
        }

    }
    }
}

/**
 * El panel de audio, subtítulos o información, flotando sobre el visor. Lee las pistas del
 * propio reproductor, así que enseña lo que de verdad está entrando.
 */
@OptIn(UnstableApi::class)
@Composable
private fun PanelDelVisor(
    panel: String,
    reproductor: ExoPlayer,
    marca: Int,
    contenedor: String,
    onCerrar: () -> Unit,
    abajo: androidx.compose.ui.unit.Dp = 14.dp
) {
    val titulo = when (panel) {
        "audio" -> "PISTA DE AUDIO"
        "subs" -> "SUBTÍTULOS"
        else -> "INFORMACIÓN"
    }
    Box(Modifier.fillMaxSize().clickable(onClick = onCerrar), contentAlignment = Alignment.BottomStart) {
        Column(
            Modifier.padding(start = 14.dp, bottom = abajo, end = 14.dp)
                .width(248.dp)
                .clip(RoundedCornerShape(13.dp))
                .background(Color(0xEB0E1017))
                .border(1.dp, Color(0x24FFFFFF), RoundedCornerShape(13.dp))
                .padding(11.dp)
        ) {
            Text(
                titulo, color = JfMuted, fontSize = 10.sp,
                fontWeight = FontWeight.Black, letterSpacing = 1.2.sp
            )
            Spacer(Modifier.height(7.dp))

            @Suppress("UNUSED_EXPRESSION") marca  // al cambiar las pistas, se vuelve a pintar
            val grupos = reproductor.currentTracks.groups

            if (panel == "datos") {
                val v: Format? = reproductor.videoFormat
                val a: Format? = reproductor.audioFormat
                FilaDeDato("Contenedor", contenedor.ifBlank { "—" })
                FilaDeDato("Vídeo", Motor.nombreCodec(v))
                FilaDeDato("Imagen", Motor.resolucion(v))
                FilaDeDato("Audio", Motor.nombreCodec(a))
                FilaDeDato("Canales", Motor.canales(a?.channelCount ?: Format.NO_VALUE))
            } else {
                val tipo = if (panel == "audio") C.TRACK_TYPE_AUDIO else C.TRACK_TYPE_TEXT
                val suyos = grupos.filter { it.type == tipo }
                if (panel == "subs") {
                    OpcionDelPanel("Sin subtítulos", suyos.none { g -> (0 until g.length).any { g.isTrackSelected(it) } }) {
                        reproductor.trackSelectionParameters = reproductor.trackSelectionParameters
                            .buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
                        onCerrar()
                    }
                }
                if (suyos.isEmpty()) {
                    Text("No hay más pistas", color = JfMuted, fontSize = 11.5.sp, modifier = Modifier.padding(6.dp))
                } else {
                    suyos.forEach { g ->
                        for (i in 0 until g.length) {
                            val f = g.getTrackFormat(i)
                            val nombre = listOfNotNull(
                                Motor.idioma(f).ifBlank { null },
                                Motor.codecCorto(f).ifBlank { null }
                            ).joinToString(" · ").ifBlank { "Pista ${i + 1}" }
                            OpcionDelPanel(nombre, g.isTrackSelected(i)) {
                                reproductor.trackSelectionParameters = reproductor.trackSelectionParameters
                                    .buildUpon()
                                    .setTrackTypeDisabled(tipo, false)
                                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                                    .build()
                                onCerrar()
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun OpcionDelPanel(texto: String, puesta: Boolean, onClick: () -> Unit) {
    Text(
        texto,
        color = if (puesta) Color.White else Color(0xCCFFFFFF),
        fontSize = 11.5.sp, fontWeight = if (puesta) FontWeight.Bold else FontWeight.Normal,
        maxLines = 1, overflow = TextOverflow.Ellipsis,
        modifier = Modifier.fillMaxWidth().padding(vertical = 1.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(
                if (puesta) Brush.horizontalGradient(
                    listOf(JfPurple.copy(alpha = 0.45f), JfBlue.copy(alpha = 0.25f))
                ) else Brush.horizontalGradient(listOf(Color.Transparent, Color.Transparent))
            )
            .focoTv().clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 7.dp)
    )
}

@Composable
private fun FilaDeDato(que: String, valor: String) {
    Row(Modifier.fillMaxWidth().padding(vertical = 3.dp, horizontal = 3.dp)) {
        Text(que, color = JfMuted, fontSize = 11.sp, maxLines = 1, softWrap = false)
        Spacer(Modifier.width(10.dp))
        Text(
            valor, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End, modifier = Modifier.weight(1f)
        )
    }
}

/** El cartel de debajo del visor: número en degradado, logo y nombre. */
@Composable
private fun CartelDeTv(api: JellyfinApi, c: Item?, enDirecto: Boolean, compacto: Boolean = false) {
    if (c == null) return
    val num = numeroDeCanal(c.name)
    // La línea del degradado, como en el reproductor
    Box(
        Modifier.fillMaxWidth().padding(top = if (compacto) 4.dp else 8.dp).height(if (compacto) 3.dp else 4.dp).clip(CircleShape)
            .background(Color(0x24FFFFFF))
    ) {
        Box(
            Modifier.fillMaxWidth(if (enDirecto) 1f else 0.25f).fillMaxHeight()
                .clip(CircleShape).background(JfGradient)
        )
    }
    Row(Modifier.fillMaxWidth().padding(top = if (compacto) 5.dp else 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (num.isNotBlank()) {
            Text(num, style = TextStyle(brush = JfGradient, fontSize = if (compacto) 19.sp else 24.sp, fontWeight = FontWeight.Black))
            Spacer(Modifier.width(if (compacto) 7.dp else 10.dp))
        }
        ChipDeLogo(api, c, if (compacto) 38.dp else 46.dp, if (compacto) 22.dp else 26.dp)
        Spacer(Modifier.width(if (compacto) 7.dp else 10.dp))
        Column(Modifier.weight(1f)) {
            Text(
                nombreDeCanal(c.name),
                color = Color.White, fontSize = if (compacto) 12.sp else 14.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            programaDeCanal(c.name)?.let {
                Text(it, color = JfMuted, fontSize = if (compacto) 9.5.sp else 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Una pastilla de la botonera, la misma del reproductor. */
@Composable
private fun PastillaDeTv(
    icono: androidx.compose.ui.graphics.vector.ImageVector,
    texto: String?,
    encendida: Boolean = false,
    onClick: () -> Unit
) {
    Row(
        Modifier.height(32.dp).clip(RoundedCornerShape(50))
            .background(if (encendida) JfBlue.copy(alpha = 0.2f) else Color(0x14FFFFFF))
            .border(
                1.dp,
                if (encendida) JfBlue.copy(alpha = 0.65f) else JfBlue.copy(alpha = 0.3f),
                RoundedCornerShape(50)
            )
            .focoTv().clickable(onClick = onClick)
            .padding(horizontal = if (texto.isNullOrBlank()) 8.dp else 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            icono, texto ?: "",
            tint = if (encendida) JfBlue else Color.White,
            modifier = Modifier.size(if (texto.isNullOrBlank()) 16.dp else 15.dp)
        )
        if (!texto.isNullOrBlank()) {
            Text(
                texto,
                color = if (encendida) JfBlue else Color(0xFFEAEFF6),
                fontSize = 12.sp, fontWeight = FontWeight.Medium, maxLines = 1
            )
        }
    }
}

/** El botón de reproducir: el único en degradado, como en la maqueta. */
@Composable
private fun BotonDePlay(reproduciendo: Boolean, onClick: () -> Unit) {
    Row(
        Modifier.height(32.dp).clip(RoundedCornerShape(50)).background(JfGradient)
            .focoTv(RoundedCornerShape(50)).clickable(onClick = onClick)
            .padding(horizontal = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        Icon(Icons.Rounded.PlayArrow, "Reproducir", tint = Color.White, modifier = Modifier.size(19.dp))
        Icon(
            Icons.Rounded.Pause, "Pausa",
            tint = if (reproduciendo) Color.White else Color(0x80FFFFFF),
            modifier = Modifier.size(17.dp)
        )
    }
}

/** La estrella del canal, en degradado cuando ya es de los tuyos. */
@Composable
private fun RedondoDeEstrella(marcado: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(32.dp).clip(CircleShape)
            .then(if (marcado) Modifier.background(JfGradient) else Modifier.background(Color(0x14FFFFFF)))
            .border(1.dp, if (marcado) Color.Transparent else JfBlue.copy(alpha = 0.3f), CircleShape)
            .focoTv(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            if (marcado) Icons.Rounded.Star else Icons.Rounded.StarBorder,
            "Favorito",
            tint = if (marcado) Color(0xFFFFD54F) else Color.White,
            modifier = Modifier.size(18.dp)
        )
    }
}

/** Una fila de la franja: pequeña, con el número, el logo y el nombre en letra menuda. */
@Composable
private fun FilaDeFranja(
    api: JellyfinApi,
    c: Item,
    puesto: Boolean,
    onElegir: () -> Unit,
    onVer: () -> Unit,
    tele: Boolean = false,
    focoPlay: FocusRequester? = null
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(
                if (puesto) Brush.horizontalGradient(listOf(Color(0x45AA5CC3), Color(0x3D00A4DC)))
                else Brush.horizontalGradient(listOf(Color(0x0DFFFFFF), Color(0x0DFFFFFF)))
            )
            .border(
                1.dp,
                if (puesto) JfBlue.copy(alpha = 0.55f) else Color.Transparent,
                RoundedCornerShape(9.dp)
            )
            // Con el mando: OK en un canal lo pone ya y lleva el foco al botón de reproducir
            // (desde ahí, a la derecha, están los demás botones); «izquierda» también lleva allí.
            .then(if (tele && focoPlay != null) Modifier.focusProperties { left = focoPlay } else Modifier)
            .focoTv(RoundedCornerShape(9.dp))
            .clickable {
                if (tele && !c.isBrowsable) { onVer(); runCatching { focoPlay?.requestFocus() } } else onElegir()
            }
            .padding(horizontal = 6.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(5.dp)
    ) {
        Text(
            numeroDeCanal(c.name),
            color = if (puesto) JfBlue else Color(0xFF8B95A5),
            fontSize = 10.5.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, modifier = Modifier.width(20.dp)
        )
        ChipDeLogo(api, c, 32.dp, 19.dp)
        Column(Modifier.weight(1f)) {
            Text(
                nombreDeCanal(c.name),
                color = Color.White, fontSize = 10.5.sp,
                fontWeight = if (puesto) FontWeight.Bold else FontWeight.Medium,
                maxLines = 1, overflow = TextOverflow.Ellipsis
            )
            programaDeCanal(c.name)?.let {
                Text(
                    it, color = Color(0xFF7D8796), fontSize = 9.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            }
        }
        Box(
            Modifier.size(22.dp).clip(CircleShape)
                .background(JfBlue.copy(alpha = 0.16f))
                .border(1.dp, JfBlue.copy(alpha = 0.45f), CircleShape)
                // En la tele este botoncito no coge foco: la fila entera ya pone el canal
                .focusProperties { canFocus = !tele }
                .focoTv(CircleShape).clickable(onClick = onVer),
            contentAlignment = Alignment.Center
        ) {
            Icon(Icons.Rounded.PlayArrow, "Ver", tint = JfBlue, modifier = Modifier.size(13.dp))
        }
    }
}


/** El botón de pantalla completa: redondo, en degradado Jellyfin y con su brillo. */
@Composable
private fun BotonPantallaCompleta(onClick: () -> Unit) {
    Box(
        Modifier.size(32.dp)
            .shadow(8.dp, CircleShape, ambientColor = JfBlue, spotColor = JfPurple)
            .clip(CircleShape)
            .background(JfGradient)
            .border(1.dp, Color(0x66FFFFFF), CircleShape)
            .focoTv(CircleShape).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Icon(Icons.Rounded.Fullscreen, "Pantalla completa", tint = Color.White, modifier = Modifier.size(20.dp))
    }
}

private tailrec fun android.content.Context.buscaActividad(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.buscaActividad()
    else -> null
}

/**
 * Pantalla completa SIN salir de la pestaña: una capa negra que ocupa TODA la pantalla, gira el
 * aparato a horizontal y esconde las barras del sistema. Lleva los mandos completos del
 * reproductor, incluido el cambio de aspecto (ajustar, zoom, rellenar) para aprovechar el móvil.
 * Un toque enseña u oculta los mandos.
 */
@OptIn(UnstableApi::class)
@Composable
private fun PantallaCompleta(
    c: Item?,
    reproductor: ExoPlayer,
    reproduciendo: Boolean,
    problema: String,
    panel: String,
    onPanel: (String) -> Unit,
    pistas: Int,
    formato: String,
    onFormato: () -> Unit,
    favorito: Boolean,
    onFavorito: () -> Unit,
    aspecto: Int,
    onAspecto: () -> Unit,
    onAlternar: () -> Unit,
    onAnterior: () -> Unit,
    onSiguiente: () -> Unit,
    onCerrar: () -> Unit
) {
    val ctx = LocalContext.current
    DisposableEffect(Unit) {
        val act = ctx.buscaActividad()
        val antes = act?.requestedOrientation
        act?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
        onDispose { if (act != null && antes != null) act.requestedOrientation = antes }
    }
    Dialog(
        onDismissRequest = onCerrar,
        properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)
    ) {
        val vista = LocalView.current
        SideEffect {
            val w = (vista.parent as? DialogWindowProvider)?.window
            if (w != null) {
                // La ventana ocupa todo, también bajo la muesca y las barras
                w.setLayout(
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT
                )
                w.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    w.attributes = w.attributes.apply {
                        layoutInDisplayCutoutMode =
                            android.view.WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                    }
                }
                WindowCompat.setDecorFitsSystemWindows(w, false)
                WindowInsetsControllerCompat(w, vista).apply {
                    hide(WindowInsetsCompat.Type.systemBars())
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            }
        }
        var mandos by remember { mutableStateOf(true) }
        // ---- manejo con el mando a distancia
        val tele = LocalIsTv.current
        val focoRaiz = remember { FocusRequester() }
        val focoPlay = remember { FocusRequester() }
        var tecla by remember { mutableStateOf(0) }       // cada pulsación alarga el tiempo de los mandos
        LaunchedEffect(mandos, reproduciendo, c?.id, panel, aspecto, tecla) {
            if (mandos && reproduciendo && panel.isBlank()) { delay(if (tele) 7000 else 4000); mandos = false }
        }
        // Con los mandos a la vista el foco va al botón de reproducir; escondidos, a la pantalla
        LaunchedEffect(mandos) {
            if (!tele) return@LaunchedEffect
            delay(60)
            runCatching { if (mandos) focoPlay.requestFocus() else focoRaiz.requestFocus() }
        }
        val etiquetaAspecto = when (aspecto) { 1 -> "Zoom"; 2 -> "Rellenar"; else -> "Ajustar" }
        Box(
            Modifier.fillMaxSize().background(Color.Black)
                .focusRequester(focoRaiz)
                .onPreviewKeyEvent { ev ->
                    if (ev.type != KeyEventType.KeyDown || ev.key == Key.Back) return@onPreviewKeyEvent false
                    tecla++
                    if (mandos) return@onPreviewKeyEvent false // los mandos están: la tecla navega por ellos
                    // Mandos escondidos: arriba y abajo cambian de canal; lo demás saca los mandos
                    when (ev.key) {
                        Key.DirectionUp, Key.ChannelUp -> onAnterior()
                        Key.DirectionDown, Key.ChannelDown -> onSiguiente()
                        else -> mandos = true
                    }
                    true
                }
                .focusable()
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {
                    mandos = !mandos
                }
        ) {
            AndroidView(
                factory = { x ->
                    PlayerView(x).apply {
                        player = reproductor
                        useController = false
                        // El vídeo no coge el foco del mando: se lo quedan los botones
                        isFocusable = false
                        descendantFocusability = android.view.ViewGroup.FOCUS_BLOCK_DESCENDANTS
                        keepScreenOn = true // la pantalla completa es otra ventana: también se mantiene encendida
                        setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
                    }
                },
                update = {
                    it.resizeMode = when (aspecto) {
                        1 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_ZOOM
                        2 -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FILL
                        else -> androidx.media3.ui.AspectRatioFrameLayout.RESIZE_MODE_FIT
                    }
                },
                modifier = Modifier.fillMaxSize()
            )
            if (problema.isNotBlank()) {
                Text(
                    problema, color = Color.White, fontSize = 12.sp,
                    modifier = Modifier.align(Alignment.Center)
                        .clip(RoundedCornerShape(10.dp)).background(Color(0xCC7F1D1D))
                        .padding(horizontal = 12.dp, vertical = 7.dp)
                )
            }
            if (mandos) {
                // ---- arriba: salir, canal y aspecto
                Row(
                    Modifier.align(Alignment.TopStart).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color(0xB0000000), Color.Transparent)))
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        Modifier.size(36.dp)
                            .shadow(8.dp, CircleShape, ambientColor = JfBlue, spotColor = JfPurple)
                            .clip(CircleShape).background(JfGradient)
                            .border(1.dp, Color(0x66FFFFFF), CircleShape)
                            .focoTv(CircleShape).clickable(onClick = onCerrar),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(Icons.Rounded.FullscreenExit, "Salir de pantalla completa", tint = Color.White, modifier = Modifier.size(22.dp))
                    }
                    Spacer(Modifier.width(12.dp))
                    if (c != null) {
                        val num = numeroDeCanal(c.name)
                        if (num.isNotBlank()) {
                            Text(num, style = TextStyle(brush = JfGradient, fontSize = 20.sp, fontWeight = FontWeight.Black))
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            nombreDeCanal(c.name), color = Color.White, fontSize = 14.sp,
                            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                // ---- abajo: los mandos completos del reproductor
                Row(
                    Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                        .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xCC000000))))
                        .padding(horizontal = 18.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(Color(0x66000000))
                                .border(1.dp, JfBlue.copy(alpha = 0.5f), CircleShape).focoTv(CircleShape).clickable(onClick = onAnterior),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.SkipPrevious, "Canal anterior", tint = Color.White, modifier = Modifier.size(21.dp)) }
                        Box(
                            Modifier.size(46.dp)
                                .shadow(10.dp, CircleShape, ambientColor = JfBlue, spotColor = JfPurple)
                                .clip(CircleShape).background(JfGradient).focusRequester(focoPlay).focoTv(CircleShape).clickable(onClick = onAlternar),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                if (reproduciendo) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                "Reproducir o pausar", tint = Color.White, modifier = Modifier.size(27.dp)
                            )
                        }
                        Box(
                            Modifier.size(36.dp).clip(CircleShape).background(Color(0x66000000))
                                .border(1.dp, JfBlue.copy(alpha = 0.5f), CircleShape).focoTv(CircleShape).clickable(onClick = onSiguiente),
                            contentAlignment = Alignment.Center
                        ) { Icon(Icons.Rounded.SkipNext, "Canal siguiente", tint = Color.White, modifier = Modifier.size(21.dp)) }
                    }
                    Spacer(Modifier.weight(1f))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        PastillaDeTv(Icons.Rounded.Subtitles, null, encendida = panel == "subs") { onPanel("subs") }
                        PastillaDeTv(Icons.Rounded.MusicNote, null, encendida = panel == "audio") { onPanel("audio") }
                        PastillaDeTv(Icons.Rounded.AspectRatio, etiquetaAspecto, encendida = aspecto != 0) { onAspecto() }
                        PastillaDeTv(Icons.Rounded.SwapHoriz, "Formato") { onFormato() }
                        PastillaDeTv(Icons.Rounded.Info, null, encendida = panel == "datos") { onPanel("datos") }
                        RedondoDeEstrella(favorito) { onFavorito() }
                    }
                }
            }
            // el panel de audio, subtítulos o información, sobre la barra
            if (panel.isNotBlank()) {
                PanelDelVisor(
                    panel = panel,
                    reproductor = reproductor,
                    marca = pistas,
                    contenedor = formato,
                    onCerrar = { onPanel(panel) },
                    abajo = 76.dp
                )
            }
        }
    }
}


/**
 * Lo que la pestaña TV le cuenta al servidor del canal que se está viendo: «ha empezado» cuando da
 * imagen de verdad (no al pedirlo), «sigue» cada 10 s y «se acabó» al cambiar o parar. Con eso el
 * servidor sabe quién ve qué y, si un canal no llega a arrancar, manda el rótulo de «canal caído».
 * Son avisos al servidor de Jellyfin: no abren ninguna conexión con el panel.
 */
private class InformeTv(private val api: com.aurora.tv.JellyfinApi, private val ambito: kotlinx.coroutines.CoroutineScope) {
    private var id: String? = null
    private var ms: com.aurora.tv.MediaSource? = null
    private var desde = 0L
    private var avisado = false
    private var latido: kotlinx.coroutines.Job? = null

    fun nuevo(canal: String, fuente: com.aurora.tv.MediaSource) {
        cierra()
        id = canal; ms = fuente
    }

    fun imagen() {
        if (avisado) return
        val i = id ?: return
        val m = ms ?: return
        avisado = true
        desde = android.os.SystemClock.elapsedRealtime()
        latido = ambito.launch {
            api.reportStart(i, m)
            while (true) {
                kotlinx.coroutines.delay(10_000)
                api.reportProgress(i, m, android.os.SystemClock.elapsedRealtime() - desde, false)
            }
        }
    }

    /** [alSalir]: se deja el canal sin poner otro (parar, salir de la pestaña). */
    fun cierra(alSalir: Boolean = false) {
        latido?.cancel(); latido = null
        val i = id
        val m = ms
        if (avisado && i != null && m != null) {
            val visto = maxOf(android.os.SystemClock.elapsedRealtime() - desde, 3_000L)
            // En un hilo aparte: tiene que salir aunque la pantalla se esté cerrando
            Thread { kotlinx.coroutines.runBlocking { api.reportStop(i, m, visto) } }.start()
        } else if (alSalir && i != null) {
            // Se sale antes de que el canal diera imagen: no es que «no arranque»
            Thread { kotlinx.coroutines.runBlocking { api.dejoElCanal() } }.start()
        }
        avisado = false; id = null; ms = null
    }
}
