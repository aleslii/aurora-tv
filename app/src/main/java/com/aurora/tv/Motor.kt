package com.aurora.tv

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.MediaItem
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
    fun loadControl(live: Boolean): LoadControl = DefaultLoadControl.Builder()
        .setAllocator(DefaultAllocator(/* trimOnReset = */ true, 64 * 1024))
        .setBufferDurationsMs(
            /* minBufferMs = */ if (live) 15_000 else 15_000,
            /* maxBufferMs = */ if (live) BUFFER_DIRECTO_S * 1000 else 120_000,
            /* bufferForPlaybackMs = */ if (live) 1_200 else 2_500,
            /* bufferForPlaybackAfterRebufferMs = */ if (live) 3_000 else 5_000
        )
        .setTargetBufferBytes(TOPE_BYTES)
        // Clave contra los tirones: el tiempo manda sobre el tope de bytes
        .setPrioritizeTimeOverSizeThresholds(true)
        // En directo no se guarda nada de lo ya visto: se borra al instante
        .setBackBuffer(0, false)
        .build()

    fun http() = DefaultHttpDataSource.Factory()
        .setUserAgent("AURA/${BuildConfig.VERSION_NAME}")
        .setAllowCrossProtocolRedirects(true)
        .setKeepPostFor302Redirects(true)
        .setConnectTimeoutMs(12_000)
        .setReadTimeoutMs(25_000)

    /** En directo no se tira la toalla nunca: se reintenta con 1 s, 2 s y 4 s de espera. */
    fun politicaDeFallos(live: Boolean): LoadErrorHandlingPolicy = object : DefaultLoadErrorHandlingPolicy() {
        override fun getMinimumLoadableRetryCount(dataType: Int): Int = if (live) Int.MAX_VALUE else 6
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long =
            if (!live) super.getRetryDelayMsFor(info)
            else min(1000L shl min(info.errorCount - 1, 2), 4000L)
    }

    private fun extractores() = DefaultExtractorsFactory()
        .setTsExtractorFlags(
            DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
        )
        .setTsExtractorTimestampSearchBytes(1_500 * 188)

    fun fabricaDeFuentes(live: Boolean) = DefaultMediaSourceFactory(http(), extractores())
        .setLoadErrorHandlingPolicy(politicaDeFallos(live))

    /**
     * El descodificador DTS de muchos aparatos acepta el flujo y saca silencio. Se aparta para
     * que lo coja FFmpeg; el paso directo (passthrough) a la barra de sonido no usa esta lista.
     */
    private val seleccionDeCodecs = MediaCodecSelector { mime, secure, tunneling ->
        if (mime.startsWith("audio/vnd.dts")) emptyList()
        else MediaCodecSelector.DEFAULT.getDecoderInfos(mime, secure, tunneling)
    }

    /** Hardware primero y FFmpeg de reserva para lo que el aparato no sepa descodificar. */
    fun renderizadores(ctx: Context): DefaultRenderersFactory = DefaultRenderersFactory(ctx)
        .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)
        .setEnableDecoderFallback(true)
        .setMediaCodecSelector(seleccionDeCodecs)

    /** Un canal se pide con un objetivo de retardo bajo y se puede acelerar un 2 % para no cortar. */
    fun item(url: String, live: Boolean): MediaItem {
        val b = MediaItem.Builder().setUri(url)
        if (live) b.setLiveConfiguration(
            MediaItem.LiveConfiguration.Builder()
                .setTargetOffsetMs(8_000)
                .setMinPlaybackSpeed(0.98f)
                .setMaxPlaybackSpeed(1.02f)
                .build()
        )
        return b.build()
    }

    // ---------------------------------------------------------------- decidir HLS o TS por los códecs
    /** Audios que la lista HLS del panel sí puede llevar tal cual. */
    private val AUDIO_EN_HLS = setOf("aac", "mp3", "mp4a", "he-aac", "aac_latm")

    /**
     * ¿La lista HLS de este canal se va a quedar corta? Se decide con lo que el panel declara
     * (lo que ha analizado el plugin): su HLS lleva UNA pista en estéreo, así que si el canal
     * tiene 5.1, Dolby o MP2, se pide el TS de primeras y no se pierde ni un segundo.
     */
    fun hlsSeQuedaCorto(ms: MediaSource?): Boolean {
        val codec = ms?.audioCodec?.lowercase() ?: return false
        if ((ms.audioChannels ?: 0) > 2) return true
        return codec !in AUDIO_EN_HLS
    }

    /**
     * Ya está sonando: ¿lo que llega es menos de lo que el canal tiene? Si solo llega una pista
     * y el panel declara más canales o otro códec, el HLS está recortando y toca TS.
     */
    fun hlsPierdeAudio(ms: MediaSource?, pistasQueLlegan: Int, llega: Format?): Boolean {
        if (pistasQueLlegan > 1) return false
        if (hlsSeQuedaCorto(ms)) return true
        val canalesQueLlegan = llega?.channelCount ?: 0
        val canalesDeclarados = ms?.audioChannels ?: 0
        return canalesDeclarados > 2 && canalesQueLlegan in 1..2
    }

    /** Resumen de lo que el panel declara, para el panel de información. */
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
    private val bueno = HashMap<String, String>()
    fun recuerda(canal: String?, url: String) {
        if (canal != null) bueno[canal] = Stream.formato(url)
    }

    fun preferido(canal: String?): String? = canal?.let { bueno[it] }
}
