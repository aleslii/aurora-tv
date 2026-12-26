package com.aurora.tv

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.LoadControl
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultAllocator
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorOutput
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.TrackOutput
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import kotlin.math.min

/**
 * Motor de reproducción de AURA. Aquí está todo lo que evita cortes en los canales.
 *
 * Lo que hace y por qué:
 *
 * 1. DECODIFICADORES FFMPEG DENTRO DEL REPRODUCTOR. Es lo que hace IPTV Smarters: si el
 *    aparato no sabe descodificar un audio (AC3, E-AC3, DTS, TrueHD, MP2…) lo descodifica
 *    FFmpeg en el propio aparato. Así ningún canal se queda muerto ni sin sonido, y al
 *    servidor NUNCA se le pide convertir nada.
 * 2. BUFFER GRANDE DE DIRECTO (60 s) con el tope de bytes en 64 MB y
 *    «prioritizeTimeOverSizeThresholds» puesto: sin eso, con canales de mucho bitrate el
 *    reproductor para de cargar al llegar al tope de bytes aunque tenga poco tiempo de vídeo
 *    guardado, y se queda a tirones y acaba cortando.
 * 3. REINTENTOS SIN LÍMITE en directo (1 s, 2 s, 4 s…): un corte de red del panel se arregla
 *    solo, por dentro, sin parar la imagen ni avisar.
 * 4. TS TOLERANTE: se arranca también en fotogramas que no son IDR y se buscan las marcas de
 *    tiempo más adentro del flujo. Canales que tardaban o no arrancaban, arrancan.
 * 5. DTS: el descodificador del aparato muchas veces acepta el DTS y devuelve silencio. Se le
 *    quita y lo hace FFmpeg. (El paso directo a la barra o al receptor no se toca.)
 */
@UnstableApi
object Motor {

    /** Tope de memoria del buffer (48 MB): por encima de eso no crece. */
    private const val TOPE_BYTES = 48 * 1024 * 1024

    /** Segundos de emisión que se guardan por delante en directo. */
    const val BUFFER_DIRECTO_S = 45

    /**
     * El buffer se va borrando solo: `DefaultAllocator(true, …)` devuelve la memoria al sistema
     * en cuanto se suelta, y en directo NO se guarda nada de lo ya visto (buffer de atrás a 0),
     * así que lo reproducido se libera al momento y la memoria se queda plana. Al cambiar de
     * canal o de formato se vacía entero (ver `poner` en PlayerActivity).
     */
    /**
     * Tope de memoria según el aparato: un Fire TV Stick o un móvil justo de RAM no puede
     * guardar lo mismo que una tablet con 8 GB, y pasarse acaba en cierre por falta de memoria.
     */
    private fun topeSegunAparato(ctx: Context?): Int {
        if (ctx == null) return TOPE_BYTES
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as? android.app.ActivityManager
            ?: return TOPE_BYTES
        return when {
            am.isLowRamDevice || am.memoryClass < 192 -> 32 * 1024 * 1024
            am.memoryClass >= 384 -> 80 * 1024 * 1024
            else -> TOPE_BYTES
        }
    }

    fun loadControl(live: Boolean, ctx: Context? = null): LoadControl = DefaultLoadControl.Builder()
        .setAllocator(DefaultAllocator(/* trimOnReset = */ true, 64 * 1024))
        .setBufferDurationsMs(
            /* minBufferMs = */ if (live) 15_000 else 15_000,
            /* maxBufferMs = */ if (live) BUFFER_DIRECTO_S * 1000 else 120_000,
            /* bufferForPlaybackMs = */ if (live) 1_200 else 2_500,
            /* bufferForPlaybackAfterRebufferMs = */ if (live) 3_000 else 5_000
        )
        .setTargetBufferBytes(topeSegunAparato(ctx))
        // Clave contra los tirones: el tiempo manda sobre el tope de bytes
        .setPrioritizeTimeOverSizeThresholds(true)
        // En directo no se guarda nada de lo ya visto: se borra al instante
        .setBackBuffer(0, false)
        .build()

    // ---------------------------------------------------------------- diagnóstico de red
    /** Bytes que van llegando por la red (de lo que se esté reproduciendo). */
    val bytesRecibidos = java.util.concurrent.atomic.AtomicLong(0)

    /** El último fallo al cargar (p. ej. «HTTP 403»). Los reintentos lo tapan: aquí queda apuntado. */
    @Volatile
    var ultimoFalloDeCarga = ""

    private val contadorDeRed = object : androidx.media3.datasource.TransferListener {
        override fun onTransferInitializing(s: androidx.media3.datasource.DataSource, d: androidx.media3.datasource.DataSpec, red: Boolean) {}
        override fun onTransferStart(s: androidx.media3.datasource.DataSource, d: androidx.media3.datasource.DataSpec, red: Boolean) {}
        override fun onBytesTransferred(s: androidx.media3.datasource.DataSource, d: androidx.media3.datasource.DataSpec, red: Boolean, n: Int) {
            if (red) bytesRecibidos.addAndGet(n.toLong())
        }
        override fun onTransferEnd(s: androidx.media3.datasource.DataSource, d: androidx.media3.datasource.DataSpec, red: Boolean) {}
    }

    private fun describe(e: Throwable?): String = when (e) {
        null -> ""
        is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException -> "HTTP ${e.responseCode}"
        is androidx.media3.datasource.HttpDataSource.InvalidContentTypeException -> "tipo de contenido no válido"
        is java.net.SocketTimeoutException -> "tiempo de espera agotado"
        is java.net.UnknownHostException -> "no se encuentra el servidor"
        else -> (e.cause?.takeIf { it !== e }?.let { describe(it) }?.ifBlank { null }) ?: e.javaClass.simpleName
    }

    /** « (HTTP 403)» o nada: para añadirlo a los rótulos de reconexión. */
    fun falloEntreParentesis(): String = ultimoFalloDeCarga.let { if (it.isBlank()) "" else " ($it)" }

    fun http() = DefaultHttpDataSource.Factory()
        .setTransferListener(contadorDeRed)
        .setUserAgent("AURA/${BuildConfig.VERSION_NAME}")
        .setAllowCrossProtocolRedirects(true)
        .setKeepPostFor302Redirects(true)
        .setConnectTimeoutMs(12_000)
        .setReadTimeoutMs(25_000)

    /** En directo no se tira la toalla nunca: se reintenta con 1 s, 2 s y 4 s de espera. */
    fun politicaDeFallos(live: Boolean): LoadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy() {
        override fun getMinimumLoadableRetryCount(dataType: Int): Int = if (live) Int.MAX_VALUE else 6
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            // Se apunta el fallo: como en directo se reintenta sin fin, si no nadie lo vería
            ultimoFalloDeCarga = describe(info.exception)
            return if (!live) super.getRetryDelayMsFor(info)
            else min(1000L shl min(info.errorCount - 1, 2), 4000L)
        }
    }

    private fun extractoresBase() = DefaultExtractorsFactory()
        // OJO: aquí NO va FLAG_DETECT_ACCESS_UNITS. Con él, los canales 1080 entrelazados
        // (casi todos los «HD 1080P» de Movistar) llegaban al descodificador partidos por
        // campos: en TS se quedaban en negro con los datos llegando, mientras que en HLS
        // (donde esa marca no actúa) se veían. Los canales de TV llevan sus delimitadores
        // de imagen (AUD), que es lo que usa el reproductor por defecto.
        .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES)
        .setTsExtractorTimestampSearchBytes(1_500 * 188)

    /**
     * Se ha visto llegar audio MPEG de capa I o II en lo que se está reproduciendo ahora.
     * Lo mira el selector de descodificadores para apartar el del aparato (ver abajo).
     */
    @Volatile
    var hayMpegCapa2 = false
        private set

    /** Se llama al cambiar de canal o de formato: cada emisión empieza de cero. */
    fun olvidaMp2() {
        hayMpegCapa2 = false
    }

    // ---------------------------------------------------------------- audio MP2 (muchos canales)
    /*
     * MUCHOS canales de TDT y de IPTV llevan el audio en MPEG capa II (MP2). Android no trae
     * descodificador para «audio/mpeg-L2» y el FFmpeg de Jellyfin tampoco: su compilación solo
     * incluye «mp3». Resultado: el canal se VE pero no se OYE, ni en HLS ni en TS.
     *
     * Ahora bien, el descodificador mp3 de FFmpeg descodifica MP2 exactamente igual (es el
     * mismo descodificador de audio MPEG; lo único que cambia es la capa, que va escrita en la
     * cabecera de cada trama). Comprobado: la salida es idéntica byte a byte a la del
     * descodificador mp2. Así que a las pistas en capa I o II se les cambia la etiqueta a
     * «audio/mpeg» y FFmpeg las saca sin problema.
     */
    /**
     * ¿El FFmpeg que lleva la app sabe MP2 por su cuenta? Si lo sabe, no hay que reetiquetar
     * nada y se deja la pista tal cual (mejor, porque así usa el descodificador exacto).
     * Si no lo sabe, se le pasa como «audio/mpeg» y lo saca con el de MP3, que es el mismo.
     */
    val ffmpegSabeMp2: Boolean by lazy {
        runCatching {
            androidx.media3.decoder.ffmpeg.FfmpegLibrary.supportsFormat(MimeTypes.AUDIO_MPEG_L2)
        }.getOrDefault(false)
    }

    private class PistaQueArreglaMp2(private val real: TrackOutput) : TrackOutput by real {
        override fun format(format: Format) {
            val m = format.sampleMimeType
            if (m == MimeTypes.AUDIO_MPEG_L1 || m == MimeTypes.AUDIO_MPEG_L2) {
                hayMpegCapa2 = true
                if (ffmpegSabeMp2) {
                    real.format(format)
                } else {
                    real.format(format.buildUpon().setSampleMimeType(MimeTypes.AUDIO_MPEG).build())
                }
            } else {
                real.format(format)
            }
        }
    }

    private class SalidaQueArreglaMp2(private val real: ExtractorOutput) : ExtractorOutput {
        override fun track(id: Int, type: Int): TrackOutput =
            if (type == C.TRACK_TYPE_AUDIO) PistaQueArreglaMp2(real.track(id, type)) else real.track(id, type)

        override fun endTracks() = real.endTracks()
        override fun seekMap(seekMap: SeekMap) = real.seekMap(seekMap)
    }

    private class ExtractorQueArreglaMp2(private val real: Extractor) : Extractor by real {
        override fun init(output: ExtractorOutput) = real.init(SalidaQueArreglaMp2(output))
    }

    private fun extractores() = ExtractorsFactory {
        extractoresBase().createExtractors().map { ExtractorQueArreglaMp2(it) }.toTypedArray()
    }

    fun fabricaDeFuentes(live: Boolean) = DefaultMediaSourceFactory(http(), extractores())
        .setLoadErrorHandlingPolicy(politicaDeFallos(live))

    /**
     * El descodificador DTS de muchos aparatos acepta el flujo y saca silencio. Se aparta para
     * que lo coja FFmpeg; el paso directo (passthrough) a la barra de sonido no usa esta lista.
     */
    private val seleccionDeCodecs = MediaCodecSelector { mime, secure, tunneling ->
        when {
            mime.startsWith("audio/vnd.dts") -> emptyList()
            // Si lo que llega es MP2 disfrazado de «audio/mpeg» (ver arriba), el
            // descodificador MP3 del aparato lo rechaza o saca ruido: que lo coja FFmpeg.
            mime == MimeTypes.AUDIO_MPEG && hayMpegCapa2 -> emptyList()
            else -> MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
        }
    }

    /** Hardware primero y FFmpeg de reserva para lo que el aparato no sepa descodificar. */
    /**
     * Refuerzo del sonido 5.1 (Ajustes). El sonido multicanal de las películas va grabado más
     * bajo que la tele normal (deja margen para las explosiones) y, si el aparato lo mezcla a
     * estéreo, aún baja más. Aquí se le sube el volumen con el «LoudnessEnhancer» de Android,
     * que lleva su propio limitador para no distorsionar. Solo actúa con más de 2 canales, salvo que
     * en Ajustes se pida también para el estéreo (teles con el volumen muy bajo).
     */
    fun enganchaRefuerzo(ctx: Context, p: androidx.media3.exoplayer.ExoPlayer) {
        val prefs = Prefs(ctx)
        val nivel = prefs.refuerzoDeSonido
        if (nivel <= 0) return
        val tambienEstereo = prefs.refuerzoEnEstereo
        val milibelios = when (nivel) { 1 -> 400; 2 -> 700; 3 -> 1000; else -> 1400 }
        var efecto: android.media.audiofx.LoudnessEnhancer? = null
        fun aplica() {
            runCatching {
                val canales = p.audioFormat?.channelCount ?: 0
                if (canales <= 2 && !tambienEstereo) { efecto?.enabled = false; return@runCatching }
                val sesion = p.audioSessionId
                if (sesion == androidx.media3.common.C.AUDIO_SESSION_ID_UNSET) return@runCatching
                val e = efecto ?: android.media.audiofx.LoudnessEnhancer(sesion).also { efecto = it }
                e.setTargetGain(milibelios)
                e.enabled = true
            }
        }
        p.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onAudioInputFormatChanged(
                t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, format: androidx.media3.common.Format,
                r: androidx.media3.exoplayer.DecoderReuseEvaluation?
            ) = aplica()
            override fun onAudioSessionIdChanged(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, id: Int) {
                runCatching { efecto?.release() }; efecto = null
                aplica()
            }
            override fun onPlayerReleased(t: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime) {
                runCatching { efecto?.release() }; efecto = null
            }
        })
    }

    fun renderizadores(ctx: Context): DefaultRenderersFactory =
        if (audioSeguro(ctx)) SinPasoDirecto(ctx)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_PREFER)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector(seleccionDeCodecs)
        else DefaultRenderersFactory(ctx)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
            .setEnableDecoderFallback(true)
            .setMediaCodecSelector(seleccionDeCodecs)

    /*
     * «Sonido seguro». Una tele o un Google TV pueden decir por HDMI que aceptan el sonido tal cual
     * (Dolby, DTS…) y luego fallar al abrirlo: sale un error de sonido y la película no arranca.
     * Cuando pasa, AURA lo apunta para ESTE aparato y desde entonces descodifica ella el sonido
     * (con FFmpeg) y lo manda ya descodificado, que eso lo acepta cualquier aparato.
     */
    fun audioSeguro(ctx: Context) =
        ctx.getSharedPreferences("aura_audio", Context.MODE_PRIVATE).getBoolean("seguro", false)

    fun ponAudioSeguro(ctx: Context, si: Boolean) =
        ctx.getSharedPreferences("aura_audio", Context.MODE_PRIVATE).edit().putBoolean("seguro", si).apply()

    /** ¿El fallo es del sonido (abrir la salida, escribir en ella o descodificarlo)? */
    fun esDeSonido(error: androidx.media3.common.PlaybackException): Boolean {
        when (error.errorCode) {
            androidx.media3.common.PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED,
            androidx.media3.common.PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED,
            androidx.media3.common.PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_INIT_FAILED,
            androidx.media3.common.PlaybackException.ERROR_CODE_AUDIO_TRACK_OFFLOAD_WRITE_FAILED -> return true
        }
        val e = error as? androidx.media3.exoplayer.ExoPlaybackException ?: return false
        return e.type == androidx.media3.exoplayer.ExoPlaybackException.TYPE_RENDERER &&
            e.rendererFormat?.sampleMimeType?.startsWith("audio/") == true
    }

    /** Qué sonido dice el aparato (por HDMI o su altavoz) que acepta tal cual, sin descodificar. */
    @Suppress("DEPRECATION")
    fun sonidoQueAdmite(ctx: Context): String = runCatching {
        val c = androidx.media3.exoplayer.audio.AudioCapabilities.getCapabilities(ctx)
        val admite = listOf(
            C.ENCODING_AC3 to "Dolby Digital", C.ENCODING_E_AC3 to "Dolby Digital+",
            C.ENCODING_DTS to "DTS", C.ENCODING_DOLBY_TRUEHD to "TrueHD"
        ).filter { c.supportsEncoding(it.first) }.map { it.second }
        if (admite.isEmpty()) "Solo sonido sin comprimir" else "Dice admitir " + admite.joinToString(", ")
    }.getOrDefault("Sonido sin comprimir")

    /** El lado corto del panel en su mejor modo: 2160 en una tele 4K, 1080 en una Full HD. */
    fun altoDelPanel(ctx: Context): Int = runCatching {
        @Suppress("DEPRECATION")
        val d = (ctx.getSystemService(Context.WINDOW_SERVICE) as android.view.WindowManager).defaultDisplay
        d.supportedModes.maxOf { min(it.physicalWidth, it.physicalHeight) }
    }.getOrDefault(0)

    /** Qué falló exactamente, para enseñarlo: «ERROR_… · audio/eac3 · 6 canales». */
    fun detalleDelFallo(error: androidx.media3.common.PlaybackException): String {
        val f = (error as? androidx.media3.exoplayer.ExoPlaybackException)
            ?.takeIf { it.type == androidx.media3.exoplayer.ExoPlaybackException.TYPE_RENDERER }?.rendererFormat
        return listOfNotNull(
            error.errorCodeName,
            f?.sampleMimeType,
            f?.channelCount?.takeIf { it > 0 }?.let { "$it canales" }
        ).joinToString(" · ")
    }

    /** Igual que la normal, pero la salida de sonido solo admite sonido ya descodificado (PCM). */
    private class SinPasoDirecto(ctx: Context) : DefaultRenderersFactory(ctx) {
        override fun buildAudioSink(
            context: Context, enableFloatOutput: Boolean, enableAudioTrackPlaybackParams: Boolean
        ): androidx.media3.exoplayer.audio.AudioSink =
            androidx.media3.exoplayer.audio.DefaultAudioSink.Builder(context)
                .setAudioCapabilities(androidx.media3.exoplayer.audio.AudioCapabilities.DEFAULT_AUDIO_CAPABILITIES)
                .setEnableFloatOutput(enableFloatOutput)
                .setEnableAudioTrackPlaybackParams(enableAudioTrackPlaybackParams)
                .build()
    }

    /** Un canal se pide con un objetivo de retardo bajo y se puede acelerar un 2 % para no cortar. */
    fun item(url: String, live: Boolean): MediaItem {
        val b = MediaItem.Builder().setUri(url)
        // Una lista HLS se declara como tal: así no se adivina por los bytes si la dirección lleva parámetros
        if (url.substringBefore("?").endsWith(".m3u8", ignoreCase = true)) b.setMimeType(MimeTypes.APPLICATION_M3U8)
        if (live) b.setLiveConfiguration(
            MediaItem.LiveConfiguration.Builder()
                .setTargetOffsetMs(8_000)
                .setMinPlaybackSpeed(0.98f)
                .setMaxPlaybackSpeed(1.02f)
                .build()
        )
        return b.build()
    }

    // ---------------------------------------------------------------- decidir HLS o TS
    /*
     * IMPORTANTE: la ficha de códecs del panel NO SIRVE para decidir. Es la foto del último
     * análisis del plugin y envejece: un canal que ponía «H.264 / AAC» puede estar emitiendo
     * hoy en MP2, y decidir con ese dato lleva al formato equivocado. Por eso la decisión se
     * toma SOLO con lo que se mide en el momento:
     *
     *   1. la propia lista .m3u8, leída en paralelo nada más arrancar (unos 200 ms);
     *   2. si hay imagen y si el sonido avanza de verdad, medido en el reproductor;
     *   3. lo que funcionó la última vez en ESE canal (se recuerda y se arranca ya ahí).
     *
     * La ficha del panel se sigue enseñando en el panel de información, pero marcada como lo
     * que es: un dato viejo, a título informativo.
     */

    /** Resumen de lo que el panel declara, solo para enseñarlo (no decide nada). */
    fun loQueDeclara(ms: MediaSource?): String {
        if (ms == null) return "sin datos del panel"
        val partes = listOfNotNull(
            ms.videoCodec?.uppercase(),
            ms.resolutionLabel.ifBlank { null },
            ms.hdrLabel.ifBlank { null },
            ms.audioCodec?.uppercase(),
            ms.audioChannels?.let { canales(it) },
            ms.bitrate?.takeIf { it > 0 }?.let { bitrate(it) }
        )
        return if (partes.isEmpty()) "sin datos del panel" else partes.joinToString(" · ")
    }

    /**
     * El nombre corto del códec, con el mismo vocabulario que usa el plugin (el de ffmpeg):
     * h264, hevc, mpeg2video, aac, ac3, eac3, mp2, mp3… Es lo que se le manda al servidor
     * cuando AURA le cuenta lo que ha medido de verdad en el canal.
     */
    fun codecCorto(f: Format?): String {
        val m = f?.sampleMimeType?.lowercase() ?: return ""
        // Ojo: el MP2 viaja reetiquetado como audio/mpeg para que FFmpeg lo descodifique,
        // así que para contárselo al servidor se recupera su nombre de verdad.
        if (m == MimeTypes.AUDIO_MPEG && hayMpegCapa2) return "mp2"
        return when {
            m.endsWith("hevc") || m.endsWith("h265") -> "hevc"
            m.endsWith("avc") || m.endsWith("h264") -> "h264"
            m.contains("av01") || m.contains("av1") -> "av1"
            m.endsWith("mpeg2") -> "mpeg2video"
            m.endsWith("mp4v-es") -> "mpeg4"
            m.endsWith("vp9") -> "vp9"
            m.endsWith("vp8") -> "vp8"
            m.endsWith("eac3-joc") -> "eac3"
            m.endsWith("eac3") -> "eac3"
            m.endsWith("ac3") -> "ac3"
            m.endsWith("true-hd") -> "truehd"
            m.startsWith("audio/vnd.dts") -> "dts"
            m.endsWith("mp4a-latm") -> "aac"
            m.endsWith("mpeg-l2") || m.endsWith("mpeg-l1") -> "mp2"
            m == MimeTypes.AUDIO_MPEG -> "mp3"
            m.endsWith("opus") -> "opus"
            m.endsWith("flac") -> "flac"
            m.endsWith("vorbis") -> "vorbis"
            else -> m.substringAfterLast('/')
        }
    }

    // ---------------------------------------------------------------- etiquetas para la información
    fun nombreCodec(f: Format?): String {
        val m = f?.sampleMimeType ?: return "—"
        val base = when {
            m.endsWith("hevc") || m.endsWith("h265") -> "H.265 (HEVC)"
            m.endsWith("avc") || m.endsWith("h264") -> "H.264 (AVC)"
            m.endsWith("av01") || m.contains("av1") -> "AV1"
            m.endsWith("mp4v-es") -> "MPEG-4"
            m.endsWith("mpeg2") -> "MPEG-2"
            m.endsWith("vp9") -> "VP9"
            m.endsWith("eac3-joc") -> "Dolby Digital Plus (Atmos)"
            m.endsWith("eac3") -> "Dolby Digital Plus"
            m.endsWith("ac3") -> "Dolby Digital"
            m.endsWith("true-hd") -> "Dolby TrueHD"
            m.contains("dts") -> "DTS"
            m.endsWith("mp4a-latm") -> "AAC"
            m.endsWith("mpeg") || m.endsWith("mpeg-L2") -> "MP2"
            m.endsWith("opus") -> "Opus"
            m.endsWith("flac") -> "FLAC"
            else -> m.substringAfter('/').uppercase()
        }
        return base + (f.codecs?.let { " · $it" } ?: "")
    }

    fun canales(n: Int): String = when (n) {
        Format.NO_VALUE, 0 -> "—"
        1 -> "mono"
        2 -> "estéreo"
        6 -> "5.1"
        8 -> "7.1"
        else -> "$n canales"
    }

    fun idioma(f: Format?): String {
        val l = f?.language ?: return ""
        return when (l.lowercase().take(3)) {
            "spa", "es", "esp" -> "español"
            "eng", "en" -> "inglés"
            "cat" -> "catalán"
            "glg", "gl" -> "gallego"
            "eus", "baq", "eu" -> "euskera"
            "fra", "fre", "fr" -> "francés"
            "deu", "ger", "de" -> "alemán"
            "ita", "it" -> "italiano"
            "por", "pt" -> "portugués"
            "und" -> ""
            else -> l
        }
    }

    /** ¿Lo está descodificando el aparato o FFmpeg? Es lo que enseña Smarters como «decoder». */
    fun tipoDeDecodificador(nombre: String?): String = when {
        nombre == null -> "—"
        nombre.startsWith("ffmpeg", true) -> "FFmpeg (programa)"
        nombre.startsWith("c2.android", true) || nombre.startsWith("OMX.google", true) -> "$nombre (programa)"
        else -> "$nombre (aparato)"
    }

    fun bitrate(bps: Long): String = when {
        bps <= 0 -> "—"
        bps >= 1_000_000 -> "%.1f Mb/s".format(bps / 1_000_000.0)
        else -> "${bps / 1000} kb/s"
    }

    fun segundos(ms: Long): String = if (ms <= 0) "0 s" else "${ms / 1000} s"

    fun resolucion(f: Format?): String {
        if (f == null || f.width == Format.NO_VALUE) return "—"
        val fps = if (f.frameRate > 0) " · %.0f fps".format(f.frameRate) else ""
        val etiqueta = when {
            f.height >= 2000 -> " (4K)"
            f.height >= 1000 -> " (1080p)"
            f.height >= 700 -> " (720p)"
            else -> ""
        }
        return "${f.width}×${f.height}$etiqueta$fps"
    }

    fun hdr(f: Format?): String = when (f?.colorInfo?.colorTransfer) {
        C.COLOR_TRANSFER_ST2084 -> "HDR10"
        C.COLOR_TRANSFER_HLG -> "HLG"
        else -> "SDR"
    }
}

/**
 * Qué formato le ha funcionado a cada canal en esta sesión. Si un canal acabó yendo por TS, la
 * próxima vez se le pide TS directamente: se nota al cambiar de canal.
 */
object Formatos {
    /** Lo que funcionó la última vez en cada canal y cuándo. Caduca: un fallo de hoy no es para siempre. */
    private val bueno = HashMap<String, Pair<String, Long>>()
    private const val CADUCA_MS = 10 * 60 * 1000L

    fun recuerda(canal: String?, url: String) {
        if (canal != null) bueno[canal] = Stream.formato(url) to System.currentTimeMillis()
    }

    fun preferido(canal: String?): String? {
        val (formato, cuando) = canal?.let { bueno[it] } ?: return null
        return if (System.currentTimeMillis() - cuando < CADUCA_MS) formato else null
    }
}
