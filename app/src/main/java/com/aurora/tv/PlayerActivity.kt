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

        /** Teclas de moverse: con cualquiera de ellas salen los mandos. */
        private val DIRECCIONES = setOf(
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT,
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_MENU
        )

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
    private var primerFrameEn = 0L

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
    private lateinit var barra: LinearLayout
    private lateinit var estado: TextView
    private var ocultarJob: Job? = null
    private var relacion = 0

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
            // En directo mandan los botones de AURA, que van abajo; en películas se deja además
            // la barra de avance del reproductor para poder moverse por el vídeo.
            useController = !live
            setShowBuffering(PlayerView.SHOW_BUFFERING_ALWAYS)
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setShowSubtitleButton(true)
            // Al reconectar se queda la última imagen en vez de ponerse negro
            setKeepContentOnPlayerReset(true)
            keepScreenOn = true
            controllerShowTimeoutMs = 5000
            contentDescription = titulo
        }
        aviso = TextView(this).apply {
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(0xCC101010.toInt())
                setStroke(dp(1), 0x33FFFFFF)
            }
            setPadding(dp(14), dp(8), dp(14), dp(8))
            textSize = 13f
            visibility = View.GONE
        }
        // Arriba a la izquierda: el canal y lo que se está midiendo AHORA MISMO
        estado = TextView(this).apply {
            setTextColor(Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(16).toFloat()
                setColor(0xB3101010.toInt())
            }
            setPadding(dp(16), dp(10), dp(16), dp(10))
            textSize = 13f
            visibility = View.GONE
        }
        barra = barraDeMandos(p)

        val raiz = FrameLayout(this)
        raiz.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
        raiz.addView(estado, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.START
        ).apply { topMargin = dp(16); leftMargin = dp(16) })
        raiz.addView(aviso, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END
        ).apply { topMargin = dp(16); rightMargin = dp(16) })
        raiz.addView(barra, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        ).apply { bottomMargin = if (live) dp(24) else dp(96) })
        setContentView(raiz)

        if (live) {
            // Un toque en la imagen saca o quita los mandos
            view.setOnClickListener { if (barra.visibility == View.VISIBLE) ocultaMandos() else muestraMandos() }
            view.isClickable = true
        } else {
            // En películas los mandos de AURA acompañan a la barra del reproductor
            view.setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { visible ->
                if (visible == View.VISIBLE) muestraMandos(0) else ocultaMandos()
            })
        }
        muestraMandos()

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
                if (primerFrameEn == 0L) primerFrameEn = SystemClock.elapsedRealtime()
                aviso.visibility = View.GONE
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
                // 3) Ya no hay plan B: se avisa con el rótulo de AURA y se para
                p.stop()
                panelDeFallo(error)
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
        val hlsPrimero = Formatos.preferido(itemId) != "TS"
        intentos = if (live) Stream.intentos(url, hlsPrimero = hlsPrimero) else listOf(url)
        intento = 0
        poner(intentos.first())
        // No se espera a nada: el canal ya está arrancando y, en paralelo, se leen los primeros
        // bytes de su lista HLS. Si no cumple el estándar o recorta el audio, salto al TS ya.
        revisaHlsEnParalelo()
        if (!live && startMs > 0) p.seekTo(startMs)
        p.playWhenReady = true

        arrancaVigilante()
        escuchaLosAvisos()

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
                    AlertDialog.Builder(this@PlayerActivity)
                        .setTitle(a.titulo)
                        .setMessage(a.texto)
                        .setCancelable(false)
                        .setPositiveButton("Aceptar") { _, _ -> player?.playWhenReady = estaba }
                        .show()
                } else {
                    Avisos.cierra(a)
                    aviso.text = a.texto
                    aviso.visibility = View.VISIBLE
                    delay(a.segundos.coerceIn(4, 60) * 1000L)
                    if (aviso.text == a.texto) aviso.visibility = View.GONE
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
            val motivo = Hls.motivoParaIrseATs(r) ?: return@launch
            // Si sigue en HLS (no ha cambiado ya por otro motivo), se salta al TS en el acto
            if (Stream.formato(intentos.getOrNull(intento) ?: "") == "HLS") {
                cambiaDeFormato(null, motivo)
            }
        }
    }

    // ===================================================================== mandos de abajo
    /**
     * La barra de mandos de AURA: todo abajo, con icono y rótulo, y lo que cada botón hace a
     * la vista. Lo que se puede tocar del canal está aquí y no escondido en menús.
     */
    private fun barraDeMandos(p: ExoPlayer): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.HORIZONTAL
        gravity = Gravity.CENTER_VERTICAL
        visibility = View.GONE
        background = GradientDrawable().apply {
            cornerRadius = dp(26).toFloat()
            setColor(0xD9121212.toInt())
            setStroke(dp(1), 0x26FFFFFF)
        }
        setPadding(dp(10), dp(8), dp(10), dp(8))
        if (live) {
            addView(mando("⏯", "Pausa") { p.playWhenReady = !p.playWhenReady; muestraMandos() })
        } else {
            addView(mando("⏪", "−10 s") { p.seekTo((p.currentPosition - 10_000).coerceAtLeast(0)); muestraMandos() })
            addView(mando("⏯", "Pausa") { p.playWhenReady = !p.playWhenReady; muestraMandos() })
            addView(mando("⏩", "+30 s") { p.seekTo(p.currentPosition + 30_000); muestraMandos() })
        }
        addView(mando("🔊", "Audio") { dialogoPistas(C.TRACK_TYPE_AUDIO) })
        addView(mando("💬", "Subtítulos") { dialogoPistas(C.TRACK_TYPE_TEXT) })
        if (live) addView(mando("⇄", "Formato") { cambiaDeFormato(null, "a mano") || reconectarMismoFormato() })
        addView(mando("⤢", "Imagen") { cambiaRelacion() })
        if (live) addView(mando("↻", "Reconectar") { reconectar("a mano") })
        addView(mando("ℹ", "Datos") { dialogoInfo() })
    }

    /** Un botón de la barra: icono grande arriba y rótulo pequeño debajo. */
    private fun mando(icono: String, rotulo: String, onClick: () -> Unit): LinearLayout {
        val fondo = GradientDrawable().apply {
            cornerRadius = dp(18).toFloat()
            setColor(0x00000000)
        }
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            background = fondo
            setPadding(dp(14), dp(8), dp(14), dp(8))
            isFocusable = true
            isClickable = true
            addView(TextView(this@PlayerActivity).apply {
                text = icono
                setTextColor(Color.WHITE)
                textSize = 20f
                gravity = Gravity.CENTER
            })
            addView(TextView(this@PlayerActivity).apply {
                text = rotulo
                setTextColor(0xFFBBBBBB.toInt())
                textSize = 11f
                gravity = Gravity.CENTER
            })
            setOnFocusChangeListener { _, tiene ->
                fondo.setColor(if (tiene) 0xFF2B6CB0.toInt() else 0x00000000)
                if (tiene) muestraMandos()
            }
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(2); marginEnd = dp(2) }
        }
    }

    /** Saca los mandos y el rótulo de estado, y los esconde solos a los 6 segundos. */
    private fun muestraMandos(ocultarEn: Long = 6000) {
        barra.visibility = View.VISIBLE
        estado.visibility = View.VISIBLE
        actualizaEstado()
        ocultarJob?.cancel()
        if (ocultarEn <= 0) return
        ocultarJob = lifecycleScope.launch {
            delay(ocultarEn)
            ocultaMandos()
        }
    }

    private fun ocultaMandos() {
        ocultarJob?.cancel()
        barra.visibility = View.GONE
        estado.visibility = View.GONE
    }

    /** El rótulo de arriba: el canal y lo que se está midiendo en este momento. */
    private fun actualizaEstado() {
        if (estado.visibility != View.VISIBLE) return
        val p = player ?: return
        val url = intentos.getOrNull(intento) ?: ""
        val v = p.videoFormat
        val a = p.audioFormat
        val tecnico = listOfNotNull(
            Stream.formato(url).takeIf { live },
            Motor.resolucion(v).takeIf { it != "—" },
            Motor.nombreCodec(v).takeIf { it != "—" },
            Motor.nombreCodec(a).takeIf { it != "—" },
            Motor.canales(a?.channelCount ?: Format.NO_VALUE).takeIf { it != "—" }
        ).joinToString(" · ")
        estado.text = if (tecnico.isBlank()) titulo else "$titulo\n$tecnico"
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
        aviso.text = "Imagen: ${modos[relacion].second}"
        aviso.visibility = View.VISIBLE
        lifecycleScope.launch { delay(1500); aviso.visibility = View.GONE }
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
            aviso.text = "${Stream.formato(url)} · a mano"
            aviso.visibility = View.VISIBLE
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
    private fun poner(url: String) {
        val p = player ?: return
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

        // 1) Lo primero y lo más rápido: ¿lo que lleva el canal es de lo que NO va dentro de un
        //    HLS? (la lista está en Compatibilidad.kt). No se espera a ver si suena, porque hay
        //    casos —el MP2 es uno— en los que el descodificador arranca y aun así no sale nada.
        if (enHls) {
            val audio = grupos.firstOrNull()?.let { g ->
                (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it) }
                    ?: g.getTrackFormat(0)
            }
            val motivo = Compatibilidad.motivoParaPedirloEnTs(p.videoFormat, audio)
            if (motivo != null && cambiaDeFormato(null, motivo)) return
        }

        // 2) Y si además no hay ni una pista que este aparato pueda descodificar, se dice.
        val sePuede = grupos.any { g -> (0 until g.length).any { g.isTrackSupported(it) } }
        if (sePuede) return
        if (enHls && cambiaDeFormato(null, "el audio que declara el HLS no se puede descodificar")) return
        sinSonido()
    }

    /** Ya no quedan formatos y sigue sin sonido: se dice claramente qué audio lleva el canal. */
    private fun sinSonido() {
        if (avisoSinSonido) return
        avisoSinSonido = true
        val p = player ?: return
        val f = p.currentTracks.groups.firstOrNull { it.type == C.TRACK_TYPE_AUDIO }?.getTrackFormat(0)
        aviso.text = "Sin sonido: el canal emite en ${Motor.nombreCodec(f)} y este aparato no lo descodifica"
        aviso.visibility = View.VISIBLE
    }

    /**
     * El sonido NO está saliendo aunque la imagen sí va: se mira el contador del descodificador
     * de audio, que es la prueba de verdad de que entra sonido. Si en segundo y medio desde la
     * primera imagen no ha entrado ni una trama, el audio de este formato no sirve.
     */
    private fun elSonidoNoArranca(ahora: Long): Boolean {
        if (!hayImagen || primerFrameEn == 0L) return false
        if (ahora - primerFrameEn < 1_500) return false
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

                // Arranque: si en 2,5 s no hay imagen, al otro formato sin esperar más
                if (!hayImagen && intentoDesde > 0) {
                    val enHls = Stream.formato(intentos.getOrNull(intento) ?: "") == "HLS"
                    // El HLS tiene 1,2 s para dar imagen; si no, al TS en el acto
                    if (enHls && ahora - intentoDesde > 1_200 && cambiaDeFormato(null, "no arrancaba")) continue
                    // En TS no se cambia de formato (es el bueno): se reconecta
                    if (!enHls && ahora - intentoDesde > 8_000) { reconectar("no arranca"); continue }
                }

                // Hay imagen pero no entra sonido: en HLS se salta al TS; en TS se dice por qué
                if (!avisoSinSonido && elSonidoNoArranca(ahora)) {
                    val enHls = Stream.formato(intentos.getOrNull(intento) ?: "") == "HLS"
                    if (enHls && cambiaDeFormato(null, "el HLS no da sonido")) continue
                    sinSonido()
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

    /**
     * El rótulo de AURA cuando ya no hay nada que hacer, con la misma cara que el de la ficha:
     * franja de la marca, la etiqueta roja, el motivo en cristiano y qué se puede hacer.
     *
     * Y una cosa importante que dice siempre: NO se le pide al servidor que lo convierta. Esa es
     * la decisión de fondo de AURA y por eso se avisa en vez de bajar la calidad por detrás.
     */
    private fun panelDeFallo(error: PlaybackException) {
        val incompatible = when (error.errorCode) {
            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
            PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED -> true
            else -> false
        }
        val p = player
        val detalle = listOfNotNull(
            p?.videoFormat?.let { "Vídeo: ${Motor.nombreCodec(it)} · ${Motor.resolucion(it)}" },
            p?.audioFormat?.let { "Audio: ${Motor.nombreCodec(it)} · ${Motor.canales(it.channelCount)}" },
            "Se estaba pidiendo en ${Stream.formato(intentos.getOrNull(intento) ?: "")}"
                .takeIf { live && intentos.isNotEmpty() }
        )

        val raiz = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xF2101010.toInt())
            setPadding(dp(26), dp(26), dp(26), dp(22))
        }
        // Franja de la marca
        raiz.addView(View(this).apply {
            setBackgroundColor(0xFF00A4DC.toInt())
            layoutParams = LinearLayout.LayoutParams(dp(60), dp(5)).apply { bottomMargin = dp(16) }
        })
        raiz.addView(TextView(this).apply {
            text = if (incompatible) "NO COMPATIBLE EN ESTE APARATO" else "REPRODUCCIÓN DETENIDA"
            setTextColor(0xFFE74C3C.toInt())
            textSize = 12f
            letterSpacing = 0.18f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        })
        raiz.addView(TextView(this).apply {
            text = mensaje(error)
            setTextColor(Color.WHITE)
            textSize = 19f
            setTypeface(typeface, android.graphics.Typeface.BOLD)
            setPadding(0, dp(10), 0, 0)
        })
        raiz.addView(TextView(this).apply {
            text = titulo
            setTextColor(0xFF9A9A9A.toInt())
            textSize = 14f
            setPadding(0, dp(4), 0, 0)
        })
        if (detalle.isNotEmpty()) raiz.addView(TextView(this).apply {
            text = detalle.joinToString("\n") { "✕  $it" }
            setTextColor(0xFFEEEEEE.toInt())
            textSize = 13f
            background = GradientDrawable().apply {
                cornerRadius = dp(14).toFloat()
                setColor(0xFF1A1A1A.toInt())
            }
            setPadding(dp(14), dp(12), dp(14), dp(12))
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(14) }
        })
        raiz.addView(TextView(this).apply {
            text = "AURA reproduce siempre tal cual, sin pedirle al servidor que lo convierta: así la " +
                "imagen llega intacta y el servidor se queda libre. Por eso se avisa en vez de bajar la calidad."
            setTextColor(0xFF9A9A9A.toInt())
            textSize = 13f
            setPadding(0, dp(14), 0, 0)
        })

        AlertDialog.Builder(this, android.R.style.Theme_DeviceDefault_Dialog_Alert)
            .setView(raiz)
            .setPositiveButton("Entendido") { _, _ -> finish() }
            .setOnCancelListener { finish() }
            .show()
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
        val p = player ?: return super.onKeyDown(keyCode, event)
        // Cualquier tecla de moverse saca los mandos (y en directo, les da el foco)
        if (keyCode in DIRECCIONES && barra.visibility != View.VISIBLE) {
            muestraMandos()
            if (live) barra.getChildAt(0)?.requestFocus()
            return true
        }
        when (keyCode) {
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> { p.playWhenReady = !p.playWhenReady; return true }
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> { p.seekTo(p.currentPosition + 30_000); return true }
            KeyEvent.KEYCODE_MEDIA_REWIND -> { p.seekTo((p.currentPosition - 10_000).coerceAtLeast(0)); return true }
            KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_PROG_YELLOW -> { dialogoInfo(); return true }
            KeyEvent.KEYCODE_MEDIA_AUDIO_TRACK, KeyEvent.KEYCODE_PROG_BLUE -> { dialogoPistas(C.TRACK_TYPE_AUDIO); return true }
            KeyEvent.KEYCODE_CAPTIONS -> { dialogoPistas(C.TRACK_TYPE_TEXT); return true }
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
        Avisos.mandoDeReproduccion = null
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
