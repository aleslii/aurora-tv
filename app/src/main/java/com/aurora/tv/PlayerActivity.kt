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
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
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

        /** Fuente activa de Jellyfin (para informar del progreso y saber qué declara el panel). */
        var currentSource: MediaSource? = null

        fun start(ctx: Context, url: String, title: String, itemId: String?, live: Boolean, startMs: Long = 0L) {
            ctx.startActivity(Intent(ctx, PlayerActivity::class.java)
                .putExtra(EXTRA_URL, url).putExtra(EXTRA_TITLE, title)
                .putExtra(EXTRA_ITEM, itemId).putExtra(EXTRA_LIVE, live).putExtra(EXTRA_START, startMs))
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
    private var yaMirePistas = false

    // ---- datos para el panel de información
    private var decVideo: String? = null
    private var decAudio: String? = null
    private var perdidos = 0
    private var infoAbierta: AlertDialog? = null
    private lateinit var botones: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        api = JellyfinApi(Prefs(this))
        val url = intent.getStringExtra(EXTRA_URL) ?: return finish()
        titulo = intent.getStringExtra(EXTRA_TITLE) ?: ""
        live = intent.getBooleanExtra(EXTRA_LIVE, false)
        val startMs = intent.getLongExtra(EXTRA_START, 0L)
        itemId = intent.getStringExtra(EXTRA_ITEM)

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
            .setLoadControl(Motor.loadControl(live))
            .setMediaSourceFactory(Motor.fabricaDeFuentes(live))
            .setBandwidthMeter(medidor)
            .build()
        player = p

        view = PlayerView(this).apply {
            this.player = p
            useController = true
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShowSubtitleButton(true)
            // Al reconectar se queda la última imagen en vez de ponerse negro
            setKeepContentOnPlayerReset(true)
            keepScreenOn = true
            controllerShowTimeoutMs = 4000
            contentDescription = titulo
        }
        aviso = TextView(this).apply {
            setTextColor(Color.WHITE)
            setBackgroundColor(0xAA000000.toInt())
            setPadding(24, 14, 24, 14)
            textSize = 14f
            visibility = View.GONE
        }
        // Mandos propios: salen y se van con los controles del reproductor, no se quedan pegados
        botones = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
            if (!live) {
                addView(boton("− 10 s") { p.seekTo((p.currentPosition - 10_000).coerceAtLeast(0)) })
                addView(boton("+ 30 s") { p.seekTo(p.currentPosition + 30_000) })
            }
            addView(boton("Audio") { dialogoPistas() })
            addView(boton("Información") { dialogoInfo() })
        }
        setContentView(FrameLayout(this).apply {
            addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            addView(botones, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END
            ).apply { topMargin = 28; rightMargin = 28 })
            addView(aviso, FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START
            ).apply { topMargin = 28; leftMargin = 28 })
        })

        view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visible ->
            botones.visibility = if (visible == View.VISIBLE) View.VISIBLE else View.GONE
        })

        p.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    aviso.visibility = View.GONE
                    reproduciendoDesde = SystemClock.elapsedRealtime()
                    intentos.getOrNull(intento)?.let { Formatos.recuerda(itemId, it) }
                }
            }

            override fun onRenderedFirstFrame() {
                hayImagen = true
                aviso.visibility = View.GONE
            }

            /** En cuanto se sabe lo que trae de verdad el flujo se decide si merece la pena el TS. */
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) {
                if (!yaMirePistas) compruebaSiFaltaAudio()
            }

            override fun onPlayerError(error: PlaybackException) {
                // 0) «Te has quedado atrás del directo»: no es un fallo de verdad. Pasa cuando el
                //    canal se adelanta mientras el aparato iba cargando. Se salta al directo y ya.
                if (error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW) {
                    aviso.text = "Volviendo al directo…"
                    aviso.visibility = View.VISIBLE
                    p.seekToDefaultPosition()
                    p.prepare()
                    p.playWhenReady = true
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
                p.stop()
                AlertDialog.Builder(this@PlayerActivity)
                    .setTitle("Reproducción detenida")
                    .setMessage(mensaje(error))
                    .setPositiveButton("Aceptar") { _, _ -> finish() }
                    .setOnCancelListener { finish() }
                    .show()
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
        })

        // Con qué se empieza. La información de códecs del panel decide: si declara un audio que
        // su lista HLS no puede llevar, se va directo al TS y no se pierde ni un segundo.
        val hlsPrimero = when {
            Formatos.preferido(itemId) == "TS" -> false
            Formatos.preferido(itemId) == "HLS" -> true
            else -> !Motor.hlsSeQuedaCorto(currentSource)
        }
        intentos = if (live) Stream.intentos(url, hlsPrimero = hlsPrimero) else listOf(url)
        intento = 0
        poner(intentos.first())
        // No se espera a nada: el canal ya está arrancando y, en paralelo, se leen los primeros
        // bytes de su lista HLS. Si no cumple el estándar o recorta el audio, salto al TS ya.
        revisaHlsEnParalelo()
        if (!live && startMs > 0) p.seekTo(startMs)
        p.playWhenReady = true

        arrancaVigilante()

        val ms = currentSource
        val id = itemId
        if (id != null && ms != null) {
            lifecycleScope.launch { api.reportStart(id, ms) }
            progressJob = lifecycleScope.launch {
                while (true) {
                    delay(10_000)
                    val pl = player ?: break
                    api.reportProgress(id, ms, pl.currentPosition, !pl.isPlaying)
                }
            }
        }
    }

    /** Revisión del .m3u8 mientras ya se está reproduciendo: decide en unos 200 ms. */
    private fun revisaHlsEnParalelo() {
        if (!live || intentos.size < 2) return
        val url = intentos.getOrNull(intento) ?: return
        if (Stream.formato(url) != "HLS") return
        lifecycleScope.launch {
            val r = Hls.revisa(url)
            val motivo = Hls.motivoParaIrseATs(r, currentSource) ?: return@launch
            // Si sigue en HLS (no ha cambiado ya por otro motivo), se salta al TS en el acto
            if (Stream.formato(intentos.getOrNull(intento) ?: "") == "HLS") {
                cambiaDeFormato(null, motivo)
            }
        }
    }

    /** Botón redondeado y traslúcido, al estilo de la app. */
    private fun boton(texto: String, onClick: () -> Unit) = Button(this).apply {
        text = texto
        isAllCaps = false
        setTextColor(Color.WHITE)
        textSize = 14f
        setPadding(36, 18, 36, 18)
        background = GradientDrawable().apply {
            cornerRadius = 100f
            setColor(0xB3202020.toInt())
            setStroke(2, 0x33FFFFFF)
        }
        stateListAnimator = null
        isFocusable = true
        setOnFocusChangeListener { v, tiene ->
            (v.background as? GradientDrawable)?.setColor(if (tiene) 0xE63A3A3A.toInt() else 0xB3202020.toInt())
        }
        (layoutParams as? LinearLayout.LayoutParams ?: LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
        )).let { lp -> lp.marginStart = 12; layoutParams = lp }
        setOnClickListener { onClick() }
    }

    /**
     * Pone a reproducir una de las formas del canal. Antes se vacía el buffer de lo anterior
     * (`stop` + `clearMediaItems`): la memoria se devuelve al sistema en el momento y no se
     * va acumulando al zapear ni al cambiar de formato.
     */
    private fun poner(url: String) {
        val p = player ?: return
        hayImagen = false
        yaMirePistas = false
        intentoDesde = SystemClock.elapsedRealtime()
        p.stop()
        p.clearMediaItems()
        p.setMediaItem(Motor.item(url, live))
        p.prepare()
    }

    // ===================================================================== cambio rápido HLS -> TS
    /**
     * Ya hay pistas: se compara lo que está llegando con lo que el panel dice que tiene el canal.
     * Si el HLS está dando una sola pista estéreo y el canal trae más audios o un audio mejor,
     * se pasa al TS en el momento, sin esperar a que falle nada.
     */
    private fun compruebaSiFaltaAudio() {
        val p = player ?: return
        if (!live) return
        val url = intentos.getOrNull(intento) ?: return
        if (Stream.formato(url) != "HLS") return
        val audios = p.currentTracks.groups.count { it.type == C.TRACK_TYPE_AUDIO }
        if (audios == 0) return
        yaMirePistas = true
        val llega = p.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }?.getTrackFormat(0)
        if (Motor.hlsPierdeAudio(currentSource, audios, llega)) {
            cambiaDeFormato(null, "el HLS no trae el audio del canal")
        }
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

                // Arranque: si en 2,5 s no hay imagen, al otro formato sin esperar más
                if (!hayImagen && intentoDesde > 0) {
                    val enHls = Stream.formato(intentos.getOrNull(intento) ?: "") == "HLS"
                    // El HLS tiene 1,2 s para dar imagen; si no, al TS en el acto
                    if (enHls && ahora - intentoDesde > 1_200 && cambiaDeFormato(null, "no arrancaba")) continue
                    // En TS no se cambia de formato (es el bueno): se reconecta
                    if (!enHls && ahora - intentoDesde > 8_000) { reconectar("no arranca"); continue }
                }

                when {
                    // El panel ha cerrado la emisión: para ExoPlayer es el final del vídeo
                    p.playbackState == Player.STATE_ENDED -> reconectar("se cortó la emisión")

                    // Lleva demasiado tiempo esperando datos y el buffer está vacío
                    p.playbackState == Player.STATE_BUFFERING && p.totalBufferedDuration < 400 -> {
                        if (bufferandoDesde == 0L) bufferandoDesde = ahora
                        else if (ahora - bufferandoDesde > 4_000) reconectar("sin datos del canal")
                    }

                    p.isPlaying -> {
                        bufferandoDesde = 0L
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

    /** Reconecta el canal sin salir de la pantalla. A los tres intentos prueba el otro formato. */
    private fun reconectar(motivo: String) {
        val p = player ?: return
        reconexiones++
        bufferandoDesde = 0L
        quietoDesde = 0L
        ultimaPos = -1L
        reproduciendoDesde = 0L

        if (reconexiones % 3 == 0 && intentos.size > 1) {
            intento = (intento + 1) % intentos.size
            cambiosDeFormato++
        }
        val url = intentos.getOrElse(intento) { intentos.first() }
        val espera = min(1000L shl min(reconexiones - 1, 2), 4000L)
        aviso.text = "Reconectando · $motivo · ${Stream.formato(url)}"
        aviso.visibility = View.VISIBLE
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
        aviso.text = "${Stream.formato(siguiente)} · $motivo"
        aviso.visibility = View.VISIBLE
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
    }

    // ===================================================================== pistas
    /** Menú de audios y subtítulos del propio flujo (en TS salen todos los del canal). */
    private fun dialogoPistas() {
        val p = player ?: return
        val etiquetas = ArrayList<String>()
        val acciones = ArrayList<() -> Unit>()

        fun anade(tipo: Int, titulo: String) {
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
        if (p.currentTracks.groups.any { it.type == C.TRACK_TYPE_TEXT }) {
            etiquetas.add("○  Sin subtítulos")
            acciones.add {
                p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                    .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            }
        }
        if (etiquetas.isEmpty()) {
            AlertDialog.Builder(this).setTitle("Pistas")
                .setMessage("Este canal solo está dando una pista de audio.")
                .setPositiveButton("Aceptar", null)
                .setNeutralButton("Pedirlo en TS") { _, _ -> cambiaDeFormato(null, "a mano") }
                .show()
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Pistas de audio y subtítulos")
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
            appendLine()
            appendLine("LO QUE EL PLUGIN TIENE ANALIZADO")
            appendLine("  ${Motor.loQueDeclara(currentSource)}")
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
        val p = player ?: return super.onKeyDown(keyCode, event)
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { p.playWhenReady = !p.playWhenReady; return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { p.seekTo(p.currentPosition + 30_000); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { p.seekTo((p.currentPosition - 10_000).coerceAtLeast(0)); return true }
            KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_YELLOW -> { dialogoInfo(); return true }
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK, KeyEvent.KEYCODE_PROG_BLUE -> { dialogoPistas(); return true }
            KeyEvent.KEYCODE_PROG_GREEN -> { cambiaDeFormato(null, "a mano"); return true }
            KeyEvent.KEYCODE_PROG_RED -> { reconectar("a mano"); return true }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onStop() {
        super.onStop()
        player?.pause()
    }

    override fun onDestroy() {
        progressJob?.cancel()
        vigilante?.cancel()
        val p = player
        val ms = currentSource
        val id = itemId
        if (p != null && id != null && ms != null) {
            val pos = p.currentPosition
            // informe final en segundo plano (no bloquea al cerrar)
            Thread { kotlinx.coroutines.runBlocking { api.reportStop(id, ms, pos) } }.start()
        }
        p?.release()
        player = null
        super.onDestroy()
    }
}
