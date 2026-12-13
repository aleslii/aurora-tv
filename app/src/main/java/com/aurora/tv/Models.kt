package com.aurora.tv

import android.os.Parcelable
import kotlinx.parcelize.Parcelize

/**
 * Elemento de la biblioteca (película, serie, temporada, episodio, libro, canal).
 * Es Parcelable para que la navegación se pueda guardar: al volver del reproductor se vuelve
 * a la misma carpeta y no a Inicio, aunque Android haya tenido que rehacer la pantalla.
 */
@Parcelize
data class Item(
    val id: String,
    val name: String,
    val type: String,
    val year: Int? = null,
    val overview: String = "",
    val imageTag: String? = null,
    val backdropTag: String? = null,
    val seriesName: String? = null,
    val indexNumber: Int? = null,
    val parentIndexNumber: Int? = null,
    val runTimeTicks: Long? = null,
    val officialRating: String? = null,
    val communityRating: Double? = null,
    val channelNumber: String? = null,
    val container: String? = null,
    val genres: List<String> = emptyList(),
    /** Fecha en que se añadió al servidor (ISO). Para ordenar por «Añadido». */
    val dateCreated: String? = null,
    val resumeTicks: Long = 0L,
    val played: Boolean = false,
    val favorite: Boolean = false,
    /** Canal de televisión: se marca al cargarlo, no se adivina por el nombre. */
    val canalTv: Boolean = false,
    /** movies, tvshows, books, livetv… (solo en bibliotecas) */
    val collectionType: String? = null,
    val isFolder: Boolean = false,
    val childCount: Int? = null,
    /** Proporción de la imagen principal (ancho/alto): >1 = apaisada (logos de canales, carpetas…) */
    val imageAspect: Double? = null,
    /** Serie a la que pertenece un episodio, con SU carátula: los episodios casi nunca traen una. */
    val seriesId: String? = null,
    val seriesImageTag: String? = null,
    /** Episodios sin ver de una serie (el globito azul de Jellyfin y Moonfin). */
    val sinVer: Int? = null,
    /** Su entrada dentro de una lista de reproducción: es lo que hay que mandar para quitarlo. */
    val entradaEnLista: String? = null,
    /** La carpeta donde está. En los canales es su categoría, y con ella se puede zapear. */
    val parentId: String? = null
) : Parcelable {
    /** Se navega dentro (carpeta, biblioteca, colección) en vez de abrir la ficha. */
    val isBrowsable: Boolean
        get() = isFolder && type != "Series" && type != "Season" && type != "Book"
}

/** Datos técnicos de la fuente que se va a reproducir. */
data class MediaSource(
    val id: String,
    val container: String?,
    val path: String?,
    val protocol: String?,
    val supportsDirectPlay: Boolean,
    val liveStreamId: String?,
    val bitrate: Long?,
    val videoCodec: String?,
    val width: Int?,
    val height: Int?,
    val frameRate: Double?,
    val videoRangeType: String?,
    val bitDepth: Int?,
    val audioCodec: String?,
    val audioChannels: Int?,
    val audioProfile: String?,
    /** Con qué número conoce el servidor esta reproducción (lo da él al pedir la ficha). */
    val playSessionId: String? = null,
    val audioIndex: Int? = null,
    /** Tamaño del archivo en bytes y su nombre, para la información de la reproducción. */
    val size: Long? = null,
    val name: String? = null
) {
    val resolutionLabel: String
        get() = when {
            (width ?: 0) >= 3800 || (height ?: 0) >= 2100 -> "4K"
            (width ?: 0) >= 1900 || (height ?: 0) >= 1000 -> "1080p"
            (width ?: 0) >= 1200 || (height ?: 0) >= 700 -> "720p"
            width != null -> "SD"
            else -> ""
        }
    val hdrLabel: String
        get() = when (videoRangeType?.uppercase()) {
            null, "", "SDR", "UNKNOWN" -> ""
            "HDR10" -> "HDR10"
            "HDR10PLUS" -> "HDR10+"
            "HLG" -> "HLG"
            else -> if (videoRangeType.uppercase().startsWith("DOVI")) "Dolby Vision" else videoRangeType
        }
}

/** Canal de una lista IPTV (M3U). */
data class M3uChannel(val name: String, val url: String, val group: String, val logo: String?)


/** Un tramo marcado en el servidor: «Intro», «Outro» (créditos), «Recap», «Preview», «Commercial». */
class Tramo(val tipo: String, val iniMs: Long, val finMs: Long)

/**
 * Las miniaturas que Jellyfin genera para moverse por un vídeo («trickplay»): hojas con
 * `columnas` x `filas` miniaturas de `ancho` x `alto`, una cada `intervaloMs`.
 */
class Trick(val ancho: Int, val alto: Int, val columnas: Int, val filas: Int, val total: Int, val intervaloMs: Long)
