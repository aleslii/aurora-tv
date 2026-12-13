package com.aurora.tv

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.SystemClock
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.platform.ComposeView
import com.aurora.tv.ui.AccionesDirecto
import com.aurora.tv.ui.CuadroDeAura
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.unit.dp
import com.aurora.tv.ui.AuroraTheme
import com.aurora.tv.ui.EstadoDirecto
import com.aurora.tv.ui.MandosDeCine
import com.aurora.tv.ui.MandosDeDirecto
import com.aurora.tv.ui.Opcion
import com.aurora.tv.ui.PanelFlotante
import com.aurora.tv.ui.velocidadComoTexto
import com.aurora.tv.ui.nombreDeCanal
import com.aurora.tv.ui.numeroDeCanal
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.analytics.AnalyticsListener
import androidx.media3.exoplayer.trackselection.DefaultTrackSelector
import androidx.media3.exoplayer.upstream.DefaultBandwidthMeter
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.min

/**
 * Reproductor de AURA. Reproducción directa, máxima calidad y, sobre todo, sin cortes.
 * El motor (Motor.kt) trae buffer grande de directo, reintentos sin límite y FFmpeg para los
 * audios que el aparato no sabe descodificar. Aquí está lo que se ve y se maneja:
 *
 * - CAMBIO HLS -> TS RAPIDÍSIMO, decidido con la información de códecs:
 *     · antes de empezar: si el panel declara un audio que su lista HLS no puede llevar
 *       (AC3, E-AC3, DTS, MP2, 5.1…) se pide el canal en TS directamente;
 *     · al arrancar: si en 2,5 s no hay imagen, se salta al TS sin esperar al tiempo de espera;
 *     · con imagen: si el HLS está dando una sola pista estéreo cuando el canal tiene más,
 *       se salta al TS en cuanto se ve, sin esperar a ningún fallo.
 * - VIGILANTE: cada segundo mira si la emisión se cortó, se quedó sin datos o la imagen se
 *   congeló, y reconecta solo (1 s, 2 s, 4 s). Cada tres intentos prueba el otro formato.
 * - PISTAS: menú de audios y subtítulos del propio canal (en TS salen todos).
 * - INFORMACIÓN: panel con códecs, decodificador, buffer y red, como el de Smarters.
 */
@UnstableApi
class PlayerActivity : ComponentActivity() {

    companion object {
        private const val EXTRA_URL = "url"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_ITEM = "item"
        private const val EXTRA_LIVE = "live"
        private const val EXTRA_START = "start"
        private const val EXTRA_PADRE = "padre"
        private const val EXTRA_CATEGORIA = "categoria"

        /** Fuente activa de Jellyfin (para informar del progreso y saber qué declara el panel). */
        var currentSource: MediaSource? = null

        /** Teclas de moverse: con cualquiera de ellas salen los mandos. */
        private val DIRECCIONES = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MENU
        )

        fun start(
            ctx: Context,
            url: String,
            title: String,
            itemId: String?,
            live: Boolean,
            startMs: Long = 0L,
            /** La categoría del canal: con ella se carga la lista para zapear. */
            padreId: String? = null,
            categoria: String = ""
        ) {
            ctx.startActivity(Intent(ctx, PlayerActivity::class.java)
                .putExtra(EXTRA_URL, url).putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_ITEM, itemId).putExtra(EXTRA_LIVE, live).putExtra(EXTRA_START, startMs)
                .putExtra(EXTRA_PADRE, padreId).putExtra(EXTRA_CATEGORIA, categoria))
        }
    }

    private var player: ExoPlayer? = null
    private var progressJob: Job? = null
    private var vigilante: Job? = null
    private lateinit var api: JellyfinApi
    private lateinit var view: PlayerView
    private lateinit var aviso: TextView
    private var itemId: String? = null
    private var live = false
    private var titulo = ""
    private var bandwidth: DefaultBandwidthMeter? = null

    /** Las formas de pedir este canal (HLS y TS) y en cuál se está. Ver Stream. */
    private var intentos: List<String> = emptyList()
    private var intento = 0

    // ---- estado del vigilante y del cambio rápido
    private var reconexiones = 0
    private var cambiosDeFormato = 0
    private var ultimaPos = -1L
    private var quietoDesde = 0L
    private var bufferandoDesde = 0L
    private var reproduciendoDesde = 0L
    private var intentoDesde = 0L
    private var hayImagen = false
    private var primerFrameEn = 0L

    /** Al servidor se le dice «ha empezado» cuando el canal da imagen DE VERDAD, no al pedirlo:
     *  así sabe cuándo un canal no arranca y manda el rótulo de «canal caído / activa la VPN». */
    private var inicioAvisado = false
    private var vistoDesde = 0L
    private var vueltasDeInforme = 0
    @Volatile private var vistoPorElServidor = "sin preguntar todavía (espera 10 s)"

    private fun avisaDelInicio() {
        if (inicioAvisado) return
        val id = itemId ?: return
        val ms = currentSource ?: return
        inicioAvisado = true
        vistoDesde = SystemClock.elapsedRealtime()
        lifecycleScope.launch { api.reportStart(id, ms) }
    }

    // ---- lo que se MIDE del sonido (nada de esto sale de la ficha del panel)
    /** Contadores del descodificador de audio: dicen si de verdad está entrando sonido. */
    private var contadoresAudio: androidx.media3.exoplayer.DecoderCounters? = null
    private var avisoSinSonido = false
    /** Ya se le ha contado al plugin lo que lleva este canal (una vez por reproducción). */
    private var codecsContados = false

    // ---- datos para el panel de información
    private var decVideo: String? = null
    private var decAudio: String? = null
    private var perdidos = 0
    private var infoAbierta: AlertDialog? = null

    /** Un aviso con su botón «Aceptar», dibujado por AURA (no el cuadro gris del sistema). */
    private class Cuadro(val titulo: String, val texto: String, val alAceptar: () -> Unit)
    private val cuadro = androidx.compose.runtime.mutableStateOf<Cuadro?>(null)
    /** El rótulo de diagnóstico (qué pasa, de quién es el problema y el arreglo si lo hay). */
    private val rotulo = androidx.compose.runtime.mutableStateOf<com.aurora.tv.ui.Rotulo?>(null)
    private val botonDelRotulo = androidx.compose.runtime.mutableStateOf(0)

    /** Vuelve a abrir lo mismo por donde iba (tras cambiar un ajuste que lo arregla). */
    private fun relanza() {
        val por = if (live) 0L else (player?.currentPosition ?: 0L).coerceAtLeast(0L)
        startActivity(Intent(intent).putExtra(EXTRA_START, por))
        finish()
    }

    /** Convierte un fallo de reproducción en un rótulo que se entiende. */
    private fun diagnostico(error: PlaybackException): com.aurora.tv.ui.Rotulo {
        val tele = esTele(this)
        val aparato = if (tele) "Tu tele" else "Este aparato"
        val elAparato = if (tele) "tu tele" else "este aparato"
        val que = if (live) "este canal" else "este vídeo"
        val f = (error as? androidx.media3.exoplayer.ExoPlaybackException)
            ?.takeIf { it.type == androidx.media3.exoplayer.ExoPlaybackException.TYPE_RENDERER }?.rendererFormat
        val codigo = Motor.detalleDelFallo(error) + "\nAURA ${BuildConfig.VERSION_NAME} · ${android.os.Build.MODEL}"
        val aura = Triple("AURA", "Lo lee sin problema", "Reproducción directa")
        val volver: () -> Unit = { finish() }
        val vf = f?.takeIf { it.sampleMimeType?.startsWith("video/") == true } ?: player?.videoFormat
        val af = f?.takeIf { it.sampleMimeType?.startsWith("audio/") == true } ?: player?.audioFormat
        val imagen = listOfNotNull(
            Motor.resolucion(vf).takeIf { it != "—" }?.substringBefore(" ·"),
            Motor.hdr(vf).ifBlank { null }
        ).joinToString(" · ")
        val sonido = (Motor.nombreCodec(af).substringBefore(" · ") + " " +
            Motor.canales(af?.channelCount ?: Format.NO_VALUE).takeIf { it != "—" }.orEmpty()).trim()

        return when {
            // ---- el sonido
            Motor.esDeSonido(error) -> {
                val cadena = listOf(
                    Triple(if (live) "El canal" else "El vídeo", sonido.ifBlank { "Sonido" }, imagen),
                    aura,
                    Triple(aparato, Motor.sonidoQueAdmite(this), "No ha podido abrir ${sonido.substringBeforeLast(' ').ifBlank { "ese sonido" }}")
                )
                if (!Motor.audioSeguro(this)) com.aurora.tv.ui.Rotulo(
                    false, "audio", "$aparato no admite el sonido de $que", "sonido",
                    "Lleva $sonido y $elAparato no ha podido abrirlo tal cual. AURA puede descodificarlo ella misma: la imagen no cambia.",
                    cadena, "Activar sonido seguro y reproducir",
                    { Motor.ponAudioSeguro(this, true); relanza() }, "Volver", volver, codigo
                ) else com.aurora.tv.ui.Rotulo(
                    true, "audio", "Imposible reproducir el sonido de $que", "Imposible reproducir",
                    "Ni descodificándolo AURA ha salido el sonido por $elAparato. Revisa la salida de sonido del aparato (HDMI, barra o altavoces) o prueba en otro.",
                    cadena, "Volver", volver, codigo = codigo
                )
            }
            // ---- el vídeo: no hay descodificador o se pasa de lo que puede el aparato
            error.errorCode == PlaybackException.ERROR_CODE_DECODER_INIT_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ||
                error.errorCode == PlaybackException.ERROR_CODE_DECODING_FAILED -> {
                val alto = vf?.height?.takeIf { it > 0 } ?: currentSource?.height ?: 0
                val panel = Motor.altoDelPanel(this)
                val codec = Motor.nombreCodec(vf).substringBefore(" · ")
                val pelicula = Triple(if (live) "El canal" else "El vídeo", imagen.ifBlank { codec }, codec)
                if (panel in 1 until 2000 && alto >= 2000) com.aurora.tv.ui.Rotulo(
                    true, "video", "$aparato no llega a 4K", "4K",
                    "${que.replaceFirstChar { it.uppercase() }} está en 4K y el panel de $elAparato es de ${panel}p. AURA lo reproduce tal cual, sin pedir al servidor que lo convierta: aquí no se puede ver. Si hay una versión en 1080p, usa esa.",
                    listOf(pelicula, aura, Triple(aparato, "Panel de ${panel}p", "No descodifica 4K")),
                    "Volver", volver, codigo = codigo
                ) else com.aurora.tv.ui.Rotulo(
                    true, "nada", "Imposible reproducir $que en $elAparato", "Imposible reproducir",
                    "El vídeo va en ${listOf(codec, imagen).filter { it.isNotBlank() && it != "—" }.joinToString(" · ").ifBlank { "un formato" }} y $elAparato no tiene descodificador para eso. AURA lo reproduce tal cual, sin pedir al servidor que lo convierta.",
                    emptyList(), "Volver", volver, codigo = codigo,
                    estilo = 'B', etiqueta = "Imposible reproducir",
                    tabla = listOfNotNull(
                        com.aurora.tv.ui.LineaDeRotulo("Vídeo", listOf(codec, imagen).filter { it.isNotBlank() && it != "—" }.joinToString(" · ").ifBlank { "—" }, "Sin descodificador", false),
                        sonido.takeIf { it.isNotBlank() && it != "—" }?.let { com.aurora.tv.ui.LineaDeRotulo("Audio", it, "Compatible", true) }
                    )
                )
            }
            // ---- la red
            error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> com.aurora.tv.ui.Rotulo(
                false, "red", "No hay conexión con ${if (live) "el canal" else "el servidor"}", "conexión",
                "Se ha cortado la conexión y no vuelve. Comprueba el wifi o el cable de $elAparato y vuelve a intentarlo.",
                emptyList(), "Reintentar", { relanza() }, "Volver", volver, codigo, estilo = 'C'
            )
            error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> com.aurora.tv.ui.Rotulo(
                true, "nada", "El servidor ha rechazado la reproducción", "rechazado",
                "Puede que este aparato no esté autorizado o que tu cuenta haya caducado. Habla con tu proveedor.",
                emptyList(), "Volver", volver, codigo = codigo, estilo = 'C'
            )
            else -> com.aurora.tv.ui.Rotulo(
                true, "nada", "No se puede reproducir $que", "No se puede reproducir",
                mensaje(error).substringBefore("\n"), emptyList(), "Volver", volver, codigo = codigo, estilo = 'C'
            )
        }
    }

    private fun cierraCuadro() {
        val c = cuadro.value ?: return
        cuadro.value = null
        c.alAceptar()
    }
    private var ocultarJob: Job? = null
    private var relacion = 0

    // ---- los mandos de directo, dibujados con Compose encima del vídeo (ver ui/Zapeo.kt)
    private val ui = mutableStateOf(EstadoDirecto(titulo = ""))
    private var canales: List<Item> = emptyList()
    private var categoria = ""
    private var padreId: String? = null
    private var tecleado = ""
    private var tecleoJob: Job? = null

    /** Cambia lo que enseñan los mandos sin tener que repetir todo el estado. */
    private fun ui(cambio: EstadoDirecto.() -> EstadoDirecto) {
        ui.value = ui.value.cambio()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        api = JellyfinApi(Prefs(this))
        val url = intent.getStringExtra(EXTRA_URL) ?: return finish()
        titulo = intent.getStringExtra(EXTRA_TITLE) ?: ""
        live = intent.getBooleanExtra(EXTRA_LIVE, false)
        val startMs = intent.getLongExtra(EXTRA_START, 0L)
        itemId = intent.getStringExtra(EXTRA_ITEM)
        padreId = intent.getStringExtra(EXTRA_PADRE)
        categoria = intent.getStringExtra(EXTRA_CATEGORIA) ?: ""

        val prefs = Prefs(this)
        val selector = DefaultTrackSelector(this).apply {
            setParameters(
                buildUponParameters()
                    .setPreferredAudioLanguages(prefs.audioIdioma, prefs.audioIdioma.take(2), "spa", "es")
                    .setPreferredTextLanguages(prefs.subsIdioma, prefs.subsIdioma.take(2))
                    .setSelectUndeterminedTextLanguage(false)
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, !prefs.subsSiempre)
                    .setForceHighestSupportedBitrate(true)
                    // Nunca bajar a una pista que el aparato «no admite»: si no puede, error y aviso
                    .setExceedVideoConstraintsIfNecessary(false)
                    .setExceedRendererCapabilitiesIfNecessary(false)
                    .setTunnelingEnabled(false)
                    .build()
            )
        }
        val medidor = DefaultBandwidthMeter.Builder(this).build()
        bandwidth = medidor

        val p = ExoPlayer.Builder(this, Motor.renderizadores(this))
            .setTrackSelector(selector)
            .setLoadControl(Motor.loadControl(live, this))
            .setMediaSourceFactory(Motor.fabricaDeFuentes(live))
            .setBandwidthMeter(medidor)
            .build()
        player = p
        Motor.enganchaRefuerzo(this, p)

        view = PlayerView(this).apply {
            this.player = p
            // En directo mandan los botones de AURA, que van abajo; en películas se deja además
            // la barra de avance del reproductor para poder moverse por el vídeo.
            // Los mandos los dibuja AURA (ver ui/Zapeo.kt): los del reproductor estorban
            useController = false
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShowSubtitleButton(true)
            // Al reconectar se queda la última imagen en vez de ponerse negro
            setKeepContentOnPlayerReset(true)
            keepScreenOn = true
            controllerShowTimeoutMs = 5000
            contentDescription = titulo
        }
        // Los mandos van dibujados con Compose ENCIMA del vídeo: es la única manera de que
        // queden como la maqueta (lista de zapeo, ficha del canal, pastillas con su valor).
        val enTele = esTele(this)
        val mandos = ComposeView(this).apply {
            setContent {
                AuroraTheme {
                  // La letra de los mandos no crece con el tamaño de letra del sistema:
                  // así ninguna pastilla se queda cortada
                  val densidad = androidx.compose.ui.platform.LocalDensity.current
                  androidx.compose.runtime.CompositionLocalProvider(
                    androidx.compose.ui.platform.LocalDensity provides
                        androidx.compose.ui.unit.Density(densidad.density, 1f)
                  ) {
                    val acciones = AccionesDirecto(
                        canal = { n -> zapeaA(n) },
                        play = {
                            player?.let { it.playWhenReady = !it.playWhenReady }
                            ui { copy(reproduciendo = player?.playWhenReady ?: true) }
                            muestraMandos()
                        },
                        buscar = { ms -> player?.seekTo(ms); muestraMandos() },
                        atras = { salta(-10_000) },
                        adelante = { salta(10_000) },
                        volumen = { v -> ponVolumen(v) },
                        ventanita = { ponEnVentanita() },
                        elige = { id -> elige(id) },
                        pantalla = { cambiaRelacion() },
                        audio = { abrePanel("audio") },
                        subtitulos = { abrePanel("subs") },
                        formato = { if (live) { if (!cambiaDeFormato(null, "a mano")) reconectarMismoFormato() } else abrePanel("velocidad") },
                        imagen = { cambiaRelacion() },
                        favorito = { marcaFavorito() },
                        datos = { abrePanel("datos") },
                        lista = { ui { copy(listaVisible = !listaVisible) }; muestraMandos() },
                        saltar = { saltaElTramo() }
                    )
                    // En la tele, margen de seguridad: muchos televisores recortan el borde de la imagen
                    // Con el mando a distancia: al entrar en los botones (OK, o izquierda/derecha
                    // en directo) el foco va al primer botón; si se abre un panel, a su primera
                    // opción. Desde ahí la cruceta se mueve por ellos y OK los pulsa.
                    val focoMandos = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                    val focoPanel = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
                    androidx.compose.runtime.LaunchedEffect(ui.value.pideFoco, ui.value.panel) {
                        if (ui.value.pideFoco > 0 && conFoco) {
                            delay(80)
                            runCatching { if (ui.value.panel.isNotBlank()) focoPanel.requestFocus() else focoMandos.requestFocus() }
                        }
                    }
                    androidx.compose.foundation.layout.Box(
                        if (enTele) androidx.compose.ui.Modifier.fillMaxSize().padding(horizontal = 30.dp, vertical = 18.dp)
                        else androidx.compose.ui.Modifier.fillMaxSize()
                    ) {
                    androidx.compose.foundation.layout.Box(
                        androidx.compose.ui.Modifier.fillMaxSize().focusRequester(focoMandos).focusGroup()
                    ) {
                        if (live) MandosDeDirecto(api, ui.value, acciones) else MandosDeCine(ui.value, acciones)
                    }
                    androidx.compose.foundation.layout.Box(
                        androidx.compose.ui.Modifier.fillMaxSize().focusRequester(focoPanel).focusGroup()
                    ) {
                    PanelFlotante(
                        ui.value,
                        onElige = { elige(it) },
                        onCerrar = { ui { copy(panel = "") } },
                        aLaIzquierda = live
                    )
                    }
                    }
                    cuadro.value?.let { c -> CuadroDeAura(c.titulo, c.texto) { cierraCuadro() } }
                    rotulo.value?.let { r -> com.aurora.tv.ui.RotuloDeAura(r, botonDelRotulo.value) }
                  }
                }
            }
        }

        val raiz = FrameLayout(this)
        raiz.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        raiz.addView(mandos, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        setContentView(raiz)
        vistaVideo = view
        vistaMandos = mandos
        // El foco del mando empieza en el vídeo: así las teclas llegan al reproductor (zapear,
        // mover el cursor…) y solo pasan a los botones cuando se entra en ellos a propósito
        view.isFocusable = true
        view.isFocusableInTouchMode = true
        view.requestFocus()
        ui { copy(titulo = titulo, esDirecto = live) }

        if (live) {
            // Un toque en la imagen saca o quita los mandos
            cargaLosCanales()
        }
        // Un toque en la imagen saca o quita los mandos (y cierra el panel si hay uno abierto)
        val alTocar = {
            when {
                ui.value.panel.isNotBlank() -> ui { copy(panel = "") }
                ui.value.visible -> ocultaMandos()
                else -> muestraMandos()
            }
        }
        // Gestos, como en los reproductores de ahora: un toque saca o quita los mandos; en
        // películas y series, DOBLE toque a la izquierda retrocede 10 s, a la derecha avanza
        // 10 s (varios seguidos se suman) y en el centro pausa o reanuda.
        val gestos = android.view.GestureDetector(this, object : android.view.GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: android.view.MotionEvent) = true
            override fun onSingleTapUp(e: android.view.MotionEvent): Boolean {
                if (live) alTocar()
                return true
            }
            override fun onSingleTapConfirmed(e: android.view.MotionEvent): Boolean {
                if (!live) alTocar()
                return true
            }
            override fun onDoubleTap(e: android.view.MotionEvent): Boolean {
                if (live) return true
                val ancho = view.width.coerceAtLeast(1)
                when {
                    e.x < ancho * 0.35f -> saltaConMando(-1, 0)
                    e.x > ancho * 0.65f -> saltaConMando(1, 0)
                    else -> player?.let { it.playWhenReady = !it.playWhenReady }
                }
                return true
            }
        })
        view.setOnTouchListener { _, ev -> gestos.onTouchEvent(ev) }
        view.isClickable = true

        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    ui { copy(aviso = "") }
                    reproduciendoDesde = SystemClock.elapsedRealtime()
                    intentos.getOrNull(intento)?.let { Formatos.recuerda(itemId, it) }
                }
            }

            override fun onPlaybackStateChanged(estado: Int) {
                if (estado == Player.STATE_ENDED && !live) alTerminar()
                // Canal sin imagen (una radio): a los 4 s sonando también cuenta como empezado
                if (estado == Player.STATE_READY && live && !inicioAvisado) {
                    lifecycleScope.launch {
                        delay(4_000)
                        if (player?.isPlaying == true) avisaDelInicio()
                    }
                }
            }

            override fun onRenderedFirstFrame() {
                hayImagen = true
                avisaDelInicio()
                if (primerFrameEn == 0L) primerFrameEn = SystemClock.elapsedRealtime()
                ui { copy(aviso = "") }
                actualizaEstado()
            }

            /** En cuanto se sabe lo que trae DE VERDAD el flujo, se mira si el sonido va a salir. */
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                actualizaEstado()
                compruebaElSonido()
            }

            override fun onPlayerError(error: PlaybackException) {
                // 0) «Te has quedado atrás del directo»: no es un fallo de verdad. Pasa cuando el
                //    canal se adelanta mientras el aparato iba cargando. Se salta al directo y ya.
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    ui { copy(aviso = "Volviendo al directo…") }
                    p.seekToDefaultPosition()
                    p.prepare()
                    p.playWhenReady = true
                    return
                }
                // 0b) Fallo del SONIDO (la tele dice que acepta Dolby/DTS tal cual y luego no lo abre):
                //     se apunta para este aparato y se vuelve a abrir descodificando AURA el sonido.
                //     Se explica en el rótulo, con el botón que lo arregla.
                if (Motor.esDeSonido(error)) {
                    p.playWhenReady = false
                    botonDelRotulo.value = 0
                    rotulo.value = diagnostico(error)
                    return
                }
                // 1) ¿Se arregla pidiendo el canal de otra forma? (HLS -> TS)
                if (cambiaDeFormato(error, "fallo de reproducción")) return
                // 2) En directo no se rinde: se reconecta solo, hasta 6 veces
                if (live && reconexiones < 6 && recuperable(error)) {
                    reconectar(textoDelFallo(error))
                    return
                }
                // 3) Ya no hay plan B: se avisa y se para
                p.playWhenReady = false
                botonDelRotulo.value = 0
                rotulo.value = diagnostico(error)
            }
        })

        p.addAnalyticsListener(object : AnalyticsListener {
            override fun onVideoDecoderInitialized(e: AnalyticsListener.EventTime, nombre: String, ts: Long, dur: Long) {
                decVideo = nombre
            }

            override fun onAudioDecoderInitialized(e: AnalyticsListener.EventTime, nombre: String, ts: Long, dur: Long) {
                decAudio = nombre
            }

            override fun onDroppedVideoFrames(e: AnalyticsListener.EventTime, n: Int, ms: Long) {
                perdidos += n
            }

            /**
             * En cuanto se sabe QUÉ audio lleva el canal (antes incluso de que suene nada), se
             * mira contra la lista de Compatibilidad.kt. Es el momento más temprano posible.
             */
            override fun onAudioInputFormatChanged(
                e: AnalyticsListener.EventTime,
                formato: Format,
                reuso: androidx.media3.exoplayer.DecoderReuseEvaluation?
            ) {
                actualizaEstado()
                if (!live) return
                if (Stream.formato(intentos.getOrNull(intento) ?: "") != "HLS") return
                val motivo = Compatibilidad.motivoParaPedirloEnTs(player?.videoFormat, formato) ?: return
                tsObligado = true
                cambiaDeFormato(null, motivo)
            }

            /** Los contadores del descodificador de audio: con ellos se MIDE si entra sonido. */
            override fun onAudioEnabled(e: AnalyticsListener.EventTime, c: androidx.media3.exoplayer.DecoderCounters) {
                contadoresAudio = c
            }

            override fun onAudioDisabled(e: AnalyticsListener.EventTime, c: androidx.media3.exoplayer.DecoderCounters) {
                contadoresAudio = null
            }
        })

        // Con qué se empieza. NO se mira la ficha de códecs del panel: envejece y lleva al
        // formato equivocado. Solo cuenta lo que funcionó la última vez en ESTE canal; si no
        // hay antecedente, se arranca en HLS (es lo que antes da imagen) y se mide sobre la
        // marcha: la lista .m3u8 en paralelo, la imagen y el sonido de verdad.
        // La norma: HLS primero. TS solo si el HLS falla de verdad (o se eligió a mano)
        val hlsPrimero = Compatibilidad.tsPorFicha(currentSource) == null
        intentos = if (live) Stream.intentos(url, hlsPrimero = hlsPrimero) else listOf(url)
        intento = 0
        poner(intentos.first())
        if (!live && startMs > 0) p.seekTo(startMs)
        p.playWhenReady = true

        arrancaVigilante()
        escuchaLosAvisos()

        val ms = currentSource
        val id = itemId
        if (id != null && ms != null) {
            if (!live) avisaDelInicio()
            buscaElSiguienteEpisodio()
            if (!live) arrancaElCine(id)
            progressJob = lifecycleScope.launch {
                while (true) {
                    delay(10_000)
                    val pl = player ?: break
                    if (!inicioAvisado) continue
                    // Al zapear cambian el canal y su fuente: se informa siempre del que está puesto
                    val canalDeAhora = itemId ?: continue
                    val fuenteDeAhora = currentSource ?: continue
                    val por = if (live) SystemClock.elapsedRealtime() - vistoDesde else pl.currentPosition
                    api.reportProgress(canalDeAhora, fuenteDeAhora, por, !pl.isPlaying)
                    // De vez en cuando se le pregunta al servidor cómo ve él a este aparato
                    if (vueltasDeInforme++ % 6 == 0) vistoPorElServidor = api.loQueVeElServidor()
                }
            }
        }
    }

    /**
     * Los avisos del plugin, encima del vídeo.
     *
     * Es justo donde hacen falta: el aviso de canal caído, el de la cuenta o el del operador
     * llegan casi siempre con el canal puesto. Los que el plugin manda con duración salen como
     * un rótulo y se van solos; los que manda sin duración paran y piden «Aceptar», que para
     * eso los marca así. Además se obedece la orden de pausa que el plugin manda con los
     * avisos importantes.
     */
    private fun escuchaLosAvisos() {
        Avisos.mandoDeReproduccion = { orden ->
            runOnUiThread {
                when (orden.lowercase()) {
                    "pause" -> player?.playWhenReady = false
                    "unpause", "play" -> player?.playWhenReady = true
                }
            }
        }
        lifecycleScope.launch {
            while (true) {
                delay(400)
                val a = Avisos.pendientes.firstOrNull() ?: continue
                if (a.hayQueCerrarlo) {
                    Avisos.cierra(a)
                    val estaba = player?.playWhenReady ?: false
                    player?.playWhenReady = false
                    cuadro.value = Cuadro(a.titulo, a.texto) { player?.playWhenReady = estaba }
                } else {
                    Avisos.cierra(a)
                    ui { copy(aviso = a.texto) }
                    delay(a.segundos.coerceIn(4, 60) * 1000L)
                    if (ui.value.aviso == a.texto) ui { copy(aviso = "") }
                }
            }
        }
    }

    // ===================================================================== paneles flotantes
    /**
     * Abre el panel de audio, subtítulos, velocidad o datos. Lo que hay dentro se arma aquí,
     * con las pistas que el flujo está dando AHORA, y se pinta en ui/Zapeo.kt.
     */
    private fun abrePanel(cual: String) {
        muestraMandos(0)
        val p = player
        val opciones = ArrayList<Opcion>()
        when (cual) {
            "audio" -> p?.currentTracks?.groups?.filter { it.type == C.TRACK_TYPE_AUDIO }?.forEach { g ->
                for (i in 0 until g.length) {
                    val f = g.getTrackFormat(i)
                    opciones.add(
                        Opcion(
                            id = "a:${p.currentTracks.groups.indexOf(g)}:$i",
                            texto = listOfNotNull(
                                Motor.idioma(f).ifBlank { null },
                                if (f.channelCount > 0) Motor.canales(f.channelCount) else null,
                                f.label,
                                if (f.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0) "audiodescripción" else null,
                                if (f.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND != 0) "para sordos" else null
                            ).joinToString(" · ").ifBlank { "Pista ${i + 1}" },
                            insignia = Motor.nombreCodec(f).takeIf { it != "—" }.orEmpty(),
                            elegida = g.isTrackSelected(i)
                        )
                    )
                }
            }

            "subs" -> {
                val hayAlguno = p?.currentTracks?.groups?.any { g ->
                    g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { g.isTrackSelected(it) }
                } ?: false
                opciones.add(Opcion("s:off", "Desactivados", "OFF", !hayAlguno))
                p?.currentTracks?.groups?.filter { it.type == C.TRACK_TYPE_TEXT }?.forEach { g ->
                    for (i in 0 until g.length) {
                        val f = g.getTrackFormat(i)
                        opciones.add(
                            Opcion(
                                id = "s:${p.currentTracks.groups.indexOf(g)}:$i",
                                texto = listOfNotNull(Motor.idioma(f).ifBlank { null }, f.label)
                                    .joinToString(" · ").ifBlank { "Subtítulo ${i + 1}" },
                                insignia = (f.sampleMimeType ?: "").substringAfterLast('/').uppercase().take(4),
                                elegida = g.isTrackSelected(i)
                            )
                        )
                    }
                }
            }

            "velocidad" -> listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { v ->
                opciones.add(
                    Opcion("v:$v", if (v == 1f) "1x (normal)" else velocidadComoTexto(v), "", ui.value.velocidad == v)
                )
            }
        }
        ui { copy(panel = cual, opciones = opciones, datos = if (cual == "datos") datosDeLaReproduccion() else emptyList()) }
    }

    /** Lo que se elige en un panel: una pista, quitar los subtítulos o una velocidad. */
    private fun elige(id: String) {
        val p = player ?: return
        when {
            id == "s:off" -> p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()

            id.startsWith("v:") -> {
                val v = id.removePrefix("v:").toFloatOrNull() ?: 1f
                p.setPlaybackSpeed(v)
                ui { copy(velocidad = v) }
            }

            else -> {
                val partes = id.split(":")
                val g = p.currentTracks.groups.getOrNull(partes.getOrNull(1)?.toIntOrNull() ?: -1) ?: return
                val i = partes.getOrNull(2)?.toIntOrNull() ?: return
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(g.type, false)
                    .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                    .build()
            }
        }
        ui { copy(panel = "") }
        actualizaEstado()
    }

    // ===================================================================== zapeo
    /**
     * Carga los canales de la categoría de la que viene este, para poder saltar de uno a otro
     * sin salir de la imagen. Si no se sabe de dónde viene, simplemente no hay lista: todo lo
     * demás sigue funcionando igual.
     */
    private fun cargaLosCanales() {
        lifecycleScope.launch {
            // El propio canal: así hay nombre, número y logo aunque no llegara la categoría
            val yo = itemId?.let { api.item(it) }
            if (yo != null && titulo.isBlank()) {
                titulo = yo.name
                ui { copy(titulo = yo.name) }
            }
            val padre = padreId ?: yo?.parentId
            var lista = if (padre == null) emptyList() else
                runCatching { api.children(padre) }.getOrDefault(emptyList()).filter { !it.isBrowsable }
            if (yo != null && lista.none { it.id == yo.id }) lista = listOf(yo) + lista
            if (lista.isEmpty()) return@launch
            val nombreCategoria = categoria.ifBlank {
                padre?.let { api.item(it)?.name } ?: ""
            }
            canales = lista
            val n = lista.indexOfFirst { it.id == itemId }
            ui { copy(canales = lista, actual = n, categoria = nombreCategoria) }
        }
    }

    /**
     * Pone el canal que hace el número [n] de la lista. Da la vuelta por los dos extremos, que
     * es lo que se espera al zapear: del último se pasa al primero.
     */
    private fun zapeaA(n: Int) {
        if (canales.isEmpty()) return
        val i = ((n % canales.size) + canales.size) % canales.size
        val c = canales[i]
        if (c.id == itemId) { muestraMandos(); return }
        muestraMandos()
        ui { copy(actual = i, aviso = "") }
        lifecycleScope.launch {
            val ms = runCatching { api.playbackInfo(c.id) }.getOrNull()
            if (ms == null) {
                ui { copy(aviso = "No se ha podido abrir ${nombreDeCanal(c.name)}") }
                return@launch
            }
            // El canal que se deja: al servidor se le dice que ya no se está viendo
            val antes = itemId
            val fuenteDeAntes = currentSource
            if (inicioAvisado && antes != null && fuenteDeAntes != null) {
                val visto = maxOf(SystemClock.elapsedRealtime() - vistoDesde, 3_000L)
                launch { api.reportStop(antes, fuenteDeAntes, visto) }
            }
            inicioAvisado = false
            currentSource = ms
            val remoto = ms.path?.takeIf {
                (ms.protocol ?: "").equals("Http", true) && (it.startsWith("http://") || it.startsWith("https://"))
            }
            val url = remoto ?: api.directStreamUrl(c.id, ms)
            itemId = c.id
            titulo = c.name
            // Cada canal empieza de cero: su formato recordado, sus medidas y sus contadores
            intentos = Stream.intentos(url, hlsPrimero = Compatibilidad.tsPorFicha(ms) == null)
            intento = 0
            reconexiones = 0
            cambiosDeFormato = 0; tsObligado = false
            poner(intentos.first())
            player?.playWhenReady = true
            actualizaEstado()
        }
    }

    /** Se teclea un número: se espera un momento por si vienen más cifras y se salta allí. */
    private fun teclea(c: Char) {
        tecleado = (tecleado + c).takeLast(4)
        ui { copy(tecleado = tecleado) }
        tecleoJob?.cancel()
        tecleoJob = lifecycleScope.launch {
            delay(1400)
            val buscado = tecleado.trimStart('0').ifBlank { "0" }
            tecleado = ""
            ui { copy(tecleado = "") }
            val n = canales.indexOfFirst { numeroDeCanal(it.name).trimStart('0').ifBlank { "0" } == buscado }
            if (n >= 0) zapeaA(n) else ui { copy(aviso = "No hay ningún canal con el número $buscado") }
        }
    }

    /** El volumen del aparato, de 0 a 1: el mismo que suben y bajan las teclas de volumen. */
    /**
     * Atrás y adelante, también en la tele.
     *
     * En los canales que llevan margen de directo el salto cae dentro de lo que el aparato ya
     * tiene guardado; en los que no lo llevan, el canal no deja moverse y se dice con un aviso
     * en vez de dejar el botón muerto.
     */
    // ------------------------------------------------------------ avance con el mando y gestos
    private var destinoPendiente = -1L
    private var saltoJob: Job? = null

    private fun hora(ms: Long): String {
        val s = (ms / 1000).coerceAtLeast(0)
        return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, (s % 3600) / 60, s % 60)
        else "%02d:%02d".format(s / 60, s % 60)
    }

    /**
     * Avance «de cursor» con la cruceta del mando (o con el doble toque): cada pulsación mueve
     * el punto de destino, se enseña la hora a la que se va a ir y el salto se hace una sola
     * vez, medio segundo después de soltar. Si se deja pulsado acelera: 10 s, luego 30 s y
     * luego 1 minuto por paso.
     */
    private fun saltaConMando(sentido: Int, repeticiones: Int) {
        val p = player ?: return
        if (!p.isCurrentMediaItemSeekable) { salta(sentido * 10_000L); return }
        val paso = when {
            repeticiones > 30 -> 60_000L
            repeticiones > 10 -> 30_000L
            else -> 10_000L
        }
        val fin = p.duration.takeIf { it > 0 } ?: Long.MAX_VALUE
        val base = if (destinoPendiente >= 0) destinoPendiente else p.currentPosition
        val destino = (base + sentido * paso).coerceIn(0L, fin)
        destinoPendiente = destino
        val rotulo = (if (sentido > 0) "⏩  " else "⏪  ") + hora(destino) +
            (if (p.duration > 0) "  /  " + hora(p.duration) else "")
        ui { copy(posicionMs = destino, previaMs = destino, aviso = rotulo) }
        saltoJob?.cancel()
        saltoJob = lifecycleScope.launch {
            delay(500)
            player?.seekTo(destino)
            destinoPendiente = -1L
            ui { copy(previaMs = -1L) }
            delay(900)
            if (ui.value.aviso == rotulo) ui { copy(aviso = "") }
        }
    }

    // ------------------------------------------------------------ cine: reloj, tramos, miniaturas
    private var tramos: List<Tramo> = emptyList()
    private var tramoActivo: Tramo? = null

    /**
     * Lo que hace falta para películas y series: el reloj que mueve la barra de avance (sin él
     * la barra no sabía ni la duración y no servía para moverse), los tramos de intro y
     * créditos que tenga marcados el servidor y las miniaturas de avance.
     */
    private fun arrancaElCine(id: String) {
        lifecycleScope.launch {
            tramos = api.tramos(id)
            api.trickplay(id)?.let { t -> ui { copy(trick = t, trickBase = api.trickplayBase(id, t.ancho)) } }
        }
        lifecycleScope.launch {
            while (true) {
                delay(500)
                val p = player ?: break
                val pos = p.currentPosition
                val t = tramos.firstOrNull { pos >= it.iniMs && pos < it.finMs - 1500 }
                tramoActivo = t
                val boton = when (t?.tipo) {
                    null -> ""
                    "Intro" -> "Saltar intro"
                    "Recap" -> "Saltar resumen"
                    "Outro" -> if (siguienteEpisodio != null) "Siguiente episodio" else "Saltar créditos"
                    else -> "Saltar"
                }
                ui {
                    copy(
                        // Mientras hay un salto pendiente manda el destino, no la posición real
                        posicionMs = if (destinoPendiente >= 0) destinoPendiente else pos,
                        duracionMs = p.duration.coerceAtLeast(0),
                        reproduciendo = p.playWhenReady,
                        saltar = boton
                    )
                }
            }
        }
    }

    private fun saltaElTramo() {
        val t = tramoActivo ?: return
        val p = player ?: return
        ui { copy(saltar = "") }
        if (t.tipo == "Outro") {
            if (siguienteEpisodio != null) empiezaElSiguiente(cuentaAtras = false) else finish()
        } else p.seekTo(t.finMs)
    }

    // ------------------------------------------------------------ siguiente episodio
    private var siguienteEpisodio: Item? = null

    /** Si lo que se ve es un episodio, se busca el siguiente de su temporada para encadenarlo. */
    private fun buscaElSiguienteEpisodio() {
        if (live) return
        val id = itemId ?: return
        lifecycleScope.launch {
            runCatching {
                val yo = api.item(id) ?: return@launch
                if (yo.type != "Episode") return@launch
                val serie = yo.seriesId ?: return@launch
                // El siguiente de la serie, aunque sea el primero de la temporada siguiente
                val dos = api.episodiosDesde(serie, yo.id)
                val i = dos.indexOfFirst { it.id == yo.id }
                siguienteEpisodio = if (i >= 0) dos.getOrNull(i + 1) else null
            }
        }
    }

    /** Se acabó la película o el episodio: se encadena el siguiente o se vuelve a la ficha. */
    private fun alTerminar() {
        if (siguienteEpisodio == null) { finish(); return }
        empiezaElSiguiente(cuentaAtras = true)
    }

    private fun empiezaElSiguiente(cuentaAtras: Boolean) {
        val sig = siguienteEpisodio ?: return
        siguienteEpisodio = null
        val nombre = listOfNotNull(
            sig.parentIndexNumber?.let { t -> sig.indexNumber?.let { e -> "T$t:E$e" } },
            sig.name
        ).joinToString(" · ")
        lifecycleScope.launch {
            if (cuentaAtras) for (s in 5 downTo 1) {
                ui { copy(aviso = "A continuación en $s s: $nombre   (Atrás para salir)") }
                delay(1000)
            }
            com.aurora.tv.ui.playItem(this@PlayerActivity, api, sig, true, { m -> ui { copy(aviso = m) } })
            finish()
        }
    }

    private fun salta(ms: Long) {
        val p = player ?: return
        muestraMandos()
        if (!p.isCurrentMediaItemSeekable) {
            ui { copy(aviso = "Este canal va en directo y no deja moverse") }
            return
        }
        val destino = (p.currentPosition + ms).coerceAtLeast(0)
        val fin = p.duration
        p.seekTo(if (fin > 0) destino.coerceAtMost(fin) else destino)
        ui { copy(aviso = "") }
    }

    /** En la ventanita no cabe ningún mando: se quitan todos y queda solo la imagen. */
    override fun onPictureInPictureModeChanged(
        enVentanita: Boolean,
        nuevaConfig: android.content.res.Configuration
    ) {
        super.onPictureInPictureModeChanged(enVentanita, nuevaConfig)
        if (enVentanita) ui { copy(visible = false, listaVisible = false, panel = "") }
    }

    /** La ventanita: el vídeo se queda flotando y la aplicación se va al fondo. */
    private fun ponEnVentanita() {
        if (android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.O) return
        if (!packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        val v = player?.videoFormat
        val ancho = v?.width ?: 16
        val alto = v?.height ?: 9
        val proporcion = android.util.Rational(ancho.coerceAtLeast(1), alto.coerceAtLeast(1))
        runCatching {
            enterPictureInPictureMode(
                android.app.PictureInPictureParams.Builder().setAspectRatio(proporcion).build()
            )
        }
    }

    private fun ponVolumen(v: Float) {
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC)
        am.setStreamVolume(
            android.media.AudioManager.STREAM_MUSIC,
            (v.coerceIn(0f, 1f) * max).toInt(),
            0
        )
        ui { copy(volumen = v.coerceIn(0f, 1f)) }
        muestraMandos()
    }

    /** Lee el volumen que tiene el aparato ahora mismo. */
    private fun volumenDelAparato(): Float {
        val am = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        val max = am.getStreamMaxVolume(android.media.AudioManager.STREAM_MUSIC).coerceAtLeast(1)
        return am.getStreamVolume(android.media.AudioManager.STREAM_MUSIC).toFloat() / max
    }

    /** Marca o desmarca el canal como favorito en Jellyfin. */
    private fun marcaFavorito() {
        val id = itemId ?: return
        val nuevo = !ui.value.favorito
        ui { copy(favorito = nuevo) }
        muestraMandos()
        lifecycleScope.launch {
            runCatching { api.marcarFavorito(id, nuevo) }
                .onFailure { ui { copy(favorito = !nuevo, aviso = "No se ha podido guardar el favorito") } }
        }
    }

    // ===================================================================== mandos de directo


    /** Saca los mandos y el rótulo de estado, y los esconde solos a los 6 segundos. */
    private fun muestraMandos(ocultarEn: Long = 6000) {
        ui { copy(visible = true, volumen = volumenDelAparato()) }
        actualizaEstado()
        ocultarJob?.cancel()
        if (ocultarEn <= 0) return
        ocultarJob = lifecycleScope.launch {
            delay(ocultarEn)
            ocultaMandos()
        }
    }

    // ------------------------------------------------------------ mando a distancia
    private var vistaVideo: View? = null
    private var vistaMandos: View? = null
    /** El mando está «dentro» de los botones: la cruceta se mueve por ellos en vez de zapear. */
    private var conFoco = false

    /** Saca los mandos y mete el foco del mando en sus botones. */
    private fun entraEnMandos() {
        conFoco = true
        muestraMandos(9000)
        vistaMandos?.requestFocus()
        ui { copy(pideFoco = pideFoco + 1) }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        // Mientras se navega por los botones, cada tecla alarga el tiempo que siguen a la vista
        if (conFoco && event.action == KeyEvent.ACTION_DOWN && ui.value.visible) muestraMandos(9000)
        return super.dispatchKeyEvent(event)
    }

    private fun ocultaMandos() {
        if (conFoco) { conFoco = false; vistaVideo?.requestFocus() }
        ocultarJob?.cancel()
        ui { copy(visible = false, listaVisible = false) }
    }

    /** El rótulo de arriba: el canal y lo que se está midiendo en este momento. */
    /**
     * Refresca lo que enseñan los mandos: el canal, el audio y los subtítulos elegidos y el
     * formato en que se está pidiendo. Los códecs NO: esos están en «Datos», a un botón.
     */
    private fun actualizaEstado() {
        val p = player
        val a = p?.audioFormat
        val subs = p?.currentTracks?.groups?.firstOrNull { g ->
            g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { g.isTrackSelected(it) }
        }
        ui {
            copy(
                titulo = titulo,
                audio = listOfNotNull(
                    Motor.idioma(a).ifBlank { null },
                    Motor.canales(a?.channelCount ?: Format.NO_VALUE).takeIf { it != "—" }
                ).joinToString(" ").ifBlank { "—" },
                subtitulos = if (subs == null) "No" else {
                    val f = (0 until subs.length).firstOrNull { subs.isTrackSelected(it) }
                        ?.let { subs.getTrackFormat(it) }
                    Motor.idioma(f).ifBlank { "Sí" }
                },
                formato = Stream.formato(intentos.getOrNull(intento) ?: "").takeIf { live } ?: "",
                calidad = etiquetaDeCalidad(),
                hora = java.text.SimpleDateFormat("HH:mm", java.util.Locale.getDefault()).format(java.util.Date())
            )
        }
    }

    /**
     * La chapita de calidad que va al lado del nombre del canal: 4K UHD, FHD, HD o SD, sacada
     * de la altura real de la imagen que está entrando, no de lo que diga ninguna ficha.
     */
    private fun etiquetaDeCalidad(): String {
        val alto = player?.videoFormat?.height ?: return ""
        if (alto <= 0) return ""
        val hdr = Motor.hdr(player?.videoFormat).isNotBlank()
        val base = when {
            alto >= 1900 -> "4K UHD"
            alto >= 1000 -> "FHD"
            alto >= 700 -> "HD"
            else -> "SD"
        }
        return if (hdr) "$base HDR" else base
    }

    /** Cómo se encaja la imagen en la pantalla: ajustada, llena, recortada o estirada. */
    private fun cambiaRelacion() {
        val modos = listOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT to "Ajustada",
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM to "Llena la pantalla",
            AspectRatioFrameLayout.RESIZE_MODE_FIXED_WIDTH to "A lo ancho",
            AspectRatioFrameLayout.RESIZE_MODE_FILL to "Estirada"
        )
        relacion = (relacion + 1) % modos.size
        view.resizeMode = modos[relacion].first
        ui { copy(aviso = "Imagen: ${modos[relacion].second}") }
        lifecycleScope.launch { delay(1500); ui { copy(aviso = "") } }
        muestraMandos()
    }

    /** Cuando ya no quedan formatos por probar, el botón de formato al menos reconecta. */
    private fun reconectarMismoFormato(): Boolean {
        if (intentos.size > 1) {
            // Volver al primero: HLS <-> TS en bucle
            intento = (intento + 1) % intentos.size
            cambiosDeFormato++
            val url = intentos[intento]
            Formatos.recuerda(itemId, url)
            ui { copy(aviso = "${Stream.formato(url)} · a mano") }
            poner(url)
            player?.playWhenReady = true
        }
        return true
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    /**
     * Pone a reproducir una de las formas del canal. Antes se vacía el buffer de lo anterior
     * (`stop` + `clearMediaItems`): la memoria se devuelve al sistema en el momento y no se
     * va acumulando al zapear ni al cambiar de formato.
     */
    private var bytesVistos = 0L
    private var datosEn = 0L
    /** El canal lleva un audio que el HLS no entrega (MP2…): de TS ya no se vuelve al HLS. */
    private var tsObligado = false

    private fun poner(url: String) {
        val p = player ?: return
        Motor.ultimoFalloDeCarga = ""
        bytesVistos = Motor.bytesRecibidos.get()
        datosEn = SystemClock.elapsedRealtime()
        hayImagen = false
        primerFrameEn = 0L
        contadoresAudio = null
        avisoSinSonido = false
        codecsContados = false
        // Cada emisión se mide de cero (incluido si trae audio MPEG capa II)
        Motor.olvidaMp2()
        intentoDesde = SystemClock.elapsedRealtime()
        p.stop()
        p.clearMediaItems()
        p.setMediaItem(Motor.item(url, live))
        p.prepare()
    }

    // ===================================================================== cambio rápido HLS -> TS
    /**
     * ¿Va a salir sonido? Se mide, no se deduce de ninguna ficha.
     *
     * Hay pista de audio pero NINGUNA que este aparato pueda descodificar: eso es lo que pasa
     * cuando el canal emite en un audio que el HLS declara mal (por ejemplo dice AAC y manda
     * MP2). En HLS no hay nada que hacer: se salta al TS en el acto, porque en TS el audio
     * llega etiquetado de verdad y AURA sabe descodificarlo.
     */
    private fun compruebaElSonido() {
        val p = player ?: return
        if (!live) return
        val grupos = p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (grupos.isEmpty()) return
        val enHls = Stream.formato(intentos.getOrNull(intento) ?: "") == "HLS"

        // Solo se deja el HLS por una prueba objetiva: que NINGUNA pista de audio se pueda
        // descodificar. Ya no se cambia por el nombre del códec (AC3, MP2…): si el aparato lo
        // descodifica, el HLS se queda y no se pierde tiempo en reconectar.
        val sePuede = grupos.any { g -> (0 until g.length).any { g.isTrackSupported(it) } }
        if (sePuede) return
        sinSonido()
    }

    /** Ya no quedan formatos y sigue sin sonido: se dice claramente qué audio lleva el canal. */
    private fun sinSonido() {
        if (avisoSinSonido) return
        avisoSinSonido = true
        val p = player ?: return
        val f = p.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }?.getTrackFormat(0)
        ui { copy(aviso = "Sin sonido: el canal emite en ${Motor.nombreCodec(f)} y este aparato no lo descodifica") }
    }

    /**
     * El sonido NO está saliendo aunque la imagen sí va: se mira el contador del descodificador
     * de audio, que es la prueba de verdad de que entra sonido. Si en segundo y medio desde la
     * primera imagen no ha entrado ni una trama, el audio de este formato no sirve.
     */
    private fun elSonidoNoArranca(ahora: Long): Boolean {
        if (!hayImagen || primerFrameEn == 0L) return false
        // El descodificador de audio puede tardar en arrancar: no se da por mudo antes de 6 s
        if (ahora - primerFrameEn < 6_000) return false
        val p = player ?: return false
        if (p.currentTracks.groups.none { it.type == C.TRACK_TYPE_AUDIO }) return false
        val c = contadoresAudio ?: return true
        return c.queuedInputBufferCount == 0
    }

    // ===================================================================== sin cortes
    /**
     * Vigilante: cada segundo comprueba que la emisión sigue viva. Es lo que arregla los cortes
     * que el reproductor no ve como error: el panel cierra la conexión (y para ExoPlayer eso es
     * «se ha terminado el vídeo»), deja de mandar datos o manda datos que no avanzan.
     */
    private fun arrancaVigilante() {
        vigilante?.cancel()
        vigilante = lifecycleScope.launch {
            while (true) {
                delay(250)
                val p = player ?: break
                if (!live || !p.playWhenReady) {
                    bufferandoDesde = 0L; quietoDesde = 0L
                    continue
                }
                val ahora = SystemClock.elapsedRealtime()

                // Arranque: el HLS necesita su tiempo (resolver, bajar la lista y los primeros
                // trozos, y más si el tráfico va por la VPN). Si el reproductor da un error de
                // verdad, el cambio a TS ya se hace por la otra vía; esto es solo la red de
                // seguridad para cuando se queda callado.
                if (!hayImagen && intentoDesde > 0) {
                    val enHls = Stream.formato(intentos.getOrNull(intento) ?: "") == "HLS"
                    if (enHls && ahora - intentoDesde > 12_000 && cambiaDeFormato(null, "el HLS no arrancaba" + Motor.falloEntreParentesis())) continue
                    // En TS no se cambia de formato (es el bueno). Y NO se reconecta mientras
                    // estén llegando datos: un canal en 1080 con varios audios puede tardar más
                    // de 8 s en dar la primera imagen, y cortarlo a medias lo dejaba en un bucle
                    // sin arrancar nunca (y abriendo una conexión nueva al panel cada vez).
                    if (!enHls) {
                        val b = Motor.bytesRecibidos.get()
                        if (b != bytesVistos) { bytesVistos = b; datosEn = ahora }
                        val sinDatos = ahora - maxOf(datosEn, intentoDesde)
                        if (sinDatos > 8_000) { reconectar("no llegan datos" + Motor.falloEntreParentesis()); continue }
                        if (ahora - intentoDesde > 30_000) { reconectar("llegan datos pero no arranca"); continue }
                    }
                }

                // Hay imagen pero no entra sonido: en HLS se salta al TS; en TS se dice por qué
                if (!avisoSinSonido && elSonidoNoArranca(ahora)) {
                    val enHls = Stream.formato(intentos.getOrNull(intento) ?: "") == "HLS"
                    sinSonido()
                }

                when {
                    // El panel ha cerrado la emisión: para ExoPlayer es el final del vídeo
                    p.playbackState == Player.STATE_ENDED -> reconectar("se cortó la emisión")

                    // Lleva demasiado tiempo esperando datos y el buffer está vacío
                    // OJO: solo con la imagen ya puesta. Antes de la primera imagen el buffer vacío es
                    // lo normal (el HLS baja su lista y sus primeros trozos) y reconectar ahí
                    // reiniciaba la carga y enseñaba «sin datos del canal» sin haber fallado nada.
                    hayImagen && p.playbackState == Player.STATE_BUFFERING && p.totalBufferedDuration < 400 -> {
                        if (bufferandoDesde == 0L) bufferandoDesde = ahora
                        else if (ahora - bufferandoDesde > 4_000) reconectar("sin datos del canal")
                    }

                    p.isPlaying -> {
                        bufferandoDesde = 0L
                        // Lleva un rato yendo bien: se le cuenta al plugin lo que lleva de verdad
                        if (!codecsContados && reproduciendoDesde > 0 && ahora - reproduciendoDesde > 15_000) {
                            codecsContados = true
                            cuentaLosCodecsAlPlugin()
                        }
                        val pos = p.currentPosition
                        if (pos == ultimaPos) {
                            if (quietoDesde == 0L) quietoDesde = ahora
                            else if (ahora - quietoDesde > 6_000) reconectar("imagen congelada")
                        } else {
                            ultimaPos = pos
                            quietoDesde = 0L
                            // Si lleva 20 s yendo bien, se olvidan los intentos anteriores
                            if (reproduciendoDesde > 0 && ahora - reproduciendoDesde > 20_000 && reconexiones > 0) {
                                reconexiones = 0
                            }
                        }
                    }

                    else -> bufferandoDesde = 0L
                }
            }
        }
    }

    /**
     * Le devuelve al plugin lo que este canal está emitiendo DE VERDAD, medido aquí.
     *
     * Solo se manda cuando lleva un rato largo reproduciéndose bien, para que lo que se cuente
     * sea la emisión de verdad y no un arranque a medias. Y se marca si el dato es FIABLE: en
     * TS lo es (el flujo trae las pistas etiquetadas de verdad), en HLS no tanto, porque la
     * lista puede declarar un audio que no es el que manda. Así el plugin sabe cuándo puede
     * refrescar su ficha y cuándo solo tomar nota.
     */
    private fun cuentaLosCodecsAlPlugin() {
        val p = player ?: return
        val id = itemId ?: return
        if (!live) return
        val v = p.videoFormat
        val a = p.audioFormat
        if (v == null && a == null) return
        val url = intentos.getOrNull(intento) ?: ""
        val enTs = Stream.formato(url) == "TS"

        val pistas = org.json.JSONArray()
        p.currentTracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }.forEach { g ->
            for (i in 0 until g.length) {
                val f = g.getTrackFormat(i)
                pistas.put(
                    org.json.JSONObject()
                        .put("Codec", Motor.codecCorto(f))
                        .put("Idioma", f.language ?: "")
                        .put("Canales", f.channelCount.takeIf { it > 0 } ?: 0)
                        .put("Elegida", g.isTrackSelected(i))
                )
            }
        }

        val cuerpo = org.json.JSONObject()
            .put("ItemId", id)
            .put("Contenedor", Stream.formato(url))
            .put("Fiable", enTs)
            .put("VideoCodec", Motor.codecCorto(v))
            .put("Ancho", v?.width?.takeIf { it > 0 } ?: 0)
            .put("Alto", v?.height?.takeIf { it > 0 } ?: 0)
            .put("Fps", v?.frameRate?.takeIf { it > 0f }?.toDouble() ?: 0.0)
            .put("AudioCodec", Motor.codecCorto(a))
            .put("Canales", a?.channelCount?.takeIf { it > 0 } ?: 0)
            .put("Muestreo", a?.sampleRate?.takeIf { it > 0 } ?: 0)
            .put("Pistas", pistas)
            .put("Aparato", android.os.Build.MODEL ?: "")
            .put("App", "AURA ${BuildConfig.VERSION_NAME}")

        lifecycleScope.launch { api.reportaCodecs(cuerpo) }
    }

    /** Reconecta el canal sin salir de la pantalla. A los tres intentos prueba el otro formato. */
    private fun reconectar(motivo: String) {
        val p = player ?: return
        reconexiones++
        bufferandoDesde = 0L
        quietoDesde = 0L
        ultimaPos = -1L
        reproduciendoDesde = 0L

        val yaEnTs = Stream.formato(intentos.getOrNull(intento) ?: "") == "TS"
        if (reconexiones % 3 == 0 && intentos.size > 1 && !(tsObligado && yaEnTs)) {
            intento = (intento + 1) % intentos.size
            cambiosDeFormato++
        }
        val url = intentos.getOrElse(intento) { intentos.first() }
        val espera = min(1000L shl min(reconexiones - 1, 2), 4000L)
        ui { copy(aviso = "Reconectando · $motivo · ${Stream.formato(url)}") }
        // Se suelta ya lo que hubiera guardado: así la reconexión no arrastra memoria
        p.stop()
        p.clearMediaItems()
        lifecycleScope.launch {
            delay(espera)
            poner(url)
            player?.playWhenReady = true
        }
    }

    /** Fallos de red o de lectura: se pueden reintentar. Los de códec, no. */
    private fun recuperable(error: PlaybackException) = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
        PlaybackException.ERROR_CODE_IO_UNSPECIFIED,
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
        PlaybackException.ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE,
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
        PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
        PlaybackException.ERROR_CODE_DECODING_FAILED,
        PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW,
        PlaybackException.ERROR_CODE_TIMEOUT -> true
        else -> false
    }

    private fun textoDelFallo(error: PlaybackException) = when (error.errorCode) {
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "fallo de red"
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "el panel ha cortado"
        else -> "fallo de lectura"
    }

    /**
     * Cambia la forma de pedir el canal (HLS <-> TS). Con `error` nulo es un cambio decidido por
     * la información de códecs o porque no arrancaba; con error, solo para los fallos que se
     * arreglan cambiando de formato (los de red no: ahí cambiar no sirve de nada).
     */
    /**
     * Analizador corto de códecs: en paralelo al arranque en HLS lee las tablas del propio flujo.
     * Si trae un códec que el HLS no lleva bien, corta el HLS y pasa a TS en el acto. Es la
     * ÚNICA decisión por códecs; lo demás es que el HLS no arranque o falle de verdad.
     */
    private fun analizaCodecs() {
        if (!live) return
        val esta = intentos.getOrNull(intento) ?: return
        if (Stream.formato(esta) != "HLS") return
        val id = itemId
        lifecycleScope.launch {
            val motivo = Hls.motivoPorCodecs(esta) ?: return@launch
            if (id == itemId && intentos.getOrNull(intento) == esta) cambiaDeFormato(null, motivo)
        }
    }

    private fun cambiaDeFormato(error: PlaybackException?, motivo: String): Boolean {
        if (intento + 1 >= intentos.size) return false
        if (error != null) {
            val vale = when (error.errorCode) {
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS,
                PlaybackException.ERROR_CODE_IO_INVALID_HTTP_CONTENT_TYPE,
                PlaybackException.ERROR_CODE_IO_UNSPECIFIED -> true
                else -> false
            }
            if (!vale) return false
        }

        intento++
        cambiosDeFormato++
        val siguiente = intentos[intento]
        // Se recuerda ya: la próxima vez este canal arranca directamente en el formato bueno
        Formatos.recuerda(itemId, siguiente)
        ui { copy(aviso = "${Stream.formato(siguiente)} · $motivo") }
        poner(siguiente)
        player?.playWhenReady = true
        return true
    }

    private fun mensaje(error: PlaybackException) = when (error.errorCode) {
        PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
        PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
        PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES ->
            "Este aparato no puede reproducir este vídeo directamente (formato no admitido). No se pide al servidor que lo convierta."
        PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "El servidor ha rechazado la reproducción (¿dispositivo no autorizado?)."
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
        PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "Sin conexión con el servidor o el canal."
        PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> "El formato del fichero no está admitido."
        else -> "No se puede reproducir: ${error.errorCodeName}"
    } + "\n\n" + Motor.detalleDelFallo(error)

    // ===================================================================== pistas
    /** Menú de audios y subtítulos del propio flujo (en TS salen todos los del canal). */
    private fun dialogoPistas(solo: Int = C.TRACK_TYPE_NONE) {
        val p = player ?: return
        muestraMandos()
        val etiquetas = ArrayList<String>()
        val acciones = ArrayList<() -> Unit>()

        fun anade(tipo: Int, titulo: String) {
            if (solo != C.TRACK_TYPE_NONE && solo != tipo) return
            val grupos = p.currentTracks.groups.filter { it.type == tipo }
            if (grupos.isEmpty()) return
            etiquetas.add("— $titulo —")
            acciones.add {}
            grupos.forEach { g ->
                for (i in 0 until g.length) {
                    val f = g.getTrackFormat(i)
                    val marca = if (g.isTrackSelected(i)) "●  " else "○  "
                    val partes = listOfNotNull(
                        Motor.idioma(f).ifBlank { null },
                        if (tipo == C.TRACK_TYPE_AUDIO) Motor.nombreCodec(f) else null,
                        if (tipo == C.TRACK_TYPE_AUDIO && f.channelCount > 0) Motor.canales(f.channelCount) else null,
                        f.label,
                        if (f.roleFlags and C.ROLE_FLAG_DESCRIBES_VIDEO != 0) "audiodescripción" else null,
                        if (f.roleFlags and C.ROLE_FLAG_DESCRIBES_MUSIC_AND_SOUND != 0) "para sordos" else null
                    )
                    etiquetas.add(marca + partes.joinToString(" · ").ifBlank { "Pista ${i + 1}" })
                    acciones.add {
                        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                            .setTrackTypeDisabled(tipo, false)
                            .setOverrideForType(TrackSelectionOverride(g.mediaTrackGroup, i))
                            .build()
                    }
                }
            }
        }

        anade(C.TRACK_TYPE_AUDIO, "Audio")
        anade(C.TRACK_TYPE_TEXT, "Subtítulos")
        if (solo != C.TRACK_TYPE_AUDIO && p.currentTracks.groups.any { it.type == C.TRACK_TYPE_TEXT }) {
            etiquetas.add("○  Sin subtítulos")
            acciones.add {
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            }
        }
        if (etiquetas.isEmpty()) {
            val que = if (solo == C.TRACK_TYPE_TEXT) "subtítulos" else "más pistas de audio"
            AlertDialog.Builder(this).setTitle("Pistas")
                .setMessage("Este canal no está dando $que ahora mismo.")
                .setPositiveButton("Aceptar", null)
                .setNeutralButton("Pedirlo en TS") { _, _ -> cambiaDeFormato(null, "a mano") }
                .show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle(
                when (solo) {
                    C.TRACK_TYPE_AUDIO -> "Pistas de audio"
                    C.TRACK_TYPE_TEXT -> "Subtítulos"
                    else -> "Pistas de audio y subtítulos"
                }
            )
            .setItems(etiquetas.toTypedArray()) { _, i -> acciones[i]() }
            .show()
    }

    // ===================================================================== información (como Smarters)
    private fun dialogoInfo() {
        val d = AlertDialog.Builder(this)
            .setTitle("Información de la reproducción")
            .setMessage(textoInfo())
            .setPositiveButton("Cerrar", null)
            .create()
        infoAbierta = d
        d.setOnDismissListener { infoAbierta = null }
        d.show()
        lifecycleScope.launch {
            while (infoAbierta === d) {
                delay(1000)
                runCatching { d.setMessage(textoInfo()) }
            }
        }
    }

    /**
     * Los datos de la reproducción en filas, para el panel flotante. Es lo mismo que decía el
     * cuadro de información, pero legible de un vistazo: a la izquierda qué, a la derecha cuánto.
     */
    /**
     * La información de la reproducción, por apartados (los que empiezan por «§» son títulos):
     * cómo se sirve, vídeo, audio, subtítulos, el archivo, la red, el aparato y lo que sabe el servidor.
     */
    private fun datosDeLaReproduccion(): List<Pair<String, String>> {
        val p = player ?: return emptyList()
        val v = p.videoFormat
        val a = p.audioFormat
        val ms = currentSource
        val filas = ArrayList<Pair<String, String>>()

        filas += "§Reproducción" to ""
        filas += "Método" to (if (live) "Directa · ${Stream.formato(intentos.getOrNull(intento) ?: "")}" else "Directa (el servidor no convierte nada)")
        if (live) {
            filas += "Cambios de formato" to "$cambiosDeFormato"
            filas += "Reconexiones" to "$reconexiones"
        }

        filas += "§Vídeo" to ""
        filas += "Códec" to Motor.nombreCodec(v)
        filas += "Imagen" to Motor.resolucion(v)
        if (Motor.hdr(v).isNotBlank()) filas += "Rango" to Motor.hdr(v)
        filas += "Descodifica" to Motor.tipoDeDecodificador(decVideo)
        if (perdidos > 0) filas += "Fotogramas perdidos" to "$perdidos"

        filas += "§Audio" to ""
        filas += "Códec" to Motor.nombreCodec(a)
        filas += "Canales" to Motor.canales(a?.channelCount ?: Format.NO_VALUE)
        if (Motor.idioma(a).isNotBlank()) filas += "Idioma" to Motor.idioma(a)
        filas += "Descodifica" to Motor.tipoDeDecodificador(decAudio)
        filas += "Salida" to when {
            a == null -> "—"
            decAudio == null -> "Tal cual al aparato (paso directo)"
            Motor.audioSeguro(this) -> "Descodificado en AURA (sonido seguro)"
            else -> "Descodificado"
        }

        filas += "§Subtítulos" to ""
        val sub = p.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_TEXT && it.isSelected }
            ?.let { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) } }
        if (sub == null) filas += "Pista" to "Ninguno"
        else {
            filas += "Pista" to listOfNotNull(sub.label, Motor.idioma(sub).ifBlank { null }).distinct().joinToString(" · ").ifBlank { "Sin nombre" }
            filas += "Formato" to (sub.codecs ?: sub.sampleMimeType ?: "—").substringAfterLast('/').uppercase()
        }

        if (!live && ms != null) {
            filas += "§Archivo" to ""
            val nombre = ms.path?.substringAfterLast('/')?.substringAfterLast('\\')?.ifBlank { null } ?: ms.name
            if (nombre != null) filas += "Nombre" to nombre
            ms.container?.let { filas += "Contenedor" to it.substringBefore(',').uppercase() }
            ms.size?.let { filas += "Tamaño" to if (it >= 1_073_741_824L) "%.1f GB".format(it / 1_073_741_824.0) else "%.0f MB".format(it / 1_048_576.0) }
            ms.bitrate?.takeIf { it > 0 }?.let { filas += "Bitrate" to Motor.bitrate(it) }
        }

        filas += "§Red" to ""
        filas += "Búfer" to "${(p.totalBufferedDuration / 1000).toInt()} s"
        bandwidth?.bitrateEstimate?.takeIf { it > 0 }?.let {
            filas += "Velocidad" to "%.1f Mb/s".format(it / 1_000_000.0)
        }

        filas += "§Aparato" to ""
        filas += "Reproductor" to "Media3 (ExoPlayer) + FFmpeg"
        filas += "Dispositivo" to "${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}, Android ${android.os.Build.VERSION.RELEASE}"
        filas += "AURA" to BuildConfig.VERSION_NAME

        filas += "§Servidor" to ""
        filas += "Último aviso" to JellyfinApi.ultimoInforme
        filas += "El servidor ve" to vistoPorElServidor
        return filas
    }

    private fun textoInfo(): String {
        val p = player ?: return "—"
        val v: Format? = p.videoFormat
        val a: Format? = p.audioFormat
        val url = intentos.getOrNull(intento) ?: ""
        val audios = p.currentTracks.groups.count { it.type == C.TRACK_TYPE_AUDIO }
        val subs = p.currentTracks.groups.count { it.type == C.TRACK_TYPE_TEXT }
        val vBitrate = (v?.bitrate ?: Format.NO_VALUE).let { if (it == Format.NO_VALUE) 0L else it.toLong() }
        return buildString {
            appendLine(titulo)
            appendLine()
            appendLine("CÓMO SE ESTÁ PIDIENDO")
            appendLine("  Formato:      ${Stream.formato(url)}${if (live) " · directo" else ""}")
            appendLine("  Cambios:      $cambiosDeFormato")
            appendLine("  Reconexiones: $reconexiones")
            appendLine("  Recibido:     ${Motor.bytesRecibidos.get() / 1024} KB por la red")
            appendLine("  Último fallo: ${Motor.ultimoFalloDeCarga.ifBlank { "ninguno" }}")
            appendLine()
            appendLine("SERVIDOR · lo que sabe de esta reproducción")
            appendLine("  Último aviso: ${JellyfinApi.ultimoInforme}")
            appendLine("  El servidor ve: $vistoPorElServidor")
            appendLine()
            appendLine("VÍDEO · medido ahora en este aparato")
            appendLine("  Códec:        ${Motor.nombreCodec(v)}")
            appendLine("  Imagen:       ${Motor.resolucion(v)}")
            appendLine("  Rango:        ${Motor.hdr(v)}")
            appendLine("  Bitrate:      ${Motor.bitrate(vBitrate)}")
            appendLine("  Decodifica:   ${Motor.tipoDeDecodificador(decVideo)}")
            appendLine("  Perdidos:     $perdidos fotogramas")
            appendLine()
            appendLine("AUDIO · medido ahora en este aparato")
            appendLine("  Códec:        ${Motor.nombreCodec(a)}")
            appendLine("  Canales:      ${Motor.canales(a?.channelCount ?: Format.NO_VALUE)}")
            appendLine("  Idioma:       ${Motor.idioma(a).ifBlank { "sin indicar" }}")
            appendLine("  Muestreo:     ${if ((a?.sampleRate ?: Format.NO_VALUE) > 0) "${a?.sampleRate} Hz" else "—"}")
            appendLine("  Decodifica:   ${Motor.tipoDeDecodificador(decAudio)}")
            appendLine("  Pistas:       $audios de audio · $subs de subtítulos")
            Compatibilidad.motivoParaPedirloEnTs(v, a)?.let { appendLine("  Ojo:          $it") }
            if (Compatibilidad.necesitaFfmpeg(a)) {
                appendLine("  Nota:         este audio solo lo saca FFmpeg; MP2 nativo: ${if (Motor.ffmpegSabeMp2) "sí" else "no (va por el de MP3)"}")
            }
            appendLine()
            appendLine("LO QUE EL PLUGIN ANALIZÓ EN SU DÍA (no decide nada)")
            appendLine("  ${Motor.loQueDeclara(currentSource)}")
            appendLine("  Este dato es del último análisis del plugin y puede estar viejo.")
            appendLine("  AURA elige HLS o TS con lo que mide aquí, no con esto.")
            appendLine()
            appendLine("RED Y BUFFER")
            appendLine("  Buffer:       ${Motor.segundos(p.totalBufferedDuration)} de ${Motor.BUFFER_DIRECTO_S} s (se vacía solo)")
            appendLine("  Velocidad:    ${Motor.bitrate(bandwidth?.bitrateEstimate ?: 0L)}")
            append("  Estado:       ")
            append(
                when (p.playbackState) {
                    Player.STATE_READY -> if (p.isPlaying) "reproduciendo" else "en pausa"
                    Player.STATE_BUFFERING -> "cargando"
                    Player.STATE_ENDED -> "terminado"
                    else -> "preparando"
                }
            )
        }
    }

    // ===================================================================== mando
    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        // Con el rótulo de diagnóstico: izquierda/derecha eligen botón, OK lo pulsa, Atrás sale
        rotulo.value?.let { r ->
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_UP -> botonDelRotulo.value = 0
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_DPAD_DOWN -> if (r.secundario != null) botonDelRotulo.value = 1
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER, KeyEvent.KEYCODE_BUTTON_A ->
                    if (botonDelRotulo.value == 1) r.alSecundario() else r.alPrincipal()
                KeyEvent.KEYCODE_BACK -> finish()
            }
            return true
        }
        // Con un aviso en pantalla el mando solo sirve para aceptarlo (OK o Atrás)
        if (cuadro.value != null) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER,
                KeyEvent.KEYCODE_BACK, KeyEvent.KEYCODE_BUTTON_A -> cierraCuadro()
            }
            return true
        }
        // Dentro de los botones: «Atrás» cierra el panel abierto o sale de los botones; una
        // flecha que llega hasta aquí es que no había más botones hacia ese lado
        if (conFoco) {
            when (keyCode) {
                KeyEvent.KEYCODE_BACK -> {
                    when {
                        ui.value.panel.isNotBlank() -> ui { copy(panel = "", pideFoco = pideFoco + 1) }
                        ui.value.listaVisible -> ui { copy(listaVisible = false) }
                        else -> ocultaMandos()
                    }
                    return true
                }
                in DIRECCIONES -> {
                    if (!ui.value.visible) entraEnMandos()
                    return true
                }
            }
        }
        val p = player ?: return super.onKeyDown(keyCode, event)
        // Cualquier tecla de moverse saca los mandos (y en directo, les da el foco)
        // Arriba y abajo zapean; cualquier otra tecla de moverse saca los mandos
        if (live && canales.size > 1 && (keyCode == KeyEvent.KEYCODE_DPAD_UP || keyCode == KeyEvent.KEYCODE_CHANNEL_UP)) {
            zapeaA(ui.value.actual - 1); return true
        }
        if (live && canales.size > 1 && (keyCode == KeyEvent.KEYCODE_DPAD_DOWN || keyCode == KeyEvent.KEYCODE_CHANNEL_DOWN)) {
            zapeaA(ui.value.actual + 1); return true
        }
        if (live && keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) {
            teclea('0' + (keyCode - KeyEvent.KEYCODE_0)); return true
        }
        // Con el botón de «Saltar intro / créditos» a la vista y los mandos escondidos, OK lo pulsa
        if (!live && !ui.value.visible && ui.value.saltar.isNotBlank() &&
            (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER)
        ) {
            saltaElTramo()
            return true
        }
        // Películas y series, con los mandos escondidos: izquierda y derecha mueven el cursor
        // de la película (arriba, abajo u OK sacan los mandos, como siempre)
        if (!live && !ui.value.visible && ui.value.panel.isBlank() &&
            (keyCode == KeyEvent.KEYCODE_DPAD_LEFT || keyCode == KeyEvent.KEYCODE_DPAD_RIGHT)
        ) {
            saltaConMando(if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT) 1 else -1, event?.repeatCount ?: 0)
            return true
        }
        // OK, menú y las flechas que no tienen otro uso entran en los botones del reproductor
        if (keyCode in DIRECCIONES) {
            entraEnMandos()
            return true
        }
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { p.playWhenReady = !p.playWhenReady; return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { saltaConMando(1, (event?.repeatCount ?: 0) + 11); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { saltaConMando(-1, event?.repeatCount ?: 0); return true }
            KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_YELLOW -> { muestraMandos(); abrePanel("datos"); return true }
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK, KeyEvent.KEYCODE_PROG_BLUE -> { muestraMandos(); abrePanel("audio"); return true }
            KeyEvent.KEYCODE_CAPTIONS -> { muestraMandos(); abrePanel("subs"); return true }
            KeyEvent.KEYCODE_PROG_GREEN -> { cambiaDeFormato(null, "a mano"); return true }
            KeyEvent.KEYCODE_PROG_RED -> { reconectar("a mano"); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    private var soltadoEnSegundoPlano = false

    override fun onStop() {
        super.onStop()
        val p = player ?: return
        if (live) {
            // En directo «pausa» deja la conexión del panel abierta y ocupada: se suelta del todo
            vigilante?.cancel()
            p.stop()
            soltadoEnSegundoPlano = true
        } else p.pause()
    }

    override fun onStart() {
        super.onStart()
        if (soltadoEnSegundoPlano) {
            soltadoEnSegundoPlano = false
            intentos.getOrNull(intento)?.let { poner(it); player?.playWhenReady = true }
            arrancaVigilante()
        }
    }

    override fun onDestroy() {
        progressJob?.cancel()
        vigilante?.cancel()
        Avisos.mandoDeReproduccion = null
        val p = player
        val ms = currentSource
        val id = itemId
        if (p != null && id != null && ms != null && inicioAvisado) {
            // En directo cuenta lo que se ha visto de verdad (la «posición» de un directo no dice nada)
            val pos = if (live) maxOf(SystemClock.elapsedRealtime() - vistoDesde, 3_000L) else p.currentPosition
            // informe final en segundo plano (no bloquea al cerrar)
            Thread { kotlinx.coroutines.runBlocking { api.reportStop(id, ms, pos) } }.start()
        }
        else if (live && !inicioAvisado) {
            // Se sale antes de que el canal diera imagen: no es que «no arranque»
            Thread { kotlinx.coroutines.runBlocking { api.dejoElCanal() } }.start()
        }
        p?.release()
        player = null
        super.onDestroy()
    }
}
