package com.aurora.tv

import androidx.media3.common.Format
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi

/**
 * QUÉ NO FUNCIONA DENTRO DE UN HLS, Y QUÉ NO SABE DESCODIFICAR EL APARATO.
 *
 * Este fichero es la lista. Está aquí, a la vista y en un solo sitio, para poder tocarla sin
 * buscar por todo el código: si mañana aparece otro códec que da problemas, se añade a la lista
 * de abajo y listo.
 *
 * POR QUÉ HACE FALTA
 *
 * La lista .m3u8 del panel es un envoltorio pensado para AAC. Cuando el canal emite en otra
 * cosa —MP2 (muchísimos canales españoles), Dolby, DTS…— pasa una de dos:
 *
 *   · la lista DECLARA que lleva AAC aunque esté mandando otra cosa, con lo que el reproductor
 *     prepara el descodificador equivocado; o
 *   · lo declara bien, el descodificador arranca… pero el HLS no le entrega las tramas como
 *     toca y el resultado es imagen sin sonido.
 *
 * Eso es exactamente lo que pasaba en MOVISTAR ACCIÓN HD: audio MP2, FFmpeg arrancado, y mudo.
 * Esperar a «ver si suena» no vale, porque el descodificador sí está trabajando. La única
 * manera rápida y segura es esta: en cuanto se sabe QUÉ códec lleva, si está en la lista, se
 * pide el canal en TS, donde el flujo viene tal cual y el audio llega entero.
 *
 * El TS es el formato bueno para estos canales; el HLS solo se usa porque arranca antes.
 */
@UnstableApi
object Compatibilidad {

    /**
     * Audios que NO hay que fiarse de ver dentro de un HLS: hay que pedir el canal en TS.
     *
     * Van los nombres cortos, los mismos que usa el plugin y ffmpeg. Para añadir uno nuevo,
     * basta con ponerlo aquí.
     */
    val AUDIOS_QUE_NO_VAN_EN_HLS = setOf(
        "mp2",      // MPEG capa II: el caso medido de MOVISTAR ACCIÓN (HLS mudo).
        "mp1",      // MPEG capa I, de canales antiguos
        "dts",      // DTS
        "truehd",   // Dolby TrueHD
        "mlp"       // el envoltorio del TrueHD
        // AC-3, E-AC-3, AAC, PCM… SÍ van bien dentro de un HLS: no se mandan al TS por eso.
    )

    /**
     * Vídeos que tampoco van bien dentro de un HLS de panel. MPEG-2 es el caso típico: canales
     * SD antiguos que el envoltorio HLS no sabe trocear y salen a tirones o directamente negros.
     */
    val VIDEOS_QUE_NO_VAN_EN_HLS = setOf(
        "vc1"       // MPEG-2 y MPEG-4 sí van bien en HLS (casi todos los canales SD); VC-1 no
    )

    /**
     * Lo que NINGÚN aparato Android suele saber descodificar por su cuenta y tiene que hacer
     * FFmpeg. No sirve para cambiar de formato (cambiar no arregla esto): sirve para poder
     * decirle a la persona qué pasa en vez de dejarla con la pantalla muda.
     */
    val SOLO_CON_FFMPEG = setOf("mp2", "mp1", "dts", "truehd", "mlp", "eac3")

    /**
     * ¿Hay que irse al TS por lo que se acaba de medir? Devuelve el motivo, en cristiano, o
     * null si lo que lleva el canal va bien dentro del HLS.
     *
     * Se mira con lo MEDIDO en el reproductor, nunca con la ficha del panel: esa ficha es del
     * último análisis del plugin y puede tener semanas.
     */
    fun motivoParaPedirloEnTs(video: Format?, audio: Format?): String? {
        val a = corto(audio)
        if (a.isNotEmpty() && a in AUDIOS_QUE_NO_VAN_EN_HLS) {
            return "el canal emite el audio en ${a.uppercase()} y el HLS no lo entrega bien"
        }
        val v = corto(video)
        if (v.isNotEmpty() && v in VIDEOS_QUE_NO_VAN_EN_HLS) {
            return "el canal emite el vídeo en ${v.uppercase()} y el HLS no lo trocea bien"
        }
        return null
    }

    /**
     * DECISIÓN INICIAL, al instante: con los códecs que el servidor ya sacó con ffprobe y que
     * vienen en la propia respuesta de «playbackInfo» (no cuesta ni una petición más, está en
     * la mano antes de abrir el canal). Si el audio o el vídeo es de los que no van bien dentro
     * de un HLS, el canal arranca ya en TS; si no, en HLS. La ficha puede estar vieja, por eso
     * solo se usa para elegir por dónde EMPEZAR: lo que de verdad se mide en el reproductor
     * (error, imagen, sonido) sigue mandando después.
     * Devuelve el motivo para empezar en TS, o null para empezar en HLS.
     */
    fun tsPorFicha(ms: MediaSource?): String? {
        ms ?: return null
        val a = (ms.audioCodec ?: "").lowercase().let { if (it == "dca") "dts" else it }
        val v = (ms.videoCodec ?: "").lowercase()
        if (a.isNotEmpty() && a in AUDIOS_QUE_NO_VAN_EN_HLS) return "audio ${a.uppercase()}"
        if (v.isNotEmpty() && v in VIDEOS_QUE_NO_VAN_EN_HLS) return "vídeo ${v.uppercase()}"
        return null
    }

    /** ¿Este audio es de los que solo saca adelante FFmpeg? (para explicarlo, no para cambiar) */
    fun necesitaFfmpeg(audio: Format?): Boolean = corto(audio) in SOLO_CON_FFMPEG

    /** El nombre corto del códec de una pista, con el vocabulario de ffmpeg. */
    private fun corto(f: Format?): String {
        val m = f?.sampleMimeType?.lowercase() ?: return ""
        return when {
            m.endsWith("mpeg-l2") -> "mp2"
            m.endsWith("mpeg-l1") -> "mp1"
            m == MimeTypes.AUDIO_MPEG -> if (Motor.hayMpegCapa2) "mp2" else "mp3"
            m.endsWith("eac3-joc") || m.endsWith("eac3") -> "eac3"
            m.endsWith("ac3") -> "ac3"
            m.endsWith("true-hd") -> "truehd"
            m.startsWith("audio/vnd.dts") -> "dts"
            m.endsWith("mp4a-latm") -> "aac"
            m.endsWith("mpeg2") -> "mpeg2video"
            m.endsWith("avc") || m.endsWith("h264") -> "h264"
            m.endsWith("hevc") || m.endsWith("h265") -> "hevc"
            else -> m.substringAfterLast('/')
        }
    }
}
