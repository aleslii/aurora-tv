package com.aurora.tv

import android.content.Context
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.os.Build
import android.view.Display
import android.view.WindowManager
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.audio.AudioCapabilities

/**
 * Comprueba ANTES de reproducir si este aparato puede reproducir el fichero tal cual (sin transcodificar).
 * Si no puede, se avisa y no se reproduce. Nunca se pide al servidor que transcodifique.
 */
@UnstableApi
object DeviceCaps {

    /** Una línea de la comparación: qué pide el vídeo, qué da el aparato y si casan. */
    data class Fila(val que: String, val video: String, val aparato: String, val ok: Boolean)

    data class Result(val ok: Boolean, val problemas: List<String>, val resumen: String, val filas: List<Fila> = emptyList())

    /**
     * Audios que AURA decodifica ella misma con FFmpeg aunque el aparato no sepa (es lo que
     * hace IPTV Smarters). Por eso ya no se para la reproducción por culpa del audio.
     */
    private val FFMPEG_AUDIO = setOf(
        "ac3", "eac3", "truehd", "mlp", "dts", "dts-hd", "dtshd", "mp2", "mp3", "aac",
        "flac", "alac", "opus", "vorbis", "pcm", "pcm_s16le", "pcm_s24le", "pcm_mulaw", "pcm_alaw"
    )

    private fun videoMime(codec: String?): String? = when (codec?.lowercase()) {
        "h264", "avc" -> "video/avc"
        "hevc", "h265" -> "video/hevc"
        "av1" -> "video/av01"
        "vp9" -> "video/x-vnd.on2.vp9"
        "vp8" -> "video/x-vnd.on2.vp8"
        "mpeg2video", "mpeg2" -> "video/mpeg2"
        "mpeg4", "msmpeg4v3", "xvid", "divx" -> "video/mp4v-es"
        "vc1" -> "video/wvc1"
        null, "" -> null
        else -> "video/" + codec.lowercase()
    }

    private fun audioMime(codec: String?): Pair<String, Int?>? = when (codec?.lowercase()) {
        "aac" -> "audio/mp4a-latm" to null
        "mp3" -> "audio/mpeg" to null
        "mp2" -> "audio/mpeg-L2" to null
        "ac3" -> "audio/ac3" to C.ENCODING_AC3
        "eac3" -> "audio/eac3" to C.ENCODING_E_AC3
        "truehd" -> "audio/true-hd" to C.ENCODING_DOLBY_TRUEHD
        "dts" -> "audio/vnd.dts" to C.ENCODING_DTS
        "dts-hd", "dtshd" -> "audio/vnd.dts.hd" to C.ENCODING_DTS_HD
        "flac" -> "audio/flac" to null
        "opus" -> "audio/opus" to null
        "vorbis" -> "audio/vorbis" to null
        "pcm_s16le", "pcm_s24le", "pcm" -> "audio/raw" to null
        null, "" -> null
        else -> ("audio/" + codec.lowercase()) to null
    }

    private val decoders: Array<MediaCodecInfo> by lazy {
        MediaCodecList(MediaCodecList.ALL_CODECS).codecInfos.filter { !it.isEncoder }.toTypedArray()
    }

    private fun hasDecoder(mime: String): Boolean = decoders.any { c -> c.supportedTypes.any { it.equals(mime, true) } }

    private fun videoOk(mime: String, w: Int?, h: Int?, fps: Double?): Boolean {
        for (c in decoders) {
            val type = c.supportedTypes.firstOrNull { it.equals(mime, true) } ?: continue
            val vc = runCatching { c.getCapabilitiesForType(type).videoCapabilities }.getOrNull() ?: continue
            if (w == null || h == null) return true
            val ok = if (fps != null && fps > 0) runCatching { vc.areSizeAndRateSupported(w, h, fps) }.getOrDefault(false)
                     else runCatching { vc.isSizeSupported(w, h) }.getOrDefault(false)
            // Algunos aparatos dicen que no a 23,976 fps exactos pero sí al tamaño: se acepta si el tamaño cabe
            if (ok || runCatching { vc.isSizeSupported(w, h) }.getOrDefault(false)) return true
        }
        return false
    }

    @Suppress("DEPRECATION")
    private fun display(context: Context): Display? =
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) context.display
        else (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay

    private fun hdrTypes(context: Context): Set<Int> {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) return emptySet()
        val d = runCatching { display(context) }.getOrNull() ?: return emptySet()
        @Suppress("DEPRECATION")
        return d.hdrCapabilities?.supportedHdrTypes?.toSet() ?: emptySet()
    }

    /** Resolución máxima de la pantalla conectada (para avisar si se manda 4K a una tele 1080p). */
    @Suppress("DEPRECATION")
    fun maxDisplay(context: Context): Pair<Int, Int> {
        val d = runCatching { display(context) }.getOrNull() ?: return 0 to 0
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            val m = d.supportedModes.maxByOrNull { it.physicalWidth * it.physicalHeight }
            if (m != null) return maxOf(m.physicalWidth, m.physicalHeight) to minOf(m.physicalWidth, m.physicalHeight)
        }
        return 0 to 0
    }

    fun check(context: Context, ms: MediaSource): Result {
        val p = ArrayList<String>()
        val filas = ArrayList<Fila>()
        var antes = 0
        /** Apunta una línea: va bien si desde la anterior no se ha añadido ningún problema. */
        fun fila(que: String, video: String?, mal: String) {
            if (video.isNullOrBlank()) { antes = p.size; return }
            filas.add(Fila(que, video, if (p.size > antes) mal else "Compatible", p.size == antes))
            antes = p.size
        }
        // Contenedor
        when (ms.container?.lowercase()) {
            "iso", "bluray", "dvd", "vob" -> p.add("El formato ${ms.container!!.uppercase()} (imagen de disco) no se puede reproducir directamente.")
        }
        fila("Fichero", ms.container?.substringBefore(',')?.uppercase(), "No admitido")
        // Vídeo
        val vm = videoMime(ms.videoCodec)
        if (vm != null) {
            if (!hasDecoder(vm)) p.add("Este aparato no tiene decodificador de vídeo ${ms.videoCodec!!.uppercase()}.")
            else if (!videoOk(vm, ms.width, ms.height, ms.frameRate))
                p.add("El decodificador ${ms.videoCodec!!.uppercase()} de este aparato no admite ${ms.width}x${ms.height}${ms.frameRate?.let { " a %.2f fps".format(it) } ?: ""}.")
            val bits = ms.bitDepth ?: 8
            if (bits > 8 && vm == "video/avc") p.add("Vídeo H.264 de $bits bits: casi ningún aparato lo decodifica por hardware.")
        }
        fila("Vídeo", listOfNotNull(ms.videoCodec?.uppercase(), ms.resolutionLabel.ifBlank { null }).joinToString(" · "),
            if (vm != null && !hasDecoder(vm)) "Sin descodificador" else "No llega a esa calidad")
        // HDR
        val hdr = ms.videoRangeType?.uppercase() ?: "SDR"
        if (hdr != "SDR" && hdr != "UNKNOWN" && hdr.isNotBlank()) {
            val tipos = hdrTypes(context)
            val ok = when {
                hdr == "HDR10" -> tipos.contains(Display.HdrCapabilities.HDR_TYPE_HDR10)
                hdr == "HDR10PLUS" -> tipos.contains(Display.HdrCapabilities.HDR_TYPE_HDR10) // HDR10+ cae a HDR10
                hdr == "HLG" -> tipos.contains(Display.HdrCapabilities.HDR_TYPE_HLG)
                hdr.startsWith("DOVI") && (hdr.contains("HDR10") || hdr.contains("HLG")) ->
                    tipos.contains(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) || tipos.contains(Display.HdrCapabilities.HDR_TYPE_HDR10)
                hdr.startsWith("DOVI") -> tipos.contains(Display.HdrCapabilities.HDR_TYPE_DOLBY_VISION) && hasDecoder("video/dolby-vision")
                else -> tipos.isNotEmpty()
            }
            if (!ok) p.add("La pantalla o el aparato no admite ${ms.hdrLabel.ifBlank { hdr }}: se vería con los colores mal.")
        }
        fila("HDR", ms.hdrLabel.ifBlank { null }, "La pantalla no lo admite")
        // Audio: vale si lo decodifica el aparato, si se pasa tal cual al amplificador
        // (passthrough) o si lo puede decodificar FFmpeg dentro de la propia app.
        val am = audioMime(ms.audioCodec)
        if (am != null) {
            val caps = AudioCapabilities.getCapabilities(context)
            val pass = am.second?.let { caps.supportsEncoding(it) } ?: false
            if (!hasDecoder(am.first) && !pass && !FFMPEG_AUDIO.contains((ms.audioCodec ?: "").lowercase()))
                p.add("No se puede reproducir el audio ${ms.audioCodec!!.uppercase()}${ms.audioChannels?.let { " $it canales" } ?: ""} (ni decodificarlo ni pasarlo al amplificador).")
        }
        fila("Audio", ms.audioCodec?.uppercase()?.let { a -> a + (ms.audioChannels?.let { " ${canales(it)}" } ?: "") }, "No lo admite")
        val res = listOfNotNull(
            ms.resolutionLabel.ifBlank { null },
            ms.videoCodec?.uppercase(),
            ms.hdrLabel.ifBlank { null },
            ms.audioCodec?.uppercase()?.let { a -> a + (ms.audioChannels?.let { " ${canales(it)}" } ?: "") },
            ms.bitrate?.let { "%.1f Mbps".format(it / 1_000_000.0) }
        ).joinToString(" • ")
        return Result(p.isEmpty(), p, res, filas)
    }

    private fun canales(n: Int) = when (n) {
        1 -> "1.0"; 2 -> "2.0"; 6 -> "5.1"; 8 -> "7.1"; else -> "$n ch"
    }
}
